package dev.villageexpansion.core;

/** Fórmula de quebra de blocos do Minecraft, independente do intervalo de atualização das tarefas. */
public final class MiningMath {
    private MiningMath() {
    }

    /** Progresso por tick (1.0 = bloco quebrado). */
    public static float breakDeltaPerTick(float hardness, float toolSpeed, boolean canHarvest) {
        if (hardness < 0f) {
            return 0f;
        }
        if (hardness == 0f) {
            return 1f;
        }
        return toolSpeed / hardness / (canHarvest ? 30f : 100f);
    }

    public static int ticksToBreak(float hardness, float toolSpeed, boolean canHarvest) {
        float d = breakDeltaPerTick(hardness, toolSpeed, canHarvest);
        if (d <= 0f) {
            return Integer.MAX_VALUE;
        }
        return (int) Math.ceil(1f / d);
    }

    /** Progresso acumulado considerando quantos ticks se passaram (independente da frequência do chamador). */
    public static float advance(float progress, float deltaPerTick, long elapsedTicks) {
        return progress + deltaPerTick * Math.max(0L, elapsedTicks);
    }
}
