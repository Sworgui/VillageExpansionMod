package dev.villageexpansion.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Regras puras de ferramentas: hierarquia, nível de coleta e escolha da melhor ferramenta.
 * Ouro tem velocidade alta mas nível de coleta de madeira.
 */
public final class ToolRules {
    private ToolRules() {
    }

    private static final String[] LADDER = {"wooden", "stone", "iron", "diamond"};
    private static final Map<String, Integer> LEVEL =
            Map.of("wooden", 0, "golden", 0, "stone", 1, "iron", 2, "diamond", 3, "netherite", 3);
    private static final Map<String, Float> SPEED =
            Map.of("wooden", 2f, "golden", 12f, "stone", 4f, "iron", 6f, "diamond", 8f, "netherite", 9f);
    private static final Pattern PATTERN = Pattern.compile(
            "^[a-z0-9_.-]+:(wooden|golden|stone|iron|diamond|netherite)_(pickaxe|axe|shovel|hoe|sword)$");
    private static final Map<String, ToolSpec> EXTRA = new ConcurrentHashMap<>();

    /** Permite que outros mods registrem ferramentas com nomes fora do padrão. */
    public static void registerTool(ToolSpec spec) {
        EXTRA.put(spec.itemId(), spec);
    }

    public static Optional<ToolSpec> parse(String itemId) {
        ToolSpec extra = EXTRA.get(itemId);
        if (extra != null) {
            return Optional.of(extra);
        }
        Matcher m = PATTERN.matcher(itemId);
        if (!m.matches()) {
            return Optional.empty();
        }
        String tier = m.group(1);
        ToolFamily family = ToolFamily.valueOf(m.group(2).toUpperCase(Locale.ROOT));
        return Optional.of(new ToolSpec(itemId, family, LEVEL.get(tier), SPEED.get(tier)));
    }

    public static boolean satisfies(ToolSpec tool, ToolFamily family, int requiredLevel) {
        return tool.family() == family && tool.level() >= requiredLevel;
    }

    /** Melhor ferramenta (maior velocidade) entre as que satisfazem o requisito. */
    public static Optional<ToolSpec> best(Collection<ToolSpec> tools, ToolFamily family, int requiredLevel) {
        return tools.stream()
                .filter(t -> satisfies(t, family, requiredLevel))
                .max(Comparator.comparingDouble(ToolSpec::speed));
    }

    /** Degraus a fabricar, do mais barato ao mais caro, que satisfazem o nível exigido. */
    public static List<String> ladder(ToolFamily family, int requiredLevel) {
        List<String> out = new ArrayList<>();
        for (String tier : LADDER) {
            if (LEVEL.get(tier) >= requiredLevel) {
                out.add("minecraft:" + tier + "_" + family.suffix());
            }
        }
        return out;
    }
}
