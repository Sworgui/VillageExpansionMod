package dev.villageexpansion.ai;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.entity.ai.pathing.Path;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;

/** Posições onde o Villager pode ficar de pé para minerar/construir, com alcance e linha de visão. */
final class Stand {
    private Stand() {
    }

    static final double EYE = 1.62;

    static boolean standable(World w, BlockPos p) {
        BlockState feet = w.getBlockState(p);
        BlockPos up = p.up();
        BlockState head = w.getBlockState(up);
        if (!feet.getCollisionShape(w, p).isEmpty() || !head.getCollisionShape(w, up).isEmpty()) {
            return false;
        }
        if (!feet.getFluidState().isEmpty() || !head.getFluidState().isEmpty()) {
            return false;
        }
        if (feet.isOf(Blocks.FIRE) || feet.isOf(Blocks.SOUL_FIRE) || feet.isOf(Blocks.SWEET_BERRY_BUSH)
                || feet.isOf(Blocks.COBWEB) || feet.isOf(Blocks.POWDER_SNOW)) {
            return false;
        }
        BlockPos below = p.down();
        BlockState bs = w.getBlockState(below);
        if (!bs.isSideSolidFullSquare(w, below, Direction.UP)) {
            return false;
        }
        return !bs.isOf(Blocks.MAGMA_BLOCK) && !bs.isOf(Blocks.CAMPFIRE) && !bs.isOf(Blocks.SOUL_CAMPFIRE);
    }

    static Vec3d eyeAt(BlockPos stand) {
        return new Vec3d(stand.getX() + 0.5, stand.getY() + EYE, stand.getZ() + 0.5);
    }

    static boolean inReach(BlockPos stand, BlockPos target, double reach) {
        return eyeAt(stand).squaredDistanceTo(Vec3d.ofCenter(target)) <= reach * reach;
    }

    /** Linha de visão para mineração: ignora folhas e vegetação sem colisão; obstáculos sólidos bloqueiam. */
    static boolean los(ServerWorld w, VillagerEntity v, Vec3d from, BlockPos target) {
        BlockHitResult hit = w.raycast(new RaycastContext(from, Vec3d.ofCenter(target),
                RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, v));
        if (hit.getType() == HitResult.Type.MISS) {
            return true;
        }
        BlockPos hp = hit.getBlockPos();
        return hp.equals(target) || w.getBlockState(hp).isIn(BlockTags.LEAVES);
    }

    /** Primeiro bloco sólido (não folha) que bloqueia a linha até o alvo, ou null se livre. */
    static BlockPos blocker(ServerWorld w, VillagerEntity v, Vec3d from, BlockPos target) {
        BlockHitResult hit = w.raycast(new RaycastContext(from, Vec3d.ofCenter(target),
                RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, v));
        if (hit.getType() == HitResult.Type.MISS) {
            return null;
        }
        BlockPos hp = hit.getBlockPos();
        if (hp.equals(target) || w.getBlockState(hp).isIn(BlockTags.LEAVES)) {
            return null;
        }
        return hp.toImmutable();
    }

    /**
     * O bloco pode ser colocado aqui? Célula livre (ar ou vegetação, nunca água), base sólida e seca, fora do
     * corpo do villager. Serve para a estação temporária: se ele estiver na água, o espaço escolhido é em terra.
     */
    static boolean placeable(ServerWorld w, VillagerEntity v, Block block, BlockPos p) {
        BlockState cur = w.getBlockState(p);
        boolean free = cur.isAir() || cur.isReplaceable() && cur.getFluidState().isEmpty();
        if (!free || !w.getFluidState(p).isEmpty()) {
            return false;
        }
        BlockPos below = p.down();
        BlockState bs = w.getBlockState(below);
        if (!bs.isSideSolidFullSquare(w, below, Direction.UP) || !bs.getFluidState().isEmpty()) {
            return false;
        }
        if (v.getBoundingBox().intersects(new Box(p))) {
            return false;
        }
        return w.canPlace(block.getDefaultState(), p, ShapeContext.absent());
    }

    /** Posição de pé ao lado do espaço (para colocar e depois usar a estação), ou null. */
    static BlockPos standNextTo(ServerWorld w, BlockPos p) {
        for (Direction d : Direction.Type.HORIZONTAL) {
            BlockPos s = p.offset(d);
            for (BlockPos c : new BlockPos[]{s, s.down(), s.up()}) {
                if (standable(w, c)) {
                    return c.toImmutable();
                }
            }
        }
        return null;
    }

    /** Espaço livre mais próximo onde dá para colocar o bloco e alcançá-lo, ignorando os já descartados. */
    static BlockPos placeSpot(ServerWorld w, VillagerEntity v, Block block, int radius, Set<Long> exclude) {
        List<BlockPos> cands = new ArrayList<>();
        BlockPos base = v.getBlockPos();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dy = -3; dy <= 2; dy++) {
                    BlockPos p = base.add(dx, dy, dz);
                    if (!exclude.contains(p.asLong()) && placeable(w, v, block, p)) {
                        cands.add(p.toImmutable());
                    }
                }
            }
        }
        cands.sort(Comparator.comparingDouble(p -> p.getSquaredDistance(v.getPos())));
        int pathChecks = 0;
        BlockPos fallback = null;
        for (BlockPos p : cands) {
            BlockPos stand = standNextTo(w, p);
            if (stand == null) {
                continue;
            }
            if (fallback == null) {
                fallback = p;
            }
            if (pathChecks++ < 4 && !pathExists(v, stand)) {
                continue;
            }
            return p;
        }
        return fallback;
    }

    static boolean pathExists(VillagerEntity v, BlockPos p) {
        Path path = v.getNavigation().findPathTo(p, 0);
        return path != null && path.reachesTarget();
    }

    /**
     * Melhor posição de apoio perto do alvo. Se o Villager já está numa posição válida, ela é devolvida
     * imediatamente (árvore ao lado dele não gera caminhada desnecessária).
     */
    static BlockPos find(ServerWorld w, VillagerEntity v, BlockPos target, double reach, boolean needLos,
                         boolean needPath, Set<Long> exclude, int radius) {
        BlockPos here = v.getBlockPos();
        if (valid(w, v, here, target, reach, needLos, exclude)) {
            return here;
        }
        List<BlockPos> cands = new ArrayList<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dy = -3; dy <= 2; dy++) {
                    BlockPos p = target.add(dx, dy, dz);
                    if (valid(w, v, p, target, reach, needLos, exclude)) {
                        cands.add(p);
                    }
                }
            }
        }
        cands.sort(Comparator.comparingDouble(p -> p.getSquaredDistance(v.getBlockPos())));
        if (!needPath) {
            return cands.isEmpty() ? null : cands.get(0);
        }
        int tries = 0;
        for (BlockPos p : cands) {
            if (tries++ >= 3) {
                break;
            }
            if (pathExists(v, p)) {
                return p;
            }
        }
        return null;
    }

    private static boolean valid(ServerWorld w, VillagerEntity v, BlockPos p, BlockPos target, double reach,
                                 boolean needLos, Set<Long> exclude) {
        if (exclude.contains(p.asLong()) || p.equals(target) || p.up().equals(target)) {
            return false;
        }
        if (!standable(w, p) || !inReach(p, target, reach)) {
            return false;
        }
        return !needLos || los(w, v, eyeAt(p), target);
    }
}
