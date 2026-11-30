package com.adventurersbag.repair;

import com.adventurersbag.data.*;
import com.adventurersbag.inventory.LogicalInventory;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.*;
import net.minecraft.world.SimpleContainer;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class BagRepairTest {
    private static ItemStack tool(int damage){var stack=new ItemStack(Items.DIAMOND_SWORD);stack.setDamageValue(damage);return stack;}
    @Test void incrementalRepairRoundsUpAndEventuallyStopsAtZero(){
        assertEquals(990,BagRepair.repairedDamage(1000,1000));
        assertEquals(2,BagRepair.repairedDamage(3,10));assertEquals(0,BagRepair.repairedDamage(1,10));
        int damage=1000;for(int i=0;i<100;i++)damage=BagRepair.repairedDamage(damage,1000);assertEquals(0,damage);
        assertEquals(0,BagRepair.repairedDamage(0,1000));assertEquals(3,BagRepair.repairedDamage(3,0));
        assertTrue(BagRepair.repairedDamage(Integer.MAX_VALUE,Integer.MAX_VALUE)>0);
    }
    @Test void repairChangesOnlyDamageAndDoesNotMutateTheOriginal(){
        var original=tool(100);original.set(DataComponents.CUSTOM_NAME,Component.literal("Keep name"));original.set(DataComponents.REPAIR_COST,15);
        var expected=original.copy();expected.setDamageValue(BagRepair.repairedDamage(100,original.getMaxDamage()));
        assertTrue(ItemStack.matches(expected,BagRepair.repaired(original)));assertEquals(100,original.getDamageValue());
        var healthy=new ItemStack(Items.DIAMOND,17);assertTrue(ItemStack.matches(healthy,BagRepair.repaired(healthy)));
    }
    @Test void containerRepairPreservesOtherItemsAndSlotPositions() {
        var chest = new SimpleContainer(tool(100), ItemStack.EMPTY, tool(200), new ItemStack(Items.DIAMOND, 40));
        assertEquals(2, BagRepair.repairContainer(chest));
        assertTrue(chest.getItem(0).getDamageValue() < 100);
        assertTrue(chest.getItem(1).isEmpty());
        assertTrue(chest.getItem(2).getDamageValue() < 200);
        assertEquals(40, chest.getItem(3).getCount());
    }
    @Test void logicalRepairsPreserveOversizedCountsAndSlotPositions(){
        var inventory=new LogicalInventory(true);var stack=tool(100);
        // One logical slot can contain billions of otherwise unstackable tools.
        for(int i=0;i<3;i++)inventory.insertIntoSlot(7,stack);
        int count=inventory.getLogicalCount(7);
        assertEquals(1,inventory.repairDamagedItems(BagRepair::repairedDamage));assertEquals(count,inventory.getLogicalCount(7));
        assertTrue(inventory.getItemStack(7).getDamageValue()<100);assertTrue(inventory.getItemStack(0).isEmpty());
        assertEquals(0,inventory.repairDamagedItems((damage,max)->damage+100));
    }
    @Test void bagRepairsRequireOwnershipAndDirtyOnlyChangedInventories(){
        var db=new BagWorldData();var owner=UUID.randomUUID();var bag=UUID.randomUUID();var inventory=new LogicalInventory(false);inventory.insert(tool(100));
        db.registerBag(new BagRecord(bag,owner,null,inventory));db.setDirty(false);
        assertEquals(0,db.repairInventory(bag,UUID.randomUUID(),BagRepair::repairedDamage));assertFalse(db.isDirty());
        assertEquals(1,db.repairInventory(bag,owner,BagRepair::repairedDamage));assertTrue(db.isDirty());
        assertEquals(1,db.getLogicalCount(bag,0));
    }
}
