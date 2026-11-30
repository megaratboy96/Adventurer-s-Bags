package com.adventurersbag.menu;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BagExpansionPlannerLayoutTest {
    @Test void centerCellMapsToCenterChunk() {
        assertEquals(0, BagExpansionPlannerLayout.chunkX(60, 0));
        assertEquals(0, BagExpansionPlannerLayout.chunkZ(60, 0));
        assertEquals(12, BagExpansionPlannerLayout.chunkX(60, 12));
        assertEquals(-4, BagExpansionPlannerLayout.chunkZ(60, -4));
    }

    @Test void edgesMapCorrectlyIncludingNegativeCoordinates() {
        assertEquals(-5, BagExpansionPlannerLayout.chunkX(0, 0));
        assertEquals(-5, BagExpansionPlannerLayout.chunkZ(0, 0));
        assertEquals(5, BagExpansionPlannerLayout.chunkX(120, 0));
        assertEquals(5, BagExpansionPlannerLayout.chunkZ(120, 0));
    }

    @Test void panningIsClamped() {
        assertEquals(4, BagExpansionPlannerLayout.pan(0, 4));
        assertEquals(64, BagExpansionPlannerLayout.pan(64, 4));
        assertEquals(-64, BagExpansionPlannerLayout.pan(-64, -4));
    }

    @Test void invalidCellsRejected() {
        assertThrows(IndexOutOfBoundsException.class, () -> BagExpansionPlannerLayout.chunkX(-1, 0));
        assertThrows(IndexOutOfBoundsException.class, () -> BagExpansionPlannerLayout.chunkZ(121, 0));
    }
}
