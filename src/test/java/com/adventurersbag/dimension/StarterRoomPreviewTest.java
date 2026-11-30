package com.adventurersbag.dimension;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StarterRoomPreviewTest {
    @Test void findsArrivalChestAndWalkableEdgeOnTheSelectedFloor() {
        var template = new CompoundTag();
        template.put("size", ints(16, 4, 16));
        var palette = new ListTag();
        palette.add(state("minecraft:stone"));
        palette.add(state("minecraft:chest"));
        template.put("palette", palette);
        var blocks = new ListTag();
        blocks.add(block(0, 7, 1, 7));
        blocks.add(block(0, 8, 1, 7));
        blocks.add(block(0, 8, 1, 0));
        blocks.add(block(1, 8, 2, 7));
        template.put("blocks", blocks);

        int details = StarterRoomPreview.inspect(template, 1);
        assertEquals(new BlockPos(7, 65, 7), StarterRoomPreview.arrival(details));
        assertTrue(StarterRoomPreview.hasChest(details));
        assertFalse(StarterRoomPreview.hasInterface(details));
        assertEquals("N", StarterRoomPreview.entrances(details));
        assertNull(StarterRoomPreview.arrival(StarterRoomPreview.inspect(template, 0)));
    }

    private static ListTag ints(int... values) {
        var list = new ListTag();
        for (int value : values) list.add(IntTag.valueOf(value));
        return list;
    }

    private static CompoundTag state(String name) {
        var state = new CompoundTag();
        state.putString("Name", name);
        return state;
    }

    private static CompoundTag block(int state, int x, int y, int z) {
        var block = new CompoundTag();
        block.putInt("state", state);
        block.put("pos", ints(x, y, z));
        return block;
    }
}
