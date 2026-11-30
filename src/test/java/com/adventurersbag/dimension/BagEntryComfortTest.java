package com.adventurersbag.dimension;

import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BagEntryComfortTest {
    @BeforeAll
    static void bootstrap() {
        Bootstrap.bootStrap();
    }

    @Test
    void carpetsAreAcceptedAsThinWalkableLandingSurfaces() {
        assertTrue(BagTravel.isWalkableCarpet(Blocks.WHITE_CARPET.defaultBlockState()));
        assertTrue(BagTravel.isWalkableCarpet(Blocks.RED_CARPET.defaultBlockState()));
        assertFalse(BagTravel.isWalkableCarpet(Blocks.STONE.defaultBlockState()));
        assertFalse(BagTravel.isWalkableCarpet(Blocks.CACTUS.defaultBlockState()));
        assertFalse(BagTravel.isWalkableCarpet(Blocks.AIR.defaultBlockState()));
    }
}
