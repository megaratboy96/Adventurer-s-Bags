package com.adventurersbag.compat;

import appeng.api.config.Actionable;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.IActionSource;
import appeng.api.parts.IPartHost;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEFluidKey;
import appeng.api.storage.StorageHelper;
import appeng.blockentity.misc.InterfaceBlockEntity;
import appeng.parts.misc.InterfacePart;
import appeng.helpers.InterfaceLogicHost;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import java.util.ArrayList;
import java.util.List;

/** Loaded only after AE2 mod detection. Shared interface contract includes MEGA and Extended block/flat interfaces. */
final class Ae2Adapter {
    static MeNetwork at(ServerLevel level,BlockPos pos,int side,ServerPlayer player){
        if(!level.hasChunkAt(pos))return null;
        var entity=level.getBlockEntity(pos);
        Object endpoint=entity;
        if(side>=0){if(!(entity instanceof IPartHost host))return null;endpoint=host.getPart(Direction.from3DDataValue(side));}
        if(!(endpoint instanceof InterfaceLogicHost))return null;
        if(!(endpoint instanceof IActionHost host))return null;
        IGridNode node=host.getActionableNode();
        if(node==null||!node.isActive()||!node.hasGridBooted())return null;
        var grid=node.getGrid();
        if(!grid.getEnergyService().isNetworkPowered())return null;
        var storage=grid.getStorageService().getInventory();
        var source=IActionSource.ofPlayer(player,host);
        return new MeNetwork(){
            private boolean valid(){return !entity.isRemoved()&&host.getActionableNode()==node&&node.isActive()&&node.getGrid()==grid;}
            public Object identity(){return grid;}
            public List<Entry> contents(){
                if(!valid())return List.of();
                List<Entry> list=new ArrayList<>();
                // Match AE2's own terminal, including storage providers updated outside the grid cache.
                for(var entry:storage.getAvailableStacks())
                    if(entry.getKey() instanceof AEItemKey key&&entry.getLongValue()>0){
                        list.add(new Entry(key.toStack(),entry.getLongValue()));
                    }
                return list;
            }
            @Override public List<Entry> countsFor(ItemStack[] requested) {
                if (!valid()) return List.of();
                var available = storage.getAvailableStacks();
                var counts = new java.util.LinkedHashMap<AEItemKey, Entry>();
                for (ItemStack stack : requested) {
                    if (stack.isEmpty()) continue;
                    var key = AEItemKey.of(stack);
                    long count = available.get(key);
                    if (count > 0) counts.putIfAbsent(key, new Entry(stack, count));
                }
                return List.copyOf(counts.values());
            }
            public int insert(ItemStack offered,boolean simulate){
                if(offered.isEmpty()||!valid())return 0;
                var key=AEItemKey.of(offered);int count=Math.min(offered.getCount(),64);
                long accepted=StorageHelper.poweredInsert(grid.getEnergyService(),storage,key,count,source,simulate?Actionable.SIMULATE:Actionable.MODULATE);
                return MeTransfer.accepted(count,accepted);
            }
            @Override public int insertQuantity(ItemStack template, int count) {
                if (template.isEmpty() || count <= 0 || !valid()) return 0;
                long accepted = StorageHelper.poweredInsert(grid.getEnergyService(), storage, AEItemKey.of(template),
                        count, source, Actionable.MODULATE);
                return MeTransfer.accepted(count, accepted);
            }
            @Override public long extractQuantity(ItemStack template, long amount, boolean simulate) {
                if (template.isEmpty() || amount <= 0 || !valid()) return 0;
                return StorageHelper.poweredExtraction(grid.getEnergyService(), storage, AEItemKey.of(template),
                        amount, source, simulate ? Actionable.SIMULATE : Actionable.MODULATE);
            }
            @Override public int insertFluid(net.neoforged.neoforge.fluids.FluidStack fluid, boolean simulate) {
                if (fluid.isEmpty() || !valid()) return 0;
                long accepted = StorageHelper.poweredInsert(grid.getEnergyService(), storage, AEFluidKey.of(fluid),
                        fluid.getAmount(), source, simulate ? Actionable.SIMULATE : Actionable.MODULATE);
                return MeTransfer.accepted(fluid.getAmount(), accepted);
            }
            public ItemStack extract(ItemStack template,int amount){
                if(template.isEmpty()||amount<=0||!valid())return ItemStack.EMPTY;
                var key=AEItemKey.of(template);int requested=Math.min(amount,template.getMaxStackSize());
                long count=StorageHelper.poweredExtraction(grid.getEnergyService(),storage,key,requested,source,Actionable.MODULATE);
                return count<=0?ItemStack.EMPTY:key.toStack(MeTransfer.accepted(requested,count));
            }
        };
    }
}
