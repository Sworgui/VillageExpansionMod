package dev.villageexpansion.core;

import java.util.List;

/** Um ingrediente: qualquer um dos itens alternativos serve, na quantidade indicada (por execução). */
public record Need(List<String> alternatives, int count) {
}
