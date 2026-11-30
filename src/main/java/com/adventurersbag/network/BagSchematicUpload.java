package com.adventurersbag.network;

import com.adventurersbag.AdventurersBagMod;
import com.adventurersbag.config.BagConfigFiles;
import net.minecraft.world.level.storage.LevelResource;
import com.adventurersbag.menu.BagExpansionPlannerMenu;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.ArrayList;
import java.util.List;

/**
 * Client-to-server Create schematic transfer. This is intentionally independent
 * of Create; any compatible vanilla structure NBT can be sent from schematics/.
 * Uploads are validated and scoped to the bag owner. Server config controls
 * full-NBT preservation, which is enabled by default for modded machinery.
 */
public final class BagSchematicUpload {
    public static final int CHUNK_BYTES = 16 * 1024;
    public static final int MAX_BYTES = 4 * 1024 * 1024;
    public static final int MAX_CHUNKS = (MAX_BYTES + CHUNK_BYTES - 1) / CHUNK_BYTES;
    private static final Map<UUID, Transfer> TRANSFERS = new HashMap<>();
    private static final Map<UUID, Prepared> PREPARED = new HashMap<>();
    private static final Map<UUID, Prepared> LAST_NEW_UPLOAD = new HashMap<>();
    private static final Map<UUID, java.util.List<Prepared>> LIBRARIES = new HashMap<>();
    private static final int MAX_LIBRARY_ENTRIES = 100;

    private BagSchematicUpload() { }

    /** Fresh identity per upload; never derive an entry ID from file contents. */
    static ResourceLocation newUploadId(UUID owner) {
        return ResourceLocation.fromNamespaceAndPath("adventurersbag",
                "uploads/" + owner.toString().replace("-", "") + "/"
                        + UUID.randomUUID().toString().replace("-", ""));
    }

    public record Prepared(ResourceLocation id, int anchor, int height, String name) { }

    /** Client-visible snapshot. Names are metadata only; no structure NBT is sent. */
    public record LibraryEntry(String id, String name, int anchor, int height, boolean active) { }

