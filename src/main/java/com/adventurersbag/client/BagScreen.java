package com.adventurersbag.client;

import com.adventurersbag.compat.MeService;

import com.adventurersbag.menu.ReadOnlyBagMenu;
import com.adventurersbag.network.BagUiPackets;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Dedicated pixel-art backpack screen. The bag viewport continues to use the
 * vanilla 9x6 menu slot positions, ensuring pointer coordinates agree exactly
 * with the client's vanilla slot hit-testing.
 *
 * Artwork is original; it is not a Sophisticated Backpacks texture.
 */
public final class BagScreen extends AbstractContainerScreen<ReadOnlyBagMenu> {
    private static final ResourceLocation BAG_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("adventurersbag", "textures/gui/bag_inventory.png");
    private static final ResourceLocation TOOLBAR_ICONS =
            ResourceLocation.fromNamespaceAndPath("adventurersbag", "textures/gui/toolbar_icons.png");
    private static final ResourceLocation OPEN_BAG_ICON =
            ResourceLocation.fromNamespaceAndPath("adventurersbag", "textures/item/adventurers_bag_open.png");
    private static final int TRACK_X = 181;
    private static final int TRACK_Y = 19;
    private static final int TRACK_HEIGHT = 104;
    private static final int THUMB_HEIGHT = 23;
    static final int ARROW_Y = 125;
    static final int UP_X = 143;
    static final int DOWN_X = 160;
    static final int ARROW_SIZE = 12;
    static final int ENTER_X = 178;
    static final int ENTER_Y = 125;
    static final int ENTER_SIZE = 15;
    private boolean choosingMeImport;
    private boolean awaitingMeImport;
    public boolean acceptImportQuote() {
        if (!choosingMeImport || !awaitingMeImport || !menu.isMeTab()) return false;
        choosingMeImport = false;
        awaitingMeImport = false;
        return true;
    }
    private boolean draggingScrollbar;
    private boolean showRoomDirectory;
    private boolean showRoomTags;
    private boolean manageRooms;
    private TreasurePanel treasurePanel;
    public void openTreasure(com.adventurersbag.treasure.TreasurePackets.Options options) {
        if(showRoomDirectory)toggleDirectory();
        if(renameTarget>=0)finishRename();
        itemSearch.visible=false;itemSearch.setFocused(false);setFocused(null);
        treasurePanel=new TreasurePanel(options,false);
    }
    public void treasureResult(String message){if(treasurePanel!=null)treasurePanel.result(message);}
    private void closeTreasure(){treasurePanel=null;itemSearch.visible=(!menu.isLostTab()||menu.isMeTab())&&!showRoomDirectory;}

    private EditBox roomSearch;
    private EditBox itemSearch;
    private boolean searchExpanded;
    private int itemSort = 1;
    static final int BAG_PANEL_WIDTH = 202;
    static final int CRAFTING_WIDTH = 270;
    static final int WORKBENCH_MODE_X = 251;
    static final int WORKBENCH_MODE_Y = 23;

    static void drawBagPanelSurface(GuiGraphics g, int x, int y, int width, int height) {
        g.blit(BAG_TEXTURE, x, y, width, height, 173.0F, 150.0F, 1, 1, 256, 256);
    }

    public static net.minecraft.client.renderer.Rect2i workbenchPanelBounds(AbstractContainerScreen<?> screen) {
        return new net.minecraft.client.renderer.Rect2i(screen.getGuiLeft() + BAG_PANEL_WIDTH,
                screen.getGuiTop() + 20, CRAFTING_WIDTH - BAG_PANEL_WIDTH,
                screen instanceof BagRecyclingScreen recycling && recycling.getMenu().mode() == 1 ? 76 : 118);
    }

    public static net.minecraft.client.renderer.Rect2i navigationTabBounds(AbstractContainerScreen<?> screen) {
        return new net.minecraft.client.renderer.Rect2i(screen.getGuiLeft() + TAB_X, screen.getGuiTop() + TAB_Y,
                TAB_SIZE, (navigationTabs().length - 1) * TAB_STEP + TAB_SIZE);
    }

    static void drawWorkbenchPanel(GuiGraphics graphics, AbstractContainerScreen<?> screen) {
        var panel = workbenchPanelBounds(screen);
        int x = panel.getX(), y = panel.getY();
        graphics.fill(x, y, x + panel.getWidth(), y + panel.getHeight(), 0xFF373737);
        drawBagPanelSurface(graphics, x + 1, y + 1, panel.getWidth() - 2, panel.getHeight() - 2);
    }

    static void drawWorkbenchWell(GuiGraphics graphics, int x, int y) {
        graphics.blit(BAG_TEXTURE, x - 1, y - 1, 7, 17, 18, 18);
    }

    static final int SEARCH_X = 94;
    private static final int CLEAR_SEARCH_X = 136;
    static final int SORT_X = 150;
    static final int ME_X = 173;
    static final int RECOVERY_X = 187;
    static final int STORAGE_BUTTON_SIZE = 14;
    private static final int[] TREASURE_TABS = {0, 2, 3, 4};
    private static final int[] STANDARD_TABS = {0, 2, 4};

    private static int[] navigationTabs() {
        return com.adventurersbag.treasure.TreasureConfig.allowsTreasureTransfers()
                ? TREASURE_TABS : STANDARD_TABS;
    }
    static final int TAB_X = -19;
    static final int TAB_Y = 20;
    private static final int TAB_STEP = 22;
    static final int TAB_SIZE = 18;
    private int highlightedRoom = -1;
    private int directoryScroll;
    private boolean draggingRoomScrollbar;
    private static final int ROOM_TRACK_X=188,ROOM_TRACK_Y=41,ROOM_TRACK_H=63;
    private static final ResourceLocation FAVORITE_STAR=ResourceLocation.fromNamespaceAndPath("adventurersbag","textures/gui/favorite_star.png");
    private static final int DIRECTORY_VISIBLE=3;
    private EditBox renameInput;
    private Button saveName, cancelName;
    private int renameTarget = -1;


    public BagScreen(ReadOnlyBagMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        imageWidth = BAG_PANEL_WIDTH;
        imageHeight = 222;
        inventoryLabelY = 128;
    }

    @Override public void removed() {
        if (!BagAccessScreen.suspending(this) && !MeImportScreen.suspending(this)) super.removed();
    }

    static int inventoryLeft(int screenWidth, int panelWidth) {
        if (screenWidth < CRAFTING_WIDTH - TAB_X) return (screenWidth - panelWidth) / 2;
        int centered = (screenWidth - BAG_PANEL_WIDTH) / 2;
        return Math.max(0, Math.min(centered, screenWidth - CRAFTING_WIDTH));
    }

    @Override protected void init() {
        String previousSearch = itemSearch == null ? "" : itemSearch.getValue();
        super.init();
        leftPos = inventoryLeft(width, imageWidth);
        BagUiPackets.ClientState.dismissEmergency();
        renameInput = new EditBox(font, leftPos + 26, topPos + 52, 150, 12, Component.literal("New name"));
        renameInput.setBordered(false);
        renameInput.setTextColor(0xFFFFFF);
        renameInput.setTextColorUneditable(0xFFFFFF);
        renameInput.setMaxLength(32);
        renameInput.visible = false;
        addRenderableWidget(renameInput);
        saveName = Button.builder(Component.literal("Save"), b -> saveRename())
                .bounds(leftPos + 24, topPos + 73, 74, 18).build();
        cancelName = Button.builder(Component.literal("X"), b -> finishRename())
                .bounds(leftPos + 104, topPos + 73, 74, 18).build();
        saveName.visible = false;
        cancelName.visible = false;
        addRenderableWidget(saveName);
        addRenderableWidget(cancelName);
        roomSearch=new EditBox(font,leftPos+15,topPos+25,145,12,Component.literal("Search rooms"));
        roomSearch.setBordered(false);
        roomSearch.setTextColor(0xFFFFFF);
        roomSearch.setTextColorUneditable(0xFFFFFF);
        roomSearch.setMaxLength(64);
        roomSearch.setHint(Component.literal("Search rooms..."));
        roomSearch.visible=false;
        addRenderableWidget(roomSearch);
        itemSearch=new EditBox(font,leftPos+SEARCH_X+3,topPos+5,39,11,Component.literal("Search items"));
        itemSearch.setBordered(false);
        itemSearch.setTextColor(0xFFFFFF);
        itemSearch.setTextColorUneditable(0xFFFFFF);
        itemSearch.setHint(Component.literal("Find..."));
        itemSearch.setMaxLength(48);
        itemSearch.setValue(previousSearch);
        addRenderableWidget(itemSearch);
    }

