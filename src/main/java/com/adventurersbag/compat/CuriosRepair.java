package com.adventurersbag.compat;

import com.adventurersbag.item.AdventurersBagItems;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import java.lang.reflect.Method;
import java.util.Optional;
import java.util.List;
import java.util.Map;

/** Optional public Curios API access; no Curios classes are linked when absent. */
public final class CuriosRepair {
    private CuriosRepair(){}
    private static Method inventory,equipped;
    private static boolean failed;
    private static Method slotHandlers, stacks, renders;
    private static boolean visibilityFailed;
    public static ItemStack firstBag(LivingEntity player, java.util.function.Predicate<ItemStack> filter) {
        var curios = inventory(player);
        if (curios != null) {
            for (int slot = 0; slot < curios.getSlots(); slot++) {
                var stack = curios.getStackInSlot(slot);
                if (stack.is(AdventurersBagItems.ADVENTURERS_BAG.get()) && filter.test(stack)) return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    public static boolean isLoaded() {
        return ModList.get() != null && ModList.get().isLoaded("curios");
    }

    public static boolean hasVisibleBag(LivingEntity player) {
        return !visibleBag(player).isEmpty();
    }

    public static ItemStack visibleBag(LivingEntity player) {
        if (failed || visibilityFailed || !isLoaded()) return ItemStack.EMPTY;
        try {
            var handler = handler(player);
            if (handler.isEmpty()) return ItemStack.EMPTY;
            if (slotHandlers == null) {
                var type = Class.forName("top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler");
                stacks = type.getMethod("getStacks");
                renders = type.getMethod("getRenders");
                slotHandlers = equipped.getDeclaringClass().getMethod("getCurios");
            }
            var slots = (Map<?, ?>) slotHandlers.invoke(handler.get());
            for (var slot : slots.values()) {
                var items = (IItemHandler) stacks.invoke(slot);
                var visibility = (List<?>) renders.invoke(slot);
                for (int i = 0; i < items.getSlots(); i++) {
                    if (i < visibility.size() && Boolean.TRUE.equals(visibility.get(i))
                            && items.getStackInSlot(i).is(AdventurersBagItems.ADVENTURERS_BAG.get())) return items.getStackInSlot(i);
                }
            }
        } catch (ReflectiveOperationException | LinkageError | ClassCastException error) {
            visibilityFailed = true;
            com.adventurersbag.AdventurersBagMod.LOGGER.warn("Curios render visibility unavailable", error);
        }
        return ItemStack.EMPTY;
    }

    private static Optional<?> handler(LivingEntity player) throws ReflectiveOperationException {
        if (inventory == null) {
            var api = Class.forName("top.theillusivec4.curios.api.CuriosApi");
            var type = Class.forName("top.theillusivec4.curios.api.type.capability.ICuriosItemHandler");
            equipped = type.getMethod("getEquippedCurios");
            inventory = api.getMethod("getCuriosInventory", LivingEntity.class);
        }
        return (Optional<?>) inventory.invoke(null, player);
    }

    public static IItemHandlerModifiable inventory(LivingEntity player) {
        if (failed || !isLoaded()) return null;
        try {
            var value = handler(player);
            return value.isPresent() ? (IItemHandlerModifiable) equipped.invoke(value.get()) : null;
        } catch (ReflectiveOperationException | LinkageError | ClassCastException error) {
            failed = true;
            com.adventurersbag.AdventurersBagMod.LOGGER.warn("Curios inventory integration unavailable", error);
            return null;
        }
    }
}
