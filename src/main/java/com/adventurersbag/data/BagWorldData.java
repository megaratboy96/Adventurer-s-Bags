package com.adventurersbag.data;

import com.mojang.logging.LogUtils;
import com.adventurersbag.item.BagItem;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.common.IOUtilities;
import org.slf4j.Logger;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * World-wide persistent database of all Adventurer's Bags.
 *
 * This data is stored in the Overworld's SavedData storage. It is
 * intentionally independent of individual pocket dimensions.
 *
 * Bag records are keyed by their permanent bag UUID.
 */
public final class BagWorldData extends SavedData {

    private static final Logger LOGGER = LogUtils.getLogger();

    public static final String STORAGE_ID = "adventurers_bag";

    private static final int DATA_VERSION = 1;

    private static final String TAG_DATA_VERSION = "DataVersion";
    private static final String TAG_RECORDS = "Records";

    public static final Factory<BagWorldData> FACTORY =
            new Factory<>(
                    BagWorldData::new,
                    BagWorldData::load
            );

    public enum Access { NONE, VIEW, BUILD, OWNER }

    private final Map<UUID, Map<UUID, Access>> guests = new LinkedHashMap<>();
    private final Map<UUID, UUID> gifts = new LinkedHashMap<>();

    private final java.util.Set<UUID> shopDisplays = new java.util.HashSet<>();

    public boolean isShopDisplay(UUID bag) {
        return shopDisplays.contains(bag);
    }

    public boolean registerShopDisplay(BagRecord record) {
        if (!registerRecord(record)) return false;
        shopDisplays.add(record.getBagId());
        return true;
    }

    public Access access(UUID bag, UUID player) {
        var record = records.get(bag);
        if (record == null || gifts.containsKey(bag)) return Access.NONE;
        if (record.getOwnerId().equals(player)) return Access.OWNER;
        if (isShopDisplay(bag)) return Access.VIEW;
        return guests.getOrDefault(bag, Map.of()).getOrDefault(player, Access.NONE);
    }

    public Map<UUID, Access> guests(UUID bag) { return Map.copyOf(guests.getOrDefault(bag, Map.of())); }
    public UUID recipient(UUID bag) { return gifts.get(bag); }
    public UUID nextGift(UUID player) {
        return gifts.entrySet().stream().filter(entry -> entry.getValue().equals(player))
                .map(Map.Entry::getKey).findFirst().orElse(null);
    }

    public boolean setGuest(UUID bag, UUID owner, UUID player, Access access) {
        if (access(bag, owner) != Access.OWNER || owner.equals(player) || access == Access.OWNER) return false;
        var entries = guests.computeIfAbsent(bag, key -> new LinkedHashMap<>());
        if (access == Access.NONE) entries.remove(player);
        else {
            if (entries.size() >= 64 && !entries.containsKey(player)) return false;
            entries.put(player, access);
        }
        if (entries.isEmpty()) guests.remove(bag);
        setDirty();
        return true;
    }

    public boolean beginGift(UUID bag, UUID owner, UUID recipient) {
        if (access(bag, owner) != Access.OWNER || owner.equals(recipient)
                || hasNestedBags(bag) || storedInBag(bag)
                || records.get(bag).getRecoveryGeneration() == Integer.MAX_VALUE) return false;
        if (!recoverBag(bag, System.currentTimeMillis())) return false;
        gifts.put(bag, recipient);
        setDirty();
        return true;
    }

    public BagRecord finishGift(UUID bag, UUID player, boolean claim) {
        var record = records.get(bag);
        UUID recipient = gifts.get(bag);
        if (record == null || recipient == null) return null;
        if (claim) {
            if (!recipient.equals(player)) return null;
            gifts.remove(bag);
            if (!transferOwnership(bag, player)) {
                gifts.put(bag, recipient);
                return null;
            }
        } else {
            if (!record.getOwnerId().equals(player)) return null;
            gifts.remove(bag);
        }
        setDirty();
        return records.get(bag);
    }

    private final Map<UUID, BagRecord> records = new LinkedHashMap<>();

    /**
     * Creates a new, empty bag database.
     */
    public BagWorldData() {
    }

    /**
     * Returns the record for a bag UUID, or null if it does not exist.
     */
    public BagRecord getRecord(UUID bagId) {
        Objects.requireNonNull(bagId, "bagId");
        return records.get(bagId);
    }

