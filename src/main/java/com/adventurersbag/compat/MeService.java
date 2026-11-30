package com.adventurersbag.compat;

import com.adventurersbag.data.*;
import com.adventurersbag.dimension.BagUnlockedChunksData;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import java.util.*;

public final class MeService {
    private MeService(){}
    static final int REMOTE_TICKET_TICKS=160;
    private static final net.minecraft.server.level.TicketType<net.minecraft.world.level.ChunkPos> REMOTE_TICKET=
        net.minecraft.server.level.TicketType.create("adventurersbag_me",Comparator.comparingLong(net.minecraft.world.level.ChunkPos::toLong),REMOTE_TICKET_TICKS);
    private static final Map<UUID,Long> discoveryAfter=new HashMap<>();
    public static boolean installed(){return ModList.get()!=null&&ModList.get().isLoaded("ae2");}
    public static ServerLevel level(ServerPlayer player,UUID bag){
        var record=BagWorldDataManager.get().getRecord(bag);
        if(record==null||!record.getOwnerId().equals(player.getUUID())||record.getDimensionId()==null)return null;
        var key=ResourceKey.create(Registries.DIMENSION,record.getDimensionId());
        if(player.getServer().getLevel(key)==null&&!com.adventurersbag.dimension.BagDimensions.ensureLoaded(player.getServer(),record.getDimensionId()))return null;
        return player.getServer().getLevel(key);
    }
    public static boolean hasRoom(ServerPlayer player, UUID bag) {
        if (!installed()) return false;
        var level = level(player, bag);
        return level != null && !com.adventurersbag.rooms.BagRoomTags.get(level)
                .rooms(com.adventurersbag.rooms.BagRoomTags.Role.AE2).isEmpty();
    }

    public static boolean linked(ServerPlayer player,UUID bag){
        if(!installed())return false;
        var level=level(player,bag);if(level==null)return false;
        linkedNetwork(player,bag);
        var endpoint=MeLinks.get(level).endpoint();
        return endpoint!=null&&com.adventurersbag.rooms.BagRoomTags.get(level).has(endpoint.getX()>>4,endpoint.getZ()>>4,com.adventurersbag.rooms.BagRoomTags.Role.AE2);
    }
    public static boolean rescan(ServerPlayer player, UUID bag) {
        var level = level(player, bag);
        if (!installed() || level == null) return false;
        MeLinks.get(level).unlink();
        discoveryAfter.remove(bag);
        return linkedNetwork(player, bag) != null;
    }

    public static MeNetwork linkedNetwork(ServerPlayer player,UUID bag){
        if(!installed())return null;
        var level=level(player,bag);if(level==null)return null;
        var data=MeLinks.get(level);var tags=com.adventurersbag.rooms.BagRoomTags.get(level);
        var unlocked=BagUnlockedChunksData.forLevel(level);var pos=data.endpoint();
        for(long room:tags.rooms(com.adventurersbag.rooms.BagRoomTags.Role.AE2)){
            int x=(int)(room>>32),z=(int)room;
            if(unlocked.isUnlocked(x,z)){
                var chunk=new net.minecraft.world.level.ChunkPos(x,z);
                level.resetEmptyTime(); // An otherwise empty pocket dimension must continue ticking too.
                // Force ticking as well as loading: AE2 nodes must boot and remain active with no player inside.
                level.getChunkSource().addRegionTicket(REMOTE_TICKET,chunk,2,chunk,true);
            }
        }
        if(pos!=null&&tags.has(pos.getX()>>4,pos.getZ()>>4,com.adventurersbag.rooms.BagRoomTags.Role.AE2)&&unlocked.isUnlocked(pos.getX()>>4,pos.getZ()>>4)){
            level.getChunk(pos);
            var network=Ae2Adapter.at(level,pos,data.side(),player);
            if(network!=null)return network;
        }
        long now=level.getGameTime();
        if(now<discoveryAfter.getOrDefault(bag,Long.MIN_VALUE))return null;
        discoveryAfter.put(bag,now+100); // Failed discovery is bounded to once per five seconds.
        for(long room:tags.rooms(com.adventurersbag.rooms.BagRoomTags.Role.AE2).stream().sorted().toList()){
            int x=(int)(room>>32),z=(int)room;if(!unlocked.isUnlocked(x,z))continue;
            for(var entity:level.getChunk(x,z).getBlockEntities().values().stream().sorted(Comparator.comparingLong(e->e.getBlockPos().asLong())).toList())
                for(int side=-1;side<6;side++){
                    var network=Ae2Adapter.at(level,entity.getBlockPos(),side,player);
                    if(network==null||!hasStorage(network,player))continue;
                    if(!data.room(x,z))data.replaceRoom(x,z);
                    data.link(entity.getBlockPos(),side);
                    return network;
                }
        }
        return null;
    }
    /** Resolves an active, previously discovered endpoint without loading the dimension or its chunks. */
    public static MeNetwork activeNetwork(ServerPlayer player, ServerLevel level) {
        if (!installed()) return null;
        var link = MeLinks.get(level);
        var pos = link.endpoint();
        if (pos == null) return null;
        int x = pos.getX() >> 4, z = pos.getZ() >> 4;
        var tags = com.adventurersbag.rooms.BagRoomTags.get(level);
        if (!tags.has(x, z, com.adventurersbag.rooms.BagRoomTags.Role.AE2)
                || !BagUnlockedChunksData.forLevel(level).isUnlocked(x, z)
                || level.getChunkSource().getChunkNow(x, z) == null) return null;
        return Ae2Adapter.at(level, pos, link.side(), player);
    }

