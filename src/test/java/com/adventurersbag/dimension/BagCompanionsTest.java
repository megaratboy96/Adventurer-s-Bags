package com.adventurersbag.dimension;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BagCompanionsTest {
    @Test void eachRiderKeepsTheirOwnOutsideOrigin() {
        var bag = net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                net.minecraft.resources.ResourceLocation.parse("adventurersbag:rider_test"));
        var first = new BagReturnPointStore.Point(net.minecraft.world.level.Level.OVERWORLD,
                new net.minecraft.world.phys.Vec3(10, 65, 20), 90, 0);
        var second = new BagReturnPointStore.Point(net.minecraft.world.level.Level.OVERWORLD,
                new net.minecraft.world.phys.Vec3(11, 66, 20), 85, 0);
        assertEquals(java.util.List.of(first), BagCompanions.riderHistory(java.util.List.of(), first, bag, false, true));
        assertEquals(java.util.List.of(second), BagCompanions.riderHistory(java.util.List.of(), second, bag, false, true));
    }

    @Test void passengerHistoryUnwindsNestedBagsAndDoesNotCreateExitLoops() {
        var bagA = net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                net.minecraft.resources.ResourceLocation.parse("adventurersbag:a"));
        var bagB = net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                net.minecraft.resources.ResourceLocation.parse("adventurersbag:b"));
        var outside = new BagReturnPointStore.Point(net.minecraft.world.level.Level.OVERWORLD,
                net.minecraft.world.phys.Vec3.ZERO, 0, 0);
        var sourceA = new BagReturnPointStore.Point(bagA, new net.minecraft.world.phys.Vec3(4, 65, 4), 0, 0);
        var sourceB = new BagReturnPointStore.Point(bagB, new net.minecraft.world.phys.Vec3(8, 65, 8), 0, 0);
        var nested = java.util.List.of(outside, sourceA);
        assertEquals(java.util.List.of(outside), BagCompanions.riderHistory(nested, sourceB, bagA, true, true));
        assertEquals(java.util.List.of(), BagCompanions.riderHistory(nested, sourceB,
                net.minecraft.world.level.Level.OVERWORLD, true, false));
        assertEquals(2, nested.size());
    }

    @Test void standingOwnedPetsFollowButSittingAndOtherPlayersPetsStay() {
        UUID owner = UUID.randomUUID();
        assertTrue(BagCompanions.followsPet(true, owner, owner, false, false));
        assertFalse(BagCompanions.followsPet(true, owner, owner, true, false));
        assertFalse(BagCompanions.followsPet(true, owner, owner, false, true));
        assertFalse(BagCompanions.followsPet(true, owner, UUID.randomUUID(), false, false));
        assertFalse(BagCompanions.followsPet(false, null, owner, false, false));
    }

    @Test void carpetedLandingsLiftFeetAboveTheCollisionSurface() {
        var empty = EmptyBlockGetter.INSTANCE;
        assertEquals(1.0 / 16.0, BagTravel.carpetLift(Blocks.RED_CARPET.defaultBlockState(), empty, BlockPos.ZERO));
        assertEquals(1.0 / 16.0, BagTravel.carpetLift(Blocks.WHITE_CARPET.defaultBlockState(), empty, BlockPos.ZERO));
        assertEquals(0, BagTravel.carpetLift(Blocks.AIR.defaultBlockState(), empty, BlockPos.ZERO));
        assertEquals(0, BagTravel.carpetLift(Blocks.STONE.defaultBlockState(), empty, BlockPos.ZERO));
    }
}
