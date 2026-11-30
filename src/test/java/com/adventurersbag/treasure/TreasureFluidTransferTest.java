package com.adventurersbag.treasure;

import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class TreasureFluidTransferTest {
    @Test
    void snapshotIsIndependentAndBoundsAggregateFluidAmounts() {
        var water = new FluidStack(Fluids.WATER, Integer.MAX_VALUE - 100);
        var moreWater = new FluidStack(Fluids.WATER, 200);
        var lava = new FluidStack(Fluids.LAVA, 500);
        var tanks = new FluidTank(0) {
            @Override public int getTanks() { return 3; }
            @Override public FluidStack getFluidInTank(int tank) {
                return switch (tank) {
                    case 0 -> water;
                    case 1 -> moreWater;
                    default -> lava;
                };
            }
        };

        var snapshot = TreasureFluidTransfer.snapshot(tanks);
        assertEquals(2, snapshot.size());
        assertEquals(Integer.MAX_VALUE, snapshot.getFirst().getAmount());
        assertEquals(500, snapshot.getLast().getAmount());
        snapshot.getFirst().shrink(1000);
        assertEquals(Integer.MAX_VALUE - 100, water.getAmount());
        assertEquals(200, moreWater.getAmount());
    }
}
