package com.adventurersbag.client;

import com.adventurersbag.equipment.ShoulderBag;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = "adventurersbag", value = Dist.CLIENT)
public final class ShoulderBagControls {
    private static final KeyMapping REVEAL = new KeyMapping("key.adventurersbag.shoulder_slot",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_V, "key.categories.adventurersbag");
    private static final KeyMapping OPEN = new KeyMapping("key.adventurersbag.open_shoulder_bag",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_B, "key.categories.adventurersbag");
    private static final KeyMapping ENTER = new KeyMapping("key.adventurersbag.enter_bag",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, "key.categories.adventurersbag");
    private static Screen visibleOn;
    private static int shoulderClick = -1;
    private static CreativeDrag creativeDrag;
    private static CreativeDrag pendingDrop;
    private static boolean creativePickedUp;
    private static boolean pickingUpEquipped;
    private static boolean pendingRemoval;
    private static final net.minecraft.resources.ResourceLocation EMPTY_SLOT =
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("adventurersbag", "textures/slot/shoulder_slot.png");

    private record CreativeDrag(double x, double y, int slot, int slotX, int slotY, java.util.UUID bag,
                                net.minecraft.world.item.ItemStack stack) {}

    private ShoulderBagControls() {}

    static void registerKeys(RegisterKeyMappingsEvent event) {
        event.register(REVEAL);
        event.register(OPEN);
        event.register(ENTER);
    }

