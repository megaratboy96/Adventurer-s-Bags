package com.adventurersbag.client;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalRoomSchematicTest {
    @TempDir Path folder;

    @Test void listsOnlyRoomSizedStructures() throws IOException {
        assertTrue(BagExpansionPlannerScreen.isRoomSchematic(write("room", 16, 18, 16)));
        assertFalse(BagExpansionPlannerScreen.isRoomSchematic(write("wide", 32, 18, 16)));
        assertFalse(BagExpansionPlannerScreen.isRoomSchematic(write("deep", 16, 18, 20)));
        assertFalse(BagExpansionPlannerScreen.isRoomSchematic(write("tall", 16, 65, 16)));
        assertFalse(BagExpansionPlannerScreen.isRoomSchematic(Files.writeString(folder.resolve("broken.nbt"), "not NBT")));
    }

    private Path write(String name, int width, int height, int depth) throws IOException {
        var tag = new CompoundTag();
        var size = new ListTag();
        size.add(IntTag.valueOf(width));
        size.add(IntTag.valueOf(height));
        size.add(IntTag.valueOf(depth));
        tag.put("size", size);
        Path file = folder.resolve(name + ".nbt");
        NbtIo.writeCompressed(tag, file);
        return file;
    }
}
