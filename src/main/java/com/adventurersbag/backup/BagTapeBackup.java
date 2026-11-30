package com.adventurersbag.backup;

import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.neoforged.fml.ModList;

/** Per-tape Ender Drives checkpoints. The shared item and fluid databases are outside the bag export. */
final class BagTapeBackup implements AutoCloseable {
    private static final String PREFIX = "tapes/";
    static final String FORMAT = "EnderDrivesTapeFormat";
    static final int SNAPSHOT_FORMAT = 1;
    private static final String LEGACY_VERSION = "EnderDrivesVersion";
    static final String OMITTED = "EnderDrivesTapeSnapshotsOmitted";
    private static final long MAX_TAPE = 512L * 1024 * 1024;
    private static final long MAX_TOTAL = 2L * 1024 * 1024 * 1024;
    private static final Set<String> TAPE_ITEMS = Set.of("enderdrives:tape_disk", "enderdrives:tape_disk_blue",
            "enderdrives:tape_disk_green", "enderdrives:tape_disk_red", "enderdrives:tape_disk_yellow");

    private record Change(Path disk, Path previous) {}
    private final ArrayList<Change> installed = new ArrayList<>();
    private boolean committed;

    private BagTapeBackup() {}

    static boolean installed() {
        return ModList.get().isLoaded("enderdrives");
    }

    static void collectReferences(CompoundTag root, Set<UUID> tapes) {
        var pending = new ArrayDeque<Tag>();
        pending.add(root);
        while (!pending.isEmpty()) {
            Tag node = pending.removeLast();
            if (node instanceof CompoundTag compound) {
                if (TAPE_ITEMS.contains(compound.getString("id"))) {
                    var value = compound.getCompound("components").getCompound("minecraft:custom_data").getString("tape_disk_id");
                    try {
                        if (!value.isEmpty()) tapes.add(UUID.fromString(value));
                    } catch (IllegalArgumentException ignored) {
                        // Ender Drives treats malformed IDs as unassigned.
                    }
                }
                for (var key : compound.getAllKeys()) pending.add(compound.get(key));
            } else if (node instanceof ListTag list) {
                pending.addAll(list);
            }
        }
    }

    record Snapshot(UUID id, Path file) {}

    static java.util.List<Snapshot> prepare(Set<UUID> tapes) throws IOException {
        if (tapes.isEmpty()) return java.util.List.of();
        var api = CheckpointApi.open();
        var snapshots = new ArrayList<Snapshot>();
        // Load each record first so WAL-only tapes participate in the checkpoint.
        for (var tape : tapes) {
            if (!Boolean.TRUE.equals(invoke(api.operational, tape)))
                throw new IOException("Ender Drives could not read tape " + tape + ".");
        }
        invoke(api.flush);
        long remaining = MAX_TOTAL;
        for (var tape : tapes) {
            var disk = api.disk(tape);
            var wal = disk.resolveSibling(tape + ".wal");
            var checkpoint = disk.resolveSibling(tape + ".checkpoint");
            if (Files.exists(checkpoint, LinkOption.NOFOLLOW_LINKS)
                    || (Files.exists(wal, LinkOption.NOFOLLOW_LINKS) && Files.size(wal) > 0))
                throw new IOException("Ender Drives could not finish saving tape " + tape + ".");
            boolean exists = Files.exists(disk, LinkOption.NOFOLLOW_LINKS);
            long size = exists ? Files.size(disk) : 0;
            if (size > MAX_TAPE || size > remaining || (exists && !Files.isRegularFile(disk, LinkOption.NOFOLLOW_LINKS)))
                throw new IOException("Tape " + tape + " exceeds the backup size limit or is not a regular file.");
            remaining -= size;
            snapshots.add(new Snapshot(tape, exists ? disk : null));
        }
        return snapshots;
    }

    static void write(ZipOutputStream zip, java.util.List<Snapshot> snapshots) throws IOException {
        for (var snapshot : snapshots) {
            zip.putNextEntry(new ZipEntry(PREFIX + snapshot.id() + ".bin"));
            if (snapshot.file() != null) Files.copy(snapshot.file(), zip);
            zip.closeEntry();
        }
    }