    /**
     * Returns a read-only snapshot of the database's record map.
     */
    public Map<UUID, BagRecord> getRecords() {
        return Collections.unmodifiableMap(
                new LinkedHashMap<>(records)
        );
    }

    /**
     * Registers a new bag record.
     *
     * A bag UUID can only be registered once.
     *
     * @return true if the record was registered
     */
    public boolean registerBag(BagRecord record) {
        return canAcquireBag(record.getOwnerId()) && registerRecord(record);
    }

    public boolean canAcquireBag(UUID player) {
        int remaining = com.adventurersbag.config.BagConfigFiles.maxBagsPerPlayer();
        for (var record : records.values()) {
            if (record.getOwnerId().equals(player) && !isShopDisplay(record.getBagId()) && --remaining == 0) {
                return false;
            }
        }
        return true;
    }

    public static String bagLimitMessage() {
        return "You have reached the ownership limit of "
                + com.adventurersbag.config.BagConfigFiles.maxBagsPerPlayer() + " bags.";
    }

    private boolean registerRecord(BagRecord record) {
        Objects.requireNonNull(record, "record");

        UUID bagId = record.getBagId();

        if (records.containsKey(bagId) || record.getInventory().anyItemMatches(BagWorldData::containsBagItem)) {
            return false;
        }
        if (record.getDimensionId() != null
                && getRecordByDimension(record.getDimensionId()) != null) {
            return false;
        }

        records.put(bagId, record);
        setDirty();

        return true;
    }

    /**
     * Removes a bag record from the database.
     *
     * @return true if a record was removed
     */
    public boolean removeBag(UUID bagId) {
        Objects.requireNonNull(bagId, "bagId");

        if (records.remove(bagId) == null) return false;
        guests.remove(bagId);
        gifts.remove(bagId);
        shopDisplays.remove(bagId);

        setDirty();

        return true;
    }

    /**
     * Transfers ownership without changing the bag's permanent identity,
     * pocket dimension, or logical inventory.
     *
     * @return true if ownership was changed
     */
    public boolean transferOwnership(UUID bagId, UUID newOwnerId) {
        Objects.requireNonNull(bagId, "bagId");
        Objects.requireNonNull(newOwnerId, "newOwnerId");

        BagRecord existing = records.get(bagId);

        if (existing == null || gifts.containsKey(bagId)
                || existing.getOwnerId().equals(newOwnerId)
                || (!isShopDisplay(bagId) && !canAcquireBag(newOwnerId))) {
            return false;
        }

        BagRecord replacement = new BagRecord(
                existing.getBagId(),
                newOwnerId,
                existing.getDimensionId(),
                existing.getInventory(),
                existing.getCreatedAt(),
                existing.getLastAccessedAt(),
                existing.getRecoveryGeneration(),
                existing.getLastRecoveredAt()
        );

        records.put(bagId, replacement);
        guests.remove(bagId);
        setDirty();

        return true;
    }

    /**
     * Assigns a pocket dimension to a bag that does not have one yet.
     *
     * An existing dimension assignment is never overwritten.
     *
     * @return true if the dimension was assigned
     */
    public boolean assignDimension(
            UUID bagId,
            ResourceLocation dimensionId
    ) {
        Objects.requireNonNull(bagId, "bagId");
        Objects.requireNonNull(dimensionId, "dimensionId");

        BagRecord existing = records.get(bagId);

        if (existing == null || existing.getDimensionId() != null) {
            return false;
        }

        // A pocket dimension can belong to exactly one permanent bag identity.
        for (BagRecord record : records.values()) {
            if (dimensionId.equals(record.getDimensionId())) {
                return false;
            }
        }

        BagRecord replacement = new BagRecord(
                existing.getBagId(),
                existing.getOwnerId(),
                dimensionId,
                existing.getInventory(),
                existing.getCreatedAt(),
                existing.getLastAccessedAt(),
                existing.getRecoveryGeneration(),
                existing.getLastRecoveredAt()
        );

        records.put(bagId, replacement);
        setDirty();

        return true;
    }

    /** Finds the unique bag assigned to a dimension, or null if none exists. */
    public BagRecord getRecordByDimension(ResourceLocation dimensionId) {
        Objects.requireNonNull(dimensionId, "dimensionId");
        for (BagRecord record : records.values()) {
            if (dimensionId.equals(record.getDimensionId())) return record;
        }
        return null;
    }

