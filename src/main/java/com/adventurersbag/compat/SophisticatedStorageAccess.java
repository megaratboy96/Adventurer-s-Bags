package com.adventurersbag.compat;

import java.lang.reflect.Method;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

/** Access to explicitly supported placed storage without a required Sophisticated dependency. */
public final class SophisticatedStorageAccess {
    private static final String STORAGE_MENU = "net.p3pp3rf1y.sophisticatedstorage.common.gui.StorageContainerMenu";
    private static final String LIMITED_BARREL_MENU =
            "net.p3pp3rf1y.sophisticatedstorage.common.gui.LimitedBarrelContainerMenu";
    private static final String BACKPACK_MENU = "net.p3pp3rf1y.sophisticatedbackpacks.common.gui.BackpackContainer";
    private static final String TANK_MENU = "net.p3pp3rf1y.sophisticatedstorage.common.gui.TankContainerMenu";
    private static final ResourceLocation TANK = ResourceLocation.parse("sophisticatedstorage:tank");
    private static final ResourceLocation LINKED_ENDPOINT = ResourceLocation.parse("sophisticatedcore:linked_storage_endpoint");
    private static final ResourceLocation BACKPACK = ResourceLocation.parse("sophisticatedbackpacks:backpack");
    private static final ResourceLocation LIMITED_BARREL = ResourceLocation.parse("sophisticatedstorage:limited_barrel");
    private static final Set<ResourceLocation> STORAGE_TYPES = Set.of(
            ResourceLocation.parse("sophisticatedstorage:chest"),
            ResourceLocation.parse("sophisticatedstorage:barrel"),
            LIMITED_BARREL, TANK,
            ResourceLocation.parse("sophisticatedstorage:shulker_box"));
    private record InventoryMethods(Method wrapper, Method inventory) {}

    private static final ClassValue<java.util.Optional<InventoryMethods>> METHODS = new ClassValue<>() {
        @Override protected java.util.Optional<InventoryMethods> computeValue(Class<?> type) {
            try {
                Method wrapper;
                try {
                    wrapper = type.getMethod("getStorageWrapper");
                } catch (NoSuchMethodException ignored) {
                    wrapper = type.getMethod("getBackpackWrapper");
                }
                return java.util.Optional.of(new InventoryMethods(wrapper,
                        wrapper.getReturnType().getMethod("getInventoryHandler")));
            } catch (ReflectiveOperationException | LinkageError ignored) {
                return java.util.Optional.empty();
            }
        }
    };

    private record MenuMethods(Method entity, Method isStorageSlot, Method linkedGroup,
                               Method backpackContext, Method backpackPosition) {}
    private static final ClassValue<java.util.Optional<MenuMethods>> MENUS = new ClassValue<>() {
        @Override protected java.util.Optional<MenuMethods> computeValue(Class<?> type) {
            String menuType = storageMenuType(type);
            if (menuType == null) return java.util.Optional.empty();
            boolean backpack = BACKPACK_MENU.equals(menuType);
            try {
                return java.util.Optional.of(new MenuMethods(
                        backpack ? null : type.getMethod("getStorageBlockEntity"),
                        type.getMethod("isStorageInventorySlot", int.class), linkedGroupMethod(type),
                        backpack ? type.getMethod("getBackpackContext") : null,
                        backpack ? type.getMethod("getBlockPosition") : null));
            } catch (ReflectiveOperationException | LinkageError ignored) {
                return java.util.Optional.empty();
            }
        }
    };

    private static Method linkedGroupMethod(Class<?> type) throws NoSuchMethodException {
        try {
            return type.getMethod("getLinkedStorageGroupId");
        } catch (NoSuchMethodException exception) {
            // Older Sophisticated releases predate linked storage.
            if (!BuiltInRegistries.DATA_COMPONENT_TYPE.containsKey(LINKED_ENDPOINT)) return null;
            throw exception;
        }
    }

