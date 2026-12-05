package dev.villageexpansion.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.villageexpansion.config.ModConfig;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resource.Resource;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;

/**
 * Templates de vila por estilo. Vanilla: village/&lt;estilo&gt;/houses/&lt;estilo&gt;_&lt;nome&gt;.
 * Os nomes variam entre estilos (butcher_shop/butchers_shop, armorer_1/armorer_house_1...), então a lista
 * abaixo é a união deles: o que não existir num estilo é simplesmente ignorado.
 *
 * <p>Casa de moradia × prédio de profissão não vem do nome: o template é lido e classificado pelo que tem
 * dentro (cama ou estação de trabalho), o que também funciona para templates de mods.
 *
 * <p>Mods podem acrescentar templates via datapack: data/&lt;ns&gt;/villageexpansion/house_templates/*.json
 * com {"style":"desert","templates":["mod:caminho/da/casa"]}.
 */
public final class HouseTemplates {
    private HouseTemplates() {
    }

    private static final Map<String, List<String>> CACHE = new ConcurrentHashMap<>();

    /** Moradias. */
    private static final List<String> HOMES = List.of(
            "small_house_1", "small_house_2", "small_house_3", "small_house_4", "small_house_5",
            "small_house_6", "small_house_7", "small_house_8",
            "medium_house_1", "medium_house_2", "medium_house_3", "big_house_1");

    /** Prédios com estação de trabalho (quintais, currais e fazendas ficam de fora: pedem água e plantio). */
    private static final List<String> JOBS = List.of(
            "butcher_shop_1", "butcher_shop_2", "butchers_shop_1", "butchers_shop_2",
            "armorer_1", "armorer_2", "armorer_house_1", "armorer_house_2",
            "fletcher_house_1", "fisher_cottage_1", "fisher_1", "tannery_1",
            "tool_smith_1", "toolsmith_1", "weaponsmith_1", "weaponsmith_2", "weapon_smith_1", "weapon_smith_2",
            "cartographer_1", "cartographer_house_1", "library_1", "library_2",
            "mason_1", "masons_house_1", "masons_house_2", "shepherd_1", "shepherds_house_1",
            "temple_1", "temple_2", "temple_3", "temple_4", "blacksmith_1");

    public static void clearCache() {
        CACHE.clear();
    }

    public static List<String> forStyle(ServerWorld world, String style) {
        return CACHE.computeIfAbsent(style, s -> discover(world, s));
    }

    private static List<String> discover(ServerWorld world, String style) {
        List<String> out = new ArrayList<>();
        String base = "minecraft:village/" + style + "/houses/" + style + "_";
        for (String name : HOMES) {
            if (exists(world, base + name)) {
                out.add(base + name);
            }
        }
        for (String name : JOBS) {
            if (exists(world, base + name)) {
                out.add(base + name);
            }
        }
        try {
            Map<Identifier, Resource> found = world.getServer().getResourceManager()
                    .findResources("villageexpansion/house_templates", p -> p.getPath().endsWith(".json"));
            for (Resource res : found.values()) {
                try (Reader r = res.getReader()) {
                    JsonObject o = JsonParser.parseReader(r).getAsJsonObject();
                    if (!style.equals(o.get("style").getAsString())) {
                        continue;
                    }
                    JsonArray arr = o.getAsJsonArray("templates");
                    for (JsonElement el : arr) {
                        String id = el.getAsString();
                        if (!out.contains(id) && exists(world, id)) {
                            out.add(id);
                        }
                    }
                } catch (Exception e) {
                    ModConfig.LOG.warn("Lista de templates inválida: {}", e.toString());
                }
            }
        } catch (RuntimeException e) {
            ModConfig.LOG.warn("Falha ao procurar listas de templates: {}", e.toString());
        }
        return out;
    }

    private static boolean exists(ServerWorld world, String id) {
        Identifier i = Identifier.tryParse(id);
        return i != null && world.getStructureTemplateManager().getTemplate(i).isPresent();
    }

    /**
     * Escolhe deterministicamente (por semente) um template válido do estilo.
     *
     * @param job true = prédio de profissão (tem estação de trabalho); false = moradia (tem cama e nenhuma estação)
     */
    public static String pick(ServerWorld world, String style, int rotation, String wood, long seed, boolean job) {
        List<String> list = forStyle(world, style);
        if (list.isEmpty() && !style.equals("plains")) {
            list = forStyle(world, "plains");
        }
        int n = list.size();
        for (int k = 0; k < n; k++) {
            String id = list.get((int) Math.floorMod(seed + k, (long) n));
            Blueprint bp = Blueprint.load(world, id, rotation, wood);
            if (bp == null) {
                continue;
            }
            if (job ? bp.jobSite : (bp.beds > 0 && !bp.jobSite)) {
                return id;
            }
        }
        return null;
    }

    /** Moradia (compatibilidade com a assinatura antiga). */
    public static String pick(ServerWorld world, String style, int rotation, String wood, long seed) {
        return pick(world, style, rotation, wood, seed, false);
    }
}
