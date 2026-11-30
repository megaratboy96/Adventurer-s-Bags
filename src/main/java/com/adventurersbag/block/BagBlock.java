package com.adventurersbag.block;

import com.adventurersbag.data.*;
import com.adventurersbag.item.BagItem;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.*;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class BagBlock extends BaseEntityBlock {
    public static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(Registries.BLOCK, "adventurersbag");
    public static final DeferredRegister<BlockEntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, "adventurersbag");
    public static final java.util.function.Supplier<BagBlock> BLOCK = BLOCKS.register("bag",
            () -> new BagBlock(Properties.of().strength(-1, 3600000).noLootTable().noOcclusion()
                    .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));
    public static final java.util.function.Supplier<BlockEntityType<Storage>> TYPE = ENTITIES.register("bag",
            () -> BlockEntityType.Builder.of(Storage::new, BLOCK.get()).build(null));
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    public static final BooleanProperty WALL = BooleanProperty.create("wall");

    private BagBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(WALL, false));
    }

    @Override protected MapCodec<? extends BaseEntityBlock> codec() { return simpleCodec(BagBlock::new); }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, WALL);
    }
    @Override public BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }
    @Override public BlockState mirror(BlockState state, Mirror mirror) {
        return state.setValue(FACING, mirror.mirror(state.getValue(FACING)));
    }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new Storage(pos, state); }

    public static void registerCapabilities(net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,
                TYPE.get(), (storage, side) -> storage.automationDatabase() == null ? null : storage.automation);
    }

    public static double offset(BlockState state) { return state.getValue(WALL) ? 0.2 : 1.0 / 6; }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        var facing = state.getValue(FACING);
        double x = -facing.getStepX() * offset(state) * 16;
        double z = -facing.getStepZ() * offset(state) * 16;
        boolean alongZ = facing.getAxis() == Direction.Axis.Z;
        double width = alongZ ? 5 : 2.5, depth = alongZ ? 2.5 : 5;
        return box(8+x-width, 0, 8+z-depth, 8+x+width, state.getValue(WALL) ? 15 : 10, 8+z+depth);
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
            Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer server && !player.isSpectator()
                && level.getBlockEntity(pos) instanceof Storage storage) {
            storage.interact(server);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public static boolean accessible(Player player, java.util.UUID id, BagWorldData database) {
        if (player.isSpectator() || database.access(id, player.getUUID()) == BagWorldData.Access.NONE) return false;
        for (BlockPos pos : BlockPos.betweenClosed(player.blockPosition().offset(-5,-5,-5),
                player.blockPosition().offset(5,5,5))) {
            if (pos.distToCenterSqr(player.getX(), player.getY(), player.getZ()) > 25
                    || !player.level().hasChunkAt(pos)) continue;
            if (player.level().getBlockEntity(pos) instanceof Storage storage
                    && storage.bound() && id.equals(BagItem.getBagId(storage.bag)) && BagItem.isCurrent(storage.bag, database)) return true;
        }
        return false;
    }

    public static final class Storage extends BlockEntity {
        private ItemStack bag = ItemStack.EMPTY;
        private int color = -1;
        private boolean display;
        private long boundPosition;
        private String boundDimension = "";

        private boolean bound() {
            return level != null && boundPosition == worldPosition.asLong()
                    && boundDimension.equals(level.dimension().location().toString());
        }

        private BagWorldData automationDatabase() {
            if (!(level instanceof net.minecraft.server.level.ServerLevel server)
                    || !server.getServer().isSameThread() || isRemoved() || !bound()
                    || !server.hasChunkAt(worldPosition) || server.getBlockEntity(worldPosition) != this) return null;
            var database = BagWorldDataManager.getIfInitialized();
            if (database == null || !BagItem.isCurrent(bag, database) || display) return null;
            var record = database.getRecord(BagItem.getBagId(bag));
            if (!server.dimension().location().equals(record.getDimensionId())) return null;
            return com.adventurersbag.dimension.BagUnlockedChunksData.forLevel(server)
                    .isUnlocked(worldPosition.getX() >> 4, worldPosition.getZ() >> 4) ? database : null;
        }

        private final Automation automation = new Automation(false);
        private final Automation mekanismPull = new Automation(true);

        private final class Automation implements com.adventurersbag.compat.MekanismBulkSource {
            private final boolean bulkExtraction;

            private Automation(boolean bulkExtraction) {
                this.bulkExtraction = bulkExtraction;
            }

            @Override public net.neoforged.neoforge.items.IItemHandler mekanismPullHandler() {
                return mekanismPull;
            }

            @Override public int getSlots() {
                var database = automationDatabase();
                return database == null ? 0 : database.getSlotCount(BagItem.getBagId(bag));
            }

            private boolean validSlot(int slot, BagWorldData database) {
                if (database == null || slot < 0) return false;
                var id = BagItem.getBagId(bag);
                return database.canAutomate(id) && slot < database.getSlotCount(id);
            }

            @Override public ItemStack getStackInSlot(int slot) {
                var database = automationDatabase();
                if (!validSlot(slot, database)) return ItemStack.EMPTY;
                var id = BagItem.getBagId(bag);
                var item = database.getItemStack(id, slot);
                return item.isEmpty() || item.getItem() instanceof BagItem ? ItemStack.EMPTY
                        : item.copyWithCount(database.getLogicalCount(id, slot));
            }

            @Override public ItemStack insertItem(int slot, ItemStack input, boolean simulate) {
                var database = automationDatabase();
                if (!validSlot(slot, database) || input.isEmpty() || !isItemValid(slot, input)) return input;
                var id = BagItem.getBagId(bag);
                int accepted = database.insertAutomationQuantity(id, slot, input, simulate);
                return input.copyWithCount(input.getCount() - accepted);
            }

            @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
                var database = automationDatabase();
                if (!validSlot(slot, database) || amount <= 0) return ItemStack.EMPTY;
                var current = getStackInSlot(slot);
                if (current.isEmpty()) return ItemStack.EMPTY;
                var id = BagItem.getBagId(bag);
                if (bulkExtraction) return database.extractAutomationQuantity(id, slot, current, amount, simulate);
                return simulate ? current.copyWithCount(Math.min(current.getMaxStackSize(), Math.min(amount, current.getCount())))
                        : database.extract(id, slot, amount);
            }

            @Override public int getSlotLimit(int slot) {
                var database = automationDatabase();
                if (!validSlot(slot, database)) return 0;
                return database.hasExpandedStorage(BagItem.getBagId(bag))
                        ? com.adventurersbag.config.BagConfigFiles.expandedLimit() : 64;
            }

            @Override public boolean isItemValid(int slot, ItemStack input) {
                var database = automationDatabase();
                return validSlot(slot, database)
                        && !(input.getItem() instanceof BagItem)
                        && database.canStore(BagItem.getBagId(bag), input);
            }
        }

        public Storage(BlockPos pos, BlockState state) { super(TYPE.get(), pos, state); }
        public int color() { return color; }
        public boolean isDecoration() { return BagItem.isDecoration(bag); }

        public void setBag(ItemStack stack) {
            bag = stack.copyWithCount(1);
            color = BagItem.dyeRgb(bag);
            display = !isDecoration() && BagWorldDataManager.get().isShopDisplay(BagItem.getBagId(bag));
            boundPosition = worldPosition.asLong();
            boundDimension = level.dimension().location().toString();
            setChanged();
            if (level != null) {
                level.invalidateCapabilities(worldPosition);
                level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
            }
        }

        void interact(ServerPlayer player) {
            if (isDecoration()) {
                if (player.isShiftKeyDown() && player.getMainHandItem().isEmpty()
                        && com.adventurersbag.rooms.BagAccess.inDimension(player).ordinal() >= BagWorldData.Access.BUILD.ordinal()
                        && level.mayInteract(player, worldPosition) && player.getInventory().getFreeSlot() >= 0
                        && level.removeBlock(worldPosition, false)) {
                    player.getInventory().add(bag.copy());
                }
                return;
            }
            var database = BagWorldDataManager.get();
            boolean current = bound() && BagItem.isCurrent(bag, database);
            java.util.List<com.adventurersbag.entity.BagMaker> makers = display || !current
                    ? level.getEntitiesOfClass(com.adventurersbag.entity.BagMaker.class,
                            new net.minecraft.world.phys.AABB(worldPosition).inflate(16)) : java.util.List.of();
            var maker = makers.stream().filter(npc -> npc.isAlive() && npc.containsShopDisplay(worldPosition))
                    .findFirst().orElse(null);
            var sample = maker == null ? null : maker.sampleAt(worldPosition);
            // A pasted block keeps the old binding and cannot represent a second live bag.
            // Remove only the decoration, without issuing an item or changing its original record.
            if (!bound() && maker == null && player.isShiftKeyDown()
                    && player.getMainHandItem().isEmpty()
                    && com.adventurersbag.rooms.BagAccess.inDimension(player).ordinal() >= BagWorldData.Access.BUILD.ordinal()
                    && level.mayInteract(player, worldPosition)) {
                level.removeBlock(worldPosition, false);
                return;
            }
            if (sample != null && !com.adventurersbag.dimension.ShopSampleRooms.hasRooms(sample)) {
                player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                        sample.name() + " sample is not available yet."), true);
                return;
            }
            if (!current) {
                if (maker == null && display) {
                    maker = makers.stream().filter(npc -> npc.isAlive())
                            .min(java.util.Comparator.comparingDouble(npc -> npc.distanceToSqr(worldPosition.getCenter())))
                            .orElse(null);
                }
                if (maker == null) {
                    String message = bound() ? "This display needs a Bag Maker nearby."
                            : "Sneak-right-click with an empty hand to remove this copied bag.";
                    player.displayClientMessage(net.minecraft.network.chat.Component.literal(message), true);
                    return;
                }
                var record = new BagRecord(java.util.UUID.randomUUID(), maker.getUUID(), null,
                        new com.adventurersbag.inventory.LogicalInventory(false));
                if (!database.registerShopDisplay(record)) return;
                var stack = BagItem.create(record);
                int dye = sample == null ? color : com.adventurersbag.dimension.ShopSampleRooms.displayColor(sample);
                if (dye >= 0) stack.set(net.minecraft.core.component.DataComponents.DYED_COLOR,
                        new net.minecraft.world.item.component.DyedItemColor(dye, true));
                setBag(stack);
            }
            if (!BagItem.isCurrent(bag, database)) return;
            var id = BagItem.getBagId(bag);
            if (sample != null && database.isShopDisplay(id) && !player.isShiftKeyDown()) {
                if (com.adventurersbag.dimension.ShopSampleRooms.displayColor(sample) == -1
                        && color == (net.minecraft.world.item.DyeColor.BLUE.getTextureDiffuseColor() & 0xFFFFFF)) {
                    bag.remove(net.minecraft.core.component.DataComponents.DYED_COLOR);
                    setBag(bag);
                }
                var record = database.getRecord(id);
                if (record.getDimensionId() == null && !com.adventurersbag.dimension.BagDimensions.assignNew(player.getServer(), id)) {
                    player.displayClientMessage(net.minecraft.network.chat.Component.literal("Could not load the sample room."), true);
                    return;
                }
                var sampleLevel = com.adventurersbag.menu.BagMakerMenu.levelFor(player, database.getRecord(id));
                if (sampleLevel == null) {
                    player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                            "The sample room is still loading. Try again in a moment."), true);
                    return;
                }
                var arrival = com.adventurersbag.dimension.ShopSampleRooms.initialize(sampleLevel, id, sample);
                if (arrival == null) {
                    player.displayClientMessage(net.minecraft.network.chat.Component.literal("Could not prepare the sample room."), true);
                    return;
                }
                com.adventurersbag.dimension.BagTravel.enterBag(player, id, arrival);
                return;
            }
            boolean manage = database.access(id, player.getUUID()) == BagWorldData.Access.OWNER
                    || player.hasPermissions(2) && database.isShopDisplay(id);
            if (manage && com.adventurersbag.rooms.BagAccess.inDimension(player).ordinal() >= BagWorldData.Access.BUILD.ordinal()
                    && !player.isShiftKeyDown()
                    && player.getMainHandItem().getItem() instanceof DyeItem dye) {
                BagItem.dye(bag, dye);
                setBag(bag);
                BagItem.observeColor(player, bag);
                if (!player.getAbilities().instabuild) player.getMainHandItem().shrink(1);
                return;
            }
            if (player.isShiftKeyDown()) {
                if (manage && com.adventurersbag.rooms.BagAccess.inDimension(player).ordinal() >= BagWorldData.Access.BUILD.ordinal()
                        && player.getInventory().getFreeSlot() >= 0 && level.removeBlock(worldPosition, false))
                    player.getInventory().add(bag.copy());
            } else {
                BagItem.observeColor(player, bag);
                BagItem.open(player, bag);
            }
        }

        @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            tag.put("Bag", bag.saveOptional(registries));
            tag.putInt("Color", color);
            tag.putBoolean("Display", display);
            tag.putLong("BoundPosition", boundPosition);
            tag.putString("BoundDimension", boundDimension);
        }

        @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            display = tag.getBoolean("Display");
            boundPosition = tag.getLong("BoundPosition");
            boundDimension = tag.getString("BoundDimension");
            bag = ItemStack.parseOptional(registries, tag.getCompound("Bag"));
            color = tag.contains("Color") ? tag.getInt("Color") : BagItem.dyeRgb(bag);
        }

        @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            var tag = new CompoundTag();
            tag.putInt("Color", color);
            return tag;
        }

        @Override public ClientboundBlockEntityDataPacket getUpdatePacket() {
            return ClientboundBlockEntityDataPacket.create(this);
        }
    }
}
