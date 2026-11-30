package com.adventurersbag.rooms;

import com.adventurersbag.config.BagConfigFiles;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/** Applies to detached structures only. Existing rooms and stored user files are never edited. */
public final class TemplateResourcePolicy {
    private TemplateResourcePolicy(){}
    public static boolean isUpload(ResourceLocation id){return id!=null&&id.getNamespace().equals("adventurersbag")&&id.getPath().startsWith("uploads/");}
    public static StructureTemplate prepare(ServerLevel level,StructureTemplate source,ResourceLocation id){
        if(!BagConfigFiles.SPEC.isLoaded())return source;
        var root=source.save(new CompoundTag());
        boolean upload = isUpload(id);
        boolean roomPack = com.adventurersbag.rooms.pack.RoomPacks.isPackStructure(id);
        sanitize(level, root, upload, upload || roomPack);
        var copy=new StructureTemplate();
        copy.load(level.registryAccess().lookupOrThrow(Registries.BLOCK),root);
        return copy;
    }
    public static void sanitize(ServerLevel level,CompoundTag root,boolean custom){sanitize(level,root,custom,custom);}
    private static void sanitize(ServerLevel level,CompoundTag root,boolean custom,boolean clear){
        if(custom){
            if(com.adventurersbag.treasure.StructureMoveTransport.containsBag(root))throw new IllegalArgumentException("Player templates cannot contain bags or bag identities.");
            validateBlockLimits(root,BagConfigFiles.BLOCK_LIMITS.get());
        }

        var palette=root.getList("palette",Tag.TAG_COMPOUND);
        var blocks=root.getList("blocks",Tag.TAG_COMPOUND);
        for(int i=0;i<blocks.size();i++){
            var entry=blocks.getCompound(i);
            int index=entry.getInt("state");
            if(index<0||index>=palette.size())throw new IllegalArgumentException("Invalid template block state");
            String name=palette.getCompound(index).getString("Name");
            boolean mekanism = name.startsWith("mekanism:") || name.startsWith("mekanismgenerators:");
            boolean freshMek = BagConfigFiles.FRESH_MEKANISM.get() && mekanism;
            if(!clear&&!freshMek)continue;
            var state=NbtUtils.readBlockState(level.registryAccess().lookupOrThrow(Registries.BLOCK),palette.getCompound(index));
            var original=entry.getCompound("nbt");
            entry.remove("nbt");
            var tag=freshData(state,level.registryAccess(),level);
            if (tag != null) {
                if (name.equals("ae2:cable_bus")) preserveCableParts(original, tag);
                if (clear && mekanism) preserveMekanismSettings(original, tag);
                entry.put("nbt", tag);
            }
        }
        if(clear)for(var value:root.getList("entities",Tag.TAG_COMPOUND))clearEntityResources(((CompoundTag)value).getCompound("nbt"));
    }
    /** Keep authored routing and operating modes while starting with empty machines. */
    static void preserveMekanismSettings(CompoundTag original, CompoundTag fresh) {
        var config = original.getCompound("component_config");
        var restored = fresh.getCompound("component_config");
        for (int transmission = 0; transmission < 5; transmission++) {
            String sides = "config" + transmission;
            copyMekanismSides(config, restored, sides, 9);
            String eject = "eject" + transmission;
            if (config.contains(eject, Tag.TAG_BYTE)) restored.putBoolean(eject, config.getBoolean(eject));
        }
        if (!restored.isEmpty()) fresh.put("component_config", restored);
        copyMekanismSides(original, fresh, "connection", 3);
        for (String key : List.of("mode", "sorting", "eject", "pull")) {
            if (original.contains(key, Tag.TAG_BYTE)) fresh.putBoolean(key, original.getBoolean(key));
        }
        for (String key : List.of("dumping", "dump_left", "dump_right", "control_type")) {
            int value = original.getInt(key);
            if (original.contains(key, Tag.TAG_INT) && value >= 0 && value <= (key.equals("control_type") ? 3 : 2))
                fresh.putInt(key, value);
        }
    }
    private static void copyMekanismSides(CompoundTag source, CompoundTag target, String key, int max) {
        int[] sides = source.getIntArray(key);
        if (sides.length == 6 && Arrays.stream(sides).allMatch(side -> side >= 0 && side <= max))
            target.putIntArray(key, sides.clone());
    }
    /** Cable-bus parts are the building itself, not stored inventory contents. */
    static void preserveCableParts(CompoundTag original,CompoundTag fresh){
        for(String side:List.of("cable","north","south","east","west","up","down")){
            var part=original.getCompound(side);String id=part.getString("id");
            if(net.minecraft.resources.ResourceLocation.tryParse(id)==null)continue;
            var clean=new CompoundTag();clean.putString("id",id);fresh.put(side,clean);
        }
    }
    static CompoundTag freshData(net.minecraft.world.level.block.state.BlockState state,
            net.minecraft.core.HolderLookup.Provider registries,net.minecraft.world.level.Level level){
        if(!(state.getBlock() instanceof EntityBlock factory))return null;
        var fresh=factory.newBlockEntity(BlockPos.ZERO,state);
        if(fresh==null)throw new IllegalArgumentException("Cannot initialize fresh machine: "+state);
        if(level!=null)fresh.setLevel(level);
        var tag=fresh.saveWithFullMetadata(registries);
        tag.remove("x");tag.remove("y");tag.remove("z");
        return tag;
    }
    static void clearEntityResources(CompoundTag entity){
        for(String key:List.of("Item","Items","Inventory","HandItems","ArmorItems","SaddleItem","DecorItem","DeathLootTable","Offers","LootTable","LootTableSeed","components","neoforge:attachments","UUID"))entity.remove(key);
        for(var passenger:entity.getList("Passengers",Tag.TAG_COMPOUND))clearEntityResources((CompoundTag)passenger);
    }
    public static void validateBlockLimits(CompoundTag root,List<? extends String> limits){
        var maxima=new HashMap<String,Integer>();
        for(String rule:limits){
            if(!BagConfigFiles.validBlockLimit(rule))throw new IllegalArgumentException("Invalid block-limit rule: "+rule);
            var parts=rule.split("=",-1);maxima.merge(parts[0].trim(),Integer.parseInt(parts[1].trim()),Math::min);
        }
        var palette=root.getList("palette",Tag.TAG_COMPOUND);
        var size=root.getList("size",Tag.TAG_INT);
        if(size.size()!=3)throw new IllegalArgumentException("Invalid template dimensions");
        var seen=new HashSet<BlockPos>();var counts=new HashMap<String,Integer>();
        for(var value:root.getList("blocks",Tag.TAG_COMPOUND)){
            var entry=(CompoundTag)value;int index=entry.getInt("state");var pos=entry.getList("pos",Tag.TAG_INT);
            if(index<0||index>=palette.size()||pos.size()!=3)throw new IllegalArgumentException("Invalid template block entry");
            var at=new BlockPos(pos.getInt(0),pos.getInt(1),pos.getInt(2));
            if(at.getX()<0||at.getY()<0||at.getZ()<0||at.getX()>=size.getInt(0)||at.getY()>=size.getInt(1)||at.getZ()>=size.getInt(2)||!seen.add(at))
                throw new IllegalArgumentException("Duplicate or out-of-bounds template block: "+at.toShortString());
            String id=palette.getCompound(index).getString("Name");int count=counts.merge(id,1,Integer::sum);
            Integer maximum=maxima.get(id);
            if(maximum!=null&&count>maximum)throw new IllegalArgumentException("Template block limit exceeded: "+id+" allows "+maximum+" blocks per room.");
        }
    }
}
