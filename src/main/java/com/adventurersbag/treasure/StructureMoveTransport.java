package com.adventurersbag.treasure;

import com.adventurersbag.AdventurersBagMod;
import com.adventurersbag.data.BagWorldDataManager;
import com.adventurersbag.dimension.BagDimensions;
import com.adventurersbag.dimension.BagUnlockedChunksData;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.piston.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;

/** Small, explicit relocations with a durable rollback snapshot written before any world edit. */
public final class StructureMoveTransport {
    private StructureMoveTransport() {}
    record Block(BlockPos pos, BlockState state, CompoundTag data) {}
    record Plan(ResourceLocation source, ResourceLocation destination, BlockPos from, BlockPos to,
                        int size, UUID bag, List<Block> blocks, Set<BlockPos> leftBehind, long expires) {}
    private record Review(Plan plan, List<Integer> floors) {}
    private static final Map<UUID, List<Integer>> FLOORS = new HashMap<>();
    private record PlacementReview(boolean dropUnsupported, List<BlockPos> popping) {}
    private static final Map<UUID, PlacementReview> READY = new HashMap<>();
    private static final Map<UUID, Plan> PLANS = new HashMap<>();
    private static final Map<UUID, Long> NEXT_REQUEST = new HashMap<>();
    private static int recoveryTicks;

