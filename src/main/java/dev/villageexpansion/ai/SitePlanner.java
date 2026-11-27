package dev.villageexpansion.ai;

import dev.villageexpansion.world.Project;
import java.util.Collection;
import net.minecraft.block.BlockState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.Heightmap;

/** Escolha de terreno: espiral ao redor do centro da vila, plano, firme, sem água e sem sobrepor outros projetos. */
final class SitePlanner {
    private SitePlanner() {
    }

    static BlockPos candidate(BlockPos center, int index, long seed) {
        int ring = 1 + index / 8;
        double angle = Math.toRadians((index % 8) * 45.0 + ((ring * 17 + seed) % 45));
        int r = 9 + ring * 7;
        return new BlockPos(center.getX() + (int) Math.round(Math.cos(angle) * r), center.getY(),
                center.getZ() + (int) Math.round(Math.sin(angle) * r));
    }

    static boolean loaded(ServerWorld w, int x, int z) {
        return w.getChunkManager().isChunkLoaded(x >> 4, z >> 4);
    }

    /** Y do bloco de chão da coluna, ou Integer.MIN_VALUE se inadequada. */
    static int groundY(ServerWorld w, int x, int z) {
        if (!loaded(w, x, z)) {
            return Integer.MIN_VALUE;
        }
        int top = w.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);
        BlockPos g = new BlockPos(x, top - 1, z);
        BlockState s = w.getBlockState(g);
        if (!s.getFluidState().isEmpty() || !s.isSideSolidFullSquare(w, g, Direction.UP)) {
            return Integer.MIN_VALUE;
        }
        return top - 1;
    }

    /** Origem (canto mínimo) do projeto se o terreno servir; null caso contrário. */
    static BlockPos evaluate(ServerWorld w, BlockPos center, Blueprint bp, Collection<Project> existing) {
        int sx = bp.sizeX;
        int sz = bp.sizeZ;
        int ox = center.getX() - sx / 2;
        int oz = center.getZ() - sz / 2;
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        int[] xs = {-1, sx / 2, sx};
        int[] zs = {-1, sz / 2, sz};
        for (int dx : xs) {
            for (int dz : zs) {
                int g = groundY(w, ox + dx, oz + dz);
                if (g == Integer.MIN_VALUE) {
                    return null;
                }
                min = Math.min(min, g);
                max = Math.max(max, g);
            }
        }
        if (max - min > 2) {
            return null;
        }
        BlockPos origin = new BlockPos(ox, min, oz);
        for (Project o : existing) {
            if (o.status != Project.Status.ABANDONED) {
                Project probe = new Project(java.util.UUID.randomUUID());
                probe.origin = origin;
                probe.sizeX = sx;
                probe.sizeZ = sz;
                if (probe.overlaps(o, 3)) {
                    return null;
                }
            }
        }
        return origin;
    }
}
