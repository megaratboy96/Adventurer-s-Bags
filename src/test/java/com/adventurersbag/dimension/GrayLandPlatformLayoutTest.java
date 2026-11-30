package com.adventurersbag.dimension;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GrayLandPlatformLayoutTest {
    @Test void hasNineFloorBlocksAndFifteenWallBlocks() {
        int floors = 0, walls = 0;
        for (int x=-2; x<=2; x++) for (int z=-2; z<=2; z++) {
            boolean floor = GrayLandPlatformLayout.floor(x,z);
            boolean wall = GrayLandPlatformLayout.wall(x,z);
            assertFalse(floor && wall);
            if(floor) floors++;
            if(wall) walls++;
        }
        assertEquals(9, floors);
        assertEquals(15, walls);
        assertFalse(GrayLandPlatformLayout.wall(0,2));
        assertTrue(GrayLandPlatformLayout.floor(0,0));
    }
}
