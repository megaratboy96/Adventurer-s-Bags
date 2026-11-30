package com.adventurersbag.client;

import com.adventurersbag.menu.BagMakerMenu;
import com.adventurersbag.menu.BagShopPrices;
import com.adventurersbag.network.BagAccessPackets;
import com.adventurersbag.network.BagUiPackets.ClientState;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.component.DyedItemColor;
import net.neoforged.neoforge.network.PacketDistributor;

final class BagMakerScreen extends AbstractContainerScreen<BagMakerMenu> {
    private enum Page { BAGS, BUY, SELL, HELP, RECOVER, BACKUPS, REVIEW, DELETE }
    private record Backup(Path file, ClientBagBackups.BackupDetails details) {
        String label() {
            return details.date().isEmpty() ? details.name() : details.name() + " · " + details.date();
        }
    }
    private static final int ROWS = 4;
    private static final int INK = 0xFF303030;
    private static int rememberedBagScroll;
    private final Inventory inventory;
    private final Button[] exportRows = new Button[ROWS];
    private int exportScroll;
    private final Button[] rows = new Button[ROWS];
    private Page page;
    private enum Trade { BUY, SELL, EXPAND, ROOMS }
    private Trade selectedTrade = Trade.BUY;
    private final Button[] tradeRows = new Button[Trade.values().length];
    private Button tradeActionButton, bagPicker, roomPlanner;
    private static final int VISIBLE_TRADES = 7;
    private int tradeScroll;
    private boolean pickerOpen, draggingPicker;
    private int pickerScroll;
    private static final int PICKER_X = 107, PICKER_Y = 18, PICKER_WIDTH = 161;
    private static final int PICKER_LIST_Y = 36, PICKER_ROW_HEIGHT = 20, PICKER_THUMB_HEIGHT = 27;
    private static final net.minecraft.resources.ResourceLocation PICKER_ROW =
            net.minecraft.resources.ResourceLocation.withDefaultNamespace("widget/button");
    private static final net.minecraft.resources.ResourceLocation PICKER_ROW_HOVER =
            net.minecraft.resources.ResourceLocation.withDefaultNamespace("widget/button_highlighted");
    private static final net.minecraft.resources.ResourceLocation PICKER_THUMB =
            net.minecraft.resources.ResourceLocation.withDefaultNamespace("container/villager/scroller");
    private static final net.minecraft.resources.ResourceLocation MERCHANT_TEXTURE =
            net.minecraft.resources.ResourceLocation.withDefaultNamespace("textures/gui/container/villager.png");
    private List<Backup> backups = List.of();
    private int backupIndex, backupScroll, bagScroll, detailScroll;
    private Button help, retryDimension, rescanMe, copyReport;
    private boolean replaceTapeContents;
    private Button tapePolicy;
    private Button primary, secondary, backupTab, myBagsTab, buyTab, claim, give, exportBackup;

    BagMakerScreen(BagMakerMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.inventory = inventory;
        imageWidth = 276;
        imageHeight = 166;
        bagScroll = rememberedBagScroll;
        ClientState.dismissError();
    }

    @Override public void removed() {
        if (!BagAccessScreen.suspending(this)) {
            ClientBagBackups.close();
            super.removed();
        }
    }

    @Override protected void init() {
        if (page == null) page = Page.BUY;
        menu.setInventoryVisible(page == Page.BUY);
        super.init();
        int tabY = -20;
        myBagsTab = paintedButton(10, tabY, 72, 20, "My Bags", () -> go(Page.BAGS));
        buyTab = paintedButton(85, tabY, 78, 20, "Trades", () -> go(Page.BUY));
        backupTab = paintedButton(166, tabY, 88, 20, "Bag Backups", () -> {
            go(Page.BACKUPS);
            exportScroll = Math.max(0, menu.index() - ROWS + 1);
            loadBackups();
        });
        for (Trade trade : Trade.values()) {
            int index = trade.ordinal();
            tradeRows[index] = button(5, 18 + index * 20, 88, "", () -> selectOffer(trade));
            tradeRows[index].setTooltip(Tooltip.create(Component.literal(tradeSummary(trade))));
        }
        tradeActionButton = button(107, 62, 161, "Buy & Choose Rooms", this::executeTrade);
        bagPicker = paintedButton(PICKER_X, PICKER_Y, PICKER_WIDTH, 16,
                "Select a bag", this::togglePicker);
        for (int i = 0; i < ROWS; i++) {
            int row = i;
            rows[i] = paintedButton(10, 28 + i * 20, 115, 20, "", () -> selectRow(row));
            exportRows[i] = paintedButton(136, 32 + i * 20, 112, 20, "",
                    () -> send(BagMakerMenu.SELECT_BAG + exportScroll + row));
        }
        primary = button(10, 136, 118, "", this::primaryAction);
        secondary = button(136, 136, 118, "", this::secondaryAction);
        tapePolicy = button(10, 114, 244, "Keep existing tape contents", () -> replaceTapeContents = !replaceTapeContents);
        exportBackup = button(136, 136, 118, "Export Backup", () -> send(BagMakerMenu.EXPORT));
        claim = button(166, 3, 88, "Claim Bag", () -> gift(6));
        roomPlanner = button(136, 53, 118, "Room Planner", () -> send(BagMakerMenu.PLAN));
        give = button(136, 75, 118, "Give Bag", () -> gift(4));
        help = button(136, 97, 118, "Troubleshoot", () -> {
            go(Page.HELP);
            send(BagMakerMenu.DIAGNOSE);
        });
        retryDimension = button(168, 36, 90, "Retry Loading", () -> send(helpStatus().startsWith("Finish choosing") ? BagMakerMenu.PLAN : BagMakerMenu.RETRY_DIMENSION));
        rescanMe = button(168, 61, 90, "Rescan", () -> send(BagMakerMenu.RESCAN_ME));
        copyReport = button(10, 136, 118, "Copy Report", () ->
                minecraft.keyboardHandler.setClipboard(ClientState.error()));
    }