    public static void register() {
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.server.ServerStartedEvent e) -> {
            if (Files.exists(journal(e.getServer()))) recoveryTicks = 40;
        });
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.tick.ServerTickEvent.Post e) -> {
            if (recoveryTicks <= 0) return;
            recoveryTicks--;
            try {
                if (recoveryTicks == 20) loadRecoveryChunks(e.getServer());
                else if (recoveryTicks == 0) {
                    if (loadRecoveryChunks(e.getServer())) recover(e.getServer());
                    else recoveryTicks = 20;
                }
            } catch (Exception failure) {
                recoveryTicks = 0;
                AdventurersBagMod.LOGGER.error("Structure move recovery remains pending", failure);
            }
        });
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.server.ServerStoppedEvent e) -> {
            PLANS.clear();
            FLOORS.clear();
            READY.clear();
            NEXT_REQUEST.clear();
            recoveryTicks = 0;
        });
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent e) -> {
            PLANS.remove(e.getEntity().getUUID());
            FLOORS.remove(e.getEntity().getUUID());
            READY.remove(e.getEntity().getUUID());
            NEXT_REQUEST.remove(e.getEntity().getUUID());
        });
    }

    public static void request(ServerPlayer player, StructureMovePackets.Request request) {
        if (!TreasureConfig.allowsStructureMoves() || !player.isAlive() || player.isSpectator()) return;
        long now = player.serverLevel().getGameTime();
        long next = NEXT_REQUEST.getOrDefault(player.getUUID(), Long.MIN_VALUE);
        if (now < next && request.action() != 3) {
            StructureMovePackets.reply(player, -1, "Wait a moment before trying again.", List.of());
            return;
        }
        if(request.action()!=3) NEXT_REQUEST.put(player.getUUID(), now + 5);
        try {
            if (Files.exists(journal(player.getServer()))) throw new IOException("A previous move needs recovery before moving another structure.");
            if (request.action() == 0) {
                if (!player.containerMenu.getCarried().isEmpty())
                    throw new IOException("Put down the item on your cursor before selecting blocks.");
                PLANS.remove(player.getUUID());
                FLOORS.remove(player.getUUID());
                READY.remove(player.getUUID());
                var extras = com.adventurersbag.data.BagExtrasData.forServer(player.getServer());
                var rooms = TreasureTransport.pileDestinations(player).stream().map(room ->
                        new TreasureTransport.Destination(room.slot(), room.bag(), room.x(), room.z(),
                                room.label() + " · " + extras.displayName(room.bag()))).toList();
                StructureMovePackets.reply(player, 0, rooms.isEmpty() ? "Carry your bag with an unlocked treasure room." : "", rooms);
            } else if (request.action() == 3) {
                if(TreasureTransport.pileDestinations(player).stream().noneMatch(room -> room.bag().equals(request.bag())
                        && room.x()==request.roomX() && room.z()==request.roomZ()))
                    throw new IOException("Carry the bag that owns this treasure room.");
                int maximum=StructureMovePlacement.maximumSize(BagWorldDataManager.get().hasExpandedStorage(request.bag()));
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                    new StructureMovePackets.Reply(4,"",List.of(),maximum));
            } else if (request.action() == 1 || request.action() == StructureMovePackets.REVIEW_LEAVE_PLANTS) {
                READY.remove(player.getUUID());
                var reviewed = review(player, request);
                Plan plan = reviewed.plan;
                PLANS.put(player.getUUID(), plan);
                FLOORS.put(player.getUUID(), reviewed.floors);
                sendPlacement(player, plan, plan.to);
            } else if (request.action() == 2) {
                var confirmed = READY.remove(player.getUUID());
                if (confirmed == null) throw new IOException("Choose a landing spot before moving the structure.");
                Plan plan = PLANS.get(player.getUUID());
                if (plan == null || now > plan.expires) throw new IOException("Selection expired. Review the selection again.");
                validate(player, plan);
                plan = refreshContents(player, plan);
                var popping = placementEffects(player, plan, confirmed.dropUnsupported);
                if (!popping.equals(confirmed.popping))
                    throw new IOException("The blocks affected by this move changed. Review the placement again.");
                move(player, plan, popping);
                PLANS.remove(player.getUUID());
                FLOORS.remove(player.getUUID());
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                        new StructureMovePackets.Landing(plan.destination, plan.to, plan.size));
                StructureMovePackets.reply(player, 2, "Structure moved to the Treasure Room\n" + destinationDescription(player, plan)
                        + (popping.isEmpty() ? "" : "\n" + popping.size() + " unsupported blocks broke on arrival.")
                        + "\nAn orange outline marks it when you enter the bag.", List.of());
            }
        } catch (Exception failure) {
            StructureMovePackets.reply(player, -1, failure.getMessage() == null ? "The structure could not be moved." : failure.getMessage(), List.of());
            AdventurersBagMod.LOGGER.debug("Structure move failed", failure);
        }
    }

    private static String destinationDescription(ServerPlayer player, Plan plan) {
        var extras = com.adventurersbag.data.BagExtrasData.forServer(player.getServer());
        String room = extras.roomName(plan.bag, plan.to.getX() >> 4, plan.to.getZ() >> 4);
        if (room.isBlank()) room = "Treasure Room";
        return extras.displayName(plan.bag) + "\n" + room + "\nLanding at " + plan.to.toShortString();
    }

    private static boolean canLeaveBehind(ServerLevel source, BlockPos pos, BlockState state) {
        return source.getBlockEntity(pos) == null && state.getFluidState().isEmpty()
                && (state.getBlock() instanceof net.minecraft.world.level.block.BushBlock
                        || !state.canSurvive(source, pos));
    }

    private static Review review(ServerPlayer player, StructureMovePackets.Request request) throws IOException {
        boolean upgraded=BagWorldDataManager.get().hasExpandedStorage(request.bag());
        if (!StructureMovePlacement.allowedSize(request.size(), upgraded))
            throw new IOException("Choose a cube from 3 to "+StructureMovePlacement.maximumSize(upgraded)+" blocks wide for this bag.");
        var room = TreasureTransport.pileDestinations(player).stream().filter(d -> d.bag().equals(request.bag())
                && d.x() == request.roomX() && d.z() == request.roomZ()).findFirst()
                .orElseThrow(() -> new IOException("Carry the bag that owns this treasure room."));
        var record = BagWorldDataManager.get().getRecord(room.bag());
        var target = player.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, record.getDimensionId()));
        if (target == null || target == player.level()) throw new IOException("Select a treasure room in another dimension.");
        BlockPos from = request.origin();
        int size = request.size();
        checkReach(player, from, size);
        var source = player.serverLevel();
        var blocks = new ArrayList<Block>();
        var leftBehind = new HashSet<BlockPos>();
        for (BlockPos pos : BlockPos.betweenClosed(from, from.offset(size - 1, size - 1, size - 1))) {
            if (!source.hasChunkAt(pos) || !source.isInWorldBounds(pos)) throw new IOException("The entire selection must be in loaded chunks.");
            BlockState state = source.getBlockState(pos);
            if (state.isAir()) continue;
            if (request.action() == StructureMovePackets.REVIEW_LEAVE_PLANTS && canLeaveBehind(source, pos, state)) {
                leftBehind.add(pos.immutable());
                continue;
            }
            checkSupported(player, source, pos, state, from, size);
            var entity = source.getBlockEntity(pos);
            var data = entity == null ? null : entity.saveWithFullMetadata(source.registryAccess());
            rejectBagContents(data);
            blocks.add(new Block(pos.immutable(), state, data));
        }
        if (blocks.isEmpty()) throw new IOException("The selection contains no blocks.");
        var floors = landingHeights(target, room.x(), room.z(), from, size, blocks);
        BlockPos to = findDestination(target, room.x(), room.z(), from, size, blocks, floors);
        if (to == null) throw new IOException("The receiving room is unavailable.");
        var plan = new Plan(source.dimension().location(), target.dimension().location(), from, to, size,
                room.bag(), List.copyOf(blocks), Set.copyOf(leftBehind), source.getGameTime() + 20 * 60 * 5);
        return new Review(plan, floors);
    }

    private static void checkReach(ServerPlayer player, BlockPos from, int size) throws IOException {
        if (from.distSqr(player.blockPosition()) > 144 || from.offset(size - 1, size - 1, size - 1).distSqr(player.blockPosition()) > (12 + 2 * size) * (12 + 2 * size))
            throw new IOException("Stay close to the selected blocks.");
        if (!player.containerMenu.getCarried().isEmpty()) throw new IOException("Put down the item on your cursor first.");
    }

    static AABB cube(BlockPos pos, int size) {
        return new AABB(pos.getX(), pos.getY(), pos.getZ(), pos.getX() + size, pos.getY() + size, pos.getZ() + size);
    }

    static boolean movableFluid(BlockState state) {
        var fluid = state.getFluidState();
        return fluid.isEmpty() || fluid.getType() == net.minecraft.world.level.material.Fluids.WATER
                || fluid.getType() == net.minecraft.world.level.material.Fluids.FLOWING_WATER;
    }

    private static BlockState withoutUnsupportedBlock(BlockState state) {
        return state.getFluidState().createLegacyBlock();
    }

    private static void checkSupported(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state, BlockPos from, int size) throws IOException {
        if (state.getBlock() instanceof com.adventurersbag.block.BagBlock)
            throw new IOException("Placed bags cannot be moved as part of a structure. Only their owner can pick them up normally.");
        for (Direction direction : Direction.values()) {
            if (level.getBlockState(pos.relative(direction)).getBlock() instanceof com.adventurersbag.block.BagBlock)
                throw new IOException("Move the placed bag away before transporting nearby blocks.");
        }
        if (!level.getWorldBorder().isWithinBounds(pos)) throw new IOException("The selection is outside the world border.");
        if (!movableFluid(state))
            throw new IOException("Move Structure supports water. Drain other exposed fluids before moving.");
        if (state.getDestroySpeed(level, pos) < 0
                || state.getBlock() instanceof PistonBaseBlock && state.getValue(PistonBaseBlock.EXTENDED)
                || state.getBlock() instanceof PistonHeadBlock
                || state.getBlock() instanceof MovingPistonBlock || state.getBlock() instanceof BaseFireBlock
                || state.getBlock() instanceof NetherPortalBlock)
            throw new IOException("Remove fire, active pistons, portals, and unbreakable blocks from the selection.");
        var entity = level.getBlockEntity(pos);
        if (entity instanceof RandomizableContainerBlockEntity container
                && (container.getLootTable() != null || !container.canOpen(player)))
            throw new IOException("Open and unlock the containers before moving them.");
        BlockPos partner = null;
        if (state.getBlock() instanceof BedBlock) {
            partner = pos.relative(state.getValue(BedBlock.PART) == BedPart.FOOT
                    ? state.getValue(BedBlock.FACING) : state.getValue(BedBlock.FACING).getOpposite());
        } else if (state.getBlock() instanceof DoorBlock || state.getBlock() instanceof DoublePlantBlock) {
            partner = state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER ? pos.above() : pos.below();
        }
        if (partner != null && !cube(from, size).contains(Vec3.atCenterOf(partner)))
            throw new IOException("Include every half of the bed, door, or tall plant.");
        if (state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            var chestPartner = pos.relative(ChestBlock.getConnectedDirection(state));
            if (!cube(from, size).contains(Vec3.atCenterOf(chestPartner))) throw new IOException("Include both halves of the double chest.");
        }
    }

    static Set<BlockPos> supportOffsets(BlockPos from, List<Block> blocks) {
        // Use the bottom of each connected piece to suggest a landing height.
        // A receiving floor is optional.
        var remaining = new HashSet<BlockPos>();
        for (var block : blocks) remaining.add(block.pos.subtract(from));
        var supports = new HashSet<BlockPos>();
        var queue = new ArrayDeque<BlockPos>();
        while (!remaining.isEmpty()) {
            var first = remaining.iterator().next();
            remaining.remove(first);
            queue.add(first);
            var component = new ArrayList<BlockPos>();
            int lowest = first.getY();
            while (!queue.isEmpty()) {
                var pos = queue.removeFirst();
                component.add(pos);
                lowest = Math.min(lowest, pos.getY());
                for (var direction : Direction.values()) {
                    var neighbor = pos.relative(direction);
                    if (remaining.remove(neighbor)) queue.addLast(neighbor);
                }
            }
            for (var pos : component) if (pos.getY() == lowest) supports.add(pos);
        }
        return Set.copyOf(supports);
    }

    private record Obstruction(String reason, BlockPos position) {
        String describe() { return reason + " at " + position.toShortString(); }
    }

    private static BlockPos findDestination(ServerLevel level, int x, int z,
                                            BlockPos from, int size, List<Block> blocks, List<Integer> floors) throws IOException {
        if (!BagUnlockedChunksData.forLevel(level).isUnlocked(x, z)) return null;
        java.util.function.Predicate<BlockPos> fits = pos -> emptyDestination(level, from, pos, blocks, null);
        int arrival = Math.clamp(com.adventurersbag.dimension.BagInterior.ARRIVAL_Y,
                level.getMinBuildHeight() + 1, level.getMaxBuildHeight() - size);
        for (int y : StructureMovePlacement.nearestFloors(floors, arrival)) {
            var found = findCandidate(x, z, size, y - 1, y + size, fits);
            if (found != null) return found;
        }
        var found = findCandidate(x, z, size, arrival - 1, arrival + size, fits);
        // Open the map even when the suggested layer is blocked so another height remains selectable.
        int center = (16 - size) / 2;
        return found != null ? found : new BlockPos(x * 16 + center, arrival, z * 16 + center);
    }

    private static List<Integer> landingHeights(ServerLevel level, int chunkX, int chunkZ, BlockPos from,
                                                int size, List<Block> blocks) {
        level.getChunk(chunkX, chunkZ);
        var support = supportOffsets(from, blocks).stream().findFirst().orElse(BlockPos.ZERO);
        var heights = new TreeSet<Integer>();
        var cursor = new BlockPos.MutableBlockPos();
        for (int y = level.getMinBuildHeight(); y < level.getMaxBuildHeight() - 1; y++) {
            int anchorY = y + 1 - support.getY();
            if (anchorY <= level.getMinBuildHeight() || anchorY + size > level.getMaxBuildHeight()) continue;
            for (int x = chunkX * 16; x < chunkX * 16 + 16; x++) for (int z = chunkZ * 16; z < chunkZ * 16 + 16; z++) {
                cursor.set(x, y, z);
                var floor = level.getBlockState(cursor);
                if (!floor.isAir() && floor.getFluidState().isEmpty()
                        && !floor.getCollisionShape(level, cursor).isEmpty() && level.getBlockState(cursor.above()).isAir()) {
                    heights.add(anchorY);
                }
            }
        }
        return List.copyOf(heights);
    }

    private static Plan withLanding(Plan plan, BlockPos position, long expires) {
        return new Plan(plan.source, plan.destination, plan.from, position, plan.size, plan.bag,
                plan.blocks, plan.leftBehind, expires);
    }

    public static void choosePlacement(ServerPlayer player, StructureMovePackets.ChoosePlacement request) {
        if (!TreasureConfig.allowsStructureMoves() || !player.isAlive() || player.isSpectator()) return;
        try {
            var plan = PLANS.get(player.getUUID());
            if (plan == null || player.serverLevel().getGameTime() > plan.expires)
                throw new IOException("Selection expired. Adjust and review the source area again.");
            if (!player.level().dimension().location().equals(plan.source))
                throw new IOException("Return to the source area and review again.");
            checkReach(player, plan.from, plan.size);
            int chunkX = plan.to.getX() >> 4, chunkZ = plan.to.getZ() >> 4;
            UUID bag = plan.bag;
            if (TreasureTransport.pileDestinations(player).stream().noneMatch(room -> room.bag().equals(bag)
                    && room.x() == chunkX && room.z() == chunkZ)) throw new IOException("Treasure room access changed.");
            var target = player.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, plan.destination));
            if (target == null || !BagUnlockedChunksData.forLevel(target).isUnlocked(chunkX, chunkZ))
                throw new IOException("The receiving room is unavailable.");
            if (!FLOORS.containsKey(player.getUUID()))
                throw new IOException("Review the selection again to refresh the map.");
            READY.remove(player.getUUID());
            long expires = player.serverLevel().getGameTime() + 20 * 60 * 5;
            if (!request.confirm()) {
                int height = Math.clamp(request.position().getY(), target.getMinBuildHeight() + 1,
                        target.getMaxBuildHeight() - plan.size);
                var anchor = new BlockPos(request.position().getX(), height, request.position().getZ());
                if (!StructureMovePlacement.insideRoom(anchor, chunkX, chunkZ, plan.size,
                        target.getMinBuildHeight(), target.getMaxBuildHeight()))
                    throw new IOException("Keep the entire selection inside the selected treasure room's chunk.");
                plan = withLanding(plan, plan.to, expires);
                PLANS.put(player.getUUID(), plan);
                sendPlacement(player, plan, anchor);
                return;
            }
            if (!StructureMovePlacement.insideRoom(request.position(), chunkX, chunkZ, plan.size,
                    target.getMinBuildHeight(), target.getMaxBuildHeight()))
                throw new IOException("Keep the entire selection inside the selected treasure room's chunk.");
            var selected = withLanding(plan, request.position(), expires);
            validate(player, selected);
            selected = refreshContents(player, selected);
            var popping = placementEffects(player, selected, request.dropUnsupported());
            PLANS.put(player.getUUID(), selected);
            READY.put(player.getUUID(), new PlacementReview(request.dropUnsupported(), popping));
            StructureMovePackets.reply(player, 1, destinationDescription(player, selected) + "\n"
                    + selected.blocks.size() + " blocks. Entities stay behind.\n"
                    + (selected.leftBehind.isEmpty() ? "" : selected.leftBehind.size() + " selected blocks will stay behind.\n")
                    + (popping.isEmpty() ? "" : "\n" + describePopping(selected, popping) + "\n"), List.of());
        } catch (Exception failure) {
            StructureMovePackets.reply(player, -1, failure.getMessage() == null ? "Could not select that landing spot." : failure.getMessage(), List.of());
            AdventurersBagMod.LOGGER.debug("Structure landing selection failed", failure);
        }
    }

    private static void sendPlacement(ServerPlayer player, Plan plan, BlockPos suggested) throws IOException {
        var target = player.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, plan.destination));
        if (target == null) throw new IOException("The receiving room is unavailable.");
        int chunkX = plan.to.getX() >> 4, chunkZ = plan.to.getZ() >> 4;
        target.getChunk(chunkX, chunkZ);
        int[] states = new int[256];
        var valid = new ArrayList<Integer>();
        int height = suggested.getY();
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            var pos = new BlockPos(chunkX * 16 + x, height, chunkZ * 16 + z);
            var state = target.getBlockState(pos);
            states[z * 16 + x] = net.minecraft.world.level.block.Block.getId(state.isAir() ? target.getBlockState(pos.below()) : state);
            if (StructureMovePlacement.insideRoom(pos, chunkX, chunkZ, plan.size, target.getMinBuildHeight(), target.getMaxBuildHeight())
                    && emptyDestination(target, plan.from, pos, plan.blocks, null))
                valid.add(z * 16 + x);
        }
        var extras = com.adventurersbag.data.BagExtrasData.forServer(player.getServer());
        String room = extras.roomName(plan.bag, chunkX, chunkZ);
        if (room.isBlank()) room = "Treasure Room";
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, new StructureMovePackets.Placement(extras.displayName(plan.bag), room, plan.size,
                chunkX, chunkZ, suggested, FLOORS.getOrDefault(player.getUUID(), List.of()).stream().mapToInt(Integer::intValue).toArray(),
                states, valid.stream().mapToInt(Integer::intValue).toArray()));
    }

    static BlockPos findCandidate(int chunkX, int chunkZ, int size, int minHeight, int maxHeight,
                                   java.util.function.Predicate<BlockPos> fits) {
        int firstX = chunkX * 16, firstZ = chunkZ * 16;
        // Every legal anchor is visited once. No room-center or fixed-height assumption.
        for (int y = minHeight + 1; y <= maxHeight - size; y++) {
            for (int x = firstX; x <= firstX + 16 - size; x++) {
                for (int z = firstZ; z <= firstZ + 16 - size; z++) {
                    var candidate = new BlockPos(x, y, z);
                    if (fits.test(candidate)) return candidate;
                }
            }
        }
        return null;
    }

    private static boolean emptyDestination(ServerLevel level, BlockPos from, BlockPos pos,
                                             List<Block> blocks, java.util.function.Consumer<Obstruction> obstacle) {
        BlockPos delta = pos.subtract(from);
        for (var block : blocks) {
            var cell = block.pos.offset(delta);
            if (!level.isInWorldBounds(cell) || !level.getWorldBorder().isWithinBounds(cell)) {
                if (obstacle != null) obstacle.accept(new Obstruction("Outside the world boundary", cell));
                return false;
            }
            var existing = level.getBlockState(cell);
            if (!existing.isAir()) {
                if (obstacle != null) obstacle.accept(new Obstruction(existing.getBlock().getName().getString(), cell));
                return false;
            }
            for (var part : block.state.getCollisionShape(level, cell).toAabbs()) {
                var entities = level.getEntities((Entity) null, part.move(cell.getX(), cell.getY(), cell.getZ()),
                        entity -> !entity.isSpectator() && !(entity instanceof net.minecraft.world.entity.item.ItemEntity));
                if (!entities.isEmpty()) {
                    if (obstacle != null) obstacle.accept(new Obstruction(
                            entities.getFirst().getDisplayName().getString() + " in the receiving area", cell));
                    return false;
                }
            }
        }
        return true;
    }

    private static void validate(ServerPlayer player, Plan plan) throws IOException {
        if (!TreasureConfig.allowsStructureMoves()) throw new IOException("Structure moves are disabled.");
        var source = player.serverLevel();
        if (!source.dimension().location().equals(plan.source)) throw new IOException("Return to the source area and review again.");
        checkReach(player, plan.from, plan.size);
        boolean allowed = TreasureTransport.pileDestinations(player).stream().anyMatch(d -> d.bag().equals(plan.bag)
                && d.x() == (plan.to.getX() >> 4) && d.z() == (plan.to.getZ() >> 4));
        if (!allowed) throw new IOException("Treasure room access changed.");
        var target = player.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, plan.destination));
        if (target == null) throw new IOException("The receiving room is unavailable.");
        if (!StructureMovePlacement.insideRoom(plan.to, plan.to.getX() >> 4, plan.to.getZ() >> 4,
                plan.size, target.getMinBuildHeight(), target.getMaxBuildHeight()))
            throw new IOException("Keep the structure inside the selected room and build height.");
        var blocked = new ArrayList<Obstruction>();
        if (!emptyDestination(target, plan.from, plan.to, plan.blocks, blocked::add))
            throw new IOException("Cannot place the structure: " + (blocked.isEmpty() ? "the receiving area changed" : blocked.getFirst().describe())
                    + ". Choose another spot or clear that obstruction, then review again.");
        var expected = new HashMap<BlockPos, Block>();
        for (var block : plan.blocks) expected.put(block.pos, block);
        for (BlockPos pos : BlockPos.betweenClosed(plan.from, plan.from.offset(plan.size - 1, plan.size - 1, plan.size - 1))) {
            if (!source.hasChunkAt(pos)) throw new IOException("A source chunk unloaded. Review the selection again.");
            var block = expected.get(pos);
            var state = source.getBlockState(pos);
            if (plan.leftBehind.contains(pos) && (state.isAir() || canLeaveBehind(source, pos, state))) continue;
            if (block == null ? !state.isAir() : !sameBlock(block.state, state))
                throw new IOException("The selection changed. Review again.");
            if (block == null) continue;
            var breaking = NeoForge.EVENT_BUS.post(new BlockEvent.BreakEvent(source, pos, state, player));
            if (breaking.isCanceled() || !source.mayInteract(player, pos)) throw new IOException("Source block is protected at " + pos.toShortString() + ".");
            if (!target.mayInteract(player, pos.offset(plan.to.subtract(plan.from))))
                throw new IOException("Destination is protected at " + pos.offset(plan.to.subtract(plan.from)).toShortString() + ".");
        }
    }

    static boolean sameBlock(BlockState reviewed, BlockState current) {
        return reviewed.getBlock() == current.getBlock();
    }

    private static Plan refreshContents(ServerPlayer player, Plan plan) throws IOException {
        var source = player.serverLevel();
        var blocks = new ArrayList<Block>();
        for (var block : plan.blocks) {
            var state = source.getBlockState(block.pos);
            if (!sameBlock(block.state, state))
                throw new IOException("A block was added, removed, or replaced. Review the selection again.");
            var entity = source.getBlockEntity(block.pos);
            checkSupported(player, source, block.pos, state, plan.from, plan.size);
            var data = entity == null ? null : entity.saveWithFullMetadata(source.registryAccess());
            rejectBagContents(data);
            blocks.add(new Block(block.pos, state, data));
        }
        return new Plan(plan.source, plan.destination, plan.from, plan.to, plan.size, plan.bag,
                List.copyOf(blocks), plan.leftBehind, plan.expires);
    }

    public static boolean containsBag(Tag root) {
        if (root == null) return false;
        var pending = new ArrayDeque<Tag>();
        pending.add(root);
        while (!pending.isEmpty()) {
            Tag tag = pending.removeLast();
            if (tag instanceof CompoundTag compound) {
                if (compound.contains("BagId", Tag.TAG_STRING)
                        || "adventurersbag:adventurers_bag".equals(compound.getString("id"))) return true;
                for (String key : compound.getAllKeys()) pending.add(compound.get(key));
            } else if (tag instanceof ListTag list) {
                for (Tag value : list) pending.add(value);
            }
        }
        return false;
    }

    private static void rejectBagContents(Tag data) throws IOException {
        if (containsBag(data)) throw new IOException("Remove bags from containers before moving the structure.");
    }

    private static Path journal(MinecraftServer server) { return server.getWorldPath(LevelResource.ROOT).resolve("adventurersbag-pile-pending.nbt"); }

    static CompoundTag snapshot(Plan plan) {
        var root = new CompoundTag();
        root.putString("Source", plan.source.toString());
        root.putString("Destination", plan.destination.toString());
        root.putLong("From", plan.from.asLong()); root.putLong("To", plan.to.asLong());
        var blocks = new ListTag();
        for (var block : plan.blocks) {
            var entry = new CompoundTag();
            entry.putLong("Pos", block.pos.asLong());
            entry.put("State", NbtUtils.writeBlockState(block.state));
            if (block.data != null) entry.put("Data", block.data);
            blocks.add(entry);
        }
        root.put("Blocks", blocks);
        return root;
    }

    private static void setBlock(ServerLevel level, BlockPos pos, BlockState state, CompoundTag data) throws IOException {
        level.removeBlockEntity(pos);
        level.setBlock(pos, state, 2 | 16);
        if (level.getBlockState(pos) != state) throw new IOException("Block placement was rejected.");
        var fluid = state.getFluidState();
        if (!fluid.isEmpty()) level.scheduleTick(pos, fluid.getType(), fluid.getType().getTickDelay(level));
        if (data != null) {
            var adjusted = relocatedData(data, pos);
            var entity = level.getBlockEntity(pos);
            if (entity == null) {
                entity = BlockEntity.loadStatic(pos, state, adjusted, level.registryAccess());
                if (entity != null) level.setBlockEntity(entity);
            } else entity.loadWithComponents(adjusted, level.registryAccess());
            if (entity == null) throw new IOException("Could not restore a container.");
            entity.setChanged();
        }
    }

    static CompoundTag relocatedData(CompoundTag original, BlockPos pos) {
        var adjusted = original.copy();
        adjusted.putInt("x", pos.getX());
        adjusted.putInt("y", pos.getY());
        adjusted.putInt("z", pos.getZ());
        return adjusted;
    }

    private static List<BlockPos> placementEffects(ServerPlayer player, Plan plan, boolean dropUnsupported) throws IOException {
        var source = player.serverLevel();
        var removed = new HashMap<BlockPos, BlockState>();
        for (var block : plan.blocks) removed.put(block.pos, Blocks.AIR.defaultBlockState());
        var sourceAfter = new StructureMoveBlockView(source, removed);
        var neighbors = new LinkedHashSet<BlockPos>(plan.leftBehind);
        for (var block : plan.blocks)
            for (var direction : Direction.values()) {
                var adjacent = block.pos.relative(direction);
                if (!removed.containsKey(adjacent)) neighbors.add(adjacent);
            }
        for (var pos : neighbors) {
            var state = source.getBlockState(pos);
            if (state.canSurvive(source, pos) && !state.canSurvive(sourceAfter, pos))
                throw new IOException(state.getBlock().getName().getString() + " at " + pos.toShortString()
                        + " would lose its support at the source. Change the area to keep its support or move both.");
        }

        var target = player.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, plan.destination));
        var offset = plan.to.subtract(plan.from);
        var incoming = new LinkedHashMap<BlockPos, BlockState>();
        for (var block : plan.blocks) incoming.put(block.pos.offset(offset), block.state);
        var targetAfter = new StructureMoveBlockView(target, incoming);
        var popping = new ArrayList<BlockPos>();
        boolean changed;
        do {
            changed = false;
            for (var entry : incoming.entrySet()) {
                var pos = entry.getKey();
                var state = entry.getValue();
                if (state.isAir() || state.canSurvive(targetAfter, pos)) continue;
                if (!dropUnsupported || state.hasBlockEntity())
                    throw new IOException(state.getBlock().getName().getString() + " cannot survive at "
                            + pos.toShortString() + ". Change the landing spot or include its support."
                            + (!state.hasBlockEntity() ? " You can also enable Drop Unsupported Blocks." : ""));
                entry.setValue(withoutUnsupportedBlock(state));
                popping.add(pos);
                changed = true;
            }
        } while (changed);
        return List.copyOf(popping);
    }

    private static String describePopping(Plan plan, List<BlockPos> popping) {
        var offset = plan.to.subtract(plan.from);
        var names = new HashMap<BlockPos, String>();
        for (var block : plan.blocks) {
            var name = block.state.getBlock().getName().getString();
            names.put(block.pos.offset(offset), name.length() > 24 ? name.substring(0, 23) + "…" : name);
        }
        return popping.stream().map(pos -> names.get(pos) + " at " + pos.toShortString())
                .collect(java.util.stream.Collectors.joining("\n", "Blocks that will break (" + popping.size() + ")\n", ""));
    }

    private static void move(ServerPlayer player, Plan plan, List<BlockPos> popping) throws IOException {
        var server = player.getServer();
        var source = server.getLevel(ResourceKey.create(Registries.DIMENSION, plan.source));
        var target = server.getLevel(ResourceKey.create(Registries.DIMENSION, plan.destination));
        var journal = journal(server);
        var temp = journal.resolveSibling(journal.getFileName() + ".tmp");
        try {
            NbtIo.writeCompressed(snapshot(plan), temp);
            NbtIo.readCompressed(temp, NbtAccounter.create(16 * 1024 * 1024L));
            Files.move(temp, journal, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temp);
        }
        var arrivalDrops = new LinkedHashMap<BlockPos, List<net.minecraft.world.item.ItemStack>>();
        try {
            BlockPos offset = plan.to.subtract(plan.from);
            for (var block : plan.blocks) setBlock(source, block.pos, Blocks.AIR.defaultBlockState(), null);
            for (var block : plan.blocks) {
                var dest = block.pos.offset(offset);
                var before = net.neoforged.neoforge.common.util.BlockSnapshot.create(target.dimension(), target, dest);
                setBlock(target, dest, block.state, block.data);
                var placed = NeoForge.EVENT_BUS.post(new BlockEvent.EntityPlaceEvent(before, target.getBlockState(dest.below()), player));
                if (placed.isCanceled()) throw new IOException("Destination is protected at " + dest.toShortString() + ".");
            }
            for (var pos : popping) {
                var state = target.getBlockState(pos);
                arrivalDrops.put(pos, net.minecraft.world.level.block.Block.getDrops(state, target, pos, null));
            }
            for (var pos : popping)
                setBlock(target, pos, withoutUnsupportedBlock(target.getBlockState(pos)), null);
            for (var block : plan.blocks) {
                var dest = block.pos.offset(offset);
                if (!target.getBlockState(dest).canSurvive(target, dest))
                    throw new IOException(block.state.getBlock().getName().getString() + " cannot survive at "
                            + dest.toShortString() + ". The support changed during placement.");
            }
            if (!server.saveEverything(true, true, true)) throw new IOException("Could not save the structure move.");
            Files.delete(journal);
        } catch (Exception failure) {
            recover(server);
            String reason = failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
            throw new IOException("Move canceled: " + reason + "\nThe original blocks were restored.", failure);
        }
        // Emit drops only after the durable rollback journal is gone.
        arrivalDrops.forEach((pos, drops) -> drops.forEach(stack -> net.minecraft.world.level.block.Block.popResource(target, pos, stack)));
    }

    private static boolean loadRecoveryChunks(MinecraftServer server) throws IOException {
        var root = NbtIo.readCompressed(journal(server), NbtAccounter.create(16 * 1024 * 1024L));
        boolean ready = true;
        for (String key : List.of("Source", "Destination")) {
            var id = ResourceLocation.parse(root.getString(key));
            if (server.getLevel(ResourceKey.create(Registries.DIMENSION, id)) == null)
                BagDimensions.ensureLoaded(server, id);
            var level = server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
            if (level == null) throw new IOException("A structure recovery dimension is unavailable.");
            var anchor = BlockPos.of(root.getLong(key.equals("Source") ? "From" : "To"));
            for (int dx : new int[]{0, 3}) for (int dz : new int[]{0, 3}) {
                level.getChunk((anchor.getX() + dx) >> 4, (anchor.getZ() + dz) >> 4);
                ready &= level.areEntitiesLoaded(net.minecraft.world.level.ChunkPos.asLong(
                        (anchor.getX() + dx) >> 4, (anchor.getZ() + dz) >> 4));
            }
        }
        return ready;
    }

    private static void recover(MinecraftServer server) throws IOException {
        Path file = journal(server);
        if (!Files.exists(file)) return;
        var root = NbtIo.readCompressed(file, NbtAccounter.create(16 * 1024 * 1024L));
        var source = server.getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(root.getString("Source"))));
        var destId = ResourceLocation.parse(root.getString("Destination"));
        BagDimensions.ensureLoaded(server, destId);
        var target = server.getLevel(ResourceKey.create(Registries.DIMENSION, destId));
        if (source == null || target == null) throw new IOException("A structure recovery dimension is unavailable.");
        var offset = BlockPos.of(root.getLong("To")).subtract(BlockPos.of(root.getLong("From")));
        for (Tag value : root.getList("Entities", Tag.TAG_COMPOUND)) {
            var tag = (CompoundTag) value;
            var moved = target.getEntity(tag.getUUID("UUID"));
            if (moved != null) moved.discard();
            var original = source.getEntity(tag.getUUID("UUID"));
            if (original == null) {
                var entity = EntityType.loadEntityRecursive(tag, source, e -> e);
                if (entity == null || !source.addFreshEntity(entity)) throw new IOException("Armor stand recovery failed.");
            }
        }
        var blocks = root.getList("Blocks", Tag.TAG_COMPOUND);
        for (Tag value : blocks) {
            var tag = (CompoundTag) value;
            setBlock(target, BlockPos.of(tag.getLong("Pos")).offset(offset), Blocks.AIR.defaultBlockState(), null);
        }
        for (Tag value : blocks) {
            var tag = (CompoundTag) value;
            setBlock(source, BlockPos.of(tag.getLong("Pos")), NbtUtils.readBlockState(
                    source.registryAccess().lookupOrThrow(Registries.BLOCK), tag.getCompound("State")),
                    tag.contains("Data") ? tag.getCompound("Data") : null);
        }
        if (!server.saveEverything(true, true, true)) throw new IOException("Could not save structure recovery.");
        Files.delete(file);
    }
}
