package dev.villageexpansion.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class SearchHopsTest {
    @Test
    void zoneAndFullyInside() {
        assertTrue(SearchHops.inZone(0, 0, 30, 30, 48));
        assertFalse(SearchHops.inZone(0, 0, 40, 40, 48));
        assertTrue(SearchHops.fullyInside(0, 0, 5, 5, 30, 48));
        assertFalse(SearchHops.fullyInside(0, 0, 30, 0, 30, 48));
    }

    @Test
    void hopIsADiameterInStraightLineAwayFromVillage() {
        List<int[]> searched = new ArrayList<>();
        searched.add(new int[]{100, 0});
        int[] n = SearchHops.next(0, 0, 100, 0, searched, 60, 30, 48, 300);
        assertNotNull(n);
        assertEquals(60.0, Math.hypot(n[0] - 100, n[1] - 0), 1.0, "salta um diâmetro (60) em linha reta");
        assertEquals(160, n[0], "prefere se afastar da vila (para o leste)");
        assertEquals(0, n[1]);
    }

    @Test
    void neverHopsInsideTheVillageZone() {
        List<int[]> searched = new ArrayList<>();
        searched.add(new int[]{60, 0});
        for (int a = 0; a < 40; a++) {
            int[] n = SearchHops.next(0, 0, 60, 0, searched, 60, 30, 48, 300);
            if (n != null) {
                assertTrue(Math.hypot(n[0], n[1]) >= 48);
            }
        }
    }

    @Test
    void skipsDirectionsAlreadySearched() {
        List<int[]> searched = new ArrayList<>();
        searched.add(new int[]{100, 0});
        searched.add(new int[]{160, 0}); // o destino preferido já foi buscado
        int[] n = SearchHops.next(0, 0, 100, 0, searched, 60, 30, 48, 300);
        assertNotNull(n);
        assertTrue(Math.hypot(n[0] - 160, n[1]) >= 45, "não repete uma busca vizinha");
    }

    @Test
    void returnsNullWhenEverythingIsBlockedOrTooFar() {
        List<int[]> searched = new ArrayList<>();
        searched.add(new int[]{100, 0});
        assertNull(SearchHops.next(0, 0, 100, 0, searched, 60, 30, 48, 60), "longe demais da vila em todas as direções");
    }

    @Test
    void startingAtTheVillageCenterStillProducesAValidHop() {
        List<int[]> searched = new ArrayList<>();
        searched.add(new int[]{0, 0});
        int[] n = SearchHops.next(0, 0, 0, 0, searched, 60, 30, 48, 300);
        assertNotNull(n);
        assertEquals(60.0, Math.hypot(n[0], n[1]), 1.0);
    }

    @Test
    void repeatedHopsWalkOutwardAndNeverRevisit() {
        List<int[]> searched = new ArrayList<>();
        int cx = 0;
        int cz = 0;
        searched.add(new int[]{cx, cz});
        for (int i = 0; i < 8; i++) {
            int[] n = SearchHops.next(0, 0, cx, cz, searched, 60, 30, 48, 400);
            assertNotNull(n, "salto " + i);
            for (int[] s : searched) {
                assertTrue(Math.hypot(n[0] - s[0], n[1] - s[1]) >= 45);
            }
            searched.add(n);
            cx = n[0];
            cz = n[1];
        }
    }
}
