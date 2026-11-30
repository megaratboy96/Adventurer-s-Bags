package com.adventurersbag.item;

import com.adventurersbag.data.BagRecord;
import com.adventurersbag.data.BagRefundData;
import com.adventurersbag.dimension.BagInteriorData;
import com.adventurersbag.inventory.LogicalInventory;
import com.adventurersbag.menu.BagMakerMenu;
import com.adventurersbag.data.BagExtrasData;
import com.adventurersbag.network.BagUiPackets;
import net.neoforged.neoforge.network.PacketDistributor;
import com.adventurersbag.dimension.BagDimensions;
import com.adventurersbag.menu.ReadOnlyBagPage;
import com.adventurersbag.menu.ReadOnlyBagMenu;
import net.minecraft.world.SimpleMenuProvider;

import com.adventurersbag.data.BagWorldData;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.core.Direction;
import com.adventurersbag.entity.PlacedBag;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.network.chat.Component;
import com.adventurersbag.data.BagWorldDataManager;
import net.minecraft.world.item.component.CustomData;

import java.util.List;
import java.util.UUID;

/**
 * Physical token for one permanent bag record.
 *
 * The database remains authoritative. The item only carries the bag UUID and
 * current recovery generation needed to locate and validate that record.
 */
public final class BagItem extends Item {

    private static final String TAG_BAG_ID = "BagId";
    private static final String TAG_RECOVERY_GENERATION = "RecoveryGeneration";
    private static final String TAG_DECORATION = "BagDecoration";

