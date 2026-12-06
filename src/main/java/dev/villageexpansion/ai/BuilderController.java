package dev.villageexpansion.ai;

import dev.villageexpansion.config.ModConfig;
import dev.villageexpansion.core.BiomePalette;
import dev.villageexpansion.core.BlockSwap;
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
import net.minecraft.village.VillagerProfession;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.state.property.Properties;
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
    private Pillar sitePillar;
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
            if (now % 20 == 0) {
            absorbInventory();
        }
        sendTaskHint();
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

    /** Fim de expediente: à noite ou em temporal, obra ao ar livre para (na mina o trabalho segue). */
    private boolean offHours() {
        if (!ModConfig.workHours || insideMine()) {
            return false;
        }
        if (!world.isDay()) {
            return true;
        }
        return world.isThundering() && world.isSkyVisible(v.getBlockPos().up());
    }

    private boolean yielding() {
        if (offHours()) {
            return true;
        }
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
            project.cooldownUntil = now + 1200;
            releaseProject();
            recoveries = 0;
        }
        unstick(now);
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
        if (tidyTempStations(project == null && tasks.isEmpty() && rec.projectId == null)) {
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
        if (p.kind == Project.Kind.PATH) {
            bp = null;
            if (p.status == Project.Status.PLANNED) {
                p.status = Project.Status.BUILDING;
                data.markDirty();
            }
            if (p.total != p.path.size()) {
                p.total = p.path.size();
                data.markDirty();
            }
            if (p.finished(p.path.size())) {
                completeProject(now);
                return;
            }
            goalText = "caminho da vila";
            tasks.add(new PathTask());
            return;
        }
        bp = Blueprint.forProject(world, p);
        if (bp == null) {
            lastError = "template inválido: " + p.templateId;
            p.status = Project.Status.ABANDONED;
            releaseProject();
            data.markDirty();
            nextDecision = now + 20;
            return;
        }
        if (p.bpVersion != Blueprint.ORDER_VERSION) {
            resyncProgress(p);
        }
        if (p.total != bp.size()) {
            p.total = bp.size();
            data.markDirty();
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
        if ((p.kind == Project.Kind.HOUSE || p.kind == Project.Kind.JOB) && !p.cleared) {
            tasks.add(new ClearSiteTask());
        }
        if (!p.levelBlock.isEmpty() && !p.leveled) {
            tasks.add(new LevelSiteTask()); // obra encomendada: o chão fica plano antes da primeira parede
        }
        goalText = switch (p.kind) {
            case BELL -> "sino da vila";
            case JOB -> "casa de profissão";
            default -> "casa";
        };
        tasks.add(new PlaceTask());
    }

    /** Migra a paleta de um projeto salvo quando o bioma do terreno definitivo indica outra madeira. */
    private void refreshPalette() {
        if (project.kind == Project.Kind.BELL || project.kind == Project.Kind.PATH || project.woodLocked) {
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
            if (o.center.isWithinDistance(p, Math.max(ModConfig.maxVillageRadius * 1.5, villageSpread(o) + 32.0))) {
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
        // casa pendente vem antes de caminho e sino; entre as do mesmo tipo, a mais perto
        Project best = null;
        int bestRank = Integer.MAX_VALUE;
        double bd = Double.MAX_VALUE;
        for (Project p : data.projectsOf(vil.id)) {
            if (!p.active() || now < p.cooldownUntil) {
                continue;
            }
            if (p.builder != null && !p.builder.equals(rec.id) && now <= p.leaseUntil) {
                continue;
            }
            int rank = switch (p.kind) {
                case HOUSE -> 0;
                case JOB -> 1;
                case BELL -> 2;
                default -> 3;
            };
            double d = p.origin.getSquaredDistance(v.getBlockPos());
            if (rank < bestRank || rank == bestRank && d < bd) {
                bestRank = rank;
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

    /**
     * Na ordem: casa para quem não tem casa, caminho para uma obra que ainda não tem, prédio de profissão,
     * e o Sino quando a vila ainda não foi finalizada.
     */
    private boolean queueNewWork(VillageRecord vil, long now) {
        if (queueRepair(vil, now)) {
            return true;
        }
        UUID resident = pickResident(vil, now);
        if (resident != null) {
            tasks.add(new SiteSearchTask(vil, resident, false));
            return true;
        }
        if (queuePath(vil, now)) {
            return true;
        }
        if (needsJobSite(vil)) {
            tasks.add(new SiteSearchTask(vil, null, true));
            return true;
        }
        boolean anyActive = false;
        for (Project p : data.projectsOf(vil.id)) {
            anyActive |= p.active();
        }
        if (!vil.hasBell && !anyActive) {
            return createBellProject(vil, now);
        }
        for (Project p : data.projectsOf(vil.id)) {
            if (p.active() && now < p.cooldownUntil) {
                idle("obra parada por falta de material; vai tentar de novo");
                nextDecision = now + 200;
                return true;
            }
        }
        return false;
    }

    /**
     * Vistoria das obras concluídas: faltando blocos (creeper, raide, alguém desmontando), a obra reabre como
     * reparo e entra na frente das construções novas. É o que faz a vila parecer que continua viva.
     */
    private boolean queueRepair(VillageRecord vil, long now) {
        if (!ModConfig.repairBuildings || now < vil.nextRepairCheck) {
            return false;
        }
        vil.nextRepairCheck = now + 1200;
        for (Project p : data.projectsOf(vil.id)) {
            if (p.status != Project.Status.COMPLETED || p.kind == Project.Kind.PATH) {
                continue;
            }
            Blueprint b = Blueprint.forProject(world, p);
            if (b == null) {
                continue;
            }
            int missing = 0;
            for (int i = 0; i < b.size(); i++) {
                if (p.skipped.get(i)) {
                    continue;
                }
                Blueprint.Entry e = b.entries.get(i);
                BlockPos pos = p.origin.add(e.rel());
                if (!world.getChunkManager().isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) {
                    missing = 0;
                    break;
                }
                String want = e.item() == null ? null : p.substitutes.getOrDefault(e.item(), e.item());
                BlockState state = want == null ? e.state() : Blueprint.swap(e.state(), want);
                if (world.getBlockState(pos).getBlock() != state.getBlock()) {
                    p.done.clear(i);
                    missing++;
                }
            }
            if (missing > 0) {
                p.status = Project.Status.PLANNED;
                p.retries = 0;
                p.cooldownUntil = 0;
                data.markDirty();
                ModConfig.LOG.info("Obra {} danificada ({} blocos): reparo na fila", p.id, missing);
                lastError = "reparo: " + missing + " blocos para repor";
                claim(p, now);
                return true;
            }
        }
        return false;
    }

    /** Cria o caminho da próxima obra concluída que ainda não tem um. */
    private boolean queuePath(VillageRecord vil, long now) {
        if (!ModConfig.pathsEnabled) {
            return false;
        }
        Project house = PathBuild.nextWithoutPath(data, vil);
        if (house == null) {
            return false;
        }
        house.pathDone = true;
        data.markDirty();
        Project p = PathBuild.create(world, data, vil, house, Blueprint.forProject(world, house));
        if (p == null) {
            ModConfig.LOG.info("Sem rota de caminho para a obra {}", house.id);
            nextDecision = now + 20;
            return true;
        }
        claim(p, now);
        return true;
    }

    /** A vila precisa de mais um prédio de profissão? (um a cada duas moradias, se houver villager sem profissão) */
    private boolean needsJobSite(VillageRecord vil) {
        if (!ModConfig.jobHouses) {
            return false;
        }
        int jobs = 0;
        int homes = 0;
        for (Project p : data.projectsOf(vil.id)) {
            boolean counts = p.active() || p.status == Project.Status.COMPLETED;
            if (!counts) {
                continue;
            }
            if (p.kind == Project.Kind.JOB) {
                jobs++;
            } else if (p.kind == Project.Kind.HOUSE) {
                homes++;
            }
        }
        if (jobs >= Math.max(1, homes / 2)) {
            return false;
        }
        return jobs == 0 || joblessNearby(vil) > 0;
    }

    private int joblessNearby(VillageRecord vil) {
        Box box = new Box(vil.center).expand(ModConfig.maxVillageRadius);
        int n = 0;
        for (VillagerEntity e : world.getEntitiesByClass(VillagerEntity.class, box, x -> x.isAlive() && !x.isBaby())) {
            if (e.getVillagerData().getProfession() == VillagerProfession.NONE) {
                n++;
            }
        }
        return n;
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
        Box box = new Box(vil.center).expand(Math.max(ModConfig.maxVillageRadius, villageSpread(vil) + 32));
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

    /**
     * A ordem de construção mudou (ou o progresso salvo não bate com o mundo): remarca o que já está colocado
     * olhando bloco a bloco, em vez de confiar nos índices antigos.
     */
    private void resyncProgress(Project p) {
        int already = 0;
        p.done.clear();
        p.skipped.clear();
        for (int i = 0; i < bp.size(); i++) {
            BlockPos pos = p.origin.add(bp.entries.get(i).rel());
            if (!world.getChunkManager().isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) {
                continue;
            }
            if (world.getBlockState(pos).getBlock() == effState(i).getBlock()) {
                p.done.set(i);
                already++;
            }
        }
        p.bpVersion = Blueprint.ORDER_VERSION;
        data.markDirty();
        ModConfig.LOG.info("Obra {}: progresso remarcado pelo mundo ({} de {} blocos prontos)",
                p.id, already, bp.size());
    }

    private void completeProject(long now) {
        Project p = project;
        if (p.kind != Project.Kind.PATH && p.skipped.cardinality() > 0 && p.retries < 2) {
            // blocos ignorados por falta de material NÃO são casa pronta: a obra volta para a fila
            int pending = p.skipped.cardinality();
            p.retries++;
            p.skipped.clear();
            infeasibleUntil.clear();
            infeasibleCount.clear();
            p.status = Project.Status.PLANNED;
            p.cooldownUntil = now + 2400;
            ModConfig.LOG.info("Obra {} incompleta ({} blocos sem material); tentativa {} de 3",
                    p.id, pending, p.retries + 1);
            lastError = "casa incompleta: faltam " + pending + " blocos; nova tentativa em 2 min";
            rec.lastError = lastError;
            leaveSite(p);
            releaseProject();
            idle(lastError);
            nextDecision = now + 60;
            recoveries = 0;
            repeat.reset();
            data.markDirty();
            return;
        }
        p.status = Project.Status.COMPLETED;
        // obra pronta: o plano no chão some de vez, sem devolver o papel
        SiteCommission.removePlan(world, p);
        if (ModConfig.ringBellOnFinish && (p.kind == Project.Kind.HOUSE || p.kind == Project.Kind.JOB)) {
            VillageRecord vr = data.village(p.villageId);
            BlockPos at = vr != null ? vr.center : p.origin;
            world.playSound(null, at, SoundEvents.BLOCK_BELL_USE, SoundCategory.BLOCKS, 1.0f, 1.0f);
        }
        VillageRecord vd = data.village(p.villageId);
        if (vd != null) {
            // excedente só vai para o baú depois que não há mais obra pendente
            int moved = Depot.storeSurplus(world, data, vd, rec.stock, 64);
            if (moved > 0) {
                ModConfig.LOG.info("{} itens excedentes guardados no depósito da vila", moved);
                data.markDirty();
            }
        }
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
        tidyTempStations(true);
        if (sitePillar != null) {
            sitePillar.dismantleNow();
            sitePillar = null;
        }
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
            String it = effItem(i);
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
                if (!trySubstitute(item, now)) {
                    skipItem(item);
                }
            } else if (isInfeasible(item, now)) {
                gateUnavail++;
            } else if (lack == null) {
                // material que não existe na região e não tem receita: troca já, sem gastar buscas
                if (!sourceNearby(item, now) && BuilderManager.INDEX.recipesFor(item).isEmpty()
                        && trySubstitute(item, now)) {
                    continue;
                }
                lack = item;
            }
        }
        return lack;
    }

    /** Item realmente usado no bloco {@code idx} (depois das trocas de material do projeto). */
    String effItem(int idx) {
        String it = bp.entries.get(idx).item();
        if (it == null || project == null || project.substitutes.isEmpty()) {
            return it;
        }
        return project.substitutes.getOrDefault(it, it);
    }

    /** Estado realmente colocado no bloco {@code idx} (mesma forma, material trocado). */
    BlockState effState(int idx) {
        Blueprint.Entry e = bp.entries.get(idx);
        String it = e.item();
        if (it == null || project == null || project.substitutes.isEmpty()) {
            return e.state();
        }
        String alt = project.substitutes.get(it);
        return alt == null ? e.state() : Blueprint.swap(e.state(), alt);
    }

    /** Quantos blocos deste item (já considerando trocas) ainda faltam colocar. */
    int needOf(String item) {
        if (project == null || bp == null) {
            return 0;
        }
        int n = 0;
        for (int i = 0; i < bp.size(); i++) {
            if (!project.done.get(i) && !project.skipped.get(i) && item.equals(effItem(i))) {
                n++;
            }
        }
        return n;
    }

    /**
     * Troca o material por um equivalente da mesma família (red_sand -> sand, cobbled_deepslate -> cobblestone,
     * terracotta colorida -> lisa). É isso, e não ignorar blocos, que mantém a casa inteira quando o material do
     * template não existe na região.
     */
    private boolean trySubstitute(String item, long now) {
        if (project == null || bp == null || project.substitutes.containsKey(item)) {
            return false;
        }
        for (String alt : BlockSwap.alternatives(item)) {
            Identifier id = Identifier.tryParse(alt);
            if (id == null || !Registries.BLOCK.containsId(id) || !Registries.ITEM.containsId(id)) {
                continue;
            }
            if (isInfeasible(alt, now) || infeasibleCount.getOrDefault(alt, 0) >= 3) {
                continue;
            }
            boolean obtainable = available(alt) > 0 || sourceNearby(alt, now) || buildPlan(alt, 1, false, now) != null;
            if (!obtainable) {
                continue;
            }
            project.substitutes.put(item, alt);
            data.markDirty();
            ModConfig.LOG.info("Projeto {}: material {} trocado por {}", project.id, item, alt);
            lastError = "material trocado: " + shortId(item) + " -> " + shortId(alt);
            return true;
        }
        return false;
    }

    private void skipItem(String item) {
        for (int i = 0; i < bp.size(); i++) {
            if (!project.done.get(i) && !project.skipped.get(i) && item.equals(effItem(i))) {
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
        int need = needOf(item);
        acquireThen(item, Math.max(1, Math.min(64, need - available(item))), now, new PlaceTask());
    }

    /**
     * Enfileira a busca de {@code item} e, no fim dela, a tarefa {@code next}. O baú da vila vem antes de
     * procurar no mundo: o que o jogador deixou lá já está pronto.
     */
    private void acquireThen(String item, int batch, long now, Task next) {
        lastPlanItem = item;
        VillageRecord vdep = villageFor();
        BlockPos depot = Depot.find(world, vdep);
        if (depot != null && Depot.count(world, depot, item) > 0) {
            tasks.add(new DepotTask(item, batch, depot));
            tasks.add(next);
            return;
        }
        List<Task> ts = buildPlan(item, batch, false, now);
        if (ts == null) {
            // sem plano (ou plano vazio com material ainda faltando): marca e evita laço de replanejamento
            markInfeasible(item, planFailure);
            tasks.add(next);
            return;
        }
        tasks.addAll(ts);
        tasks.add(next);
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
            String it = effItem(i);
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
                professionsNearby(now),
                it -> isInfeasible(it, now) || soft && (Sources.mineFirst(it) || Sources.minable(it)),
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
            for (String toolItem : tierOrder(fam)) {
                Plan tp = RecipePlanner.plan(oracle, toolItem, 1, inv2, lv2, null);
                boolean craftOnly = tp.ok() && !tp.steps().isEmpty() && tp.steps().stream()
                        .allMatch(s -> s.kind() == PlanStep.Kind.CRAFT);
                if (!craftOnly) {
                    continue;
                }
                for (PlanStep s : tp.steps()) {
                    s.inputs().forEach((k, n) -> inv2.merge(k, -n, Integer::sum));
                    inv2.merge(s.item(), s.count(), Integer::sum);
                    pre.add(taskFor(s));
                }
                lv2.put(fam, ToolRules.parse(toolItem).map(t -> t.level()).orElse(0));
                break;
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

    /** Ordem de preferência de material da ferramenta: ferro primeiro (se houver), depois pedra e madeira. */
    private List<String> tierOrder(ToolFamily fam) {
        List<String> out = new ArrayList<>();
        if (ModConfig.ironTools) {
            out.add(ToolRules.ladder(fam, 2).get(0));
        }
        out.add(ToolRules.ladder(fam, 1).get(0));
        out.add(ToolRules.ladder(fam, 0).get(0));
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
        if (ModConfig.ironTools) {
            // picareta, pá e machado de ferro antes de descer, se já houver ferro para isso
            Map<ToolFamily, Integer> lv = Tools.levels(v);
            for (ToolFamily fam : List.of(ToolFamily.PICKAXE, ToolFamily.SHOVEL, ToolFamily.AXE)) {
                if (lv.getOrDefault(fam, -1) >= 2) {
                    continue;
                }
                String id = ToolRules.ladder(fam, 2).get(0);
                if (supplyBlockedUntil.getOrDefault(id, 0L) > now) {
                    continue;
                }
                List<Task> ts = buildPlan(id, 1, true, now);
                if (ts == null) {
                    supplyBlockedUntil.put(id, now + 6000);
                    continue;
                }
                out.addAll(ts);
            }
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

    /**
     * Recolhe as estações temporárias (bancada e fornalha) que não servem mais: longe demais ou sem obra em
     * andamento. Enquanto a obra dura elas ficam em pé, cada uma no seu lugar — antes eram quebradas e recolocadas
     * a cada receita, e as duas disputavam o mesmo espaço.
     */
    private boolean tidyTempStations(boolean all) {
        if (rec.tempStations.isEmpty()) {
            return false;
        }
        boolean did = false;
        for (Map.Entry<String, BlockPos> e : new ArrayList<>(rec.tempStations.entrySet())) {
            BlockPos p = e.getValue();
            if (!all && p.isWithinDistance(v.getPos(), 40)) {
                continue;
            }
            if (!world.getChunkManager().isChunkLoaded(p.getX() >> 4, p.getZ() >> 4)) {
                continue;
            }
            Identifier id = Identifier.tryParse(e.getKey());
            if (id != null && Registries.BLOCK.containsId(id)) {
                Block b = Registries.BLOCK.get(id);
                if (world.getBlockState(p).isOf(b)) {
                    world.breakBlock(p, false, v);
                    addStock(Registries.ITEM.getId(b.asItem()).toString(), 1);
                }
            }
            rec.tempStations.remove(e.getKey());
            BuilderManager.leases(world).release(Long.toString(p.asLong()), rec.id);
            did = true;
        }
        rec.tempStation = null;
        rec.tempStationBlock = "";
        if (did) {
            data.markDirty();
        }
        return did;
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

    // ------------------------------------------------------------------ zona da vila, memória e segurança

    /** Item recebido do jogador (troca ou entrega): entra no estoque e a obra anda. */
    public void donate(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        String id = Tools.idOf(stack);
        addStock(id, stack.getCount());
        if (ModConfig.verbose) {
            ModConfig.LOG.info("[{}] recebeu {} x{}", v.getUuid().toString().substring(0, 8), id, stack.getCount());
        }
        progress();
    }

    /**
     * O que o jogador vendeu ao construtor cai no inventário do villager. Recolher dali é o que faz a troca
     * adiantar a obra na hora, sem depender de evento de troca.
     */
    private void absorbInventory() {
        net.minecraft.inventory.SimpleInventory inv = v.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (s.isEmpty()) {
                continue;
            }
            addStock(Tools.idOf(s), s.getCount());
            inv.setStack(i, ItemStack.EMPTY);
        }
    }

    /** Enquanto o jogador troca, manda para ele a tarefa atual do construtor. */
    private void sendTaskHint() {
        if (!(v.getCustomer() instanceof net.minecraft.server.network.ServerPlayerEntity sp)) {
            hintSent = "";
            return;
        }
        String line = taskLine();
        if (!line.equals(hintSent)) {
            hintSent = line;
            dev.villageexpansion.net.ModNet.send(sp, new dev.villageexpansion.net.ModNet.TaskHintS2C(line));
        }
    }

    private String hintSent = "";

    public java.util.UUID projectId() {
        return project != null ? project.id : rec.projectId;
    }

    /** Nome curto e estável do construtor, para o relatório. */
    public String builderName() {
        String id = v.getUuid().toString().replace("-", "");
        return "Construtor " + id.substring(0, 4).toUpperCase(java.util.Locale.ROOT);
    }

    /** O que ele está fazendo agora, em uma linha. */
    public String taskLine() {
        return label().getString();
    }

    /** Até onde as construções da vila chegam (0 numa vila que ainda não tem nada construído). */
    int villageSpread(VillageRecord vil) {
        return SitePlanner.spread(data, vil);
    }

    /** Vila recém-fundada: nada construído ainda e sem sino. */
    boolean founding(VillageRecord vil) {
        if (vil.hasBell) {
            return false;
        }
        for (Project p : data.projectsOf(vil.id)) {
            if (p.kind != Project.Kind.PATH && p.status == Project.Status.COMPLETED) {
                return false;
            }
        }
        return true;
    }

    /** Pontos que uma obra nova precisa respeitar além das outras obras: entrada da mina e cascalheira. */
    List<BlockPos> keepAway(VillageRecord vil) {
        List<BlockPos> out = new ArrayList<>();
        MineRecord m = data.mineOf(vil.id);
        if (m != null) {
            out.add(m.entrance);
        }
        if (vil.pit != null) {
            out.add(TerrainPit.centre(vil));
        }
        return out;
    }

    /**
     * Raio da zona da vila: nada dentro dele é colhido. Cresce junto com a vila, então uma casa construída
     * longe do centro também fica protegida (o valor de config é só o mínimo).
     *
     * <p>Numa vila recém-fundada a zona é zero: o construtor precisa do espaço e da madeira do próprio lugar
     * onde vai erguer a primeira casa. Da primeira obra concluída em diante a regra normal passa a valer.
     */
    int zoneRadius(VillageRecord vil) {
        if (founding(vil)) {
            return 0;
        }
        int r = Math.max(ModConfig.villageRadius, villageSpread(vil) + 8);
        return Math.min(r, Math.max(ModConfig.villageRadius,
                ModConfig.surfaceMaxDistance - 2 * ModConfig.surfaceSearchRadius));
    }

    /**
     * A zona da vila só protege o que faz a vila: árvores e minérios. Areia, cascalho, argila e terra podem ser
     * tirados de perto (um lago de areia ao lado dele não é "da vila"), desde que longe das construções — por isso
     * a regra abaixo. Sem isso o construtor ignorava a areia a 8 blocos e ia varrer 90 blocos de terreno.
     */
    boolean zoneProtects(String item) {
        if (Sources.minable(item)) {
            return true;
        }
        for (Block b : Sources.blocks(item)) {
            String path = Registries.BLOCK.getId(b).getPath();
            if (path.endsWith("_log") || path.endsWith("_wood") || path.endsWith("_leaves")) {
                return true;
            }
        }
        return false;
    }

    /** A coluna está colada numa construção da vila (casa, sino, mina, cascalheira)? */
    boolean nearBuilding(VillageRecord vil, int x, int z, int gap) {
        for (Project p : data.projectsOf(vil.id)) {
            if (p.kind == Project.Kind.PATH || p.status == Project.Status.ABANDONED) {
                continue;
            }
            if (x >= p.origin.getX() - gap && x <= p.origin.getX() + p.sizeX + gap
                    && z >= p.origin.getZ() - gap && z <= p.origin.getZ() + p.sizeZ + gap) {
                return true;
            }
        }
        MineRecord m = data.mineOf(vil.id);
        if (m != null && Math.abs(m.entrance.getX() - x) <= gap && Math.abs(m.entrance.getZ() - z) <= gap) {
            return true;
        }
        if (vil.pit != null) {
            BlockPos c = TerrainPit.centre(vil);
            return Math.abs(c.getX() - x) <= gap && Math.abs(c.getZ() - z) <= gap;
        }
        return false;
    }

    /** Último lugar onde a vila obteve esse recurso, se ainda fizer sentido usá-lo como atalho. */
    BlockPos recall(VillageRecord vil, String item) {
        BlockPos p = vil.lastResource.get(item);
        if (p == null) {
            return null;
        }
        if (!p.isWithinDistance(vil.center, ModConfig.surfaceMaxDistance)) {
            vil.lastResource.remove(item);
            data.markDirty();
            return null;
        }
        if (zoneProtects(item)
                && SearchHops.inZone(vil.center.getX(), vil.center.getZ(), p.getX(), p.getZ(), zoneRadius(vil))) {
            vil.lastResource.remove(item);
            data.markDirty();
            return null;
        }
        return p;
    }

    void remember(VillageRecord vil, String item, BlockPos pos) {
        vil.lastResource.put(item, pos.toImmutable());
        data.markDirty();
    }

    /** Altura do terreno em volta (não da própria coluna): detecta o villager dentro de um buraco de 1x1. */
    private int surfaceAround(BlockPos p) {
        int best = Integer.MIN_VALUE;
        for (int dx = -2; dx <= 2; dx += 2) {
            for (int dz = -2; dz <= 2; dz += 2) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                int x = p.getX() + dx;
                int z = p.getZ() + dz;
                if (!world.getChunkManager().isChunkLoaded(x >> 4, z >> 4)) {
                    continue;
                }
                best = Math.max(best, world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z) - 1);
            }
        }
        return best;
    }

    /** Está enterrado mais de {@code depth} blocos abaixo do terreno em volta (e não é a mina). */
    boolean buried(int depth) {
        int around = surfaceAround(v.getBlockPos());
        return around != Integer.MIN_VALUE && around - v.getBlockY() > depth && !insideMine();
    }

    private Pillar escapePillar;

    /**
     * Tira o construtor de um buraco em que ele mesmo se enfiou: primeiro empilhando blocos sob os pés (que de
     * quebra tapam o buraco), depois abrindo um degrau na parede; teletransporte só como último recurso.
     */
    private void unstick(long now) {
        if (!buried(2)) {
            escapePillar = null;
            return;
        }
        BlockPos g = groundPoint(v.getBlockX(), v.getBlockZ());
        for (int r = 2; r <= 6 && g == null; r += 2) {
            g = groundPoint(v.getBlockX() + r, v.getBlockZ());
            if (g == null) {
                g = groundPoint(v.getBlockX(), v.getBlockZ() + r);
            }
        }
        int targetY = g != null ? g.getY() : v.getBlockY() + 4;
        if (Pillar.enabled()) {
            if (escapePillar == null) {
                escapePillar = new Pillar(this);
            }
            Pillar.Status st = escapePillar.raiseTo(targetY, now);
            if (st != Pillar.Status.FAILED) {
                if (st == Pillar.Status.ARRIVED) {
                    escapePillar = null;
                }
                progress();
                return;
            }
        }
        if (PathClear.stairUp(this)) {
            progress();
            return;
        }
        if (g != null && ModConfig.allowElevatedTeleport) {
            nav.clear();
            v.getNavigation().stop();
            v.requestTeleport(g.getX() + 0.5, g.getY(), g.getZ() + 0.5);
            ModConfig.LOG.info("[{}] estava preso num buraco; saiu para {}",
                    v.getUuid().toString().substring(0, 8), g);
            progress();
        }
    }

    // ------------------------------------------------------------------ árvores: folhas e replantio

    private static final Map<String, String> SAPLINGS = Map.of("mangrove", "minecraft:mangrove_propagule");

    private static String saplingOf(String wood) {
        return SAPLINGS.getOrDefault(wood, "minecraft:" + wood + "_sapling");
    }

    /** Nome da madeira de um bloco de tronco ("oak_log" -> "oak"), ou null. */
    private static String woodOf(BlockState s) {
        String path = Registries.BLOCK.getId(s.getBlock()).getPath();
        if (path.startsWith("stripped_")) {
            path = path.substring("stripped_".length());
        }
        for (String suffix : new String[]{"_log", "_wood"}) {
            if (path.endsWith(suffix)) {
                return path.substring(0, path.length() - suffix.length());
            }
        }
        return null;
    }

    /**
     * Quebra uma folha natural ao lado do tronco cortado e guarda o que cair (saplings, gravetos, maçãs).
     * As folhas iriam cair sozinhas de qualquer forma; é daí que vêm as mudas para replantar.
     */
    void harvestLeafNear(BlockPos pos) {
        for (BlockPos p : BlockPos.iterate(pos.add(-2, -1, -2), pos.add(2, 3, 2))) {
            BlockState s = world.getBlockState(p);
            if (!s.isIn(BlockTags.LEAVES) || !s.contains(Properties.PERSISTENT) || s.get(Properties.PERSISTENT)) {
                continue;
            }
            List<ItemStack> drops = Block.getDroppedStacks(s, world, p, world.getBlockEntity(p), v,
                    v.getMainHandStack());
            world.breakBlock(p, false, v);
            for (ItemStack d : drops) {
                String id = Tools.idOf(d);
                if (id.endsWith("_sapling") || id.equals("minecraft:mangrove_propagule")
                        || id.equals("minecraft:stick") || id.equals("minecraft:apple")) {
                    receive(id, d.getCount());
                }
            }
            progress();
            return;
        }
    }

    /** Se o tronco acabou, planta uma muda da mesma madeira na base (quando houver muda no estoque). */
    void replantIfTreeGone(BlockPos broken, String wood) {
        if (wood == null) {
            return;
        }
        BlockPos p = broken;
        for (int i = 0; i < 24; i++) {
            if (!world.getBlockState(p.down()).isIn(BlockTags.LOGS)) {
                break;
            }
            p = p.down();
        }
        BlockState at = world.getBlockState(p);
        if (!at.isAir() && !at.isReplaceable()) {
            return; // o tronco ainda está de pé: o replantio fica para o último bloco
        }
        BlockState soil = world.getBlockState(p.down());
        if (!soil.isIn(BlockTags.DIRT) && !soil.isOf(Blocks.MUD)) {
            return;
        }
        String item = saplingOf(wood);
        if (available(item) < 1) {
            return;
        }
        Identifier id = Identifier.tryParse(item);
        if (id == null || !Registries.BLOCK.containsId(id)) {
            return;
        }
        BlockState st = Registries.BLOCK.get(id).getDefaultState();
        if (!st.canPlaceAt(world, p) || !consume(item, 1)) {
            return;
        }
        world.setBlockState(p, st, Block.NOTIFY_ALL);
        v.swingHand(Hand.MAIN_HAND);
        progress();
        if (ModConfig.verbose) {
            ModConfig.LOG.info("[{}] replantou {} em {}", v.getUuid().toString().substring(0, 8), item, p);
        }
    }

    // ------------------------------------------------------------------ tarefas

    /** Procura terreno adequado (em lotes pequenos) e cria o projeto da casa. */
    final class SiteSearchTask extends Task {
        final VillageRecord vil;
        final UUID resident;
        final boolean job;
        int cursor;

        SiteSearchTask(VillageRecord vil, UUID resident, boolean job) {
            this.vil = vil;
            this.resident = resident;
            this.job = job;
        }

        @Override
        BuilderState state() {
            return BuilderState.PLANNING;
        }

        @Override
        void start() {
            goalText = job ? "terreno para casa de profissão" : "terreno para casa";
            targetText = resident != null ? resident.toString().substring(0, 8) : "vila";
        }

        /**
         * Até onde procurar: a vila não tem raio fixo, ela cresce. O limite acompanha o que já foi construído,
         * com o valor de config como piso.
         */
        private int searchLimit() {
            int buildings = 0;
            for (Project p : data.projectsOf(vil.id)) {
                if (p.kind != Project.Kind.PATH && (p.active() || p.status == Project.Status.COMPLETED)) {
                    buildings++;
                }
            }
            int byGrowth = villageSpread(vil) + 3 * ModConfig.minBuildingGap + 12 * Math.min(buildings, 8);
            return Math.max(ModConfig.maxVillageRadius, byGrowth);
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
                if (ringRadius > searchLimit()) {
                    lastError = "sem terreno plano a " + ModConfig.minBuildingGap
                            + "+ blocos das construções da vila (procurei até " + searchLimit() + ")";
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
                String tpl = HouseTemplates.pick(world, pal.style(), rot, pal.wood(), seed + idx, job);
                if (tpl == null) {
                    continue;
                }
                Blueprint b0 = Blueprint.load(world, tpl, rot, pal.wood());
                if (b0 == null) {
                    continue;
                }
                BlockPos origin = SitePlanner.evaluate(world, cc, b0, existing, keepAway(vil));
                if (origin == null) {
                    continue;
                }
                Project p = new Project(UUID.randomUUID());
                p.villageId = vil.id;
                p.kind = job ? Project.Kind.JOB : Project.Kind.HOUSE;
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
                ModConfig.LOG.info("Projeto de {} {} em {} (template {}, madeira {}, residente {})",
                        job ? "prédio de profissão" : "casa", p.id, origin, tpl, p.wood, resident);
                return Result.DONE;
            }
            progress();
            return Result.RUNNING;
        }
    }

    /**
     * Limpa o terreno da obra antes de construir: árvores, vegetação e saliências dentro do volume da casa
     * (mais 1 bloco de margem) saem, e tudo o que cai vai para o estoque — é a madeira e a terra do próprio
     * terreno sendo aproveitada. Ao fundar uma vila, isso é o que garante espaço para a primeira casa.
     */
    final class ClearSiteTask extends Task {
        int cursor;
        int sx;
        int sz;
        int sy;
        MineSession cutting;
        long travelSince;
        int skipped;

        @Override
        BuilderState state() {
            return BuilderState.GATHERING_RESOURCE;
        }

        @Override
        void start() {
            goalText = "limpar o terreno da obra";
            targetText = "obra";
            sx = project.sizeX + 2;
            sz = project.sizeZ + 2;
            sy = Math.min(project.sizeY + 2, 14);
        }

        @Override
        void abort() {
            if (cutting != null) {
                cutting.cleanup();
            }
        }

        /** Posições de cima para baixo: derrubar a árvore do topo evita blocos flutuando. */
        private BlockPos posAt(int i) {
            int perLayer = sx * sz;
            int layer = i / perLayer;
            int k = i % perLayer;
            int y = project.origin.getY() + sy - layer; // de cima para baixo, sem mexer no nível do piso
            return new BlockPos(project.origin.getX() - 1 + k % sx, y, project.origin.getZ() - 1 + k / sx);
        }

        private boolean clearable(BlockState s) {
            return s.isIn(BlockTags.LOGS) || s.isIn(BlockTags.LEAVES) || Natural.diggable(s)
                    || s.isReplaceable() && s.getFluidState().isEmpty();
        }

        @Override
        Result tick() {
            if (project == null || bp == null) {
                return Result.DONE;
            }
            long now = world.getTime();
            setState(BuilderState.GATHERING_RESOURCE);
            if (cutting != null) {
                MineSession.Result r = cutting.tick();
                targetText = "limpando (" + (int) cutting.percent() + "%)";
                if (r == MineSession.Result.RUNNING) {
                    return Result.RUNNING;
                }
                BlockPos t = cutting.target;
                boolean cut = r == MineSession.Result.DONE;
                cutting.cleanup();
                cutting = null;
                if (!cut) {
                    skipped++;
                }
                if (cut && world.getBlockState(t).isAir()) {
                    harvestLeafNear(t);
                }
                return Result.RUNNING;
            }
            int total = sx * sz * sy;
            int budget = 0;
            while (cursor < total) {
                BlockPos p = posAt(cursor);
                if (!world.getChunkManager().isChunkLoaded(p.getX() >> 4, p.getZ() >> 4)) {
                    cursor++;
                    continue;
                }
                BlockState s = world.getBlockState(p);
                if (s.isAir() || !clearable(s)) {
                    cursor++;
                    if (++budget >= 400) {
                        return Result.RUNNING; // varredura em lotes: nunca trava o tick do servidor
                    }
                    continue;
                }
                double reach = ModConfig.buildReach;
                if (v.getEyePos().squaredDistanceTo(Vec3d.ofCenter(p)) > reach * reach) {
                    if (s.getHardness(world, p) <= 0f) {
                        // mato/flor longe: vai até lá (ou desiste e segue)
                        BlockPos stand = Stand.find(world, v, p, reach, false, true, Set.of(), 3);
                        if (stand == null) {
                            cursor++;
                            continue;
                        }
                        if (travelSince == 0) {
                            travelSince = now;
                        }
                        nav.go(stand, 1.6, now);
                        if (now - travelSince > ModConfig.navTimeoutTicks) {
                            travelSince = 0;
                            cursor++;
                        }
                        return Result.RUNNING;
                    }
                    cutting = new MineSession(BuilderController.this, p, s.getBlock(), true); // ele mesmo caminha
                    cursor++;
                    travelSince = 0;
                    return Result.RUNNING;
                }
                travelSince = 0;
                nav.clear();
                if (s.getHardness(world, p) <= 0f) {
                    for (ItemStack d : Block.getDroppedStacks(s, world, p, world.getBlockEntity(p), v,
                            v.getMainHandStack())) {
                        receive(Tools.idOf(d), d.getCount());
                    }
                    world.breakBlock(p, false, v);
                    cursor++;
                    progress();
                    if (++budget >= 4) {
                        return Result.RUNNING;
                    }
                    continue;
                }
                cutting = new MineSession(BuilderController.this, p, s.getBlock(), true);
                cursor++;
                return Result.RUNNING;
            }
            project.cleared = true;
            data.markDirty();
            ModConfig.LOG.info("Terreno da obra {} limpo ({} blocos ignorados)", project.id, skipped);
            progress();
            return Result.DONE;
        }
    }

    /**
     * Coleta um item do mundo. A busca é por varredura: anéis crescentes a partir do ponto de partida (o último
     * local conhecido, senão onde ele está), só em chunks carregados, escolhendo o alvo acessível mais próximo —
     * e então o villager <b>caminha até lá</b> por pontos de passagem. Não há mais "escolher uma direção e andar".
     *
     * <p>Madeira é cortada por árvore inteira (de cima para baixo, subindo no tronco quando precisa), terra e areia
     * saem da cascalheira, e recursos de caverna sem afloramento por perto vêm da mina.
     */
    /**
     * Deixa o terreno plano na altura em que o Plano de Obra foi posto: corta o que sobra, enche o que falta.
     * A terra cortada volta para o estoque como o próprio bloco, então o acabamento sai do mesmo material em
     * que a planta foi posta — grama vira grama. Só quando falta é que ele vai procurar material na região.
     */
    final class LevelSiteTask extends Task {
        private java.util.List<Terraform.Op> ops = java.util.List.of();
        private Block cuttingBlock;
        /** Marcado quando a passada mexeu num bloco de verdade (quebra instantânea), não só pulou célula. */
        private boolean acted;
        private int cursor;
        private int passes;
        private int skipped;
        private MineSession cutting;
        private long travelSince;
        private long nextPlace;

        @Override
        BuilderState state() {
            return BuilderState.GATHERING_RESOURCE;
        }

        @Override
        void start() {
            goalText = "nivelar o terreno da obra";
            targetText = "terreno";
            ops = Terraform.plan(world, project);
        }

        @Override
        void abort() {
            if (cutting != null) {
                cutting.cleanup();
            }
        }

        @Override
        Result tick() {
            if (project == null || bp == null) {
                return Result.DONE;
            }
            long now = world.getTime();
            setState(BuilderState.GATHERING_RESOURCE);
            if (cutting != null) {
                MineSession.Result r = cutting.tick();
                targetText = "nivelando (" + (int) cutting.percent() + "%)";
                if (r == MineSession.Result.RUNNING) {
                    return Result.RUNNING;
                }
                BlockPos t = cutting.target;
                Block cutBlock = cuttingBlock;
                cutting.cleanup();
                cutting = null;
                if (r == MineSession.Result.DONE) {
                    // terra movida, não criada: o bloco inteiro volta para o estoque
                    String id = Terraform.itemId(cutBlock);
                    if (id != null) {
                        receive(id, 1);
                    }
                } else {
                    skipped++;
                }
                return Result.RUNNING;
            }
            int budget = 0;
            while (cursor < ops.size()) {
                Terraform.Op op = ops.get(cursor);
                BlockPos at = op.pos();
                if (!world.getChunkManager().isChunkLoaded(at.getX() >> 4, at.getZ() >> 4)) {
                    cursor++;
                    continue;
                }
                Result r = op.fill() ? fill(at, now) : cut(at, now);
                if (r != null) {
                    return r;
                }
                // pular célula pronta é barato; quebrar bloco não: o orçamento separa os dois
                budget += acted ? 100 : 1;
                acted = false;
                if (budget >= 400) {
                    return Result.RUNNING; // nunca varre a obra inteira num tick só
                }
            }
            // uma passada pode descobrir trabalho novo (barranco que desabou, areia que caiu)
            ops = Terraform.plan(world, project);
            cursor = 0;
            if (!ops.isEmpty() && ++passes < 4) {
                return Result.RUNNING;
            }
            project.leveled = true;
            data.markDirty();
            ModConfig.LOG.info("Terreno da obra {} nivelado em y={} ({} pontos deixados de lado)",
                    project.id, project.origin.getY(), skipped);
            progress();
            return Result.DONE;
        }

        /** @return null para seguir para o próximo ponto no mesmo tick. */
        private Result cut(BlockPos at, long now) {
            BlockState s = world.getBlockState(at);
            if (s.isAir() || !Terraform.movable(world, at, s)) {
                cursor++;
                return null;
            }
            double reach = ModConfig.buildReach;
            if (v.getEyePos().squaredDistanceTo(Vec3d.ofCenter(at)) > reach * reach) {
                cuttingBlock = s.getBlock();
                cutting = new MineSession(BuilderController.this, at, s.getBlock(), false);
                cursor++;
                travelSince = 0;
                return Result.RUNNING;
            }
            nav.clear();
            if (s.getHardness(world, at) <= 0f) {
                String id = Terraform.itemId(s.getBlock());
                if (id != null) {
                    receive(id, 1);
                }
                world.breakBlock(at, false, v);
                acted = true;
                cursor++;
                progress();
                return null;
            }
            cuttingBlock = s.getBlock();
            cutting = new MineSession(BuilderController.this, at, s.getBlock(), false);
            cursor++;
            return Result.RUNNING;
        }

        private Result fill(BlockPos at, long now) {
            BlockState s = world.getBlockState(at);
            if (!s.isAir() && !s.isReplaceable()) {
                cursor++;
                return null;
            }
            String id = Terraform.fillChoice(BuilderController.this, project);
            if (id == null) {
                cursor++;
                skipped++;
                return null;
            }
            if (available(id) <= 0) {
                // faltou terra: busca como qualquer outro material e volta para o nivelamento depois
                int batch = Math.max(8, Math.min(64, ops.size() - cursor));
                acquireThen(id, batch, now, new LevelSiteTask());
                return Result.DONE;
            }
            double reach = ModConfig.buildReach;
            if (v.getEyePos().squaredDistanceTo(Vec3d.ofCenter(at)) > reach * reach) {
                BlockPos stand = Stand.find(world, v, at, reach, false, true, java.util.Set.of(), 3);
                if (stand == null) {
                    cursor++;
                    skipped++;
                    return null;
                }
                if (travelSince == 0) {
                    travelSince = now;
                }
                nav.go(stand, 1.4, now);
                if (now - travelSince > ModConfig.navTimeoutTicks) {
                    travelSince = 0;
                    cursor++;
                    skipped++;
                }
                return Result.RUNNING;
            }
            travelSince = 0;
            nav.clear();
            if (now < nextPlace) {
                return Result.RUNNING;
            }
            Block block = Terraform.byId(id);
            BlockState put = block == null ? Terraform.surfaceBlock(project).getDefaultState()
                    : block.getDefaultState();
            if (!world.setBlockState(at, put, Block.NOTIFY_ALL)) {
                cursor++;
                skipped++;
                return null;
            }
            consume(id, 1);
            world.playSound(null, at, put.getSoundGroup().getPlaceSound(), SoundCategory.BLOCKS, 0.8f, 0.9f);
            v.swingHand(Hand.MAIN_HAND);
            nextPlace = now + 4;
            cursor++;
            progress();
            return Result.RUNNING;
        }
    }

    final class GatherTask extends Task {
        final String item;
        final int count;
        int goal;
        boolean isLog;
        /** Suprimento opcional da mina: nunca entra na mina nem sai procurando longe. */
        boolean surfaceOnly;
        boolean supplied;
        boolean mineDecided;
        boolean needsTool;
        ResourceFinder finder;
        MineSession mine;
        MineGather mg;
        BlockPos lastFound;
        final Set<Long> rejected = new HashSet<>();
        SheepEntity sheep;
        // ponto de partida e deslocamentos
        boolean centered;
        boolean fromMemory;
        boolean rescanned;
        int cx;
        int cz;
        Walker memWalk;
        Walker targetWalk;
        BlockPos walkTarget;
        // árvore inteira
        final List<BlockPos> tree = new ArrayList<>();
        BlockPos treeBase;
        String treeWood;
        int climbs;
        Pillar pillar;
        BlockPos climbTarget;
        BlockPos climbFoot;
        long climbSince;
        // cascalheira
        boolean pitOff;
        BlockPos pitSite;
        Walker pitWalk;
        MineSession pitMine;
        String pitLease;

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
            isLog = Sources.blocks(item).stream()
                    .anyMatch(b -> Registries.BLOCK.getId(b).getPath().endsWith("_log"));
        }

        @Override
        void abort() {
            memWalk = null;
            targetWalk = null;
            if (pillar != null) {
                pillar.dismantleNow();
                pillar = null;
            }
            releaseMine(mine);
            releaseMine(pitMine);
            releasePit();
            if (mg != null) {
                mg.abort();
            }
        }

        private void releaseMine(MineSession s) {
            if (s != null) {
                s.cleanup();
                BuilderManager.leases(world).release(Long.toString(s.target.asLong()), rec.id);
            }
        }

        private void releasePit() {
            if (pitLease != null) {
                BuilderManager.leases(world).release(pitLease, rec.id);
                pitLease = null;
            }
        }

        @Override
        Result tick() {
            long now = world.getTime();
            boolean cutting = mine != null || climbTarget != null || isLog && !tree.isEmpty();
            if (stockCount(item) >= goal && !cutting) {
                tree.clear();
                if (mg != null) {
                    mg.finish(); // guarda o veio que sobrou para a próxima vez
                    mg = null;
                }
                releasePit();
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
            if (mg != null) {
                return tickMine(now);
            }
            if (memWalk != null) {
                return tickMemoryWalk(now);
            }
            if (targetWalk != null) {
                return tickTargetWalk(now);
            }
            if (cutting) {
                return tickCut(now);
            }
            if (info.get().kind() == GatherInfo.Kind.SHEEP) {
                return tickSheep(now);
            }
            if (!pitOff && !surfaceOnly && TerrainPit.isTerrain(item)) {
                return tickPit(now);
            }
            if (!mineDecided && Sources.mineFirst(item)) {
                if (surfaceOnly || !ModConfig.mineEnabled) {
                    markInfeasible(item, "só existe no subsolo");
                    lastError = "só existe no subsolo: " + shortId(item);
                    return Result.FAILED;
                }
                return startMine(now);
            }
            return tickSearch(now);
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
            mineDecided = true;
            releaseMine(mine);
            mine = null;
            finder = null;
            targetWalk = null;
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

        // ---------------------------------------------------------------- deslocamentos

        private Result tickMemoryWalk(long now) {
            setState(BuilderState.TRAVELING_TO_RESOURCE);
            targetText = shortId(item) + " (último local)";
            Walker.Status st = memWalk.tick(BuilderController.this, now, 2.5);
            if (st == Walker.Status.RUNNING) {
                return Result.RUNNING;
            }
            memWalk = null;
            if (st == Walker.Status.FAILED) {
                // não deu para chegar ao último local: procura de onde está
                cx = v.getBlockX();
                cz = v.getBlockZ();
                fromMemory = false;
                finder = null;
            }
            return Result.RUNNING;
        }

        private Result tickTargetWalk(long now) {
            setState(BuilderState.TRAVELING_TO_RESOURCE);
            targetText = shortId(item);
            Walker.Status st = targetWalk.tick(BuilderController.this, now, 2.0);
            if (st == Walker.Status.RUNNING) {
                return Result.RUNNING;
            }
            targetWalk = null;
            if (st == Walker.Status.FAILED && walkTarget != null) {
                rejected.add(walkTarget.asLong());
                tree.clear();
                treeBase = null;
                walkTarget = null;
                finder = null;
                return Result.RUNNING;
            }
            if (walkTarget != null && tree.isEmpty()) {
                BlockState s = world.getBlockState(walkTarget);
                if (s.isAir()) {
                    rejected.add(walkTarget.asLong());
                } else {
                    mine = new MineSession(BuilderController.this, walkTarget, s.getBlock(), true);
                }
            }
            walkTarget = null;
            return Result.RUNNING;
        }

        // ---------------------------------------------------------------- corte / mineração

        private Result tickCut(long now) {
            if (climbTarget != null) {
                return tickClimb(now);
            }
            if (mine == null) {
                while (!tree.isEmpty()) {
                    BlockPos p = tree.remove(0);
                    if (rejected.contains(p.asLong())) {
                        continue;
                    }
                    BlockState s = world.getBlockState(p);
                    if (isLog ? !s.isIn(BlockTags.LOGS) : !Sources.blocks(item).contains(s.getBlock())) {
                        continue;
                    }
                    if (!reachableOrClimb(p)) {
                        if (climbTarget != null) {
                            return Result.RUNNING; // vai subir de pilar até ele
                        }
                        rejected.add(p.asLong());
                        continue;
                    }
                    BuilderManager.leases(world).tryAcquire(Long.toString(p.asLong()), rec.id, now, 600);
                    mine = new MineSession(BuilderController.this, p, s.getBlock(), true);
                    lastFound = p;
                    break;
                }
                if (mine == null) {
                    if (isLog) {
                        endTree();
                    }
                    return Result.RUNNING;
                }
            }
            BlockPos target = mine.target;
            BlockState before = world.getBlockState(target);
            String cutWood = before.isIn(BlockTags.LOGS) ? woodOf(before) : null;
            MineSession.Result r = mine.tick();
            targetText = shortId(item) + (mine.percent() > 0 ? " (" + (int) mine.percent() + "%)" : "")
                    + (tree.isEmpty() ? "" : " +" + tree.size());
            if (r == MineSession.Result.RUNNING) {
                if (!isLog && buried(3)) {
                    // nunca se enterrar atrás de um recurso de superfície
                    releaseMine(mine);
                    mine = null;
                    rejected.add(target.asLong());
                    lastError = "parando de cavar para baixo atrás de " + shortId(item);
                    return minable() && !surfaceOnly && ModConfig.mineEnabled ? startMine(now) : Result.RUNNING;
                }
                return Result.RUNNING;
            }
            BuilderManager.leases(world).release(Long.toString(target.asLong()), rec.id);
            if (r == MineSession.Result.DONE) {
                remember(villageFor(), item, target);
                if (cutWood != null && treeWood == null) {
                    treeWood = cutWood;
                }
                // a próxima varredura começa daqui, e os blocos vizinhos já entram na fila
                cx = target.getX();
                cz = target.getZ();
                if (!isLog && stockCount(item) < goal) {
                    refillPatch(target);
                }
                mine = null;
                return Result.RUNNING;
            }
            if (mine.needsTool) {
                needsTool = true;
                lastError = mine.failReason;
                return Result.FAILED;
            }
            rejected.add(target.asLong());
            mine = null;
            return Result.RUNNING;
        }

        /** Árvore terminada: colhe uma folha (mudas), replanta na base e desce se estiver no alto. */
        private void endTree() {
            if (pillar != null) {
                pillar.dismantleNow();
                pillar = null;
            }
            if (treeBase != null) {
                harvestLeafNear(treeBase);
                replantIfTreeGone(treeBase, treeWood);
                // se subiu no tronco para cortar o alto, desce em vez de ficar no ar
                BlockPos g = groundPoint(v.getBlockX(), v.getBlockZ());
                if (g != null && v.getBlockY() - g.getY() > 3 && ModConfig.allowElevatedTeleport) {
                    nav.clear();
                    v.getNavigation().stop();
                    v.requestTeleport(g.getX() + 0.5, g.getY(), g.getZ() + 0.5);
                }
            }
            treeBase = null;
            treeWood = null;
            climbs = 0;
        }

        /** Abre espaço para ficar de pé em cima do tronco: tira as folhas do lugar (elas cairiam sozinhas). */
        /**
         * Os blocos do mesmo recurso grudados neste (o resto do banco de areia, do cascalho, do afloramento).
         * Sem isso o construtor pegava um bloco e refazia a varredura inteira para pegar o bloco do lado.
         */
        private void refillPatch(BlockPos around) {
            if (isLog || !tree.isEmpty()) {
                return;
            }
            Set<Block> want = new HashSet<>(Sources.blocks(item));
            ArrayDeque<BlockPos> queue = new ArrayDeque<>();
            Set<Long> seen = new HashSet<>();
            queue.add(around);
            seen.add(around.asLong());
            double reach2 = ModConfig.mineReach * ModConfig.mineReach * 4;
            while (!queue.isEmpty() && tree.size() < 24) {
                BlockPos p = queue.poll();
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            BlockPos n = p.add(dx, dy, dz);
                            if (!seen.add(n.asLong()) || rejected.contains(n.asLong())
                                    || n.getManhattanDistance(around) > 5
                                    || v.getEyePos().squaredDistanceTo(Vec3d.ofCenter(n)) > reach2) {
                                continue;
                            }
                            BlockState st = world.getBlockState(n);
                            if (!want.contains(st.getBlock())
                                    || !Natural.isNatural(world, n, st, data.projects())) {
                                continue;
                            }
                            tree.add(n.toImmutable());
                            queue.add(n.toImmutable());
                        }
                    }
                }
            }
        }

        private boolean clearPerch(BlockPos perch) {
            for (BlockPos p : new BlockPos[]{perch, perch.up()}) {
                BlockState s = world.getBlockState(p);
                if (s.isIn(BlockTags.LEAVES)) {
                    for (ItemStack d : Block.getDroppedStacks(s, world, p, world.getBlockEntity(p), v,
                            v.getMainHandStack())) {
                        String id = Tools.idOf(d);
                        if (id.endsWith("_sapling") || id.equals("minecraft:mangrove_propagule")
                                || id.equals("minecraft:stick") || id.equals("minecraft:apple")) {
                            receive(id, d.getCount());
                        }
                    }
                    world.breakBlock(p, false, v);
                }
            }
            return Stand.standable(world, perch);
        }

        /**
         * O tronco está ao alcance, ou dá para subir nele. Era aqui que a árvore ficava pela metade: do chão o
         * villager alcança uns 5 blocos de altura, então o resto do tronco ficava de pé. Agora ele se apoia no
         * próprio tronco (um bloco acima do alvo) e desce cortando.
         */
        private boolean reachableOrClimb(BlockPos p) {
            double reach = ModConfig.mineReach;
            if (v.getEyePos().squaredDistanceTo(Vec3d.ofCenter(p)) <= reach * reach) {
                return true;
            }
            BlockPos st = Stand.find(world, v, p, reach, false, false, Set.of(), 2);
            if (st != null && Math.abs(st.getY() - v.getBlockY()) <= 2 && Stand.pathExists(v, st)) {
                return true; // dá para chegar andando; o MineSession cuida da aproximação
            }
            if (!Pillar.enabled() && !ModConfig.allowElevatedTeleport) {
                return false;
            }
            climbFoot = Pillar.footFor(BuilderController.this, p);
            if (climbFoot == null) {
                return false;
            }
            climbTarget = p.toImmutable(); // o tickClimb levanta o pilar e volta aqui
            climbSince = 0;
            return false;
        }

        /** Sobe com pilar de terra até alcançar o alvo; teletransporte só se não houver material. */
        private Result tickClimb(long now) {
            setState(BuilderState.GATHERING_RESOURCE);
            targetText = "subindo até " + shortId(item);
            if (pillar == null) {
                pillar = new Pillar(BuilderController.this);
            }
            if (climbFoot != null && pillar.empty() && !v.getBlockPos().isWithinDistance(climbFoot, 1.8)) {
                if (climbSince == 0) {
                    climbSince = now;
                }
                nav.go(climbFoot, 1.2, now);
                if (now - climbSince > ModConfig.navTimeoutTicks) {
                    giveUpClimb();
                }
                return Result.RUNNING;
            }
            nav.clear();
            Pillar.Status st = Pillar.enabled() ? pillar.raise(climbTarget, ModConfig.mineReach, now)
                    : Pillar.Status.FAILED;
            if (st == Pillar.Status.RUNNING) {
                return Result.RUNNING;
            }
            if (st == Pillar.Status.ARRIVED) {
                startCut(climbTarget);
                return Result.RUNNING;
            }
            // sem material para o pilar: apoio no próprio tronco, como antes
            if (isLog && ModConfig.allowElevatedTeleport && climbs < 12) {
                BlockPos perch = climbTarget.up();
                if (Math.abs(perch.getY() - v.getBlockY()) <= 20 && clearPerch(perch)) {
                    climbs++;
                    nav.clear();
                    v.getNavigation().stop();
                    v.requestTeleport(perch.getX() + 0.5, perch.getY(), perch.getZ() + 0.5);
                    startCut(climbTarget);
                    return Result.RUNNING;
                }
            }
            giveUpClimb();
            return Result.RUNNING;
        }

        private void startCut(BlockPos p) {
            BlockState s = world.getBlockState(p);
            if (!s.isAir()) {
                mine = new MineSession(BuilderController.this, p, s.getBlock(), true);
            }
            climbTarget = null;
            climbFoot = null;
            climbSince = 0;
        }

        private void giveUpClimb() {
            if (climbTarget != null) {
                rejected.add(climbTarget.asLong());
            }
            climbTarget = null;
            climbFoot = null;
            climbSince = 0;
        }

        // ---------------------------------------------------------------- busca por varredura

        private boolean minable() {
            return Sources.minable(item);
        }

        /**
         * Até onde varrer. Recurso de caverna: só o raio "por perto" — não achando afloramento aqui, o caso é de
         * mina, não de caminhada. Madeira, areia e lã: raio amplo (a varredura é barata, só anda depois de achar).
         */
        private int scanRadius() {
            if (surfaceOnly) {
                return Math.min(ModConfig.surfaceSearchRadius, 24);
            }
            if (minable()) {
                return ModConfig.surfaceSearchRadius;
            }
            return ModConfig.surfaceMaxRadius;
        }

        /** Ponto de partida: o último local onde a vila conseguiu o recurso (indo até lá), senão a posição atual. */
        private void beginSearch(VillageRecord vil) {
            centered = true;
            cx = v.getBlockX();
            cz = v.getBlockZ();
            BlockPos r = surfaceOnly ? null : recall(vil, item);
            if (r == null) {
                return;
            }
            BlockPos g = groundPoint(r.getX(), r.getZ());
            if (g == null) {
                // o lugar lembrado está fora de alcance agora (chunk descarregado): procura daqui mesmo,
                // em vez de varrer anéis em volta de um ponto onde ele não está
                return;
            }
            fromMemory = true;
            cx = r.getX();
            cz = r.getZ();
            if (!v.getBlockPos().isWithinDistance(g, 16)) {
                memWalk = new Walker(surfacePoints(v.getBlockPos(), g), false);
            }
        }

        private Result tickSearch(long now) {
            VillageRecord vil = villageFor();
            setState(BuilderState.SEARCHING_RESOURCE);
            if (!centered) {
                beginSearch(vil);
                if (memWalk != null) {
                    return Result.RUNNING;
                }
            }
            double vx = vil.center.getX();
            double vz = vil.center.getZ();
            int zone = zoneProtects(item) ? zoneRadius(vil) : 0;
            int gap = ModConfig.minBuildingGap;
            int maxFromVillage = ModConfig.surfaceMaxDistance;
            if (finder != null && !finder.origin().isWithinDistance(v.getPos(), ModConfig.surfaceSearchRadius)) {
                // ele saiu de perto do ponto de partida (caminhada falhou, susto, etc.): recomeça de onde está
                finder = null;
                cx = v.getBlockX();
                cz = v.getBlockZ();
                fromMemory = false;
            }
            if (finder == null) {
                int oy = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, cx, cz);
                Set<Block> blocks = new HashSet<>(Sources.blocks(item));
                finder = new ResourceFinder(world, blocks, new BlockPos(cx, oy, cz), scanRadius(), rejected,
                        p -> !BuilderManager.leases(world).isHeldByOther(Long.toString(p.asLong()), rec.id, world.getTime())
                                && Natural.isNatural(world, p, world.getBlockState(p), data.projects()),
                        (x, z) -> !SearchHops.inZone(vx, vz, x, z, zone)
                                && !nearBuilding(vil, x, z, gap)
                                && Math.hypot(x - vx, z - vz) <= maxFromVillage);
                if (minable()) {
                    finder.outcrop();
                }
            }
            ResourceFinder.Found f = finder.tick(v, ModConfig.scanColumnsPerTick, 2);
            if (f != null) {
                onFound(f, now);
                return Result.RUNNING;
            }
            if (finder.exhausted()) {
                return nothingHere(vil, now);
            }
            targetText = shortId(item) + " (raio " + finder.radius() + ")";
            progress();
            return Result.RUNNING;
        }

        private void onFound(ResourceFinder.Found f, long now) {
            finder = null;
            lastFound = f.target();
            BlockState s = world.getBlockState(f.target());
            tree.clear();
            if (isLog && s.isIn(BlockTags.LOGS)) {
                // a árvore é cortada como unidade: nada de meio tronco para trás
                tree.addAll(Natural.treeLogs(world, f.target()));
                treeBase = tree.isEmpty() ? f.target() : tree.get(tree.size() - 1);
                treeWood = woodOf(s);
                climbs = 0;
            }
            cx = f.target().getX();
            cz = f.target().getZ();
            BuilderManager.leases(world).tryAcquire(Long.toString(f.target().asLong()), rec.id, now, 600);
            if (v.getBlockPos().getSquaredDistance(f.stand()) > 100) {
                walkTarget = f.target();
                targetWalk = new Walker(surfacePoints(v.getBlockPos(), f.stand()), false);
                progress();
                return;
            }
            if (tree.isEmpty()) {
                mine = new MineSession(BuilderController.this, f.target(), s.getBlock(), true);
            }
            progress();
        }

        /** A varredura não achou nada: madeira de bioma vizinho, mina, ou desistir com motivo claro. */
        private Result nothingHere(VillageRecord vil, long now) {
            finder = null;
            if (fromMemory && !rescanned) {
                // o último local secou: varre de onde ele está
                rescanned = true;
                fromMemory = false;
                cx = v.getBlockX();
                cz = v.getBlockZ();
                vil.lastResource.remove(item);
                data.markDirty();
                return Result.RUNNING;
            }
            if (isLog && switchWood(List.of(new int[]{cx, cz}))) {
                return Result.FAILED; // replaneja com a madeira dos biomas vizinhos
            }
            if (minable() && ModConfig.mineEnabled && !surfaceOnly) {
                return startMine(now);
            }
            markInfeasible(item, "nada num raio de " + scanRadius());
            lastError = "não achei " + shortId(item) + " num raio de " + scanRadius() + " blocos";
            return Result.FAILED;
        }

        // ---------------------------------------------------------------- cascalheira

        private void giveUpPit() {
            pitOff = true;
            releasePit();
        }

        private Result tickPit(long now) {
            VillageRecord vil = villageFor();
            Set<Block> blocks = new HashSet<>(Sources.blocks(item));
            if (pitLease == null) {
                pitLease = "pit:" + vil.id;
                if (!BuilderManager.leases(world).tryAcquire(pitLease, rec.id, now, 1200)) {
                    pitLease = null;
                    pitOff = true; // outro construtor está no poço: varredura normal
                    return Result.RUNNING;
                }
            }
            BuilderManager.leases(world).renew(pitLease, rec.id, now, 1200);
            if (!TerrainPit.ensure(world, data, vil)) {
                giveUpPit();
                return Result.RUNNING;
            }
            if (!vil.pit.equals(pitSite)) {
                if (!TerrainPit.yields(world, vil, blocks)) {
                    giveUpPit(); // o poço não tem esse bloco (areia numa vila de planície)
                    return Result.RUNNING;
                }
                pitSite = vil.pit;
            }
            if (pitMine == null) {
                BlockPos centre = TerrainPit.centre(vil);
                if (pitWalk == null && !v.getBlockPos().isWithinDistance(centre, 12)) {
                    pitWalk = new Walker(surfacePoints(v.getBlockPos(), centre), false);
                }
                if (pitWalk != null) {
                    setState(BuilderState.TRAVELING_TO_RESOURCE);
                    targetText = "cascalheira";
                    Walker.Status st = pitWalk.tick(BuilderController.this, now, 2.5);
                    if (st == Walker.Status.RUNNING) {
                        return Result.RUNNING;
                    }
                    pitWalk = null;
                    if (st == Walker.Status.FAILED) {
                        giveUpPit();
                        return Result.RUNNING;
                    }
                }
                setState(BuilderState.SEARCHING_RESOURCE);
                BlockPos cell = TerrainPit.nextCell(world, data, vil);
                if (cell == null) {
                    if (!TerrainPit.ensure(world, data, vil)) {
                        giveUpPit();
                    }
                    return Result.RUNNING;
                }
                pitMine = new MineSession(BuilderController.this, cell, world.getBlockState(cell).getBlock(), true);
                progress();
                return Result.RUNNING;
            }
            MineSession.Result r = pitMine.tick();
            targetText = shortId(item) + " (cascalheira)";
            if (r == MineSession.Result.RUNNING) {
                return Result.RUNNING;
            }
            if (r == MineSession.Result.FAILED) {
                if (pitMine.needsTool) {
                    needsTool = true;
                    lastError = pitMine.failReason;
                    pitMine.cleanup();
                    pitMine = null;
                    return Result.FAILED;
                }
                vil.pitDone++; // célula problemática: segue para a próxima
                data.markDirty();
            }
            pitMine.cleanup();
            pitMine = null;
            return Result.RUNNING;
        }

        // ---------------------------------------------------------------- lã

        private Result tickSheep(long now) {
            VillageRecord vil = villageFor();
            if (sheep == null || !sheep.isAlive() || sheep.isSheared()) {
                setState(BuilderState.SEARCHING_RESOURCE);
                if (!centered) {
                    beginSearch(vil);
                    if (memWalk != null) {
                        return Result.RUNNING;
                    }
                }
                int r = scanRadius();
                // ovelhas de criadouros da vila valem normalmente: não há filtro de zona aqui
                List<SheepEntity> l = world.getEntitiesByClass(SheepEntity.class,
                        new Box(cx - r, v.getY() - 48, cz - r, cx + r, v.getY() + 48, cz + r),
                        s -> s.isAlive() && !s.isSheared() && !s.isBaby() && s.getColor() == DyeColor.WHITE);
                if (l.isEmpty()) {
                    return nothingHere(vil, now);
                }
                l.sort(Comparator.comparingDouble(s -> s.squaredDistanceTo(v)));
                sheep = l.get(0);
            }
            if (v.squaredDistanceTo(sheep) > 576) {
                setState(BuilderState.TRAVELING_TO_RESOURCE);
                targetText = "ovelha";
                if (targetWalk == null) {
                    BlockPos g = groundPoint(sheep.getBlockX(), sheep.getBlockZ());
                    targetWalk = new Walker(surfacePoints(v.getBlockPos(), g != null ? g : sheep.getBlockPos()), false);
                }
                Walker.Status st = targetWalk.tick(BuilderController.this, now, 3.0);
                if (st != Walker.Status.RUNNING) {
                    targetWalk = null;
                }
                return Result.RUNNING;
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
            remember(vil, item, sheep.getBlockPos());
            sheep = null;
            return Result.RUNNING;
        }
    }

    /** Vai até o baú da vila e pega o material que a obra precisa. */
    final class DepotTask extends Task {
        final String item;
        final int want;
        final BlockPos depot;
        Walker walk;

        DepotTask(String item, int want, BlockPos depot) {
            this.item = item;
            this.want = want;
            this.depot = depot;
        }

        @Override
        BuilderState state() {
            return BuilderState.TRAVELING_TO_RESOURCE;
        }

        @Override
        void start() {
            goalText = shortId(item) + " do depósito";
            targetText = "depósito";
        }

        @Override
        Result tick() {
            long now = world.getTime();
            setState(BuilderState.TRAVELING_TO_RESOURCE);
            if (v.getEyePos().squaredDistanceTo(Vec3d.ofCenter(depot)) > 16) {
                if (walk == null) {
                    BlockPos g = groundPoint(depot.getX(), depot.getZ());
                    walk = new Walker(surfacePoints(v.getBlockPos(), g != null ? g : depot), false);
                }
                Walker.Status st = walk.tick(BuilderController.this, now, 2.0);
                if (st == Walker.Status.RUNNING) {
                    return Result.RUNNING;
                }
                walk = null;
                if (st == Walker.Status.FAILED) {
                    lastError = "não consegui chegar ao depósito";
                    return Result.FAILED;
                }
            }
            nav.clear();
            int got = Depot.take(world, depot, item, want);
            if (got <= 0) {
                lastError = "o depósito não tem mais " + shortId(item);
                return Result.FAILED;
            }
            receive(item, got);
            v.swingHand(Hand.MAIN_HAND);
            world.playSound(null, depot, SoundEvents.BLOCK_BARREL_OPEN, SoundCategory.BLOCKS, 0.6f, 1.1f);
            progress();
            return Result.DONE;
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

    /**
     * Caminho no padrão vanilla: converte o chão em dirt path (ou smooth sandstone, no deserto) célula por célula,
     * usando a pá, ligando a porta da obra ao sino ou à rede de caminhos já existente.
     */
    final class PathTask extends Task {
        int idx;
        int converted;
        boolean toolTried;
        Walker walk;
        BuilderState cur = BuilderState.TRAVELING_TO_BUILD_SITE;
        long travelSince;

        @Override
        BuilderState state() {
            return cur;
        }

        @Override
        void start() {
            goalText = "caminho da vila";
            targetText = shortId(Registries.BLOCK.getId(PathBuild.state(project.style).getBlock()).toString());
        }

        @Override
        Result tick() {
            long now = world.getTime();
            if (project == null || project.path.isEmpty()) {
                return Result.DONE;
            }
            setState(cur);
            while (idx < project.path.size() && (project.done.get(idx) || project.skipped.get(idx))) {
                idx++;
            }
            if (idx >= project.path.size()) {
                completeProject(now);
                return Result.DONE;
            }
            BlockPos cell = project.path.get(idx);
            if (!world.getChunkManager().isChunkLoaded(cell.getX() >> 4, cell.getZ() >> 4)) {
                project.skipped.set(idx);
                data.markDirty();
                return Result.RUNNING;
            }
            BlockState ground = world.getBlockState(cell);
            String style = project.style;
            if (PathBuild.isPath(ground, style)) {
                project.done.set(idx);
                data.markDirty();
                return Result.RUNNING;
            }
            if (!PathBuild.convertible(ground, style)) {
                project.skipped.set(idx); // o jogo também ignora blocos que não sejam terra/areia
                data.markDirty();
                return Result.RUNNING;
            }
            // pá: necessária para fazer o caminho (como o jogador faz)
            if (Tools.levels(v).getOrDefault(ToolFamily.SHOVEL, -1) < 0) {
                if (!toolTried) {
                    toolTried = true;
                    List<Task> ts = buildPlan("minecraft:wooden_shovel", 1, true, now);
                    if (ts != null) {
                        pushFront(ts);
                        return Result.RUNNING;
                    }
                }
                lastError = "sem pá para fazer o caminho";
                project.cooldownUntil = now + 2400;
                releaseProject();
                return Result.FAILED;
            }
            // material (só no deserto: smooth sandstone)
            String item = PathBuild.item(style);
            if (item != null && available(item) < 1) {
                int missing = 0;
                for (int i = idx; i < project.path.size(); i++) {
                    if (!project.done.get(i) && !project.skipped.get(i)) {
                        missing++;
                    }
                }
                List<Task> ts = buildPlan(item, Math.min(32, Math.max(1, missing)), false, now);
                if (ts == null) {
                    lastError = "sem material para o caminho: " + shortId(item);
                    project.cooldownUntil = now + 2400;
                    releaseProject();
                    return Result.FAILED;
                }
                pushFront(ts);
                return Result.RUNNING;
            }
            double reach = ModConfig.buildReach;
            if (v.getEyePos().squaredDistanceTo(Vec3d.ofCenter(cell)) > reach * reach) {
                cur = BuilderState.TRAVELING_TO_BUILD_SITE;
                targetText = "caminho";
                if (walk == null) {
                    walk = new Walker(surfacePoints(v.getBlockPos(), cell.up()), false);
                    travelSince = now;
                }
                Walker.Status st = walk.tick(BuilderController.this, now, 2.0);
                if (st != Walker.Status.RUNNING) {
                    walk = null;
                    if (st == Walker.Status.FAILED) {
                        project.skipped.set(idx);
                        data.markDirty();
                    }
                }
                return Result.RUNNING;
            }
            walk = null;
            nav.clear();
            cur = BuilderState.PLACING_BLOCK;
            // tira a vegetação de cima (grama alta, flores): o caminho precisa de ar acima
            BlockPos above = cell.up();
            BlockState up = world.getBlockState(above);
            if (!up.isAir()) {
                if (up.isReplaceable() && up.getFluidState().isEmpty()) {
                    world.breakBlock(above, false, v);
                } else {
                    project.skipped.set(idx);
                    data.markDirty();
                    return Result.RUNNING;
                }
            }
            equipShovel();
            v.getLookControl().lookAt(Vec3d.ofCenter(cell));
            world.setBlockState(cell, PathBuild.state(style), Block.NOTIFY_ALL);
            if (item != null) {
                consume(item, 1);
            }
            ItemStack hand = v.getMainHandStack();
            if (hand.isDamageable()) {
                hand.damage(1, v, EquipmentSlot.MAINHAND);
                if (hand.isEmpty()) {
                    v.equipStack(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
                    onToolBroken();
                }
            }
            world.playSound(null, cell, PathBuild.state(style).getSoundGroup().getPlaceSound(),
                    SoundCategory.BLOCKS, 0.8f, 0.9f);
            v.swingHand(Hand.MAIN_HAND);
            project.done.set(idx);
            data.markDirty();
            converted++;
            progress();
            idx++;
            return Result.RUNNING;
        }

        private void equipShovel() {
            int loc = Tools.findBest(v, ToolFamily.SHOVEL, 0);
            if (loc != Integer.MIN_VALUE && loc != Tools.MAIN) {
                Tools.equip(v, loc);
            }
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
        BlockPos spot;
        final Set<Long> badSpots = new HashSet<>();
        long travelSince;
        int placeFails;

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
            // a estação temporária FICA em pé: ela é recolhida quando a obra termina (tidyTempStations).
            // Quebrar e recolocar a cada receita era o que fazia bancada e fornalha disputarem o mesmo espaço.
            temp = false;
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
            if (station() != Station.NONE) {
                if (stationPos != null && !world.getBlockState(stationPos).isOf(stationBlock())) {
                    // a estação sumiu no meio do trabalho (outro villager, explosão, água...): arruma outra
                    if (temp) {
                        rec.tempStation = null;
                        data.markDirty();
                        temp = false;
                    }
                    stationPos = null;
                    ready = false;
                }
                if (!ready) {
                    return prepareStation(now);
                }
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
            if (stationPos == null && spot == null) {
                // estação temporária própria, ainda em pé?
                BlockPos own = rec.tempStations.get(Registries.BLOCK.getId(stationBlock()).toString());
                if (own != null && world.getChunkManager().isChunkLoaded(own.getX() >> 4, own.getZ() >> 4)) {
                    if (world.getBlockState(own).isOf(stationBlock()) && own.isWithinDistance(v.getPos(), 32)) {
                        stationPos = own;
                        temp = true;
                        if (station() == Station.FURNACE) {
                            leaseKey = Long.toString(own.asLong());
                            BuilderManager.leases(world).tryAcquire(leaseKey, rec.id, now, 400);
                            leaseRenew = now;
                        }
                    } else {
                        rec.tempStations.remove(Registries.BLOCK.getId(stationBlock()).toString());
                        data.markDirty();
                    }
                }
            }
            if (stationPos == null && spot == null) {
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
                        // espaço livre mais próximo com base sólida e seca (se ele estiver na água, em terra)
                        Set<Long> taken = new HashSet<>(badSpots);
                        rec.tempStations.values().forEach(bp2 -> {
                            taken.add(bp2.asLong());
                            for (Direction d : Direction.Type.HORIZONTAL) {
                                taken.add(bp2.offset(d).asLong()); // deixa espaço para chegar na outra estação
                            }
                        });
                        spot = Stand.placeSpot(world, v, stationBlock(), 5, taken);
                        if (spot == null) {
                            spot = Stand.placeSpot(world, v, stationBlock(), 12, taken);
                        }
                        if (spot == null) {
                            lastError = "sem espaço sólido para colocar a estação";
                            return Result.FAILED;
                        }
                        travelSince = now;
                    } else if (found != null) {
                        waitReason = "estação ocupada por outro construtor";
                        return Result.RUNNING;
                    } else {
                        lastError = "sem estação disponível";
                        return Result.FAILED;
                    }
                }
            }
            if (spot != null) {
                targetText = "espaço para a estação";
                double reach = ModConfig.buildReach;
                if (v.getEyePos().squaredDistanceTo(Vec3d.ofCenter(spot)) > reach * reach) {
                    BlockPos stand = Stand.standNextTo(world, spot);
                    if (stand == null || now - travelSince > ModConfig.navTimeoutTicks) {
                        badSpots.add(spot.asLong()); // não dá para chegar: outro espaço
                        spot = null;
                        return Result.RUNNING;
                    }
                    nav.go(stand, 1.4, now);
                    progress();
                    return Result.RUNNING;
                }
                nav.clear();
                if (!Stand.placeable(world, v, stationBlock(), spot) || !placeAt(spot)) {
                    // ficou ocupado nesse meio tempo (ou a colocação falhou): procura outro espaço
                    badSpots.add(spot.asLong());
                    spot = null;
                    if (++placeFails >= 8) {
                        lastError = "não consegui colocar a estação em nenhum espaço";
                        return Result.FAILED;
                    }
                    return Result.RUNNING;
                }
                spot = null;
                progress();
            }
            if (stationPos == null) {
                return Result.RUNNING;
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

        private boolean placeAt(BlockPos p) {
            String itemId = Registries.ITEM.getId(stationBlock().asItem()).toString();
            if (available(itemId) < 1 || !consume(itemId, 1)) {
                return false;
            }
            if (!world.setBlockState(p, stationBlock().getDefaultState(), Block.NOTIFY_ALL)) {
                addStock(itemId, 1);
                return false;
            }
            v.getLookControl().lookAt(Vec3d.ofCenter(p));
            v.swingHand(Hand.MAIN_HAND);
            rec.tempStations.put(Registries.BLOCK.getId(stationBlock()).toString(), p.toImmutable());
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
                if (idx >= bp.trimStart && project.retries < 2
                        && project.skipped.previousSetBit(bp.trimStart - 1) >= 0) {
                    // a casa ainda tem buraco na estrutura: nada de tocha e mobília antes das paredes
                    lastError = "faltam blocos da estrutura; o acabamento fica para depois";
                    completeProject(now);
                    return Result.DONE;
                }
                BlockPos pos = project.origin.add(bp.entries.get(idx).rel());
                BlockState want = effState(idx);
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
                String item = effItem(idx);
                if (item != null) {
                    if (infeasibleCount.getOrDefault(item, 0) >= 3 && !trySubstitute(item, now)) {
                        project.skipped.set(idx);
                        data.markDirty();
                        if (idx < bp.trimStart && project.retries < 2) {
                            // buraco na estrutura: para a passada aqui em vez de erguer o telhado sem parede
                            lastError = "sem " + shortId(item) + " para a estrutura; nova tentativa em 2 min";
                            completeProject(now);
                            return Result.DONE;
                        }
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
                if (world.getBlockState(pos).isOf(dev.villageexpansion.ModContent.BLUEPRINT_PLAN)) {
                    // a obra passa por cima do próprio plano: tira o registro antes, senão isso cancelaria a obra
                    SiteCommission.removePlan(world, project);
                }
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
                    BlockPos dp = project.origin.add(bp.entries.get(dep).rel());
                    BlockState ds = effState(dep);
                    if (world.getBlockState(dp) != ds) {
                        world.setBlockState(dp, ds, Block.NOTIFY_ALL);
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
            if (st != null) {
                return st;
            }
            BlockPos t = Stand.find(world, v, pos, ModConfig.buildReach, false, false, badStands, 3);
            if (t == null) {
                return null;
            }
            // alto demais para andar até lá: sobe de pilar (e desfaz quando a obra termina)
            if (Pillar.enabled() && t.getY() > v.getBlockY() + 1) {
                if (sitePillar == null) {
                    sitePillar = new Pillar(BuilderController.this);
                }
                if (sitePillar.hasMaterial() || !sitePillar.empty()) {
                    Pillar.Status r = sitePillar.raiseTo(t.getY(), world.getTime());
                    if (r != Pillar.Status.FAILED) {
                        elevated = true;
                        return r == Pillar.Status.ARRIVED ? t : null;
                    }
                }
            }
            if (ModConfig.allowElevatedTeleport) {
                v.requestTeleport(t.getX() + 0.5, t.getY(), t.getZ() + 0.5);
                elevated = true;
                return t;
            }
            return null;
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
