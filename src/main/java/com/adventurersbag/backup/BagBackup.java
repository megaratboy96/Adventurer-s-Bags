package com.adventurersbag.backup;

import com.adventurersbag.data.*;
import com.adventurersbag.crafting.BagCraftingData;
import com.adventurersbag.dimension.BagDimensions;
import com.adventurersbag.item.BagItem;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

public final class BagBackup {
    private BagBackup() {}

    private static Path folder(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("bag-backups");
    }

    private static Path dimension(MinecraftServer server, net.minecraft.resources.ResourceLocation id) {
        return server.getWorldPath(LevelResource.ROOT).resolve("dimensions").resolve(id.getNamespace()).resolve(id.getPath());
    }

    public static Path exportBag(ServerPlayer player, UUID id) throws IOException {
        var db = BagWorldDataManager.get();
        var record = db.getRecord(id);
        if (record == null || db.access(id, player.getUUID()) != BagWorldData.Access.OWNER)
            throw new IOException("Select a bag you own.");
        if (db.hasNestedBags(id)) throw new IOException("Take nested bags out of storage before exporting.");
        var server = player.getServer();
        var dimensionId = record.getDimensionId();
        if (dimensionId != null && !dimensionId.equals(BagDimensions.idFor(id)))
            throw new IOException("Unexpected bag dimension ID.");
        if (!server.saveEverything(true, true, true)) throw new IOException("Could not flush the world save.");
        var meta = new CompoundTag();
        meta.putInt("Format", 1);
        meta.putString("GameVersion", net.minecraft.SharedConstants.getCurrentVersion().getName());
        meta.put("Bag", BagRecordSerializer.save(record, server.registryAccess()));
        var extras = BagExtrasData.forServer(server);
        for (var stack : player.getInventory().items) {
            if (id.equals(BagItem.getBagId(stack)) && BagItem.isCurrent(stack, db)) {
                extras.observeColor(id, BagItem.dyeRgb(stack));
                break;
            }
        }
        meta.put("Extras", extras.backup(id, server.registryAccess()));
        meta.put("Crafting", BagCraftingData.get(server).backup(id, server.registryAccess()));
        var tapes = new TreeSet<UUID>();
        var sophisticated = new BagSophisticatedBackup.References();
        boolean saveSophisticated = BagSophisticatedBackup.available();
        boolean saveTapes = BagTapeBackup.installed();
        Path dimensionRoot = dimensionId == null ? null : dimension(server, dimensionId);
        if (saveTapes || saveSophisticated) {
            java.util.function.Consumer<CompoundTag> visitor = tag -> {
                if (saveTapes) BagTapeBackup.collectReferences(tag, tapes);
                if (saveSophisticated) sophisticated.scan(tag);
            };
            BagBackupContents.scanMetadata(meta, visitor);
            if (dimensionRoot != null) BagBackupContents.scanDimension(dimensionRoot, visitor);
            if (saveSophisticated) {
                var records = BagSophisticatedBackup.capture(player, sophisticated);
                if (!records.isEmpty()) {
                    meta.put(BagSophisticatedBackup.KEY, records);
                    if (saveTapes) BagTapeBackup.collectReferences(records, tapes);
                }
            }
        }
        List<BagTapeBackup.Snapshot> snapshots;
        try {
            snapshots = BagTapeBackup.prepare(tapes);
        } catch (BagTapeBackup.UnsupportedCheckpoint failure) {
            snapshots = List.of();
            meta.putInt(BagTapeBackup.OMITTED, tapes.size());
            com.adventurersbag.AdventurersBagMod.LOGGER.warn("Bag {} export omits {} Ender Drives tape snapshots", id, tapes.size(), failure);
        }
        if (!snapshots.isEmpty()) meta.putInt(BagTapeBackup.FORMAT, BagTapeBackup.SNAPSHOT_FORMAT);
        var dir = Files.createDirectories(folder(server));
        var temp = Files.createTempFile(dir, ".export-", ".tmp");
        var target = dir.resolve(id + "-" + System.currentTimeMillis() + ".zip");
        try {
            try (var zip = new ZipOutputStream(Files.newOutputStream(temp))) {
                zip.putNextEntry(new ZipEntry("bag.nbt"));
                var bytes = new ByteArrayOutputStream();
                NbtIo.writeCompressed(meta, bytes);
                if (bytes.size() > 32L * 1024 * 1024) throw new IOException("Bag backup metadata exceeds 32 MiB.");
                bytes.writeTo(zip);
                zip.closeEntry();
                if (dimensionId != null) {
                    Path root = dimensionRoot;
                    try (var files = Files.walk(root)) {
                        for (var file : files.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)).toList()) {
                            zip.putNextEntry(new ZipEntry("dimension/" + root.relativize(file).toString().replace('\\', '/')));
                            Files.copy(file, zip);
                            zip.closeEntry();
                        }
                    }
                }
                BagTapeBackup.write(zip, snapshots);
            }
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temp);
        }
        if (meta.contains(BagTapeBackup.OMITTED)) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                    "Bag exported with tape items only. Ender Drives could not export their contents. "
                            + "Keep the original world or its tape data."));
        }
        return target;
    }

    public static String tapeBackupWarning(CompoundTag metadata) {
        int omitted = metadata.getInt(BagTapeBackup.OMITTED);
        return omitted > 0 ? "\nThis backup contains " + omitted + " tape item(s) without their contents." : "";
    }

    public static List<Path> list(MinecraftServer server) throws IOException {
        try (var files = Files.list(Files.createDirectories(folder(server)))) {
            return files.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                    && path.getFileName().toString().endsWith(".zip")).sorted().toList();
        }
    }

    public static CompoundTag metadata(ZipFile zip) throws IOException {
        var entry = zip.getEntry("bag.nbt");
        if (entry == null || entry.getSize() < 0 || entry.getSize() > 32L * 1024 * 1024)
            throw new IOException("Invalid backup metadata.");
        try (var input = zip.getInputStream(entry)) {
            var meta = NbtIo.readCompressed(input, NbtAccounter.create(64L * 1024 * 1024));
            if (meta.getInt("Format") != 1) throw new IOException("Unsupported backup format.");
            return meta;
        }
    }

    public static List<String> missingMods(MinecraftServer server, ZipFile zip, CompoundTag meta) throws IOException {
        var missing = BagBackupContents.namespaces(zip, meta);
        missing.remove("minecraft");
        missing.removeIf(net.neoforged.fml.ModList.get()::isLoaded);
        if (!missing.isEmpty()) {
            // Some mods and datapacks register data under a namespace other than their mod ID.
            server.registryAccess().registries().forEach(entry ->
                    entry.value().keySet().forEach(id -> missing.remove(id.getNamespace())));
        }
        return List.copyOf(missing);
    }

    public static String restorePriceLabel(MinecraftServer server, CompoundTag metadata) {
        var price = BagRefundData.get(server).restorePrice(UUID.fromString(metadata.getCompound("Bag").getString("BagId")));
        return price == null ? "\nRestore for free." : "\nSold in this world. Restore for " + price.label() + ".";
    }

    public static UUID importBag(ServerPlayer player, Path file, boolean anyway, boolean overwriteTapes) throws IOException {
        if (!player.hasPermissions(2)) throw new IOException("Operator permission required.");
        var server = player.getServer();
        int slot = player.getInventory().getFreeSlot();
        if (slot < 0) throw new IOException("Make room in your inventory first.");
        var id = UUID.randomUUID();
        try (var zip = new ZipFile(file.toFile())) {
            var meta = metadata(zip);
            if (!meta.getString("GameVersion").equals(net.minecraft.SharedConstants.getCurrentVersion().getName()))
                throw new IOException("This backup uses a different Minecraft version.");
            if (!anyway && !missingMods(server, zip, meta).isEmpty()) throw new IOException("Review the missing mods before importing.");
            var previous = BagRecordSerializer.load(meta.getCompound("Bag"), server.registryAccess());
            var refunds = BagRefundData.get(server);
            var restorePrice = refunds.restorePrice(previous.getBagId());
            boolean repay = restorePrice != null;
            if (refunds.hasActiveCopy(previous.getBagId())
                    || BagWorldDataManager.get().getRecord(previous.getBagId()) != null)
                throw new IOException("This bag already exists in this world.");
            var cost = repay ? List.of(restorePrice) : List.<com.adventurersbag.menu.BagShopPrices.Price>of();
            if (repay && !com.adventurersbag.menu.BagShopPrices.canPay(player, cost))
                throw new IOException("Restoring this sold bag costs " + restorePrice.label() + ".");
            var dimensionId = previous.getDimensionId() == null ? null : BagDimensions.idFor(id);
            var record = BagRecordSerializer.reidentify(previous, id, player.getUUID(), dimensionId);
            var extras = BagExtrasData.forServer(server);
            var crafting = BagCraftingData.get(server);
            Path target = dimensionId == null ? null : dimension(server, dimensionId).toAbsolutePath().normalize();
            var database = BagWorldDataManager.get();
            if (!database.canAcquireBag(player.getUUID())) {
                throw new IOException(com.adventurersbag.data.BagWorldData.bagLimitMessage());
            }
            boolean registered = false;
            boolean createdTarget = false;
            boolean committed = false;
            try (var sophisticated = BagSophisticatedBackup.restore(player, zip, meta);
                 var tapes = BagTapeBackup.restore(zip, meta, overwriteTapes)) {
                extras.restoreBackup(id, meta.getCompound("Extras"), server.registryAccess());
                crafting.restoreBackup(id, meta.getCompound("Crafting"), server.registryAccess());
                if (target != null) {
                    Files.createDirectories(target.getParent());
                    Files.createDirectory(target);
                    createdTarget = true;
                    long remaining = 2L * 1024 * 1024 * 1024;
                    var entries = zip.entries();
                    while (entries.hasMoreElements()) {
                        var entry = entries.nextElement();
                        if (!entry.getName().startsWith("dimension/") || entry.isDirectory()) continue;
                        String relative = entry.getName().substring("dimension/".length());
                        Path output = target.resolve(relative).normalize();
                        if (!output.startsWith(target) || entry.getSize() < 0 || entry.getSize() > remaining)
                            throw new IOException("Invalid dimension archive entry.");
                        remaining -= entry.getSize();
                        Files.createDirectories(output.getParent());
                        try (var input = zip.getInputStream(entry);
                             var out = Files.newOutputStream(output, StandardOpenOption.CREATE_NEW)) {
                            byte[] buffer = new byte[32768];
                            long written = 0;
                            for (int n; (n = input.read(buffer)) != -1;) {
                                written += n;
                                if (written > entry.getSize()) throw new IOException("Invalid archive entry size.");
                                out.write(buffer, 0, n);
                            }
                            if (written != entry.getSize()) throw new IOException("Incomplete archive entry.");
                        }
                    }
                }
                if (!database.registerBag(record)) throw new IOException("Could not register the imported bag.");
                registered = true;
                if (dimensionId != null && !BagDimensions.ensureLoaded(server, dimensionId))
                    throw new IOException("Could not load the imported dimension.");
                var stack = BagItem.create(record);
                int rgb = extras.bagColor(id);
                if (rgb >= 0) stack.set(net.minecraft.core.component.DataComponents.DYED_COLOR,
                        new net.minecraft.world.item.component.DyedItemColor(rgb, true));
                if (repay) {
                    com.adventurersbag.menu.BagShopPrices.pay(player, cost);
                    refunds.restoredWithPayment(previous.getBagId(), id);
                } else refunds.importedForFree(previous.getBagId(), id);
                player.getInventory().setItem(slot, stack);
                player.getInventory().setChanged();
                player.inventoryMenu.broadcastFullState();
                tapes.commit();
                sophisticated.commit();
                committed = true;
            } finally {
                if (!committed) {
                    if (registered) database.removeBag(id);
                    extras.removeBag(id);
                    crafting.removeBag(id);
                    if (createdTarget && Files.exists(target)) try (var files = Files.walk(target)) {
                        for (var path : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
                    }
                }
            }
        }
        return id;
    }
}
