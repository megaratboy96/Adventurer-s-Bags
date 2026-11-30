package com.adventurersbag.compat;

import com.adventurersbag.menu.ReadOnlyBagMenu;
import com.adventurersbag.menu.ReadOnlyBagPage;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import com.adventurersbag.menu.BagPageLayout;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import java.util.*;

public final class MePackets {
    private MePackets(){}
    public record Action(int menu,int action,int value) implements CustomPacketPayload {
        public static final Type<Action> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag","me_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Action> CODEC=StreamCodec.of((b,v)->{b.writeVarInt(v.menu);b.writeVarInt(v.action);b.writeVarInt(v.value);},b->new Action(b.readVarInt(),b.readVarInt(),b.readVarInt()));
        public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    public record State(int menu, String status, boolean network, List<Long> counts, List<ItemStack> previews)
            implements CustomPacketPayload {
        private static final int SLOT_COUNT = BagPageLayout.SLOTS_PER_PAGE;
        public static final Type<State> TYPE = new Type<>(ResourceLocation.parse("adventurersbag:me_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = StreamCodec.of(
                (buffer, state) -> {
                    buffer.writeVarInt(state.menu);
                    buffer.writeUtf(state.status, 512);
                    buffer.writeBoolean(state.network);
                    if (state.network) {
                        for (int i = 0; i < SLOT_COUNT; i++) {
                            buffer.writeVarLong(state.counts.get(i));
                            ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, state.previews.get(i));
                        }
                    }
                }, buffer -> {
                    int menu = buffer.readVarInt();
                    String status = buffer.readUtf(512);
                    if (!buffer.readBoolean()) return new State(menu, status, false, List.of(), List.of());
                    List<Long> counts = new ArrayList<>(SLOT_COUNT);
                    List<ItemStack> previews = new ArrayList<>(SLOT_COUNT);
                    for (int i = 0; i < SLOT_COUNT; i++) {
                        counts.add(Math.max(0, buffer.readVarLong()));
                        previews.add(ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer));
                    }
                    return new State(menu, status, true, List.copyOf(counts), List.copyOf(previews));
                });
        public long matchingCount(int slot, ItemStack displayed) {
            if (!network || slot < 0 || slot >= counts.size() || displayed.isEmpty()) return 0;
            return ItemStack.isSameItemSameComponents(previews.get(slot), displayed) ? counts.get(slot) : 0;
        }
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
    public record ImportRequest(int menu, int slot, int token, long amount, boolean singleSlot) implements CustomPacketPayload {
        public static final Type<ImportRequest> TYPE = new Type<>(ResourceLocation.parse("adventurersbag:me_import"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ImportRequest> CODEC = StreamCodec.of(
                (b, v) -> { b.writeVarInt(v.menu); b.writeVarInt(v.slot); b.writeVarInt(v.token); b.writeVarLong(v.amount); b.writeBoolean(v.singleSlot); },
                b -> new ImportRequest(b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readVarLong(), b.readBoolean()));
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record ImportQuote(int menu, int token, net.minecraft.world.item.ItemStack item,
                              long available, long capacity, long maximum, long slotCapacity, long moved, String status)
            implements CustomPacketPayload {
        public static final Type<ImportQuote> TYPE = new Type<>(ResourceLocation.parse("adventurersbag:me_import_quote"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ImportQuote> CODEC = StreamCodec.of(
                (b, v) -> {
                    b.writeVarInt(v.menu); b.writeVarInt(v.token);
                    net.minecraft.world.item.ItemStack.OPTIONAL_STREAM_CODEC.encode(b, v.item);
                    b.writeVarLong(v.available); b.writeVarLong(v.capacity); b.writeVarLong(v.maximum);
                    b.writeVarLong(v.slotCapacity); b.writeVarLong(v.moved); b.writeUtf(v.status, 128);
                },
                b -> new ImportQuote(b.readVarInt(), b.readVarInt(),
                        net.minecraft.world.item.ItemStack.OPTIONAL_STREAM_CODEC.decode(b), b.readVarLong(), b.readVarLong(),
                        b.readVarLong(), b.readVarLong(), b.readVarLong(), b.readUtf(128)));
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    private static State current=new State(-1, "", false, List.of(), List.of());
    public static String status(int menu){return current.menu==menu?current.status:"ME Network";}
    public static long count(int menu, int slot, ItemStack displayed) {
        return current.menu == menu ? current.matchingCount(slot, displayed) : 0;
    }
    public static void register(PayloadRegistrar registrar){
        registrar.playToServer(Action.TYPE,Action.CODEC,(packet,ctx)->{
            if(!(ctx.player() instanceof ServerPlayer player)||!(player.containerMenu instanceof ReadOnlyBagMenu menu)||menu.containerId!=packet.menu||!menu.stillValid(player))return;
            if(packet.action==0)menu.clickMenuButton(player,ReadOnlyBagMenu.LINK_ME);
            else if(packet.action==1)menu.clickMenuButton(player,ReadOnlyBagMenu.UNLINK_ME);
            else if(packet.action==2)menu.clickMenuButton(player,ReadOnlyBagMenu.RECOVERY_ME);
            else if(packet.action==3)menu.scrollMeTo(player,packet.value);
        });
        registrar.playToServer(ImportRequest.TYPE, ImportRequest.CODEC, (packet, ctx) -> {
            if (!(ctx.player() instanceof ServerPlayer player)
                    || !(player.containerMenu instanceof ReadOnlyBagMenu menu) || menu.containerId != packet.menu) return;
            if (packet.amount == 0) menu.quoteMeImport(player, packet.slot);
            else if (packet.amount > 0) menu.confirmMeImport(player, packet.token, packet.amount, packet.singleSlot);
        });
        registrar.playToClient(ImportQuote.TYPE, ImportQuote.CODEC,
                (packet, ctx) -> ctx.enqueueWork(() -> com.adventurersbag.client.MeImportScreen.receive(packet)));
        registrar.playToClient(State.TYPE, State.CODEC, (packet, ctx) -> ctx.enqueueWork(() -> {
            var menu = ctx.player().containerMenu;
            if (menu.containerId != packet.menu) return;
            current = packet;
            if (menu instanceof ReadOnlyBagMenu bag) bag.applyMePreview(packet);
        }));
    }
    public static void sendState(ServerPlayer player,net.minecraft.world.inventory.AbstractContainerMenu menu,ReadOnlyBagPage page){
        boolean hasRoom = MeService.hasRoom(player, page.getBagId());
        boolean online = hasRoom && MeService.linkedNetwork(player, page.getBagId()) != null;
        String status = !hasRoom ? "Recovery / Overflow"
                : online ? "Online" : "Offline: check the ME interface, power, channels, and item storage";
        List<Long> counts = new ArrayList<>();
        List<ItemStack> previews = new ArrayList<>();
        if (page.isNetworkMode()) {
            for (int i = 0; i < BagPageLayout.SLOTS_PER_PAGE; i++) {
                int logical = page.logicalSlot(i);
                counts.add(page.network().count(logical));
                previews.add(page.network().preview(logical));
            }
        }
        PacketDistributor.sendToPlayer(player, new State(menu.containerId, status, page.isNetworkMode(),
                List.copyOf(counts), List.copyOf(previews)));
    }
}
