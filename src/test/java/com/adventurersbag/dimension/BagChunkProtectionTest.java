package com.adventurersbag.dimension;

import org.junit.jupiter.api.Test;
import net.minecraft.core.BlockPos;
import static org.junit.jupiter.api.Assertions.*;

class BagChunkProtectionTest {
    @Test void startingChunksAreEditableAcrossEntireHeight() {
        for (int x = 0; x < 32; x++) for (int z = 0; z < 32; z++)
            assertTrue(BagChunkProtection.mayEditAt(x, z), "x="+x+",z="+z);
    }

    @Test void nearbyLockedChunksAreProtected() {
        for (int n = -32; n < 64; n++) {
            assertFalse(BagChunkProtection.mayEditAt(-1, n));
            assertFalse(BagChunkProtection.mayEditAt(32, n));
            assertFalse(BagChunkProtection.mayEditAt(n, -1));
            assertFalse(BagChunkProtection.mayEditAt(n, 32));
        }
    }

    @Test void negativeCoordinatesUseFloorDivision() {
        assertFalse(BagChunkProtection.mayEditAt(-16, 0));
        assertFalse(BagChunkProtection.mayEditAt(-17, 0));
        assertFalse(BagChunkProtection.mayEditAt(0, -16));
        assertTrue(BagChunkProtection.mayEditAt(31, 31));
    }
    @Test void movementWithinStartingChunksIsAllowed() {
        assertTrue(BagChunkProtection.mayMove(new BlockPos(15, 65, 12), new BlockPos(16, 65, 12)));
        assertTrue(BagChunkProtection.mayMove(new BlockPos(20, 65, 20), new BlockPos(20, 66, 20)));
    }

    @Test void movementAcrossEveryOuterBoundaryIsForbidden() {
        assertFalse(BagChunkProtection.mayMove(new BlockPos(31, 65, 10), new BlockPos(32, 65, 10)));
        assertFalse(BagChunkProtection.mayMove(new BlockPos(0, 65, 10), new BlockPos(-1, 65, 10)));
        assertFalse(BagChunkProtection.mayMove(new BlockPos(10, 65, 31), new BlockPos(10, 65, 32)));
        assertFalse(BagChunkProtection.mayMove(new BlockPos(10, 65, 0), new BlockPos(10, 65, -1)));
    }

    @Test void retractionsCannotPullFromLockedChunks() {
        assertFalse(BagChunkProtection.mayMove(new BlockPos(32, 65, 10), new BlockPos(31, 65, 10)));
    }
}
