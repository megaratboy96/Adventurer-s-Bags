package com.adventurersbag.menu;

/** Vanilla-style pickup quantities for legal-size views of logical inventory slots. */
public final class BagClickAmounts {
    private BagClickAmounts() { }

    /**
     * A logical slot may hold more than an ordinary stack. Mouse pickup operates
     * on at most one visible legal stack: left gets all; right gets half rounded up.
     * @param button 0 for left click, 1 for right click
     */
    public static int withdrawal(int visibleCount, int maxStackSize, int button) {
        if (visibleCount < 0 || maxStackSize < 1 || (button != 0 && button != 1)) {
            throw new IllegalArgumentException("Invalid cursor pickup request");
        }
        int legal = Math.min(visibleCount, maxStackSize);
        return button == 0 ? legal : (legal + 1) / 2;
    }
}
