package com.adventurersbag.crafting;

import com.adventurersbag.inventory.LogicalInventory;
import com.adventurersbag.compat.MeItemKey;
import com.adventurersbag.compat.MeNetwork;
import com.adventurersbag.item.BagItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import java.util.*;

/** Pure, all-or-nothing ingredient planning. No world or player data is changed here. */
public final class CraftingPlan {
    public record Plan(LogicalInventory bag, ItemStack[] player, ItemStack[] grid, List<ItemStack> networkItems) {
        Plan(LogicalInventory bag, ItemStack[] player, ItemStack[] grid) {
            this(bag, player, grid, List.of());
        }
    }
    private CraftingPlan(){}
    public static ItemStack[] copies(ItemStack[] input){return Arrays.stream(input).map(ItemStack::copy).toArray(ItemStack[]::new);}
    public static ItemStack insertPlayer(ItemStack[] player,ItemStack input){
        var left=input.copy();
        for(boolean empty:new boolean[]{false,true})for(int i=0;i<player.length&&!left.isEmpty();i++){
            var existing=player[i];if(existing.isEmpty()!=empty||(!empty&&!ItemStack.isSameItemSameComponents(existing,left)))continue;
            int moved=Math.min(left.getCount(),Math.max(0,Math.min(64,left.getMaxStackSize())-existing.getCount()));
            if(moved>0){player[i]=left.copyWithCount(existing.getCount()+moved);left.shrink(moved);}
        }
        return left;
    }
    public static Plan clear(LogicalInventory bag,ItemStack[] player,ItemStack[] grid){
        var candidate=bag.copy();var inventory=copies(player);
        for(var item:grid){var left=insertPlayer(inventory,candidate.insert(item));if(!left.isEmpty())return null;}
        var empty=new ItemStack[9];Arrays.fill(empty,ItemStack.EMPTY);return new Plan(candidate,inventory,empty);
    }
    private static final class Supply {
        final LogicalInventory bag;final ItemStack[] player,old;
        final boolean networkOnly;
        final Map<MeItemKey,Long> network = new LinkedHashMap<>();
        final List<ItemStack> extracted = new ArrayList<>();

        Supply(LogicalInventory bag, ItemStack[] player, ItemStack[] old, List<MeNetwork.Entry> entries, boolean networkOnly) {
            this.networkOnly = networkOnly;
            this.bag = bag.copy();
            this.player = copies(player);
            this.old = copies(old);
            for (var entry : entries) network.put(new MeItemKey(entry.item()), entry.count());
        }
        int take(ItemStack key,int requested){
            int remaining=requested;
            for(int i=0;i<old.length&&remaining>0;i++)if(ItemStack.isSameItemSameComponents(key,old[i])){int n=Math.min(remaining,old[i].getCount());old[i].shrink(n);remaining-=n;}
            if (remaining > 0 && !network.isEmpty()) {
                var itemKey = new MeItemKey(key);
                long available = network.getOrDefault(itemKey, 0L);
                int count = (int) Math.min(available, remaining);
                if (count > 0) {
                    network.put(itemKey, available - count);
                    extracted.add(key.copyWithCount(count));
                    remaining -= count;
                }
            }
            if (networkOnly) return requested - remaining;
            for(int i=0;i<bag.getSlotCount()&&remaining>0;i++)if(ItemStack.isSameItemSameComponents(key,bag.getItemStack(i))){int n=Math.min(remaining,bag.getLogicalCount(i));bag.extract(i,n);remaining-=n;}
            for(int i=0;i<player.length&&remaining>0;i++)if(ItemStack.isSameItemSameComponents(key,player[i])){int n=Math.min(remaining,player[i].getCount());player[i].shrink(n);remaining-=n;}
            return requested-remaining;
        }
        boolean returnOld(){for(var stack:old)if(!insertPlayer(player,bag.insert(stack)).isEmpty())return false;return true;}
    }
    public static Plan recipe(LogicalInventory bag,ItemStack[] player,ItemStack[] grid,Ingredient[] ingredients,boolean maximum){
        return recipe(bag, player, grid, ingredients, maximum, List.of());
    }
    static Plan recipe(LogicalInventory bag, ItemStack[] player, ItemStack[] grid,
                       Ingredient[] ingredients, boolean maximum, List<MeNetwork.Entry> network) {
        return recipe(bag, player, grid, ingredients, maximum, network, false);
    }

