package dev.villageexpansion.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ToolRulesTest {
    private static ToolSpec t(String id) {
        return ToolRules.parse(id).orElseThrow();
    }

    @Test
    void parsesVanillaTools() {
        ToolSpec s = t("minecraft:stone_shovel");
        assertEquals(ToolFamily.SHOVEL, s.family());
        assertEquals(1, s.level());
        assertTrue(ToolRules.parse("minecraft:stick").isEmpty());
        assertTrue(ToolRules.parse("minecraft:oak_planks").isEmpty());
    }

    @Test
    void stoneShovelSatisfiesWoodenShovelRequirement() {
        assertTrue(ToolRules.satisfies(t("minecraft:stone_shovel"), ToolFamily.SHOVEL, 0));
    }

    @Test
    void ironShovelSatisfiesStoneShovelRequirement() {
        assertTrue(ToolRules.satisfies(t("minecraft:iron_shovel"), ToolFamily.SHOVEL, 1));
    }

    @Test
    void stonePickaxeCannotMineDiamondOre() {
        assertFalse(ToolRules.satisfies(t("minecraft:stone_pickaxe"), ToolFamily.PICKAXE, 2));
    }

    @Test
    void ironPickaxeMinesDiamondOreButNotObsidian() {
        assertTrue(ToolRules.satisfies(t("minecraft:iron_pickaxe"), ToolFamily.PICKAXE, 2));
        assertFalse(ToolRules.satisfies(t("minecraft:iron_pickaxe"), ToolFamily.PICKAXE, 3));
    }

    @Test
    void diamondPickaxeMinesObsidian() {
        assertTrue(ToolRules.satisfies(t("minecraft:diamond_pickaxe"), ToolFamily.PICKAXE, 3));
    }

    @Test
    void differentFamiliesAreNotInterchangeable() {
        assertFalse(ToolRules.satisfies(t("minecraft:diamond_shovel"), ToolFamily.PICKAXE, 0));
        assertFalse(ToolRules.satisfies(t("minecraft:iron_axe"), ToolFamily.SHOVEL, 0));
    }

    @Test
    void goldenToolsAreFastButHaveWoodenHarvestLevel() {
        ToolSpec gold = t("minecraft:golden_pickaxe");
        assertEquals(0, gold.level());
        assertTrue(gold.speed() > t("minecraft:diamond_pickaxe").speed());
        assertFalse(ToolRules.satisfies(gold, ToolFamily.PICKAXE, 1));
    }

    @Test
    void bestToolPicksFastestAmongSufficient() {
        List<ToolSpec> belt = List.of(t("minecraft:wooden_pickaxe"), t("minecraft:iron_pickaxe"),
                t("minecraft:golden_pickaxe"), t("minecraft:diamond_shovel"));
        Optional<ToolSpec> best = ToolRules.best(belt, ToolFamily.PICKAXE, 0);
        assertEquals("minecraft:golden_pickaxe", best.orElseThrow().itemId(), "ouro é mais rápido e atende nível 0");
        assertEquals("minecraft:iron_pickaxe", ToolRules.best(belt, ToolFamily.PICKAXE, 2).orElseThrow().itemId());
        assertTrue(ToolRules.best(belt, ToolFamily.PICKAXE, 3).isEmpty());
        assertTrue(ToolRules.best(belt, ToolFamily.AXE, 0).isEmpty());
    }

    @Test
    void ladderStartsAtCheapestSufficientTier() {
        assertEquals("minecraft:stone_pickaxe", ToolRules.ladder(ToolFamily.PICKAXE, 1).get(0));
        assertEquals("minecraft:wooden_axe", ToolRules.ladder(ToolFamily.AXE, 0).get(0));
        assertEquals(List.of("minecraft:diamond_pickaxe"), ToolRules.ladder(ToolFamily.PICKAXE, 3));
    }

    @Test
    void modToolsCanBeRegistered() {
        ToolRules.registerTool(new ToolSpec("mod:ruby_pick", ToolFamily.PICKAXE, 2, 7f));
        assertEquals(2, t("mod:ruby_pick").level());
    }
}