    void install(ZipFile zip, CompoundTag metadata, boolean overwrite) throws IOException {
        var entries = new HashMap<UUID, ZipEntry>();
        long remaining = MAX_TOTAL;
        for (var entry : zip.stream().filter(candidate -> candidate.getName().startsWith(PREFIX)).toList()) {
            var id = entry.getName().substring(PREFIX.length());
            UUID uuid;
            try {
                uuid = UUID.fromString(id.substring(0, id.length() - 4));
            } catch (IllegalArgumentException | IndexOutOfBoundsException failure) {
                throw new IOException("Invalid tape entry in bag backup.", failure);
            }
            long size = entry.getSize();
            if (!id.equals(uuid + ".bin") || entry.isDirectory() || entries.putIfAbsent(uuid, entry) != null
                    || size < 0 || size > MAX_TAPE || size > remaining)
                throw new IOException("Invalid tape entry in bag backup.");
            remaining -= size;
        }
        if (entries.isEmpty() && !metadata.contains(FORMAT) && !metadata.contains(LEGACY_VERSION)) return;
        if (metadata.contains(FORMAT) ? metadata.getInt(FORMAT) != SNAPSHOT_FORMAT : !metadata.contains(LEGACY_VERSION))
            throw new IOException("Unsupported Ender Drives tape backup format.");
        var references = new TreeSet<UUID>();
        BagBackupContents.scan(zip, metadata, root -> collectReferences(root, references));
        collectReferences(metadata.getCompound(BagSophisticatedBackup.KEY), references);
        if (!references.equals(entries.keySet()))
            throw new IOException("The tape data does not match the tape drives in this bag.");
        if (references.isEmpty()) return;
        if (!installed()) throw new IOException("Install Ender Drives before restoring these tape drives.");
        var api = Api.open();
        for (var id : references) {
            var entry = entries.get(id);
            var disk = api.disk(id);
            var wal = disk.resolveSibling(id + ".wal");
            var checkpoint = disk.resolveSibling(id + ".checkpoint");
            var active = (Set<?>) invoke(api.active);
            boolean exists = active.contains(id) || Files.exists(disk, LinkOption.NOFOLLOW_LINKS)
                    || Files.exists(wal, LinkOption.NOFOLLOW_LINKS) || Files.exists(checkpoint, LinkOption.NOFOLLOW_LINKS);
            if (exists && !overwrite) continue;
            if (exists) {
                if (Boolean.TRUE.equals(invoke(api.pinned, id)) || isMounted(id))
                    throw new IOException("Tape " + id + " is in use. Unmount it before replacing its contents.");
                if (!Boolean.TRUE.equals(invoke(api.operational, id)))
                    throw new IOException("Could not save the existing tape " + id + " before replacement.");
                invoke(api.release, id);
                if (((Set<?>) invoke(api.active)).contains(id)
                        || Files.exists(checkpoint, LinkOption.NOFOLLOW_LINKS)
                        || (Files.exists(wal, LinkOption.NOFOLLOW_LINKS) && Files.size(wal) > 0))
                    throw new IOException("Could not finish saving the existing tape " + id + ".");
            }
            var temp = Files.createTempFile(disk.getParent(), ".adventurersbag-tape-", ".tmp");
            try {
                // Check framing and byte limits before handing the checkpoint to Ender Drives.
                try (var input = new DataInputStream(zip.getInputStream(entry)); var output = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(temp)))) {
                    long bytes = entry.getSize();
                    byte[] buffer = new byte[32768];
                    while (bytes > 0) {
                        if (bytes < 12) throw new IOException("Incomplete tape record for " + id + ".");
                        int length = input.readInt();
                        if (length <= 0 || length > 64 * 1024 * 1024 || length > bytes - 12)
                            throw new IOException("Invalid tape record for " + id + ".");
                        output.writeInt(length);
                        for (int left = length; left > 0; ) {
                            int block = Math.min(left, buffer.length);
                            input.readFully(buffer, 0, block);
                            output.write(buffer, 0, block);
                            left -= block;
                        }
                        long count = input.readLong();
                        if (count <= 0) throw new IOException("Invalid tape count for " + id + ".");
                        output.writeLong(count);
                        bytes -= length + 12L;
                    }
                    if (input.read() != -1) throw new IOException("Unexpected trailing data for tape " + id + ".");
                }
                Path previous = null;
                if (Files.exists(disk, LinkOption.NOFOLLOW_LINKS)) {
                    if (!overwrite || !Files.isRegularFile(disk, LinkOption.NOFOLLOW_LINKS))
                        throw new IOException("Tape destination changed during restore.");
                    previous = Files.createTempFile(disk.getParent(), ".adventurersbag-tape-previous-", ".tmp");
                    try {
                        Files.copy(disk, previous, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    } catch (IOException failure) {
                        Files.deleteIfExists(previous);
                        throw failure;
                    }
                    installed.add(new Change(disk, previous));
                    Files.move(temp, disk, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } else {
                    Files.move(temp, disk);
                    installed.add(new Change(disk, null));
                }
            } finally {
                Files.deleteIfExists(temp);
            }
        }
    }

