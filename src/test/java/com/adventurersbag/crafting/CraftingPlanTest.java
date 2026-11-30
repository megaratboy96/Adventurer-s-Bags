package com.adventurersbag.crafting;

import com.adventurersbag.inventory.LogicalInventory;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;
import java.util.Arrays;
import static org.junit.jupiter.api.Assertions.*;

class CraftingPlanTest {
    private static ItemStack[] empty(int n){var a=new ItemStack[n];Arrays.fill(a,ItemStack.EMPTY);return a;}
    private static Ingredient[] ingredients(){var a=new Ingredient[9];Arrays.fill(a,Ingredient.EMPTY);return a;}
    @Test void recipePullsBagBeforePlayerAndDoesNotMutateSourceUntilCommit(){
        var bag=new LogicalInventory(false);bag.insert(new ItemStack(Items.DIAMOND,8));var player=empty(36);player[0]=new ItemStack(Items.DIAMOND,4);
        var inputs=ingredients();inputs[0]=Ingredient.of(Items.DIAMOND);inputs[4]=Ingredient.of(Items.DIAMOND);
        var plan=CraftingPlan.recipe(bag,player,empty(9),inputs,false);
        assertNotNull(plan);assertEquals(6,plan.bag().getLogicalCount(0));assertEquals(4,plan.player()[0].getCount());
        assertEquals(1,plan.grid()[0].getCount());assertEquals(1,plan.grid()[4].getCount());assertEquals(8,bag.getLogicalCount(0));
    }
    @Test void meRecipeUsesNetworkBeforeBagAndPlayer() {
        var bag = new LogicalInventory(false);
        bag.insert(new ItemStack(Items.DIAMOND, 8));
        var player = empty(36);
        player[0] = new ItemStack(Items.DIAMOND, 4);
        var inputs = ingredients();
        inputs[0] = Ingredient.of(Items.DIAMOND);
        inputs[1] = Ingredient.of(Items.DIAMOND);
        var network = java.util.List.of(new com.adventurersbag.compat.MeNetwork.Entry(new ItemStack(Items.DIAMOND), 1));

        var plan = CraftingPlan.recipe(bag, player, empty(9), inputs, false, network);

        assertNotNull(plan);
        assertEquals(1, plan.networkItems().stream().mapToInt(ItemStack::getCount).sum());
        assertEquals(7, plan.bag().getLogicalCount(0));
        assertEquals(4, plan.player()[0].getCount());
        assertEquals(8, bag.getLogicalCount(0));
    }
    @Test void missingIngredientsNeverPartiallyMoveItems(){
        var bag=new LogicalInventory(false);bag.insert(new ItemStack(Items.DIAMOND,1));var inputs=ingredients();inputs[0]=Ingredient.of(Items.DIAMOND);inputs[1]=Ingredient.of(Items.DIAMOND);
        assertNull(CraftingPlan.recipe(bag,empty(36),empty(9),inputs,false));assertEquals(1,bag.getLogicalCount(0));
    }
    @Test void meOnlyRecipeDoesNotUseBagOrPlayerIngredients() {
        var bag = new LogicalInventory(false);
        bag.insert(new ItemStack(Items.PAPER));
        var player = empty(36);
        player[0] = new ItemStack(Items.SLIME_BALL);
        var inputs = ingredients();
        inputs[0] = Ingredient.of(Items.PAPER);
        inputs[1] = Ingredient.of(Items.SLIME_BALL);
        var paper = new com.adventurersbag.compat.MeNetwork.Entry(new ItemStack(Items.PAPER), 1);
        var slime = new com.adventurersbag.compat.MeNetwork.Entry(new ItemStack(Items.SLIME_BALL), 1);

        assertNull(CraftingPlan.recipe(bag, player, empty(9), inputs, false, java.util.List.of(paper), true));
        var plan = CraftingPlan.recipe(bag, player, empty(9), inputs, false, java.util.List.of(paper, slime), true);
        assertNotNull(plan);
        assertEquals(2, plan.networkItems().size());
        assertEquals(1, plan.bag().getTotalCount());
        assertEquals(1, plan.player()[0].getCount());
    }
    @Test void overlappingAlternativesDoNotStealTheOnlyRestrictedIngredient(){
        var bag=new LogicalInventory(false);bag.insert(new ItemStack(Items.OAK_PLANKS));bag.insert(new ItemStack(Items.BIRCH_PLANKS));
        var inputs=ingredients();inputs[0]=Ingredient.of(Items.OAK_PLANKS,Items.BIRCH_PLANKS);inputs[1]=Ingredient.of(Items.OAK_PLANKS);
        var plan=CraftingPlan.recipe(bag,empty(36),empty(9),inputs,false);
        assertNotNull(plan);assertEquals(Items.BIRCH_PLANKS,plan.grid()[0].getItem());assertEquals(Items.OAK_PLANKS,plan.grid()[1].getItem());
    }
    @Test void maxTransferBalancesRepeatedIngredientsAndUsesOversizedLogicalCounts(){
        var bag=new LogicalInventory(true);for(int i=0;i<3;i++)bag.insert(new ItemStack(Items.DIAMOND,64));bag.insert(new ItemStack(Items.DIAMOND,8));var inputs=ingredients();inputs[0]=Ingredient.of(Items.DIAMOND);inputs[3]=Ingredient.of(Items.DIAMOND);
        var plan=CraftingPlan.recipe(bag,empty(36),empty(9),inputs,true);
        assertNotNull(plan);assertEquals(64,plan.grid()[0].getCount());assertEquals(64,plan.grid()[3].getCount());assertEquals(72,plan.bag().getLogicalCount(0));assertEquals(200,bag.getLogicalCount(0));
    }
    @Test void reusesExistingGridWithoutNeedingAnEmptyStorageSlot(){
        var bag=new LogicalInventory(false);for(int i=0;i<bag.getSlotCount();i++)bag.insertIntoSlot(i,new ItemStack(Items.STONE,64));
        var player=empty(36);Arrays.setAll(player,i->new ItemStack(Items.STONE,64));var grid=empty(9);grid[0]=new ItemStack(Items.DIAMOND);
        var inputs=ingredients();inputs[0]=Ingredient.of(Items.DIAMOND);
        assertNotNull(CraftingPlan.recipe(bag,player,grid,inputs,false));
    }
    @Test void clearWithNoSpacePreservesGridAndInventory(){
        var bag=new LogicalInventory(false);for(int i=0;i<bag.getSlotCount();i++)bag.insertIntoSlot(i,new ItemStack(Items.STONE,64));
        var player=empty(36);Arrays.setAll(player,i->new ItemStack(Items.STONE,64));var grid=empty(9);grid[4]=new ItemStack(Items.DIAMOND,3);
        assertNull(CraftingPlan.clear(bag,player,grid));assertEquals(3,grid[4].getCount());assertEquals(64,bag.getLogicalCount(0));
    }
    @Test void clearFallsBackToPlayerAndConservesCounts(){
        var bag=new LogicalInventory(false);for(int i=0;i<bag.getSlotCount();i++)bag.insertIntoSlot(i,new ItemStack(Items.STONE,64));
        var grid=empty(9);grid[8]=new ItemStack(Items.DIAMOND,23);var plan=CraftingPlan.clear(bag,empty(36),grid);
        assertNotNull(plan);assertTrue(plan.grid()[8].isEmpty());assertEquals(23,plan.player()[0].getCount());assertEquals(23,grid[8].getCount());
    }
    @Test void restockPreservesExactComponentsAndOnlyUsesChosenVariant(){
        var named=new ItemStack(Items.DIAMOND,5);named.set(DataComponents.CUSTOM_NAME,Component.literal("Chosen"));
        var bag=new LogicalInventory(false);bag.insert(new ItemStack(Items.DIAMOND,50));bag.insert(named);var pattern=empty(9);pattern[0]=named.copyWithCount(1);
        var plan=CraftingPlan.restock(bag,empty(36),empty(9),pattern);
        assertNotNull(plan);assertEquals(named.getComponents(),plan.grid()[0].getComponents());assertEquals(50,plan.bag().getLogicalCount(0));assertEquals(4,plan.bag().getLogicalCount(1));
    }
    @Test void restockKeepsBucketAndDamagedToolRemaindersInsteadOfDestroyingThem(){
        var bag=new LogicalInventory(false);bag.insert(new ItemStack(Items.MILK_BUCKET));var pattern=empty(9);pattern[0]=new ItemStack(Items.MILK_BUCKET);pattern[1]=new ItemStack(Items.DIAMOND_PICKAXE);
        var grid=empty(9);grid[0]=new ItemStack(Items.BUCKET);grid[1]=new ItemStack(Items.DIAMOND_PICKAXE);grid[1].setDamageValue(12);
        var plan=CraftingPlan.restock(bag,empty(36),grid,pattern);
        assertNotNull(plan);assertEquals(Items.BUCKET,plan.grid()[0].getItem());assertEquals(12,plan.grid()[1].getDamageValue());assertEquals(1,plan.bag().getLogicalCount(0));
    }
    @Test void refillSeedsRepeatedRecipeSlotsBeforeToppingUp(){
        var bag=new LogicalInventory(false);bag.insert(new ItemStack(Items.DIAMOND,2));var pattern=empty(9);pattern[0]=new ItemStack(Items.DIAMOND, 2);pattern[1]=new ItemStack(Items.DIAMOND, 2);
        var plan=CraftingPlan.restock(bag,empty(36),empty(9),pattern);
        assertEquals(1,plan.grid()[0].getCount());assertEquals(1,plan.grid()[1].getCount());assertEquals(0,plan.bag().getTotalCount());
    }
    @Test void refillKeepsUnevenQuantitiesAcrossRepeatedCrafts() {
        var bag = new LogicalInventory(false);
        bag.insert(new ItemStack(Items.BIRCH_LOG, 24));
        var pattern = empty(9);
        int[] slots = {0, 1, 3, 4};
        int[] counts = {1, 2, 2, 1};
        for (int i = 0; i < slots.length; i++) pattern[slots[i]] = new ItemStack(Items.BIRCH_LOG, counts[i]);
        var grid = CraftingPlan.copies(pattern);
        for (int craft = 0; craft < 2; craft++) {
            for (int slot : slots) grid[slot].shrink(1);
            var plan = CraftingPlan.restock(bag, empty(36), grid, pattern);
            for (int i = 0; i < slots.length; i++) assertEquals(counts[i], plan.grid()[slots[i]].getCount());
            bag = plan.bag();
            grid = plan.grid();
        }
        assertEquals(16, bag.getTotalCount());
    }
}
