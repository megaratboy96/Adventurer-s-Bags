package com.adventurersbag.dimension;

import com.adventurersbag.AdventurersBagMod;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Blocks used by the emergency exit platform. */
public final class GrayLandBlocks {
    public static final DeferredRegister.Blocks BLOCKS =
            DeferredRegister.createBlocks(AdventurersBagMod.MOD_ID);
    public static final DeferredBlock<Block> GRAY_LAND = BLOCKS.registerSimpleBlock(
            "the_gray_land", BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_GRAY).strength(-1.0F, 3600000.0F));
    public static final DeferredBlock<WallBlock> THE_WALL = BLOCKS.registerBlock(
            "the_wall", WallBlock::new, BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_GRAY).strength(-1.0F, 3600000.0F));
    private GrayLandBlocks() { }
}
