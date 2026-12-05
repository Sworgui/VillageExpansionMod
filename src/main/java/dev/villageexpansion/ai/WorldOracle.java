package dev.villageexpansion.ai;

import dev.villageexpansion.core.GatherInfo;
import dev.villageexpansion.core.RecipeDef;
import dev.villageexpansion.core.RecipePlanner;
import dev.villageexpansion.core.Station;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/** Liga o planejador puro ao mundo real: receitas, fontes naturais, estações e villagers próximos. */
final class WorldOracle implements RecipePlanner.Oracle {
    private final RecipeIndex index;
    private final String wood;
    private final Set<Station> stations;
    private final Set<String> professions;
    private final Predicate<String> blocked;
    private final Predicate<String> nearby;

    /**
     * @param blocked itens que já falharam (sem recurso acessível): o planejador não os considera coletáveis
     * @param nearby  se existe alguma fonte natural do item por perto (preferência por materiais locais)
     */
    WorldOracle(RecipeIndex index, String wood, Set<Station> stationsNearby, Set<String> professions,
                Predicate<String> blocked, Predicate<String> nearby) {
        this.index = index;
        this.wood = wood;
        this.stations = stationsNearby;
        this.professions = professions;
        this.blocked = blocked;
        this.nearby = nearby;
    }

    @Override
    public List<RecipeDef> recipesFor(String item) {
        return index.recipesFor(item);
    }

    @Override
    public Optional<GatherInfo> gather(String item) {
        return blocked.test(item) ? Optional.empty() : Sources.info(item);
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
        if (Sources.info(item).isPresent()) {
            int r = nearby.test(item) ? 1 : 7;
            return item.startsWith("minecraft:red_") ? r + 1 : r;
        }
        return index.recipesFor(item).isEmpty() ? 9 : 2;
    }
}
