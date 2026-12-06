package dev.villageexpansion.ai;

import dev.villageexpansion.world.Project;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

/**
 * Nivelamento do terreno de uma obra encomendada. O jogador escolheu a altura ao pôr o plano; o construtor
 * corta o que está acima e preenche o que está abaixo até sobrar uma plataforma plana naquela altura.
 *
 * <p>Terra é <b>movida</b>, não criada: o que é cortado volta para o estoque como o próprio bloco (cortar
 * um morro de grama devolve grama), e é isso que permite o acabamento sair do mesmo material em que a
 * planta foi posta. Se faltar, o construtor procura o material na região como faz com qualquer outro.
 */
final class Terraform {
    private Terraform() {
    }

    /** Margem de plataforma ao redor da casa, para a obra não nascer na beira de um barranco. */
    static final int MARGIN = 1;
    /** Até onde cortar acima do nível (o resto é trabalho da limpeza do terreno). */
    private static final int CUT_UP = 6;
    /** Até onde encher abaixo do nível antes de desistir daquela coluna. */
    private static final int FILL_DOWN = 4;

    /**
     * Uma operação de nivelamento.
     *
     * @param pos  bloco em questão
     * @param fill true = colocar bloco aqui; false = retirar o que está aqui
     */
    record Op(BlockPos pos, boolean fill) {
    }

    /** Terreno que o nivelamento pode mexer: nada de construção, nem de bloco posto por jogador. */
    static boolean movable(ServerWorld w, BlockPos p, BlockState s) {
        if (s.isAir()) {
            return false;
        }
        if (!s.getFluidState().isEmpty()) {
            return false; // água e lava não são terra: a obra não mexe nelas
        }
        if (dev.villageexpansion.world.PlacedBlocks.get(w).isPlayerPlaced(p)) {
            return false; // consulta barata: a varredura cara já foi feita uma vez ao aceitar o lugar
        }
        return s.isIn(BlockTags.DIRT) || s.isIn(BlockTags.BASE_STONE_OVERWORLD) || s.isIn(BlockTags.SAND)
                || s.isIn(BlockTags.SNOW) || s.isOf(Blocks.GRAVEL) || s.isOf(Blocks.CLAY)
                || s.isOf(Blocks.MUD) || s.isOf(Blocks.SANDSTONE) || s.isOf(Blocks.RED_SANDSTONE)
                || s.isReplaceable();
    }

    /**
     * O que falta fazer para o terreno da obra ficar plano em {@code p.origin.getY()}. A lista é recalculada
     * a cada passada: quando volta vazia, o terreno está pronto.
     */
    static List<Op> plan(ServerWorld w, Project p) {
        List<Op> ops = new ArrayList<>();
        int levelY = p.origin.getY();
        int x0 = p.origin.getX() - MARGIN;
        int x1 = p.origin.getX() + p.sizeX - 1 + MARGIN;
        int z0 = p.origin.getZ() - MARGIN;
        int z1 = p.origin.getZ() + p.sizeZ - 1 + MARGIN;
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                if (!w.getChunkManager().isChunkLoaded(x >> 4, z >> 4)) {
                    continue;
                }
                // corta o que passa da altura da planta
                for (int y = levelY + 1; y <= levelY + CUT_UP; y++) {
                    BlockPos at = new BlockPos(x, y, z);
                    BlockState s = w.getBlockState(at);
                    if (!s.isAir() && movable(w, at, s) && !s.isReplaceable()) {
                        ops.add(new Op(at, false));
                    }
                }
                // e enche o que falta até a altura da planta
                BlockPos floor = new BlockPos(x, levelY, z);
                if (w.getBlockState(floor).isOf(dev.villageexpansion.ModContent.BLUEPRINT_PLAN)) {
                    continue; // o próprio plano marca o nível: nada a fazer nessa coluna
                }
                if (!solid(w, floor)) {
                    ops.add(new Op(floor, true));
                    for (int d = 1; d <= FILL_DOWN; d++) {
                        BlockPos under = new BlockPos(x, levelY - d, z);
                        if (solid(w, under)) {
                            break;
                        }
                        if (!w.getBlockState(under).getFluidState().isEmpty()) {
                            break; // não aterra lago: a validação já recusou esses lugares
                        }
                        ops.add(new Op(under, true));
                    }
                }
            }
        }
        return ops;
    }

    private static boolean solid(ServerWorld w, BlockPos p) {
        BlockState s = w.getBlockState(p);
        return s.isSideSolidFullSquare(w, p, Direction.UP);
    }

    /** Bloco em que a planta foi posta, ou terra se a obra não veio de uma planta. */
    static Block surfaceBlock(Project p) {
        Block b = byId(p.levelBlock);
        return b == null ? Blocks.DIRT : b;
    }

    /**
     * O que usar para encher: o bloco da planta quando há no estoque; senão o parente mais próximo que haja
     * (grama vira terra, arenito vira areia), porque melhor um chão de terra do que a obra parada.
     */
    static String fillChoice(BuilderController c, Project p) {
        String own = itemId(surfaceBlock(p));
        if (own != null && c.available(own) > 0) {
            return own;
        }
        for (Block alt : family(surfaceBlock(p))) {
            String id = itemId(alt);
            if (id != null && c.available(id) > 0) {
                return id;
            }
        }
        return own;
    }

    /** Parentes aceitáveis de um bloco de terreno, do mais parecido para o menos. */
    private static List<Block> family(Block b) {
        if (b == Blocks.GRASS_BLOCK || b == Blocks.PODZOL || b == Blocks.MYCELIUM
                || b == Blocks.ROOTED_DIRT || b == Blocks.COARSE_DIRT || b == Blocks.DIRT_PATH
                || b == Blocks.FARMLAND || b == Blocks.MUD) {
            return List.of(Blocks.DIRT, Blocks.COARSE_DIRT);
        }
        if (b == Blocks.SAND || b == Blocks.SANDSTONE || b == Blocks.SMOOTH_SANDSTONE) {
            return List.of(Blocks.SAND, Blocks.SANDSTONE);
        }
        if (b == Blocks.RED_SAND || b == Blocks.RED_SANDSTONE) {
            return List.of(Blocks.RED_SAND, Blocks.SAND);
        }
        if (b == Blocks.SNOW_BLOCK || b == Blocks.POWDER_SNOW) {
            return List.of(Blocks.SNOW_BLOCK, Blocks.DIRT);
        }
        if (b == Blocks.GRAVEL || b == Blocks.CLAY) {
            return List.of(Blocks.GRAVEL, Blocks.DIRT);
        }
        return List.of(Blocks.DIRT, Blocks.COBBLESTONE, Blocks.SAND);
    }

    /** Id do item correspondente ao bloco, ou null se ele não vira item. */
    static String itemId(Block b) {
        net.minecraft.item.Item item = b.asItem();
        if (item == net.minecraft.item.Items.AIR) {
            return null;
        }
        return Registries.ITEM.getId(item).toString();
    }

    static Block byId(String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        Identifier parsed = Identifier.tryParse(id);
        if (parsed == null || !Registries.BLOCK.containsId(parsed)) {
            return null;
        }
        return Registries.BLOCK.get(parsed);
    }
}
