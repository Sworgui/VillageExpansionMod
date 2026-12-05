package dev.villageexpansion.ai;

import dev.villageexpansion.config.ModConfig;
import dev.villageexpansion.core.BiomePalette;
import dev.villageexpansion.core.MinePlan;
import dev.villageexpansion.world.MineRecord;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

/**
 * Boca da mina: dois postes de cerca com viga de tábuas por cima, tochas nos postes e a soleira em pedregulho —
 * o jeito como uma entrada de mina aparece numa vila vanilla, em vez de um buraco quadrado no chão.
 * O enfeite é tentado de novo enquanto não der certo (falta de material não trava nada).
 */
final class MineEntrance {
    private MineEntrance() {
    }

    /** Altura dos postes laterais (a viga fica logo acima). */
    private static final int POST_H = MinePlan.HEIGHT;

    static boolean build(BuilderController c, MineRecord m) {
        if (m.entranceDone || m.segs.isEmpty()) {
            return false;
        }
        ServerWorld w = c.world;
        MinePlan.Seg s = m.seg(0);
        int dir = s.dir();
        int lat = MinePlan.left(dir);
        BlockPos mouth = new BlockPos(s.x(), s.y(), s.z());
        if (!w.getChunkManager().isChunkLoaded(mouth.getX() >> 4, mouth.getZ() >> 4)) {
            return false;
        }
        String fence = pick(c, "fence");
        String planks = pick(c, "planks");
        if (fence == null || planks == null) {
            return false; // sem madeira agora: o acabamento fica para a próxima passagem
        }
        boolean all = true;
        // dois postes ladeando a boca, um bloco à frente dela (já na superfície)
        for (int side = -2; side <= 2; side += 4) {
            BlockPos foot = mouth.add(MinePlan.DX[lat] * side, 0, MinePlan.DZ[lat] * side);
            all &= solidUnder(c, foot.down());
            for (int h = 0; h < POST_H; h++) {
                all &= put(c, foot.up(h), fence);
            }
            // tocha em cima do poste
            BlockPos top = foot.up(POST_H);
            if (free(w, top) && c.available("minecraft:torch") >= 1) {
                BlockState torch = Blocks.TORCH.getDefaultState();
                if (torch.canPlaceAt(w, top)) {
                    c.consume("minecraft:torch", 1);
                    w.setBlockState(top, torch, Block.NOTIFY_ALL);
                }
            }
        }
        // viga de tábuas sobre a boca
        for (int wd = -1; wd <= 1; wd++) {
            all &= put(c, mouth.add(MinePlan.DX[lat] * wd, POST_H, MinePlan.DZ[lat] * wd), planks);
        }
        // soleira: o piso da boca em pedregulho, para a entrada não ser um talho na grama
        for (int wd = -2; wd <= 2; wd++) {
            BlockPos floor = mouth.add(MinePlan.DX[lat] * wd, -1, MinePlan.DZ[lat] * wd);
            BlockPos front = floor.add(-MinePlan.DX[dir], 0, -MinePlan.DZ[dir]);
            for (BlockPos p : List.of(floor, front)) {
                BlockState st = w.getBlockState(p);
                if (!st.isAir() && !st.isOf(Blocks.COBBLESTONE) && c.available("minecraft:cobblestone") > 0
                        && Natural.diggable(st) && c.consume("minecraft:cobblestone", 1)) {
                    w.setBlockState(p, Blocks.COBBLESTONE.getDefaultState(), Block.NOTIFY_ALL);
                }
            }
        }
        if (all) {
            m.entranceDone = true;
            c.data.markDirty();
            ModConfig.LOG.info("Boca da mina {} enfeitada em {}", m.id, mouth);
        }
        c.progress();
        return all;
    }

    private static boolean free(ServerWorld w, BlockPos p) {
        BlockState s = w.getBlockState(p);
        return s.isAir() || s.isReplaceable();
    }

    /** Base firme sob o poste, para ele não ficar flutuando numa encosta. */
    private static boolean solidUnder(BuilderController c, BlockPos p) {
        if (!free(c.world, p)) {
            return true;
        }
        if (c.available("minecraft:cobblestone") < 1 || !c.consume("minecraft:cobblestone", 1)) {
            return false;
        }
        c.world.setBlockState(p, Blocks.COBBLESTONE.getDefaultState(), Block.NOTIFY_ALL);
        return true;
    }

    private static boolean put(BuilderController c, BlockPos p, String item) {
        if (!free(c.world, p)) {
            return true;
        }
        Identifier id = Identifier.tryParse(item);
        if (id == null || !Registries.BLOCK.containsId(id) || MineWork.spare(c, item) < 1
                || !c.consume(item, 1)) {
            return false;
        }
        BlockState st = Registries.BLOCK.get(id).getDefaultState();
        if (st.contains(Properties.WATERLOGGED)) {
            st = st.with(Properties.WATERLOGGED, false);
        }
        c.world.setBlockState(p, st, Block.NOTIFY_ALL);
        return true;
    }

    /** Madeira disponível para o enfeite: a do projeto primeiro, depois carvalho, depois qualquer outra. */
    static String pick(BuilderController c, String kind) {
        List<String> order = new ArrayList<>();
        if (c.project != null && c.project.wood != null) {
            order.add(c.project.wood);
        }
        order.add("oak");
        for (String wd : BiomePalette.WOODS) {
            if (!order.contains(wd)) {
                order.add(wd);
            }
        }
        for (String wd : order) {
            String id = "minecraft:" + wd + "_" + kind;
            if (MineWork.spare(c, id) >= 1) {
                Identifier i = Identifier.tryParse(id);
                if (i != null && Registries.BLOCK.containsId(i)) {
                    return id;
                }
            }
        }
        return null;
    }
}