    private void toggleDirectory() {
        showRoomTags=false;
        manageRooms=false;
        showRoomDirectory=!showRoomDirectory;
        roomSearch.visible=showRoomDirectory;
        highlightedRoom = menu.getSelectedRoomIndex();
        directoryScroll=0;
        itemSearch.visible=!showRoomDirectory && renameTarget<0 && (!menu.isLostTab()||menu.isMeTab());
        if (showRoomDirectory) {
            setFocused(roomSearch);
            roomSearch.setFocused(true);
        } else {
            roomSearch.setFocused(false);
            setFocused(null);
        }
    }

    private List<IndexedRoom> visibleRooms() {
        String q=roomSearch==null?"":roomSearch.getValue().toLowerCase(Locale.ROOT).strip();
        List<IndexedRoom> results=new ArrayList<>();
        var all=BagUiPackets.ClientState.rooms();
        for(int i=0;i<all.size();i++) {
            var room=all.get(i);
            String label=room.name()+" "+room.x()+","+room.z();
            if(q.isEmpty()||label.toLowerCase(Locale.ROOT).contains(q)) results.add(new IndexedRoom(i,room));
        }
        return results;
    }
    private record IndexedRoom(int index,BagUiPackets.RoomEntry room) { }


    private void beginRename(int target) {
        renameTarget = target;
        renameInput.setValue(target == BagUiPackets.Rename.BAG ? BagUiPackets.ClientState.bag() : BagUiPackets.ClientState.room());
        renameInput.visible = true;
        roomSearch.visible = false;
        itemSearch.visible = false;
        saveName.visible = true; cancelName.visible = true;
        setFocused(renameInput); renameInput.setFocused(true);
    }
    private void finishRename() {
        renameTarget = -1;
        renameInput.visible = false;
        saveName.visible = false;
        cancelName.visible = false;
        renameInput.setFocused(false);
        if (roomSearch != null) roomSearch.visible = showRoomDirectory;
        if (itemSearch != null) itemSearch.visible = !showRoomDirectory && (!menu.isLostTab()||menu.isMeTab());
        if (showRoomDirectory && roomSearch != null) {
            setFocused(roomSearch);
            roomSearch.setFocused(true);
        } else {
            setFocused(null);
        }
    }
    private void saveRename() {
        if (renameTarget >= 0 && !renameInput.getValue().isBlank()) {
            PacketDistributor.sendToServer(new BagUiPackets.Rename(renameTarget,renameInput.getValue()));
            // A rename can invalidate the current name filter. Do not leave the
            // selected room apparently missing after a successful rename.
            if (renameTarget == BagUiPackets.Rename.ROOM && showRoomDirectory) {
                roomSearch.setValue("");
                directoryScroll = 0;
            }
        }
        finishRename();
    }

