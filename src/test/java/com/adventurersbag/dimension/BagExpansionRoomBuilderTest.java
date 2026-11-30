package com.adventurersbag.dimension;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BagExpansionRoomBuilderTest {
    @Test void generationReceiptsAreIdempotentAndHandleNegativeCoordinates() {
        BagExpansionRoomsData receipts = new BagExpansionRoomsData();
        assertTrue(receipts.markGenerated(-1, 0));
        assertFalse(receipts.markGenerated(-1, 0));
        assertTrue(receipts.isGenerated(-1, 0));
        assertFalse(receipts.isGenerated(0, -1));
    }

    @Test void failedAdjacencyCheckDoesNotMutateUnlocks() {
        BagUnlockedChunksData data = new BagUnlockedChunksData();
        assertFalse(data.canUnlockAdjacent(4, 4));
        assertEquals(4, data.count());
        assertTrue(data.canUnlockAdjacent(2, 0));
        assertEquals(4, data.count());
    }
}
