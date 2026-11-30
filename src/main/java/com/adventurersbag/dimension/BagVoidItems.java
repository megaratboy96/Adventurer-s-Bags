package com.adventurersbag.dimension;

import com.adventurersbag.data.BagWorldData;
import com.adventurersbag.data.BagExtrasData;
import com.adventurersbag.data.BagWorldDataManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import com.adventurersbag.item.BagItem;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.neoforge.items.wrapper.PlayerMainInvWrapper;

import java.util.ArrayList;
import java.util.Comparator;

/** Rescue dropped items without generating blocks or creating item copies. */
public final class BagVoidItems {
    private BagVoidItems() { }

    public static void registerEvents() {
        NeoForge.EVENT_BUS.addListener(BagVoidItems::onEntityTick);
        NeoForge.EVENT_BUS.addListener(BagVoidItems::protectDroppedBag);
        NeoForge.EVENT_BUS.addListener(BagVoidItems::preventExpiration);
    }

    private static void protectDroppedBag(net.neoforged.neoforge.event.entity.EntityInvulnerabilityCheckEvent event) {
        if (!(event.getEntity() instanceof ItemEntity item) || !(item.getItem().getItem() instanceof BagItem)) return;
        if (event.getSource().is(net.minecraft.world.damagesource.DamageTypes.CACTUS)
                || event.getSource().is(net.minecraft.tags.DamageTypeTags.IS_EXPLOSION))
            event.setInvulnerable(true);
    }

    private static void preventExpiration(net.neoforged.neoforge.event.entity.item.ItemExpireEvent event) {
        if (event.getEntity().getItem().getItem() instanceof BagItem) {
            event.getEntity().setUnlimitedLifetime();
            event.setExtraLife(6000);
        }
    }

    private static boolean rescueBag(ItemEntity item, ServerLevel level, BagWorldData database) {
        var stack = item.getItem();
        if (!BagItem.isCurrent(stack, database)) return false;
        var record = database.getRecord(BagItem.getBagId(stack));
        var owner = level.getServer().getPlayerList().getPlayer(record.getOwnerId());
        var original = stack.copy();
        if (owner != null && owner.getInventory().add(original) && original.isEmpty()) {
            item.discard();
            owner.sendSystemMessage(Component.literal("Your Adventurer's Bag returned from the void."));
        } else if (BagExtrasData.forServer(level.getServer()).capture(record.getBagId(), original)) {
            item.discard();
            if (owner != null) owner.sendSystemMessage(Component.literal(
                    "Your bag is in its Lost & Found. Use another way to open the bag or ask an operator to recover it."));
        } else {
            // Keep the original available if the recovery queue cannot accept it.
            var spawn = level.getSharedSpawnPos();
            var floor = level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, spawn);
            item.setItem(original);
            item.setPos(floor.getX() + 0.5, Math.max(floor.getY(), level.getMinBuildHeight() + 8), floor.getZ() + 0.5);
            item.setDeltaMovement(Vec3.ZERO);
            item.setNoGravity(true);
        }
        return true;
    }

    private static void onEntityTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof ItemEntity item) || !(item.level() instanceof ServerLevel level)) return;
        BagWorldData database = BagWorldDataManager.getIfInitialized();
        if (database == null || !item.isAlive() || item.getItem().isEmpty()) return;
        var record = database.getRecordByDimension(level.dimension().location());
        double threshold = level.getMinBuildHeight() - 8.0;
        if (item.getY() > threshold) return;
        if (item.getItem().getItem() instanceof BagItem && rescueBag(item, level, database)) return;
        if (record == null) return;
        ItemStack stack = item.getItem().copy();
        var owner = level.getServer().getPlayerList().getPlayer(record.getOwnerId());
        if (owner != null && owner.serverLevel() == level && owner.isAlive() && !owner.isSpectator()) {
            int before = stack.getCount();
            stack = ItemHandlerHelper.insertItemStacked(new PlayerMainInvWrapper(owner.getInventory()), stack, false);
            if (stack.getCount() < before) {
                owner.containerMenu.broadcastChanges();
                owner.displayClientMessage(Component.literal("Void drops returned to your inventory."), true);
            }
            if (stack.isEmpty()) {
                item.discard();
                return;
            }
        }

        var actor = owner != null ? owner : net.neoforged.neoforge.common.util.FakePlayerFactory.get(
                level, new com.mojang.authlib.GameProfile(record.getOwnerId(), "[Bag Recovery]"));
        stack = com.adventurersbag.treasure.TreasureTransport.rescue(level, actor, record.getBagId(), stack);
        if (stack.isEmpty()) {
            item.discard();
            if (owner != null) owner.displayClientMessage(Component.literal("Void drops sent to treasure storage."), true);
            return;
        }
        item.setItem(stack);
        if (BagExtrasData.forServer(level.getServer()).capture(record.getBagId(), stack)) {
            item.discard();
            if (owner != null) owner.displayClientMessage(Component.literal("Void drops saved in Lost & Found."), true);
            return;
        }
        // Emergency saturation fallback: keep the original entity on a safe floor.
        // This happens only after 1008 visible + 4096 overflow stacks fill up.
        com.adventurersbag.AdventurersBagMod.LOGGER.warn("Lost & Found capacity reached for bag {}; falling back to floor rescue",record.getBagId());
        BlockPos safe = findLanding(level, item.position());
        if (safe == null) return;
        item.setItem(stack);
        Vec3 destination = BagTravel.safeLandingPosition(level, safe).add(0.0D, 0.12D, 0.0D);
        item.setPos(destination.x, destination.y, destination.z);
        item.setDeltaMovement(Vec3.ZERO);
        item.fallDistance = 0.0F;
        item.setPickUpDelay(10);
    }

    /** One ingot/material unit restores 25% of max durability, rounded up. */
    static int repairedDamage(int damage, int maximum) {
        if (damage <= 0 || maximum <= 0) return Math.max(0, damage);
        long materialRepair = ((long) maximum + 3L) / 4L;
        return (int) Math.max(0L, (long) damage - materialRepair);
    }

    /** Search unlocked rooms closest to the fall, staying inside each room's inner floor. */
    private static BlockPos findLanding(ServerLevel level, Vec3 from) {
        var unlocked = new ArrayList<>(BagUnlockedChunksData.forLevel(level).snapshot());
        unlocked.sort(Comparator.comparingDouble(packed -> {
            int cx = (int) (packed >> 32), cz = (int) (long) packed;
            double x = Math.max(cx * 16.0D + 2.5D, Math.min(cx * 16.0D + 13.5D, from.x));
            double z = Math.max(cz * 16.0D + 2.5D, Math.min(cz * 16.0D + 13.5D, from.z));
            return (from.x - x) * (from.x - x) + (from.z - z) * (from.z - z);
        }));
        for (long packed : unlocked) {
            int cx = (int) (packed >> 32), cz = (int) (long) packed;
            int centerX = Math.max(cx * 16 + 2, Math.min(cx * 16 + 13, (int) Math.floor(from.x)));
            int centerZ = Math.max(cz * 16 + 2, Math.min(cz * 16 + 13, (int) Math.floor(from.z)));
            for (int radius = 0; radius <= 7; radius++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                        int x = centerX + dx, z = centerZ + dz;
                        if (x < cx * 16 + 2 || x > cx * 16 + 13
                                || z < cz * 16 + 2 || z > cz * 16 + 13) continue;
                        BlockPos candidate = new BlockPos(x, BagInterior.FLOOR_Y + 1, z);
                        if (BagTravel.isSafeAt(level, candidate)) return candidate;
                    }
                }
            }
        }
        return null;
    }
}
