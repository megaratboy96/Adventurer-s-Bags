package com.adventurersbag.network;

import com.adventurersbag.data.BagExtrasData;
import com.adventurersbag.data.BagWorldData.Access;
import com.adventurersbag.data.BagWorldDataManager;
import com.adventurersbag.menu.BagMakerMenu;
import com.adventurersbag.menu.ReadOnlyBagMenu;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.UUID;

public final class BagAccessPackets {
    private BagAccessPackets() {}

    public static void register(PayloadRegistrar registrar) {
        registrar.playToServer(Action.TYPE, Action.CODEC, (packet, ctx) -> {
            if (!(ctx.player() instanceof ServerPlayer player) || player.containerMenu.containerId != packet.menu
                    || !player.containerMenu.stillValid(player)) return;
            var database = BagWorldDataManager.get();
            if (player.containerMenu instanceof ReadOnlyBagMenu menu
                    && database.access(menu.getBagId(), player.getUUID()) == Access.OWNER) {
                if (packet.action == 0) permissions(player, menu, "");
                else if (packet.action == 8) {
                    com.adventurersbag.dimension.BagCompanions.toggle(player);
                    permissions(player, menu, "Companion travel preference saved.");
                }
                else if (packet.action == 9) {
                    var extras = BagExtrasData.forServer(player.getServer());
                    var bag = menu.getBagId();
                    extras.setVillagersWork(bag, !extras.villagersWork(bag));
                    permissions(player, menu, "Villager setting saved.");
                }
                else if (packet.action >= 1 && packet.action <= 3) {
                    resolve(player, packet.name, id -> permissions(player, menu,
                            id != null && database.setGuest(menu.getBagId(), player.getUUID(), id, Access.values()[packet.action - 1])
                                    ? "Permission saved." : "Could not update that player."));
                }
            } else if (player.containerMenu instanceof BagMakerMenu menu) {
                switch (packet.action) {
                    case 4 -> gifts(player, menu, "");
                    case 5 -> resolve(player, packet.name, id -> gifts(player, menu, menu.give(player, id)));
                    case 6 -> {
                        String status = menu.collect(player, true);
                        if (status.equals("Bag claimed.")) {
                            menu.refresh(player);
                            BagUiPackets.sendTransferStatus(player, status);
                        } else gifts(player, menu, status);
                    }
                    case 7 -> gifts(player, menu, menu.collect(player, false));
                    default -> { }
                }
            }
        });
        registrar.playToClient(Panel.TYPE, Panel.CODEC, (packet, ctx) ->
                com.adventurersbag.client.BagAccessScreen.receive(packet));
    }

    private static void resolve(ServerPlayer player, String name, java.util.function.Consumer<UUID> result) {
        var menu = player.containerMenu;
        if (!name.matches("[A-Za-z0-9_]{1,16}")) { result.accept(null); return; }
        var server = player.getServer();
        var online = server.getPlayerList().getPlayerByName(name);
        if (online != null) { result.accept(online.getUUID()); return; }
        server.getProfileCache().getAsync(name).whenComplete((profile, error) -> server.execute(() -> {
            if (player.containerMenu == menu && menu.stillValid(player)) {
                result.accept(error == null && profile != null ? profile.map(com.mojang.authlib.GameProfile::getId).orElse(null) : null);
            }
        }));
    }

    private static String name(ServerPlayer player, UUID id) {
        return player.getServer().getProfileCache().get(id).map(com.mojang.authlib.GameProfile::getName)
                .orElse(id.toString());
    }

    private static void permissions(ServerPlayer player, ReadOnlyBagMenu menu, String status) {
        var data = BagWorldDataManager.get();
        if (data.access(menu.getBagId(), player.getUUID()) != Access.OWNER) return;
        var lines = new java.util.ArrayList<String>();
        lines.add(name(player, player.getUUID()) + "  •  Owner");
        data.guests(menu.getBagId()).entrySet().stream().sorted(java.util.Map.Entry.comparingByKey())
                .forEach(entry -> lines.add(name(player, entry.getKey()) + "  •  "
                        + (entry.getValue() == Access.VIEW ? "View Only" : "Build Access")));
        var extras = BagExtrasData.forServer(player.getServer());
        PacketDistributor.sendToPlayer(player, new Panel(menu.containerId, false, true, false, false, status,
                String.join("\n", lines), com.adventurersbag.dimension.BagCompanions.enabled(player),
                extras.villagersWork(menu.getBagId())));
    }

    private static void gifts(ServerPlayer player, BagMakerMenu menu, String status) {
        var data = BagWorldDataManager.get();
        UUID bag = menu.selectedBag();
        UUID recipient = bag == null ? null : data.recipient(bag);
        UUID incoming = data.nextGift(player.getUUID());
        var extras = BagExtrasData.forServer(player.getServer());
        String label = bag == null ? "No bag selected." : extras.bagName(bag);
        if (label.isBlank()) label = "Adventurer's Bag " + (menu.index() + 1);
        String lines = recipient == null ? label : label + " is waiting for " + name(player, recipient);
        if (incoming != null) {
            String giftName = extras.bagName(incoming);
            lines += "\nReady to claim: " + (giftName.isBlank() ? "Adventurer's Bag" : giftName);
        }
        PacketDistributor.sendToPlayer(player, new Panel(menu.containerId, true, bag != null && recipient == null,
                incoming != null, recipient != null, status, lines));
    }

    public record Action(int menu, int action, String name) implements CustomPacketPayload {
        static final Type<Action> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag", "access_action"));
        static final StreamCodec<RegistryFriendlyByteBuf, Action> CODEC = StreamCodec.of(
                (b, v) -> { b.writeVarInt(v.menu); b.writeVarInt(v.action); b.writeUtf(v.name, 16); },
                b -> new Action(b.readVarInt(), b.readVarInt(), b.readUtf(16)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Panel(int menu, boolean gifting, boolean editable, boolean claim, boolean cancel, String status, String lines, boolean companions, boolean villagersWork) implements CustomPacketPayload {
        public Panel(int menu, boolean gifting, boolean editable, boolean claim, boolean cancel, String status, String lines) {
            this(menu, gifting, editable, claim, cancel, status, lines, true, false);
        }
        static final Type<Panel> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag", "access_panel"));
        static final StreamCodec<RegistryFriendlyByteBuf, Panel> CODEC = StreamCodec.of(
                (b, v) -> {
                    b.writeVarInt(v.menu); b.writeBoolean(v.gifting); b.writeBoolean(v.editable);
                    b.writeBoolean(v.claim); b.writeBoolean(v.cancel); b.writeUtf(v.status, 256); b.writeUtf(v.lines, 8192); b.writeBoolean(v.companions); b.writeBoolean(v.villagersWork);
                },
                b -> new Panel(b.readVarInt(), b.readBoolean(), b.readBoolean(), b.readBoolean(),
                        b.readBoolean(), b.readUtf(256), b.readUtf(8192), b.readBoolean(), b.readBoolean()));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
}
