package dev.villageexpansion.ai;

import dev.villageexpansion.config.ModConfig;
import dev.villageexpansion.core.LeaseManager;
import dev.villageexpansion.core.MinePlan;
import dev.villageexpansion.world.BuilderSavedData;
import dev.villageexpansion.world.MineRecord;
import dev.villageexpansion.world.Project;
import dev.villageexpansion.world.VillageRecord;
import java.util.UUID;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/**
 * Escolha do local da entrada, criação da mina da vila e dos níveis/corredores, e escolha do próximo trecho a escavar.
 * Há UMA mina por vila: os demais construtores só acrescentam corredores (ou níveis mais fundos).
 */
final class MineSite {
    private MineSite() {
    }

    static final int MIN_DEPTH = 22;

    static String createKey(VillageRecord v) {
        return "minecreate:" + v.id;
    }

    static String segKey(MineRecord m, int seg) {
        return "mineseg:" + m.id + ":" + seg;
    }

    /** Distância mínima da entrada ao centro da vila: nunca dentro da zona das casas, que cresce com a vila. */
    static int minDistance(BuilderSavedData data, VillageRecord vil) {
        int spread = SitePlanner.spread(data, vil);
        return Math.max(ModConfig.mineMinDistance, Math.max(ModConfig.villageRadius, spread) + 14);
    }

    static int maxDistance(BuilderSavedData data, VillageRecord vil) {
        return Math.max(ModConfig.mineMaxDistance, minDistance(data, vil) + 20);
    }

    /** {x, feetY, z, dir} da entrada, ou null se não houver terreno adequado. */
    static int[] findEntrance(ServerWorld w, VillageRecord vil, BuilderSavedData data) {
        long seed = vil.id.getLeastSignificantBits();
        int steps = 3;
        for (int s = 0; s < steps; s++) {
            int lo = minDistance(data, vil);
            int dist = lo + (maxDistance(data, vil) - lo) * s / (steps - 1);
            int offset = (int) Math.floorMod(seed, 15L);
            for (int a = 0; a < 24; a++) {
                double ang = Math.toRadians(a * 15 + offset);
                int x = vil.center.getX() + (int) Math.round(Math.cos(ang) * dist);
                int z = vil.center.getZ() + (int) Math.round(Math.sin(ang) * dist);
                int[] r = evaluate(w, vil, data, x, z);
                if (r != null) {
                    return r;
                }
            }
        }
        return null;
    }

    private static int[] evaluate(ServerWorld w, VillageRecord vil, BuilderSavedData data, int x, int z) {
        int dx = x - vil.center.getX();
        int dz = z - vil.center.getZ();
        int dir = Math.abs(dx) >= Math.abs(dz) ? (dx >= 0 ? 0 : 2) : (dz >= 0 ? 1 : 3);
        for (Project p : data.projectsOf(vil.id)) {
            double cx = p.origin.getX() + p.sizeX / 2.0;
            double cz = p.origin.getZ() + p.sizeZ / 2.0;
            if (Math.hypot(cx - x, cz - z) < 40) {
                return null;
            }
        }
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        int firstY = 0;
        for (int c = 0; c < 6; c++) {
            int cx = x + MinePlan.DX[dir] * c;
            int cz = z + MinePlan.DZ[dir] * c;
            int g = SitePlanner.groundY(w, cx, cz);
            if (g == Integer.MIN_VALUE) {
                return null;
            }
            if (c == 0) {
                firstY = g;
            }
            minY = Math.min(minY, g);
            maxY = Math.max(maxY, g);
        }
        if (maxY - minY > 3) {
            return null;
        }
        int y = firstY + 1;
        MinePlan.Seg probe = new MinePlan.Seg(MinePlan.Kind.RAMP, x, y, z, dir, 4);
        for (int c = 0; c < 3; c++) {
            for (int[] cell : MinePlan.cells(probe, c)) {
                BlockState s = w.getBlockState(new BlockPos(cell[0], cell[1], cell[2]));
                if (!s.getFluidState().isEmpty()) {
                    return null;
                }
                boolean natural = s.isAir() || s.isReplaceable() || s.isIn(BlockTags.LEAVES) || s.isIn(BlockTags.LOGS)
                        || s.isIn(BlockTags.DIRT) || s.isIn(BlockTags.BASE_STONE_OVERWORLD)
                        || s.isIn(BlockTags.SAND) || s.isIn(BlockTags.SNOW)
                        || s.isOf(Blocks.GRAVEL) || s.isOf(Blocks.CLAY);
                if (!natural) {
                    return null;
                }
            }
        }
        BlockPos stand = new BlockPos(x, y, z);
        if (!w.getBlockState(stand).isAir() && !w.getBlockState(stand).isReplaceable()) {
            return null;
        }
        return new int[]{x, y, z, dir};
    }

