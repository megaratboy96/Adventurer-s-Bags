package com.adventurersbag.menu;

import com.adventurersbag.data.BagExtrasData;
import com.adventurersbag.data.BagRecord;
import com.adventurersbag.data.BagWorldData;
import com.adventurersbag.data.BagWorldDataManager;
import com.adventurersbag.dimension.BagDimensions;
import com.adventurersbag.dimension.BagInteriorData;
import com.adventurersbag.entity.BagMaker;
import com.adventurersbag.item.BagItem;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.UUID;

public final class BagMakerMenu extends AbstractContainerMenu {
    public static final int BUY = 0, PLAN = 3, EXPAND_STORAGE = 4, SELL = 5, CONFIRM_SELL = 6;
    private boolean saleArmed;
    public static final int EXPORT = 7, IMPORT = 9, IMPORT_ANYWAY = 10, IMPORT_REPLACE_TAPES = 15, IMPORT_ANYWAY_REPLACE_TAPES = 16;
    private java.nio.file.Path reviewedBackup;
    private java.nio.file.Path download, upload;
    private long uploadSize, uploadOffset, downloadOffset;

    @Override public void removed(Player player) {
        super.removed(player);
        discardUpload();
        deleteTemporary(download);
    }

    private static void deleteTemporary(java.nio.file.Path file) {
        if (file == null) return;
        try { java.nio.file.Files.deleteIfExists(file); }
        catch (java.io.IOException failure) {
            com.adventurersbag.AdventurersBagMod.LOGGER.debug("Could not remove backup transfer file", failure);
        }
    }

    private void discardUpload() {
        deleteTemporary(upload);
        upload = null;
        reviewedBackup = null;
    }