    public BagItem(Properties properties) {
        super(properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        if (isDecoration(stack)) {
            tooltip.add(Component.literal("Place on a block to display. Sneak-right-click with an empty hand to pick up.")
                    .withStyle(net.minecraft.ChatFormatting.GRAY));
        } else if (stack.get(DataComponents.CUSTOM_DATA) == null) {
            tooltip.add(Component.translatable("item.adventurersbag.adventurers_bag.creative_setup")
                    .withStyle(net.minecraft.ChatFormatting.GRAY));
        }
    }

    public static int dyeRgb(ItemStack stack) {
        var dye = stack.get(DataComponents.DYED_COLOR);
        return dye == null ? -1 : dye.rgb() & 0xFFFFFF;
    }

    public static ItemStack decoration(net.minecraft.world.item.DyeColor color) {
        ItemStack stack = new ItemStack(AdventurersBagItems.ADVENTURERS_BAG.get());
        CompoundTag tag = new CompoundTag();
        tag.putBoolean(TAG_DECORATION, true);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        var name = Component.literal(color == null ? "Leather Bag Display" : "Bag Display");
        if (color != null) {
            stack.set(DataComponents.DYED_COLOR, new net.minecraft.world.item.component.DyedItemColor(
                    color.getTextureDiffuseColor() & 0xFFFFFF, false));
            name = Component.translatable("color.minecraft." + color.getName()).append(" ").append(name);
        }
        stack.set(DataComponents.ITEM_NAME, name);
        return stack;
    }

    public static boolean isDecoration(ItemStack stack) {
        var tag = getTag(stack);
        return tag != null && tag.getBoolean(TAG_DECORATION);
    }

    public static void dye(ItemStack stack, net.minecraft.world.item.DyeItem dye) {
        stack.set(DataComponents.DYED_COLOR, new net.minecraft.world.item.component.DyedItemColor(
                dye.getDyeColor().getTextureDiffuseColor() & 0xFFFFFF, true));
    }

    public static void observeColor(ServerPlayer player, ItemStack stack) {
        var database = BagWorldDataManager.getIfInitialized();
        if (database != null && isCurrent(stack, database))
            BagExtrasData.forServer(player.getServer()).observeColor(getBagId(stack), dyeRgb(stack));
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, net.minecraft.world.entity.Entity entity,
                              int slot, boolean selected) {
        if (entity instanceof ServerPlayer player && player.tickCount % 20 == 0) observeColor(player, stack);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        var player = context.getPlayer();
        var stack = context.getItemInHand();
        boolean decoration = isDecoration(stack);
        if (player == null || (!decoration && !player.isShiftKeyDown()) || context.getClickedFace() == Direction.DOWN)
            return InteractionResult.PASS;

        var level = context.getLevel();
        var support = context.getClickedPos();
        var face = context.getClickedFace();
        boolean wall = face.getAxis().isHorizontal();
        var target = support.relative(face);
        if (level.isOutsideBuildHeight(target) || !level.getWorldBorder().isWithinBounds(target)
                || !level.getBlockState(support).isFaceSturdy(level, support, face)
                || !level.getBlockState(target).isAir()
                || !player.mayUseItemAt(target, face, stack)) return InteractionResult.FAIL;
        if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.SUCCESS;

        var database = BagWorldDataManager.get();
        if (com.adventurersbag.rooms.BagAccess.inDimension(player).ordinal() < BagWorldData.Access.BUILD.ordinal()
                || (!decoration && (!isCurrent(stack, database)
                || !(database.getRecord(getBagId(stack)).getOwnerId().equals(player.getUUID())
                    || (serverPlayer.hasPermissions(2) && database.isShopDisplay(getBagId(stack))))))
                || !level.mayInteract(serverPlayer, target)) return InteractionResult.FAIL;
        var facing = wall ? face : context.getHorizontalDirection().getOpposite();
        var state = com.adventurersbag.block.BagBlock.BLOCK.get().defaultBlockState()
                .setValue(com.adventurersbag.block.BagBlock.FACING, facing)
                .setValue(com.adventurersbag.block.BagBlock.WALL, wall);
        if (!level.isUnobstructed(state, target, net.minecraft.world.phys.shapes.CollisionContext.empty())
                || !level.getEntitiesOfClass(PlacedBag.class, new net.minecraft.world.phys.AABB(target)).isEmpty()
                || !level.setBlockAndUpdate(target, state)) return InteractionResult.FAIL;
        if (!(level.getBlockEntity(target) instanceof com.adventurersbag.block.BagBlock.Storage storage)) {
            level.removeBlock(target, false);
            return InteractionResult.FAIL;
        }
        observeColor(serverPlayer, stack);
        storage.setBag(stack);
        if (!decoration || !player.isCreative()) stack.shrink(1);
        return InteractionResult.CONSUME;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(
            Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) {
            return InteractionResultHolder.sidedSuccess(stack, true);
        }
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResultHolder.pass(stack);
        }

        if (serverPlayer.isCreative() && stack.get(DataComponents.CUSTOM_DATA) == null) {
            if (!BagWorldDataManager.get().canAcquireBag(serverPlayer.getUUID())) {
                serverPlayer.sendSystemMessage(Component.literal(BagWorldData.bagLimitMessage()));
                return InteractionResultHolder.fail(stack);
            }
            var record = createStarterBag(serverPlayer);
            if (record == null) {
                serverPlayer.sendSystemMessage(Component.literal("Could not create the bag's rooms."));
                return InteractionResultHolder.fail(stack);
            }
            stack.set(DataComponents.CUSTOM_DATA, create(record).get(DataComponents.CUSTOM_DATA));
            BagRefundData.get(serverPlayer.getServer()).issuedForFree(record.getBagId());
            serverPlayer.getInventory().setChanged();
            serverPlayer.inventoryMenu.broadcastFullState();
        }
        observeColor(serverPlayer, stack);
        return open(serverPlayer, stack) ? InteractionResultHolder.success(stack) : InteractionResultHolder.fail(stack);
    }

