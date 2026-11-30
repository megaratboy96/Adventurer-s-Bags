package com.adventurersbag.menu;

/** Pure paging arithmetic for a six-row chest-style bag viewer. */
public final class BagPageLayout {
    public static final int SLOTS_PER_PAGE = 54;

    private BagPageLayout() { }

    public static int pageCount(int totalSlots) {
        if (totalSlots <= 0) throw new IllegalArgumentException("totalSlots must be positive");
        return (totalSlots - 1) / SLOTS_PER_PAGE + 1;
    }

    public static int slotIndex(int page, int viewerSlot, int totalSlots) {
        if (page < 0 || page >= pageCount(totalSlots)
                || viewerSlot < 0 || viewerSlot >= SLOTS_PER_PAGE) {
            throw new IndexOutOfBoundsException("Invalid bag page or viewer slot");
        }
        int index = page * SLOTS_PER_PAGE + viewerSlot;
        return index < totalSlots ? index : -1;
    }

    public static int nextPage(int currentPage, int totalSlots) {
        return (currentPage + 1) % pageCount(totalSlots);
    }
}
