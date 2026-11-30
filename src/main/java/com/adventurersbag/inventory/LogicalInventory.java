package com.adventurersbag.inventory;

import net.minecraft.world.item.ItemStack;

import java.util.Objects;

/**
 * A multi-slot inventory that stores logical quantities separately
 * from Minecraft's ordinary ItemStack quantities.
 *
 * Normal mode respects each item's vanilla stack limit.
 * Expanded mode allows each slot to hold up to Integer.MAX_VALUE.
 *
 * ItemStacks returned by this class are always legal Minecraft stacks.
 */
public final class LogicalInventory {

    public static final int BASE_SLOT_COUNT = 144;
    public static final int EXPANDED_SLOT_COUNT = 360;

    private final LogicalStack[] slots;
    private final boolean expandedTreasure;

    /**
     * Creates a bag inventory using the correct slot count for its upgrade.
     *
     * Normal bags have 144 slots.
     * Bags with the permanent Expanding Treasure upgrade have 360 slots.
     */
    public LogicalInventory(boolean expandedTreasure) {
        this(
                expandedTreasure ? EXPANDED_SLOT_COUNT : BASE_SLOT_COUNT,
                expandedTreasure
        );
    }

    /**
     * Creates an inventory with a specific slot count.
     *
     * This constructor supports focused tests and internal prototypes.
     * Normal bag creation should use LogicalInventory(boolean).
     */
    LogicalInventory(int slotCount, boolean expandedTreasure) {
        if (slotCount <= 0) {
            throw new IllegalArgumentException(
                    "Inventory must have at least one slot."
            );
        }

        this.slots = new LogicalStack[slotCount];
        this.expandedTreasure = expandedTreasure;
    }

    /** Repair templates in place while preserving even oversized logical quantities. */
    public int repairDamagedItems(java.util.function.IntBinaryOperator repair) {
        int changed=0;
        for(int i=0;i<slots.length;i++){
            if(slots[i]==null)continue;
            var template=slots[i].getItemTemplate();
            if(!template.isDamaged())continue;
            int old=template.getDamageValue(),next=Math.max(0,Math.min(old,repair.applyAsInt(old,template.getMaxDamage())));
            if(next==old)continue;
            template.setDamageValue(next);slots[i]=LogicalStack.of(template,slots[i].getCount());changed++;
        }
        return changed;
    }

    public int getSlotCount() {
        return slots.length;
    }

    public boolean anyItemMatches(java.util.function.Predicate<ItemStack> predicate) {
        for (var slot : slots) {
            if (slot != null && slot.matchesItem(predicate)) return true;
        }
        return false;
    }

    public boolean anyChangedItemMatches(LogicalInventory before, java.util.function.BiPredicate<ItemStack, Integer> predicate) {
        for (int i = 0; i < slots.length; i++) {
            if (slots[i] == null) continue;
            var previous = i < before.slots.length ? before.slots[i] : null;
            if (previous != null && previous.getCount() == slots[i].getCount()
                    && slots[i].matchesItem(previous::canMerge)) continue;
            var slot = slots[i];
            if (slot.matchesItem(item -> predicate.test(item, slot.getCount()))) return true;
        }
        return false;
    }

    public boolean hasExpandedTreasure() {
        return expandedTreasure;
    }

    /**
     * Returns the logical quantity stored in a slot.
     */
    public int getLogicalCount(int slot) {
        checkSlot(slot);

        return slots[slot] == null ? 0 : slots[slot].getCount();
    }

    /**
     * Returns a legal ItemStack representation of a slot.
     *
     * This method never exposes the full oversized logical quantity.
     */
    public ItemStack getItemStack(int slot) {
        checkSlot(slot);

        LogicalStack logicalStack = slots[slot];

        if (logicalStack == null || logicalStack.isEmpty()) {
            return ItemStack.EMPTY;
        }

        ItemStack result = logicalStack.getItemTemplate();
        int visibleCount = Math.min(
                logicalStack.getCount(),
                result.getMaxStackSize()
        );

        return result.copyWithCount(visibleCount);
    }

    /**
     * Returns the maximum logical quantity for this item's slot.
     */
    public int getSlotCapacity(ItemStack item) {
        Objects.requireNonNull(item, "item");

        if (item.isEmpty()) {
            return 0;
        }

        return expandedTreasure
                ? com.adventurersbag.config.BagConfigFiles.expandedLimit()
                : item.getMaxStackSize();
    }

