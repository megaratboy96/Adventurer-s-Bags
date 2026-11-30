package com.adventurersbag.menu;

import com.adventurersbag.data.BagWorldData;
import com.adventurersbag.data.BagExtrasData;
import com.adventurersbag.item.BagItem;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.UUID;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.registries.BuiltInRegistries;

/**
 * Server-authoritative page of 54 logical bag slots at a time.
 *
 * This container only exposes legal-size previews. Transfers are performed
 * explicitly through withdraw/deposit, never via vanilla container mutation.
 */
public final class ReadOnlyBagPage implements Container {
    private final BagWorldData database;
    private final UUID bagId;
    private final UUID viewerId;
    private final BagExtrasData extras;
    BagExtrasData getExtras() { return extras; }
    public boolean hasRecoveredItems() {
        return extras != null && (extras.occupiedSlots(bagId) > 0 || extras.queued(bagId) > 0);
    }
    private boolean menuBound;
    void bindMenu() { menuBound = true; }
    private boolean lostMode;
    private com.adventurersbag.compat.MeTerminalView network;
    public boolean isNetworkMode(){return network!=null;}
    public com.adventurersbag.compat.MeTerminalView network(){return network;}
    public void setNetworkMode(net.minecraft.server.level.ServerPlayer player) {
        setNetworkMode(new com.adventurersbag.compat.MeTerminalView(player, bagId));
    }
    public void setNetworkMode(com.adventurersbag.compat.MeTerminalView view) {
        network = java.util.Objects.requireNonNull(view);
        lostMode = true;
        viewSlots = null;
        firstRow = 0;
        refreshFromDatabase();
    }
    private String itemSearch = "";
    private int viewSort = 0; // 0=original, 1=name, 2=mod, 3=count
    private int[] viewSlots;
    private int firstRow;
    private final ItemStack[] visible = new ItemStack[BagPageLayout.SLOTS_PER_PAGE];
    private final ItemStack[] committed = new ItemStack[BagPageLayout.SLOTS_PER_PAGE];

    public ReadOnlyBagPage(BagWorldData database, UUID bagId, UUID viewerId, int page) {
        this(database,bagId,viewerId,page,new BagExtrasData()); // In-memory instance for tests only.
        menuBound = false;
    }
    public ReadOnlyBagPage(BagWorldData database, UUID bagId, UUID viewerId, int page, BagExtrasData extras) {
        menuBound = true;
        this.extras = extras;
        this.database = database;
        this.bagId = bagId;
        this.viewerId = viewerId;
        var record = database.getRecord(bagId);
        if (record == null) throw new IllegalArgumentException("Unknown bag");
        if (page < 0 || page >= BagPageLayout.pageCount(database.getSlotCount(bagId))) {
            throw new IllegalArgumentException("Invalid page");
        }
        this.firstRow = BagScrollLayout.clampFirstRow(page * 6, database.getSlotCount(bagId));
        refreshFromDatabase();
    }

    /** Scroll a stable 54-slot viewport over the permanent logical inventory. */
    public void setFirstRow(int row) {
        firstRow = BagScrollLayout.clampFirstRow(row, Math.max(1,getViewSlotCount()));
        refreshFromDatabase();
    }

    public int getMaxFirstRow() {
        return BagScrollLayout.maxFirstRow(Math.max(1, getViewSlotCount()));
    }

    public int getViewSlotCount() { if(network!=null)return network.size(); return viewSlots == null ? getBagSlotCount() : viewSlots.length; }

    /** Search and ordering are views only: no logical stacks are moved or split. */
    public void setInventoryView(String search, int sort) {
        if(network!=null){network.rebuild(search==null?"":search,sort);firstRow=0;refreshFromDatabase();return;}
        if (lostMode) return;
        itemSearch = search == null ? "" : search.strip().toLowerCase(Locale.ROOT);
        if (itemSearch.length() > 48) itemSearch = itemSearch.substring(0, 48);
        viewSort = Math.max(0, Math.min(3, sort));
        rebuildView();
        firstRow = 0;
        refreshFromDatabase();
    }

