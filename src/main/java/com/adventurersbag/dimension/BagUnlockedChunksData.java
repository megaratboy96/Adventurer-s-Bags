package com.adventurersbag.dimension;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Persistent, dimension-local record of purchased/unlocked room chunks.
 * Its fixed four starter chunks are always unlocked, including in worlds
 * created before this SavedData existed. No existing data formats change.
 */
public final class BagUnlockedChunksData extends SavedData {
    public static final String STORAGE_ID = "adventurers_bag_unlocked_chunks";
    public static final int MAX_CHUNKS = 64;
    private static final int VERSION = 1;
    public static final Factory<BagUnlockedChunksData> FACTORY =
            new Factory<>(BagUnlockedChunksData::new, BagUnlockedChunksData::load);

    private boolean singleShowcase;
    private final Set<Long> unlocked = new HashSet<>();

    public BagUnlockedChunksData() {
        for (int x = 0; x <= 1; x++) {
            for (int z = 0; z <= 1; z++) unlocked.add(key(x, z));
        }
    }

    public static BagUnlockedChunksData forLevel(ServerLevel level) {
        var data = level.getDataStorage().computeIfAbsent(FACTORY, STORAGE_ID);
        data.restoreGeneratedRooms(BagExpansionRoomsData.forLevel(level).purchaseOrder());
        return data;
    }

    static boolean isUnlockedAt(ServerLevel level, net.minecraft.core.BlockPos pos) {
        var data = level.getDataStorage().computeIfAbsent(FACTORY, STORAGE_ID);
        int x = pos.getX() >> 4;
        int z = pos.getZ() >> 4;
        return data.isUnlocked(x, z) || BagExpansionRoomsData.forLevel(level).isGenerated(x, z);
    }

    private void restoreGeneratedRooms(java.util.List<Long> rooms) {
        var restored = new HashSet<>(unlocked);
        restored.addAll(rooms);
        if (restored.size() > MAX_CHUNKS) return;
        if (unlocked.addAll(restored)) setDirty();
    }

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xffffffffL);
    }

    public boolean isUnlocked(int x, int z) {
        return unlocked.contains(key(x, z));
    }

    void restrictShowcaseToOrigin() {
        if (singleShowcase) return;
        singleShowcase = true;
        unlocked.clear();
        unlocked.add(key(0, 0));
        setDirty();
    }

    public int count() { return unlocked.size(); }

    public Set<Long> snapshot() { return Collections.unmodifiableSet(new HashSet<>(unlocked)); }

    /** Check before generating a room so failed validation never unlocks empty void. */
    public boolean canUnlockAdjacent(int x, int z) {
        return !isUnlocked(x, z) && count() < MAX_CHUNKS
                && (isUnlocked(x - 1, z) || isUnlocked(x + 1, z)
                || isUnlocked(x, z - 1) || isUnlocked(x, z + 1));
    }

    /** Commit only after the room and corridor connection have been generated. */
    public boolean unlockAdjacent(int x, int z) {
        if (!canUnlockAdjacent(x, z)) return false;
        unlocked.add(key(x, z));
        setDirty();
        return true;
    }

    public static BagUnlockedChunksData load(CompoundTag tag, HolderLookup.Provider registries) {
        if (!tag.contains("DataVersion", Tag.TAG_INT) || tag.getInt("DataVersion") != VERSION
                || !tag.contains("Chunks", Tag.TAG_LIST)) {
            throw new IllegalStateException("Unsupported or damaged bag unlocked-chunk data");
        }
        BagUnlockedChunksData result = new BagUnlockedChunksData();
        if (tag.getBoolean("SingleShowcase")) result.restrictShowcaseToOrigin();
        ListTag list = tag.getList("Chunks", Tag.TAG_COMPOUND);
        if (list.size() > MAX_CHUNKS) throw new IllegalStateException("Too many unlocked bag chunks");
        for (int i = 0; i < list.size(); i++) {
            CompoundTag chunk = list.getCompound(i);
            if (!chunk.contains("X", Tag.TAG_INT) || !chunk.contains("Z", Tag.TAG_INT)) {
                throw new IllegalStateException("Malformed unlocked bag chunk");
            }
            result.unlocked.add(key(chunk.getInt("X"), chunk.getInt("Z")));
        }
        if (result.count() > MAX_CHUNKS) throw new IllegalStateException("Too many unlocked bag chunks");
        return result;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("DataVersion", VERSION);
        if (singleShowcase) tag.putBoolean("SingleShowcase", true);
        ListTag list = new ListTag();
        unlocked.stream().sorted().forEach(k -> {
            CompoundTag chunk = new CompoundTag();
            chunk.putInt("X", (int) (k >> 32));
            chunk.putInt("Z", (int) (long) k);
            list.add(chunk);
        });
        tag.put("Chunks", list);
        return tag;
    }
}
