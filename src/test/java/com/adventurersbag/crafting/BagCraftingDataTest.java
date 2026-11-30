package com.adventurersbag.crafting;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.*;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class BagCraftingDataTest {
    @Test void olderBagsDefaultToMeOutputWithoutChangingBagPreference() {
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var id = UUID.randomUUID();
        var data = new BagCraftingData();
        data.state(id).outputToBag = true;
        var saved = data.save(new CompoundTag(), registries);
        saved.getList("Bags", 10).getCompound(0).remove("OutputToMe");
        var restored = BagCraftingData.load(saved, registries);
        assertTrue(restored.state(id).outputToBag);
        assertTrue(restored.state(id).outputToMe);
        restored.state(id).outputToMe = false;
        var roundTrip = BagCraftingData.load(restored.save(new CompoundTag(), registries), registries);
        assertFalse(roundTrip.state(id).outputToMe);
        assertTrue(roundTrip.state(id).outputToBag);
    }
    @BeforeAll static void init(){SharedConstants.tryDetectVersion();Bootstrap.bootStrap();}
    @Test void gridSettingsAndComponentRichPatternsSurviveReload(){
        var registries=RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);var id=UUID.randomUUID();var data=new BagCraftingData();var state=data.state(id);
        state.grid[8]=new ItemStack(Items.DIAMOND,7);state.grid[8].set(DataComponents.CUSTOM_NAME,Component.literal("Saved"));state.pattern[8]=state.grid[8].copyWithCount(1);
        state.refill=true;state.outputToBag=true;
        var restored=BagCraftingData.load(data.save(new CompoundTag(),registries),registries).state(id);
        assertTrue(ItemStack.matches(state.grid[8],restored.grid[8]));assertTrue(ItemStack.matches(state.pattern[8],restored.pattern[8]));
        assertTrue(restored.refill&&restored.outputToBag);
    }
    @Test void workbenchInputAndRealOutputsSurviveReloadAndOldSavesRemainReadable(){
        var registries=RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);var id=UUID.randomUUID();var data=new BagCraftingData();
        data.state(id).work[0]=new ItemStack(Items.DIAMOND_SWORD);data.state(id).work[1]=new ItemStack(Items.DIAMOND,2);data.state(id).work[10]=new ItemStack(Items.ENCHANTED_BOOK);
        var root=data.save(new CompoundTag(),registries);var restored=BagCraftingData.load(root,registries).state(id);
        for(int i=0;i<11;i++)assertTrue(ItemStack.matches(data.state(id).work[i],restored.work[i]));
        root.getList("Bags",10).getCompound(0).remove("Work");restored=BagCraftingData.load(root,registries).state(id);
        for(var stack:restored.work)assertTrue(stack.isEmpty());
    }
    @Test void malformedWorkbenchCannotSilentlyEraseItems(){
        var registries=RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);var data=new BagCraftingData();data.state(UUID.randomUUID());
        var root=data.save(new CompoundTag(),registries);root.getList("Bags",10).getCompound(0).put("Work",new net.minecraft.nbt.ListTag());
        assertThrows(IllegalStateException.class,()->BagCraftingData.load(root,registries));
    }
    @Test void disenchanterBooksAndOutputsSurviveReloadAndOldItemsStayInDeconstruction(){
        var registries=RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);var id=UUID.randomUUID();var data=new BagCraftingData();var state=data.state(id);
        state.work[10]=new ItemStack(Items.DIAMOND,2);
        state.disenchant[0]=new ItemStack(Items.DIAMOND_SWORD);state.disenchant[1]=new ItemStack(Items.IRON_SWORD);state.disenchant[2]=new ItemStack(Items.ENCHANTED_BOOK);state.disenchant[3]=new ItemStack(Items.BOOK,12);
        var root=data.save(new CompoundTag(),registries);var restored=BagCraftingData.load(root,registries).state(id);
        assertEquals(4,restored.disenchant.length);for(int i=0;i<4;i++)assertTrue(ItemStack.matches(state.disenchant[i],restored.disenchant[i]));
        assertTrue(ItemStack.matches(state.work[10],restored.work[10]));
        root.getList("Bags",10).getCompound(0).remove("Disenchant");restored=BagCraftingData.load(root,registries).state(id);
        for(var stack:restored.disenchant)assertTrue(stack.isEmpty());assertTrue(ItemStack.matches(state.work[10],restored.work[10]));
    }
    @Test void legacyThreeSlotDisenchanterKeepsItemsAndStartsWithEmptyBookInput(){
        var registries=RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);var id=UUID.randomUUID();var data=new BagCraftingData();
        var state=data.state(id);state.disenchant[0]=new ItemStack(Items.DIAMOND_SWORD);
        state.disenchant[1]=new ItemStack(Items.IRON_SWORD);state.disenchant[2]=new ItemStack(Items.ENCHANTED_BOOK);
        var root=data.save(new CompoundTag(),registries);root.getList("Bags",10).getCompound(0).getList("Disenchant",10).remove(3);
        var restored=BagCraftingData.load(root,registries).state(id);
        for(int i=0;i<3;i++)assertTrue(ItemStack.matches(state.disenchant[i],restored.disenchant[i]));
        assertTrue(restored.disenchant[3].isEmpty());
    }
    @Test void malformedDisenchanterDataIsRejected(){
        var registries=RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);var data=new BagCraftingData();data.state(UUID.randomUUID());var root=data.save(new CompoundTag(),registries);
        root.getList("Bags",10).getCompound(0).put("Disenchant",new net.minecraft.nbt.ListTag());
        assertThrows(IllegalStateException.class,()->BagCraftingData.load(root,registries));
    }
    @Test void corruptedDataCannotSilentlyEraseRealIngredients(){assertThrows(IllegalStateException.class,()->BagCraftingData.load(new CompoundTag(),null));}
    @Test void differentBagsHaveIndependentGrids(){var data=new BagCraftingData();var first=UUID.randomUUID();var second=UUID.randomUUID();data.state(first).grid[0]=new ItemStack(Items.DIAMOND);assertTrue(data.state(second).grid[0].isEmpty());}
}
