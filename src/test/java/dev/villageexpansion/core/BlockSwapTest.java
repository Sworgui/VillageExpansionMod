package dev.villageexpansion.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class BlockSwapTest {
    @Test
    void redSandFamilyWorksInBothDirections() {
        assertTrue(BlockSwap.alternatives("minecraft:red_sand").contains("minecraft:sand"));
        assertTrue(BlockSwap.alternatives("minecraft:sand").contains("minecraft:red_sand"));
    }

    @Test
    void variantsFollowTheFamilyWithoutBeingListed() {
        assertTrue(BlockSwap.alternatives("minecraft:red_sandstone_stairs").contains("minecraft:sandstone_stairs"));
        assertTrue(BlockSwap.alternatives("minecraft:cut_red_sandstone_slab").contains("minecraft:cut_sandstone_slab"));
        assertTrue(BlockSwap.alternatives("minecraft:smooth_red_sandstone").contains("minecraft:smooth_sandstone"));
    }

    @Test
    void deepslateBecomesStoneAndCobble() {
        assertTrue(BlockSwap.alternatives("minecraft:cobbled_deepslate").contains("minecraft:cobblestone"));
        assertTrue(BlockSwap.alternatives("minecraft:cobbled_deepslate_wall").contains("minecraft:cobblestone_wall"));
        assertTrue(BlockSwap.alternatives("minecraft:deepslate_bricks").contains("minecraft:stone_bricks"));
    }

    @Test
    void colorDoesNotMatterForTerracotta() {
        assertTrue(BlockSwap.alternatives("minecraft:cyan_terracotta").contains("minecraft:terracotta"));
        assertTrue(BlockSwap.alternatives("minecraft:light_gray_concrete").contains("minecraft:concrete"));
    }

    @Test
    void stoneVariantsCollapseToStone() {
        assertTrue(BlockSwap.alternatives("minecraft:andesite").contains("minecraft:stone"));
        assertTrue(BlockSwap.alternatives("minecraft:mossy_cobblestone").contains("minecraft:cobblestone"));
        assertTrue(BlockSwap.alternatives("minecraft:coarse_dirt").contains("minecraft:dirt"));
    }

    @Test
    void neverSuggestsItselfAndLeavesWoodAlone() {
        for (String id : List.of("minecraft:sand", "minecraft:stone", "minecraft:oak_planks",
                "minecraft:red_sandstone_stairs")) {
            assertFalse(BlockSwap.alternatives(id).contains(id), id + " não pode substituir a si mesmo");
        }
        assertTrue(BlockSwap.alternatives("minecraft:oak_planks").isEmpty(), "madeira é tratada pela paleta de bioma");
        assertTrue(BlockSwap.alternatives("minecraft:white_bed").isEmpty());
    }

    @Test
    void nullAndUnknownAreSafe() {
        assertTrue(BlockSwap.alternatives(null).isEmpty());
        assertTrue(BlockSwap.alternatives("modx:bloco_estranho").isEmpty());
        assertTrue(BlockSwap.alternatives("modx:red_sand").contains("modx:sand"), "preserva o namespace do mod");
    }
}
