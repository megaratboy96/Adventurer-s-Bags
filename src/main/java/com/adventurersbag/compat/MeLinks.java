package com.adventurersbag.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.HashSet;
import java.util.Set;

/** Per-bag-dimension room designations and explicit endpoint link. Never stores network contents. */
public final class MeLinks extends SavedData {
    private static final Factory<MeLinks> FACTORY=new Factory<>(MeLinks::new,MeLinks::load);
    private final Set<Long> rooms=new HashSet<>();
    private BlockPos endpoint;
    private int side=-1;
    public static MeLinks get(ServerLevel level){return level.getDataStorage().computeIfAbsent(FACTORY,"adventurers_bag_me_link");}
    public static long key(int x,int z){return ((long)x<<32)|(z&0xffffffffL);}
    public boolean room(int x,int z){return rooms.contains(key(x,z));}
    public void designate(int x,int z){if(!rooms.isEmpty()&&!room(x,z))throw new IllegalStateException("Only one AE2 room per bag");if(rooms.add(key(x,z)))setDirty();}
    public void replaceRoom(int x,int z){if(endpoint!=null&&(endpoint.getX()>>4!=x||endpoint.getZ()>>4!=z))unlink();rooms.clear();rooms.add(key(x,z));setDirty();}
    public void clearRooms(){rooms.clear();unlink();}
    public void link(BlockPos pos,int side){if(side< -1||side>5||!room(pos.getX()>>4,pos.getZ()>>4))throw new IllegalArgumentException("ME endpoint outside dedicated room");this.endpoint=pos.immutable();this.side=side;setDirty();}
    public void unlink(){endpoint=null;side=-1;setDirty();}
    public BlockPos endpoint(){return endpoint;}
    public int side(){return side;}
    public static MeLinks load(CompoundTag tag,HolderLookup.Provider registries){
        if(tag.getInt("Version")!=1||!tag.contains("Rooms",Tag.TAG_LONG_ARRAY))throw new IllegalStateException("Invalid ME link data");
        var result=new MeLinks();long[] rooms=tag.getLongArray("Rooms");
        if(rooms.length>64)throw new IllegalStateException("Too many ME rooms");
        for(long room:rooms)result.rooms.add(room);
        if(tag.contains("Endpoint",Tag.TAG_LONG)&&!tag.contains("Side",Tag.TAG_INT))throw new IllegalStateException("Missing ME endpoint side");
        if(tag.contains("Endpoint",Tag.TAG_LONG))result.link(BlockPos.of(tag.getLong("Endpoint")),tag.getInt("Side"));
        return result;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries){
        tag.putInt("Version",1);tag.putLongArray("Rooms",rooms.stream().mapToLong(Long::longValue).sorted().toArray());
        if(endpoint!=null){tag.putLong("Endpoint",endpoint.asLong());tag.putInt("Side",side);}return tag;
    }
}