    /**
     * Inserts an ordinary legal ItemStack.
     *
     * Matching occupied slots are filled first, followed by empty slots.
     * The returned ItemStack contains anything that could not be inserted.
     *
     * The caller's input stack is never modified.
     */
    public ItemStack insert(ItemStack input) {
        Objects.requireNonNull(input, "input");

        if (input.isEmpty()) {
            return ItemStack.EMPTY;
        }

        if (input.getCount() > input.getMaxStackSize()) {
            throw new IllegalArgumentException(
                    "Input ItemStack exceeds its legal maximum size."
            );
        }

        int remaining = input.getCount() - (int) insertQuantity(input, input.getCount());
        return remaining == 0 ? ItemStack.EMPTY : input.copyWithCount(remaining);
    }

    /** Inserts a logical quantity without creating oversized Minecraft stacks. */
    public long insertQuantity(ItemStack input, long amount) {
        Objects.requireNonNull(input, "input");
        if (input.isEmpty() || amount <= 0) return 0;
        long remaining = amount;
        int capacity = getSlotCapacity(input);
        // First, merge into existing matching stacks.
        for (LogicalStack slot : slots) {
            if (remaining == 0) {
                break;
            }

            if (slot == null || !slot.canMerge(input)) {
                continue;
            }

            int available = capacity - slot.getCount();

            if (available <= 0) {
                continue;
            }

            int amountToAdd = (int) Math.min(remaining, available);
            int accepted = slot.add(amountToAdd);

            remaining -= accepted;
        }

        // Then, create stacks in empty slots.
        for (int slot = 0; slot < slots.length && remaining > 0; slot++) {
            if (slots[slot] != null) {
                continue;
            }

            int amountToAdd = (int) Math.min(remaining, capacity);

            slots[slot] = LogicalStack.of(input, amountToAdd);
            remaining -= amountToAdd;
        }

        return amount - remaining;
    }

    /**
     * Deposits into one explicitly chosen logical slot. No other slot is
     * touched, even if another slot could accept the remainder.
     * Returns an independent ItemStack containing the unaccepted items.
     */
    public ItemStack insertIntoSlot(int index, ItemStack input) {
        checkSlot(index);
        Objects.requireNonNull(input, "input");
        if (input.isEmpty()) return ItemStack.EMPTY;
        if (input.getCount() > input.getMaxStackSize()) {
            throw new IllegalArgumentException("Input stack exceeds its legal maximum");
        }
        int remaining = input.getCount() - insertSlotQuantity(index, input, input.getCount(), false);
        return remaining == 0 ? ItemStack.EMPTY : input.copyWithCount(remaining);
    }

    /** Prefer topping up one matching slot before opening an empty one. */
    public int firstSlotForBulkInsert(ItemStack item) {
        int empty = -1;
        int capacity = getSlotCapacity(item);
        if (capacity <= 0) return -1;
        for (int slot = 0; slot < slots.length; slot++) {
            var current = slots[slot];
            if (current == null) {
                if (empty < 0) empty = slot;
            } else if (current.getCount() < capacity && current.canMerge(item)) {
                return slot;
            }
        }
        return empty;
    }

    /** Accept a modded bulk offer without using its count as a stored ItemStack size. */
    public int insertSlotQuantity(int index, ItemStack template, int quantity, boolean simulate) {
        checkSlot(index);
        if (template.isEmpty() || quantity <= 0) return 0;
        LogicalStack current = slots[index];
        if (current != null && !current.canMerge(template)) return 0;
        int stored = current == null ? 0 : current.getCount();
        int accepted = Math.min(quantity, Math.max(0, getSlotCapacity(template) - stored));
        if (!simulate && accepted > 0) {
            if (current == null) slots[index] = LogicalStack.of(template, accepted);
            else current.add(accepted);
        }
        return accepted;
    }

    /**
     * Atomically distributes one legal cursor stack across specified logical
     * slots. Every destination and quantity is validated before any mutation.
     * No item identity can be replaced and no logical count can overflow.
     *
     * @return total accepted, or zero if any requested placement is invalid
     */
    public int distributeIntoSlots(ItemStack input, int[] indices, int[] amounts) {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(indices, "indices");
        Objects.requireNonNull(amounts, "amounts");
        if (input.isEmpty() || input.getCount() > input.getMaxStackSize()
                || indices.length != amounts.length || indices.length == 0) return 0;
        boolean[] seen = new boolean[slots.length];
        long requested = 0;
        for (int i = 0; i < indices.length; i++) {
            int at = indices[i];
            int count = amounts[i];
            if (at < 0 || at >= slots.length || seen[at] || count <= 0) return 0;
            seen[at] = true;
            LogicalStack previous = slots[at];
            if (previous != null && !previous.canMerge(input)) return 0;
            long existing = previous == null ? 0 : previous.getCount();
            if (existing + count > getSlotCapacity(input)) return 0;
            requested += count;
            if (requested > input.getCount()) return 0;
        }
        // Commit only after every destination passes validation.
        for (int i = 0; i < indices.length; i++) {
            int at = indices[i];
            if (slots[at] == null) slots[at] = LogicalStack.of(input, amounts[i]);
            else slots[at].add(amounts[i]);
        }
        return (int) requested;
    }

