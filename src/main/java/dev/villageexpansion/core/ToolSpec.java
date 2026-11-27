package dev.villageexpansion.core;

/** Descrição abstrata de uma ferramenta. level = nível de coleta (não a velocidade). */
public record ToolSpec(String itemId, ToolFamily family, int level, float speed) {
}
