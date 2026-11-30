package com.adventurersbag.treasure;

import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import java.util.ArrayList;
import java.util.List;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/** Plans against copies; commits only an unchanged source and destination snapshot. Server thread only. */
public final class TreasureTransfer {
    private TreasureTransfer() { }
    public record RoomTargets(List<com.adventurersbag.compat.MeNetwork> networks, List<Container> containers,
                              List<IItemHandler> moddedContainers) {
        public RoomTargets(List<com.adventurersbag.compat.MeNetwork> networks, List<Container> containers) {
            this(networks, containers, List.of());
        }
    }
    public static int moveLazyInRoomOrder(Container source,int slot,List<java.util.function.Supplier<RoomTargets>> rooms){
        int moved=0;
        for(var provider:rooms){
            if(source.getItem(slot).isEmpty())break;
            var room=provider.get();
            moved+=com.adventurersbag.compat.MeTransfer.move(source,slot,room.networks());
            moved+=move(source,slot,room.containers());
            moved+=moveToHandlers(source, slot, room.moddedContainers());
        }
        return moved;
    }
    static void moveBulkInRoomOrder(Container source, List<java.util.function.Supplier<RoomTargets>> rooms) {
        for (var provider : rooms) {
            if (source.getItem(0).isEmpty()) return;
            var room = provider.get();
            for (var network : room.networks()) {
                var stack = source.getItem(0);
                if (stack.isEmpty()) break;
                int accepted = network.insertQuantity(stack.copyWithCount(1), stack.getCount());
                if (accepted > 0) source.setItem(0, stack.copyWithCount(stack.getCount() - accepted));
            }
            move(source, 0, room.containers());
            moveToHandlers(source, 0, room.moddedContainers());
        }
    }

    static final class BulkBuffer extends net.minecraft.world.SimpleContainer {
        BulkBuffer(ItemStack stack) {
            super(stack);
        }

        @Override public void setItem(int slot, ItemStack stack) {
            getItems().set(slot, stack);
        }
    }

    public static int moveInRoomOrder(Container source,int slot,List<RoomTargets> rooms){
        int moved=0;
        for(var room:rooms){
            moved+=com.adventurersbag.compat.MeTransfer.move(source,slot,room.networks());
            moved+=move(source,slot,room.containers());
            moved+=moveToHandlers(source, slot, room.moddedContainers());
            if(source.getItem(slot).isEmpty())break;
        }
        return moved;
    }
    static int moveToHandlers(Container source, int slot, List<IItemHandler> destinations) {
        int moved = 0;
        for (IItemHandler handler : destinations) {
            ItemStack original = source.getItem(slot);
            if (original.isEmpty()) break;
            ItemStack remainder = ItemHandlerHelper.insertItemStacked(handler, original.copy(), false);
            int accepted = original.getCount() - remainder.getCount();
            if (accepted > 0) {
                source.setItem(slot, remainder.isEmpty() ? ItemStack.EMPTY : remainder);
                source.setChanged();
                moved += accepted;
            }
        }
        return moved;
    }

    public static int move(Container source, int sourceSlot, List<Container> destinations) {
        ItemStack original = source.getItem(sourceSlot).copy();
        if (original.isEmpty()) return 0;
        java.util.Set<Container> unique = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        List<Container> targets = destinations.stream().filter(unique::add).toList();
        List<Change> changes = new ArrayList<>();
        int remaining = original.getCount();
        // Fill compatible stacks before empty slots, preserving every data component.
        for (boolean empty : new boolean[]{false, true}) {
            for (Container destination : targets) {
                if (destination == source) continue;
                for (int slot = 0; slot < destination.getContainerSize() && remaining > 0; slot++) {
                    ItemStack before = destination.getItem(slot).copy();
                    if (before.isEmpty() != empty || !destination.canPlaceItem(slot, original)) continue;
                    if (!empty && !ItemStack.isSameItemSameComponents(before, original)) continue;
                    int capacity = Math.min(original.getMaxStackSize(), destination.getMaxStackSize(original));
                    int moved = Math.min(remaining, Math.max(0, capacity - before.getCount()));
                    if (moved == 0) continue;
                    changes.add(new Change(destination, slot, before, original.copyWithCount(before.getCount() + moved)));
                    remaining -= moved;
                }
            }
        }
        int moved = original.getCount() - remaining;
        if (moved == 0 || !ItemStack.matches(original, source.getItem(sourceSlot))) return 0;
        for (Change change : changes)
            if (!ItemStack.matches(change.before, change.container.getItem(change.slot))) return 0;
        // Supported vanilla containers have synchronous non-throwing setItem implementations.
        for (Change change : changes) { change.container.setItem(change.slot, change.after); change.container.setChanged(); }
        source.setItem(sourceSlot, remaining == 0 ? ItemStack.EMPTY : original.copyWithCount(remaining));
        source.setChanged();
        return moved;
    }
    private record Change(Container container, int slot, ItemStack before, ItemStack after) { }
}
