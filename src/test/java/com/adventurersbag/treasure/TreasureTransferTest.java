package com.adventurersbag.treasure;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class TreasureTransferTest {
    @Test void slotSelectionOnlyAcceptsAnIndexInTheSourceContainer() {
        var storage = new SimpleContainer(9);
        var playerInventory = new SimpleContainer(36);
        assertEquals(3, TreasureTransport.sourceIndex(storage,
                new net.minecraft.world.inventory.Slot(storage, 3, 0, 0)));
        assertEquals(-1, TreasureTransport.sourceIndex(storage,
                new net.minecraft.world.inventory.Slot(playerInventory, 3, 0, 0)));
        assertEquals(-1, TreasureTransport.sourceIndex(storage,
                new net.minecraft.world.inventory.Slot(storage, 9, 0, 0)));
    }

    @Test void bulkRoutingMovesBillionsAndKeepsExactUnacceptedRemainders() {
        long[] inserted = {0};
        var network = new com.adventurersbag.compat.MeNetwork() {
            @Override public Object identity() { return this; }
            @Override public List<Entry> contents() { return List.of(); }
            @Override public int insert(ItemStack stack, boolean simulate) { throw new AssertionError("Used stack transfer"); }
            @Override public ItemStack extract(ItemStack stack, int amount) { return ItemStack.EMPTY; }
            @Override public int insertQuantity(ItemStack template, int amount) {
                assertTrue(template.is(Items.COBBLESTONE));
                assertEquals(1, template.getCount());
                int accepted = Math.min(1_500_000_000, amount);
                inserted[0] += accepted;
                return accepted;
            }
        };
        var chest = new SimpleContainer(2);
        var room = new TreasureTransfer.RoomTargets(List.of(network), List.of(chest));
        var first = new TreasureTransfer.BulkBuffer(new ItemStack(Items.COBBLESTONE, 2_000_000_000));
        TreasureTransfer.moveBulkInRoomOrder(first, List.of(() -> room));
        assertEquals(499_999_872, first.getItem(0).getCount());
        assertEquals(64, chest.getItem(0).getCount());
        assertEquals(64, chest.getItem(1).getCount());
        var second = new TreasureTransfer.BulkBuffer(new ItemStack(Items.COBBLESTONE, 2_000_000_000));
        TreasureTransfer.moveBulkInRoomOrder(second, List.of(() -> room));
        assertEquals(500_000_000, second.getItem(0).getCount());
        assertEquals(3_000_000_000L, inserted[0]);
    }

    @Test void partialTransferLeavesExactRemainderAndRetryDoesNotDuplicate() {
        var source=new SimpleContainer(new ItemStack(Items.DIAMOND,40));
        var destination=new SimpleContainer(new ItemStack(Items.DIAMOND,60));
        assertEquals(4,TreasureTransfer.move(source,0,List.of(destination)));
        assertEquals(36,source.getItem(0).getCount());
        assertEquals(64,destination.getItem(0).getCount());
        assertEquals(0,TreasureTransfer.move(source,0,List.of(destination)));
        assertEquals(100,source.getItem(0).getCount()+destination.getItem(0).getCount());
    }
    @Test void fillsMatchingStacksBeforeEmptySlotsAcrossContainers() {
        var source=new SimpleContainer(new ItemStack(Items.DIAMOND,20));
        var empty=new SimpleContainer(1);
        var partial=new SimpleContainer(new ItemStack(Items.DIAMOND,60));
        assertEquals(20,TreasureTransfer.move(source,0,List.of(empty,partial)));
        assertTrue(source.getItem(0).isEmpty());
        assertEquals(64,partial.getItem(0).getCount());
        assertEquals(16,empty.getItem(0).getCount());
    }
    @Test void preservesComponentsAndDoesNotMergeDifferentNames() {
        ItemStack named=new ItemStack(Items.DIAMOND,8);
        named.set(DataComponents.CUSTOM_NAME,Component.literal("Precious"));
        var source=new SimpleContainer(named);
        var target=new SimpleContainer(new ItemStack(Items.DIAMOND,60),ItemStack.EMPTY);
        assertEquals(8,TreasureTransfer.move(source,0,List.of(target)));
        assertEquals(60,target.getItem(0).getCount());
        assertEquals(named.getComponents(),target.getItem(1).getComponents());
    }
    @Test void preservesDamagedNamedEquipmentAsWholeStacks() {
        var sword=new ItemStack(Items.DIAMOND_SWORD);
        sword.setDamageValue(125);
        sword.set(DataComponents.CUSTOM_NAME,Component.literal("Old sword"));
        var source=new SimpleContainer(sword.copy());
        var target=new SimpleContainer(2);
        assertEquals(1,TreasureTransfer.move(source,0,List.of(target)));
        assertTrue(ItemStack.matches(sword,target.getItem(0)));
    }
    @Test void preservesNestedContainerContents() {
        var box=new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER,net.minecraft.world.item.component.ItemContainerContents.fromItems(
            List.of(new ItemStack(Items.DIAMOND,23),new ItemStack(Items.GOLD_INGOT,9))));
        var original=box.copy();
        var source=new SimpleContainer(box);
        var target=new SimpleContainer(1);
        assertEquals(1,TreasureTransfer.move(source,0,List.of(target)));
        assertTrue(source.getItem(0).isEmpty());
        assertTrue(ItemStack.matches(original,target.getItem(0)));
    }
    @Test void respectsContainerLimitsAndInsertionRestrictions() {
        var source=new SimpleContainer(new ItemStack(Items.ENDER_PEARL,16));
        var limited=new SimpleContainer(2) {
            @Override public int getMaxStackSize() {return 3;}
            @Override public boolean canPlaceItem(int slot,ItemStack stack) {return slot==1;}
        };
        assertEquals(3,TreasureTransfer.move(source,0,List.of(limited)));
        assertEquals(13,source.getItem(0).getCount());
        assertTrue(limited.getItem(0).isEmpty());
        assertEquals(3,limited.getItem(1).getCount());
    }
    @Test void duplicateDestinationReferencesCannotConsumeItemsTwice() {
        var source=new SimpleContainer(new ItemStack(Items.DIAMOND,40));
        var target=new SimpleContainer(new ItemStack(Items.DIAMOND,60));
        assertEquals(4,TreasureTransfer.move(source,0,List.of(target,target)));
        assertEquals(36,source.getItem(0).getCount());
        assertEquals(64,target.getItem(0).getCount());
    }
    @Test void skipsSourceContainer() {
        var source=new SimpleContainer(new ItemStack(Items.DIAMOND,8),ItemStack.EMPTY);
        assertEquals(0,TreasureTransfer.move(source,0,List.of(source)));
        assertEquals(8,source.getItem(0).getCount());
    }
    @Test void fullAndEmptyInputsRemainUnchanged() {
        var source=new SimpleContainer(new ItemStack(Items.DIAMOND,8),ItemStack.EMPTY);
        var target=new SimpleContainer(new ItemStack(Items.STONE,64));
        assertEquals(0,TreasureTransfer.move(source,0,List.of(target)));
        assertEquals(0,TreasureTransfer.move(source,1,List.of(target)));
        assertEquals(8,source.getItem(0).getCount());
        assertEquals(Items.STONE,target.getItem(0).getItem());
    }
    @Test void abortsIfDestinationChangesDuringPlanning() {
        var source=new SimpleContainer(new ItemStack(Items.DIAMOND,8));
        var target=new SimpleContainer(1) {
            private int reads;
            @Override public ItemStack getItem(int slot) {
                if (++reads==2) setItem(slot,new ItemStack(Items.EMERALD,3));
                return super.getItem(slot);
            }
        };
        assertEquals(0,TreasureTransfer.move(source,0,List.of(target)));
        assertEquals(8,source.getItem(0).getCount());
        assertEquals(Items.EMERALD,target.getItem(0).getItem());
    }
}