    /** Cria a mina da vila: rampa larga e diagonal, de pelo menos MIN_DEPTH blocos, até o primeiro patamar-central. */
    static MineRecord create(ServerWorld w, BuilderSavedData data, VillageRecord vil, int wantY) {
        int[] e = findEntrance(w, vil, data);
        if (e == null) {
            return null;
        }
        int target = targetFor(w, e[1], wantY);
        MineRecord m = new MineRecord(UUID.randomUUID());
        m.villageId = vil.id;
        m.entrance = new BlockPos(e[0], e[1], e[2]);
        MinePlan.Ramp r = MinePlan.ramp(e[0], e[1], e[2], e[3], target, ModConfig.mineRampRun);
        int hub = m.append(r.segs(), -1, 0, 0);
        MineRecord.Level l = new MineRecord.Level();
        l.hubSeg = hub;
        l.hubX = r.hubX();
        l.hubY = r.hubY();
        l.hubZ = r.hubZ();
        l.hubDir = r.hubDir();
        m.levels.add(l);
        data.put(m);
        ModConfig.LOG.info("Mina criada para a vila {} com entrada em {} (patamar em y={})", vil.id, m.entrance, l.hubY);
        return m;
    }

    /** Profundidade a mais que cada etapa da mina desce: a mina avança aos poucos, minerando no caminho. */
    static final int STEP = 24;

    private static int targetFor(ServerWorld w, int entranceY, int wantY) {
        int target = entranceY - MIN_DEPTH;
        if (wantY != Integer.MAX_VALUE) {
            // nunca cava a descida inteira de uma vez: o minério do caminho já é aproveitado
            target = Math.min(target, Math.max(wantY, entranceY - MIN_DEPTH - STEP));
        }
        return Math.max(w.getBottomY() + 8, target);
    }

    /** Nível mais adequado a wantY; cria um nível mais fundo se wantY estiver bem abaixo do mais fundo. */
    static MineRecord.Level levelFor(ServerWorld w, BuilderSavedData data, MineRecord m, int wantY) {
        MineRecord.Level deepest = m.deepest();
        if (wantY != Integer.MAX_VALUE && deepest.hubY - wantY > 12 && deepest.hubY - 9 >= w.getBottomY() + 8) {
            int target = Math.max(w.getBottomY() + 8, Math.max(Math.min(wantY, deepest.hubY - 9), deepest.hubY - STEP));
            MinePlan.Ramp r = MinePlan.ramp(deepest.hubX + MinePlan.DX[deepest.hubDir] * 2, deepest.hubY - 1,
                    deepest.hubZ + MinePlan.DZ[deepest.hubDir] * 2, deepest.hubDir, target, ModConfig.mineRampRun);
            int idx = m.levels.size();
            int hub = m.append(r.segs(), deepest.hubSeg, 1, idx);
            MineRecord.Level l = new MineRecord.Level();
            l.hubSeg = hub;
            l.hubX = r.hubX();
            l.hubY = r.hubY();
            l.hubZ = r.hubZ();
            l.hubDir = r.hubDir();
            m.levels.add(l);
            data.markDirty();
            ModConfig.LOG.info("Mina {}: novo nível em y={}", m.id, l.hubY);
            return l;
        }
        MineRecord.Level best = m.levels.get(0);
        if (wantY != Integer.MAX_VALUE) {
            int bd = Integer.MAX_VALUE;
            for (MineRecord.Level l : m.levels) {
                int d = Math.abs(l.hubY - wantY);
                if (d < bd) {
                    bd = d;
                    best = l;
                }
            }
        }
        return best;
    }

    static int levelIndex(MineRecord m, MineRecord.Level l) {
        return m.levels.indexOf(l);
    }

