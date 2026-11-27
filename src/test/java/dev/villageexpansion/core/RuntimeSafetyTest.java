package dev.villageexpansion.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RuntimeSafetyTest {
    @Test
    void leaseBlocksOthersUntilExpiry() {
        LeaseManager<String> l = new LeaseManager<>();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        assertTrue(l.tryAcquire("furnace", a, 0, 100));
        assertFalse(l.tryAcquire("furnace", b, 50, 100), "estação ocupada por outro construtor");
        assertTrue(l.tryAcquire("furnace", a, 50, 100), "o dono pode renovar");
        assertTrue(l.tryAcquire("furnace", b, 151, 100), "lease expirado é recuperado");
    }

    @Test
    void releaseAndPurgeRecoverAbandonedLeases() {
        LeaseManager<Long> l = new LeaseManager<>();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        l.tryAcquire(1L, a, 0, 10);
        l.tryAcquire(2L, a, 0, 1000);
        l.release(1L, b); // outro dono não consegue soltar
        assertTrue(l.isHeldByOther(1L, b, 5));
        assertEquals(1, l.purge(500));
        l.releaseAll(a);
        assertEquals(0, l.size());
        assertTrue(l.holder(2L, 0).isEmpty());
    }

    @Test
    void renewFailsForNonOwnerOrExpired() {
        LeaseManager<String> l = new LeaseManager<>();
        UUID a = UUID.randomUUID();
        l.tryAcquire("x", a, 0, 10);
        assertFalse(l.renew("x", UUID.randomUUID(), 1, 10));
        assertFalse(l.renew("x", a, 20, 10));
        assertTrue(l.renew("x", a, 5, 10));
    }

    @Test
    void stuckDetectorDetectsNoMovementAndNoProgress() {
        StuckDetector d = new StuckDetector();
        d.observe(0, 0, 64, 0, 1);
        d.observe(100, 0.01, 64, 0.01, 1);
        assertFalse(d.isStuck(100, 200));
        d.observe(250, 0.01, 64, 0.01, 1);
        assertTrue(d.isStuck(250, 200));
    }

    @Test
    void movementOrProgressResetsStuckTimer() {
        StuckDetector d = new StuckDetector();
        d.observe(0, 0, 64, 0, 1);
        d.observe(150, 5, 64, 0, 1);
        assertFalse(d.isStuck(300, 200));
        d.observe(310, 5, 64, 0, 2);
        assertEquals(0, d.stalledFor(310));
    }

    @Test
    void repeatTrackerCountsConsecutiveSameKey() {
        RepeatTracker r = new RepeatTracker();
        assertEquals(1, r.hit("craft:stick"));
        assertEquals(2, r.hit("craft:stick"));
        assertEquals(1, r.hit("gather:log"));
        r.reset();
        assertEquals(1, r.hit("gather:log"));
    }

    @Test
    void ringScanCoversEveryColumnExactlyOnce() {
        Set<String> seen = new HashSet<>();
        for (int r = 0; r <= 6; r++) {
            for (int k = 0; k < Ring.columns(r); k++) {
                int[] c = Ring.coord(r, k);
                assertEquals(r, Math.max(Math.abs(c[0]), Math.abs(c[1])), "coluna fora do anel " + r);
                assertTrue(seen.add(c[0] + "," + c[1]), "coluna repetida: " + c[0] + "," + c[1]);
            }
        }
        assertEquals(13 * 13, seen.size());
    }

    @Test
    void everyStateHasABoundedTimeout() {
        for (BuilderState s : BuilderState.values()) {
            assertTrue(s.timeout() >= 0 && s.timeout() <= 6000, s.name());
        }
    }
}
