package dev.villageexpansion.ai;

import dev.villageexpansion.config.ModConfig;
import dev.villageexpansion.core.BuilderState;
import dev.villageexpansion.core.MinePlan;
import dev.villageexpansion.core.MiningMath;
import dev.villageexpansion.world.MineRecord;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.inventory.LootableInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.loot.LootTables;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/**
 * Escava uma coluna da mina por vez (3x3 de seção), vedando fluidos, e depois coloca os elementos da coluna:
 * suportes de madeira, tochas e baús com o loot das Minas Abandonadas. A geometria vem de {@link MinePlan}.
 */
final class MineWork {
    enum Status { RUNNING, COLUMN_DONE, FAILED }

    private enum Phase { DIG, SETTLE }

    private final BuilderController c;
    final MineRecord mine;
    final int segIdx;
    private final MinePlan.Seg seg;
    private int col;
    private List<int[]> cells = List.of();
    private int cellIdx;
    private Phase phase = Phase.DIG;
    private int passes;
    private long settleUntil;
    private List<MineHazards.Sign> signs = List.of();
    private BlockPos preparedFor;
    private float progress;
    private long lastTick;
    private int animStage = -1;
    private BlockPos animPos;
    private int probedCol = -1;
    boolean rerouted;
    private long standSince;
    private int standFails;
    String failReason = "";

    MineWork(BuilderController c, MineRecord mine, int segIdx) {
        this.c = c;
        this.mine = mine;
        this.segIdx = segIdx;
        this.seg = mine.seg(segIdx);
        this.col = mine.done(segIdx);
        loadColumn();
    }

    int column() {
        return col;
    }

    boolean finished() {
        return col >= seg.len();
    }

    /** Local de onde se escava a coluna atual: a coluna anterior (ou a célula de acesso, na coluna 0). */
    BlockPos standPos() {
        if (col > 0) {
            return MineRoute.floor(seg, col - 1);
        }
        boolean first = mine.segs.get(segIdx).parent < 0;
        int[] b = MinePlan.backCell(seg, first);
        return new BlockPos(b[0], b[1], b[2]);
    }

    private void loadColumn() {
        if (col < seg.len()) {
            cells = MinePlan.cells(seg, col);
        } else {
            cells = List.of();
        }
        cellIdx = 0;
        phase = Phase.DIG;
        passes = 0;
        progress = 0f;
        preparedFor = null;
        signs = List.of();
        standSince = 0;
        standFails = 0;
    }

    void cleanup() {
        if (animPos != null) {
            c.world.setBlockBreakingInfo(c.v.getId(), animPos, -1);
            animPos = null;
            animStage = -1;
        }
    }

    // ------------------------------------------------------------------ escavação

    private static boolean passable(ServerWorld w, BlockPos p) {
        BlockState s = w.getBlockState(p);
        return s.getFluidState().isEmpty() && s.getCollisionShape(w, p).isEmpty() && !s.isOf(Blocks.COBWEB);
    }

