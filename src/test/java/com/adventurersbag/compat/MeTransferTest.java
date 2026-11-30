package com.adventurersbag.compat;

import com.adventurersbag.treasure.TreasureTransfer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class MeTransferTest {
    static class Network implements MeNetwork {
        final Object identity;int accepted;int simulations;int calls;int limit;ItemStack stored=ItemStack.EMPTY;
        Network(int limit){this(limit,new Object());}Network(int limit,Object identity){this.limit=limit;this.identity=identity;}
        public Object identity(){return identity;}
        public List<Entry> contents(){return stored.isEmpty()?List.of():List.of(new Entry(stored.copy(),accepted));}
        public int insert(ItemStack stack,boolean simulate){
            if(simulate){simulations++;return Math.min(limit,Math.min(64,stack.getCount()));}
            calls++;int count=Math.min(limit,stack.getCount());accepted+=count;limit-=count;stored=stack.copyWithCount(count);return count;
        }
        public ItemStack extract(ItemStack template,int amount){return ItemStack.EMPTY;}
    }
    @Test void networkHasPriorityAndOnlyRemainderReachesChest(){
        var source=new SimpleContainer(new ItemStack(Items.DIAMOND,40));var network=new Network(23);var chest=new SimpleContainer(1);
        assertEquals(23,MeTransfer.move(source,0,List.of(network)));
        assertEquals(17,source.getItem(0).getCount());assertEquals(17,TreasureTransfer.move(source,0,List.of(chest)));
        assertEquals(40,network.accepted+chest.getItem(0).getCount());assertTrue(source.getItem(0).isEmpty());
    }
    @Test void usesActualCountWhenSimulationOverestimates(){
        var network=new Network(3){@Override public int insert(ItemStack stack,boolean simulate){return simulate?stack.getCount():super.insert(stack,false);}};
        var source=new SimpleContainer(new ItemStack(Items.DIAMOND,20));assertEquals(3,MeTransfer.move(source,0,List.of(network)));
        assertEquals(17,source.getItem(0).getCount());
    }
    @Test void retriesAndDuplicateEndpointsDoNotDuplicateItems(){
        var network=new Network(5);var source=new SimpleContainer(new ItemStack(Items.DIAMOND,20));
        assertEquals(5,MeTransfer.move(source,0,List.of(network,network)));
        assertEquals(0,MeTransfer.move(source,0,List.of(network)));assertEquals(15,source.getItem(0).getCount());assertEquals(5,network.accepted);
    }
    @Test void emptyFullOrOfflineNetworksLeaveSourceUntouched(){
        var source=new SimpleContainer(new ItemStack(Items.DIAMOND,20));
        assertEquals(0,MeTransfer.move(source,0,List.of()));assertEquals(0,MeTransfer.move(source,0,List.of(new Network(0))));
        assertEquals(20,source.getItem(0).getCount());
    }
    @Test void keepsNamedEquipmentComponents(){
        var item=new ItemStack(Items.DIAMOND_SWORD);item.setDamageValue(113);item.set(DataComponents.CUSTOM_NAME,Component.literal("Named"));
        var network=new Network(5);var source=new SimpleContainer(item.copy());
        assertEquals(1,MeTransfer.move(source,0,List.of(network)));assertTrue(ItemStack.matches(item,network.stored));
    }
    @Test void sourceChestExposedByStorageBusDoesNotLoseItems(){
        var source=new SimpleContainer(new ItemStack(Items.DIAMOND,40));
        var network=new Network(24){@Override public int insert(ItemStack offered,boolean simulate){
            if(simulate)return 24;
            var live=source.getItem(0).copy();live.grow(24);source.setItem(0,live);return 24;
        }};
        assertEquals(24,MeTransfer.move(source,0,List.of(network)));assertEquals(40,source.getItem(0).getCount());
    }
    @Test void refusesSourceChangedDuringSimulation(){
        var source=new SimpleContainer(new ItemStack(Items.DIAMOND,40));
        var network=new Network(24){@Override public int insert(ItemStack offered,boolean simulate){
            if(simulate){source.setItem(0,new ItemStack(Items.EMERALD,2));return 24;}fail("Must not execute after source changed");return 0;
        }};
        assertEquals(0,MeTransfer.move(source,0,List.of(network)));assertEquals(Items.EMERALD,source.getItem(0).getItem());
    }
    @Test void drainsOversizedLegalSourceInBoundedBatchesBeforeChestFallback(){
        var source=new SimpleContainer(1){@Override public int getMaxStackSize(){return 128;}};var stack=new ItemStack(Items.DIAMOND,128);
        stack.set(DataComponents.MAX_STACK_SIZE,128);source.setItem(0,stack);
        var network=new Network(128);
        assertEquals(128,MeTransfer.move(source,0,List.of(network)));assertTrue(source.getItem(0).isEmpty());assertEquals(2,network.calls);
    }
    @Test void keepsNbtHeavyNestedContainerDataForTapeStorage(){
        var tag=new net.minecraft.nbt.CompoundTag();tag.putString("payload","custom-item-data-".repeat(1024));
        var nested=new net.minecraft.nbt.CompoundTag();nested.putInt("unique",987654321);tag.put("nested",nested);
        var stack=new ItemStack(Items.SHULKER_BOX);
        stack.set(DataComponents.CUSTOM_DATA,net.minecraft.world.item.component.CustomData.of(tag));
        stack.set(DataComponents.CONTAINER,net.minecraft.world.item.component.ItemContainerContents.fromItems(List.of(new ItemStack(Items.DIAMOND,23))));
        var source=new SimpleContainer(stack.copy());var network=new Network(1);
        assertEquals(1,MeTransfer.move(source,0,List.of(network)));assertTrue(ItemStack.matches(stack,network.stored));
        assertEquals(tag,network.stored.get(DataComponents.CUSTOM_DATA).copyTag());
    }
    @Test void rejectsInvalidAdapterCounts(){assertThrows(IllegalStateException.class,()->MeTransfer.accepted(8,9));assertThrows(IllegalStateException.class,()->MeTransfer.accepted(8,-1));}
    @Test void deduplicatesDifferentEndpointsOnSameGrid(){
        Object grid=new Object();var first=new Network(3,grid);var second=new Network(50,grid);var source=new SimpleContainer(new ItemStack(Items.DIAMOND,20));
        assertEquals(3,MeTransfer.move(source,0,List.of(first,second)));assertEquals(0,second.calls);
    }
}
