package com.adventurersbag.client;

import com.adventurersbag.treasure.*;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = "adventurersbag", value = Dist.CLIENT)
public final class StructureMoveSelection {
    private StructureMoveSelection() {}
    private static final KeyMapping KEY = new KeyMapping("key.adventurersbag.move_pile",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, "key.categories.adventurersbag");
    private static TreasureTransport.Destination destination;
    private static BlockPos origin;
    private static Direction facing;
    private static int size = 3, maximumSize = StructureMovePlacement.maximumSize(false);
    private static boolean active, locked, waiting;
    private static boolean invalid;
    private static boolean leavePlants, dropUnsupported;
    private static BlockPos restoreLanding;
    private static boolean retryLanding;
    private static net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension;
    private static StructureMovePackets.Landing lastLanding;
    private static StructureMovePackets.Placement placement;
    private static long markerExpires;

    public static void registerKeys(RegisterKeyMappingsEvent event) {
        if (TreasureTransport.MANUAL_TRANSFERS_ENABLED) event.register(KEY);
        StructureMovePackets.receive = StructureMoveSelection::reply;
        StructureMovePackets.receivePlacement = preview -> {
            if (!active) return;
            waiting = false;
            var previous = restoreLanding;
            restoreLanding = null;
            placement = preview;
            if (previous != null) {
                int firstX = preview.chunkX() * 16, firstZ = preview.chunkZ() * 16;
                var clamped = new BlockPos(Math.clamp(previous.getX(), firstX, firstX + 16 - preview.size()),
                        previous.getY(), Math.clamp(previous.getZ(), firstZ, firstZ + 16 - preview.size()));
                if (clamped.getY() != preview.suggested().getY()) {
                    waiting = true;
                    PacketDistributor.sendToServer(new StructureMovePackets.ChoosePlacement(false, clamped, false));
                    return;
                }
                rememberPlacement(clamped);
            }
            if (retryLanding) {
                retryLanding = false;
                waiting = true;
                PacketDistributor.sendToServer(new StructureMovePackets.ChoosePlacement(true, placement.suggested(), dropUnsupported));
            } else showPlacement();
        };
        StructureMovePackets.receiveLanding = landing -> {
            lastLanding = landing;
            markerExpires = net.minecraft.Util.getMillis() + 5 * 60 * 1000L;
        };
    }

    public static void start() {
        if (!com.adventurersbag.treasure.TreasureConfig.allowsStructureMoves()) return;
        cancel();
        waiting = true;
        send(0);
    }

    private static void send(int action) {
        var d = destination;
        PacketDistributor.sendToServer(new StructureMovePackets.Request(action, origin == null ? BlockPos.ZERO : origin, size,
                d == null ? new UUID(0, 0) : d.bag(), d == null ? 0 : d.x(), d == null ? 0 : d.z()));
    }

    private static void cancel() {
        active = locked = waiting = invalid = leavePlants = dropUnsupported = false;
        restoreLanding = null;
        retryLanding = false;
        origin = null;
        facing = null;
        destination = null;
        placement = null;
    }

    static void rememberPlacement(BlockPos position) {
        if (placement == null) return;
        placement = new StructureMovePackets.Placement(placement.bagName(), placement.roomName(), placement.size(),
                placement.chunkX(), placement.chunkZ(), position, placement.heights(), placement.floorStates(), placement.validAnchors());
    }

    private static void showPlacement() {
        if (placement != null) Minecraft.getInstance().setScreen(new StructureMovePlacementScreen(placement, StructureMoveSelection::changeArea, StructureMoveSelection::cancel));
    }

    private static void changeArea() {
        waiting = invalid = false;
        Minecraft.getInstance().setScreen(null);
    }

    private static void reviewArea() {
        if (locked && origin != null && !waiting) {
            waiting = true;
            restoreLanding = placement == null ? null : placement.suggested();
            send(leavePlants ? StructureMovePackets.REVIEW_LEAVE_PLANTS : 1);
        }
    }

    private static void retryReview() {
        if (waiting || !locked || origin == null) return;
        retryLanding = placement != null;
        reviewArea();
    }

    static String leavePlantsLabel() {
        return leavePlants ? "Leave Plants: On" : "Leave Plants: Off";
    }

    static void toggleLeavePlants() {
        if (waiting) return;
        leavePlants = !leavePlants;
        reviewArea();
    }

    static boolean dropsUnsupported() { return dropUnsupported; }

    static void toggleDropUnsupported() { dropUnsupported = !dropUnsupported; }

