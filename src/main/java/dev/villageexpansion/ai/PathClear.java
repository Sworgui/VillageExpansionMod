package dev.villageexpansion.ai;

import dev.villageexpansion.config.ModConfig;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/**
 * Abre caminho quebrando o que atrapalha: quando o villager não consegue chegar a um ponto, ele tira os blocos
 * naturais que estão na frente (na altura dos pés e da cabeça) em vez de ficar parado. Nunca mexe em blocos de
 * obras da vila nem em construções de jogador.
 */
final class PathClear {
    private PathClear() {
    }

    /**
     * Tira um bloco que esteja entre o villager e {@code dest}. Devolve true se quebrou algo (vale a pena
     * continuar tentando andar).
     */
    static boolean step(BuilderController c, BlockPos dest, long now) {
        if (!ModConfig.pathDigging) {
            return false;
        }
        Vec3d from = c.v.getPos();
        double dx = dest.getX() + 0.5 - from.x;
        double dz = dest.getZ() + 0.5 - from.z;
        double len = Math.hypot(dx, dz);
        if (len < 0.1) {
            return false;
        }
        dx /= len;
        dz /= len;
        BlockPos feet = c.v.getBlockPos();
        for (int step = 1; step <= 2; step++) {
            int x = (int) Math.floor(from.x + dx * step);
            int z = (int) Math.floor(from.z + dz * step);
            for (int dy = 0; dy <= 1; dy++) {
                BlockPos p = new BlockPos(x, feet.getY() + dy, z);
                if (p.equals(feet) || p.equals(feet.up())) {
                    continue;
                }
                if (clear(c, p)) {
                    return true;
                }
            }
            // degrau alto: abre espaço para subir
            BlockPos up = new BlockPos(x, feet.getY() + 2, z);
            if (clear(c, up)) {
                return true;
            }
        }
        return false;
    }

    /** Abre um degrau ao lado para o villager subir e sair de um buraco (ele pula 1 bloco). */
    static boolean stairUp(BuilderController c) {
        if (!ModConfig.pathDigging) {
            return false;
        }
        BlockPos feet = c.v.getBlockPos();
        for (net.minecraft.util.math.Direction d : net.minecraft.util.math.Direction.Type.HORIZONTAL) {
            BlockPos side = feet.offset(d);
            if (clear(c, side.up()) || clear(c, side.up(2))) {
                return true;
            }
        }
        return false;
    }

    private static boolean clear(BuilderController c, BlockPos p) {
        BlockState s = c.world.getBlockState(p);
        if (s.isAir() || !s.getFluidState().isEmpty()) {
            return false;
        }
        if (s.getHardness(c.world, p) < 0) {
            return false;
        }
        boolean natural = Natural.diggable(s) || s.isIn(net.minecraft.registry.tag.BlockTags.LEAVES)
                || s.isIn(net.minecraft.registry.tag.BlockTags.LOGS) || s.isReplaceable();
        if (!natural || !Natural.outsideProjects(p, c.data.projects()) || BuiltProtection.isBuilt(c.world, p)) {
            return false;
        }
        for (ItemStack d : Block.getDroppedStacks(s, c.world, p, c.world.getBlockEntity(p), c.v,
                c.v.getMainHandStack())) {
            c.receive(Tools.idOf(d), d.getCount());
        }
        c.world.breakBlock(p, false, c.v);
        c.v.swingHand(Hand.MAIN_HAND);
        c.progress();
        return true;
    }
}
