package com.adventurersbag.treasure;

import com.adventurersbag.config.BagConfigFiles;
import com.adventurersbag.data.*;
import com.adventurersbag.compat.SophisticatedStorageAccess;
import com.adventurersbag.dimension.BagUnlockedChunksData;
import com.adventurersbag.item.BagItem;
import com.adventurersbag.menu.ReadOnlyBagMenu;
import com.adventurersbag.network.BagUiPackets;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.neoforged.neoforge.common.NeoForge;
import java.util.*;

/** Routes treasure to explicitly supported storage in tagged bag rooms. */
public final class TreasureTransport {
    public static final boolean MANUAL_TRANSFERS_ENABLED =
            TreasureTransport.class.getResource("/adventurersbag-disable-manual-transfers") == null;

    private TreasureTransport() { }
    public record Destination(int slot, UUID bag, int x, int z, String label) { }
    private static final Map<UUID, Long> NEXT_USE = new HashMap<>();
    private static final LinkedHashMap<UUID, BulkJob> BULK_TRANSFERS = new LinkedHashMap<>();
    private static final int BULK_SLOTS_PER_TICK = 4;

    private static final class BulkJob {
        final AbstractContainerMenu menu;
        final BlockEntity entity;
        final List<Slot> slots;
        final Destination destination;
        final boolean automatic;
        final ItemStack selectedStack;
        int nextSlot, lastProgressTick;
        long moved;

