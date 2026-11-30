package com.adventurersbag.dimension;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BagVoidItemsTest {
    @Test void oneMaterialRepairsQuarterOfMaximumDurability() {
        assertEquals(75, BagVoidItems.repairedDamage(100, 100));
        assertEquals(0, BagVoidItems.repairedDamage(10, 100));
        assertEquals(1, BagVoidItems.repairedDamage(3, 5));
        assertEquals(0, BagVoidItems.repairedDamage(0, 100));
        assertEquals(0, BagVoidItems.repairedDamage(1, 1));
    }

    @Test void largeDurabilityDoesNotOverflow() {
        assertEquals(Integer.MAX_VALUE - 536870912,
                BagVoidItems.repairedDamage(Integer.MAX_VALUE, Integer.MAX_VALUE));
    }
}
