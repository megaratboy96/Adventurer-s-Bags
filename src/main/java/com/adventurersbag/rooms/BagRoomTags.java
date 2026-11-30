package com.adventurersbag.rooms;

import com.adventurersbag.compat.MeLinks;
import com.adventurersbag.dimension.BagUnlockedChunksData;
import com.adventurersbag.treasure.TreasureRegistry;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;

/** Semantic room roles, independent of physical blocks and display names. */
public final class BagRoomTags extends SavedData {
    public enum Role { BEDROOM,TREASURE,AE2,WORKSHOP,STORAGE }
    private static final Factory<BagRoomTags> FACTORY=new Factory<>(BagRoomTags::new,BagRoomTags::load);
    private final Map<Long,EnumSet<Role>> roles=new LinkedHashMap<>();
    private boolean initialized,ae2Purchased;
    private long starterTreasure = key(1, 1);
    public BagRoomTags(){add(0,0,Role.BEDROOM);add(1,0,Role.WORKSHOP);add(0,1,Role.STORAGE);add(1,1,Role.TREASURE);}
    public static long key(int x,int z){return ((long)x<<32)|(z&0xffffffffL);}
    public static BagRoomTags get(ServerLevel level){
        var data=level.getDataStorage().computeIfAbsent(FACTORY,"adventurers_bag_room_tags");
        if(!data.initialized){
            var links=MeLinks.get(level);var unlocked=BagUnlockedChunksData.forLevel(level);
            for(long room:TreasureRegistry.get(level).rooms())if(unlocked.isUnlocked((int)(room>>32),(int)room))data.add((int)(room>>32),(int)room,Role.TREASURE);
            var candidates=unlocked.snapshot().stream().filter(p->links.room((int)(p>>32),(int)(long)p)).sorted().toList();
            for(long room:candidates)data.add((int)(room>>32),(int)room,Role.TREASURE);
            Long chosen=links.endpoint()==null?null:key(links.endpoint().getX()>>4,links.endpoint().getZ()>>4);
            if(chosen==null||!candidates.contains(chosen))chosen=candidates.isEmpty()?null:candidates.getFirst();
            if(chosen!=null){data.add((int)(chosen>>32),(int)(long)chosen,Role.AE2);data.ae2Purchased=true;links.replaceRoom((int)(chosen>>32),(int)(long)chosen);}
            data.initialized=true;data.setDirty();
        }
        return data;
    }
    private void add(int x,int z,Role role){var tags=roles.computeIfAbsent(key(x,z),k->EnumSet.noneOf(Role.class));tags.add(role);if(role==Role.AE2)tags.add(Role.TREASURE);}
    public boolean has(int x,int z,Role role){return roles.getOrDefault(key(x,z),EnumSet.noneOf(Role.class)).contains(role);}
    public Set<Long> rooms(Role role){Set<Long> result=new HashSet<>();roles.forEach((room,tags)->{if(tags.contains(role))result.add(room);});return Set.copyOf(result);}
    public int flags(int x,int z){int flags=0;for(var role:Role.values())if(has(x,z,role))flags|=1<<role.ordinal();return flags;}
    public boolean ae2Purchased(){return ae2Purchased;}
    public Long defaultStorage(){return rooms(Role.AE2).stream().findFirst().orElseGet(()->rooms(Role.TREASURE).contains(starterTreasure)?starterTreasure:rooms(Role.TREASURE).stream().sorted().findFirst().orElse(null));}
    public void configureStarter(List<com.adventurersbag.dimension.BagInteriorData.Choice> choices) {
        for (var choice : choices) roles.remove(key(choice.chunkX(), choice.chunkZ()));
        var bedroom = choices.getFirst();
        var treasure = choices.get(1);
        var workshop = choices.get(2);
        var extra = choices.get(3);
        add(bedroom.chunkX(), bedroom.chunkZ(), Role.BEDROOM);
        add(workshop.chunkX(), workshop.chunkZ(), Role.WORKSHOP);
        starterTreasure = key(treasure.chunkX(), treasure.chunkZ());
        ae2Purchased = com.adventurersbag.rooms.pack.RoomPacks.role(treasure.kind()).equals("ae2");
        add(treasure.chunkX(), treasure.chunkZ(), ae2Purchased ? Role.AE2 : Role.TREASURE);
        if (com.adventurersbag.rooms.pack.RoomPacks.role(extra.kind()).equals("base")) add(extra.chunkX(), extra.chunkZ(), Role.STORAGE);
        if (com.adventurersbag.rooms.pack.RoomPacks.role(extra.kind()).equals("treasure")) add(extra.chunkX(), extra.chunkZ(), Role.TREASURE);
        setDirty();
    }
    public String change(int x,int z,Role role,boolean enabled,boolean developerGrant){
        if(enabled){
            if((role==Role.BEDROOM||role==Role.AE2)&&rooms(role).stream().anyMatch(p->p!=key(x,z)))return "Remove the existing "+role.name().toLowerCase(Locale.ROOT)+" tag before assigning another room.";
            if(role==Role.AE2&&!ae2Purchased&&!developerGrant)return "Place an AE2 room with the testing planner before assigning this tag.";
            if(role==Role.AE2)ae2Purchased=true;
            add(x,z,role);
        }else{
            if(role==Role.TREASURE&&has(x,z,Role.AE2))return "An AE2 room must also remain tagged Treasure.";
            var tags=roles.get(key(x,z));if(tags!=null){tags.remove(role);if(tags.isEmpty())roles.remove(key(x,z));}
        }
        setDirty();return "Room tag saved.";
    }
    public void generated(int x,int z,Role role){String message=change(x,z,role,true,true);if(!message.equals("Room tag saved."))throw new IllegalStateException(message);}
    public static BagRoomTags load(CompoundTag tag,HolderLookup.Provider registry){
        if(tag.getInt("Version")!=1||!tag.contains("Rooms",Tag.TAG_LIST))throw new IllegalStateException("Invalid room tags");
        var result=new BagRoomTags();result.roles.clear();result.initialized=true;result.ae2Purchased=tag.getBoolean("AE2Purchased");
        if (tag.contains("StarterTreasure", Tag.TAG_LONG)) result.starterTreasure = tag.getLong("StarterTreasure");
        var rooms=tag.getList("Rooms",Tag.TAG_COMPOUND);if(rooms.size()>64)throw new IllegalStateException("Too many tagged rooms");
        for(var entry:rooms){var room=(CompoundTag)entry;if(!room.contains("Chunk",Tag.TAG_LONG)||!room.contains("Flags",Tag.TAG_INT))throw new IllegalStateException("Invalid tag entry");
            long key=room.getLong("Chunk");if(result.roles.containsKey(key))throw new IllegalStateException("Duplicate room tag");
            int flags=room.getInt("Flags");if(flags<=0||(flags>>Role.values().length)!=0)throw new IllegalStateException("Invalid room flags");
            for(var role:Role.values())if((flags&(1<<role.ordinal()))!=0)result.add((int)(key>>32),(int)key,role);
        }
        if(result.rooms(Role.BEDROOM).size()>1||result.rooms(Role.AE2).size()>1)throw new IllegalStateException("Duplicate unique room role");
        if(!result.rooms(Role.AE2).isEmpty())result.ae2Purchased=true;
        return result;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registry){
        tag.putInt("Version",1);tag.putBoolean("AE2Purchased",ae2Purchased);tag.putLong("StarterTreasure",starterTreasure);ListTag list=new ListTag();
        roles.forEach((key,flags)->{var room=new CompoundTag();room.putLong("Chunk",key);room.putInt("Flags",flags((int)(key>>32),(int)(long)key));list.add(room);});tag.put("Rooms",list);return tag;
    }
}
