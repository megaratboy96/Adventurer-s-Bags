package com.adventurersbag.client;

import com.adventurersbag.compat.MePackets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.text.NumberFormat;

public final class MeImportScreen extends Screen {
    private static final int WIDTH = 224;
    private static final int HEIGHT = 156;
    private static BagScreen openingFrom;
    private final BagScreen parent;
    private MePackets.ImportQuote quote;
    private EditBox quantity;
    private Button confirm;
    private boolean pending;
    private boolean singleSlot;

    private MeImportScreen(BagScreen parent, MePackets.ImportQuote quote) {
        super(Component.literal("Move to Bag"));
        this.parent = parent;
        this.quote = quote;
    }

    public static boolean suspending(Screen screen) {
        return screen == openingFrom;
    }

    public static void receive(MePackets.ImportQuote quote) {
        var client = Minecraft.getInstance();
        if (client.player == null || client.player.containerMenu.containerId != quote.menu()) return;
        if (client.screen instanceof MeImportScreen screen && screen.quote.menu() == quote.menu()) {
            if (quote.moved() > 0) {
                screen.onClose();
                client.player.displayClientMessage(Component.literal("Moved " + number(quote.moved())
                        + " to the bag. " + quote.status()), true);
            } else {
                screen.quote = quote;
                screen.pending = false;
                screen.updateConfirm();
            }
        } else if (client.screen instanceof BagScreen bag && bag.acceptImportQuote()) {
            if (quote.item().isEmpty()) {
                client.player.displayClientMessage(Component.literal(quote.status()), true);
                return;
            }
            openingFrom = bag;
            try {
                client.setScreen(new MeImportScreen(bag, quote));
            } finally {
                openingFrom = null;
            }
        }
    }

    @Override protected void init() {
        String previous = quantity == null ? "" : quantity.getValue();
        quantity = new EditBox(font, x() + 10, y() + 78, WIDTH - 20, 18, Component.literal("Quantity"));
        quantity.setMaxLength(19);
        quantity.setFilter(s -> s.chars().allMatch(c -> c >= '0' && c <= '9'));
        quantity.setValue(previous.isEmpty() && quote.maximum() > 0 ? "1" : previous);
        addRenderableWidget(quantity);
        setInitialFocus(quantity);
        button(10, 100, 64, "1", () -> choose(1));
        button(80, 100, 64, "One Stack", () -> choose(quote.item().getMaxStackSize()));
        button(150, 100, 64, "Max Slot", this::chooseMaxSlot);
        button(10, 128, 64, "Cancel", this::onClose);
        confirm = button(120, 128, 94, "Move to Bag", this::submit);
        quantity.setResponder(ignored -> {
            singleSlot = false;
            updateConfirm();
        });
        updateConfirm();
    }

    private Button button(int x, int y, int width, String label, Runnable action) {
        return addRenderableWidget(Button.builder(Component.literal(label), ignored -> action.run())
                .bounds(x() + x, y() + y, width, 19).build());
    }

    private void choose(long amount) {
        singleSlot = false;
        quantity.setValue(Long.toString(Math.min(amount, quote.maximum())));
        updateConfirm();
    }

    private long maxForOneSlot() { return Math.min(quote.maximum(), quote.slotCapacity()); }

    private void chooseMaxSlot() {
        quantity.setValue(Long.toString(maxForOneSlot()));
        singleSlot = true;
        updateConfirm();
    }

    private long enteredAmount() {
        try { return Long.parseLong(quantity.getValue()); }
        catch (NumberFormatException ignored) { return 0; }
    }

    private void updateConfirm() {
        long amount = enteredAmount();
        confirm.active = !pending && amount > 0 && amount <= (singleSlot ? maxForOneSlot() : quote.maximum());
    }

    private void submit() {
        if (!confirm.active) return;
        pending = true;
        updateConfirm();
        PacketDistributor.sendToServer(new MePackets.ImportRequest(quote.menu(), -1, quote.token(), enteredAmount(), singleSlot));
    }

    private int x() { return (width - WIDTH) / 2; }
    private int y() { return (height - HEIGHT) / 2; }
    private static String number(long value) { return NumberFormat.getIntegerInstance().format(value); }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float tick) {
        g.fill(0, 0, width, height, 0x88000000);
        g.fill(x(), y(), x() + WIDTH, y() + HEIGHT, 0xFF343434);
        BagScreen.drawBagPanelSurface(g, x() + 2, y() + 2, WIDTH - 4, HEIGHT - 4);
        g.drawString(font, title, x() + 10, y() + 9, 0x404040, false);
        g.renderItem(quote.item(), x() + 10, y() + 23);
        g.drawString(font, font.plainSubstrByWidth(quote.item().getHoverName().getString(), WIDTH - 42),
                x() + 32, y() + 27, 0x404040, false);
        g.drawString(font, "In ME: " + number(quote.available()), x() + 10, y() + 43, 0x404040, false);
        g.drawString(font, "Bag space: " + number(quote.capacity()), x() + 10, y() + 54, 0x404040, false);
        String status = pending ? "Moving…" : quote.status().isEmpty()
                ? (singleSlot ? "One slot: " + number(maxForOneSlot()) : "Can move now: " + number(quote.maximum()))
                : quote.status();
        g.drawString(font, font.plainSubstrByWidth(status, WIDTH - 20), x() + 10, y() + 66, 0x404040, false);
        super.render(g, mouseX, mouseY, tick);
    }

    @Override public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float tick) { }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() {
        minecraft.setScreen(minecraft.player != null && minecraft.player.containerMenu.containerId == quote.menu()
                ? parent : null);
    }

    @Override public void tick() {
        if (minecraft.player == null || minecraft.player.containerMenu.containerId != quote.menu()) {
            minecraft.setScreen(null);
        }
    }
}