    /**
     * Replaces a slot with a vanilla-sized snapshot. Intended only for
     * regular vanilla menu mutations; not for changing oversized logical
     * slots, which must be modified with insert/extract operations.
     *
     * Rejects an oversized replacement instead of silently truncating it.
     */
    public boolean replaceVanillaSlot(int index, ItemStack replacement) {
        checkSlot(index);
        Objects.requireNonNull(replacement, "replacement");
        LogicalStack current = slots[index];
        if (current != null && current.getCount() > current.getMaxLegalStackSize()) {
            return false;
        }
        if (!replacement.isEmpty() && (replacement.getCount() < 1
                || replacement.getCount() > replacement.getMaxStackSize())) {
            return false;
        }
        slots[index] = replacement.isEmpty()
                ? null : LogicalStack.of(replacement, replacement.getCount());
        return true;
    }

    /** Debits an accepted logical transfer without creating an oversized ItemStack. */
    public int removeQuantity(int slot, ItemStack expected, int amount) {
        checkSlot(slot);
        LogicalStack current = slots[slot];
        if (current == null || !current.canMerge(expected)) return 0;
        int removed = current.removeQuantity(amount);
        if (current.isEmpty()) slots[slot] = null;
        return removed;
    }

    /** Extracts up to the requested quantity in one legal Minecraft stack. */
    public ItemStack extract(int slot, int requestedAmount) {
        checkSlot(slot);

        if (requestedAmount <= 0 || slots[slot] == null) {
            return ItemStack.EMPTY;
        }

        ItemStack extracted = slots[slot].extract(requestedAmount);

        if (slots[slot].isEmpty()) {
            slots[slot] = null;
        }

        return extracted;
    }

    /**
     * Consolidates identical items and physically sorts the resulting logical
     * stacks once. No cursor-sized ItemStacks are used to move stored items.
     *
     * The entire result is constructed and checked before any slot is changed.
     * Item identity includes Minecraft data components; display names alone
     * are never used to determine whether stacks may merge.
     *
     * @return true only when at least one logical slot actually changes
     */
    public boolean sortOnce(int mode) {
        if (mode < 1 || mode > 3) return false;

        // Take an immutable-in-practice snapshot of every item identity and
        // accumulate totals as long: many expanded slots together can exceed
        // Integer.MAX_VALUE even though one slot cannot.
        java.util.List<SortGroup> groups = new java.util.ArrayList<>();
        long originalTotal = getTotalCount();
        for (LogicalStack slot : slots) {
            if (slot == null || slot.isEmpty()) continue;
            ItemStack template = slot.getItemTemplate();
            SortGroup matching = null;
            for (SortGroup group : groups) {
                if (ItemStack.isSameItemSameComponents(group.template, template)) {
                    matching = group;
                    break;
                }
            }
            if (matching == null) {
                groups.add(new SortGroup(template, slot.getCount()));
            } else {
                matching.count = Math.addExact(matching.count, slot.getCount());
            }
        }

        java.util.List<LogicalStack> consolidated = new java.util.ArrayList<>();
        for (SortGroup group : groups) {
            int capacity = getSlotCapacity(group.template);
            if (capacity <= 0) return false;
            long remaining = group.count;
            while (remaining > 0) {
                int amount = (int) Math.min(remaining, (long) capacity);
                consolidated.add(LogicalStack.of(group.template, amount));
                // A malformed over-capacity inventory is never partially sorted.
                if (consolidated.size() > slots.length) return false;
                remaining -= amount;
            }
        }

        java.util.Comparator<LogicalStack> order = switch (mode) {
            case 2 -> java.util.Comparator.comparing((LogicalStack stack) ->
                        net.minecraft.core.registries.BuiltInRegistries.ITEM
                                .getKey(stack.getItemTemplate().getItem()).getNamespace())
                    .thenComparing(stack -> stack.getItemTemplate().getHoverName().getString()
                            .toLowerCase(java.util.Locale.ROOT));
            case 3 -> java.util.Comparator.<LogicalStack>comparingInt(LogicalStack::getCount)
                    .reversed().thenComparing(stack -> stack.getItemTemplate().getHoverName()
                            .getString().toLowerCase(java.util.Locale.ROOT));
            default -> java.util.Comparator.comparing(stack -> stack.getItemTemplate()
                    .getHoverName().getString().toLowerCase(java.util.Locale.ROOT));
        };
        consolidated.sort(order);

        LogicalStack[] proposed = new LogicalStack[slots.length];
        long resultTotal = 0;
        for (int i = 0; i < consolidated.size(); i++) {
            LogicalStack stack = consolidated.get(i);
            if (stack.getCount() <= 0 || stack.getCount() > getSlotCapacity(stack.getItemTemplate())) {
                return false;
            }
            resultTotal = Math.addExact(resultTotal, stack.getCount());
            proposed[i] = stack;
        }
        if (resultTotal != originalTotal) return false;

        boolean changed = false;
        for (int i = 0; i < slots.length; i++) {
            LogicalStack old = slots[i];
            LogicalStack replacement = proposed[i];
            if (old == null && replacement == null) continue;
            if (old == null || replacement == null
                    || old.getCount() != replacement.getCount()
                    || !ItemStack.isSameItemSameComponents(
                            old.getItemTemplate(), replacement.getItemTemplate())) {
                changed = true;
                break;
            }
        }
        if (!changed) return false;
        System.arraycopy(proposed, 0, slots, 0, slots.length);
        return true;
    }

