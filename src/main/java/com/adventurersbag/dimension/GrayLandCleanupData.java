package com.adventurersbag.dimension;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Persistent emergency-platform cleanup queue. Never forces chunks to load.
 * A platform remains registered until released by its original safety session.
 * Released platforms are removed only when their entire footprint is loaded
 * and no player is using it. Entries survive restarts and unloaded chunks.
 */
public final class GrayLandCleanupData extends SavedData {
    public static final String STORAGE_ID = "adventurersbag_gray_land_cleanup";
    public static final Factory<GrayLandCleanupData> FACTORY =
            new Factory<>(GrayLandCleanupData::new, GrayLandCleanupData::load);

    private final Map<BlockPos, Boolean> platforms = new LinkedHashMap<>();
    private static long lastSweep = -1L;

    private GrayLandCleanupData() { }

    public static GrayLandCleanupData forLevel(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, STORAGE_ID);
    }

    public static void registerEvents() {
        NeoForge.EVENT_BUS.addListener(GrayLandCleanupData::onServerTick);
    }

    public void track(BlockPos floor) {
        if (platforms.putIfAbsent(floor.immutable(), false) == null) {
            // false = occupied/active session; never reset a released entry.
            setDirty();
        }
    }

    public void release(BlockPos floor) {
        if (platforms.containsKey(floor) && !platforms.get(floor)) {
            platforms.put(floor.immutable(), true);
            setDirty();
        }
    }

    private static void onServerTick(ServerTickEvent.Post event) {
        long tick = event.getServer().getTickCount();
        if (tick == lastSweep || tick % 40 != 0) return;
        lastSweep = tick;
        for (ServerLevel level : event.getServer().getAllLevels()) {
            forLevel(level).sweep(level);
        }
    }

    private void sweep(ServerLevel level) {
        int processed = 0;
        var iterator = platforms.entrySet().iterator();
        while (iterator.hasNext() && processed < 16) {
            var entry = iterator.next();
            if (!entry.getValue()) continue;
            processed++;
            BlockPos center = entry.getKey();
            if (!loaded(level, center) || occupied(level, center)) continue;
            // Before touching any blocks, verify that the footprint is still
            // entirely our original platform. If modified, leave the blocks
            // alone and discard this cleanup record rather than damage builds.
            if (intact(level, center)) {
                for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) {
                    boolean floor = GrayLandPlatformLayout.floor(x, z);
                    if (!floor && !GrayLandPlatformLayout.wall(x, z)) continue;
                    level.setBlock(center.offset(x, floor ? 0 : 1, z), Blocks.AIR.defaultBlockState(), 3);
                }
            }
            iterator.remove();
            setDirty();
        }
    }

    private static boolean loaded(ServerLevel level, BlockPos center) {
        for (int x = -2; x <= 2; x += 4)
            for (int z = -2; z <= 2; z += 4)
                if (!level.hasChunkAt(center.offset(x, 0, z))) return false;
        return true;
    }

    private static boolean occupied(ServerLevel level, BlockPos center) {
        for (ServerPlayer player : level.players()) {
            if (Math.abs(player.getX() - (center.getX() + 0.5)) <= 3.5
                    && Math.abs(player.getZ() - (center.getZ() + 0.5)) <= 3.5
                    && Math.abs(player.getY() - (center.getY() + 1)) <= 4) return true;
        }
        return false;
    }

    private static boolean intact(ServerLevel level, BlockPos center) {
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) {
            boolean floor = GrayLandPlatformLayout.floor(x, z);
            if (!floor && !GrayLandPlatformLayout.wall(x, z)) continue;
            BlockPos pos = center.offset(x, floor ? 0 : 1, z);
            if (floor && !level.getBlockState(pos).is(GrayLandBlocks.GRAY_LAND.get())) return false;
            if (!floor && !level.getBlockState(pos).is(GrayLandBlocks.THE_WALL.get())) return false;
        }
        return true;
    }

    private static GrayLandCleanupData load(CompoundTag tag, HolderLookup.Provider registries) {
        GrayLandCleanupData data = new GrayLandCleanupData();
        if (!tag.contains("Platforms", Tag.TAG_LIST)) return data;
        ListTag list = tag.getList("Platforms", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            if (!entry.contains("X", Tag.TAG_INT) || !entry.contains("Y", Tag.TAG_INT)
                    || !entry.contains("Z", Tag.TAG_INT) || !entry.contains("Released", Tag.TAG_BYTE)) {
                throw new IllegalStateException("Malformed Gray Land cleanup record");
            }
            BlockPos center = new BlockPos(entry.getInt("X"), entry.getInt("Y"), entry.getInt("Z"));
            if (data.platforms.putIfAbsent(center, entry.getBoolean("Released")) != null)
                throw new IllegalStateException("Duplicate Gray Land cleanup record");
        }
        return data;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (var entry : platforms.entrySet()) {
            CompoundTag item = new CompoundTag();
            item.putInt("X", entry.getKey().getX());
            item.putInt("Y", entry.getKey().getY());
            item.putInt("Z", entry.getKey().getZ());
            item.putBoolean("Released", entry.getValue());
            list.add(item);
        }
        tag.put("Platforms", list);
        return tag;
    }
}