    static Direction nudgeDirection(int key, boolean shift, Direction forward) {
        return switch (key) {
            case GLFW.GLFW_KEY_UP -> shift ? Direction.UP : forward;
            case GLFW.GLFW_KEY_DOWN -> shift ? Direction.DOWN : forward.getOpposite();
            case GLFW.GLFW_KEY_LEFT -> forward.getCounterClockWise();
            case GLFW.GLFW_KEY_RIGHT -> forward.getClockWise();
            case GLFW.GLFW_KEY_PAGE_UP -> Direction.UP;
            case GLFW.GLFW_KEY_PAGE_DOWN -> Direction.DOWN;
            default -> null;
        };
    }

    static boolean isEnter(int key) {
        return key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER;
    }

    static boolean enterIsDown(Minecraft client) {
        long window = client.getWindow().getWindow();
        return GLFW.glfwGetKey(window, GLFW.GLFW_KEY_ENTER) == GLFW.GLFW_PRESS
                || GLFW.glfwGetKey(window, GLFW.GLFW_KEY_KP_ENTER) == GLFW.GLFW_PRESS;
    }

    private static void reply(StructureMovePackets.Reply reply) {
        var client = Minecraft.getInstance();
        boolean wasWaiting = waiting;
        waiting = false;
        if (reply.stage() == 4) {
            if (destination == null || active || client.level == null || !(client.screen instanceof PileMenu)) return;
            maximumSize = Math.clamp(reply.maximumSize(), StructureMovePlacement.maximumSize(false),
                    StructureMovePlacement.maximumSize(true));
            size = Math.clamp(size, 3, maximumSize);
            active = true;
            dimension = client.level.dimension();
            client.options.keyAttack.setDown(false);
            client.options.keyUse.setDown(false);
            client.setScreen(null);
            return;
        }
        if (reply.stage() == 0) {
            if (!wasWaiting) return;
            if (client.player != null) client.player.closeContainer();
            if (reply.rooms().isEmpty()) {
                client.setScreen(new PileMenu("Move Structure", reply.message(), List.of(), false));
            } else {
                client.setScreen(new PileMenu("Choose Treasure Room", "", reply.rooms(), false));
            }
        } else if (!active && !(reply.stage() == -1 && wasWaiting)) {
            return;
        } else if (reply.stage() == 1) {
            client.setScreen(new PileMenu("Review Move", reply.message(), List.of(), true));
        } else if (reply.stage() == 2) {
            cancel();
            client.setScreen(new PileMenu("Structure Moved", reply.message(), List.of(), false));
        } else {
            invalid = true;
            restoreLanding = null;
            retryLanding = false;
            client.setScreen(new PileMenu("Structure Move Blocked", reply.message(), List.of(), false));
        }
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        var client = Minecraft.getInstance();
        while (KEY.consumeClick()) {
            if (client.player != null && client.screen == null) {
                if (active) {
                    if (locked) reviewArea();
                    else cancel();
                } else start();
            }
        }
        if (client.player == null || client.level == null || (active && dimension != client.level.dimension())) {
            cancel();
            return;
        }
        if (!active || client.screen != null) return;
        if (!locked) {
            var hit = client.player.pick(8, 0, false);
            origin = hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK
                    ? block.getBlockPos().offset(-(size / 2), 0, -(size / 2)) : null;
        }
        String message = waiting ? "Checking selection…"
                : origin == null ? "Aim at the bottom corner of the blocks to move · Esc cancels"
                : locked ? size + "³ · Arrows: move · PgUp/PgDn: height · +/−: size · P: " + leavePlantsLabel() + " · Enter: review"
                : size + " × " + size + " × " + size + " · Enter or left-click: lock · Scroll or +/−: size (3–" + maximumSize + ") · Esc: cancel";
        client.player.displayClientMessage(Component.literal(message), true);
    }

    @SubscribeEvent public static void mouse(InputEvent.MouseButton.Pre event) {
        var client = Minecraft.getInstance();
        if (!active || client.screen != null || client.player == null) return;
        event.setCanceled(true);
        if (event.getAction() != GLFW.GLFW_PRESS || waiting) return;
        if (event.getButton() == GLFW.GLFW_MOUSE_BUTTON_LEFT && origin != null) {
            locked = !locked;
            if (locked) facing = client.player.getDirection();
            invalid = false;
        }
        else if (event.getButton() == GLFW.GLFW_MOUSE_BUTTON_RIGHT && origin != null && locked) {
            reviewArea();
        }
    }

