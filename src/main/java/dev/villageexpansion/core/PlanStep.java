package dev.villageexpansion.core;

import java.util.Map;

/**
 * Um passo executável do plano. GATHER/FETCH: obter {@code count} de {@code item}.
 * CRAFT/SMELT: executar {@code crafts} vezes a receita, consumindo {@code inputs} (total).
 */
public record PlanStep(Kind kind, String item, int count, RecipeDef recipe, int crafts, Map<String, Integer> inputs) {
    public enum Kind { GATHER, FETCH, CRAFT, SMELT }

    public static PlanStep gather(String item, int count) {
        return new PlanStep(Kind.GATHER, item, count, null, 0, Map.of());
    }

    public static PlanStep fetch(String item, int count) {
        return new PlanStep(Kind.FETCH, item, count, null, 0, Map.of());
    }

    @Override
    public String toString() {
        return kind + " " + item + " x" + count;
    }
}
