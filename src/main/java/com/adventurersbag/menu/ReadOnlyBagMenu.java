package com.adventurersbag.menu;

import com.adventurersbag.data.BagWorldData;
import com.adventurersbag.network.BagUiPackets;
import com.adventurersbag.item.BagItem;
import com.adventurersbag.dimension.BagTravel;
import com.adventurersbag.dimension.BagUnlockedChunksData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;

/**
 * Standard vanilla slot interactions with a server-controlled scrolling viewport.
 * All scroll/button changes are server-side and synchronized using menu data slots.
 * Expanded counts remain server-owned; cursor stacks always respect item limits.
 */
public final class ReadOnlyBagMenu extends ChestMenu {
    private static final String PREFERRED_ME_TABS = "adventurersbag:preferred_me_tabs";
    public static final int SCROLL_UP = 0;
    public static final int SCROLL_DOWN = 1;
    public static final int TRANSFER_TO_BAG = 2;
    public static final int TRANSFER_TO_PLAYER = 3;
    public static final int TRANSFER_TO_BAG_ALL = 5;
    public static final int TRANSFER_TO_PLAYER_ALL = 6;
    public static final int ENTER_BAG = 7;
    public static final int PREVIOUS_ROOM = 8;
    public static final int NEXT_ROOM = 9;
    public static final int OPEN_ITEMS = 10;
    public static final int OPEN_ME = 17;
    public static final int SORT_NAME_ONCE = 11;
    public static final int SORT_MOD_ONCE = 12;
    public static final int SORT_COUNT_ONCE = 13;
    public static final int LINK_ME=14, RECOVERY_ME=15, UNLINK_ME=16;
    public static final int SCROLL_TO_ROW_BASE = 100;
    public static final int BAG_TO_ME_ALL = 179;
    public static final int BAG_TO_ME_SLOT_BASE = 180;

    private com.adventurersbag.compat.MePackets.State mePreview;

    public void applyMePreview(com.adventurersbag.compat.MePackets.State snapshot) {
        if (page != null || snapshot.menu() != containerId) return;
        mePreview = snapshot.network() ? snapshot : null;
    }

    public ItemStack mePreviewItem(int slot) {
        if (page != null) return getSlot(slot).getItem();
        return mePreview == null ? ItemStack.EMPTY : mePreview.previews().get(slot);
    }

    public long mePreviewCount(int slot) {
        return mePreview == null ? 0 : mePreview.counts().get(slot);
    }

    private int meLinked;
    private int meRefresh;
    private ItemStack importItem = ItemStack.EMPTY;
    private Object importGrid;
    private int importToken;

    public void quoteMeImport(ServerPlayer player, int slot) {
        if (!mayImport(player) || slot < 0 || slot >= BagPageLayout.SLOTS_PER_PAGE) return;
        ItemStack item = page.getItem(slot);
        var network = com.adventurersbag.compat.MeService.linkedNetwork(player, getBagId());
        if (item.isEmpty() || network == null) {
            importItem = ItemStack.EMPTY;
            sendMeImport(player, new BagWorldData.MeImport(0, 0, 0, 0, 0), "Choose an item from an online ME network.");
            return;
        }
        importItem = item.copyWithCount(1);
        importGrid = network.identity();
        importToken++;
        var quote = page.getDatabase().importFromMe(getBagId(), importItem, 0, network);
        sendMeImport(player, quote, "");
    }

    public void confirmMeImport(ServerPlayer player, int token, long amount, boolean singleSlot) {
        if (!mayImport(player) || token != importToken || importItem.isEmpty() || amount <= 0) return;
        var network = com.adventurersbag.compat.MeService.linkedNetwork(player, getBagId());
        importToken++; // A repeated confirmation must never withdraw twice.
        if (network == null || network.identity() != importGrid) {
            sendMeImport(player, new BagWorldData.MeImport(0, 0, 0, 0, 0), "ME link changed. Select the item again.");
            importItem = ItemStack.EMPTY;
            return;
        }
        var result = page.getDatabase().importFromMe(getBagId(), importItem, amount, network, singleSlot);
        if (result.moved() == 0) {
            var quote = page.getDatabase().importFromMe(getBagId(), importItem, 0, network);
            sendMeImport(player, quote, "Availability, bag space, or ME power changed.");
            return;
        }
        sendMeImport(player, result, result.moved() == amount ? "Transfer complete."
                : "ME supplied fewer items than requested.");
        importItem = ItemStack.EMPTY;
        page.network().refresh();
        page.refreshFromDatabase();
        maxFirstRow = page.getMaxFirstRow();
        broadcastChanges();
        com.adventurersbag.compat.MePackets.sendState(player, this, page);
    }

    private boolean mayImport(ServerPlayer player) {
        return page != null && isMeTab() && !player.isSpectator() && stillValid(player)
                && getCarried().isEmpty() && com.adventurersbag.rooms.BagAccess.canBuild(player, getBagId());
    }

