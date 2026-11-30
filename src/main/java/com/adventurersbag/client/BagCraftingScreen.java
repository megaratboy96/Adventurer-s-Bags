package com.adventurersbag.client;

import com.adventurersbag.crafting.*;
import com.adventurersbag.compat.MePackets;
import com.adventurersbag.network.BagUiPackets;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

/** Main bag and player inventories stay visible beside the crafting panel, even at 320px GUI width. */
public final class BagCraftingScreen extends AbstractContainerScreen<BagCraftingMenu> {
    private static final ResourceLocation TEXTURE=ResourceLocation.fromNamespaceAndPath("adventurersbag","textures/gui/bag_inventory.png");
    private boolean dragging;
    private String meSearch = "";
    private static final int OUTPUT_X = 211;
    private static final int REFILL_X = 229;
    private static final int CONTROL_Y = 37;

    private enum BagControl {
        RENAME(78, 3, 14, 14, CraftingPackets.RETURN_RENAME, "Rename bag"),
        SEARCH(BagScreen.SEARCH_X, 3, 14, 14, CraftingPackets.RETURN_SEARCH, "Search bag"),
        SORT(BagScreen.SORT_X, 3, 22, 14, CraftingPackets.RETURN_SORT, "Sort bag by name"),
        ME(BagScreen.ME_X, 3, 14, 14, CraftingPackets.RETURN_ME, "ME Network"),
        RECOVERY(BagScreen.RECOVERY_X, 3, 14, 14, CraftingPackets.RETURN_RECOVERY, "Lost & Found"),
        STORE(BagScreen.UP_X, BagScreen.ARROW_Y, 12, 12, CraftingPackets.RETURN_STORE, "Store matching items · Shift: move all"),
        TAKE(BagScreen.DOWN_X, BagScreen.ARROW_Y, 12, 12, CraftingPackets.RETURN_TAKE, "Take matching items · Shift: move all"),
        DOOR(BagScreen.ENTER_X, BagScreen.ENTER_Y, 15, 15, CraftingPackets.RETURN_DOOR, "Enter or leave bag");

        final int x, y, width, height, action;
        final String tooltip;

