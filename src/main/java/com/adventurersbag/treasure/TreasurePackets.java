package com.adventurersbag.treasure;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public final class TreasurePackets {
    private TreasurePackets() { }
    /** Installed by the physical client; dedicated servers never load UI classes. */
    public static Consumer<Availability> showAvailability = ignored -> { };
    public static Consumer<Options> showOptions = ignored -> { };
    public static Consumer<String> showResult = ignored -> { };
    public record Availability(int menuId, boolean supported) implements CustomPacketPayload {
        public static final Type<Availability> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag","treasure_availability"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Availability> CODEC = StreamCodec.of((b,v)->{b.writeVarInt(v.menuId);b.writeBoolean(v.supported);},b->new Availability(b.readVarInt(),b.readBoolean()));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
    public record Request(int menuId) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag","treasure_options_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC = StreamCodec.of((b,v)->b.writeVarInt(v.menuId), b->new Request(b.readVarInt()));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
    public record QuickTransfer(int menuId, int sourceSlot) implements CustomPacketPayload {
        public static final Type<QuickTransfer> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag","treasure_quick_transfer"));
        public static final StreamCodec<RegistryFriendlyByteBuf,QuickTransfer> CODEC=StreamCodec.of((b,v)->{ b.writeVarInt(v.menuId); b.writeVarInt(v.sourceSlot); },
                b->new QuickTransfer(b.readVarInt(), b.readVarInt()));
        public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    public record TransferFluids(int menuId) implements CustomPacketPayload {
        public static final Type<TransferFluids> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag", "treasure_transfer_fluids"));
        public static final StreamCodec<RegistryFriendlyByteBuf, TransferFluids> CODEC = StreamCodec.of(
                (buffer, packet) -> buffer.writeVarInt(packet.menuId), buffer -> new TransferFluids(buffer.readVarInt()));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
    public record Options(int menuId, List<TreasureTransport.Destination> destinations) implements CustomPacketPayload {
        public static final Type<Options> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag","treasure_options"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Options> CODEC = StreamCodec.of((b,v)->{
            b.writeVarInt(v.menuId); b.writeVarInt(v.destinations.size());
            for (var d:v.destinations) { b.writeVarInt(d.slot()); b.writeUUID(d.bag()); b.writeInt(d.x()); b.writeInt(d.z()); b.writeUtf(d.label(),160); }
        }, b->{
            int menu=b.readVarInt(), count=b.readVarInt();
            if (count<0 || count>256) throw new IllegalArgumentException("Invalid destination count");
            List<TreasureTransport.Destination> list=new ArrayList<>();
            for(int i=0;i<count;i++) list.add(new TreasureTransport.Destination(b.readVarInt(), b.readUUID(), b.readInt(), b.readInt(), b.readUtf(160)));
            return new Options(menu,List.copyOf(list));
        });
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
    public record Transfer(int menuId, int slot, java.util.UUID bag, int x, int z, int mode) implements CustomPacketPayload {
        public static final Type<Transfer> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag","treasure_transfer"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Transfer> CODEC = StreamCodec.of((b,v)->{
            b.writeVarInt(v.menuId); b.writeVarInt(v.slot); b.writeUUID(v.bag); b.writeInt(v.x); b.writeInt(v.z); b.writeVarInt(v.mode);
        },b->new Transfer(b.readVarInt(),b.readVarInt(),b.readUUID(),b.readInt(),b.readInt(),b.readVarInt()));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
    public record Result(int menuId, String message) implements CustomPacketPayload {
        public static final Type<Result> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag","treasure_result"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Result> CODEC = StreamCodec.of((b,v)->{b.writeVarInt(v.menuId);b.writeUtf(v.message,2048);},b->new Result(b.readVarInt(),b.readUtf(2048)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
    public static void register(PayloadRegistrar registrar) {
        StructureMovePackets.register(registrar);
        registrar.playToServer(TransferFluids.TYPE, TransferFluids.CODEC, (packet, context) -> {
            if (!TreasureConfig.allowsTreasureTransfers() || !(context.player() instanceof ServerPlayer player)) return;
            context.enqueueWork(() -> {
                String message;
                try {
                    message = TreasureFluidTransfer.transfer(player, packet.menuId);
                } catch (RuntimeException failure) {
                    com.adventurersbag.AdventurersBagMod.LOGGER.error("Treasure fluid transfer failed for {}", player.getUUID(), failure);
                    message = "Fluid transfer stopped due to a storage error.";
                }
                player.displayClientMessage(net.minecraft.network.chat.Component.literal(message), true);
            });
        });
        registrar.playToServer(QuickTransfer.TYPE,QuickTransfer.CODEC,(packet,ctx)->{
            if (!TreasureConfig.allowsTreasureTransfers()) return;
            if(!(ctx.player() instanceof ServerPlayer player))return;
            String message=TreasureTransport.quickTransfer(player,packet.menuId,packet.sourceSlot);
            PacketDistributor.sendToPlayer(player,new Result(packet.menuId,message));
            player.displayClientMessage(net.minecraft.network.chat.Component.literal(message),true);
        });
        registrar.playToClient(Availability.TYPE,Availability.CODEC,(packet,ctx)->ctx.enqueueWork(()->showAvailability.accept(packet)));
        registrar.playToServer(Request.TYPE,Request.CODEC,(packet,ctx)->{
            if (!TreasureConfig.allowsTreasureTransfers()) return;
            if (!(ctx.player() instanceof ServerPlayer player) || packet.menuId != player.containerMenu.containerId || !TreasureTransport.supportedMenu(player)) return;
            PacketDistributor.sendToPlayer(player,new Options(packet.menuId,TreasureTransport.options(player)));
        });
        registrar.playToClient(Options.TYPE,Options.CODEC,(packet,ctx)->ctx.enqueueWork(()->showOptions.accept(packet)));
        registrar.playToServer(Transfer.TYPE,Transfer.CODEC,(packet,ctx)->{
            if (!TreasureConfig.allowsTreasureTransfers()) return;
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            String result=TreasureTransport.transfer(player,new TreasureTransport.Destination(packet.slot,packet.bag,packet.x,packet.z,""),packet.menuId,packet.mode);
            PacketDistributor.sendToPlayer(player,new Result(packet.menuId,result));
        });
        registrar.playToClient(Result.TYPE,Result.CODEC,(packet,ctx)->ctx.enqueueWork(()->{
            if (ctx.player().containerMenu.containerId == packet.menuId) showResult.accept(packet.message);
        }));
    }
}