    private void sendMeImport(ServerPlayer player, BagWorldData.MeImport quote, String status) {
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                new com.adventurersbag.compat.MePackets.ImportQuote(containerId, importToken, importItem,
                        quote.available(), quote.capacity(), quote.maximum(), quote.slotCapacity(), quote.moved(), status));
    }
    public boolean isMeTab(){return lostTab==2;}
    public boolean hasMeLink(){return meLinked!=0;}
    private final ReadOnlyBagPage page; // null in the client dummy menu
    private int firstRow;
    private int maxFirstRow;
    private int selectedRoomX;
    private int selectedRoomZ;
    private int selectedRoomIndex;
    private boolean initialRoomSelected;
    private int roomCount = 4;
    private int lostTab;
    private final BagQuickCraft quickCraft = new BagQuickCraft();

    /** The client uses an ordinary synced 54-slot backing container. */
    public ReadOnlyBagMenu(int containerId, Inventory playerInventory) {
        super(AdventurersBagMenus.BAG.get(), containerId, playerInventory,
                new SimpleContainer(BagPageLayout.SLOTS_PER_PAGE), 6);
        this.page = null;
        this.maxFirstRow = BagScrollLayout.maxFirstRow(144);
        setupDataSlots();
    }

    public ReadOnlyBagMenu(int containerId, Inventory playerInventory, ReadOnlyBagPage page) {
        super(AdventurersBagMenus.BAG.get(), containerId, playerInventory, page, 6);
        this.page = page;
        page.bindMenu();
        var record = page.getDatabase().getRecord(page.getBagId());
        insideBag = record != null && playerInventory.player.level().dimension().location().equals(record.getDimensionId());
        this.accessLevel = com.adventurersbag.rooms.BagAccess.get(playerInventory.player, page.getBagId()).ordinal();
        this.maxFirstRow = page.getMaxFirstRow();
        setupDataSlots();
        // Initialize selector to the first unlocked room; selection is per open menu.
        if (playerInventory.player instanceof ServerPlayer serverPlayer) selectRoom(serverPlayer, 0);
        for (int index = 0; index < BagPageLayout.SLOTS_PER_PAGE; index++) {
            final int slot = index;
            slots.set(index, new Slot(page, slot, 8 + (slot % 9) * 18, 18 + (slot / 9) * 18) {
                @Override public boolean mayPickup(Player player) {
                    return page.stillValid(player) && page.logicalSlot(slot) >= 0;
                }
                @Override public boolean mayPlace(ItemStack stack) {
                    return page.canPlaceItem(slot, stack);
                }
            });
        }
    }

    private final ExpandedSlotCounts expandedCounts = new ExpandedSlotCounts();

    public int expandedStoredCount(int slot) {
        return expandedCounts.get(page, slot);
    }

    private boolean insideBag;
    private boolean recoveryAvailable;

    public boolean hasRecoveredItems() { return recoveryAvailable; }

    public boolean isInsideBag() { return insideBag; }

    private void setupDataSlots() {
        expandedCounts.register(page, this::addDataSlot);
        addDataSlot(new DataSlot() {
            @Override public int get() {
                if (page == null) return recoveryAvailable ? 1 : 0;
                var extras = page.getExtras();
                return extras.occupiedSlots(getBagId()) > 0 || extras.queued(getBagId()) > 0 ? 1 : 0;
            }
            @Override public void set(int value) { recoveryAvailable = value != 0; }
        });
        addDataSlot(new DataSlot() {
            @Override public int get() { return insideBag ? 1 : 0; }
            @Override public void set(int value) { insideBag = value != 0; }
        });
        addDataSlot(new DataSlot() {
            public int get() { return accessLevel; }
            public void set(int value) { accessLevel = value; }
        });
        addDataSlot(new DataSlot(){public int get(){return meLinked;}public void set(int value){meLinked=value;}});
        addDataSlot(new DataSlot() {
            @Override public int get() { return firstRow; }
            @Override public void set(int value) { firstRow = value; }
        });
        addDataSlot(new DataSlot() {
            @Override public int get() { return maxFirstRow; }
            @Override public void set(int value) { maxFirstRow = value; }
        });
        addDataSlot(new DataSlot() {
            @Override public int get() { return selectedRoomX; }
            @Override public void set(int value) { selectedRoomX = value; }
        });
        addDataSlot(new DataSlot() {
            @Override public int get() { return selectedRoomZ; }
            @Override public void set(int value) { selectedRoomZ = value; }
        });
        addDataSlot(new DataSlot() {
            @Override public int get() { return selectedRoomIndex; }
            @Override public void set(int value) { selectedRoomIndex = value; }
        });
        addDataSlot(new DataSlot() {
            @Override public int get() { return roomCount; }
            @Override public void set(int value) { roomCount = value; }
        });
        addDataSlot(new DataSlot() {
            @Override public int get() { return lostTab; }
            @Override public void set(int value) { lostTab = value; }
        });
    }

    public com.adventurersbag.compat.MeTerminalView networkView() {
        return page == null ? null : page.network();
    }

    public void restorePreferredTab(ServerPlayer player) {
        if (page != null && player.getPersistentData().getCompound(PREFERRED_ME_TABS)
                .getBoolean(page.getBagId().toString())) {
            clickMenuButton(player, OPEN_ME);
        }
    }

    private void rememberTab(ServerPlayer player, boolean me) {
        var data = player.getPersistentData();
        var tabs = data.getCompound(PREFERRED_ME_TABS);
        String bag = page.getBagId().toString();
        if (me) tabs.putBoolean(bag, true);
        else tabs.remove(bag);
        if (tabs.isEmpty()) data.remove(PREFERRED_ME_TABS);
        else data.put(PREFERRED_ME_TABS, tabs);
    }

    public boolean restoreMeView(ServerPlayer player, com.adventurersbag.compat.MeTerminalView view, int row) {
        if (page == null || view == null || !stillValid(player) || !getCarried().isEmpty()
                || !com.adventurersbag.compat.MeService.hasRoom(player, page.getBagId())) return false;
        lostTab = 2;
        page.setNetworkMode(view);
        firstRow = 0;
        maxFirstRow = page.getMaxFirstRow();
        scrollTo(row);
        broadcastChanges();
        com.adventurersbag.compat.MePackets.sendState(player, this, page);
        return true;
    }

    /** Client search controls are advisory; the server selects the actual logical slot mapping. */
    public void updateInventoryView(ServerPlayer player,String search,int sort) {
        if (page==null || !page.stillValid(player) || !getCarried().isEmpty() || (isLostTab()&&!isMeTab())) return;
        page.setInventoryView(search,sort);
        firstRow=0;
        maxFirstRow=page.getMaxFirstRow();
        broadcastChanges();
        if (page.isNetworkMode()) com.adventurersbag.compat.MePackets.sendState(player, this, page);
    }

    private int accessLevel;

    public boolean ownerControls() { return accessLevel == com.adventurersbag.data.BagWorldData.Access.OWNER.ordinal(); }
    public boolean canMoveToBag() { return accessLevel >= BagWorldData.Access.BUILD.ordinal(); }

    @Override public boolean stillValid(Player player) {
        return page == null || page.stillValid(player);
    }

    public java.util.UUID getBagId() { return page == null ? null : page.getBagId(); }
    public int getSelectedRoomX() { return selectedRoomX; }
    public int getSelectedRoomZ() { return selectedRoomZ; }
    public int getSelectedRoomIndex() { return selectedRoomIndex; }
    public int getRoomCount() { return roomCount; }
    public boolean isLostTab() { return lostTab != 0; }

    private List<BlockPos> availableRooms(ServerPlayer player) {
        return sendRoomDirectory(player, page.getBagId(), page.getDatabase());
    }

    public static List<BlockPos> sendRoomDirectory(ServerPlayer player, java.util.UUID bagId, BagWorldData database) {
        var record = database.getRecord(bagId);
        if (record == null || record.getDimensionId() == null) return List.of();
        ServerLevel level = player.getServer().getLevel(
                ResourceKey.create(Registries.DIMENSION, record.getDimensionId()));
        if (level == null) return List.of();
        List<BlockPos> rooms = new ArrayList<>();
        for (long packed : BagUnlockedChunksData.forLevel(level).snapshot()) {
            rooms.add(new BlockPos((int)(packed >> 32), 0, (int)packed));
        }
        rooms.sort(Comparator.<BlockPos>comparingInt(BlockPos::getZ).thenComparingInt(BlockPos::getX));
        java.util.List<BagUiPackets.RoomEntry> directory=new java.util.ArrayList<>();
        var extras=com.adventurersbag.data.BagExtrasData.forServer(player.getServer());
        var favoriteOrder=extras.favorites(bagId);
        for (BlockPos pos:rooms) {
            String label=extras.roomName(bagId,pos.getX(),pos.getZ());
            if(label.isBlank()&&com.adventurersbag.compat.MeService.installed()&&com.adventurersbag.rooms.BagRoomTags.get(level).has(pos.getX(),pos.getZ(),com.adventurersbag.rooms.BagRoomTags.Role.AE2))label="AE2 Room";
            if (label.isBlank()) label=switch(pos.getX()+","+pos.getZ()) {
                case "0,0" -> "Bedroom";
                case "1,0" -> "Workshop";
                case "0,1" -> "Base";
                case "1,1" -> "Treasure Room";
                default -> "Chunk "+pos.getX()+", "+pos.getZ();
            };
            var layouts = com.adventurersbag.dimension.BagExpansionRoomsData.forLevel(level);
            var icon = layouts.icon(pos.getX(), pos.getZ());
            if (icon == null) {
                var choice = com.adventurersbag.dimension.BagInteriorData.get(level).choiceAt(pos.getX(), pos.getZ());
                String kind = choice == null ? layouts.kind(pos.getX(), pos.getZ()) : choice.kind();
                if (kind == null && com.adventurersbag.dimension.BagInterior.isStartingChunk(pos.getX(), pos.getZ()))
                    kind = com.adventurersbag.dimension.BagInterior.starterTemplateName(
                            com.adventurersbag.dimension.BagInterior.roomAtChunk(pos.getX(), pos.getZ()));
                var entry = BagRoomCatalog.byTemplate(kind);
                icon = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(entry == null
                        ? net.minecraft.world.item.Items.OAK_DOOR : entry.icon());
            }
            directory.add(new BagUiPackets.RoomEntry(pos.getX(), pos.getZ(), label,
                    favoriteOrder.indexOf(com.adventurersbag.rooms.BagRoomTags.key(pos.getX(), pos.getZ())), icon));
        }
        BagUiPackets.sendRoomDirectory(player,bagId,directory);
        return rooms;
    }

    private void selectRoom(ServerPlayer player, int offset) {
        List<BlockPos> rooms = availableRooms(player);
        roomCount = rooms.size();
        if (rooms.isEmpty()) return;
        if(!initialRoomSelected){
            var level=com.adventurersbag.compat.MeService.level(player,page.getBagId());
            if(level!=null){var bedrooms=com.adventurersbag.rooms.BagRoomTags.get(level).rooms(com.adventurersbag.rooms.BagRoomTags.Role.BEDROOM);
                for(int i=0;i<rooms.size();i++)if(bedrooms.contains(com.adventurersbag.rooms.BagRoomTags.key(rooms.get(i).getX(),rooms.get(i).getZ())))selectedRoomIndex=i;
            }
            initialRoomSelected=true;
        }
        selectedRoomIndex = Math.floorMod(selectedRoomIndex + offset, roomCount);
        BlockPos selected = rooms.get(selectedRoomIndex);
        selectedRoomX = selected.getX();
        selectedRoomZ = selected.getZ();
        BagUiPackets.sendNames(player,page.getBagId(),selectedRoomX,selectedRoomZ);
    }

    /** Push up-to-date display labels after a successful rename. */
    public void refreshRoomDirectory(ServerPlayer player) {
        if (page!=null && page.stillValid(player)) availableRooms(player);
    }

    /** Called by the room-directory packet; only live, unlocked server rooms are actionable. */
    public void selectRoomByIndex(ServerPlayer player,int index,boolean enter) {
        if (page==null || !page.stillValid(player) || !getCarried().isEmpty()) return;
        if (index<0 || index>=1024) return;
        var record=page.getDatabase().getRecord(page.getBagId());
        if(record==null || record.getDimensionId()==null) return;
        List<BlockPos> rooms=availableRooms(player);
        if(index>=rooms.size()) return;
        BlockPos selected=rooms.get(index);
        if(enter) {
            BagTravel.enterBag(player,page.getBagId(),selected);
        } else {
            selectedRoomIndex=index;
            selectedRoomX=selected.getX();selectedRoomZ=selected.getZ();roomCount=rooms.size();
            BagUiPackets.sendNames(player,page.getBagId(),selectedRoomX,selectedRoomZ);
            broadcastChanges();
        }
    }

    public void favoriteRoom(ServerPlayer player,int x,int z,boolean enter){
        if(page==null||!page.stillValid(player)||!getCarried().isEmpty()||player.isSpectator())return;
        var record=page.getDatabase().getRecord(page.getBagId());
        if(record==null||!record.getOwnerId().equals(player.getUUID()))return;
        var room=availableRooms(player).stream().filter(p->p.getX()==x&&p.getZ()==z).findFirst().orElse(null);
        if(room==null)return;
        var extras=com.adventurersbag.data.BagExtrasData.forServer(player.getServer());
        if(enter){
            if(extras.favorites(page.getBagId()).contains(com.adventurersbag.rooms.BagRoomTags.key(x,z)))BagTravel.enterBag(player,page.getBagId(),room);
        }else{
            if(com.adventurersbag.rooms.BagAccess.get(player, getBagId()) != com.adventurersbag.data.BagWorldData.Access.OWNER)return;
            if(!extras.toggleFavorite(page.getBagId(),x,z))player.sendSystemMessage(net.minecraft.network.chat.Component.literal("You can favorite up to six rooms. Remove a favorite first."));
            availableRooms(player);broadcastChanges();
        }
    }

    public int getFirstRow() { return firstRow; }
    public int getMaxFirstRow() { return maxFirstRow; }

    @Override public void clicked(int slotId, int button, ClickType clickType, Player player) {
        if (page != null && (!page.stillValid(player) || !com.adventurersbag.rooms.BagAccess.canBuild(player, getBagId()))) return;
        if (clickType == ClickType.QUICK_CRAFT) {
            if (page != null) quickCraft.handle(this, page, player, slotId, button, 0);
            else super.clicked(slotId, button, clickType, player);
            return;
        }
        quickCraft.reset();
        if (isMeTab()) {
            boolean networkSlot = slotId >= 0 && slotId < BagPageLayout.SLOTS_PER_PAGE;
            if (networkSlot) {
                if (clickType == ClickType.PICKUP && (button == 0 || button == 1)) {
                    clickNetworkSlot(player, slotId, button);
                } else if (page != null && clickType == ClickType.QUICK_MOVE) {
                    quickMoveNetwork(player, slotId);
                }
                if (page != null) {
                    page.refreshFromDatabase();
                    broadcastFullState();
                    if (player instanceof ServerPlayer server) com.adventurersbag.compat.MePackets.sendState(server, this, page);
                }
                return;
            }
            if (clickType == ClickType.QUICK_MOVE) {
                if (page != null) quickMoveNetwork(player, slotId);
                return;
            }
            // Vanilla can distribute items across player slots. Network slots
            // are virtual and must never participate in those operations.
            if (clickType == ClickType.PICKUP_ALL) return;
        }
        // Every bag slot is a database-backed virtual slot, whether or not
        // searching. Vanilla slot mutation must never write back a stale
        // snapshot (especially during repeated clicks or cursor swaps).
        if (page != null && slotId >= 0 && slotId < BagPageLayout.SLOTS_PER_PAGE) {
            if (clickType == ClickType.PICKUP && (button == 0 || button == 1)) {
                clickFilteredBagSlot(player, slotId, button);
            } else if (clickType == ClickType.QUICK_MOVE) {
                quickMoveStack(player, slotId);
            }
            // Other bag interactions are declined until explicitly supported.
            page.refreshFromDatabase();
            broadcastFullState();
            return;
        }
        super.clicked(slotId, button, clickType, player);
        if (page != null && page.isSortedView()) {
            page.refreshFromDatabase();
            broadcastChanges();
        }
    }

    private void clickNetworkSlot(Player player, int slotId, int button) {
        ItemStack cursor = getCarried();
        if (cursor.isEmpty()) {
            ItemStack preview = mePreviewItem(slotId);
            if (preview.isEmpty()) return;
            int amount = button == 1 ? (preview.getCount() + 1) / 2 : preview.getMaxStackSize();
            // Predict the cursor only. The server reconciles both the extraction
            // count and the virtual slot through the regular click sync.
            setCarried(page == null ? preview.copyWithCount(Math.min(amount, preview.getCount()))
                    : page.withdraw(player, slotId, amount));
        } else if (page != null) {
            ItemStack offered = cursor.copyWithCount(button == 1 ? 1 : cursor.getCount());
            ItemStack left = page.deposit(player, slotId, offered);
            setCarried(cursor.copyWithCount(cursor.getCount() - offered.getCount() + left.getCount()));
        }
    }

    @Override public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        return !isMeTab() && super.canTakeItemForPickAll(stack, slot);
    }

    @Override public boolean canDragTo(Slot slot) {
        return (!isMeTab() || slot.index >= BagPageLayout.SLOTS_PER_PAGE) && super.canDragTo(slot);
    }

    /** Server-authoritative bag clicks, independent of vanilla preview mutation. */
    private void clickFilteredBagSlot(Player player, int displaySlot, int button) {
        int logical = page.logicalSlot(displaySlot);
        if (logical < 0) return;
        ItemStack cursor = getCarried();
        if (cursor.isEmpty()) {
            ItemStack current = page.getItem(displaySlot);
            if (current.isEmpty()) return;
            int amount = button == 1 ? (current.getCount() + 1) / 2 : current.getMaxStackSize();
            ItemStack extracted = page.withdraw(player, displaySlot, amount);
            if (!extracted.isEmpty()) setCarried(extracted);
            return;
        }
        if (isLostTab() || !page.matchesSearch(cursor)) return;
        ItemStack current = page.getDatabase().getItemStack(page.getBagId(), logical);
        // Two different items that BOTH match the filter may exchange positions,
        // but only if each is a legal cursor stack. A logical count above the
        // normal stack limit is never collapsed into a cursor preview.
        if (!current.isEmpty() && !ItemStack.isSameItemSameComponents(current, cursor)) {
            if (button != 0) return; // Right-click never replaces unlike items.
            ItemStack displaced = FilteredBagSwap.exchange(page.getDatabase(), page.getBagId(),
                    logical, cursor, page::matchesSearch);
            if (displaced != null) {
                setCarried(displaced);
            }
            return;
        }
        ItemStack offered = cursor.copy();
        if (button == 1) offered.setCount(1);
        ItemStack remainder = page.deposit(player, displaySlot, offered);
        int moved = offered.getCount() - remainder.getCount();
        if (moved > 0) {
            ItemStack after = cursor.copy();
            after.shrink(moved);
            setCarried(after.isEmpty() ? ItemStack.EMPTY : after);
        }
    }

    @Override public boolean clickMenuButton(Player player, int buttonId) {
        if (page == null || !page.stillValid(player)) return false;
        boolean build = com.adventurersbag.rooms.BagAccess.canBuild(player, getBagId());
        if (buttonId >= BAG_TO_ME_ALL && buttonId < BAG_TO_ME_SLOT_BASE + BagPageLayout.SLOTS_PER_PAGE) {
            if (!build || player.isSpectator() || isLostTab() || !getCarried().isEmpty()
                    || !(player instanceof ServerPlayer server)) return false;
            var network = com.adventurersbag.compat.MeService.linkedNetwork(server, getBagId());
            if (network == null) {
                BagUiPackets.sendTransferStatus(server, "ME Network is offline.");
                return true;
            }
            int slot = buttonId == BAG_TO_ME_ALL ? -1 : page.logicalSlot(buttonId - BAG_TO_ME_SLOT_BASE);
            if (buttonId != BAG_TO_ME_ALL && slot < 0) return false;
            long moved = page.getDatabase().moveToMe(getBagId(), slot, network);
            BagUiPackets.sendTransferStatus(server, moved > 0 ? "Moved " + moved + " items to ME."
                    : "No eligible items fit in the ME network.");
            page.refreshFromDatabase();
            broadcastChanges();
            return true;
        }
        if (!build && (buttonId == TRANSFER_TO_BAG || buttonId == TRANSFER_TO_PLAYER
                || buttonId == TRANSFER_TO_BAG_ALL || buttonId == TRANSFER_TO_PLAYER_ALL
                || (buttonId >= SORT_NAME_ONCE && buttonId <= SORT_COUNT_ONCE)
                || buttonId == LINK_ME || buttonId == UNLINK_ME)) return false;
        if(buttonId==LINK_ME||buttonId==UNLINK_ME){
            if (com.adventurersbag.rooms.BagAccess.get(player, getBagId()) != com.adventurersbag.data.BagWorldData.Access.OWNER) return false;
            if(!(player instanceof ServerPlayer server)||!getCarried().isEmpty())return false;
            String result;
            if(buttonId==LINK_ME)result=com.adventurersbag.compat.MeService.linkRoom(server,page.getBagId(),selectedRoomX,selectedRoomZ);
            else {var level=com.adventurersbag.compat.MeService.level(server,page.getBagId());if(level==null)return false;com.adventurersbag.compat.MeLinks.get(level).unlink();page.setLostMode(false);lostTab=0;result="ME link removed; recovery items retained.";}
            server.sendSystemMessage(net.minecraft.network.chat.Component.literal(result));updateMeState(server);broadcastChanges();return true;
        }
        if (buttonId == OPEN_ITEMS || buttonId == OPEN_ME || buttonId == RECOVERY_ME) {
            if (!getCarried().isEmpty()) return false;
            importItem = ItemStack.EMPTY;
            if (buttonId == OPEN_ME) {
                if (!(player instanceof ServerPlayer server)
                        || !com.adventurersbag.compat.MeService.hasRoom(server, page.getBagId())) return false;
                lostTab = 2;
                page.setNetworkMode(server);
            } else {
                boolean recovery = buttonId == RECOVERY_ME;
                lostTab = recovery ? 1 : 0;
                page.setLostMode(recovery);
            }
            firstRow = 0;
            maxFirstRow = page.getMaxFirstRow();
            broadcastChanges();
            if (player instanceof ServerPlayer server) {
                if (buttonId != RECOVERY_ME) rememberTab(server, buttonId == OPEN_ME);
                com.adventurersbag.compat.MePackets.sendState(server, this, page);
            }
            return true;
        }
        if (isMeTab() && (buttonId == SCROLL_UP || buttonId == SCROLL_DOWN)) {
            if (!(player instanceof ServerPlayer server)) return false;
            scrollMeTo(server, firstRow + (buttonId == SCROLL_UP ? -1 : 1));
            return true;
        }
        if (isMeTab() && (buttonId == TRANSFER_TO_BAG || buttonId == TRANSFER_TO_BAG_ALL
                || buttonId == TRANSFER_TO_PLAYER || buttonId == TRANSFER_TO_PLAYER_ALL)) {
            if (!getCarried().isEmpty()) return false;
            reportTransfer(player, buttonId, () -> transferNetwork(player, buttonId));
            page.refreshFromDatabase();
            broadcastChanges();
            if (player instanceof ServerPlayer server) com.adventurersbag.compat.MePackets.sendState(server, this, page);
            return true;
        }
        if (buttonId >= SORT_NAME_ONCE && buttonId <= SORT_COUNT_ONCE) {
            if(isMeTab()){
                if(!getCarried().isEmpty())return false;
                page.setInventoryView("",buttonId-SORT_NAME_ONCE+1);
                firstRow=0;
                maxFirstRow=page.getMaxFirstRow();
                broadcastChanges();
                if (player instanceof ServerPlayer server) com.adventurersbag.compat.MePackets.sendState(server, this, page);
                return true;
            }
            // A sort click physically reorders complete server-owned logical
            // stacks once; later inserts never auto-sort. Never reorder while
            // carrying a stack, filtering, or browsing Lost & Found.
            if (!getCarried().isEmpty() || isLostTab() || page.isFilteredView()) return false;
            if (!page.getDatabase().sortInventoryOnce(page.getBagId(),
                    buttonId - SORT_NAME_ONCE + 1)) return false;
            page.setInventoryView("", 0);
            firstRow = 0;
            maxFirstRow = page.getMaxFirstRow();
            broadcastChanges();
            return true;
        }
        if (buttonId == PREVIOUS_ROOM || buttonId == NEXT_ROOM) {
            if (!(player instanceof ServerPlayer serverPlayer)) return false;
            selectRoom(serverPlayer, buttonId == NEXT_ROOM ? 1 : -1);
            broadcastChanges();
            return true;
        }
        if (buttonId == ENTER_BAG) {
            if (!(player instanceof ServerPlayer serverPlayer)) return false;
            // Page identity is server-owned; never accept a bag UUID from the client.
            // The server also checks owner/operator authorization before travel.
            var record = page.getDatabase().getRecord(page.getBagId());
            if (record == null || record.getDimensionId() == null) return false;
            // The doorway works both ways. Inside this exact bag, leave one
            // return-stack level; in other dimensions, enter this bag.
            if (serverPlayer.level().dimension().location().equals(record.getDimensionId())) {
                return BagTravel.leave(serverPlayer) == 1;
            }
            List<BlockPos> rooms = availableRooms(serverPlayer);
            if (rooms.isEmpty()) return false;
            // Revalidate index against the current list so a stale GUI never
            // grants entry to a chunk whose access was removed.
            int index = Math.floorMod(selectedRoomIndex, rooms.size());
            return BagTravel.enterBag(serverPlayer, page.getBagId(), rooms.get(index)) == 1;
        }
        if (buttonId >= SCROLL_TO_ROW_BASE && buttonId <= SCROLL_TO_ROW_BASE + maxFirstRow) {
            scrollTo(buttonId - SCROLL_TO_ROW_BASE);
        } else {
            switch (buttonId) {
                case SCROLL_UP -> scroll(-1);
                case SCROLL_DOWN -> scroll(1);
                case TRANSFER_TO_BAG -> reportTransfer(player, buttonId, () -> transferToBag(player, true));
                case TRANSFER_TO_PLAYER -> reportTransfer(player, buttonId, () -> transferToPlayer(player, true));
                case TRANSFER_TO_BAG_ALL -> reportTransfer(player, buttonId, () -> transferToBag(player, false));
                case TRANSFER_TO_PLAYER_ALL -> reportTransfer(player, buttonId, () -> transferToPlayer(player, false));
                default -> { return false; }
            }
        }
        page.refreshFromDatabase();
        broadcastChanges();
        return true;
    }

    private void scroll(int offset) {
        // Do not remap slots while the cursor carries items; a click could race
        // with a scroll packet and otherwise affect an unintended logical slot.
        scrollTo(firstRow + offset);
    }

    public void scrollMeTo(ServerPlayer player, int row) {
        if (page == null || !isMeTab() || !page.stillValid(player) || !getCarried().isEmpty()
                || row < 0 || row > maxFirstRow || row == firstRow) return;
        scrollTo(row);
        broadcastChanges();
        com.adventurersbag.compat.MePackets.sendState(player, this, page);
    }

    private void scrollTo(int requestedRow) {
        // Never remap the visible 54 slots while the cursor carries items.
        if (!getCarried().isEmpty()) return;
        int next = Math.max(0, Math.min(maxFirstRow, requestedRow));
        if (next == firstRow) return;
        firstRow = next;
        page.setFirstRow(next);
    }

    private boolean matchingInBag(ItemStack item) {
        for (int slot = 0; slot < page.getBagSlotCount(); slot++) {
            ItemStack existing = page.getDatabase().getItemStack(page.getBagId(), slot);
            if (!existing.isEmpty() && ItemStack.isSameItemSameComponents(existing, item)) return true;
        }
        return false;
    }

    private boolean matchingInPlayer(Player player, ItemStack item) {
        // Hotbar stacks can identify a match without becoming transfer targets.
        return player.getInventory().items.stream()
                .anyMatch(existing -> !existing.isEmpty() && ItemStack.isSameItemSameComponents(existing, item));
    }

    private void reportTransfer(Player player, int button, Runnable transfer) {
        boolean storing = button == TRANSFER_TO_BAG || button == TRANSFER_TO_BAG_ALL;
        if (!storing && page.isFilteredView() && !page.isNetworkMode()) {
            if (player instanceof ServerPlayer server) BagUiPackets.sendTransferStatus(server, "Clear Find before taking items in bulk.");
            return;
        }
        if (page.isNetworkMode() && player instanceof ServerPlayer server
                && com.adventurersbag.compat.MeService.linkedNetwork(server, getBagId()) == null) {
            BagUiPackets.sendTransferStatus(server, "ME Network is offline.");
            return;
        }
        boolean matching = button == TRANSFER_TO_BAG || button == TRANSFER_TO_PLAYER;
        boolean eligible = hasTransferCandidate(player, storing, matching);
        int before = mainInventoryCount();
        transfer.run();
        int moved = Math.abs(mainInventoryCount() - before);
        String message = moved > 0 ? (storing ? "Stored " : "Took ") + moved + (moved == 1 ? " item" : " items")
                : eligible ? (storing ? "Storage has no room for these items." : "Your inventory has no room for these items.")
                : matching ? "No matching items." : "No items available to move.";
        if (player instanceof ServerPlayer server) BagUiPackets.sendTransferStatus(server, message);
    }

    private boolean hasTransferCandidate(Player player, boolean storing, boolean matching) {
        var network = page.network();
        if (storing) {
            for (int index = BagTransferLayout.PLAYER_MAIN_START; index < BagTransferLayout.PLAYER_MAIN_END_EXCLUSIVE; index++) {
                Slot slot = slots.get(index);
                ItemStack stack = slot.getItem();
                if (stack.isEmpty() || stack.getItem() instanceof BagItem || !slot.mayPickup(player)) continue;
                if (network == null && !page.matchesSearch(stack)) continue;
                if (!matching || (network == null ? matchingInBag(stack) : network.contains(stack))) return true;
            }
            return false;
        }
        int size = network == null ? page.getBagSlotCount() : network.size();
        for (int index = 0; index < size; index++) {
            ItemStack stack = network == null ? page.getDatabase().getItemStack(getBagId(), index) : network.preview(index);
            if (!stack.isEmpty() && (!matching || matchingInPlayer(player, stack))) return true;
        }
        return false;
    }

    private int mainInventoryCount() {
        int total = 0;
        for (int slot = BagTransferLayout.PLAYER_MAIN_START; slot < BagTransferLayout.PLAYER_MAIN_END_EXCLUSIVE; slot++)
            total += slots.get(slot).getItem().getCount();
        return total;
    }

    private void transferToBag(Player player, boolean matchingOnly) {
        if (isLostTab()) return;
        BagWorldData db = page.getDatabase();
        // Bulk arrows operate on the 27 main-inventory slots, never the hotbar.
        for (int slotIndex = BagTransferLayout.PLAYER_MAIN_START; slotIndex < BagTransferLayout.PLAYER_MAIN_END_EXCLUSIVE; slotIndex++) {
            Slot source = slots.get(slotIndex);
            if (!source.hasItem() || !source.mayPickup(player)) continue;
            ItemStack original = source.getItem().copy();
            if (original.getItem() instanceof BagItem || !page.matchesSearch(original)
                    || (matchingOnly && !matchingInBag(original))) continue;
            ItemStack remainder = db.insert(page.getBagId(), original);
            if (remainder.getCount() != original.getCount()) {
                source.set(remainder.isEmpty() ? ItemStack.EMPTY : remainder);
                source.setChanged();
            }
        }
    }

    private void transferToPlayer(Player player, boolean matchingOnly) {
        if (isLostTab() || page.isFilteredView()) return;
        BagWorldData db = page.getDatabase();
        for (int logical = 0; logical < page.getBagSlotCount(); logical++) {
            ItemStack original = db.getItemStack(page.getBagId(), logical);
            if (original.isEmpty() || (matchingOnly && !matchingInPlayer(player, original))) continue;
            int remaining = db.getLogicalCount(page.getBagId(), logical);
            while (remaining > 0) {
                int offered = Math.min(remaining, original.getMaxStackSize());
                ItemStack remainder = original.copyWithCount(offered);
                if (!moveItemStackTo(remainder, BagTransferLayout.PLAYER_MAIN_START,
                        BagTransferLayout.PLAYER_MAIN_END_EXCLUSIVE, true)) break;
                int moved = offered - remainder.getCount();
                if (moved <= 0) break;
                ItemStack extracted = db.extract(page.getBagId(), logical, moved);
                if (extracted.getCount() != moved) throw new IllegalStateException("Bag changed during transfer to player");
                remaining -= moved;
            }
        }
    }


    private void transferNetwork(Player player, int button) {
        var network = page.network();
        int start = BagTransferLayout.PLAYER_MAIN_START;
        int end = BagTransferLayout.PLAYER_MAIN_END_EXCLUSIVE;
        if (button == TRANSFER_TO_BAG || button == TRANSFER_TO_BAG_ALL) {
            for (int i = start; i < end; i++) {
                Slot source = slots.get(i);
                if (!source.hasItem() || !source.mayPickup(player)) continue;
                ItemStack original = source.getItem();
                if (button == TRANSFER_TO_BAG && !network.contains(original)) continue;
                ItemStack left = network.deposit(original);
                if (left.getCount() != original.getCount()) source.set(left);
            }
            return;
        }
        for (int logical = 0; logical < network.size(); logical++) {
            ItemStack sample = network.preview(logical);
            if (sample.isEmpty() || (button == TRANSFER_TO_PLAYER && !matchingInPlayer(player, sample))) continue;
            int capacity = 0;
            for (int i = start; i < end; i++) {
                Slot target = slots.get(i);
                ItemStack existing = target.getItem();
                if (target.mayPlace(sample) && (existing.isEmpty() || ItemStack.isSameItemSameComponents(existing, sample)))
                    capacity += Math.max(0, target.getMaxStackSize(sample) - existing.getCount());
            }
            while (capacity > 0) {
                ItemStack extracted = network.extract(logical, Math.min(capacity, sample.getMaxStackSize()));
                if (extracted.isEmpty()) break;
                capacity -= extracted.getCount();
                moveItemStackTo(extracted, start, end, true);
                if (!extracted.isEmpty()) {
                    setCarried(extracted);
                    return;
                }
            }
        }
    }

    private void quickMoveNetwork(Player player,int slotId){
        if(slotId<0||slotId>=slots.size()||!page.stillValid(player)||!getCarried().isEmpty())return;
        if(slotId>=54){
            var source=slots.get(slotId);if(!source.mayPickup(player))return;
            var before=source.getItem().copy();var remainder=page.network().deposit(before);
            if(remainder.getCount()!=before.getCount()){source.set(remainder);source.setChanged();}
        }else{
            var preview=page.getItem(slotId).copy();if(preview.isEmpty())return;
            int capacity=0;
            for(int i=54;i<slots.size();i++){var target=slots.get(i);if(!target.mayPlace(preview))continue;var existing=target.getItem();
                if(existing.isEmpty()||ItemStack.isSameItemSameComponents(existing,preview))capacity+=Math.max(0,Math.min(preview.getMaxStackSize(),target.getMaxStackSize(preview))-existing.getCount());}
            var extracted=page.withdraw(player,slotId,Math.min(preview.getMaxStackSize(),capacity));
            if(!extracted.isEmpty()){
                moveItemStackTo(extracted,54,slots.size(),true);
                if(!extracted.isEmpty())setCarried(extracted); // Defensive remainder stays visible, never discarded.
            }
        }
        page.refreshFromDatabase();
        broadcastChanges();
        if (slotId >= 54 && player instanceof ServerPlayer server) {
            com.adventurersbag.compat.MePackets.sendState(server, this, page);
        }
    }
    private void updateMeState(ServerPlayer player){
        meLinked=com.adventurersbag.compat.MeService.hasRoom(player,page.getBagId())?1:0;
        com.adventurersbag.compat.MePackets.sendState(player,this,page);
    }
    @Override public void broadcastChanges() {
        ServerPlayer viewer = null;
        if (page != null && ++meRefresh % 20 == 0) {
            var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
            var player = server == null ? null : server.getPlayerList().getPlayer(page.getViewerId());
            if (player != null && player.containerMenu == this) {
                viewer = player;
                if (page.isNetworkMode()) page.network().refresh();
                page.refreshFromDatabase();
                maxFirstRow = page.getMaxFirstRow();
                meLinked = com.adventurersbag.compat.MeService.hasRoom(player, page.getBagId()) ? 1 : 0;
            }
        }
        super.broadcastChanges();
        if (viewer != null) com.adventurersbag.compat.MePackets.sendState(viewer, this, page);
    }

    @Override public ItemStack quickMoveStack(Player player, int slotId) {
        if(page!=null&&page.isNetworkMode()){quickMoveNetwork(player,slotId);return ItemStack.EMPTY;}
        if (isLostTab() && slotId >= BagPageLayout.SLOTS_PER_PAGE) return ItemStack.EMPTY;
        if (page == null || !page.stillValid(player) || !com.adventurersbag.rooms.BagAccess.canBuild(player, getBagId()) || slotId < 0 || slotId >= slots.size()) {
            return ItemStack.EMPTY;
        }
        Slot source = slots.get(slotId);
        if (!source.hasItem() || !source.mayPickup(player)) return ItemStack.EMPTY;
        ItemStack original = source.getItem().copy();
        if (original.isEmpty()) return ItemStack.EMPTY;

        if (slotId < BagPageLayout.SLOTS_PER_PAGE) {
            int start = BagTransferLayout.PLAYER_MAIN_START;
            int end = BagTransferLayout.PLAYER_INVENTORY_END_EXCLUSIVE;
            int capacity = 0;
            for (int index = start; index < end; index++) {
                Slot target = slots.get(index);
                ItemStack current = target.getItem();
                if (target.mayPlace(original)
                        && (current.isEmpty() || ItemStack.isSameItemSameComponents(current, original))) {
                    capacity += Math.max(0, target.getMaxStackSize(original) - current.getCount());
                }
            }
            if (capacity == 0) return ItemStack.EMPTY;
            ItemStack extracted = page.withdraw(player, slotId, Math.min(capacity, original.getMaxStackSize()));
            if (extracted.isEmpty()) return ItemStack.EMPTY;
            moveItemStackTo(extracted, start, end, true);
        } else {
            if (!BagTransferLayout.inPlayerInventory(slotId)
                    || !page.matchesSearch(original)) return ItemStack.EMPTY;
            ItemStack remainder = page.getDatabase().insert(page.getBagId(), original);
            if (remainder.getCount() == original.getCount()) return ItemStack.EMPTY;
            source.set(remainder.isEmpty() ? ItemStack.EMPTY : remainder);
            source.setChanged();
        }
        page.refreshFromDatabase();
        broadcastChanges();
        return original;
    }
}
