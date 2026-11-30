package com.adventurersbag.dimension;

import com.adventurersbag.AdventurersBagMod;
import com.adventurersbag.compat.McaFollowers;
import com.adventurersbag.data.BagWorldDataManager;
import com.adventurersbag.network.BagUiPackets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Preflights nearby companions as complete passenger groups before moving the player. */
public final class BagCompanions {
    private BagCompanions() {}
    private static final String DISABLED = "adventurersbag:companions_disabled";

    public static void register() {
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract event) -> {
            var player=event.getEntity();
            if(!player.isShiftKeyDown() || !(event.getItemStack().getItem() instanceof com.adventurersbag.item.BagItem))return;
            // Consume the gesture on both sides so villagers, pets and vehicles do not also interact.
            event.setCanceled(true);
            event.setCancellationResult(net.minecraft.world.InteractionResult.sidedSuccess(player.level().isClientSide()));
            if(player instanceof ServerPlayer server) sendInside(server,event.getItemStack(),event.getTarget());
        });
    }

    private static void sendInside(ServerPlayer player, net.minecraft.world.item.ItemStack stack, Entity clicked) {
        var db=BagWorldDataManager.get();
        var id=com.adventurersbag.item.BagItem.getBagId(stack);
        var record=id==null?null:db.getRecord(id);
        if(player.isSpectator() || !player.isAlive() || !com.adventurersbag.item.BagItem.isCurrent(stack,db)
                || record==null || !record.getOwnerId().equals(player.getUUID())
                || com.adventurersbag.rooms.BagAccess.inDimension(player).ordinal()
                    < com.adventurersbag.data.BagWorldData.Access.BUILD.ordinal()) {
            fail(player,"You must own this bag and have permission to move entities here.");return;
        }
        var root=clicked.getRootVehicle();
        var members=root.getSelfAndPassengers().toList();
        if(!com.adventurersbag.config.BagConfigFiles.hostileTransport() && members.stream().anyMatch(e -> e instanceof net.minecraft.world.entity.monster.Enemy || e.getType().getCategory()==net.minecraft.world.entity.MobCategory.MONSTER)) {
            fail(player,"Hostile-mob transport is disabled by the server.");return;
        }
        if(!(root instanceof net.minecraft.world.entity.LivingEntity || root instanceof Boat
                || root instanceof net.minecraft.world.entity.vehicle.AbstractMinecart)
                || members.stream().anyMatch(e -> e instanceof net.minecraft.world.entity.player.Player
                    || e instanceof com.adventurersbag.entity.BagMaker
                    || e instanceof com.adventurersbag.entity.PlacedBag
                    || e instanceof Leashable leash && leash.isLeashed() && leash.getLeashHolder()!=player
                    || e instanceof TamableAnimal pet && pet.isTame() && !player.getUUID().equals(pet.getOwnerUUID()))) {
            fail(player,"This entity or one of its passengers cannot be sent into your bag.");return;
        }
        var contents=new net.minecraft.nbt.CompoundTag();
        if(!root.save(contents) || com.adventurersbag.treasure.StructureMoveTransport.containsBag(contents)) {
            fail(player,"Remove bags from this entity or its passengers before sending it inside.");return;
        }
        var target=com.adventurersbag.menu.BagMakerMenu.levelFor(player,record);
        if(target==null || target==player.serverLevel() || BagInteriorData.get(target).setupPending()) {
            fail(player,"Finish setting up the bag and send entities from outside its dimension.");return;
        }
        if(root.level()!=player.level() || clicked.distanceToSqr(player)>64
                || members.stream().anyMatch(e -> !e.isAlive() || !e.canUsePortal(true)
                    || !e.canChangeDimensions(player.serverLevel(),target))) {
            fail(player,"This entity cannot travel to the bag right now.");return;
        }
        var entrance=BagTravel.fixedSafeArrival(target);
        var landing=entrance==null?null:findLanding(target,entrance,root,members,List.of());
        if(landing==null){fail(player,"Clear a safe landing area near the bag entrance first.");return;}
        var snapshots=members.stream().map(e -> new Member(e,e.position(),e.getYRot(),e.getXRot(),
                e.getVehicle()==null?null:e.getVehicle().getUUID(),false)).toList();
        var group=new Group(root,landing,root instanceof Leashable leash && leash.getLeashHolder()==player,snapshots);
        var trip=new Trip(player,player.serverLevel(),target,List.of(group),List.of());
        if(!trip.move())return;
        // A lead cannot connect across dimensions. Return it at the player's feet after success.
        if(group.leashed) player.spawnAtLocation(net.minecraft.world.item.Items.LEAD);
        trip.finish();
        fail(player,"Sent "+clicked.getDisplayName().getString()+" into your bag near its entrance.");
    }

    public static boolean enabled(ServerPlayer player) { return !player.getPersistentData().getBoolean(DISABLED); }

    public static void toggle(ServerPlayer player) { player.getPersistentData().putBoolean(DISABLED, enabled(player)); }
    private record Member(Entity original, Vec3 position, float yaw, float pitch, UUID vehicle, boolean mcaFollower) {}
    private record Group(Entity root, Vec3 landing, boolean leashed, List<Member> members) {}
    private record RiderJourney(ServerPlayer rider, List<BagReturnPointStore.Point> history,
                                BagReturnPointStore.Point source, boolean fromBag, boolean intoBag) {}

    public static Trip prepare(ServerPlayer player, ServerLevel target, Vec3 arrival, boolean allowed) {
        var source = player.serverLevel();
        var groups = new ArrayList<Group>();
        Entity mount = player.isPassenger() ? player.getRootVehicle() : null;
        if (!allowed) {
            if (mount != null) {
                fail(player, "You need owner access to take your mount through this bag.");
                return null;
            }
            return new Trip(player, source, target, groups, List.of());
        }
        var candidates = new ArrayList<Entity>();
        if (mount != null) candidates.add(mount);
        if (enabled(player)) {
            for (var entity : source.getEntities((Entity) null, player.getBoundingBox().inflate(8)))
                if (entity != mount && eligibleRoot(entity, player)) candidates.add(entity);
        }
        var riders = new ArrayList<RiderJourney>();
        var reserved = new ArrayList<AABB>();
        if (mount == null) reserved.add(player.getBoundingBox().move(arrival.subtract(player.position())));
        for (var entity : candidates) {
            var members = entity.getSelfAndPassengers().toList();
            if(!com.adventurersbag.config.BagConfigFiles.hostileTransport() && members.stream().anyMatch(e -> e instanceof net.minecraft.world.entity.monster.Enemy || e.getType().getCategory()==net.minecraft.world.entity.MobCategory.MONSTER)) {
                fail(player,"Hostile-mob transport is disabled. Leave the hostile mob behind before traveling.");return null;
            }
            if (members.stream().anyMatch(member -> !member.isAlive() || !member.canUsePortal(true) || !member.canChangeDimensions(source, target))) {
                fail(player, "A mount, companion, or passenger cannot travel to this dimension.");
                return null;
            }
            for (var member : members) {
                if (member instanceof ServerPlayer rider && rider != player) {
                    var journey = riderJourney(rider, target);
                    if (journey == null) {
                        fail(player, rider.getDisplayName().getString() + " needs permission to enter the bag, or must dismount.");
                        return null;
                    }
                    riders.add(journey);
                }
            }
            Vec3 landing = findLanding(target, BlockPos.containing(arrival), entity, members, reserved);
            if (landing == null) {
                fail(player, "There is not enough landing space for " + entity.getDisplayName().getString()
                        + " and its passengers. Clear space, or leave it tied to a fence.");
                return null;
            }
            var snapshots = members.stream().map(member -> new Member(member, member.position(), member.getYRot(),
                    member.getXRot(), member.getVehicle() == null ? null : member.getVehicle().getUUID(),
                    member instanceof Mob mob && McaFollowers.follows(mob, player))).toList();
            Vec3 offset = landing.subtract(entity.position());
            for (var member : members) reserved.add(member.getBoundingBox().move(offset));
            groups.add(new Group(entity, landing, entity instanceof Leashable leash && leash.getLeashHolder() == player, snapshots));
        }
        return new Trip(player, source, target, List.copyOf(groups), List.copyOf(riders));
    }

    static List<BagReturnPointStore.Point> riderHistory(List<BagReturnPointStore.Point> history,
            BagReturnPointStore.Point source, net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> target,
            boolean fromBag, boolean intoBag) {
        return intoBag ? BagReturnPointStore.entryHistory(history, source, target, fromBag)
                : BagReturnPointStore.normalized(history, target);
    }

    private static RiderJourney riderJourney(ServerPlayer rider, ServerLevel target) {
        var database = BagWorldDataManager.get();
        var bag = database.getRecordByDimension(target.dimension().location());
        if (bag != null && com.adventurersbag.rooms.BagAccess.get(rider, bag.getBagId())
                == com.adventurersbag.data.BagWorldData.Access.NONE) return null;
        boolean fromBag = database.getRecordByDimension(rider.level().dimension().location()) != null;
        var source = new BagReturnPointStore.Point(rider.level().dimension(), rider.position(), rider.getYRot(), rider.getXRot(),
                rider.isUnderWater() || rider.level().getFluidState(rider.blockPosition()).is(net.minecraft.tags.FluidTags.WATER));
        var history = riderHistory(BagReturnPointStore.history(rider), source, target.dimension(), fromBag, bag != null);
        return history == null ? null : new RiderJourney(rider, history, source, fromBag, bag != null);
    }

    private static boolean eligibleRoot(Entity entity, ServerPlayer player) {
        if (!entity.isAlive() || entity.isPassenger() || entity.distanceToSqr(player) > 64) return false;
        boolean leashed = entity instanceof Leashable leash && leash.getLeashHolder() == player;
        if (entity instanceof Boat) return leashed;
        if (!(entity instanceof Mob mob) || entity.isVehicle()) return false;
        if (leashed) return true;
        if (mob.isLeashed()) return false;
        return mob instanceof TamableAnimal pet && followsPet(pet.isTame(), pet.getOwnerUUID(), player.getUUID(),
                pet.isOrderedToSit(), pet.isInSittingPose()) || McaFollowers.follows(mob, player);
    }

    static boolean followsPet(boolean tame, UUID owner, UUID player, boolean orderedToSit, boolean sitting) {
        return tame && player.equals(owner) && !orderedToSit && !sitting;
    }

    private static Vec3 findLanding(ServerLevel target, BlockPos arrival, Entity root, List<Entity> members, List<AABB> reserved) {
        boolean bagDimension = BagWorldDataManager.get().getRecordByDimension(target.dimension().location()) != null;
        for (var pos : BlockPos.withinManhattan(arrival, 5, 2, 5)) {
            if (pos.distManhattan(arrival) > 7 || !target.hasChunkAt(pos) || !BagTravel.isSafeAt(target, pos)) continue;
            Vec3 landing = BagTravel.safeLandingPosition(target, pos);
            Vec3 offset = landing.subtract(root.position());
            boolean clear = true;
            for (var member : members) {
                AABB box = member.getBoundingBox().move(offset);
                if (!target.getWorldBorder().isWithinBounds(box) || box.minY <= target.getMinBuildHeight()
                        || box.maxY >= target.getMaxBuildHeight() || !target.noCollision(member, box)
                        || !target.getEntities((Entity) null, box).isEmpty()
                        || reserved.stream().anyMatch(box::intersects) || !insideUnlocked(target, box, bagDimension)) {
                    clear = false;
                    break;
                }
            }
            if (!clear) continue;
            // Wide boats need support across their footprint, including on carpeted floors.
            var footprint = root.getBoundingBox().move(offset);
            int y = pos.getY() - 1;
            for (int x = (int) Math.floor(footprint.minX + 0.001); x <= Math.floor(footprint.maxX - 0.001) && clear; x++) {
                for (int z = (int) Math.floor(footprint.minZ + 0.001); z <= Math.floor(footprint.maxZ - 0.001); z++) {
                    if (!BagTravel.isSafeAt(target, new BlockPos(x, y + 1, z))) { clear = false; break; }
                }
            }
            if (clear) return landing;
        }
        return null;
    }

    private static boolean insideUnlocked(ServerLevel target, AABB box, boolean bagDimension) {
        for (var pos : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ),
                BlockPos.containing(box.maxX - 0.001, box.maxY - 0.001, box.maxZ - 0.001))) {
            if (!target.hasChunkAt(pos) || !target.getFluidState(pos).isEmpty()
                    || (bagDimension && !BagUnlockedChunksData.forLevel(target).isUnlocked(pos.getX() >> 4, pos.getZ() >> 4))) return false;
        }
        return true;
    }

    private static void fail(ServerPlayer player, String message) {
        if (player.containerMenu instanceof com.adventurersbag.menu.ReadOnlyBagMenu) BagUiPackets.sendError(player, message);
        player.displayClientMessage(Component.literal(message), true);
    }

    public static final class Trip {
        private final ServerPlayer player;
        private final ServerLevel source, target;
        private final List<Group> groups;
        private final List<RiderJourney> riders;
        private Trip(ServerPlayer player, ServerLevel source, ServerLevel target, List<Group> groups, List<RiderJourney> riders) {
            this.player = player; this.source = source; this.target = target; this.groups = groups; this.riders = riders;
        }

        // ServerLevel.getEntity only sees accessible sections. A just-returned entity can
        // already be saved in the destination while that lookup still returns null.
        private final Map<UUID, Entity> transferred = new HashMap<>();
        private boolean playerMovedWithMount;
        public boolean movedPlayer() { return playerMovedWithMount; }

        public boolean move() {
            try {
                for (var group : groups) {
                    if (group.leashed && group.root instanceof Leashable leash) leash.dropLeash(true, false);
                    var moved = group.root.changeDimension(new DimensionTransition(target, group.landing, Vec3.ZERO,
                            group.root.getYRot(), group.root.getXRot(), this::trackArrival));
                    if (moved == null) throw new IllegalStateException("A companion's travel was refused.");
                    for (var member : group.members) {
                        var arrived = transferred.get(member.original.getUUID());
                        if (arrived == null || arrived.isRemoved() || !arrived.isAddedToLevel() || arrived.level() != target || member.vehicle != null
                                && (arrived.getVehicle() == null || !arrived.getVehicle().getUUID().equals(member.vehicle)))
                            throw new IllegalStateException("A passenger could not travel with its mount or vehicle.");
                    }
                    if (group.members.stream().anyMatch(member -> member.original == player)) playerMovedWithMount = true;
                }
                return true;
            } catch (RuntimeException failure) {
                rollback();
                fail(player, "Companion travel failed. Travel was canceled; check your companions before trying again.");
                AdventurersBagMod.LOGGER.debug("Companion travel failed", failure);
                return false;
            }
        }

        private void trackArrival(Entity entity) {
            // Called for each passenger as well as the root, including partial moves.
            transferred.put(entity.getUUID(), entity);
        }

        public void finish() {
            for (var journey : riders) {
                BagReturnPointStore.restore(journey.rider, journey.history);
                if (!journey.fromBag && journey.intoBag) BagReturnPointStore.rememberOrigin(journey.rider, journey.source);
                if (journey.intoBag) journey.rider.sendSystemMessage(Component.literal("Use /ab leave to return."));
            }
            for (var group : groups) {
                var root = transferred.get(group.root.getUUID());
                if (group.leashed && root instanceof Leashable leash && root.level()==player.level()) leash.setLeashedTo(player, true);
                for (var member : group.members) {
                    var entity = transferred.get(member.original.getUUID());
                    if (member.mcaFollower && entity instanceof Mob mob) McaFollowers.resume(mob, player);
                    if (entity != null) entity.fallDistance = 0;
                }
            }
        }

        public void rollback() {
            playerMovedWithMount = false;
            var restored = new HashMap<UUID, Entity>();
            for (var group : groups) {
                // References remain valid even while destination sections are hidden.
                for (var member : group.members) {
                    var entity = transferred.get(member.original.getUUID());
                    if (entity != null && !entity.isRemoved()) entity.ejectPassengers();
                }
                for (var member : group.members) {
                    Entity entity = member.original;
                    if (entity.isRemoved() || entity.level() != source) {
                        entity = transferred.get(member.original.getUUID());
                        if (entity != null && !entity.isRemoved()) {
                            entity = entity.changeDimension(new DimensionTransition(source, member.position, Vec3.ZERO,
                                    member.yaw, member.pitch, DimensionTransition.DO_NOTHING));
                        }
                    }
                    if (entity == null || entity.isRemoved() || entity.level() != source || !entity.isAddedToLevel()) {
                        AdventurersBagMod.LOGGER.error("Companion {} could not return after canceled travel", member.original.getUUID());
                        continue;
                    }
                    restored.put(entity.getUUID(), entity);
                    if (member.mcaFollower && entity instanceof Mob mob) McaFollowers.resume(mob, player);
                }
                for (var member : group.members) {
                    var entity = restored.get(member.original.getUUID());
                    var vehicle = member.vehicle == null ? null : restored.get(member.vehicle);
                    if (entity != null && vehicle != null && entity.getVehicle() != vehicle) entity.startRiding(vehicle, true);
                }
                var root = restored.get(group.root.getUUID());
                if (group.leashed && root instanceof Leashable leash && root.level()==player.level()) leash.setLeashedTo(player, true);
            }
        }
    }
}
