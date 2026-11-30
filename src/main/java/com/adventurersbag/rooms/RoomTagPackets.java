package com.adventurersbag.rooms;

import com.adventurersbag.compat.*;
import com.adventurersbag.dimension.BagUnlockedChunksData;
import com.adventurersbag.menu.ReadOnlyBagMenu;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import java.util.UUID;

public final class RoomTagPackets {
    private RoomTagPackets(){}
    public record Action(int menu,int role) implements CustomPacketPayload {
        public static final Type<Action> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag","room_tag"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Action> CODEC=StreamCodec.of((b,v)->{b.writeVarInt(v.menu);b.writeVarInt(v.role);},b->new Action(b.readVarInt(),b.readVarInt()));
        public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    public record State(int menu,int x,int z,int flags,String message) implements CustomPacketPayload {
        public static final Type<State> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag","room_tags"));
        public static final StreamCodec<RegistryFriendlyByteBuf,State> CODEC=StreamCodec.of((b,v)->{b.writeVarInt(v.menu);b.writeInt(v.x);b.writeInt(v.z);b.writeVarInt(v.flags);b.writeUtf(v.message,512);},b->new State(b.readVarInt(),b.readInt(),b.readInt(),b.readVarInt(),b.readUtf(512)));
        public Type<? extends CustomPacketPayload> type(){return TYPE;}
        public boolean matches(int menu,int x,int z){return this.menu==menu&&this.x==x&&this.z==z;}
    }
    private static State current=new State(-1,0,0,0,"");
    public static boolean matches(int menu,int x,int z){return current.matches(menu,x,z);}
    public static int flags(int menu,int x,int z){return matches(menu,x,z)?current.flags:0;}
    public static String message(int menu,int x,int z){return matches(menu,x,z)?current.message:"Loading room tags...";}
    public static void send(ServerPlayer player,UUID bag,int x,int z,String message){var level=MeService.level(player,bag);if(level!=null)PacketDistributor.sendToPlayer(player,new State(player.containerMenu.containerId,x,z,BagRoomTags.get(level).flags(x,z),message));}
    public static void register(PayloadRegistrar registrar){
        registrar.playToClient(State.TYPE,State.CODEC,(p,ctx)->ctx.enqueueWork(()->{if(ctx.player().containerMenu.containerId==p.menu)current=p;}));
        registrar.playToServer(Action.TYPE,Action.CODEC,(p,ctx)->{
            if(!(ctx.player() instanceof ServerPlayer player)||!(player.containerMenu instanceof ReadOnlyBagMenu menu)||menu.containerId!=p.menu||!menu.stillValid(player)||player.isSpectator()||p.role<0||p.role>4||p.role==3)return;
            var level=MeService.level(player,menu.getBagId());if(level==null)return;
            if(p.role==4){send(player,menu.getBagId(),menu.getSelectedRoomX(),menu.getSelectedRoomZ(),MeService.installed() ? "AE2 rooms are also Treasure Rooms and receive storage first." : "Tag rooms to mark your bedroom and treasure storage.");return;}
            int x=menu.getSelectedRoomX(),z=menu.getSelectedRoomZ();
            if(!BagUnlockedChunksData.forLevel(level).isUnlocked(x,z))return;
            var tags=BagRoomTags.get(level);var role=BagRoomTags.Role.values()[p.role];boolean enable=!tags.has(x,z,role);
            if(role==BagRoomTags.Role.AE2&&!MeService.installed())return;
            String message=tags.change(x,z,role,enable,player.hasPermissions(2));
            if(message.equals("Room tag saved.")&&role==BagRoomTags.Role.AE2){
                if(enable)MeLinks.get(level).replaceRoom(x,z);else MeLinks.get(level).clearRooms();
            }
            send(player,menu.getBagId(),x,z,message);menu.refreshRoomDirectory(player);
        });
    }
}
