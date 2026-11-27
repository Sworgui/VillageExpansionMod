package dev.villageexpansion.ai;

import dev.villageexpansion.core.GatherInfo;
import dev.villageexpansion.core.RecipeDef;
import dev.villageexpansion.core.RecipePlanner;
import dev.villageexpansion.core.Station;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Liga o planejador puro ao mundo real: receitas, fontes naturais, estações e villagers próximos. */
final class WorldOracle implements RecipePlanner.Oracle {
    private final RecipeIndex index;
    private final String wood;
    private final Set<Station> stations;
    private final Set<String> professions;

    WorldOracle(RecipeIndex index, String wood, Set<Station> stationsNearby, Set<String> professions) {
        this.index = index;
        this.wood = wood;
        this.stations = stationsNearby;
        this.professions = professions;
    }

    @Override
    public List<RecipeDef> recipesFor(String item) {
        return index.recipesFor(item);
    }

    @Override
    public Optional<GatherInfo> gather(String item) {
        return Sources.info(item);
    }

    @Override
    public boolean villagerProvides(String item) {
        for (String p : professions) {
            if (VillagerSupply.provides(p, item)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean stationAvailable(Station s) {
        return stations.contains(s);
    }

    @Override
    public String stationItem(Station s) {
        return switch (s) {
            case CRAFTING_TABLE -> "minecraft:crafting_table";
            case FURNACE -> "minecraft:furnace";
            default -> null;
        };
    }

    @Override
    public int rank(String item) {
        if (wood != null && item.startsWith("minecraft:" + wood + "_")) {
            return 0;
        }
        if (item.equals("minecraft:coal") || item.equals("minecraft:charcoal")) {
            return 3;
        }
        if (Sources.info(item).isPresent()) {
            return 1;
        }
        return index.recipesFor(item).isEmpty() ? 9 : 2;
    }
}
