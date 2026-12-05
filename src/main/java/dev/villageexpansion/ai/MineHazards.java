package dev.villageexpansion.ai;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.Heightmap;

/**
 * Água e lava no subsolo: antes de quebrar um bloco, qualquer fluido encostado nele é trocado por pedregulho,
 * e depois da quebra uma placa SEM texto é colocada no ponto como sinalização.
 */
final class MineHazards {
    private MineHazards() {
    }

    /** Uma placa a colocar depois que o bloco foi quebrado. */
    record Sign(BlockPos pos, Direction wall) {
    }

    /** Verdadeiro se o bloco está bem abaixo da superfície (não mexe em lagos e rios da superfície). */
    static boolean underground(ServerWorld w, BlockPos p) {
        int surface = w.getTopY(Heightmap.Type.WORLD_SURFACE, p.getX(), p.getZ());
        return surface - p.getY() > 5;
    }

    static boolean isFluid(ServerWorld w, BlockPos p) {
        return !w.getFluidState(p).isEmpty();
    }

    /**
     * Veda os vizinhos fluidos de {@code target} (e o próprio bloco, se for fluido) com pedregulho.
     * Devolve as placas a colocar quando o alvo virar ar.
     */
    static List<Sign> prepare(BuilderController c, BlockPos target) {
        ServerWorld w = c.world;
        List<Sign> signs = new ArrayList<>();
        if (isFluid(w, target)) {
            plug(c, target);
        }
        for (Direction d : Direction.values()) {
            BlockPos n = target.offset(d);
            if (isFluid(w, n)) {
                plug(c, n);
                signs.add(new Sign(target.toImmutable(), d));
            }
        }
        return signs;
    }

    private static final String[] PLUGS = {"minecraft:cobblestone", "minecraft:cobbled_deepslate",
            "minecraft:andesite", "minecraft:diorite", "minecraft:granite", "minecraft:tuff", "minecraft:dirt"};

    private static void plug(BuilderController c, BlockPos p) {
        for (String id : PLUGS) {
            if (c.available(id) > 0 && c.consume(id, 1)) {
                net.minecraft.util.Identifier i = net.minecraft.util.Identifier.tryParse(id);
                if (i != null && net.minecraft.registry.Registries.BLOCK.containsId(i)) {
                    c.world.setBlockState(p, net.minecraft.registry.Registries.BLOCK.get(i).getDefaultState());
                    c.progress();
                    return;
                }
            }
        }
        // estoque vazio: veda com pedregulho assim mesmo — uma mina alagada afoga o villager
        c.world.setBlockState(p, Blocks.COBBLESTONE.getDefaultState());
        c.progress();
    }

    /** Coloca as placas sem texto (apenas a primeira de cada ponto) depois que o bloco foi quebrado. */
    static void place(ServerWorld w, List<Sign> signs) {
        BlockPos done = null;
        for (Sign s : signs) {
            if (done != null && done.equals(s.pos())) {
                continue;
            }
            if (!w.getBlockState(s.pos()).isAir()) {
                continue;
            }
            Direction wall = s.wall();
            if (wall.getAxis().isHorizontal()) {
                BlockState st = Blocks.OAK_WALL_SIGN.getDefaultState().with(Properties.HORIZONTAL_FACING, wall.getOpposite());
                if (st.canPlaceAt(w, s.pos())) {
                    w.setBlockState(s.pos(), st);
                    done = s.pos();
                    continue;
                }
            }
            BlockState standing = Blocks.OAK_SIGN.getDefaultState()
                    .with(Properties.ROTATION, (s.pos().getX() * 7 + s.pos().getZ() * 13) & 15);
            if (standing.canPlaceAt(w, s.pos())) {
                w.setBlockState(s.pos(), standing);
                done = s.pos();
            }
        }
    }

    /** Verifica se há fluido encostado em alguma das células informadas (usado antes de entrar num trecho). */
    static boolean anyFluidNear(ServerWorld w, BlockPos p) {
        if (isFluid(w, p)) {
            return true;
        }
        for (Direction d : Direction.values()) {
            if (isFluid(w, p.offset(d))) {
                return true;
            }
        }
        return false;
    }
}