    @SubscribeEvent public static void key(InputEvent.Key event) {
        var client = Minecraft.getInstance();
        if (!active || event.getAction() == GLFW.GLFW_RELEASE) return;
        if (event.getKey() == GLFW.GLFW_KEY_ESCAPE && event.getAction() == GLFW.GLFW_PRESS
                && (client.screen == null || client.screen instanceof net.minecraft.client.gui.screens.PauseScreen)) {
            cancel();
            if (client.screen != null) client.setScreen(null);
            return;
        }
        if (client.screen != null || client.player == null || waiting || origin == null) return;
        if (locked && event.getKey() == GLFW.GLFW_KEY_P && event.getAction() == GLFW.GLFW_PRESS) {
            toggleLeavePlants();
            return;
        }
        if (isEnter(event.getKey()) && event.getAction() == GLFW.GLFW_PRESS) {
            if (locked) reviewArea();
            else {
                facing = client.player.getDirection();
                locked = true;
            }
        } else if (event.getKey() == GLFW.GLFW_KEY_EQUAL || event.getKey() == GLFW.GLFW_KEY_KP_ADD) {
            size = Math.min(size + 1, maximumSize);
            invalid = false;
        } else if (event.getKey() == GLFW.GLFW_KEY_MINUS || event.getKey() == GLFW.GLFW_KEY_KP_SUBTRACT) {
            size = Math.max(size - 1, 3);
            invalid = false;
        } else if (locked) {
            var direction = nudgeDirection(event.getKey(), (event.getModifiers() & GLFW.GLFW_MOD_SHIFT) != 0, facing);
            if (direction != null) {
                BlockPos moved = origin.relative(direction);
                if (moved.distSqr(client.player.blockPosition()) <= 100) {
                    origin = moved;
                    invalid = false;
                }
            }
        }
    }

