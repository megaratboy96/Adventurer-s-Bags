package com.adventurersbag.treasure;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class StructureMovePackets {
    private StructureMovePackets() {}
    public static final int REVIEW_LEAVE_PLANTS = 4;
    public static Consumer<Reply> receive = ignored -> {};
    public static Consumer<Landing> receiveLanding = ignored -> {};
    public static Consumer<Placement> receivePlacement = ignored -> {};

    /** Snapshot of one receiving layer; contains no inventories or block-entity data. */
    public record Placement(String bagName, String roomName, int size, int chunkX, int chunkZ,
                            BlockPos suggested, int[] heights, int[] floorStates, int[] validAnchors) implements CustomPacketPayload {
        public static final Type<Placement> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag", "pile_placement"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Placement> CODEC = StreamCodec.of((b, p) -> {
            b.writeUtf(p.bagName, 256); b.writeUtf(p.roomName, 256); b.writeVarInt(p.size);
            b.writeInt(p.chunkX); b.writeInt(p.chunkZ); b.writeBlockPos(p.suggested);
            b.writeVarIntArray(p.heights); b.writeVarIntArray(p.floorStates); b.writeVarIntArray(p.validAnchors);
        }, b -> new Placement(b.readUtf(256), b.readUtf(256), b.readVarInt(), b.readInt(), b.readInt(),
                b.readBlockPos(), b.readVarIntArray(4096), b.readVarIntArray(256), b.readVarIntArray(256)));
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record ChoosePlacement(boolean confirm, BlockPos position, boolean dropUnsupported) implements CustomPacketPayload {
        public static final Type<ChoosePlacement> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag", "choose_pile_placement"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ChoosePlacement> CODEC = StreamCodec.of((b, p) -> {
            b.writeBoolean(p.confirm); b.writeBlockPos(p.position); b.writeBoolean(p.dropUnsupported);
        }, b -> new ChoosePlacement(b.readBoolean(), b.readBlockPos(), b.readBoolean()));
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Landing(ResourceLocation dimension, BlockPos position, int size) implements CustomPacketPayload {
        public static final Type<Landing> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag", "pile_landing"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Landing> CODEC = StreamCodec.of((b, p) -> {
            b.writeResourceLocation(p.dimension); b.writeBlockPos(p.position); b.writeVarInt(p.size);
        }, b -> new Landing(b.readResourceLocation(), b.readBlockPos(), b.readVarInt()));
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Request(int action, BlockPos origin, int size, UUID bag, int roomX, int roomZ) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag", "pile_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.of((b, p) -> {
            b.writeVarInt(p.action); b.writeBlockPos(p.origin); b.writeVarInt(p.size);
            b.writeUUID(p.bag); b.writeInt(p.roomX); b.writeInt(p.roomZ);
        }, b -> new Request(b.readVarInt(), b.readBlockPos(), b.readVarInt(), b.readUUID(), b.readInt(), b.readInt()));
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Reply(int stage, String message, List<TreasureTransport.Destination> rooms, int maximumSize) implements CustomPacketPayload {
        public static final Type<Reply> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag", "pile_reply"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Reply> CODEC = StreamCodec.of((b, p) -> {
            b.writeVarInt(p.stage); b.writeUtf(p.message, 32767); b.writeVarInt(p.maximumSize);
            TreasurePackets.Options.CODEC.encode(b, new TreasurePackets.Options(0, p.rooms));
        }, b -> {
            int stage=b.readVarInt();String message=b.readUtf(32767);int maximum=b.readVarInt();
            return new Reply(stage,message,TreasurePackets.Options.CODEC.decode(b).destinations(),maximum);
        });
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    static void reply(ServerPlayer player, int stage, String message, List<TreasureTransport.Destination> rooms) {
        PacketDistributor.sendToPlayer(player, new Reply(stage, message, rooms, 5));
    }

    public static void register(PayloadRegistrar registrar) {
        registrar.playToClient(Placement.TYPE, Placement.CODEC, (packet, context) ->
                context.enqueueWork(() -> receivePlacement.accept(packet)));
        registrar.playToServer(ChoosePlacement.TYPE, ChoosePlacement.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player)
                context.enqueueWork(() -> StructureMoveTransport.choosePlacement(player, packet));
        });
        registrar.playToClient(Landing.TYPE, Landing.CODEC, (packet, context) ->
                context.enqueueWork(() -> receiveLanding.accept(packet)));
        registrar.playToServer(Request.TYPE, Request.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player)
                context.enqueueWork(() -> StructureMoveTransport.request(player, packet));
        });
        registrar.playToClient(Reply.TYPE, Reply.CODEC, (packet, context) ->
                context.enqueueWork(() -> receive.accept(packet)));
    }
}