    public static boolean open(ServerPlayer serverPlayer, ItemStack stack) {
        if (isDecoration(stack)) return false;
        var database = BagWorldDataManager.get();
        if (!isCurrent(stack, database)) {
            serverPlayer.sendSystemMessage(Component.literal(
                    "This Adventurer's Bag is invalid or has been superseded. Contact an administrator."));
            return false;
        }

        UUID bagId = getBagId(stack);
        BagRecord record = database.getRecord(bagId);
        if (database.access(bagId, serverPlayer.getUUID()) == BagWorldData.Access.NONE) {
            serverPlayer.sendSystemMessage(Component.literal("You do not have access to this bag."));
            return false;
        }
        if (record != null && record.getDimensionId() == null
                && !BagDimensions.assignNew(serverPlayer.getServer(), bagId)) {
            serverPlayer.sendSystemMessage(Component.literal(
                    "Could not initialize your pocket dimension. Your bag data is safe; contact an administrator."));
            return false;
        }
        var level = com.adventurersbag.menu.BagMakerMenu.levelFor(serverPlayer, database.getRecord(bagId));
        if (level != null && com.adventurersbag.dimension.BagInteriorData.get(level).setupPending()) {
            return record.getOwnerId().equals(serverPlayer.getUUID())
                    && com.adventurersbag.menu.BagExpansionPlannerMenu.openShopPlanner(serverPlayer, level);
        }
        database.recordAccess(bagId, System.currentTimeMillis());
        serverPlayer.openMenu(new SimpleMenuProvider(
                (id, inventory, viewer) -> new ReadOnlyBagMenu(id, inventory,
                        new ReadOnlyBagPage(database, bagId, serverPlayer.getUUID(), 0, BagExtrasData.forServer(serverPlayer.getServer()))),
                Component.literal("Adventurer's Bag")));
        if (serverPlayer.containerMenu instanceof ReadOnlyBagMenu menu) {
            menu.restorePreferredTab(serverPlayer);
            BagUiPackets.sendNames(serverPlayer, bagId, menu.getSelectedRoomX(), menu.getSelectedRoomZ());
        }
        return true;
    }

    /** Creates an owned bag with a fresh dimension and the starter room planner. */
    public static BagRecord createStarterBag(ServerPlayer player) {
        var database = BagWorldDataManager.get();
        UUID id;
        do { id = UUID.randomUUID(); } while (database.getRecord(id) != null);
        var record = new BagRecord(id, player.getUUID(), null, new LogicalInventory(false));
        if (!database.registerBag(record)) return null;
        if (BagDimensions.assignNew(player.getServer(), id, level -> BagInteriorData.get(level).beginSetup()))
            return database.getRecord(id);
        database.removeBag(id);
        return null;
    }

    /** Creates the physical item for the current generation of a bag record. */
    public static ItemStack create(BagRecord record) {
        if (record == null) throw new NullPointerException("record");

        ItemStack stack = new ItemStack(AdventurersBagItems.ADVENTURERS_BAG.get());
        CompoundTag tag = new CompoundTag();
        tag.putString(TAG_BAG_ID, record.getBagId().toString());
        tag.putInt(TAG_RECOVERY_GENERATION, record.getRecoveryGeneration());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return stack;
    }

    /** Returns the permanent bag UUID encoded in this item, or null if invalid. */
    public static UUID getBagId(ItemStack stack) {
        CompoundTag tag = getTag(stack);
        if (tag == null || !tag.contains(TAG_BAG_ID, Tag.TAG_STRING)) return null;
        try {
            String value = tag.getString(TAG_BAG_ID);
            UUID id = UUID.fromString(value);
            return id.toString().equals(value) ? id : null;
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    /** Returns the generation encoded in this item, or -1 if invalid. */
    public static int getRecoveryGeneration(ItemStack stack) {
        CompoundTag tag = getTag(stack);
        if (tag == null || !tag.contains(TAG_RECOVERY_GENERATION, Tag.TAG_INT)) return -1;
        int generation = tag.getInt(TAG_RECOVERY_GENERATION);
        return generation < 0 ? -1 : generation;
    }

    /**
     * Checks that this item refers to a registered bag and has not been
     * superseded by an administrative recovery.
     */
    public static boolean isCurrent(ItemStack stack, BagWorldData database) {
        if (stack == null || database == null
                || !stack.is(AdventurersBagItems.ADVENTURERS_BAG.get())) {
            return false;
        }
        UUID bagId = getBagId(stack);
        if (bagId == null) return false;
        BagRecord record = database.getRecord(bagId);
        return record != null && database.recipient(bagId) == null && getRecoveryGeneration(stack) == record.getRecoveryGeneration();
    }

    private static CompoundTag getTag(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        CustomData customData = stack.get(DataComponents.CUSTOM_DATA);
        return customData == null ? null : customData.copyTag();
    }
}
