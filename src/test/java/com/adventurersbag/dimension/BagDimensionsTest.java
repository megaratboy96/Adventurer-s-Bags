package com.adventurersbag.dimension;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class BagDimensionsTest {
    @Test
    void dimensionIdIsStableAndNamespaced() {
        UUID id = UUID.fromString("e2c3bcaa-ae3f-4fd8-8ed0-17e4970b4593");
        assertEquals("adventurersbag:bag_e2c3bcaa_ae3f_4fd8_8ed0_17e4970b4593",
                BagDimensions.idFor(id).toString());
        assertEquals(BagDimensions.idFor(id), BagDimensions.idFor(id));
    }

    @Test
    void twoBagsHaveDifferentDimensionIds() {
        UUID first = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID second = UUID.fromString("00000000-0000-0000-0000-000000000002");
        assertNotEquals(BagDimensions.idFor(first), BagDimensions.idFor(second));
    }
}
