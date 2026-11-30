package com.adventurersbag.backup;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.storage.RegionFile;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;

final class BagBackupContents {
    private static final Pattern REGION = Pattern.compile("dimension/(region|entities|poi)/r\\.(-?\\d+)\\.(-?\\d+)\\.mca");
    private static final Pattern EXTERNAL_CHUNK = Pattern.compile("dimension/(region|entities|poi)/c\\.-?\\d+\\.-?\\d+\\.mcc");
    private static final Pattern SAVED_DATA = Pattern.compile("dimension/data/[^/]+\\.dat");
    private static final Set<String> ID_FIELDS = Set.of("id", "type", "item", "Item", "block", "Block",
            "fluid", "Fluid", "FluidName", "recipe", "Recipe", "LootTable", "biome");
    private static final long NBT_LIMIT = 32L * 1024 * 1024;
    private static final long FILE_LIMIT = 2L * 1024 * 1024 * 1024;

    private BagBackupContents() {}

    static Set<String> namespaces(ZipFile archive, CompoundTag metadata) throws IOException {
        var namespaces = new TreeSet<String>();
        scan(archive, metadata, root -> collect(root, "", namespaces));
        collect(metadata.getCompound(BagSophisticatedBackup.KEY), "", namespaces);
        return namespaces;
    }

    static void scanMetadata(CompoundTag metadata, Consumer<CompoundTag> visitor) {
        for (var key : new String[]{"Bag", "Extras", "Crafting"}) visitor.accept(metadata.getCompound(key));
    }

    static void scan(ZipFile archive, CompoundTag metadata, Consumer<CompoundTag> visitor) throws IOException {
        scanMetadata(metadata, visitor);
        Path scratch = Files.createTempDirectory("ab-backup-review-");
        try {
            long remaining = FILE_LIMIT;
            var entries = archive.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                var external = EXTERNAL_CHUNK.matcher(entry.getName());
                if (!external.matches()) continue;
                var directory = Files.createDirectories(scratch.resolve(external.group(1)));
                remaining = copy(archive, entry, directory.resolve(fileName(entry)), remaining);
            }
            entries = archive.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                var region = REGION.matcher(entry.getName());
                if (region.matches()) {
                    var directory = Files.createDirectories(scratch.resolve(region.group(1)));
                    var file = directory.resolve(fileName(entry));
                    remaining = copy(archive, entry, file, remaining);
                    scanRegion(file, Integer.parseInt(region.group(2)), Integer.parseInt(region.group(3)), visitor);
                    Files.delete(file);
                } else if (SAVED_DATA.matcher(entry.getName()).matches()) {
                    try (var input = archive.getInputStream(entry)) {
                        visitor.accept(NbtIo.readCompressed(input, NbtAccounter.create(NBT_LIMIT)));
                    }
                }
            }
        } finally {
            try (var files = Files.walk(scratch)) {
                for (var path : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }

    static void scanDimension(Path root, Consumer<CompoundTag> visitor) throws IOException {
        try (var files = Files.walk(root)) {
            for (var file : files.filter(path -> Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)).toList()) {
                var entry = "dimension/" + root.relativize(file).toString().replace('\\', '/');
                var region = REGION.matcher(entry);
                if (region.matches()) {
                    scanRegion(file, Integer.parseInt(region.group(2)), Integer.parseInt(region.group(3)), visitor);
                } else if (SAVED_DATA.matcher(entry).matches()) {
                    try (var input = Files.newInputStream(file)) {
                        visitor.accept(NbtIo.readCompressed(input, NbtAccounter.create(NBT_LIMIT)));
                    }
                }
            }
        }
    }

    private static String fileName(ZipEntry entry) {
        String name = entry.getName();
        return name.substring(name.lastIndexOf('/') + 1);
    }

    private static long copy(ZipFile archive, ZipEntry entry, Path file, long remaining) throws IOException {
        long size = entry.getSize();
        if (size < 0 || size > remaining) throw new IOException("Backup dimension exceeds the review size limit.");
        try (var input = archive.getInputStream(entry); var output = Files.newOutputStream(file)) {
            long written = 0;
            byte[] buffer = new byte[32768];
            for (int length; (length = input.read(buffer)) != -1;) {
                written += length;
                if (written > size) throw new IOException("Invalid backup region size.");
                output.write(buffer, 0, length);
            }
            if (written != size) throw new IOException("Incomplete backup region.");
        }
        return remaining - size;
    }

    private static void scanRegion(Path file, int regionX, int regionZ, Consumer<CompoundTag> visitor) throws IOException {
        var storage = new RegionStorageInfo("Bag backup", Level.OVERWORLD, "review");
        try (var region = new RegionFile(storage, file, file.getParent(), false)) {
            for (int z = 0; z < 32; z++) for (int x = 0; x < 32; x++) {
                var pos = new ChunkPos(regionX * 32 + x, regionZ * 32 + z);
                if (!region.hasChunk(pos)) continue;
                try (var chunk = region.getChunkDataInputStream(pos)) {
                    if (chunk == null) throw new IOException("Could not read bag backup chunk " + pos + ".");
                    visitor.accept(NbtIo.read(chunk, NbtAccounter.create(NBT_LIMIT)));
                }
            }
        }
    }

    private static void collect(Tag tag, String field, Set<String> namespaces) {
        if (tag instanceof CompoundTag compound) {
            for (var key : compound.getAllKeys()) {
                if (key.indexOf(':') >= 0) add(key.startsWith("!") ? key.substring(1) : key, namespaces);
                collect(compound.get(key), key, namespaces);
            }
        } else if (tag instanceof ListTag list) {
            for (var entry : list) {
                if (field.equals("palette") && entry instanceof CompoundTag block)
                    add(block.getString("Name"), namespaces);
                collect(entry, field, namespaces);
            }
        } else if (tag instanceof StringTag value && (ID_FIELDS.contains(field) || field.equals("palette"))) {
            add(value.getAsString(), namespaces);
        }
    }

    private static void add(String value, Set<String> namespaces) {
        if (value.indexOf(':') <= 0) return;
        var id = ResourceLocation.tryParse(value);
        if (id != null) namespaces.add(id.getNamespace());
    }
}
