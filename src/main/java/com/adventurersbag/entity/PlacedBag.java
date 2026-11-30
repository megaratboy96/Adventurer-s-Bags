package com.adventurersbag.entity;

import com.adventurersbag.AdventurersBagMod;
import com.adventurersbag.data.BagWorldData;
import com.adventurersbag.data.BagWorldDataManager;
import com.adventurersbag.item.BagItem;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.UUID;
import java.util.function.Supplier;

public final class PlacedBag extends Entity {
    public static final DeferredRegister<EntityType<?>> TYPES =
            DeferredRegister.create(Registries.ENTITY_TYPE, AdventurersBagMod.MOD_ID);
    public static final Supplier<EntityType<PlacedBag>> TYPE = TYPES.register("placed_bag",
            () -> EntityType.Builder.<PlacedBag>of(PlacedBag::new, MobCategory.MISC)
                    .sized(0.58f, 0.6f).fireImmune().clientTrackingRange(8)
                    .build("adventurersbag:placed_bag"));

    private static final EntityDataAccessor<Boolean> WALL_HUNG =
            SynchedEntityData.defineId(PlacedBag.class, EntityDataSerializers.BOOLEAN);

    private static final EntityDataAccessor<Integer> DYE_COLOR =
            SynchedEntityData.defineId(PlacedBag.class, EntityDataSerializers.INT);

    public int dyeColor() { return entityData.get(DYE_COLOR); }

    public boolean wallHung() { return entityData.get(WALL_HUNG); }
    public void setWallHung(boolean hung) { entityData.set(WALL_HUNG, hung); }

    private ItemStack bag = ItemStack.EMPTY;

    public PlacedBag(EntityType<?> type, Level level) {
        super(type, level);
        setNoGravity(true);
        setInvulnerable(true);
    }

    public void setBag(ItemStack stack) {
        bag = stack.copyWithCount(1);
        entityData.set(DYE_COLOR, BagItem.dyeRgb(bag));
    }

    @Override public boolean isPickable() { return !isRemoved(); }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (player.isSpectator()) return InteractionResult.PASS;
        if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.SUCCESS;
        var database = BagWorldDataManager.get();
        var held = player.getItemInHand(hand);
        if (held.getItem() instanceof net.minecraft.world.item.DyeItem dye && BagItem.isCurrent(bag, database)
                && (ownedBy(player, database) || canManageDisplay(serverPlayer, database))) {
            BagItem.dye(bag, dye);
            BagItem.observeColor(serverPlayer, bag);
            entityData.set(DYE_COLOR, BagItem.dyeRgb(bag));
            if (!player.getAbilities().instabuild) held.shrink(1);
            return InteractionResult.CONSUME;
        }
        if (player.isShiftKeyDown()) return pickUp(serverPlayer, database);
        BagItem.observeColor(serverPlayer, bag);
        return BagItem.open(serverPlayer, bag) ? InteractionResult.CONSUME : InteractionResult.FAIL;
    }

    @Override
    public InteractionResult interactAt(Player player, net.minecraft.world.phys.Vec3 hit, InteractionHand hand) {
        return player.isShiftKeyDown() ? interact(player, hand) : InteractionResult.PASS;
    }

    private InteractionResult pickUp(ServerPlayer player, BagWorldData database) {
        if (!ownedBy(player, database) && !canManageDisplay(player, database)) {
            player.displayClientMessage(net.minecraft.network.chat.Component.literal(database.isShopDisplay(BagItem.getBagId(bag))
                    ? "Only operators can pick up shop displays." : "Only the bag owner can pick it up."), true);
            return InteractionResult.FAIL;
        }
        if (!player.getInventory().add(bag.copy())) {
            player.displayClientMessage(net.minecraft.network.chat.Component.literal("Make room in your inventory to pick up the bag."), true);
            return InteractionResult.FAIL;
        }
        discard();
        return InteractionResult.CONSUME;
    }

    public static void onAttack(net.neoforged.neoforge.event.entity.player.AttackEntityEvent event) {
        if (!(event.getTarget() instanceof PlacedBag bag) || !event.getEntity().isShiftKeyDown()) return;
        event.setCanceled(true);
        if (event.getEntity() instanceof ServerPlayer player && !player.isSpectator())
            bag.pickUp(player, BagWorldDataManager.get());
    }

    private boolean canManageDisplay(ServerPlayer player, BagWorldData database) {
        return player.hasPermissions(2) && BagItem.isCurrent(bag, database)
                && database.isShopDisplay(BagItem.getBagId(bag));
    }

    private boolean ownedBy(Player player, BagWorldData database) {
        return BagItem.isCurrent(bag, database)
                && database.getRecord(BagItem.getBagId(bag)).getOwnerId().equals(player.getUUID());
    }

    public static boolean accessible(Player player, UUID id, BagWorldData database) {
        return com.adventurersbag.block.BagBlock.accessible(player, id, database)
                || !player.isSpectator() && !player.level().getEntitiesOfClass(PlacedBag.class,
                player.getBoundingBox().inflate(5), bag -> player.distanceToSqr(bag) <= 25
                        && id.equals(BagItem.getBagId(bag.bag)) && BagItem.isCurrent(bag.bag, database)
                        && database.access(id, player.getUUID()) != BagWorldData.Access.NONE).isEmpty();
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(WALL_HUNG, false);
        builder.define(DYE_COLOR, -1);
    }

    @Override protected void readAdditionalSaveData(CompoundTag tag) {
        setWallHung(tag.getBoolean("WallHung"));
        setBag(ItemStack.parseOptional(registryAccess(), tag.getCompound("Bag")));
    }

    @Override protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putBoolean("WallHung", wallHung());
        tag.put("Bag", bag.saveOptional(registryAccess()));
    }
}