    static BagTapeBackup restore(ZipFile zip, CompoundTag metadata, boolean overwrite) throws IOException {
        var restore = new BagTapeBackup();
        try {
            restore.install(zip, metadata, overwrite);
            return restore;
        } catch (IOException | RuntimeException failure) {
            try {
                restore.close();
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    void commit() { committed = true; }

    @Override public void close() throws IOException {
        IOException failure = null;
        for (var change : installed.reversed()) {
            try {
                if (committed) {
                    if (change.previous != null) Files.deleteIfExists(change.previous);
                } else if (change.previous == null) {
                    Files.deleteIfExists(change.disk);
                } else {
                    Files.move(change.previous, change.disk, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException error) {
                if (failure == null) failure = error;
                else failure.addSuppressed(error);
            }
        }
        if (failure != null) {
            if (!committed) throw failure;
            com.adventurersbag.AdventurersBagMod.LOGGER.warn("Could not remove previous tape checkpoints after restore", failure);
        }
    }

    private static boolean isMounted(UUID id) throws IOException {
        try {
            var guard = Class.forName("com.sts15.enderdrives.inventory.DuplicateCellGuard");
            var mounted = guard.getDeclaredField("MOUNTS");
            if (!mounted.trySetAccessible()) throw new IOException("Could not check whether the tape is mounted.");
            var cell = Class.forName("com.sts15.enderdrives.inventory.DeduplicatedEnderCell");
            var storageKey = cell.getMethod("enderdrives$getStorageKey");
            var keyType = storageKey.getReturnType();
            var channel = keyType.getMethod("channel");
            var scope = keyType.getMethod("scope");
            var mounts = (java.util.Map<?, ?>) mounted.get(null);
            synchronized (mounts) {
                for (var candidate : mounts.keySet()) {
                    if (candidate == null) continue;
                    var key = storageKey.invoke(candidate);
                    if (key != null && "tape".equals(channel.invoke(key)) && id.toString().equals(scope.invoke(key)))
                        return true;
                }
            }
            return false;
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new IOException("Could not verify that this tape is unmounted. Use Keep existing tape contents.", failure);
        }
    }

    private static Object invoke(Method method, Object... arguments) throws IOException {
        try {
            return method.invoke(null, arguments);
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new IOException("Ender Drives tape backup is unavailable.", failure);
        }
    }

    static final class UnsupportedCheckpoint extends IOException {
        UnsupportedCheckpoint(Throwable cause) {
            super("Ender Drives does not expose a compatible tape checkpoint API.", cause);
        }
    }

    private record CheckpointApi(Method diskFile, Method operational, Method flush) {
        static CheckpointApi open() throws UnsupportedCheckpoint {
            try {
                var type = Class.forName("com.sts15.enderdrives.db.TapeDBManager");
                return new CheckpointApi(type.getMethod("getDiskFile", UUID.class),
                        type.getMethod("isOperational", UUID.class), type.getMethod("flushAll"));
            } catch (ReflectiveOperationException | LinkageError failure) {
                throw new UnsupportedCheckpoint(failure);
            }
        }

        Path disk(UUID id) throws IOException {
            return ((java.io.File) invoke(diskFile, id)).toPath();
        }
    }

    private record Api(Method diskFile, Method operational, Method active, Method pinned, Method release) {
        static Api open() throws IOException {
            try {
                var type = Class.forName("com.sts15.enderdrives.db.TapeDBManager");
                return new Api(type.getMethod("getDiskFile", UUID.class), type.getMethod("isOperational", UUID.class),
                        type.getMethod("getActiveTapeIds"),
                        type.getMethod("isPinned", UUID.class), type.getMethod("releaseFromRAM", UUID.class));
            } catch (ReflectiveOperationException | LinkageError failure) {
                throw new IOException("This version of Ender Drives does not support bag tape backups.", failure);
            }
        }

        Path disk(UUID id) throws IOException {
            return ((java.io.File) invoke(diskFile, id)).toPath();
        }
    }
}
