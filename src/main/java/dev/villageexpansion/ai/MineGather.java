package dev.villageexpansion.ai;

import dev.villageexpansion.config.ModConfig;
import dev.villageexpansion.core.BuilderState;
import dev.villageexpansion.core.LeaseManager;
import dev.villageexpansion.core.ToolFamily;
import dev.villageexpansion.world.MineRecord;
import dev.villageexpansion.world.VillageRecord;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import dev.villageexpansion.world.Project;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;

/**
 * Coleta de um item na mina compartilhada da vila: entra pela rota da mina, procura o minério exposto,
 * e, se não houver, escava a próxima coluna do próximo corredor e procura de novo.
 */
final class MineGather {
    enum Result { RUNNING, FAILED }

    private enum S { PICK, ENTER_SURFACE, ENTER_MINE, SEARCH, ORE, ROUTE, DIG, RETROFIT }

    private final BuilderController c;
    private final String item;
    private final Set<Block> blocks;
    private final Set<Long> rejected;
    private final int wantY;
    private final Set<Integer> retrofitSkipped = new HashSet<>();

    private S s = S.PICK;
    private MineRecord m;
    private MineRecord.Level level;
    private Walker surfaceWalk;
    private Walker walker;
    private ResourceFinder finder;
    private MineSession ore;
    private MineWork work;
    private final List<BlockPos> vein = new ArrayList<>();
    private BlockPos lastOre;
    private int opened;
    private int retrofitSeg = -1;
    private int sinceScan;
    private long waitSince;
    boolean needsTool;
    /** Falha passageira (ex.: mina ocupada): não conta como "recurso indisponível". */
    boolean transientFail;
    String failReason = "";
    String statusText = "";

    MineGather(BuilderController c, String item, Set<Block> blocks, Set<Long> rejected) {
        this.c = c;
        this.item = item;
        this.blocks = blocks;
        this.rejected = rejected;
        this.wantY = Sources.preferredY(item);
    }

    float percent() {
        return ore != null ? ore.percent() : 0f;
    }

    void abort() {
        if (ore != null) {
            ore.cleanup();
            BuilderManager.leases(c.world).release(Long.toString(ore.target.asLong()), c.rec.id);
        }
        if (work != null) {
            work.cleanup();
        }
        if (m != null && work != null) {
            BuilderManager.leases(c.world).release(MineSite.segKey(m, work.segIdx), c.rec.id);
        }
    }

    private Result fail(String why) {
        failReason = why;
        abort();
        return Result.FAILED;
    }

    Result tick(long now) {
        if (!ModConfig.mineEnabled) {
            return fail("minas desativadas na configuração");
        }
        VillageRecord vil = c.villageNow();
        LeaseManager<String> leases = BuilderManager.leases(c.world);
        switch (s) {
            case PICK:
                return pick(vil, leases, now);
            case ENTER_SURFACE:
                return enterSurface(now);
            case ENTER_MINE:
                return enterMine(now);
            case SEARCH:
                return search(leases, now);
            case ORE:
                return ore(leases, now);
            case ROUTE:
                return route(leases, now);
            case RETROFIT:
                return retrofit(now);
            default:
                return dig(leases, now);
        }
    }

    // ------------------------------------------------------------------ preparação

