package com.adventurersbag.rooms.pack;

import com.adventurersbag.config.BagConfigFiles;
import com.adventurersbag.AdventurersBagMod;
import com.adventurersbag.menu.BagRoomCatalog;
import com.google.gson.*;
import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.*;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.nbt.*;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;

public final class RoomPacks {
    private RoomPacks(){}
    private static final ResourceLocation REPLACE_BUILTINS =
            ResourceLocation.parse("adventurersbag:room_catalog/replace_builtins.json");
    private static volatile Map<String,RoomDefinition> definitions=Map.of();
    private static volatile Set<String> hidden=Set.of();
    private static volatile boolean builtins=true;
    private static int revision;
    public static int revision(){return revision;}
    public static RoomDefinition get(String id){return definitions.get(id);}
    public static Collection<RoomDefinition> all(){return definitions.values();}
    public static String canonical(String id){return id.contains(":")?id:"adventurersbag:"+id;}
    public static boolean visible(String id){return !hidden.contains(canonical(id))&&(definitions.containsKey(id)||builtins);}
    public static String role(String id){var d=get(id);return d==null?id:d.role();}
    public static boolean isPackStructure(ResourceLocation id){return all().stream().anyMatch(d->d.structure().equals(id));}
    public static boolean starterAllowed(String id,int step){
        var definition=get(id);if(definition!=null&&!definition.starter())return false;
        String role=role(id);
        return switch(step){case 0->role.equals("bedroom");case 1->role.equals("treasure")||role.equals("ae2");case 2->role.equals("workshop");default->!Set.of("bedroom","workshop","ae2").contains(role);};
    }
    public static boolean starterUsesCatalogPrice(String id, int step) {
        return step == 1 && role(id).equals("ae2");
    }
    public static String structureRole(ResourceLocation id){
        if(id==null)return "ordinary";
        for(var d:all())if(d.structure().equals(id))return d.role();
        if(id.toString().equals("adventurersbag:rooms/full/ae2"))return "ae2";
        if(id.toString().equals("adventurersbag:rooms/full/treasure_room"))return "treasure";
        return "ordinary";
    }
    public static synchronized void install(Collection<RoomDefinition> rooms,boolean showBuiltins,Collection<? extends String> disabled){
        var map=new LinkedHashMap<String,RoomDefinition>();var entries=new ArrayList<BagRoomCatalog.Entry>();
        for(var d:rooms.stream().sorted(Comparator.comparing(r->r.id().toString())).toList()){
            if(map.size()>=BagRoomCatalog.MAX_ENTRIES-BagRoomCatalog.BUILTIN_COUNT)throw new IllegalArgumentException("Too many room-pack entries (maximum 116)");
            if(BagRoomCatalog.ENTRIES.stream().limit(BagRoomCatalog.BUILTIN_COUNT).anyMatch(e->canonical(e.templateName()).equals(d.id().toString())))throw new IllegalArgumentException("Room pack ID conflicts with built-in: "+d.id());
            if(map.put(d.id().toString(),d)!=null)throw new IllegalArgumentException("Duplicate room ID: "+d.id());
            entries.add(new BagRoomCatalog.Entry(BagRoomCatalog.BUILTIN_COUNT+entries.size(),d.id().toString(),d.name(),"Custom",d.description(),BuiltInRegistries.ITEM.get(d.icon())));
        }
        Set<String> nextHidden=disabled.stream().map(String::toString).filter(id -> map.containsKey(id)||BagRoomCatalog.ENTRIES.stream().limit(BagRoomCatalog.BUILTIN_COUNT).anyMatch(e->canonical(e.templateName()).equals(id))).collect(java.util.stream.Collectors.toUnmodifiableSet());
        if(definitions.equals(map)&&hidden.equals(nextHidden)&&builtins==showBuiltins)return;
        definitions=Collections.unmodifiableMap(map);hidden=nextHidden;builtins=showBuiltins;
        BagRoomCatalog.setPackEntries(entries);revision++;
    }
    public static void applyRole(net.minecraft.server.level.ServerLevel level,int x,int z,ResourceLocation structure){
        String role=structureRole(structure);
        if(role.equals("ae2")){
            com.adventurersbag.rooms.BagRoomTags.get(level).generated(x,z,com.adventurersbag.rooms.BagRoomTags.Role.AE2);
            com.adventurersbag.compat.MeLinks.get(level).replaceRoom(x,z);
        } else {
            var tags=com.adventurersbag.rooms.BagRoomTags.get(level);
            switch(role){
                case "treasure" -> tags.generated(x,z,com.adventurersbag.rooms.BagRoomTags.Role.TREASURE);
                case "workshop" -> tags.generated(x,z,com.adventurersbag.rooms.BagRoomTags.Role.WORKSHOP);
                case "base" -> tags.generated(x,z,com.adventurersbag.rooms.BagRoomTags.Role.STORAGE);
                case "bedroom" -> {if(tags.rooms(com.adventurersbag.rooms.BagRoomTags.Role.BEDROOM).isEmpty())tags.generated(x,z,com.adventurersbag.rooms.BagRoomTags.Role.BEDROOM);}
            }
        }
    }
    public static void register(){
        NeoForge.EVENT_BUS.addListener((AddReloadListenerEvent e)->e.addListener(new Loader(e.getRegistryAccess())));
        NeoForge.EVENT_BUS.addListener((OnDatapackSyncEvent e)->{
            boolean show = showBuiltins(e.getPlayerList().getServer().getResourceManager());
            var disabled=BagConfigFiles.SPEC.isLoaded()?BagConfigFiles.DISABLED.get():List.<String>of();
            install(all(), show, disabled);
            var players=e.getPlayer()==null?e.getPlayerList().getPlayers():List.of(e.getPlayer());
            for(var p:players){
                if(p.containerMenu instanceof com.adventurersbag.menu.BagExpansionPlannerMenu)p.closeContainer();
                RoomPackPackets.send(p,all(),show,hidden);
            }
        });
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.server.ServerStoppedEvent e)->install(List.of(),true,List.of()));
    }

    private static boolean showBuiltins(ResourceManager resources) {
        return resources.getResource(REPLACE_BUILTINS).isEmpty()
                && (!BagConfigFiles.SPEC.isLoaded() || BagConfigFiles.BUILTINS.get());
    }

    private static final class Loader extends SimpleJsonResourceReloadListener {
        private final net.minecraft.core.RegistryAccess registry;
        Loader(net.minecraft.core.RegistryAccess registry){super(new Gson(),"adventurersbag/rooms");this.registry=registry;}
        @Override protected void apply(Map<ResourceLocation,JsonElement> files,ResourceManager resources,ProfilerFiller profiler){
            var loaded=new ArrayList<RoomDefinition>();
            for(var entry:files.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList())try{
                var d=RoomDefinition.parse(entry.getKey(),entry.getValue().getAsJsonObject());
                if(!d.requiredMods().stream().allMatch(com.adventurersbag.dimension.BagFullRoomTemplates::isModLoaded))continue;
                if(d.icon().toString().equals("minecraft:air")||d.priceCount()>0&&d.priceItem().toString().equals("minecraft:air")||!BuiltInRegistries.ITEM.containsKey(d.icon())||!BuiltInRegistries.ITEM.containsKey(d.priceItem()))throw new IllegalArgumentException("Missing icon or currency item");
                var path=d.structure().withPath(p->"structure/"+p+".nbt");
                var resource=resources.getResource(path).orElseThrow(()->new IllegalArgumentException("Missing structure: "+d.structure()));
                try(var stream=resource.open()){
                    var nbt=NbtIo.readCompressed(stream,NbtAccounter.create(8*1024*1024L));var size=nbt.getList("size",Tag.TAG_INT);
                    if(size.size()!=3||size.getInt(0)!=16||size.getInt(2)!=16||size.getInt(1)<1||size.getInt(1)>64||d.floorLayer()>=size.getInt(1))throw new IllegalArgumentException("Expected 16 x 1..64 x 16 structure with a valid floor_layer");
                    com.adventurersbag.rooms.TemplateResourcePolicy.validateBlockLimits(nbt,List.of());
                    for(var tag:nbt.getList("palette",Tag.TAG_COMPOUND)){
                        var block=ResourceLocation.tryParse(((CompoundTag)tag).getString("Name"));
                        if(block==null||!BuiltInRegistries.BLOCK.containsKey(block))throw new IllegalArgumentException("Missing structure block: "+block);
                    }
                    if(d.role().equals("ae2")&&!com.adventurersbag.dimension.StarterRoomPreview.hasInterface(com.adventurersbag.dimension.StarterRoomPreview.inspect(nbt,d.floorLayer())))
                        throw new IllegalArgumentException("AE2 room has no supported ME interface");
                    var parsed=new net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate();
                    parsed.load(registry.lookupOrThrow(net.minecraft.core.registries.Registries.BLOCK),nbt);
                    // Server room packs also cannot copy bags or machine contents.
                    if(com.adventurersbag.treasure.StructureMoveTransport.containsBag(nbt))throw new IllegalArgumentException("Room packs cannot embed bags");
                }
                if(loaded.size()>=116)throw new IllegalArgumentException("Room catalog is full (116 pack rooms)");
                if(BagRoomCatalog.ENTRIES.stream().limit(BagRoomCatalog.BUILTIN_COUNT).anyMatch(e->canonical(e.templateName()).equals(d.id().toString())))throw new IllegalArgumentException("Room ID conflicts with built-in room");
                if(loaded.stream().anyMatch(other->other.structure().equals(d.structure())&&!other.role().equals(d.role())))throw new IllegalArgumentException("One structure cannot declare conflicting room roles");
                loaded.add(d);
            }catch(Exception ex){AdventurersBagMod.LOGGER.error("Room pack entry {} was skipped: {}",entry.getKey(),ex.getMessage());}
            install(loaded, showBuiltins(resources),
                    BagConfigFiles.SPEC.isLoaded() ? BagConfigFiles.DISABLED.get() : List.of());
        }
    }
}
