package com.adventurersbag.inventory;

import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.StringTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LogicalInventorySerializerTest {

    private static HolderLookup.Provider registries;

    @BeforeAll
    static void initializeRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();

        registries = RegistryAccess.fromRegistryOfRegistries(
                BuiltInRegistries.REGISTRY
        );
    }

    @Test
    void roundTripsNormalInventory() {
        LogicalInventory original = new LogicalInventory(false);

        original.restoreSlot(0, new ItemStack(Items.DIAMOND, 1), 32);
        original.restoreSlot(17, new ItemStack(Items.EMERALD, 1), 12);

        CompoundTag saved = LogicalInventorySerializer.save(
                original,
                registries
        );

        LogicalInventory restored = LogicalInventorySerializer.load(
                saved,
                registries
        );

        assertEquals(144, restored.getSlotCount());
        assertFalse(restored.hasExpandedTreasure());
        assertEquals(32, restored.getLogicalCount(0));
        assertEquals(12, restored.getLogicalCount(17));
        assertEquals(0, restored.getLogicalCount(1));
        assertEquals(44L, restored.getTotalCount());
    }

    @Test
    void roundTripsExpandedInventory() {
        LogicalInventory original = new LogicalInventory(true);

        original.restoreSlot(
                359,
                new ItemStack(Items.DIAMOND, 1),
                Integer.MAX_VALUE
        );

        CompoundTag saved = LogicalInventorySerializer.save(
                original,
                registries
        );

        LogicalInventory restored = LogicalInventorySerializer.load(
                saved,
                registries
        );

        assertEquals(360, restored.getSlotCount());
        assertTrue(restored.hasExpandedTreasure());
        assertEquals(
                Integer.MAX_VALUE,
                restored.getLogicalCount(359)
        );
        assertEquals(64, restored.getItemStack(359).getCount());
    }

    @Test
    void roundTripsCustomItemComponents() {
        LogicalInventory original = new LogicalInventory(true);

        ItemStack namedDiamond = new ItemStack(Items.DIAMOND, 1);
        namedDiamond.set(
                DataComponents.CUSTOM_NAME,
                Component.literal("Persistent Diamond")
        );

        original.restoreSlot(4, namedDiamond, 128);

        CompoundTag saved = LogicalInventorySerializer.save(
                original,
                registries
        );

        LogicalInventory restored = LogicalInventorySerializer.load(
                saved,
                registries
        );

        assertEquals(
                Component.literal("Persistent Diamond"),
                restored.getItemStack(4).get(DataComponents.CUSTOM_NAME)
        );
        assertEquals(128, restored.getLogicalCount(4));
    }

    @Test
    void roundTripsCompletelyEmptyInventory() {
        LogicalInventory original = new LogicalInventory(false);

        CompoundTag saved = LogicalInventorySerializer.save(
                original,
                registries
        );

        LogicalInventory restored = LogicalInventorySerializer.load(
                saved,
                registries
        );

        assertTrue(restored.isEmpty());
        assertEquals(144, restored.getSlotCount());
        assertEquals(0L, restored.getTotalCount());
    }

    @Test
    void savesOnlyOccupiedSlots() {
        LogicalInventory original = new LogicalInventory(false);

        original.restoreSlot(10, new ItemStack(Items.DIAMOND, 1), 20);

        CompoundTag saved = LogicalInventorySerializer.save(
                original,
                registries
        );

        ListTag slots = saved.getList("Slots", Tag.TAG_COMPOUND);

        assertEquals(1, slots.size());
        assertEquals(10, slots.getCompound(0).getInt("Slot"));
        assertEquals(20, slots.getCompound(0).getInt("Count"));
        assertEquals(
                1,
                slots.getCompound(0)
                        .getCompound("Item")
                        .getInt("count")
        );
    }

    @Test
    void rejectsSlotsListWithIncorrectElementType() {
        LogicalInventory original = new LogicalInventory(false);

        CompoundTag saved = LogicalInventorySerializer.save(
                original,
                registries
        );

        ListTag invalidSlots = new ListTag();
        invalidSlots.add(StringTag.valueOf("not an inventory slot"));
        saved.put("Slots", invalidSlots);

        assertThrows(
                IllegalArgumentException.class,
                () -> LogicalInventorySerializer.load(saved, registries)
        );
    }

    @Test
    void rejectsUnsupportedDataVersion() {
        LogicalInventory original = new LogicalInventory(false);

        CompoundTag saved = LogicalInventorySerializer.save(
                original,
                registries
        );

        saved.putInt("DataVersion", 999);

        assertThrows(
                IllegalArgumentException.class,
                () -> LogicalInventorySerializer.load(saved, registries)
        );
    }

    @Test
    void rejectsIncorrectSlotCount() {
        LogicalInventory original = new LogicalInventory(false);

        CompoundTag saved = LogicalInventorySerializer.save(
                original,
                registries
        );

        saved.putInt("SlotCount", 360);

        assertThrows(
                IllegalArgumentException.class,
                () -> LogicalInventorySerializer.load(saved, registries)
        );
    }

    @Test
    void rejectsDuplicateSlotEntries() {
        LogicalInventory original = new LogicalInventory(false);

        original.restoreSlot(0, new ItemStack(Items.DIAMOND, 1), 10);

        CompoundTag saved = LogicalInventorySerializer.save(
                original,
                registries
        );

        ListTag slots = saved.getList("Slots", Tag.TAG_COMPOUND);
        slots.add(slots.getCompound(0).copy());

        assertThrows(
                IllegalArgumentException.class,
                () -> LogicalInventorySerializer.load(saved, registries)
        );
    }

    @Test
    void rejectsNonPositiveLogicalQuantity() {
        LogicalInventory original = new LogicalInventory(false);

        original.restoreSlot(0, new ItemStack(Items.DIAMOND, 1), 10);

        CompoundTag saved = LogicalInventorySerializer.save(
                original,
                registries
        );

        saved.getList("Slots", Tag.TAG_COMPOUND)
                .getCompound(0)
                .putInt("Count", 0);

        assertThrows(
                IllegalArgumentException.class,
                () -> LogicalInventorySerializer.load(saved, registries)
        );
    }

    @Test
    void rejectsInvalidItemData() {
        LogicalInventory original = new LogicalInventory(false);

        original.restoreSlot(0, new ItemStack(Items.DIAMOND, 1), 10);

        CompoundTag saved = LogicalInventorySerializer.save(
                original,
                registries
        );

        saved.getList("Slots", Tag.TAG_COMPOUND)
                .getCompound(0)
                .put("Item", new CompoundTag());

        assertThrows(
                IllegalArgumentException.class,
                () -> LogicalInventorySerializer.load(saved, registries)
        );
    }

    @Test
    void rejectsQuantityAboveNormalSlotCapacity() {
        LogicalInventory original = new LogicalInventory(false);

        original.restoreSlot(0, new ItemStack(Items.DIAMOND, 1), 10);

        CompoundTag saved = LogicalInventorySerializer.save(
                original,
                registries
        );

        saved.getList("Slots", Tag.TAG_COMPOUND)
                .getCompound(0)
                .putInt("Count", 65);

        assertThrows(
                IllegalArgumentException.class,
                () -> LogicalInventorySerializer.load(saved, registries)
        );
    }
}
