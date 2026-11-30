package com.adventurersbag.crafting;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.core.*;
import net.minecraft.core.component.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BagRecyclingPlanTest {
    @Test void repeatedBatchesKeepMaterialPositionsAndDoNotMutateExistingOutputs() {
        var current=empty(10);current[1]=new ItemStack(Items.DIAMOND,2);
        var plan=new BagRecyclingPlan.Plan(1,List.of(new ItemStack(Items.STICK),new ItemStack(Items.DIAMOND,2)));
        var after=BagRecyclingPlan.accumulateOutputs(current,plan);
        assertNotNull(after);assertEquals(1,after[0].getCount());assertEquals(4,after[1].getCount());
        assertEquals(2,current[1].getCount());assertTrue(current[0].isEmpty());
    }
    @Test void accumulatingOutputsStopsBeforeOverflowOrMixingRecipeMaterials() {
        var current=empty(10);current[0]=new ItemStack(Items.STICK,64);
        var plan=new BagRecyclingPlan.Plan(4,List.of(new ItemStack(Items.STICK)));
        assertNull(BagRecyclingPlan.accumulateOutputs(current,plan));
        current[0]=new ItemStack(Items.DIAMOND);
        assertNull(BagRecyclingPlan.accumulateOutputs(current,plan));
        assertEquals(1,current[0].getCount());assertTrue(current[0].is(Items.DIAMOND));
    }
    @BeforeAll static void init(){SharedConstants.tryDetectVersion();Bootstrap.bootStrap();}
    private static HolderLookup.Provider registries(){return RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);}
    private static ItemStack[] empty(int count){var items=new ItemStack[count];Arrays.fill(items,ItemStack.EMPTY);return items;}
    private static ShapedRecipe sword(){return new ShapedRecipe("",CraftingBookCategory.EQUIPMENT,
            ShapedRecipePattern.of(Map.of('D',Ingredient.of(Items.DIAMOND),'S',Ingredient.of(Items.STICK)),"D","D","S"),new ItemStack(Items.DIAMOND_SWORD));}
    private static ShapelessRecipe shapeless(ItemStack result,Ingredient... ingredients){return new ShapelessRecipe("",CraftingBookCategory.MISC,result,NonNullList.of(Ingredient.EMPTY,ingredients));}
    private static BagRecyclingPlan.Plan reverse(ItemStack input,CraftingRecipe recipe){return BagRecyclingPlan.deconstruct(input,recipe,registries(),null);}
    private static Holder<Enchantment> enchantment(String name){return Holder.direct(new Enchantment(Component.literal(name),
            Enchantment.definition(HolderSet.direct(Items.DIAMOND_SWORD.builtInRegistryHolder()),1,10,Enchantment.constantCost(1),Enchantment.constantCost(20),1,EquipmentSlotGroup.MAINHAND),
            HolderSet.direct(),DataComponentMap.EMPTY));}
    private static ItemStack enchantedSword(){
        var input=new ItemStack(Items.DIAMOND_SWORD);var enchants=new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        enchants.set(enchantment("Modded enchantment"),7);enchants.set(enchantment("Curse"),1);
        input.set(DataComponents.ENCHANTMENTS,enchants.toImmutable());return input;
    }
    @Test void enchantedBooksSplitOneEnchantmentWithoutChangingTheOtherFour(){
        var original=new ItemStack(Items.ENCHANTED_BOOK);
        var enchantments=new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        for(int i=0;i<5;i++)enchantments.set(enchantment("Enchantment "+i),i+1);
        original.set(DataComponents.STORED_ENCHANTMENTS,enchantments.toImmutable());
        var before=original.copy();var plan=BagRecyclingPlan.disenchant(original);
        assertNotNull(plan);assertEquals(1,plan.consumed());
        var remaining=plan.outputs().get(0).get(DataComponents.STORED_ENCHANTMENTS);
        var extracted=plan.outputs().get(1).get(DataComponents.STORED_ENCHANTMENTS);
        assertEquals(4,remaining.size());assertEquals(1,extracted.size());
        for(var entry:enchantments.toImmutable().entrySet())
            assertEquals(entry.getIntValue(),remaining.getLevel(entry.getKey())+extracted.getLevel(entry.getKey()));
        assertTrue(ItemStack.matches(before,original));
        var single=plan.outputs().get(1);var last=BagRecyclingPlan.disenchant(single);
        assertTrue(last.outputs().get(0).is(Items.BOOK));
        assertEquals(extracted,last.outputs().get(1).get(DataComponents.STORED_ENCHANTMENTS));
    }
    @Test void diamondSwordGroupsTwoDiamondsAndOneStick(){
        var input=new ItemStack(Items.DIAMOND_SWORD);var plan=reverse(input,sword());
        assertNotNull(plan);assertEquals(1,plan.consumed());assertEquals(2,plan.outputs().size());
        assertTrue(plan.outputs().get(0).is(Items.DIAMOND));assertEquals(2,plan.outputs().get(0).getCount());
        assertTrue(plan.outputs().get(1).is(Items.STICK));assertEquals(1,plan.outputs().get(1).getCount());assertEquals(1,input.getCount());
    }
    @Test void fullRecipeBatchIsRequiredAndConsumed(){
        var recipe=shapeless(new ItemStack(Items.OAK_PLANKS,4),Ingredient.of(Items.OAK_LOG));
        assertNull(reverse(new ItemStack(Items.OAK_PLANKS,3),recipe));
        var plan=reverse(new ItemStack(Items.OAK_PLANKS,12),recipe);
        assertNotNull(plan);assertEquals(4,plan.consumed());assertEquals(1,plan.outputs().getFirst().getCount());assertTrue(plan.outputs().getFirst().is(Items.OAK_LOG));
    }
    @Test void deconstructionPreservesAllEnchantmentLevelsOnOneBook(){
        var input=enchantedSword();var original=input.copy();var plan=reverse(input,sword());
        assertNotNull(plan);assertEquals(3,plan.outputs().size());var book=plan.outputs().getLast();
        assertTrue(book.is(Items.ENCHANTED_BOOK));assertEquals(input.get(DataComponents.ENCHANTMENTS),book.get(DataComponents.STORED_ENCHANTMENTS));
        assertEquals(2,book.get(DataComponents.STORED_ENCHANTMENTS).size());assertTrue(ItemStack.matches(original,input));
    }
    @Test void disenchantmentPreservesItemDamageNameAndCustomData(){
        var input=enchantedSword();input.setDamageValue(100);input.set(DataComponents.CUSTOM_NAME,Component.literal("My sword"));
        input.set(DataComponents.REPAIR_COST,12);var data=new CompoundTag();data.putString("Payload","Keep me");input.set(DataComponents.CUSTOM_DATA,CustomData.of(data));
        var expected=input.copy();expected.set(DataComponents.ENCHANTMENTS,ItemEnchantments.EMPTY);
        var plan=BagRecyclingPlan.disenchant(input);
        assertNotNull(plan);assertEquals(1,plan.consumed());assertEquals(2,plan.outputs().size());assertTrue(ItemStack.matches(expected,plan.outputs().getFirst()));
        assertEquals(input.get(DataComponents.ENCHANTMENTS),plan.outputs().getLast().get(DataComponents.STORED_ENCHANTMENTS));assertFalse(input.get(DataComponents.ENCHANTMENTS).isEmpty());
    }
    @Test void disenchanterNeedsExactlyTwoOutputSlotsAndRejectsPartialCapacity(){
        var input=enchantedSword();var plan=BagRecyclingPlan.disenchant(input);
        var after=BagRecyclingPlan.insertOutputs(empty(2),plan.outputs());assertNotNull(after);
        assertTrue(after[0].is(Items.DIAMOND_SWORD));assertTrue(after[1].is(Items.ENCHANTED_BOOK));
        assertNull(BagRecyclingPlan.insertOutputs(empty(1),plan.outputs()));assertFalse(input.get(DataComponents.ENCHANTMENTS).isEmpty());
    }
    @Test void unenchantedItemsAndEnchantedBooksCannotGenerateFreeBooks(){
        assertNull(BagRecyclingPlan.disenchant(new ItemStack(Items.DIAMOND_SWORD)));
        var book=new ItemStack(Items.ENCHANTED_BOOK);book.set(DataComponents.ENCHANTMENTS,enchantedSword().get(DataComponents.ENCHANTMENTS));
        assertNull(BagRecyclingPlan.disenchant(book));assertNull(BagRecyclingPlan.disenchant(ItemStack.EMPTY));
    }
    @Test void damagedOrDataBearingItemsCannotBeSalvagedAsFreshMaterials(){
        var damaged=new ItemStack(Items.DIAMOND_SWORD);damaged.setDamageValue(1);assertNull(reverse(damaged,sword()));
        var data=new CompoundTag();data.putString("Inventory","Not disposable");var custom=new ItemStack(Items.DIAMOND_SWORD);custom.set(DataComponents.CUSTOM_DATA,CustomData.of(data));
        assertNull(reverse(custom,sword()));
    }
    @Test void ordinaryCustomNamesAreAllowedButNamedRecipeOutputsMustMatch(){
        var named=new ItemStack(Items.DIAMOND_SWORD);named.set(DataComponents.CUSTOM_NAME,Component.literal("Favorite"));assertNotNull(reverse(named,sword()));
        var special=sword();special.getResultItem(registries()).set(DataComponents.CUSTOM_NAME,Component.literal("Special recipe"));
        assertNull(reverse(new ItemStack(Items.DIAMOND_SWORD),special));assertNull(reverse(named,special));
        assertNotNull(reverse(special.getResultItem(registries()).copy(),special));
    }
    @Test void ingredientAlternativesAreSelectableButRetainedContainersRemainRejected(){
        var variants=BagRecyclingPlan.deconstructions(new ItemStack(Items.STICK,4),shapeless(new ItemStack(Items.STICK,4),Ingredient.of(Items.OAK_PLANKS,Items.BIRCH_PLANKS)),registries(),null);
        assertEquals(2,variants.size());
        assertNull(reverse(new ItemStack(Items.CAKE),shapeless(new ItemStack(Items.CAKE),Ingredient.of(Items.MILK_BUCKET))));
        assertNull(reverse(new ItemStack(Items.DIAMOND_SWORD),new RepairItemRecipe(CraftingBookCategory.EQUIPMENT)));
    }
    @Test void fourSprucePlanksOfferEverySpruceLogVariantAndConsumeFour(){
        // Vanilla spruce_planks uses minecraft:spruce_logs, which resolves to these four alternatives.
        var recipe=shapeless(new ItemStack(Items.SPRUCE_PLANKS,4),Ingredient.of(Items.SPRUCE_LOG,Items.SPRUCE_WOOD,Items.STRIPPED_SPRUCE_LOG,Items.STRIPPED_SPRUCE_WOOD));
        var input=new ItemStack(Items.SPRUCE_PLANKS,4);
        var variants=BagRecyclingPlan.deconstructions(input,recipe,registries(),null);
        assertEquals(4,variants.size());var recovered=new HashSet<Item>();
        for(var plan:variants){assertEquals(4,plan.consumed());assertEquals(1,plan.outputs().size());assertEquals(1,plan.outputs().getFirst().getCount());recovered.add(plan.outputs().getFirst().getItem());}
        assertEquals(Set.of(Items.SPRUCE_LOG,Items.SPRUCE_WOOD,Items.STRIPPED_SPRUCE_LOG,Items.STRIPPED_SPRUCE_WOOD),recovered);
        assertEquals(4,input.getCount());assertTrue(variants.getFirst().outputs().getFirst().is(Items.SPRUCE_LOG));
        assertTrue(BagRecyclingPlan.deconstructions(input.copyWithCount(3),recipe,registries(),null).isEmpty());
    }
    @Test void repeatedAlternativeIngredientsChooseOneMaterialAndGroupCounts(){
        var ingredient=Ingredient.of(Items.OAK_PLANKS,Items.BIRCH_PLANKS);
        var recipe=shapeless(new ItemStack(Items.STICK,4),ingredient,ingredient);
        var variants=BagRecyclingPlan.deconstructions(new ItemStack(Items.STICK,4),recipe,registries(),null);
        assertEquals(2,variants.size());for(var plan:variants){assertEquals(1,plan.outputs().size());assertEquals(2,plan.outputs().getFirst().getCount());}
    }
    @Test void previewIsDetachedFromBothInputAndRealResults(){
        var input=enchantedSword();var plan=reverse(input,sword());var display=BagRecyclingPlan.preview(plan);
        assertEquals(10,display.length);assertEquals(2,display[0].getCount());assertTrue(display[2].is(Items.ENCHANTED_BOOK));
        display[0].shrink(1);display[2].remove(DataComponents.STORED_ENCHANTMENTS);
        assertEquals(2,plan.outputs().getFirst().getCount());assertEquals(input.get(DataComponents.ENCHANTMENTS),plan.outputs().get(2).get(DataComponents.STORED_ENCHANTMENTS));
        for(var stack:BagRecyclingPlan.preview(null))assertTrue(stack.isEmpty());
    }
    @Test void changingSelectionChangesPreviewAndNeverProcessesInput(){
        var input=new ItemStack(Items.SPRUCE_PLANKS,4);var recipe=shapeless(input.copy(),Ingredient.of(Items.SPRUCE_LOG,Items.SPRUCE_WOOD));
        var variants=BagRecyclingPlan.deconstructions(input,recipe,registries(),null);
        assertFalse(BagRecyclingPlan.samePlan(variants.get(0),variants.get(1)));
        assertTrue(BagRecyclingPlan.samePlan(variants.get(0),variants.get(0)));
        assertFalse(BagRecyclingPlan.samePlan(null,variants.get(0)));
        assertFalse(ItemStack.matches(BagRecyclingPlan.preview(variants.get(0))[0],BagRecyclingPlan.preview(variants.get(1))[0]));
        assertEquals(4,input.getCount());
    }
    @Test void recipesThatCreateEnchantmentsCannotBeReversedForFreeBooks(){
        var input=enchantedSword();assertNull(reverse(input,shapeless(input.copy(),Ingredient.of(Items.STICK))));
    }
    @Test void enchantedBatchCannotCollapseSeveralItemsEnchantments(){
        var input=enchantedSword().copyWithCount(2);assertNull(BagRecyclingPlan.ingredients(input,new ItemStack(Items.DIAMOND_SWORD,2),List.of(new ItemStack(Items.DIAMOND))));
    }
    @Test void uncraftCommitsOneBatchAndRequiresAllExistingResultsToBeCollected(){
        var sword=enchantedSword();var plan=reverse(sword,sword());
        var outputs=empty(10);
        var committed=BagRecyclingPlan.uncraftOutputs(outputs,plan);assertNotNull(committed);
        assertEquals(2,committed[0].getCount());assertTrue(committed[2].is(Items.ENCHANTED_BOOK));
        assertTrue(outputs[0].isEmpty());assertEquals(1,sword.getCount());
        committed[0]=ItemStack.EMPTY;committed[1]=ItemStack.EMPTY;
        assertNull(BagRecyclingPlan.uncraftOutputs(committed,plan));assertTrue(committed[2].is(Items.ENCHANTED_BOOK));
        committed[2]=ItemStack.EMPTY;
        assertNotNull(BagRecyclingPlan.uncraftOutputs(committed,plan));
    }
    @Test void fullOutputsRejectWholeTransactionWithoutMutatingAnyStack(){
        var outputs=empty(2);outputs[0]=new ItemStack(Items.DIAMOND,63);outputs[1]=new ItemStack(Items.STICK,64);
        assertNull(BagRecyclingPlan.insertOutputs(outputs,List.of(new ItemStack(Items.DIAMOND,2),new ItemStack(Items.ENCHANTED_BOOK))));
        assertEquals(63,outputs[0].getCount());assertEquals(64,outputs[1].getCount());
    }
    @Test void largeModStackLimitsStillRespectPhysicalOutputSlotCapacity(){
        var stack=new ItemStack(Items.DIAMOND,64);stack.set(DataComponents.MAX_STACK_SIZE,99);
        var before=empty(2);before[0]=stack;var output=stack.copyWithCount(2);
        var after=BagRecyclingPlan.insertOutputs(before,List.of(output));
        assertNotNull(after);assertEquals(64,after[0].getCount());assertEquals(2,after[1].getCount());
        assertNull(BagRecyclingPlan.insertOutputs(new ItemStack[]{stack},List.of(output)));
    }
    @Test void outputInsertionMergesSplitsAndPreservesComponents(){
        var before=empty(4);before[0]=new ItemStack(Items.DIAMOND,63);var named=new ItemStack(Items.DIAMOND,2);named.set(DataComponents.CUSTOM_NAME,Component.literal("Other"));
        var after=BagRecyclingPlan.insertOutputs(before,List.of(new ItemStack(Items.DIAMOND,3),named));
        assertNotNull(after);assertEquals(64,after[0].getCount());assertEquals(2,after[1].getCount());assertTrue(ItemStack.matches(named,after[2]));assertEquals(63,before[0].getCount());assertTrue(before[1].isEmpty());
    }
}