    /** A text search is restrictive; sorting alone must not disable inventory actions. */
    public boolean isFilteredView() { return !itemSearch.isEmpty(); }

    /** Use the exact same predicate for showing and accepting search results. */
    public boolean matchesSearch(ItemStack stack) {
        if (stack.isEmpty() || itemSearch.isEmpty()) return true;
        var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return stack.getHoverName().getString().toLowerCase(Locale.ROOT).contains(itemSearch)
                || key.getNamespace().toLowerCase(Locale.ROOT).contains(itemSearch)
                || key.getPath().toLowerCase(Locale.ROOT).contains(itemSearch);
    }

    public boolean isSortedView() { return viewSort != 0 && itemSearch.isEmpty(); }

    private void rebuildView() {
        if (lostMode || (itemSearch.isEmpty() && viewSort == 0)) { viewSlots = null; return; }
        List<Integer> matches = new ArrayList<>();
        for (int i = 0; i < database.getSlotCount(bagId); i++) {
            ItemStack stack = database.getItemStack(bagId, i);
            // In a sort-only view, include EVERY logical slot (including empty ones).
            // A sorted list containing only occupied slots cannot receive deposits.
            if (stack.isEmpty()) {
                // Search must never expose unrelated empty permanent slots.
                // Original matching slots remain in viewSlots after withdrawal.
                if (itemSearch.isEmpty()) matches.add(i);
                continue;
            }
            if (matchesSearch(stack)) matches.add(i);
        }
        // Search results must show matching occupied slots first, even when
        // the requested order is Original. Empty slots follow as deposit
        // destinations; they must not displace the search results.
        // Keep original logical slot order within both groups by default.
        if (viewSort == 0) {
            matches.sort(Comparator.comparingInt((Integer i) ->
                    database.getItemStack(bagId, i).isEmpty() ? 1 : 0));
        }
        if (viewSort > 0) {
            Comparator<Integer> order = switch (viewSort) {
                case 2 -> Comparator.comparing((Integer i) -> BuiltInRegistries.ITEM.getKey(database.getItemStack(bagId, i).getItem()).getNamespace())
                        .thenComparing(i -> database.getItemStack(bagId, i).getHoverName().getString().toLowerCase(Locale.ROOT));
                case 3 -> Comparator.<Integer>comparingInt(i -> database.getLogicalCount(bagId, i)).reversed()
                        .thenComparing(i -> database.getItemStack(bagId, i).getHoverName().getString().toLowerCase(Locale.ROOT));
                default -> Comparator.comparing((Integer i) -> database.getItemStack(bagId, i).getHoverName().getString().toLowerCase(Locale.ROOT));
            };
            // Always keep empty slots at the end, regardless of sort mode.
            // Stable logical indices are retained for all visible slots.
            matches.sort(Comparator.<Integer>comparingInt(i ->
                            database.getItemStack(bagId, i).isEmpty() ? 1 : 0)
                    .thenComparing(order).thenComparingInt(Integer::intValue));
        }
        viewSlots = matches.stream().mapToInt(Integer::intValue).toArray();
    }
    public boolean isLostMode() { return lostMode; }
    public void setLostMode(boolean value) {
        network=null;lostMode = value; firstRow = 0;
        if (value) viewSlots = null; else rebuildView();
        if (value) extras.refill(bagId);
        refreshFromDatabase();
    }
    private ItemStack snapshot(int slot) {
        if(network!=null)return network.preview(slot);
        return lostMode ? extras.get(bagId, slot) : database.getItemStack(bagId, slot);
    }
    private boolean store(int slot, ItemStack stack) {
        return lostMode ? extras.set(bagId, slot, stack) : database.replaceVanillaSlot(bagId,slot,stack);
    }