    @SubscribeEvent public static void scroll(InputEvent.MouseScrollingEvent event) {
        var client = Minecraft.getInstance();
        if (!active || client.screen != null) return;
        event.setCanceled(true);
        invalid = false;
        int amount = (int) Math.signum(event.getScrollDeltaY());
        if (!locked) size = Math.clamp(size + amount, 3, maximumSize);
        else if (origin != null && client.player != null) {
            BlockPos moved = client.player.isShiftKeyDown() ? origin.above(amount)
                    : origin.relative(client.player.getDirection(), amount);
            if (moved.distSqr(client.player.blockPosition()) <= 100) origin = moved;
        }
    }

    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        var client = Minecraft.getInstance();
        boolean delivered = lastLanding != null && client.level != null
                && client.level.dimension().location().equals(lastLanding.dimension())
                && net.minecraft.Util.getMillis() < markerExpires;
        if ((!active || origin == null) && !delivered) return;
        PoseStack pose = event.getPoseStack();
        var camera = event.getCamera().getPosition();
        pose.pushPose();
        pose.translate(-camera.x, -camera.y, -camera.z);
        var buffers = client.renderBuffers().bufferSource();
        if (active && origin != null) LevelRenderer.renderLineBox(pose, buffers.getBuffer(RenderType.lines()),
                new AABB(origin.getX(), origin.getY(), origin.getZ(),
                        origin.getX() + size, origin.getY() + size, origin.getZ() + size).inflate(0.002),
                1f, invalid ? 0.12f : locked ? 0.55f : 1f, invalid ? 0.12f : locked ? 0.12f : 1f, 1f);
        if (delivered && lastLanding.size() >= 3 && lastLanding.size() <= 8) {
            var pos = lastLanding.position();
            int extent = lastLanding.size();
            LevelRenderer.renderLineBox(pose, buffers.getBuffer(RenderType.lines()),
                    new AABB(pos.getX(), pos.getY(), pos.getZ(), pos.getX() + extent, pos.getY() + extent,
                            pos.getZ() + extent).inflate(0.01), 1f, 0.55f, 0.12f, 1f);
        }
        buffers.endBatch(RenderType.lines());
        pose.popPose();
    }

    private static final class PileMenu extends Screen {
        private final String message;
        private final List<TreasureTransport.Destination> rooms;
        private final boolean review;
        private int first, messageRow;
        private boolean enterHeld;
        private int left, top;

        private PileMenu(String title, String message, List<TreasureTransport.Destination> rooms, boolean review) {
            super(Component.literal(title));
            this.message = message;
            this.rooms = rooms;
            this.review = review;
        }
        @Override public boolean isPauseScreen() { return false; }
        @Override public void renderBackground(GuiGraphics g, int mx, int my, float tick) {
            // The panel paints its background before its labels and controls.
        }
        @Override protected void init() {
            if (review) enterHeld = enterIsDown(minecraft);
            left = (width - 276) / 2;
            top = (height - 166) / 2;
            for (int row = 0; row < 5 && first + row < rooms.size(); row++) {
                var room = rooms.get(first + row);
                add(10, 27 + row * 20, 249, room.label(), () -> {
                    if (waiting) return;
                    destination = room;
                    origin = null;
                    locked = false;
                    waiting = true;
                    send(3);
                });
            }
            if (!rooms.isEmpty()) {
                if (first > 0) add(10, 139, 70, "Previous", () -> { first = Math.max(0, first - 5); rebuildWidgets(); });
                if (first + 5 < rooms.size()) add(84, 139, 70, "Next", () -> { first += 5; rebuildWidgets(); });
            } else if (active) {
                add(10, 139, 74, "Edit Source", StructureMoveSelection::changeArea);
                if (placement != null)
                    add(88, 139, 78, "Edit Landing", StructureMoveSelection::showPlacement);
                if (review) add(170, 139, 96, "Move Structure", this::movePile);
                else {
                    add(170, 139, 96, "Retry Review", StructureMoveSelection::retryReview);
                    if (locked) add(10, 115, 108, leavePlantsLabel(), StructureMoveSelection::toggleLeavePlants);
                    add(190, 115, 76, "Cancel", this::closeTransfer);
                }
            } else {
                add(175, 139, 90, title.getString().equals("Structure Moved") ? "Done" : "Cancel", this::closeTransfer);
            }
        }
        private void closeTransfer() {
            cancel();
            minecraft.setScreen(null);
        }
        private void add(int x, int y, int width, String text, Runnable action) {
            var fitted = font.width(text) > width - 8
                    ? font.plainSubstrByWidth(text, width - 8 - font.width("…")) + "…" : text;
            var button = addRenderableWidget(Button.builder(Component.literal(fitted), b -> action.run())
                    .bounds(left + x, top + y, width, 18).build());
            button.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(text)));
        }
        private void movePile() {
            if (waiting) return;
            waiting = true;
            send(2);
            minecraft.setScreen(null);
        }

        private int visibleMessageRows() { return active && !review ? 7 : 9; }

        private boolean scrollMessage(int offset) {
            if (!rooms.isEmpty()) return false;
            int maximumRow = Math.max(0, font.split(Component.literal(message), 250).size() - visibleMessageRows());
            if (maximumRow == 0) return false;
            messageRow = Math.clamp(messageRow + offset, 0, maximumRow);
            return true;
        }

        @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
            return (vertical != 0 && scrollMessage(vertical > 0 ? -1 : 1))
                    || super.mouseScrolled(x, y, horizontal, vertical);
        }

        @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
            if (key == GLFW.GLFW_KEY_PAGE_UP && scrollMessage(-visibleMessageRows())) return true;
            if (key == GLFW.GLFW_KEY_PAGE_DOWN && scrollMessage(visibleMessageRows())) return true;
            if (review && isEnter(key) && (enterHeld || getFocused() == null)) {
                if (!enterHeld) movePile();
                enterHeld = true;
                return true;
            }
            return super.keyPressed(key, scanCode, modifiers);
        }

        @Override public boolean keyReleased(int key, int scanCode, int modifiers) {
            if (isEnter(key)) enterHeld = false;
            return super.keyReleased(key, scanCode, modifiers);
        }

        @Override public void onClose() {
            if (active) {
                if (placement != null) showPlacement();
                else changeArea();
            } else closeTransfer();
        }
        @Override public void render(GuiGraphics g, int mx, int my, float tick) {
            renderTransparentBackground(g);
            BagMakerScreen.drawMerchantFrame(g, left, top);
            var heading = !rooms.isEmpty() && waiting ? Component.literal("Checking structure size limit…") : title;
            g.drawString(font, heading, left + 10, top + 10, 0x404040, false);
            if (rooms.isEmpty()) {
                var lines = font.split(Component.literal(message), 250);
                int rows = visibleMessageRows();
                if (lines.size() > rows)
                    g.drawString(font, "Scroll · PgUp/PgDn", left + 172, top + 10, 0x404040, false);
                for (int i = 0; i < rows && i + messageRow < lines.size(); i++)
                    g.drawString(font, lines.get(i + messageRow), left + 12, top + 29 + i * 11, 0x404040, false);
            }
            super.render(g, mx, my, tick);
        }
    }
}
