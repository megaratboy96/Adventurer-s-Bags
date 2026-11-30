package com.adventurersbag.data;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class BagExtrasDataTest {
    @BeforeAll static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }
    @Test void favoritesArePerBagBoundedAndKeepTheirOrderAcrossReload(){
        var data=new BagExtrasData();var bag=UUID.randomUUID();var other=UUID.randomUUID();
        for(int i=0;i<6;i++)assertTrue(data.toggleFavorite(bag,i,-2));
        assertFalse(data.toggleFavorite(bag,9,0));assertTrue(data.favorites(other).isEmpty());
        var registries=RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var restored=BagExtrasData.load(data.save(new CompoundTag(),registries),registries);
        assertEquals(data.favorites(bag),restored.favorites(bag));assertEquals(6,restored.favorites(bag).size());
        assertTrue(restored.toggleFavorite(bag,0,-2));assertEquals(5,restored.favorites(bag).size());assertTrue(restored.toggleFavorite(bag,9,0));
        assertEquals(((long)9<<32),restored.favorites(bag).getLast());
    }
    @Test void oldEightFavoriteSavesMigrateToSixWithoutErasingOtherBagData(){
        var data=new BagExtrasData();var bag=UUID.randomUUID();data.setBagName(bag,"Keep this bag");
        var registries=RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);var root=data.save(new CompoundTag(),registries);
        root.getList("Bags",10).getCompound(0).putLongArray("Favorites",new long[]{1,2,3,4,5,6,7,8});
        var loaded=BagExtrasData.load(root,registries);assertEquals(java.util.List.of(1L,2L,3L,4L,5L,6L),loaded.favorites(bag));
        assertEquals("Keep this bag",loaded.bagName(bag));assertTrue(loaded.isDirty());
    }
    @Test void oldExtrasWithoutFavoritesLoadWithNoFavorites(){
        var data=new BagExtrasData();var bag=UUID.randomUUID();data.setBagName(bag,"Old bag");
        var registries=RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);var root=data.save(new CompoundTag(),registries);
        root.getList("Bags",10).getCompound(0).remove("Favorites");
        var restored=BagExtrasData.load(root,registries);assertTrue(restored.favorites(bag).isEmpty());assertEquals("Old bag",restored.bagName(bag));
    }
    @Test void namesBelongToBagIdentity() {
        BagExtrasData data = new BagExtrasData();
        UUID first=UUID.randomUUID(), second=UUID.randomUUID();
        assertTrue(data.setBagName(first,"Mining Bag"));
        assertTrue(data.setBagName(second,"Power Plant"));
        assertTrue(data.setRoomName(first,1,3,"Mekanism Factory"));
        assertEquals("Mining Bag",data.bagName(first));
        assertEquals("Power Plant",data.bagName(second));
        assertEquals("Mekanism Factory",data.roomName(first,1,3));
        assertEquals("",data.roomName(second,1,3));
        assertFalse(data.setBagName(first,"a".repeat(33)));
    }
    @Test void captureAndWithdrawDoNotDuplicateItems() {
        BagExtrasData data = new BagExtrasData();
        UUID bag=UUID.randomUUID();
        assertTrue(data.capture(bag,new ItemStack(Items.COBBLESTONE,32)));
        assertTrue(data.capture(bag,new ItemStack(Items.COBBLESTONE,16)));
        assertEquals(48,data.get(bag,0).getCount());
        ItemStack retrieved=data.get(bag,0);
        retrieved.shrink(20);
        assertTrue(data.set(bag,0,retrieved));
        assertEquals(28,data.get(bag,0).getCount());
    }
    @Test void nbtRoundTripPreservesNamesAndItems() {
        BagExtrasData data = new BagExtrasData();
        UUID bag=UUID.randomUUID();
        assertTrue(data.setBagName(bag,"Workshop Bag"));
        assertTrue(data.setRoomName(bag,2,-1,"Cold Machine Room"));
        assertTrue(data.capture(bag,new ItemStack(Items.DIAMOND_SWORD)));
        HolderLookup.Provider registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        BagExtrasData restored=BagExtrasData.load(data.save(new CompoundTag(),registries),registries);
        assertEquals("Workshop Bag",restored.bagName(bag));
        assertEquals("Cold Machine Room",restored.roomName(bag,2,-1));
        assertTrue(restored.get(bag,0).is(Items.DIAMOND_SWORD));
        assertFalse(restored.isDirty());
    }
    @Test void manyStacksRemainInSeparateSlots() {
        BagExtrasData data = new BagExtrasData();
        UUID bag=UUID.randomUUID();
        for(int i=0;i<60;i++) assertTrue(data.capture(bag,new ItemStack(Items.COBBLESTONE,64)));
        assertEquals(60,data.usedSlots(bag));
        assertEquals(64,data.get(bag,59).getCount());
        assertEquals(0,data.queued(bag));
    }
}