    Status tick(long now) {
        ServerWorld w = c.world;
        if (col >= seg.len()) {
            return Status.COLUMN_DONE;
        }
        if (col != probedCol) {
            probedCol = col;
            if (MineSite.rerouteIfFlooded(w, c.data, mine, segIdx)) {
                // mar/rio adiante: este trecho termina aqui e a escada segue noutra direção
                rerouted = true;
                cleanup();
                return Status.COLUMN_DONE;
            }
        }
        c.setState(BuilderState.DIGGING_MINE);
        BlockPos stand = standPos();
        Vec3d eye = c.v.getEyePos();
        if (phase == Phase.SETTLE) {
            if (now < settleUntil) {
                return Status.RUNNING;
            }
            boolean clear = true;
            for (int[] cell : cells) {
                if (!passable(w, new BlockPos(cell[0], cell[1], cell[2]))) {
                    clear = false;
                    break;
                }
            }
            if (!clear && passes < 8) {
                passes++;
                cellIdx = 0;
                phase = Phase.DIG;
                return Status.RUNNING;
            }
            return finishColumn(now);
        }
        // pula as células já livres
        while (cellIdx < cells.size()) {
            int[] cell = cells.get(cellIdx);
            BlockPos p = new BlockPos(cell[0], cell[1], cell[2]);
            if (passable(w, p)) {
                cellIdx++;
                preparedFor = null;
                progress = 0f;
                continue;
            }
            break;
        }
        if (cellIdx >= cells.size()) {
            phase = Phase.SETTLE;
            settleUntil = now + 12;
            return Status.RUNNING;
        }
        int[] cell = cells.get(cellIdx);
        BlockPos target = new BlockPos(cell[0], cell[1], cell[2]);
        double reach = ModConfig.mineReach;
        if (eye.squaredDistanceTo(Vec3d.ofCenter(target)) > reach * reach) {
            return approach(stand, now);
        }
        c.nav.clear();
        standSince = 0;
        // fluido encostado: veda antes de quebrar
        if (preparedFor == null || !preparedFor.equals(target)) {
            MineHazards.Prep prep = MineHazards.prepare(c, target);
            signs = prep.signs();
            preparedFor = target.toImmutable();
            if (!prep.ok()) {
                // sem material para conter a água: não abre esse ponto agora
                failReason = "sem material para vedar a água";
                cleanup();
                return Status.FAILED;
            }
            if (!w.getFluidState(target).isEmpty()) {
                return Status.RUNNING;
            }
        }
        BlockState cs = w.getBlockState(target);
        if (cs.isAir()) {
            return Status.RUNNING;
        }
        float hardness = cs.getHardness(w, target);
        if (hardness < 0) {
            failReason = "bloco indestrutível na mina";
            cleanup();
            return Status.FAILED;
        }
        c.equipForBlock(cs);
        ItemStack hand = c.v.getMainHandStack();
        boolean harvest = !cs.isToolRequired() || hand.isSuitableFor(cs);
        if (animPos != null && !animPos.equals(target)) {
            w.setBlockBreakingInfo(c.v.getId(), animPos, -1);
            animStage = -1;
        }
        animPos = target.toImmutable();
        float speed = hand.getMiningSpeedMultiplier(cs) * ModConfig.mineSpeedMultiplier;
        float delta = MiningMath.breakDeltaPerTick(hardness, speed, harvest);
        long elapsed = lastTick == 0 ? 1 : Math.min(5, now - lastTick);
        lastTick = now;
        progress = MiningMath.advance(progress, delta, elapsed);
        c.v.getLookControl().lookAt(Vec3d.ofCenter(target));
        if (now % 6 == 0) {
            c.v.swingHand(Hand.MAIN_HAND);
        }
        int stage = Math.min(9, (int) (progress * 10));
        if (stage != animStage) {
            animStage = stage;
            w.setBlockBreakingInfo(c.v.getId(), target, stage);
            c.progress();
        }
        if (progress < 1f) {
            return Status.RUNNING;
        }
        List<ItemStack> drops = harvest
                ? Block.getDroppedStacks(cs, w, target, w.getBlockEntity(target), c.v, hand) : List.of();
        w.breakBlock(target, false, c.v);
        w.setBlockBreakingInfo(c.v.getId(), target, -1);
        MineHazards.place(w, signs);
        signs = List.of();
        progress = 0f;
        animPos = null;
        animStage = -1;
        preparedFor = null;
        for (ItemStack d : drops) {
            keep(d);
        }
        if (hand.isDamageable()) {
            hand.damage(1, c.v, EquipmentSlot.MAINHAND);
            if (hand.isEmpty()) {
                c.v.equipStack(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
                c.onToolBroken();
            }
        }
        c.progress();
        return Status.RUNNING;
    }

    /** Guarda só o que serve (pedregulho, minérios, carvão...); terra, cascalho e afins são descartados. */
    private void keep(ItemStack d) {
        String id = Tools.idOf(d);
        boolean useful = id.endsWith("cobblestone") || id.equals("minecraft:cobbled_deepslate")
                || id.startsWith("minecraft:raw_") || id.equals("minecraft:coal") || id.equals("minecraft:diamond")
                || id.equals("minecraft:andesite") || id.equals("minecraft:diorite") || id.equals("minecraft:granite")
                || id.equals("minecraft:obsidian") || id.equals("minecraft:flint")
                || id.equals("minecraft:redstone") || id.equals("minecraft:lapis_lazuli")
                || id.equals("minecraft:emerald") || id.equals("minecraft:sand") || id.equals("minecraft:clay_ball");
        if (!useful) {
            return;
        }
        if (id.endsWith("cobblestone") || id.equals("minecraft:cobbled_deepslate")) {
            if (c.stockCount(id) >= 256) {
                return;
            }
        }
        c.receive(id, d.getCount());
    }

    private Status approach(BlockPos stand, long now) {
        c.setState(BuilderState.DIGGING_MINE);
        if (standSince == 0) {
            standSince = now;
        }
        c.nav.go(stand, 1.4, now);
        if (now - standSince > ModConfig.navTimeoutTicks) {
            standFails++;
            standSince = now;
            if (standFails >= 2) {
                if (ModConfig.mineTeleportFallback && standFails <= 3) {
                    c.v.getNavigation().stop();
                    c.v.refreshPositionAndAngles(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5, c.v.getYaw(), 0f);
                    c.progress();
                } else {
                    failReason = "não consegue chegar ao ponto de escavação";
                    return Status.FAILED;
                }
            }
        }
        return Status.RUNNING;
    }

    // ------------------------------------------------------------------ fim de coluna e elementos

    private Status finishColumn(long now) {
        ServerWorld w = c.world;
        // piso firme: se a coluna cai sobre uma caverna/fluido, coloca pedregulho sob o centro
        BlockPos floor = MineRoute.floor(seg, col).down();
        BlockState fs = w.getBlockState(floor);
        if (!fs.isSideSolidFullSquare(w, floor, Direction.UP)) {
            if (!w.getFluidState(floor).isEmpty()) {
                MineHazards.Prep prep = MineHazards.prepare(c, floor);
                if (!prep.signs().isEmpty()) {
                    List<MineHazards.Sign> all = new ArrayList<>(signs);
                    all.addAll(prep.signs());
                    signs = all;
                }
            }
            if (c.consume("minecraft:cobblestone", 1)) {
                w.setBlockState(floor, Blocks.COBBLESTONE.getDefaultState());
            }
        }
        boolean allFeatures = finishShell(col) & placeFeatures(col);
        if (segIdx == 0 && col >= 1) {
            MineEntrance.build(c, mine); // boca enfeitada; tenta de novo enquanto faltar madeira
        }
        MineRecord.SegData d = mine.segs.get(segIdx);
        d.done = col + 1;
        if (allFeatures && d.fdone == col) {
            d.fdone = col + 1;
        }
        col++;
        c.data.markDirty();
        c.progress();
        loadColumn();
        return Status.COLUMN_DONE;
    }

    /**
     * Acabamento: fecha com pedregulho os buracos da parede, do piso e do teto da coluna (inclusive onde aparece
     * água ou lava). É o que dá à mina o aspecto de obra feita, em vez de um túnel cheio de brechas para cavernas.
     */
    boolean finishShell(int column) {
        ServerWorld w = c.world;
        boolean all = true;
        for (int[] cell : MinePlan.shell(seg, column)) {
            BlockPos p = new BlockPos(cell[0], cell[1], cell[2]);
            if (!w.getChunkManager().isChunkLoaded(p.getX() >> 4, p.getZ() >> 4)) {
                continue;
            }
            BlockState st = w.getBlockState(p);
            boolean hole = st.isAir() || st.isReplaceable() || !st.getFluidState().isEmpty()
                    || st.getCollisionShape(w, p).isEmpty();
            if (!hole) {
                continue;
            }
            String id = finishMaterial();
            if (id == null) {
                all = false;
                break;
            }
            Identifier i = Identifier.tryParse(id);
            if (i == null || !Registries.BLOCK.containsId(i) || !c.consume(id, 1)) {
                all = false;
                break;
            }
            w.setBlockState(p, Registries.BLOCK.get(i).getDefaultState(), Block.NOTIFY_ALL);
        }
        c.progress();
        return all;
    }

    /** Pedregulho para o acabamento (ou deepslate, se for o que tem), sem tocar no material da obra. */
    private String finishMaterial() {
        for (String id : new String[]{"minecraft:cobblestone", "minecraft:cobbled_deepslate"}) {
            if (spare(c, id) > 0) {
                return id;
            }
        }
        return null;
    }

    /** Coloca suportes, tochas e baús da coluna; devolve false se faltou material (fica para uma revisita). */
    boolean placeFeatures(int column) {
        ServerWorld w = c.world;
        boolean all = true;
        for (MinePlan.Feat f : MinePlan.features(seg, column)) {
            BlockPos p = new BlockPos(f.x(), f.y(), f.z());
            BlockState cur = w.getBlockState(p);
            boolean free = cur.isAir() || cur.isReplaceable();
            switch (f.type()) {
                case POST: {
                    if (!free) {
                        break;
                    }
                    Block b = woodBlock("fence");
                    if (b == null) {
                        all = false;
                        break;
                    }
                    w.setBlockState(p, b.getDefaultState());
                    break;
                }
                case BEAM: {
                    if (!free) {
                        break;
                    }
                    Block b = woodBlock("planks");
                    if (b == null) {
                        all = false;
                        break;
                    }
                    w.setBlockState(p, b.getDefaultState());
                    break;
                }
                case TORCH: {
                    if (!free) {
                        break;
                    }
                    BlockState st = Blocks.WALL_TORCH.getDefaultState().with(Properties.HORIZONTAL_FACING, face(f.dir()));
                    if (!st.canPlaceAt(w, p)) {
                        break;
                    }
                    if (spare(c, "minecraft:torch") < 1) {
                        all = false;
                        break;
                    }
                    c.consume("minecraft:torch", 1);
                    w.setBlockState(p, st);
                    break;
                }
                case SLEEPER: {
                    // piso de tábuas sob a moldura: troca o pedregulho do acabamento
                    if (cur.isOf(Blocks.CHEST) || cur.getBlock() instanceof net.minecraft.block.SignBlock) {
                        break;
                    }
                    Block b = woodBlock("planks");
                    if (b == null) {
                        all = false;
                        break;
                    }
                    w.setBlockState(p, b.getDefaultState());
                    break;
                }
                case CHEST: {
                    if (!free) {
                        break;
                    }
                    BlockState st = Blocks.CHEST.getDefaultState().with(Properties.HORIZONTAL_FACING, face(f.dir()));
                    if (!st.canPlaceAt(w, p)) {
                        break;
                    }
                    w.setBlockState(p, st);
                    LootableInventory.setLootTable(w, w.random, p, LootTables.ABANDONED_MINESHAFT_CHEST);
                    break;
                }
                default:
                    break;
            }
        }
        c.progress();
        return all;
    }

    static Direction face(int dir) {
        switch (dir & 3) {
            case 0:
                return Direction.EAST;
            case 1:
                return Direction.SOUTH;
            case 2:
                return Direction.WEST;
            default:
                return Direction.NORTH;
        }
    }

    /** Bloco de madeira (cerca/tábua) para o qual há material: madeira do projeto primeiro, depois as demais. */
    private Block woodBlock(String kind) {
        List<String> order = new ArrayList<>();
        if (c.project != null && c.project.wood != null) {
            order.add(c.project.wood);
        }
        order.add("oak");
        for (String wd : dev.villageexpansion.core.BiomePalette.WOODS) {
            if (!order.contains(wd)) {
                order.add(wd);
            }
        }
        for (String wd : order) {
            String id = "minecraft:" + wd + "_" + kind;
            if (spare(c, id) >= 1) {
                Identifier i = Identifier.tryParse(id);
                if (i != null && Registries.BLOCK.containsId(i) && c.consume(id, 1)) {
                    return Registries.BLOCK.get(i);
                }
            }
        }
        return null;
    }

    /** Quantidade em mãos além do que a casa em construção ainda precisa (a mina não rouba material da casa). */
    static int spare(BuilderController c, String id) {
        int reserve = 0;
        if (c.project != null && c.bp != null) {
            reserve = c.needOf(id);
        }
        return c.available(id) - reserve;
    }

    static boolean hasSupplies(BuilderController c) {
        if (spare(c, "minecraft:torch") > 0) {
            return true;
        }
        for (String wd : dev.villageexpansion.core.BiomePalette.WOODS) {
            if (spare(c, "minecraft:" + wd + "_fence") > 0 || spare(c, "minecraft:" + wd + "_planks") > 0) {
                return true;
            }
        }
        return false;
    }

    /** Revisita: coloca os elementos que ficaram faltando (por falta de material) em colunas já escavadas. */
    static boolean retrofit(BuilderController c, MineRecord m, int segIdx) {
        MineRecord.SegData d = m.segs.get(segIdx);
        MineWork w = new MineWork(c, m, segIdx);
        boolean any = false;
        while (d.fdone < d.done) {
            if (!(w.finishShell(d.fdone) & w.placeFeatures(d.fdone))) {
                break;
            }
            d.fdone++;
            any = true;
        }
        if (any) {
            c.data.markDirty();
        }
        return d.fdone >= d.done;
    }
}
