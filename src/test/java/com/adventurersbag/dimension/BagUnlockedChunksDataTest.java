package com.adventurersbag.dimension;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BagUnlockedChunksDataTest {
    @Test void fourStarterChunksAlwaysBeginUnlocked() {
        BagUnlockedChunksData data = new BagUnlockedChunksData();
        assertEquals(4, data.count());
        assertTrue(data.isUnlocked(0, 0));
        assertTrue(data.isUnlocked(1, 0));
        assertTrue(data.isUnlocked(0, 1));
        assertTrue(data.isUnlocked(1, 1));
        assertFalse(data.isUnlocked(-1, 0));
    }

    @Test void acceptsOnlyEdgeAdjacentUnlocks() {
        BagUnlockedChunksData data = new BagUnlockedChunksData();
        assertFalse(data.unlockAdjacent(3, 3));
        assertFalse(data.unlockAdjacent(2, 2)); // diagonal does not count
        assertTrue(data.unlockAdjacent(2, 1));
        assertTrue(data.unlockAdjacent(3, 1));
        assertFalse(data.unlockAdjacent(3, 1));
        assertEquals(6, data.count());
    }

    @Test void permitsNegativeCoordinatesAndProtectsCopies() {
        BagUnlockedChunksData data = new BagUnlockedChunksData();
        assertTrue(data.unlockAdjacent(-1, 0));
        assertTrue(data.isUnlocked(-1, 0));
        assertThrows(UnsupportedOperationException.class, () -> data.snapshot().clear());
    }
    @Test void distantChunksAreStillLockedForBuilding() {
        BagUnlockedChunksData data = new BagUnlockedChunksData();
        assertFalse(data.isUnlocked(3, 0));
        assertTrue(data.unlockAdjacent(2, 0));
        assertTrue(data.isUnlocked(2, 0));
        assertFalse(data.isUnlocked(3, 0));
    }
}
