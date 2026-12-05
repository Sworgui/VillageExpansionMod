package dev.villageexpansion.ai;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.BlockState;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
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

    /** Resultado da vedação: {@code ok} falso significa "não dá para abrir aqui sem alagar". */
    record Prep(boolean ok, List<Sign> signs) {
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
    static Prep prepare(BuilderController c, BlockPos target) {
        ServerWorld w = c.world;
        List<Sign> signs = new ArrayList<>();
        boolean ok = true;
        if (isFluid(w, target)) {
            ok &= plug(c, target);
        }
        for (Direction d : Direction.values()) {
            BlockPos n = target.offset(d);
            if (isFluid(w, n)) {
                if (!plug(c, n)) {
                    ok = false;
                    continue;
                }
                if (d.getAxis().isHorizontal()) {
                    // a placa é sinalização de contenção na PAREDE; chão e teto não levam placa
                    signs.add(new Sign(target.toImmutable(), d));
                }
            }
        }
        return new Prep(ok, signs);
    }

    private static final String[] PLUGS = {"minecraft:cobblestone", "minecraft:cobbled_deepslate",
            "minecraft:andesite", "minecraft:diorite", "minecraft:granite", "minecraft:tuff", "minecraft:dirt"};

    /**
     * Fecha o vazamento com o que houver no estoque. Sem material, devolve false — e aí a escavação não abre
     * aquele ponto. Antes daqui saía pedregulho do nada, o que é vazamento de modo criativo.
     */
    private static boolean plug(BuilderController c, BlockPos p) {
        for (String id : PLUGS) {
            if (c.available(id) > 0 && c.consume(id, 1)) {
                Identifier i = Identifier.tryParse(id);
                if (i != null && Registries.BLOCK.containsId(i)) {
                    c.world.setBlockState(p, Registries.BLOCK.get(i).getDefaultState());
                    c.progress();
                    return true;
                }
            }
        }
        return false;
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
            if (!wall.getAxis().isHorizontal()) {
                continue;
            }
            BlockState st = Blocks.OAK_WALL_SIGN.getDefaultState()
                    .with(Properties.HORIZONTAL_FACING, wall.getOpposite());
            if (st.canPlaceAt(w, s.pos())) {
                w.setBlockState(s.pos(), st);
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
