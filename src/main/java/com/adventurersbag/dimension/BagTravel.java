package com.adventurersbag.dimension;

import com.adventurersbag.config.BagConfigFiles;
import com.adventurersbag.data.BagRecord;
import com.adventurersbag.data.BagWorldDataManager;
import com.adventurersbag.item.BagItem;
import com.adventurersbag.network.BagUiPackets;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.nbt.CompoundTag;

import java.util.UUID;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.vehicle.MinecartTNT;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.effect.MobEffects;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * Phase 5d: persistent original return points and fixed-height safe arrival.
 * No world generation or destructive dimension creation occurs on entry.
 */
public final class BagTravel {
    private BagTravel() { }

    // A short-lived, server-side record of safe ground the player actually
    // stood on. This is not an arrival anchor and is never saved to the world.
    // For players who jump off a balcony or basement edge, it gives rescue a
    // location close to the place they fell, rather than the bedroom.
    private record LastGround(ResourceKey<Level> dimension, BlockPos feet) { }
    private static final Map<UUID, LastGround> LAST_GROUND = new HashMap<>();

    // Minecraft yaw: 0 = south, 90 = west, 180 = north.
    // Only bag entry changes direction; returning uses the saved prior yaw/pitch.
    private static final float BAG_ENTRY_NORTH_YAW = 180.0F;