    /** Acrescenta o próximo corredor do nível (espinha ou ramal); devolve o índice do trecho ou -1 se o nível está cheio. */
    static int addCorridor(BuilderSavedData data, MineRecord m, MineRecord.Level l) {
        int k = l.corridors.size();
        if (k >= ModConfig.mineMaxCorridors) {
            return -1;
        }
        MinePlan.Seg s = MinePlan.corridor(k, l.hubX, l.hubY, l.hubZ, l.hubDir);
        int spine = MinePlan.spineOf(k);
        int parent;
        int attach;
        if (spine >= 0 && spine < l.corridors.size() && !m.segs.get(l.corridors.get(spine)).dead) {
            parent = l.corridors.get(spine);
            attach = MinePlan.branchColumn(k);
        } else if (k >= MinePlan.PER_ROUND && k - MinePlan.PER_ROUND < l.corridors.size()
                && !m.segs.get(l.corridors.get(k - MinePlan.PER_ROUND)).dead) {
            parent = l.corridors.get(k - MinePlan.PER_ROUND);
            attach = MinePlan.CORRIDOR_LEN - 1;
        } else {
            parent = l.hubSeg;
            attach = 1;
        }
        int idx = m.addSeg(s, parent, attach, m.levels.indexOf(l));
        l.corridors.add(idx);
        data.markDirty();
        return idx;
    }

    static boolean ready(MineRecord m, int i) {
        MineRecord.SegData d = m.segs.get(i);
        if (d.dead || d.done >= d.len) {
            return false;
        }
        return d.parent < 0 || m.done(d.parent) > d.attach;
    }

