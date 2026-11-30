package com.adventurersbag.client;

import com.adventurersbag.treasure.StructureMovePackets;
import com.adventurersbag.treasure.StructureMovePlacement;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** Remote floor plan: selecting a destination never teleports the player or edits blocks. */
final class StructureMovePlacementScreen extends Screen {
    private static final int CELL = 7, MAP_X = 10, MAP_Y = 27, RIGHT = 134, RIGHT_WIDTH = 132;
    private static final int FITS = 0xFF66FF99, BLOCKED = 0xFFFF7770, SELECTED = 0xFFFFCC55;
    private final StructureMovePackets.Placement preview;
    private final Runnable adjustSource, cancel;
    private final BitSet valid = new BitSet(256);
    private final FlatBlockPreview.Tile[] tiles = new FlatBlockPreview.Tile[256];
    private final int[] anchors = new int[256];
    private int left, top, selected = -1;
    private boolean pending, enterHeld;
    private Button review;

    StructureMovePlacementScreen(StructureMovePackets.Placement preview, Runnable adjustSource, Runnable cancel) {
        super(Component.literal("Choose Landing Spot"));
        this.preview = preview;
        this.adjustSource = adjustSource;
        this.cancel = cancel;
        for (int index : preview.validAnchors()) if (index >= 0 && index < 256) valid.set(index);
        var cache = new HashMap<Integer, FlatBlockPreview.Tile>();
        for (int index = 0; index < Math.min(256, preview.floorStates().length); index++) {
            int state = preview.floorStates()[index];
            tiles[index] = cache.computeIfAbsent(state, id -> FlatBlockPreview.resolve(Block.stateById(id)));
        }
        for (int index = 0; index < 256; index++) anchors[index] = StructureMovePlacement.anchorForCell(index, preview.size(), valid);
        int suggested = (preview.suggested().getZ() & 15) * 16 + (preview.suggested().getX() & 15);
        selected = suggested;
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics g, int x, int y, float tick) { }

    @Override protected void init() {
        enterHeld = StructureMoveSelection.enterIsDown(minecraft);
        left = (width - 276) / 2;
        top = (height - 166) / 2;
        int floor = Arrays.binarySearch(preview.heights(), preview.suggested().getY());
        int below = floor >= 0 ? floor - 1 : -floor - 2;
        int above = floor >= 0 ? floor + 1 : -floor - 1;
        button(RIGHT, 77, 64, "Floor Below", () -> changeHeight(preview.heights()[below])).active = below >= 0;
        button(RIGHT + 66, 77, 66, "Floor Above", () -> changeHeight(preview.heights()[above]))
                .active = above < preview.heights().length;
        button(10, 142, 112, "Change Area", adjustSource);
        button(RIGHT, 96, RIGHT_WIDTH, StructureMoveSelection.leavePlantsLabel(), StructureMoveSelection::toggleLeavePlants)
                .setTooltip(net.minecraft.client.gui.components.Tooltip.create(
                        Component.literal("Leave plants and blocks already missing support at the source.")));
        var drop = button(RIGHT, 115, RIGHT_WIDTH, dropLabel(), () -> {
            StructureMoveSelection.toggleDropUnsupported();
            rebuildWidgets();
        });
        drop.setTooltip(Tooltip.create(Component.literal("Let unsupported blocks such as torches break on arrival. Check the affected blocks before moving.")));
        review = button(RIGHT, 142, RIGHT_WIDTH, "Review Move", this::reviewPlacement);
    }

    private static String dropLabel() {
        return StructureMoveSelection.dropsUnsupported() ? "Drop Unsupported: On" : "Drop Unsupported: Off";
    }

    private void reviewPlacement() {
        if (pending || !review.active) return;
        pending = true;
        disableButtons();
        PacketDistributor.sendToServer(new StructureMovePackets.ChoosePlacement(true, position(selected), StructureMoveSelection.dropsUnsupported()));
    }

    private Button button(int x, int y, int w, String text, Runnable action) {
        var button = addRenderableWidget(Button.builder(Component.literal(text), b -> action.run())
                .bounds(left + x, top + y, w, 18).build());
        button.setTooltip(Tooltip.create(Component.literal(text)));
        return button;
    }

    private void disableButtons() {
        children().forEach(child -> { if (child instanceof Button button) button.active = false; });
    }

    private void changeHeight(int height) {
        if (pending) return;
        pending = true;
        disableButtons();
        var anchor = position(selected);
        PacketDistributor.sendToServer(new StructureMovePackets.ChoosePlacement(false,
                new BlockPos(anchor.getX(), height, anchor.getZ()), false));
    }

    private void select(int anchor) {
        selected = anchor;
        StructureMoveSelection.rememberPlacement(position(anchor));
    }