    public static void registerEvents() {
        NeoForge.EVENT_BUS.addListener(BagTravel::onPlayerTick);
        NeoForge.EVENT_BUS.addListener(BagTravel::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(BagTravel::onDimensionChanged);
    }

    private static final String NETHER_PORTAL_KEY = "adventurersbag_last_nether_portal";

    /** Record a real nearby portal on arrival in the Nether, not an assumed portal coordinate. */
    private static void onDimensionChanged(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || !event.getTo().equals(Level.NETHER)) return;
        ServerLevel level = player.serverLevel();
        BlockPos origin = player.blockPosition();
        // Nether arrival should be near the portal frame. Do not record unrelated
        // dimension changes without an actual portal block nearby.
        boolean portal = false;
        for (int dx = -5; dx <= 5 && !portal; dx++)
            for (int dy = -4; dy <= 4 && !portal; dy++)
                for (int dz = -5; dz <= 5 && !portal; dz++)
                    portal = level.getBlockState(origin.offset(dx, dy, dz)).is(Blocks.NETHER_PORTAL);
        if (!portal) return;
        for (int radius = 0; radius <= 8; radius++)
            for (int dx = -radius; dx <= radius; dx++)
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    for (int dy = -3; dy <= 3; dy++) {
                        BlockPos candidate = origin.offset(dx, dy, dz);
                        Vec3 landing = safeLandingPosition(level, candidate);
                        if (isSafeForPlayer(level, player, landing)) {
                            CompoundTag tag = new CompoundTag();
                            tag.putInt("x", candidate.getX());
                            tag.putInt("y", candidate.getY());
                            tag.putInt("z", candidate.getZ());
                            player.getPersistentData().put(NETHER_PORTAL_KEY, tag);
                            return;
                        }
                    }
                }
    }

    private static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        LAST_GROUND.remove(event.getEntity().getUUID());
    }

    public static int enterHeld(ServerPlayer player) {
        var database = BagWorldDataManager.get();
        var item = BagItem.isCurrent(player.getMainHandItem(), database)
                ? player.getMainHandItem() : player.getOffhandItem();
        if (!BagItem.isCurrent(item, database)) {
            player.sendSystemMessage(Component.literal("Hold a valid Adventurer's Bag in either hand."));
            return 0;
        }
        return enterBag(player, BagItem.getBagId(item));
    }

    public static int enterBag(ServerPlayer player, UUID bagId) {
        return enterBag(player, bagId, null);
    }

    /** An explicit unlocked-room destination, validated again on the server. */
    public static int enterBag(ServerPlayer player, UUID bagId, BlockPos roomChunk) {
        var database = BagWorldDataManager.get();
        BagRecord record = database.getRecord(bagId);
        if (record == null) {
            player.sendSystemMessage(Component.literal("This bag no longer exists."));
            return 0;
        }
        if (com.adventurersbag.rooms.BagAccess.get(player, bagId) == com.adventurersbag.data.BagWorldData.Access.NONE) {
            player.sendSystemMessage(Component.literal("You do not have access to this bag."));
            return 0;
        }
        ResourceLocation id = record.getDimensionId();
        if (id == null) {
            player.sendSystemMessage(Component.literal("This bag has no dimension yet. Ask an operator to initialize it."));
            return 0;
        }
        MinecraftServer server = player.getServer();
        ServerLevel target = server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
        if (target == null) {
            player.sendSystemMessage(Component.literal("Dimension is unavailable. Travel cancelled: " + id));
            return 0;
        }
        if (BagInteriorData.get(target).setupPending()) {
            player.sendSystemMessage(Component.literal("Your bag needs four starter rooms. Open the bag or choose Resume Setup at the Bag Maker."));
            return 0;
        }
        if (player.level().dimension().equals(target.dimension())) {
            if(roomChunk==null){player.sendSystemMessage(Component.literal("You are already inside this bag dimension."));return 0;}
            var safe=safeRoomArrival(target,roomChunk.getX(),roomChunk.getZ());
            if(safe==null){player.sendSystemMessage(Component.literal("That room has no safe landing area."));return 0;}
            var landing=safeLandingPosition(target,safe);
            player.closeContainer();player.teleportTo(target,landing.x,landing.y,landing.z,BAG_ENTRY_NORTH_YAW,player.getXRot());player.fallDistance=0;
            return 1; // Internal room travel must not push or replace the outside return destination.
        }
        boolean inBag = database.getRecordByDimension(player.level().dimension().location()) != null;
        BagReturnPointStore.Point previous = new BagReturnPointStore.Point(
                player.level().dimension(), player.position(), player.getYRot(), player.getXRot(),
                player.isUnderWater() || player.level().getFluidState(player.blockPosition()).is(FluidTags.WATER));
        var history=BagReturnPointStore.entryHistory(BagReturnPointStore.history(player),previous,target.dimension(),inBag);
        if (history == null || history.stream().filter(point ->
                database.getRecordByDimension(point.dimension().location()) != null).count() > 1) {
            player.sendSystemMessage(Component.literal("You can enter one bag inside another. Leave this bag before entering a third."));
            return 0;
        }
        // Generate the initial four-room foundation only once in a new, empty
        // bag world. Never overwrite existing terrain or player buildings.
        if (!BagInterior.ensureInitialized(target)) {
            player.sendSystemMessage(Component.literal(
                    "This dimension contains existing terrain where the starter rooms belong. "
                            + "Travel cancelled; no blocks were modified."));
            return 0;
        }
        if(roomChunk==null){
            var bedroom=com.adventurersbag.rooms.BagRoomTags.get(target).rooms(com.adventurersbag.rooms.BagRoomTags.Role.BEDROOM).stream().findFirst().orElse(null);
            if (bedroom != null) {
                var anchor = target.getDataStorage().computeIfAbsent(BagLandingData.FACTORY, BagLandingData.STORAGE_ID).getAnchor();
                if (anchor == null || bedroom != com.adventurersbag.rooms.BagRoomTags.key(anchor.getX() >> 4, anchor.getZ() >> 4))
                    roomChunk = new BlockPos((int) (bedroom >> 32), 0, (int) (long) bedroom);
            }
        }
        BlockPos safe = roomChunk == null ? fixedSafeArrival(target)
                : safeRoomArrival(target, roomChunk.getX(), roomChunk.getZ());
        if (safe == null) {
            player.sendSystemMessage(Component.literal("The selected room has no safe landing area. Travel cancelled; no blocks were changed."));
            return 0;
        }

        var companions = BagCompanions.prepare(player, target, safeLandingPosition(target, safe),
                record.getOwnerId().equals(player.getUUID()) && !database.isShopDisplay(bagId));
        if (companions == null || !companions.move()) return 0;
        player.closeContainer();
        if (!companions.movedPlayer() && player.changeDimension(new DimensionTransition(target, safeLandingPosition(target, safe),
                Vec3.ZERO, BAG_ENTRY_NORTH_YAW, player.getXRot(), DimensionTransition.DO_NOTHING)) == null) {
            companions.rollback();
            player.sendSystemMessage(Component.literal("Travel failed; return history unchanged."));
            return 0;
        }
        if (inBag) {
            // Save Bag A so leaving Bag B returns to Bag A, not the Overworld.
            BagReturnPointStore.restore(player,history);
        } else {
            // Entering a bag from an ordinary dimension starts a fresh journey.
            // Stale history after unrelated /tp or waystones must not be reused.
            BagReturnPointStore.startJourney(player, previous);
        }
        companions.finish();
        database.recordAccess(bagId, System.currentTimeMillis());
        if (!record.getOwnerId().equals(player.getUUID()) || database.isShopDisplay(bagId)
                || !carriesBag(player, database, bagId)) {
            player.sendSystemMessage(Component.literal("Use /ab leave to return."));
        }
        return 1;
    }

    private static boolean carriesBag(ServerPlayer player, com.adventurersbag.data.BagWorldData database, UUID bagId) {
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var stack = inventory.getItem(slot);
            if (bagId.equals(BagItem.getBagId(stack)) && BagItem.isCurrent(stack, database)) return true;
        }
        return false;
    }

    public static void evictDeniedGuest(ServerPlayer player) {
        ReturnContext context = returnContext(player);
        if (context != null && com.adventurersbag.rooms.BagAccess.inDimension(player)
                == com.adventurersbag.data.BagWorldData.Access.NONE) {
            Vec3 saved = safeReturn(context.target(), player, context.point());
            if (saved != null && completeReturn(player, context, saved, false, false) == 1) return;
        }
        Vec3 fallback = verifiedOverworldSpawn(player);
        if (fallback == null) return;
        var overworld = player.getServer().overworld();
        player.closeContainer();
        player.teleportTo(overworld, fallback.x, fallback.y, fallback.z, player.getYRot(), player.getXRot());
        player.fallDistance = 0;
    }

    /** Normal exits remain automatic; emergency options are only offered when safe ground is absent. */
    public static int leave(ServerPlayer player) {
        ReturnContext context = returnContext(player);
        if (context == null) return 0;
        Vec3 destination = safeReturn(context.target(), player, context.point());
        if (destination == null) {
            if (player.containerMenu instanceof com.adventurersbag.menu.ReadOnlyBagMenu) {
                BagUiPackets.sendEmergencyOptions(player);
            } else {
                player.sendSystemMessage(Component.literal(
                        "No safe ground near your entry. Choose /ab leave platform or /ab leave spawn. Return record preserved."));
            }
            return 0;
        }
        return completeReturn(player, context, destination, false, false);
    }

    /** Escape an existing nesting loop to the saved non-bag origin, without inventing coordinates. */
    public static int leaveOrigin(ServerPlayer player){
        var db=BagWorldDataManager.get();
        if(db.getRecordByDimension(player.level().dimension().location())==null)return 0;
        var point=BagReturnPointStore.origin(player,key->db.getRecordByDimension(key.location())!=null);
        if(point==null){player.sendSystemMessage(Component.literal("No saved outside origin was found. Return history was preserved."));return 0;}
        var target=player.getServer().getLevel(point.dimension());
        if(target==null){player.sendSystemMessage(Component.literal("The original dimension is unavailable. Return history was preserved."));return 0;}
        var landing=safeReturn(target,player,point);
        if(landing==null){player.sendSystemMessage(Component.literal("The original return area is unsafe. Origin and history were preserved; /ab leave spawn remains available for an emergency exit."));return 0;}
        return completeReturn(player,new ReturnContext(target,point,java.util.List.of()),landing,false,false);
    }

    /** Only for a failed ordinary return. Constructs the emergency blocks without replacing world builds. */
    public static int leavePlatform(ServerPlayer player) {
        ReturnContext context = returnContext(player);
        if (context == null) return 0;
        if (safeReturn(context.target(), player, context.point()) != null) {
            player.sendSystemMessage(Component.literal("Safe ground is available. Use /ab leave normally."));
            return 0;
        }
        BlockPos floor = GrayLandPlatform.create(context.target(), context.point().position(),
                candidate -> canLand(context.target(), player, Vec3.atBottomCenterOf(candidate.above()),
                        LandingSurface.PLATFORM));
        if (floor == null) {
            player.sendSystemMessage(Component.literal(
                    "No safe empty 5x5 area for The Gray Land near your entry. No blocks changed. "
                            + "Use /ab leave spawn instead."));
            return 0;
        }
        GrayLandCleanupData.forLevel(context.target()).track(floor);
        Vec3 landing = Vec3.atBottomCenterOf(floor.above());
        int result = completeReturn(player, context, landing, true, true);
        if (result == 0) {
            GrayLandCleanupData.forLevel(context.target()).release(floor);
            player.sendSystemMessage(Component.literal(
                    "Teleport failed. Platform queued for cleanup; return record preserved."));
        }
        return result;
    }

    /** Explicit, player-controlled Overworld escape; never silently redirects a routine exit. */
    public static int leaveSpawn(ServerPlayer player) {
        // Spawn must remain available even if the saved original dimension is missing.
        if (BagWorldDataManager.get().getRecordByDimension(player.level().dimension().location()) == null) {
            player.sendSystemMessage(Component.literal("You are not in an Adventurer's Bag dimension."));
            return 0;
        }
        BagReturnPointStore.Point previous = BagReturnPointStore.peek(player);
        if (previous == null) {
            player.sendSystemMessage(Component.literal("No return record; ask an operator for recovery."));
            return 0;
        }
        ServerLevel overworld = player.getServer().overworld();
        Vec3 landing = verifiedOverworldSpawn(player);
        if (landing == null) {
            player.sendSystemMessage(Component.literal(
                    "No verified safe Overworld spawn location found. Return record preserved."));
            return 0;
        }
        // Spawn is a voluntary emergency choice; saved entry coordinates remain
        // intact until an actual teleport succeeds.
        ReturnContext spawnContext = new ReturnContext(overworld,previous,java.util.List.of());
        return completeReturn(player, spawnContext, landing, false, false);
    }

    /** An emergency destination inside the player's original dimension.
     * Only the End central island or a previously recorded Nether portal is eligible. */
    public static int leaveDimensionSafe(ServerPlayer player) {
        ReturnContext context = returnContext(player);
        if (context == null) return 0;
        Vec3 target = verifiedDimensionFallback(player, context.target());
        if (target == null) {
            player.sendSystemMessage(Component.literal(
                    "No verified dimension checkpoint is available. Choose Overworld Spawn instead."));
            return 0;
        }
        return completeReturn(player, context, target, false, false);
    }

    public static String emergencyDimensionLabel(ServerPlayer player) {
        BagReturnPointStore.Point point = BagReturnPointStore.peek(player);
        if (point == null) return "";
        if (point.dimension().equals(Level.END)) return "End Central Island";
        if (point.dimension().equals(Level.NETHER)
                && player.getPersistentData().contains(NETHER_PORTAL_KEY, 10)) return "Saved Nether Portal";
        return "";
    }

    private static Vec3 verifiedDimensionFallback(ServerPlayer player, ServerLevel level) {
        if (level.dimension().equals(Level.END)) {
            // The central island usually lies near 0,0. Scan a bounded grid,
            // never trust a fixed X/Y/Z or the obsidian arrival pad blindly.
            for (int radius = 8; radius <= 44; radius += 4) {
                for (int dx = -radius; dx <= radius; dx += 4)
                    for (int dz = -radius; dz <= radius; dz += 4) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                        BlockPos request = new BlockPos(dx, 64, dz);
                        if (!level.getWorldBorder().isWithinBounds(request)) continue;
                        level.getChunkAt(request);
                        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, dx, dz);
                        Vec3 candidate = safeLandingPosition(level, new BlockPos(dx, y, dz));
                        if (canLand(level, player, candidate, LandingSurface.GROUND)) return candidate;
                    }
            }
        } else if (level.dimension().equals(Level.NETHER)) {
            CompoundTag data = player.getPersistentData();
            if (!data.contains(NETHER_PORTAL_KEY, 10)) return null;
            CompoundTag portal = data.getCompound(NETHER_PORTAL_KEY);
            BlockPos location = new BlockPos(portal.getInt("x"), portal.getInt("y"), portal.getInt("z"));
            if (!level.getWorldBorder().isWithinBounds(location)) return null;
            level.getChunkAt(location);
            boolean nearbyPortal = false;
            for (int dx = -5; dx <= 5 && !nearbyPortal; dx++)
                for (int dy = -4; dy <= 4 && !nearbyPortal; dy++)
                    for (int dz = -5; dz <= 5 && !nearbyPortal; dz++)
                        nearbyPortal = level.getBlockState(location.offset(dx, dy, dz)).is(Blocks.NETHER_PORTAL);
            if (!nearbyPortal) return null;
            for (int radius = 0; radius <= 6; radius++)
                for (int dx = -radius; dx <= radius; dx++)
                    for (int dz = -radius; dz <= radius; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                        for (int dy = -3; dy <= 3; dy++) {
                            Vec3 candidate = safeLandingPosition(level, location.offset(dx,dy,dz));
                            if (canLand(level, player, candidate, LandingSurface.GROUND)) return candidate;
                        }
                    }
        }
        return null;
    }

    /** Escape hatch if someone chooses The Gray Land without flight gear.
     * Works only while standing on their own active rescue platform. */
    public static int platformToSpawn(ServerPlayer player) {
        CompoundTag persisted = player.getPersistentData();
        if (!persisted.contains(PROTECT_KEY, 10)) {
            player.sendSystemMessage(Component.literal("No active Gray Land exit session."));
            return 0;
        }
        CompoundTag session = persisted.getCompound(PROTECT_KEY);
        BlockPos floor = new BlockPos(session.getInt("floor_x"),
                session.getInt("floor_y"), session.getInt("floor_z"));
        double dx = player.getX() - (floor.getX() + 0.5D);
        double dz = player.getZ() - (floor.getZ() + 0.5D);
        if (!session.getString("dimension").equals(player.level().dimension().location().toString())
                || dx * dx + dz * dz > 4 * 4
                || Math.abs(player.getY() - (floor.getY() + 1)) > 4
                || !player.level().getBlockState(floor).is(GrayLandBlocks.GRAY_LAND.get())) {
            player.sendSystemMessage(Component.literal(
                    "This escape is only available while standing on your active Gray Land platform."));
            return 0;
        }
        Vec3 safe = verifiedOverworldSpawn(player);
        if (safe == null) {
            player.sendSystemMessage(Component.literal("No safe Overworld spawn location was found."));
            return 0;
        }
        ServerLevel overworld = player.getServer().overworld();
        if (player.changeDimension(new DimensionTransition(overworld, safe, Vec3.ZERO,
                player.getYRot(), player.getXRot(), DimensionTransition.DO_NOTHING)) == null) {
            player.sendSystemMessage(Component.literal("Emergency return failed. You remain on the platform."));
            return 0;
        }
        ServerLevel originalLevel = player.getServer().getLevel(
                ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(session.getString("dimension"))));
        if (originalLevel != null) GrayLandCleanupData.forLevel(originalLevel).release(floor);
        persisted.remove(PROTECT_KEY);
        player.fallDistance = 0;
        player.sendSystemMessage(Component.literal("Returned safely to Overworld spawn."));
        return 1;
    }

    /** Player may safely abandon an active platform for a verified checkpoint
     * without needing to re-enter the bag or regain flight equipment. */
    public static int platformToDimension(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        if (!data.contains(PROTECT_KEY, 10)) return 0;
        CompoundTag session = data.getCompound(PROTECT_KEY);
        ResourceLocation id = ResourceLocation.tryParse(session.getString("dimension"));
        if (id == null || !player.level().dimension().location().equals(id)) return 0;
        BlockPos floor = new BlockPos(session.getInt("floor_x"), session.getInt("floor_y"), session.getInt("floor_z"));
        if (player.distanceToSqr(floor.getX()+0.5, floor.getY()+1.0, floor.getZ()+0.5) > 64 * 64) {
            player.sendSystemMessage(Component.literal("Move closer to your emergency platform to use this exit."));
            return 0;
        }
        ServerLevel level = player.serverLevel();
        Vec3 destination = verifiedDimensionFallback(player, level);
        if (destination == null) {
            player.sendSystemMessage(Component.literal("No safe dimension checkpoint found. Use /ab platform spawn."));
            return 0;
        }
        player.teleportTo(level, destination.x, destination.y, destination.z,
                player.getYRot(), player.getXRot());
        player.fallDistance = 0.0F;
        GrayLandCleanupData.forLevel(level).release(floor);
        data.remove(PROTECT_KEY);
        player.sendSystemMessage(Component.literal("Reached a verified dimension checkpoint."));
        return 1;
    }

    private static Vec3 verifiedOverworldSpawn(ServerPlayer player) {
        ServerLevel overworld = player.getServer().overworld();
        BlockPos center = overworld.getSharedSpawnPos();
        for (int radius = 0; radius <= 16; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    int x = center.getX() + dx, z = center.getZ() + dz;
                    overworld.getChunkAt(new BlockPos(x, center.getY(), z));
                    int y = overworld.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                    BlockPos feet = new BlockPos(x, y, z);
                    Vec3 landing = safeLandingPosition(overworld, feet);
                    if (canLand(overworld, player, landing, LandingSurface.GROUND)) return landing;
                }
            }
        }
        return null;
    }

    private record ReturnContext(ServerLevel target, BagReturnPointStore.Point point,java.util.List<BagReturnPointStore.Point> remaining) { }

    private static ReturnContext returnContext(ServerPlayer player) {
        var database = BagWorldDataManager.get();
        if (database.getRecordByDimension(player.level().dimension().location()) == null) {
            player.sendSystemMessage(Component.literal("You are not in an Adventurer's Bag dimension."));
            return null;
        }
        var history=BagReturnPointStore.normalized(BagReturnPointStore.history(player),player.level().dimension());
        if(history.isEmpty()){
            var origin=BagReturnPointStore.origin(player,key->database.getRecordByDimension(key.location())!=null);
            if(origin!=null)history=java.util.List.of(origin);
        }
        BagReturnPointStore.Point remembered=history.isEmpty()?null:history.getLast();
        if (remembered == null) {
            player.sendSystemMessage(Component.literal(
                    "No saved entry point for this bag. Ask an operator for recovery."));
            return null;
        }
        ServerLevel target = player.getServer().getLevel(remembered.dimension());
        if (target == null) {
            player.sendSystemMessage(Component.literal("Your previous dimension is unavailable. Return record preserved."));
            return null;
        }
        return new ReturnContext(target,remembered,java.util.List.copyOf(history.subList(0,history.size()-1)));
    }

    private static Vec3 safeReturn(ServerLevel level, ServerPlayer player, BagReturnPointStore.Point entry) {
        Vec3 original = entry.position();
        if (entry.submerged()) {
            // Diving is intentional. Do not relocate shipwreck explorers into caves or
            // onto the ocean floor merely because water is not solid ground.
            if (canLand(level, player, original, LandingSurface.WATER)) return original;
            BlockPos base = BlockPos.containing(original);
            for (int radius = 1; radius <= 8; radius++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                        Vec3 candidate = new Vec3(base.getX() + dx + 0.5D,
                                original.y, base.getZ() + dz + 0.5D);
                        if (canLand(level, player, candidate, LandingSurface.WATER)) return candidate;
                    }
                }
            }
            // If the water is gone or obstructed, let the player choose an
            // emergency destination rather than silently moving to a dark cave.
            return null;
        }
        if (canLand(level, player, original, LandingSurface.GROUND)) return original;
        BlockPos nearby = findNearbyReturn(level, player, original);
        return nearby == null ? null : safeLandingPosition(level, nearby);
    }

    enum LandingSurface { GROUND, WATER, PLATFORM }

    static boolean canLand(ServerLevel level, ServerPlayer player, Vec3 position, LandingSurface surface) {
        return hasSafeLandingSpace(level, player, position, surface)
                && noImmediateThreats(level, player, position);
    }

    private static boolean noImmediateThreats(ServerLevel level, ServerPlayer player, Vec3 position) {
        AABB area = new AABB(position, position).inflate(10.0D, 5.0D, 10.0D);
        if (!level.getEntitiesOfClass(Monster.class, area,
                monster -> monster.isAlive() && !monster.isSpectator()).isEmpty()) return false;

        AABB blastArea = new AABB(position, position).inflate(8.0D);
        if (!level.getEntities(player, blastArea, entity -> entity instanceof PrimedTnt
                || entity instanceof MinecartTNT cart && cart.isPrimed()).isEmpty()) return false;

        AABB landing = standingBox(player, position).inflate(0.5D);
        for (Projectile projectile : level.getEntitiesOfClass(Projectile.class, landing.inflate(24.0D))) {
            Vec3 velocity = projectile.getDeltaMovement();
            if (velocity.lengthSqr() < 1.0E-6D) continue;
            Vec3 start = projectile.position();
            Vec3 end = start.add(velocity.scale(5));
            if (landing.contains(start)) return false;
            var intersection = landing.clip(start, end);
            if (intersection.isEmpty()) continue;
            var hit = level.clip(new ClipContext(start, intersection.get(), ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, projectile));
            if (hit.getType() == HitResult.Type.MISS) return false;
        }
        return true;
    }

    private static int completeReturn(ServerPlayer player, ReturnContext context, Vec3 position,
                                      boolean platform, boolean protect) {
        boolean waterReturn = context.point().submerged() && !platform
                && context.target().getFluidState(BlockPos.containing(position)).is(FluidTags.WATER);
        if (!canLand(context.target(), player, position, waterReturn ? LandingSurface.WATER : LandingSurface.GROUND)) {
            player.sendSystemMessage(Component.literal("The landing is unsafe. Return record preserved."));
            return 0;
        }
        var origin=BagReturnPointStore.origin(player,key->BagWorldDataManager.get().getRecordByDimension(key.location())!=null);
        var destination = new DimensionTransition(context.target(), position, Vec3.ZERO,
                context.point().yaw(), context.point().pitch(), DimensionTransition.DO_NOTHING);
        var companions = BagCompanions.prepare(player, context.target(), position,
                com.adventurersbag.rooms.BagAccess.inDimension(player) == com.adventurersbag.data.BagWorldData.Access.OWNER);
        if (companions == null || !companions.move()) return 0;
        if (!companions.movedPlayer() && player.changeDimension(destination) == null) {
            companions.rollback();
            player.sendSystemMessage(Component.literal("Return teleport failed; history preserved."));
            return 0;
        }
        companions.finish();
        if(origin!=null)BagReturnPointStore.rememberOrigin(player,origin);
        BagReturnPointStore.restore(player,context.remaining());
        if (waterReturn) {
            // Brief air reserve for shipwreck/diving returns after inventory management.
            player.addEffect(new MobEffectInstance(MobEffects.WATER_BREATHING, 20 * 15, 0, false, false, true));
        }
        if (protect) activateExitProtection(player, context.target(), BlockPos.containing(position).below());
        player.fallDistance = 0.0F;
        player.setDeltaMovement(Vec3.ZERO);
        if (platform) {
            GrayLandPlatform.award(player);
            player.sendSystemMessage(Component.literal(
                    "The Gray Land protected your return. Slow Falling remains active until you stand "
                            + "on safe terrain for 3 seconds. Exit via the south opening or use "
                            + "/ab platform dimension for a safe checkpoint or /ab platform spawn."));
        } else {
            player.sendSystemMessage(Component.literal("Left the bag dimension safely."));
        }
        return 1;
    }

    private static final String PROTECT_KEY = "adventurersbag_exit_safety";
    private static void activateExitProtection(ServerPlayer player, ServerLevel level, BlockPos floor) {
        CompoundTag tag = new CompoundTag();
        tag.putString("dimension", level.dimension().location().toString());
        tag.putInt("floor_x", floor.getX());
        tag.putInt("floor_y", floor.getY());
        tag.putInt("floor_z", floor.getZ());
        tag.putInt("ground_ticks", 0);
        player.getPersistentData().put(PROTECT_KEY, tag);
        player.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 100, 0, false, false, true));
    }

    private static void tickExitProtection(ServerPlayer player) {
        CompoundTag persistent = player.getPersistentData();
        if (!persistent.contains(PROTECT_KEY, 10)) return;
        CompoundTag protection = persistent.getCompound(PROTECT_KEY);
        if (!player.level().dimension().location().toString().equals(protection.getString("dimension"))) {
            releaseExitPlatform(player, protection);
            persistent.remove(PROTECT_KEY);
            return;
        }
        ServerLevel level = player.serverLevel();
        // Void rescue only belongs to THIS emergency exit; never a permanent cheat.
        BlockPos platform = new BlockPos(protection.getInt("floor_x"),
                protection.getInt("floor_y"), protection.getInt("floor_z"));
        double offsetX = player.getX() - (platform.getX() + 0.5D);
        double offsetZ = player.getZ() - (platform.getZ() + 0.5D);
        // Never load a far-away platform chunk merely to maintain Slow Falling.
        boolean nearPlatform = offsetX * offsetX + offsetZ * offsetZ <= 32.0D * 32.0D;
        boolean platformExists = nearPlatform && level.hasChunkAt(platform)
                && level.getBlockState(platform).is(GrayLandBlocks.GRAY_LAND.get());
        // Adopt an active platform from the earlier prototype's persistent
        // protection record so upgrading the mod does not orphan its blocks.
        if (platformExists) GrayLandCleanupData.forLevel(level).track(platform);
        if (!player.onGround()) {
            int groundY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    player.blockPosition().getX(), player.blockPosition().getZ());
            boolean approachingVoid = ExitSafetyPolicy.mustRescueOverEmptyVoid(
                    player.getY(), level.getMinBuildHeight(), platform.getY(), groundY);
            if (approachingVoid) {
                boolean returnedToPlatform = false;
                if (platformExists) {
                    Vec3 rescue = Vec3.atBottomCenterOf(platform.above());
                    if (canLand(level, player, rescue, LandingSurface.GROUND)) {
                        player.teleportTo(level, rescue.x, rescue.y, rescue.z,
                                player.getYRot(), player.getXRot());
                        player.setDeltaMovement(Vec3.ZERO);
                        player.fallDistance = 0.0F;
                        player.sendSystemMessage(Component.literal("The Gray Land rescued you from the void."));
                        returnedToPlatform = true;
                    }
                }
                if (!returnedToPlatform && player.getY() < level.getMinBuildHeight() + 48) {
                    // No chunk ticket: the old platform might be unloaded.
                    // Use an independently validated destination before void damage.
                    Vec3 fallback = verifiedDimensionFallback(player, level);
                    boolean sameDimension = fallback != null;
                    if (fallback == null) fallback = verifiedOverworldSpawn(player);
                    if (fallback != null) {
                        ServerLevel target = sameDimension ? level : player.getServer().overworld();
                        if (target == level) {
                            player.teleportTo(level, fallback.x, fallback.y, fallback.z,
                                    player.getYRot(), player.getXRot());
                        } else {
                            if (player.changeDimension(new DimensionTransition(target, fallback,
                                    Vec3.ZERO, player.getYRot(), player.getXRot(),
                                    DimensionTransition.DO_NOTHING)) == null) return;
                        }
                        releaseExitPlatform(player, protection);
                        persistent.remove(PROTECT_KEY);
                        player.fallDistance = 0.0F;
                        player.sendSystemMessage(Component.literal("Emergency rescue moved you to a safe checkpoint."));
                        return;
                    }
                }
            }
        }
        boolean safeGround = player.onGround() && isSafeForPlayer(level, player, player.position())
                && !level.getBlockState(player.blockPosition().below()).is(GrayLandBlocks.GRAY_LAND.get())
                && !level.getBlockState(player.blockPosition().below()).is(GrayLandBlocks.THE_WALL.get());
        int safeTicks = ExitSafetyPolicy.nextGroundTicks(
                protection.getInt("ground_ticks"), safeGround);
        if (safeTicks >= 60) {
            releaseExitPlatform(player, protection);
            persistent.remove(PROTECT_KEY);
            player.sendSystemMessage(Component.literal("Safe landing confirmed. Bag exit protection ended."));
            return;
        }
        protection.putInt("ground_ticks", safeTicks);
        if (player.tickCount % 20 == 0) {
            player.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 100, 0, false, false, true));
        }
    }

    /** Do not remove blocks immediately under occupants; queue cleanup without chunk tickets. */
    private static void releaseExitPlatform(ServerPlayer player, CompoundTag protection) {
        ResourceLocation id = ResourceLocation.tryParse(protection.getString("dimension"));
        if (id == null) return;
        ServerLevel level = player.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, id));
        if (level == null) return;
        BlockPos floor = new BlockPos(protection.getInt("floor_x"),
                protection.getInt("floor_y"), protection.getInt("floor_z"));
        GrayLandCleanupData.forLevel(level).release(floor);
    }

    /** Called only after the client sees the emergency choices. Revalidate at click time. */
    public static int chooseEmergency(ServerPlayer player, int option) {
        if (option < 1 || option > 3) return 0;
        ReturnContext context = returnContext(player);
        if (context == null) return 0;
        if (safeReturn(context.target(), player, context.point()) != null) {
            player.sendSystemMessage(Component.literal("Safe terrain is now available. Use the bag door normally."));
            return 0;
        }
        return option == 1 ? leavePlatform(player)
                : option == 2 ? leaveSpawn(player) : leaveDimensionSafe(player);
    }

    /** Save the first safe surface position; never track the highest block again. */
    static BlockPos fixedSafeArrival(ServerLevel target) {
        BagLandingData data = target.getDataStorage().computeIfAbsent(
                BagLandingData.FACTORY, BagLandingData.STORAGE_ID);
        BlockPos anchor = data.getAnchor();
        if (anchor == null) {
            BlockPos first = findSurfaceLanding(target, BlockPos.ZERO);
            if (first == null) return null;
            data.initialize(first);
            anchor = first;
        }
        // If the entrance has been blocked, use a NEARBY SPOT AT THE SAME HEIGHT,
        // rather than landing on a roof above the original entrance.
        for (int radius = 0; radius <= 6; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (radius != 0 && Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    BlockPos candidate = anchor.offset(dx, 0, dz);
                    target.getChunkAt(candidate);
                    if (isSafeAt(target, candidate)) return candidate;
                }
            }
        }
        return null;
    }

    /** Find safe space on the main walking floor of the selected unlocked chunk.
     * Never teleport into locked chunks or onto roofs just because they are higher. */
    static BlockPos safeRoomArrival(ServerLevel level, int chunkX, int chunkZ) {
        if (!BagUnlockedChunksData.forLevel(level).isUnlocked(chunkX, chunkZ)) return null;
        int x = chunkX * 16 + 8;
        int z = chunkZ * 16 + 8;
        for (int radius = 0; radius <= 6; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    BlockPos candidate = new BlockPos(x + dx, BagInterior.FLOOR_Y + 1, z + dz);
                    level.getChunkAt(candidate);
                    if (isSafeAt(level, candidate)) return candidate;
                }
            }
        }
        return null;
    }

    private static BlockPos findSurfaceLanding(ServerLevel level, BlockPos center) {
        for (int radius = 0; radius <= 8; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (radius != 0 && Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    int x = center.getX() + dx, z = center.getZ() + dz;
                    level.getChunkAt(new BlockPos(x, 64, z));
                    int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                    BlockPos feet = new BlockPos(x, y, z);
                    if (isSafeAt(level, feet)) return feet;
                }
            }
        }
        return null;
    }

    /** Exact player collision test also works for leaves, slabs and partial-height floors. */
    private static boolean isSafeForPlayer(ServerLevel level, ServerPlayer player, Vec3 position) {
        return hasSafeLandingSpace(level, player, position, LandingSurface.GROUND);
    }

    private static AABB standingBox(ServerPlayer player, Vec3 position) {
        return player.getDimensions(Pose.STANDING).makeBoundingBox(position);
    }

    private static boolean hasSafeLandingSpace(ServerLevel level, ServerPlayer player, Vec3 position,
                                               LandingSurface surface) {
        AABB body = standingBox(player, position);
        var border = level.getWorldBorder();
        if (body.minY < level.getMinBuildHeight() || body.maxY > level.getMaxBuildHeight()
                || body.minX < border.getMinX() || body.maxX > border.getMaxX()
                || body.minZ < border.getMinZ() || body.maxZ > border.getMaxZ()) return false;

        BlockPos feet = BlockPos.containing(position);
        level.getChunkAt(feet);
        if (surface == LandingSurface.WATER && !level.getFluidState(feet).is(FluidTags.WATER)) return false;
        if (hasUnsafeArrivalBlock(level, body, surface == LandingSurface.WATER)
                || hasAdjacentCactus(level, feet) || !level.noCollision(player, body)) {
            return false;
        }
        if (surface != LandingSurface.GROUND) return true;

        AABB support = new AABB(body.minX, body.minY - 0.125D, body.minZ, body.maxX, body.minY, body.maxZ);
        return !hasUnsafeArrivalBlock(level, support, true)
                && level.getBlockCollisions(player, support).iterator().hasNext();
    }

    /**
     * Prefer a nearby horizontal step at the player's original floor height.
     * Only after exhausting horizontal space do we try higher/lower floors.
     * This prevents scaffolding or a gravel column from making a player
     * unexpectedly appear on the roof while open floor exists beside it.
     */
    private static BlockPos findNearbyReturn(ServerLevel level, ServerPlayer player, Vec3 original) {
        BlockPos base = BlockPos.containing(original);

        // When entry was airborne, start with the ground directly below: roofs,
        // modded structures and mountains all qualify after collision validation.
        // This avoids thousands of unnecessary air-space checks at Y=500.
        level.getChunkAt(base);
        int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                base.getX(), base.getZ());
        if (base.getY() > surfaceY + 8 || base.getY() >= level.getMaxBuildHeight()) {
            BlockPos ground = findSurfaceBelowAirborneEntry(level, player, base);
            if (ground != null) return ground;
            return null;
        }
        // First: nearby positions beside the original, without changing elevation.
        // The exact original position has already been tested by leave().
        for (int radius = 1; radius <= 16; radius++) {
            BlockPos candidate = findSafeOnRing(level, player, base, radius, 0);
            if (candidate != null) return candidate;
        }

        // Second: allow a small vertical adjustment, including the original X/Z.
        // Search from small corrections to larger corrections, with horizontal
        // distance as the tie breaker. Never change dimensions or go to spawn.
        for (int magnitude = 1; magnitude <= 6; magnitude++) {
            for (int dy : new int[] {magnitude, -magnitude}) {
                BlockPos vertical = base.offset(0, dy, 0);
                if (canLand(level, player, safeLandingPosition(level, vertical), LandingSurface.GROUND)) return vertical;
                for (int radius = 1; radius <= 16; radius++) {
                    BlockPos candidate = findSafeOnRing(level, player, base, radius, dy);
                    if (candidate != null) return candidate;
                }
            }
        }
        // The saved entry point may be high in the air (jetpack, elytra, flight).
        // Search for an actual walkable surface near its X/Z without restricting
        // the height difference to six blocks. Never discard return history or
        // send the player to world spawn as an implicit fallback.
        return findSurfaceBelowAirborneEntry(level, player, base);
    }

    private static BlockPos findSurfaceBelowAirborneEntry(ServerLevel level, ServerPlayer player,
                                                            BlockPos original) {
        // Constrain the fallback to the original neighborhood. The level heightmap
        // supplies a candidate floor, not an authorization to teleport blindly.
        for (int radius = 0; radius <= 16; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    int x = original.getX() + dx;
                    int z = original.getZ() + dz;
                    BlockPos request = new BlockPos(x, original.getY(), z);
                    level.getChunkAt(request);
                    int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                    // This fallback is intended for *airborne* entry. Avoid an
                    // unexpected climb to a nearby tower above the entry height.
                    if (y > original.getY() + 2) continue;
                    BlockPos candidate = new BlockPos(x, y, z);
                    if (canLand(level, player, safeLandingPosition(level, candidate), LandingSurface.GROUND)) {
                        return candidate;
                    }
                }
            }
        }
        return null;
    }

    private static BlockPos findSafeOnRing(ServerLevel level, ServerPlayer player,
                                           BlockPos base, int radius, int dy) {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                BlockPos candidate = base.offset(dx, dy, dz);
                if (canLand(level, player, safeLandingPosition(level, candidate), LandingSurface.GROUND)) {
                    return candidate;
                }
            }
        }
        return null;
    }

    /**
     * Players may fly into locked chunks; only the minimum build height
     * triggers rescue. This allows deep basements, shafts and creative flight.
     */
    private static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ServerLevel level = player.serverLevel();
        if (BagWorldDataManager.get().getRecordByDimension(level.dimension().location()) == null) {
            tickExitProtection(player);
            LAST_GROUND.remove(player.getUUID());
            return;
        }

        // Do not rescue someone who is merely below the room floor. At this
        // elevation the normal Minecraft void damage has not started yet.
        if (BagRescuePolicy.shouldRescue(player.getY(), level.getMinBuildHeight())) {
            BlockPos rescue = findVoidRescue(level, player);
            if (rescue == null) {
                // No safe local floor: allow the normal return-stack exit, but
                // do not clear the history if the exit cannot be completed.
                leave(player);
                return;
            }
            teleportWithinBag(player, level, rescue);
            LAST_GROUND.put(player.getUUID(), new LastGround(level.dimension(), rescue));
            player.sendSystemMessage(Component.literal("The bag rescued you from the void."));
            return;
        }

        // Record actual safe ground near a potential fall. We deliberately do
        // not record the player's last airborne position (e.g. creative flight).
        if (player.onGround()
                && BagUnlockedChunksData.forLevel(level).isUnlocked(
                        player.blockPosition().getX() >> 4, player.blockPosition().getZ() >> 4)
                && isSafeForPlayer(level, player, player.position())) {
            LAST_GROUND.put(player.getUUID(), new LastGround(level.dimension(), player.blockPosition()));
        }
    }

    /** Prefer safe ground the player stood on near their fall, then the nearest
     * reachable floor inside any unlocked chunk. Only use the saved bedroom
     * arrival when neither local option is safe. */
    private static BlockPos findVoidRescue(ServerLevel level, ServerPlayer player) {
        LastGround last = LAST_GROUND.get(player.getUUID());
        if (last != null && last.dimension().equals(level.dimension())) {
            BlockPos pos = last.feet();
            double dx = player.getX() - (pos.getX() + 0.5D);
            double dz = player.getZ() - (pos.getZ() + 0.5D);
            if (BagRescuePolicy.nearLastGround(dx, dz)
                    && BagUnlockedChunksData.forLevel(level).isUnlocked(pos.getX() >> 4, pos.getZ() >> 4)
                    && isSafeForPlayer(level, player, safeLandingPosition(level, pos))) {
                return pos;
            }
        }
        BlockPos nearest = nearestSafeUnlockedPosition(level, player,
                BagUnlockedChunksData.forLevel(level));
        return nearest != null ? nearest : fixedSafeArrival(level);
    }

    private static void teleportWithinBag(ServerPlayer player, ServerLevel level, BlockPos feet) {
        Vec3 target = safeLandingPosition(level, feet);
        player.teleportTo(level, target.x, target.y, target.z, player.getYRot(), player.getXRot());
        player.setDeltaMovement(Vec3.ZERO);
        player.fallDistance = 0.0F;
    }

    /**
     * Find safe room-floor ground in the nearest unlocked chunks. Stay inside
     * the outer walls and check real collision and hazards. Only used for
     * emergency void rescue, never to restrict a flying player's movement.
     */
    private static BlockPos nearestSafeUnlockedPosition(ServerLevel level, ServerPlayer player,
                                                         BagUnlockedChunksData unlocked) {
        var sorted = new java.util.ArrayList<>(unlocked.snapshot());
        sorted.sort(Comparator.comparingDouble(packed -> {
            int cx = (int) (packed >> 32);
            int cz = (int) (long) packed;
            double x = Math.max(cx * 16.0 + 2.5, Math.min(cx * 16.0 + 13.5, player.getX()));
            double z = Math.max(cz * 16.0 + 2.5, Math.min(cz * 16.0 + 13.5, player.getZ()));
            return (x - player.getX()) * (x - player.getX())
                    + (z - player.getZ()) * (z - player.getZ());
        }));
        // The player is near minimum build height, so inspect room-floor
        // elevation. Do not use their current Y as a possible landing floor.
        for (long packed : sorted) {
            int cx = (int) (packed >> 32);
            int cz = (int) packed;
            int baseX = Math.max(cx * 16 + 2, Math.min(cx * 16 + 13, player.blockPosition().getX()));
            int baseZ = Math.max(cz * 16 + 2, Math.min(cz * 16 + 13, player.blockPosition().getZ()));
            int y = BagInterior.FLOOR_Y + 1;
            for (int radius = 0; radius <= 5; radius++) {
                    for (int dx = -radius; dx <= radius; dx++) {
                        for (int dz = -radius; dz <= radius; dz++) {
                            if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                            int x = baseX + dx, z = baseZ + dz;
                            if (x < cx * 16 + 2 || x > cx * 16 + 13
                                    || z < cz * 16 + 2 || z > cz * 16 + 13) continue;
                            BlockPos pos = new BlockPos(x, y, z);
                            if (isSafeForPlayer(level, player, safeLandingPosition(level, pos))) return pos;
                        }
                    }
                }
        }
        return null;
    }

    /** Scan every block touched by the landing box, including partial blocks. */
    private static boolean hasUnsafeArrivalBlock(ServerLevel level, AABB box, boolean allowWater) {
        List<? extends String> additionalHazards = BagConfigFiles.SPEC.isLoaded()
                ? BagConfigFiles.ADDITIONAL_BLOCK_HAZARDS.get() : List.of();
        BlockPos min = BlockPos.containing(box.minX, box.minY, box.minZ);
        BlockPos max = BlockPos.containing(Math.nextDown(box.maxX), Math.nextDown(box.maxY), Math.nextDown(box.maxZ));
        for (BlockPos pos : BlockPos.betweenClosed(min, max)) {
            var state = level.getBlockState(pos);
            var fluid = state.getFluidState();
            if ((!fluid.isEmpty() && !(allowWater && fluid.is(FluidTags.WATER)))
                    || state.is(Blocks.POWDER_SNOW) || state.is(Blocks.CACTUS) || state.is(Blocks.MAGMA_BLOCK)
                    || state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE)
                    || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.WITHER_ROSE)
                    || state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE) || state.is(Blocks.POINTED_DRIPSTONE)
                    || state.is(Blocks.END_PORTAL) || state.is(Blocks.END_GATEWAY) || state.is(Blocks.NETHER_PORTAL)
                    || (!additionalHazards.isEmpty()
                        && additionalHazards.contains(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString()))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasAdjacentCactus(ServerLevel level, BlockPos feet) {
        for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-1, 0, -1), feet.offset(1, 1, 1))) {
            if (level.getBlockState(pos).is(Blocks.CACTUS)) return true;
        }
        return false;
    }

    /** Carpets are thin walkable surfaces, unlike obstructing solid blocks. */
    static boolean isWalkableCarpet(BlockState state) {
        return state.getBlock() instanceof CarpetBlock;
    }

    /** The teleport target must be above carpet, not embedded in its 1/16-block collision. */
    public static Vec3 safeLandingPosition(ServerLevel level, BlockPos feet) {
        Vec3 base = Vec3.atBottomCenterOf(feet);
        BlockState state = level.getBlockState(feet);
        if (isWalkableCarpet(state)) {
            return base.add(0.0D, carpetLift(state, level, feet), 0.0D);
        }
        return base;
    }

    static double carpetLift(BlockState state, net.minecraft.world.level.BlockGetter level, BlockPos feet) {
        return isWalkableCarpet(state) ? state.getCollisionShape(level, feet).max(net.minecraft.core.Direction.Axis.Y) : 0;
    }

    public static boolean isSafeAt(ServerLevel level, BlockPos feet) {
        if (feet.getY() <= level.getMinBuildHeight() || feet.getY() + 1 >= level.getMaxBuildHeight()) return false;
        // Leaves, slabs, glass, and other non-full blocks can support a player.
        // Rendering solidity is NOT a safe criterion for whether a floor exists.
        return !hasUnsafeArrivalBlock(level, new AABB(feet.below()).expandTowards(0, 2, 0), true)
                && !hasAdjacentCactus(level, feet)
                && !level.getBlockState(feet.below()).getCollisionShape(level, feet.below()).isEmpty()
                && (level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                    || isWalkableCarpet(level.getBlockState(feet)))
                && level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty()
                && level.getFluidState(feet).isEmpty()
                && level.getFluidState(feet.above()).isEmpty();
    }
}
