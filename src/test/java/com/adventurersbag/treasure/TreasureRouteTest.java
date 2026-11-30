package com.adventurersbag.treasure;

import com.adventurersbag.compat.MeNetwork;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class TreasureRouteTest {
    static class Network implements MeNetwork {
        int stored,capacity;
        Network(int capacity){this.capacity=capacity;}
        public Object identity(){return this;}
        public List<Entry> contents(){return List.of();}
        public int insert(ItemStack input,boolean simulate){int accepted=Math.min(input.getCount(),capacity-stored);if(!simulate)stored+=accepted;return accepted;}
        public ItemStack extract(ItemStack input,int count){return ItemStack.EMPTY;}
    }
    @Test void earlierRoomEmptySlotsTakePriorityOverLaterRoomMatchingStacks(){
        var source=new SimpleContainer(new ItemStack(Items.DIAMOND,10));var first=new SimpleContainer(1);var second=new SimpleContainer(new ItemStack(Items.DIAMOND,60));
        assertEquals(10,TreasureTransfer.moveInRoomOrder(source,0,List.of(new TreasureTransfer.RoomTargets(List.of(),List.of(first)),new TreasureTransfer.RoomTargets(List.of(),List.of(second)))));
        assertEquals(10,first.getItem(0).getCount());assertEquals(60,second.getItem(0).getCount());assertTrue(source.getItem(0).isEmpty());
    }
    @Test void networkThenChestsThenNextRoomAndRemainderNeverDisappears(){
        var source=new SimpleContainer(new ItemStack(Items.DIAMOND,20));var network=new Network(5);var first=new SimpleContainer(new ItemStack(Items.DIAMOND,60));var second=new SimpleContainer(new ItemStack(Items.DIAMOND,60));
        var rooms=List.of(new TreasureTransfer.RoomTargets(List.of(network),List.of(first)),new TreasureTransfer.RoomTargets(List.of(),List.of(second)));
        assertEquals(13,TreasureTransfer.moveInRoomOrder(source,0,rooms));assertEquals(5,network.stored);assertEquals(64,first.getItem(0).getCount());assertEquals(64,second.getItem(0).getCount());assertEquals(7,source.getItem(0).getCount());
        assertEquals(0,TreasureTransfer.moveInRoomOrder(source,0,rooms));assertEquals(7,source.getItem(0).getCount());
    }
    @Test void moddedStorageAcceptsRemainderAfterAe2() {
        var source = new SimpleContainer(new ItemStack(Items.DIAMOND, 20));
        var network = new Network(5);
        var storage = new net.neoforged.neoforge.items.ItemStackHandler(1) {
            @Override public int getSlotLimit(int slot) { return 8; }
        };
        var room = new TreasureTransfer.RoomTargets(List.of(network), List.of(), List.of(storage));

        assertEquals(13, TreasureTransfer.moveLazyInRoomOrder(source, 0, List.of(() -> room)));
        assertEquals(5, network.stored);
        assertEquals(8, storage.getStackInSlot(0).getCount());
        assertEquals(7, source.getItem(0).getCount());
    }
    @Test void laterRoomNetworkCannotJumpAheadOfEarlierRoomChest(){
        var source=new SimpleContainer(new ItemStack(Items.DIAMOND,20));var first=new SimpleContainer(1);var laterNetwork=new Network(64);
        assertEquals(20,TreasureTransfer.moveInRoomOrder(source,0,List.of(new TreasureTransfer.RoomTargets(List.of(),List.of(first)),new TreasureTransfer.RoomTargets(List.of(laterNetwork),List.of()))));
        assertEquals(20,first.getItem(0).getCount());assertEquals(0,laterNetwork.stored);
    }
    @Test void unusedRoomsAreNeverLoadedAfterFirstRoomAcceptsEverything(){
        var source=new SimpleContainer(new ItemStack(Items.DIAMOND,20));var first=new SimpleContainer(1);var visits=new AtomicInteger();
        List<java.util.function.Supplier<TreasureTransfer.RoomTargets>> rooms=List.of(()->{visits.incrementAndGet();return new TreasureTransfer.RoomTargets(List.of(),List.of(first));},()->{throw new AssertionError("Unused room was loaded");});
        assertEquals(20,TreasureTransfer.moveLazyInRoomOrder(source,0,rooms));assertEquals(1,visits.get());
        assertEquals(0,TreasureTransfer.moveLazyInRoomOrder(source,0,rooms));assertEquals(1,visits.get());
    }
}
