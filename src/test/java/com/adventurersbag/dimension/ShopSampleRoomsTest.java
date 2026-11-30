package com.adventurersbag.dimension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.DyeColor;
import org.junit.jupiter.api.Test;

class ShopSampleRoomsTest {
    @Test void allAuthoredDisplaysHaveAnExhibit() throws Exception {
        try (var input = resource("bagmaker_shop")) {
            var template = NbtIo.readCompressed(input, NbtAccounter.unlimitedHeap());
            var palette = template.getList("palette", Tag.TAG_COMPOUND);
            int displays = 0;
            for (var entry : template.getList("blocks", Tag.TAG_COMPOUND)) {
                var block = (net.minecraft.nbt.CompoundTag) entry;
                if (!palette.getCompound(block.getInt("state")).getString("Name").equals("adventurersbag:bag")) continue;
                var sample = ShopSampleRooms.forDisplayColor(block.getCompound("nbt").getInt("Color"));
                assertNotNull(sample);
                displays++;
                assertTrue(ShopSampleRooms.hasRooms(sample), sample.name());
                if (sample.available()) try (var room = resource("rooms/" + sample.template())) {
                    assertNotNull(room, sample.name());
                    var nbt = NbtIo.readCompressed(room, NbtAccounter.unlimitedHeap());
                    var size = nbt.getList("size", Tag.TAG_INT);
                    assertEquals(16, size.getInt(0));
                    assertEquals(16, size.getInt(2));
                    assertTrue(sample.floorLayer() < size.getInt(1), sample.name());
                }
            }
            assertEquals(17, displays);
        }
        assertEquals("Vanilla Room Collection", ShopSampleRooms.forDisplayColor(-1).name());
        assertEquals("Garden", ShopSampleRooms.forDisplayColor(DyeColor.ORANGE.getTextureDiffuseColor() & 0xFFFFFF).name());
        assertEquals("Portal Room", ShopSampleRooms.forDisplayColor(DyeColor.PURPLE.getTextureDiffuseColor() & 0xFFFFFF).name());
    }

    private static java.io.InputStream resource(String path) {
        return ShopSampleRoomsTest.class.getResourceAsStream("/data/adventurersbag/structure/" + path + ".nbt");
    }
}