    private Button button(int x, int y, int width, String label, Runnable action) {
        return addRenderableWidget(Button.builder(Component.literal(label), ignored -> action.run())
                .bounds(leftPos + x, topPos + y, width, 20).build());
    }

    private Button paintedButton(int x, int y, int w, int h, String label, Runnable action) {
        return addRenderableWidget(new Button(leftPos + x, topPos + y, w, h, Component.literal(label),
                ignored -> action.run(), java.util.function.Supplier::get) {
            @Override protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float tick) {}
        });
    }

    private void go(Page next) {
        pickerOpen = false;
        page = next;
        if (next == Page.REVIEW) replaceTapeContents = false;
        menu.setInventoryVisible(page == Page.BUY);
        detailScroll = 0;
        ClientState.dismissError();
    }

    private void send(int action) {
        ClientState.dismissError();
        if (minecraft.gameMode != null) minecraft.gameMode.handleInventoryButtonClick(menu.containerId, action);
    }

    private void gift(int action) {
        PacketDistributor.sendToServer(new BagAccessPackets.Action(menu.containerId, action, ""));
    }

    void backupDownloaded() {
        if (page == Page.BACKUPS) loadBackups();
    }

    private void loadBackups() {
        try {
            backups = ClientBagBackups.list().stream()
                    .map(file -> new Backup(file, ClientBagBackups.describe(file))).toList();
            backupIndex = Math.clamp(backupIndex, 0, Math.max(0, backups.size() - 1));
            backupScroll = Math.min(backupScroll, Math.max(0, backups.size() - ROWS));
        } catch (IOException failure) {
            backups = List.of();
            ClientState.showLocalError("Could not list backups. " + failure.getMessage());
        }
    }

    private void selectRow(int row) {
        if (page == Page.BACKUPS) {
            backupIndex = backupScroll + row;
            ClientState.dismissError();
        } else {
            go(Page.BAGS);
            rememberedBagScroll = bagScroll;
            send(BagMakerMenu.SELECT_BAG + bagScroll + row);
        }
    }

    private void selectOffer(Trade trade) {
        selectedTrade = trade;
        pickerOpen = false;
        ClientState.dismissError();
    }

    private void openSale() {
        go(Page.SELL);
        send(BagMakerMenu.SELL);
    }

    private void executeTrade() {
        switch (selectedTrade) {
            case BUY -> send(BagMakerMenu.BUY);
            case SELL -> openSale();
            case EXPAND -> send(BagMakerMenu.EXPAND_STORAGE);
            case ROOMS -> send(BagMakerMenu.PLAN);
        }
    }

    private void primaryAction() {
        switch (page) {
            case BAGS -> { }
            case BUY -> executeTrade();
            case HELP -> go(Page.RECOVER);
            case RECOVER -> { go(Page.HELP); send(BagMakerMenu.RECOVER_BAG); }
            case SELL -> send(BagMakerMenu.CONFIRM_SELL);
            case BACKUPS -> {
                go(Page.REVIEW);
                try {
                    ClientBagBackups.upload(menu.containerId, backups.get(backupIndex).file());
                } catch (IOException failure) {
                    ClientState.showLocalError("Could not read backup. " + failure.getMessage());
                }
            }
            case REVIEW -> {
                if (replaceTapeContents)
                    send(missingMods() ? BagMakerMenu.IMPORT_ANYWAY_REPLACE_TAPES : BagMakerMenu.IMPORT_REPLACE_TAPES);
                else send(missingMods() ? BagMakerMenu.IMPORT_ANYWAY : BagMakerMenu.IMPORT);
            }
            case DELETE -> {
                Path file = backups.get(backupIndex).file();
                go(Page.BACKUPS);
                try {
                    Files.delete(file);
                    loadBackups();
                    ClientState.showLocalError("Backup deleted.");
                } catch (IOException failure) {
                    ClientState.showLocalError("Could not delete backup. " + failure.getMessage());
                }
            }
        }
    }

    private void secondaryAction() {
        switch (page) {
            case BAGS -> go(Page.BAGS);
            case SELL -> go(Page.BUY);
            case BACKUPS -> go(Page.DELETE);
            case REVIEW, DELETE -> go(Page.BACKUPS);
            case RECOVER -> { go(Page.HELP); send(BagMakerMenu.DIAGNOSE); }
            default -> go(Page.BAGS);
        }
    }

    private boolean missingMods() {
        return ClientState.error().contains("\nMissing mods:");
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float tick) {
        backupTab.visible = menu.canExport();
        help.visible = page == Page.BAGS && menu.bagCount() > 0;
        String diagnosis = helpStatus();
        retryDimension.visible = page == Page.HELP
                && (diagnosis.startsWith("Finish choosing") || diagnosis.contains("Try Retry Loading."));
        retryDimension.setMessage(Component.literal(diagnosis.startsWith("Finish choosing") ? "Finish Setup" : "Retry Loading"));
        rescanMe.visible = com.adventurersbag.compat.MeService.installed() && page == Page.HELP && diagnosis.contains("\n")
                && !diagnosis.contains("AE2 is unavailable.") && !diagnosis.contains("no ME room.");
        copyReport.visible = page == Page.HELP;
        copyReport.active = !ClientState.error().isBlank();
        tapePolicy.visible = page == Page.REVIEW && net.neoforged.fml.ModList.get().isLoaded("enderdrives");
        tapePolicy.active = ClientState.error().startsWith("Import review: ");
        tapePolicy.setMessage(Component.literal(replaceTapeContents ? "Replace existing tape contents" : "Keep existing tape contents"));
        tapePolicy.setTooltip(Tooltip.create(Component.literal(replaceTapeContents
                ? "Replace matching tape data with the backup. Tape drives must be unmounted."
                : "Import missing tape records and keep any records already in this world.")));
        exportBackup.visible = page == Page.BACKUPS;
        exportBackup.active = menu.bagCount() > 0;
        String exportLabel = "Export " + selectedName();
        exportBackup.setMessage(Component.literal(font.plainSubstrByWidth(exportLabel, exportBackup.getWidth() - 10)));
        exportBackup.setTooltip(Tooltip.create(Component.literal(exportLabel)));
        var bags = ClientState.shopBags(menu.containerId);
        boolean owned = menu.bagCount() > 0;
        if (!bags.isEmpty() && (menu.index() < bagScroll || menu.index() >= bagScroll + ROWS)
                && !positioned) bagScroll = Math.clamp(menu.index(), 0, Math.max(0, bags.size() - ROWS));
        if (!bags.isEmpty()) positioned = true;
        myBagsTab.active = !bagPage();
        buyTab.active = page != Page.BUY;
        backupTab.active = page != Page.BACKUPS;
        claim.visible = page != Page.BUY && menu.claimAvailable();
        roomPlanner.visible = page == Page.BAGS && owned;
        roomPlanner.setTooltip(menu.setupPending()
                ? Tooltip.create(Component.literal("Resume choosing starter rooms.")) : null);
        for (int i = 0; i < tradeRows.length; i++) {
            int row = i - tradeScroll;
            tradeRows[i].visible = page == Page.BUY && row >= 0 && row < VISIBLE_TRADES;
            tradeRows[i].setY(topPos + 18 + row * 20);
        }
        tradeActionButton.visible = page == Page.BUY;
        String blocker = tradeBlocker(selectedTrade, inventory.player);
        tradeActionButton.active = blocker.isEmpty();
        tradeActionButton.setMessage(Component.literal(tradeAction(selectedTrade)));
        tradeActionButton.setTooltip(Tooltip.create(Component.literal(tradeSummary(selectedTrade)
                + "\n" + (blocker.isEmpty() ? tradeAction(selectedTrade) : blocker))));
        bagPicker.visible = page == Page.BUY && selectedTrade != Trade.BUY;
        bagPicker.active = owned && menu.getCarried().isEmpty();
        bagPicker.setTooltip(pickerOpen ? null : Tooltip.create(Component.literal(
                owned ? "Selected: " + selectedName() + "\nClick to choose a bag" : "You don't own a bag.")));
        give.visible = page == Page.BAGS && owned;
        for (int i = 0; i < ROWS; i++) {
            boolean backupPage = page == Page.BACKUPS;
            int exportIndex = exportScroll + i;
            Button exportRow = exportRows[i];
            exportRow.visible = backupPage && exportIndex < bags.size();
            if (exportRow.visible) {
                String name = bags.get(exportIndex).name();
                boolean selected = exportIndex == menu.index();
                exportRow.active = !selected;
                exportRow.setMessage(Component.empty());
                exportRow.setTooltip(Tooltip.create(Component.literal(name)));
            }
            int index = (backupPage ? backupScroll : bagScroll) + i;
            Button row = rows[i];
            row.setWidth(115);
            row.setY(topPos + (backupPage ? 32 : 28) + i * 20);
            row.visible = (backupPage || bagPage()) && index < (backupPage ? backups.size() : bags.size());
            if (!row.visible) continue;
            String name = backupPage ? backups.get(index).label() : bags.get(index).name();
            boolean selected = index == (backupPage ? backupIndex : menu.index());
            row.setMessage(Component.empty());
            row.active = !selected;
            row.setTooltip(Tooltip.create(Component.literal(backupPage
                    ? name + "\n" + backups.get(index).file().getFileName() : name)));
        }
        primary.visible = page != Page.BUY && page != Page.BAGS;
        secondary.visible = page != Page.BAGS && page != Page.BUY;
        primary.setX(leftPos + (page == Page.HELP ? 168 : page == Page.BUY || bagPage() ? 136 : 10));
        primary.setWidth(page == Page.HELP ? 90 : 118);
        primary.setY(topPos + (page == Page.HELP ? 86 : 136));
        secondary.setX(leftPos + (page == Page.BACKUPS || page == Page.SELL ? 10 : 136));
        secondary.setY(topPos + (page == Page.BACKUPS ? 114 : 136));
        primary.setTooltip(page == Page.BACKUPS
                ? Tooltip.create(Component.literal("Upload the selected backup for review."))
                : page == Page.BAGS ? Tooltip.create(Component.literal("Review the sale for the selected bag."))
                : null);
        primary.active = switch (page) {
            case BUY -> false;
            case BACKUPS, DELETE -> menu.operatorTools() && !backups.isEmpty();
            case REVIEW -> ClientState.error().startsWith("Import review: ");
            case SELL -> ClientState.error().startsWith("Sale review: ");
            default -> true;
        };
        secondary.active = page != Page.BACKUPS || menu.operatorTools() && !backups.isEmpty();
        primary.setMessage(Component.literal(switch (page) {
            case BAGS -> "";
            case BUY -> "";
            case SELL -> menu.saleRefundAvailable() ? "Confirm Sale" : "Remove Bag";
            case HELP -> "Recover Bag…";
            case RECOVER -> "Confirm Recovery";
            case BACKUPS -> "Upload";
            case REVIEW -> missingMods() ? "Import with Missing Mods" : "Import Bag";
            case DELETE -> "Delete Backup";
        }));
        secondary.setMessage(Component.literal(switch (page) {
            case BAGS -> "";
            case BACKUPS -> "Delete Backup…";
            default -> "Back";
        }));
        super.render(graphics, mouseX, mouseY, tick);
        if (page == Page.BUY) {
            if (pickerOpen) drawPickerList(graphics, mouseX, mouseY, bags);
            else renderTooltip(graphics, mouseX, mouseY);
        }
        if (page == Page.BACKUPS) {
            drawScrollbar(graphics, leftPos + 126, topPos + 32, ROWS * 20, backups.size(), backupScroll);
            drawScrollbar(graphics, leftPos + 249, topPos + 32, ROWS * 20, bags.size(), exportScroll);
        } else if (bagPage() && bags.size() > ROWS) {
            drawScrollbar(graphics, leftPos + 126, topPos + 28, ROWS * 20, bags.size(), bagScroll);
        }
        for (int i = 0; i < ROWS; i++) {
            boolean backup = page == Page.BACKUPS;
            if (rows[i].visible) {
                int index = (backup ? backupScroll : bagScroll) + i;
                if (backup) {
                    Backup entry = backups.get(index);
                    drawBagRow(graphics, rows[i], entry.details().name(), entry.details().date(), entry.details().color(), index == backupIndex);
                    if (entry.details().color() >= 0) {
                        int right = rows[i].getX() + rows[i].getWidth();
                        int y = rows[i].getY() + 5;
                        graphics.fill(right - 14, y, right - 4, y + 10, INK);
                        graphics.fill(right - 13, y + 1, right - 5, y + 9,
                                BagClientRegistration.bagTint(entry.details().color()));
                    }
                } else {
                    drawOwnedBagRow(graphics, rows[i], bags.get(index), index == menu.index());
                }
            }
            if (exportRows[i].visible) {
                int index = exportScroll + i;
                drawOwnedBagRow(graphics, exportRows[i], bags.get(index), index == menu.index());
            }
        }
    }

    private void drawOwnedBagRow(GuiGraphics graphics, Button row,
                                 com.adventurersbag.network.BagUiPackets.ShopBag bag, boolean selected) {
        String subtitle = bag.rooms() < 0 ? "Rooms unavailable"
                : bag.setup() ? bag.rooms() + " of 4 starter rooms" : bag.rooms() + " rooms";
        drawBagRow(graphics, row, bag.name(), subtitle, bag.color(), selected);
    }

    private void drawBagRow(GuiGraphics graphics, Button row, String name, String subtitle,
                            int color, boolean selected) {
        int x = row.getX();
        int y = row.getY();
        graphics.blitSprite(row.isHoveredOrFocused() ? PICKER_ROW_HOVER : PICKER_ROW,
                x, y, row.getWidth(), row.getHeight());
        if (selected) graphics.renderOutline(x, y, row.getWidth(), row.getHeight(), 0xFFF1F1F1);
        VanillaBagIcons.draw(graphics, bagIcon(color), x + 3, y + 2, 16);
        int textWidth = row.getWidth() - (page == Page.BACKUPS && x == leftPos + 10 && color >= 0 ? 39 : 27);
        graphics.drawString(font, font.plainSubstrByWidth(name, textWidth), x + 23, y + 1, 0xFFFFFFFF, true);
        graphics.drawString(font, font.plainSubstrByWidth(subtitle, textWidth), x + 23, y + 10, 0xFFDDDDDD, true);
    }

    private void drawScrollbar(GuiGraphics graphics, int x, int y, int height, int count, int offset) {
        int travel = height - PICKER_THUMB_HEIGHT;
        int thumbOffset = count <= ROWS ? 0 : offset * travel / (count - ROWS);
        graphics.fill(x, y, x + 1, y + height, 0xFF373737);
        var sprite = count > ROWS ? PICKER_THUMB
                : net.minecraft.resources.ResourceLocation.withDefaultNamespace("container/villager/scroller_disabled");
        graphics.blitSprite(sprite, x, y + thumbOffset, 6, PICKER_THUMB_HEIGHT);
    }

    private boolean positioned;
    private boolean bagPage() { return page == Page.BAGS || page == Page.SELL; }
    private String selectedName() {
        var bags = ClientState.shopBags(menu.containerId);
        return menu.index() < bags.size() ? bags.get(menu.index()).name() : title.getString();
    }

    private void togglePicker() {
        if (!menu.getCarried().isEmpty()) return;
        pickerOpen = !pickerOpen;
        if (pickerOpen) pickerScroll = Math.clamp(menu.index() - ROWS + 1, 0, Math.max(0, menu.bagCount() - ROWS));
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (!pickerOpen) return super.mouseClicked(x, y, button);
        if (button == 0 && menu.bagCount() > ROWS
                && x >= leftPos + PICKER_X + PICKER_WIDTH - 6 && x < leftPos + PICKER_X + PICKER_WIDTH
                && y >= topPos + PICKER_LIST_Y && y < topPos + PICKER_LIST_Y + ROWS * PICKER_ROW_HEIGHT) {
            draggingPicker = true;
            scrollPickerTo(y);
            return true;
        }
        if (button == 0) {
            int row = pickerRow(x, y);
            int index = pickerScroll + row;
            if (row >= 0 && index < menu.bagCount() && index != menu.index()) send(BagMakerMenu.SELECT_BAG + index);
        }
        pickerOpen = false;
        return true;
    }

    private void scrollPickerTo(double mouseY) {
        int travel = ROWS * PICKER_ROW_HEIGHT - PICKER_THUMB_HEIGHT;
        double offset = mouseY - topPos - PICKER_LIST_Y - PICKER_THUMB_HEIGHT / 2.0;
        pickerScroll = (int) Math.round(Math.clamp(offset / travel, 0.0, 1.0) * (menu.bagCount() - ROWS));
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (!draggingPicker || button != 0) return super.mouseDragged(x, y, button, dx, dy);
        scrollPickerTo(y);
        return true;
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (!draggingPicker) return super.mouseReleased(x, y, button);
        draggingPicker = false;
        return true;
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (pickerOpen && key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
            pickerOpen = false;
            draggingPicker = false;
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    private int pickerRow(double x, double y) {
        if (x < leftPos + PICKER_X || x >= leftPos + PICKER_X + PICKER_WIDTH - 6
                || y < topPos + PICKER_LIST_Y || y >= topPos + PICKER_LIST_Y + ROWS * PICKER_ROW_HEIGHT) return -1;
        return (int) ((y - topPos - PICKER_LIST_Y) / PICKER_ROW_HEIGHT);
    }

    private void drawPickerList(GuiGraphics g, int mouseX, int mouseY,
                                List<com.adventurersbag.network.BagUiPackets.ShopBag> bags) {
        int x = leftPos + PICKER_X, y = topPos + PICKER_LIST_Y;
        int shown = Math.min(ROWS, Math.max(0, bags.size() - pickerScroll));
        g.pose().pushPose();
        g.pose().translate(0, 0, 350);
        int height = shown * PICKER_ROW_HEIGHT;
        g.fill(x - 1, y - 1, x + PICKER_WIDTH + 1, y + height + 1, 0xFF373737);
        g.fill(x, y, x + PICKER_WIDTH, y + height, 0xFF555555);
        int hovered = pickerRow(mouseX, mouseY);
        for (int row = 0; row < shown; row++) {
            int index = pickerScroll + row;
            var bag = bags.get(index);
            int rowY = y + row * PICKER_ROW_HEIGHT;
            boolean selected = index == menu.index();
            int rowWidth = PICKER_WIDTH - 6;
            g.blitSprite(selected || row == hovered ? PICKER_ROW_HOVER : PICKER_ROW,
                    x, rowY, rowWidth, PICKER_ROW_HEIGHT);
            VanillaBagIcons.draw(g, bagIcon(bag.color()), x + 4, rowY + 2, 16);
            g.drawString(font, font.plainSubstrByWidth(bag.name(), rowWidth - 39), x + 23, rowY + 6,
                    0xFFFFFFFF, true);
            if (selected) g.blitSprite(net.minecraft.resources.ResourceLocation.withDefaultNamespace("icon/checkmark"),
                    x + rowWidth - 13, rowY + 6, 9, 8);
        }
        if (bags.size() > ROWS) {
            int trackX = x + PICKER_WIDTH - 6;
            int thumbY = y + Math.round((height - PICKER_THUMB_HEIGHT) * pickerScroll / (float) (bags.size() - ROWS));
            g.fill(trackX, y, trackX + 1, y + height, 0xFF373737);
            g.blitSprite(PICKER_THUMB, trackX, thumbY, 6, PICKER_THUMB_HEIGHT);
        }
        g.pose().popPose();
        if (hovered >= 0 && hovered < shown)
            g.renderTooltip(font, Component.literal(bags.get(pickerScroll + hovered).name()), mouseX, mouseY);
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        int step = -(int) Math.signum(vertical);
        if (pickerOpen) {
            pickerScroll = Math.clamp(pickerScroll + step, 0, Math.max(0, menu.bagCount() - ROWS));
            return true;
        }
        if (page == Page.BUY && x >= leftPos + 4 && x < leftPos + 103
                && y >= topPos + 18 && y < topPos + 18 + VISIBLE_TRADES * 20) {
            tradeScroll = Math.clamp(tradeScroll + step, 0, Math.max(0, tradeRows.length - VISIBLE_TRADES));
            return true;
        }
        if (page == Page.BACKUPS && x >= leftPos + 136 && x < leftPos + 254
                && y >= topPos + 32 && y < topPos + 112) {
            exportScroll = Math.clamp(exportScroll + step, 0,
                    Math.max(0, ClientState.shopBags(menu.containerId).size() - ROWS));
            return true;
        }
        if (x >= leftPos + 10 && x < leftPos + 136 && y >= topPos + 28 && y < topPos + 112) {
            if (bagPage()) {
                bagScroll = Math.clamp(bagScroll + step, 0, Math.max(0, ClientState.shopBags(menu.containerId).size() - ROWS));
                rememberedBagScroll = bagScroll;
                return true;
            }
            if (page == Page.BACKUPS) {
                backupScroll = Math.clamp(backupScroll + step, 0, Math.max(0, backups.size() - ROWS));
                return true;
            }
        }
        detailScroll = Math.clamp(detailScroll + step, 0, Math.max(0, details().size() - visibleLines()));
        return true;
    }

    @Override protected void renderBg(GuiGraphics g, float tick, int x, int y) {
        if (page == Page.BUY) {
            g.blit(MERCHANT_TEXTURE, leftPos, topPos, 0, 0.0F, 0.0F, 276, 166, 512, 256);
            merchantPatch(g, leftPos + 104, topPos + 16, 168, 67, 104, 10, 168, 1);
            int overflow = Math.max(0, tradeRows.length - VISIBLE_TRADES);
            var thumb = overflow == 0 ? net.minecraft.resources.ResourceLocation.withDefaultNamespace("container/villager/scroller_disabled")
                    : PICKER_THUMB;
            int offset = overflow == 0 ? 0 : (VISIBLE_TRADES * 20 - 27) * tradeScroll / overflow;
            g.blitSprite(thumb, leftPos + 94, topPos + 18 + offset, 6, 27);
            return;
        }
        drawMerchantFrame(g, leftPos, topPos);
        if (bagPage()) drawListWell(g, 9, 27, 124, ROWS * 20 + 2);
        if (page == Page.BACKUPS) {
            drawListWell(g, 9, 31, 124, ROWS * 20 + 2);
            drawListWell(g, 135, 31, 121, ROWS * 20 + 2);
        }
    }

    private void drawListWell(GuiGraphics g, int x, int y, int width, int height) {
        merchantPatch(g, leftPos + x, topPos + y, width, height, 3, 94, 96, 1);
    }

    static void drawMerchantFrame(GuiGraphics g, int x, int y) {
        merchantPatch(g, x, y + 4, 276, 158, 0, 10, 276, 1);
        merchantPatch(g, x, y, 276, 4, 0, 0, 276, 4);
        merchantPatch(g, x, y + 162, 276, 4, 0, 162, 276, 4);
    }

    private static void merchantPatch(GuiGraphics g, int x, int y, int width, int height,
                                      int u, int v, int sourceWidth, int sourceHeight) {
        g.blit(MERCHANT_TEXTURE, x, y, width, height, (float) u, (float) v, sourceWidth, sourceHeight, 512, 256);
    }

    private void drawMerchantTab(GuiGraphics g, Button button, int x, net.minecraft.world.item.ItemStack icon,
                                 String label, boolean selected, int mouseX, int mouseY) {
        int y = -20;
        MerchantVisuals.tab(g, font, x, y, button.getWidth(), button.getHeight(), icon, label, selected,
                mouseX >= leftPos + x && mouseX < leftPos + x + button.getWidth()
                        && mouseY >= topPos + y && mouseY < topPos + y + button.getHeight());
    }

    private net.minecraft.world.item.ItemStack bagIcon(int color) {
        var icon = VanillaBagIcons.BAG.copy();
        if (color >= 0) icon.set(DataComponents.DYED_COLOR, new DyedItemColor(color, true));
        return icon;
    }

    private net.minecraft.world.item.ItemStack selectedBagIcon() {
        var bags = ClientState.shopBags(menu.containerId);
        return bagIcon(menu.index() < bags.size() ? bags.get(menu.index()).color() : -1);
    }

    private record Offer(net.minecraft.world.item.ItemStack cost, net.minecraft.world.item.ItemStack extra,
                         net.minecraft.world.item.ItemStack result) {}

    private Offer offer(Trade trade) {
        var price = BagShopPrices.bagPrice();
        var upgrade = BagShopPrices.expandedStoragePrices();
        var bag = trade == Trade.BUY ? VanillaBagIcons.BAG : selectedBagIcon();
        return switch (trade) {
            case BUY -> new Offer(price.icon().copyWithCount(price.count()), net.minecraft.world.item.ItemStack.EMPTY, bag);
            case SELL -> new Offer(bag, net.minecraft.world.item.ItemStack.EMPTY,
                    menu.saleRefundAvailable() ? menu.saleRefundPrice().icon().copyWithCount(menu.saleRefundPrice().count()) : net.minecraft.world.item.ItemStack.EMPTY);
            case EXPAND -> new Offer(upgrade.get(0).icon().copyWithCount(upgrade.get(0).count()),
                    upgrade.get(1).icon().copyWithCount(upgrade.get(1).count()),
                    bag);
            case ROOMS -> new Offer(net.minecraft.world.item.ItemStack.EMPTY, net.minecraft.world.item.ItemStack.EMPTY,
                    VanillaBagIcons.ROOMS);
        };
    }

    private String tradeSummary(Trade trade) {
        return switch (trade) {
            case BUY -> "Buy a Bag · " + BagShopPrices.bagPrice().label();
            case SELL -> "Sell a Bag";
            case EXPAND -> "Expanded Storage";
            case ROOMS -> "Room Upgrades · Prices shown in planner";
        };
    }

    private String tradeAction(Trade trade) {
        return switch (trade) {
            case BUY -> "Buy & Choose Rooms";
            case SELL -> menu.saleRefundAvailable() ? "Review Sale" : "Review Removal";
            case EXPAND -> "Upgrade Storage";
            case ROOMS -> menu.setupPending() ? "Resume Setup" : "Open Room Planner";
        };
    }

    private String tradeBlocker(Trade trade, net.minecraft.world.entity.player.Player player) {
        if (trade != Trade.BUY && menu.bagCount() == 0) return "You don't own a bag.";
        if (trade == Trade.ROOMS) return "";
        if (trade == Trade.SELL)
            return menu.selectedBagPresent() ? "" : "Bring " + selectedName() + " in your inventory.";
        if (trade == Trade.EXPAND && menu.expandedStorage()) return selectedName() + " is already upgraded.";
        var prices = trade == Trade.BUY ? List.of(BagShopPrices.bagPrice()) : BagShopPrices.expandedStoragePrices();
        if (!BagShopPrices.canPayAtShop(player, prices))
            return prices.stream().map(price -> price.missing(player)).filter(message -> !message.isEmpty())
                    .findFirst().orElse("You need more items to pay.");
        if (trade == Trade.BUY && inventory.getFreeSlot() < 0) return "Make room for the bag.";
        return "";
    }

    private void tradeText(GuiGraphics g, String label, int x, int y, int width) {
        String fitted = font.width(label) <= width ? label
                : font.plainSubstrByWidth(label, Math.max(0, width - font.width("…"))) + "…";
        g.drawString(font, fitted, x, y, 0x404040, false);
    }

    private void drawTradePage(GuiGraphics g, net.minecraft.world.entity.player.Player player) {
        tradeText(g, "Trades", 53 - font.width("Trades") / 2, 6, 80);
        String title = switch (selectedTrade) {
            case BUY -> "Buy a Bag";
            case SELL -> "Sell a Bag";
            case EXPAND -> "Expanded Storage · 360 slots";
            case ROOMS -> "Room Upgrades";
        };
        tradeText(g, title, PICKER_X, 6, PICKER_WIDTH);
        for (Trade trade : Trade.values()) {
            int row = trade.ordinal() - tradeScroll;
            if (row < 0 || row >= VISIBLE_TRADES) continue;
            int y = 18 + row * 20;
            var offer = offer(trade);
            if (trade == selectedTrade) g.renderOutline(5, y, 88, 20, 0xFFF1F1F1);
            drawTradeItem(g, offer.cost(), 10, y + 2);
            drawTradeItem(g, offer.extra(), 39, y + 2);
            if (trade == Trade.ROOMS) {
                g.pose().pushPose();
                g.pose().translate(9, y + 6, 0);
                float scale = Math.min(1.0F, 62.0F / font.width("Room Upgrades"));
                g.pose().scale(scale, scale, 1.0F);
                g.drawString(font, "Room Upgrades", 0, 0, 0xFFFFFFFF, true);
                g.pose().popPose();
            }
            else g.blitSprite(net.minecraft.resources.ResourceLocation.withDefaultNamespace("container/villager/trade_arrow"),
                    60, y + 3, 10, 9);
            drawTradeItem(g, offer.result(), 73, y + 2);
        }
        if (selectedTrade == Trade.BUY) {
            VanillaBagIcons.draw(g, VanillaBagIcons.BAG, PICKER_X + 2, 19, 14);
            tradeText(g, "Includes 4 starter rooms", PICKER_X + 19, 23, PICKER_WIDTH - 19);
        }
        else {
            String position = menu.bagCount() == 0 ? "" : " · " + (menu.index() + 1) + " of " + menu.bagCount();
            String name = menu.bagCount() == 0 ? "No bags" : selectedName();
            VanillaBagIcons.draw(g, selectedBagIcon(), PICKER_X + 2, 19, 14);
            tradeText(g, font.plainSubstrByWidth(name, PICKER_WIDTH - 33 - font.width(position)) + position,
                    PICKER_X + 19, 23, PICKER_WIDTH - 30);
            tradeText(g, "▼", PICKER_X + PICKER_WIDTH - 10, 23, 9);
            if (bagPicker.isHoveredOrFocused()) g.renderOutline(PICKER_X, PICKER_Y, PICKER_WIDTH, 16, 0xFFF1F1F1);
            int slot = menu.selectedBagSlot();
            if (slot >= 0 && slot < 36) {
                int x = 108 + slot % 9 * 18;
                int y = slot < 9 ? 142 : 84 + (slot - 9) / 9 * 18;
                g.renderOutline(x - 1, y - 1, 18, 18, 0xFFFFC857);
            }
        }
        switch (selectedTrade) {
            case BUY -> drawTradePrice(g, BagShopPrices.bagPrice(), 107, 34);
            case SELL -> {
                if (menu.saleRefundAvailable()) {
                drawTradePrice(g, menu.saleRefundPrice(), 147, 34);
                tradeText(g, "Refund", 107, 38, 38);
                } else tradeText(g, "No refund", 107, 38, 161);
            }
            case EXPAND -> {
                drawTradePrice(g, BagShopPrices.expandedStoragePrices().get(0), 107, 34);
                drawTradePrice(g, BagShopPrices.expandedStoragePrices().get(1), 107, 47);
            }
            case ROOMS -> tradeText(g, "Room prices shown in planner", 107, 38, 161);
        }
        String message = ClientState.error();
        if (message.isBlank()) message = ClientState.transferStatus(menu.containerId);
        if (message.isBlank()) message = tradeBlocker(selectedTrade, player);
        if (message.isBlank()) message = switch (selectedTrade) {
            case BUY -> player.isCreative() ? "Free in Creative" : "Paid from your inventory";
            case EXPAND -> player.isCreative() ? "Free in Creative" : "";
            case SELL -> "Review before selling";
            case ROOMS -> "";
        };
        if (selectedTrade == Trade.EXPAND && !message.isBlank()) {
            merchantPatch(g, 104, 4, 168, 12, 104, 10, 168, 1);
            tradeText(g, message.lines().findFirst().orElse(""), 107, 6, 161);
        } else if (selectedTrade != Trade.EXPAND) {
            tradeText(g, message.lines().findFirst().orElse(""), 107, 51, 161);
        }
    }

    private void drawTradePrice(GuiGraphics g, BagShopPrices.Price price, int x, int y) {
        VanillaBagIcons.draw(g, price.icon(), x, y, 13);
        tradeText(g, price.label(), x + 15, y + 4, 268 - x - 15);
    }

    private void drawTradeItem(GuiGraphics g, net.minecraft.world.item.ItemStack stack, int x, int y) {
        if (stack.isEmpty()) return;
        g.renderItem(stack, x, y);
        g.renderItemDecorations(font, stack, x, y);
    }

    private void text(GuiGraphics g, String text, int x, int y, int width) {
        tradeText(g, text, x, y, width);
    }

    private String helpStatus() {
        String status = ClientState.error();
        int reportStart = status.indexOf("\nBag ");
        return reportStart < 0 ? status : status.substring(0, reportStart);
    }

    private void drawHelpBox(GuiGraphics g) {
        String status = helpStatus();
        String[] checks = status.split("\n", 2);
        boolean diagnosis = ClientState.error().contains("\nBag ");
        String rooms = !diagnosis ? "Status unavailable" : checks[0].startsWith("Finish choosing")
                ? "Setup incomplete" : checks[0].contains("unavailable") ? "Unavailable" : "Ready";
        String network = checks.length < 2 ? "Status unavailable" : checks[1].startsWith("ME network connected")
                ? "Connected" : checks[1].startsWith("ME interface found") ? "Interface found"
                : checks[1].startsWith("No active") ? "Offline" : checks[1].startsWith("No ME interface")
                ? "Interface missing" : checks[1].contains("no ME room") ? "No ME room" : "AE2 unavailable";
        text(g, "Rooms · " + rooms, 12, 42, 150);
        boolean ae2 = com.adventurersbag.compat.MeService.installed();
        if (ae2) text(g, "ME Network · " + network, 12, 67, 150);
        text(g, "Lost your bag?", 12, 92, 150);
        g.fill(10, 57, 260, 58, 0xFF555555);
        if (ae2) g.fill(10, 82, 260, 83, 0xFF555555);
        String notice = diagnosis ? (network.equals("Offline") ? "Check the ME interface, power, and channels." : "")
                : status.isBlank() ? "Checking bag status…" : status;
        if (!notice.isBlank()) {
            var lines = font.split(Component.literal(notice), 240);
            int start = Math.min(detailScroll, Math.max(0, lines.size() - 2));
            g.fill(10, 108, 260, 132, 0xFF555555);
            for (int i = start; i < Math.min(start + 2, lines.size()); i++)
                g.drawString(font, lines.get(i), 14, 111 + (i - start) * 10, 0xFFFFFFFF, false);
            if (lines.size() > 2) g.blitSprite(PICKER_THUMB, 253, 109, 6, 22);
        }
    }

    private List<net.minecraft.util.FormattedCharSequence> details() {
        String status = ClientState.error();
        if (status.isBlank()) status = ClientState.transferStatus(menu.containerId);
        if (page == Page.HELP) return font.split(Component.literal(helpStatus()), 240);
        return font.split(Component.literal(status), 242);
    }

    private int visibleLines() { return page == Page.REVIEW ? (tapePolicy != null && tapePolicy.visible ? 5 : 7) : page == Page.HELP ? 2 : page == Page.BAGS ? 2 : 1; }

    @Override protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        if (page != Page.BUY) text(g, "Bag Maker", 10, 6, 280);
        drawMerchantTab(g, myBagsTab, 10, VanillaBagIcons.BAG, "My Bags", bagPage(), mouseX, mouseY);
        drawMerchantTab(g, buyTab, 85, net.minecraft.world.item.Items.EMERALD.getDefaultInstance(), "Trades", page == Page.BUY, mouseX, mouseY);
        if (backupTab.visible) drawMerchantTab(g, backupTab, 166, net.minecraft.world.item.Items.WRITABLE_BOOK.getDefaultInstance(),
                "Bag Backups", page == Page.BACKUPS, mouseX, mouseY);
        var player = inventory.player;
        switch (page) {
            case BAGS -> {
                var bags = ClientState.shopBags(menu.containerId);
                if (menu.bagCount() == 0) {
                    text(g, "No bags yet", 136, 29, 118);
                    text(g, "Open Trades to buy one.", 136, 42, 128);
                }
                else if (menu.index() < bags.size()) {
                    var bag = bags.get(menu.index());
                    String count = bag.rooms() < 0 ? "Rooms unavailable"
                            : menu.setupPending() ? bag.rooms() + " of 4 starter rooms chosen" : bag.rooms() + " rooms";
                    VanillaBagIcons.draw(g, selectedBagIcon(), 136, 26, 14);
                    text(g, selectedName(), 153, 28, 111);
                    text(g, count, 136, 41, 118);
                }
            }
            case BUY -> { drawTradePage(g, player); return; }
            case HELP -> {
                VanillaBagIcons.draw(g, selectedBagIcon(), 10, 19, 14);
                text(g, "Troubleshoot " + selectedName(), 28, 23, 232);
                drawHelpBox(g);
                return;
            }
            case RECOVER -> {
                text(g, "Recover " + selectedName() + "?", 10, 28, 256);
                text(g, "A replacement will appear in your inventory.", 10, 48, 256);
                text(g, "Older copies of this bag will become invalid.", 10, 64, 256);
            }
            case SELL -> {
                VanillaBagIcons.draw(g, selectedBagIcon(), 136, 27, 16);
                text(g, (menu.saleRefundAvailable() ? "Sell " : "Remove ") + selectedName() + "?", 156, 31, 98);
                text(g, menu.saleRefundAvailable() ? "Refund: " + menu.saleRefundPrice().label() : "No refund", 136, 49, 118);
                text(g, "Deletes the bag, rooms,", 136, 66, 131);
                text(g, "and all contents.", 136, 78, 131);
                String error = ClientState.error();
                if (!error.isBlank() && !error.startsWith("Sale review: ")) {
                    var lines = font.split(Component.literal(error), 131);
                    for (int i = 0; i < Math.min(3, lines.size()); i++)
                        g.drawString(font, lines.get(i), 136, 96 + i * 10, 0x404040, false);
                }
                return;
            }
            case BACKUPS -> {
                text(g, "Import a Backup", 10, 20, 143);
                if (backups.isEmpty()) text(g, "No saved backups", 10, 42, 143);
                text(g, "Export a Bag", 136, 20, 118);
                if (menu.bagCount() == 0) text(g, "No bags to export", 136, 42, 131);

            }
            case REVIEW, DELETE -> {
                if (!backups.isEmpty()) text(g, backups.get(backupIndex).label(), 10, 25, 256);
                if (page == Page.DELETE) text(g, "Permanently delete this local backup file?", 10, 42, 256);
                else text(g, "Restores the bag and its rooms under your ownership.", 10, 40, 256);
            }
        }
        var lines = details();
        int shown = visibleLines();
        int start = Math.min(detailScroll, Math.max(0, lines.size() - shown));
        int y = page == Page.REVIEW ? 54 : bagPage() && page != Page.SELL ? 143 : 157;
        for (int i = start; i < Math.min(start + shown, lines.size()); i++)
            g.drawString(font, lines.get(i), 10, y + (i - start) * 10, 0x404040, false);
        if (lines.size() > shown && y + shown * 10 + font.lineHeight <= imageHeight)
            text(g, "Scroll for more", 171, y + shown * 10, 87);
    }
}
