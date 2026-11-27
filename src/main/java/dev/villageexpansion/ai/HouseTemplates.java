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
 * Templates de casa por estilo de vila. Vanilla: village/<estilo>/houses/<estilo>_*_house_N.
 * Mods podem adicionar templates via datapack: data/<ns>/villageexpansion/house_templates/*.json
 * com {"style":"desert","templates":["mod:caminho/da/casa"]}.
 */
public final class HouseTemplates {
    private HouseTemplates() {
    }

    private static final Map<String, List<String>> CACHE = new ConcurrentHashMap<>();

    public static void clearCache() {
        CACHE.clear();
    }

    public static List<String> forStyle(ServerWorld world, String style) {
        return CACHE.computeIfAbsent(style, s -> discover(world, s));
    }

    private static List<String> discover(ServerWorld world, String style) {
        List<String> out = new ArrayList<>();
        String base = "minecraft:village/" + style + "/houses/" + style + "_";
        List<String> vanilla = new ArrayList<>();
        for (int i = 1; i <= 8; i++) {
            vanilla.add(base + "small_house_" + i);
        }
        for (int i = 1; i <= 4; i++) {
            vanilla.add(base + "medium_house_" + i);
        }
        vanilla.add(base + "big_house_1");
        for (String id : vanilla) {
            if (exists(world, id)) {
                out.add(id);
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

    /** Escolhe deterministicamente (por semente) um template válido com ao menos uma cama. */
    public static String pick(ServerWorld world, String style, int rotation, String wood, long seed) {
        List<String> list = forStyle(world, style);
        if (list.isEmpty() && !style.equals("plains")) {
            list = forStyle(world, "plains");
        }
        int n = list.size();
        for (int k = 0; k < n; k++) {
            String id = list.get((int) Math.floorMod(seed + k, (long) n));
            Blueprint bp = Blueprint.load(world, id, rotation, wood);
            if (bp != null && bp.beds > 0) {
                return id;
            }
        }
        return null;
    }
}