    private static String storageMenuType(Class<?> type) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            String name = current.getName();
            if (name.equals(STORAGE_MENU) || name.equals(BACKPACK_MENU)) return name;
        }
        return null;
    }

    public static boolean isStorageMenu(net.minecraft.world.inventory.AbstractContainerMenu menu) {
        return storageMenuType(menu.getClass()) != null;
    }

    public static boolean isLimitedBarrelMenu(net.minecraft.world.inventory.AbstractContainerMenu menu) {
        for (Class<?> type = menu.getClass(); type != null; type = type.getSuperclass()) {
            if (type.getName().equals(LIMITED_BARREL_MENU)) return true;
        }
        return false;
    }

    public static boolean isLinkedMenu(net.minecraft.world.inventory.AbstractContainerMenu menu) {
        var methods = MENUS.get(menu.getClass()).orElse(null);
        if (methods == null || methods.linkedGroup() == null) return false;
        try {
            return linked(menu, methods);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return false;
        }
    }

    private static boolean linked(net.minecraft.world.inventory.AbstractContainerMenu menu, MenuMethods methods)
            throws ReflectiveOperationException {
        return methods.linkedGroup() != null
                && ((java.util.Optional<?>) methods.linkedGroup().invoke(menu)).isPresent();
    }

    public record MenuSource(BlockEntity entity, java.util.List<net.minecraft.world.inventory.Slot> slots) {}

    public static MenuSource source(net.minecraft.server.level.ServerPlayer player) {
        var menu = player.containerMenu;
        var methods = MENUS.get(menu.getClass()).orElse(null);
        if (methods == null || !menu.stillValid(player)) return null;
        try {
            if (linked(menu, methods)) return null;
            BlockEntity entity = null;
            if (methods.backpackContext() == null) {
                if (!(methods.entity().invoke(menu) instanceof BlockEntity storage)) return null;
                entity = storage;
            } else {
                Object context = methods.backpackContext().invoke(menu);
                if (context == null) return null;
                String type = context.getClass().getName();
                String prefix = "net.p3pp3rf1y.sophisticatedbackpacks.common.gui.BackpackContext$";
                if (type.equals(prefix + "Block")) {
                    var position = (java.util.Optional<?>) methods.backpackPosition().invoke(menu);
                    if (!(position.orElse(null) instanceof net.minecraft.core.BlockPos pos)
                            || !player.serverLevel().hasChunkAt(pos)) return null;
                    entity = player.serverLevel().getBlockEntity(pos);
                    if (entity == null) return null;
                } else if (!type.equals(prefix + "Item")) {
                    return null;
                }
            }
            if (entity != null && (!supports(entity) || entity.getLevel() != player.level() || entity.isRemoved()
                    || !player.serverLevel().hasChunkAt(entity.getBlockPos())
                    || player.serverLevel().getBlockEntity(entity.getBlockPos()) != entity
                    || !player.serverLevel().mayInteract(player, entity.getBlockPos()))) return null;
            var slots = new java.util.ArrayList<net.minecraft.world.inventory.Slot>();
            for (var slot : menu.slots) {
                boolean barrelSlot = isLimitedBarrelMenu(menu) && slot.index == slot.getSlotIndex()
                        && limitedBarrelInventory(entity, slot) != null;
                if ((barrelSlot || Boolean.TRUE.equals(methods.isStorageSlot().invoke(menu, slot.index)))
                        && !slot.isFake() && canTake(entity, slot, player)) slots.add(slot);
            }
            return new MenuSource(entity, slots);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return null;
        }
    }

    public record FluidStorage(BlockEntity entity, Object identity,
                               net.neoforged.neoforge.fluids.capability.IFluidHandler handler) {}

    public static boolean supportsFluidScreen(net.minecraft.world.inventory.AbstractContainerMenu menu) {
        return BACKPACK_MENU.equals(storageMenuType(menu.getClass())) || menu.getClass().getName().equals(TANK_MENU);
    }

    public static FluidStorage fluidSource(net.minecraft.server.level.ServerPlayer player) {
        var menu = player.containerMenu;
        if (!supportsFluidScreen(menu)) return null;
        var source = source(player);
        if (source == null) return null;
        if (source.entity() != null) return fluidStorage(player.serverLevel(), player, source.entity(), false);
        try {
            return fluidStorage(null, menu.getClass().getMethod("getStorageWrapper").invoke(menu), false);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return null;
        }
    }

    public static FluidStorage fluidStorage(ServerLevel level, net.minecraft.server.level.ServerPlayer player,
                                            BlockEntity entity, boolean destination) {
        var type = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(entity.getType());
        if (!TANK.equals(type) && !BACKPACK.equals(type)) return null;
        try {
            if (TANK.equals(type)) {
                var primary = (java.util.Optional<?>) entity.getClass().getMethod("getPrimary").invoke(entity);
                if (!(primary.orElse(null) instanceof BlockEntity tank)) return null;
                if (Boolean.TRUE.equals(tank.getClass().getMethod("isLinkedStorage").invoke(tank))
                        || Boolean.TRUE.equals(tank.getClass().getMethod("isPacked").invoke(tank))) return null;
                if (destination && !new net.minecraft.world.level.ChunkPos(tank.getBlockPos())
                        .equals(new net.minecraft.world.level.ChunkPos(entity.getBlockPos()))) return null;
                entity = tank;
            }
            if (entity.isRemoved() || entity.getLevel() != level || !level.mayInteract(player, entity.getBlockPos())) return null;
            var methods = METHODS.get(entity.getClass()).orElse(null);
            return methods == null ? null : fluidStorage(entity, methods.wrapper().invoke(entity), destination);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return null;
        }
    }

    private static FluidStorage fluidStorage(BlockEntity entity, Object wrapper, boolean destination)
            throws ReflectiveOperationException {
        var type = wrapper.getClass();
        try {
            if (type.getMethod("getLinkedStorageEndpoint").invoke(wrapper) instanceof java.util.Optional<?> link
                    && link.isPresent()) return null;
        } catch (NoSuchMethodException ignored) {
            // The wrapper has no backpack-style linking API.
        }
        if (destination && type.getMethod("getUpgradeHandler").invoke(wrapper) instanceof IItemHandler upgrades) {
            for (int slot = 0; slot < upgrades.getSlots(); slot++) {
                var id = BuiltInRegistries.ITEM.getKey(upgrades.getStackInSlot(slot).getItem());
                if (id.getNamespace().startsWith("sophisticated") && id.getPath().contains("void_upgrade")) return null;
            }
        }
        var fluid = (java.util.Optional<?>) type.getMethod("getFluidHandler").invoke(wrapper);
        if (!(fluid.orElse(null) instanceof net.neoforged.neoforge.fluids.capability.IFluidHandler handler)
                || handler.getTanks() == 0) return null;
        var id = (java.util.Optional<?>) type.getMethod("getContentsUuid").invoke(wrapper);
        return new FluidStorage(entity, id.isPresent() ? id.get() : entity != null ? entity : wrapper, handler);
    }

    private static final ClassValue<java.util.Optional<Method>> INFINITE_SLOT = new ClassValue<>() {
        @Override protected java.util.Optional<Method> computeValue(Class<?> type) {
            try {
                return java.util.Optional.of(type.getMethod("isInfinite"));
            } catch (NoSuchMethodException | LinkageError ignored) {
                return java.util.Optional.empty();
            }
        }
    };

    private static IItemHandler limitedBarrelInventory(BlockEntity entity, net.minecraft.world.inventory.Slot slot) {
        if (entity == null || !LIMITED_BARREL.equals(BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(entity.getType()))) return null;
        if (!(slot instanceof net.neoforged.neoforge.items.SlotItemHandler) || slot.index != slot.getSlotIndex()) return null;
        var inventory = inventoryForRepair(entity);
        int index = slot.getSlotIndex();
        if (inventory == null || index < 0 || index >= inventory.getSlots()) return null;
        return net.minecraft.world.item.ItemStack.matches(slot.getItem(), inventory.getStackInSlot(index)) ? inventory : null;
    }

    public static String emptySourceMessage(MenuSource source) {
        var entity = source.entity();
        if (entity == null || !LIMITED_BARREL.equals(BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(entity.getType())))
            return "This storage has no items you can take.";
        var inventory = inventoryForRepair(entity);
        if (inventory == null) return "Could not read the Limited Barrel's backing inventory.";
        int occupied = 0, extractable = 0;
        for (int i = 0; i < inventory.getSlots(); i++) {
            if (inventory.getStackInSlot(i).isEmpty()) continue;
            occupied++;
            if (!inventory.extractItem(i, 1, true).isEmpty()) extractable++;
        }
        return "Limited Barrel: " + occupied + " occupied, " + extractable + " extractable, "
                + inventory.getSlots() + " total slots. No matching menu slots.";
    }

    public static boolean canTake(BlockEntity entity, net.minecraft.world.inventory.Slot slot,
            net.minecraft.server.level.ServerPlayer player) {
        if (slot.isFake()) return false;
        var inventory = limitedBarrelInventory(entity, slot);
        if (inventory == null) return slot.mayPickup(player);
        // The barrel's front-face interaction uses the backing inventory's extraction rules.
        // The menu's cached accessibility can differ from the live inventory.
        return !inventory.extractItem(slot.getSlotIndex(), 1, true).isEmpty();
    }

    /** Sophisticated's standard extract API caps a stack even in upgraded slots. */
    public static net.minecraft.world.item.ItemStack takeForTreasure(BlockEntity entity, net.minecraft.world.inventory.Slot slot,
            net.minecraft.server.level.ServerPlayer player) {
        var stack = slot.getItem().copy();
        if (stack.isEmpty() || !canTake(entity, slot, player)) return net.minecraft.world.item.ItemStack.EMPTY;
        var infinite = INFINITE_SLOT.get(slot.getClass()).orElse(null);
        try {
            if (infinite != null && Boolean.TRUE.equals(infinite.invoke(slot))) return net.minecraft.world.item.ItemStack.EMPTY;
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return net.minecraft.world.item.ItemStack.EMPTY;
        }
        int count = stack.getCount();
        if (count <= stack.getMaxStackSize() || infinite == null) {
            int limit = Math.min(count, stack.getMaxStackSize());
            var inventory = limitedBarrelInventory(entity, slot);
            return inventory == null ? slot.safeTake(limit, count, player)
                    : inventory.extractItem(slot.getSlotIndex(), limit, false);
        }

        // Leave one item in the slot while routing the bulk quantity. This reserves the
        // slot for the same variant even if an ME storage bus inserts into this inventory.
        var marker = stack.copyWithCount(1);
        slot.set(marker.copy());
        if (!net.minecraft.world.item.ItemStack.matches(slot.getItem(), marker))
            return net.minecraft.world.item.ItemStack.EMPTY;
        return stack.copyWithCount(count - 1);
    }

    public static boolean sameStorage(BlockEntity first, BlockEntity second) {
        if (first == second) return true;
        if (!supports(first) || first.getType() != second.getType()) return false;
        try {
            Method main = first.getClass().getMethod("getMainChestBlockEntity");
            Object primary = main.invoke(first);
            return primary != null && primary == main.invoke(second);
        } catch (ReflectiveOperationException | IllegalArgumentException ignored) {
            return false;
        }
    }

    private SophisticatedStorageAccess() {}

    public static boolean supports(BlockEntity entity) {
        var type = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(entity.getType());
        return BACKPACK.equals(type) || STORAGE_TYPES.contains(type);
    }

    public static IItemHandler insertionHandler(ServerLevel level, BlockEntity entity) {
        if (!supports(entity)) return null;
        return level.getCapability(Capabilities.ItemHandler.BLOCK,
                entity.getBlockPos(), entity.getBlockState(), entity, null);
    }

    public static IItemHandlerModifiable inventoryForRepair(BlockEntity entity) {
        if (!supports(entity)) return null;
        var methods = METHODS.get(entity.getClass()).orElse(null);
        if (methods == null) return null;
        try {
            Object wrapper = methods.wrapper().invoke(entity);
            Object handler = methods.inventory().invoke(wrapper);
            return handler instanceof IItemHandlerModifiable inventory ? inventory : null;
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return null;
        }
    }
}
