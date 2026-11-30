package com.adventurersbag.inventory;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class LogicalInventorySlotTransferTest {
    @Test void depositAffectsOnlySelectedSlot() {
        LogicalInventory inventory = new LogicalInventory(false);
        inventory.insert(new ItemStack(Items.DIAMOND, 20));
        ItemStack rejected = inventory.insertIntoSlot(1, new ItemStack(Items.EMERALD, 7));
        assertTrue(rejected.isEmpty());
        assertEquals(20, inventory.getLogicalCount(0));
        assertEquals(7, inventory.getLogicalCount(1));
    }

    @Test void incompatibleSlotRejectsDepositWithoutMutation() {
        LogicalInventory inventory = new LogicalInventory(false);
        inventory.insert(new ItemStack(Items.DIAMOND, 5));
        ItemStack rejected = inventory.insertIntoSlot(0, new ItemStack(Items.EMERALD, 9));
        assertEquals(9, rejected.getCount());
        assertEquals(5, inventory.getLogicalCount(0));
    }

    @Test void normalSlotPartiallyAcceptsAndReturnsRemainder() {
        LogicalInventory inventory = new LogicalInventory(false);
        inventory.insertIntoSlot(0, new ItemStack(Items.DIAMOND, 60));
        ItemStack remainder = inventory.insertIntoSlot(0, new ItemStack(Items.DIAMOND, 10));
        assertEquals(6, remainder.getCount());
        assertEquals(64, inventory.getLogicalCount(0));
    }

    @Test void expandedSlotCanStoreAndWithdrawOversizedLogicalCount() {
        LogicalInventory inventory = new LogicalInventory(true);
        for (int i = 0; i < 3; i++) {
            assertTrue(inventory.insertIntoSlot(0, new ItemStack(Items.DIAMOND, 64)).isEmpty());
        }
        assertEquals(192, inventory.getLogicalCount(0));
        assertEquals(64, inventory.getItemStack(0).getCount());
        assertEquals(64, inventory.extract(0, 500).getCount());
        assertEquals(128, inventory.getLogicalCount(0));
    }

    @Test void rejectsIllegalOversizedInput() {
        LogicalInventory inventory = new LogicalInventory(true);
        assertThrows(IllegalArgumentException.class,
                () -> inventory.insertIntoSlot(0, new ItemStack(Items.DIAMOND, 65)));
        assertEquals(0, inventory.getLogicalCount(0));
    }

    @Test void rejectsOutOfBoundsSlot() {
        LogicalInventory inventory = new LogicalInventory(false);
        assertThrows(IndexOutOfBoundsException.class,
                () -> inventory.insertIntoSlot(144, new ItemStack(Items.DIAMOND)));
    }
}
