package com.adventurersbag.data;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.nbt.NbtUtils;
import net.neoforged.neoforge.common.IOUtilities;
import java.io.File;
import java.io.IOException;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Separate, persistent per-bag recovery inventory and names; no migration of the main bag database. */
public final class BagExtrasData extends SavedData {
    public static final String STORAGE_ID = "adventurers_bag_extras";
    public static final int LOST_CAPACITY = 1008; // 112 rows; bounded protection against intentional item floods
    public static final int NAME_LENGTH = 32;
    public static final int MAX_FAVORITES=6;
    public static final int OVERFLOW_CAPACITY = 4096;
    public static final Factory<BagExtrasData> FACTORY = new Factory<>(BagExtrasData::new, BagExtrasData::load);
    private final Map<UUID, Extra> bags = new HashMap<>();

    private static final class Extra {
        String name = "";
        int color = -2;
        int number;
        boolean villagersWork;
        final Map<Long, String> rooms = new HashMap<>();
        final java.util.LinkedHashSet<Long> favorites=new java.util.LinkedHashSet<>();
        final ArrayList<ItemStack> lost = new ArrayList<>();
        final ArrayList<ItemStack> overflow = new ArrayList<>();
    }

    public static BagExtrasData forServer(MinecraftServer server) {
        return BagExtrasDataManager.get();
    }

    private Extra extra(UUID id) { return bags.computeIfAbsent(id, ignored -> new Extra()); }
    public boolean villagersWork(UUID id) {
        Extra entry = bags.get(id);
        return entry != null && entry.villagersWork;
    }
    public void setVillagersWork(UUID id, boolean enabled) {
        extra(id).villagersWork = enabled;
        setDirty();
    }
    public String bagName(UUID id) { Extra e = bags.get(id); return e == null ? "" : e.name; }
    public void observeColor(UUID bag, int rgb) {
        var value = extra(bag);
        if (value.color != rgb) {
            value.color = rgb;
            setDirty();
        }
    }

    public int bagColor(UUID bag) {
        var value = bags.get(bag);
        return value == null ? -2 : value.color;
    }

    public String colorName(UUID bag) {
        int rgb = bagColor(bag);
        if (rgb == -2) return "Color unknown";
        if (rgb == -1) return "Undyed";
        var closest = java.util.Arrays.stream(net.minecraft.world.item.DyeColor.values())
                .min(java.util.Comparator.comparingInt(dye -> colorDistance(rgb, dye.getTextureDiffuseColor())))
                .orElseThrow();
        return java.util.Arrays.stream(closest.getName().split("_"))
                .map(word -> Character.toUpperCase(word.charAt(0)) + word.substring(1))
                .collect(java.util.stream.Collectors.joining(" "));
    }

    private static int colorDistance(int first, int second) {
        int red = (first >> 16 & 255) - (second >> 16 & 255);
        int green = (first >> 8 & 255) - (second >> 8 & 255);
        int blue = (first & 255) - (second & 255);
        return red * red + green * green + blue * blue;
    }

    public int bagNumber(UUID bag) {
        var value = extra(bag);
        if (value.number == 0) {
            value.number = bags.values().stream().mapToInt(entry -> entry.number).max().orElse(0) + 1;
            setDirty();
        }
        return value.number;
    }

    public String displayName(UUID bag) {
        String name = bagName(bag);
        if (!name.isBlank()) return name;
        String color = bagColor(bag) >= 0 ? colorName(bag) + " " : "";
        return color + "Bag #" + bagNumber(bag);
    }

    public CompoundTag backup(UUID id, HolderLookup.Provider registries) {
        var isolated = new BagExtrasData();
        if (bags.containsKey(id)) isolated.bags.put(id, bags.get(id));
        return isolated.save(new CompoundTag(), registries);
    }

    public void restoreBackup(UUID id, CompoundTag tag, HolderLookup.Provider registries) {
        var copy = tag.copy();
        var entries = copy.getList("Bags", Tag.TAG_COMPOUND);
        if (entries.size() > 1) throw new IllegalArgumentException("Backup contains multiple bags.");
        if (entries.isEmpty()) return;
        var entry = entries.getCompound(0);
        entry.putString("Bag", id.toString()); entry.putInt("BagNumber", 0);
        var restored = load(copy, registries).bags.get(id);
        bags.put(id, restored);
        setDirty();
    }

    public void removeBag(UUID bag) {
        if (bags.remove(bag) != null) setDirty();
    }

