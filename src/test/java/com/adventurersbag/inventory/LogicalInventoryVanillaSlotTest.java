package com.adventurersbag.inventory;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LogicalInventoryVanillaSlotTest {
    @Test
    void replacementPreservesValidVanillaStacks() {
        LogicalInventory inventory = new LogicalInventory(false);
        assertTrue(inventory.replaceVanillaSlot(0, new ItemStack(Items.COBBLESTONE, 64)));
        assertEquals(64, inventory.getLogicalCount(0));
        assertTrue(inventory.replaceVanillaSlot(0, new ItemStack(Items.COBBLESTONE, 32)));
        assertEquals(32, inventory.getLogicalCount(0));
        assertTrue(inventory.replaceVanillaSlot(0, ItemStack.EMPTY));
        assertEquals(0, inventory.getLogicalCount(0));
    }

    @Test
    void replacementCanSwapDifferentOrdinaryItems() {
        LogicalInventory inventory = new LogicalInventory(false);
        inventory.replaceVanillaSlot(0, new ItemStack(Items.COBBLESTONE, 64));
        assertTrue(inventory.replaceVanillaSlot(0, new ItemStack(Items.DIRT, 20)));
        assertEquals(20, inventory.getLogicalCount(0));
        assertTrue(ItemStack.isSameItem(inventory.getItemStack(0), new ItemStack(Items.DIRT)));
    }

    @Test
    void replacingAnOversizedLogicalSlotIsRejectedWithoutTruncation() {
        LogicalInventory inventory = new LogicalInventory(true);
        inventory.insertIntoSlot(0, new ItemStack(Items.COBBLESTONE, 64));
        inventory.insertIntoSlot(0, new ItemStack(Items.COBBLESTONE, 64));
        assertEquals(128, inventory.getLogicalCount(0));
        assertFalse(inventory.replaceVanillaSlot(0, ItemStack.EMPTY));
        assertEquals(128, inventory.getLogicalCount(0));
    }
}