    private int scrollSlot(int displaySlot) {
        int index = BagScrollLayout.persistentIndex(firstRow, displaySlot, Math.max(1,getViewSlotCount()));
        if (index < 0 || (viewSlots != null && index >= viewSlots.length)) return -1;
        return viewSlots == null ? index : viewSlots[index];
    }

    /**
     * Vanilla slot logic requires stable ItemStack references during a click.
     * Returning fresh database snapshots for each getItem() call breaks its
     * mutation contract and makes slots appear to roll back on the client.
     */
    public void refreshFromDatabase() {
        // A filtered view is a snapshot of permanent logical slot identities.
        // Rebuilding it after withdrawal would remove the newly empty matching
        // slot and shift later results underneath the player's cursor. Preserve
        // that mapping until the player explicitly changes the search/sort.
        // Keep the slot identities stable for the life of this view, including
        // sort-only views. Reorder only on an explicit new sort/search request.
        // Changing a mapping during a click can swap unrelated real items.
        firstRow = Math.min(firstRow, getMaxFirstRow());
        for (int i = 0; i < visible.length; i++) {
            int logical = scrollSlot(i);
            ItemStack snapshot = logical < 0 ? ItemStack.EMPTY : snapshot(logical);
            visible[i] = snapshot.copy();
            committed[i] = snapshot.copy();
        }
    }

    /** Persist both in-place vanilla mutations and explicit slot replacements. */
    private void commitChanges() {
        if (menuBound) { refreshFromDatabase(); return; }
        if(network!=null){refreshFromDatabase();return;}
        for (int i = 0; i < visible.length; i++) {
            if (ItemStack.matches(visible[i], committed[i])) continue;
            int logical = scrollSlot(i);
            if (logical >= 0 && store(logical, visible[i])) {
                committed[i] = visible[i].copy();
            } else {
                ItemStack restored = logical < 0 ? ItemStack.EMPTY : snapshot(logical);
                visible[i] = restored.copy();
                committed[i] = restored.copy();
            }
        }
    }

    public BagWorldData getDatabase() { return database; }
    public UUID getBagId() { return bagId; }
    public UUID getViewerId(){return viewerId;}
    public int getBagSlotCount() { if(network!=null)return network.size(); return lostMode ? BagExtrasData.LOST_CAPACITY : database.getSlotCount(bagId); }

    public int expandedCount(int displaySlot) {
        if (lostMode || !database.hasExpandedStorage(bagId)) return 0;
        int logical = logicalSlot(displaySlot);
        return logical < 0 ? 0 : database.getLogicalCount(bagId, logical);
    }

    /** Maps an on-screen slot to a persistent logical slot. */
    public int logicalSlot(int displaySlot) {
        return scrollSlot(displaySlot);
    }

    /** Withdraws a legal ordinary stack; refuses expired or unauthorized views. */
    public ItemStack withdraw(Player player, int displaySlot, int amount) {
        if (!stillValid(player) || !com.adventurersbag.rooms.BagAccess.canBuild(player, bagId)) return ItemStack.EMPTY;
        int slot = logicalSlot(displaySlot);
        if (slot < 0) return ItemStack.EMPTY;
        ItemStack result;
        if(network!=null){result=network.extract(slot,amount);refreshFromDatabase();return result;}
        if (lostMode) {
            ItemStack current = extras.get(bagId,slot);
            result = current.split(Math.min(amount,current.getCount()));
            extras.set(bagId,slot,current);
        } else result = database.extract(bagId, slot, amount);
        refreshFromDatabase();
        return result;
    }