    /** Returns all bags belonging to one player as an immutable snapshot. */
    public java.util.List<BagRecord> getRecordsForOwner(UUID ownerId) {
        Objects.requireNonNull(ownerId, "ownerId");
        java.util.List<BagRecord> result = new java.util.ArrayList<>();
        for (BagRecord record : records.values()) {
            if (ownerId.equals(record.getOwnerId())) result.add(record);
        }
        return java.util.List.copyOf(result);
    }

    /** Records an access time without allowing the timestamp to move backwards. */
    public boolean recordAccess(UUID bagId, long timestamp) {
        Objects.requireNonNull(bagId, "bagId");
        if (timestamp < 0) throw new IllegalArgumentException("timestamp cannot be negative");
        BagRecord existing = records.get(bagId);
        if (existing == null) return false;
        long updated = Math.max(existing.getLastAccessedAt(), timestamp);
        if (updated == existing.getLastAccessedAt()) return false;
        records.put(bagId, copyRecord(existing, existing.getOwnerId(), existing.getDimensionId(),
                updated, existing.getRecoveryGeneration(), existing.getLastRecoveredAt()));
        setDirty();
        return true;
    }

    /**
     * Advances the recovery generation while preserving the permanent bag UUID,
     * owner, inventory, and exact pocket-dimension assignment.
     */
    public boolean recoverBag(UUID bagId, long timestamp) {
        Objects.requireNonNull(bagId, "bagId");
        if (timestamp < 0) throw new IllegalArgumentException("timestamp cannot be negative");
        BagRecord existing = records.get(bagId);
        if (existing == null || gifts.containsKey(bagId)) return false;
        if (existing.getRecoveryGeneration() == Integer.MAX_VALUE) {
            throw new IllegalStateException("Bag recovery generation is exhausted: " + bagId);
        }
        records.put(bagId, copyRecord(existing, existing.getOwnerId(), existing.getDimensionId(),
                existing.getLastAccessedAt(), existing.getRecoveryGeneration() + 1,
                Math.max(existing.getLastRecoveredAt(), timestamp)));
        setDirty();
        return true;
    }

    private static BagRecord copyRecord(BagRecord existing, UUID ownerId,
                                        ResourceLocation dimensionId, long lastAccessedAt,
                                        int recoveryGeneration, long lastRecoveredAt) {
        return new BagRecord(existing.getBagId(), ownerId, dimensionId, existing.getInventory(),
                existing.getCreatedAt(), lastAccessedAt, recoveryGeneration, lastRecoveredAt);
    }

    public boolean hasExpandedStorage(UUID bagId) {
        var record = records.get(bagId);
        return record != null && record.getInventory().hasExpandedTreasure();
    }

    public boolean expandStorage(UUID bagId, UUID owner) {
        if (access(bagId, owner) != Access.OWNER || hasExpandedStorage(bagId)) return false;
        var record = records.get(bagId);
        records.put(bagId, new BagRecord(bagId, owner, record.getDimensionId(),
                record.getInventory().expandedCopy(), record.getCreatedAt(), record.getLastAccessedAt(),
                record.getRecoveryGeneration(), record.getLastRecoveredAt()));
        setDirty();
        return true;
    }

    /** Number of logical inventory slots assigned to this bag. */
    public int getSlotCount(UUID bagId) {
        BagRecord record = records.get(Objects.requireNonNull(bagId, "bagId"));
        return record == null ? 0 : record.getInventory().getSlotCount();
    }

    /** Read-only legal-size snapshot of one logical slot; no stored stack is exposed. */
    public ItemStack getItemStack(UUID bagId, int slot) {
        BagRecord record = records.get(Objects.requireNonNull(bagId, "bagId"));
        if (record == null) return ItemStack.EMPTY;
        return record.getInventory().getItemStack(slot);
    }

    /** Full logical count, which may be much larger than the visible stack. */
    public int getLogicalCount(UUID bagId, int slot) {
        BagRecord record = records.get(Objects.requireNonNull(bagId, "bagId"));
        return record == null ? 0 : record.getInventory().getLogicalCount(slot);
    }

