package com.adventurersbag.client;

import com.adventurersbag.network.BagAccessPackets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

public final class BagAccessScreen extends Screen {
    private static Screen openingFrom;
    private final Screen parent;
    private BagAccessPackets.Panel panel;
    private EditBox playerName;
    private int left, top, scroll, panelWidth, panelHeight;
    private boolean confirming;
    private String confirmedRecipient = "";
    private boolean closeOnRelease;

    private BagAccessScreen(Screen parent, BagAccessPackets.Panel panel) {
        super(Component.literal(panel.gifting() ? "Give Bag" : "Bag Settings & Permissions"));
        this.parent = parent;
        this.panel = panel;
    }

    public static void receive(BagAccessPackets.Panel panel) {
        var client = Minecraft.getInstance();
        if (client.player == null || client.player.containerMenu.containerId != panel.menu()) return;
        if (client.screen instanceof BagAccessScreen screen) {
            screen.panel = panel;
            screen.confirming = false;
            screen.rebuildWidgets();
        } else if (client.screen instanceof BagScreen || client.screen instanceof BagMakerScreen) {
            if (!panel.status().isEmpty()) return;
            var parent = client.screen;
            openingFrom = parent;
            try {
                client.setScreen(new BagAccessScreen(parent, panel));
            } finally {
                openingFrom = null;
            }
        }
    }

    static boolean suspending(Screen screen) {
        return openingFrom == screen;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override protected void init() {
        boolean merchant = parent instanceof BagMakerScreen;
        panelWidth = merchant ? 276 : 248;
        panelHeight = merchant ? 166 : 200;
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        String previous = playerName == null ? "" : playerName.getValue();
        playerName = new EditBox(font, left + 10, top + 26, panelWidth - 20, 19, Component.literal("Player name"));
        playerName.setMaxLength(16);
        playerName.setHint(Component.literal("Player name"));
        playerName.setValue(previous);
        if (panel.editable()) addRenderableWidget(playerName);
        if (panel.gifting()) {
            if (panel.editable()) button(10, 49, parent instanceof BagMakerScreen ? 82 : 74, confirming ? "Confirm Give" : "Give Bag", () -> {
                String recipient = playerName.getValue().trim();
                if (recipient.isBlank()) { playerName.setFocused(true); return; }
                if (confirming && confirmedRecipient.equals(recipient)) send(5);
                else { confirmedRecipient = recipient; confirming = true; rebuildWidgets(); }
            });
            if (panel.claim()) button(parent instanceof BagMakerScreen ? 97 : 87, 49, 74, "Claim Bag", () -> send(6));
            if (panel.cancel()) button(parent instanceof BagMakerScreen ? 176 : 164, 49, 74, "Cancel Gift", () -> send(7));
        } else {
            button(10, 49, 74, "No Access", () -> send(1));
            button(87, 49, 74, "View Only", () -> send(2));
            button(164, 49, 74, "Build Access", () -> send(3));
        }
        if (!panel.gifting()) button(10, panelHeight - 28, panelWidth - 94,
                panel.companions() ? "Bring Companions: On" : "Bring Companions: Off", () -> send(8));
        if (!panel.gifting()) button(10, panelHeight - 51, panelWidth - 20,
                panel.villagersWork() ? "Villager Farming & Doors: On" : "Villager Farming & Doors: Off", () -> send(9));
        button(panelWidth - 74, panelHeight - 28, 64, "Done", () -> {
            if (minecraft.getLastInputType().isMouse()) closeOnRelease = true;
            else onClose();
        });
    }

    private void button(int x, int y, int width, String label, Runnable action) {
        var button = addRenderableWidget(Button.builder(Component.literal(label), b -> action.run())
                .bounds(left + x, top + y, width, 19).build());
        String description = switch (label) {
            case "No Access" -> "Cannot open or enter this bag.";
            case "View Only" -> "Can enter and use doors and switches. Cannot take items or build.";
            case "Bring Companions: On", "Bring Companions: Off" -> "Your standing pets, leashed boats and animals, and MCA followers accompany you when entering or leaving your bag. Saved for your player.";
            case "Build Access" -> "Can enter, build, and use storage.";
            default -> "";
        };
        if (!description.isEmpty()) button.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(description)));
    }

    private void send(int action) {
        PacketDistributor.sendToServer(new BagAccessPackets.Action(panel.menu(), action, playerName.getValue().trim()));
    }

    @Override public void onClose() {
        if (minecraft.player != null && minecraft.player.containerMenu.containerId == panel.menu())
            minecraft.setScreen(parent);
        else minecraft.setScreen(null);
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (closeOnRelease && button == 0) {
            closeOnRelease = false;
            onClose();
            return true;
        }
        return super.mouseReleased(x, y, button);
    }

    @Override public void renderBackground(GuiGraphics graphics, int x, int y, float tick) {
        // The panel draws its own dimmer before its contents.
    }

    private int visibleLines() { return parent instanceof BagMakerScreen ? 4 : 5; }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        scroll = Math.clamp(scroll - (int) Math.signum(vertical), 0, Math.max(0, panel.lines().split("\n").length - visibleLines()));
        return true;
    }

    @Override public void render(GuiGraphics graphics, int x, int y, float tick) {
        graphics.fill(0, 0, width, height, 0x88000000);
        if (parent instanceof BagMakerScreen) BagMakerScreen.drawMerchantFrame(graphics, left, top);
        else {
            graphics.fill(left, top, left + panelWidth, top + panelHeight, 0xFF343434);
            BagScreen.drawBagPanelSurface(graphics, left + 2, top + 2, panelWidth - 4, panelHeight - 4);
        }
        graphics.drawString(font, title.getString(), left + 10, top + 10, 0x404040, false);
        String[] lines = panel.lines().split("\n");
        scroll = Math.min(scroll, Math.max(0, lines.length - visibleLines()));
        for (int i = 0; i < visibleLines() && i + scroll < lines.length; i++)
            graphics.drawString(font, font.plainSubstrByWidth(lines[i + scroll], panelWidth - 22), left + 10, top + 77 + 11 * i, 0x404040, false);
        String status = confirming ? "The Bag Maker will hold this bag for " + confirmedRecipient + "." : panel.status();
        graphics.drawString(font, font.plainSubstrByWidth(status, panelWidth - 22), left + 10,
                top + panelHeight - (panel.gifting() ? 41 : 64), 0x404040, false);
        super.render(graphics, x, y, tick);
    }
}
