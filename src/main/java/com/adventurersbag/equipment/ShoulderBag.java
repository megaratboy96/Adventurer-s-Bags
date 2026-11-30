package com.adventurersbag.equipment;

import com.adventurersbag.compat.CuriosRepair;
import com.adventurersbag.data.BagWorldData;
import com.adventurersbag.data.BagWorldDataManager;
import com.adventurersbag.item.BagItem;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.UUID;
import java.util.function.Supplier;

public final class ShoulderBag {
    /** Route after the 41 vanilla inventory slots, preserving their transfer priority. */
    public static final int TREASURE_SLOT = 41;
    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, "adventurersbag");
    private static final Supplier<AttachmentType<ItemStack>> STACK = ATTACHMENTS.register("shoulder_bag",
            () -> AttachmentType.builder(() -> ItemStack.EMPTY)
                    .serialize(ItemStack.OPTIONAL_CODEC).copyOnDeath().build());
    private static final Supplier<AttachmentType<Integer>> WORN_COLOR =
            ATTACHMENTS.register("shoulder_bag_color", () -> AttachmentType.builder(() -> -1).build());
    private static final Supplier<AttachmentType<Boolean>> WORN =
            ATTACHMENTS.register("shoulder_bag_visible", () -> AttachmentType.builder(() -> false).build());

    private ShoulderBag() {}

    private static final java.util.Map<ServerPlayer, Integer> LAST_TRAVEL_KEY = new java.util.WeakHashMap<>();
    public static final int OPEN_SLOT_BASE = 100;


    public static boolean nativeSlotEnabled() {
        return !CuriosRepair.isLoaded();
    }

    public static void onLogin(ServerPlayer player) {
        if (!nativeSlotEnabled() && !get(player).isEmpty()) {
            int free = player.getInventory().getFreeSlot();
            if (free >= 0) {
                swapInventorySlot(player, free, ItemStack.EMPTY);
                return;
            }
        }
        sync(player);
    }

    public static boolean isWorn(Player player) {
        return !get(player).isEmpty() || player.getData(WORN.get())
                || CuriosRepair.hasVisibleBag(player);
    }

    public static void startTracking(net.neoforged.neoforge.event.entity.player.PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer viewer && event.getTarget() instanceof ServerPlayer wearer) {
            PacketDistributor.sendToPlayer(viewer, wornState(wearer));
        }
    }

    private static WornState wornState(ServerPlayer player) {
        var stack = get(player);
        return new WornState(player.getId(), !stack.isEmpty(),
                BagItem.dyeRgb(stack));
    }

    public static int wornColor(Player player) {
        var nativeBag = get(player);
        if (!nativeBag.isEmpty()) return BagItem.dyeRgb(nativeBag);
        if (player.getData(WORN.get())) return player.getData(WORN_COLOR.get());
        return BagItem.dyeRgb(CuriosRepair.visibleBag(player));
    }

    public static ItemStack get(Player player) {
        return player.getData(STACK.get());
    }

    public static boolean carries(Player player, UUID id, BagWorldData database) {
        var equipped = get(player);
        return (id.equals(BagItem.getBagId(equipped)) && BagItem.isCurrent(equipped, database))
                || !CuriosRepair.firstBag(player, stack ->
                        id.equals(BagItem.getBagId(stack)) && BagItem.isCurrent(stack, database)).isEmpty();
    }

    public static void register(PayloadRegistrar registrar) {
        registrar.playToClient(WornState.TYPE, WornState.CODEC, (packet, context) -> {
            if (context.player().level().getEntity(packet.entityId()) instanceof Player wearer) {
                wearer.setData(WORN.get(), packet.worn());
                wearer.setData(WORN_COLOR.get(), packet.color());
            }
        });
        registrar.playToClient(State.TYPE, State.CODEC, (packet, context) -> {
            context.player().setData(STACK.get(), packet.stack());
            if (packet.dropAcknowledged()) {
                com.adventurersbag.client.ShoulderBagControls.acknowledgeDrop();
            }
        });
        registrar.playToServer(Drop.TYPE, Drop.CODEC, (packet, context) -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (nativeSlotEnabled() && !player.isSpectator() && player.isAlive() && player.containerMenu == player.inventoryMenu
                    && player.inventoryMenu.getCarried().isEmpty() && packet.slot() >= 0 && packet.slot() < 36
                    && (!packet.quickMove() || get(player).isEmpty())) {
                var held = player.getInventory().getItem(packet.slot());
                if (packet.bag().equals(BagItem.getBagId(held)) && canEquip(player, held)) {
                    swapInventorySlot(player, packet.slot(), held);
                }
            }
            // The inventory update is sent before the client releases its source-slot overlay.
            PacketDistributor.sendToPlayer(player, new State(get(player).copy(), true));
        });
        registrar.playToServer(PlaceEquipped.TYPE, PlaceEquipped.CODEC, (packet, context) -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (nativeSlotEnabled() && player.isCreative() && !player.isSpectator() && player.isAlive()
                    && player.containerMenu == player.inventoryMenu && packet.slot() >= 0 && packet.slot() < 36
                    && packet.bag().equals(BagItem.getBagId(get(player)))
                    && player.getInventory().getItem(packet.slot()).isEmpty()) {
                swapInventorySlot(player, packet.slot(), ItemStack.EMPTY);
            }
            PacketDistributor.sendToPlayer(player, new State(get(player).copy(), true));
        });
        registrar.playToServer(Request.TYPE, Request.CODEC, (packet, context) -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            boolean slotMove = packet.action() == 1 || packet.action() == 4;
            if (player.isSpectator() || !player.isAlive() || player.containerMenu != player.inventoryMenu
                    || (slotMove && !nativeSlotEnabled())) {
                if (slotMove) PacketDistributor.sendToPlayer(player, new State(get(player).copy(), true));
                return;
            }
            var equipped = get(player);
            if (packet.action() == 0) {
                sync(player);
                return;
            }
            var cursor = player.inventoryMenu.getCarried();
            if (packet.action() == 4 && cursor.isEmpty() && !equipped.isEmpty()) {
                int free = player.getInventory().getFreeSlot();
                if (free >= 0) swapInventorySlot(player, free, ItemStack.EMPTY);
            } else if (packet.action() == 1 && !player.isCreative()) {
                if (cursor.isEmpty() || canEquip(player, cursor)) {
                    player.setData(STACK.get(), cursor.copy());
                    player.inventoryMenu.setCarried(equipped.copy());
                    player.inventoryMenu.broadcastFullState();
                    sync(player);
                }
            } else if (packet.action() >= OPEN_SLOT_BASE && packet.action() <= OPEN_SLOT_BASE + 40 && cursor.isEmpty()) {
                var stack = player.getInventory().getItem(packet.action() - OPEN_SLOT_BASE);
                if (canEquip(player, stack)) BagItem.open(player, stack);
            } else if (packet.action() == ENTER_BAG && cursor.isEmpty()) {
                int tick = player.getServer().getTickCount();
                var last = LAST_TRAVEL_KEY.get(player);
                if (last != null && tick - last < 8) return;
                LAST_TRAVEL_KEY.put(player, tick);
                if (BagWorldDataManager.get().getRecordByDimension(player.level().dimension().location()) != null) {
                    com.adventurersbag.dimension.BagTravel.leave(player);
                    return;
                }
                var bag = carriedBag(player);
                if (bag.isEmpty()) {
                    player.displayClientMessage(net.minecraft.network.chat.Component.literal("Equip or carry your bag to enter."), true);
                } else {
                    com.adventurersbag.dimension.BagTravel.enterBag(player, BagItem.getBagId(bag));
                }
            } else if (packet.action() == 2 && cursor.isEmpty()) {
                var data = BagWorldDataManager.get();
                var roomBag = data.getRecordByDimension(player.level().dimension().location());
                var roomAccess = roomBag == null ? BagWorldData.Access.NONE
                        : data.access(roomBag.getBagId(), player.getUUID());
                if (roomAccess == BagWorldData.Access.VIEW || roomAccess == BagWorldData.Access.BUILD) {
                    // Guests can reopen the current bag and leave without possessing the bag.
                    BagItem.open(player, BagItem.create(roomBag));
                } else {
                    var bag = carriedBag(player);
                    if (!bag.isEmpty()) {
                        BagItem.observeColor(player, bag);
                        BagItem.open(player, bag);
                    }
                    else if (roomAccess == BagWorldData.Access.OWNER) BagItem.open(player, BagItem.create(roomBag));
                }
            }
            if (slotMove) PacketDistributor.sendToPlayer(player, new State(get(player).copy(), true));
        });
    }

    private static void swapInventorySlot(ServerPlayer player, int slot, ItemStack stack) {
        var previous = get(player);
        player.setData(STACK.get(), stack.copy());
        player.getInventory().setItem(slot, previous.copy());
        player.getInventory().setChanged();
        player.inventoryMenu.broadcastFullState();
        sync(player);
    }

    public static void sync(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, new State(get(player).copy(), false));
        PacketDistributor.sendToPlayersTrackingEntity(player, wornState(player));
    }

    public static final int ENTER_BAG = 5;

    private static ItemStack carriedBag(ServerPlayer player) {
        var choice = BagSelection.choose(player, stack -> canEquip(player, stack));
        return choice == null ? ItemStack.EMPTY : choice.stack();
    }

    private static boolean canEquip(ServerPlayer player, ItemStack stack) {
        var database = BagWorldDataManager.get();
        return stack.getCount() == 1 && BagItem.isCurrent(stack, database)
                && database.getRecord(BagItem.getBagId(stack)).getOwnerId().equals(player.getUUID());
    }

    public record Drop(int slot, UUID bag, boolean quickMove) implements CustomPacketPayload {
        public static final Type<Drop> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag", "shoulder_drop"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Drop> CODEC = StreamCodec.of(
                (buffer, value) -> { buffer.writeVarInt(value.slot()); buffer.writeUUID(value.bag()); buffer.writeBoolean(value.quickMove()); },
                buffer -> new Drop(buffer.readVarInt(), buffer.readUUID(), buffer.readBoolean()));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record PlaceEquipped(int slot, UUID bag) implements CustomPacketPayload {
        private static final Type<PlaceEquipped> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag", "shoulder_place_equipped"));
        private static final StreamCodec<RegistryFriendlyByteBuf, PlaceEquipped> CODEC = StreamCodec.of(
                (buffer, value) -> { buffer.writeVarInt(value.slot()); buffer.writeUUID(value.bag()); },
                buffer -> new PlaceEquipped(buffer.readVarInt(), buffer.readUUID()));

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Request(int action) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag", "shoulder_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC =
                StreamCodec.of((buffer, value) -> buffer.writeVarInt(value.action()), buffer -> new Request(buffer.readVarInt()));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    private record WornState(int entityId, boolean worn, int color) implements CustomPacketPayload {
        private static final Type<WornState> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag", "shoulder_worn"));
        private static final StreamCodec<RegistryFriendlyByteBuf, WornState> CODEC = StreamCodec.of(
                (buffer, state) -> { buffer.writeVarInt(state.entityId()); buffer.writeBoolean(state.worn()); buffer.writeInt(state.color()); },
                buffer -> new WornState(buffer.readVarInt(), buffer.readBoolean(), buffer.readInt()));

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record State(ItemStack stack, boolean dropAcknowledged) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag", "shoulder_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC =
                StreamCodec.composite(ItemStack.OPTIONAL_STREAM_CODEC, State::stack,
                    net.minecraft.network.codec.ByteBufCodecs.BOOL, State::dropAcknowledged, State::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
}
