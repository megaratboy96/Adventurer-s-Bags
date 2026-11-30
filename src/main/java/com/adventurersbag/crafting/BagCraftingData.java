package com.adventurersbag.crafting;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;

/** Real crafting ingredients persist under the bag UUID; closing never drops or clears them. */
public final class BagCraftingData extends SavedData {
    private static final Factory<BagCraftingData> FACTORY=new Factory<>(BagCraftingData::new,BagCraftingData::load);
    public static final class State {
        public final ItemStack[] grid=new ItemStack[9], pattern=new ItemStack[9];
        public final ItemStack[] work=new ItemStack[11], disenchant=new ItemStack[4];
        public boolean refill, outputToBag;
        public boolean outputToMe = true;
        public State(){Arrays.fill(disenchant,ItemStack.EMPTY);Arrays.fill(work,ItemStack.EMPTY);Arrays.fill(grid,ItemStack.EMPTY);Arrays.fill(pattern,ItemStack.EMPTY);}
    }
    private final Map<UUID,State> bags=new HashMap<>();
    public CompoundTag backup(UUID id, HolderLookup.Provider registries) {
        var isolated = new BagCraftingData();
        if (bags.containsKey(id)) isolated.bags.put(id, bags.get(id));
        return isolated.save(new CompoundTag(), registries);
    }

    public void restoreBackup(UUID id, CompoundTag tag, HolderLookup.Provider registries) {
        var copy = tag.copy();
        var entries = copy.getList("Bags", Tag.TAG_COMPOUND);
        if (entries.size() > 1) throw new IllegalArgumentException("Backup contains multiple bags.");
        if (entries.isEmpty()) return;
        var entry = entries.getCompound(0);
        entry.putUUID("Bag", id);
        var restored = load(copy, registries).bags.get(id);
        bags.put(id, restored);
        setDirty();
    }

    public void removeBag(UUID bag) {
        if (bags.remove(bag) != null) setDirty();
    }

    public static BagCraftingData get(MinecraftServer server){return server.overworld().getDataStorage().computeIfAbsent(FACTORY,"adventurers_bag_crafting");}
    public State state(UUID bag){return bags.computeIfAbsent(bag,id->new State());}
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries){
        tag.putInt("Version",1);ListTag list=new ListTag();
        for(var e:bags.entrySet()){
            CompoundTag bag=new CompoundTag();bag.putUUID("Bag",e.getKey());var s=e.getValue();
            bag.putBoolean("Refill",s.refill);bag.putBoolean("OutputToBag",s.outputToBag);
            bag.putBoolean("OutputToMe", s.outputToMe);
            ListTag grid=new ListTag(),pattern=new ListTag();
            for(int i=0;i<9;i++){grid.add(s.grid[i].saveOptional(registries));pattern.add(s.pattern[i].saveOptional(registries));}
            ListTag work=new ListTag();for(var stack:s.work)work.add(stack.saveOptional(registries));bag.put("Work",work);
            ListTag disenchant=new ListTag();for(var stack:s.disenchant)disenchant.add(stack.saveOptional(registries));bag.put("Disenchant",disenchant);
            bag.put("Grid",grid);bag.put("Pattern",pattern);list.add(bag);
        }
        tag.put("Bags",list);return tag;
    }
    public static BagCraftingData load(CompoundTag tag,HolderLookup.Provider registries){
        if(tag.getInt("Version")!=1||!tag.contains("Bags",Tag.TAG_LIST))throw new IllegalStateException("Invalid bag crafting data");
        var data=new BagCraftingData();
        for(var value:tag.getList("Bags",Tag.TAG_COMPOUND)){
            var bag=(CompoundTag)value;
            if(!bag.hasUUID("Bag")||data.bags.containsKey(bag.getUUID("Bag")))throw new IllegalStateException("Invalid crafting bag UUID");
            var s=new State();s.refill=bag.getBoolean("Refill");s.outputToBag=bag.getBoolean("OutputToBag");
            if (bag.contains("OutputToMe", Tag.TAG_BYTE)) s.outputToMe = bag.getBoolean("OutputToMe");
            var grid=bag.getList("Grid",Tag.TAG_COMPOUND);var pattern=bag.getList("Pattern",Tag.TAG_COMPOUND);
            if(grid.size()!=9||pattern.size()!=9)throw new IllegalStateException("Invalid crafting grid size");
            for(int i=0;i<9;i++){
                s.grid[i]=ItemStack.parseOptional(registries,grid.getCompound(i));s.pattern[i]=ItemStack.parseOptional(registries,pattern.getCompound(i));
                if(!grid.getCompound(i).isEmpty()&&s.grid[i].isEmpty())throw new IllegalStateException("Invalid crafting ingredient");
                if(!s.grid[i].isEmpty()&&s.grid[i].getCount()>s.grid[i].getMaxStackSize())throw new IllegalStateException("Oversized crafting ingredient");
            }
            if(bag.contains("Work")){
                var work=bag.getList("Work",Tag.TAG_COMPOUND);
                if(work.size()!=11)throw new IllegalStateException("Invalid workbench size");
                for(int i=0;i<11;i++){
                    s.work[i]=ItemStack.parseOptional(registries,work.getCompound(i));
                    if((!work.getCompound(i).isEmpty()&&s.work[i].isEmpty())||s.work[i].getCount()>Math.min(64,s.work[i].getMaxStackSize()))throw new IllegalStateException("Invalid workbench item");
                }
            }
            if(bag.contains("Disenchant")){
                var items=bag.getList("Disenchant",Tag.TAG_COMPOUND);
                if(items.size()!=3&&items.size()!=4)throw new IllegalStateException("Invalid disenchanter size");
                for(int i=0;i<items.size();i++){
                    s.disenchant[i]=ItemStack.parseOptional(registries,items.getCompound(i));
                    if((!items.getCompound(i).isEmpty()&&s.disenchant[i].isEmpty())||s.disenchant[i].getCount()>Math.min(64,s.disenchant[i].getMaxStackSize()))throw new IllegalStateException("Invalid disenchanter item");
                }
            }
            data.bags.put(bag.getUUID("Bag"),s);
        }
        return data;
    }
}
