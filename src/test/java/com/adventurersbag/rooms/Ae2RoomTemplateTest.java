package com.adventurersbag.rooms;

import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class Ae2RoomTemplateTest {
    @Test void replacementContainsTheInterfaceSpatialAnchorAndUnstockedDrives() throws Exception {
        try (var stream = getClass().getResourceAsStream("/data/adventurersbag/structure/rooms/full/ae2.nbt")) {
            assertNotNull(stream);
            var template = NbtIo.readCompressed(stream, NbtAccounter.unlimitedHeap());
            var size = template.getList("size", Tag.TAG_INT);
            assertEquals(16, size.getInt(0));
            assertEquals(11, size.getInt(1));
            assertEquals(16, size.getInt(2));
            var palette = template.getList("palette", Tag.TAG_COMPOUND);
            var blocks = template.getList("blocks", Tag.TAG_COMPOUND);
            int drives = 0, interfaces = 0, anchors = 0;
            for (int i = 0; i < blocks.size(); i++) {
                var block = blocks.getCompound(i);
                String name = palette.getCompound(block.getInt("state")).getString("Name");
                if (name.equals("ae2:interface")) interfaces++;
                if (name.equals("ae2:spatial_anchor")) anchors++;
                if (name.equals("ae2:drive")) {
                    drives++;
                    var inventory = block.getCompound("nbt").getCompound("inv");
                    for (String slot : inventory.getAllKeys()) assertTrue(inventory.getCompound(slot).isEmpty());
                }
            }
            assertEquals(112, drives);
            assertEquals(1, interfaces);
            assertEquals(1, anchors);
        }
    }
}
