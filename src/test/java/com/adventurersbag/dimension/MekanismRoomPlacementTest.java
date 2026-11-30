package com.adventurersbag.dimension;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.util.HashMap;
import java.util.Set;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;

class MekanismRoomPlacementTest {
    @Test void lodgeDeckRelinksAndEvaporationTowerStaysAtItsOriginalHeight() throws Exception {
        try (var stream = getClass().getResourceAsStream("/room-packs/adventurers-lodge-utility.zip")) {
            assertNotNull(stream);
            try (var zip = new ZipInputStream(stream)) {
                for (var file = zip.getNextEntry(); file != null; file = zip.getNextEntry()) {
                    if (!file.getName().endsWith("/oreworks.nbt")) continue;
                    var room = NbtIo.readCompressed(new ByteArrayInputStream(zip.readAllBytes()),
                            NbtAccounter.unlimitedHeap());
                    assertEquals(180, MekanismRoomPlacement.relink(room, new BlockPos(32, 64, -16)));
                    var palette = room.getList("palette", Tag.TAG_COMPOUND);
                    var blocks = new HashMap<BlockPos, String>();
                    for (var value : room.getList("blocks", Tag.TAG_COMPOUND)) {
                        var block = (net.minecraft.nbt.CompoundTag) value;
                        var pos = block.getList("pos", Tag.TAG_INT);
                        blocks.put(new BlockPos(pos.getInt(0), pos.getInt(1), pos.getInt(2)),
                                palette.getCompound(block.getInt("state")).getString("Name"));
                    }
                    assertEquals("minecraft:spruce_planks", blocks.get(new BlockPos(0, 7, 0)));
                    assertEquals("mekanismgenerators:wind_generator", blocks.get(new BlockPos(0, 8, 0)));
                    for (int y = 0; y < 18; y++) {
                        assertEquals("mekanism:thermal_evaporation_block", blocks.get(new BlockPos(9, y, 10)));
                    }
                    for (int y = 5; y <= 8; y++) {
                        assertEquals("mekanism:ultimate_universal_cable", blocks.get(new BlockPos(3, y, 11)));
                        assertEquals("mekanism:ultimate_pressurized_tube", blocks.get(new BlockPos(4, y, 4)));
                        assertEquals("mekanism:ultimate_mechanical_pipe", blocks.get(new BlockPos(4, y, 3)));
                    }
                    return;
                }
                fail("Missing Lodge Oreworks NBT");
            }
        }
    }
    @Test void everyProxyPointsToAMachineInItsOwnCopyOfTheSuppliedRoom() throws Exception {
        try (var stream = getClass().getResourceAsStream(
                "/data/adventurersbag/structure/rooms/full/mekanism_ore_processing.nbt")) {
            assertNotNull(stream);
            var original = NbtIo.readCompressed(stream, NbtAccounter.unlimitedHeap());
            var first = original.copy();
            var second = original.copy();
            var origin = new BlockPos(32, 64, -16);
            var secondOrigin = origin.offset(16, 0, 0);
            assertEquals(180, MekanismRoomPlacement.relink(first, origin));
            assertEquals(180, MekanismRoomPlacement.relink(second, secondOrigin));

            var firstBlocks = first.getList("blocks", Tag.TAG_COMPOUND);
            var secondBlocks = second.getList("blocks", Tag.TAG_COMPOUND);
            var originals = original.getList("blocks", Tag.TAG_COMPOUND);
            var machines = new HashMap<BlockPos, String>();
            for (int i = 0; i < firstBlocks.size(); i++) {
                var block = firstBlocks.getCompound(i);
                var pos = block.getList("pos", Tag.TAG_INT);
                machines.put(new BlockPos(pos.getInt(0), pos.getInt(1), pos.getInt(2)),
                        block.getCompound("nbt").getString("id"));
            }
            var validTargets = Set.of("mekanism:digital_miner", "mekanismgenerators:wind_generator",
                    "mekanismgenerators:advanced_solar_generator");
            for (int i = 0; i < firstBlocks.size(); i++) {
                var tile = firstBlocks.getCompound(i).getCompound("nbt");
                if (!tile.getString("id").equals("mekanism:bounding_block")) continue;
                var target = NbtUtils.readBlockPos(tile, "main").orElseThrow();
                assertTrue(validTargets.contains(machines.get(target.subtract(origin))));
                assertEquals(target.offset(16, 0, 0), NbtUtils.readBlockPos(
                        secondBlocks.getCompound(i).getCompound("nbt"), "main").orElseThrow());
                assertNotEquals(target, NbtUtils.readBlockPos(
                        originals.getCompound(i).getCompound("nbt"), "main").orElseThrow());
            }
        }
    }
}