    public String roomName(UUID id, int x, int z) {
        Extra e = bags.get(id);
        return e == null ? "" : e.rooms.getOrDefault(roomKey(x,z), "");
    }
    private static long roomKey(int x, int z) { return ((long)x << 32) | (z & 0xffffffffL); }
    public List<Long> favorites(UUID id){var value=bags.get(id);return value==null?List.of():List.copyOf(value.favorites);}
    public boolean toggleFavorite(UUID id,int x,int z){
        var value=extra(id);long room=roomKey(x,z);
        if(value.favorites.remove(room)){setDirty();return true;}
        if(value.favorites.size()>=MAX_FAVORITES)return false;
        value.favorites.add(room);setDirty();return true;
    }
    public boolean setBagName(UUID id, String name) {
        if (!validName(name)) return false;
        extra(id).name = name.trim(); setDirty(); return true;
    }
    public boolean setRoomName(UUID id, int x, int z, String name) {
        if (!validName(name)) return false;
        extra(id).rooms.put(roomKey(x,z), name.trim()); setDirty(); return true;
    }
    private static boolean validName(String name) {
        if (name == null || name.isBlank() || name.length() > NAME_LENGTH) return false;
        return name.chars().allMatch(c -> c >= 32 && c != 127);
    }

    public int occupiedSlots(UUID id){Extra e=bags.get(id);if(e==null)return 0;int count=0;for(var item:e.lost)if(!item.isEmpty())count++;return count;}
    public int usedSlots(UUID id) { Extra e = bags.get(id); return e == null ? 0 : e.lost.size(); }
    public ItemStack get(UUID id, int slot) {
        Extra e = bags.get(id);
        return e == null || slot < 0 || slot >= e.lost.size() ? ItemStack.EMPTY : e.lost.get(slot).copy();
    }
    public boolean set(UUID id, int slot, ItemStack stack) {
        if (slot < 0 || slot >= LOST_CAPACITY || stack == null || (!stack.isEmpty() && stack.getCount() > stack.getMaxStackSize())) return false;
        Extra e = extra(id);
        while (e.lost.size() <= slot) e.lost.add(ItemStack.EMPTY);
        e.lost.set(slot, stack.copy());
        trim(e); setDirty(); return true;
    }
    /** Move queued overflow stacks into slots freed by players, preserving exact item data. */
    public void refill(UUID id) {
        Extra e = bags.get(id);
        if (e == null || e.overflow.isEmpty()) return;
        for (int i=0; i<LOST_CAPACITY && !e.overflow.isEmpty(); i++) {
            if (i >= e.lost.size()) e.lost.add(ItemStack.EMPTY);
            if (e.lost.get(i).isEmpty()) e.lost.set(i,e.overflow.remove(0));
        }
        trim(e); setDirty();
    }
    public int queued(UUID id) { Extra e=bags.get(id); return e==null?0:e.overflow.size(); }
    private static void trim(Extra e) {
        while (!e.lost.isEmpty() && e.lost.get(e.lost.size()-1).isEmpty()) e.lost.remove(e.lost.size()-1);
    }
    /** Atomic with respect to the server thread. On capacity exhaustion the entity stays in-world. */
    public boolean capture(UUID id, ItemStack stack) {
        if (stack.isEmpty()) return true;
        Extra e = extra(id);
        // Merge only identical components; never change a modded item's data.
        for (int i=0; i<e.lost.size(); i++) {
            ItemStack old = e.lost.get(i);
            if (old.isEmpty() || !ItemStack.isSameItemSameComponents(old, stack)) continue;
            int space = old.getMaxStackSize()-old.getCount();
            if (space >= stack.getCount()) {
                old.grow(stack.getCount()); setDirty(); return true;
            }
        }
        for (int i=0; i<e.lost.size(); i++) {
            if (e.lost.get(i).isEmpty()) {
                e.lost.set(i, stack.copy()); setDirty(); return true;
            }
        }
        if (e.lost.size() >= LOST_CAPACITY) {
            if (e.overflow.size() >= OVERFLOW_CAPACITY) return false;
            e.overflow.add(stack.copy()); setDirty(); return true;
        }
        e.lost.add(stack.copy()); setDirty(); return true;
    }

