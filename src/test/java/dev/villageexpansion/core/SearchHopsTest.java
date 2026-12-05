package dev.villageexpansion.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class SearchHopsTest {
    @Test
    void blocksInsideTheVillageZoneAreOffLimits() {
        assertTrue(SearchHops.inZone(0, 0, 30, 30, 48), "dentro do raio da vila");
        assertFalse(SearchHops.inZone(0, 0, 40, 40, 48), "fora do raio da vila");
        assertTrue(SearchHops.inZone(0, 0, 48, 0, 48), "a borda conta como dentro");
        assertFalse(SearchHops.inZone(0, 0, 49, 0, 48));
    }

    @Test
    void zoneZeroProtectsNothing() {
        // vila recém-fundada: o construtor pode usar as árvores do lugar onde vai construir
        assertFalse(SearchHops.inZone(0, 0, 1, 0, 0));
        assertTrue(SearchHops.inZone(0, 0, 0, 0, 0), "o próprio centro ainda conta");
    }

    @Test
    void worksAroundAnyVillageCentre() {
        assertTrue(SearchHops.inZone(-1000, 2000, -1010, 2010, 48));
        assertFalse(SearchHops.inZone(-1000, 2000, -1100, 2000, 48));
    }
}
