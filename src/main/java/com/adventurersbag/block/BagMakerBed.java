package com.adventurersbag.block;

import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BedBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.BlockHitResult;

public final class BagMakerBed extends BedBlock {
    public static final Supplier<BagMakerBed> BLOCK = BagBlock.BLOCKS.register("bag_maker_bed", BagMakerBed::new);
    public static final Supplier<BlockEntityType<Storage>> TYPE = BagBlock.ENTITIES.register("bag_maker_bed",
            () -> BlockEntityType.Builder.of(Storage::new, BLOCK.get()).build(null));

    public static void register() {}

    private BagMakerBed() {
        super(DyeColor.WHITE, Properties.ofFullCopy(Blocks.WHITE_BED).noLootTable());
    }

    @Override public Storage newBlockEntity(BlockPos pos, BlockState state) {
        return new Storage(pos, state);
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
            Player player, BlockHitResult hit) {
        if (!level.isClientSide)
            player.displayClientMessage(net.minecraft.network.chat.Component.literal("This bed is reserved for the Bag Maker."), true);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public static void reserve(ServerLevel level, BlockPos head) {
        if (!level.hasChunkAt(head)) return;
        var state = level.getBlockState(head);
        if (!state.is(Blocks.WHITE_BED) || state.getValue(PART) != BedPart.HEAD || state.getValue(OCCUPIED)) return;
        var facing = state.getValue(FACING);
        var foot = head.relative(facing.getOpposite());
        if (!level.hasChunkAt(foot)) return;
        var other = level.getBlockState(foot);
        if (!other.is(Blocks.WHITE_BED) || other.getValue(PART) != BedPart.FOOT
                || other.getValue(FACING) != facing || other.getValue(OCCUPIED)) return;
        var bed = BLOCK.get().defaultBlockState().setValue(FACING, facing);
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        level.setBlock(foot, bed.setValue(PART, BedPart.FOOT), flags);
        level.setBlock(head, bed.setValue(PART, BedPart.HEAD), flags);
    }

    public static final class Storage extends BedBlockEntity {
        private Storage(BlockPos pos, BlockState state) {
            super(pos, state, DyeColor.WHITE);
        }

        @Override public BlockEntityType<?> getType() { return TYPE.get(); }
    }
}
