package com.adventurersbag.crafting;

import com.adventurersbag.data.*;
import com.adventurersbag.menu.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.inventory.MenuConstructor;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import java.util.UUID;

public final class CraftingPackets {
    private CraftingPackets(){}

    public static final int RETURN_RENAME = 8;
    public static final int RETURN_SEARCH = 9;
    public static final int RETURN_SORT = 10;
    public static final int RETURN_ME = 11;
    public static final int RETURN_RECOVERY = 12;
    public static final int RETURN_STORE = 13;
    public static final int RETURN_TAKE = 14;
    public static final int RETURN_DOOR = 15;
    public static final int RETURN_FAVORITE = 16;
    /** Close/save the old server menu without briefly returning the client to gameplay. */
    private record WorkbenchMenuProvider(MenuConstructor factory,Component title) implements MenuProvider {
        @Override public Component getDisplayName(){return title;}
        @Override public net.minecraft.world.inventory.AbstractContainerMenu createMenu(int id,net.minecraft.world.entity.player.Inventory inv,net.minecraft.world.entity.player.Player player){return factory.createMenu(id,inv,player);}
        @Override public boolean shouldTriggerClientSideContainerClosingOnOpen(){return false;}
    }
    public record Request(int menu,int action,String recipe,boolean maximum) implements CustomPacketPayload {
        public static final Type<Request> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag","crafting_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC=StreamCodec.of((b,v)->{b.writeVarInt(v.menu);b.writeVarInt(v.action);b.writeUtf(v.recipe,256);b.writeBoolean(v.maximum);},b->new Request(b.readVarInt(),b.readVarInt(),b.readUtf(256),b.readBoolean()));
        public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    public record Status(int menu,String message) implements CustomPacketPayload {
        public static final Type<Status> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag","crafting_status"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Status> CODEC=StreamCodec.of((b,v)->{b.writeVarInt(v.menu);b.writeUtf(v.message,512);},b->new Status(b.readVarInt(),b.readUtf(512)));
        public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    public record OpenBagTab(int menu, int tab, String search) implements CustomPacketPayload {
        public static final Type<OpenBagTab> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("adventurersbag","crafting_open_tab"));
        public static final StreamCodec<RegistryFriendlyByteBuf,OpenBagTab> CODEC = StreamCodec.of(
                (buffer, packet) -> { buffer.writeVarInt(packet.menu); buffer.writeVarInt(packet.tab); buffer.writeUtf(packet.search, 48); },
                buffer -> new OpenBagTab(buffer.readVarInt(), buffer.readVarInt(), buffer.readUtf(48)));
        @Override public Type<OpenBagTab> type() { return TYPE; }
    }

    private static Component bagTitle(ServerPlayer player, UUID bag) {
        String name = BagExtrasData.forServer(player.getServer()).bagName(bag);
        return Component.literal(name.isBlank() || name.equals("Adventurer's Bag") ? "Bag" : name);
    }

    private static com.adventurersbag.compat.MeTerminalView networkView(net.minecraft.world.inventory.AbstractContainerMenu menu) {
        if (menu instanceof ReadOnlyBagMenu bag) return bag.networkView();
        if (menu instanceof BagCraftingMenu crafting) return crafting.networkView();
        if (menu instanceof BagRecyclingMenu recycling) return recycling.networkView();
        return null;
    }

    private static int firstRow(net.minecraft.world.inventory.AbstractContainerMenu menu) {
        if (menu instanceof ReadOnlyBagMenu bag) return bag.getFirstRow();
        if (menu instanceof BagCraftingMenu crafting) return crafting.firstRow();
        if (menu instanceof BagRecyclingMenu recycling) return recycling.firstRow();
        return 0;
    }

    private static void openCrafting(ServerPlayer player, UUID bag) {
        var me = networkView(player.containerMenu);
        int row = firstRow(player.containerMenu);
        player.openMenu(new WorkbenchMenuProvider((id, inv, p) -> new BagCraftingMenu(id, inv, bag, me, row), bagTitle(player, bag)));
        if (player.containerMenu instanceof BagCraftingMenu crafting) {
            crafting.syncNetworkView(player);
            if (crafting.isMeView() && me != null && !me.search().isBlank())
                PacketDistributor.sendToPlayer(player, new OpenBagTab(crafting.containerId, -1, me.search()));
            ReadOnlyBagMenu.sendRoomDirectory(player, bag, BagWorldDataManager.get());
        }
    }

