package com.adventurersbag.network;

import com.adventurersbag.data.BagExtrasData;
import com.adventurersbag.data.BagWorldDataManager;
import com.adventurersbag.item.BagItem;
import com.adventurersbag.menu.ReadOnlyBagMenu;
import com.adventurersbag.dimension.BagUnlockedChunksData;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.UUID;
import java.util.List;
import java.util.ArrayList;

/** Small, server-validated UI messages; never accept bag UUIDs as client authority. */
public final class BagUiPackets {
    private BagUiPackets() { }

    public record ShopBag(String name, int color, int rooms, boolean setup) {}
    public record ShopBags(int menu, List<ShopBag> bags) implements CustomPacketPayload {
        public static final Type<ShopBags> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag", "shop_bags"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ShopBags> CODEC = StreamCodec.of(
                (buf, value) -> {
                    buf.writeVarInt(value.menu);
                    buf.writeCollection(value.bags, (out, bag) -> {
                        out.writeUtf(bag.name);
                        out.writeInt(bag.color);
                        out.writeVarInt(bag.rooms);
                        out.writeBoolean(bag.setup);
                    });
                },
                buf -> new ShopBags(buf.readVarInt(), buf.readList(in ->
                        new ShopBag(in.readUtf(), in.readInt(), in.readVarInt(), in.readBoolean()))));
        @Override public Type<ShopBags> type() { return TYPE; }
    }

    public record BuildNamedRoom(int menu, boolean custom, String name) implements CustomPacketPayload {
        static final Type<BuildNamedRoom> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag", "build_named_room"));
        static final StreamCodec<RegistryFriendlyByteBuf, BuildNamedRoom> CODEC = StreamCodec.of(
                (buf, value) -> { buf.writeVarInt(value.menu); buf.writeBoolean(value.custom); buf.writeUtf(value.name, 32); },
                buf -> new BuildNamedRoom(buf.readVarInt(), buf.readBoolean(), buf.readUtf(32)));
        @Override public Type<BuildNamedRoom> type() { return TYPE; }
    }

    public record Rename(int target, String name) implements CustomPacketPayload {
        public static final int BAG = 0, ROOM = 1;
        public static final Type<Rename> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag","rename"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Rename> CODEC = StreamCodec.of(
                (b,v)->{b.writeVarInt(v.target);b.writeUtf(v.name,64);},
                b->new Rename(b.readVarInt(),b.readUtf(64)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
    public record Names(int menu, UUID id, String bag, String room) implements CustomPacketPayload {
        public static final Type<Names> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag","names"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Names> CODEC = StreamCodec.of(
                (b,v)->{b.writeVarInt(v.menu);b.writeUUID(v.id);b.writeUtf(v.bag,64);b.writeUtf(v.room,64);},
                b->new Names(b.readVarInt(),b.readUUID(),b.readUtf(64),b.readUtf(64)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
    /** Room index travels as a VarInt; vanilla container-button IDs are byte-sized. */
    public record RoomAction(int index, boolean enter) implements CustomPacketPayload {
        public static final Type<RoomAction> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag","room_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf,RoomAction> CODEC=StreamCodec.of(
                (b,v)->{b.writeVarInt(v.index);b.writeBoolean(v.enter);},
                b->new RoomAction(b.readVarInt(),b.readBoolean()));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
    public record FavoriteRoom(int menu,int x,int z,boolean enter) implements CustomPacketPayload {
        public static final Type<FavoriteRoom> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag","favorite_room"));
        public static final StreamCodec<RegistryFriendlyByteBuf,FavoriteRoom> CODEC=StreamCodec.of((b,v)->{b.writeVarInt(v.menu);b.writeInt(v.x);b.writeInt(v.z);b.writeBoolean(v.enter);},b->new FavoriteRoom(b.readVarInt(),b.readInt(),b.readInt(),b.readBoolean()));
        public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    /** Directory is informational only. The server revalidates the chosen room index. */
    public record RoomEntry(int x, int z, String name, int favoriteOrder, ResourceLocation icon) {
        public RoomEntry(int x,int z,String name) { this(x,z,name,-1,ResourceLocation.withDefaultNamespace("oak_door")); }
        public RoomEntry(int x,int z,String name,int order) { this(x,z,name,order,ResourceLocation.withDefaultNamespace("oak_door")); }
    }
    public record RoomDirectory(List<RoomEntry> entries) implements CustomPacketPayload {
        public static final Type<RoomDirectory> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag","room_directory"));
        public static final StreamCodec<RegistryFriendlyByteBuf,RoomDirectory> CODEC = StreamCodec.of(
                (b,v)->{
                    b.writeVarInt(v.entries.size());
                    for (RoomEntry e:v.entries) { b.writeInt(e.x); b.writeInt(e.z); b.writeUtf(e.name,64);b.writeVarInt(e.favoriteOrder); b.writeResourceLocation(e.icon); }
                },
                b->{
                    int count=b.readVarInt();
                    if (count<0 || count>1024) throw new IllegalArgumentException("Invalid room list size");
                    List<RoomEntry> entries=new ArrayList<>(count);
                    for(int i=0;i<count;i++) entries.add(new RoomEntry(b.readInt(),b.readInt(),b.readUtf(64),b.readVarInt(),b.readResourceLocation()));
                    return new RoomDirectory(List.copyOf(entries));
                });
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
    /** Search and sort requests are validated against the currently open server menu. */
    public record InventoryView(String search, int sort) implements CustomPacketPayload {
        public static final Type<InventoryView> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag","inventory_view"));
        public static final StreamCodec<RegistryFriendlyByteBuf,InventoryView> CODEC = StreamCodec.of(
                (b,v)->{ b.writeUtf(v.search,48); b.writeVarInt(v.sort); },
                b->new InventoryView(b.readUtf(48),b.readVarInt()));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
    public record TransferStatus(int menu, String message) implements CustomPacketPayload {
        public static final Type<TransferStatus> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag", "transfer_status"));
        public static final StreamCodec<RegistryFriendlyByteBuf, TransferStatus> CODEC = StreamCodec.of(
                (b, value) -> { b.writeVarInt(value.menu); b.writeUtf(value.message, 160); },
                b -> new TransferStatus(b.readVarInt(), b.readUtf(160)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public static void sendTransferStatus(ServerPlayer player, String message) {
        PacketDistributor.sendToPlayer(player, new TransferStatus(player.containerMenu.containerId, message.length() > 160 ? message.substring(0, 160) : message));
    }

    public record ErrorNotice(String message) implements CustomPacketPayload {
        public static final Type<ErrorNotice> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag","error_notice"));
        public static final StreamCodec<RegistryFriendlyByteBuf,ErrorNotice> CODEC = StreamCodec.of(
                (b,v)->b.writeUtf(v.message,2048),b->new ErrorNotice(b.readUtf(2048)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Server-issued emergency prompt, shown only after a failed ordinary doorway exit. */
    public record EmergencyOptions(String dimensionLabel) implements CustomPacketPayload {
        public static final Type<EmergencyOptions> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag", "emergency_options"));
        public static final StreamCodec<RegistryFriendlyByteBuf, EmergencyOptions> CODEC = StreamCodec.of(
                (b, v) -> b.writeUtf(v.dimensionLabel, 40), b -> new EmergencyOptions(b.readUtf(40)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
    /** User selection. No coordinates or dimension identifiers are trusted from the client. */
    public record EmergencyChoice(int option) implements CustomPacketPayload {
        public static final Type<EmergencyChoice> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag", "emergency_choice"));
        public static final StreamCodec<RegistryFriendlyByteBuf, EmergencyChoice> CODEC = StreamCodec.of(
                (b, v) -> b.writeVarInt(v.option), b -> new EmergencyChoice(b.readVarInt()));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public static final class ClientState {
        private static ShopBags shopBags;
        public static List<ShopBag> shopBags(int menu) {
            return shopBags != null && shopBags.menu == menu ? shopBags.bags : List.of();
        }
        private static int namedMenu = -1;
        private static UUID namedBag;
        public static boolean isOpenBag(int menu, UUID id) {
            return id != null && namedMenu == menu && id.equals(namedBag);
        }
        private static String bag = "";
        private static String room = "";
        private static TransferStatus transferStatus;
        private static long transferExpires;
        public static String transferStatus(int menu) {
            return transferStatus != null && transferStatus.menu == menu && System.nanoTime() < transferExpires
                    ? transferStatus.message : "";
        }
        private static String error = "";
        private static boolean emergencyOptions;
        private static String emergencyDimensionLabel = "";
        public static String emergencyDimensionLabel() { return emergencyDimensionLabel; }
        public static boolean emergencyOptions() { return emergencyOptions; }
        public static void dismissEmergency() { emergencyOptions = false; }
        private static List<RoomEntry> rooms = List.of();
        public static String bag() { return bag; }
        public static String room() { return room; }
        public static String error() { return error; }
        public static List<RoomEntry> rooms() { return rooms; }
        public static void dismissError() { error=""; }
        public static void showLocalError(String message) { error = message; }
        private static void emergencyOptions(EmergencyOptions packet, IPayloadContext context) {
            context.enqueueWork(() -> { emergencyDimensionLabel = packet.dimensionLabel(); emergencyOptions = true; });
        }
        private static void names(Names packet,IPayloadContext context) {
            context.enqueueWork(()->{namedMenu=packet.menu;namedBag=packet.id;bag=packet.bag;room=packet.room;});
        }
        private static void roomDirectory(RoomDirectory packet,IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player().containerMenu instanceof com.adventurersbag.menu.BagExpansionPlannerMenu planner)
                    planner.setPlannerRoomNames(packet.entries);
                else rooms = packet.entries;
            });
        }
        private static void error(ErrorNotice packet,IPayloadContext context) {
            context.enqueueWork(()->error=packet.message);
        }
    }

    public static void register(PayloadRegistrar registrar) {
        com.adventurersbag.equipment.ShoulderBag.register(registrar);
        com.adventurersbag.treasure.TreasurePackets.register(registrar);
        com.adventurersbag.compat.MePackets.register(registrar);
        com.adventurersbag.crafting.CraftingPackets.register(registrar);
        com.adventurersbag.rooms.pack.RoomPackPackets.register(registrar);
        com.adventurersbag.rooms.RoomTagPackets.register(registrar);
        registrar.playToServer(BuildNamedRoom.TYPE, BuildNamedRoom.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player
                    && player.containerMenu instanceof com.adventurersbag.menu.BagExpansionPlannerMenu planner
                    && planner.containerId == packet.menu()) planner.buildNamedRoom(player, packet.custom(), packet.name());
        });
        registrar.playToServer(Rename.TYPE,Rename.CODEC,BagUiPackets::receiveRename);
        registrar.playToServer(EmergencyChoice.TYPE, EmergencyChoice.CODEC, BagUiPackets::receiveEmergencyChoice);
        registrar.playToClient(EmergencyOptions.TYPE, EmergencyOptions.CODEC, ClientState::emergencyOptions);
        registrar.playToServer(RoomAction.TYPE,RoomAction.CODEC,BagUiPackets::receiveRoomAction);
        registrar.playToServer(FavoriteRoom.TYPE,FavoriteRoom.CODEC,(packet,ctx)->{
            if(ctx.player() instanceof ServerPlayer player&&player.containerMenu instanceof ReadOnlyBagMenu menu&&menu.containerId==packet.menu&&menu.stillValid(player))menu.favoriteRoom(player,packet.x,packet.z,packet.enter);
        });
        registrar.playToServer(InventoryView.TYPE,InventoryView.CODEC,BagUiPackets::receiveInventoryView);
        registrar.playToClient(Names.TYPE,Names.CODEC,ClientState::names);
        registrar.playToClient(RoomDirectory.TYPE,RoomDirectory.CODEC,ClientState::roomDirectory);
        registrar.playToClient(TransferStatus.TYPE, TransferStatus.CODEC, (packet, context) -> context.enqueueWork(() -> {
            if (context.player().containerMenu.containerId == packet.menu) {
                ClientState.transferStatus = packet;
                ClientState.transferExpires = System.nanoTime() + 5_000_000_000L;
            }
        }));
        registrar.playToClient(ShopBags.TYPE, ShopBags.CODEC,
                (packet, context) -> context.enqueueWork(() -> ClientState.shopBags = packet));
        registrar.playToClient(ErrorNotice.TYPE,ErrorNotice.CODEC,ClientState::error);
    }

    public static void sendEmergencyOptions(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, new EmergencyOptions(com.adventurersbag.dimension.BagTravel.emergencyDimensionLabel(player)));
    }
    private static void receiveEmergencyChoice(EmergencyChoice packet, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) return;
        if (!(player.containerMenu instanceof ReadOnlyBagMenu menu) || !menu.stillValid(player)) return;
        com.adventurersbag.dimension.BagTravel.chooseEmergency(player, packet.option);
    }

    public static void sendError(ServerPlayer player,String message) {
        PacketDistributor.sendToPlayer(player,new ErrorNotice(message.length()>2048 ? message.substring(0,2048) : message));
    }
    public static void sendRoomDirectory(ServerPlayer player,UUID bagId,List<RoomEntry> rooms) {
        PacketDistributor.sendToPlayer(player,new RoomDirectory(List.copyOf(rooms)));
    }
    public static void sendNames(ServerPlayer player, UUID bagId, int roomX, int roomZ) {
        com.adventurersbag.rooms.RoomTagPackets.send(player,bagId,roomX,roomZ,"Tags describe room use; names and blocks stay unchanged.");
        BagExtrasData data=BagExtrasData.forServer(player.getServer());
        String bag=data.bagName(bagId);
        String room=data.roomName(bagId,roomX,roomZ);
        PacketDistributor.sendToPlayer(player,new Names(player.containerMenu.containerId,bagId,bag,room));
    }
    private static void receiveInventoryView(InventoryView packet,IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) return;
        if (!(player.containerMenu instanceof ReadOnlyBagMenu menu) || !menu.stillValid(player)) return;
        if (packet.sort < 0 || packet.sort > 3) return;
        menu.updateInventoryView(player,packet.search,packet.sort);
    }
    private static void receiveRoomAction(RoomAction packet,IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) return;
        if (!(player.containerMenu instanceof ReadOnlyBagMenu menu) || !menu.stillValid(player)) return;
        menu.selectRoomByIndex(player,packet.index,packet.enter);
    }
    private static void receiveRename(Rename packet, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) return;
        if (packet.target == Rename.ROOM && player.containerMenu instanceof com.adventurersbag.menu.BagExpansionPlannerMenu planner) {
            planner.renameSelectedRoom(player, packet.name);
            return;
        }
        if (!(player.containerMenu instanceof ReadOnlyBagMenu menu) || !menu.stillValid(player)) return;
        UUID id=menu.getBagId();
        var record=BagWorldDataManager.get().getRecord(id);
        if (record==null || (!record.getOwnerId().equals(player.getUUID()) && !player.hasPermissions(2))) return;
        BagExtrasData extras=BagExtrasData.forServer(player.getServer());
        boolean ok=false;
        if (packet.target==Rename.BAG) {
            ok=extras.setBagName(id,packet.name);
            if (ok) {
                // Apply display name to all valid physical copies carried by this player.
                for (ItemStack stack:player.getInventory().items) namePhysicalBag(stack,id,extras.bagName(id));
                for (ItemStack stack:player.getInventory().offhand) namePhysicalBag(stack,id,extras.bagName(id));
                player.getInventory().setChanged();
            }
        } else if (packet.target==Rename.ROOM && record.getDimensionId()!=null) {
            ServerLevel level=player.getServer().getLevel(ResourceKey.create(Registries.DIMENSION,record.getDimensionId()));
            if (level!=null && BagUnlockedChunksData.forLevel(level).isUnlocked(menu.getSelectedRoomX(),menu.getSelectedRoomZ()))
                ok=extras.setRoomName(id,menu.getSelectedRoomX(),menu.getSelectedRoomZ(),packet.name);
        }
        player.sendSystemMessage(Component.literal(ok ? "Name saved." : "Name rejected. Use 1–32 visible characters and an unlocked room."));
        sendNames(player,id,menu.getSelectedRoomX(),menu.getSelectedRoomZ());
        menu.refreshRoomDirectory(player);
    }
    public static void namePhysicalBag(ItemStack stack,UUID id,String name) {
        if (id.equals(BagItem.getBagId(stack))) {
            if (name == null || name.isBlank()) stack.remove(DataComponents.CUSTOM_NAME);
            else stack.set(DataComponents.CUSTOM_NAME,Component.literal(name));
        }
    }
}
