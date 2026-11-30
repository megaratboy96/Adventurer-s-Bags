package com.adventurersbag.dimension;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BagTemporaryBorderTest {
    @Test void onlyEdgesBelongToLockedChunkBoundary() {
        assertTrue(BagTemporaryBorder.isBorderPosition(32, 7, 2, 0));
        assertTrue(BagTemporaryBorder.isBorderPosition(47, 7, 2, 0));
        assertTrue(BagTemporaryBorder.isBorderPosition(40, 0, 2, 0));
        assertTrue(BagTemporaryBorder.isBorderPosition(-1, 7, -1, 0));
        assertFalse(BagTemporaryBorder.isBorderPosition(40, 7, 2, 0));
        assertFalse(BagTemporaryBorder.isBorderPosition(31, 7, 2, 0));
        assertFalse(BagTemporaryBorder.isBorderPosition(32, 7, 3, 0));
    }

    @Test void starterChunksUseOnlyAuthorTemplates() {
        assertEquals("bedroom", BagInterior.starterTemplateName(BagInterior.roomAtChunk(0, 0)));
        assertEquals("workshop", BagInterior.starterTemplateName(BagInterior.roomAtChunk(1, 0)));
        assertEquals("base", BagInterior.starterTemplateName(BagInterior.roomAtChunk(0, 1)));
        assertEquals("treasure", BagInterior.starterTemplateName(BagInterior.roomAtChunk(1, 1)));
    }
}
