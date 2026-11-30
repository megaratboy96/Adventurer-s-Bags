package com.adventurersbag.inventory;

import net.minecraft.world.item.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CraftingSnapshotTest {
    @Test void snapshotsPreserveHugeCountsAndRemainDetached(){
        var source=new LogicalInventory(true);source.restoreSlot(0,new ItemStack(Items.DIAMOND),Integer.MAX_VALUE);
        var candidate=source.copy();assertTrue(source.sameContents(candidate));candidate.extract(0,64);
        assertEquals(Integer.MAX_VALUE,source.getLogicalCount(0));assertFalse(source.sameContents(candidate));
        source.replaceWith(candidate);assertEquals(Integer.MAX_VALUE-64,source.getLogicalCount(0));
    }
}