    /**
     * Inserts items into a bag's logical inventory.
     *
     * The returned stack contains any items that could not be inserted.
     * The caller remains responsible for handling that remainder.
     *
     * @return the uninserted remainder, or ItemStack.EMPTY if the bag
     * does not exist or all items were inserted
     */
    public com.adventurersbag.inventory.LogicalInventory craftingSnapshot(UUID bagId){
        var record=records.get(bagId);return record==null?null:record.getInventory().copy();
    }
    public int repairInventory(UUID bagId,UUID owner,java.util.function.IntBinaryOperator repair){
        var record=records.get(bagId);
        if(record==null||!record.getOwnerId().equals(owner))return 0;
        int changed=record.getInventory().repairDamagedItems(repair);
        if(changed>0)setDirty();return changed;
    }
    public boolean commitCrafting(UUID bagId,com.adventurersbag.inventory.LogicalInventory before,com.adventurersbag.inventory.LogicalInventory after){
        var record=records.get(bagId);if(record==null||!record.getInventory().sameContents(before))return false;
        var addedBags = new java.util.HashSet<UUID>();
        if (after.anyChangedItemMatches(before, (stack, count) -> containsBagItem(stack)
                && (count != 1 || !canStore(bagId, stack) || !addedBags.add(BagItem.getBagId(stack))))) return false;
        record.getInventory().replaceWith(after);setDirty();return true;
    }

    public boolean canStore(UUID outer, ItemStack stack) {
        if (!(stack.getItem() instanceof BagItem)) return !containsBagItem(stack);
        if (stack.getCount() != 1 || !BagItem.isCurrent(stack, this)) return false;
        UUID inner = BagItem.getBagId(stack);
        var destination = records.get(outer);
        var child = records.get(inner);
        return destination != null && !inner.equals(outer) && !isShopDisplay(inner)
                && child.getOwnerId().equals(destination.getOwnerId())
                && !hasNestedBags(inner) && !storedInBag(outer) && !storedInBag(inner);
    }

    public boolean hasNestedBags(UUID bag) {
        var record = records.get(bag);
        return record != null && record.getInventory().anyItemMatches(BagWorldData::containsBagItem);
    }

    private boolean storedInBag(UUID target) {
        return records.values().stream().anyMatch(record -> record.getInventory().anyItemMatches(
                stack -> stack.getItem() instanceof BagItem && target.equals(BagItem.getBagId(stack))));
    }

