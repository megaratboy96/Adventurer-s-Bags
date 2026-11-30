package com.adventurersbag.equipment;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BagSelectionTest {
    @Test void wornBagsBeatArmorOffhandAndInventoryRegardlessOfSlotNumber() {
        assertTrue(BagSelection.priority("curios", 9).compareTo(BagSelection.priority("armor", 0)) < 0);
        assertTrue(BagSelection.priority("shoulder", 0).compareTo(BagSelection.priority("main", 0)) < 0);
        assertTrue(BagSelection.priority("armor", 0).compareTo(BagSelection.priority("offhand", 0)) < 0);
        assertTrue(BagSelection.priority("offhand", 0).compareTo(BagSelection.priority("main", 0)) < 0);
    }

    @Test void inventoryUsesSlotOrderSoHotbarPrecedesTheMainRows() {
        assertTrue(BagSelection.priority("main", 0).compareTo(BagSelection.priority("main", 3)) < 0);
        assertTrue(BagSelection.priority("main", 8).compareTo(BagSelection.priority("main", 9)) < 0);
        assertEquals(0, BagSelection.priority("main", 4).compareTo(BagSelection.priority("main", 4)));
    }
}
