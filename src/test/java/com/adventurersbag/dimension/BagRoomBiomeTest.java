package com.adventurersbag.dimension;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biomes;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BagRoomBiomeTest {
    @Test void iceRoomGetsFreezingClimate() {
        assertEquals(Biomes.SNOWY_PLAINS,
                BagRoomBiome.biomeFor(ResourceLocation.parse("adventurersbag:rooms/full/ice_room")));
    }

    @Test void forgeRoomGetsHotOverworldClimate() {
        assertEquals(Biomes.DESERT,
                BagRoomBiome.biomeFor(ResourceLocation.parse("adventurersbag:rooms/full/forge")));
    }

    @Test void otherRoomsAndOtherNamespacesDoNotChangeClimate() {
        assertNull(BagRoomBiome.biomeFor(ResourceLocation.parse("adventurersbag:rooms/full/pool")));
        assertNull(BagRoomBiome.biomeFor(ResourceLocation.parse("adventurersbag:rooms/full/ae2")));
        assertNull(BagRoomBiome.biomeFor(ResourceLocation.parse("other:rooms/full/ice_room")));
        assertNull(BagRoomBiome.biomeFor(null));
    }
}
