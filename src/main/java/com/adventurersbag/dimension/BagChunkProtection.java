package com.adventurersbag.dimension;

import com.adventurersbag.data.BagWorldDataManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.level.PistonEvent;

/**
 * Phase 5j: server-side protection for the four starting chunks.
 *
 * Server-side checks for edits and fluid placement at locked destinations.
 */
public final class BagChunkProtection {

    private BagChunkProtection() { }

    public static void registerEvents() {
        NeoForge.EVENT_BUS.addListener(BagChunkProtection::onBreak);
        NeoForge.EVENT_BUS.addListener(BagChunkProtection::onPlace);
        NeoForge.EVENT_BUS.addListener(BagChunkProtection::onExplosion);
        NeoForge.EVENT_BUS.addListener(BagChunkProtection::onPiston);
        NeoForge.EVENT_BUS.addListener(BagChunkProtection::onFluidPlaceBlock);
    }

    public static boolean mayEditAt(int x, int z) {
        return BagInterior.isStartingChunk(Math.floorDiv(x, 16), Math.floorDiv(z, 16));
    }

    /** Testing / shared predicate: forbid modifications that touch a locked cell. */
    public static boolean isLocked(BlockPos pos) {
        return !mayEditAt(pos.getX(), pos.getZ());
    }

    /** A piston move is legal only when BOTH source and destination are unlocked. */
    public static boolean mayMove(BlockPos from, BlockPos to) {
        return !isLocked(from) && !isLocked(to);
    }

    /** Runtime checks use the dimension-local persistent unlock data. */
    public static boolean isLocked(ServerLevel level, BlockPos pos) {
        return !BagUnlockedChunksData.forLevel(level).isUnlocked(
                Math.floorDiv(pos.getX(), 16), Math.floorDiv(pos.getZ(), 16));
    }

    public static boolean mayMove(ServerLevel level, BlockPos from, BlockPos to) {
        return !isLocked(level, from) && !isLocked(level, to);
    }

    public static boolean isBagDimension(LevelAccessor accessor) {
        return accessor instanceof ServerLevel level
                && BagWorldDataManager.get().getRecordByDimension(level.dimension().location()) != null;
    }

    public static boolean blocksFluid(net.minecraft.world.level.BlockGetter accessor, BlockPos destination) {
        if (!(accessor instanceof ServerLevel level)) return false;
        var id = level.dimension().location();
        if (!id.getNamespace().equals(com.adventurersbag.AdventurersBagMod.MOD_ID)
                || !id.getPath().startsWith("bag_")) return false;
        return !BagUnlockedChunksData.isUnlockedAt(level, destination);
    }

    private static void onBreak(BlockEvent.BreakEvent event) {
        if (isBagDimension(event.getLevel())
                && isLocked((ServerLevel) event.getLevel(), event.getPos())) {
            event.setCanceled(true);
        }
    }

    private static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (!isBagDimension(event.getLevel())) return;
        ServerLevel level = (ServerLevel) event.getLevel();
        if (isLocked(level, event.getPos())) {
            event.setCanceled(true);
            return;
        }
        if (event instanceof BlockEvent.EntityMultiPlaceEvent multi) {
            for (var snapshot : multi.getReplacedBlockSnapshots()) {
                if (isLocked(level, snapshot.getPos())) {
                    event.setCanceled(true);
                    return;
                }
            }
        }
    }

    private static void onExplosion(ExplosionEvent.Detonate event) {
        if (!isBagDimension(event.getLevel())) return;
        if (event.getExplosion().getDirectSourceEntity() instanceof net.minecraft.world.entity.monster.Enemy
                || event.getExplosion().getIndirectSourceEntity() instanceof net.minecraft.world.entity.monster.Enemy) {
            event.getAffectedBlocks().clear();
            return;
        }
        ServerLevel level = (ServerLevel) event.getLevel();
        event.getAffectedBlocks().removeIf(pos -> isLocked(level, pos));
    }

    /**
     * Cancel piston movement before any state is changed. Check the actual
     * structure resolver so slime/honey chains and destroyed blocks cannot
     * cross a boundary. Also block the piston head extending into a locked cell
     * when the piston is positioned at an unlocked edge.
     */
    private static void onPiston(PistonEvent.Pre event) {
        if (!isBagDimension(event.getLevel())) return;
        ServerLevel level = (ServerLevel) event.getLevel();
        BlockPos piston = event.getPos();
        if (isLocked(level, piston)) {
            event.setCanceled(true);
            return;
        }
        if (event.getPistonMoveType() == PistonEvent.PistonMoveType.EXTEND
                && isLocked(level, event.getFaceOffsetPos())) {
            event.setCanceled(true);
            return;
        }

        PistonStructureResolver structure = event.getStructureHelper();
        if (structure == null) {
            // Fail closed for uncertain movement at an outer edge. A normal
            // piston deep inside the unlocked region still behaves as usual.
            if (isLocked(level, piston.relative(event.getDirection(), 13))) {
                event.setCanceled(true);
            }
            return;
        }
        if (!structure.resolve()) return; // Vanilla piston would not move.
        Direction movement = structure.getPushDirection();
        for (BlockPos from : structure.getToPush()) {
            if (!mayMove(level, from, from.relative(movement))) {
                event.setCanceled(true);
                return;
            }
        }
        for (BlockPos destroyed : structure.getToDestroy()) {
            if (isLocked(level, destroyed)) {
                event.setCanceled(true);
                return;
            }
        }
    }

    /** Lava/water producing stone, fire, cobblestone, etc. */
    private static void onFluidPlaceBlock(BlockEvent.FluidPlaceBlockEvent event) {
        if (isBagDimension(event.getLevel())
                && isLocked((ServerLevel) event.getLevel(), event.getPos())) {
            event.setCanceled(true);
        }
    }

}
