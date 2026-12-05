package dev.villageexpansion.ai;

import dev.villageexpansion.config.ModConfig;
import dev.villageexpansion.core.BiomePalette;
import dev.villageexpansion.core.BuilderState;
import dev.villageexpansion.core.GatherInfo;
import dev.villageexpansion.core.Plan;
import dev.villageexpansion.core.PlanStep;
import dev.villageexpansion.core.RecipePlanner;
import dev.villageexpansion.core.MinePlan;
import dev.villageexpansion.core.RepeatTracker;
import dev.villageexpansion.core.SearchHops;
import dev.villageexpansion.core.Station;
import dev.villageexpansion.core.StuckDetector;
import dev.villageexpansion.core.ToolFamily;
import dev.villageexpansion.core.ToolRules;
import dev.villageexpansion.world.BuilderRecord;
import dev.villageexpansion.world.BuilderSavedData;
import dev.villageexpansion.world.MineRecord;
import dev.villageexpansion.world.Project;
import dev.villageexpansion.world.VillageRecord;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.ai.brain.Activity;
import net.minecraft.entity.ai.brain.MemoryModuleType;
import net.minecraft.entity.passive.SheepEntity;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.DyeColor;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import net.minecraft.world.poi.PointOfInterestStorage;
import net.minecraft.world.poi.PointOfInterestTypes;

/**
 * Cérebro do Villager Construtor. Estados explícitos, tarefas com timeout (via detector de travamento),
 * planejamento só quando falta material, e navegação cooperativa com o Brain vanilla.
 */
public final class BuilderController {
    enum Result { RUNNING, DONE, FAILED }

    abstract class Task {
        boolean started;

        abstract BuilderState state();

        void start() {
        }

        abstract Result tick();

        void abort() {
        }
    }

    final ServerWorld world;
    final VillagerEntity v;
    final BuilderSavedData data;
    final BuilderRecord rec;
    final Nav nav = new Nav();
    private final StuckDetector stuck = new StuckDetector();
    private final RepeatTracker repeat = new RepeatTracker();
    private final Deque<Task> tasks = new ArrayDeque<>();

    BuilderState state = BuilderState.IDLE;
    String goalText = "-";
    String targetText = "-";
    String waitReason = "";
    String lastError = "";
    String progressText = "";
    Project project;
    Blueprint bp;
    private long nextDecision;
    private long progressCounter;
    private int recoveries;
    private long recoverUntil;
    private long lastLeaseRenew;
    private String lastPlanItem;
    private String lackItem;
    private int unavailable;
    private boolean elevated;
    private final Map<String, Long> infeasibleUntil = new HashMap<>();
    private final Map<String, Integer> infeasibleCount = new HashMap<>();
    private int gateUnavail;
    private Set<Block> nearbyCache;
    private long nearbyAt = -100000;
    private Set<Station> stationCache;
    private long stationScanAt = -1000;
    private Set<String> professionCache;
    private long professionScanAt = -1000;
    private String lastLabel = "";
    private long lastLabelTick;
    private boolean labelOn;

    public BuilderController(ServerWorld world, VillagerEntity v) {
        this.world = world;
        this.v = v;
        this.data = BuilderSavedData.get(world);
        this.rec = data.builder(v.getUuid());
        this.lastError = rec.lastError;
        stuck.reset(world.getTime());
    }

    // ------------------------------------------------------------------ utilitários públicos

    public String describe() {
        return v.getUuid().toString().substring(0, 8) + " [" + state + "] " + label().getString()
                + (project != null ? " | projeto " + project.kind + " " + project.templateId + " " + project.done.cardinality() + "/"
                + (bp != null ? bp.size() : "?") : "");
    }

    public void hardReset() {
        for (Task t : tasks) {
            t.abort();
        }
        tasks.clear();
        nav.release();
        releaseProject();
        state = BuilderState.IDLE;
        nextDecision = 0;
        lastError = "";
    }

    public void dispose() {
        for (Task t : tasks) {
            t.abort();
        }
        tasks.clear();
        BuilderManager.leases(world).releaseAll(v.getUuid());
        nav.release();
        clearLabel();
    }

    void progress() {
        progressCounter++;
    }

    void setState(BuilderState s) {
        if (state != s) {
            if (ModConfig.verbose) {
                ModConfig.LOG.info("[{}] {} -> {}", v.getUuid().toString().substring(0, 8), state, s);
            }
            state = s;
        }
    }

    // ------------------------------------------------------------------ tick

    public void tick() {
        long now = world.getTime();
        if (yielding()) {
            nav.release();
            stuck.reset(now);
            return;
        }
        if (v.getExperience() < 1) {
            v.setExperience(1); // impede perder a profissão por falta de estação
        }
        v.getBrain().forget(MemoryModuleType.JOB_SITE);
        v.getBrain().forget(MemoryModuleType.POTENTIAL_JOB_SITE);

        if (!BuilderManager.INDEX.ready()) {
            idle("indexando receitas");
            nav.drive(v, ModConfig.walkSpeed);
            updateLabel(now);
            return;
        }
        if (state == BuilderState.RECOVERING) {
            if (now >= recoverUntil) {
                state = BuilderState.IDLE;
                nav.clear();
            }
        } else if (state != BuilderState.IDLE && state != BuilderState.COMPLETED) {
            stuck.observe(now, v.getX(), v.getY(), v.getZ(), progressCounter);
            if (stuck.isStuck(now, Math.max(200, state.timeout()))) {
                recover("sem progresso em " + state);
            }
        } else {
            stuck.reset(now);
        }
        if (state != BuilderState.RECOVERING) {
            if (tasks.isEmpty()) {
                if (now >= nextDecision) {
                    decide(now);
                }
            } else {
                runTask(now);
            }
        }
        renewLease(now);
        nav.drive(v, ModConfig.walkSpeed);
        updateLabel(now);
    }

    private boolean yielding() {
        if (v.isSleeping() || v.hasCustomer()) {
            return true;
        }
        Optional<Activity> a = v.getBrain().getFirstPossibleNonCoreActivity();
        if (a.isPresent()) {
            Activity x = a.get();
            return x == Activity.REST || x == Activity.PANIC || x == Activity.HIDE
                    || x == Activity.PRE_RAID || x == Activity.RAID || x == Activity.MEET;
        }
        return false;
    }

    private void runTask(long now) {
        Task t = tasks.peek();
        if (!t.started) {
            t.started = true;
            t.start();
        }
        Result r = t.tick();
        if (r == Result.DONE) {
            tasks.poll();
            repeat.reset();
            recoveries = 0;
            progress();
        } else if (r == Result.FAILED) {
            onTaskFailed(t, now);
        }
    }

    private void onTaskFailed(Task t, long now) {
        String why = lastError;
        t.abort();
        tasks.poll();
        for (Task o : tasks) {
            o.abort();
        }
        tasks.clear();
        nav.clear();
        rec.lastError = why;
        if (ModConfig.verbose) {
            ModConfig.LOG.info("[{}] tarefa falhou: {}", v.getUuid().toString().substring(0, 8), why);
        }
        int n = repeat.hit(why);
        if (n >= 4 && lastPlanItem != null) {
            markInfeasible(lastPlanItem, "falha repetida: " + why);
            repeat.reset();
        }
        nextDecision = now + 10L * n;
        setState(BuilderState.IDLE);
        waitReason = why;
    }

    void recover(String reason) {
        long now = world.getTime();
        lastError = reason;
        rec.lastError = reason;
        ModConfig.LOG.info("[{}] recuperando: {}", v.getUuid().toString().substring(0, 8), reason);
        for (Task t : tasks) {
            t.abort();
        }
        tasks.clear();
        nav.clear();
        recoveries++;
        if (recoveries >= 4 && project != null) {
            project.cooldownUntil = now + 3000;
            releaseProject();
            recoveries = 0;
        }
        setState(BuilderState.RECOVERING);
        recoverUntil = now + 40;
        nextDecision = now + 40;
        stuck.reset(now);
        BlockPos near = v.getBlockPos().add(world.random.nextInt(9) - 4, 0, world.random.nextInt(9) - 4);
        for (int dy = 2; dy >= -2; dy--) {
            BlockPos c = near.add(0, dy, 0);
            if (Stand.standable(world, c)) {
                nav.go(c, 1.5, now);
                break;
            }
        }
    }

    private void idle(String reason) {
        setState(BuilderState.IDLE);
        waitReason = reason;
    }

    // ------------------------------------------------------------------ decisão

