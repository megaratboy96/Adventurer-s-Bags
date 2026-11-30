
package com.adventurersbag.inventory;

import net.minecraft.world.item.ItemStack;

import java.util.Objects;

/**
 * Represents an item stack whose logical quantity can exceed
 * Minecraft's normal ItemStack limit.
 *
 * The actual item and its data components are stored in a private
 * one-item ItemStack. The logical quantity is stored separately.
 *
 * This class never creates or exposes an oversized ItemStack.
 */
public final class LogicalStack {

    public static final int MAX_LOGICAL_COUNT = Integer.MAX_VALUE;

    private final ItemStack itemTemplate;
    private int count;

    private LogicalStack(ItemStack itemTemplate, int count) {
        this.itemTemplate = itemTemplate.copyWithCount(1);
        this.count = count;
    }

    public static LogicalStack empty() {
        return new LogicalStack(ItemStack.EMPTY, 0);
    }

    public static LogicalStack of(ItemStack source, int logicalCount) {
        Objects.requireNonNull(source, "source");

        if (logicalCount < 0 || logicalCount > MAX_LOGICAL_COUNT) {
            throw new IllegalArgumentException("Invalid logical count: " + logicalCount);
        }

        if (logicalCount == 0) {
            return empty();
        }

        if (source.isEmpty()) {
            throw new IllegalArgumentException("Cannot create a non-empty logical stack from an empty ItemStack.");
        }

        return new LogicalStack(source, logicalCount);
    }

    public static LogicalStack fromItemStack(ItemStack source) {
        Objects.requireNonNull(source, "source");

        if (source.isEmpty()) {
            return empty();
        }

        return of(source, source.getCount());
    }

    public boolean isEmpty() {
        return count == 0;
    }

    public int getCount() {
        return count;
    }

    public int getMaxLegalStackSize() {
        return isEmpty() ? 0 : itemTemplate.getMaxStackSize();
    }

    public int getRemainingCapacity() {
        return isEmpty() ? 0 : MAX_LOGICAL_COUNT - count;
    }

    public ItemStack getItemTemplate() {
        return isEmpty() ? ItemStack.EMPTY : itemTemplate.copyWithCount(1);
    }

    boolean matchesItem(java.util.function.Predicate<ItemStack> predicate) {
        return !isEmpty() && predicate.test(itemTemplate);
    }

    public boolean canMerge(ItemStack other) {
        return !isEmpty()
                && other != null
                && !other.isEmpty()
                && ItemStack.isSameItemSameComponents(itemTemplate, other);
    }

    public int add(int amount) {
        if (amount < 0) {
            throw new IllegalArgumentException("Cannot add a negative quantity.");
        }

        if (isEmpty() && amount > 0) {
            throw new IllegalStateException(
                    "Cannot add items to an empty logical stack. Create it from an ItemStack first."
            );
        }

        int accepted = Math.min(amount, getRemainingCapacity());
        count += accepted;

        return accepted;
    }

    public int remove(int amount) {
        if (amount < 0) {
            throw new IllegalArgumentException("Cannot remove a negative quantity.");
        }

        int removed = Math.min(amount, count);
        count -= removed;

        return removed;
    }

    public ItemStack extract(int requestedAmount) {
        if (requestedAmount <= 0 || isEmpty()) {
            return ItemStack.EMPTY;
        }

        int legalAmount = Math.min(requestedAmount, getMaxLegalStackSize());
        int extractedAmount = Math.min(legalAmount, count);

        if (extractedAmount <= 0) {
            return ItemStack.EMPTY;
        }

        ItemStack result = itemTemplate.copyWithCount(extractedAmount);
        count -= extractedAmount;

        return result;
    }

    int removeQuantity(int amount) {
        int removed = Math.clamp(amount, 0, count);
        count -= removed;
        return removed;
    }

    public LogicalStack copy() {
        return isEmpty()
                ? empty()
                : new LogicalStack(itemTemplate, count);
    }
}
