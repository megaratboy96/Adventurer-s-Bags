package com.adventurersbag.repair;

import com.adventurersbag.compat.MeNetwork;
import com.adventurersbag.compat.MeService;
import com.adventurersbag.compat.SophisticatedStorageAccess;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import com.adventurersbag.data.BagExtrasData;
import com.adventurersbag.data.BagWorldDataManager;
import com.adventurersbag.dimension.BagUnlockedChunksData;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import com.adventurersbag.item.BagItem;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import java.util.*;

/** One bulk pulse per player; carried bag copies never multiply the repair rate. */
public final class BagRepair {
    private BagRepair(){}
    public static final int INTERVAL=100;
    public static int repairedDamage(int damage,int maximum){
        if(damage<=0||maximum<=0)return Math.max(0,damage);
        int percent=com.adventurersbag.config.BagConfigFiles.SPEC.isLoaded()?com.adventurersbag.config.BagConfigFiles.REPAIR_PERCENT.get():1;
        return (int)Math.max(0L,(long)damage-Math.max(1L,((long)maximum*percent+99)/100));
    }
    public static ItemStack repaired(ItemStack input){
        var result=input.copy();
        if(result.isDamaged())result.setDamageValue(repairedDamage(result.getDamageValue(),result.getMaxDamage()));
        return result;
    }
    public static void register(){NeoForge.EVENT_BUS.addListener(BagRepair::tick);}
    private static void tick(PlayerTickEvent.Post event){
        var policy=com.adventurersbag.config.BagConfigFiles.SPEC;
        int interval=policy.isLoaded()?com.adventurersbag.config.BagConfigFiles.REPAIR_INTERVAL.get():INTERVAL;
        if(policy.isLoaded()&&!com.adventurersbag.config.BagConfigFiles.REPAIR_ENABLED.get())return;
        if(!(event.getEntity() instanceof ServerPlayer player)||player.isSpectator()||!player.isAlive()||player.getServer().getTickCount()%interval!=0)return;
        var db=BagWorldDataManager.getIfInitialized();if(db==null)return;
        var curios=com.adventurersbag.compat.CuriosRepair.inventory(player);
        Set<UUID> bags=new HashSet<>();
        var local = db.getRecordByDimension(player.level().dimension().location());
        if (local != null && local.getOwnerId().equals(player.getUUID())) bags.add(local.getBagId());
        for(int i=0;i<player.getInventory().getContainerSize();i++)owned(player,player.getInventory().getItem(i),bags);
        if(curios!=null)for(int i=0;i<curios.getSlots();i++)owned(player,curios.getStackInSlot(i),bags);
        owned(player,com.adventurersbag.equipment.ShoulderBag.get(player),bags);
        if(bags.isEmpty())return;
        int pulse = player.getServer().getTickCount() / interval;
        int cost=policy.isLoaded()?com.adventurersbag.config.BagConfigFiles.REPAIR_LEVEL_COST.get():0;
        int spent=0;
        for (UUID bag : bags) {
            if(player.experienceLevel<cost)break;
            // Reserve the payment before invoking other mods' inventory hooks.
            if(cost>0)player.giveExperienceLevels(-cost);
            int changed=0;
            try {
                changed+=db.repairInventory(bag, player.getUUID(), BagRepair::repairedDamage);
                var dimension=db.getRecord(bag).getDimensionId();
                var level=dimension==null?null:player.getServer().getLevel(ResourceKey.create(Registries.DIMENSION,dimension));
                if(level!=null){
                    changed+=repairRoomStorage(player,level,pulse);
                    var network=MeService.activeNetwork(player,level);
                    if(network!=null)changed+=repairNetwork(player,level,bag,network,pulse);
                }
            } finally {
                if(changed==0&&cost>0)player.giveExperienceLevels(cost);
                else if(changed>0)spent+=cost;
            }
        }
        if(spent>0)player.displayClientMessage(net.minecraft.network.chat.Component.literal("Bag repair: "+spent+" XP level"+(spent==1?"":"s")+" used for stored items."),true);
    }

