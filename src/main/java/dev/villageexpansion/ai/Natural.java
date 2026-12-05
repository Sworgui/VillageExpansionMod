package dev.villageexpansion.ai;

import dev.villageexpansion.world.Project;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

/**
 * Distingue recursos naturais de blocos de construções (casas de vila, casas do jogador, obras do mod).
 * Troncos só valem se fizerem parte de uma árvore (ligados a folhas naturais); pedras/areias/terra são naturais
 * por definição, exceto dentro da área de projetos do mod.
 */
final class Natural {
    private Natural() {
    }

    static boolean isNatural(ServerWorld w, BlockPos pos, BlockState s, Collection<Project> projects) {
        if (BuiltProtection.isBuilt(w, pos)) {
            return false; // obra de jogador não é matéria-prima
        }
        for (Project p : projects) {
            if (inFootprint(p, pos)) {
                return false;
            }
        }
        if (s.isIn(BlockTags.LOGS)) {
            return isTree(w, pos);
        }
        if (s.isOf(Blocks.SANDSTONE) || s.isOf(Blocks.RED_SANDSTONE)) {
            return sandAbove(w, pos);
        }
        return true;
    }

    /** O bloco está fora de todas as obras do mod (um tronco de casa nunca é "resto de árvore"). */
    static boolean outsideProjects(BlockPos pos, Collection<Project> projects) {
        for (Project p : projects) {
            if (inFootprint(p, pos)) {
                return false;
            }
        }
        return true;
    }

    private static boolean inFootprint(Project p, BlockPos q) {
        return q.getX() >= p.origin.getX() - 1 && q.getX() <= p.origin.getX() + p.sizeX
                && q.getZ() >= p.origin.getZ() - 1 && q.getZ() <= p.origin.getZ() + p.sizeZ
                && q.getY() >= p.origin.getY() - 1 && q.getY() <= p.origin.getY() + p.sizeY;
    }

    private static boolean naturalLeaves(BlockState s) {
        return s.isIn(BlockTags.LEAVES) && s.contains(Properties.PERSISTENT) && !s.get(Properties.PERSISTENT);
    }

    /** Conjunto de troncos conectado a folhas naturais (ou grande demais para ser uma casa) = árvore. */
    private static boolean isTree(ServerWorld w, BlockPos start) {
        Set<Long> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(start);
        seen.add(start.asLong());
        while (!queue.isEmpty()) {
            if (seen.size() >= 120) {
                return true;
            }
            BlockPos p = queue.poll();
            for (Direction d : Direction.values()) {
                if (naturalLeaves(w.getBlockState(p.offset(d)))) {
                    return true;
                }
            }
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        BlockPos n = p.add(dx, dy, dz);
                        if (!seen.contains(n.asLong()) && w.getBlockState(n).isIn(BlockTags.LOGS)) {
                            seen.add(n.asLong());
                            queue.add(n);
                        }
                    }
                }
            }
        }
        return false;
    }

    /**
     * Todos os troncos ligados a este (a árvore inteira), ordenados de cima para baixo: cortando nessa ordem
     * o villager se apoia no próprio tronco e desce, em vez de deixar o alto da árvore de pé.
     */
    static java.util.List<BlockPos> treeLogs(ServerWorld w, BlockPos start) {
        java.util.List<BlockPos> out = new java.util.ArrayList<>();
        Set<Long> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(start.toImmutable());
        seen.add(start.asLong());
        while (!queue.isEmpty() && out.size() < 250) {
            BlockPos p = queue.poll();
            out.add(p);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        BlockPos n = p.add(dx, dy, dz);
                        if (!seen.contains(n.asLong()) && w.getBlockState(n).isIn(BlockTags.LOGS)) {
                            seen.add(n.asLong());
                            queue.add(n.toImmutable());
                        }
                    }
                }
            }
        }
        out.sort(java.util.Comparator.comparingInt(BlockPos::getY).reversed());
        return out;
    }

    /** Arenito natural fica sob areia; arenito de casa de vila de deserto não. */
    private static boolean sandAbove(ServerWorld w, BlockPos pos) {
        for (int i = 1; i <= 12; i++) {
            BlockState s = w.getBlockState(pos.up(i));
            if (s.isOf(Blocks.SANDSTONE) || s.isOf(Blocks.RED_SANDSTONE)) {
                continue;
            }
            return s.isIn(BlockTags.SAND);
        }
        return false;
    }

    /** Blocos que o minerador pode escavar para chegar a um recurso (nunca paredes de construções). */
    static boolean diggable(BlockState s) {
        return s.isIn(BlockTags.DIRT) || s.isIn(BlockTags.SAND) || s.isIn(BlockTags.BASE_STONE_OVERWORLD)
                || s.isIn(BlockTags.SNOW) || s.isIn(BlockTags.LEAVES) || s.isOf(Blocks.GRAVEL)
                || s.isOf(Blocks.CLAY) || s.isOf(Blocks.MUD)
                || s.isIn(BlockTags.COAL_ORES) || s.isIn(BlockTags.IRON_ORES) || s.isIn(BlockTags.COPPER_ORES)
                || s.isIn(BlockTags.GOLD_ORES) || s.isIn(BlockTags.DIAMOND_ORES) || s.isIn(BlockTags.REDSTONE_ORES)
                || s.isIn(BlockTags.LAPIS_ORES) || s.isIn(BlockTags.EMERALD_ORES);
    }
}
