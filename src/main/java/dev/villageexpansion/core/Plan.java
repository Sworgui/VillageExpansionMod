package dev.villageexpansion.core;

import java.util.List;

public record Plan(boolean ok, List<PlanStep> steps, String reason, int nodes) {
    public static Plan failed(String reason, int nodes) {
        return new Plan(false, List.of(), reason, nodes);
    }
}
