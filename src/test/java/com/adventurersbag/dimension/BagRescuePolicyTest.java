package com.adventurersbag.dimension;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BagRescuePolicyTest {
    @Test void onlyRescuesAtTheWorldBottomNotAtBasementHeight() {
        assertFalse(BagRescuePolicy.shouldRescue(45.0, -64));
        assertFalse(BagRescuePolicy.shouldRescue(-62.5, -64));
        assertTrue(BagRescuePolicy.shouldRescue(-63.0, -64));
        assertTrue(BagRescuePolicy.shouldRescue(-64.0, -64));
        assertFalse(BagRescuePolicy.shouldRescue(Double.NaN, -64));
    }

    @Test void prefersRecentGroundOnlyWhenNearTheFall() {
        assertTrue(BagRescuePolicy.nearLastGround(0, 0));
        assertTrue(BagRescuePolicy.nearLastGround(12, 12));
        assertTrue(BagRescuePolicy.nearLastGround(24, 0));
        assertFalse(BagRescuePolicy.nearLastGround(25, 0));
        assertFalse(BagRescuePolicy.nearLastGround(Double.NaN, 0));
    }
}
