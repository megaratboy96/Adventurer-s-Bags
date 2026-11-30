package com.adventurersbag.entity;

import com.adventurersbag.AdventurersBagMod;
import net.minecraft.core.BlockPos;
import com.adventurersbag.dimension.BagTravel;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import com.adventurersbag.menu.BagMakerMenu;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

public final class BagMaker extends PathfinderMob {
    public static final DeferredRegister<EntityType<?>> TYPES =
            DeferredRegister.create(Registries.ENTITY_TYPE, AdventurersBagMod.MOD_ID);
    public static final Supplier<EntityType<BagMaker>> TYPE = TYPES.register("bag_maker",
            () -> EntityType.Builder.of(BagMaker::new, MobCategory.MISC)
                    .sized(0.6f, 1.8f).fireImmune().clientTrackingRange(8)
                    .build("adventurersbag:bag_maker"));

    private BlockPos safePosition;
    private BlockPos shopOrigin, shopSize, shopBed;
    private Rotation shopRotation = Rotation.NONE;

    public com.adventurersbag.dimension.ShopSampleRooms.Room sampleAt(BlockPos pos) {
        if (shopOrigin == null || !(level() instanceof ServerLevel server)) return null;
        return server.getStructureManager().get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                        AdventurersBagMod.MOD_ID, legacyShop() ? "bagmaker_shop_legacy" : "bagmaker_shop"))
                .flatMap(template -> template.filterBlocks(shopOrigin,
                        new net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings().setRotation(shopRotation),
                        com.adventurersbag.block.BagBlock.BLOCK.get()).stream().filter(block -> block.pos().equals(pos)).findFirst())
                .filter(block -> block.nbt() != null && block.nbt().contains("Color"))
                .map(block -> com.adventurersbag.dimension.ShopSampleRooms.forDisplayColor(block.nbt().getInt("Color")))
                .orElse(null);
    }

    public boolean containsShopDisplay(BlockPos pos) {
        return sampleAt(pos) != null;
    }

    void bindShop(BlockPos origin, BlockPos size, BlockPos bed, Rotation rotation) {
        shopRotation = rotation;
        shopOrigin = origin;
        shopSize = size;
        shopBed = bed;
        restrictTo(shopPosition(size.getX() / 2, 1, size.getZ() / 2), 5);
    }

    private BlockPos shopPosition(int x, int y, int z) {
        return shopOrigin.offset(new BlockPos(x, y, z).rotate(shopRotation));
    }

    private boolean awaitingVoidRescue;

    public BagMaker(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        setPersistenceRequired();
    }

    public static void registerAttributes(EntityAttributeCreationEvent event) {
        event.put(TYPE.get(), createMobAttributes().add(net.minecraft.world.entity.ai.attributes.Attributes.FOLLOW_RANGE, 40.0).build());
    }

    public static void onLeaveLevel(net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent event) {
        if (!(event.getEntity() instanceof BagMaker maker) || !(event.getLevel() instanceof ServerLevel level)) return;
        var reason = maker.getRemovalReason();
        if (reason != null && reason.shouldDestroy()) maker.report(level, "was removed (" + reason + ")");
    }

    private void report(ServerLevel level, String outcome) {
        String message = "The Bag Maker " + outcome + " at " + blockPosition().toShortString()
                + " in " + level.dimension().location() + ".";
        AdventurersBagMod.LOGGER.warn("{} Entity UUID: {}", message, getUUID());
        level.getServer().getPlayerList().broadcastSystemMessage(
                net.minecraft.network.chat.Component.literal(message), false);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new LookAtPlayerGoal(this, Player.class, 8));
        goalSelector.addGoal(1, new RandomLookAroundGoal(this));
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer serverPlayer && !player.isSpectator()) {
            if (serverPlayer.hasPermissions(2) && player.isShiftKeyDown()) {
                var held = player.getItemInHand(hand);
                if (held.is(net.minecraft.world.item.Items.LEATHER)) return createDisplay(serverPlayer, null);
                if (held.getItem() instanceof net.minecraft.world.item.DyeItem dye) return createDisplay(serverPlayer, dye);
            }
            getNavigation().stop();
            BagMakerMenu.open(serverPlayer, this, -1);
        }
        return InteractionResult.sidedSuccess(level().isClientSide);
    }

    private InteractionResult createDisplay(ServerPlayer player, net.minecraft.world.item.DyeItem dye) {
        int slot = player.getInventory().getFreeSlot();
        if (slot < 0) {
            player.displayClientMessage(net.minecraft.network.chat.Component.literal("Make room for the display bag."), true);
            return InteractionResult.FAIL;
        }
        var record = new com.adventurersbag.data.BagRecord(java.util.UUID.randomUUID(), getUUID(), null,
                new com.adventurersbag.inventory.LogicalInventory(false));
        if (!com.adventurersbag.data.BagWorldDataManager.get().registerShopDisplay(record))
            return InteractionResult.FAIL;
        var stack = com.adventurersbag.item.BagItem.create(record);
        if (dye != null) com.adventurersbag.item.BagItem.dye(stack, dye);
        stack.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                net.minecraft.network.chat.Component.literal("Shop Display Bag"));
        player.getInventory().setItem(slot, stack);
        player.displayClientMessage(net.minecraft.network.chat.Component.literal("Sneak-use the display bag to place it."), true);
        return InteractionResult.CONSUME;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        return false;
    }

    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        return true;
    }

    @Override
    public void kill() {
        // The kill command calls this directly, bypassing hurt().
    }

    public void removeByOperator() {
        if (!(level() instanceof ServerLevel) || isRemoved()) return;
        if (isSleeping()) stopSleeping();
        super.remove(RemovalReason.DISCARDED);
    }

    @Override
    public void remove(RemovalReason reason) {
        // Unloading and dimension changes still need to update entity tracking.
        if (!level().isClientSide && reason.shouldDestroy()) return;
        super.remove(reason);
    }

    @Override
    public void setHealth(float health) {
        super.setHealth(getMaxHealth());
    }

    @Override
    public void die(DamageSource source) {
    }

    @Override
    public void thunderHit(ServerLevel level, LightningBolt lightning) {
    }

    @Override
    public boolean startRiding(Entity vehicle, boolean force) {
        return false;
    }

    @Override
    public boolean canUsePortal(boolean allowPassengers) {
        return false;
    }

    @Override
    public PushReaction getPistonPushReaction() {
        return PushReaction.BLOCK;
    }

    @Override
    public boolean ignoreExplosion(Explosion explosion) {
        return true;
    }

    @Override
    public boolean isPushable() {
        return !isSleeping() && super.isPushable();
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel serverLevel)) return;
        if (shopBed != null) {
            updateShopRoutine(serverLevel);
        }
        if (awaitingVoidRescue && tickCount % 100 == 0) {
            onBelowWorld();
            return;
        }
        if (onGround() && BagTravel.isSafeAt(serverLevel, blockPosition())) {
            safePosition = blockPosition();
            awaitingVoidRescue = false;
            setNoGravity(false);
        } else if (getY() < serverLevel.getMinBuildHeight() - 8) {
            onBelowWorld();
        }
    }

    private static final int MIDDAY_START = 6000;
    private static final int MIDDAY_END = 8000;
    private static final int SHELF_WALK_TIMEOUT = 160;
    private static final int SHELF_PAUSE = 100;
    private long lastShelfDay = Long.MIN_VALUE;
    private long shelfWalkStarted = -1;
    private long shelfPauseUntil = -1;

    private void updateShopRoutine(ServerLevel level) {
        boolean night = level.isNight();
        if (tickCount % 40 == 0) com.adventurersbag.block.BagMakerBed.reserve(level, shopBed);
        boolean waking = !night && isSleeping();
        if (waking) {
            stopSleeping();
            getNavigation().stop();
        }
        if (isSleeping()) return;
        if (level.players().stream().anyMatch(this::isTradingWith)) {
            stopShelfVisit();
            bedRouteActive = false;
            getNavigation().stop();
            return;
        }
        if (night) {
            stopShelfVisit();
            if (tickCount % 40 != 0) return;
            deskReturnChecks = 0;
            if (level.getBlockState(shopBed).getBlock() instanceof net.minecraft.world.level.block.BedBlock) {
                if (Math.abs(blockPosition().getY() - shopBed.getY()) <= 1
                        && position().distanceToSqr(Vec3.atCenterOf(shopBed)) < 6.25) {
                    getNavigation().stop();
                    startSleeping(shopBed);
                } else if (getNavigation().isDone() || !bedRouteActive) {
                    getNavigation().stop();
                    bedRouteActive = walkToShopBed(level);
                }
            }
            return;
        }
        if (bedRouteActive) getNavigation().stop();
        bedRouteActive = false;
        if (visitShelves(level)) return;
        if (waking || tickCount % 40 == 0) walkToShopDesk(level);
    }

    private boolean isTradingWith(ServerPlayer player) {
        var menu = player.containerMenu;
        return (menu instanceof BagMakerMenu shop && shop.isFor(this)
                || menu instanceof com.adventurersbag.menu.BagExpansionPlannerMenu planner && planner.isFor(this))
                && menu.stillValid(player);
    }

    private boolean visitShelves(ServerLevel level) {
        long now = level.getGameTime();
        long day = Math.floorDiv(level.getDayTime(), 24000L);
        long timeOfDay = Math.floorMod(level.getDayTime(), 24000L);
        BlockPos shelfStop = legacyShop() ? shopPosition(6, 2, 4) : shopPosition(5, 1, 3);
        if (shelfWalkStarted < 0) {
            if (tickCount % 40 != 0 || timeOfDay < MIDDAY_START || timeOfDay >= MIDDAY_END
                    || day == lastShelfDay || !BagTravel.isSafeAt(level, shelfStop)
                    || position().distanceToSqr(Vec3.atBottomCenterOf(counterPosition())) > 1) return false;
            lastShelfDay = day;
            var path = getNavigation().createPath(shelfStop, 0);
            if (path == null || !path.canReach()) return false;
            // Keep the route inside the shop even if doors or furniture have changed.
            for (int i = 0; i < path.getNodeCount(); i++) {
                var node = path.getNode(i);
                var local = new BlockPos(node.x, node.y, node.z).subtract(shopOrigin)
                        .rotate(shopRotation == Rotation.CLOCKWISE_90 ? Rotation.COUNTERCLOCKWISE_90 : Rotation.NONE);
                if (local.getX() < 2 || local.getX() > 11
                        || local.getZ() < 2 || local.getZ() > 10
                        || node.y < shelfStop.getY() || node.y > shelfStop.getY() + 1) return false;
            }
            if (!getNavigation().moveTo(path, 0.65)) return false;
            shelfWalkStarted = now;
            return true;
        }
        if (shelfPauseUntil >= 0) {
            if (now < shelfPauseUntil) {
                getLookControl().setLookAt(Vec3.atCenterOf(shopPosition(6, 3, 3)));
                return true;
            }
        } else if (position().distanceToSqr(Vec3.atBottomCenterOf(shelfStop)) < 0.75) {
            getNavigation().stop();
            shelfPauseUntil = now + SHELF_PAUSE;
            return true;
        } else if (!getNavigation().isDone() && now - shelfWalkStarted < SHELF_WALK_TIMEOUT) {
            return true;
        }
        stopShelfVisit();
        return false;
    }

    private void stopShelfVisit() {
        if (shelfWalkStarted >= 0) getNavigation().stop();
        shelfWalkStarted = shelfPauseUntil = -1;
    }

    private int deskReturnChecks;
    private Vec3 lastDeskRoutePosition;

    private boolean legacyShop() {
        return shopSize != null && shopSize.getX() != 12;
    }

    BlockPos counterPosition() {
        return legacyShop() ? shopPosition(7, 2, 6) : shopPosition(6, 1, 5);
    }

    private void walkToShopDesk(ServerLevel level) {
        BlockPos desk = counterPosition();
        if (!BagTravel.isSafeAt(level, desk)) {
            deskReturnChecks = 0;
            lastDeskRoutePosition = null;
            return;
        }
        Vec3 destination = BagTravel.safeLandingPosition(level, desk);
        if (position().distanceToSqr(destination) < 0.25) {
            getNavigation().stop();
            deskReturnChecks = 0;
            lastDeskRoutePosition = null;
            return;
        }

        boolean moving = !getNavigation().isDone() && lastDeskRoutePosition != null
                && position().distanceToSqr(lastDeskRoutePosition) > 0.25;
        lastDeskRoutePosition = position();
        if (moving) {
            deskReturnChecks = 0;
            return;
        }
        if (++deskReturnChecks >= 10 && level.noCollision(this, getBoundingBox().move(destination.subtract(position())))) {
            getNavigation().stop();
            teleportTo(destination.x, destination.y, destination.z);
            deskReturnChecks = 0;
            return;
        }
        if (getNavigation().isDone()) {
            var path = getNavigation().createPath(desk, 0);
            if (path != null && path.canReach()) getNavigation().moveTo(path, 0.65);
        }
    }

    private boolean bedRouteActive;

    private boolean walkToShopBed(ServerLevel level) {
        // Pathfind to standing space beside either half of the bed.
        var state = level.getBlockState(shopBed);
        var foot = shopBed.relative(state.getValue(net.minecraft.world.level.block.BedBlock.FACING).getOpposite());
        var targets = new java.util.HashSet<BlockPos>();
        for (var half : java.util.List.of(shopBed, foot)) {
            for (var direction : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                BlockPos target = half.relative(direction);
                if (BagTravel.isSafeAt(level, target)) targets.add(target);
            }
        }
        if (targets.isEmpty()) return false;
        var path = getNavigation().createPath(targets, 0);
        return path != null && path.canReach() && getNavigation().moveTo(path, 0.65);
    }

    @Override
    protected void onBelowWorld() {
        if (!(level() instanceof ServerLevel serverLevel)) return;
        BlockPos destination = safeSurface(serverLevel, blockPosition());
        if (destination == null) destination = safePosition;
        if (destination == null || !BagTravel.isSafeAt(serverLevel, destination)) {
            destination = safeSpawn(serverLevel);
        }
        if (destination == null && serverLevel != serverLevel.getServer().overworld()) {
            var overworld = serverLevel.getServer().overworld();
            var spawn = safeSpawn(overworld);
            if (spawn != null) {
                safePosition = null;
                if (changeDimension(new DimensionTransition(overworld, Vec3.atBottomCenterOf(spawn),
                        Vec3.ZERO, getYRot(), getXRot(), entity -> {})) instanceof BagMaker rescued) {
                    rescued.safePosition = spawn;
                    rescued.awaitingVoidRescue = false;
                    rescued.fallDistance = 0;
                    rescued.setNoGravity(false);
                    rescued.report(overworld, "was rescued from the void");
                    return;
                }
            }
        }
        if (destination != null) {
            Vec3 position = BagTravel.safeLandingPosition(serverLevel, destination);
            teleportTo(position.x, position.y, position.z);
            safePosition = destination;
            awaitingVoidRescue = false;
        } else {
            // Hold above the void if there is temporarily nowhere safe to land.
            teleportTo(getX(), serverLevel.getMinBuildHeight() + 2, getZ());
            awaitingVoidRescue = true;
        }
        setNoGravity(destination == null);
        setDeltaMovement(Vec3.ZERO);
        fallDistance = 0;
        if (!awaitingVoidRescue) report(serverLevel, "was rescued from the void");
    }

    private static BlockPos safeSpawn(ServerLevel level) {
        return safeSurface(level, level.getSharedSpawnPos());
    }

    private static BlockPos safeSurface(ServerLevel level, BlockPos center) {
        for (var column : BlockPos.spiralAround(center, 8, net.minecraft.core.Direction.EAST, net.minecraft.core.Direction.SOUTH)) {
            var feet = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column);
            if (BagTravel.isSafeAt(level, feet)) return feet;
        }
        return null;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (shopBed != null) {
            tag.putLong("ShopOrigin", shopOrigin.asLong());
            tag.putLong("ShopSize", shopSize.asLong());
            tag.putLong("ShopBed", shopBed.asLong());
            tag.putBoolean("ShopTurnsEastWest", shopRotation == Rotation.CLOCKWISE_90);
        }
        if (lastShelfDay != Long.MIN_VALUE) tag.putLong("LastShelfDay", lastShelfDay);
        if (awaitingVoidRescue) tag.putBoolean("AwaitingVoidRescue", true);
        if (safePosition != null) tag.putLong("SafePosition", safePosition.asLong());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        setPersistenceRequired();
        if (tag.contains("SafePosition")) {
            safePosition = BlockPos.of(tag.getLong("SafePosition"));
        }
        if (tag.contains("ShopBed")) bindShop(BlockPos.of(tag.getLong("ShopOrigin")),
                BlockPos.of(tag.getLong("ShopSize")), BlockPos.of(tag.getLong("ShopBed")),
                tag.getBoolean("ShopTurnsEastWest") ? Rotation.CLOCKWISE_90 : Rotation.NONE);
        lastShelfDay = tag.contains("LastShelfDay", net.minecraft.nbt.Tag.TAG_LONG) ? tag.getLong("LastShelfDay") : Long.MIN_VALUE;
        awaitingVoidRescue = tag.getBoolean("AwaitingVoidRescue");
        setNoGravity(awaitingVoidRescue);
    }
}
