package com.adventurersbag.client;

import com.adventurersbag.AdventurersBagMod;
import com.adventurersbag.item.BagItem;
import com.adventurersbag.treasure.TreasurePackets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import org.lwjgl.glfw.GLFW;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid=AdventurersBagMod.MOD_ID, value=Dist.CLIENT)
public final class TreasureClientEvents {
    private static TreasureIconButton button, fluidButton;
    private static AbstractContainerScreen<?> buttonScreen;
    private static int availableMenu = -1;
    private static boolean supported;
    private static boolean selectingSlot;
    private static boolean consumeSlotRelease;
    private static String transferStatus = "";
    private static long statusUntil;
    static {
        TreasurePackets.showAvailability=packet->{
            availableMenu=packet.menuId(); supported=packet.supported();
            var client=Minecraft.getInstance();
            if (button != null && client.screen == buttonScreen && buttonScreen.getMenu().containerId == availableMenu
                    && !com.adventurersbag.compat.SophisticatedStorageAccess.isStorageMenu(buttonScreen.getMenu()))
                button.visible = supported;
        };
    }
    private TreasureClientEvents() { }

    private static boolean supportsScreen(net.minecraft.client.gui.screens.Screen screen) {
        return screen instanceof BagScreen || screen instanceof ContainerScreen
                || screen instanceof net.minecraft.client.gui.screens.inventory.ShulkerBoxScreen
                || screen instanceof AbstractContainerScreen<?> container
                && com.adventurersbag.compat.SophisticatedStorageAccess.isStorageMenu(container.getMenu());
    }
    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST) public static void init(ScreenEvent.Init.Post event) {
        if (!com.adventurersbag.treasure.TreasureConfig.allowsTreasureTransfers()) return;
        if (!supportsScreen(event.getScreen())) return;
        var client=Minecraft.getInstance();
        if (client.player==null) return;
        var screen = (AbstractContainerScreen<?>) event.getScreen();
        boolean sophisticated = com.adventurersbag.compat.SophisticatedStorageAccess.isStorageMenu(screen.getMenu());
        if (!sophisticated && !hasBag(client.player)) return;
        TreasurePackets.showOptions=options->{
            if(client.player==null || client.player.containerMenu.containerId!=options.menuId())return;
            var currentScreen=client.screen;
            if (!supportsScreen(currentScreen)) return;
            if(currentScreen instanceof BagScreen bag)bag.openTreasure(options);
            else if(options.destinations().size()==1) {
                var d=options.destinations().getFirst();
                PacketDistributor.sendToServer(new TreasurePackets.Transfer(options.menuId(),d.slot(),d.bag(),d.x(),d.z(),1));
            } else client.setScreen(new TreasureScreen(currentScreen,options,true));
        };
        TreasurePackets.showResult=message->{
            if(client.screen instanceof TreasureScreen treasureScreen)treasureScreen.result(message);
            else if(client.screen instanceof BagScreen bag)bag.treasureResult(message);
            else if (client.screen == buttonScreen && button != null) {
                button.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Transfer to Treasure Room\n"+message)));
                if (com.adventurersbag.compat.SophisticatedStorageAccess.isLimitedBarrelMenu(buttonScreen.getMenu())) {
                    transferStatus = message;
                    statusUntil = net.minecraft.Util.getMillis() + 7000;
                }
            }
        };
        if(event.getScreen() instanceof BagScreen)return;
        var firstInventorySlot = screen.getMenu().slots.stream()
                .filter(slot -> slot.container == client.player.getInventory() && slot.getSlotIndex() == 9)
                .findFirst().orElse(null);
        if (firstInventorySlot != null) {
            int size = TreasureIconButton.COMPACT_SIZE;
            int left = screen.getGuiLeft();
            int x = left + firstInventorySlot.x + client.font.width(client.player.getInventory().getDisplayName()) + 4;
            if (sophisticated && firstInventorySlot.x >= 20) x = left + 3;
            int y = Math.clamp(screen.getGuiTop() + firstInventorySlot.y - 14, 0,
                    Math.max(0, screen.height - size));
            addTransferButton(event, screen, x, y, size, sophisticated);
            return;
        }
        int size = sophisticated ? TreasureIconButton.COMPACT_SIZE : TreasureIconButton.DEFAULT_SIZE;
        int center = screen.getGuiLeft() + (screen.getXSize() - size) / 2;
        int right = Math.min(screen.width - size, screen.getGuiLeft() + screen.getXSize() - size - 4);
        int x = sophisticated ? right : Math.clamp(center, 0, Math.max(0, right));
        int y = Math.max(0, screen.getGuiTop() + 2);
        // Scan toward the outer edge if another widget occupies the preferred spot.
        int step = sophisticated ? -1 : 1;
        for (int candidate = x; candidate >= Math.max(0, center) && candidate <= right; candidate += step) {
            final int left = candidate;
            if (event.getListenersList().stream().noneMatch(listener ->
                    listener instanceof net.minecraft.client.gui.components.AbstractWidget widget && widget.visible
                            && left < widget.getX() + widget.getWidth() && left + size > widget.getX()
                            && y < widget.getY() + widget.getHeight() && y + size > widget.getY())) {
                x = candidate;
                break;
            }
        }
        addTransferButton(event, screen, x, y, size, sophisticated);
    }

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.HIGHEST)
    public static void click(ScreenEvent.MouseButtonPressed.Pre event) {
        if (button == null || event.getScreen() != buttonScreen) return;
        double x = event.getMouseX(), y = event.getMouseY();
        int mouseButton = event.getButton();
        if (fluidButton != null && fluidButton.mouseClicked(x, y, mouseButton)) {
            event.setCanceled(true);
            return;
        }
        if (!button.visible) return;
        if (mouseButton == GLFW.GLFW_MOUSE_BUTTON_RIGHT && button.isMouseOver(x, y)) {
            selectingSlot = !selectingSlot;
            button.setTooltip(selectingSlot
                    ? net.minecraft.client.gui.components.Tooltip.create(Component.literal("Click a storage slot. Esc cancels."))
                    : TreasureIconButton.transferTooltip());
            event.setCanceled(true);
            return;
        }
        if (selectingSlot && mouseButton == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            event.setCanceled(true);
            consumeSlotRelease = true;
            var slot = slotAt(buttonScreen, x, y);
            var player = Minecraft.getInstance().player;
            var menu = buttonScreen.getMenu();
            if (slot == null || player == null || slot.container == player.getInventory() || !slot.hasItem()
                    || slot.isFake() || !slot.isActive() || slot.index < 0 || slot.index >= menu.slots.size()
                    || menu.getSlot(slot.index) != slot) return;
            sendTransfer(menu.containerId, slot.index);
            return;
        }
        // Process our button before Sophisticated's inventory and upgrade controls handle the click.
        if (com.adventurersbag.compat.SophisticatedStorageAccess.isStorageMenu(buttonScreen.getMenu())
                && button.mouseClicked(x, y, mouseButton)) event.setCanceled(true);
    }

    private static Slot slotAt(AbstractContainerScreen<?> screen, double x, double y) {
        var menu = screen.getMenu();
        // Limited barrels position their one to four slots directly on the screen.
        if (com.adventurersbag.compat.SophisticatedStorageAccess.isStorageMenu(menu)
                && !com.adventurersbag.compat.SophisticatedStorageAccess.isLimitedBarrelMenu(menu)) {
            try {
                // Sophisticated's hit test accounts for its scrolling inventory and upgrade overlays.
                Object slot = screen.getClass().getMethod("findSlot", double.class, double.class).invoke(screen, x, y);
                return slot instanceof Slot found ? found : null;
            } catch (ReflectiveOperationException ignored) {
                return screen.getSlotUnderMouse();
            }
        }
        double localX = x - screen.getGuiLeft(), localY = y - screen.getGuiTop();
        for (var slot : screen.getMenu().slots) {
            if (slot.isActive() && localX >= slot.x && localX < slot.x + 16
                    && localY >= slot.y && localY < slot.y + 16) return slot;
        }
        return null;
    }

    @SubscribeEvent
    public static void release(ScreenEvent.MouseButtonReleased.Pre event) {
        if (event.getScreen() == buttonScreen && consumeSlotRelease && event.getButton() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            consumeSlotRelease = false;
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void cancelSlotSelection(ScreenEvent.KeyPressed.Pre event) {
        if (event.getScreen() == buttonScreen && selectingSlot && event.getKeyCode() == GLFW.GLFW_KEY_ESCAPE) {
            selectingSlot = false;
            button.setTooltip(TreasureIconButton.transferTooltip());
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void renderSlotPrompt(ScreenEvent.Render.Post event) {
        if (event.getScreen() != buttonScreen || button == null || !button.visible) return;
        String text = selectingSlot ? "Click a storage slot · Esc cancels"
                : net.minecraft.Util.getMillis() < statusUntil ? transferStatus : "";
        if (text.isEmpty()) return;
        var font = Minecraft.getInstance().font;
        var lines = font.split(Component.literal(text), Math.max(1, buttonScreen.width - 16));
        int y = Math.max(2, buttonScreen.getGuiTop() - lines.size() * 10 - 2);
        for (var line : lines) {
            event.getGuiGraphics().drawCenteredString(font, line, buttonScreen.width / 2, y, 0xFFFFFF);
            y += 10;
        }
    }

    private static void sendTransfer(int menuId, int slot) {
        selectingSlot = false;
        button.setTooltip(net.minecraft.client.gui.components.Tooltip.create(
                Component.literal("Transfer to Treasure Room\nChecking storage…")));
        PacketDistributor.sendToServer(new TreasurePackets.QuickTransfer(menuId, slot));
    }

    private static boolean hasBag(net.minecraft.world.entity.player.Player player) {
        if (BagItem.getBagId(com.adventurersbag.equipment.ShoulderBag.get(player)) != null) return true;
        for (int i = 0; i <= 40; i++) {
            if (BagItem.getBagId(player.getInventory().getItem(i)) != null) return true;
        }
        return !com.adventurersbag.compat.CuriosRepair.firstBag(player, stack -> BagItem.getBagId(stack) != null).isEmpty();
    }

    private static void addTransferButton(ScreenEvent.Init.Post event, AbstractContainerScreen<?> screen,
                                          int x, int y, int size, boolean sophisticated) {
        int menuId = screen.getMenu().containerId;
        buttonScreen = screen;
        selectingSlot = consumeSlotRelease = false;
        statusUntil = 0;
        button = new TreasureIconButton(x, y, size, b -> sendTransfer(menuId, -1));
        // Sophisticated menus can finish syncing after screen initialization.
        // The server checks the live source, permissions and destination when clicked.
        button.visible = sophisticated || availableMenu == menuId && supported;
        event.addListener(button);
        fluidButton = null;
        if (com.adventurersbag.compat.SophisticatedStorageAccess.supportsFluidScreen(screen.getMenu())) {
            fluidButton = new TreasureIconButton(x + size + 2, y, size, true,
                    pressed -> PacketDistributor.sendToServer(new TreasurePackets.TransferFluids(menuId)));
            event.addListener(fluidButton);
        }
    }
}