    public static List<MeNetwork> inRoom(ServerPlayer player,ServerLevel level,int x,int z){
        if(!installed())return List.of();
        List<MeNetwork> result=new ArrayList<>();Set<Object> seen=Collections.newSetFromMap(new IdentityHashMap<>());
        for(var entity:level.getChunk(x,z).getBlockEntities().values().stream().sorted(Comparator.comparingLong(e->e.getBlockPos().asLong())).toList()){
            for(int side=-1;side<6;side++){
                var network=Ae2Adapter.at(level,entity.getBlockPos(),side,player);
                if(network!=null&&seen.add(network.identity()))result.add(network);
            }
        }
        return result;
    }
    public static String linkRoom(ServerPlayer player,UUID bag,int x,int z){
        if(!installed())return "AE2 is not installed.";
        var level=level(player,bag);
        if(level==null||!BagUnlockedChunksData.forLevel(level).isUnlocked(x,z))return "Choose an unlocked room in your own bag.";
        var data=MeLinks.get(level);
        if(!com.adventurersbag.rooms.BagRoomTags.get(level).has(x,z,com.adventurersbag.rooms.BagRoomTags.Role.AE2))return "This is not an AE2 room. Stand in it and use /ab me room to designate it.";
        record Candidate(BlockPos pos,int side,MeNetwork network){}
        List<Candidate> candidates=new ArrayList<>();Set<Object> seen=Collections.newSetFromMap(new IdentityHashMap<>());
        for(var entity:level.getChunk(x,z).getBlockEntities().values().stream().sorted(Comparator.comparingLong(e->e.getBlockPos().asLong())).toList()){
            for(int side=-1;side<6;side++){
                var network=Ae2Adapter.at(level,entity.getBlockPos(),side,player);
                if(network!=null&&hasStorage(network,player)&&seen.add(network.identity()))candidates.add(new Candidate(entity.getBlockPos(),side,network));
            }
        }
        if(!candidates.isEmpty()){var choice=candidates.getFirst();data.link(choice.pos,choice.side);return "ME Network linked. Use the bundle button for recovery storage.";}
        return "No active interface with valid item storage found. Check power, channels and item storage, then hold an item that its storage accepts to validate an empty network.";
    }
    private static boolean hasStorage(MeNetwork network,ServerPlayer player){
        if(!network.contents().isEmpty())return true;
        for(int slot=0;slot<36;slot++)if(network.insert(player.getInventory().getItem(slot),true)>0)return true;
        return network.insert(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COBBLESTONE),true)>0;
    }
    public static void register(){
        NeoForge.EVENT_BUS.addListener(MeService::commands);
        NeoForge.EVENT_BUS.addListener(MeService::tick);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event)->{
            var db=BagWorldDataManager.getIfInitialized();
            if(db!=null)for(var record:db.getRecordsForOwner(event.getEntity().getUUID()))discoveryAfter.remove(record.getBagId());
        });
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.server.ServerStoppedEvent e)->{discoveryAfter.clear();});
    }
    private static void commands(RegisterCommandsEvent event){
        if (!installed()) return;
        event.getDispatcher().register(Commands.literal("ab").then(Commands.literal("me")
            .then(Commands.literal("room").executes(ctx->{
                var player=ctx.getSource().getPlayerOrException();var record=BagWorldDataManager.get().getRecordByDimension(player.level().dimension().location());
                if(!installed()||record==null||!record.getOwnerId().equals(player.getUUID())||player.isSpectator())return say(player,"Stand inside your own bag with AE2 installed.");
                var chunk=player.chunkPosition();if(!BagUnlockedChunksData.forLevel(player.serverLevel()).isUnlocked(chunk.x,chunk.z))return say(player,"Room is locked.");
                var tags=com.adventurersbag.rooms.BagRoomTags.get(player.serverLevel());
                String changed=tags.change(chunk.x,chunk.z,com.adventurersbag.rooms.BagRoomTags.Role.AE2,true,player.hasPermissions(2));
                if(!changed.equals("Room tag saved."))return say(player,changed);
                MeLinks.get(player.serverLevel()).replaceRoom(chunk.x,chunk.z);return say(player,"AE2/Treasure tags set. Active interfaces will be discovered automatically.");
            }))
            .then(Commands.literal("link").executes(ctx->{
                var player=ctx.getSource().getPlayerOrException();var record=BagWorldDataManager.get().getRecordByDimension(player.level().dimension().location());
                if(record==null)return say(player,"Stand in your bag's AE2 room.");
                if(!installed()||!record.getOwnerId().equals(player.getUUID())||player.isSpectator())return say(player,"Only the bag owner can link its ME Network.");
                var hit=player.pick(5,0,false);
                if(!(hit instanceof BlockHitResult block)||hit.getType()!=HitResult.Type.BLOCK)return say(player,"Look at an ME Interface within five blocks.");
                var data=MeLinks.get(player.serverLevel());var pos=block.getBlockPos();
                if(!data.room(pos.getX()>>4,pos.getZ()>>4)||!BagUnlockedChunksData.forLevel(player.serverLevel()).isUnlocked(pos.getX()>>4,pos.getZ()>>4))return say(player,"Interface must be in a dedicated, unlocked AE2 room.");
                var permission=new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock(player,InteractionHand.MAIN_HAND,pos,block);
                if(NeoForge.EVENT_BUS.post(permission).isCanceled())return say(player,"Interface access denied.");
                int chosen=-2;
                for(int side=-1;side<6;side++){
                    if(side>=0&&side!=block.getDirection().get3DDataValue())continue;
                    var network=Ae2Adapter.at(player.serverLevel(),pos,side,player);
                    if(network!=null&&hasStorage(network,player)){chosen=side;break;}
                }
                if(chosen==-2)return say(player,"No active interface with valid item storage on that face.");
                data.link(pos,chosen);return say(player,"ME Network linked to this interface.");
            }))
            .then(Commands.literal("unlink").executes(ctx->{
                var player=ctx.getSource().getPlayerOrException();var record=BagWorldDataManager.get().getRecordByDimension(player.level().dimension().location());
                if(record==null||!record.getOwnerId().equals(player.getUUID()))return say(player,"Stand in your own bag.");
                MeLinks.get(player.serverLevel()).unlink();return say(player,"Cached interface cleared. Automatic discovery will find a valid interface in the AE2 room. Bag and recovery items are unchanged.");
            }))));
    }
    private static int say(ServerPlayer player,String text){player.sendSystemMessage(net.minecraft.network.chat.Component.literal(text));return 1;}
    private static void collectCarried(ServerPlayer player,net.minecraft.world.item.ItemStack stack,Set<UUID> result){
        var db=BagWorldDataManager.get();var id=com.adventurersbag.item.BagItem.getBagId(stack);
        if(id!=null&&com.adventurersbag.item.BagItem.isCurrent(stack,db)&&db.getRecord(id).getOwnerId().equals(player.getUUID()))result.add(id);
    }
    private static void tick(ServerTickEvent.Post event){
        if(!installed()||event.getServer().getTickCount()%20!=0)return;
        var db=BagWorldDataManager.getIfInitialized();if(db==null)return;
        if(event.getServer().getTickCount()%100==0){
            for(var player:event.getServer().getPlayerList().getPlayers()){
                if(player.isSpectator())continue;
                Set<UUID> carried=new HashSet<>();
                for(int i=0;i<player.getInventory().getContainerSize();i++)collectCarried(player,player.getInventory().getItem(i),carried);
                var curios=CuriosRepair.inventory(player);
                if(curios!=null)for(int i=0;i<curios.getSlots();i++)collectCarried(player,curios.getStackInSlot(i),carried);
                collectCarried(player,com.adventurersbag.equipment.ShoulderBag.get(player),carried);
                for(var bag:carried)linkedNetwork(player,bag);
            }
        }
    }
}