    /** Deposits held items into one storage slot. */
    public ItemStack deposit(Player player, int displaySlot, ItemStack held) {
        if (held.isEmpty()) return ItemStack.EMPTY;
        if (!com.adventurersbag.rooms.BagAccess.canBuild(player, bagId)) return held.copy();
        if(network!=null&&stillValid(player)){var result=network.deposit(held);refreshFromDatabase();return result;}
        if (!stillValid(player) || lostMode) return held.copy();
        int slot = logicalSlot(displaySlot);
        if (slot < 0) return held.copy();
        ItemStack remainder = database.insertIntoSlot(bagId, slot, held);
        refreshFromDatabase();
        return remainder;
    }

    @Override public int getContainerSize() { return BagPageLayout.SLOTS_PER_PAGE; }

    @Override public boolean isEmpty() {
        for (int i = 0; i < getContainerSize(); i++) if (!getItem(i).isEmpty()) return false;
        return true;
    }

    @Override public ItemStack getItem(int slot) {
        return slot < 0 || slot >= visible.length ? ItemStack.EMPTY : menuBound ? visible[slot].copy() : visible[slot];
    }

    @Override public ItemStack removeItem(int slot, int amount) {
        if (menuBound || network != null) return ItemStack.EMPTY;
        if (slot < 0 || slot >= visible.length || amount <= 0) return ItemStack.EMPTY;
        ItemStack original = visible[slot];
        if (original.isEmpty()) return ItemStack.EMPTY;
        ItemStack removed = original.split(amount);
        if (original.isEmpty()) visible[slot] = ItemStack.EMPTY;
        commitChanges();
        return removed;
    }

    @Override public ItemStack removeItemNoUpdate(int slot) {
        if (menuBound || network != null) return ItemStack.EMPTY;
        if (slot < 0 || slot >= visible.length) return ItemStack.EMPTY;
        ItemStack result = visible[slot];
        visible[slot] = ItemStack.EMPTY;
        commitChanges();
        return result;
    }

    @Override public void setItem(int slot, ItemStack stack) {
        if (menuBound || network != null) return;
        if (slot < 0 || slot >= visible.length) return;
        if (lostMode && !stack.isEmpty()) {
            // Lost & Found is withdrawal-only. Allow reductions for recovery,
            // never allow deposits into the rescue storage.
            ItemStack before = visible[slot];
            if (before.isEmpty() || !ItemStack.isSameItemSameComponents(before,stack)
                    || stack.getCount() > before.getCount()) return;
        } else if (!canPlaceItem(slot, stack)) return;
        visible[slot] = stack.copy();
        commitChanges();
    }

    @Override public void setChanged() { commitChanges(); }

    // A menu closing or external clear request must never erase the database.
    @Override public void clearContent() { }

    @Override public boolean canPlaceItem(int slot, ItemStack stack) {
        if (network != null) return slot >= 0 && slot < BagPageLayout.SLOTS_PER_PAGE
                && !(stack.getItem() instanceof BagItem);
        return logicalSlot(slot) >= 0 && (stack.isEmpty() || (!lostMode
                && database.canStore(bagId, stack) && matchesSearch(stack)));
    }

    @Override public boolean canTakeItem(Container target, int slot, ItemStack stack) {
        return logicalSlot(slot) >= 0;
    }

    @Override public boolean stillValid(Player player) {
        if (!viewerId.equals(player.getUUID())) return false;
        var record = database.getRecord(bagId);
        if (record == null || database.access(bagId, player.getUUID()) == BagWorldData.Access.NONE) return false;
        if (player.level().dimension().location().equals(record.getDimensionId())) return true;
        if (com.adventurersbag.equipment.ShoulderBag.carries(player, bagId, database)) return true;
        if (com.adventurersbag.entity.PlacedBag.accessible(player, bagId, database)) return true;
        for (ItemStack item : player.getInventory().items) {
            if (bagId.equals(BagItem.getBagId(item)) && BagItem.isCurrent(item, database)) return true;
        }
        for (ItemStack item : player.getInventory().offhand) {
            if (bagId.equals(BagItem.getBagId(item)) && BagItem.isCurrent(item, database)) return true;
        }
        return false;
    }
}