    static Plan recipe(LogicalInventory bag, ItemStack[] player, ItemStack[] grid,
                       Ingredient[] ingredients, boolean maximum, List<MeNetwork.Entry> network, boolean networkOnly) {
        if(ingredients.length!=9)return null;
        var supply=new Supply(bag,player,grid,network,networkOnly);
        Map<MeItemKey,Long> amounts=new LinkedHashMap<>();Map<MeItemKey,ItemStack> keys=new LinkedHashMap<>();
        for(var item:supply.old)add(amounts,keys,item,item.getCount());
        for(var entry:network)add(amounts,keys,entry.item(),entry.count());
        if (!networkOnly) {
            for(int i=0;i<bag.getSlotCount();i++)add(amounts,keys,bag.getItemStack(i),bag.getLogicalCount(i));
            for(var item:player)add(amounts,keys,item,item.getCount());
        }
        List<Integer> order=new ArrayList<>();Map<Integer,List<MeItemKey>> options=new HashMap<>();
        for(int i=0;i<9;i++)if(!ingredients[i].isEmpty()){
            List<MeItemKey> candidates=new ArrayList<>();for(var entry:keys.entrySet())if(ingredients[i].test(entry.getValue()))candidates.add(entry.getKey());
            if(candidates.isEmpty())return null;order.add(i);options.put(i,candidates);
        }
        if(order.isEmpty())return null;
        order.sort(Comparator.comparingInt(i->options.get(i).size()));var chosen=new MeItemKey[9];
        if(!assign(order,options,amounts,chosen,0,new int[]{10000}))return null;
        Map<MeItemKey,Integer> needed=new HashMap<>();for(var key:chosen)if(key!=null)needed.merge(key,1,Integer::sum);
        int count=1;if(maximum){count=64;for(var entry:needed.entrySet())count=(int)Math.min(count,Math.min(keys.get(entry.getKey()).getMaxStackSize(),amounts.get(entry.getKey())/entry.getValue()));}
        var result=new ItemStack[9];Arrays.fill(result,ItemStack.EMPTY);
        for(int i=0;i<9;i++)if(chosen[i]!=null){var template=keys.get(chosen[i]);if(supply.take(template,count)!=count)return null;result[i]=template.copyWithCount(count);}
        return supply.returnOld()?new Plan(supply.bag,supply.player,result,List.copyOf(supply.extracted)):null;
    }
    private static void add(Map<MeItemKey,Long> amounts,Map<MeItemKey,ItemStack> keys,ItemStack item,long count){
        if(item.isEmpty()||item.getItem() instanceof BagItem)return;var key=new MeItemKey(item);amounts.merge(key,count,(a,b)->a>Long.MAX_VALUE-b?Long.MAX_VALUE:a+b);keys.putIfAbsent(key,item.copyWithCount(1));
    }
    private static boolean assign(List<Integer> order,Map<Integer,List<MeItemKey>> options,Map<MeItemKey,Long> amounts,MeItemKey[] chosen,int depth,int[] budget){
        if(depth==order.size())return true;if(--budget[0]<0)return false;int slot=order.get(depth);
        for(var key:options.get(slot))if(amounts.get(key)>0){
            amounts.put(key,amounts.get(key)-1);chosen[slot]=key;
            boolean success=assign(order,options,amounts,chosen,depth+1,budget);amounts.put(key,amounts.get(key)+1);
            if(success)return true;
        }
        chosen[slot]=null;return false;
    }
    /** Top up each slot to its remembered quantity without disturbing recipe remainders. */
    public static Plan restock(LogicalInventory bag, ItemStack[] player, ItemStack[] grid, ItemStack[] pattern) {
        return restock(bag, player, grid, pattern, List.of(), false);
    }

    static Plan restock(LogicalInventory bag, ItemStack[] player, ItemStack[] grid,
                        ItemStack[] pattern, List<MeNetwork.Entry> network, boolean networkOnly) {
        var supply = new Supply(bag, player, new ItemStack[0], network, networkOnly);
        var result = copies(grid);
        // Seed empty recipe slots before topping up larger remembered quantities.
        for (int i = 0; i < 9; i++) {
            if (!pattern[i].isEmpty() && result[i].isEmpty() && supply.take(pattern[i], 1) > 0) {
                result[i] = pattern[i].copyWithCount(1);
            }
        }
        for (int i = 0; i < 9; i++) {
            if (pattern[i].isEmpty() || !ItemStack.isSameItemSameComponents(pattern[i], result[i])) continue;
            int target = Math.min(pattern[i].getCount(), pattern[i].getMaxStackSize());
            int missing = target - result[i].getCount();
            if (missing > 0) result[i].grow(supply.take(pattern[i], missing));
        }
        return new Plan(supply.bag, supply.player, result, List.copyOf(supply.extracted));
    }
}