    private Result pick(VillageRecord vil, LeaseManager<String> leases, long now) {
        c.setState(BuilderState.TRAVELING_TO_MINE);
        m = c.data.mineOf(vil.id);
        if (m == null) {
            if (!leases.tryAcquire(MineSite.createKey(vil), c.rec.id, now, 600)) {
                c.waitReason = "outro construtor está escolhendo o local da mina";
                c.progress();
                return Result.RUNNING;
            }
            m = MineSite.create(c.world, c.data, vil, wantY);
            leases.release(MineSite.createKey(vil), c.rec.id);
            if (m == null) {
                return fail("sem terreno adequado para a entrada da mina");
            }
        }
        if (Tools.levels(c.v).getOrDefault(ToolFamily.PICKAXE, -1) < 0) {
            needsTool = true;
            return fail("ferramenta insuficiente: picareta para entrar na mina");
        }
        level = MineSite.levelFor(c.world, c.data, m, wantY);
        BlockPos remembered = vil.veins.get(item);
        if (remembered != null && !blocks.contains(c.world.getBlockState(remembered).getBlock())) {
            vil.veins.remove(item); // o veio acabou (outro construtor, ou outra coisa)
            c.data.markDirty();
            remembered = null;
        }
        veinTarget = remembered;
        BlockPos here = c.v.getBlockPos();
        int[] loc = MineRoute.locate(m, here, 5);
        boolean inside = loc != null && here.getY() < m.entrance.getY() - 1;
        int[] to = hubTarget();
        if (inside) {
            List<BlockPos> pts = to == null ? List.of() : MineRoute.path(m, loc[0], loc[1], to[0], to[1]);
            walker = new Walker(pts, true);
            s = S.ENTER_MINE;
            return Result.RUNNING;
        }
        surfaceWalk = new Walker(c.surfacePoints(here, m.entrance), false);
        List<BlockPos> pts = to == null ? List.of() : MineRoute.path(m, 0, 0, to[0], to[1]);
        walker = new Walker(pts, true);
        s = S.ENTER_SURFACE;
        return Result.RUNNING;
    }

    private BlockPos veinTarget;

    /** Destino da entrada: o veio guardado, o patamar do nível desejado, ou o ponto mais avançado da mina. */
    private int[] hubTarget() {
        if (veinTarget != null) {
            int[] near = MineRoute.locate(m, veinTarget, 16);
            if (near != null) {
                return near;
            }
            veinTarget = null;
        }
        if (m.done(level.hubSeg) >= 2) {
            return new int[]{level.hubSeg, 1};
        }
        for (int i = m.segs.size() - 1; i >= 0; i--) {
            if (m.done(i) > 0) {
                return new int[]{i, m.done(i) - 1};
            }
        }
        return null;
    }

    private Result enterSurface(long now) {
        c.setState(BuilderState.TRAVELING_TO_MINE);
        c.targetText = "mina";
        Walker.Status st = surfaceWalk.tick(c, now, 1.8);
        if (st == Walker.Status.FAILED) {
            return fail("não consegue chegar à entrada da mina");
        }
        if (st == Walker.Status.ARRIVED) {
            s = S.ENTER_MINE;
        }
        return Result.RUNNING;
    }

    private Result enterMine(long now) {
        c.setState(BuilderState.TRAVELING_TO_MINE);
        Walker.Status st = walker.tick(c, now, 1.8);
        if (st == Walker.Status.FAILED) {
            return fail("não consegue descer pela mina");
        }
        if (st == Walker.Status.ARRIVED) {
            walker = null;
            startSearch();
        }
        return Result.RUNNING;
    }

    // ------------------------------------------------------------------ busca de minério

    private void startSearch() {
        s = S.SEARCH;
        finder = null;
    }

    private Result search(LeaseManager<String> leases, long now) {
        c.setState(BuilderState.SEARCHING_RESOURCE);
        if (finder == null) {
            finder = new ResourceFinder(c.world, blocks, c.v.getBlockPos(), 9, rejected,
                    p -> !leases.isHeldByOther(Long.toString(p.asLong()), c.rec.id, c.world.getTime()))
                    .underground();
        }
        ResourceFinder.Found f = finder.tick(c.v, 24, 2);
        if (f != null) {
            leases.tryAcquire(Long.toString(f.target().asLong()), c.rec.id, now, 600);
            ore = new MineSession(c, f.target(), c.world.getBlockState(f.target()).getBlock(), true);
            finder = null;
            s = S.ORE;
            c.progress();
            return Result.RUNNING;
        }
        if (finder.exhausted()) {
            finder = null;
            if (work != null) {
                s = S.DIG;
            } else {
                int rs = retrofitCandidate();
                if (rs >= 0) {
                    retrofitSeg = rs;
                    MineRecord.SegData d = m.segs.get(rs);
                    BlockPos here = c.v.getBlockPos();
                    int[] loc = MineRoute.locate(m, here, 6);
                    if (loc == null) {
                        s = S.PICK;
                        return Result.RUNNING;
                    }
                    walker = new Walker(MineRoute.path(m, loc[0], loc[1], rs, d.fdone), true);
                    s = S.RETROFIT;
                } else {
                    s = S.ROUTE;
                }
            }
        } else {
            c.progress();
        }
        return Result.RUNNING;
    }

