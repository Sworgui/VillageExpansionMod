package dev.villageexpansion.core;

import java.util.List;

/** Receita abstrata, independente do Minecraft. Receitas de fundição incluem o combustível como um {@link Need}. */
public record RecipeDef(String id, String output, int outputCount, List<Need> needs, Station station, boolean vanilla) {
}
