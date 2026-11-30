package com.adventurersbag.menu;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class BagClickAmountsTest {
    @Test void leftClickTakesOneLegalStack() {
        assertEquals(64, BagClickAmounts.withdrawal(64, 64, 0));
        assertEquals(5, BagClickAmounts.withdrawal(5, 64, 0));
        assertEquals(1, BagClickAmounts.withdrawal(1, 1, 0));
    }

    @Test void rightClickTakesHalfRoundedUp() {
        assertEquals(32, BagClickAmounts.withdrawal(64, 64, 1));
        assertEquals(32, BagClickAmounts.withdrawal(63, 64, 1));
        assertEquals(3, BagClickAmounts.withdrawal(5, 64, 1));
        assertEquals(1, BagClickAmounts.withdrawal(1, 1, 1));
    }

    @Test void pickupIsBoundedByVanillaStackLimit() {
        assertEquals(64, BagClickAmounts.withdrawal(1000, 64, 0));
        assertEquals(32, BagClickAmounts.withdrawal(1000, 64, 1));
    }

    @Test void rejectsInvalidInputs() {
        assertThrows(IllegalArgumentException.class, () -> BagClickAmounts.withdrawal(-1, 64, 0));
        assertThrows(IllegalArgumentException.class, () -> BagClickAmounts.withdrawal(5, 64, 2));
        assertThrows(IllegalArgumentException.class, () -> BagClickAmounts.withdrawal(5, 0, 0));
    }
}
