package com.adventurersbag.network;

import com.adventurersbag.menu.BagMakerMenu;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class BagBackupPackets {
    private BagBackupPackets() {}
    public static final int PART = 16384;
    public static final long LIMIT = 512L * 1024 * 1024;

    public record Frame(int menu, int operation, String name, long size, long offset, byte[] bytes)
            implements CustomPacketPayload {
        static final Type<Frame> UP = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag", "backup_up"));
        static final Type<Frame> DOWN = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag", "backup_down"));
        static StreamCodec<RegistryFriendlyByteBuf, Frame> codec() {
            return StreamCodec.of((b,f) -> {
                b.writeVarInt(f.menu); b.writeVarInt(f.operation); b.writeUtf(f.name, 128);
                b.writeLong(f.size); b.writeLong(f.offset); b.writeByteArray(f.bytes);
            }, b -> {
                int menu = b.readVarInt(), operation = b.readVarInt();
                return new Frame(menu, operation, b.readUtf(128), b.readLong(),
                        b.readLong(), b.readByteArray(PART));
            });
        }
        @Override public Type<Frame> type() { return operation < 0 ? DOWN : UP; }
    }

    public static void register(PayloadRegistrar registrar) {
        registrar.playToServer(Frame.UP, Frame.codec(), (frame, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player && player.containerMenu instanceof BagMakerMenu menu
                    && menu.containerId == frame.menu() && menu.stillValid(player)) menu.backupFrame(player, frame);
        }));
        registrar.playToClient(Frame.DOWN, Frame.codec(), (frame, context) -> context.enqueueWork(() ->
                com.adventurersbag.client.ClientBagBackups.receive(frame)));
    }
}
