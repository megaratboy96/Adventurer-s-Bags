package com.adventurersbag.menu;

import com.adventurersbag.data.BagWorldData;
import net.minecraft.world.item.ItemStack;

import java.util.UUID;
import java.util.function.Predicate;

/**
 * Server-side, single-record replacement used for incompatible matching items
 * in a filtered bag slot. A swap is all-or-nothing: the cursor is returned only
 * after the persistent logical slot has accepted its replacement.
 *
 * No external mod code or textures are used here.
 */
public final class FilteredBagSwap {
    private FilteredBagSwap() { }

    /** Returns the new carried stack on success; null means no state was changed. */
    public static ItemStack exchange(BagWorldData database, UUID bagId, int logicalSlot,
                                     ItemStack carried, Predicate<ItemStack> matchesFilter) {
        if (database == null || bagId == null || logicalSlot < 0
                || logicalSlot >= database.getSlotCount(bagId)
                || carried == null || carried.isEmpty()
                || carried.getCount() > carried.getMaxStackSize()
                || !matchesFilter.test(carried)) return null;

        ItemStack stored = database.getItemStack(bagId, logicalSlot);
        if (stored.isEmpty() || !matchesFilter.test(stored)
                || ItemStack.isSameItemSameComponents(stored, carried)) return null;

        // getItemStack returns a legal-size PREVIEW. Never swap away an
        // oversized logical stack by replacing its visible 64-item preview.
        if (database.getLogicalCount(bagId, logicalSlot) != stored.getCount()
                || stored.getCount() > stored.getMaxStackSize()) return null;

        ItemStack originalStored = stored.copy();
        if (!database.replaceVanillaSlot(bagId, logicalSlot, carried.copy())) return null;
        return originalStored;
    }
}