        BulkJob(AbstractContainerMenu menu, SophisticatedStorageAccess.MenuSource source,
                Destination destination, boolean automatic, Slot selected) {
            this.menu = menu;
            entity = source.entity();
            slots = selected == null ? List.copyOf(source.slots()) : List.of(selected);
            selectedStack = selected == null ? ItemStack.EMPTY : selected.getItem().copy();
            this.destination = destination;
            this.automatic = automatic;
        }
    }
    public static void register() {
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event)-> {
            NEXT_USE.remove(event.getEntity().getUUID());
            BULK_TRANSFERS.remove(event.getEntity().getUUID());
        });
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.player.PlayerContainerEvent.Open event) -> {
            if (event.getEntity() instanceof ServerPlayer player)
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                    new TreasurePackets.Availability(event.getContainer().containerId, supportedMenu(player)));
        });
        NeoForge.EVENT_BUS.addListener(TreasureTransport::tickBulkTransfers);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.server.ServerStoppedEvent event) -> {
            NEXT_USE.clear();
            BULK_TRANSFERS.clear();
        });
    }
    static boolean eligible(BlockEntity entity, ServerPlayer player) {
        // Exact classes exclude unknown subclasses with security or custom transfer behavior.
        if (entity == null || (entity.getClass() != ChestBlockEntity.class && entity.getClass() != BarrelBlockEntity.class)) return false;
        RandomizableContainerBlockEntity container = (RandomizableContainerBlockEntity) entity;
        return container.getLootTable() == null && container.canOpen(player);
    }
    private static TreasureTransfer.RoomTargets roomTargets(ServerLevel level, ServerPlayer player,
            int x, int z, Container source, BlockEntity moddedSource, List<com.adventurersbag.compat.MeNetwork> networks) {
        List<Container> vanilla = new ArrayList<>();
        List<net.neoforged.neoforge.items.IItemHandler> modded = new ArrayList<>();
        var entities = level.getChunk(x, z).getBlockEntities().values().stream()
                .sorted(Comparator.comparingLong(entity -> entity.getBlockPos().asLong())).toList();
        for (BlockEntity entity : entities) {
            if ((moddedSource != null && SophisticatedStorageAccess.sameStorage(moddedSource, entity))
                    || entity == source || (entity instanceof Container part
                    && source instanceof CompoundContainer compound && compound.contains(part))) continue;
            if (eligible(entity, player)) vanilla.add((Container) entity);
            else {
                var handler = SophisticatedStorageAccess.insertionHandler(level, entity);
                if (handler != null) modded.add(handler);
            }
        }
        return new TreasureTransfer.RoomTargets(networks, vanilla, modded);
    }

    public static List<Destination> options(ServerPlayer player) {
        if (!supportedMenu(player)) return List.of();
        return pileDestinations(player);
    }

    static List<Destination> pileDestinations(ServerPlayer player) {
        if (player.isSpectator() || !player.isAlive()
                || com.adventurersbag.rooms.BagAccess.inDimension(player).ordinal()
                < com.adventurersbag.data.BagWorldData.Access.BUILD.ordinal()) return List.of();
        List<Destination> result = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        var curios = com.adventurersbag.compat.CuriosRepair.inventory(player);
        int shoulderSlot = com.adventurersbag.equipment.ShoulderBag.TREASURE_SLOT;
        int slotCount = shoulderSlot + 1 + (curios == null ? 0 : curios.getSlots());
        for (int slot = 0; slot < slotCount && result.size() < 256; slot++) {
            ItemStack stack;
            if (slot < shoulderSlot) stack = player.getInventory().getItem(slot);
            else if (slot == shoulderSlot) stack = com.adventurersbag.equipment.ShoulderBag.get(player);
            else stack = curios.getStackInSlot(slot - shoulderSlot - 1);
            UUID id = BagItem.getBagId(stack);
            if (id == null || !BagItem.isCurrent(stack, BagWorldDataManager.get()) || !seen.add(id)) continue;
            var record = BagWorldDataManager.get().getRecord(id);
            if (!record.getOwnerId().equals(player.getUUID()) || record.getDimensionId() == null) continue;
            ServerLevel level = player.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, record.getDimensionId()));
            if (level == null) continue;
            Set<Long> rooms = new TreeSet<>();
            for (long room : com.adventurersbag.rooms.BagRoomTags.get(level).rooms(com.adventurersbag.rooms.BagRoomTags.Role.TREASURE)) {
                int x=(int)(room >> 32), z=(int)room;
                if (BagUnlockedChunksData.forLevel(level).isUnlocked(x,z)) rooms.add(room);
            }
            var extras = BagExtrasData.forServer(player.getServer());
            Long preferred = com.adventurersbag.rooms.BagRoomTags.get(level).defaultStorage();
            for (long room : orderedRooms(rooms,preferred,com.adventurersbag.dimension.BagExpansionRoomsData.forLevel(level).purchaseOrder())) {
                if (result.size() >= 256) break;
                int x = (int)(room >> 32), z = (int)room;
                String bagName=extras.bagName(id), roomName=extras.roomName(id,x,z);
                if(bagName.isBlank())bagName="Adventurer's Bag";
                if (roomName.isBlank()) roomName = com.adventurersbag.compat.MeService.installed()
                        && com.adventurersbag.rooms.BagRoomTags.get(level).has(x, z, com.adventurersbag.rooms.BagRoomTags.Role.AE2)
                        ? "AE2 Room" : "Treasure Room";
                result.add(new Destination(slot,id,x,z,destinationLabel(roomName,bagName,x,z,Long.valueOf(room).equals(preferred))));
            }
        }
        return List.copyOf(result);
    }
    public static ItemStack rescue(ServerLevel level, ServerPlayer owner, UUID bag, ItemStack stack) {
        var tags = com.adventurersbag.rooms.BagRoomTags.get(level);
        var unlocked = BagUnlockedChunksData.forLevel(level);
        var rooms = new HashSet<>(tags.rooms(com.adventurersbag.rooms.BagRoomTags.Role.TREASURE));
        rooms.removeIf(room -> !unlocked.isUnlocked((int) (room >> 32), room.intValue()));
        var source = new SimpleContainer(stack);
        var network = com.adventurersbag.compat.MeService.linkedNetwork(owner, bag);
        if (network != null) com.adventurersbag.compat.MeTransfer.move(source, 0, List.of(network));
        var purchases = com.adventurersbag.dimension.BagExpansionRoomsData.forLevel(level).purchaseOrder();
        for (long room : orderedRooms(rooms, tags.defaultStorage(), purchases)) {
            if (source.getItem(0).isEmpty()) break;
            var destinations = roomTargets(level, owner, (int) (room >> 32), (int) room, source, null, List.of());
            TreasureTransfer.moveInRoomOrder(source, 0, List.of(destinations));
        }
        return source.getItem(0);
    }

    static String destinationLabel(String room,String bag,int x,int z,boolean preferred) {
        return room;
    }
    static List<Long> orderedRooms(Set<Long> rooms,Long preferred,List<Long> purchases){
        Map<Long,Integer> order=new HashMap<>();for(int i=0;i<purchases.size();i++)order.put(purchases.get(i),i);
        return rooms.stream().sorted(Comparator.comparingInt((Long key)->key.equals(preferred)?0:1)
            .thenComparingInt(key->order.getOrDefault(key,-1)).thenComparingLong(Long::longValue)).toList();
    }
    static boolean beginTransfer(ServerPlayer player) {
        long now = player.getServer().getTickCount();
        if (NEXT_USE.getOrDefault(player.getUUID(), 0L) > now) return false;
        NEXT_USE.put(player.getUUID(), now + BagConfigFiles.COOLDOWN.get());
        return true;
    }

    public static String quickTransfer(ServerPlayer player, int menuId, int sourceSlot) {
        if (sourceSlot < -1) return "Select a storage slot.";
        if (player.containerMenu.containerId != menuId) return "The storage screen changed. Open it again.";
        if (!player.containerMenu.getCarried().isEmpty()) return "Put down the item on your cursor first.";
        if (source(player) == null && SophisticatedStorageAccess.source(player) == null) {
            if (SophisticatedStorageAccess.isLinkedMenu(player.containerMenu))
                return "Linked Sophisticated storage cannot be used for treasure transfers.";
            return "This storage cannot be accessed from the current screen.";
        }
        if (!supportedMenu(player)) return "You do not have permission to transfer items from this storage.";
        var destinations=primaryBagRoute(pileDestinations(player));
        if(destinations.isEmpty())return "Carry your current bag with an unlocked Treasure Room.";
        var destination=destinations.getFirst();
        String name=BagExtrasData.forServer(player.getServer()).bagName(destination.bag());
        if (name.isBlank()) {
            name = destination.slot() == com.adventurersbag.equipment.ShoulderBag.TREASURE_SLOT
                    ? "Shoulder bag"
                    : destination.slot() > com.adventurersbag.equipment.ShoulderBag.TREASURE_SLOT
                            ? "Curios bag" : "Bag in inventory slot " + (destination.slot() + 1);
        }
        return name+": "+transfer(player, destination, menuId, 3, sourceSlot);
    }

    static List<Destination> primaryBagRoute(List<Destination> destinations){
        var first=destinations.stream().min(Comparator.comparingInt(Destination::slot)).orElse(null);
        return first==null?List.of():destinations.stream().filter(d->d.bag().equals(first.bag())).toList();
    }
    public static boolean supportedMenu(ServerPlayer player) {
        if (!TreasureConfig.allowsTreasureTransfers()) return false;
        if (com.adventurersbag.rooms.BagAccess.inDimension(player).ordinal()
                < com.adventurersbag.data.BagWorldData.Access.BUILD.ordinal()) return false;
        if (player.containerMenu instanceof ReadOnlyBagMenu bag
                && !com.adventurersbag.rooms.BagAccess.canBuild(player, bag.getBagId())) return false;
        return !player.isSpectator() && player.containerMenu.stillValid(player) && player.containerMenu.getCarried().isEmpty()
            && (player.containerMenu instanceof ReadOnlyBagMenu || source(player) != null
                    || SophisticatedStorageAccess.source(player) != null);
    }
    private static Container source(ServerPlayer player) {
        var lootr = com.adventurersbag.compat.LootrAccess.source(player);
        if (lootr != null) return lootr;
        var menu = player.containerMenu;
        if (menu instanceof ChestMenu chest) {
            var inventory = chest.getContainer();
            return validSource(inventory, player) ? inventory : null;
        }
        if (menu instanceof ShulkerBoxMenu && !menu.slots.isEmpty()
                && menu.getSlot(0).container instanceof ShulkerBoxBlockEntity box
                && box.getClass() == ShulkerBoxBlockEntity.class && box.getLootTable() == null
                && box.canOpen(player) && box.stillValid(player) && box.getLevel() == player.level()
                && player.serverLevel().getBlockEntity(box.getBlockPos()) == box) return box;
        return null;
    }
    static int sourceIndex(Container source, Slot slot) {
        int index = slot.getSlotIndex();
        return source != null && slot.container == source && !slot.isFake() && slot.isActive()
                && index >= 0 && index < source.getContainerSize() ? index : -1;
    }

    private static boolean validSource(Container container, ServerPlayer player) {
        if (container instanceof CompoundContainer compound) {
            // Validate both halves using menu slot containers below instead of trusting arbitrary wrappers.
            for (int i=0; i<container.getContainerSize(); i++) {
                var slot = player.containerMenu.slots.get(i);
                if (slot.container != container) return false;
            }
            // Vanilla compound containers expose their component membership, not their positions.
            int found = 0;
            BlockPos origin = player.blockPosition();
            for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-8,-8,-8), origin.offset(8,8,8))) {
                if (!player.serverLevel().hasChunkAt(pos)) continue;
                BlockEntity entity = player.serverLevel().getBlockEntity(pos);
                if (entity instanceof Container part && compound.contains(part)) {
                    if (!eligible(entity,player) || !part.stillValid(player)) return false;
                    found++;
                }
            }
            return found == 2;
        }
        return container instanceof BlockEntity entity && entity.getLevel() == player.level()
            && player.serverLevel().getBlockEntity(entity.getBlockPos()) == entity
            && eligible(entity,player) && container.stillValid(player);
    }
    private static List<java.util.function.Supplier<TreasureTransfer.RoomTargets>> targetRooms(ServerPlayer player,
            ServerLevel level, List<Destination> route, Container source, BlockEntity sourceEntity) {
        Set<Object> seenNetworks=Collections.newSetFromMap(new IdentityHashMap<>());
        Map<Destination,TreasureTransfer.RoomTargets> loaded=new HashMap<>();
        List<java.util.function.Supplier<TreasureTransfer.RoomTargets>> targetRooms=new ArrayList<>();
        for(int i=0;i<route.size();i++){
            var destinationRoom=route.get(i);boolean first=i==0;
            targetRooms.add(()->loaded.computeIfAbsent(destinationRoom,key->{
                List<com.adventurersbag.compat.MeNetwork> roomNetworks=new ArrayList<>();
                if(first){var linked=com.adventurersbag.compat.MeService.linkedNetwork(player,route.getFirst().bag);if(linked!=null&&seenNetworks.add(linked.identity()))roomNetworks.add(linked);}
                for(var network:com.adventurersbag.compat.MeService.inRoom(player,level,key.x(),key.z()))
                    if(seenNetworks.add(network.identity()))roomNetworks.add(network);
                return roomTargets(level, player, key.x(), key.z(), source, sourceEntity, roomNetworks);
            }));
        }
        return targetRooms;
    }

    private static void tickBulkTransfers(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) {
        if (BULK_TRANSFERS.isEmpty()) return;
        // Rotate jobs so the global slot budget is shared across players.
        var entry = BULK_TRANSFERS.pollFirstEntry();
        var player = event.getServer().getPlayerList().getPlayer(entry.getKey());
        if (player == null) return;
        var job = entry.getValue();
        String result = runBulkBatch(player, job);
        if (result == null) {
            BULK_TRANSFERS.putLast(entry.getKey(), job);
            int tick = event.getServer().getTickCount();
            if (tick - job.lastProgressTick >= 20) {
                job.lastProgressTick = tick;
                reportBulk(player, job, "Transferring… " + job.moved + " items moved.");
            }
        } else {
            reportBulk(player, job, result);
        }
    }

    private static String runBulkBatch(ServerPlayer player, BulkJob job) {
        try {
            return advanceBulkTransfer(player, job);
        } catch (RuntimeException failure) {
            com.adventurersbag.AdventurersBagMod.LOGGER.error("Treasure bulk transfer stopped for {}", player.getUUID(), failure);
            return "Transfer stopped due to a storage error. Moved " + job.moved + " items.";
        }
    }

    private static String advanceBulkTransfer(ServerPlayer player, BulkJob job) {
        var source = player.containerMenu == job.menu ? SophisticatedStorageAccess.source(player) : null;
        if (!player.isAlive() || source == null || source.entity() != job.entity || !supportedMenu(player))
            return "Transfer stopped because the source closed or became unavailable. Moved " + job.moved + " items.";
        if (!job.selectedStack.isEmpty() && (!source.slots().contains(job.slots.getFirst())
                || !ItemStack.matches(job.selectedStack, job.slots.getFirst().getItem())))
            return "Transfer stopped because the selected slot changed.";
        var available = pileDestinations(player);
        var destination = job.destination;
        if (available.stream().noneMatch(room -> room.slot() == destination.slot() && room.bag().equals(destination.bag())
                && room.x() == destination.x() && room.z() == destination.z()))
            return "Transfer stopped because the destination changed. Moved " + job.moved + " items.";
        var route = job.automatic ? available.stream().filter(room -> room.bag().equals(destination.bag())).toList()
                : List.of(destination);
        var record = BagWorldDataManager.get().getRecord(destination.bag());
        var level = player.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, record.getDimensionId()));
        var rooms = targetRooms(player, level, route, null, source.entity());

        for (int i = 0; i < BULK_SLOTS_PER_TICK && job.nextSlot < job.slots.size(); i++) {
            var slot = job.slots.get(job.nextSlot++);
            if (!source.slots().contains(slot)) continue;
            int before = slot.getItem().getCount();
            int moved = moveSophisticatedSlot(player, source.entity(), slot, rooms);
            job.moved += moved;
            // Move the one item that reserved a bulk source slot, once the bulk portion fit.
            if (moved > 0 && moved == before - 1 && slot.getItem().getCount() == 1)
                job.moved += moveSophisticatedSlot(player, source.entity(), slot, rooms);
        }
        job.menu.broadcastChanges();
        if (job.nextSlot < job.slots.size()) return null;
        long remaining = job.slots.stream().mapToLong(slot -> slot.getItem().getCount()).sum();
        return "Moved " + job.moved + " items. Remaining at source: " + remaining + ".";
    }

    private static int moveSophisticatedSlot(ServerPlayer player, BlockEntity entity, Slot slot,
            List<java.util.function.Supplier<TreasureTransfer.RoomTargets>> rooms) {
        int before = slot.getItem().getCount();
        var taken = SophisticatedStorageAccess.takeForTreasure(entity, slot, player);
        if (taken.isEmpty()) return 0;
        var staged = new TreasureTransfer.BulkBuffer(taken.copy());
        try {
            TreasureTransfer.moveBulkInRoomOrder(staged, rooms);
        } finally {
            var remainder = staged.getItem(0);
            if (!remainder.isEmpty()) {
                var live = slot.getItem();
                long restored = (long) live.getCount() + remainder.getCount();
                if (live.isEmpty() || (restored <= Integer.MAX_VALUE
                        && ItemStack.isSameItemSameComponents(live, remainder))) {
                    slot.set(remainder.copyWithCount((int) restored));
                } else if (!player.getInventory().add(remainder)) {
                    player.drop(remainder, false);
                }
            }
        }
        return Math.clamp(before - slot.getItem().getCount(), 0, taken.getCount());
    }

    private static void reportBulk(ServerPlayer player, BulkJob job, String message) {
        if (player.containerMenu == job.menu)
            PacketDistributor.sendToPlayer(player, new TreasurePackets.Result(job.menu.containerId, message));
        player.displayClientMessage(Component.literal(message), true);
    }

    public static String transfer(ServerPlayer player, Destination requested, int menuId, int mode) {
        return transfer(player, requested, menuId, mode, -1);
    }

    private static String transfer(ServerPlayer player, Destination requested, int menuId, int mode, int sourceSlot) {
        boolean automatic=mode==3;
        if(automatic)mode=1;
        if (mode < 0 || mode > 2) return "Unknown transport action.";
        boolean nearby = mode == 0;
        if (player.containerMenu.containerId != menuId || !supportedMenu(player)) return "The source screen changed or the cursor is occupied. Reopen Treasure Transport.";
        if (!beginTransfer(player)) return "Please wait before transporting again.";
        if (options(player).stream().noneMatch(d -> d.slot == requested.slot && d.bag.equals(requested.bag) && d.x == requested.x && d.z == requested.z))
            return "Destination is no longer available. Carry the current bag and select an unlocked Treasure Room.";
        var record = BagWorldDataManager.get().getRecord(requested.bag);
        ServerLevel level = player.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, record.getDimensionId()));
        Container source = mode == 1 ? source(player) : null;
        var moddedSource = mode == 1 && source == null ? SophisticatedStorageAccess.source(player) : null;
        if (mode == 1 && source == null && moddedSource == null) return "Open a supported storage container first.";
        Slot selected = null;
        int vanillaIndex = -1;
        if (sourceSlot >= 0) {
            if (sourceSlot >= player.containerMenu.slots.size()) return "Select a storage slot.";
            selected = player.containerMenu.getSlot(sourceSlot);
            if (moddedSource != null) {
                if (!moddedSource.slots().contains(selected)) return "Select a slot you can take items from.";
            } else {
                vanillaIndex = sourceIndex(source, selected);
                if (vanillaIndex < 0 || !selected.mayPickup(player)) return "Select a slot you can take items from.";
            }
            if (!selected.hasItem()) return "The selected slot is empty.";
        }
        List<Destination> route=automatic?options(player).stream().filter(d->d.bag().equals(requested.bag())).toList():List.of(requested);
        if (moddedSource != null) {
            if (moddedSource.slots().isEmpty()) return SophisticatedStorageAccess.emptySourceMessage(moddedSource);
            if (BULK_TRANSFERS.containsKey(player.getUUID())) return "A treasure transfer is already running.";
            var job = new BulkJob(player.containerMenu, moddedSource, requested, automatic, selected);
            // A selected slot or small barrel can complete within a single batch.
            // Run it before the player can close or switch the container screen.
            if (job.slots.size() <= BULK_SLOTS_PER_TICK) return runBulkBatch(player, job);
            BULK_TRANSFERS.put(player.getUUID(), job);
            return "Bulk transfer started. Keep the storage screen open.";
        }
        var targetRooms = targetRooms(player, level, route, source, null);
        long moved = 0, remaining = 0;
        if (nearby || mode == 2) {
            BlockPos center = player.blockPosition();
            int vertical = BagConfigFiles.VERTICAL_RANGE.get();
            int radius = BagConfigFiles.HORIZONTAL_RANGE.get();
            AABB bounds = new AABB(center.getX()-radius, center.getY()-vertical, center.getZ()-radius, center.getX()+radius+1, center.getY()+vertical+1, center.getZ()+radius+1);
            if (nearby) {
                List<ItemEntity> items = player.serverLevel().getEntitiesOfClass(ItemEntity.class,bounds, item -> item.isAlive());
                if (items.size() > 512) return "Too many nearby dropped stacks (limit 512). Move some items and retry; nothing was moved.";
                for (ItemEntity item : items) {
                    if (Math.abs(item.blockPosition().getX()-center.getX())>radius
                        || Math.abs(item.blockPosition().getZ()-center.getZ())>radius
                        || Math.abs(item.blockPosition().getY()-center.getY())>vertical
                        || !player.serverLevel().hasChunkAt(item.blockPosition()) || item.hasPickUpDelay()
                        || (item.getTarget() != null && !item.getTarget().equals(player.getUUID()))) continue;
                    var permission = new net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent.Pre(player,item);
                    NeoForge.EVENT_BUS.post(permission);
                    if (permission.canPickup() == net.neoforged.neoforge.common.util.TriState.FALSE || !item.isAlive()) continue;
                    SimpleContainer holder = new SimpleContainer(item.getItem().copy());
                    moved += TreasureTransfer.moveLazyInRoomOrder(holder,0,targetRooms);
                    ItemStack left = holder.getItem(0);
                    remaining += left.getCount();
                    if (left.isEmpty()) item.discard(); else item.setItem(left);
                }
            } else {
                var stands = player.serverLevel().getEntitiesOfClass(ArmorStand.class, bounds,
                        stand -> stand.getClass() == ArmorStand.class && stand.isAlive()
                                && !stand.isMarker() && !stand.isInvisible()
                                && Math.abs(stand.blockPosition().getX() - center.getX()) <= radius
                                && Math.abs(stand.blockPosition().getZ() - center.getZ()) <= radius
                                && Math.abs(stand.blockPosition().getY() - center.getY()) <= vertical);
                if (stands.size() > 512) return "Too many nearby armor stands (limit 512). Nothing was moved.";
                for (var stand : stands) {
                    var permission = new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteractSpecific(
                            player, net.minecraft.world.InteractionHand.MAIN_HAND, stand, net.minecraft.world.phys.Vec3.ZERO);
                    NeoForge.EVENT_BUS.post(permission);
                    if (permission.isCanceled() || !stand.isAlive()) continue;
                    var tag = stand.saveWithoutId(new net.minecraft.nbt.CompoundTag());
                    int disabled = tag.getInt("DisabledSlots");
                    for (var slot : new net.minecraft.world.entity.EquipmentSlot[]{
                        net.minecraft.world.entity.EquipmentSlot.HEAD,net.minecraft.world.entity.EquipmentSlot.CHEST,
                        net.minecraft.world.entity.EquipmentSlot.LEGS,net.minecraft.world.entity.EquipmentSlot.FEET,
                        net.minecraft.world.entity.EquipmentSlot.MAINHAND,net.minecraft.world.entity.EquipmentSlot.OFFHAND}) {
                        ItemStack original = stand.getItemBySlot(slot).copy();
                        if ((disabled & (1 << slot.getFilterFlag() | 1 << (slot.getFilterFlag()+8))) != 0
                            || (slot.getType() == net.minecraft.world.entity.EquipmentSlot.Type.HAND && !stand.isShowArms())) {
                            remaining += original.getCount(); continue;
                        }
                        SimpleContainer holder = new SimpleContainer(original);
                        moved += TreasureTransfer.moveLazyInRoomOrder(holder,0,targetRooms);
                        remaining += holder.getItem(0).getCount();
                        stand.setItemSlot(slot,holder.getItem(0));
                    }
                }
            }
        } else {
            int first = vanillaIndex < 0 ? 0 : vanillaIndex;
            int end = vanillaIndex < 0 ? source.getContainerSize() : vanillaIndex + 1;
            for (int slot = first; slot < end; slot++) {
                moved += TreasureTransfer.moveLazyInRoomOrder(source,slot,targetRooms);
                remaining += source.getItem(slot).getCount();
            }
            player.containerMenu.broadcastChanges();
        }
        return "Moved " + moved + " items. Remaining: " + remaining + ". "
            + (remaining > 0 ? "Storage is full, rejects an item, or equipment is locked. Remainders stay at the source." : "All eligible items fit.")
            + (nearby ? " Pickup-delayed and other players' reserved drops are skipped." : "");
    }
}
