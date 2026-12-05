package dev.villageexpansion.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class RecipePlannerTest {

    private static List<String> names(Plan p) {
        return p.steps().stream().map(s -> s.kind() + ":" + s.item()).collect(Collectors.toList());
    }

    @Test
    void woodenShovelWithOakPlanksFromScratch() {
        PlannerFixture f = PlannerFixture.vanilla();
        Plan p = f.plan("minecraft:wooden_shovel", 1, Map.of(), Map.of());
        assertTrue(p.ok(), p.reason());
        List<String> n = names(p);
        assertEquals("GATHER:minecraft:oak_log", n.get(0), "primeiro passo deve ser coletar o log da madeira preferida");
        assertEquals("CRAFT:minecraft:wooden_shovel", n.get(n.size() - 1), "o objetivo final vem por último");
        assertTrue(n.indexOf("CRAFT:minecraft:oak_planks") < n.indexOf("CRAFT:minecraft:stick"));
        assertTrue(n.indexOf("CRAFT:minecraft:stick") < n.indexOf("CRAFT:minecraft:wooden_shovel"));
        assertTrue(n.contains("CRAFT:minecraft:crafting_table"), "sem mesa por perto: a mesa precisa ser fabricada");
        assertFalse(n.stream().anyMatch(s -> s.contains("spruce") || s.contains("birch")));
    }

    @Test
    void usesSprucePlanksAlreadyInInventory() {
        PlannerFixture f = PlannerFixture.vanilla();
        f.stationsNearby.add(Station.CRAFTING_TABLE);
        Plan p = f.plan("minecraft:wooden_shovel", 1, Map.of("minecraft:spruce_planks", 8), Map.of());
        assertTrue(p.ok(), p.reason());
        assertTrue(names(p).stream().noneMatch(s -> s.startsWith("GATHER")), "não precisa coletar nada");
        PlanStep last = p.steps().get(p.steps().size() - 1);
        assertEquals("minecraft:wooden_shovel", last.item());
    }

    @Test
    void usesBirchPlanksInInventory() {
        PlannerFixture f = PlannerFixture.vanilla();
        f.stationsNearby.add(Station.CRAFTING_TABLE);
        Plan p = f.plan("minecraft:wooden_shovel", 1, Map.of("minecraft:birch_planks", 3), Map.of());
        assertTrue(p.ok(), p.reason());
        assertTrue(names(p).stream().noneMatch(s -> s.startsWith("GATHER")));
        PlanStep sticks = p.steps().stream().filter(s -> s.item().equals("minecraft:stick")).findFirst().orElseThrow();
        assertEquals(2, sticks.inputs().get("minecraft:birch_planks").intValue());
    }

    @Test
    void existingStationIsNotCrafted() {
        PlannerFixture f = PlannerFixture.vanilla();
        f.stationsNearby.add(Station.CRAFTING_TABLE);
        Plan p = f.plan("minecraft:wooden_shovel", 1, Map.of(), Map.of());
        assertTrue(p.ok(), p.reason());
        assertFalse(names(p).contains("CRAFT:minecraft:crafting_table"));
    }

    @Test
    void alreadyHaveItemMeansEmptyPlan() {
        PlannerFixture f = PlannerFixture.vanilla();
        Plan p = f.plan("minecraft:wooden_shovel", 1, Map.of("minecraft:wooden_shovel", 1), Map.of());
        assertTrue(p.ok());
        assertTrue(p.steps().isEmpty());
    }

    @Test
    void gatheringStoneRequiresPickaxeChain() {
        PlannerFixture f = PlannerFixture.vanilla();
        Plan p = f.plan("minecraft:cobblestone", 3, Map.of(), Map.of());
        assertTrue(p.ok(), p.reason());
        List<String> n = names(p);
        assertTrue(n.indexOf("CRAFT:minecraft:wooden_pickaxe") < n.indexOf("GATHER:minecraft:cobblestone"),
                "a picareta de madeira precisa existir antes de coletar pedra: " + n);
    }

    @Test
    void lostStonePickaxeToMineIron_fullProgression() {
        PlannerFixture f = PlannerFixture.vanilla();
        Plan p = f.plan("minecraft:raw_iron", 1, Map.of(), Map.of());
        assertTrue(p.ok(), p.reason());
        List<String> n = names(p);
        int wp = n.indexOf("CRAFT:minecraft:wooden_pickaxe");
        int cobble = n.indexOf("GATHER:minecraft:cobblestone");
        int sp = n.indexOf("CRAFT:minecraft:stone_pickaxe");
        int iron = n.indexOf("GATHER:minecraft:raw_iron");
        assertTrue(wp >= 0 && wp < cobble && cobble < sp && sp < iron, n.toString());
    }

    @Test
    void startingFromStoneSkipsWoodenPickaxe() {
        PlannerFixture f = PlannerFixture.vanilla();
        f.stationsNearby.add(Station.CRAFTING_TABLE);
        Plan p = f.plan("minecraft:raw_iron", 1,
                Map.of("minecraft:cobblestone", 3, "minecraft:stick", 2), Map.of());
        assertTrue(p.ok(), p.reason());
        assertFalse(names(p).contains("CRAFT:minecraft:wooden_pickaxe"));
        assertTrue(names(p).contains("CRAFT:minecraft:stone_pickaxe"));
    }

    @Test
    void ownedToolSkipsToolCrafting() {
        PlannerFixture f = PlannerFixture.vanilla();
        Plan p = f.plan("minecraft:raw_iron", 2, Map.of(), Map.of(ToolFamily.PICKAXE, 1));
        assertTrue(p.ok(), p.reason());
        assertEquals(List.of("GATHER:minecraft:raw_iron"), names(p));
    }

    @Test
    void ironPickaxeNeedsSmeltingWithFurnace() {
        PlannerFixture f = PlannerFixture.vanilla();
        Plan p = f.plan("minecraft:iron_pickaxe", 1, Map.of(), Map.of());
        assertTrue(p.ok(), p.reason());
        assertTrue(p.steps().stream().anyMatch(s -> s.kind() == PlanStep.Kind.SMELT));
        assertTrue(names(p).contains("CRAFT:minecraft:furnace"));
    }

    @Test
    void directCycleIsRejected() {
        PlannerFixture f = new PlannerFixture();
        f.add(new RecipeDef("a", "x:a", 1, List.of(new Need(List.of("x:b"), 1)), Station.NONE, true));
        f.add(new RecipeDef("b", "x:b", 1, List.of(new Need(List.of("x:a"), 1)), Station.NONE, true));
        Plan p = f.plan("x:a", 1, Map.of(), Map.of());
        assertFalse(p.ok());
        assertTrue(p.nodes() < 100, "o ciclo deve ser cortado imediatamente, não por estouro de limite");
    }

    @Test
    void shovelPlanksShovelLoopFromSpecIsRejected() {
        PlannerFixture f = new PlannerFixture();
        f.add(new RecipeDef("shovel", "m:wooden_shovel", 1, List.of(new Need(List.of("m:oak_planks"), 1)), Station.NONE, true));
        f.add(new RecipeDef("planks_from_shovel", "m:oak_planks", 1, List.of(new Need(List.of("m:wooden_shovel"), 1)), Station.NONE, true));
        Plan p = f.plan("m:wooden_shovel", 1, Map.of(), Map.of());
        assertFalse(p.ok());
    }

    @Test
    void cycleIsAvoidedWhenAnotherAlternativeExists() {
        PlannerFixture f = PlannerFixture.vanilla();
        // receita "ruim": planks a partir de gravetos (ciclo com sticks); o planejador deve usar a de logs
        f.add(new RecipeDef("planks_from_sticks", "minecraft:oak_planks", 1,
                List.of(new Need(List.of("minecraft:stick"), 4)), Station.NONE, false));
        Plan p = f.plan("minecraft:wooden_shovel", 1, Map.of(), Map.of());
        assertTrue(p.ok(), p.reason());
        assertEquals("GATHER:minecraft:oak_log", names(p).get(0));
    }

    @Test
    void impossibleRecipesAreDiscardedAndAnotherAlternativeIsTried() {
        PlannerFixture f = PlannerFixture.vanilla();
        f.add(new RecipeDef("impossible", "minecraft:oak_planks", 4,
                List.of(new Need(List.of("modx:unobtainium"), 1)), Station.NONE, false));
        Plan p = f.plan("minecraft:oak_planks", 4, Map.of(), Map.of());
        assertTrue(p.ok(), p.reason());
        assertEquals(List.of("GATHER:minecraft:oak_log", "CRAFT:minecraft:oak_planks"), names(p));
    }

    @Test
    void vanillaRecipeIsPreferredOverEquivalentModdedOne() {
        PlannerFixture f = PlannerFixture.vanilla();
        f.add(new RecipeDef("modded_sticks", "minecraft:stick", 8,
                List.of(new Need(PlannerFixture.PLANKS, 1)), Station.NONE, false));
        Plan p = f.plan("minecraft:stick", 4, Map.of("minecraft:oak_planks", 4), Map.of());
        assertTrue(p.ok());
        assertEquals("stick", p.steps().get(0).recipe().id(), "a receita vanilla deve ter preferência");
    }

    @Test
    void moddedRecipeIsUsedWhenItIsTheOnlyOption() {
        PlannerFixture f = PlannerFixture.vanilla();
        f.add(new RecipeDef("modded_gem", "mod:gem", 1, List.of(new Need(List.of("minecraft:cobblestone"), 2)),
                Station.NONE, false));
        Plan p = f.plan("mod:gem", 1, Map.of("minecraft:cobblestone", 2), Map.of());
        assertTrue(p.ok(), p.reason());
        assertEquals("modded_gem", p.steps().get(0).recipe().id());
    }

    @Test
    void villagerSuppliedToolCostsNothing() {
        PlannerFixture f = PlannerFixture.vanilla();
        f.villagerItems.add("minecraft:iron_pickaxe");
        Plan p = f.plan("minecraft:iron_pickaxe", 1, Map.of(), Map.of());
        assertTrue(p.ok());
        assertEquals(List.of("FETCH:minecraft:iron_pickaxe"), names(p));
    }

    @Test
    void depthAndNodeLimitsStopRunawayChains() {
        PlannerFixture f = new PlannerFixture();
        for (int i = 0; i < 60; i++) {
            f.add(new RecipeDef("r" + i, "c:i" + i, 1, List.of(new Need(List.of("c:i" + (i + 1)), 1)), Station.NONE, true));
        }
        Plan p = f.plan("c:i0", 1, Map.of(), Map.of());
        assertFalse(p.ok());
        assertTrue(p.nodes() <= 4001);
    }

    @Test
    void leftoversAreReusedWithinPlan() {
        PlannerFixture f = PlannerFixture.vanilla();
        f.stationsNearby.add(Station.CRAFTING_TABLE);
        Plan p = f.plan("minecraft:wooden_pickaxe", 1, Map.of(), Map.of());
        assertTrue(p.ok(), p.reason());
        int logs = p.steps().stream().filter(s -> s.kind() == PlanStep.Kind.GATHER)
                .mapToInt(PlanStep::count).sum();
        assertEquals(2, logs, "3 tábuas + 2 gravetos = 5 tábuas = 2 logs (sobras reaproveitadas)");
    }

    @Test
    void biomeWoodPreferenceDrivesLogChoice() {
        PlannerFixture f = PlannerFixture.vanilla();
        f.preferredWoodPrefix = "minecraft:spruce_";
        f.stationsNearby.add(Station.CRAFTING_TABLE);
        Plan p = f.plan("minecraft:wooden_shovel", 1, Map.of(), Map.of());
        assertTrue(p.ok(), p.reason());
        assertEquals("GATHER:minecraft:spruce_log", names(p).get(0));
    }

    @Test
    void blockedAlternativeIsNeverChosen_sandInsteadOfRedSand() {
        // red_sand vem antes de sand na ordem alfabética: sem rank/bloqueio ele seria escolhido
        PlannerFixture f = new PlannerFixture();
        f.add(new RecipeDef("glass", "minecraft:glass", 1,
                List.of(new Need(List.of("minecraft:red_sand", "minecraft:sand"), 1)), Station.NONE, true));
        f.gatherable.put("minecraft:sand", GatherInfo.block(ToolFamily.SHOVEL, 0, false));
        // red_sand NÃO é coletável aqui (equivale a um item marcado como sem recurso acessível)
        Plan p = f.plan("minecraft:glass", 1, Map.of(), Map.of());
        assertTrue(p.ok(), p.reason());
        assertEquals("GATHER:minecraft:sand", names(p).get(0));
        assertFalse(names(p).stream().anyMatch(s -> s.contains("red_sand")));
    }

    @Test
    void localMaterialRankDecidesBetweenGatherableAlternatives() {
        PlannerFixture f = new PlannerFixture() {
            @Override public int rank(String item) { return item.equals("minecraft:sand") ? 1 : 7; }
        };
        f.add(new RecipeDef("glass", "minecraft:glass", 1,
                List.of(new Need(List.of("minecraft:red_sand", "minecraft:sand"), 1)), Station.NONE, true));
        f.gatherable.put("minecraft:sand", GatherInfo.block(ToolFamily.SHOVEL, 0, false));
        f.gatherable.put("minecraft:red_sand", GatherInfo.block(ToolFamily.SHOVEL, 0, false));
        Plan p = f.plan("minecraft:glass", 1, Map.of(), Map.of());
        assertTrue(p.ok(), p.reason());
        assertEquals("GATHER:minecraft:sand", names(p).get(0));
    }
}
