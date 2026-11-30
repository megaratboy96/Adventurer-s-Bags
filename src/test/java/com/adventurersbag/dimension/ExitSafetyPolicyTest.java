package com.adventurersbag.dimension;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExitSafetyPolicyTest {
    @Test void clampsAboveOverworldCeiling() {
        assertEquals(317, ExitSafetyPolicy.platformFloorY(-64, 320, 600));
    }
    @Test void clampsAboveEndCeiling() {
        assertEquals(253, ExitSafetyPolicy.platformFloorY(0, 256, 500));
    }
    @Test void preservesOrdinaryEntryHeight() {
        assertEquals(89, ExitSafetyPolicy.platformFloorY(-64, 320, 90));
    }
    @Test void clampsBelowWorldFloor() {
        assertEquals(-62, ExitSafetyPolicy.platformFloorY(-64, 320, -90));
    }
    @Test void voidRescueOnlyNearPlatformAndWorldBottom() {
        assertTrue(ExitSafetyPolicy.shouldRescueFromVoid(10, 0, 4, 6));
        assertFalse(ExitSafetyPolicy.shouldRescueFromVoid(200, 0, 4, 6));
        assertFalse(ExitSafetyPolicy.shouldRescueFromVoid(-30, 0, 60, 1));
    }
    @Test void protectsAgainstVoidBeforeDamageButAllowsRealTerrainDescent() {
        assertTrue(ExitSafetyPolicy.mustRescueOverEmptyVoid(240, 0, 253, 0));
        assertTrue(ExitSafetyPolicy.mustRescueOverEmptyVoid(47, 0, 253, 0));
        assertFalse(ExitSafetyPolicy.mustRescueOverEmptyVoid(250, 0, 253, 0));
        assertFalse(ExitSafetyPolicy.mustRescueOverEmptyVoid(40, 0, 253, 65));
    }
    @Test void safetyEndsAfterSixtyConsecutiveTicks() {
        int ticks=0;
        for(int i=0;i<59;i++) ticks=ExitSafetyPolicy.nextGroundTicks(ticks,true);
        assertEquals(59,ticks);
        assertEquals(0,ExitSafetyPolicy.nextGroundTicks(ticks,false));
        for(int i=0;i<70;i++) ticks=ExitSafetyPolicy.nextGroundTicks(ticks,true);
        assertEquals(60,ticks);
    }
}
