package com.adventurersbag.compat;

import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import java.util.List;

/** Bounded network insertion before chest fallback. Source decreases by actual accepted quantity only. */
public final class MeTransfer {
    private MeTransfer(){}
    public static int accepted(int requested,long actual){
        if(actual<0||actual>requested)throw new IllegalStateException("Invalid ME transfer result");return (int)actual;
    }
    public static int move(Container source,int slot,List<MeNetwork> networks){
        ItemStack original=source.getItem(slot).copy();if(original.isEmpty())return 0;
        int moved=0;
        var seen=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Object,Boolean>());
        for(var network:networks){
            if(!seen.add(network.identity()))continue;
            for(int batch=0;batch<8;batch++){
            ItemStack current=source.getItem(slot).copy();
            if(current.isEmpty()||!ItemStack.isSameItemSameComponents(original,current))break;
            int capacity=network.insert(current,true);
            if(capacity<=0||!ItemStack.matches(current,source.getItem(slot)))break;
            ItemStack offered=current.copyWithCount(Math.min(capacity,current.getCount()));
            int count=network.insert(offered,false);
            if(count>0){
                // A storage bus may expose the source chest itself. Read the live slot after
                // insertion: subtracting from the old snapshot would erase reinserted items.
                ItemStack live=source.getItem(slot).copy();
                if(!ItemStack.isSameItemSameComponents(live,current)||live.getCount()<count)
                    throw new IllegalStateException("ME provider changed source identity during insertion");
                live.shrink(count);source.setItem(slot,live);source.setChanged();moved+=count;
                if(live.getCount()>=current.getCount())break; // No-progress storage-bus cycle.
            }else break;
            }
        }
        return moved;
    }
}
