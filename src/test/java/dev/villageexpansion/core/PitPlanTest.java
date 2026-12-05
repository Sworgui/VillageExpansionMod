package dev.villageexpansion.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PitPlanTest {
    @Test
    void coversEveryCellOnceAndOnlyTwoLayersDeep() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < PitPlan.size(); i++) {
            int[] c = PitPlan.cell(i);
            assertTrue(c[0] >= 0 && c[0] < PitPlan.WIDTH, "dx dentro do poço");
            assertTrue(c[2] >= 0 && c[2] < PitPlan.WIDTH, "dz dentro do poço");
            assertTrue(c[1] <= 0 && c[1] > -PitPlan.LAYERS, "só " + PitPlan.LAYERS + " camadas");
            assertTrue(seen.add(c[0] + "/" + c[1] + "/" + c[2]), "célula repetida em " + i);
        }
        assertEquals(PitPlan.WIDTH * PitPlan.WIDTH * PitPlan.LAYERS, seen.size());
    }

    @Test
    void consecutiveCellsAreNeighbours() {
        for (int i = 1; i < PitPlan.size(); i++) {
            int[] a = PitPlan.cell(i - 1);
            int[] b = PitPlan.cell(i);
            if (a[1] != b[1]) {
                continue; // troca de camada: volta ao começo da camada seguinte
            }
            int d = Math.abs(a[0] - b[0]) + Math.abs(a[2] - b[2]);
            assertEquals(1, d, "a célula " + i + " deve ser vizinha da anterior (poço sem ilhas)");
        }
    }

    @Test
    void firstLayerIsFullyDugBeforeTheSecond() {
        for (int i = 0; i < PitPlan.PER_LAYER; i++) {
            assertEquals(0, PitPlan.cell(i)[1], "primeira camada vem antes");
        }
        for (int i = PitPlan.PER_LAYER; i < PitPlan.size(); i++) {
            assertEquals(-1, PitPlan.cell(i)[1], "depois a segunda");
        }
    }

    @Test
    void indexIsClamped() {
        assertArrayEquals(PitPlan.cell(0), PitPlan.cell(-5));
        assertArrayEquals(PitPlan.cell(PitPlan.size() - 1), PitPlan.cell(PitPlan.size() + 10));
    }
}