    @Override public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (BagUiPackets.ClientState.emergencyOptions()) {
            if (keyCode == 256) BagUiPackets.ClientState.dismissEmergency();
            return true;
        }
        if(treasurePanel!=null){if(keyCode==256)closeTreasure();return true;}
        if (renameTarget >= 0) {
            if (keyCode == 257 || keyCode == 335) { saveRename(); return true; }
            if (keyCode == 256) { finishRename(); return true; }
            renameInput.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        if(showRoomTags){if(keyCode==256)showRoomTags=false;return true;}
        if (showRoomDirectory) {
            if (keyCode == 256) { toggleDirectory(); return true; }
            if (roomSearch.isFocused()) {
                String before = roomSearch.getValue();
                roomSearch.keyPressed(keyCode, scanCode, modifiers);
                if (!before.equals(roomSearch.getValue())) directoryScroll = 0;
                return true;
            }
        }
        if (itemSearch != null && itemSearch.isFocused() && (!menu.isLostTab()||menu.isMeTab())) {
            // The edit field consumes arbitrary key presses. Handle Escape before
            // forwarding to it or players cannot leave the bag after searching.
            if (keyCode == 256) {
                itemSearch.setFocused(false);
                setFocused(null);
                if (itemSearch.getValue().isBlank()) searchExpanded = false;
                return true;
            }
            String before = itemSearch.getValue();
            itemSearch.keyPressed(keyCode, scanCode, modifiers);
            if (!before.equals(itemSearch.getValue())) sendItemView();
            return true; // Keep inventory shortcuts (notably E) out of the edit box.
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override public boolean charTyped(char codePoint, int modifiers) {
        if (BagUiPackets.ClientState.emergencyOptions() || treasurePanel!=null) return true;
        if (renameTarget >= 0) return renameInput.charTyped(codePoint, modifiers);
        if (showRoomDirectory && roomSearch.isFocused()) {
            String before = roomSearch.getValue();
            boolean handled = roomSearch.charTyped(codePoint, modifiers);
            if (!before.equals(roomSearch.getValue())) directoryScroll = 0;
            return handled;
        }
        if (itemSearch != null && itemSearch.isFocused() && (!menu.isLostTab()||menu.isMeTab())) {
            String before = itemSearch.getValue();
            boolean handled = itemSearch.charTyped(codePoint, modifiers);
            if (!before.equals(itemSearch.getValue())) sendItemView();
            return handled;
        }
        return super.charTyped(codePoint, modifiers);
    }

    private boolean recoveryView() {
        return menu.isLostTab() && !menu.isMeTab();
    }

    private boolean hasSearchQuery() {
        return itemSearch.visible && !itemSearch.getValue().isBlank();
    }

    private void clearItemSearch() {
        if (itemSearch.getValue().isEmpty()) return;
        itemSearch.setValue("");
        sendItemView();
    }

    private void sendItemView() {
        if ((!menu.isLostTab()||menu.isMeTab())) PacketDistributor.sendToServer(new BagUiPackets.InventoryView(itemSearch.getValue(),0));
    }

    /** Default: matching only. Hold Shift: move all eligible main-inventory items. */
    private void transfer(boolean toBag) {
        boolean all = Screen.hasShiftDown();
        action(toBag
                ? (all ? ReadOnlyBagMenu.TRANSFER_TO_BAG_ALL : ReadOnlyBagMenu.TRANSFER_TO_BAG)
                : (all ? ReadOnlyBagMenu.TRANSFER_TO_PLAYER_ALL : ReadOnlyBagMenu.TRANSFER_TO_PLAYER));
    }

    private void action(int id) {
        if(menu.isMeTab()&&id>=ReadOnlyBagMenu.SCROLL_TO_ROW_BASE){
            PacketDistributor.sendToServer(new com.adventurersbag.compat.MePackets.Action(menu.containerId,3,id-ReadOnlyBagMenu.SCROLL_TO_ROW_BASE));return;
        }
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
        }
    }

    private int thumbTop() {
        int available = TRACK_HEIGHT - THUMB_HEIGHT;
        if (menu.getMaxFirstRow() <= 0) return topPos + TRACK_Y;
        return topPos + TRACK_Y + Math.round((float) menu.getFirstRow() * available / menu.getMaxFirstRow());
    }

    private void dragTo(double mouseY) {
        int maximum = menu.getMaxFirstRow();
        if (maximum <= 0) return;
        double progress = (mouseY - (topPos + TRACK_Y) - THUMB_HEIGHT / 2.0)
                / (TRACK_HEIGHT - THUMB_HEIGHT);
        int row = Math.max(0, Math.min(maximum, (int) Math.round(progress * maximum)));
        if (row != menu.getFirstRow()) action(ReadOnlyBagMenu.SCROLL_TO_ROW_BASE + row);
    }

    private boolean inArrow(double x, double y, int arrowX) {
        return x >= leftPos + arrowX && x < leftPos + arrowX + ARROW_SIZE
                && y >= topPos + ARROW_Y && y < topPos + ARROW_Y + ARROW_SIZE;
    }

    private List<BagUiPackets.RoomEntry> favoriteSource,favoriteCache=List.of();
    private List<BagUiPackets.RoomEntry> favoriteRooms(){
        var rooms=BagUiPackets.ClientState.rooms();
        if(rooms!=favoriteSource){favoriteSource=rooms;favoriteCache=rooms.stream().filter(r->r.favoriteOrder()>=0).sorted(java.util.Comparator.comparingInt(BagUiPackets.RoomEntry::favoriteOrder)).limit(6).toList();}
        return favoriteCache;
    }
    private boolean favoriteTooltip(GuiGraphics graphics,int mouseX,int mouseY){
        var favorites=favoriteRooms();
        for(int i=0;i<favorites.size();i++)if(inArrow(mouseX,mouseY,8+i*15)){
            graphics.renderTooltip(font,List.of(Component.literal(favorites.get(i).name()),Component.literal("Click: enter room · Right-click: remove favorite")),java.util.Optional.empty(),mouseX,mouseY);return true;
        }
        return false;
    }
    private void favorite(BagUiPackets.RoomEntry room,boolean enter){
        PacketDistributor.sendToServer(new BagUiPackets.FavoriteRoom(menu.containerId,room.x(),room.z(),enter));
    }
    private BagUiPackets.RoomEntry selectedDirectoryRoom(){
        var rooms=BagUiPackets.ClientState.rooms();
        return highlightedRoom>=0&&highlightedRoom<rooms.size()&&menu.getSelectedRoomIndex()==highlightedRoom?rooms.get(highlightedRoom):null;
    }
    private void favoriteStar(GuiGraphics g,int x,int y,int size,boolean selected){
        if(!selected)g.setColor(.55F,.55F,.55F,.65F);
        g.blit(FAVORITE_STAR,x,y,size,size,0,0,16,16,16,16);
        if(!selected){g.flush();g.setColor(1,1,1,1);}
    }
    private void drawFavorites(GuiGraphics g){
        var favorites=favoriteRooms();
        for(int i=0;i<favorites.size();i++){
            int x=leftPos+8+i*15,y=topPos+ARROW_Y;
            drawRaisedPanel(g,x,y,ARROW_SIZE,ARROW_SIZE);
            drawRoomIcon(g, favorites.get(i), x + 1, y + 1, 10);
        }
    }
    static void drawRoomIcon(GuiGraphics graphics, BagUiPackets.RoomEntry room, int x, int y, int size) {
        var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(room.icon())
                .orElse(net.minecraft.world.item.Items.OAK_DOOR);
        VanillaBagIcons.draw(graphics, item.getDefaultInstance(), x, y, size);
    }

    private static int roomThumbHeight(int count){return Math.max(12,Math.min(ROOM_TRACK_H,ROOM_TRACK_H*DIRECTORY_VISIBLE/Math.max(1,count)));}
    private void dragRoomScrollbar(double mouseY){
        int count=visibleRooms().size(),max=Math.max(0,count-DIRECTORY_VISIBLE),height=roomThumbHeight(count);
        if(max==0){directoryScroll=0;return;}
        double offset=(mouseY-topPos-ROOM_TRACK_Y-height/2.0)/(ROOM_TRACK_H-height);
        directoryScroll=(int)Math.round(Math.max(0,Math.min(1,offset))*max);
    }

    private boolean inEnter(double x, double y) {
        return x >= leftPos + ENTER_X && x < leftPos + ENTER_X + ENTER_SIZE
                && y >= topPos + ENTER_Y && y < topPos + ENTER_Y + ENTER_SIZE;
    }

    private boolean hit(double mx,double my,int x,int y,int w,int h) {
        return mx>=leftPos+x && mx<leftPos+x+w && my>=topPos+y && my<topPos+y+h;
    }

    private int navigationTab(double mx, double my) {
        return navigationTabAt(mx - leftPos, my - topPos);
    }

    static int navigationTabAt(double x, double y) {
        if (x < TAB_X || x >= TAB_X + TAB_SIZE) return -1;
        int[] navigationTabs = navigationTabs();
        for (int row = 0; row < navigationTabs.length; row++) {
            int top = TAB_Y + row * TAB_STEP;
            if (y >= top && y < top + TAB_SIZE) return navigationTabs[row];
        }
        return -1;
    }

    public void restoreMeSearch(String search) {
        itemSearch.setValue(search);
        searchExpanded = true;
    }

    public void openNavigation(int tab) {
        if (tab == com.adventurersbag.crafting.CraftingPackets.RETURN_RENAME) {
            beginRename(BagUiPackets.Rename.BAG);
            return;
        }
        if (tab == com.adventurersbag.crafting.CraftingPackets.RETURN_SEARCH) {
            expandSearch();
            return;
        }
        if(tab==4){PacketDistributor.sendToServer(new com.adventurersbag.crafting.CraftingPackets.Request(menu.containerId,0,"",false));return;}
        if(tab==3){
            if (com.adventurersbag.treasure.TreasureConfig.allowsTreasureTransfers())
                PacketDistributor.sendToServer(new com.adventurersbag.treasure.TreasurePackets.Request(menu.containerId));
            return;
        }
        closeTreasure();
        if (renameTarget >= 0) finishRename();
        if (tab == 2) {
            if (!showRoomDirectory) toggleDirectory();
        } else {
            if (showRoomDirectory) toggleDirectory();
            if (menu.isLostTab()) {
                clearItemSearch();
                action(ReadOnlyBagMenu.OPEN_ITEMS);
            }
            itemSearch.visible = true;
        }
    }

    private void expandSearch() {
        searchExpanded = true;
        itemSearch.visible = true;
        setFocused(itemSearch);
        itemSearch.setFocused(true);
    }

    @Override public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (BagUiPackets.ClientState.emergencyOptions()) {
            if (button == 0) {
                int choice = hit(mouseX, mouseY, 17, 84, 168, 20) ? 1
                        : hit(mouseX, mouseY, 17, 108, 168, 20) ? 2
                        : !BagUiPackets.ClientState.emergencyDimensionLabel().isEmpty()
                            && hit(mouseX, mouseY, 17, 132, 168, 20) ? 3 : 0;
                if (choice != 0) {
                    BagUiPackets.ClientState.dismissEmergency();
                    PacketDistributor.sendToServer(new BagUiPackets.EmergencyChoice(choice));
                } else if (hit(mouseX, mouseY, 54, 157, 94, 16)) {
                    BagUiPackets.ClientState.dismissEmergency();
                }
            }
            return true; // Never click through the modal into an inventory slot.
        }
        if (renameTarget >= 0) {
            // Editing is modal; never forward a click to an inventory slot.
            if (renameInput.mouseClicked(mouseX,mouseY,button)) return true;
            if (saveName.mouseClicked(mouseX,mouseY,button)) return true;
            if (cancelName.mouseClicked(mouseX,mouseY,button)) return true;
            return true;
        }
        if (menu.isMeTab() && menu.canMoveToBag() && !showRoomDirectory && treasurePanel == null && button == 0) {
            if (hit(mouseX, mouseY, 78, 3, 14, 14)) {
                choosingMeImport = !choosingMeImport && menu.getCarried().isEmpty();
                awaitingMeImport = false;
                return true;
            }
            if (choosingMeImport && hoveredSlot != null && hoveredSlot.index < 54
                    && hit(mouseX, mouseY, hoveredSlot.x, hoveredSlot.y, 16, 16)) {
                if (!menu.mePreviewItem(hoveredSlot.index).isEmpty() && menu.getCarried().isEmpty() && !awaitingMeImport) {
                    awaitingMeImport = true;
                    PacketDistributor.sendToServer(new com.adventurersbag.compat.MePackets.ImportRequest(
                            menu.containerId, hoveredSlot.index, 0, 0, false));
                }
                return true;
            }
        }
        if (button == 0 && inEnter(mouseX, mouseY)) {
            action(ReadOnlyBagMenu.ENTER_BAG);
            return true;
        }
        int storageButton = storageButtonAt(mouseX, mouseY);
        if (!menu.isLostTab() && button == 1 && storageButton == ReadOnlyBagMenu.OPEN_ME) {
            action(ReadOnlyBagMenu.BAG_TO_ME_ALL);
            return true;
        }
        if (storageButton >= 0) {
            if (button == 0 && menu.getCarried().isEmpty()) {
                choosingMeImport = awaitingMeImport = false;
                clearItemSearch();
                itemSearch.setFocused(false);
                action(storageButton);
            }
            return true;
        }
        int tab = navigationTab(mouseX,mouseY);
        if (tab >= 0) {
            if (button == 0) openNavigation(tab);
            return true;
        }
        var favorites=favoriteRooms();
        for(int i=0;i<favorites.size();i++)if(inArrow(mouseX,mouseY,8+i*15)){
            if(button==0||button==1)favorite(favorites.get(i),button==0);return true;
        }
        if(treasurePanel!=null){
            if(mouseY>=topPos+140)return super.mouseClicked(mouseX,mouseY,button);
            if(!treasurePanel.click(mouseX,mouseY,leftPos,topPos,button))closeTreasure();
            return true;
        }
        if (showRoomDirectory) {
            if(showRoomTags){
                if(button==0&&hit(mouseX,mouseY,175,2,22,15)){showRoomTags=false;return true;}
                if(button==0)for(int i=0;i<visibleRoomTagCount();i++)if(hit(mouseX,mouseY,12,38+i*26,178,22)){
                    PacketDistributor.sendToServer(new com.adventurersbag.rooms.RoomTagPackets.Action(menu.containerId,i));return true;
                }
                return true;
            }
            if (button == 0 && menu.ownerControls() && hit(mouseX, mouseY, 95, 2, 52, 15)) {
                manageRooms = !manageRooms;
                return true;
            }
            if (button == 0 && manageRooms && menu.ownerControls() && hit(mouseX, mouseY, 151, 2, 18, 15)) {
                PacketDistributor.sendToServer(new com.adventurersbag.network.BagAccessPackets.Action(menu.containerId, 0, ""));
                return true;
            }
            if(button==0&&hit(mouseX,mouseY,29,106,17,18)){
                var room=selectedDirectoryRoom();if(room!=null)favorite(room,false);return true;
            }
            if(manageRooms&&button==0&&hit(mouseX,mouseY,49,106,17,18)){showRoomTags=true;roomSearch.setFocused(false);PacketDistributor.sendToServer(new com.adventurersbag.rooms.RoomTagPackets.Action(menu.containerId,4));return true;}
            if(MeService.installed()&&manageRooms&&button==0&&hit(mouseX,mouseY,9,106,17,18)){
                PacketDistributor.sendToServer(new com.adventurersbag.compat.MePackets.Action(menu.containerId,0,0));return true;
            }
            if (button != 0) return true;
            if(hit(mouseX,mouseY,ROOM_TRACK_X-1,ROOM_TRACK_Y,9,ROOM_TRACK_H)){
                draggingRoomScrollbar=true;dragRoomScrollbar(mouseY);return true;
            }
            if (hit(mouseX,mouseY,175,2,22,15)) { toggleDirectory(); return true; }
            if (hit(mouseX,mouseY,166,21,23,17)) {
                roomSearch.setValue("");
                directoryScroll=0;
                setFocused(roomSearch);
                roomSearch.setFocused(true);
                return true;
            }
            if (hit(mouseX,mouseY,12,21,151,17)) {
                roomSearch.mouseClicked(mouseX,mouseY,button);
                setFocused(roomSearch);
                roomSearch.setFocused(true);
                return true; // Never forward directory search clicks to bag slots.
            }
            if (mouseY >= topPos + 140) return super.mouseClicked(mouseX,mouseY,button);
            List<IndexedRoom> results = visibleRooms();
            for (int row = 0; row < DIRECTORY_VISIBLE; row++) {
                int index = directoryScroll + row;
                if (index >= results.size()) break;
                if (hit(mouseX,mouseY,9,41+row*22,174,20)) {
                    highlightedRoom = results.get(index).index();
                    PacketDistributor.sendToServer(new BagUiPackets.RoomAction(highlightedRoom, mouseX >= leftPos + 147));
                    return true;
                }
            }
            // Selection must be confirmed by the server before rename or travel.
            if (highlightedRoom >= 0 && menu.getSelectedRoomIndex() == highlightedRoom) {
                if (manageRooms && hit(mouseX,mouseY,97,106,51,18)) {
                    beginRename(BagUiPackets.Rename.ROOM);
                    return true;
                }
                if (hit(mouseX,mouseY,151,106,44,18)) {
                    PacketDistributor.sendToServer(new BagUiPackets.RoomAction(highlightedRoom,true));
                    return true;
                }
            }
            return true;
        }
        if (!recoveryView() && hit(mouseX,mouseY,SORT_X,3,22,14) && button == 1) {
            itemSort = itemSort % 3 + 1;
            return true;
        }
        if (button == 0) {
            if (!recoveryView() && !searchExpanded && hit(mouseX, mouseY, SEARCH_X, 3, 14, 14)) {
                expandSearch();
                return true;
            }
            if (hasSearchQuery() && hit(mouseX, mouseY, CLEAR_SEARCH_X, 3, 11, 14)) {
                clearItemSearch();
                return true;
            }
            if (!menu.isLostTab() && hit(mouseX,mouseY,78,3,14,14)) { beginRename(BagUiPackets.Rename.BAG); return true; }
            if (!recoveryView() && hit(mouseX,mouseY,SORT_X,3,22,14)) {
                // Sort is a one-shot physical reorder, never a persistent view mode.
                // Clear the search first so an item cannot move behind a
                // filtered cursor or a pinned logical-slot mapping.
                if (itemSearch != null && !itemSearch.getValue().isBlank()) return true;
                action(ReadOnlyBagMenu.SORT_NAME_ONCE + itemSort - 1);
                return true;
            }
            if (!recoveryView() && inArrow(mouseX, mouseY, UP_X)) { transfer(true); return true; }
            if (!recoveryView() && inArrow(mouseX, mouseY, DOWN_X)) { transfer(false); return true; }
            if (mouseX >= leftPos + TRACK_X - 2 && mouseX < leftPos + TRACK_X + 12
                    && mouseY >= topPos + TRACK_Y && mouseY <= topPos + TRACK_Y + TRACK_HEIGHT) {
                draggingScrollbar = true;
                dragTo(mouseY);
                return true;
            }
        }
        // Clicking outside Find releases keyboard focus without clearing the
        // filter. This restores normal inventory shortcuts and Escape behavior.
        if (itemSearch != null && itemSearch.isFocused()
                && !hit(mouseX, mouseY, SEARCH_X, 3, 53, 14)) {
            itemSearch.setFocused(false);
            setFocused(null);
            if (itemSearch.getValue().isBlank()) searchExpanded = false;
        }
        if (!menu.isLostTab() && menu.hasMeLink() && Screen.hasAltDown() && button == 1
                && hoveredSlot != null && hoveredSlot.index < com.adventurersbag.menu.BagPageLayout.SLOTS_PER_PAGE
                && hit(mouseX, mouseY, hoveredSlot.x, hoveredSlot.y, 16, 16)) {
            action(ReadOnlyBagMenu.BAG_TO_ME_SLOT_BASE + hoveredSlot.index);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if(draggingRoomScrollbar&&button==0&&showRoomDirectory&&!showRoomTags){dragRoomScrollbar(mouseY);return true;}
        if (draggingScrollbar && button == 0) {
            dragTo(mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if(draggingRoomScrollbar&&button==0){draggingRoomScrollbar=false;return true;}
        if (draggingScrollbar && button == 0) {
            draggingScrollbar = false;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (renameTarget >= 0 || treasurePanel!=null || showRoomTags) return true;
        if(showRoomDirectory) {
            if (mouseY >= topPos + 140) return super.mouseScrolled(mouseX,mouseY,scrollX,scrollY);
            if(scrollY==0) return true;
            int maximum=Math.max(0,visibleRooms().size()-DIRECTORY_VISIBLE);
            directoryScroll=Math.max(0,Math.min(maximum,directoryScroll+(scrollY>0?-1:1)));
            return true;
        }
        if (mouseX >= leftPos && mouseX < leftPos + 192
                && mouseY >= topPos + 17 && mouseY < topPos + 125 && scrollY != 0) {
            action(scrollY > 0 ? ReadOnlyBagMenu.SCROLL_UP : ReadOnlyBagMenu.SCROLL_DOWN);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        itemSearch.visible = searchExpanded && !recoveryView() && !showRoomDirectory && treasurePanel == null && renameTarget < 0;
        if (!itemSearch.visible && itemSearch.isFocused()) {
            itemSearch.setFocused(false);
            if (getFocused() == itemSearch) setFocused(null);
        }
        // Modal widgets must be rendered exactly once, above all slots. Hide them
        // only for the normal container render; restore visibility immediately.
        boolean modal = renameTarget >= 0;
        boolean directory = showRoomDirectory && !modal;
        if (modal) {
            renameInput.visible = false;
            saveName.visible = false;
            cancelName.visible = false;
        }
        if (directory) roomSearch.visible = false;
        // Do not scissor the entire screen. That clips the GUI background and
        // other mods' overlays, leaving the world visible through Rooms.
        // renderSlot below suppresses only the hidden bag slot sprites.
        super.render(graphics, mouseX, mouseY, partialTick);
        if (modal) {
            renameInput.visible = true;
            saveName.visible = true;
            cancelName.visible = true;
        }
        if (directory) roomSearch.visible = !showRoomTags;
        int hoveredTab = navigationTab(mouseX, mouseY);
        if (BagUiPackets.ClientState.emergencyOptions()) {
            graphics.flush();
            graphics.pose().pushPose();
            graphics.pose().translate(0, 0, 350);
            drawEmergencyDialog(graphics);
            graphics.flush();
            graphics.pose().popPose();
            return;
        }
        if(treasurePanel!=null){
            graphics.flush();graphics.pose().pushPose();graphics.pose().translate(0,0,300);
            drawNavigationTabs(graphics);treasurePanel.render(graphics,font,leftPos,topPos,mouseX,mouseY);
            favoriteTooltip(graphics,mouseX,mouseY);
            graphics.flush();graphics.pose().popPose();return;
        }
        if (directory || modal) {
            // GuiGraphics batches item sprites/count labels; without flushing,
            // those queued vertices can appear above our opaque modal overlay.
            // Flush the underlying container before drawing foreground widgets.
            graphics.flush();
            graphics.pose().pushPose();
            graphics.pose().translate(0, 0, 300);
            if (directory) {
                drawNavigationTabs(graphics);
                drawRoomDirectory(graphics);
                if(!showRoomTags)roomSearch.render(graphics, mouseX, mouseY, partialTick);
                if (!showRoomTags && manageRooms && menu.ownerControls() && hit(mouseX, mouseY, 151, 2, 18, 15))
                    graphics.renderTooltip(font, Component.literal("Bag Settings & Permissions"), mouseX, mouseY);
                if(showRoomTags&&hit(mouseX,mouseY,150,2,17,15))graphics.renderTooltip(font,font.split(Component.literal(com.adventurersbag.rooms.RoomTagPackets.message(menu.containerId,menu.getSelectedRoomX(),menu.getSelectedRoomZ())),190),mouseX,mouseY);
                else if(hit(mouseX,mouseY,29,106,17,18))graphics.renderTooltip(font,Component.literal(selectedDirectoryRoom()!=null&&selectedDirectoryRoom().favoriteOrder()>=0?"Remove favorite room":"Favorite selected room (up to six)"),mouseX,mouseY);
                else if(manageRooms&&hit(mouseX,mouseY,49,106,17,18))graphics.renderTooltip(font,Component.literal("Edit selected room tags"),mouseX,mouseY);
                else if(MeService.installed()&&manageRooms&&hit(mouseX,mouseY,9,106,17,18))graphics.renderTooltip(font,Component.literal("Find ME interface now (automatic discovery is enabled)"),mouseX,mouseY);
            }
            if(directory&&!modal)favoriteTooltip(graphics,mouseX,mouseY);
            if (modal) {
                drawRenameDialog(graphics);
                renameInput.render(graphics, mouseX, mouseY, partialTick);
                saveName.render(graphics, mouseX, mouseY, partialTick);
                cancelName.render(graphics, mouseX, mouseY, partialTick);
            }
            graphics.pose().popPose();
            graphics.flush();
            return;
        }
        drawStorageStatus(graphics);
        String transferStatus = BagUiPackets.ClientState.transferStatus(menu.containerId);
        renderTooltip(graphics, mouseX, mouseY);
        if (favoriteTooltip(graphics, mouseX, mouseY)) return;
        int storageButton = storageButtonAt(mouseX, mouseY);
        if (storageButton == ReadOnlyBagMenu.OPEN_ME) {
            String status = com.adventurersbag.compat.MePackets.status(menu.containerId);
            String label = menu.isMeTab() && !status.equals("ME Network") ? "ME Network — " + status : "ME Network";
            if (!menu.isLostTab()) label += "\nRight-click: send all bag items to ME\nAlt + right-click a slot: send that slot";
            graphics.renderTooltip(font, font.split(Component.literal(label), 170), mouseX, mouseY);
        } else if (storageButton == ReadOnlyBagMenu.RECOVERY_ME) {
            graphics.renderTooltip(font, List.of(Component.literal("Lost & Found"),
                    Component.literal("Items the bag could not deliver to storage")), java.util.Optional.empty(), mouseX, mouseY);
        } else if (hoveredTab >= 0) {
            graphics.renderTooltip(font, Component.literal(new String[]{"Items","","Rooms","Treasure","Crafting"}[hoveredTab]), mouseX,mouseY);
        } else if (menu.isMeTab() && menu.canMoveToBag() && hit(mouseX, mouseY, 78, 3, 14, 14)) {
            graphics.renderTooltip(font, Component.literal(choosingMeImport ? "Cancel item selection" : "Move to Bag…"), mouseX, mouseY);
        } else if (!recoveryView() && !searchExpanded && hit(mouseX, mouseY, SEARCH_X, 3, 14, 14)) {
            graphics.renderTooltip(font, Component.literal("Search items"), mouseX, mouseY);
        } else if (hasSearchQuery() && hit(mouseX, mouseY, CLEAR_SEARCH_X, 3, 11, 14)) {
            graphics.renderTooltip(font, Component.literal("Clear search"), mouseX, mouseY);
        } else if (!menu.isLostTab() && hit(mouseX,mouseY,7,3,68,14)) {
            String name = BagUiPackets.ClientState.bag();
            if (!name.isBlank()) graphics.renderTooltip(font, Component.literal(name), mouseX, mouseY);
        } else if (!menu.isLostTab() && hit(mouseX,mouseY,78,3,14,14)) {
            graphics.renderTooltip(font, Component.literal("Rename bag: " + BagUiPackets.ClientState.bag()), mouseX,mouseY);
        } else if (!recoveryView() && hit(mouseX,mouseY,SORT_X,3,22,14)) {
            graphics.renderTooltip(font, Component.literal("Sort once: " + sortName() + " (right-click to choose mode; clear Find first)"), mouseX, mouseY);
        } else if (inEnter(mouseX, mouseY)) {
            graphics.renderTooltip(font, Component.literal(menu.isInsideBag() ? "Leave this bag" : "Enter this bag"), mouseX, mouseY);
        } else if (!recoveryView() && inArrow(mouseX, mouseY, UP_X)) {
            renderTransferTooltip(graphics, mouseX, mouseY, "Store matching items", transferStatus);
        } else if (!recoveryView() && inArrow(mouseX, mouseY, DOWN_X)) {
            renderTransferTooltip(graphics, mouseX, mouseY, "Take matching items", transferStatus);
        }
    }

    private void renderTransferTooltip(GuiGraphics graphics, int mouseX, int mouseY, String label, String status) {
        var lines = new java.util.ArrayList<Component>(List.of(Component.literal(label),
                Component.literal("Shift + click: Move all"),
                Component.literal("Leaves hotbar slots untouched")));
        if (!status.isEmpty()) lines.add(Component.literal(status));
        graphics.renderTooltip(font, lines, java.util.Optional.empty(), mouseX, mouseY);
    }

    @Override protected boolean isHovering(int x, int y, int width, int height, double mouseX, double mouseY) {
        if ((showRoomDirectory || treasurePanel != null || renameTarget >= 0)
                && y >= 18 && y <= 108 && width == 16 && height == 16) return false;
        return super.isHovering(x, y, width, height, mouseX, mouseY);
    }

    private void drawStorageStatus(GuiGraphics graphics) {
        String message = null;
        if (menu.isMeTab() && com.adventurersbag.compat.MePackets.status(menu.containerId).startsWith("Offline")) {
            message = "ME Network offline";
        } else if (hasSearchQuery() || recoveryView() || menu.isMeTab()) {
            for (int slot = 0; slot < com.adventurersbag.menu.BagPageLayout.SLOTS_PER_PAGE; slot++)
                if (menu.isMeTab() ? menu.mePreviewCount(slot) > 0 : menu.getSlot(slot).hasItem()) return;
            message = recoveryView() ? "No recovered items" : hasSearchQuery() ? "No matching items" : "ME storage is empty";
        }
        if (message == null) return;
        int textWidth = font.width(message);
        int x = leftPos + 88 - textWidth / 2, y = topPos + 65;
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, 200);
        graphics.fill(x - 6, y - 4, x + textWidth + 6, y + 12, 0xEF202329);
        graphics.drawString(font, message, x, y, 0xFFFFFFFF, false);
        graphics.pose().popPose();
    }

    @Override protected void renderTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        if (!recoveryView() && hoveredSlot != null && hoveredSlot.index < com.adventurersbag.menu.BagPageLayout.SLOTS_PER_PAGE
                && menu.getCarried().isEmpty()) {
            int index = hoveredSlot.index;
            var stack = menu.isMeTab() ? menu.mePreviewItem(index) : hoveredSlot.getItem();
            long count = menu.isMeTab() ? menu.mePreviewCount(index) : menu.expandedStoredCount(index);
            if (!stack.isEmpty() && (menu.isMeTab() || count > stack.getMaxStackSize())) {
                var tooltip = new java.util.ArrayList<>(getTooltipFromItem(minecraft, stack));
                tooltip.add(Component.literal("Stored: " + java.text.NumberFormat.getIntegerInstance().format(count)));
                graphics.renderTooltip(font, tooltip, stack.getTooltipImage(), stack, mouseX, mouseY);
                return;
            }
            if (menu.isMeTab()) {
                if (count > 0) graphics.renderTooltip(font, Component.literal("ME item preview unavailable"), mouseX, mouseY);
                return;
            }
        }
        super.renderTooltip(graphics, mouseX, mouseY);
    }

    @Override protected void renderSlot(GuiGraphics graphics, Slot slot) {
        // Hide only the bag item sprites/counts underneath Rooms or Rename.
        // Never clip the entire screen: JEI and the frame must still render.
        if ((showRoomDirectory || treasurePanel!=null || renameTarget >= 0)
                && slot.index >= 0 && slot.index < 54) return;
        if (slot.index >= 0 && slot.index < 54) {
            if (menu.isMeTab()) {
                var preview = menu.mePreviewItem(slot.index);
                long count = menu.mePreviewCount(slot.index);
                if (!preview.isEmpty()) {
                    drawExpandedSlot(graphics, font, slot, imageWidth, count, true, preview);
                } else if (count > 0) {
                    graphics.drawCenteredString(font, "?", slot.x + 8, slot.y + 4, 0xFFE0E0E0);
                }
                return;
            } else if (!menu.isLostTab() && slot.hasItem()) {
                long stored = menu.expandedStoredCount(slot.index);
                if (stored > slot.getItem().getMaxStackSize()) {
                    drawExpandedSlot(graphics, font, slot, imageWidth, stored);
                    return;
                }
            }
        }
        super.renderSlot(graphics, slot);
    }

    static void drawExpandedSlot(GuiGraphics graphics, net.minecraft.client.gui.Font font,
                                 Slot slot, int imageWidth, long stored) {
        drawExpandedSlot(graphics, font, slot, imageWidth, stored, false);
    }

    static void drawExpandedSlot(GuiGraphics graphics, net.minecraft.client.gui.Font font,
                                 Slot slot, int imageWidth, long stored, boolean network) {
        drawExpandedSlot(graphics, font, slot, imageWidth, stored, network, slot.getItem());
    }

    private static void drawExpandedSlot(GuiGraphics graphics, net.minecraft.client.gui.Font font,
                                         Slot slot, int imageWidth, long stored, boolean network,
                                         net.minecraft.world.item.ItemStack stack) {
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, 100);
        var preview = network && stack.getCount() != 1 ? stack.copyWithCount(1) : stack;
        if (network) {
            // Match AE2's item-key renderer. The actual quantity is drawn separately.
            graphics.renderItem(preview, slot.x, slot.y);
        } else {
            graphics.renderItem(stack, slot.x, slot.y, slot.x + slot.y * imageWidth);
        }
        graphics.renderItemDecorations(font, preview, slot.x, slot.y, "");
        if (stored <= 0) {
            graphics.pose().popPose();
            return;
        }
        String label = compactStoredCount(stored);
        int width = font.width(label);
        float scale = Math.min(1f, 15f / width);
        // The item renderer adds its own depth offset inside the slot.
        graphics.flush();
        graphics.pose().translate(slot.x + 16 - width * scale, slot.y + 16 - font.lineHeight * scale, 180);
        graphics.pose().scale(scale, scale, 1);
        graphics.drawString(font, label, 0, 0, 0xFFFFFFFF, true);
        graphics.pose().popPose();
    }

    private static String compactStoredCount(long count) {
        if (count < 1_000) return Long.toString(count);
        long unit = count >= 1_000_000_000 ? 1_000_000_000 : count >= 1_000_000 ? 1_000_000 : 1_000;
        String suffix = unit == 1_000_000_000 ? "b" : unit == 1_000_000 ? "m" : "k";
        long whole = count / unit;
        long decimal = count % unit / (unit / 10);
        return whole + (whole < 100 && decimal != 0 ? "." + decimal : "") + suffix;
    }


    @Override protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        graphics.blit(BAG_TEXTURE, leftPos, topPos, 0, 0, BAG_PANEL_WIDTH, imageHeight);
        if (!showRoomDirectory && treasurePanel == null) drawNavigationTabs(graphics);
        drawSearchFrames(graphics);
        drawTabsAndNames(graphics);
        if (menu.hasMeLink()) drawStorageButton(graphics, ME_X, VanillaBagIcons.NETWORK, menu.isMeTab());
        if(menu.hasRecoveredItems())drawStorageButton(graphics, RECOVERY_X, VanillaBagIcons.RECOVERY, recoveryView());
        if (menu.hasRecoveredItems()) {
            int x = leftPos + RECOVERY_X + 10, y = topPos + 4;
            graphics.pose().pushPose();
            graphics.pose().translate(0, 0, 250);
            graphics.fill(x, y, x + 3, y + 3, 0xFFFFC44E);
            graphics.pose().popPose();
        }
        if (!recoveryView()) drawIntegratedControls(graphics);
        int tx = leftPos + TRACK_X;
        int ty = thumbTop();
        drawScrollbar(graphics, tx, topPos + TRACK_Y, TRACK_HEIGHT, ty, THUMB_HEIGHT);
        if (!recoveryView()) {
            drawArrow(graphics, UP_X, true, inArrow(mouseX, mouseY, UP_X));
            drawArrow(graphics, DOWN_X, false, inArrow(mouseX, mouseY, DOWN_X));
        }
        drawEnterButton(graphics, inEnter(mouseX, mouseY));
        drawFavorites(graphics);
    }

    static void drawScrollbar(GuiGraphics graphics, int x, int y, int height, int thumbY, int thumbHeight) {
        graphics.fill(x, y, x + 7, y + height, 0xFF555555);
        graphics.fill(x, thumbY, x + 7, thumbY + thumbHeight, 0xFF24272B);
        graphics.fill(x + 1, thumbY + 1, x + 6, thumbY + thumbHeight - 1, 0xFFB7BEC2);
        graphics.fill(x + 2, thumbY + 2, x + 5, thumbY + thumbHeight - 2, 0xFF858E94);
        int middle = thumbY + thumbHeight / 2;
        for (int gripY = middle - 3; gripY <= middle + 3; gripY += 3) {
            graphics.fill(x + 2, gripY, x + 5, gripY + 1, 0xFF4D5459);
        }
    }

    private void drawSearchFrames(GuiGraphics g) {
        if (!searchExpanded && !recoveryView() && !showRoomDirectory && treasurePanel == null && renameTarget < 0) {
            drawSearchButton(g, leftPos + SEARCH_X, topPos + 3);
        }
        if (itemSearch != null && itemSearch.visible) {
            drawDarkInput(g, leftPos + SEARCH_X, topPos + 3, 53, 14);
            if (hasSearchQuery()) g.drawString(font, "×", leftPos + CLEAR_SEARCH_X + 2,
                    topPos + 6, 0xFFFFFFFF, false);
        }
    }

    static void drawSearchButton(GuiGraphics g, int x, int y) {
        drawRaisedPanel(g, x, y, 14, 14);
        g.blit(TOOLBAR_ICONS, x + 2, y + 2, 32, 0, 10, 10);
    }

    private static int visibleRoomTagCount() { return MeService.installed() ? 3 : 2; }

    /** Directory occupies only the bag area: player slots and hotbar stay visible. */
    private void drawRoomDirectory(GuiGraphics g) {
        int x=leftPos,y=topPos;
        // End above y=125: inventory label at y=128 must remain visible.
        drawBagPanelSurface(g, x + 2, y + 1, 197, 124);
        if(showRoomTags){
            g.drawString(font, "Room tags", x + 8, y + 6, 0x404040, false);drawSimpleButton(g,x+175,y+2,22,15,"X");drawSimpleButton(g,x+150,y+2,17,15,"i");
            String[] names={"Bedroom","Treasure","AE2 Room"};
            for(int i=0;i<visibleRoomTagCount();i++){
                int yy=y+38+i*26;drawRaisedPanel(g,x+12,yy,178,22);
                g.fill(x+19,yy+6,x+29,yy+16,0xFF777777);
                if((com.adventurersbag.rooms.RoomTagPackets.flags(menu.containerId,menu.getSelectedRoomX(),menu.getSelectedRoomZ())&(1<<i))!=0){g.fill(x+21,yy+8,x+27,yy+14,0xFF4C9B67);}
                PanelText.draw(g, font,names[i],x+35,yy+7,0xFFFFFFFF,false);
            }
            PanelText.draw(g, font,com.adventurersbag.rooms.RoomTagPackets.matches(menu.containerId,menu.getSelectedRoomX(),menu.getSelectedRoomZ())?"Hover for status":"Loading room tags...",x+12,y+23,0x555555,false);return;
        }
        g.drawString(font, "Rooms", x + 8, y + 6, 0x404040, false);
        if (menu.ownerControls()) drawSimpleButton(g,x+95,y+2,52,15,manageRooms?"Done":"Manage");
        if (manageRooms && menu.ownerControls()) {
            drawSimpleButton(g, x+151, y+2, 18, 15, "");
            g.blit(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("adventurersbag", "textures/gui/permissions_lock.png"),
                    x+154, y+3, 12, 12, 0, 0, 16, 16, 16, 16);
        }
        drawSimpleButton(g,x+175,y+2,22,15,"X");
        drawDarkInput(g,x+12,y+21,151,17);
        drawSimpleButton(g,x+166,y+21,23,17,"X");
        List<IndexedRoom> results=visibleRooms();
        int maximum=Math.max(0,results.size()-DIRECTORY_VISIBLE);
        directoryScroll=Math.max(0,Math.min(directoryScroll,maximum));
        for(int row=0;row<DIRECTORY_VISIBLE;row++) {
            int index=directoryScroll+row, yy=y+41+row*22;
            if(index>=results.size()) break;
            IndexedRoom entry=results.get(index);
            boolean selected=entry.index()==highlightedRoom;
            g.blitSprite(net.minecraft.resources.ResourceLocation.withDefaultNamespace("widget/button"), x + 9, yy, 174, 20);
            if (selected) g.renderOutline(x + 9, yy, 174, 20, 0xFFFFFFFF);
            drawRoomIcon(g, entry.room(), x + 12, yy + 3, 14);
            String label=font.plainSubstrByWidth(entry.room.name(),112);
            PanelText.draw(g,font,label,x+29,yy+6,0xFFFFFFFF,false);
            drawSimpleButton(g, x + 147, yy + 2, 34, 16, "Enter");
        }
        int trackX=x+ROOM_TRACK_X,trackY=y+ROOM_TRACK_Y,thumb=roomThumbHeight(results.size());
        int offset=maximum==0?0:(int)Math.round((ROOM_TRACK_H-thumb)*(double)directoryScroll/maximum);
        drawScrollbar(g, trackX, trackY, ROOM_TRACK_H, trackY + offset, thumb);
        if (results.isEmpty()) centeredModalText(g,"No matching rooms",x+100,y+69);
        boolean confirmed=highlightedRoom>=0 && menu.getSelectedRoomIndex()==highlightedRoom;
        if (manageRooms) {
            drawSimpleButton(g,x+49,y+106,17,18,"");
            VanillaBagIcons.draw(g,VanillaBagIcons.TAG,x+51,y+108,13);
            if (MeService.installed()) CraftingControlIcons.draw(g,x+10,y+107,11,false);
        }
        drawSimpleButton(g,x+29,y+106,17,18,"");
        var favoriteRoom=selectedDirectoryRoom();
        favoriteStar(g,x+31,y+108,13,favoriteRoom!=null&&favoriteRoom.favoriteOrder()>=0);
        if (manageRooms) drawSimpleButton(g,x+97,y+106,51,18,"Rename");
        drawSimpleButton(g,x+151,y+106,44,18,"Enter");
        if (!confirmed) {
            if (manageRooms) g.fill(x+98,y+107,x+147,y+123,0x66C6C6C6);
            g.fill(x+152,y+107,x+194,y+123,0x66C6C6C6);
        }
    }

    private void drawNavigationTabs(GuiGraphics g) {
        int active=treasurePanel!=null?3:showRoomDirectory?2:(menu.isLostTab()?1:0);
        drawNavigationTabs(g, leftPos, topPos, active);
    }

    static void drawNavigationTabs(GuiGraphics g, int leftPos, int topPos, int active) {
        int[] navigationTabs = navigationTabs();
        for (int row = 0; row < navigationTabs.length; row++) {
            int i = navigationTabs[row];
            int x=leftPos+TAB_X,y=topPos+TAB_Y+row*TAB_STEP;
            drawRaisedPanel(g,x,y,TAB_SIZE,TAB_SIZE);
            if(i==0&&active==0)g.blit(OPEN_BAG_ICON,x+1,y+1,16,16,0,0,32,32,32,32);
            else if(i==0)VanillaBagIcons.draw(g,VanillaBagIcons.BAG,x+1,y+1,16);
            else if(i==2)VanillaBagIcons.draw(g,VanillaBagIcons.ROOMS,x+1,y+1,16);
            else if(i==4)VanillaBagIcons.draw(g,VanillaBagIcons.CRAFTING,x+1,y+1,16);
            else VanillaBagIcons.draw(g,VanillaBagIcons.GOLD,x+1,y+1,16);
            if (i==active) g.fill(x+2,y+TAB_SIZE-2,x+TAB_SIZE-2,y+TAB_SIZE-1,0xFF4C9B67);
        }
    }

    private int storageButtonAt(double mouseX, double mouseY) {
        if (showRoomDirectory || treasurePanel != null || renameTarget >= 0) return -1;
        if (menu.hasMeLink() && hit(mouseX, mouseY, ME_X, 3, STORAGE_BUTTON_SIZE, STORAGE_BUTTON_SIZE))
            return ReadOnlyBagMenu.OPEN_ME;
        if (menu.hasRecoveredItems() && hit(mouseX, mouseY, RECOVERY_X, 3, STORAGE_BUTTON_SIZE, STORAGE_BUTTON_SIZE))
            return ReadOnlyBagMenu.RECOVERY_ME;
        return -1;
    }

    private void drawStorageButton(GuiGraphics graphics, int offset, net.minecraft.world.item.ItemStack icon, boolean active) {
        drawStorageButton(graphics, leftPos, topPos, offset, icon, active);
    }

    static void drawStorageButton(GuiGraphics graphics, int leftPos, int topPos, int offset,
                                  net.minecraft.world.item.ItemStack icon, boolean active) {
        int x = leftPos + offset;
        int y = topPos + 3;
        drawRaisedPanel(graphics, x, y, STORAGE_BUTTON_SIZE, STORAGE_BUTTON_SIZE);
        VanillaBagIcons.draw(graphics, icon, x + 1, y + 1, 12);
        if (active) graphics.fill(x + 2, y + 12, x + 12, y + 13, 0xFF4C9B67);
    }

    private void drawTabsAndNames(GuiGraphics g) {
        String name=menu.isMeTab()?(choosingMeImport ? "Select item" : "ME Network"):menu.isLostTab()?"Lost & Found":BagUiPackets.ClientState.bag();
        if (name.isBlank() || name.equals("Adventurer's Bag")) name = "Bag";
        if (font.width(name) > 68) name = font.plainSubstrByWidth(name, 68 - font.width("…")) + "…";
        g.drawString(font, name, leftPos+7, topPos+6, 0x404040, false);
        if (menu.isMeTab() && menu.canMoveToBag()) drawStorageButton(g, 78, VanillaBagIcons.BAG, choosingMeImport);
        else if (!menu.isLostTab()) drawPencilButton(g,leftPos+78,topPos+3);
    }

    private String sortName() {
        return switch(itemSort) {
            case 1 -> "Name A-Z";
            case 2 -> "By Mod";
            case 3 -> "Count, highest first";
            default -> "Original";
        };
    }

    private void drawIntegratedControls(GuiGraphics g) {
        String label = switch (itemSort) {
            case 2 -> "M";
            case 3 -> "#";
            default -> "A-Z";
        };
        drawSortButton(g, font, leftPos + SORT_X, topPos + 3, label);
    }

    static void drawPencilButton(GuiGraphics g, int x, int y) {
        drawRaisedPanel(g, x, y, 14, 14);
        g.blit(TOOLBAR_ICONS, x + 2, y + 2, 0, 0, 10, 10);
    }

    static void drawSortButton(GuiGraphics g, net.minecraft.client.gui.Font font, int x, int y, String label) {
        drawRaisedPanel(g, x, y, 22, 14);
        g.drawCenteredString(font, label, x + 11, y + 3, 0xFFE0E0E0);
    }

    private void drawRenameDialog(GuiGraphics g) {
        int x=leftPos+17,y=topPos+26;
        g.fill(x-2,y-2,x+168,y+75,0xFF171B20);
        g.fill(x,y,x+166,y+73,0xFF424A51);
        g.drawString(font,renameTarget==BagUiPackets.Rename.BAG ? "Rename Bag" : "Rename Room",x+7,y+7,0xFFFFFFFF,false);
        drawDarkInput(g,leftPos+23,topPos+47,156,20);
    }

    private void drawEmergencyDialog(GuiGraphics g) {
        // Text uses a single unshadowed pass. Flush before restoring the pose;
        // queued glyphs must not be rendered with a different transform.
        int x = leftPos, y = topPos;
        g.fill(x + 7, y + 31, x + 195, y + 178, 0xFF202329);
        g.fill(x + 10, y + 34, x + 192, y + 175, 0xFFB6BBC0);
        centeredModalText(g, "No safe return location", x + 101, y + 43);
        centeredModalText(g, "Choose an emergency exit", x + 101, y + 60);
        drawSimpleButton(g, x + 17, y + 84, 168, 20, "The Gray Land");
        drawSimpleButton(g, x + 17, y + 108, 168, 20, "Overworld Spawn");
        String dimension = BagUiPackets.ClientState.emergencyDimensionLabel();
        if (!dimension.isEmpty()) {
            drawSimpleButton(g, x + 17, y + 132, 168, 20, dimension);
        } else {
            g.fill(x + 17, y + 132, x + 185, y + 152, 0xFF939393);
            centeredModalText(g, "No dimension checkpoint", x + 101, y + 138);
        }
        drawSimpleButton(g, x + 54, y + 157, 94, 16, "Stay in Bag");
        g.flush();
    }

    private void centeredModalText(GuiGraphics g, String text, int cx, int top) {
        PanelText.draw(g, font, text, cx - font.width(text) / 2, top, 0xFF202329, false);
    }

    private void drawSimpleButton(GuiGraphics g,int x,int y,int w,int h,String text) {
        drawRaisedPanel(g, x, y, w, h);
        PanelText.draw(g, font, text, x + (w - font.width(text)) / 2, y + (h - font.lineHeight) / 2, 0xFFFFFFFF, false);
    }

    static void drawRaisedPanel(GuiGraphics g, int x, int y, int w, int h) {
        drawButtonSprite(g, x, y, w, h, false);
    }

    private static final ResourceLocation BUTTON = ResourceLocation.withDefaultNamespace("widget/button");
    private static final ResourceLocation HOVERED_BUTTON = ResourceLocation.withDefaultNamespace("widget/button_highlighted");

    private static void drawButtonSprite(GuiGraphics g, int x, int y, int w, int h, boolean hover) {
        g.blitSprite(hover ? HOVERED_BUTTON : BUTTON, x, y, w, h);
    }

    private void drawDarkInput(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0xFF373737);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF262626);
        g.fill(x + 1, y + h - 1, x + w, y + h, 0xFFFFFFFF);
        g.fill(x + w - 1, y + 1, x + w, y + h, 0xFFFFFFFF);
    }

    private void drawEnterButton(GuiGraphics graphics, boolean hover) {
        drawEnterButton(graphics, leftPos + ENTER_X, topPos + ENTER_Y, hover);
    }

    static void drawEnterButton(GuiGraphics graphics, int x, int y, boolean hover) {
        drawButtonSprite(graphics, x, y, ENTER_SIZE, ENTER_SIZE, hover);
        VanillaBagIcons.draw(graphics, VanillaBagIcons.DOOR, x + 1, y + 1, 13);
    }

    private void drawArrow(GuiGraphics graphics, int relativeX, boolean up, boolean hover) {
        drawArrow(graphics, leftPos + relativeX, topPos + ARROW_Y, up, hover);
    }

    static void drawArrow(GuiGraphics graphics, int x, int y, boolean up, boolean hover) {
        drawButtonSprite(graphics, x, y, ARROW_SIZE, ARROW_SIZE, hover);
        int color = up ? 0xFF4C9B67 : 0xFFB95B53;
        int center = x + 6;
        int tip = up ? y + 3 : y + 8;
        for (int i = 0; i < 4; i++) {
            int yy = up ? tip + i : tip - i;
            graphics.fill(center - i, yy, center + i + 1, yy + 1, color);
        }
        graphics.fill(center - 1, up ? y + 6 : y + 3,
                center + 2, up ? y + 9 : y + 6, color);
    }

    @Override protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        // Name editing is deliberately available from the lower toolbar.

        int labelX = 8 + favoriteRooms().size() * 15;
        graphics.drawString(font, favoriteRooms().size() > 3 ? "Inventory" : "Your Inventory", labelX, inventoryLabelY, 0x404040, false);
    }
}
