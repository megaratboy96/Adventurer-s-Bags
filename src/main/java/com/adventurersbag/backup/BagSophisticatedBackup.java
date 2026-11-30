package com.adventurersbag.backup;

import java.io.IOException;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipFile;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.fml.ModList;

final class BagSophisticatedBackup implements AutoCloseable {
    static final String KEY = "SophisticatedRecords";
    private static final String BACKPACKS = "Backpacks";
    private static final String GROUPS = "LinkedGroups";
    private static final String BACKPACK_STORAGE = "net.p3pp3rf1y.sophisticatedbackpacks.backpack.BackpackStorage";
    private static final String CORE_STORAGE = "net.p3pp3rf1y.sophisticatedcore.linkedstorage.LinkedStorageGroupsSavedData";

    static final class References {
        final Set<UUID> backpacks = new HashSet<>();
        final Map<UUID, Set<UUID>> groups = new HashMap<>();

        void scan(CompoundTag root) {
            var pending = new ArrayDeque<Tag>();
            pending.add(root);
            while (!pending.isEmpty()) {
                var node = pending.removeLast();
                if (node instanceof CompoundTag compound) {
                    var id = compound.getString("id");
                    var components = compound.getCompound("components");
                    if (id.startsWith("sophisticatedbackpacks:") && id.endsWith("backpack")
                            && components.hasUUID("sophisticatedcore:storage_uuid"))
                        backpacks.add(components.getUUID("sophisticatedcore:storage_uuid"));
                    addLink(components.getCompound("sophisticatedcore:linked_storage_endpoint"), "group_id", "endpoint_id");
                    if (id.startsWith("sophisticatedstorage:"))
                        addLink(compound.getCompound("linkedStorageEndpoint"), "groupId", "endpointId");
                    for (String key : compound.getAllKeys()) pending.add(compound.get(key));
                } else if (node instanceof ListTag list) {
                    pending.addAll(list);
                }
            }
        }

        private void addLink(CompoundTag link, String group, String endpoint) {
            if (link.hasUUID(group) && link.hasUUID(endpoint))
                groups.computeIfAbsent(link.getUUID(group), ignored -> new HashSet<>()).add(link.getUUID(endpoint));
        }
    }

    private interface Undo { void run() throws IOException; }
    private final ArrayList<Undo> undo = new ArrayList<>();
    private boolean committed;

    private BagSophisticatedBackup() {}

    static boolean available() {
        return ModList.get().isLoaded("sophisticatedbackpacks") || ModList.get().isLoaded("sophisticatedcore");
    }

    static CompoundTag capture(ServerPlayer player, References references) throws IOException {
        var level = player.getServer().overworld();
        var backpacks = new ListTag();
        var groups = new ListTag();
        var visitedBackpacks = new HashSet<UUID>();
        var visitedGroups = new HashSet<UUID>();
        Object backpackData = null;
        Map<UUID, CompoundTag> allGroups = null;
        boolean changed;
        do {
            changed = false;
            for (var id : Set.copyOf(references.backpacks)) {
                if (!visitedBackpacks.add(id) || !ModList.get().isLoaded("sophisticatedbackpacks")) continue;
                if (backpackData == null) backpackData = database(BACKPACK_STORAGE, level);
                var contents = (Optional<?>) call(backpackData, "getBackpackContents", new Class<?>[]{UUID.class}, id);
                if (contents.orElse(null) instanceof CompoundTag record) {
                    var entry = new CompoundTag();
                    entry.putUUID("id", id);
                    entry.put("contents", record.copy());
                    backpacks.add(entry);
                    references.scan(record);
                    changed = true;
                }
            }
            if (!references.groups.isEmpty() && ModList.get().isLoaded("sophisticatedcore")) {
                if (allGroups == null) allGroups = linkedGroups(level);
                for (var id : Set.copyOf(references.groups.keySet())) {
                    var record = allGroups.get(id);
                    if (visitedGroups.contains(id) || record == null || !record.hasUUID("owner_id")
                            || !player.getUUID().equals(record.getUUID("owner_id"))
                            || !hasPrimary(record, references.groups.get(id))) continue;
                    visitedGroups.add(id);
                    groups.add(record.copy());
                    references.scan(record.getCompound("contents"));
                    references.scan(record.getCompound("virtual_carrier"));
                    changed = true;
                }
            }
        } while (changed);
        for (Tag tag : groups) {
            var group = (CompoundTag) tag;
            var endpoints = references.groups.get(group.getUUID("id"));
            group.getList("endpoints", Tag.TAG_COMPOUND).removeIf(endpoint ->
                    !endpoints.contains(((CompoundTag) endpoint).getUUID("id")));
        }
        var result = new CompoundTag();
        if (!backpacks.isEmpty()) result.put(BACKPACKS, backpacks);
        if (!groups.isEmpty()) result.put(GROUPS, groups);
        return result;
    }

    private static boolean hasPrimary(CompoundTag group, Set<UUID> endpoints) {
        return endpoints != null && group.hasUUID("primary_endpoint_id")
                && endpoints.contains(group.getUUID("primary_endpoint_id"));
    }

    private static Map<UUID, CompoundTag> linkedGroups(ServerLevel level) throws IOException {
        try {
            var data = (SavedData) database(CORE_STORAGE, level);
            return records(data.save(new CompoundTag(), level.registryAccess()).getList("groups", Tag.TAG_COMPOUND));
        } catch (IOException failure) {
            // Versions before linked storage have no groups to capture.
            if (failure.getCause() instanceof ClassNotFoundException) return Map.of();
            throw failure;
        }
    }

