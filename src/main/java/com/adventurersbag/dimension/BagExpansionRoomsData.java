package com.adventurersbag.dimension;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Independent, per-dimension generation receipt for expansion rooms.
 * Never re-create a room once its receipt has been committed, even if its
 * blocks have subsequently been removed or rebuilt by the player.
 */
public final class BagExpansionRoomsData extends SavedData {
    public static final String STORAGE_ID = "adventurers_bag_expansion_rooms";
    private static final int VERSION = 1;
    public static final Factory<BagExpansionRoomsData> FACTORY =
            new Factory<>(BagExpansionRoomsData::new, BagExpansionRoomsData::load);

    private final Set<Long> generated = new java.util.LinkedHashSet<>();

    private final Map<Long, String> kinds = new HashMap<>();

    private final Map<Long, net.minecraft.resources.ResourceLocation> icons = new HashMap<>();

    public net.minecraft.resources.ResourceLocation icon(int x, int z) {
        return icons.get(key(x, z));
    }

    public void setIcon(int x, int z, net.minecraft.resources.ResourceLocation icon) {
        long room = key(x, z);
        if (icon == null) icons.remove(room);
        else icons.put(room, icon);
        setDirty();
    }

    public String kind(int x, int z) { return kinds.get(key(x, z)); }

    public void identify(int x, int z, String kind) {
        long room = key(x, z);
        if (generated.contains(room) && !kind.equals(kinds.put(room, kind))) setDirty();
    }

    public static BagExpansionRoomsData forLevel(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, STORAGE_ID);
    }

    static long key(int x, int z) { return ((long) x << 32) | (z & 0xffffffffL); }

    public java.util.List<Long> purchaseOrder(){return java.util.List.copyOf(generated);}

    public boolean isGenerated(int chunkX, int chunkZ) {
        return generated.contains(key(chunkX, chunkZ));
    }

    public boolean markGenerated(int chunkX, int chunkZ) {
        if (!generated.add(key(chunkX, chunkZ))) return false;
        setDirty();
        return true;
    }

    public record Placement(String template, int floor, boolean shop) {}
    private final Map<Long, Placement> pending = new HashMap<>();

    public Placement pendingPlacement(int x, int z) {
        return pending.get(key(x, z));
    }

    public void beginPlacement(int x, int z, Placement placement) {
        pending.put(key(x, z), placement);
        setDirty();
    }

    public void finishPlacement(int x, int z) {
        if (pending.remove(key(x, z)) != null) setDirty();
    }

    public static BagExpansionRoomsData load(CompoundTag tag, HolderLookup.Provider registries) {
        if (!tag.contains("DataVersion", Tag.TAG_INT) || tag.getInt("DataVersion") != VERSION
                || !tag.contains("Rooms", Tag.TAG_LIST)) {
            throw new IllegalStateException("Invalid bag expansion-room record; refusing to regenerate");
        }
        BagExpansionRoomsData result = new BagExpansionRoomsData();
        ListTag rooms = tag.getList("Rooms", Tag.TAG_COMPOUND);
        if (rooms.size() > BagUnlockedChunksData.MAX_CHUNKS - 4) {
            throw new IllegalStateException("Too many saved bag expansion rooms");
        }
        for (int i = 0; i < rooms.size(); i++) {
            CompoundTag room = rooms.getCompound(i);
            if (!room.contains("X", Tag.TAG_INT) || !room.contains("Z", Tag.TAG_INT)
                    || !result.markGenerated(room.getInt("X"), room.getInt("Z"))) {
                throw new IllegalStateException("Invalid or duplicated bag expansion-room coordinates");
            }
            if (room.contains("Kind", Tag.TAG_STRING))
                result.identify(room.getInt("X"), room.getInt("Z"), room.getString("Kind"));
        }
        var savedIcons = tag.getList("Icons", Tag.TAG_COMPOUND);
        if (savedIcons.size() > BagUnlockedChunksData.MAX_CHUNKS)
            throw new IllegalStateException("Too many saved room icons");
        for (var value : savedIcons) {
            var icon = (CompoundTag) value;
            var id = net.minecraft.resources.ResourceLocation.tryParse(icon.getString("Item"));
            if (id != null) result.icons.put(icon.getLong("Chunk"), id);
        }
        for (var value : tag.getList("PendingPlacements", Tag.TAG_COMPOUND)) {
            var placement = (CompoundTag) value;
            result.pending.put(placement.getLong("Chunk"), new Placement(placement.getString("Template"),
                    placement.getInt("Floor"), placement.getBoolean("Shop")));
        }
        return result;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("DataVersion", VERSION);
        ListTag rooms = new ListTag();
        generated.forEach(k -> {
            CompoundTag room = new CompoundTag();
            room.putInt("X", (int) (k >> 32));
            room.putInt("Z", (int) (long) k);
            if (kinds.containsKey(k)) room.putString("Kind", kinds.get(k));
            rooms.add(room);
        });
        tag.put("Rooms", rooms);
        ListTag savedIcons = new ListTag();
        icons.forEach((chunk, id) -> {
            var icon = new CompoundTag();
            icon.putLong("Chunk", chunk);
            icon.putString("Item", id.toString());
            savedIcons.add(icon);
        });
        tag.put("Icons", savedIcons);
        var placements = new ListTag();
        pending.forEach((chunk, placement) -> {
            var entry = new CompoundTag();
            entry.putLong("Chunk", chunk);
            entry.putString("Template", placement.template());
            entry.putInt("Floor", placement.floor());
            entry.putBoolean("Shop", placement.shop());
            placements.add(entry);
        });
        tag.put("PendingPlacements", placements);
        return tag;
    }
}
