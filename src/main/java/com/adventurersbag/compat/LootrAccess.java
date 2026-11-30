package com.adventurersbag.compat;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;

import java.util.UUID;

/** Resolves Lootr's already-open, player-specific inventory without a hard dependency. */
public final class LootrAccess {
    private LootrAccess() { }

    public static Container source(ServerPlayer player) {
        var menu = player.containerMenu;
        Container inventory;
        if (menu instanceof ChestMenu chest) inventory = chest.getContainer();
        else if (menu instanceof ShulkerBoxMenu && !menu.slots.isEmpty()) inventory = menu.getSlot(0).container;
        else return null;

        if (!inventory.getClass().getName().equals("noobanidus.mods.lootr.common.data.LootrInventory")
                || !menu.stillValid(player) || !inventory.stillValid(player)) return null;
        try {
            Object info = inventory.getClass().getMethod("getInfo").invoke(inventory);
            if (info == null || info.getClass().getMethod("getInventory", UUID.class)
                    .invoke(info, player.getUUID()) != inventory) return null;
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return null;
        }
        int size = inventory.getContainerSize();
        if (size <= 0 || size > menu.slots.size()) return null;
        for (int slot = 0; slot < size; slot++) {
            var menuSlot = menu.getSlot(slot);
            if (menuSlot.container != inventory || menuSlot.getSlotIndex() != slot || !menuSlot.mayPickup(player)) return null;
        }
        return inventory;
    }
}
