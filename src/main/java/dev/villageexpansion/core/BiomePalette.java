package dev.villageexpansion.core;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tabela extensível bioma -> madeira preferencial + estilo de vila (pasta dos templates vanilla).
 * wood == null significa "não trocar a madeira do template" (ex.: Deserto usa arenito).
 */
public final class BiomePalette {
    private BiomePalette() {
    }

    public record Entry(String wood, String style) {
    }

    public static final Entry DEFAULT = new Entry("oak", "plains");
    private static final Map<String, Entry> TABLE = new ConcurrentHashMap<>();
    private static final Pattern WOOD_BLOCK = Pattern.compile(
            "^minecraft:(stripped_)?(dark_oak|oak|spruce|birch|jungle|acacia|mangrove|cherry)_"
                    + "(planks|log|wood|slab|stairs|fence_gate|fence|door|trapdoor|button|pressure_plate"
                    + "|wall_hanging_sign|hanging_sign|wall_sign|sign)$");
    public static final List<String> WOODS =
            List.of("oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove", "cherry");

    static {
        for (String b : List.of("plains", "sunflower_plains", "meadow", "forest", "flower_forest", "swamp")) {
            register(b, "oak", "plains");
        }
        register("birch_forest", "birch", "plains");
        register("old_growth_birch_forest", "birch", "plains");
        register("dark_forest", "dark_oak", "plains");
        register("cherry_grove", "cherry", "plains");
        for (String b : List.of("jungle", "sparse_jungle", "bamboo_jungle")) {
            register(b, "jungle", "plains");
        }
        for (String b : List.of("savanna", "savanna_plateau", "windswept_savanna")) {
            register(b, "acacia", "savanna");
        }
        register("mangrove_swamp", "mangrove", "plains");
        for (String b : List.of("taiga", "snowy_taiga", "old_growth_pine_taiga", "old_growth_spruce_taiga")) {
            register(b, "spruce", "taiga");
        }
        for (String b : List.of("snowy_plains", "ice_spikes", "grove", "snowy_slopes")) {
            register(b, "spruce", "snowy");
        }
        for (String b : List.of("desert", "badlands", "eroded_badlands", "wooded_badlands")) {
            register(b, null, "desert");
        }
    }

    private static String normalize(String id) {
        return id.indexOf(':') >= 0 ? id : "minecraft:" + id;
    }

    /** Registra/sobrescreve um bioma (vanilla ou de mod). */
    public static void register(String biomeId, String wood, String style) {
        TABLE.put(normalize(biomeId), new Entry(wood, style));
    }

    public static Entry forBiome(String biomeId) {
        if (biomeId == null) {
            return DEFAULT;
        }
        return TABLE.getOrDefault(normalize(biomeId), DEFAULT);
    }

    /**
     * Converte um id de bloco/item de madeira para a madeira alvo, preservando o tipo
     * (planks, log, slab...). Ids que não são de madeira, ou wood == null, passam inalterados.
     */
    public static String migrate(String id, String wood) {
        if (id == null || wood == null) {
            return id;
        }
        Matcher m = WOOD_BLOCK.matcher(id);
        if (!m.matches()) {
            return id;
        }
        String stripped = m.group(1) == null ? "" : m.group(1);
        return "minecraft:" + stripped + wood + "_" + m.group(3);
    }
}
