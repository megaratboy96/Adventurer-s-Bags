package com.adventurersbag.dimension;

import com.adventurersbag.data.BagRecord;
import com.adventurersbag.data.BagWorldData;
import com.adventurersbag.data.BagWorldDataManager;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;
import net.neoforged.neoforge.event.entity.living.MobDespawnEvent;
import net.neoforged.neoforge.event.level.SleepFinishedTimeEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Bag-only world rules. All callbacks are safe during early server startup,
 * before the bag database has been initialized.
 */
public final class BagWorldRules {
    private BagWorldRules() { }

    public static void registerEvents() {
        NeoForge.EVENT_BUS.addListener(BagWorldRules::onMobPositionCheck);
        NeoForge.EVENT_BUS.addListener(BagWorldRules::onMobDespawn);
        NeoForge.EVENT_BUS.addListener(BagWorldRules::onServerTick);
        NeoForge.EVENT_BUS.addListener(BagWorldRules::onSleepFinished);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.entity.EntityMobGriefingEvent.class, event -> {
            Entity entity = event.getEntity();
            if (!isBag(entity.level())) return;
            if (entity instanceof Enemy) event.setCanGrief(false);
            else if (entity instanceof Villager) event.setCanGrief(villagersWork(entity.level()));
        });
    }

    public static boolean villagersWork(Level level) {
        var database = BagWorldDataManager.getIfInitialized();
        var bag = database == null ? null : database.getRecordByDimension(level.dimension().location());
        if (bag == null) return true;
        var extras = com.adventurersbag.data.BagExtrasDataManager.getIfInitialized();
        return extras != null && extras.villagersWork(bag.getBagId());
    }

    public static boolean mayVillagerEdit(Level level, net.minecraft.core.BlockPos pos) {
        return !isBag(level) || (villagersWork(level)
                && (!(level instanceof ServerLevel server) || !BagChunkProtection.isLocked(server, pos)));
    }

    public static boolean isBag(Level level) {
        // World creation / natural spawning can happen before ServerStartingEvent.
        // Never call BagWorldDataManager.get() from an early global event.
        return isBagDimension(BagWorldDataManager.getIfInitialized(), level.dimension().location());
    }

    static boolean isBagDimension(BagWorldData data, net.minecraft.resources.ResourceLocation dimension) {
        return data != null && data.getRecordByDimension(dimension) != null;
    }

    private static void onMobDespawn(MobDespawnEvent event) {
        // Deny the check rather than permanently tagging mobs as persistent: once
        // they leave a bag, normal distance, inactivity and peaceful rules resume.
        if (isBag(event.getLevel().getLevel())) {
            event.setResult(MobDespawnEvent.Result.DENY);
        }
    }

    private static void onMobPositionCheck(MobSpawnEvent.PositionCheck event) {
        if (event.getSpawnType() != MobSpawnType.NATURAL
                && event.getSpawnType() != MobSpawnType.CHUNK_GENERATION) return;
        if (isBag(event.getLevel().getLevel())) {
            event.setResult(MobSpawnEvent.PositionCheck.Result.FAIL);
        }
    }

    private static void onSleepFinished(SleepFinishedTimeEvent event) {
        if (!(event.getLevel() instanceof ServerLevel bag) || !isBag(bag)) return;
        var overworld = bag.getServer().overworld();
        if (bag == overworld || overworld == null) return;
        // Vanilla has already checked the sleeping percentage and deep-sleep timer.
        long morning = Math.max(overworld.getDayTime(), event.getNewTime());
        overworld.setDayTime(morning);
        event.setTimeAddition(morning);
    }

    private static void onServerTick(ServerTickEvent.Post event) {
        // Skip all new work until the existing ServerStartingEvent data load is done.
        BagWorldData data = BagWorldDataManager.getIfInitialized();
        if (data == null || data.getRecords().isEmpty()) return;
        MinecraftServer server = event.getServer();
        ServerLevel overworld = server.overworld();
        if (overworld == null) return;

        if (server.getTickCount() % 20 != 0) return;
        long overworldTime = overworld.getDayTime();
        // Only visit dimensions belonging to registered bags; do not iterate
        // the server's dynamic dimension collection during startup/reloading.
        for (BagRecord record : data.getRecords().values()) {
            if (record.getDimensionId() == null) continue;
            ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, record.getDimensionId());
            ServerLevel level = server.getLevel(key);
            if (level != null && level != overworld && level.getDayTime() != overworldTime) {
                level.setDayTime(overworldTime);
            }
        }
    }
}
