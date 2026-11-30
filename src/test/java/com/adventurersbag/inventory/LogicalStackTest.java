package com.adventurersbag.inventory;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LogicalStackTest {

    @Test
    void canCreateStackLargerThanVanillaLimit() {
        LogicalStack stack = LogicalStack.of(
                new ItemStack(Items.DIAMOND),
                1000
        );

        assertEquals(1000, stack.getCount());
        assertEquals(64, stack.getMaxLegalStackSize());
        assertFalse(stack.isEmpty());
    }

    @Test
    void extractionNeverExceedsVanillaStackLimit() {
        LogicalStack stack = LogicalStack.of(
                new ItemStack(Items.DIAMOND),
                1000
        );

        ItemStack extracted = stack.extract(1000);

        assertEquals(64, extracted.getCount());
        assertEquals(936, stack.getCount());
        assertTrue(extracted.getCount() <= extracted.getMaxStackSize());
    }

    @Test
    void extractionRemovesOnlyTheRequestedLegalAmount() {
        LogicalStack stack = LogicalStack.of(
                new ItemStack(Items.DIAMOND),
                100
        );

        ItemStack first = stack.extract(32);
        ItemStack second = stack.extract(32);

        assertEquals(32, first.getCount());
        assertEquals(32, second.getCount());
        assertEquals(36, stack.getCount());
    }

    @Test
    void addingItemsRespectsLogicalCapacity() {
        LogicalStack stack = LogicalStack.of(
                new ItemStack(Items.DIAMOND),
                100
        );

        int accepted = stack.add(50);

        assertEquals(50, accepted);
        assertEquals(150, stack.getCount());
    }

    @Test
    void logicalStackCannotExceedIntegerMaximum() {
        LogicalStack stack = LogicalStack.of(
                new ItemStack(Items.DIAMOND),
                Integer.MAX_VALUE - 1
        );

        int accepted = stack.add(10);

        assertEquals(1, accepted);
        assertEquals(Integer.MAX_VALUE, stack.getCount());
        assertEquals(0, stack.getRemainingCapacity());
    }

    @Test
    void removingItemsCannotMakeCountNegative() {
        LogicalStack stack = LogicalStack.of(
                new ItemStack(Items.DIAMOND),
                10
        );

        int removed = stack.remove(25);

        assertEquals(10, removed);
        assertEquals(0, stack.getCount());
        assertTrue(stack.isEmpty());
    }

    @Test
    void differentItemsCannotMerge() {
        LogicalStack diamonds = LogicalStack.of(
                new ItemStack(Items.DIAMOND),
                100
        );

        ItemStack emerald = new ItemStack(Items.EMERALD);

        assertFalse(diamonds.canMerge(emerald));
    }

    @Test
    void matchingItemsCanMerge() {
        LogicalStack diamonds = LogicalStack.of(
                new ItemStack(Items.DIAMOND),
                100
        );

        ItemStack moreDiamonds = new ItemStack(Items.DIAMOND, 16);

        assertTrue(diamonds.canMerge(moreDiamonds));
    }

    @Test
    void emptyItemStackCreatesEmptyLogicalStack() {
        LogicalStack stack = LogicalStack.fromItemStack(ItemStack.EMPTY);

        assertTrue(stack.isEmpty());
        assertEquals(0, stack.getCount());
        assertEquals(0, stack.getMaxLegalStackSize());
    }

    @Test
    void zeroQuantityCreatesEmptyLogicalStack() {
        LogicalStack stack = LogicalStack.of(
                new ItemStack(Items.DIAMOND),
                0
        );

        assertTrue(stack.isEmpty());
    }

    @Test
    void negativeQuantityIsRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> LogicalStack.of(new ItemStack(Items.DIAMOND), -1)
        );
    }

    @Test
    void addingToEmptyStackIsRejected() {
        LogicalStack stack = LogicalStack.empty();

        assertThrows(
                IllegalStateException.class,
                () -> stack.add(1)
        );
    }

    @Test
    void copyingStackPreservesItsLogicalQuantity() {
        LogicalStack original = LogicalStack.of(
                new ItemStack(Items.DIAMOND),
                500
        );

        LogicalStack copy = original.copy();

        assertEquals(500, copy.getCount());

        copy.remove(100);

        assertEquals(500, original.getCount());
        assertEquals(400, copy.getCount());
    }
}
