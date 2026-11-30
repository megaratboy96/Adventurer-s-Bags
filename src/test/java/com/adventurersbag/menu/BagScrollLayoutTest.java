package com.adventurersbag.menu;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BagScrollLayoutTest {
    @Test void regularBagScrollsElevenOffsets() {
        assertEquals(10, BagScrollLayout.maxFirstRow(144));
        assertEquals(0, BagScrollLayout.persistentIndex(0, 0, 144));
        assertEquals(53, BagScrollLayout.persistentIndex(0, 53, 144));
        assertEquals(90, BagScrollLayout.persistentIndex(10, 0, 144));
        assertEquals(143, BagScrollLayout.persistentIndex(10, 53, 144));
    }

    @Test void expandedBagSupportsAllThreeHundredSixtySlots() {
        assertEquals(34, BagScrollLayout.maxFirstRow(360));
        assertEquals(306, BagScrollLayout.persistentIndex(34, 0, 360));
        assertEquals(359, BagScrollLayout.persistentIndex(34, 53, 360));
    }

    @Test void clampsAndRejectsInvalidSlots() {
        assertEquals(0, BagScrollLayout.clampFirstRow(-99, 144));
        assertEquals(10, BagScrollLayout.clampFirstRow(99, 144));
        assertEquals(-1, BagScrollLayout.persistentIndex(3, -1, 144));
        assertEquals(-1, BagScrollLayout.persistentIndex(11, 0, 144));
        assertEquals(-1, BagScrollLayout.persistentIndex(0, 54, 144));
        assertThrows(IllegalArgumentException.class, () -> BagScrollLayout.maxFirstRow(0));
    }
}
