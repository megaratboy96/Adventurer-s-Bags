package com.adventurersbag.rooms;

import com.adventurersbag.data.BagWorldData.Access;
import com.adventurersbag.data.BagWorldDataManager;
import com.adventurersbag.dimension.BagTravel;
import com.adventurersbag.item.BagItem;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.UUID;

public final class BagAccess {
    private BagAccess() {}

    public static Access get(Player player, UUID bag) {
        var database = BagWorldDataManager.getIfInitialized();
        return database == null ? Access.NONE : database.access(bag, player.getUUID());
    }

    public static boolean canBuild(Player player, UUID bag) {
        var access = get(player, bag);
        return access == Access.BUILD || access == Access.OWNER;
    }

    public static Access inDimension(Player player) {
        if (!(player.level() instanceof ServerLevel level)) return Access.OWNER;
        var database = BagWorldDataManager.getIfInitialized();
        if (database == null) return Access.OWNER;
        var record = database.getRecordByDimension(level.dimension().location());
        return record == null ? Access.OWNER : database.access(record.getBagId(), player.getUUID());
    }

    private static boolean restricted(Player player) {
        return !(player instanceof net.neoforged.neoforge.common.util.FakePlayer)
                && inDimension(player).ordinal() < Access.BUILD.ordinal();
    }

    public static void register() {
        var bus = NeoForge.EVENT_BUS;
        bus.addListener(BagAccess::rightClick);
        bus.addListener((PlayerInteractEvent.RightClickItem event) -> {
            if (restricted(event.getEntity()) && !(event.getItemStack().getItem() instanceof BagItem)) event.setCanceled(true);
        });
        bus.addListener((PlayerInteractEvent.EntityInteract event) -> {
            if (restricted(event.getEntity()) && !(event.getTarget() instanceof com.adventurersbag.entity.PlacedBag)) event.setCanceled(true);
        });
        bus.addListener((PlayerInteractEvent.EntityInteractSpecific event) -> {
            if (restricted(event.getEntity()) && !(event.getTarget() instanceof com.adventurersbag.entity.PlacedBag)) event.setCanceled(true);
        });
        bus.addListener((AttackEntityEvent event) -> { if (restricted(event.getEntity())) event.setCanceled(true); });
        bus.addListener((BlockEvent.BreakEvent event) -> { if (restricted(event.getPlayer())) event.setCanceled(true); });
        bus.addListener((BlockEvent.EntityPlaceEvent event) -> {
            if (event.getEntity() instanceof Player player && restricted(player)) event.setCanceled(true);
        });
        bus.addListener((ItemEntityPickupEvent.Pre event) -> {
            if (restricted(event.getPlayer())) event.setCanPickup(TriState.FALSE);
        });
        bus.addListener((PlayerTickEvent.Post event) -> {
            if (event.getEntity() instanceof ServerPlayer player && player.tickCount % 10 == 0
                    && inDimension(player) == Access.NONE) {
                BagTravel.evictDeniedGuest(player);
            }
        });
    }

    private static void rightClick(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !restricted(player)) return;
        var level = player.serverLevel();
        BlockPos pos = event.getPos();
        var state = level.getBlockState(pos);
        if (inDimension(player) == Access.VIEW) {
            var block = state.getBlock();
            if (block instanceof DoorBlock || block instanceof TrapDoorBlock || block instanceof FenceGateBlock
                    || block instanceof ButtonBlock || block instanceof LeverBlock) {
                event.setUseItem(TriState.FALSE);
                return;
            }
            if (block instanceof ChestBlock chest) {
                if (!(level.getBlockEntity(pos) instanceof RandomizableContainerBlockEntity first)
                        || !canInspect(first, player)) {
                    event.setCanceled(true);
                    return;
                }
                if (state.getValue(ChestBlock.TYPE) != net.minecraft.world.level.block.state.properties.ChestType.SINGLE) {
                    var other = pos.relative(ChestBlock.getConnectedDirection(state));
                    if (!(level.getBlockEntity(other) instanceof RandomizableContainerBlockEntity second)
                            || !canInspect(second, player)) {
                        event.setCanceled(true);
                        return;
                    }
                }
                inspect(player, pos, ChestBlock.getContainer(chest, state, level, pos, false));
            } else if (block instanceof BarrelBlock && level.getBlockEntity(pos) instanceof BarrelBlockEntity barrel) {
                inspect(player, pos, barrel);
            }
        }
        event.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    private static boolean canInspect(RandomizableContainerBlockEntity container, ServerPlayer player) {
        return container.getLootTable() == null && container.canOpen(player);
    }

    private static void inspect(ServerPlayer player, BlockPos pos, Container source) {
        if (source == null || (source.getContainerSize() != 27 && source.getContainerSize() != 54)) return;
        if (source instanceof RandomizableContainerBlockEntity container && !canInspect(container, player)) return;
        var snapshot = new SimpleContainer(source.getContainerSize());
        for (int i = 0; i < source.getContainerSize(); i++) snapshot.setItem(i, source.getItem(i).copy());
        var level = player.level();
        int rows = source.getContainerSize() / 9;
        player.openMenu(new SimpleMenuProvider((id, inventory, viewer) -> new ChestMenu(
                rows == 3 ? MenuType.GENERIC_9x3 : MenuType.GENERIC_9x6, id, inventory, snapshot, rows) {
            @Override public void clicked(int slot, int button, ClickType type, Player player) {}
            @Override public ItemStack quickMoveStack(Player player, int slot) { return ItemStack.EMPTY; }
            @Override public boolean stillValid(Player player) {
                return player.level() == level && inDimension(player) == Access.VIEW
                        && player.distanceToSqr(pos.getCenter()) <= 64;
            }
        }, Component.literal("Storage (View Only)")));
    }
}
