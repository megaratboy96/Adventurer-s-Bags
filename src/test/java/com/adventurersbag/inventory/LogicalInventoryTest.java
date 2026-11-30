package com.adventurersbag.inventory;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.component.DataComponents;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LogicalInventoryTest {

    @Test
    void dragDistributionCommitsMultipleSlotsWithoutChangingUnrelatedItems() {
        LogicalInventory inventory = new LogicalInventory(8, false);
        inventory.insertIntoSlot(0, new ItemStack(Items.SPRUCE_LOG, 1));
        inventory.insertIntoSlot(2, new ItemStack(Items.MANGROVE_LOG, 3));
        assertEquals(6, inventory.distributeIntoSlots(new ItemStack(Items.JUNGLE_LOG, 8),
                new int[]{1, 3, 4}, new int[]{2, 2, 2}));
        assertEquals(1, inventory.getLogicalCount(0));
        assertEquals(Items.SPRUCE_LOG, inventory.getItemStack(0).getItem());
        assertEquals(3, inventory.getLogicalCount(2));
        assertEquals(Items.MANGROVE_LOG, inventory.getItemStack(2).getItem());
        assertEquals(2, inventory.getLogicalCount(1));
        assertEquals(2, inventory.getLogicalCount(3));
        assertEquals(2, inventory.getLogicalCount(4));
        assertEquals(10, inventory.getTotalCount());
    }

    @Test
    void dragDistributionRejectsIncompatibleTargetAtomically() {
        LogicalInventory inventory = new LogicalInventory(5, false);
        inventory.insertIntoSlot(0, new ItemStack(Items.SPRUCE_LOG, 1));
        assertEquals(0, inventory.distributeIntoSlots(new ItemStack(Items.MANGROVE_LOG, 3),
                new int[]{1, 0, 2}, new int[]{1, 1, 1}));
        assertEquals(1, inventory.getTotalCount());
        assertTrue(inventory.getItemStack(1).isEmpty());
        assertEquals(Items.SPRUCE_LOG, inventory.getItemStack(0).getItem());
    }

    @Test
    void dragDistributionRejectsOverflowOrDuplicateTargetsAtomically() {
        LogicalInventory inventory = new LogicalInventory(5, false);
        inventory.insertIntoSlot(1, new ItemStack(Items.JUNGLE_LOG, 64));
        assertEquals(0, inventory.distributeIntoSlots(new ItemStack(Items.JUNGLE_LOG, 4),
                new int[]{0, 1}, new int[]{2, 2}));
        assertEquals(0, inventory.distributeIntoSlots(new ItemStack(Items.JUNGLE_LOG, 4),
                new int[]{0, 0}, new int[]{2, 2}));
        assertTrue(inventory.getItemStack(0).isEmpty());
        assertEquals(64, inventory.getLogicalCount(1));
    }

    @Test
    void dragDistributionSupportsOversizedLogicalStacksSafely() {
        LogicalInventory inventory = new LogicalInventory(3, true);
        inventory.restoreSlot(0, new ItemStack(Items.OAK_LOG), Integer.MAX_VALUE - 1);
        assertEquals(2, inventory.distributeIntoSlots(new ItemStack(Items.OAK_LOG, 2),
                new int[]{0, 1}, new int[]{1, 1}));
        assertEquals(Integer.MAX_VALUE, inventory.getLogicalCount(0));
        assertEquals(1, inventory.getLogicalCount(1));
        assertEquals((long)Integer.MAX_VALUE + 1, inventory.getTotalCount());
    }

    @Test
    void sortOnceReordersWholeLogicalStacksWithoutTruncatingOversizedCounts() {
        LogicalInventory inventory = new LogicalInventory(5, true);
        inventory.insertIntoSlot(0, new ItemStack(Items.OAK_LOG, 64));
        inventory.insertIntoSlot(0, new ItemStack(Items.OAK_LOG, 64));
        inventory.insertIntoSlot(3, new ItemStack(Items.ACACIA_LOG, 20));
        assertEquals(128, inventory.getLogicalCount(0));
        assertTrue(inventory.sortOnce(1));
        assertEquals(20, inventory.getLogicalCount(0));
        assertEquals(128, inventory.getLogicalCount(1));
        assertEquals(148, inventory.getTotalCount());
        assertEquals(0, inventory.getLogicalCount(3));
        // A later deposit does not invoke another sort operation.
        inventory.insertIntoSlot(3, new ItemStack(Items.BIRCH_LOG, 3));
        assertEquals(3, inventory.getLogicalCount(3));
        assertEquals(128, inventory.getLogicalCount(1));
        assertTrue(inventory.sortOnce(1));
        assertEquals(3, inventory.getLogicalCount(1));
        assertEquals(128, inventory.getLogicalCount(2));
        assertEquals(151, inventory.getTotalCount());
    }

    @Test
    void sortOnceMergesEqualItemsAndPreservesComponentIdentity() {
        LogicalInventory inventory = new LogicalInventory(4, false);
        inventory.insertIntoSlot(0, new ItemStack(Items.OAK_LOG, 40));
        inventory.insertIntoSlot(2, new ItemStack(Items.OAK_LOG, 15));
        inventory.insertIntoSlot(3, new ItemStack(Items.ACACIA_LOG, 5));
        assertTrue(inventory.sortOnce(1));
        assertEquals(5, inventory.getLogicalCount(0));
        assertEquals(55, inventory.getLogicalCount(1));
        assertEquals(0, inventory.getLogicalCount(2));
        assertEquals(60, inventory.getTotalCount());
        assertFalse(inventory.sortOnce(1));
    }

    @Test
    void sortConsolidatesScatteredLogsWithoutLosingItems() {
        LogicalInventory inventory = new LogicalInventory(12, false);
        for (int slot = 0; slot < 9; slot++) {
            inventory.insertIntoSlot(slot, new ItemStack(Items.JUNGLE_LOG, 10));
        }
        inventory.insertIntoSlot(10, new ItemStack(Items.SPRUCE_LOG, 13));
        assertEquals(103, inventory.getTotalCount());
        assertTrue(inventory.sortOnce(1));
        assertEquals(64, inventory.getLogicalCount(0));
        assertEquals(26, inventory.getLogicalCount(1));
        assertEquals(13, inventory.getLogicalCount(2));
        assertEquals(0, inventory.getLogicalCount(3));
        assertEquals(103, inventory.getTotalCount());
        assertFalse(inventory.sortOnce(1));
        inventory.insertIntoSlot(8, new ItemStack(Items.JUNGLE_LOG, 5));
        assertEquals(5, inventory.getLogicalCount(8));
        assertTrue(inventory.sortOnce(1));
        assertEquals(31, inventory.getLogicalCount(1));
        assertEquals(0, inventory.getLogicalCount(8));
        assertEquals(108, inventory.getTotalCount());
    }

    @Test
    void sortConsolidatesExpandedCountsBeyondIntegerLimitAcrossSlots() {
        LogicalInventory inventory = new LogicalInventory(4, true);
        inventory.restoreSlot(0, new ItemStack(Items.OAK_LOG), Integer.MAX_VALUE);
        inventory.restoreSlot(1, new ItemStack(Items.OAK_LOG), 90);
        inventory.restoreSlot(3, new ItemStack(Items.OAK_LOG), 5);
        long total = (long) Integer.MAX_VALUE + 95;
        assertTrue(inventory.sortOnce(1));
        assertEquals(Integer.MAX_VALUE, inventory.getLogicalCount(0));
        assertEquals(95, inventory.getLogicalCount(1));
        assertEquals(0, inventory.getLogicalCount(2));
        assertEquals(total, inventory.getTotalCount());
        assertFalse(inventory.sortOnce(1));
    }

    @Test
    void sortRespectsNonStackableItemCapacity() {
        LogicalInventory inventory = new LogicalInventory(4, false);
        inventory.insertIntoSlot(0, new ItemStack(Items.DIAMOND_SWORD));
        inventory.insertIntoSlot(3, new ItemStack(Items.DIAMOND_SWORD));
        assertTrue(inventory.sortOnce(1));
        assertEquals(1, inventory.getLogicalCount(0));
        assertEquals(1, inventory.getLogicalCount(1));
        assertEquals(2, inventory.getTotalCount());
    }

    @Test
    void sortNeverMergesItemsWithDifferentDataComponents() {
        LogicalInventory inventory = new LogicalInventory(4, false);
        ItemStack named = new ItemStack(Items.OAK_LOG, 7);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Special Oak"));
        inventory.insertIntoSlot(1, new ItemStack(Items.OAK_LOG, 11));
        inventory.insertIntoSlot(2, named);
        inventory.insertIntoSlot(3, new ItemStack(Items.OAK_LOG, 9));
        assertTrue(inventory.sortOnce(1));
        assertEquals(27, inventory.getTotalCount());
        assertEquals(20, inventory.getLogicalCount(0));
        assertEquals(7, inventory.getLogicalCount(1));
        assertNull(inventory.getItemStack(0).get(DataComponents.CUSTOM_NAME));
        assertEquals("Special Oak", inventory.getItemStack(1)
                .get(DataComponents.CUSTOM_NAME).getString());
    }

    @Test
    void sortRespectsSixteenItemStackLimit() {
        LogicalInventory inventory = new LogicalInventory(5, false);
        inventory.insertIntoSlot(0, new ItemStack(Items.ENDER_PEARL, 14));
        inventory.insertIntoSlot(3, new ItemStack(Items.ENDER_PEARL, 13));
        assertTrue(inventory.sortOnce(1));
        assertEquals(16, inventory.getLogicalCount(0));
        assertEquals(11, inventory.getLogicalCount(1));
        assertEquals(27, inventory.getTotalCount());
    }

    @Test
    void createsInventoryWithRequestedSlotCount() {
        LogicalInventory inventory = new LogicalInventory(9, false);

        assertEquals(9, inventory.getSlotCount());
        assertTrue(inventory.isEmpty());
        assertEquals(0L, inventory.getTotalCount());
    }

    @Test
    void rejectsInventoryWithZeroSlots() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new LogicalInventory(0, false)
        );
    }

    @Test
    void normalModeRespectsVanillaStackLimit() {
        LogicalInventory inventory = new LogicalInventory(2, false);

        ItemStack remainder = inventory.insert(
                new ItemStack(Items.DIAMOND, 64)
        );

        assertTrue(remainder.isEmpty());
        assertEquals(64, inventory.getLogicalCount(0));
        assertEquals(0, inventory.getLogicalCount(1));
    }

    @Test
    void normalModeDoesNotMergeBeyondVanillaLimit() {
        LogicalInventory inventory = new LogicalInventory(2, false);

        inventory.insert(new ItemStack(Items.DIAMOND, 64));
        ItemStack remainder = inventory.insert(
                new ItemStack(Items.DIAMOND, 16)
        );

        assertTrue(remainder.isEmpty());
        assertEquals(64, inventory.getLogicalCount(0));
        assertEquals(16, inventory.getLogicalCount(1));
    }

    @Test
    void expandedModeMergesMatchingItemsBeyondVanillaLimit() {
        LogicalInventory inventory = new LogicalInventory(2, true);

        inventory.insert(new ItemStack(Items.DIAMOND, 64));
        inventory.insert(new ItemStack(Items.DIAMOND, 64));

        assertEquals(128, inventory.getLogicalCount(0));
        assertEquals(0, inventory.getLogicalCount(1));
    }

    @Test
    void expandedModeUsesIntegerMaximumAsSlotCapacity() {
        LogicalInventory inventory = new LogicalInventory(1, true);

        assertEquals(
                Integer.MAX_VALUE,
                inventory.getSlotCapacity(new ItemStack(Items.DIAMOND))
        );
    }

    @Test
    void normalModeUsesItemsOwnMaximumStackSize() {
        LogicalInventory inventory = new LogicalInventory(1, false);

        assertEquals(
                16,
                inventory.getSlotCapacity(new ItemStack(Items.ENDER_PEARL))
        );
    }

    @Test
    void differentItemsUseDifferentSlots() {
        LogicalInventory inventory = new LogicalInventory(3, true);

        inventory.insert(new ItemStack(Items.DIAMOND, 10));
        inventory.insert(new ItemStack(Items.EMERALD, 20));

        assertEquals(10, inventory.getLogicalCount(0));
        assertEquals(20, inventory.getLogicalCount(1));
        assertEquals(0, inventory.getLogicalCount(2));
    }

    @Test
    void fullInventoryReturnsUnacceptedItems() {
        LogicalInventory inventory = new LogicalInventory(1, false);

        inventory.insert(new ItemStack(Items.DIAMOND, 64));
        ItemStack remainder = inventory.insert(
                new ItemStack(Items.EMERALD, 16)
        );

        assertEquals(16, remainder.getCount());
        assertTrue(ItemStack.isSameItem(remainder, new ItemStack(Items.EMERALD)));
    }

    @Test
    void insertionDoesNotModifyCallerInput() {
        LogicalInventory inventory = new LogicalInventory(2, true);
        ItemStack input = new ItemStack(Items.DIAMOND, 32);

        inventory.insert(input);

        assertEquals(32, input.getCount());
        assertEquals(32, inventory.getLogicalCount(0));
    }

    @Test
    void extractionReturnsLegalStackAndUpdatesInventory() {
        LogicalInventory inventory = new LogicalInventory(1, true);

        inventory.insert(new ItemStack(Items.DIAMOND, 64));
        inventory.insert(new ItemStack(Items.DIAMOND, 64));

        ItemStack extracted = inventory.extract(0, 1000);

        assertEquals(64, extracted.getCount());
        assertTrue(extracted.getCount() <= extracted.getMaxStackSize());
        assertEquals(64, inventory.getLogicalCount(0));
    }

    @Test
    void extractionRemovesSlotWhenItBecomesEmpty() {
        LogicalInventory inventory = new LogicalInventory(1, false);

        inventory.insert(new ItemStack(Items.DIAMOND, 32));

        ItemStack extracted = inventory.extract(0, 32);

        assertEquals(32, extracted.getCount());
        assertEquals(0, inventory.getLogicalCount(0));
        assertTrue(inventory.getItemStack(0).isEmpty());
        assertTrue(inventory.isEmpty());
    }

    @Test
    void visibleItemStackNeverExceedsVanillaLimit() {
        LogicalInventory inventory = new LogicalInventory(1, true);

        inventory.insert(new ItemStack(Items.DIAMOND, 64));
        inventory.insert(new ItemStack(Items.DIAMOND, 64));

        ItemStack visible = inventory.getItemStack(0);

        assertEquals(64, visible.getCount());
        assertTrue(visible.getCount() <= visible.getMaxStackSize());
        assertEquals(128, inventory.getLogicalCount(0));
    }

    @Test
    void itemComponentsArePreserved() {
        LogicalInventory inventory = new LogicalInventory(2, true);

        ItemStack namedDiamond = new ItemStack(Items.DIAMOND);
        namedDiamond.set(
                DataComponents.CUSTOM_NAME,
                Component.literal("Special Diamond")
        );

        inventory.insert(namedDiamond);

        ItemStack visible = inventory.getItemStack(0);

        assertEquals(
                Component.literal("Special Diamond"),
                visible.get(DataComponents.CUSTOM_NAME)
        );
    }

    @Test
    void extractionFromInvalidSlotIsRejected() {
        LogicalInventory inventory = new LogicalInventory(2, false);

        assertThrows(
                IndexOutOfBoundsException.class,
                () -> inventory.extract(2, 1)
        );
    }

    @Test
    void negativeSlotIsRejected() {
        LogicalInventory inventory = new LogicalInventory(2, false);

        assertThrows(
                IndexOutOfBoundsException.class,
                () -> inventory.getLogicalCount(-1)
        );
    }

    @Test
    void emptyInputDoesNotChangeInventory() {
        LogicalInventory inventory = new LogicalInventory(2, true);

        ItemStack remainder = inventory.insert(ItemStack.EMPTY);

        assertTrue(remainder.isEmpty());
        assertTrue(inventory.isEmpty());
        assertEquals(0L, inventory.getTotalCount());
    }

    @Test
    void totalCountUsesLongAcrossSlots() {
        LogicalInventory inventory = new LogicalInventory(2, true);

        inventory.insert(new ItemStack(Items.DIAMOND, 64));
        inventory.insert(new ItemStack(Items.EMERALD, 64));

        assertEquals(128L, inventory.getTotalCount());
    }

    @Test
    void oversizedInputIsRejected() {
        LogicalInventory inventory = new LogicalInventory(2, true);

        ItemStack oversized = new ItemStack(Items.DIAMOND, 65);

        assertThrows(
                IllegalArgumentException.class,
                () -> inventory.insert(oversized)
        );
    }

    @Test
    void insertionFillsExistingPartialStackBeforeEmptySlot() {
        LogicalInventory inventory = new LogicalInventory(2, false);

        inventory.insert(new ItemStack(Items.DIAMOND, 60));
        ItemStack remainder = inventory.insert(new ItemStack(Items.DIAMOND, 10));

        assertTrue(remainder.isEmpty());
        assertEquals(64, inventory.getLogicalCount(0));
        assertEquals(6, inventory.getLogicalCount(1));
        assertEquals(70L, inventory.getTotalCount());
    }

    @Test
    void fullInventoryReturnsRemainderWithoutLosingItems() {
        LogicalInventory inventory = new LogicalInventory(1, false);

        inventory.insert(new ItemStack(Items.DIAMOND, 60));
        ItemStack remainder = inventory.insert(new ItemStack(Items.DIAMOND, 10));

        assertEquals(6, remainder.getCount());
        assertEquals(64, inventory.getLogicalCount(0));
        assertEquals(64L, inventory.getTotalCount());
        assertEquals(70, 64 + remainder.getCount());
    }

    @Test
    void itemsWithDifferentCustomNamesDoNotMerge() {
        LogicalInventory inventory = new LogicalInventory(2, true);

        ItemStack first = new ItemStack(Items.DIAMOND, 10);
        first.set(DataComponents.CUSTOM_NAME, Component.literal("First"));

        ItemStack second = new ItemStack(Items.DIAMOND, 20);
        second.set(DataComponents.CUSTOM_NAME, Component.literal("Second"));

        inventory.insert(first);
        inventory.insert(second);

        assertEquals(10, inventory.getLogicalCount(0));
        assertEquals(20, inventory.getLogicalCount(1));
        assertEquals(30L, inventory.getTotalCount());
    }

    @Test
    void modifyingReturnedItemStackDoesNotModifyInventory() {
        LogicalInventory inventory = new LogicalInventory(1, true);

        inventory.insert(new ItemStack(Items.DIAMOND, 32));

        ItemStack returned = inventory.getItemStack(0);
        returned.shrink(10);

        assertEquals(22, returned.getCount());
        assertEquals(32, inventory.getLogicalCount(0));
    }


    @Test
    void normalBagUses144Slots() {
        LogicalInventory inventory = new LogicalInventory(false);

        assertEquals(144, inventory.getSlotCount());
        assertFalse(inventory.hasExpandedTreasure());
        assertEquals(64, inventory.getSlotCapacity(new ItemStack(Items.DIAMOND)));
    }

    @Test
    void expandedTreasureBagUses360Slots() {
        LogicalInventory inventory = new LogicalInventory(true);

        assertEquals(360, inventory.getSlotCount());
        assertTrue(inventory.hasExpandedTreasure());
        assertEquals(
                Integer.MAX_VALUE,
                inventory.getSlotCapacity(new ItemStack(Items.DIAMOND))
        );

        assertEquals(0, inventory.getLogicalCount(359));
    }

    @Test
    void restoresNormalSlot() {
        LogicalInventory inventory = new LogicalInventory(false);

        inventory.restoreSlot(5, new ItemStack(Items.DIAMOND, 1), 32);

        assertEquals(32, inventory.getLogicalCount(5));
        assertEquals(32, inventory.getItemStack(5).getCount());
    }

    @Test
    void restoresExpandedSlotWithIntegerMaximumQuantity() {
        LogicalInventory inventory = new LogicalInventory(true);

        inventory.restoreSlot(
                359,
                new ItemStack(Items.DIAMOND, 1),
                Integer.MAX_VALUE
        );

        assertEquals(Integer.MAX_VALUE, inventory.getLogicalCount(359));
        assertEquals(Integer.MAX_VALUE, inventory.getTotalCount());
        assertEquals(64, inventory.getItemStack(359).getCount());
    }

    @Test
    void restorationPreservesItemComponents() {
        LogicalInventory inventory = new LogicalInventory(true);

        ItemStack template = new ItemStack(Items.DIAMOND, 1);
        template.set(
                DataComponents.CUSTOM_NAME,
                Component.literal("Restored Diamond")
        );

        inventory.restoreSlot(0, template, 128);

        assertEquals(
                Component.literal("Restored Diamond"),
                inventory.getItemStack(0).get(DataComponents.CUSTOM_NAME)
        );
        assertEquals(128, inventory.getLogicalCount(0));
    }

    @Test
    void restorationRejectsInvalidSlot() {
        LogicalInventory inventory = new LogicalInventory(false);

        assertThrows(
                IndexOutOfBoundsException.class,
                () -> inventory.restoreSlot(
                        inventory.getSlotCount(),
                        new ItemStack(Items.DIAMOND, 1),
                        1
                )
        );
    }

    @Test
    void restorationRejectsOccupiedSlot() {
        LogicalInventory inventory = new LogicalInventory(false);
        inventory.insert(new ItemStack(Items.DIAMOND, 10));

        assertThrows(
                IllegalStateException.class,
                () -> inventory.restoreSlot(
                        0,
                        new ItemStack(Items.EMERALD, 1),
                        10
                )
        );
    }

    @Test
    void restorationRejectsEmptyItemTemplate() {
        LogicalInventory inventory = new LogicalInventory(true);

        assertThrows(
                IllegalArgumentException.class,
                () -> inventory.restoreSlot(0, ItemStack.EMPTY, 1)
        );
    }

    @Test
    void restorationRejectsTemplateWithMoreThanOneItem() {
        LogicalInventory inventory = new LogicalInventory(true);

        assertThrows(
                IllegalArgumentException.class,
                () -> inventory.restoreSlot(
                        0,
                        new ItemStack(Items.DIAMOND, 2),
                        2
                )
        );
    }

    @Test
    void restorationRejectsZeroQuantity() {
        LogicalInventory inventory = new LogicalInventory(true);

        assertThrows(
                IllegalArgumentException.class,
                () -> inventory.restoreSlot(
                        0,
                        new ItemStack(Items.DIAMOND, 1),
                        0
                )
        );
    }

    @Test
    void restorationRejectsQuantityAboveNormalCapacity() {
        LogicalInventory inventory = new LogicalInventory(false);

        assertThrows(
                IllegalArgumentException.class,
                () -> inventory.restoreSlot(
                        0,
                        new ItemStack(Items.DIAMOND, 1),
                        65
                )
        );
    }


}
