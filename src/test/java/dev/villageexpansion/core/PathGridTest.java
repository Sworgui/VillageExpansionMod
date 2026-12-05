package dev.villageexpansion.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class PathGridTest {
    /** Terreno plano em y=64 com colunas proibidas opcionais. */
    private static PathGrid.Terrain flat(List<int[]> blocked) {
        return (x, z) -> {
            for (int[] b : blocked) {
                if (b[0] == x && b[1] == z) {
                    return Integer.MIN_VALUE;
                }
            }
            return 64;
        };
    }

    @Test
    void straightRouteOnFlatGround() {
        List<int[]> r = PathGrid.route(flat(List.of()), 0, 0, 8, 0, 5000, 1);
        assertFalse(r.isEmpty());
        int[] last = r.get(r.size() - 1);
        assertTrue(Math.abs(last[0] - 8) + Math.abs(last[2] - 0) <= 1, "chega a um passo do destino");
        for (int[] c : r) {
            assertEquals(0, c[2], "sem desvios num terreno plano");
            assertEquals(64, c[1], "y do chão");
        }
        assertEquals(7, r.size(), "não inclui a origem e para ao lado do destino");
    }

    @Test
    void goesAroundBlockedColumns() {
        List<int[]> blocked = new ArrayList<>();
        for (int z = -2; z <= 2; z++) {
            blocked.add(new int[]{4, z});
        }
        List<int[]> r = PathGrid.route(flat(blocked), 0, 0, 9, 0, 20000, 1);
        assertFalse(r.isEmpty(), "existe rota em volta do obstáculo");
        for (int[] c : r) {
            assertFalse(c[0] == 4 && Math.abs(c[2]) <= 2, "nunca passa por dentro do obstáculo");
        }
    }

    @Test
    void refusesWallsTallerThanMaxClimb() {
        PathGrid.Terrain cliff = (x, z) -> x >= 4 ? 70 : 64;
        assertTrue(PathGrid.route(cliff, 0, 0, 8, 0, 5000, 1).isEmpty(), "degrau de 6 blocos não é caminho");
        PathGrid.Terrain ramp = (x, z) -> 64 + Math.max(0, Math.min(6, x));
        assertFalse(PathGrid.route(ramp, 0, 0, 8, 0, 5000, 1).isEmpty(), "ladeira de 1 em 1 é caminho");
    }

    @Test
    void noRouteWhenFullySurrounded() {
        List<int[]> blocked = new ArrayList<>();
        blocked.add(new int[]{1, 0});
        blocked.add(new int[]{-1, 0});
        blocked.add(new int[]{0, 1});
        blocked.add(new int[]{0, -1});
        assertTrue(PathGrid.route(flat(blocked), 0, 0, 9, 0, 5000, 1).isEmpty());
    }

    @Test
    void gapsOnlyOnStraightFlatMiddleCells() {
        List<int[]> r = new ArrayList<>();
        for (int x = 0; x < 30; x++) {
            r.add(new int[]{x, 64, 0});
        }
        assertFalse(PathGrid.gapAt(r, 0, 9), "a ponta nunca é buraco");
        assertFalse(PathGrid.gapAt(r, r.size() - 1, 9), "a outra ponta também não");
        int gaps = 0;
        for (int i = 0; i < r.size(); i++) {
            if (PathGrid.gapAt(r, i, 9)) {
                gaps++;
            }
        }
        assertTrue(gaps > 0 && gaps < r.size() / 3, "alguns buracos de grama, não um caminho esburacado: " + gaps);
        // curva: não deve abrir buraco
        List<int[]> corner = List.of(new int[]{0, 64, 0}, new int[]{1, 64, 0}, new int[]{1, 64, 1});
        assertFalse(PathGrid.gapAt(corner, 1, 1));
        // degrau: não deve abrir buraco
        List<int[]> step = List.of(new int[]{0, 64, 0}, new int[]{1, 65, 0}, new int[]{2, 65, 0});
        assertFalse(PathGrid.gapAt(step, 1, 1));
    }
}
