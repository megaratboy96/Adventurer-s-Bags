package com.adventurersbag.inventory;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

import java.util.Optional;

/**
 * Saves and restores LogicalInventory instances using Minecraft NBT.
 *
 * Logical quantities are stored separately from ordinary ItemStack data.
 * This allows expanded inventory slots to contain quantities larger than
 * Minecraft's normal ItemStack limit without creating oversized stacks.
 */
public final class LogicalInventorySerializer {

    private static final int DATA_VERSION = 1;

    private static final String TAG_DATA_VERSION = "DataVersion";
    private static final String TAG_EXPANDED_TREASURE = "ExpandedTreasure";
    private static final String TAG_SLOT_COUNT = "SlotCount";
    private static final String TAG_SLOTS = "Slots";

    private static final String TAG_SLOT = "Slot";
    private static final String TAG_COUNT = "Count";
    private static final String TAG_ITEM = "Item";

    private LogicalInventorySerializer() {
    }

    /**
     * Serializes an inventory into a new CompoundTag.
     */
    public static CompoundTag save(
            LogicalInventory inventory,
            HolderLookup.Provider registries
    ) {
        if (inventory == null) {
            throw new NullPointerException("inventory");
        }

        if (registries == null) {
            throw new NullPointerException("registries");
        }

        CompoundTag result = new CompoundTag();

        result.putInt(TAG_DATA_VERSION, DATA_VERSION);
        result.putBoolean(
                TAG_EXPANDED_TREASURE,
                inventory.hasExpandedTreasure()
        );
        result.putInt(TAG_SLOT_COUNT, inventory.getSlotCount());

        ListTag savedSlots = new ListTag();

        for (int slot = 0; slot < inventory.getSlotCount(); slot++) {
            int logicalCount = inventory.getLogicalCount(slot);

            if (logicalCount == 0) {
                continue;
            }

            ItemStack itemTemplate = inventory.getItemStack(slot)
                    .copyWithCount(1);

            Tag serializedItem = itemTemplate.save(registries);

            if (!(serializedItem instanceof CompoundTag itemTag)) {
                throw new IllegalStateException(
                        "Minecraft returned invalid item NBT for slot " + slot
                );
            }

            CompoundTag savedSlot = new CompoundTag();

            savedSlot.putInt(TAG_SLOT, slot);
            savedSlot.putInt(TAG_COUNT, logicalCount);
            savedSlot.put(TAG_ITEM, itemTag);

            savedSlots.add(savedSlot);
        }

        result.put(TAG_SLOTS, savedSlots);

        return result;
    }

    /**
     * Restores an inventory from NBT.
     *
     * Invalid or unsupported data causes an exception. The loader never
     * silently discards an invalid occupied slot.
     */
    public static LogicalInventory load(
            CompoundTag tag,
            HolderLookup.Provider registries
    ) {
        if (tag == null) {
            throw new NullPointerException("tag");
        }

        if (registries == null) {
            throw new NullPointerException("registries");
        }

        requireType(tag, TAG_DATA_VERSION, Tag.TAG_INT);
        requireType(tag, TAG_EXPANDED_TREASURE, Tag.TAG_BYTE);
        requireType(tag, TAG_SLOT_COUNT, Tag.TAG_INT);
        requireType(tag, TAG_SLOTS, Tag.TAG_LIST);

        int dataVersion = tag.getInt(TAG_DATA_VERSION);

        if (dataVersion != DATA_VERSION) {
            throw new IllegalArgumentException(
                    "Unsupported inventory data version: " + dataVersion
            );
        }

        boolean expandedTreasure = tag.getBoolean(TAG_EXPANDED_TREASURE);
        int savedSlotCount = tag.getInt(TAG_SLOT_COUNT);

        int expectedSlotCount = expandedTreasure
                ? LogicalInventory.EXPANDED_SLOT_COUNT
                : LogicalInventory.BASE_SLOT_COUNT;

        if (savedSlotCount != expectedSlotCount) {
            throw new IllegalArgumentException(
                    "Invalid inventory slot count: " + savedSlotCount
                            + "; expected " + expectedSlotCount
            );
        }

        Tag rawSlots = tag.get(TAG_SLOTS);

        if (!(rawSlots instanceof ListTag savedSlots)) {
            throw new IllegalArgumentException(
                    "Inventory Slots field is not a valid list."
            );
        }

        if (!savedSlots.isEmpty()
                && savedSlots.getElementType() != Tag.TAG_COMPOUND) {
            throw new IllegalArgumentException(
                    "Inventory Slots list contains invalid element types."
            );
        }

        LogicalInventory inventory =
                new LogicalInventory(expandedTreasure);

        boolean[] restoredSlots = new boolean[savedSlotCount];

        for (int entryIndex = 0; entryIndex < savedSlots.size(); entryIndex++) {
            CompoundTag savedSlot = savedSlots.getCompound(entryIndex);

            try {
                restoreEntry(
                        inventory,
                        savedSlot,
                        restoredSlots,
                        registries
                );
            } catch (RuntimeException exception) {
                throw new IllegalArgumentException(
                        "Failed to restore inventory entry "
                                + entryIndex + ": "
                                + exception.getMessage(),
                        exception
                );
            }
        }

        return inventory;
    }

    private static void restoreEntry(
            LogicalInventory inventory,
            CompoundTag savedSlot,
            boolean[] restoredSlots,
            HolderLookup.Provider registries
    ) {
        requireType(savedSlot, TAG_SLOT, Tag.TAG_INT);
        requireType(savedSlot, TAG_COUNT, Tag.TAG_INT);
        requireType(savedSlot, TAG_ITEM, Tag.TAG_COMPOUND);

        int slot = savedSlot.getInt(TAG_SLOT);
        int logicalCount = savedSlot.getInt(TAG_COUNT);

        if (slot < 0 || slot >= restoredSlots.length) {
            throw new IllegalArgumentException(
                    "Invalid inventory slot index: " + slot
            );
        }

        if (restoredSlots[slot]) {
            throw new IllegalArgumentException(
                    "Duplicate inventory slot entry: " + slot
            );
        }

        if (logicalCount <= 0) {
            throw new IllegalArgumentException(
                    "Invalid logical quantity in slot " + slot
                            + ": " + logicalCount
            );
        }

        CompoundTag itemTag = savedSlot.getCompound(TAG_ITEM);

        Optional<ItemStack> parsedItem;

        try {
            parsedItem = ItemStack.parse(registries, itemTag);
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException(
                    "Could not parse item data in slot " + slot,
                    exception
            );
        }

        if (parsedItem.isEmpty()) {
            throw new IllegalArgumentException(
                    "Invalid item data in slot " + slot
            );
        }

        ItemStack itemTemplate = parsedItem.get();

        if (itemTemplate.isEmpty() || itemTemplate.getCount() != 1) {
            throw new IllegalArgumentException(
                    "Item template in slot " + slot
                            + " must contain exactly one item."
            );
        }

        inventory.restoreSlot(slot, itemTemplate, logicalCount);
        restoredSlots[slot] = true;
    }

    private static void requireType(
            CompoundTag tag,
            String key,
            int expectedType
    ) {
        if (!tag.contains(key, expectedType)) {
            throw new IllegalArgumentException(
                    "Missing or incorrectly typed inventory field: " + key
            );
        }
    }
}
