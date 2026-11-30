package com.adventurersbag.equipment;

import com.adventurersbag.compat.CuriosRepair;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import java.util.function.Predicate;

/** The same location order as Sophisticated Backpacks: worn, armor, offhand, main. */
public final class BagSelection {
    private BagSelection() {}
    public record Priority(int location, int slot) implements Comparable<Priority> {
        @Override public int compareTo(Priority other) {
            int result = Integer.compare(location, other.location);
            return result == 0 ? Integer.compare(slot, other.slot) : result;
        }
    }
    public record Choice(ItemStack stack, Priority priority) {}

    public static Priority priority(String handler, int slot) {
        return new Priority(switch (handler) {
            case "armor" -> 1;
            case "offhand" -> 2;
            case "main" -> 3;
            default -> 0; // Curios and other optional worn inventories.
        }, slot);
    }

    public static Choice choose(Player player, Predicate<ItemStack> usable) {
        var stack = CuriosRepair.firstBag(player, usable);
        if (!stack.isEmpty()) return new Choice(stack, priority("curios", 0));
        stack = ShoulderBag.get(player);
        if (ShoulderBag.nativeSlotEnabled() && usable.test(stack)) return new Choice(stack, priority("shoulder", 0));
        stack = player.getItemBySlot(EquipmentSlot.CHEST);
        if (usable.test(stack)) return new Choice(stack, priority("armor", 0));
        stack = player.getOffhandItem();
        if (usable.test(stack)) return new Choice(stack, priority("offhand", 0));
        for (int slot = 0; slot < player.getInventory().items.size(); slot++) {
            stack = player.getInventory().items.get(slot);
            if (usable.test(stack)) return new Choice(stack, priority("main", slot));
        }
        return null;
    }
}
