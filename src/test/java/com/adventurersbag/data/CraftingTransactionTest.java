package com.adventurersbag.data;

import com.adventurersbag.inventory.LogicalInventory;
import net.minecraft.world.item.*;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class CraftingTransactionTest {
    @Test void staleIngredientPlanCannotOverwriteNewBagItems(){
        var db=new BagWorldData();var id=UUID.randomUUID();var inventory=new LogicalInventory(false);inventory.insert(new ItemStack(Items.DIAMOND,8));
        db.registerBag(new BagRecord(id,UUID.randomUUID(),null,inventory));var before=db.craftingSnapshot(id);var after=before.copy();after.extract(0,2);
        db.insert(id,new ItemStack(Items.EMERALD,5));assertFalse(db.commitCrafting(id,before,after));
        assertEquals(8,db.getLogicalCount(id,0));assertEquals(5,db.getLogicalCount(id,1));
    }
    @Test void successfulCommitDoesNotRetainMutableCandidateReferences(){
        var db=new BagWorldData();var id=UUID.randomUUID();var inventory=new LogicalInventory(true);inventory.insert(new ItemStack(Items.DIAMOND,64));
        db.registerBag(new BagRecord(id,UUID.randomUUID(),null,inventory));var before=db.craftingSnapshot(id);var after=before.copy();after.extract(0,2);
        assertTrue(db.commitCrafting(id,before,after));after.extract(0,10);assertEquals(62,db.getLogicalCount(id,0));assertEquals(64,before.getLogicalCount(0));
    }
}
