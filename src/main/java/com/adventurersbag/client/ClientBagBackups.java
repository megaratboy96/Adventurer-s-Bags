package com.adventurersbag.client;

import com.adventurersbag.menu.BagMakerMenu;
import com.adventurersbag.network.BagBackupPackets;
import com.adventurersbag.network.BagUiPackets;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.*;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;

final public class ClientBagBackups {
    private ClientBagBackups() {}
    private static Path source, partial, target;
    private static long received, expected;

    private static Path folder() throws IOException {
        return Files.createDirectories(Minecraft.getInstance().gameDirectory.toPath().resolve("bag-backups"));
    }

    static List<Path> list() throws IOException {
        try (var files = Files.list(folder())) {
            return files.filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)
                    && p.getFileName().toString().endsWith(".zip")).sorted().toList();
        }
    }

    record BackupDetails(String name, String date, int color) {}

    static BackupDetails describe(Path file) {
        try (var zip = new java.util.zip.ZipFile(file.toFile())) {
            var meta = com.adventurersbag.backup.BagBackup.metadata(zip);
            var extras = meta.getCompound("Extras").getList("Bags", net.minecraft.nbt.Tag.TAG_COMPOUND);
            var bag = extras.getCompound(0);
            String name = bag.getString("Name");
            int color = bag.contains("DyeColor", net.minecraft.nbt.Tag.TAG_INT)
                    ? Math.clamp(bag.getInt("DyeColor"), -2, 0xFFFFFF) : -2;
            var date = Files.getLastModifiedTime(file).toInstant().atZone(java.time.ZoneId.systemDefault());
            return new BackupDetails(name.isBlank() ? "Bag" : name,
                    date.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")), color);
        } catch (IOException | RuntimeException failure) {
            return new BackupDetails("Unreadable backup", "", -2);
        }
    }

    private static void send(int menu, int operation, long size, long offset, byte[] bytes) {
        PacketDistributor.sendToServer(new BagBackupPackets.Frame(menu, operation, "", size, offset, bytes));
    }

    static void upload(int menu, Path file) throws IOException {
        long size = Files.size(file);
        if (size <= 0 || size > BagBackupPackets.LIMIT) throw new IOException("Backup exceeds the 512 MiB transfer limit.");
        source = file;
        send(menu, 2, size, 0, new byte[0]);
        BagUiPackets.ClientState.showLocalError("Uploading " + file.getFileName());
    }

    static void close() {
        source = null;
        if (partial != null) {
            try { Files.deleteIfExists(partial); } catch (IOException ignored) {}
            partial = null;
        }
    }

    public static void receive(BagBackupPackets.Frame frame) {
        var player = Minecraft.getInstance().player;
        if (player == null || !(player.containerMenu instanceof BagMakerMenu menu)
                || menu.containerId != frame.menu()) return;
        try {
            if (frame.operation() == -1) {
                if (!frame.name().matches("[a-f0-9-]+\\.zip") || frame.size() <= 0 || frame.size() > BagBackupPackets.LIMIT)
                    throw new IOException("Invalid backup download.");
                close();
                target = folder().resolve(frame.name());
                partial = Files.createTempFile(folder(), ".download-", ".part");
                received = 0;
                expected = frame.size();
                send(frame.menu(), 1, expected, received, new byte[0]);
            } else if (frame.operation() == -2 && partial != null) {
                if (frame.offset() != received || frame.size() != expected || frame.bytes().length == 0
                        || frame.bytes().length > expected - received) throw new IOException("Unexpected backup chunk.");
                Files.write(partial, frame.bytes(), StandardOpenOption.APPEND);
                received += frame.bytes().length;
                if (received == expected) {
                    Files.move(partial, target);
                    partial = null;
                    if (Minecraft.getInstance().screen instanceof BagMakerScreen screen) screen.backupDownloaded();
                    BagUiPackets.ClientState.showLocalError("Backup saved to this Minecraft instance.");
                } else {
                    BagUiPackets.ClientState.showLocalError("Downloading backup… " + received * 100 / expected + "%");
                    send(frame.menu(), 1, expected, received, new byte[0]);
                }
            } else if (frame.operation() == -3 && source != null) {
                long offset = frame.offset(), size = frame.size();
                if (offset < 0 || offset >= size || Files.size(source) != size) throw new IOException("Backup changed during upload.");
                byte[] bytes = new byte[(int) Math.min(BagBackupPackets.PART, size - offset)];
                try (var input = new RandomAccessFile(source.toFile(), "r")) {
                    input.seek(offset);
                    input.readFully(bytes);
                }
                BagUiPackets.ClientState.showLocalError("Uploading backup… " + (offset + bytes.length) * 100 / size + "%");
                if (offset + bytes.length == size) source = null;
                send(frame.menu(), 3, size, offset, bytes);
            }
        } catch (IOException | RuntimeException failure) {
            close();
            BagUiPackets.ClientState.showLocalError("Backup transfer failed: " + failure.getMessage());
        }
    }
}