    private Result ore(LeaseManager<String> leases, long now) {
        MineSession.Result r = ore.tick();
        c.targetText = item;
        if (r == MineSession.Result.RUNNING) {
            return Result.RUNNING;
        }
        BlockPos target = ore.target;
        leases.release(Long.toString(target.asLong()), c.rec.id);
        if (r == MineSession.Result.FAILED) {
            if (ore.needsTool) {
                needsTool = true;
                return fail(ore.failReason);
            }
            rejected.add(target.asLong());
        } else {
            lastOre = target;
            queueVein(target);
        }
        ore = null;
        // o veio continua: mina o resto antes de sair procurando outro
        while (!vein.isEmpty()) {
            BlockPos p = vein.remove(0);
            if (rejected.contains(p.asLong())) {
                continue;
            }
            BlockState st = c.world.getBlockState(p);
            if (!blocks.contains(st.getBlock())) {
                continue;
            }
            leases.tryAcquire(Long.toString(p.asLong()), c.rec.id, now, 600);
            ore = new MineSession(c, p, st.getBlock(), true);
            return Result.RUNNING;
        }
        startSearch();
        return Result.RUNNING;
    }

    /** Blocos do mesmo minério grudados neste (o resto do veio). */
    private void queueVein(BlockPos around) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    BlockPos n = around.add(dx, dy, dz);
                    if (rejected.contains(n.asLong()) || vein.contains(n)) {
                        continue;
                    }
                    if (blocks.contains(c.world.getBlockState(n).getBlock())) {
                        vein.add(n.toImmutable());
                    }
                }
            }
        }
    }

    /** Sobrou veio quando ele foi embora? Fica guardado para a próxima vez que a vila precisar. */
    void finish() {
        BlockPos spot = null;
        if (!vein.isEmpty()) {
            spot = vein.get(0);
        } else if (lastOre != null) {
            queueVein(lastOre);
            spot = vein.isEmpty() ? null : vein.get(0);
        }
        VillageRecord vil = c.villageNow();
        if (spot != null) {
            vil.veins.put(item, spot);
            ModConfig.LOG.info("Veio de {} não terminou em {}: guardado para depois", item, spot);
        } else {
            vil.veins.remove(item);
        }
        c.data.markDirty();
        abort();
    }

    // ------------------------------------------------------------------ revisita para tochas e suportes

    private int retrofitCandidate() {
        if (!MineWork.hasSupplies(c)) {
            return -1;
        }
        for (int i = 0; i < m.segs.size(); i++) {
            MineRecord.SegData d = m.segs.get(i);
            if (d.fdone < d.done && !retrofitSkipped.contains(i)) {
                return i;
            }
        }
        return -1;
    }

    private Result retrofit(long now) {
        c.setState(BuilderState.DIGGING_MINE);
        c.targetText = "tochas e suportes";
        Walker.Status st = walker.tick(c, now, 1.8);
        if (st == Walker.Status.FAILED) {
            retrofitSkipped.add(retrofitSeg);
            s = S.ROUTE;
            return Result.RUNNING;
        }
        if (st == Walker.Status.ARRIVED) {
            walker = null;
            MineWork.retrofit(c, m, retrofitSeg);
            retrofitSkipped.add(retrofitSeg);
            s = S.ROUTE;
        }
        return Result.RUNNING;
    }

    // ------------------------------------------------------------------ escavação

    private Result route(LeaseManager<String> leases, long now) {
        c.setState(BuilderState.DIGGING_MINE);
        // a casa vem primeiro: a mina só ganha corredor novo se houver obra pendente precisando de material,
        // e no máximo alguns por viagem — o resto fica para quando a vila precisar de novo
        boolean pendingHouse = c.project != null && c.project.status != Project.Status.COMPLETED;
        boolean allowNew = pendingHouse && opened < ModConfig.mineCorridorsPerTrip;
        int before = m.segs.size();
        int unit = MineSite.pickUnit(c.world, c.data, m, wantY, c.rec.id, now, leases, allowNew);
        if (m.segs.size() > before) {
            opened++;
        }
        if (unit == -2) {
            return fail("mina esgotada: sem mais corredores possíveis");
        }
        if (unit == -1) {
            if (!allowNew) {
                transientFail = true;
                return fail(pendingHouse ? "a mina já foi estendida o bastante nesta ida"
                        : "sem obra pendente: a mina fica para quando precisar");
            }
            if (waitSince == 0) {
                waitSince = now;
            }
            c.waitReason = "aguardando outro construtor terminar um trecho da mina";
            if (now - waitSince > 12000) {
                transientFail = true;
                return fail("trechos da mina ocupados por muito tempo");
            }
            c.progress();
            return Result.RUNNING;
        }
        waitSince = 0;
        work = new MineWork(c, m, unit);
        MineRecord.SegData d = m.segs.get(unit);
        BlockPos here = c.v.getBlockPos();
        int[] loc = MineRoute.locate(m, here, 6);
        if (loc == null && m.done(0) > 0) {
            leases.release(MineSite.segKey(m, unit), c.rec.id);
            work = null;
            s = S.PICK;
            return Result.RUNNING;
        }
        List<BlockPos> pts = new ArrayList<>();
        if (loc != null) {
            int ts = d.parent;
            int tc = d.attach;
            if (work.column() > 0) {
                ts = unit;
                tc = work.column() - 1;
            }
            if (ts >= 0) {
                pts.addAll(MineRoute.path(m, loc[0], loc[1], ts, tc));
            }
        }
        pts.add(work.standPos());
        walker = new Walker(pts, true);
        s = S.DIG;
        return Result.RUNNING;
    }

    private Result dig(LeaseManager<String> leases, long now) {
        c.setState(BuilderState.DIGGING_MINE);
        if (walker != null) {
            Walker.Status st = walker.tick(c, now, 1.6);
            if (st == Walker.Status.FAILED) {
                leases.release(MineSite.segKey(m, work.segIdx), c.rec.id);
                work = null;
                return fail("não consegue chegar ao trecho da mina");
            }
            if (st == Walker.Status.ARRIVED) {
                walker = null;
            }
            return Result.RUNNING;
        }
        c.targetText = "corredor " + work.segIdx + " col " + work.column();
        if (now % 100 == 0) {
            leases.renew(MineSite.segKey(m, work.segIdx), c.rec.id, now, 1200);
        }
        MineWork.Status st = work.tick(now);
        if (st == MineWork.Status.RUNNING) {
            return Result.RUNNING;
        }
        if (st == MineWork.Status.FAILED) {
            String why = work.failReason;
            leases.release(MineSite.segKey(m, work.segIdx), c.rec.id);
            work.cleanup();
            work = null;
            return fail(why);
        }
        if (work.rerouted) {
            // a escada virou por causa de água: este trecho acabou, pega o próximo (o patamar da curva)
            leases.release(MineSite.segKey(m, work.segIdx), c.rec.id);
            work = null;
            sinceScan = 0;
            s = S.ROUTE;
            return Result.RUNNING;
        }
        // coluna concluída
        sinceScan++;
        if (work.finished()) {
            leases.release(MineSite.segKey(m, work.segIdx), c.rec.id);
            work = null;
            sinceScan = 0;
            startSearch();
        } else if (sinceScan >= 2) {
            sinceScan = 0;
            startSearch();
        } else {
            walker = null;
        }
        return Result.RUNNING;
    }
}
