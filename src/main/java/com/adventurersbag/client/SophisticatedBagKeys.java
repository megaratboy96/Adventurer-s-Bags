package com.adventurersbag.client;

import com.adventurersbag.equipment.BagSelection;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import net.minecraft.client.KeyMapping;
import net.minecraft.world.entity.player.Player;
import net.neoforged.fml.ModList;

/** Optional shared-key coordination. No Sophisticated classes are linked when it is absent. */
final class SophisticatedBagKeys {
    private SophisticatedBagKeys() {}
    private static boolean initialized;
    private static KeyMapping open;
    private static Object provider;
    private static Method visit;
    private static Class<?> consumer;
    private static Class<?> backpackType;

    private static void initialize() {
        if (initialized) return;
        initialized = true;
        if (!ModList.get().isLoaded("sophisticatedbackpacks")) return;
        try {
            open = (KeyMapping) Class.forName("net.p3pp3rf1y.sophisticatedbackpacks.client.KeybindHandler")
                    .getField("BACKPACK_OPEN_KEYBIND").get(null);
            backpackType = Class.forName("net.p3pp3rf1y.sophisticatedbackpacks.backpack.BackpackItem");
            var type = Class.forName("net.p3pp3rf1y.sophisticatedbackpacks.util.PlayerInventoryProvider");
            provider = type.getMethod("get").invoke(null);
            consumer = Class.forName("net.p3pp3rf1y.sophisticatedbackpacks.util.PlayerInventoryProvider$BackpackInventorySlotConsumer");
            visit = type.getMethod("runOnBackpacks", Player.class, consumer);
        } catch (ReflectiveOperationException | LinkageError failure) {
            open = null;
            com.adventurersbag.AdventurersBagMod.LOGGER.warn("Sophisticated Backpacks shared-key integration unavailable", failure);
        }
    }

    static boolean isBackpack(net.minecraft.world.item.ItemStack stack) {
        initialize();
        return backpackType != null && backpackType.isInstance(stack.getItem());
    }

    static boolean shared(KeyMapping ours) {
        initialize();
        return open != null && !ours.isUnbound() && ours.getKey().equals(open.getKey())
                && ours.getKeyModifier() == open.getKeyModifier();
    }

    static boolean preferOurs(KeyMapping ours, Player player, BagSelection.Choice choice) {
        if (!shared(ours)) return choice != null;
        if (choice == null) return false;
        var first = new BagSelection.Priority[1];
        try {
            Object callback = Proxy.newProxyInstance(consumer.getClassLoader(), new Class<?>[] {consumer}, (proxy, method, args) -> {
                if (method.getName().equals("accept")) {
                    first[0] = BagSelection.priority((String) args[1], (Integer) args[3]);
                    return true;
                }
                if (method.getName().equals("toString")) return "AdventurersBagSelection";
                if (method.getName().equals("hashCode")) return System.identityHashCode(proxy);
                if (method.getName().equals("equals")) return proxy == args[0];
                return null;
            });
            visit.invoke(provider, player, callback);
            // Deterministic tie: an Adventurer's Bag in the same location tier wins.
            return first[0] == null || choice.priority().compareTo(first[0]) <= 0;
        } catch (ReflectiveOperationException | LinkageError failure) {
            return false; // Leave the other mod's key untouched if its API changed.
        }
    }

    static void suppressSharedClick(KeyMapping ours) {
        if (shared(ours)) while (open.consumeClick()) { }
    }
}
