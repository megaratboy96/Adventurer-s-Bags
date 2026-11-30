package com.adventurersbag.dimension;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashSet;
import java.util.Set;

/**
 * Only locked chunks immediately touching unlocked chunks receive a temporary
 * one-block perimeter on the locked side: stone at Y64, oak fence at Y65.
 * Positions are persisted so removal never guesses about player-placed blocks.
 * No player-movement restriction, wall, or world-wide platform is generated.
 */
public final class BagTemporaryBorder extends SavedData {
    public static final String STORAGE_ID = "adventurers_bag_temporary_border";
    private static final int VERSION = 1;
    public static final Factory<BagTemporaryBorder> FACTORY =
            new Factory<>(BagTemporaryBorder::new, BagTemporaryBorder::load);
    private final Set<Long> owned = new HashSet<>();

    public BagTemporaryBorder() { }

    public static BagTemporaryBorder forLevel(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, STORAGE_ID);
    }

    public static boolean isBorderPosition(int x, int z, int chunkX, int chunkZ) {
        return (x >> 4) == chunkX && (z >> 4) == chunkZ
                && ((x & 15) == 0 || (x & 15) == 15 || (z & 15) == 0 || (z & 15) == 15);
    }

    /** A position is replaceable only if this dimension's saved border owns it. */
    public boolean isOwnedBorder(BlockPos pos, BlockState state) {
        return owned.contains(pos.asLong()) &&
                (pos.getY() == BagInterior.FLOOR_Y && state.is(Blocks.STONE)
                 || pos.getY() == BagInterior.ARRIVAL_Y && state.is(Blocks.OAK_FENCE));
    }

    /** Called after four starting chunks are created and after each new unlock. */
    public void extendAroundUnlocked(ServerLevel level, BagUnlockedChunksData chunks) {
        for (long encoded : chunks.snapshot()) {
            int cx = (int) (encoded >> 32);
            int cz = (int) encoded;
            borderIfLocked(level, chunks, cx - 1, cz, 15, -1);
            borderIfLocked(level, chunks, cx + 1, cz, 0, -1);
            borderIfLocked(level, chunks, cx, cz - 1, -1, 15);
            borderIfLocked(level, chunks, cx, cz + 1, -1, 0);
            // A diagonal locked chunk needs its nearest corner filled too.
            // Without these four cells the edge appears visually disconnected
            // at the four-way junction of two unlocked/locked boundaries.
            cornerIfLocked(level, chunks, cx - 1, cz - 1, 15, 15);
            cornerIfLocked(level, chunks, cx + 1, cz - 1, 0, 15);
            cornerIfLocked(level, chunks, cx - 1, cz + 1, 15, 0);
            cornerIfLocked(level, chunks, cx + 1, cz + 1, 0, 0);
        }
    }

    private void borderIfLocked(ServerLevel level, BagUnlockedChunksData chunks,
                                int cx, int cz, int fixedLocalX, int fixedLocalZ) {
        if (chunks.isUnlocked(cx, cz)) return;
        for (int i = 0; i < 16; i++) {
            int x = cx * 16 + (fixedLocalX < 0 ? i : fixedLocalX);
            int z = cz * 16 + (fixedLocalZ < 0 ? i : fixedLocalZ);
            addIfAir(level, new BlockPos(x, BagInterior.FLOOR_Y, z), Blocks.STONE.defaultBlockState());
            addIfAir(level, new BlockPos(x, BagInterior.ARRIVAL_Y, z), Blocks.OAK_FENCE.defaultBlockState());
        }
    }

    private void cornerIfLocked(ServerLevel level, BagUnlockedChunksData chunks,
                                int cx, int cz, int localX, int localZ) {
        if (chunks.isUnlocked(cx, cz)) return;
        int x = cx * 16 + localX, z = cz * 16 + localZ;
        addIfAir(level, new BlockPos(x, BagInterior.FLOOR_Y, z), Blocks.STONE.defaultBlockState());
        addIfAir(level, new BlockPos(x, BagInterior.ARRIVAL_Y, z), Blocks.OAK_FENCE.defaultBlockState());
    }

    private void addIfAir(ServerLevel level, BlockPos pos, BlockState state) {
        if (owned.contains(pos.asLong())) return;
        if (!level.getBlockState(pos).isAir()) return;
        level.setBlock(pos, state, 3);
        owned.add(pos.asLong());
        setDirty();
    }

    /** Run only AFTER preflight verifies that a new room's footprint is safe. */
    public void removeInsideChunk(ServerLevel level, int cx, int cz) {
        for (int x = cx * 16; x < cx * 16 + 16; x++) {
            for (int z = cz * 16; z < cz * 16 + 16; z++) {
                for (int y = BagInterior.FLOOR_Y; y <= BagInterior.ARRIVAL_Y; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!owned.contains(pos.asLong())) continue;
                    if (isOwnedBorder(pos, level.getBlockState(pos))) {
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                    }
                    owned.remove(pos.asLong());
                    setDirty();
                }
            }
        }
    }

    public static BagTemporaryBorder load(CompoundTag tag, HolderLookup.Provider registries) {
        if (!tag.contains("DataVersion", Tag.TAG_INT) || tag.getInt("DataVersion") != VERSION
                || !tag.contains("Positions", Tag.TAG_LONG_ARRAY)) {
            throw new IllegalStateException("Invalid temporary bag perimeter data");
        }
        BagTemporaryBorder result = new BagTemporaryBorder();
        for (long pos : tag.getLongArray("Positions")) result.owned.add(pos);
        return result;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("DataVersion", VERSION);
        tag.putLongArray("Positions", owned.stream().mapToLong(Long::longValue).sorted().toArray());
        return tag;
    }
}