    @Override public CompoundTag save(CompoundTag result, HolderLookup.Provider registries) {
        result.putInt("Version", 1);
        ListTag list = new ListTag();
        for (var entry: bags.entrySet()) {
            Extra e = entry.getValue(); CompoundTag tag = new CompoundTag();
            tag.putString("Bag", entry.getKey().toString()); tag.putString("Name", e.name);
            tag.putInt("DyeColor", e.color);
            tag.putInt("BagNumber", e.number);
            tag.putBoolean("VillagersWork", e.villagersWork);
            ListTag rooms = new ListTag();
            for (var r: e.rooms.entrySet()) { CompoundTag room = new CompoundTag(); room.putLong("Key",r.getKey()); room.putString("Name",r.getValue()); rooms.add(room); }
            tag.put("Rooms", rooms);
            tag.putLongArray("Favorites",e.favorites.stream().mapToLong(Long::longValue).toArray());
            ListTag slots = new ListTag();
            for (int i=0; i<e.lost.size(); i++) {
                ItemStack stack = e.lost.get(i); if (stack.isEmpty()) continue;
                CompoundTag slot = new CompoundTag(); slot.putInt("Slot",i); slot.put("Stack",stack.save(registries)); slots.add(slot);
            }
            tag.put("Lost",slots);
            ListTag queued = new ListTag();
            for (ItemStack stack: e.overflow) queued.add(stack.save(registries));
            tag.put("Overflow",queued);
            list.add(tag);
        }
        result.put("Bags",list); return result;
    }
    public static BagExtrasData load(CompoundTag input, HolderLookup.Provider registries) {
        if (!input.contains("Version",Tag.TAG_INT) || input.getInt("Version") != 1 || !input.contains("Bags",Tag.TAG_LIST))
            throw new IllegalArgumentException("Unsupported or malformed bag extras file");
        requireCompoundList(input,"Bags");
        BagExtrasData data = new BagExtrasData();
        for (Tag raw : input.getList("Bags",Tag.TAG_COMPOUND)) {
            if (!(raw instanceof CompoundTag tag)) throw new IllegalArgumentException("Invalid extras entry");
            UUID id = UUID.fromString(tag.getString("Bag"));
            if (data.bags.containsKey(id)) throw new IllegalArgumentException("Duplicate bag extras ID");
            if (!tag.contains("Bag",Tag.TAG_STRING) || !tag.contains("Name",Tag.TAG_STRING)
                    || !tag.contains("Rooms",Tag.TAG_LIST) || !tag.contains("Lost",Tag.TAG_LIST)
                    || !tag.contains("Overflow",Tag.TAG_LIST))
                throw new IllegalArgumentException("Malformed bag extras entry: missing fields");
            requireCompoundList(tag,"Rooms");
            requireCompoundList(tag,"Lost");
            requireCompoundList(tag,"Overflow");
            Extra e = new Extra(); e.name=tag.getString("Name");
            e.villagersWork = tag.getBoolean("VillagersWork");
            if (tag.contains("DyeColor", Tag.TAG_INT)) e.color = Math.clamp(tag.getInt("DyeColor"), -2, 0xFFFFFF);
            e.number = Math.max(0, tag.getInt("BagNumber"));
            if(tag.contains("Favorites")){
                if(!tag.contains("Favorites",Tag.TAG_LONG_ARRAY))throw new IllegalArgumentException("Invalid favorites");
                long[] favoriteRooms=tag.getLongArray("Favorites");
                if(favoriteRooms.length>8)throw new IllegalArgumentException("Too many favorites");
                var seen=new java.util.HashSet<Long>();
                for(long room:favoriteRooms){
                    if(!seen.add(room))throw new IllegalArgumentException("Duplicate favorite");
                    if(e.favorites.size()<MAX_FAVORITES)e.favorites.add(room);
                }
                if(favoriteRooms.length>MAX_FAVORITES)data.setDirty();
            }
            for (Tag r : tag.getList("Rooms",Tag.TAG_COMPOUND)) {
                CompoundTag room=(CompoundTag)r; e.rooms.put(room.getLong("Key"),room.getString("Name"));
            }
            for (Tag s : tag.getList("Lost",Tag.TAG_COMPOUND)) {
                CompoundTag slot=(CompoundTag)s; int index=slot.getInt("Slot");
                if (index<0 || index>=LOST_CAPACITY) throw new IllegalArgumentException("Lost slot out of range");
                while(e.lost.size()<=index) e.lost.add(ItemStack.EMPTY);
                if (!e.lost.get(index).isEmpty()) throw new IllegalArgumentException("Duplicate Lost slot");
                ItemStack stack=ItemStack.parseOptional(registries,slot.getCompound("Stack"));
                if (stack.isEmpty()) throw new IllegalArgumentException("Invalid Lost item stack");
                e.lost.set(index,stack);
            }
            for (Tag queued: tag.getList("Overflow",Tag.TAG_COMPOUND)) {
                if (e.overflow.size() >= OVERFLOW_CAPACITY) throw new IllegalArgumentException("Lost overflow exceeds limit");
                ItemStack stack=ItemStack.parseOptional(registries,(CompoundTag)queued);
                if (stack.isEmpty()) throw new IllegalArgumentException("Invalid overflow stack");
                e.overflow.add(stack);
            }
            data.bags.put(id,e);
        }
        return data;
    }

    private static void requireCompoundList(CompoundTag tag, String field) {
        Tag raw = tag.get(field);
        if (!(raw instanceof ListTag list)
                || (!list.isEmpty() && list.getElementType() != Tag.TAG_COMPOUND)) {
            throw new IllegalArgumentException("Malformed Lost & Found list: " + field);
        }
    }

    @Override public void save(File file, HolderLookup.Provider registries) {
        if (!isDirty()) return;
        CompoundTag root=new CompoundTag();
        root.put("data",save(new CompoundTag(),registries));
        NbtUtils.addCurrentDataVersion(root);
        try {
            IOUtilities.writeNbtCompressed(root,file.toPath());
            setDirty(false);
        } catch (IOException exception) {
            com.adventurersbag.AdventurersBagMod.LOGGER.error(
                    "Could not persist Lost & Found at {}; leaving data dirty for retry",file,exception);
        }
    }
}