    private static Status last=new Status(-1,"");
    public static String message(int menu){return last.menu==menu?last.message:"Crafting uses bag ingredients first, then player inventory.";}
    public static void status(ServerPlayer player,String message){PacketDistributor.sendToPlayer(player,new Status(player.containerMenu.containerId,message));}
    public static void register(PayloadRegistrar registrar){
        registrar.playToClient(OpenBagTab.TYPE, OpenBagTab.CODEC, (packet, ctx) -> ctx.enqueueWork(() -> {
            var current = net.minecraft.client.Minecraft.getInstance().screen;
            if (current instanceof com.adventurersbag.client.BagScreen screen
                    && screen.getMenu().containerId == packet.menu) {
                if (!packet.search.isBlank()) screen.restoreMeSearch(packet.search);
                if (packet.tab >= 0) screen.openNavigation(packet.tab);
            } else if (current instanceof com.adventurersbag.client.BagCraftingScreen screen
                    && screen.getMenu().containerId == packet.menu) {
                screen.restoreMeSearch(packet.search);
            }
        }));
        registrar.playToClient(Status.TYPE,Status.CODEC,(packet,ctx)->ctx.enqueueWork(()->{if(ctx.player().containerMenu.containerId==packet.menu)last=packet;}));
        registrar.playToServer(Request.TYPE,Request.CODEC,(packet,ctx)->{
            if(!(ctx.player() instanceof ServerPlayer player)||player.containerMenu.containerId!=packet.menu||!player.containerMenu.getCarried().isEmpty()||!player.containerMenu.stillValid(player))return;
            UUID bag=player.containerMenu instanceof ReadOnlyBagMenu menu?menu.getBagId():player.containerMenu instanceof BagCraftingMenu menu?menu.bagId():player.containerMenu instanceof BagRecyclingMenu menu?menu.bagId():null;
            if(bag==null)return;var record=BagWorldDataManager.get().getRecord(bag);
            if(record==null||!record.getOwnerId().equals(player.getUUID())||player.isSpectator())return;
            if(packet.action==2 || (packet.action>=6 && packet.action<=RETURN_FAVORITE)){
                if(!(player.containerMenu instanceof BagCraftingMenu)&&!(player.containerMenu instanceof BagRecyclingMenu))return;
                var previousView = networkView(player.containerMenu);
                boolean returnToMe = previousView != null
                        && (packet.action == 2 && !packet.maximum || packet.action == RETURN_SEARCH
                                || packet.action == RETURN_ME);
                int meRow = firstRow(player.containerMenu);
                player.openMenu(new WorkbenchMenuProvider((id,inv,p)->new ReadOnlyBagMenu(id,inv,new ReadOnlyBagPage(BagWorldDataManager.get(),bag,player.getUUID(),0,BagExtrasData.forServer(player.getServer()))),Component.literal("Adventurer's Bag")));
                if (player.containerMenu instanceof ReadOnlyBagMenu menu) {
                    com.adventurersbag.network.BagUiPackets.sendNames(player,bag,menu.getSelectedRoomX(),menu.getSelectedRoomZ());
                    int button = switch (packet.action) {
                        case 2 -> packet.maximum ? ReadOnlyBagMenu.OPEN_ITEMS : -1;
                        case RETURN_SORT -> ReadOnlyBagMenu.SORT_NAME_ONCE;
                        case RETURN_ME -> ReadOnlyBagMenu.OPEN_ME;
                        case RETURN_RECOVERY -> ReadOnlyBagMenu.RECOVERY_ME;
                        case RETURN_STORE -> packet.maximum ? ReadOnlyBagMenu.TRANSFER_TO_BAG_ALL : ReadOnlyBagMenu.TRANSFER_TO_BAG;
                        case RETURN_TAKE -> packet.maximum ? ReadOnlyBagMenu.TRANSFER_TO_PLAYER_ALL : ReadOnlyBagMenu.TRANSFER_TO_PLAYER;
                        case RETURN_DOOR -> ReadOnlyBagMenu.ENTER_BAG;
                        default -> -1;
                    };
                    boolean restored = returnToMe && menu.restoreMeView(player, previousView, meRow);
                    String search = restored ? previousView.search() : "";
                    if (button >= 0 && !(restored && packet.action == RETURN_ME)) menu.clickMenuButton(player, button);
                    if (packet.action == RETURN_FAVORITE) {
                        String[] coordinates = packet.recipe.split(",", 2);
                        if (coordinates.length == 2) {
                            try {
                                menu.favoriteRoom(player, Integer.parseInt(coordinates[0]),
                                        Integer.parseInt(coordinates[1]), packet.maximum);
                            } catch (NumberFormatException ignored) {
                                // Ignore invalid coordinates from a client.
                            }
                        }
                    }
                    int tab = switch (packet.action) {
                        case 6 -> 2;
                        case 7 -> 3;
                        case RETURN_RENAME, RETURN_SEARCH -> packet.action;
                        default -> -1;
                    };
                    if (tab >= 0 || !search.isBlank())
                        PacketDistributor.sendToPlayer(player, new OpenBagTab(menu.containerId, tab, search));
                }
                return;
            }
            if(packet.action>=3&&packet.action<=5){
                if(!(player.containerMenu instanceof BagCraftingMenu)&&!(player.containerMenu instanceof BagRecyclingMenu))return;
                if(packet.action==5)openCrafting(player, bag);
                else {
                    var me = networkView(player.containerMenu);
                    int row = firstRow(player.containerMenu);
                    int mode = packet.action == 4 ? 1 : 0;
                    if(!WorkbenchModes.enabled(mode)){
                        status(player,"This workbench mode is disabled by the server.");return;
                    }
                    player.openMenu(new WorkbenchMenuProvider((id, inv, p) ->
                            new BagRecyclingMenu(id, inv, bag, mode, me, row), bagTitle(player, bag)));
                    if (player.containerMenu instanceof BagRecyclingMenu recycling) recycling.syncNetworkView(player);
                }
                return;
            }
            if(packet.action!=0&&packet.action!=1)return;
            ResourceLocation recipe=packet.recipe.isEmpty()?null:ResourceLocation.tryParse(packet.recipe);
            if(packet.action==1&&recipe==null)return;
            if(!(player.containerMenu instanceof BagCraftingMenu))openCrafting(player, bag);
            if(recipe!=null&&player.containerMenu instanceof BagCraftingMenu menu)menu.fillRecipe(recipe,packet.maximum);
        });
    }
}