    private void backupReply(ServerPlayer player, int operation, String name, long size, long offset, byte[] bytes) {
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                new com.adventurersbag.network.BagBackupPackets.Frame(containerId, operation, name, size, offset, bytes));
    }

    public void backupFrame(ServerPlayer player, com.adventurersbag.network.BagBackupPackets.Frame frame) {
        var files = java.nio.file.StandardOpenOption.APPEND;
        var empty = new byte[0];
        try {
            if (frame.operation() == 1 && download != null && frame.offset() == downloadOffset) {
                long size = java.nio.file.Files.size(download);
                byte[] bytes;
                try (var input = new java.io.RandomAccessFile(download.toFile(), "r")) {
                    input.seek(downloadOffset);
                    bytes = new byte[(int) Math.min(com.adventurersbag.network.BagBackupPackets.PART, size - downloadOffset)];
                    input.readFully(bytes);
                }
                backupReply(player, -2, "", size, downloadOffset, bytes);
                downloadOffset += bytes.length;
                if (downloadOffset == size) { deleteTemporary(download); download = null; }
            } else if (player.hasPermissions(2) && frame.operation() == 2) {
                if (frame.size() <= 0 || frame.size() > com.adventurersbag.network.BagBackupPackets.LIMIT)
                    throw new java.io.IOException("Backup exceeds the 512 MiB transfer limit.");
                discardUpload();
                upload = java.nio.file.Files.createTempFile("ab-import-", ".zip");
                uploadSize = frame.size();
                uploadOffset = 0;
                backupReply(player, -3, "", uploadSize, uploadOffset, empty);
            } else if (player.hasPermissions(2) && frame.operation() == 3 && upload != null && reviewedBackup == null) {
                if (frame.offset() != uploadOffset || frame.bytes().length == 0
                        || frame.bytes().length > uploadSize - uploadOffset) throw new java.io.IOException("Unexpected backup chunk.");
                java.nio.file.Files.write(upload, frame.bytes(), files);
                uploadOffset += frame.bytes().length;
                if (uploadOffset < uploadSize) backupReply(player, -3, "", uploadSize, uploadOffset, empty);
                else {
                    try (var zip = new java.util.zip.ZipFile(upload.toFile())) {
                        var meta = com.adventurersbag.backup.BagBackup.metadata(zip);
                        var missing = com.adventurersbag.backup.BagBackup.missingMods(player.getServer(), zip, meta);
                        var extras = meta.getCompound("Extras").getList("Bags", net.minecraft.nbt.Tag.TAG_COMPOUND);
                        String name = extras.isEmpty() ? "" : extras.getCompound(0).getString("Name");
                        reviewedBackup = upload;
                        error(player, "Import review: " + (name.isBlank() ? "Bag" : name)
                                + (com.adventurersbag.backup.BagBackup.restorePriceLabel(player.getServer(), meta))
                                + com.adventurersbag.backup.BagBackup.tapeBackupWarning(meta)
                                + "\nNew owner: you." + (missing.isEmpty() ? ""
                                : "\nMissing mods: " + String.join(", ", missing)));
                    }
                }
            }
        } catch (java.io.IOException | RuntimeException failure) {
            discardUpload();
            deleteTemporary(download);
            download = null;
            error(player, "Backup transfer failed: " + failure.getMessage());
        }
    }


    private final BagMaker maker;
    private UUID selectedBag;
    private boolean inventoryVisible = true;
    private int selectedBagSlot = -1;

    public void setInventoryVisible(boolean visible) { inventoryVisible = visible; }
    public boolean saleRefundAvailable() { return data.get(7) > 0; }
    public BagShopPrices.Price saleRefundPrice() {
        var items = net.minecraft.core.registries.BuiltInRegistries.ITEM;
        return new BagShopPrices.Price(items.getKey(items.byId(data.get(8))), data.get(7));
    }

    private void syncRefund(ServerPlayer player) {
        var refunds = com.adventurersbag.data.BagRefundData.get(player.getServer());
        var price = refunds.refundPrice(selectedBag);
        var items = net.minecraft.core.registries.BuiltInRegistries.ITEM;
        var item = price.icon();
        data.set(7, refunds.canRefund(selectedBag) && !item.isEmpty() ? price.count() : 0);
        data.set(8, items.getId(item.getItem()));
    }

    public boolean selectedBagPresent() { return selectedBagSlot >= 0; }
    public int selectedBagSlot() { return selectedBagSlot; }
    private final SimpleContainerData data = new SimpleContainerData(9);

    public BagMakerMenu(int id, Inventory inventory) {
        this(id, inventory, null, null, 0, 0);
    }

    private BagMakerMenu(int id, Inventory inventory, BagMaker maker, UUID selectedBag, int index, int count) {
        super(AdventurersBagMenus.BAG_MAKER.get(), id);
        this.maker = maker;
        this.selectedBag = selectedBag;
        data.set(4, inventory.player.hasPermissions(2) ? 1 : 0);
        if (inventory.player instanceof ServerPlayer player && BagWorldDataManager.get().nextGift(player.getUUID()) != null) data.set(5, 1);
        if (inventory.player instanceof ServerPlayer && com.adventurersbag.config.BagConfigFiles.OWNER_BACKUP_EXPORT.get()) data.set(6, 1);
        data.set(0, index);
        data.set(1, count);
        if (selectedBag != null && inventory.player instanceof ServerPlayer player) {
            var level = levelFor(player, BagWorldDataManager.get().getRecord(selectedBag));
            if (level != null && BagInteriorData.get(level).setupPending()) data.set(2, 1);
            syncRefund(player);
        }
        if (selectedBag != null && BagWorldDataManager.get().hasExpandedStorage(selectedBag)) data.set(3, 1);
        addDataSlots(data);
        addDataSlot(new DataSlot() {
            @Override public int get() {
                return inventory.player instanceof ServerPlayer ? selectedBagIndex(inventory) + 1
                        : selectedBagSlot + 1;
            }

            @Override public void set(int value) { selectedBagSlot = value - 1; }
        });
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addInventorySlot(inventory, row * 9 + col + 9, 108 + col * 18, 84 + row * 18);
            }
        }
        for (int col = 0; col < 9; col++) addInventorySlot(inventory, col, 108 + col * 18, 142);
    }

    private void addInventorySlot(Inventory inventory, int index, int x, int y) {
        addSlot(new Slot(inventory, index, x, y) {
            @Override public boolean isActive() { return inventoryVisible; }
        });
    }

    private int selectedBagIndex(Inventory inventory) {
        if (selectedBag == null) return -1;
        var database = BagWorldDataManager.get();
        for (int i = 0; i < inventory.items.size(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (selectedBag.equals(BagItem.getBagId(stack)) && BagItem.isCurrent(stack, database)) return i;
        }
        return -1;
    }

    public boolean canExport() { return operatorTools() || data.get(6) != 0; }
    public boolean operatorTools() { return data.get(4) != 0; }
    public boolean claimAvailable() { return data.get(5) != 0; }
    public int index() { return data.get(0); }
    public int bagCount() { return data.get(1); }
    public boolean expandedStorage() { return data.get(3) == 1; }
    public boolean setupPending() { return data.get(2) == 1; }

    public static final int SELECT_BAG = 100;
    private static final String LAST_SHOP_BAG = "adventurersbag:last_shop_bag";

    public static void open(ServerPlayer player, BagMaker maker, int requestedIndex) {
        var bags = BagWorldDataManager.get().getRecordsForOwner(player.getUUID());
        if (requestedIndex < 0 && player.getPersistentData().hasUUID(LAST_SHOP_BAG)) {
            UUID previous = player.getPersistentData().getUUID(LAST_SHOP_BAG);
            for (int i = 0; i < bags.size(); i++)
                if (bags.get(i).getBagId().equals(previous)) requestedIndex = i;
        }
        int index = bags.isEmpty() ? 0 : Math.max(0, requestedIndex) % bags.size();
        UUID bag = bags.isEmpty() ? null : bags.get(index).getBagId();
        var extras = BagExtrasData.forServer(player.getServer());
        bags.forEach(record -> extras.bagNumber(record.getBagId()));
        Component title = Component.literal(bag == null ? "Bag Maker" : extras.displayName(bag));
        // A close-screen packet would briefly return to gameplay and grab the mouse.
        if (player.containerMenu instanceof BagMakerMenu) player.doCloseContainer();
        player.openMenu(new SimpleMenuProvider((id, inv, viewer) ->
                new BagMakerMenu(id, inv, maker, bag, index, bags.size()), title));
        if (player.containerMenu instanceof BagMakerMenu menu) {
            if (bag != null) player.getPersistentData().putUUID(LAST_SHOP_BAG, bag);
            var entries = bags.stream().map(record -> {
                var id = record.getBagId();
                var roomLevel = levelFor(player, record);
                int rooms = roomLevel == null ? -1 : BagInteriorData.get(roomLevel).setupPending()
                        ? BagInteriorData.get(roomLevel).choices().size()
                        : com.adventurersbag.dimension.BagUnlockedChunksData.forLevel(roomLevel).count();
                return new com.adventurersbag.network.BagUiPackets.ShopBag(extras.displayName(id), extras.bagColor(id), rooms, roomLevel != null && BagInteriorData.get(roomLevel).setupPending());
            }).toList();
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                    new com.adventurersbag.network.BagUiPackets.ShopBags(menu.containerId, entries));
        }

    }

    public static ServerLevel levelFor(ServerPlayer player, BagRecord record) {
        return record == null || record.getDimensionId() == null ? null
                : player.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, record.getDimensionId()));
    }

    public boolean isFor(BagMaker bagMaker) { return maker == bagMaker; }

    @Override public boolean stillValid(Player player) {
        return maker == null || (maker.isAlive() && maker.level() == player.level()
                && player.distanceToSqr(maker) <= 64 && !player.isSpectator());
    }

    @Override public ItemStack quickMoveStack(Player player, int index) {
        if (!inventoryVisible || !stillValid(player) || index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        ItemStack stack = slot.getItem();
        if (stack.isEmpty() || !slot.mayPickup(player)) return ItemStack.EMPTY;
        ItemStack original = stack.copy();
        if (!moveItemStackTo(stack, index < 27 ? 27 : 0, index < 27 ? 36 : 27, false)) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.set(ItemStack.EMPTY);
        else slot.setChanged();
        slot.onTake(player, stack);
        return original;
    }

    @Override public boolean clickMenuButton(Player viewer, int action) {
        if (!(viewer instanceof ServerPlayer player) || maker == null || !stillValid(player)) return false;
        if (action >= DIAGNOSE && action <= RESCAN_ME) return helpAction(player, action);
        if (action == EXPORT || action == IMPORT || action == IMPORT_ANYWAY
                || action == IMPORT_REPLACE_TAPES || action == IMPORT_ANYWAY_REPLACE_TAPES) {
            saleArmed = false;
            return backupAction(player, action);
        }
        if (action >= SELECT_BAG && action - SELECT_BAG < bagCount()) {
            var bags = BagWorldDataManager.get().getRecordsForOwner(player.getUUID());
            int index = action - SELECT_BAG;
            if (index >= bags.size()) return false;
            var record = bags.get(index);
            selectedBag = record.getBagId();
            saleArmed = false;
            discardUpload();
            player.getPersistentData().putUUID(LAST_SHOP_BAG, selectedBag);
            var level = levelFor(player, record);
            data.set(0, index);
            syncRefund(player);
            data.set(2, level != null && BagInteriorData.get(level).setupPending() ? 1 : 0);
            data.set(3, BagWorldDataManager.get().hasExpandedStorage(selectedBag) ? 1 : 0);
            broadcastChanges();
            return true;
        }
        reviewedBackup = null;
        if (action == CONFIRM_SELL && saleArmed) {
            saleArmed = false;
            return sell(player);
        }
        if (action == SELL) {
            saleArmed = true;
            return error(player, "Sale review: " + (saleRefundAvailable() ? saleRefundPrice().label() + " refund." : "No refund."));
        }
        saleArmed = false;
        if (action == BUY) return buy(player);
        if (action == EXPAND_STORAGE) return expandStorage(player);
        if (action != PLAN || selectedBag == null) return false;
        var bag = BagWorldDataManager.get().getRecord(selectedBag);
        if (bag == null || BagWorldDataManager.get().access(selectedBag, player.getUUID())
                != com.adventurersbag.data.BagWorldData.Access.OWNER) return false;
        if (bag.getDimensionId() == null && !BagDimensions.assignNew(player.getServer(), selectedBag))
            return error(player, "Could not load this bag's rooms.");
        var level = levelFor(player, BagWorldDataManager.get().getRecord(selectedBag));
        if (level == null) return error(player, "Could not load this bag's rooms.");
        return BagExpansionPlannerMenu.openShopPlanner(player, level, maker);
    }

    public static final int DIAGNOSE = 11, RECOVER_BAG = 12, RETRY_DIMENSION = 13, RESCAN_ME = 14;

    private boolean helpAction(ServerPlayer player, int action) {
        var db = BagWorldDataManager.get();
        if (selectedBag != null && db.recipient(selectedBag) != null) {
            var gift = db.getRecord(selectedBag);
            if (gift != null && gift.getOwnerId().equals(player.getUUID()))
                return error(player, "This bag is a pending gift. Go to My Bags → Give Bag → Cancel Gift to get it back.");
        }
        if (selectedBag == null || db.access(selectedBag, player.getUUID())
                != com.adventurersbag.data.BagWorldData.Access.OWNER)
            return error(player, "Select a bag you own. Gifts must be claimed first.");
        var record = db.getRecord(selectedBag);
        var extras = BagExtrasData.forServer(player.getServer());
        if (action == RECOVER_BAG) {
            int slot = player.getInventory().getFreeSlot();
            if (slot < 0) return error(player, "Make room in your inventory for the replacement bag.");
            if (!db.recoverBag(selectedBag, System.currentTimeMillis()))
                return error(player, "This bag cannot be recovered right now.");
            var stack = BagItem.create(db.getRecord(selectedBag));
            com.adventurersbag.network.BagUiPackets.namePhysicalBag(stack, selectedBag, extras.bagName(selectedBag));
            int color = extras.bagColor(selectedBag);
            if (color >= 0) stack.set(net.minecraft.core.component.DataComponents.DYED_COLOR,
                    new net.minecraft.world.item.component.DyedItemColor(color, true));
            player.getInventory().setItem(slot, stack);
            player.getInventory().setChanged();
            com.adventurersbag.AdventurersBagMod.LOGGER.info(
                    "Owner {} recovered bag {}", player.getUUID(), selectedBag);
            return error(player, "Replacement bag delivered. Older copies are invalid.");
        }
        var dimension = record.getDimensionId();
        if (action == RETRY_DIMENSION && dimension != null)
            BagDimensions.ensureLoaded(player.getServer(), dimension);
        var level = levelFor(player, record);
        String storage = "";
        if (com.adventurersbag.compat.MeService.installed() && level != null) {
            var tags = com.adventurersbag.rooms.BagRoomTags.get(level);
            if (!tags.ae2Purchased()) storage = "This bag has no ME room.";
            else if (action == RESCAN_ME) storage = com.adventurersbag.compat.MeService.rescan(player, selectedBag)
                    ? "ME network connected." : "No active ME network found. Check the interface, power, and channels.";
            else storage = com.adventurersbag.compat.MeLinks.get(level).endpoint() == null
                    ? "No ME interface found yet. Try Rescan ME Interface." : "ME interface found. Rescan if the network is offline.";
        }
        String setup = level == null ? "The bag’s rooms are unavailable. Try Retry Loading."
                : BagInteriorData.get(level).setupPending() ? "Finish choosing starter rooms under Trades → Room Upgrades." : "Your bag’s rooms are ready.";
        return error(player, setup + (storage.isEmpty() ? "" : "\n" + storage) + "\nBag " + selectedBag
                + "\nDimension " + (dimension == null ? "unassigned" : dimension)
                + (level == null && dimension != null ? " (unloaded)" : ""));
    }

    private boolean backupAction(ServerPlayer player, int action) {
        try {
            if (action == EXPORT) {
                if (!canExport()) return error(player, "Backup exports require operator permissions on this server.");
                if (download != null) return error(player, "A download is already in progress.");
                discardUpload();
                download = com.adventurersbag.backup.BagBackup.exportBag(player, selectedBag);
                downloadOffset = 0;
                long size = java.nio.file.Files.size(download);
                if (size > com.adventurersbag.network.BagBackupPackets.LIMIT) {
                    deleteTemporary(download);
                    download = null;
                    return error(player, "Backup exceeds the 512 MiB transfer limit.");
                }
                backupReply(player, -1, download.getFileName().toString(), size, 0, new byte[0]);
                return true;
            }
            if (!player.hasPermissions(2)) return false;
            var backup = reviewedBackup;
            reviewedBackup = null;
            if (backup == null) return error(player, "Review a backup first.");
            UUID imported = com.adventurersbag.backup.BagBackup.importBag(player, backup,
                    action == IMPORT_ANYWAY || action == IMPORT_ANYWAY_REPLACE_TAPES,
                    action == IMPORT_REPLACE_TAPES || action == IMPORT_ANYWAY_REPLACE_TAPES);
            discardUpload();
            player.getPersistentData().putUUID(LAST_SHOP_BAG, imported);
            open(player, maker, -1);
            String name = BagExtrasData.forServer(player.getServer()).displayName(imported);
            com.adventurersbag.network.BagUiPackets.sendTransferStatus(player, name + " restored to your inventory.");
            return true;
        } catch (java.io.IOException | RuntimeException failure) {
            com.adventurersbag.AdventurersBagMod.LOGGER.debug("Bag Maker backup action {} failed", action, failure);
            discardUpload();
            return error(player, "Backup operation failed: " + failure.getMessage());
        }
    }

    public void refresh(ServerPlayer player) { open(player, maker, index()); }

    public UUID selectedBag() { return selectedBag; }

    public String give(ServerPlayer player, UUID recipient) {
        var data = BagWorldDataManager.get();
        if (selectedBag == null || recipient == null || recipient.equals(player.getUUID()))
            return "Choose another valid player.";
        if (data.access(selectedBag, player.getUUID()) != com.adventurersbag.data.BagWorldData.Access.OWNER)
            return "Only the owner can give this bag.";
        if (data.hasNestedBags(selectedBag)) return "Take nested bags out of storage before gifting this bag.";
        var stack = player.getInventory().items.stream().filter(item -> selectedBag.equals(BagItem.getBagId(item))
                && BagItem.isCurrent(item, data)).findFirst().orElse(ItemStack.EMPTY);
        if (stack.isEmpty()) return "Bring the bag in your main inventory.";
        if (!data.beginGift(selectedBag, player.getUUID(), recipient)) return "The Bag Maker could not hold this bag.";
        stack.shrink(1);
        player.getInventory().setChanged();
        player.inventoryMenu.broadcastFullState();
        return "Bag held for its recipient.";
    }

    public String collect(ServerPlayer player, boolean claim) {
        var data = BagWorldDataManager.get();
        UUID bag = claim ? data.nextGift(player.getUUID()) : selectedBag;
        if (claim && bag != null && !data.canAcquireBag(player.getUUID())) return BagWorldData.bagLimitMessage();
        int slot = player.getInventory().getFreeSlot();
        if (slot < 0) return "Make room in your inventory first.";
        var record = data.finishGift(bag, player.getUUID(), claim);
        if (record == null) return "No bag is available to collect.";
        var item = BagItem.create(record);
        int dye = BagExtrasData.forServer(player.getServer()).bagColor(bag);
        if (dye >= 0) item.set(net.minecraft.core.component.DataComponents.DYED_COLOR,
                new net.minecraft.world.item.component.DyedItemColor(dye, true));
        String name = BagExtrasData.forServer(player.getServer()).bagName(bag);
        if (!name.isBlank()) item.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal(name));
        player.getInventory().setItem(slot, item);
        player.getInventory().setChanged();
        player.inventoryMenu.broadcastFullState();
        return claim ? "Bag claimed." : "Gift canceled. Bag returned.";
    }

    private boolean expandStorage(ServerPlayer player) {
        var database = BagWorldDataManager.get();
        if (selectedBag == null || database.access(selectedBag, player.getUUID())
                != com.adventurersbag.data.BagWorldData.Access.OWNER) return false;
        if (database.hasExpandedStorage(selectedBag)) return error(player, "Expanded Storage is already purchased.");
        var prices = BagShopPrices.expandedStoragePrices();
        if (!BagShopPrices.canPayAtShop(player, prices))
            return error(player, BagShopPrices.insufficientFunds(player, prices));
        if (!database.expandStorage(selectedBag, player.getUUID())) return false;
        BagShopPrices.payAtShop(player, prices);
        data.set(3, 1);
        broadcastChanges();
        com.adventurersbag.network.BagUiPackets.sendTransferStatus(player, "Expanded Storage purchased.");
        return true;
    }

    private boolean sell(ServerPlayer player) {
        var database = BagWorldDataManager.get();
        if (selectedBag == null || database.access(selectedBag, player.getUUID())
                != com.adventurersbag.data.BagWorldData.Access.OWNER)
            return error(player, "Select a bag you own.");
        var inventory = player.getInventory();
        int slot = selectedBagIndex(inventory);
        if (slot < 0) return error(player, "Bring the selected bag in your inventory to sell it.");
        var server = player.getServer();
        var dimension = database.getRecord(selectedBag).getDimensionId();
        if (dimension != null) {
            if (!dimension.equals(BagDimensions.idFor(selectedBag)))
                return error(player, "The bag's dimension could not be safely identified.");
            var level = levelFor(player, database.getRecord(selectedBag));
            if (level == null || !level.players().isEmpty())
                return error(player, "The bag's dimension must be loaded and everyone must leave before selling.");
            var registry = dev.galacticraft.dynamicdimensions.api.DynamicDimensionRegistry.from(server);
            if (!registry.deleteDynamicDimension(dimension, null))
                return error(player, "The bag's dimension could not be deleted.");
        }
        database.removeBag(selectedBag);
        BagExtrasData.forServer(server).removeBag(selectedBag);
        com.adventurersbag.crafting.BagCraftingData.get(server).removeBag(selectedBag);
        var refunds = com.adventurersbag.data.BagRefundData.get(server);
        var price = refunds.refundPrice(selectedBag);
        boolean refund = refunds.sold(selectedBag);
        var payment = price.icon();
        inventory.setItem(slot, ItemStack.EMPTY);
        if (refund && !payment.isEmpty()) {
            int remaining = price.count();
            while (remaining > 0) {
                int count = Math.min(remaining, payment.getMaxStackSize());
                var stack = payment.copyWithCount(count);
                if (!inventory.add(stack)) player.drop(stack, false);
                remaining -= count;
            }
        }
        inventory.setChanged();
        player.inventoryMenu.broadcastFullState();
        open(player, maker, index());
        com.adventurersbag.network.BagUiPackets.sendTransferStatus(player, refund && !payment.isEmpty() ? "Bag sold for " + price.label() + "." : "Bag removed.");
        return true;
    }

    private boolean buy(ServerPlayer player) {
        if (!BagWorldDataManager.get().canAcquireBag(player.getUUID())) return error(player, BagWorldData.bagLimitMessage());
        var price = BagShopPrices.bagPrice();
        if (!BagShopPrices.canPayAtShop(player, java.util.List.of(price))) return error(player, BagShopPrices.insufficientFunds(player, java.util.List.of(price)));
        int slot = player.getInventory().getFreeSlot();
        if (slot < 0) return error(player, "Make room in your inventory for the bag.");
        var record = BagItem.createStarterBag(player);
        if (record == null) return error(player, "Could not create the bag's rooms.");
        var level = levelFor(player, record);
        BagShopPrices.payAtShop(player, java.util.List.of(price));
        var refunds = com.adventurersbag.data.BagRefundData.get(player.getServer());
        if (player.isCreative() || price.count() == 0) refunds.issuedForFree(record.getBagId());
        else refunds.purchased(record.getBagId(), price);
        player.getInventory().setItem(slot, BagItem.create(record));
        broadcastChanges();
        return BagExpansionPlannerMenu.openShopPlanner(player, level, maker);
    }

    private static boolean error(ServerPlayer player, String text) {
        com.adventurersbag.network.BagUiPackets.sendError(player, text);
        return false;
    }
}