    @SubscribeEvent
    public static void bagTooltip(net.neoforged.neoforge.event.entity.player.ItemTooltipEvent event) {
        if (!(event.getItemStack().getItem() instanceof com.adventurersbag.item.BagItem)) return;
        if (ShoulderBag.nativeSlotEnabled() && !REVEAL.isUnbound())
            event.getToolTip().add(Component.literal("Shoulder slot in inventory: ")
                    .append(REVEAL.getTranslatedKeyMessage()).withStyle(net.minecraft.ChatFormatting.GRAY));
        if (!OPEN.isUnbound())
            event.getToolTip().add(Component.literal("Open equipped bag: ")
                    .append(OPEN.getTranslatedKeyMessage()).withStyle(net.minecraft.ChatFormatting.GRAY));
    }

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.HIGHEST)
    public static void keyPressed(ScreenEvent.KeyPressed.Pre event) {
        if (OPEN.matches(event.getKeyCode(), event.getScanCode()) && event.getScreen() instanceof BagScreen) {
            if (event.getScreen().getFocused() instanceof net.minecraft.client.gui.components.EditBox edit && edit.canConsumeInput()) return;
            consumeAll(OPEN);
            SophisticatedBagKeys.suppressSharedClick(OPEN);
            if (Minecraft.getInstance().player != null) Minecraft.getInstance().player.closeContainer();
            event.setCanceled(true);
            return;
        }
        if (!isInventory(event.getScreen())) return;
        if (ShoulderBag.nativeSlotEnabled() && REVEAL.matches(event.getKeyCode(), event.getScanCode())) {
            toggle(event.getScreen());
            event.setCanceled(true);
        } else if (OPEN.matches(event.getKeyCode(), event.getScanCode())) {
            var screen = (AbstractContainerScreen<?>) event.getScreen();
            var slot = screen.getSlotUnderMouse();
            var player = Minecraft.getInstance().player;
            if (player == null) return;
            if (slot != null && slot.container == player.getInventory() && isBag(slot.getItem())) {
                consumeAll(OPEN);
                SophisticatedBagKeys.suppressSharedClick(OPEN);
                send(ShoulderBag.OPEN_SLOT_BASE + slot.getSlotIndex());
                event.setCanceled(true);
            } else if (slot != null && SophisticatedBagKeys.shared(OPEN) && SophisticatedBagKeys.isBackpack(slot.getItem())) {
                consumeAll(OPEN); // Let Sophisticated Backpacks open the explicitly hovered bag.
            } else if (preferOurBag()) {
                consumeAll(OPEN);
                SophisticatedBagKeys.suppressSharedClick(OPEN);
                send(2);
                event.setCanceled(true);
            } else consumeAll(OPEN);
        }
    }

    private static boolean isBag(net.minecraft.world.item.ItemStack stack) {
        return stack.getItem() instanceof com.adventurersbag.item.BagItem
                && com.adventurersbag.item.BagItem.getBagId(stack) != null;
    }

    private static boolean preferOurBag() {
        var player = Minecraft.getInstance().player;
        return player != null && SophisticatedBagKeys.preferOurs(OPEN, player,
                com.adventurersbag.equipment.BagSelection.choose(player, ShoulderBagControls::isBag));
    }

    private static boolean consumeAll(KeyMapping key) {
        boolean clicked = false;
        while (key.consumeClick()) clicked = true;
        return clicked;
    }

    private static boolean isInventory(Screen screen) {
        return screen instanceof InventoryScreen
                || screen instanceof CreativeModeInventoryScreen creative && creative.isInventoryOpen();
    }

    private static void toggle(Screen screen) {
        visibleOn = visibleOn == screen ? null : screen;
        if (visibleOn != null) send(0);
        else clearCreativePickup();
    }

    @SubscribeEvent
    public static void closing(ScreenEvent.Closing event) {
        if (event.getScreen() == visibleOn) visibleOn = null;
        acknowledgeDrop();
        shoulderClick = -1;
        clearCreativePickup();
    }

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.HIGHEST)
    public static void tick(ClientTickEvent.Post event) {
        var client = Minecraft.getInstance();
        boolean travel = consumeAll(ENTER);
        boolean open = consumeAll(OPEN);
        if (client.screen != null || client.player == null) return;
        if (travel) {
            SophisticatedBagKeys.suppressSharedClick(ENTER);
            send(ShoulderBag.ENTER_BAG);
        } else if (open && preferOurBag()) {
            SophisticatedBagKeys.suppressSharedClick(OPEN);
            send(2);
        }
    }

    @SubscribeEvent
    public static void render(ScreenEvent.Render.Post event) {
        if (event.getScreen() != visibleOn || !isInventory(event.getScreen())) return;
        var screen = (AbstractContainerScreen<?>) event.getScreen();
        var client = Minecraft.getInstance();
        if (client.player == null) return;
        int x = slotX(screen);
        int y = screen.getGuiTop() + 8;
        var graphics = event.getGuiGraphics();
        graphics.fill(x, y, x + 18, y + 18, 0xFF373737);
        graphics.fill(x + 1, y + 1, x + 17, y + 17, 0xFF8B8B8B);
        var equipped = ShoulderBag.get(client.player);
        var stack = pickingUpEquipped || pendingRemoval ? net.minecraft.world.item.ItemStack.EMPTY : equipped;
        if (stack.isEmpty()) {
            graphics.blit(EMPTY_SLOT, x + 1, y + 1, 16, 16, 0, 0, 32, 32, 32, 32);
        } else {
            VanillaBagIcons.draw(graphics, stack, x + 1, y + 1, 16);
        }
        if (pickingUpEquipped) {
            graphics.pose().pushPose();
            graphics.pose().translate(0, 0, 400);
            graphics.renderItem(equipped, event.getMouseX() - 8, event.getMouseY() - 8);
            graphics.pose().popPose();
            return;
        }
        var maskedSource = creativeDrag != null ? creativeDrag : pendingDrop;
        if (maskedSource != null) {
            // The server keeps the source stack until the drop is committed.
            // Draw its slot as empty while the cursor represents that stack.
            int sourceX = screen.getGuiLeft() + maskedSource.slotX();
            int sourceY = screen.getGuiTop() + maskedSource.slotY();
            graphics.pose().pushPose();
            graphics.pose().translate(0, 0, 400);
            graphics.fill(sourceX, sourceY, sourceX + 16, sourceY + 16, 0xFF8B8B8B);
            graphics.flush();
            if (creativeDrag != null) {
                graphics.renderItem(creativeDrag.stack(), event.getMouseX() - 8, event.getMouseY() - 8);
            }
            graphics.pose().popPose();
            return;
        }
        if (!inside(event.getMouseX(), event.getMouseY(), x, y)) return;
        if (stack.isEmpty()) {
            graphics.renderTooltip(client.font, Component.literal("Place an Adventurer's Bag here"),
                    event.getMouseX(), event.getMouseY());
        } else {
            graphics.renderTooltip(client.font, stack, event.getMouseX(), event.getMouseY());
        }
    }

    @SubscribeEvent
    public static void click(ScreenEvent.MouseButtonPressed.Pre event) {
        if (event.getScreen() != visibleOn || !isInventory(event.getScreen())) return;
        var screen = (AbstractContainerScreen<?>) event.getScreen();
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        if (pendingDrop != null || pendingRemoval) {
            shoulderClick = event.getButton();
            event.setCanceled(true);
            return;
        }
        if (pickingUpEquipped) {
            if (event.getButton() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                if (overShoulder(screen, event.getMouseX(), event.getMouseY())) {
                    pickingUpEquipped = false;
                } else {
                    var target = inventorySlotAt(screen, player, event.getMouseX(), event.getMouseY());
                    var bag = com.adventurersbag.item.BagItem.getBagId(ShoulderBag.get(player));
                    if (target != null && !target.hasItem() && bag != null) {
                        pendingRemoval = true;
                        PacketDistributor.sendToServer(new ShoulderBag.PlaceEquipped(target.getSlotIndex(), bag));
                        pickingUpEquipped = false;
                    }
                }
            }
            shoulderClick = event.getButton();
            event.setCanceled(true);
            return;
        }
        if (overShoulder(screen, event.getMouseX(), event.getMouseY())) {
            if (event.getButton() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                if (Screen.hasShiftDown() && creativeDrag == null) {
                    pendingRemoval = !ShoulderBag.get(player).isEmpty() && player.inventoryMenu.getCarried().isEmpty();
                    send(4);
                } else if (creativePickedUp) {
                    sendDrop(creativeDrag, false);
                    clearCreativePickup();
                } else if (screen instanceof CreativeModeInventoryScreen) {
                    if (player.inventoryMenu.getCarried().isEmpty() && !ShoulderBag.get(player).isEmpty()) {
                        pickingUpEquipped = true;
                    }
                } else {
                    pendingRemoval = !ShoulderBag.get(player).isEmpty() && player.inventoryMenu.getCarried().isEmpty();
                    send(1);
                }
            }
            shoulderClick = event.getButton();
            event.setCanceled(true);
            return;
        }
        if (creativePickedUp) {
            var pickup = creativeDrag;
            clearCreativePickup();
            screen.mouseClicked(pickup.x(), pickup.y(), GLFW.GLFW_MOUSE_BUTTON_LEFT);
            screen.mouseReleased(pickup.x(), pickup.y(), GLFW.GLFW_MOUSE_BUTTON_LEFT);
            return;
        }
        boolean quickMove = Screen.hasShiftDown();
        if (event.getButton() != GLFW.GLFW_MOUSE_BUTTON_LEFT
                || !player.inventoryMenu.getCarried().isEmpty()
                || (!quickMove && !(screen instanceof CreativeModeInventoryScreen))
                || (quickMove && !ShoulderBag.get(player).isEmpty())) return;
        var slot = inventorySlotAt(screen, player, event.getMouseX(), event.getMouseY());
        if (slot == null) return;
        var bag = com.adventurersbag.item.BagItem.getBagId(slot.getItem());
        if (bag == null) return;
        var pickup = new CreativeDrag(event.getMouseX(), event.getMouseY(),
                slot.getSlotIndex(), slot.x, slot.y, bag, slot.getItem().copy());
        if (quickMove) {
            sendDrop(pickup, true);
            shoulderClick = event.getButton();
        } else creativeDrag = pickup;
        event.setCanceled(true);
    }

    private static net.minecraft.world.inventory.Slot inventorySlotAt(AbstractContainerScreen<?> screen,
            net.minecraft.world.entity.player.Player player, double mouseX, double mouseY) {
        for (var slot : screen.getMenu().slots) {
            int x = screen.getGuiLeft() + slot.x;
            int y = screen.getGuiTop() + slot.y;
            if (slot.isActive() && slot.container == player.getInventory() && slot.getSlotIndex() < 36
                    && mouseX >= x && mouseX < x + 16 && mouseY >= y && mouseY < y + 16) return slot;
        }
        return null;
    }

    @SubscribeEvent
    public static void drag(ScreenEvent.MouseDragged.Pre event) {
        if (creativeDrag != null && !creativePickedUp && event.getMouseButton() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void release(ScreenEvent.MouseButtonReleased.Pre event) {
        if (event.getButton() == shoulderClick) {
            shoulderClick = -1;
            event.setCanceled(true);
            return;
        }
        if (event.getButton() != GLFW.GLFW_MOUSE_BUTTON_LEFT
                || !(event.getScreen() instanceof AbstractContainerScreen<?> screen)) return;
        boolean drop = screen == visibleOn && isInventory(screen)
                && overShoulder(screen, event.getMouseX(), event.getMouseY());
        if (creativeDrag != null && !creativePickedUp) {
            if (drop) {
                sendDrop(creativeDrag, false);
                clearCreativePickup();
            } else {
                creativePickedUp = true;
            }
            event.setCanceled(true);
        } else if (drop && screen instanceof InventoryScreen) {
            var player = Minecraft.getInstance().player;
            if (player != null && com.adventurersbag.item.BagItem.getBagId(player.inventoryMenu.getCarried()) != null) {
                send(1);
                event.setCanceled(true);
            }
        }
    }

    private static void clearCreativePickup() {
        creativeDrag = null;
        creativePickedUp = false;
        pickingUpEquipped = false;
    }

    public static void acknowledgeDrop() {
        pendingDrop = null;
        pendingRemoval = false;
    }

    private static void sendDrop(CreativeDrag pickup, boolean quickMove) {
        pendingDrop = pickup;
        PacketDistributor.sendToServer(new ShoulderBag.Drop(pickup.slot(), pickup.bag(), quickMove));
    }

    private static boolean overShoulder(AbstractContainerScreen<?> screen, double x, double y) {
        return inside(x, y, slotX(screen), screen.getGuiTop() + 8);
    }

    private static int slotX(AbstractContainerScreen<?> screen) {
        return screen.getGuiLeft() + (screen instanceof CreativeModeInventoryScreen ? 132 : 78);
    }

    private static boolean inside(double mouseX, double mouseY, int x, int y) {
        return mouseX >= x && mouseX < x + 18 && mouseY >= y && mouseY < y + 18;
    }

    private static void send(int action) {
        PacketDistributor.sendToServer(new ShoulderBag.Request(action));
    }
}