    public record LibrarySnapshot(List<LibraryEntry> entries) implements CustomPacketPayload {
        public static final Type<LibrarySnapshot> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag", "schematic_library"));
        public static final StreamCodec<RegistryFriendlyByteBuf, LibrarySnapshot> CODEC = StreamCodec.of(
                (buf, message) -> {
                    buf.writeVarInt(message.entries.size());
                    for (LibraryEntry entry : message.entries) {
                        buf.writeUtf(entry.id, 160);
                        buf.writeUtf(entry.name, 80);
                        buf.writeVarInt(entry.anchor);
                        buf.writeVarInt(entry.height);
                        buf.writeBoolean(entry.active);
                    }
                },
                buf -> {
                    int count = buf.readVarInt();
                    if (count < 0 || count > MAX_LIBRARY_ENTRIES) throw new IllegalArgumentException("Invalid library count");
                    List<LibraryEntry> result = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) result.add(new LibraryEntry(
                            buf.readUtf(160), buf.readUtf(80), buf.readVarInt(), buf.readVarInt(), buf.readBoolean()));
                    return new LibrarySnapshot(List.copyOf(result));
                });
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Commands are server-validated; clients cannot choose an arbitrary structure path. */
    public record LibraryAction(int action, String id, String name) implements CustomPacketPayload {
        public static final int LIST = 0, ACTIVATE = 1, RENAME = 2, DELETE = 3, REPLACE = 4;
        public static final Type<LibraryAction> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag", "schematic_library_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, LibraryAction> CODEC = StreamCodec.of(
                (buf, message) -> { buf.writeVarInt(message.action); buf.writeUtf(message.id, 160); buf.writeUtf(message.name, 80); },
                buf -> new LibraryAction(buf.readVarInt(), buf.readUtf(160), buf.readUtf(80)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Only the client reads this snapshot, and never as authority for builds. */
    public static final class ClientLibrary {
        private static List<LibraryEntry> entries = List.of();
        private ClientLibrary() { }
        public static List<LibraryEntry> entries() { return entries; }
        private static void receive(LibrarySnapshot packet, IPayloadContext context) { entries = packet.entries; }
    }

    private static final class Transfer {
        final String name;
        final int anchor, total;
        final String replaceId;
        final byte[][] pieces;
        int next, bytes;
        Transfer(String name, int anchor, int total, String replaceId) {
            this.name = name; this.anchor = anchor; this.total = total; this.replaceId = replaceId;
            this.pieces = new byte[total][];
        }
    }

    public record Part(String name, int anchor, int index, int total, String replaceId, byte[] content) implements CustomPacketPayload {
        public static final Type<Part> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag", "schematic_part"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Part> CODEC = StreamCodec.of(
                (buf, part) -> {
                    buf.writeUtf(part.name, 96);
                    buf.writeVarInt(part.anchor);
                    buf.writeVarInt(part.index);
                    buf.writeVarInt(part.total);
                    buf.writeUtf(part.replaceId, 160);
                    buf.writeByteArray(part.content);
                },
                buf -> new Part(buf.readUtf(96), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readUtf(160), buf.readByteArray(CHUNK_BYTES))
        );
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public static void register(IEventBus modBus) {
        modBus.addListener(BagSchematicUpload::registerPackets);
    }

    private static void registerPackets(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar(com.adventurersbag.treasure.TreasureTransport.MANUAL_TRANSFERS_ENABLED
                ? "29" : "29-family");
        BagUiPackets.register(registrar);
        BagAccessPackets.register(registrar);
        BagBackupPackets.register(registrar);
        registrar.playToServer(Part.TYPE, Part.CODEC, BagSchematicUpload::receive);
        registrar.playToServer(LibraryAction.TYPE, LibraryAction.CODEC, BagSchematicUpload::receiveLibraryAction);
        registrar.playToClient(LibrarySnapshot.TYPE, LibrarySnapshot.CODEC, ClientLibrary::receive);
    }

    public static Prepared prepared(ServerPlayer player) { return PREPARED.get(player.getUUID()); }

    /** Restore a player's saved private library when opening the planner after a restart. */
    public static void restoreLibrary(ServerPlayer player, BagExpansionPlannerMenu menu) {
        PREPARED.remove(player.getUUID());
        java.util.List<Prepared> library = readLibrary(player);
        LIBRARIES.put(player.getUUID(), library);
        if (library.isEmpty()) { PREPARED.remove(player.getUUID()); menu.setUploadState(0); sendLibrary(player); return; }
        Prepared last = library.get(library.size() - 1);
        // The structure manager loads generated structure files from disk when requested.
        if (player.serverLevel().getStructureManager().get(last.id()).isPresent()) {
            PREPARED.put(player.getUUID(), last);
            menu.setUploadState(1);
            player.sendSystemMessage(Component.literal("Restored " + library.size()
                    + " personal schematic(s). Active: " + last.name()));
        }
        sendLibrary(player);
    }

    private static Path libraryPath(ServerPlayer player) {
        return player.server.getWorldPath(LevelResource.ROOT).resolve("data")
                .resolve("adventurersbag-schematic-library")
                .resolve(player.getUUID().toString() + ".nbt");
    }

    private static java.util.List<Prepared> readLibrary(ServerPlayer player) {
        Path file = libraryPath(player);
        if (!Files.isRegularFile(file)) return new java.util.ArrayList<>();
        java.util.List<Prepared> found = new java.util.ArrayList<>();
        try (var input = Files.newInputStream(file)) {
            CompoundTag root = NbtIo.readCompressed(input, NbtAccounter.create(1024 * 1024L));
            ListTag list = root.getList("Templates", 10);
            for (int i = 0; i < list.size() && i < MAX_LIBRARY_ENTRIES; i++) {
                CompoundTag tag = list.getCompound(i);
                ResourceLocation id = ResourceLocation.tryParse(tag.getString("Id"));
                if (id != null && id.getNamespace().equals("adventurersbag")
                        && id.getPath().startsWith("uploads/" + player.getUUID().toString().replace("-", "") + "/")) {
                    String name = tag.getString("Name");
                    if (name.toLowerCase(java.util.Locale.ROOT).endsWith(".nbt")) name = replacementDisplayName(name);
                    found.add(new Prepared(id, tag.getInt("Anchor"), tag.getInt("Height"), name));
                }
            }
        } catch (Exception e) {
            AdventurersBagMod.LOGGER.debug("Could not restore schematic library for {}", player.getUUID(), e);
        }
        return found;
    }

    private static void saveLibrary(ServerPlayer player, Prepared entry) throws java.io.IOException {
        java.util.List<Prepared> list = readLibrary(player);
        list.removeIf(old -> old.id().equals(entry.id()));
        list.add(entry);
        writeLibrary(player, list);
    }

    private static void writeLibrary(ServerPlayer player, java.util.List<Prepared> list) throws java.io.IOException {
        if (list.size() > MAX_LIBRARY_ENTRIES) list = new ArrayList<>(list.subList(list.size() - MAX_LIBRARY_ENTRIES, list.size()));
        CompoundTag root = new CompoundTag();
        ListTag entries = new ListTag();
        for (Prepared item : list) {
            CompoundTag tag = new CompoundTag();
            tag.putString("Id", item.id().toString());
            tag.putString("Name", item.name());
            tag.putInt("Anchor", item.anchor());
            tag.putInt("Height", item.height());
            entries.add(tag);
        }
        root.put("Templates", entries);
        Path path = libraryPath(player);
        Files.createDirectories(path.getParent());
        Path temp = path.resolveSibling(path.getFileName() + ".tmp");
        try (var out = Files.newOutputStream(temp)) { NbtIo.writeCompressed(root, out); }
        try { Files.move(temp, path, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING); }
        catch (java.nio.file.AtomicMoveNotSupportedException e) {
            Files.move(temp, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        LIBRARIES.put(player.getUUID(), list);
    }


    /** Replacing a template adopts the newly uploaded file's label. */
    public static String replacementDisplayName(String uploadedFilename) {
        String words = uploadedFilename.replaceFirst("(?i)\\.nbt$", "")
                .replaceFirst("(?i)^ab[_ .-]+", "").replaceAll("[_ .-]+", " ").strip();
        if (words.isEmpty()) return "Custom Room";
        return java.util.Arrays.stream(words.split(" "))
                .map(word -> Character.toUpperCase(word.charAt(0)) + word.substring(1))
                .collect(java.util.stream.Collectors.joining(" "));
    }

    private static void sendLibrary(ServerPlayer player) {
        List<LibraryEntry> output = new ArrayList<>();
        Prepared active = PREPARED.get(player.getUUID());
        for (Prepared template : readLibrary(player)) {
            output.add(new LibraryEntry(template.id.toString(), template.name, template.anchor,
                    template.height, active != null && active.id.equals(template.id)));
        }
        PacketDistributor.sendToPlayer(player, new LibrarySnapshot(List.copyOf(output)));
    }

    private static void receiveLibraryAction(LibraryAction request, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) return;
        if (!(player.containerMenu instanceof BagExpansionPlannerMenu menu) || !menu.stillValid(player)) return;
        if (request.action == LibraryAction.LIST) { sendLibrary(player); return; }
        List<Prepared> list = readLibrary(player);
        Prepared target = null;
        for (Prepared item : list) {
            if (item.id.toString().equals(request.id)) { target = item; break; }
        }
        if (target == null) { player.sendSystemMessage(Component.literal("Saved room not found in your library.")); sendLibrary(player); return; }
        try {
            switch (request.action) {
                case LibraryAction.ACTIVATE -> {
                    if (player.serverLevel().getStructureManager().get(target.id).isEmpty()) {
                        player.sendSystemMessage(Component.literal("Saved template file is missing; cannot activate."));
                        break;
                    }
                    PREPARED.put(player.getUUID(), target);
                    menu.setUploadState(1);
                    player.sendSystemMessage(Component.literal("Selected saved room: " + target.name));
                }
                case LibraryAction.RENAME -> {
                    String title = request.name.strip();
                    if (title.isEmpty() || title.length() > 64 || title.chars().anyMatch(c -> Character.isISOControl(c))) {
                        player.sendSystemMessage(Component.literal("Room name must be 1-64 printable characters."));
                        break;
                    }
                    Prepared renamed = new Prepared(target.id, target.anchor, target.height, title);
                    list.set(list.indexOf(target), renamed);
                    writeLibrary(player, list);
                    if (PREPARED.get(player.getUUID()) != null && PREPARED.get(player.getUUID()).id.equals(target.id))
                        PREPARED.put(player.getUUID(), renamed);
                    player.sendSystemMessage(Component.literal("Renamed saved room to " + title));
                }
                case LibraryAction.DELETE -> {
                    list.remove(target);
                    writeLibrary(player, list);
                    if (PREPARED.get(player.getUUID()) != null && PREPARED.get(player.getUUID()).id.equals(target.id)) {
                        PREPARED.remove(player.getUUID()); menu.setUploadState(0);
                    }
                    player.sendSystemMessage(Component.literal("Removed '" + target.name + "' from your saved library. Existing built rooms are untouched."));
                }
                case LibraryAction.REPLACE -> {
                    // Replacement is allowed only as an explicitly targeted upload
                    // (Part.replaceId). Never silently replace from the last upload.
                    player.sendSystemMessage(Component.literal(
                            "To replace: Saved -> Replace... -> choose local file -> Preview -> Replace Now."));
                }
                default -> player.sendSystemMessage(Component.literal("Invalid library action."));
            }
        } catch (java.io.IOException e) {
            AdventurersBagMod.LOGGER.debug("Could not modify personal schematic library", e);
            player.sendSystemMessage(Component.literal("Could not save library changes; check server log."));
        }
        sendLibrary(player);
    }


    public static void clearPrepared(ServerPlayer player) {
        PREPARED.remove(player.getUUID());
        if (player.containerMenu instanceof BagExpansionPlannerMenu menu) menu.setUploadState(0);
    }

    private static void reject(ServerPlayer player, String reason) {
        TRANSFERS.remove(player.getUUID());
        PREPARED.remove(player.getUUID());
        if (player.containerMenu instanceof BagExpansionPlannerMenu menu) menu.setUploadState(2);
        player.sendSystemMessage(Component.literal("Schematic rejected: " + reason));
        BagUiPackets.sendError(player,"Schematic rejected: " + reason);
    }

    private static void receive(Part part, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) return;
        if (!(player.containerMenu instanceof BagExpansionPlannerMenu menu) || !menu.stillValid(player)
                || (!BagConfigFiles.ALLOW_PLAYER_UPLOADS.get()
                    || (BagConfigFiles.REQUIRE_ADMIN_APPROVAL.get() && !player.hasPermissions(2)))) {
            reject(player, "Personal uploads are disabled by server configuration or require admin approval.");
            return;
        }
        if (!part.name.matches("[A-Za-z0-9_ .-]{1,80}\\.nbt") || part.anchor < 0 || part.anchor > 63
                || part.total < 1 || part.total > MAX_CHUNKS || part.index < 0 || part.index >= part.total
                || part.content.length == 0 || part.content.length > CHUNK_BYTES) {
            reject(player, "Invalid file name, size, or anchor.");
            return;
        }
        UUID playerId = player.getUUID();
        if (part.index == 0) {
            TRANSFERS.put(playerId, new Transfer(part.name, part.anchor, part.total, part.replaceId));
            PREPARED.remove(playerId);
            menu.setUploadState(3);
        }
        Transfer transfer = TRANSFERS.get(playerId);
        if (transfer == null || transfer.next != part.index || transfer.total != part.total
                || !transfer.name.equals(part.name) || !transfer.replaceId.equals(part.replaceId) || transfer.anchor != part.anchor
                || transfer.bytes + part.content.length > BagConfigFiles.MAX_FILE_SIZE_MB.get() * 1024 * 1024) {
            reject(player, "Out-of-order or oversized upload.");
            return;
        }
        transfer.pieces[part.index] = part.content;
        transfer.bytes += part.content.length;
        transfer.next++;
        if (transfer.next != transfer.total) return;
        TRANSFERS.remove(playerId);
        try {
            byte[] all = new byte[transfer.bytes];
            int pos = 0;
            for (byte[] piece : transfer.pieces) {
                System.arraycopy(piece, 0, all, pos, piece.length);
                pos += piece.length;
            }
            CompoundTag root = NbtIo.readCompressed(new ByteArrayInputStream(all), NbtAccounter.create(8 * 1024 * 1024L));
            if (!root.contains("size", 9) || !root.contains("palette", 9) || !root.contains("blocks", 9))
                throw new IllegalArgumentException("Not a vanilla/Create structure NBT");
            ListTag sizeTag = root.getList("size", 3);
            int[] size = new int[sizeTag.size()];
            for (int i = 0; i < size.length; i++) size[i] = sizeTag.getInt(i);
            if (size.length != 3 || size[0] != 16 || size[2] != 16 || size[1] < 1 || size[1] > BagConfigFiles.MAX_HEIGHT.get()
                    || transfer.anchor >= size[1] || 64 - transfer.anchor < 32)
                throw new IllegalArgumentException("Expected 16x1.." + BagConfigFiles.MAX_HEIGHT.get() + "x16; floor anchor must keep base Y >= 32");
            ListTag palette = root.getList("palette", 10);
            if (palette.isEmpty() || palette.size() > 1024) throw new IllegalArgumentException("Invalid block palette");
            for (int i = 0; i < palette.size(); i++) {
                String block = palette.getCompound(i).getString("Name");
                if (block.isBlank() || block.contains("command_block") || block.equals("minecraft:structure_block")
                        || block.equals("minecraft:jigsaw") || block.equals("minecraft:barrier")
                        || block.equals("minecraft:bedrock") || block.equals("minecraft:end_portal"))
                    throw new IllegalArgumentException("Forbidden block: " + block);
                ResourceLocation blockId = ResourceLocation.tryParse(block);
                if (blockId == null || !BuiltInRegistries.BLOCK.containsKey(blockId))
                    throw new IllegalArgumentException("Missing server block: " + block);
            }
            // Validate resources and initialize detached, fresh machine data before saving.
            ListTag blocks = root.getList("blocks", 10);
            if (blocks.size() > 16 * 16 * BagConfigFiles.MAX_HEIGHT.get()) throw new IllegalArgumentException("Too many blocks");
            ListTag entities = root.getList("entities", 10);
            if (entities.size() > 128) throw new IllegalArgumentException("Too many saved entities");
            if (!BagConfigFiles.ALLOW_ENTITIES.get() && !entities.isEmpty())
                throw new IllegalArgumentException("Entity imports disabled by server configuration");
            com.adventurersbag.rooms.TemplateResourcePolicy.sanitize(player.serverLevel(),root,true);
            for (int i = 0; i < entities.size(); i++) {
                CompoundTag entity = entities.getCompound(i).getCompound("nbt");
                String type = entity.getString("id");
                if (!type.equals("minecraft:armor_stand") && !type.equals("minecraft:item_frame")
                        && !type.equals("minecraft:glow_item_frame") && !type.equals("minecraft:painting"))
                    throw new IllegalArgumentException("Unsupported saved entity: " + type);
                // Prevent duplicate UUID conflicts across independently placed rooms.
                entity.remove("UUID");
            }
            for (int i = 0; i < blocks.size(); i++) {
                CompoundTag entry = blocks.getCompound(i);
                if (entry.contains("nbt", 10)) {
                    CompoundTag nbt = entry.getCompound("nbt");
                    nbt.remove("x"); nbt.remove("y"); nbt.remove("z");
                    // Structure placement supplies destination coordinates.
                }
            }
            // Every upload is its own saved *version*. Content-based IDs caused
            // renamed rooms to be overwritten by a later upload of identical NBT.
            // A new ID also ensures that old generated structures / cached templates
            // are not silently altered when a saved library entry is replaced.
            ResourceLocation id = newUploadId(playerId);
            if (transfer.replaceId.isBlank() && readLibrary(player).size() >= MAX_LIBRARY_ENTRIES)
                throw new IllegalArgumentException("Saved room library is full (100 rooms); delete an entry before uploading another");
            var manager = player.serverLevel().getStructureManager();
            StructureTemplate template = manager.getOrCreate(id);
            template.load(player.serverLevel().registryAccess().lookupOrThrow(Registries.BLOCK), root);
            if (template.getSize().getX() != 16 || template.getSize().getZ() != 16 || template.getSize().getY() != size[1])
                throw new IllegalArgumentException("Invalid template geometry after load");
            Path output = manager.createAndValidatePathToGeneratedStructure(id, ".nbt");
            Files.createDirectories(output.getParent());
            NbtIo.writeCompressed(root, output);
            Prepared saved;
            if (!transfer.replaceId.isBlank()) {
                List<Prepared> library = readLibrary(player);
                Prepared oldEntry = null;
                for (Prepared item : library) {
                    if (item.id.toString().equals(transfer.replaceId)) { oldEntry = item; break; }
                }
                if (oldEntry == null) throw new IllegalArgumentException("Replace target not in your personal library");
                saved = new Prepared(id, transfer.anchor, size[1], replacementDisplayName(transfer.name));
                library.remove(oldEntry);
                library.removeIf(item -> item.id.equals(id));
                library.add(saved);
                writeLibrary(player, library);
                player.sendSystemMessage(Component.literal("REPLACED saved room '" + oldEntry.name()
                        + "' with '" + saved.name() + "'. Saved name updated to the new file name; existing placed rooms are unchanged."));
            } else {
                saved = new Prepared(id, transfer.anchor, size[1], replacementDisplayName(transfer.name));
                saveLibrary(player, saved);
                player.sendSystemMessage(Component.literal("ADDED NEW saved room '" + transfer.name
                        + "' (separate entry, even when the file contents match another room)."));
            }
            PREPARED.put(playerId, saved);
            LAST_NEW_UPLOAD.put(playerId, saved);
            menu.setUploadState(1);
            sendLibrary(player);
            player.sendSystemMessage(Component.literal("Server accepted (16x" + size[1]
                    + "x16, main floor layer " + transfer.anchor + "). Ready to build."));
        } catch (Exception e) {
            AdventurersBagMod.LOGGER.debug("Rejected player schematic {}: {}", transfer.name, e.toString());
            reject(player, e.getMessage() == null ? "Invalid NBT" : e.getMessage());
        }
    }
}