    private void decide(long now) {
        if (recoverTempStation()) {
            nextDecision = now + 5;
            return;
        }
        if (insideMine()) {
            tasks.add(new ExitMineTask());
            return;
        }
        VillageRecord vil = villageFor();
        Project p = currentProject(vil, now);
        if (p == null) {
            if (!queueNewWork(vil, now)) {
                idle("nenhuma construção necessária");
                nextDecision = now + 100;
            }
            return;
        }
        project = p;
        bp = Blueprint.forProject(world, p);
        if (bp == null) {
            lastError = "template inválido: " + p.templateId;
            p.status = Project.Status.ABANDONED;
            releaseProject();
            data.markDirty();
            nextDecision = now + 20;
            return;
        }
        refreshPalette();
        if (p.status == Project.Status.PLANNED) {
            p.status = Project.Status.BUILDING;
            data.markDirty();
        }
        if (p.finished(bp.size())) {
            completeProject(now);
            return;
        }
        goalText = p.kind == Project.Kind.BELL ? "sino da vila" : "casa";
        tasks.add(new PlaceTask());
    }

    /** Migra a paleta de um projeto salvo quando o bioma do terreno definitivo indica outra madeira. */
    private void refreshPalette() {
        if (project.kind != Project.Kind.HOUSE || project.woodLocked) {
            return;
        }
        BiomePalette.Entry pal = BiomeResolver.palette(world, project.origin);
        if (!Objects.equals(pal.wood(), project.wood)) {
            ModConfig.LOG.info("Migrando paleta do projeto {}: {} -> {}", project.id, project.wood, pal.wood());
            project.wood = pal.wood();
            project.biome = BiomeResolver.biomeId(world, project.origin);
            bp = Blueprint.forProject(world, project);
            data.markDirty();
        }
    }

    private VillageRecord villageFor() {
        VillageRecord vr = data.village(rec.villageId);
        if (vr != null) {
            return vr;
        }
        BlockPos p = v.getBlockPos();
        for (VillageRecord o : data.villages()) {
            if (o.center.isWithinDistance(p, ModConfig.maxVillageRadius * 1.5)) {
                rec.villageId = o.id;
                data.markDirty();
                return o;
            }
        }
        BlockPos bell = findVanillaBell(p);
        VillageRecord n = new VillageRecord(UUID.randomUUID(), bell != null ? bell : p);
        n.hasBell = bell != null;
        n.style = BiomeResolver.palette(world, n.center).style();
        data.put(n);
        rec.villageId = n.id;
        ModConfig.LOG.info("Nova vila {} em {} (estilo {}, sino existente: {})", n.id, n.center, n.style, n.hasBell);
        return n;
    }

