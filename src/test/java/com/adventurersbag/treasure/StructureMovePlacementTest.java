package com.adventurersbag.treasure;

import java.util.List;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StructureMovePlacementTest {
    @Test void pileSizesRespectStorageUpgradeAndRoomBounds() {
        for(int size=3;size<=8;size++) {
            assertEquals(size<=5,StructureMovePlacement.allowedSize(size,false));
            assertTrue(StructureMovePlacement.allowedSize(size,true));
            assertTrue(StructureMovePlacement.insideRoom(new BlockPos(16-size,65,16-size),0,0,size,-64,320));
            assertFalse(StructureMovePlacement.insideRoom(new BlockPos(17-size,65,16-size),0,0,size,-64,320));
        }
        assertFalse(StructureMovePlacement.allowedSize(2,true));assertFalse(StructureMovePlacement.allowedSize(9,true));
    }
    @Test void mainFloorIsSuggestedAheadOfAnEmptyBasement() {
        assertEquals(List.of(65, 66, 64, 80, 30, -50),
                StructureMovePlacement.nearestFloors(List.of(-50, 30, 64, 65, 66, 80, 65), 65));
    }

    @Test void highAndDeepCustomFloorsRemainAvailable() {
        assertEquals(List.of(250, -50), StructureMovePlacement.nearestFloors(List.of(-50, 250), 240));
        assertTrue(StructureMovePlacement.insideRoom(new BlockPos(0, -50, 0), 0, 0, 4, -64, 320));
        assertTrue(StructureMovePlacement.insideRoom(new BlockPos(12, 250, 12), 0, 0, 4, -64, 320));
    }

    @Test void exactPickerAnchorCannotCrossIntoAnotherChunk() {
        assertTrue(StructureMovePlacement.insideRoom(new BlockPos(-4, 65, -4), -1, -1, 4, -64, 320));
        assertFalse(StructureMovePlacement.insideRoom(new BlockPos(-3, 65, -4), -1, -1, 4, -64, 320));
        assertFalse(StructureMovePlacement.insideRoom(new BlockPos(-17, 65, -4), -1, -1, 4, -64, 320));
        assertFalse(StructureMovePlacement.insideRoom(new BlockPos(-4, 65, -3), -1, -1, 4, -64, 320));
        assertFalse(StructureMovePlacement.insideRoom(new BlockPos(0, 65, 0), -1, -1, 3, -64, 320));
    }

    @Test void entireCubeMustFitBuildHeightAndAllowedSizes() {
        assertTrue(StructureMovePlacement.insideRoom(new BlockPos(0, 316, 0), 0, 0, 4, -64, 320));
        assertFalse(StructureMovePlacement.insideRoom(new BlockPos(0, 317, 0), 0, 0, 4, -64, 320));
        assertFalse(StructureMovePlacement.insideRoom(new BlockPos(0, -64, 0), 0, 0, 3, -64, 320));
        assertFalse(StructureMovePlacement.insideRoom(new BlockPos(0, 65, 0), 0, 0, 9, -64, 320));
    }

    @Test void clickingClearSpaceCentersTheFootprint() {
        var valid = new java.util.BitSet(256);
        for (int z = 0; z <= 12; z++) for (int x = 0; x <= 12; x++) valid.set(z * 16 + x);
        assertEquals(6 * 16 + 6, StructureMovePlacement.anchorForCell(8 * 16 + 8, 4, valid));
        assertEquals(7 * 16 + 7, StructureMovePlacement.anchorForCell(8 * 16 + 8, 3, valid));
        assertEquals(0, StructureMovePlacement.anchorForCell(0, 4, valid));
        assertEquals(12 * 16 + 12, StructureMovePlacement.anchorForCell(255, 4, valid));
    }

    @Test void constrainedPlacementStillContainsTheClickedTile() {
        var valid = new java.util.BitSet(256);
        valid.set(5 * 16 + 5);
        assertEquals(5 * 16 + 5, StructureMovePlacement.anchorForCell(8 * 16 + 8, 4, valid));
        // Every tile of a tight 4x4 opening selects that same opening.
        for (int z = 5; z < 9; z++) for (int x = 5; x < 9; x++)
            assertEquals(5 * 16 + 5, StructureMovePlacement.anchorForCell(z * 16 + x, 4, valid));
    }

    @Test void blockedHoverNeverJumpsToDistantFreeSpace() {
        var valid = new java.util.BitSet(256);
        valid.set(0);
        int anchor = StructureMovePlacement.anchorForCell(8 * 16 + 8, 4, valid);
        assertEquals(6 * 16 + 6, anchor);
        assertFalse(valid.get(anchor));
        assertEquals(-1, StructureMovePlacement.anchorForCell(-1, 4, valid));
        assertEquals(-1, StructureMovePlacement.anchorForCell(256, 4, valid));
        assertEquals(-1, StructureMovePlacement.anchorForCell(0, 9, valid));
    }

    @Test void singleLayerSearchNeverChangesChosenHeight() {
        var anchor = new BlockPos(4, 100, 7);
        assertEquals(anchor, StructureMoveTransport.findCandidate(0, 0, 3, 99, 103, anchor::equals));
        assertNull(StructureMoveTransport.findCandidate(0, 0, 3, 99, 103, new BlockPos(4, 65, 7)::equals));
    }
}
