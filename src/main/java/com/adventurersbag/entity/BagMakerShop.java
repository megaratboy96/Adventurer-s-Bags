package com.adventurersbag.entity;

import com.adventurersbag.AdventurersBagMod;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

public final class BagMakerShop {
    private static final String DATA_ID = "adventurersbag_shop";
    private static final String VILLAGE_NAME = "Adventurer's Bags Village";
    private static final String ARRIVED_TAG = "adventurersbag:arrived_at_village";
    private static final float ENTRANCE_YAW = 0.0F;
    private static volatile String startupProgress;
    private static final SavedData.Factory<Placement> FACTORY = new SavedData.Factory<>(
            Placement::new, (tag, registries) -> {
                var data = new Placement();
                data.village = tag.getBoolean("Village");
                if (tag.contains("VillageCenter")) data.center = BlockPos.of(tag.getLong("VillageCenter"));
                if (tag.contains("VillageEntrance")) data.entrance = BlockPos.of(tag.getLong("VillageEntrance"));
                data.spawnAtEntrance = tag.getBoolean("SpawnAtEntrance");
                if (tag.contains("WorldgenAnchor")) data.worldgenAnchor = new ChunkPos(tag.getLong("WorldgenAnchor"));
                return data;
            });

    private BagMakerShop() {}

    public static String startupProgress() {
        return startupProgress;
    }

    static void showStartupProgress(String stage) {
        startupProgress = stage;
    }

    private static Placement placement(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, DATA_ID);
    }

    public static void prepareWorldgen(LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension() == Level.OVERWORLD) {
            var anchor = placement(level).worldgenAnchor;
            if (anchor != null) AdventurersBagsVillageStructure.enable(level, anchor);
        }
    }

    public static void markNewWorld(LevelEvent.CreateSpawnPosition event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD
                || !level.getServer().getWorldData().worldGenOptions().generateStructures()) return;
        var data = placement(level);
        if (data.village) return;
        var plan = AdventurersBagsVillage.selectNativeSite(level);
        data.worldgenAnchor = new ChunkPos(plan.center());
        data.setDirty();
        AdventurersBagsVillageStructure.enable(level, data.worldgenAnchor, plan);
    }

    public static void place(ServerStartedEvent event) {
        var level = event.getServer().overworld();
        var data = placement(level);
        if (data.worldgenAnchor == null) return;
        if (data.village) {
            AdventurersBagsVillageStructure.restorePlan(level, data.worldgenAnchor);
            return;
        }
        showStartupProgress("Opening the generated village");
        try {
            var plan = AdventurersBagsVillageStructure.restorePlan(level, data.worldgenAnchor);
            var village = plan == null ? null : AdventurersBagsVillage.finishNative(level, plan);
            if (village == null) {
                throw new IllegalStateException("Could not finish the required " + VILLAGE_NAME
                        + " at " + data.worldgenAnchor + ". Check the server log for the affected building or entrance.");
            }
            recordVillage(level, village);
            level.setDefaultSpawnPos(village.entrance(), entranceYaw(data));
            data.spawnAtEntrance = true;
            data.setDirty();
            AdventurersBagMod.LOGGER.info("{} ready. World spawn is at the road entrance {}", VILLAGE_NAME, village.entrance());
        } finally {
            showStartupProgress(null);
        }
    }

    public static void onLogin(ServerPlayer player) {
        var level = player.server.overworld();
        var data = placement(level);
        if (!data.spawnAtEntrance || data.entrance == null || player.serverLevel() != level
                || player.getPersistentData().getBoolean(ARRIVED_TAG)
                || player.getStats().getValue(Stats.CUSTOM.get(Stats.PLAY_TIME)) != 0) return;
        var entrance = data.entrance;
        var ground = level.getBlockState(entrance.below());
        if (!ground.is(Blocks.DIRT_PATH) && !ground.isFaceSturdy(level, entrance.below(), Direction.UP)) return;
        if (!level.isEmptyBlock(entrance) || !level.isEmptyBlock(entrance.above())) return;
        player.teleportTo(level, entrance.getX() + 0.5, entrance.getY(), entrance.getZ() + 0.5, entranceYaw(data), 0);
        player.getPersistentData().putBoolean(ARRIVED_TAG, true);
    }

    private static float entranceYaw(Placement data) {
        if (data.center == null || data.entrance == null) return ENTRANCE_YAW;
        return data.entrance.getX() > data.center.getX() ? Direction.WEST.toYRot() : ENTRANCE_YAW;
    }

    public static int locateVillage(CommandSourceStack source) {
        var level = source.getServer().overworld();
        var data = placement(level);
        if (!data.village) {
            source.sendFailure(Component.literal(VILLAGE_NAME + " has not generated in this world."));
            return 0;
        }
        if (data.center == null) {
            source.sendFailure(Component.literal(VILLAGE_NAME + " was placed by an older version that did not save its coordinates. Check the original placement log."));
            return 0;
        }
        var destination = data.entrance == null ? data.center.above() : data.entrance;
        var command = "/execute in minecraft:overworld run tp @s " + (destination.getX() + 0.5) + " "
                + destination.getY() + " " + (destination.getZ() + 0.5) + " " + entranceYaw(data) + " 0";
        var coordinates = Component.literal("[" + destination.toShortString() + "]").withStyle(style -> style
                .withColor(ChatFormatting.GREEN)
                .withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, command))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("Suggest teleport to the village"))));
        source.sendSuccess(() -> Component.literal(VILLAGE_NAME + " in the Overworld at ").append(coordinates), false);
        return 1;
    }

    private static void recordVillage(ServerLevel level, AdventurersBagsVillage.Village village) {
        var data = placement(level);
        data.village = true;
        data.center = village.center();
        data.entrance = village.entrance();
        data.setDirty();
        AdventurersBagMod.LOGGER.info("Placed {} at {}", VILLAGE_NAME, village.center());
    }

    private static final class Placement extends SavedData {
        private boolean village, spawnAtEntrance;
        private ChunkPos worldgenAnchor;
        private BlockPos center, entrance;

        @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putBoolean("Village", village);
            if (center != null) tag.putLong("VillageCenter", center.asLong());
            if (entrance != null) tag.putLong("VillageEntrance", entrance.asLong());
            tag.putBoolean("SpawnAtEntrance", spawnAtEntrance);
            if (worldgenAnchor != null) tag.putLong("WorldgenAnchor", worldgenAnchor.toLong());
            return tag;
        }
    }
}
