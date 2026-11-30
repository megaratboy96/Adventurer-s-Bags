package com.adventurersbag.menu;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BagPlannerButtonIdsTest {
    @Test void buildActionsDoNotCollideWithChunkOrCatalogButtons() {
        assertTrue(BagExpansionPlannerMenu.STYLE_BASE > BagExpansionPlannerMenu.CELLS);
        assertTrue(BagExpansionPlannerMenu.STYLE_BASE > BagExpansionPlannerMenu.ROOM_ICON_BASE + BagExpansionPlannerMenu.CELLS);
        assertTrue(BagExpansionPlannerMenu.BUILD_ROOM > BagExpansionPlannerMenu.PAN_SOUTH);
        assertNotEquals(BagExpansionPlannerMenu.BUILD_ROOM, BagExpansionPlannerMenu.BUILD_CUSTOM);
        assertTrue(BagExpansionPlannerMenu.BUILD_CUSTOM > BagExpansionPlannerMenu.PAN_SOUTH);
        assertNotEquals(BagExpansionPlannerMenu.CYCLE_CLIMATE, BagExpansionPlannerMenu.BUILD_CUSTOM);
        assertNotEquals(BagExpansionPlannerMenu.APPLY_CLIMATE, BagExpansionPlannerMenu.CYCLE_CLIMATE);
        assertTrue(BagExpansionPlannerMenu.CYCLE_CLIMATE > BagExpansionPlannerMenu.BUILD_CUSTOM);
        assertTrue(BagExpansionPlannerMenu.APPLY_CLIMATE > BagExpansionPlannerMenu.CYCLE_CLIMATE);
        assertTrue(BagExpansionPlannerMenu.STYLE_BASE > BagExpansionPlannerMenu.CELLS);
        for (int i = 0; i < BagRoomCatalog.MAX_ENTRIES; i++) {
            int catalogId = BagExpansionPlannerMenu.STYLE_BASE + i;
            assertTrue(catalogId > BagExpansionPlannerMenu.PAN_WEST,
                    "Catalog button " + i + " overlaps navigation");
            assertNotEquals(catalogId, BagExpansionPlannerMenu.BUILD_ROOM);
            assertNotEquals(catalogId, BagExpansionPlannerMenu.BUILD_CUSTOM);
        }
    }
}
