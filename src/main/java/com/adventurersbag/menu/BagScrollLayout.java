package com.adventurersbag.menu;

/** Pure arithmetic for the nine-column, six-row scrolling inventory viewport. */
public final class BagScrollLayout {
    public static final int COLUMNS = 9;
    public static final int VISIBLE_ROWS = 6;
    public static final int VISIBLE_SLOTS = COLUMNS * VISIBLE_ROWS;

    private BagScrollLayout() { }

    public static int maxFirstRow(int totalSlots) {
        if (totalSlots <= 0) throw new IllegalArgumentException("totalSlots must be positive");
        return Math.max(0, (totalSlots + COLUMNS - 1) / COLUMNS - VISIBLE_ROWS);
    }

    public static int clampFirstRow(int requested, int totalSlots) {
        return Math.max(0, Math.min(requested, maxFirstRow(totalSlots)));
    }

    public static int persistentIndex(int firstRow, int displaySlot, int totalSlots) {
        if (displaySlot < 0 || displaySlot >= VISIBLE_SLOTS) return -1;
        if (firstRow < 0 || firstRow > maxFirstRow(totalSlots)) return -1;
        int index = firstRow * COLUMNS + displaySlot;
        return index < totalSlots ? index : -1;
    }
}
