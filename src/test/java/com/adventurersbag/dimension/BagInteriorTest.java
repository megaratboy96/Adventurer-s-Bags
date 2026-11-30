package com.adventurersbag.dimension;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BagInteriorTest {
    @Test void fourStartingChunksOnly() {
        for (int x = 0; x <= 1; x++) for (int z = 0; z <= 1; z++)
            assertTrue(BagInterior.isStartingChunk(x,z));
        assertFalse(BagInterior.isStartingChunk(-1,0));
        assertFalse(BagInterior.isStartingChunk(2,1));
        assertFalse(BagInterior.isStartingChunk(0,2));
    }

    @Test void roomInteriorsRemainInsideTheirChunks() {
        assertTrue(BagInterior.isRoomInterior(3,3));
        assertTrue(BagInterior.isRoomInterior(12,12));
        assertTrue(BagInterior.isRoomInterior(19,19));
        assertTrue(BagInterior.isRoomInterior(28,28));
        assertFalse(BagInterior.isRoomInterior(2,3));
        assertFalse(BagInterior.isRoomInterior(13,3));
        assertFalse(BagInterior.isRoomInterior(14,14));
        assertFalse(BagInterior.isRoomInterior(32,8));
    }

    @Test void starterRoomsHaveDistinctPurposes() {
        assertEquals(BagInterior.StarterRoom.BEDROOM, BagInterior.roomAtChunk(0, 0));
        assertEquals(BagInterior.StarterRoom.WORKSHOP, BagInterior.roomAtChunk(1, 0));
        assertEquals(BagInterior.StarterRoom.STORAGE, BagInterior.roomAtChunk(0, 1));
        assertEquals(BagInterior.StarterRoom.TREASURE, BagInterior.roomAtChunk(1, 1));
        assertThrows(IllegalArgumentException.class, () -> BagInterior.roomAtChunk(2, 0));
    }

    @Test void initializedMarkerSurvivesRoundTrip() {
        var data = new BagInteriorData();
        assertFalse(data.isInitialized());
        data.markInitialized();
        var saved = data.save(new CompoundTag(), null);
        var restored = BagInteriorData.load(saved, null);
        assertTrue(restored.isInitialized());
    }

    @Test void purchasedStarterChoicesAndPlacementSurviveReload() {
        var data = new BagInteriorData();
        data.beginSetup();
        var bedroom = new BagInteriorData.Choice("bedroom",
                net.minecraft.resources.ResourceLocation.parse("adventurersbag:rooms/full/bedroom"), 64, 1, 1, 3);
        data.choose(bedroom);
        data.roomPlaced();

        var restored = BagInteriorData.load(data.save(new CompoundTag(), null), null);
        assertTrue(restored.setupPending());
        assertEquals(java.util.List.of(bedroom), restored.choices());
        assertEquals(1, restored.placed());
        assertEquals(bedroom, restored.choiceAt(1, 1));
        assertNull(restored.choiceAt(0, 0));
        restored.undoChoice();
        assertEquals(java.util.List.of(bedroom), restored.choices());

        restored.markInitialized();
        var finished = BagInteriorData.load(restored.save(new CompoundTag(), null), null);
        assertTrue(finished.isInitialized());
        assertTrue(finished.purchasedBag());
        assertFalse(finished.setupPending());
    }

    @Test void invalidMarkerFailsClosed() {
        assertThrows(IllegalStateException.class,
                () -> BagInteriorData.load(new CompoundTag(), null));
    }
}
