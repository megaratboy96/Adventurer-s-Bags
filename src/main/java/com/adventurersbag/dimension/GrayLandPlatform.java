package com.adventurersbag.dimension;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.properties.WallSide;
import net.minecraft.world.level.block.state.BlockState;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Permanent, emergency-only 3x3 floor with a guarded 5x5 footprint.
 * Never replaces a non-air block; no ticking entity or forced chunk ticket.
 * The south-facing one-block opening lets a player leave on foot. */
public final class GrayLandPlatform {
    private GrayLandPlatform() { }

    /** Top of the supporting blocks, leaving room for a player above them. */
    static int clampFloorY(ServerLevel level, int requestedY) {
        return ExitSafetyPolicy.platformFloorY(
                level.getMinBuildHeight(), level.getMaxBuildHeight(), requestedY);
    }

    static boolean fits(ServerLevel level, BlockPos center) {
        int floorY = center.getY();
        if (floorY < level.getMinBuildHeight() || floorY + 2 >= level.getMaxBuildHeight()) return false;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                boolean floor = GrayLandPlatformLayout.floor(dx, dz);
                boolean wall = GrayLandPlatformLayout.wall(dx, dz);
                if (!floor && !wall) continue;
                BlockPos block = center.offset(dx, floor ? 0 : 1, dz);
                if (!level.getWorldBorder().isWithinBounds(block)
                        || !level.getBlockState(block).isAir()
                        || !level.getFluidState(block).isEmpty()) return false;
                // Do not entomb a player or overwrite anything above the floor.
                if (floor && (!level.getBlockState(block.above()).isAir()
                        || !level.getBlockState(block.above(2)).isAir())) return false;
            }
        }
        return true;
    }

    /** Only use already-empty space, including a low-altitude fallback if the entry was above height. */
    public static BlockPos create(ServerLevel level, Vec3 original, java.util.function.Predicate<BlockPos> safeFloor) {
        int floorY = clampFloorY(level, (int)Math.floor(original.y));
        BlockPos origin = new BlockPos((int)Math.floor(original.x), floorY, (int)Math.floor(original.z));
        // Keep the footprint bounded to 16 blocks in each horizontal direction.
        // Every candidate receives a full preflight before ANY placement.
        for (int r = 0; r <= 16; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    BlockPos center = origin.offset(dx, 0, dz);
                    level.getChunkAt(center);
                    if (!fits(level, center) || !safeFloor.test(center)) continue;
                    if (install(level, center)) return center;
                    // An integration veto occurred: never try other sites after
                    // a failed placement, and never teleport onto a partial floor.
                    return null;
                }
            }
        }
        return null;
    }

    private static boolean install(ServerLevel level, BlockPos center) {
        List<BlockPos> placed = new ArrayList<>();
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) {
            boolean floor = GrayLandPlatformLayout.floor(x, z);
            if (!floor && !GrayLandPlatformLayout.wall(x, z)) continue;
            BlockPos pos = center.offset(x, floor ? 0 : 1, z);
            BlockState state = floor ? GrayLandBlocks.GRAY_LAND.get().defaultBlockState()
                    : GrayLandBlocks.THE_WALL.get().defaultBlockState();
            if (!level.setBlock(pos, state, 3) || !level.getBlockState(pos).is(state.getBlock())) {
                for (BlockPos prior : placed) {
                    BlockState current = level.getBlockState(prior);
                    if (current.is(GrayLandBlocks.GRAY_LAND.get())
                            || current.is(GrayLandBlocks.THE_WALL.get())) {
                        level.setBlock(prior, Blocks.AIR.defaultBlockState(), 3);
                    }
                }
                return false;
            }
            placed.add(pos);
        }
        // Blocks placed with default states do not always calculate wall arms.
        // Set the connections explicitly using the fixed platform footprint.
        // Keep a center post at corners; straight runs connect as low walls.
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) {
            if (!GrayLandPlatformLayout.wall(x, z)) continue;
            BlockPos wallPos = center.offset(x, 1, z);
            boolean north = GrayLandPlatformLayout.wall(x, z - 1);
            boolean east = GrayLandPlatformLayout.wall(x + 1, z);
            boolean south = GrayLandPlatformLayout.wall(x, z + 1);
            boolean west = GrayLandPlatformLayout.wall(x - 1, z);
            BlockState connected = GrayLandBlocks.THE_WALL.get().defaultBlockState()
                    .setValue(WallBlock.NORTH_WALL, north ? WallSide.LOW : WallSide.NONE)
                    .setValue(WallBlock.EAST_WALL, east ? WallSide.LOW : WallSide.NONE)
                    .setValue(WallBlock.SOUTH_WALL, south ? WallSide.LOW : WallSide.NONE)
                    .setValue(WallBlock.WEST_WALL, west ? WallSide.LOW : WallSide.NONE)
                    .setValue(WallBlock.UP, !(north && south && !east && !west)
                            && !(east && west && !north && !south));
            level.setBlock(wallPos, connected, 3);
        }
        return true;
    }

    public static void award(ServerPlayer player) {
        var advancement = player.getServer().getAdvancements().get(
                ResourceLocation.fromNamespaceAndPath("adventurersbag", "to_the_wall_and_back"));
        if (advancement != null) player.getAdvancements().award(advancement, "emergency_platform");
    }
}
