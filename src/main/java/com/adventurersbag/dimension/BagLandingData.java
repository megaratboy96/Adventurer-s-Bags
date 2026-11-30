package com.adventurersbag.dimension;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * A single, stable arrival anchor stored in the pocket dimension's own data.
 * Never recalculates the anchor from the tallest block after its first use.
 */
public final class BagLandingData extends SavedData {
    public static final String STORAGE_ID = "adventurers_bag_landing";
    public static final Factory<BagLandingData> FACTORY =
            new Factory<>(BagLandingData::new, BagLandingData::load);

    private BlockPos anchor;

    public BagLandingData() { }

    public BlockPos getAnchor() {
        return anchor;
    }

    public void initialize(BlockPos firstSafePosition) {
        if (anchor != null) return;
        anchor = firstSafePosition.immutable();
        setDirty();
    }

    public static BagLandingData load(CompoundTag tag, HolderLookup.Provider registries) {
        BagLandingData result = new BagLandingData();
        if (tag.contains("Anchor", Tag.TAG_COMPOUND)) {
            CompoundTag a = tag.getCompound("Anchor");
            if (!a.contains("X", Tag.TAG_INT) || !a.contains("Y", Tag.TAG_INT)
                    || !a.contains("Z", Tag.TAG_INT)) {
                throw new IllegalStateException("Invalid pocket dimension arrival anchor");
            }
            result.anchor = new BlockPos(a.getInt("X"), a.getInt("Y"), a.getInt("Z"));
        }
        return result;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        if (anchor != null) {
            CompoundTag a = new CompoundTag();
            a.putInt("X", anchor.getX());
            a.putInt("Y", anchor.getY());
            a.putInt("Z", anchor.getZ());
            tag.put("Anchor", a);
        }
        return tag;
    }
}
