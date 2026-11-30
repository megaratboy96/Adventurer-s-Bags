package com.adventurersbag.client;

import com.adventurersbag.AdventurersBagMod;
import java.util.ArrayList;
import java.util.List;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.ModConfigSpec;

@EventBusSubscriber(modid = AdventurersBagMod.MOD_ID, value = Dist.CLIENT)
public final class SophisticatedInventoryControls {
    private static final String ADDON = "sophisticatedinventoryinteractions";
    private static final String CONFIG = "net.p3pp3rf1y.sophisticatedinventoryinteractions.Config";
    private static final List<String> EXCLUSIONS = List.of("excludeScreenClasses", "excludeContainerScreenClasses",
            "excludeTransferScreenClasses", "excludePlayerSortScreenClasses");
    private static boolean warned;

    private SophisticatedInventoryControls() {}

    @SubscribeEvent
    public static void beforeScreenInit(ScreenEvent.Init.Pre event) {
        var screen = event.getScreen();
        if (!(screen instanceof BagScreen || screen instanceof BagCraftingScreen || screen instanceof BagRecyclingScreen)
                || !ModList.get().isLoaded(ADDON)) return;
        try {
            var client = Class.forName(CONFIG).getField("CLIENT").get(null);
            for (var exclusion : EXCLUSIONS) {
                try {
                    exclude(client.getClass().getField(exclusion).get(client), screen.getClass().getName());
                } catch (NoSuchFieldException ignored) {
                    // Older versions expose only the shared screen exclusion list.
                }
            }
        } catch (ReflectiveOperationException | IllegalStateException | LinkageError failure) {
            if (!warned) {
                warned = true;
                AdventurersBagMod.LOGGER.warn("Could not exclude Adventurer's Bags screens from Sophisticated Inventory Interactions", failure);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static void exclude(Object setting, String screen) {
        if (!(setting instanceof ModConfigSpec.ConfigValue<?> raw) || !(raw.get() instanceof List<?> rules)
                || rules.contains(screen)) return;
        var value = (ModConfigSpec.ConfigValue<List<? extends String>>) raw;
        var updated = new ArrayList<String>(value.get());
        updated.add(screen);
        value.set(List.copyOf(updated));
    }
}
