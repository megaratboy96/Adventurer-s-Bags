package com.adventurersbag.compat;

import net.minecraft.world.item.ItemStack;

/** Component-aware immutable map key; keeps terminal updates linear even with many named variants. */
public final class MeItemKey {
    private final ItemStack item;
    public MeItemKey(ItemStack item){this.item=item.copyWithCount(1);}
    @Override public boolean equals(Object other){return other instanceof MeItemKey key&&ItemStack.isSameItemSameComponents(item,key.item);}
    @Override public int hashCode(){return ItemStack.hashItemAndComponents(item);}
}
