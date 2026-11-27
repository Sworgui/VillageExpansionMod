package dev.villageexpansion.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Mundo falso para testar o planejador sem o Minecraft. */
final class PlannerFixture implements RecipePlanner.Oracle {
    final Map<String, List<RecipeDef>> recipes = new HashMap<>();
    final Map<String, GatherInfo> gatherable = new HashMap<>();
    final Set<Station> stationsNearby = new HashSet<>();
    final Set<String> villagerItems = new HashSet<>();
    String preferredWoodPrefix = "minecraft:oak_";

    static final List<String> LOGS = List.of("minecraft:oak_log", "minecraft:spruce_log", "minecraft:birch_log");
    static final List<String> PLANKS = List.of("minecraft:oak_planks", "minecraft:spruce_planks", "minecraft:birch_planks");

    static PlannerFixture vanilla() {
        PlannerFixture f = new PlannerFixture();
        for (String log : LOGS) {
            f.gatherable.put(log, GatherInfo.block(ToolFamily.AXE, 0, false));
        }
        f.gatherable.put("minecraft:cobblestone", GatherInfo.block(ToolFamily.PICKAXE, 0, true));
        f.gatherable.put("minecraft:raw_iron", GatherInfo.block(ToolFamily.PICKAXE, 1, true));
        f.gatherable.put("minecraft:sand", GatherInfo.block(ToolFamily.SHOVEL, 0, false));
        for (int i = 0; i < LOGS.size(); i++) {
            f.add(new RecipeDef("planks_" + i, PLANKS.get(i), 4, List.of(new Need(List.of(LOGS.get(i)), 1)),
                    Station.NONE, true));
        }
        f.add(new RecipeDef("stick", "minecraft:stick", 4, List.of(new Need(PLANKS, 2)), Station.NONE, true));
        f.add(new RecipeDef("table", "minecraft:crafting_table", 1, List.of(new Need(PLANKS, 4)), Station.NONE, true));
        f.add(new RecipeDef("furnace", "minecraft:furnace", 1,
                List.of(new Need(List.of("minecraft:cobblestone"), 8)), Station.CRAFTING_TABLE, true));
        f.tool("wooden_shovel", "shovel", PLANKS, 1);
        f.tool("wooden_pickaxe", "pickaxe", PLANKS, 3);
        f.add(new RecipeDef("stone_pickaxe", "minecraft:stone_pickaxe", 1,
                List.of(new Need(List.of("minecraft:cobblestone"), 3), new Need(List.of("minecraft:stick"), 2)),
                Station.CRAFTING_TABLE, true));
        f.add(new RecipeDef("iron_ingot", "minecraft:iron_ingot", 1,
                List.of(new Need(List.of("minecraft:raw_iron"), 1), new Need(LOGS, 1)), Station.FURNACE, true));
        f.add(new RecipeDef("iron_pickaxe", "minecraft:iron_pickaxe", 1,
                List.of(new Need(List.of("minecraft:iron_ingot"), 3), new Need(List.of("minecraft:stick"), 2)),
                Station.CRAFTING_TABLE, true));
        return f;
    }

    void tool(String name, String kind, List<String> head, int headCount) {
        add(new RecipeDef(name, "minecraft:" + name, 1,
                List.of(new Need(head, headCount), new Need(List.of("minecraft:stick"), 2)),
                Station.CRAFTING_TABLE, true));
    }

    void add(RecipeDef r) {
        recipes.computeIfAbsent(r.output(), k -> new ArrayList<>()).add(r);
    }

    @Override public List<RecipeDef> recipesFor(String item) { return recipes.getOrDefault(item, List.of()); }
    @Override public Optional<GatherInfo> gather(String item) { return Optional.ofNullable(gatherable.get(item)); }
    @Override public boolean villagerProvides(String item) { return villagerItems.contains(item); }
    @Override public boolean stationAvailable(Station s) { return stationsNearby.contains(s); }
    @Override public String stationItem(Station s) {
        return switch (s) { case CRAFTING_TABLE -> "minecraft:crafting_table"; case FURNACE -> "minecraft:furnace"; default -> null; };
    }
    @Override public int rank(String item) { return item.startsWith(preferredWoodPrefix) ? 0 : gatherable.containsKey(item) ? 1 : 2; }

    Plan plan(String goal, int n, Map<String, Integer> inv, Map<ToolFamily, Integer> tools) {
        return RecipePlanner.plan(this, goal, n, inv, tools, null);
    }
}