    private static Map<UUID, CompoundTag> records(ListTag tags) throws IOException {
        var result = new HashMap<UUID, CompoundTag>();
        for (var entry : tags) {
            var record = (CompoundTag) entry;
            if (!record.hasUUID("id") || result.putIfAbsent(record.getUUID("id"), record) != null)
                throw new IOException("Invalid Sophisticated record in backup.");
        }
        return result;
    }

    static BagSophisticatedBackup restore(ServerPlayer player, ZipFile zip, CompoundTag metadata) throws IOException {
        var restore = new BagSophisticatedBackup();
        try {
            restore.install(player, zip, metadata);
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

    private void install(ServerPlayer player, ZipFile zip, CompoundTag metadata) throws IOException {
        var saved = metadata.getCompound(KEY);
        if (saved.isEmpty()) return;
        var backpacks = records(saved.getList(BACKPACKS, Tag.TAG_COMPOUND));
        var groups = records(saved.getList(GROUPS, Tag.TAG_COMPOUND));
        var references = new References();
        BagBackupContents.scan(zip, metadata, references::scan);
        var matchedBackpacks = new HashSet<UUID>();
        var matchedGroups = new HashSet<UUID>();
        boolean changed;
        do {
            int before = matchedBackpacks.size() + matchedGroups.size();
            for (var entry : backpacks.entrySet())
                if (references.backpacks.contains(entry.getKey()) && matchedBackpacks.add(entry.getKey()))
                    references.scan(entry.getValue().getCompound("contents"));
            for (var entry : groups.entrySet())
                if (hasPrimary(entry.getValue(), references.groups.get(entry.getKey())) && matchedGroups.add(entry.getKey())) {
                    references.scan(entry.getValue().getCompound("contents"));
                    references.scan(entry.getValue().getCompound("virtual_carrier"));
                }
            changed = before != matchedBackpacks.size() + matchedGroups.size();
        } while (changed);
        if (matchedBackpacks.size() != backpacks.size() || matchedGroups.size() != groups.size())
            throw new IOException("Some Sophisticated records do not belong to this bag.");

        var level = player.getServer().overworld();
        if (!backpacks.isEmpty()) {
            var storage = database(BACKPACK_STORAGE, level);
            for (var entry : backpacks.entrySet()) {
                var id = entry.getKey();
                var current = (Optional<?>) call(storage, "getBackpackContents", new Class<?>[]{UUID.class}, id);
                if (current.isPresent()) continue;
                call(storage, "setBackpackContents", new Class<?>[]{UUID.class, CompoundTag.class},
                        id, entry.getValue().getCompound("contents").copy());
                undo.add(() -> call(storage, "removeBackpackContents", new Class<?>[]{UUID.class}, id));
            }
        }
        if (!groups.isEmpty()) {
            var storage = (SavedData) database(CORE_STORAGE, level);
            var existing = linkedGroups(level);
            for (var entry : groups.entrySet()) {
                var id = entry.getKey();
                if (existing.containsKey(id)) {
                    var current = existing.get(id);
                    if (!current.hasUUID("owner_id") || !player.getUUID().equals(current.getUUID("owner_id")))
                        throw new IOException("Linked storage group " + id + " already belongs to another player.");
                    continue;
                }
                var record = entry.getValue().copy();
                record.putUUID("owner_id", player.getUUID());
                var endpoints = references.groups.get(id);
                record.getList("endpoints", Tag.TAG_COMPOUND).removeIf(endpoint ->
                        !endpoints.contains(((CompoundTag) endpoint).getUUID("id")));
                var payload = new CompoundTag();
                var list = new ListTag();
                list.add(record);
                payload.put("groups", list);
                var decoded = invoke(storage.getClass(), null, "load",
                        new Class<?>[]{CompoundTag.class, HolderLookup.Provider.class}, payload, level.registryAccess());
                var group = ((Optional<?>) invoke(storage.getClass(), decoded, "findGroup", new Class<?>[]{UUID.class}, id))
                        .orElseThrow(() -> new IOException("Sophisticated Core could not read linked storage group " + id + "."));
                invoke(storage.getClass(), storage, "addGroup", new Class<?>[]{group.getClass()}, group);
                storage.setDirty();
                undo.add(() -> {
                    invoke(storage.getClass(), storage, "removeGroup", new Class<?>[]{UUID.class}, id);
                    storage.setDirty();
                });
            }
        }
    }

    private static Object database(String type, ServerLevel level) throws IOException {
        try {
            return invoke(Class.forName(type), null, "get", new Class<?>[]{ServerLevel.class}, level);
        } catch (ClassNotFoundException | LinkageError failure) {
            throw new IOException("Install a compatible Sophisticated mod to read its storage records.", failure);
        }
    }

    private static Object call(Object target, String name, Class<?>[] parameters, Object... arguments) throws IOException {
        return invoke(target.getClass(), target, name, parameters, arguments);
    }

    private static Object invoke(Class<?> type, Object target, String name, Class<?>[] parameters, Object... arguments)
            throws IOException {
        try {
            Method method = type.getDeclaredMethod(name, parameters);
            if (!method.canAccess(target) && !method.trySetAccessible())
                throw new IOException("Sophisticated storage record access is unavailable.");
            return method.invoke(target, arguments);
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new IOException("This Sophisticated version could not " + name + " a storage record.", failure);
        }
    }

    void commit() { committed = true; }

    @Override public void close() throws IOException {
        if (committed) return;
        IOException failure = null;
        for (var action : undo.reversed()) {
            try {
                action.run();
            } catch (IOException error) {
                if (failure == null) failure = error;
                else failure.addSuppressed(error);
            }
        }
        if (failure != null) throw failure;
    }
}