    private static int repairRoomStorage(ServerPlayer player, ServerLevel level, int pulse) {
        var rooms = BagUnlockedChunksData.forLevel(level).snapshot().stream()
                .filter(key -> level.getChunkSource().getChunkNow((int) (key >> 32), (int) (long) key) != null)
                .sorted().toList();
        if (rooms.isEmpty()) return 0;
        long room = rooms.get(Math.floorMod(pulse, rooms.size()));
        int x = (int) (room >> 32), z = (int) room;
        if (!BagUnlockedChunksData.forLevel(level).isUnlocked(x, z)) return 0;
        var chunk = level.getChunkSource().getChunkNow(x, z);
        if (chunk == null) return 0;

        var containers = chunk.getBlockEntities().values().stream()
                .filter(entity -> {
                    if (entity.getClass() == ChestBlockEntity.class || entity.getClass() == BarrelBlockEntity.class) {
                        var container = (RandomizableContainerBlockEntity) entity;
                        return container.getLootTable() == null && container.canOpen(player);
                    }
                    return SophisticatedStorageAccess.supports(entity);
                })
                .sorted(Comparator.comparingLong(entity -> entity.getBlockPos().asLong()))
                .toList();
        if (containers.isEmpty()) return 0;
        int count = Math.min(4, containers.size());
        int start = Math.floorMod((long) Math.floorDiv(pulse, rooms.size()) * count, containers.size());
        int changed=0;
        for (int i = 0; i < count; i++) {
            var entity = containers.get((start + i) % containers.size());
            if (entity instanceof RandomizableContainerBlockEntity vanilla) changed+=repairContainer(vanilla);
            else changed+=repairHandler(SophisticatedStorageAccess.inventoryForRepair(entity));
        }
        return changed;
    }

    static int repairHandler(IItemHandlerModifiable handler) {
        if (handler == null) return 0;
        int changed = 0;
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            var stack = handler.getStackInSlot(slot);
            if (!stack.isDamaged()) continue;
            handler.setStackInSlot(slot, repaired(stack));
            changed++;
        }
        return changed;
    }

    static int repairContainer(Container container) {
        int changed = 0;
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            var item = container.getItem(slot);
            if (!item.isDamaged()) continue;
            container.setItem(slot, repaired(item));
            changed++;
        }
        if (changed > 0) container.setChanged();
        return changed;
    }

    private static int repairNetwork(ServerPlayer player, ServerLevel level, UUID bag, MeNetwork network, int pulse) {
        var damaged = network.contents().stream().filter(entry -> entry.item().isDamaged()).toList();
        if (damaged.isEmpty()) return 0;
        int count = Math.min(8, damaged.size());
        int start = Math.floorMod((long) pulse * count, damaged.size());
        List<ItemStack> candidates = new ArrayList<>(count);
        for (int i = 0; i < count; i++) candidates.add(damaged.get((start + i) % damaged.size()).item());
        // Repair lower damage first so a repaired item can't be selected again in this batch.
        candidates.sort(Comparator.comparingInt(ItemStack::getDamageValue));
        int changed=0;
        for (ItemStack candidate : candidates) {
            var repaired = repaired(candidate.copyWithCount(1));
            if (network.insert(repaired, true) == 0) continue;
            var original = network.extract(candidate, 1);
            if (original.isEmpty()) continue;
            if (network.insert(repaired, false) > 0) {
                changed++;
                for (ServerPlayer viewer : player.getServer().getPlayerList().getPlayers()) {
                    var view = switch (viewer.containerMenu) {
                        case com.adventurersbag.menu.ReadOnlyBagMenu menu when bag.equals(menu.getBagId()) -> menu.networkView();
                        case com.adventurersbag.crafting.BagCraftingMenu menu when bag.equals(menu.bagId()) -> menu.networkView();
                        case com.adventurersbag.crafting.BagRecyclingMenu menu when bag.equals(menu.bagId()) -> menu.networkView();
                        default -> null;
                    };
                    if (view != null) view.repaired(original, repaired);
                }
                continue;
            }
            if (network.insert(original, false) > 0 || BagExtrasData.forServer(player.getServer()).capture(bag, original)) continue;
            var endpoint = com.adventurersbag.compat.MeLinks.get(level).endpoint();
            if (endpoint == null) endpoint = level.getSharedSpawnPos();
            var dropped = new ItemEntity(level, endpoint.getX() + 0.5, endpoint.getY() + 1, endpoint.getZ() + 0.5, original);
            dropped.setDefaultPickUpDelay();
            level.addFreshEntity(dropped);
        }
        return changed;
    }

    private static void owned(ServerPlayer player,ItemStack stack,Set<UUID> result){
        var db=BagWorldDataManager.get();var id=BagItem.getBagId(stack);
        if(id!=null&&BagItem.isCurrent(stack,db)&&db.getRecord(id).getOwnerId().equals(player.getUUID()))result.add(id);
    }
}