    private static boolean containsBagItem(ItemStack stack) {
        if (stack.getItem() instanceof BagItem) return true;
        var container = stack.get(DataComponents.CONTAINER);
        if (container != null) {
            for (var item : container.nonEmptyItems()) if (containsBagItem(item)) return true;
        }
        var bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) {
            for (var item : bundle.items()) if (containsBagItem(item)) return true;
        }
        return false;
    }

    public ItemStack insert(UUID bagId, ItemStack input) {
        Objects.requireNonNull(bagId, "bagId");
        Objects.requireNonNull(input, "input");

        BagRecord record = records.get(bagId);

        if (record == null || input.isEmpty() || !canStore(bagId, input)) {
            return input.isEmpty() ? ItemStack.EMPTY : input.copy();
        }

        int originalCount = input.getCount();

        ItemStack remainder = record.getInventory().insert(input);

        if (remainder.getCount() < originalCount) {
            setDirty();
        }

        return remainder;
    }

    /** Adds test items to an owned bag without minting nested bag identities. */
    public long fillOwnedBag(UUID bagId, UUID owner, ItemStack item, long quantity) {
        BagRecord record = records.get(bagId);
        if (record == null || !record.getOwnerId().equals(owner) || containsBagItem(item)
                || !canStore(bagId, item)) return 0;
        long inserted = record.getInventory().insertQuantity(item, quantity);
        if (inserted > 0) setDirty();
        return inserted;
    }

    /** Deposits into a single logical slot, marking persistent data dirty on change. */
    public ItemStack insertIntoSlot(UUID bagId, int slot, ItemStack input) {
        Objects.requireNonNull(bagId, "bagId");
        Objects.requireNonNull(input, "input");
        BagRecord record = records.get(bagId);
        if (record == null || input.isEmpty() || !canStore(bagId, input)) {
            return input.isEmpty() ? ItemStack.EMPTY : input.copy();
        }
        int initialCount = input.getCount();
        ItemStack remainder = record.getInventory().insertIntoSlot(slot, input);
        if (remainder.getCount() != initialCount) setDirty();
        return remainder;
    }

    public int insertAutomationQuantity(UUID bagId, int slot, ItemStack input, boolean simulate) {
        BagRecord record = records.get(bagId);
        if (record == null || !canAutomate(bagId) || containsBagItem(input)) return 0;
        int accepted = record.getInventory().insertSlotQuantity(slot, input, input.getCount(), simulate);
        if (!simulate && accepted > 0) setDirty();
        return accepted;
    }

    /** Server-authoritative drag distribution; changes are all-or-nothing. */
    public int distributeIntoSlots(UUID bagId, ItemStack held, int[] slots, int[] amounts) {
        BagRecord record = records.get(bagId);
        if (record == null || !canStore(bagId, held)) return 0;
        int moved = record.getInventory().distributeIntoSlots(held, slots, amounts);
        if (moved > 0) setDirty();
        return moved;
    }

    /**
     * Applies a vanilla-sized slot replacement from a chest-style menu.
     * Marks the SavedData dirty only when the replacement is accepted.
     * Oversized logical slots cannot be replaced through this method.
     */
    public boolean replaceVanillaSlot(UUID bagId, int slot, ItemStack replacement) {
        Objects.requireNonNull(bagId, "bagId");
        Objects.requireNonNull(replacement, "replacement");
        BagRecord record = records.get(bagId);
        if (record == null) return false;
        ItemStack before = record.getInventory().getItemStack(slot);
        if (!ItemStack.matches(before, replacement) && !canStore(bagId, replacement)) return false;
        if (!record.getInventory().replaceVanillaSlot(slot, replacement)) return false;
        if (!ItemStack.matches(before, replacement)) setDirty();
        return true;
    }

    /**
     * Extracts a legal Minecraft ItemStack from a bag's logical inventory.
     *
     * The returned stack never exceeds the item's normal stack limit.
     *
     * @return the extracted stack, or ItemStack.EMPTY if the bag does
     * not exist or no items could be extracted
     */
    public ItemStack extract(
            UUID bagId,
            int slot,
            int amount
    ) {
        Objects.requireNonNull(bagId, "bagId");

        BagRecord record = records.get(bagId);

        if (record == null) {
            return ItemStack.EMPTY;
        }

        ItemStack extracted = record.getInventory().extract(slot, amount);

        if (!extracted.isEmpty()) {
            setDirty();
        }

        return extracted;
    }

    /** Extracts an oversized transit stack for a Mekanism pull. */
    public ItemStack extractAutomationQuantity(UUID bagId, int slot, ItemStack item, int amount, boolean simulate) {
        BagRecord record = records.get(bagId);
        if (record == null || amount <= 0 || !canAutomate(bagId) || containsBagItem(item)) return ItemStack.EMPTY;
        var inventory = record.getInventory();
        int requested = Math.min(amount, inventory.getLogicalCount(slot));
        if (simulate) return item.copyWithCount(requested);
        int removed = inventory.removeQuantity(slot, item, requested);
        if (removed > 0) setDirty();
        return item.copyWithCount(removed);
    }

    private final java.util.Set<UUID> transferringMeItems = new java.util.HashSet<>();

    public boolean canAutomate(UUID bag) { return !transferringMeItems.contains(bag); }

    public long moveToMe(UUID bagId, int slot, com.adventurersbag.compat.MeNetwork network) {
        var record = records.get(bagId);
        if (record == null || slot < -1 || slot >= getSlotCount(bagId) || !transferringMeItems.add(bagId)) return 0;
        var inventory = record.getInventory();
        long moved = 0;
        try {
            int first = slot < 0 ? 0 : slot;
            int end = slot < 0 ? inventory.getSlotCount() : slot + 1;
            for (int index = first; index < end; index++) {
                var template = inventory.getItemStack(index);
                if (template.isEmpty() || containsBagItem(template)) continue;
                int accepted = network.insertQuantity(template, inventory.getLogicalCount(index));
                if (accepted > 0) {
                    moved += inventory.removeQuantity(index, template, accepted);
                    setDirty();
                }
            }
        } finally {
            transferringMeItems.remove(bagId);
        }
        return moved;
    }

    public record MeImport(long available, long capacity, long maximum, long slotCapacity, long moved) {}

    /** Quotes or commits one exact variant on the server thread. */
    public MeImport importFromMe(UUID bagId, ItemStack item, long requested,
                                 com.adventurersbag.compat.MeNetwork network) {
        return importFromMe(bagId, item, requested, network, false);
    }

    public MeImport importFromMe(UUID bagId, ItemStack item, long requested,
                                 com.adventurersbag.compat.MeNetwork network, boolean singleSlot) {
        var record = records.get(bagId);
        if (record == null || item.isEmpty() || containsBagItem(item) || !transferringMeItems.add(bagId)) {
            return new MeImport(0, 0, 0, 0, 0);
        }
        try {
            var inventory = record.getInventory();
            long capacity = inventory.copy().insertQuantity(item, Long.MAX_VALUE);
            int slot = inventory.firstSlotForBulkInsert(item);
            int slotCapacity = slot < 0 ? 0 : inventory.insertSlotQuantity(slot, item, Integer.MAX_VALUE, true);
            long limit = singleSlot ? slotCapacity : capacity;
            long available = network.countsFor(new ItemStack[]{item}).stream()
                    .findFirst().map(com.adventurersbag.compat.MeNetwork.Entry::count).orElse(0L);
            long candidate = requested > 0 && requested <= Math.min(available, limit)
                    ? requested : Math.min(available, limit);
            long maximum = candidate <= 0 ? 0 : Math.clamp(network.extractQuantity(item, candidate, true), 0, candidate);
            if (requested <= 0 || requested > maximum) {
                return new MeImport(available, capacity, maximum, slotCapacity, 0);
            }
            // No tick can run between the simulation and commit. If a provider returns
            // less than promised, preserve every item it did withdraw in the bag.
            long moved = Math.clamp(network.extractQuantity(item, requested, false), 0, requested);
            if (moved > 0) {
                if (singleSlot) inventory.insertSlotQuantity(slot, item, (int) moved, false);
                else inventory.insertQuantity(item, moved);
                setDirty();
            }
            return new MeImport(available, capacity, maximum, slotCapacity, moved);
        } finally {
            transferringMeItems.remove(bagId);
        }
    }

    /** Atomically reorders entire logical stacks and marks persistence dirty. */
    public boolean sortInventoryOnce(UUID bagId, int mode) {
        BagRecord record = records.get(Objects.requireNonNull(bagId, "bagId"));
        if (record == null || mode < 1 || mode > 3) return false;
        boolean changed = record.getInventory().sortOnce(mode);
        if (changed) setDirty();
        return changed;
    }

    /**
     * Serializes the complete database into its SavedData compound.
     */
    @Override
    public CompoundTag save(
            CompoundTag tag,
            HolderLookup.Provider registries
    ) {
        Objects.requireNonNull(tag, "tag");
        Objects.requireNonNull(registries, "registries");

        tag.putInt(TAG_DATA_VERSION, DATA_VERSION);

        ListTag recordList = new ListTag();

        for (BagRecord record : records.values()) {
            recordList.add(
                    BagRecordSerializer.save(record, registries)
            );
        }

        tag.put(TAG_RECORDS, recordList);
        ListTag permissions = new ListTag();
        guests.forEach((bag, entries) -> entries.forEach((player, access) -> {
            var entry = new CompoundTag();
            entry.putUUID("Bag", bag);
            entry.putUUID("Player", player);
            entry.putString("Access", access.name());
            permissions.add(entry);
        }));
        tag.put("Permissions", permissions);
        ListTag held = new ListTag();
        gifts.forEach((bag, recipient) -> {
            var entry = new CompoundTag();
            entry.putUUID("Bag", bag);
            entry.putUUID("Recipient", recipient);
            held.add(entry);
        });
        tag.put("Gifts", held);
        ListTag displays = new ListTag();
        shopDisplays.stream().sorted().forEach(bag -> displays.add(net.minecraft.nbt.NbtUtils.createUUID(bag)));
        tag.put("ShopDisplays", displays);

        return tag;
    }

    /**
     * Restores the complete database from its SavedData compound.
     *
     * Invalid versions, missing fields, malformed records, and duplicate
     * bag UUIDs are rejected instead of being silently discarded.
     */
    public static BagWorldData load(
            CompoundTag tag,
            HolderLookup.Provider registries
    ) {
        Objects.requireNonNull(tag, "tag");
        Objects.requireNonNull(registries, "registries");

        requireType(tag, TAG_DATA_VERSION, Tag.TAG_INT);
        requireType(tag, TAG_RECORDS, Tag.TAG_LIST);

        int dataVersion = tag.getInt(TAG_DATA_VERSION);

        if (dataVersion != DATA_VERSION) {
            throw new IllegalArgumentException(
                    "Unsupported bag world data version: " + dataVersion
            );
        }

        Tag rawRecords = tag.get(TAG_RECORDS);

        if (!(rawRecords instanceof ListTag recordList)) {
            throw new IllegalArgumentException(
                    "Bag world data Records field is not a list."
            );
        }

        if (!recordList.isEmpty()
                && recordList.getElementType() != Tag.TAG_COMPOUND) {
            throw new IllegalArgumentException(
                    "Bag world data Records list must contain compounds."
            );
        }

        BagWorldData result = new BagWorldData();

        for (int index = 0; index < recordList.size(); index++) {
            Tag rawRecord = recordList.get(index);

            if (!(rawRecord instanceof CompoundTag recordTag)) {
                throw new IllegalArgumentException(
                        "Invalid bag record at database index: " + index
                );
            }

            BagRecord record = BagRecordSerializer.load(
                    recordTag,
                    registries
            );

            UUID bagId = record.getBagId();

            if (result.records.putIfAbsent(bagId, record) != null) {
                throw new IllegalArgumentException(
                        "Duplicate bag UUID in world data: " + bagId
                );
            }
            if (record.getDimensionId() != null) {
                for (BagRecord existing : result.records.values()) {
                    if (existing != record
                            && record.getDimensionId().equals(existing.getDimensionId())) {
                        throw new IllegalArgumentException(
                                "Pocket dimension is assigned to multiple bags: "
                                        + record.getDimensionId()
                        );
                    }
                }
            }
        }

        for (var value : tag.getList("Permissions", Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag) value;
            UUID bag = entry.getUUID("Bag"), player = entry.getUUID("Player");
            var access = Access.valueOf(entry.getString("Access"));
            var record = result.records.get(bag);
            if (record == null || record.getOwnerId().equals(player) || (access != Access.VIEW && access != Access.BUILD))
                throw new IllegalArgumentException("Invalid bag permission");
            result.guests.computeIfAbsent(bag, key -> new LinkedHashMap<>()).put(player, access);
        }
        for (var value : tag.getList("Gifts", Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag) value;
            UUID bag = entry.getUUID("Bag"), recipient = entry.getUUID("Recipient");
            var record = result.records.get(bag);
            if (record == null || record.getOwnerId().equals(recipient) || result.gifts.putIfAbsent(bag, recipient) != null)
                throw new IllegalArgumentException("Invalid bag awaiting pickup");
        }
        for (var value : tag.getList("ShopDisplays", Tag.TAG_INT_ARRAY)) {
            UUID bag = net.minecraft.nbt.NbtUtils.loadUUID(value);
            if (!result.records.containsKey(bag) || !result.shopDisplays.add(bag))
                throw new IllegalArgumentException("Invalid shop display bag");
        }
        return result;
    }

    /**
     * Writes SavedData synchronously using NeoForge's atomic NBT writer.
     *
     * The dirty flag is cleared only after the write succeeds. If the
     * write fails, the data remains dirty for a later save attempt.
     */
    @Override
    public void save(
            File file,
            HolderLookup.Provider registries
    ) {
        if (!isDirty()) {
            return;
        }

        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(registries, "registries");

        CompoundTag root = new CompoundTag();

        root.put(
                "data",
                save(new CompoundTag(), registries)
        );

        NbtUtils.addCurrentDataVersion(root);

        try {
            IOUtilities.writeNbtCompressed(root, file.toPath());
            setDirty(false);
        } catch (IOException exception) {
            LOGGER.error(
                    "Failed to save Adventurer's Bags world data to {}. "
                            + "The database remains marked dirty.",
                    file,
                    exception
            );
        }
    }

    private static void requireType(
            CompoundTag tag,
            String key,
            int expectedType
    ) {
        if (!tag.contains(key, expectedType)) {
            throw new IllegalArgumentException(
                    "Missing or incorrectly typed bag world data field: "
                            + key
            );
        }
    }
}