    /**
     * Próximo trecho a escavar para atingir wantY: primeiro o que falta do caminho até o nível desejado,
     * depois os corredores desse nível (acrescentando um novo se todos estiverem prontos).
     * Reserva o trecho (lease) em nome do construtor. -1 se nada está disponível agora; -2 se a mina está esgotada.
     */
    static int pickUnit(ServerWorld w, BuilderSavedData data, MineRecord m, int wantY, UUID me, long now,
                        LeaseManager<String> leases, boolean allowNew) {
        MineRecord.Level want = levelFor(w, data, m, wantY);
        int wl = m.levels.indexOf(want);
        // nível cheio (todos os corredores possíveis já escavados): segue para o próximo, criando um mais fundo se preciso
        while (saturated(m, m.levels.get(wl))) {
            if (wl + 1 < m.levels.size()) {
                wl++;
                continue;
            }
            MineRecord.Level deepest = m.deepest();
            if (deepest.hubY - 9 < w.getBottomY() + 8) {
                return -2;
            }
            levelFor(w, data, m, deepest.hubY - 20);
            wl = m.levels.size() - 1;
        }
        want = m.levels.get(wl);
        // 1) rampas/patamares ainda não escavados (cadeia de acesso)
        for (int i = 0; i < m.segs.size(); i++) {
            MineRecord.SegData d = m.segs.get(i);
            if (d.kind != MinePlan.Kind.CORRIDOR && d.level <= wl && ready(m, i) && claim(leases, m, i, me, now)) {
                return i;
            }
        }
        // 2) corredores do nível desejado, depois dos demais níveis
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < m.segs.size(); i++) {
                MineRecord.SegData d = m.segs.get(i);
                if (d.kind != MinePlan.Kind.CORRIDOR || (pass == 0) != (d.level == wl)) {
                    continue;
                }
                if (ready(m, i) && claim(leases, m, i, me, now)) {
                    return i;
                }
            }
        }
        if (!allowNew) {
            return -1;
        }
        // 3) tudo que está pronto já tem dono: se não há trecho esperando, abre um novo corredor no nível desejado
        for (int i = 0; i < m.segs.size(); i++) {
            if (!m.segs.get(i).dead && m.done(i) == 0 && !ready(m, i)) {
                return -1; // já existe um trecho esperando a sua vez
            }
        }
        int idx = addCorridor(data, m, want);
        if (idx < 0) {
            return -2;
        }
        if (!ready(m, idx)) {
            return -1;
        }
        return claim(leases, m, idx, me, now) ? idx : -1;
    }

    private static boolean saturated(MineRecord m, MineRecord.Level l) {
        if (l.corridors.size() < ModConfig.mineMaxCorridors) {
            return false;
        }
        for (int i : l.corridors) {
            if (!m.segs.get(i).dead && m.done(i) < m.segs.get(i).len) {
                return false;
            }
        }
        return true;
    }

    /** Quantas células das próximas {@code n} colunas estão com fluido. */
    private static int fluidAhead(ServerWorld w, MinePlan.Seg s, int from, int n) {
        int fluid = 0;
        for (int c = from; c < Math.min(s.len(), from + n); c++) {
            for (int[] cell : MinePlan.cells(s, c)) {
                BlockPos p = new BlockPos(cell[0], cell[1], cell[2]);
                if (!w.getChunkManager().isChunkLoaded(p.getX() >> 4, p.getZ() >> 4)) {
                    continue;
                }
                if (!w.getFluidState(p).isEmpty()) {
                    fluid++;
                }
            }
        }
        return fluid;
    }

    /** Água que a curva encontraria se virasse para {@code nd}. */
    private static int fluidOfTurn(ServerWorld w, int x, int y, int z, int nd, int target) {
        MinePlan.Ramp t = MinePlan.turn(x, y, z, nd, target, ModConfig.mineRampRun);
        int fluid = 0;
        for (int i = 0; i < Math.min(2, t.segs().size()); i++) {
            fluid += fluidAhead(w, t.segs().get(i), 0, 6);
        }
        return fluid;
    }

    /** Volume de fluido que já conta como mar/rio subterrâneo (e não um filete de parede). */
    static final int FLOOD = 16;

    /**
     * Mar ou rio subterrâneo logo à frente da rampa: em vez de tentar vedar tudo, a escada vira — um patamar 3x3
     * na direção nova e a descida continua por ali. O resto da rampa antiga é descartado.
     *
     * @return true se desviou (o trecho atual acaba aqui)
     */
    static boolean rerouteIfFlooded(ServerWorld w, BuilderSavedData data, MineRecord m, int segIdx) {
        MineRecord.SegData d = m.segs.get(segIdx);
        if (d.dead || d.kind != MinePlan.Kind.RAMP || d.done >= d.len || d.done < 1) {
            return false;
        }
        MinePlan.Seg s = d.seg();
        if (fluidAhead(w, s, d.done, 6) < FLOOD) {
            return false; // pouca água: a vedação com pedregulho dá conta
        }
        int lc = Math.max(0, d.done - 1);
        int lx = s.colX(lc);
        int ly = s.colY(lc);
        int lz = s.colZ(lc);
        int level = Math.min(Math.max(0, d.level), m.levels.size() - 1);
        int target = m.levels.get(level).hubY;
        int left = MinePlan.left(s.dir());
        int right = MinePlan.right(s.dir());
        int fl = fluidOfTurn(w, lx, ly, lz, left, target);
        int fr = fluidOfTurn(w, lx, ly, lz, right, target);
        if (Math.min(fl, fr) >= FLOOD) {
            return false; // água dos dois lados: segue vedando e escavando
        }
        int nd = fl <= fr ? left : right;
        d.len = Math.max(1, d.done);
        d.done = d.len;
        markDead(m, segIdx);
        MinePlan.Ramp t = MinePlan.turn(lx, ly, lz, nd, target, ModConfig.mineRampRun);
        int hub = m.append(t.segs(), segIdx, d.len - 1, d.level);
        MineRecord.Level l = m.levels.get(level);
        l.corridors.removeIf(i -> m.segs.get(i).dead); // o hub mudou: a numeração dos corredores recomeça
        l.hubSeg = hub;
        l.hubX = t.hubX();
        l.hubY = t.hubY();
        l.hubZ = t.hubZ();
        l.hubDir = t.hubDir();
        data.markDirty();
        ModConfig.LOG.info("Mina {}: água à frente em {},{},{} — a escada vira", m.id, lx, ly, lz);
        return true;
    }

    /** Descarta os trechos que vinham depois do ponto de desvio (os que ainda não foram escavados). */
    private static void markDead(MineRecord m, int from) {
        for (int i = 0; i < m.segs.size(); i++) {
            MineRecord.SegData d = m.segs.get(i);
            if (d.dead || d.done > 0) {
                continue;
            }
            int p = d.parent;
            for (int guard = 0; p >= 0 && guard < 512; guard++) {
                if (p == from) {
                    d.dead = true;
                    break;
                }
                p = m.segs.get(p).parent;
            }
        }
    }

    private static boolean claim(LeaseManager<String> leases, MineRecord m, int i, UUID me, long now) {
        return leases.tryAcquire(segKey(m, i), me, now, 1200);
    }
}
