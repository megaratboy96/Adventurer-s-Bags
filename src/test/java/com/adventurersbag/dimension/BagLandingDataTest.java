package com.adventurersbag.dimension;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BagLandingDataTest {
    @Test
    void keepsTheFirstAnchorEvenIfCalledAgain() {
        var data = new BagLandingData();
        data.initialize(new BlockPos(0, 64, 0));
        data.initialize(new BlockPos(0, 100, 0));
        assertEquals(new BlockPos(0, 64, 0), data.getAnchor());
    }

    @Test
    void anchorRoundTrip() {
        var data = new BagLandingData();
        data.initialize(new BlockPos(5, 72, -3));
        var restored = BagLandingData.load(data.save(new CompoundTag(), null), null);
        assertEquals(new BlockPos(5, 72, -3), restored.getAnchor());
    }
}
