package dev.villageexpansion.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class MiningMathTest {
    @Test
    void ironPickaxeOnStoneMatchesVanilla() {
        // stone hardness 1.5, iron pickaxe speed 6 => 6/1.5/30 = 0.1333/tick => 8 ticks
        assertEquals(8, MiningMath.ticksToBreak(1.5f, 6f, true));
    }

    @Test
    void handsOnLogTakesLongerThanAxe() {
        int hand = MiningMath.ticksToBreak(2.0f, 1f, true);
        int axe = MiningMath.ticksToBreak(2.0f, 2f, true);
        assertEquals(60, hand);
        assertEquals(30, axe);
    }

    @Test
    void notHarvestableIsMuchSlower() {
        assertTrue(MiningMath.ticksToBreak(1.5f, 1f, false) > MiningMath.ticksToBreak(1.5f, 1f, true) * 3);
    }

    @Test
    void unbreakableNeverFinishes() {
        assertEquals(Integer.MAX_VALUE, MiningMath.ticksToBreak(-1f, 8f, true));
        assertEquals(1, MiningMath.ticksToBreak(0f, 1f, true));
    }

    @Test
    void progressIsIndependentOfCallFrequency() {
        float d = MiningMath.breakDeltaPerTick(2.0f, 2f, true);
        float oneBigStep = MiningMath.advance(0f, d, 20);
        float manySmall = 0f;
        for (int i = 0; i < 20; i++) {
            manySmall = MiningMath.advance(manySmall, d, 1);
        }
        assertEquals(oneBigStep, manySmall, 1e-4f);
        assertEquals(0f, MiningMath.advance(0f, d, -5), 0f);
    }
}
