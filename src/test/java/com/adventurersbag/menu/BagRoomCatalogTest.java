package com.adventurersbag.menu;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BagRoomCatalogTest {
    @Test void baseRoomIsTheDefaultAndUsesOriginalTemplates() {
        assertEquals("Base Room", BagRoomCatalog.ENTRIES.get(0).title());
        assertEquals("base", BagRoomCatalog.ENTRIES.get(0).templateName());
    }

    @Test void searchFindsActualAuthorRoomsCaseInsensitively() {
        assertEquals("Workshop", BagRoomCatalog.filter("WORK", "All").get(0).title());
        assertEquals("Base Room", BagRoomCatalog.filter("carpet", "All").get(0).title());
        assertEquals("Ice Room", BagRoomCatalog.filter("ice room", "All").get(0).title());
    }

    @Test void templateVerticalOffsetsRespectAuthoredHeights() {
        net.minecraft.util.RandomSource random = net.minecraft.util.RandomSource.create(1234L);
        assertEquals(63, com.adventurersbag.dimension.BagFullRoomTemplates.choose("kitchen", random).bottomY());
        assertEquals(63, com.adventurersbag.dimension.BagFullRoomTemplates.choose("workshop", random).bottomY());
        assertEquals(63, com.adventurersbag.dimension.BagFullRoomTemplates.choose("greenhouse", random).bottomY());
        assertEquals(53, com.adventurersbag.dimension.BagFullRoomTemplates.choose("pool", random).bottomY());
        // The two modded designs are 11 layers tall with five-block basements.
        if (com.adventurersbag.dimension.BagFullRoomTemplates.isModLoaded("ae2"))
            assertEquals(59, com.adventurersbag.dimension.BagFullRoomTemplates.choose("ae2", random).bottomY());
        if (com.adventurersbag.dimension.BagFullRoomTemplates.isModLoaded("botanypots"))
            assertEquals(59, com.adventurersbag.dimension.BagFullRoomTemplates.choose("botany", random).bottomY());
    }

    @Test void testingPlannerIncludesAe2OnlyWhenInstalled() {
        assertTrue(BagRoomCatalog.get(5).available());
        assertFalse(BagRoomCatalog.filter("treasure", "All").isEmpty());
        assertNotNull(BagRoomCatalog.chooseTemplate(5,net.minecraft.util.RandomSource.create(1)));
        var ae2=BagRoomCatalog.get(9);
        assertTrue(ae2.available(mod->mod.equals("ae2")));
        assertFalse(ae2.available(mod->false));
        boolean installed=com.adventurersbag.dimension.BagFullRoomTemplates.isModLoaded("ae2");
        assertEquals(installed,ae2.available());
        assertEquals(installed,BagRoomCatalog.filter("AE2", "All").contains(ae2));
        assertEquals(installed,BagRoomCatalog.chooseTemplate(9,net.minecraft.util.RandomSource.create(1))!=null);
    }
    @Test void catalogContainsOnlyAuthorTemplates() {
        assertEquals(12, BagRoomCatalog.ENTRIES.size());
        // Modded entries are excluded unless the required mods are installed.
        assertTrue(BagRoomCatalog.filter("", "Custom").size() >= 8);
        assertTrue(BagRoomCatalog.filter("", "Custom").size() <= 10);
        var mekanism = BagRoomCatalog.get(11);
        assertFalse(mekanism.available(mod -> mod.equals("mekanism")));
        assertTrue(mekanism.available(mod -> mod.equals("mekanism") || mod.equals("mekanismgenerators")));
        assertEquals("1 Digital Miner", BagShopPrices.room(mekanism.templateName()).label());
        assertEquals(mekanism.available(), BagRoomCatalog.filter("", "Utility").contains(mekanism));
        for (int i = 0; i < BagRoomCatalog.ENTRIES.size(); i++) {
            assertEquals(i, BagRoomCatalog.ENTRIES.get(i).id());
        }
        assertEquals("Greenhouse", BagRoomCatalog.get(7).title());
        assertEquals("Pool", BagRoomCatalog.get(8).title());
        assertEquals("AE2 Treasure Room", BagRoomCatalog.get(9).title());
        assertEquals("Botany Pots Room", BagRoomCatalog.get(10).title());
        assertNull(BagRoomCatalog.get(99));
    }
}