    private static final class SortGroup {
        private final ItemStack template;
        private long count;

        private SortGroup(ItemStack template, long count) {
            this.template = template.copyWithCount(1);
            this.count = count;
        }
    }

    /**
     * Returns whether every slot is empty.
     */
    public boolean isEmpty() {
        for (LogicalStack slot : slots) {
            if (slot != null && !slot.isEmpty()) {
                return false;
            }
        }

        return true;
    }

    /**
     * Returns the total logical quantity across all slots.
     *
     * A long is used because the total can exceed Integer.MAX_VALUE.
     */
    public long getTotalCount() {
        long total = 0;

        for (LogicalStack slot : slots) {
            if (slot != null) {
                total += slot.getCount();
            }
        }

        return total;
    }

    /**
     * Restores one occupied slot from persistent data.
     *
     * This is intentionally package-private so persistence code in this
     * package can restore slots without exposing arbitrary slot mutation
     * to the rest of the mod.
     *
     * The supplied ItemStack must be a one-item template. Its logical
     * quantity is stored separately and may exceed vanilla stack limits
     * only when this inventory has the expanded upgrade.
     */
    void restoreSlot(int slot, ItemStack itemTemplate, int logicalCount) {
        checkSlot(slot);
        Objects.requireNonNull(itemTemplate, "itemTemplate");

        if (slots[slot] != null) {
            throw new IllegalStateException(
                    "Cannot restore into occupied inventory slot: " + slot
            );
        }

        if (itemTemplate.isEmpty() || itemTemplate.getCount() != 1) {
            throw new IllegalArgumentException(
                    "Restored item template must contain exactly one item."
            );
        }

        if (logicalCount <= 0) {
            throw new IllegalArgumentException(
                    "Restored logical quantity must be positive: " + logicalCount
            );
        }

        int capacity = expandedTreasure ? LogicalStack.MAX_LOGICAL_COUNT : itemTemplate.getMaxStackSize();

        if (logicalCount > capacity) {
            throw new IllegalArgumentException(
                    "Restored quantity " + logicalCount
                            + " exceeds slot capacity " + capacity
                            + " for slot " + slot
            );
        }

        slots[slot] = LogicalStack.of(itemTemplate, logicalCount);
    }

    public LogicalInventory expandedCopy() {
        var expanded = new LogicalInventory(true);
        for (int i = 0; i < slots.length; i++) {
            if (slots[i] != null) expanded.restoreSlot(i, slots[i].getItemTemplate(), slots[i].getCount());
        }
        return expanded;
    }

    /** Detached transaction candidate, preserving oversized logical counts. */
    public LogicalInventory copy() {
        var result=new LogicalInventory(slots.length,expandedTreasure);
        for(int i=0;i<slots.length;i++)if(slots[i]!=null)result.slots[i]=LogicalStack.of(slots[i].getItemTemplate(),slots[i].getCount());
        return result;
    }
    public boolean sameContents(LogicalInventory other) {
        if(other==null||other.slots.length!=slots.length||other.expandedTreasure!=expandedTreasure)return false;
        for(int i=0;i<slots.length;i++)if(getLogicalCount(i)!=other.getLogicalCount(i)||!ItemStack.isSameItemSameComponents(getItemStack(i),other.getItemStack(i)))return false;
        return true;
    }
    public void replaceWith(LogicalInventory other) {
        if(other.slots.length!=slots.length||other.expandedTreasure!=expandedTreasure)throw new IllegalArgumentException("Inventory shape changed");
        for(int i=0;i<slots.length;i++)slots[i]=other.slots[i]==null?null:LogicalStack.of(other.slots[i].getItemTemplate(),other.slots[i].getCount());
    }

    private void checkSlot(int slot) {
        if (slot < 0 || slot >= slots.length) {
            throw new IndexOutOfBoundsException(
                    "Invalid inventory slot: " + slot
            );
        }
    }
}
