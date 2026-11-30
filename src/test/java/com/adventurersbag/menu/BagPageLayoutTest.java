package com.adventurersbag.menu;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class BagPageLayoutTest {
    @Test void regularInventoryUsesThreePages() {
        assertEquals(3, BagPageLayout.pageCount(144));
        assertEquals(0, BagPageLayout.slotIndex(0, 0, 144));
        assertEquals(53, BagPageLayout.slotIndex(0, 53, 144));
        assertEquals(54, BagPageLayout.slotIndex(1, 0, 144));
        assertEquals(143, BagPageLayout.slotIndex(2, 35, 144));
        assertEquals(-1, BagPageLayout.slotIndex(2, 36, 144));
    }

    @Test void expandedInventoryUsesSevenPages() {
        assertEquals(7, BagPageLayout.pageCount(360));
        assertEquals(359, BagPageLayout.slotIndex(6, 35, 360));
        assertEquals(-1, BagPageLayout.slotIndex(6, 36, 360));
    }

    @Test void pageCyclingWraps() {
        assertEquals(1, BagPageLayout.nextPage(0, 144));
        assertEquals(0, BagPageLayout.nextPage(2, 144));
        assertEquals(0, BagPageLayout.nextPage(6, 360));
    }

    @Test void invalidIndicesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> BagPageLayout.pageCount(0));
        assertThrows(IndexOutOfBoundsException.class, () -> BagPageLayout.slotIndex(-1, 0, 144));
        assertThrows(IndexOutOfBoundsException.class, () -> BagPageLayout.slotIndex(3, 0, 144));
        assertThrows(IndexOutOfBoundsException.class, () -> BagPageLayout.slotIndex(0, 54, 144));
    }
}
