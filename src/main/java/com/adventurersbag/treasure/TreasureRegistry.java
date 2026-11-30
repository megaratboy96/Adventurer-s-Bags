package com.adventurersbag.treasure;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.LinkedHashSet;
import java.util.Set;

/** Explicit opt-in destination containers, local to each bag dimension. */
public final class TreasureRegistry extends SavedData {
    private static final Factory<TreasureRegistry> FACTORY = new Factory<>(TreasureRegistry::new, TreasureRegistry::load);
    private final Set<Long> rooms = new LinkedHashSet<>(Set.of(roomKey(1,1)));
    public static long roomKey(int x,int z) { return ((long)x << 32) | (z & 0xffffffffL); }
    public Set<Long> rooms() { return Set.copyOf(rooms); }
    public void markRoom(int x,int z) { if(rooms.add(roomKey(x,z)))setDirty(); }
    private final Set<BlockPos> positions = new LinkedHashSet<>();
    public static TreasureRegistry get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, "adventurers_bag_treasure_destinations");
    }
    public Set<BlockPos> positions() { return Set.copyOf(positions); }
    public boolean register(BlockPos pos) {
        if (positions.size() >= 256 || !positions.add(pos.immutable())) return false;
        setDirty(); return true;
    }
    public boolean remove(BlockPos pos) {
        if (!positions.remove(pos)) return false;
        setDirty(); return true;
    }
    public static TreasureRegistry load(CompoundTag tag, HolderLookup.Provider provider) {
        if (tag.getInt("Version") != 1 || !tag.contains("Containers", Tag.TAG_LIST))
            throw new IllegalStateException("Invalid treasure destination registry");
        ListTag list = tag.getList("Containers", Tag.TAG_COMPOUND);
        if (list.size() > 256) throw new IllegalStateException("Too many treasure destinations");
        TreasureRegistry result = new TreasureRegistry();
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            if (!entry.contains("Position", Tag.TAG_LONG) || !result.positions.add(BlockPos.of(entry.getLong("Position"))))
                throw new IllegalStateException("Invalid treasure destination");
        }
        if (tag.contains("RoomChunks",Tag.TAG_LONG_ARRAY)) {
            long[] chunks=tag.getLongArray("RoomChunks");
            if(chunks.length>64) throw new IllegalStateException("Too many treasure rooms");
            for(long chunk:chunks) result.rooms.add(chunk);
        }
        return result;
    }
    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        tag.putInt("Version", 1);
        tag.putLongArray("RoomChunks", rooms.stream().mapToLong(Long::longValue).sorted().toArray());
        ListTag list = new ListTag();
        positions.forEach(pos -> { CompoundTag entry = new CompoundTag(); entry.putLong("Position", pos.asLong()); list.add(entry); });
        tag.put("Containers", list); return tag;
    }
}
