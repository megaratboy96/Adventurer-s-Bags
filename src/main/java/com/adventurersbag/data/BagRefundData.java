package com.adventurersbag.data;

import com.adventurersbag.menu.BagShopPrices;
import net.minecraft.resources.ResourceLocation;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Refund eligibility belongs to the world and is never restored from an archive. */
public final class BagRefundData extends SavedData {
    private static final Factory<BagRefundData> FACTORY =
            new Factory<>(BagRefundData::new, BagRefundData::load);
    private final Map<UUID, UUID> lineage = new HashMap<>();
    private final Set<UUID> refundable = new HashSet<>();
    private final Set<UUID> freeOrigins = new HashSet<>();
    private final Map<UUID, BagShopPrices.Price> receipts = new HashMap<>();
    private final Set<UUID> refunded = new HashSet<>();

    public static BagRefundData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, "adventurers_bag_refunds");
    }

    public boolean canRefund(UUID id) {
        return !freeOrigins.contains(lineage.get(id))
                && (!lineage.containsKey(id) || refundable.contains(id));
    }

    public BagShopPrices.Price refundPrice(UUID id) {
        return receipts.getOrDefault(lineage.getOrDefault(id, id), BagShopPrices.BAG);
    }

    public BagShopPrices.Price restorePrice(UUID source) {
        return refunded.contains(lineage.get(source)) ? refundPrice(source) : null;
    }

    public boolean hasActiveCopy(UUID source) {
        UUID original = lineage.getOrDefault(source, source);
        return refundable.stream().anyMatch(id -> original.equals(lineage.get(id)));
    }

    public void importedForFree(UUID source, UUID id) {
        UUID original = lineage.getOrDefault(source, source);
        lineage.putIfAbsent(original, original);
        lineage.put(id, original);
        refundable.add(id);
        setDirty();
    }

    public void purchased(UUID id) {
        lineage.put(id, id);
        refundable.add(id);
        setDirty();
    }

    public void purchased(UUID id, BagShopPrices.Price price) {
        purchased(id);
        receipts.put(id, price);
    }

    public void issuedForFree(UUID id) {
        purchased(id);
        freeOrigins.add(id);
    }

    public boolean sold(UUID id) {
        if (freeOrigins.contains(lineage.get(id))) {
            if (refundable.remove(id)) setDirty();
            return false;
        }
        if (!canRefund(id)) return false;
        lineage.putIfAbsent(id, id);
        refundable.remove(id);
        refunded.add(lineage.get(id));
        setDirty();
        return true;
    }

    public void restoredWithPayment(UUID source, UUID id) {
        UUID original = lineage.get(source);
        if (!refunded.remove(original)) throw new IllegalStateException("Bag refund already repaid");
        lineage.put(id, original);
        refundable.add(id);
        setDirty();
    }

    static BagRefundData load(CompoundTag root, HolderLookup.Provider registries) {
        var data = new BagRefundData();
        for (Tag entry : root.getList("Bags", Tag.TAG_COMPOUND)) {
            var bag = (CompoundTag) entry;
            UUID id = bag.getUUID("Id");
            UUID original = bag.getUUID("Original");
            data.lineage.put(id, original);
            if (id.equals(original) && bag.contains("RefundItem")) {
                var item = ResourceLocation.tryParse(bag.getString("RefundItem"));
                int count = bag.getInt("RefundCount");
                if (item != null && count > 0 && count <= 64)
                    data.receipts.put(original, new BagShopPrices.Price(item, count));
            }
            if (bag.getBoolean("FreeOrigin")) data.freeOrigins.add(original);
            if (bag.getBoolean("Refundable")) data.refundable.add(id);
            if (bag.getBoolean("Refunded")) data.refunded.add(original);
        }
        return data;
    }

    @Override public CompoundTag save(CompoundTag root, HolderLookup.Provider registries) {
        var entries = new ListTag();
        lineage.forEach((id, original) -> {
            var bag = new CompoundTag();
            bag.putUUID("Id", id);
            bag.putUUID("Original", original);
            bag.putBoolean("Refundable", refundable.contains(id));
            if (id.equals(original)) {
                bag.putBoolean("Refunded", refunded.contains(original));
                bag.putBoolean("FreeOrigin", freeOrigins.contains(original));
                var price = receipts.get(original);
                if (price != null) {
                    bag.putString("RefundItem", price.itemId().toString());
                    bag.putInt("RefundCount", price.count());
                }
            }
            entries.add(bag);
        });
        root.put("Bags", entries);
        return root;
    }
}
