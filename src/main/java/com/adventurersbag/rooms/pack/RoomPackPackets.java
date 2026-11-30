package com.adventurersbag.rooms.pack;

import com.google.gson.JsonParser;
import java.util.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class RoomPackPackets {
    private RoomPackPackets(){}
    public record Catalog(List<RoomDefinition> rooms,boolean builtins,List<String> disabled) implements CustomPacketPayload {
        public static final Type<Catalog> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag","room_catalog"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Catalog> CODEC=StreamCodec.of((b,p)->{
            b.writeBoolean(p.builtins);b.writeVarInt(p.rooms.size());
            for(var d:p.rooms){b.writeResourceLocation(d.id());b.writeUtf(d.json().toString(),8192);}
            b.writeVarInt(p.disabled.size());for(String id:p.disabled)b.writeUtf(id,256);
        },b->{
            boolean builtins=b.readBoolean();int count=b.readVarInt();
            if(count<0||count>com.adventurersbag.menu.BagRoomCatalog.MAX_ENTRIES-com.adventurersbag.menu.BagRoomCatalog.BUILTIN_COUNT)throw new IllegalArgumentException("Invalid catalog length");
            var rooms=new ArrayList<RoomDefinition>();
            for(int i=0;i<count;i++)rooms.add(RoomDefinition.parse(b.readResourceLocation(),JsonParser.parseString(b.readUtf(8192)).getAsJsonObject()));
            int hidden=b.readVarInt();if(hidden<0||hidden>256)throw new IllegalArgumentException("Invalid hidden-room count");
            var disabled=new ArrayList<String>();for(int i=0;i<hidden;i++)disabled.add(b.readUtf(256));
            return new Catalog(List.copyOf(rooms),builtins,List.copyOf(disabled));
        });
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    public static void send(ServerPlayer player,Collection<RoomDefinition> rooms,boolean builtins,Collection<? extends String> hidden){
        PacketDistributor.sendToPlayer(player,new Catalog(List.copyOf(rooms),builtins,List.copyOf(hidden)));
    }
    public static void register(PayloadRegistrar registrar){
        registrar.playToClient(Catalog.TYPE,Catalog.CODEC,(packet,context)->context.enqueueWork(()->RoomPacks.install(packet.rooms,packet.builtins,packet.disabled)));
    }
}
