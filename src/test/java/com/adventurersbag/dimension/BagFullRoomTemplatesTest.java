package com.adventurersbag.dimension;

import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BagFullRoomTemplatesTest {
    @Test
    void baseRoomChoosesOneOfFifteenPackagedColors() {
        RandomSource random = RandomSource.create(12345L);
        for (int i = 0; i < 100; i++) {
            var selection = BagFullRoomTemplates.choose("base", random);
            assertNotNull(selection);
            assertEquals(64, selection.bottomY());
            assertEquals("adventurersbag", selection.structure().getNamespace());
            String color = selection.structure().getPath().substring("rooms/full/base/".length());
            assertTrue(BagFullRoomTemplates.BASE_COLORS.contains(color));
        }
        assertEquals(15, BagFullRoomTemplates.BASE_COLORS.size());
    }

    @Test
    void updatedIceRoomIsFixed() {
        var selection = BagFullRoomTemplates.choose("ICE", RandomSource.create(1L));
        assertNotNull(selection);
        assertEquals("adventurersbag:rooms/full/ice_room", selection.structure().toString());
        assertEquals(64, selection.bottomY());
    }

    @Test
    void tallRoomsAreOfferedAtTheirConfiguredHeights() {
        RandomSource random = RandomSource.create(3L);
        var greenhouse = BagFullRoomTemplates.choose("greenhouse", random);
        assertNotNull(greenhouse);
        assertEquals(63, greenhouse.bottomY());
        assertEquals("adventurersbag:rooms/full/greenhouse", greenhouse.structure().toString());

        var pool = BagFullRoomTemplates.choose("pool", random);
        assertNotNull(pool);
        assertEquals(53, pool.bottomY());
        assertEquals("adventurersbag:rooms/full/pool", pool.structure().toString());
    }

    @Test
    void optionalRoomsRequireInstalledMods() {
        RandomSource random = RandomSource.create(4L);
        assertEquals(BagFullRoomTemplates.isModLoaded("ae2"),
                BagFullRoomTemplates.choose("ae2", random) != null);
        assertEquals(BagFullRoomTemplates.isModLoaded("botanypots"),
                BagFullRoomTemplates.choose("botany", random) != null);
        if (BagFullRoomTemplates.isModLoaded("ae2")) {
            assertEquals(59, BagFullRoomTemplates.choose("ae2", random).bottomY());
        }
        if (BagFullRoomTemplates.isModLoaded("botanypots")) {
            assertEquals(59, BagFullRoomTemplates.choose("botany", random).bottomY());
        }
    }

    @Test
    void unsupportedRoomNamesAreRejected() {
        assertNull(BagFullRoomTemplates.choose("botany_pots", RandomSource.create(5L)));
        assertNull(BagFullRoomTemplates.choose("unknown", RandomSource.create(5L)));
    }
}
