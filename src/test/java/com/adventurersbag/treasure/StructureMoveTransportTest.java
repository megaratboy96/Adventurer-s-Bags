package com.adventurersbag.treasure;

import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StructureMoveTransportTest {
    @Test
    void structureMovesAllowIrrigationWaterAndWaterloggedBlocks() {
        assertTrue(StructureMoveTransport.movableFluid(Blocks.WATER.defaultBlockState()));
        assertTrue(StructureMoveTransport.movableFluid(Blocks.WATER.defaultBlockState()
                .setValue(net.minecraft.world.level.block.LiquidBlock.LEVEL, 1)));
        assertTrue(StructureMoveTransport.movableFluid(Blocks.OAK_SLAB.defaultBlockState()
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED, true)));
        assertFalse(StructureMoveTransport.movableFluid(Blocks.LAVA.defaultBlockState()));
    }

    @Test
    void projectedLandingChecksTorchSupportWithoutChangingBlocks() {
        var torch = BlockPos.ZERO.above();
        var changes = new java.util.HashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>();
        changes.put(torch, Blocks.TORCH.defaultBlockState());
        changes.put(BlockPos.ZERO, Blocks.STONE.defaultBlockState());
        var view = new StructureMoveBlockView(null, changes);

        assertTrue(view.getBlockState(torch).canSurvive(view, torch));
        changes.put(BlockPos.ZERO, Blocks.AIR.defaultBlockState());
        assertFalse(view.getBlockState(torch).canSurvive(view, torch));
        assertTrue(view.getBlockState(torch).is(Blocks.TORCH));
    }

    @Test void destinationSearchReachesBasementsAndUpperFloorsAtRoomEdges() {
        var basement = new BlockPos(-32, -50, 45);
        assertEquals(basement, StructureMoveTransport.findCandidate(-2, 2, 3, -64, 320, basement::equals));
        var upperFloor = new BlockPos(13, 250, 0);
        assertEquals(upperFloor, StructureMoveTransport.findCandidate(0, 0, 3, -64, 320, upperFloor::equals));
    }

    @Test void destinationSearchStaysWithinChunkAndBuildHeight() {
        var seen = new java.util.HashSet<BlockPos>();
        assertNull(StructureMoveTransport.findCandidate(-1, -1, 4, -64, 320, position -> {
            assertTrue(position.getX() >= -16 && position.getX() + 4 <= 0);
            assertTrue(position.getZ() >= -16 && position.getZ() + 4 <= 0);
            assertTrue(position.getY() > -64 && position.getY() + 4 <= 320);
            assertTrue(seen.add(position));
            return false;
        }));
        assertEquals(380 * 13 * 13, seen.size());
    }

    @Test void placementSearchHasNoCenterPreferenceAndStopsAtFirstValidFloor() {
        var edge = new BlockPos(0, 65, 0);
        var center = new BlockPos(6, 65, 6);
        assertEquals(edge, StructureMoveTransport.findCandidate(0, 0, 4, -64, 320,
                position -> position.equals(edge) || position.equals(center)));
    }

    @Test void processingAndHoneyChangesAreAllowedButReplacedBlocksRequireReview() {
        var idleFurnace = Blocks.FURNACE.defaultBlockState();
        var runningFurnace = idleFurnace.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT, true);
        assertTrue(StructureMoveTransport.sameBlock(idleFurnace, runningFurnace));
        var hive = Blocks.BEEHIVE.defaultBlockState();
        assertTrue(StructureMoveTransport.sameBlock(hive, hive.setValue(
                net.minecraft.world.level.block.state.properties.BlockStateProperties.LEVEL_HONEY, 5)));
        assertFalse(StructureMoveTransport.sameBlock(idleFurnace, Blocks.AIR.defaultBlockState()));
        assertFalse(StructureMoveTransport.sameBlock(idleFurnace, Blocks.CHEST.defaultBlockState()));
    }

    @Test void bagsCannotHideInNestedContainersOrArmorStandEquipment() {
        var bag = new CompoundTag();
        bag.putString("id", "adventurersbag:adventurers_bag");
        var inventory = new ListTag();
        inventory.add(bag);
        var nested = new CompoundTag();
        nested.put("Items", inventory);
        var container = new CompoundTag();
        container.put("components", nested);
        assertTrue(StructureMoveTransport.containsBag(container));
        var stand = new CompoundTag();
        stand.put("HandItems", inventory.copy());
        assertTrue(StructureMoveTransport.containsBag(stand));
        var legacyBag = new CompoundTag();
        legacyBag.putString("BagId", UUID.randomUUID().toString());
        assertTrue(StructureMoveTransport.containsBag(legacyBag));
        assertFalse(StructureMoveTransport.containsBag(null));
        var machine = new CompoundTag();
        machine.putString("id", "mekanism:metallurgic_infuser");
        assertFalse(StructureMoveTransport.containsBag(machine));
    }

    @Test void containerRelocationPreservesContentsAndLeavesRecoveryCopyUnchanged() {
        var original = new CompoundTag();
        original.putInt("x", 1);
        original.putInt("y", 70);
        original.putInt("z", 2);
        original.putString("id", "minecraft:chest");
        original.putString("CustomName", "\"Treasure\"");
        var item = new CompoundTag();
        item.putString("id", "minecraft:diamond");
        item.putInt("count", 64);
        var items = new ListTag();
        items.add(item);
        original.put("Items", items);

        var moved = StructureMoveTransport.relocatedData(original, new BlockPos(-8, 64, 26));
        assertEquals(-8, moved.getInt("x"));
        assertEquals(64, moved.getInt("y"));
        assertEquals(26, moved.getInt("z"));
        assertEquals(original.get("Items"), moved.get("Items"));
        assertEquals(original.getString("CustomName"), moved.getString("CustomName"));
        moved.getList("Items", Tag.TAG_COMPOUND).getCompound(0).putInt("count", 1);
        assertEquals(64, original.getList("Items", Tag.TAG_COMPOUND).getCompound(0).getInt("count"));
        assertEquals(70, original.getInt("y"));
    }

    @Test void selectionUsesExactBlockCube() {
        var selection = StructureMoveTransport.cube(new BlockPos(-2, 64, -2), 3);
        assertEquals(27, selection.getXsize() * selection.getYsize() * selection.getZsize());
        assertEquals(64, StructureMoveTransport.cube(BlockPos.ZERO, 4).getXsize()
                * StructureMoveTransport.cube(BlockPos.ZERO, 4).getYsize() * StructureMoveTransport.cube(BlockPos.ZERO, 4).getZsize());
    }

    @Test void supportChecksUseOccupiedColumnsInsteadOfTheWholeSelection() {
        var origin = new BlockPos(10, 65, 20);
        var blocks = List.of(
                new StructureMoveTransport.Block(origin.offset(1, 0, 1), Blocks.CHEST.defaultBlockState(), null),
                new StructureMoveTransport.Block(origin.offset(1, 1, 1), Blocks.CHEST.defaultBlockState(), null),
                new StructureMoveTransport.Block(origin.offset(2, 2, 0), Blocks.STONE.defaultBlockState(), null));
        var supports = StructureMoveTransport.supportOffsets(origin, blocks);
        assertEquals(java.util.Set.of(new BlockPos(1, 0, 1), new BlockPos(2, 2, 0)), supports);
        assertFalse(supports.contains(BlockPos.ZERO));
        assertTrue(StructureMoveTransport.supportOffsets(origin, List.of()).isEmpty());
    }

    @Test void elevatedHiveAttachedToLogStackDoesNotNeedItsOwnFloor() {
        var origin = new BlockPos(10, 65, 20);
        var blocks = List.of(
                new StructureMoveTransport.Block(origin, Blocks.OAK_LOG.defaultBlockState(), null),
                new StructureMoveTransport.Block(origin.above(), Blocks.OAK_LOG.defaultBlockState(), null),
                new StructureMoveTransport.Block(origin.above(2), Blocks.OAK_LOG.defaultBlockState(), null),
                new StructureMoveTransport.Block(origin.offset(1, 2, 0), Blocks.BEE_NEST.defaultBlockState(), null));
        assertEquals(java.util.Set.of(BlockPos.ZERO), StructureMoveTransport.supportOffsets(origin, blocks));
    }

    @Test void separateElevatedPieceStillRequiresSupport() {
        var origin = BlockPos.ZERO;
        var blocks = List.of(
                new StructureMoveTransport.Block(origin, Blocks.OAK_LOG.defaultBlockState(), null),
                new StructureMoveTransport.Block(origin.offset(3, 2, 3), Blocks.CHEST.defaultBlockState(), null));
        assertEquals(java.util.Set.of(BlockPos.ZERO, new BlockPos(3, 2, 3)),
                StructureMoveTransport.supportOffsets(origin, blocks));
    }

    @Test void recoveryJournalContainsOriginalContainerDataWithoutEntities() {
        var container = new CompoundTag();
        container.putString("id", "minecraft:barrel");
        container.putString("Items", "original contents");
        var source = ResourceLocation.withDefaultNamespace("overworld");
        var destination = ResourceLocation.parse("adventurersbag:bag_test");
        var from = new BlockPos(10, 64, 20);
        var to = new BlockPos(-5, 64, -5);
        var plan = new StructureMoveTransport.Plan(source, destination, from, to, 3, UUID.randomUUID(),
                List.of(new StructureMoveTransport.Block(from, Blocks.BARREL.defaultBlockState(), container)), java.util.Set.of(),
                1200);
        var journal = StructureMoveTransport.snapshot(plan);
        assertEquals(source.toString(), journal.getString("Source"));
        assertEquals(destination.toString(), journal.getString("Destination"));
        assertEquals(from, BlockPos.of(journal.getLong("From")));
        assertEquals(to, BlockPos.of(journal.getLong("To")));
        assertEquals(container, journal.getList("Blocks", Tag.TAG_COMPOUND).getCompound(0).getCompound("Data"));
        assertFalse(journal.contains("Entities"));
    }
}
