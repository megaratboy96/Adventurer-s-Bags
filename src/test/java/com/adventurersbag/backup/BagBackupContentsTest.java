package com.adventurersbag.backup;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.storage.RegionFile;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BagBackupContentsTest {
    @TempDir Path temp;

    @Test
    void findsSavedContentAndIgnoresTheOldModListAndCustomNames() throws Exception {
        var metadata = new CompoundTag();
        var oldMods = new ListTag();
        oldMods.add(StringTag.valueOf("unusedmod"));
        metadata.put("Mods", oldMods);
        var bag = new CompoundTag();
        bag.putString("Name", "customname:label");
        var item = new CompoundTag();
        item.putString("id", "jewelry:ring");
        bag.put("Inventory", item);
        metadata.put("Bag", bag);

        var block = new CompoundTag();
        block.putString("Name", "machines:processor");
        var palette = new ListTag();
        palette.add(block);
        var chunk = new CompoundTag();
        chunk.put("palette", palette);

        var regionPath = temp.resolve("r.-1.0.mca");
        try (var region = new RegionFile(new RegionStorageInfo("Test", Level.OVERWORLD, "region"),
                regionPath, temp, false);
             var stream = region.getChunkDataOutputStream(new ChunkPos(-1, 0))) {
            NbtIo.write(chunk, stream);
        }
        var archive = temp.resolve("bag.zip");
        try (var zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            zip.putNextEntry(new ZipEntry("dimension/region/r.-1.0.mca"));
            Files.copy(regionPath, zip);
            zip.closeEntry();
        }
        try (var zip = new ZipFile(archive.toFile())) {
            assertEquals(Set.of("jewelry", "machines"), BagBackupContents.namespaces(zip, metadata));
        }
    }
}
