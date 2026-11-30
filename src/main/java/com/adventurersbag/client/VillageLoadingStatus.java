package com.adventurersbag.client;

import com.adventurersbag.AdventurersBagMod;
import com.adventurersbag.entity.BagMakerShop;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

@EventBusSubscriber(modid = AdventurersBagMod.MOD_ID, value = Dist.CLIENT)
public final class VillageLoadingStatus {
    private VillageLoadingStatus() {}

    @SubscribeEvent
    public static void render(ScreenEvent.Render.Post event) {
        if (!(event.getScreen() instanceof LevelLoadingScreen screen)) return;
        String stage = BagMakerShop.startupProgress();
        if (stage == null) return;
        event.getGuiGraphics().drawCenteredString(Minecraft.getInstance().font, stage,
                screen.width / 2, screen.height - 24, 0xFFFFFF);
    }
}
