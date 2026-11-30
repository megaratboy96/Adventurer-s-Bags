package com.adventurersbag.treasure;

import com.adventurersbag.compat.MeService;
import com.adventurersbag.compat.MeTransfer;
import com.adventurersbag.compat.SophisticatedStorageAccess;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import static net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE;
import static net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.SIMULATE;

final class TreasureFluidTransfer {
    private static final String PENDING_FLUID = "adventurersbag_pending_treasure_fluid";

    private TreasureFluidTransfer() {}

    @FunctionalInterface
    interface Sink {
        int fill(FluidStack stack, boolean simulate);
    }

    static String transfer(ServerPlayer player, int menuId) {
        if (!TreasureConfig.allowsTreasureTransfers()) return "Treasure transfers are disabled.";
        var menu = player.containerMenu;
        if (menu.containerId != menuId || !menu.stillValid(player) || !menu.getCarried().isEmpty())
            return "Open the source tank or backpack with an empty cursor.";
        var route = TreasureTransport.primaryBagRoute(TreasureTransport.pileDestinations(player));
        if (route.isEmpty()) return "Carry your current bag with an unlocked Treasure Room.";
        if (!TreasureTransport.beginTransfer(player)) return "Please wait before transferring again.";
        var source = SophisticatedStorageAccess.fluidSource(player);
        if (source == null) return "Open an accessible Sophisticated tank or a backpack with a Tank Upgrade.";
        var room = route.getFirst();
        var level = MeService.level(player, room.bag());
        if (level == null) return "The Treasure Room is unavailable.";

        var sinks = new ArrayList<Sink>();
        var linked = MeService.linkedNetwork(player, room.bag());
        if (linked != null) sinks.add(linked::insertFluid);
        var identities = new HashSet<>();
        identities.add(source.identity());
        for (var entity : level.getChunk(room.x(), room.z()).getBlockEntities().values().stream()
                .sorted(Comparator.comparingLong(block -> block.getBlockPos().asLong())).toList()) {
            var tank = SophisticatedStorageAccess.fluidStorage(level, player, entity, true);
            if (tank != null && identities.add(tank.identity()))
                sinks.add((fluid, simulate) -> tank.handler().fill(fluid, simulate ? SIMULATE : EXECUTE));
        }
        if (sinks.isEmpty()) return "Place a Sophisticated tank or a backpack with a Tank Upgrade in the default Treasure Room"
                + (MeService.installed() ? ", or link AE2 storage." : ".");

        // Retry a remainder from an earlier transfer before touching the current source.
        var data = player.getPersistentData();
        if (data.contains(PENDING_FLUID)) {
            var pending = FluidStack.parse(player.registryAccess(), data.get(PENDING_FLUID));
            if (pending.isEmpty()) return "A pending fluid could not be read. Restore its fluid mod before transferring again.";
            var fluid = pending.get();
            int recovered = 0;
            for (var sink : sinks) {
                if (fluid.isEmpty()) break;
                int accepted = MeTransfer.accepted(fluid.getAmount(), sink.fill(fluid.copy(), false));
                recovered += accepted;
                fluid.shrink(accepted);
                if (fluid.isEmpty()) data.remove(PENDING_FLUID);
                else data.put(PENDING_FLUID, fluid.save(player.registryAccess()));
            }
            return "Recovered " + recovered + " mB. " + fluid.getAmount() + " mB remain pending.";
        }

        var inventory = source.handler();
        var offered = snapshot(inventory);
        if (offered.isEmpty()) return "This storage has no fluid to transfer.";
        long moved = 0;
        for (var fluid : offered) {
            for (var sink : sinks) {
                if (fluid.isEmpty()) break;
                var drainable = inventory.drain(fluid.copy(), SIMULATE);
                if (drainable.isEmpty() || !FluidStack.isSameFluidSameComponents(fluid, drainable)) break;
                int limit = Math.min(fluid.getAmount(), drainable.getAmount());
                int capacity = MeTransfer.accepted(limit, sink.fill(fluid.copyWithAmount(limit), true));
                if (capacity == 0) continue;
                var drained = inventory.drain(fluid.copyWithAmount(capacity), EXECUTE);
                if (drained.isEmpty()) continue;
                // Stage the real extraction before calling another mod's storage.
                data.put(PENDING_FLUID, drained.save(player.registryAccess()));
                int accepted = FluidStack.isSameFluidSameComponents(fluid, drained)
                        ? MeTransfer.accepted(drained.getAmount(), sink.fill(drained.copy(), false)) : 0;
                moved += accepted;
                fluid.shrink(Math.min(fluid.getAmount(), drained.getAmount()));
                drained.shrink(accepted);
                if (!drained.isEmpty()) {
                    data.put(PENDING_FLUID, drained.save(player.registryAccess()));
                    int restored = MeTransfer.accepted(drained.getAmount(), inventory.fill(drained.copy(), EXECUTE));
                    drained.shrink(restored);
                }
                if (drained.isEmpty()) data.remove(PENDING_FLUID);
                else {
                    data.put(PENDING_FLUID, drained.save(player.registryAccess()));
                    return "Moved " + moved + " mB. " + drained.getAmount() + " mB saved for retry.";
                }
            }
        }
        menu.broadcastChanges();
        return moved == 0 ? "No destination could accept this fluid." : "Moved " + moved + " mB of fluid.";
    }

    static List<FluidStack> snapshot(IFluidHandler handler) {
        var offered = new ArrayList<FluidStack>();
        int tanks = handler.getTanks();
        for (int tank = 0; tank < tanks; tank++) {
            var stack = handler.getFluidInTank(tank);
            if (stack.isEmpty()) continue;
            var match = offered.stream().filter(fluid -> FluidStack.isSameFluidSameComponents(fluid, stack))
                    .findFirst().orElse(null);
            if (match == null) offered.add(stack.copy());
            else match.setAmount((int) Math.min(Integer.MAX_VALUE, (long) match.getAmount() + stack.getAmount()));
        }
        return offered;
    }
}
