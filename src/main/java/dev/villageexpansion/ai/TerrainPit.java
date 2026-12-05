package dev.villageexpansion.ai;

import dev.villageexpansion.config.ModConfig;
import dev.villageexpansion.core.PitPlan;
import dev.villageexpansion.world.BuilderSavedData;
import dev.villageexpansion.world.MineRecord;
import dev.villageexpansion.world.Project;
import dev.villageexpansion.world.VillageRecord;
import java.util.Set;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/**
 * Cascalheira da vila: um poço aberto de 7x7 e 2 camadas, fora da vila, de onde vêm terra, areia, cascalho e argila.
 * Assim o construtor não abre buracos de 1 bloco espalhados pelo terreno — ele escava sempre no mesmo lugar,
 * e o poço raso deixa ele entrar e sair andando.
 */
final class TerrainPit {
    private TerrainPit() {
    }

    private static final Set<String> TERRAIN = Set.of("minecraft:dirt", "minecraft:coarse_dirt",
            "minecraft:rooted_dirt", "minecraft:sand", "minecraft:red_sand", "minecraft:gravel",
            "minecraft:clay_ball", "minecraft:flint");

    static boolean isTerrain(String item) {
        return TERRAIN.contains(item);
    }

    static boolean exhausted(VillageRecord vil) {
        return vil.pit == null || vil.pitDone >= PitPlan.size();
    }

    static BlockPos cellOf(VillageRecord vil, int i) {
        int[] c = PitPlan.cell(i);
        return vil.pit.add(c[0], c[1], c[2]);
    }

    /** Centro do poço, no nível do chão (ponto de chegada). */
    static BlockPos centre(VillageRecord vil) {
        return vil.pit.add(PitPlan.center(), 1, PitPlan.center());
    }

    /**
     * Próxima célula a escavar que ainda tem bloco; avança o progresso pelas células já vazias.
     * Devolve null quando o poço acabou (então um novo local é escolhido).
     */
    static BlockPos nextCell(ServerWorld w, BuilderSavedData data, VillageRecord vil) {
        while (vil.pitDone < PitPlan.size()) {
            BlockPos p = cellOf(vil, vil.pitDone);
            if (!w.getChunkManager().isChunkLoaded(p.getX() >> 4, p.getZ() >> 4)) {
                return null;
            }
            BlockState s = w.getBlockState(p);
            if (s.isAir() || s.isReplaceable() || !s.getFluidState().isEmpty()) {
                vil.pitDone++;
                data.markDirty();
                continue;
            }
            return p;
        }
        return null;
    }

    /** Há alguma célula do poço com um dos blocos procurados? (areia não sai de um poço em planície). */
    static boolean yields(ServerWorld w, VillageRecord vil, Set<Block> wanted) {
        if (vil.pit == null) {
            return false;
        }
        for (int i = vil.pitDone; i < PitPlan.size(); i++) {
            BlockPos p = cellOf(vil, i);
            if (!w.getChunkManager().isChunkLoaded(p.getX() >> 4, p.getZ() >> 4)) {
                continue;
            }
            if (wanted.contains(w.getBlockState(p).getBlock())) {
                return true;
            }
        }
        return false;
    }

    /** Garante um poço com local válido (escolhe outro quando o atual acabou). Devolve false se não houver terreno. */
    static boolean ensure(ServerWorld w, BuilderSavedData data, VillageRecord vil) {
        if (!exhausted(vil)) {
            return true;
        }
        BlockPos site = find(w, data, vil);
        if (site == null) {
            return false;
        }
        vil.pit = site;
        vil.pitDone = 0;
        data.markDirty();
        ModConfig.LOG.info("Cascalheira da vila {} em {}", vil.id, site);
        return true;
    }

    private static BlockPos find(ServerWorld w, BuilderSavedData data, VillageRecord vil) {
        int base = Math.max(ModConfig.villageRadius, SitePlanner.spread(data, vil));
        int min = base + 8;
        int max = base + 40;
        long seed = vil.id.getMostSignificantBits();
        for (int dist = min; dist <= max; dist += 6) {
            int offset = (int) Math.floorMod(seed + dist, 20L);
            for (int a = 0; a < 18; a++) {
                double ang = Math.toRadians(a * 20 + offset);
                int x = vil.center.getX() + (int) Math.round(Math.cos(ang) * dist);
                int z = vil.center.getZ() + (int) Math.round(Math.sin(ang) * dist);
                BlockPos p = evaluate(w, data, vil, x, z);
                if (p != null) {
                    return p;
                }
            }
        }
        return null;
    }

    /** Canto do poço se as 49 colunas forem planas, naturais e sem água; null caso contrário. */
    private static BlockPos evaluate(ServerWorld w, BuilderSavedData data, VillageRecord vil, int cx, int cz) {
        int half = PitPlan.WIDTH / 2;
        int ox = cx - half;
        int oz = cz - half;
        MineRecord mine = data.mineOf(vil.id);
        if (mine != null && mine.entrance.isWithinDistance(new BlockPos(cx, mine.entrance.getY(), cz), 24)) {
            return null;
        }
        for (Project pr : data.projectsOf(vil.id)) {
            if (pr.kind == Project.Kind.PATH) {
                continue;
            }
            double px = pr.origin.getX() + pr.sizeX / 2.0;
            double pz = pr.origin.getZ() + pr.sizeZ / 2.0;
            if (Math.hypot(px - cx, pz - cz) < 24) {
                return null;
            }
        }
        int base = Integer.MIN_VALUE;
        for (int dx = 0; dx < PitPlan.WIDTH; dx++) {
            for (int dz = 0; dz < PitPlan.WIDTH; dz++) {
                int g = SitePlanner.groundY(w, ox + dx, oz + dz);
                if (g == Integer.MIN_VALUE) {
                    return null;
                }
                if (base == Integer.MIN_VALUE) {
                    base = g;
                } else if (Math.abs(g - base) > 1) {
                    return null; // precisa ser plano, senão o poço vira uma vala torta
                }
                for (int dy = 0; dy > -PitPlan.LAYERS; dy--) {
                    BlockPos p = new BlockPos(ox + dx, g + dy, oz + dz);
                    BlockState s = w.getBlockState(p);
                    if (!s.getFluidState().isEmpty()) {
                        return null;
                    }
                    boolean natural = s.isIn(BlockTags.DIRT) || s.isIn(BlockTags.SAND) || s.isOf(Blocks.GRAVEL)
                            || s.isOf(Blocks.CLAY) || s.isIn(BlockTags.BASE_STONE_OVERWORLD) || s.isIn(BlockTags.SNOW);
                    if (!natural) {
                        return null;
                    }
                }
            }
        }
        return new BlockPos(ox, base, oz);
    }
}