        BagControl(int x, int y, int width, int height, int action, String tooltip) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.action = action;
            this.tooltip = tooltip;
        }
    }

    private static final BagControl[] BAG_CONTROLS = BagControl.values();

    private List<BagUiPackets.RoomEntry> roomDirectory;
    private List<BagUiPackets.RoomEntry> favorites = List.of();

    private List<BagUiPackets.RoomEntry> favorites() {
        var rooms = BagUiPackets.ClientState.rooms();
        if (rooms != roomDirectory) {
            roomDirectory = rooms;
            favorites = rooms.stream().filter(room -> room.favoriteOrder() >= 0)
                    .sorted(java.util.Comparator.comparingInt(BagUiPackets.RoomEntry::favoriteOrder)).limit(6).toList();
        }
        return favorites;
    }

    private BagUiPackets.RoomEntry favoriteAt(double mouseX, double mouseY) {
        var rooms = favorites();
        for (int i = 0; i < rooms.size(); i++) {
            if (hit(mouseX, mouseY, 8 + i * 15, BagScreen.ARROW_Y, BagScreen.ARROW_SIZE, BagScreen.ARROW_SIZE)) return rooms.get(i);
        }
        return null;
    }

    private BagControl bagControlAt(double mouseX, double mouseY) {
        for (BagControl control : BAG_CONTROLS) {
            if(control==BagControl.RECOVERY&&!menu.hasRecoveredItems())continue;
            if ((control != BagControl.ME || menu.hasMeLink())
                    && hit(mouseX, mouseY, control.x, control.y, control.width, control.height)) return control;
        }
        return null;
    }

    public BagCraftingScreen(BagCraftingMenu menu,Inventory inventory,Component title){super(menu,inventory,title);imageWidth=BagScreen.CRAFTING_WIDTH;imageHeight=222;inventoryLabelY=128;}
    @Override protected void init() {
        super.init();
        leftPos = BagScreen.inventoryLeft(width, imageWidth);
    }

    @Override public int getXSize() { return BagScreen.BAG_PANEL_WIDTH; }

    public void restoreMeSearch(String search) {
        meSearch = search;
    }

    private boolean hit(double mx,double my,int x,int y,int w,int h){return mx>=leftPos+x&&mx<leftPos+x+w&&my>=topPos+y&&my<topPos+y+h;}
    private void action(int action){if(minecraft!=null&&minecraft.gameMode!=null)minecraft.gameMode.handleInventoryButtonClick(menu.containerId,action);}
    private void scrollTo(double y){int row=(int)Math.round(Math.max(0,Math.min(1,(y-topPos-19-11.5)/81))*menu.maxRow());action(BagCraftingMenu.SCROLL_TO+row);}
    @Override public boolean mouseClicked(double mx,double my,int button){
        int tab = BagScreen.navigationTabAt(mx - leftPos, my - topPos);
        if (tab >= 0) {
            if (button == 0 && menu.getCarried().isEmpty()) {
                int action = tab == 2 ? 6 : tab == 3 ? 7 : 2;
                PacketDistributor.sendToServer(new CraftingPackets.Request(menu.containerId,action,"",tab == 0));
            }
            return true;
        }
        var favorite = favoriteAt(mx, my);
        if (favorite != null) {
            if ((button == 0 || button == 1) && menu.getCarried().isEmpty()) PacketDistributor.sendToServer(
                    new CraftingPackets.Request(menu.containerId, CraftingPackets.RETURN_FAVORITE,
                            favorite.x() + "," + favorite.z(), button == 0));
            return true;
        }
        BagControl bagControl = bagControlAt(mx, my);
        if (bagControl != null) {
            if (button == 0 && menu.getCarried().isEmpty()) PacketDistributor.sendToServer(
                    new CraftingPackets.Request(menu.containerId, bagControl.action, "", hasShiftDown()));
            return true;
        }
        if (hit(mx,my,OUTPUT_X,CONTROL_Y,15,15)) {
            if (button == 0) action(BagCraftingMenu.OUTPUT_TARGET);
            if (button == 1) action(BagCraftingMenu.CLEAR);
            return true;
        }
        if (hit(mx,my,REFILL_X,CONTROL_Y,15,15)) {
            if (button == 0) action(BagCraftingMenu.REFILL);
            if (button == 1) action(BagCraftingMenu.STOCK);
            return true;
        }
        if(button==0){
            if(hit(mx,my,181,19,7,104)){dragging=true;scrollTo(my);return true;}
            if(WorkbenchModes.nextAction(0)!=5&&hit(mx,my,BagScreen.WORKBENCH_MODE_X,BagScreen.WORKBENCH_MODE_Y,15,15)){PacketDistributor.sendToServer(new CraftingPackets.Request(menu.containerId,WorkbenchModes.nextAction(0),"",false));return true;}
            if(menu.recipeCount()>1&&hit(mx,my,211,115,15,15)){action(BagCraftingMenu.PREVIOUS);return true;}
            if(menu.recipeCount()>1&&hit(mx,my,249,115,15,15)){action(BagCraftingMenu.NEXT);return true;}
        }
        return super.mouseClicked(mx,my,button);
    }
    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy){if(dragging&&button==0){scrollTo(y);return true;}return super.mouseDragged(x,y,button,dx,dy);}
    @Override public boolean mouseReleased(double x,double y,int button){if(dragging){dragging=false;return true;}return super.mouseReleased(x,y,button);}
    @Override public boolean mouseScrolled(double x,double y,double sx,double sy){if(hit(x,y,0,18,195,107)&&sy!=0){action(sy>0?BagCraftingMenu.SCROLL_UP:BagCraftingMenu.SCROLL_DOWN);return true;}return super.mouseScrolled(x,y,sx,sy);}
    private void control(GuiGraphics g,int x,int y,int icon,boolean selected){CraftingControlIcons.draw(g,leftPos+x,topPos+y,icon,selected);}
    private void well(GuiGraphics graphics, int x, int y) {
        BagScreen.drawWorkbenchWell(graphics, leftPos + x, topPos + y);
    }
    @Override protected void renderBg(GuiGraphics g,float tick,int mx,int my){
        g.blit(TEXTURE,leftPos,topPos,0,0,202,222);
        String name = menu.isMeView() ? "ME Network" : font.plainSubstrByWidth(title.getString(), 68);
        g.drawString(font, name,leftPos+7,topPos+6, 0x404040, false);
        BagScreen.drawNavigationTabs(g, leftPos, topPos, 4);
        BagScreen.drawPencilButton(g, leftPos + BagControl.RENAME.x, topPos + 3);
        BagScreen.drawSearchButton(g, leftPos + BagScreen.SEARCH_X, topPos + 3);
        BagScreen.drawSortButton(g, font, leftPos + BagScreen.SORT_X, topPos + 3, "A-Z");
        if (menu.hasMeLink()) BagScreen.drawStorageButton(g, leftPos, topPos, BagScreen.ME_X, VanillaBagIcons.NETWORK, menu.isMeView());
        if(menu.hasRecoveredItems())BagScreen.drawStorageButton(g, leftPos, topPos, BagScreen.RECOVERY_X, VanillaBagIcons.RECOVERY, false);
        BagScreen.drawArrow(g, leftPos + BagScreen.UP_X, topPos + BagScreen.ARROW_Y, true, bagControlAt(mx, my) == BagControl.STORE);
        BagScreen.drawArrow(g, leftPos + BagScreen.DOWN_X, topPos + BagScreen.ARROW_Y, false, bagControlAt(mx, my) == BagControl.TAKE);
        var rooms = favorites();
        for (int i = 0; i < rooms.size(); i++) {
            int favoriteX = leftPos + 8 + i * 15, favoriteY = topPos + BagScreen.ARROW_Y;
            BagScreen.drawRaisedPanel(g, favoriteX, favoriteY, BagScreen.ARROW_SIZE, BagScreen.ARROW_SIZE);
            BagScreen.drawRoomIcon(g, rooms.get(i), favoriteX + 1, favoriteY + 1, 10);
        }
        BagScreen.drawEnterButton(g, leftPos + BagScreen.ENTER_X, topPos + BagScreen.ENTER_Y, bagControlAt(mx, my) == BagControl.DOOR);
        int thumb=topPos+19+(menu.maxRow()==0?0:(int)Math.round(81.0*menu.firstRow()/menu.maxRow()));
        BagScreen.drawScrollbar(g, leftPos + 181, topPos + 19, 104, thumb, 23);
        BagScreen.drawWorkbenchPanel(g, this);
        g.drawString(font, "Craft",leftPos+211,topPos+26, 0x404040, false);
        if(WorkbenchModes.nextAction(0)!=5)control(g,BagScreen.WORKBENCH_MODE_X,BagScreen.WORKBENCH_MODE_Y,WorkbenchModes.icon(WorkbenchModes.nextAction(0)),false);
        CraftingControlIcons.outputDirection(g, leftPos + OUTPUT_X, topPos + CONTROL_Y, menu.outputToStorage());
        CraftingControlIcons.autoRefill(g, leftPos + REFILL_X, topPos + CONTROL_Y, menu.refill());
        for(int i=0;i<9;i++)well(g,211+i%3*18,53+i/3*18);
        for (int row = 0; row < 4; row++)
            g.fill(leftPos + 232 + row, topPos + 108 + row, leftPos + 242 - row, topPos + 109 + row, 0xFF555555);
        well(g,229,116);
        if(menu.recipeCount()>1){control(g,211,115,8,false);control(g,249,115,9,false);}
    }
    @Override protected void renderLabels(GuiGraphics g,int mx,int my){g.drawString(font, favorites().size() > 3 ? "Inventory" : "Your Inventory",8 + favorites().size() * 15,128, 0x404040, false);}
    private long storedCount(net.minecraft.world.inventory.Slot slot) {
        return menu.isMeView() ? MePackets.count(menu.containerId, slot.index - BagCraftingMenu.BAG_SLOT_START, slot.getItem())
                : menu.expandedStoredCount(slot.index);
    }

    @Override protected void renderSlot(GuiGraphics graphics, net.minecraft.world.inventory.Slot slot) {
        long count = storedCount(slot);
        if (slot.hasItem() && (menu.isMeView() ? slot.index >= BagCraftingMenu.BAG_SLOT_START && slot.index < BagCraftingMenu.BAG_SLOT_START + 54 : count > slot.getItem().getMaxStackSize())) {
            BagScreen.drawExpandedSlot(graphics, font, slot, imageWidth, count, menu.isMeView());
            return;
        }
        super.renderSlot(graphics, slot);
    }

    @Override protected void renderTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        if (hoveredSlot != null && hoveredSlot.hasItem() && menu.getCarried().isEmpty()) {
            var stack = hoveredSlot.getItem();
            long count = storedCount(hoveredSlot);
            if (menu.isMeView() ? count > 0 : count > stack.getMaxStackSize()) {
                var tooltip = new java.util.ArrayList<>(getTooltipFromItem(minecraft, stack));
                tooltip.add(Component.literal("Stored: " + java.text.NumberFormat.getIntegerInstance().format(count)));
                graphics.renderTooltip(font, tooltip, stack.getTooltipImage(), stack, mouseX, mouseY);
                return;
            }
        }
        super.renderTooltip(graphics, mouseX, mouseY);
    }

    @Override public void render(GuiGraphics g,int mx,int my,float tick){
        super.render(g,mx,my,tick);renderTooltip(g,mx,my);
        int tab = BagScreen.navigationTabAt(mx - leftPos, my - topPos);
        String tip = switch (tab) {
            case 0 -> "Bag inventory";
            case 2 -> "Rooms";
            case 3 -> "Treasure";
            case 4 -> "Close crafting";
            default -> null;
        };
        BagControl bagControl = bagControlAt(mx, my);
        if (bagControl == BagControl.SEARCH && menu.isMeView() && !meSearch.isBlank())
            tip = "ME filter: " + meSearch + " (click to edit)";
        else if (bagControl != null) tip = bagControl.tooltip + " (returns to bag)";
        var favorite = favoriteAt(mx, my);
        if (favorite != null) tip = favorite.name() + " · Click: enter · Right-click: remove favorite";
        if (tip == null) {
            tip = WorkbenchModes.nextAction(0)!=5 && hit(mx,my,BagScreen.WORKBENCH_MODE_X,BagScreen.WORKBENCH_MODE_Y,15,15) ? WorkbenchModes.tooltip(WorkbenchModes.nextAction(0))
                : hit(mx,my,OUTPUT_X,CONTROL_Y,15,15) ? "Shift-click output: "
                        + (menu.outputToStorage() ? (menu.isMeView() ? "ME network" : "bag") : "player inventory")
                        + "\nClick to switch destination · Right-click to clear grid\n" + CraftingPackets.message(menu.containerId)
                : hit(mx,my,REFILL_X,CONTROL_Y,15,15) ? "Automatic refill: " + (menu.refill() ? "on" : "off")
                        + (menu.isMeView() ? " · ME storage first" : "")
                        + "\nClick to toggle · Right-click to fill now"
                        + "\nKeeps the quantity you set in each slot."
                : menu.recipeCount()>1 && hit(mx,my,211,115,15,15) ? "Previous recipe result"
                : menu.recipeCount()>1 && hit(mx,my,249,115,15,15) ? "Next recipe result" : null;
        }
        if(tip!=null)g.renderTooltip(font,font.split(Component.literal(tip),220),mx,my);
    }
}
