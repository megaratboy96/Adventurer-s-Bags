package com.adventurersbag.menu;

/** Menu indexes for the 27 player main-inventory slots, excluding the nine-slot hotbar. */
public final class BagTransferLayout {
    public static final int PLAYER_MAIN_START = BagPageLayout.SLOTS_PER_PAGE;
    public static final int PLAYER_MAIN_END_EXCLUSIVE = PLAYER_MAIN_START + 27;

    public static final int PLAYER_INVENTORY_END_EXCLUSIVE = PLAYER_MAIN_END_EXCLUSIVE + 9;

    public static boolean inPlayerInventory(int menuSlot) {
        return menuSlot >= PLAYER_MAIN_START && menuSlot < PLAYER_INVENTORY_END_EXCLUSIVE;
    }

    private BagTransferLayout() { }

    public static boolean inPlayerMainInventory(int menuSlot) {
        return menuSlot >= PLAYER_MAIN_START && menuSlot < PLAYER_MAIN_END_EXCLUSIVE;
    }
}