    @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (StructureMoveSelection.isEnter(key) && (enterHeld || getFocused() == null)) {
            if (!enterHeld) reviewPlacement();
            enterHeld = true;
            return true;
        }
        var direction = StructureMoveSelection.nudgeDirection(key, (modifiers & GLFW.GLFW_MOD_SHIFT) != 0, Direction.NORTH);
        if (direction == null) return super.keyPressed(key, scanCode, modifiers);
        if (pending) return true;
        if (direction.getAxis().isVertical()) {
            changeHeight(preview.suggested().getY() + direction.getStepY());
        } else {
            int x = selected % 16 + direction.getStepX();
            int z = selected / 16 + direction.getStepZ();
            int last = 16 - preview.size();
            if (x >= 0 && z >= 0 && x <= last && z <= last) select(z * 16 + x);
        }
        return true;
    }

    @Override public boolean keyReleased(int key, int scanCode, int modifiers) {
        if (StructureMoveSelection.isEnter(key)) enterHeld = false;
        return super.keyReleased(key, scanCode, modifiers);
    }

    private BlockPos position(int index) {
        return new BlockPos(preview.chunkX() * 16 + index % 16, preview.suggested().getY(), preview.chunkZ() * 16 + index / 16);
    }

    private int tileAt(double x, double y) {
        int dx = (int) Math.floor(x - left - MAP_X), dy = (int) Math.floor(y - top - MAP_Y);
        return dx < 0 || dy < 0 || dx >= CELL * 16 || dy >= CELL * 16 ? -1 : dy / CELL * 16 + dx / CELL;
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        int index = tileAt(x, y);
        if (index >= 0 && button == 0) {
            int anchor = anchors[index];
            if (!pending && anchor >= 0) {
                select(anchor);
            }
            return true;
        }
        return super.mouseClicked(x, y, button);
    }

    @Override public void onClose() {
        cancel.run();
        super.onClose();
    }

    @Override public void render(GuiGraphics g, int mx, int my, float tick) {
        renderTransparentBackground(g);
        BagMakerScreen.drawMerchantFrame(g, left, top);
        g.drawString(font, title, left + 10, top + 9, 0x404040, false);
        g.drawString(font, "N ↑", left + MAP_X + 47, top + 18, 0x404040, false);
        line(g, "Arrows · move selection", 8, RIGHT_WIDTH);
        line(g, "Shift + ↑/↓ · adjust height", 18, RIGHT_WIDTH);
        g.fill(left + MAP_X - 1, top + MAP_Y - 1, left + MAP_X + 113, top + MAP_Y + 113, 0xFF333333);
        for (int index = 0; index < 256; index++) {
            int x = left + MAP_X + (index % 16) * CELL, y = top + MAP_Y + (index / 16) * CELL;
            g.fill(x, y, x + CELL, y + CELL, 0xFF555555);
            if (tiles[index] != null) tiles[index].draw(g, x, y, CELL);
        }
        int hovered = tileAt(mx, my);
        int hoverAnchor = hovered < 0 ? -1 : anchors[hovered];
        // Hover is a temporary green/red preview; the gold selection remains visible.
        if (hoverAnchor >= 0) footprint(g, hoverAnchor, valid.get(hoverAnchor) ? FITS : BLOCKED, false);
        footprint(g, selected, valid.get(selected) ? SELECTED : BLOCKED, true);

        line(g, "Bag: " + preview.bagName(), 27, RIGHT_WIDTH);
        line(g, preview.roomName(), 39, RIGHT_WIDTH);
        line(g, "Size: " + preview.size() + " × " + preview.size() + " × " + preview.size(), 53, RIGHT_WIDTH);
        line(g, "Placement height: " + preview.suggested().getY(), 65, RIGHT_WIDTH);

        g.fill(left + RIGHT, top + 135, left + RIGHT + 5, top + 140, valid.get(selected) ? SELECTED : BLOCKED);
        String selectedText = pending ? "Checking…" : (valid.get(selected) ? "Selected: " : "Blocked: ") + position(selected).toShortString();
        fitted(g, selectedText, RIGHT + 8, 134, RIGHT_WIDTH - 8);
        super.render(g, mx, my, tick);
        if (hoverAnchor >= 0) {
            String text = position(hoverAnchor).toShortString() + " · " + (valid.get(hoverAnchor)
                    ? "Click to select · Gold outline = selected spot" : "Blocked · Try another spot or height");
            g.renderTooltip(font, font.split(Component.literal(text), 220), mx, my);
        } else if (mx >= left + RIGHT && mx < left + RIGHT + RIGHT_WIDTH) {
            if (my >= top + 27 && my < top + 37) g.renderTooltip(font, Component.literal("Bag: " + preview.bagName()), mx, my);
            else if (my >= top + 39 && my < top + 49) g.renderTooltip(font, Component.literal(preview.roomName()), mx, my);
            else if (my >= top + 130 && my < top + 140) g.renderTooltip(font, Component.literal(selectedText), mx, my);
        }
    }

    private void footprint(GuiGraphics g, int anchor, int color, boolean selected) {
        int x = left + MAP_X + anchor % 16 * CELL, y = top + MAP_Y + anchor / 16 * CELL;
        int size = preview.size() * CELL;
        g.fill(x, y, x + size, y + size, (color & 0xFFFFFF) | (selected ? 0x22000000 : 0x44000000));
        g.renderOutline(x, y, size, size, color);
        if (selected) {
            // Double border and corner brackets distinguish a chosen spot without color alone.
            g.renderOutline(x + 1, y + 1, size - 2, size - 2, 0xCC202020);
            g.fill(x, y, x + 4, y + 2, color);
            g.fill(x, y, x + 2, y + 4, color);
            g.fill(x + size - 4, y + size - 2, x + size, y + size, color);
            g.fill(x + size - 2, y + size - 4, x + size, y + size, color);
        }
    }

    private void line(GuiGraphics g, String text, int y, int width) { fitted(g, text, RIGHT, y, width); }

    private void fitted(GuiGraphics g, String text, int x, int y, int width) {
        String label = font.width(text) <= width ? text : font.plainSubstrByWidth(text, width - font.width("…")) + "…";
        g.drawString(font, label, left + x, top + y, 0x404040, false);
    }
}
