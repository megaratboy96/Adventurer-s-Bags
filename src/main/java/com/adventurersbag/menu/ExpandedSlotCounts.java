package com.adventurersbag.menu;

import java.util.function.Consumer;
import net.minecraft.world.inventory.DataSlot;

/** Syncs full logical counts while the inventory slots carry vanilla-sized stacks. */
public final class ExpandedSlotCounts {
    private final int[] counts = new int[BagPageLayout.SLOTS_PER_PAGE];

    public int get(ReadOnlyBagPage page, int slot) {
        return page == null ? counts[slot] : page.expandedCount(slot);
    }

    public void register(ReadOnlyBagPage page, Consumer<DataSlot> register) {
        for (int index = 0; index < counts.length; index++) {
            int slot = index;
            // Menu data values are signed shorts on the wire.
            for (int shift : new int[]{0, 16}) {
                register.accept(new DataSlot() {
                    @Override public int get() { return (short) (ExpandedSlotCounts.this.get(page, slot) >>> shift); }
                    @Override public void set(int value) {
                        int mask = 0xFFFF << shift;
                        counts[slot] = (counts[slot] & ~mask) | ((value & 0xFFFF) << shift);
                    }
                });
            }
        }
    }
}
