package com.adventurersbag.dimension;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biomes;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BagRoomClimateTest {
    @Test void userSelectionMapsToExpectedBiomes() {
        assertEquals(Biomes.PLAINS, BagRoomBiome.climate(1, null));
        assertEquals(Biomes.DESERT, BagRoomBiome.climate(2, null));
        assertEquals(Biomes.SNOWY_PLAINS, BagRoomBiome.climate(3, null));
        assertNull(BagRoomBiome.climate(0, null));
    }
    @Test void automaticRetainsSpecialAuthorRoomBiomes() {
        assertEquals(Biomes.DESERT, BagRoomBiome.climate(0,
            ResourceLocation.fromNamespaceAndPath("adventurersbag", "rooms/full/forge")));
        assertEquals(Biomes.SNOWY_PLAINS, BagRoomBiome.climate(0,
            ResourceLocation.fromNamespaceAndPath("adventurersbag", "rooms/full/ice_room")));
    }
}