    private BlockPos findVanillaBell(BlockPos p) {
        try {
            return world.getPointOfInterestStorage().getNearestPosition(
                    t -> t.matchesKey(PointOfInterestTypes.MEETING), p, 96,
                    PointOfInterestStorage.OccupationStatus.ANY).orElse(null);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private Project currentProject(VillageRecord vil, long now) {
        if (rec.projectId != null) {
            Project p = data.project(rec.projectId);
            if (p != null && p.active() && (p.builder == null || p.builder.equals(rec.id) || now > p.leaseUntil)) {
                return claim(p, now);
            }
            rec.projectId = null;
        }
        Project best = null;
        double bd = Double.MAX_VALUE;
        for (Project p : data.projectsOf(vil.id)) {
            if (!p.active() || now < p.cooldownUntil) {
                continue;
            }
            if (p.builder != null && !p.builder.equals(rec.id) && now <= p.leaseUntil) {
                continue;
            }
            double d = p.origin.getSquaredDistance(v.getBlockPos());
            if (d < bd) {
                bd = d;
                best = p;
            }
        }
        return best == null ? null : claim(best, now);
    }

    private Project claim(Project p, long now) {
        p.builder = rec.id;
        p.leaseUntil = now + 400;
        rec.projectId = p.id;
        data.markDirty();
        return p;
    }

    private void renewLease(long now) {
        if (project != null && now - lastLeaseRenew >= 100) {
            lastLeaseRenew = now;
            if (rec.id.equals(project.builder)) {
                project.leaseUntil = now + 400;
            }
        }
    }

    void releaseProject() {
        if (project != null && rec.id.equals(project.builder)) {
            project.builder = null;
            project.leaseUntil = 0;
        }
        rec.projectId = null;
        project = null;
        bp = null;
        data.markDirty();
    }

    /** Casa para um Villager sem residência, ou o Sino quando a vila ainda não foi finalizada. */
    private boolean queueNewWork(VillageRecord vil, long now) {
        UUID resident = pickResident(vil, now);
        if (resident != null) {
            tasks.add(new SiteSearchTask(vil, resident));
            return true;
        }
        boolean anyActive = false;
        for (Project p : data.projectsOf(vil.id)) {
            anyActive |= p.active();
        }
        if (!vil.hasBell && !anyActive) {
            return createBellProject(vil, now);
        }
        return false;
    }

    private boolean createBellProject(VillageRecord vil, long now) {
        for (int r = 0; r <= 6; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                        continue;
                    }
                    int x = vil.center.getX() + dx;
                    int z = vil.center.getZ() + dz;
                    int g = SitePlanner.groundY(world, x, z);
                    if (g == Integer.MIN_VALUE) {
                        continue;
                    }
                    Project p = new Project(UUID.randomUUID());
                    p.villageId = vil.id;
                    p.kind = Project.Kind.BELL;
                    p.origin = new BlockPos(x, g, z);
                    p.templateId = "villageexpansion:bell";
                    p.sizeX = 1;
                    p.sizeY = 2;
                    p.sizeZ = 1;
                    p.biome = BiomeResolver.biomeId(world, p.origin);
                    claim(p, now);
                    data.put(p);
                    ModConfig.LOG.info("Projeto do sino criado em {}", p.origin);
                    return true;
                }
            }
        }
        lastError = "sem terreno para o sino";
        return false;
    }

    private UUID pickResident(VillageRecord vil, long now) {
        Box box = new Box(vil.center).expand(ModConfig.maxVillageRadius);
        List<VillagerEntity> vs = world.getEntitiesByClass(VillagerEntity.class, box, e -> e.isAlive() && !e.isBaby());
        vs.sort(Comparator.comparingDouble((VillagerEntity e) -> e == v ? -1 : e.squaredDistanceTo(Vec3d.ofCenter(vil.center))));
        List<Project> projects = data.projectsOf(vil.id);
        for (VillagerEntity e : vs) {
            if (e.getBrain().hasMemoryModule(MemoryModuleType.HOME)) {
                continue;
            }
            boolean pending = false;
            for (Project p : projects) {
                if (e.getUuid().equals(p.resident)
                        && (p.active() || (p.status == Project.Status.COMPLETED && now - p.completedAt < 12000))) {
                    pending = true;
                    break;
                }
            }
            if (!pending) {
                return e.getUuid();
            }
        }
        return null;
    }

    private void completeProject(long now) {
        Project p = project;
        p.status = Project.Status.COMPLETED;
        p.completedAt = now;
        if (p.kind == Project.Kind.BELL) {
            VillageRecord vil = data.village(p.villageId);
            if (vil != null) {
                vil.hasBell = true;
            }
        }
        ModConfig.LOG.info("Projeto {} ({}) concluído com {} blocos ignorados", p.id, p.kind, p.skipped.cardinality());
        leaveSite(p);
        releaseProject();
        setState(BuilderState.COMPLETED);
        nextDecision = now + 20;
        recoveries = 0;
        repeat.reset();
        data.markDirty();
    }

    private void leaveSite(Project p) {
        if (elevated || v.getY() > p.origin.getY() + 3) {
            int x = p.origin.getX() - 2;
            int z = p.origin.getZ() - 2;
            int g = SitePlanner.groundY(world, x, z);
            if (g != Integer.MIN_VALUE) {
                v.requestTeleport(x + 0.5, g + 1, z + 0.5);
            }
        }
        elevated = false;
    }

    // ------------------------------------------------------------------ estoque / inventário

    int stockCount(String id) {
        return rec.stock.getOrDefault(id, 0);
    }

    private Item itemOf(String id) {
        Identifier i = Identifier.tryParse(id);
        return i == null ? net.minecraft.item.Items.AIR : Registries.ITEM.get(i);
    }

    void addStock(String id, int n) {
        int room = Math.max(0, ModConfig.stockCapacity - rec.stockTotal());
        int keep = Math.min(n, room);
        if (keep > 0) {
            rec.stock.merge(id, keep, Integer::sum);
        }
        if (keep < n) { // inventário cheio: preserva o item largando no chão
            Item it = itemOf(id);
            int left = n - keep;
            while (left > 0 && it != net.minecraft.item.Items.AIR) {
                int t = Math.min(left, it.getMaxCount());
                v.dropStack(new ItemStack(it, t));
                left -= t;
            }
        }
        data.markDirty();
    }

    void receive(String id, int n) {
        Item it = itemOf(id);
        if (it == net.minecraft.item.Items.AIR) {
            return;
        }
        if (Tools.spec(new ItemStack(it)).isPresent()) {
            for (int i = 0; i < n; i++) {
                Tools.give(v, new ItemStack(it));
            }
        } else {
            addStock(id, n);
        }
        progress();
    }

    private int beltCount(String id) {
        int n = 0;
        if (Tools.idOf(v.getMainHandStack()).equals(id)) {
            n += v.getMainHandStack().getCount();
        }
        if (Tools.idOf(v.getOffHandStack()).equals(id)) {
            n += v.getOffHandStack().getCount();
        }
        for (int i = 0; i < v.getInventory().size(); i++) {
            ItemStack s = v.getInventory().getStack(i);
            if (!s.isEmpty() && Tools.idOf(s).equals(id)) {
                n += s.getCount();
            }
        }
        return n;
    }

    int available(String id) {
        return stockCount(id) + beltCount(id);
    }

    boolean consume(String id, int n) {
        if (available(id) < n) {
            return false;
        }
        int fromStock = Math.min(n, stockCount(id));
        if (fromStock > 0) {
            int left = stockCount(id) - fromStock;
            if (left <= 0) {
                rec.stock.remove(id);
            } else {
                rec.stock.put(id, left);
            }
        }
        int rest = n - fromStock;
        if (rest > 0) {
            for (ItemStack s : new ItemStack[]{v.getMainHandStack(), v.getOffHandStack()}) {
                if (rest > 0 && !s.isEmpty() && Tools.idOf(s).equals(id)) {
                    int t = Math.min(rest, s.getCount());
                    s.decrement(t);
                    rest -= t;
                }
            }
            for (int i = 0; i < v.getInventory().size() && rest > 0; i++) {
                ItemStack s = v.getInventory().getStack(i);
                if (!s.isEmpty() && Tools.idOf(s).equals(id)) {
                    int t = Math.min(rest, s.getCount());
                    s.decrement(t);
                    rest -= t;
                }
            }
        }
        data.markDirty();
        return true;
    }

    private Map<String, Integer> invView() {
        Map<String, Integer> m = new HashMap<>(rec.stock);
        List<ItemStack> all = new ArrayList<>();
        all.add(v.getMainHandStack());
        all.add(v.getOffHandStack());
        for (int i = 0; i < v.getInventory().size(); i++) {
            all.add(v.getInventory().getStack(i));
        }
        for (ItemStack s : all) {
            if (!s.isEmpty()) {
                m.merge(Tools.idOf(s), s.getCount(), Integer::sum);
            }
        }
        return m;
    }

    void equipForBlock(BlockState s) {
        ToolFamily fam = Sources.familyOf(s);
        if (fam == null) {
            return;
        }
        int level = s.isToolRequired() ? Sources.levelOf(s) : 0;
        int loc = Tools.findBest(v, fam, level);
        if (loc != Integer.MIN_VALUE && loc != Tools.MAIN) {
            Tools.equip(v, loc);
            progress();
        }
    }

    void onToolBroken() {
        lastError = "ferramenta quebrou";
        progress();
    }

    // ------------------------------------------------------------------ planejamento

    private void markInfeasible(String item, String why) {
        infeasibleCount.merge(item, 1, Integer::sum);
        infeasibleUntil.put(item, world.getTime() + 600);
        lastError = "indisponível: " + item + " (" + why + ")";
        rec.lastError = lastError;
    }

    private boolean isInfeasible(String item, long now) {
        return infeasibleUntil.getOrDefault(item, 0L) > now;
    }

    private Set<Station> stationsNearby(long now) {
        if (stationCache == null || now - stationScanAt > 100) {
            stationCache = EnumSet.noneOf(Station.class);
            if (findStation(Blocks.CRAFTING_TABLE, 12) != null) {
                stationCache.add(Station.CRAFTING_TABLE);
            }
            if (findStation(Blocks.FURNACE, 12) != null) {
                stationCache.add(Station.FURNACE);
            }
            stationScanAt = now;
        }
        return stationCache;
    }

    private Set<String> professionsNearby(long now) {
        if (professionCache == null || now - professionScanAt > 100) {
            professionCache = VillagerSupply.nearbyProfessions(world, v, 48);
            professionScanAt = now;
        }
        return professionCache;
    }

    BlockPos findStation(Block b, int r) {
        BlockPos c = v.getBlockPos();
        BlockPos best = null;
        double bd = Double.MAX_VALUE;
        for (BlockPos p : BlockPos.iterate(c.add(-r, -4, -r), c.add(r, 4, r))) {
            if (world.getBlockState(p).isOf(b)) {
                double d = p.getSquaredDistance(c);
                if (d < bd) {
                    bd = d;
                    best = p.toImmutable();
                }
            }
        }
        return best;
    }

    /** Quais blocos existem por perto (amostragem grossa, cache de 1 min): prefere materiais do local. */
    private Set<Block> nearbyBlocks(long now) {
        if (nearbyCache == null || now - nearbyAt > 1200) {
            Set<Block> set = new HashSet<>();
            BlockPos c = v.getBlockPos();
            int bottom = world.getBottomY();
            for (int dx = -64; dx <= 64; dx += 6) {
                for (int dz = -64; dz <= 64; dz += 6) {
                    int x = c.getX() + dx;
                    int z = c.getZ() + dz;
                    if (!world.getChunkManager().isChunkLoaded(x >> 4, z >> 4)) {
                        continue;
                    }
                    int surface = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
                    for (int y = Math.max(bottom, surface - 8); y <= surface + 14; y++) {
                        set.add(world.getBlockState(new BlockPos(x, y, z)).getBlock());
                    }
                }
            }
            nearbyCache = set;
            nearbyAt = now;
        }
        return nearbyCache;
    }

    private boolean sourceNearby(String item, long now) {
        if (Sources.WOOL.equals(item)) {
            return true;
        }
        Set<Block> set = nearbyBlocks(now);
        for (Block b : Sources.blocks(item)) {
            if (set.contains(b)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Portão de materiais: a obra só começa com TUDO em mãos (nada de paredes soltas ou tábuas flutuando).
     * Devolve um item que falta e pode ser adquirido; itens sem solução repetida são ignorados
     * (junto com suas metades dependentes); itens em espera aumentam gateUnavail.
     */
    private String gateShortage(long now) {
        Map<String, Integer> need = new LinkedHashMap<>();
        for (int i = 0; i < bp.size(); i++) {
            if (project.done.get(i) || project.skipped.get(i)) {
                continue;
            }
            String it = bp.entries.get(i).item();
            if (it != null) {
                need.merge(it, 1, Integer::sum);
            }
        }
        gateUnavail = 0;
        String lack = null;
        for (Map.Entry<String, Integer> e : need.entrySet()) {
            String item = e.getKey();
            if (available(item) >= e.getValue()) {
                continue;
            }
            if (infeasibleCount.getOrDefault(item, 0) >= 3) {
                skipItem(item);
            } else if (isInfeasible(item, now)) {
                gateUnavail++;
            } else if (lack == null) {
                lack = item;
            }
        }
        return lack;
    }

    private void skipItem(String item) {
        for (int i = 0; i < bp.size(); i++) {
            if (!project.done.get(i) && !project.skipped.get(i) && item.equals(bp.entries.get(i).item())) {
                project.skipped.set(i);
                int d = bp.dependentOf(i);
                if (d >= 0) {
                    project.skipped.set(d);
                }
            }
        }
        lastError = "material indisponível, blocos ignorados: " + item;
        data.markDirty();
    }

    private String planFailure = "";
    private final Map<String, Long> supplyBlockedUntil = new HashMap<>();

    private void planAcquire(String item, long now) {
        lastPlanItem = item;
        int need = bp.remainingNeed(project, item);
        int batch = Math.max(1, Math.min(64, need - available(item)));
        List<Task> ts = buildPlan(item, batch, false, now);
        if (ts == null) {
            // sem plano (ou plano vazio com material ainda faltando): marca e evita laço de replanejamento
            markInfeasible(item, planFailure);
            tasks.add(new PlaceTask());
            return;
        }
        tasks.addAll(ts);
        tasks.add(new PlaceTask());
    }

    /** O que a obra atual ainda precisa (item -> quantidade), para a mina não roubar material da casa. */
    private Map<String, Integer> remainingNeeds() {
        Map<String, Integer> need = new HashMap<>();
        if (project == null || bp == null) {
            return need;
        }
        for (int i = 0; i < bp.size(); i++) {
            if (project.done.get(i) || project.skipped.get(i)) {
                continue;
            }
            String it = bp.entries.get(i).item();
            if (it != null) {
                need.merge(it, 1, Integer::sum);
            }
        }
        return need;
    }

    /**
     * Monta as tarefas (ferramentas opcionais + passos do plano) para obter {@code batch} unidades de {@code item};
     * null se for inviável (o motivo fica em planFailure). {@code soft} = suprimento opcional da mina: não conta o
     * estoque reservado para a casa e nunca depende de itens que só existem no subsolo.
     */
    private List<Task> buildPlan(String item, int batch, boolean soft, long now) {
        String wood = project != null ? project.wood : null;
        WorldOracle oracle = new WorldOracle(BuilderManager.INDEX, wood, stationsNearby(now),
                professionsNearby(now), it -> isInfeasible(it, now) || (soft && Sources.mineFirst(it)),
                it -> sourceNearby(it, now));
        Map<String, Integer> inv = invView();
        if (soft) {
            remainingNeeds().forEach((k, n) -> inv.computeIfPresent(k, (kk, have) -> Math.max(0, have - n)));
        }
        Map<ToolFamily, Integer> lv = new HashMap<>(Tools.levels(v));
        Plan plan = RecipePlanner.plan(oracle, item, batch, inv, lv, null);
        if (!plan.ok() || plan.steps().isEmpty()) {
            planFailure = plan.ok() ? "plano vazio" : plan.reason();
            return null;
        }
        // ferramentas opcionais (machado/pá) só se puderem ser fabricadas apenas com o que já há no estoque
        List<Task> pre = new ArrayList<>();
        Set<ToolFamily> fams = EnumSet.noneOf(ToolFamily.class);
        for (PlanStep s : plan.steps()) {
            if (s.kind() == PlanStep.Kind.GATHER) {
                Sources.info(s.item()).ifPresent(g -> {
                    if (g.kind() == GatherInfo.Kind.BLOCK && g.family() != null && !g.toolRequired()
                            && g.family() != ToolFamily.HOE) {
                        fams.add(g.family());
                    }
                });
            }
        }
        Map<String, Integer> inv2 = new HashMap<>(inv);
        Map<ToolFamily, Integer> lv2 = new HashMap<>(lv);
        for (ToolFamily fam : fams) {
            if (lv2.getOrDefault(fam, -1) >= 0) {
                continue;
            }
            String toolItem = ToolRules.ladder(fam, 0).get(0);
            Plan tp = RecipePlanner.plan(oracle, toolItem, 1, inv2, lv2, null);
            boolean craftOnly = tp.ok() && !tp.steps().isEmpty() && tp.steps().stream()
                    .allMatch(s -> s.kind() == PlanStep.Kind.CRAFT);
            if (craftOnly) {
                for (PlanStep s : tp.steps()) {
                    s.inputs().forEach((k, n) -> inv2.merge(k, -n, Integer::sum));
                    inv2.merge(s.item(), s.count(), Integer::sum);
                    pre.add(taskFor(s));
                }
                lv2.put(fam, 0);
            }
        }
        List<PlanStep> steps = plan.steps();
        if (!pre.isEmpty()) {
            Plan again = RecipePlanner.plan(oracle, item, batch, inv2, lv2, null);
            if (again.ok()) {
                steps = again.steps();
            } else {
                pre.clear();
            }
        }
        if (!soft) {
            rec.planDump.clear();
            for (PlanStep s : steps) {
                rec.planDump.add(s.toString());
            }
            data.markDirty();
        }
        List<Task> out = new ArrayList<>(pre);
        for (PlanStep s : steps) {
            out.add(taskFor(s));
        }
        if (soft) {
            for (Task t : out) {
                if (t instanceof GatherTask g) {
                    g.surfaceOnly = true;
                }
            }
        }
        return out;
    }

    /** Tochas, cercas e tábuas para a mina (opcionais: se não der para obtê-los, a mina segue sem eles). */
    List<Task> planSupply(long now) {
        List<Task> out = new ArrayList<>();
        String wood = project != null && project.wood != null ? project.wood : "oak";
        String[][] wants = {
                {"minecraft:torch", "16", "8"},
                {"minecraft:" + wood + "_fence", "12", "6"},
                {"minecraft:" + wood + "_planks", "9", "4"}};
        for (String[] w : wants) {
            String id = w[0];
            int target = Integer.parseInt(w[1]);
            int low = Integer.parseInt(w[2]);
            if (MineWork.spare(this, id) >= low || supplyBlockedUntil.getOrDefault(id, 0L) > now) {
                continue;
            }
            int batch = target - Math.max(0, MineWork.spare(this, id));
            if (batch <= 0) {
                continue;
            }
            List<Task> ts = buildPlan(id, batch, true, now);
            if (ts == null) {
                supplyBlockedUntil.put(id, now + 6000);
                continue;
            }
            out.addAll(ts);
        }
        return out;
    }

    void pushFront(List<Task> list) {
        for (int i = list.size() - 1; i >= 0; i--) {
            tasks.addFirst(list.get(i));
        }
    }

    void pushFront(Task t) {
        tasks.addFirst(t);
    }

    private Task taskFor(PlanStep s) {
        switch (s.kind()) {
            case GATHER:
                return new GatherTask(s.item(), s.count());
            case FETCH:
                return new FetchTask(s);
            default:
                return new CraftTask(s);
        }
    }

    private boolean recoverTempStation() {
        if (rec.tempStation == null) {
            return false;
        }
        BlockPos p = rec.tempStation;
        if (!world.getChunkManager().isChunkLoaded(p.getX() >> 4, p.getZ() >> 4)) {
            return false;
        }
        Identifier id = Identifier.tryParse(rec.tempStationBlock);
        if (id != null && Registries.BLOCK.containsId(id)) {
            Block b = Registries.BLOCK.get(id);
            if (world.getBlockState(p).isOf(b)) {
                world.breakBlock(p, false, v);
                addStock(Registries.ITEM.getId(b.asItem()).toString(), 1);
            }
        }
        rec.tempStation = null;
        data.markDirty();
        return true;
    }

    // ------------------------------------------------------------------ mina e deslocamentos longos

    VillageRecord villageNow() {
        return villageFor();
    }

    /** O construtor está dentro da mina da vila (abaixo da entrada e perto de uma coluna escavada)? */
    boolean insideMine() {
        VillageRecord vil = data.village(rec.villageId);
        if (vil == null) {
            return false;
        }
        MineRecord m = data.mineOf(vil.id);
        if (m == null || v.getY() >= m.entrance.getY() - 2) {
            return false;
        }
        return MineRoute.locate(m, v.getBlockPos(), 4) != null;
    }

    /** Ponto de chão (pés) perto de (x,z), ou null se o chunk não está carregado ou só há água/obstáculo. */
    BlockPos groundPoint(int x, int z) {
        for (int r = 0; r <= 3; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                        continue;
                    }
                    int px = x + dx;
                    int pz = z + dz;
                    if (!world.getChunkManager().isChunkLoaded(px >> 4, pz >> 4)) {
                        continue;
                    }
                    BlockPos p = new BlockPos(px, world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, px, pz), pz);
                    if (Stand.standable(world, p)) {
                        return p;
                    }
                }
            }
        }
        return null;
    }

    /** Pontos de passagem na superfície (a cada ~18 blocos) até o destino: o pathfinding vanilla é confiável em trechos curtos. */
    List<BlockPos> surfacePoints(BlockPos from, BlockPos to) {
        List<BlockPos> out = new ArrayList<>();
        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        int n = (int) Math.ceil(Math.hypot(dx, dz) / 18.0);
        for (int i = 1; i < n; i++) {
            BlockPos g = groundPoint(from.getX() + (int) Math.round(dx * i / n), from.getZ() + (int) Math.round(dz * i / n));
            if (g != null) {
                out.add(g);
            }
        }
        out.add(to);
        return out;
    }

    /**
     * Sem a madeira do bioma da casa por perto: adota a madeira mais comum das árvores ao redor
     * (os biomas vizinhos), desde que a casa ainda não tenha nenhum bloco colocado.
     */
    boolean switchWood(List<int[]> centres) {
        if (project == null || project.kind != Project.Kind.HOUSE || project.wood == null || bp == null
                || project.done.cardinality() > 0) {
            return false;
        }
        VillageRecord vil = villageFor();
        int r = ModConfig.surfaceSearchRadius;
        Map<String, Integer> count = new HashMap<>();
        for (int[] c : centres) {
            for (int dx = -r; dx <= r; dx += 2) {
                for (int dz = -r; dz <= r; dz += 2) {
                    if (dx * dx + dz * dz > r * r) {
                        continue;
                    }
                    int x = c[0] + dx;
                    int z = c[1] + dz;
                    if (!world.getChunkManager().isChunkLoaded(x >> 4, z >> 4)
                            || SearchHops.inZone(vil.center.getX(), vil.center.getZ(), x, z, ModConfig.villageRadius)) {
                        continue;
                    }
                    BlockPos t = new BlockPos(x, world.getTopY(Heightmap.Type.MOTION_BLOCKING, x, z) - 1, z);
                    BlockState st = world.getBlockState(t);
                    String path = Registries.BLOCK.getId(st.getBlock()).getPath();
                    String name = null;
                    if (st.isIn(BlockTags.LEAVES) && path.endsWith("_leaves")) {
                        name = path.substring(0, path.length() - 7);
                    } else if (st.isIn(BlockTags.LOGS) && path.endsWith("_log")) {
                        name = path.substring(0, path.length() - 4);
                    }
                    if (name != null && BiomePalette.WOODS.contains(name)) {
                        count.merge(name, 1, Integer::sum);
                    }
                }
            }
        }
        String best = null;
        int bn = 0;
        for (Map.Entry<String, Integer> e : count.entrySet()) {
            if (e.getValue() > bn) {
                bn = e.getValue();
                best = e.getKey();
            }
        }
        if (best == null || bn < 4 || best.equals(project.wood)) {
            return false;
        }
        ModConfig.LOG.info("Sem madeira {} por perto: projeto {} passa a usar {}", project.wood, project.id, best);
        project.wood = best;
        project.woodLocked = true;
        bp = Blueprint.forProject(world, project);
        data.markDirty();
        lastError = "madeira trocada para " + best + " (a do bioma não foi encontrada por perto)";
        return true;
    }

    // ------------------------------------------------------------------ tarefas

    /** Procura terreno adequado (em lotes pequenos) e cria o projeto da casa. */
    final class SiteSearchTask extends Task {
        final VillageRecord vil;
        final UUID resident;
        int cursor;

        SiteSearchTask(VillageRecord vil, UUID resident) {
            this.vil = vil;
            this.resident = resident;
        }

        @Override
        BuilderState state() {
            return BuilderState.PLANNING;
        }

        @Override
        void start() {
            goalText = "terreno para casa";
            targetText = resident.toString().substring(0, 8);
        }

        @Override
        Result tick() {
            long now = world.getTime();
            long seed = vil.id.getLeastSignificantBits();
            List<Project> existing = data.projectsOf(vil.id);
            setState(BuilderState.PLANNING);
            for (int budget = 0; budget < 3; budget++) {
                if (cursor > 220) {
                    lastError = "sem terreno adequado";
                    return Result.FAILED;
                }
                int idx = cursor++;
                int ringRadius = 9 + (1 + idx / 8) * 7;
                if (ringRadius > ModConfig.villageRadius - 6) {
                    lastError = "sem terreno livre dentro do raio da vila (" + ModConfig.villageRadius + ")";
                    return Result.FAILED;
                }
                BlockPos c = SitePlanner.candidate(vil.center, idx, seed);
                int g = SitePlanner.groundY(world, c.getX(), c.getZ());
                if (g == Integer.MIN_VALUE) {
                    continue;
                }
                BlockPos cc = new BlockPos(c.getX(), g, c.getZ());
                BiomePalette.Entry pal = BiomeResolver.palette(world, cc);
                int rot = (int) ((seed + idx) & 3);
                String tpl = HouseTemplates.pick(world, pal.style(), rot, pal.wood(), seed + idx);
                if (tpl == null) {
                    continue;
                }
                Blueprint b0 = Blueprint.load(world, tpl, rot, pal.wood());
                if (b0 == null) {
                    continue;
                }
                BlockPos origin = SitePlanner.evaluate(world, cc, b0, existing);
                if (origin == null) {
                    continue;
                }
                Project p = new Project(UUID.randomUUID());
                p.villageId = vil.id;
                p.kind = Project.Kind.HOUSE;
                p.origin = origin;
                p.rotation = rot;
                p.templateId = tpl;
                p.biome = BiomeResolver.biomeId(world, origin);
                p.style = pal.style();
                p.wood = pal.wood();
                p.sizeX = b0.sizeX;
                p.sizeY = b0.sizeY;
                p.sizeZ = b0.sizeZ;
                p.resident = resident;
                claim(p, now);
                data.put(p);
                ModConfig.LOG.info("Projeto de casa {} em {} (template {}, madeira {}, residente {})",
                        p.id, origin, tpl, p.wood, resident);
                return Result.DONE;
            }
            progress();
            return Result.RUNNING;
        }
    }

    /**
     * Coleta um item do mundo. Na superfície: busca num raio (padrão 30) ao redor de onde o construtor está, ignorando
     * a zona da vila; se não achar, anda um diâmetro em linha reta e busca de novo. Minerais difíceis (ou que a
     * superfície não tem) vêm da mina compartilhada da vila.
     */
    final class GatherTask extends Task {
        final String item;
        final int count;
        int goal;
        ResourceFinder finder;
        MineSession mine;
        MineGather mg;
        BlockPos lastFound;
        boolean needsTool;
        /** Suprimentos opcionais: nunca entram na mina. */
        boolean surfaceOnly;
        boolean supplied;
        final Set<Long> rejected = new HashSet<>();
        SheepEntity sheep;
        // busca na superfície
        int cx;
        int cz;
        boolean centered;
        int hops;
        final List<int[]> searched = new ArrayList<>();
        Walker hopWalk;
        int[] hopTarget;

        GatherTask(String item, int count) {
            this.item = item;
            this.count = count;
        }

        @Override
        BuilderState state() {
            return state;
        }

        @Override
        void start() {
            goal = stockCount(item) + count;
            goalText = shortId(item) + " x" + count;
            targetText = shortId(item);
        }

        @Override
        void abort() {
            if (mine != null) {
                mine.cleanup();
                BuilderManager.leases(world).release(Long.toString(mine.target.asLong()), rec.id);
            }
            if (mg != null) {
                mg.abort();
            }
        }

        @Override
        Result tick() {
            if (stockCount(item) >= goal) {
                if (insideMine()) {
                    pushFront(new ExitMineTask());
                    return Result.RUNNING;
                }
                return Result.DONE;
            }
            Optional<GatherInfo> info = Sources.info(item);
            if (info.isEmpty()) {
                lastError = "não é coletável: " + item;
                return Result.FAILED;
            }
            long now = world.getTime();
            if (mg != null) {
                return tickMine(now);
            }
            if (hopWalk != null) {
                return tickHop(now);
            }
            if (info.get().kind() == GatherInfo.Kind.SHEEP) {
                return tickSheep(now);
            }
            if (Sources.mineFirst(item) && mine == null) {
                if (surfaceOnly || !ModConfig.mineEnabled) {
                    markInfeasible(item, "só existe no subsolo");
                    lastError = "só existe no subsolo: " + shortId(item);
                    return Result.FAILED;
                }
                return startMine(now);
            }
            return tickSurface(now);
        }

        // ---------------------------------------------------------------- mina

        private Result startMine(long now) {
            if (!supplied) {
                supplied = true;
                List<Task> sup = planSupply(now);
                if (!sup.isEmpty()) {
                    pushFront(sup);
                    return Result.RUNNING;
                }
            }
            mg = new MineGather(BuilderController.this, item, new HashSet<>(Sources.blocks(item)), rejected);
            return Result.RUNNING;
        }

        private Result tickMine(long now) {
            MineGather.Result r = mg.tick(now);
            if (!mg.statusText.isEmpty()) {
                targetText = mg.statusText;
            }
            if (r == MineGather.Result.RUNNING) {
                return Result.RUNNING;
            }
            needsTool = mg.needsTool;
            lastError = mg.failReason;
            if (!mg.needsTool && !mg.transientFail) {
                markInfeasible(item, mg.failReason);
            }
            mg = null;
            return Result.FAILED;
        }

        // ---------------------------------------------------------------- superfície

        private Result tickSurface(long now) {
            VillageRecord vil = villageFor();
            double vx = vil.center.getX();
            double vz = vil.center.getZ();
            int radius = ModConfig.surfaceSearchRadius;
            int zone = ModConfig.villageRadius;
            if (mine == null) {
                setState(BuilderState.SEARCHING_RESOURCE);
                if (!centered) {
                    cx = v.getBlockX();
                    cz = v.getBlockZ();
                    searched.add(new int[]{cx, cz});
                    centered = true;
                }
                if (finder == null) {
                    int ox = lastFound != null ? lastFound.getX() : cx;
                    int oz = lastFound != null ? lastFound.getZ() : cz;
                    if (SearchHops.fullyInside(vx, vz, ox, oz, radius, zone)) {
                        return nextArea(vil, now);
                    }
                    if (!world.getChunkManager().isChunkLoaded(ox >> 4, oz >> 4)) {
                        return nextArea(vil, now);
                    }
                    int oy = lastFound != null ? lastFound.getY()
                            : world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, ox, oz);
                    Set<Block> blocks = new HashSet<>(Sources.blocks(item));
                    finder = new ResourceFinder(world, blocks, new BlockPos(ox, oy, oz), radius, rejected,
                            p -> !BuilderManager.leases(world).isHeldByOther(Long.toString(p.asLong()), rec.id, world.getTime())
                                    && Natural.isNatural(world, p, world.getBlockState(p), data.projects()),
                            (x, z) -> !SearchHops.inZone(vx, vz, x, z, zone));
                }
                ResourceFinder.Found f = finder.tick(v, ModConfig.scanColumnsPerTick, 2);
                if (f != null) {
                    BuilderManager.leases(world).tryAcquire(Long.toString(f.target().asLong()), rec.id, now, 600);
                    mine = new MineSession(BuilderController.this, f.target(), world.getBlockState(f.target()).getBlock(), true);
                    lastFound = f.target();
                    finder = null;
                    progress();
                    return Result.RUNNING;
                }
                if (finder.exhausted()) {
                    finder = null;
                    if (lastFound != null) {
                        cx = lastFound.getX();
                        cz = lastFound.getZ();
                        searched.add(new int[]{cx, cz});
                        lastFound = null;
                    }
                    return nextArea(vil, now);
                }
                progress();
                return Result.RUNNING;
            }
            MineSession.Result r = mine.tick();
            targetText = shortId(item) + (mine.percent() > 0 ? " (" + (int) mine.percent() + "%)" : "");
            if (r == MineSession.Result.RUNNING) {
                return Result.RUNNING;
            }
            BuilderManager.leases(world).release(Long.toString(mine.target.asLong()), rec.id);
            if (r == MineSession.Result.DONE) {
                mine = null;
                return Result.RUNNING;
            }
            if (mine.needsTool) {
                needsTool = true;
                lastError = mine.failReason;
                return Result.FAILED;
            }
            rejected.add(mine.target.asLong());
            mine = null;
            return Result.RUNNING;
        }

        /**
         * A área atual não tem o recurso: anda um diâmetro em linha reta e recomeça; esgotados os saltos, tenta a madeira
         * dos biomas vizinhos, depois a mina (se o item for mineral) e por fim desiste.
         */
        private Result nextArea(VillageRecord vil, long now) {
            int radius = ModConfig.surfaceSearchRadius;
            boolean viaMine = Sources.minable(item) && ModConfig.mineEnabled && !surfaceOnly;
            int maxHops = viaMine ? Math.min(ModConfig.surfaceMaxHops, 2) : ModConfig.surfaceMaxHops;
            while (hops < maxHops) {
                int[] nx = SearchHops.next(vil.center.getX(), vil.center.getZ(), cx, cz, searched, 2 * radius, radius,
                        ModConfig.villageRadius, ModConfig.surfaceMaxDistance);
                if (nx == null) {
                    break;
                }
                BlockPos g = groundPoint(nx[0], nx[1]);
                if (g == null) {
                    searched.add(nx); // chunk não carregado ou água: tenta outra direção
                    hops++;
                    continue;
                }
                hopTarget = nx;
                hopWalk = new Walker(surfacePoints(v.getBlockPos(), g), false);
                progress();
                return Result.RUNNING;
            }
            if (Sources.blocks(item).stream().anyMatch(b -> Registries.BLOCK.getId(b).getPath().endsWith("_log"))
                    && switchWood(searched)) {
                return Result.FAILED; // replaneja com a nova madeira
            }
            if (viaMine) {
                return startMine(now);
            }
            markInfeasible(item, "nenhum recurso fora da vila");
            lastError = "nenhum recurso fora da zona da vila: " + shortId(item);
            return Result.FAILED;
        }

        private Result tickHop(long now) {
            setState(BuilderState.TRAVELING_TO_RESOURCE);
            targetText = "nova área de busca";
            Walker.Status st = hopWalk.tick(BuilderController.this, now, 2.5);
            if (st == Walker.Status.RUNNING) {
                return Result.RUNNING;
            }
            hopWalk = null;
            searched.add(hopTarget);
            hops++;
            if (st == Walker.Status.ARRIVED) {
                cx = hopTarget[0];
                cz = hopTarget[1];
                finder = null;
                lastFound = null;
                sheep = null;
            }
            hopTarget = null;
            return Result.RUNNING;
        }

        // ---------------------------------------------------------------- lã

        private Result tickSheep(long now) {
            if (sheep == null || !sheep.isAlive() || sheep.isSheared()) {
                setState(BuilderState.SEARCHING_RESOURCE);
                if (!centered) {
                    cx = v.getBlockX();
                    cz = v.getBlockZ();
                    searched.add(new int[]{cx, cz});
                    centered = true;
                }
                int r = ModConfig.surfaceSearchRadius;
                // ovelhas de criadouros da vila valem normalmente: não há filtro de zona aqui
                List<SheepEntity> l = world.getEntitiesByClass(SheepEntity.class,
                        new Box(cx - r, v.getY() - 40, cz - r, cx + r, v.getY() + 40, cz + r),
                        s -> s.isAlive() && !s.isSheared() && !s.isBaby() && s.getColor() == DyeColor.WHITE);
                if (l.isEmpty()) {
                    return nextArea(villageFor(), now);
                }
                l.sort(Comparator.comparingDouble(s -> s.squaredDistanceTo(v)));
                sheep = l.get(0);
            }
            if (v.squaredDistanceTo(sheep) > 6.25) {
                setState(BuilderState.TRAVELING_TO_RESOURCE);
                nav.go(sheep.getBlockPos(), 2.0, now);
                return Result.RUNNING;
            }
            nav.clear();
            setState(BuilderState.GATHERING_RESOURCE);
            sheep.setSheared(true);
            receive(item, 1 + world.random.nextInt(3));
            v.swingHand(Hand.MAIN_HAND);
            sheep = null;
            return Result.RUNNING;
        }
    }

    /** Sai da mina pela rota (sobe a árvore de trechos até a entrada) e vai para a superfície. */
    final class ExitMineTask extends Task {
        Walker walker;
        boolean built;

        @Override
        BuilderState state() {
            return BuilderState.EXITING_MINE;
        }

        @Override
        void start() {
            goalText = "sair da mina";
            targetText = "mina";
        }

        @Override
        Result tick() {
            long now = world.getTime();
            setState(BuilderState.EXITING_MINE);
            if (!built) {
                built = true;
                VillageRecord vil = data.village(rec.villageId);
                MineRecord m = vil == null ? null : data.mineOf(vil.id);
                if (m == null || m.segs.isEmpty()) {
                    return Result.DONE;
                }
                List<BlockPos> pts = new ArrayList<>();
                int[] loc = MineRoute.locate(m, v.getBlockPos(), 8);
                if (loc != null) {
                    pts.addAll(MineRoute.path(m, loc[0], loc[1], 0, 0));
                }
                int d = m.seg(0).dir();
                BlockPos out = groundPoint(m.entrance.getX() - MinePlan.DX[d] * 3, m.entrance.getZ() - MinePlan.DZ[d] * 3);
                pts.add(out != null ? out : m.entrance);
                walker = new Walker(pts, true);
            }
            Walker.Status st = walker.tick(BuilderController.this, now, 1.8);
            if (st == Walker.Status.FAILED) {
                lastError = "não consegue sair da mina";
                return Result.FAILED;
            }
            return st == Walker.Status.ARRIVED ? Result.DONE : Result.RUNNING;
        }
    }

    /** Pede o item a um Villager de profissão relacionada (sem custo). */
    final class FetchTask extends Task {
        final PlanStep step;
        VillagerEntity from;
        long retarget;

        FetchTask(PlanStep step) {
            this.step = step;
        }

        @Override
        BuilderState state() {
            return BuilderState.TRAVELING_TO_VILLAGER;
        }

        @Override
        void start() {
            goalText = shortId(step.item()) + " x" + step.count();
        }

        @Override
        Result tick() {
            long now = world.getTime();
            setState(BuilderState.TRAVELING_TO_VILLAGER);
            if (from == null || !from.isAlive()) {
                Optional<VillagerEntity> o = VillagerSupply.find(world, v, step.item(), 48);
                if (o.isEmpty()) {
                    lastError = "nenhum villager fornece " + shortId(step.item());
                    return Result.FAILED;
                }
                from = o.get();
            }
            targetText = VillagerSupply.professionOf(from);
            if (v.squaredDistanceTo(from) > 9) {
                if (now >= retarget) {
                    nav.go(from.getBlockPos(), 2.0, now);
                    retarget = now + 20;
                }
                return Result.RUNNING;
            }
            nav.clear();
            receive(step.item(), step.count());
            return Result.DONE;
        }
    }

    /** Fabrica/funde usando estação existente ou temporária (colocada, usada e recolhida). */
    final class CraftTask extends Task {
        final PlanStep step;
        int crafted;
        long nextAt;
        BlockPos stationPos;
        boolean temp;
        boolean ready;
        long leaseRenew;
        String leaseKey;

        CraftTask(PlanStep step) {
            this.step = step;
        }

        private Station station() {
            return step.recipe().station();
        }

        private Block stationBlock() {
            return station() == Station.FURNACE ? Blocks.FURNACE : Blocks.CRAFTING_TABLE;
        }

        @Override
        BuilderState state() {
            return station() == Station.NONE ? BuilderState.CRAFTING : BuilderState.USING_WORKSTATION;
        }

        @Override
        void start() {
            goalText = shortId(step.item()) + " x" + step.count();
            targetText = station() == Station.NONE ? "inventário" : shortId(Registries.BLOCK.getId(stationBlock()).toString());
        }

        @Override
        void abort() {
            cleanup();
        }

        private void cleanup() {
            if (temp && stationPos != null) {
                if (world.getBlockState(stationPos).isOf(stationBlock())) {
                    world.breakBlock(stationPos, false, v);
                    addStock(Registries.ITEM.getId(stationBlock().asItem()).toString(), 1);
                }
                rec.tempStation = null;
                data.markDirty();
                temp = false;
            }
            if (leaseKey != null) {
                BuilderManager.leases(world).release(leaseKey, rec.id);
                leaseKey = null;
            }
        }

        @Override
        Result tick() {
            long now = world.getTime();
            setState(state());
            for (Map.Entry<String, Integer> e : step.inputs().entrySet()) {
                if (available(e.getKey()) < e.getValue() && crafted < step.crafts() && !ready) {
                    lastError = "faltam ingredientes para " + shortId(step.item());
                    return Result.FAILED;
                }
            }
            if (station() != Station.NONE && !ready) {
                return prepareStation(now);
            }
            if (stationPos != null && v.squaredDistanceTo(Vec3d.ofCenter(stationPos)) > 25) {
                nav.go(stationPos, 2.5, now);
                return Result.RUNNING;
            }
            nav.clear();
            int per = station() == Station.FURNACE ? ModConfig.smeltTicksPerItem : ModConfig.craftTicksPerRecipe;
            if (nextAt == 0) {
                nextAt = now + per;
            }
            if (now >= nextAt) {
                crafted++;
                nextAt = now + per;
                v.swingHand(Hand.MAIN_HAND);
                progress();
            }
            if (leaseKey != null && now - leaseRenew > 100) {
                leaseRenew = now;
                BuilderManager.leases(world).renew(leaseKey, rec.id, now, 400);
            }
            if (crafted >= step.crafts()) {
                for (Map.Entry<String, Integer> e : step.inputs().entrySet()) {
                    if (!consume(e.getKey(), e.getValue())) {
                        cleanup();
                        lastError = "ingredientes sumiram: " + e.getKey();
                        return Result.FAILED;
                    }
                }
                receive(step.item(), step.count());
                cleanup();
                return Result.DONE;
            }
            return Result.RUNNING;
        }

        private Result prepareStation(long now) {
            setState(BuilderState.USING_WORKSTATION);
            if (stationPos == null) {
                BlockPos found = findStation(stationBlock(), 12);
                boolean furnace = station() == Station.FURNACE;
                if (found != null) {
                    String key = Long.toString(found.asLong());
                    if (!furnace || BuilderManager.leases(world).tryAcquire(key, rec.id, now, 400)) {
                        stationPos = found;
                        if (furnace) {
                            leaseKey = key;
                            leaseRenew = now;
                        }
                    }
                }
                if (stationPos == null) {
                    String itemId = Registries.ITEM.getId(stationBlock().asItem()).toString();
                    if (available(itemId) >= 1) {
                        if (!placeTemp(itemId)) {
                            lastError = "sem espaço para colocar a estação";
                            return Result.FAILED;
                        }
                    } else if (found != null) {
                        waitReason = "estação ocupada por outro construtor";
                        return Result.RUNNING;
                    } else {
                        lastError = "sem estação disponível";
                        return Result.FAILED;
                    }
                }
            }
            if (v.squaredDistanceTo(Vec3d.ofCenter(stationPos)) > 9) {
                nav.go(stationPos, 2.5, now);
                progress();
                return Result.RUNNING;
            }
            nav.clear();
            ready = true;
            return Result.RUNNING;
        }

        private boolean placeTemp(String itemId) {
            BlockPos base = v.getBlockPos();
            for (Direction d : Direction.Type.HORIZONTAL) {
                BlockPos p = base.offset(d);
                BlockPos below = p.down();
                if (world.getBlockState(p).isAir() && world.getBlockState(below).isSideSolidFullSquare(world, below, Direction.UP)
                        && world.canPlace(stationBlock().getDefaultState(), p, ShapeContext.absent())) {
                    if (!consume(itemId, 1)) {
                        return false;
                    }
                    world.setBlockState(p, stationBlock().getDefaultState(), Block.NOTIFY_ALL);
                    rec.tempStation = p.toImmutable();
                    rec.tempStationBlock = Registries.BLOCK.getId(stationBlock()).toString();
                    data.markDirty();
                    stationPos = p.toImmutable();
                    temp = true;
                    if (station() == Station.FURNACE) {
                        leaseKey = Long.toString(p.asLong());
                        BuilderManager.leases(world).tryAcquire(leaseKey, rec.id, world.getTime(), 400);
                    }
                    return true;
                }
            }
            return false;
        }
    }

    /** Coloca os blocos do projeto: pula o que falta material, adia o que ainda não tem suporte, escava obstáculos. */
    final class PlaceTask extends Task {
        int idx;
        int placed;
        int deferred;
        int unavail;
        boolean force;
        boolean gated;
        String firstLack;
        long nextPlaceAt;
        MineSession clearing;
        int clearingIdx = -1;
        BuilderState cur = BuilderState.PLACING_BLOCK;
        final Map<Integer, Integer> fails = new HashMap<>();
        final Set<Long> badStands = new HashSet<>();
        BlockPos curStand;
        int curStandFor = -1;
        long travelSince;
        boolean returned;
        Walker returnWalk;

        @Override
        BuilderState state() {
            return cur;
        }

        @Override
        void abort() {
            if (clearing != null) {
                clearing.cleanup();
            }
        }

        private void bump(int i) {
            int f = fails.merge(i, 1, Integer::sum);
            if (f >= 3) {
                project.skipped.set(i);
                lastError = "bloco inacessível ignorado (" + i + ")";
                data.markDirty();
            }
        }

        @Override
        Result tick() {
            if (project == null || bp == null) {
                return Result.DONE;
            }
            long now = world.getTime();
            setState(cur);
            if (!gated) {
                String lack = gateShortage(now);
                if (lack != null) {
                    lackItem = lack;
                    unavailable = 0;
                    afterPlace(now);
                    return Result.DONE;
                }
                if (gateUnavail > 0) {
                    lackItem = null;
                    unavailable = gateUnavail;
                    afterPlace(now);
                    return Result.DONE;
                }
                gated = true;
            }
            if (!returned) {
                Vec3d site = Vec3d.ofCenter(project.origin);
                if (v.squaredDistanceTo(site) > 40 * 40) {
                    if (returnWalk == null) {
                        BlockPos g = groundPoint(project.origin.getX() + project.sizeX / 2,
                                project.origin.getZ() + project.sizeZ / 2);
                        returnWalk = new Walker(surfacePoints(v.getBlockPos(), g != null ? g : project.origin), false);
                    }
                    cur = BuilderState.TRAVELING_TO_BUILD_SITE;
                    targetText = "obra";
                    Walker.Status ws = returnWalk.tick(BuilderController.this, now, 3.0);
                    if (ws == Walker.Status.RUNNING) {
                        return Result.RUNNING;
                    }
                }
                returned = true;
                returnWalk = null;
            }
            if (clearing != null) {
                cur = BuilderState.GATHERING_RESOURCE;
                MineSession.Result r = clearing.tick();
                if (r == MineSession.Result.RUNNING) {
                    return Result.RUNNING;
                }
                if (r == MineSession.Result.FAILED) {
                    lastError = clearing.failReason;
                    bump(clearingIdx);
                }
                clearing.cleanup();
                clearing = null;
                cur = BuilderState.PLACING_BLOCK;
                return Result.RUNNING;
            }
            if (now < nextPlaceAt) {
                return Result.RUNNING;
            }
            for (int guard = 0; guard < 300; guard++) {
                if (idx >= bp.size()) {
                    if (placed > 0) {
                        idx = 0;
                        placed = 0;
                        deferred = 0;
                        unavail = 0;
                        firstLack = null;
                        return Result.RUNNING;
                    }
                    if (deferred > 0 && !force) {
                        force = true;
                        idx = 0;
                        deferred = 0;
                        return Result.RUNNING;
                    }
                    lackItem = firstLack;
                    unavailable = unavail;
                    afterPlace(now);
                    return Result.DONE;
                }
                Blueprint.Entry e = bp.entries.get(idx);
                if (project.done.get(idx) || project.skipped.get(idx)) {
                    idx++;
                    continue;
                }
                int par = bp.parentOf(idx);
                if (par >= 0) {
                    // metade de cima da porta / cabeceira da cama: nunca sozinha
                    if (project.skipped.get(par)) {
                        project.skipped.set(idx);
                        data.markDirty();
                    }
                    if (!project.done.get(par) || project.skipped.get(idx)) {
                        idx++;
                        continue;
                    }
                }
                BlockPos pos = project.origin.add(e.rel());
                BlockState want = e.state();
                if (!world.getChunkManager().isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) {
                    idx++;
                    continue;
                }
                BlockState have = world.getBlockState(pos);
                if (have == want || (have.isAir() && want.isAir())) {
                    project.done.set(idx);
                    data.markDirty();
                    idx++;
                    continue;
                }
                String item = e.item();
                if (item != null) {
                    if (infeasibleCount.getOrDefault(item, 0) >= 3) {
                        project.skipped.set(idx);
                        data.markDirty();
                        idx++;
                        continue;
                    }
                    if (stockCount(item) < 1 && available(item) < 1) {
                        if (isInfeasible(item, now)) {
                            unavail++;
                        } else if (firstLack == null) {
                            firstLack = item;
                        }
                        idx++;
                        continue;
                    }
                }
                if (!force && !want.isAir() && !want.canPlaceAt(world, pos)) {
                    deferred++;
                    idx++;
                    continue;
                }
                boolean obstacle = !have.isAir() && !have.isReplaceable() && have.getFluidState().isEmpty();
                if (obstacle) {
                    clearing = new MineSession(BuilderController.this, pos, have.getBlock(), true);
                    clearingIdx = idx;
                    return Result.RUNNING;
                }
                if (!want.isAir() && !world.canPlace(want, pos, ShapeContext.absent())) {
                    if (v.getBoundingBox().intersects(new Box(pos))) {
                        badStands.add(v.getBlockPos().asLong());
                        curStand = null;
                        curStandFor = -1;
                        BlockPos st = findBuildStand(pos);
                        if (st != null) {
                            nav.go(st, 1.3, now);
                            cur = BuilderState.TRAVELING_TO_BUILD_SITE;
                            return Result.RUNNING;
                        }
                    }
                    deferred++;
                    idx++;
                    continue;
                }
                double reach = ModConfig.buildReach;
                if (v.getEyePos().squaredDistanceTo(Vec3d.ofCenter(pos)) > reach * reach) {
                    if (curStandFor != idx || curStand == null || badStands.contains(curStand.asLong())) {
                        curStand = findBuildStand(pos);
                        curStandFor = idx;
                        travelSince = now;
                        if (curStand == null) {
                            bump(idx);
                            idx++;
                            continue;
                        }
                    }
                    nav.go(curStand, 1.3, now);
                    cur = BuilderState.TRAVELING_TO_BUILD_SITE;
                    targetText = "obra";
                    boolean timedOut = now - travelSince > ModConfig.navTimeoutTicks;
                    if (timedOut || (nav.arrived(v) && now - travelSince > 20)) {
                        badStands.add(curStand.asLong());
                        curStand = null;
                        bump(idx);
                    }
                    return Result.RUNNING;
                }
                nav.clear();
                cur = BuilderState.PLACING_BLOCK;
                targetText = shortId(Registries.BLOCK.getId(want.getBlock()).toString());
                v.getLookControl().lookAt(Vec3d.ofCenter(pos));
                if (!world.setBlockState(pos, want, Block.NOTIFY_ALL)) {
                    bump(idx);
                    idx++;
                    continue;
                }
                if (item != null) {
                    consume(item, 1);
                }
                int dep = bp.dependentOf(idx);
                if (dep >= 0) {
                    Blueprint.Entry de = bp.entries.get(dep);
                    BlockPos dp = project.origin.add(de.rel());
                    if (world.getBlockState(dp) != de.state()) {
                        world.setBlockState(dp, de.state(), Block.NOTIFY_ALL);
                    }
                    project.done.set(dep);
                }
                world.playSound(null, pos, want.getSoundGroup().getPlaceSound(), SoundCategory.BLOCKS, 1.0f, 0.8f);
                v.swingHand(Hand.MAIN_HAND);
                project.done.set(idx);
                data.markDirty();
                placed++;
                idx++;
                progress();
                nextPlaceAt = now + ModConfig.placeIntervalTicks;
                return Result.RUNNING;
            }
            return Result.RUNNING;
        }

        private BlockPos findBuildStand(BlockPos pos) {
            BlockPos st = Stand.find(world, v, pos, ModConfig.buildReach, false, true, badStands, 5);
            if (st == null && ModConfig.allowElevatedTeleport) {
                BlockPos t = Stand.find(world, v, pos, ModConfig.buildReach, false, false, badStands, 3);
                if (t != null) {
                    v.requestTeleport(t.getX() + 0.5, t.getY(), t.getZ() + 0.5);
                    elevated = true;
                    return t;
                }
            }
            return st;
        }
    }

    /** Executado quando uma passada de construção termina: decide entre concluir, adquirir material ou esperar. */
    private void afterPlace(long now) {
        if (project == null) {
            return;
        }
        if (project.finished(bp.size())) {
            completeProject(now);
        } else if (lackItem != null) {
            planAcquire(lackItem, now);
        } else if (unavailable > 0) {
            project.cooldownUntil = now + 1200;
            lastError = "material indisponível; seguindo para outra tarefa";
            releaseProject();
            idle("material indisponível");
            nextDecision = now + 100;
        } else {
            completeProject(now);
        }
    }

    // ------------------------------------------------------------------ debug

    /** Mantém o id completo (namespace:caminho); o rótulo o converte no nome traduzido do item/bloco. */
    private static String shortId(String id) {
        return String.valueOf(id);
    }

    private Text label() {
        String pre;
        String detail = "";
        switch (state) {
            case IDLE:
                pre = "Aguardando: ";
                detail = waitReason;
                break;
            case PLANNING:
                pre = "Planejando: ";
                detail = goalText;
                break;
            case CHECKING_MATERIALS:
                pre = "Verificando materiais";
                break;
            case SEARCHING_RESOURCE:
                pre = "Procurando: ";
                detail = targetText;
                break;
            case TRAVELING_TO_RESOURCE:
                pre = "Indo ao recurso: ";
                detail = targetText;
                break;
            case GATHERING_RESOURCE:
                pre = "Coletando: ";
                detail = targetText;
                break;
            case RETURNING_TO_BASE:
                pre = "Voltando à obra";
                break;
            case CHECKING_TOOL:
                pre = "Equipando: ";
                detail = targetText;
                break;
            case CRAFTING:
                pre = "Fabricando: ";
                detail = goalText;
                break;
            case USING_WORKSTATION:
                pre = "Usando: ";
                detail = targetText;
                break;
            case TRAVELING_TO_VILLAGER:
                pre = "Indo ao villager: ";
                detail = targetText;
                break;
            case TRAVELING_TO_BUILD_SITE:
                pre = "Indo à obra";
                break;
            case PLACING_BLOCK:
                pre = "Construindo: ";
                detail = targetText;
                break;
            case RECOVERING:
                pre = "Recuperando: ";
                detail = lastError;
                break;
            case TRAVELING_TO_MINE:
                pre = "Indo à mina";
                break;
            case DIGGING_MINE:
                pre = "Escavando a mina: ";
                detail = targetText;
                break;
            case EXITING_MINE:
                pre = "Saindo da mina";
                break;
            default:
                pre = "Concluído";
        }
        return Text.literal(pre).append(pretty(detail));
    }

    /** Troca cada id "namespace:caminho" do texto pelo nome traduzido do item ou bloco. */
    private static Text pretty(String s) {
        MutableText out = Text.empty();
        if (s == null || s.isEmpty()) {
            return out;
        }
        String[] parts = s.split(" ");
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                out.append(Text.literal(" "));
            }
            out.append(nameOf(parts[i]));
        }
        return out;
    }

    private static Text nameOf(String token) {
        if (token.indexOf(':') > 0) {
            Identifier id = Identifier.tryParse(token);
            if (id != null) {
                if (Registries.ITEM.containsId(id)) {
                    return Registries.ITEM.get(id).getName();
                }
                if (Registries.BLOCK.containsId(id)) {
                    return Registries.BLOCK.get(id).getName();
                }
            }
        }
        return Text.literal(token);
    }

    private void updateLabel(long now) {
        if (!ModConfig.debug) {
            clearLabel();
            return;
        }
        if (now - lastLabelTick < 5) {
            return;
        }
        lastLabelTick = now;
        Text text = label();
        String key = text.getString();
        if (!key.equals(lastLabel)) {
            lastLabel = key;
            v.setCustomName(text);
            v.setCustomNameVisible(true);
            labelOn = true;
        }
    }

    private void clearLabel() {
        if (labelOn) {
            v.setCustomName(null);
            v.setCustomNameVisible(false);
            labelOn = false;
            lastLabel = "";
        }
    }
}
