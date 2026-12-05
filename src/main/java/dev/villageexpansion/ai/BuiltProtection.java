package dev.villageexpansion.ai;

import dev.villageexpansion.config.ModConfig;
import dev.villageexpansion.world.PlacedBlocks;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/**
 * Nada do que um jogador construiu é matéria-prima. Duas camadas:
 * <ol>
 *   <li>registro do que jogadores colocaram ({@link PlacedBlocks}) — resposta exata;</li>
 *   <li>vizinhança fabricada: pedregulho encostado em tábua, vidro, porta ou tocha é parede de alguém,
 *       não pedra do mundo. Pega o que foi construído antes de o mod ser instalado.</li>
 * </ol>
 */
final class BuiltProtection {
    private BuiltProtection() {
    }

    /** O bloco é obra de alguém (ou está colado numa)? Então não se coleta. */
    static boolean isBuilt(ServerWorld w, BlockPos pos) {
        if (!ModConfig.protectPlayerBuilds) {
            return false;
        }
        PlacedBlocks placed = PlacedBlocks.get(w);
        if (placed.isPlayerPlaced(pos)) {
            return true;
        }
        int r = ModConfig.builtScanRadius;
        if (placed.anyNear(pos, r)) {
            return true;
        }
        for (BlockPos p : BlockPos.iterate(pos.add(-r, -r, -r), pos.add(r, r, r))) {
            if (crafted(w.getBlockState(p))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Bloco que não nasce no mundo: alguém fabricou e colocou. Madeira bruta e pedra ficam de fora de propósito
     * (são o que a natureza tem), por isso a regra olha a vizinhança e não o bloco em si.
     */
    static boolean crafted(BlockState s) {
        if (s.isAir()) {
            return false;
        }
        if (s.isIn(BlockTags.PLANKS) || s.isIn(BlockTags.WOODEN_STAIRS) || s.isIn(BlockTags.WOODEN_SLABS)
                || s.isIn(BlockTags.WOODEN_FENCES) || s.isIn(BlockTags.FENCE_GATES)
                || s.isIn(BlockTags.DOORS) || s.isIn(BlockTags.TRAPDOORS) || s.isIn(BlockTags.SIGNS)
                || s.isIn(BlockTags.WALL_SIGNS) || s.isIn(BlockTags.BEDS) || s.isIn(BlockTags.WOOL)
                || s.isIn(BlockTags.WOOL_CARPETS) || s.isIn(BlockTags.BUTTONS)
                || s.isIn(BlockTags.PRESSURE_PLATES) || s.isIn(BlockTags.RAILS)
                || s.isIn(BlockTags.STONE_BRICKS) || s.isIn(BlockTags.IMPERMEABLE)
                || s.isIn(BlockTags.CANDLES) || s.isIn(BlockTags.ANVIL)) {
            return true;
        }
        return s.isOf(Blocks.GLASS) || s.isOf(Blocks.GLASS_PANE) || s.isOf(Blocks.TORCH)
                || s.isOf(Blocks.WALL_TORCH) || s.isOf(Blocks.LANTERN) || s.isOf(Blocks.SOUL_LANTERN)
                || s.isOf(Blocks.CHEST) || s.isOf(Blocks.TRAPPED_CHEST) || s.isOf(Blocks.BARREL)
                || s.isOf(Blocks.CRAFTING_TABLE) || s.isOf(Blocks.FURNACE) || s.isOf(Blocks.BLAST_FURNACE)
                || s.isOf(Blocks.SMOKER) || s.isOf(Blocks.LADDER) || s.isOf(Blocks.BOOKSHELF)
                || s.isOf(Blocks.BRICKS) || s.isOf(Blocks.BRICK_STAIRS) || s.isOf(Blocks.BRICK_SLAB)
                || s.isOf(Blocks.TERRACOTTA) || s.isOf(Blocks.HOPPER) || s.isOf(Blocks.ITEM_FRAME)
                || s.isOf(Blocks.SCAFFOLDING) || s.isOf(Blocks.REDSTONE_WIRE) || s.isOf(Blocks.REPEATER)
                || s.isOf(Blocks.COMPARATOR) || s.isOf(Blocks.LEVER) || s.isOf(Blocks.BELL)
                || s.isOf(Blocks.CAMPFIRE) || s.isOf(Blocks.SMITHING_TABLE) || s.isOf(Blocks.LOOM)
                || s.isOf(Blocks.CARTOGRAPHY_TABLE) || s.isOf(Blocks.FLETCHING_TABLE)
                || s.isOf(Blocks.GRINDSTONE) || s.isOf(Blocks.STONECUTTER) || s.isOf(Blocks.LECTERN)
                || s.isOf(Blocks.COMPOSTER) || s.isOf(Blocks.CAULDRON) || s.isOf(Blocks.BREWING_STAND);
    }
}
