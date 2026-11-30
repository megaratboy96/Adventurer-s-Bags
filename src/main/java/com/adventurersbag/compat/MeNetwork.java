package com.adventurersbag.compat;

import net.minecraft.world.item.ItemStack;
import java.util.List;

/** No AE2 types escape the optional adapter. All methods run on the logical server. */
public interface MeNetwork {
    record Entry(ItemStack item,long count) { }
    Object identity();
    List<Entry> contents();
    default List<Entry> countsFor(ItemStack[] requested) {
        return contents().stream().filter(entry -> java.util.Arrays.stream(requested)
                .anyMatch(stack -> ItemStack.isSameItemSameComponents(stack, entry.item()))).toList();
    }
    int insert(ItemStack offered,boolean simulate);
    default int insertQuantity(ItemStack template, int count) {
        int batch = Math.min(count, template.getMaxStackSize());
        return batch <= 0 ? 0 : MeTransfer.accepted(batch, insert(template.copyWithCount(batch), false));
    }
    default long extractQuantity(ItemStack key, long amount, boolean simulate) { return 0; }
    default int insertFluid(net.neoforged.neoforge.fluids.FluidStack fluid, boolean simulate) { return 0; }
    ItemStack extract(ItemStack key,int amount);
}
