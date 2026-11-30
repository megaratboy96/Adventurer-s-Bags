package com.adventurersbag.menu;

import com.adventurersbag.data.BagWorldData;
import java.util.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** One drag protocol shared by bag, crafting, uncrafting and disenchanting menus. */
public final class BagQuickCraft {
    private boolean active;
    private int dragType;
    private final Set<Integer> targets = new LinkedHashSet<>();

    public void reset() { active = false; targets.clear(); }

    public void handle(AbstractContainerMenu menu, ReadOnlyBagPage page, Player player,
                       int slotId, int button, int bagStart) {
        int phase = AbstractContainerMenu.getQuickcraftHeader(button);
        int type = AbstractContainerMenu.getQuickcraftType(button);
        if (phase == 0) {
            reset();
            active = !menu.getCarried().isEmpty() && (type == 0 || type == 1);
            dragType = type;
            return;
        }
        if (!active || type != dragType) { reset(); menu.broadcastFullState(); return; }
        if (phase == 1) {
            if (slotId >= 0 && slotId < menu.slots.size() && menu.getCarried().getCount() > targets.size()) {
                var slot = menu.slots.get(slotId);
                if (slot.isActive() && slot.mayPlace(menu.getCarried()) && menu.canDragTo(slot)
                        && AbstractContainerMenu.canItemQuickReplace(slot, menu.getCarried(), true)) targets.add(slotId);
            }
            return;
        }
        if (phase != 2) { reset(); menu.broadcastFullState(); return; }
        var bagSlots = new ArrayList<Integer>();
        var playerSlots = new ArrayList<Slot>();
        var held = menu.getCarried();
        for (int id : targets) {
            var slot = menu.slots.get(id);
            if (!slot.isActive() || !slot.mayPlace(held)) continue;
            if (id >= bagStart && id < bagStart + BagPageLayout.SLOTS_PER_PAGE) {
                if (page.isLostMode() || !page.matchesSearch(held)) continue;
                int logical = page.logicalSlot(id - bagStart);
                if (logical >= 0) bagSlots.add(logical);
            } else playerSlots.add(slot);
        }
        reset();
        menu.setCarried(distribute(page.getDatabase(), page.getBagId(), held, bagSlots, playerSlots, type));
        page.refreshFromDatabase();
        menu.broadcastFullState();
    }

    private record Target(int logical, Slot real, ItemStack before, int count, int capacity) {}

    /** Plan against copies, commit the bag once, then apply the real inventory slots. */
    public static ItemStack distribute(BagWorldData database, UUID bag, ItemStack held,
                                       List<Integer> logicalSlots, List<Slot> realSlots, int type) {
        if (held.isEmpty() || held.getCount() > held.getMaxStackSize() || (type != 0 && type != 1)) return held.copy();
        var beforeBag = database.craftingSnapshot(bag);
        if (beforeBag == null) return held.copy();
        var afterBag = beforeBag.copy();
        var accepted = new ArrayList<Target>();
        var seen = new HashSet<Integer>();
        for (int index : logicalSlots) {
            if (index < 0 || index >= database.getSlotCount(bag) || !seen.add(index) || !database.canStore(bag, held)) continue;
            var existing = beforeBag.getItemStack(index);
            int count = beforeBag.getLogicalCount(index);
            int capacity = Math.max(0, held.getMaxStackSize() - count);
            if (existing.isEmpty() || ItemStack.isSameItemSameComponents(existing, held))
                accepted.add(new Target(index, null, existing.copy(), count, capacity));
        }
        var seenReal = Collections.newSetFromMap(new IdentityHashMap<Slot, Boolean>());
        for (var slot : realSlots) {
            if (!seenReal.add(slot) || !slot.isActive() || !slot.mayPlace(held)) continue;
            var existing = slot.getItem();
            int capacity = Math.max(0, Math.min(held.getMaxStackSize(), slot.getMaxStackSize(held)) - existing.getCount());
            if (existing.isEmpty() || ItemStack.isSameItemSameComponents(existing, held))
                accepted.add(new Target(-1, slot, existing.copy(), existing.getCount(), capacity));
        }
        if (accepted.isEmpty()) return held.copy();
        int portion = type == 1 ? 1 : held.getCount() / accepted.size();
        if (portion == 0) return held.copy();
        var replacements = new LinkedHashMap<Slot, ItemStack>();
        int remaining = held.getCount();
        boolean bagChanged = false;
        for (var target : accepted) {
            int amount = Math.min(remaining, Math.min(portion, target.capacity));
            if (amount <= 0) continue;
            if (target.real == null) {
                var left = afterBag.insertIntoSlot(target.logical, held.copyWithCount(amount));
                amount -= left.getCount();
                bagChanged |= amount > 0;
            } else replacements.put(target.real, held.copyWithCount(target.count + amount));
            remaining -= amount;
        }
        for (var target : accepted) {
            if (target.real != null && !ItemStack.matches(target.before, target.real.getItem())) return held.copy();
        }
        if (bagChanged && !database.commitCrafting(bag, beforeBag, afterBag)) return held.copy();
        replacements.forEach(Slot::setByPlayer);
        return remaining == 0 ? ItemStack.EMPTY : held.copyWithCount(remaining);
    }
}
