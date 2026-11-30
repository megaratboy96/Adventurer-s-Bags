package com.adventurersbag.compat;

import net.neoforged.neoforge.items.IItemHandler;

/** Supplies the bag's bulk handler only for Mekanism's transporter pull requests. */
public interface MekanismBulkSource extends IItemHandler {
    IItemHandler mekanismPullHandler();
}
