package com.adventurersbag.menu;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BagTransferLayoutTest {
    @Test void bulkTransfersExcludeTheHotbar() {
        assertEquals(54, BagTransferLayout.PLAYER_MAIN_START);
        assertEquals(81, BagTransferLayout.PLAYER_MAIN_END_EXCLUSIVE);
        assertFalse(BagTransferLayout.inPlayerMainInventory(53));
        assertTrue(BagTransferLayout.inPlayerMainInventory(54));
        assertTrue(BagTransferLayout.inPlayerMainInventory(80));
        assertFalse(BagTransferLayout.inPlayerMainInventory(81));
        assertFalse(BagTransferLayout.inPlayerMainInventory(89));
    }
    @org.junit.jupiter.api.Test void manualShiftClickIncludesHotbarWhileBulkButtonsStillExcludeIt() {
        for (int slot = 81; slot < 90; slot++) {
            org.junit.jupiter.api.Assertions.assertTrue(BagTransferLayout.inPlayerInventory(slot));
            org.junit.jupiter.api.Assertions.assertFalse(BagTransferLayout.inPlayerMainInventory(slot));
        }
        org.junit.jupiter.api.Assertions.assertFalse(BagTransferLayout.inPlayerInventory(90));
        org.junit.jupiter.api.Assertions.assertFalse(BagTransferLayout.inPlayerInventory(53));
    }

}
