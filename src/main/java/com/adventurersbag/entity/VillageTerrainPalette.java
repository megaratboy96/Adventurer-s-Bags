package com.adventurersbag.entity;

import net.minecraft.core.Holder;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

enum VillageTerrainPalette {
    GRASS(Blocks.DIRT_PATH, Blocks.DIRT, Blocks.STONE_BRICKS),
    BADLANDS(Blocks.CUT_RED_SANDSTONE, Blocks.RED_SANDSTONE, Blocks.RED_SANDSTONE),
    SAND(Blocks.CUT_SANDSTONE, Blocks.SANDSTONE, Blocks.SANDSTONE),
    ROCK(Blocks.COBBLESTONE, Blocks.STONE, Blocks.COBBLESTONE);

    final Block road;
    final Block soil;
    final Block foundation;

    VillageTerrainPalette(Block road, Block soil, Block foundation) {
        this.road = road;
        this.soil = soil;
        this.foundation = foundation;
    }

    static VillageTerrainPalette forBiome(Holder<Biome> biome) {
        if (biome.is(BiomeTags.IS_BADLANDS)) return BADLANDS;
        if (biome.is(Biomes.DESERT) || biome.is(BiomeTags.IS_BEACH)) return SAND;
        if (biome.is(BiomeTags.IS_MOUNTAIN)) return ROCK;
        return GRASS;
    }

    static VillageTerrainPalette forGround(BlockState state, Holder<Biome> biome) {
        if (state.is(Blocks.RED_SAND) || state.is(Blocks.RED_SANDSTONE) || state.is(BlockTags.TERRACOTTA)) return BADLANDS;
        if (state.is(BlockTags.SAND) || state.is(Blocks.SANDSTONE)) return SAND;
        if (state.is(BlockTags.BASE_STONE_OVERWORLD) && !state.is(Blocks.DEEPSLATE)) return ROCK;
        return forBiome(biome);
    }

    static VillageTerrainPalette read(String value) {
        for (var palette : values()) {
            if (palette.name().equals(value)) return palette;
        }
        return GRASS;
    }

    static boolean isPath(BlockState state) {
        for (var palette : values()) {
            if (state.is(palette.road)) return true;
        }
        return false;
    }
}
