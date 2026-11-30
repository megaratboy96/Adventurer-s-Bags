package com.adventurersbag.treasure;

import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Reads the blocks that would be present after a pile edit without changing the world. */
record StructureMoveBlockView(ServerLevel level, Map<BlockPos, BlockState> changes) implements LevelReader {
    @Override public BlockState getBlockState(BlockPos pos) {
        var state = changes.get(pos);
        return state == null ? level.getBlockState(pos) : state;
    }

    @Override public BlockEntity getBlockEntity(BlockPos pos) {
        return changes.containsKey(pos) ? null : level.getBlockEntity(pos);
    }

    @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
    @Override public ChunkAccess getChunk(int x, int z, ChunkStatus status, boolean load) { return level.getChunk(x, z, status, load); }
    @Override public boolean hasChunk(int x, int z) { return level.hasChunk(x, z); }
    @Override public int getHeight(Heightmap.Types type, int x, int z) { return level.getHeight(type, x, z); }
    @Override public int getSkyDarken() { return level.getSkyDarken(); }
    @Override public BiomeManager getBiomeManager() { return level.getBiomeManager(); }
    @Override public Holder<Biome> getUncachedNoiseBiome(int x, int y, int z) { return level.getUncachedNoiseBiome(x, y, z); }
    @Override public boolean isClientSide() { return false; }
    @Override public int getSeaLevel() { return level.getSeaLevel(); }
    @Override public DimensionType dimensionType() { return level.dimensionType(); }
    @Override public RegistryAccess registryAccess() { return level.registryAccess(); }
    @Override public FeatureFlagSet enabledFeatures() { return level.enabledFeatures(); }
    @Override public float getShade(Direction direction, boolean shade) { return level.getShade(direction, shade); }
    @Override public LevelLightEngine getLightEngine() { return level.getLightEngine(); }
    @Override public WorldBorder getWorldBorder() { return level.getWorldBorder(); }
    @Override public List<VoxelShape> getEntityCollisions(Entity entity, AABB box) { return level.getEntityCollisions(entity, box); }
}
