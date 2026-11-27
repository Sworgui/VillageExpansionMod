package dev.villageexpansion.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class BiomePaletteTest {
    @Test
    void specTable() {
        assertEquals("oak", BiomePalette.forBiome("minecraft:plains").wood());
        assertEquals("oak", BiomePalette.forBiome("minecraft:forest").wood());
        assertEquals("spruce", BiomePalette.forBiome("minecraft:taiga").wood());
        assertEquals("spruce", BiomePalette.forBiome("minecraft:snowy_taiga").wood());
        assertEquals("birch", BiomePalette.forBiome("minecraft:birch_forest").wood());
        assertEquals("dark_oak", BiomePalette.forBiome("minecraft:dark_forest").wood());
        assertEquals("cherry", BiomePalette.forBiome("minecraft:cherry_grove").wood());
        assertEquals("jungle", BiomePalette.forBiome("minecraft:jungle").wood());
        assertEquals("acacia", BiomePalette.forBiome("minecraft:savanna").wood());
        assertEquals("mangrove", BiomePalette.forBiome("minecraft:mangrove_swamp").wood());
        assertNull(BiomePalette.forBiome("minecraft:desert").wood());
        assertEquals("desert", BiomePalette.forBiome("minecraft:desert").style());
    }

    @Test
    void plainsDoesNotUseSpruce() {
        assertNotEquals("spruce", BiomePalette.forBiome("minecraft:plains").wood());
    }

    @Test
    void unknownBiomeFallsBackAndTableIsExtensible() {
        assertEquals(BiomePalette.DEFAULT, BiomePalette.forBiome("othermod:weird_land"));
        BiomePalette.register("othermod:weird_land", "cherry", "plains");
        assertEquals("cherry", BiomePalette.forBiome("othermod:weird_land").wood());
        assertEquals(BiomePalette.DEFAULT, BiomePalette.forBiome(null));
    }

    @Test
    void migratesPendingSpruceDependenciesToOak() {
        assertEquals("minecraft:oak_log", BiomePalette.migrate("minecraft:spruce_log", "oak"));
        assertEquals("minecraft:oak_planks", BiomePalette.migrate("minecraft:spruce_planks", "oak"));
        assertEquals("minecraft:oak_slab", BiomePalette.migrate("minecraft:spruce_slab", "oak"));
        assertEquals("minecraft:oak_fence_gate", BiomePalette.migrate("minecraft:spruce_fence_gate", "oak"));
        assertEquals("minecraft:stripped_oak_log", BiomePalette.migrate("minecraft:stripped_spruce_log", "oak"));
        assertEquals("minecraft:dark_oak_door", BiomePalette.migrate("minecraft:oak_door", "dark_oak"));
    }

    @Test
    void migrationLeavesOtherItemsAlone() {
        assertEquals("minecraft:cobblestone", BiomePalette.migrate("minecraft:cobblestone", "oak"));
        assertEquals("minecraft:spruce_planks", BiomePalette.migrate("minecraft:spruce_planks", null));
        assertEquals("minecraft:oak_sapling", BiomePalette.migrate("minecraft:oak_sapling", "birch"));
        assertEquals("modx:oak_planks", BiomePalette.migrate("modx:oak_planks", "birch"));
    }
}
