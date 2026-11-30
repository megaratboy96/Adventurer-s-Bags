package com.adventurersbag.client;

import com.adventurersbag.menu.BagExpansionPlannerMenu;
import com.adventurersbag.dimension.StarterRoomPreview;
import com.adventurersbag.menu.BagRoomCatalog;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import com.adventurersbag.network.BagSchematicUpload;
import com.adventurersbag.network.BagUiPackets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.stream.Stream;
import java.util.List;

/** Searchable, scrollable room catalog beside a server-authoritative chunk map. */
public final class BagExpansionPlannerScreen extends AbstractContainerScreen<BagExpansionPlannerMenu> {
    private static final int SIDE = BagExpansionPlannerMenu.SIDE;
    private static final int VISIBLE_ROWS = 4;
    private static final int[] COLORS = {0xFF62656A, 0xFF65A36C, 0xFFD9B358};

    private EditBox search;
    private int scrollIndex;
    private boolean draggingScrollbar;
    private boolean localTab;
    private boolean savedTab;
    private int savedIndex = -1;
    private int savedScroll;
    private boolean deleteArmed;
    private EditBox savedName;
    private EditBox roomNameInput;
    private EditBox buildName;
    private boolean confirming;
    private int visibleStarterStep = -1;
    private boolean previewing;
    private int floorBeforePreview;
    private int previewHeight;
    private CompoundTag previewTemplate;
    private int previewDetails;
    private PreviewBlock[][] sideBlocks;
    private PreviewBlock[][][] layerBlocks;

    private record PreviewBlock(net.minecraft.client.renderer.texture.TextureAtlasSprite top,
                                net.minecraft.client.renderer.texture.TextureAtlasSprite side, int color) {}
    private String previewError = "";
    private List<Path> localFiles = List.of();
    private int localIndex = -1;
    private int localScroll;
    private int floorAnchor = 0;
    private List<BagSchematicUpload.LibraryEntry> libraryBeforeImport;
    /** Saved library entry being replaced by the next successful local upload. */
    private String replaceTargetId = "";
    private String replaceTargetName = "";
    private String status = "";
    private int errorScroll;
    private static final int COMPACT_WIDTH = 276, COMPACT_HEIGHT = 166, COMPACT_TILE = 10;
    private static final net.minecraft.resources.ResourceLocation MERCHANT_TEXTURE =
            net.minecraft.resources.ResourceLocation.withDefaultNamespace("textures/gui/container/villager.png");

    public BagExpansionPlannerScreen(BagExpansionPlannerMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        imageWidth = COMPACT_WIDTH;
        imageHeight = COMPACT_HEIGHT;
    }

    @Override protected void init() {
        super.init();
        biomeSearch = addRenderableWidget(new EditBox(font, leftPos + 8, topPos + 23, 260, 17,
                Component.literal("Search biomes")));
        biomeSearch.setHint(Component.literal("Search biomes or mod IDs…"));
        biomeSearch.setResponder(value -> biomeScroll = 0);
        biomeSearch.visible = false;
        search = new EditBox(font, leftPos + 127, topPos + 38,
                141, 17, Component.literal("Search rooms"));
        search.setHint(Component.literal("Search rooms..."));
        search.setMaxLength(64);
        search.setResponder(value -> scrollIndex = 0);
        addRenderableWidget(search);
        savedName = new EditBox(font, leftPos + 127, topPos + 97,
                141, 17, Component.literal("Saved room name"));
        savedName.setMaxLength(64);
        savedName.setHint(Component.literal("Template name"));
        addRenderableWidget(savedName);
        roomNameInput = addRenderableWidget(new EditBox(font, leftPos + 127, topPos + 97,
                141, 17, Component.literal("Room name")));
        roomNameInput.setMaxLength(32);
        roomNameInput.setHint(Component.literal("New room name"));
        roomNameInput.visible = false;
        buildName = new EditBox(font, leftPos + 10, topPos + 49, 256, 17, Component.literal("New room name"));
        buildName.setMaxLength(32);
        savedName.visible = false;
        PacketDistributor.sendToServer(new BagSchematicUpload.LibraryAction(
                BagSchematicUpload.LibraryAction.LIST, "", ""));
        setInitialFocus(search);
        // Don't steal keyboard controls until the search field is clicked.
        search.setFocused(false);
        refreshLocal();
    }


    /**
     * Give active text fields the first chance to handle keyboard input.
     * AbstractContainerScreen normally interprets the inventory key (E by
     * default) as a request to close the container. That shortcut must not
     * run while someone is editing a saved schematic name or searching.
     * Escape still closes the screen normally.
     */
    @Override public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (!BagUiPackets.ClientState.error().isBlank()) return true;
        if (choosingBiome) {
            if (keyCode == 256) { choosingBiome = false; setFocused(null); }
            else biomeSearch.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        if (confirming) {
            if (keyCode == 256) confirming = false;
            else buildName.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        if (keyCode == 256 && previewing) { cancelPreview(); return true; }
        if (keyCode != 256) { // GLFW_KEY_ESCAPE
            if (roomNameInput.visible && roomNameInput.isFocused()) {
                roomNameInput.keyPressed(keyCode, scanCode, modifiers);
                return true;
            }
            if (savedName != null && savedName.visible && savedName.isFocused()) {
                savedName.keyPressed(keyCode, scanCode, modifiers);
                return true;
            }
            if (search != null && search.visible && search.isFocused()) {
                search.keyPressed(keyCode, scanCode, modifiers);
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void refreshLocal() {
        localFiles = List.of();
        localIndex = -1;
        localScroll = 0;
        previewHeight = 0;
        Path directory = minecraft.gameDirectory.toPath().resolve("schematics");
        if (!Files.isDirectory(directory)) {
            status = "Create schematics/ folder not found";
            return;
        }
        try (Stream<Path> paths = Files.list(directory)) {
            localFiles = paths.filter(path -> !Files.isSymbolicLink(path) && Files.isRegularFile(path))
                    .filter(path -> path.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".nbt"))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString().toLowerCase(java.util.Locale.ROOT)))
                    .filter(BagExpansionPlannerScreen::isRoomSchematic)
                    .limit(200).toList();
            status = localFiles.size() + " local schematic(s)";
        } catch (IOException e) {
            status = "Cannot read schematics directory";
        }
    }

    static boolean isRoomSchematic(Path path) {
        try {
            long bytes = Files.size(path);
            if (bytes <= 0 || bytes > BagSchematicUpload.MAX_BYTES) return false;
            var visitor = new net.minecraft.nbt.visitors.CollectFields(
                    new net.minecraft.nbt.visitors.FieldSelector(ListTag.TYPE, "size"));
            NbtIo.parseCompressed(path, visitor, NbtAccounter.create(8 * 1024 * 1024L));
            return visitor.getResult() instanceof CompoundTag root && roomDimensions(root);
        } catch (IOException | RuntimeException ignored) {
            return false;
        }
    }

    private static boolean roomDimensions(CompoundTag root) {
        ListTag size = root.getList("size", 3);
        return size.size() == 3 && size.getInt(0) == 16 && size.getInt(2) == 16
                && size.getInt(1) >= 1 && size.getInt(1) <= 64;
    }

    private void uploadSelected() {
        if (localIndex < 0 || localIndex >= localFiles.size()) {
            status = "Choose a local schematic first";
            return;
        }
        Path path = localFiles.get(localIndex);
        if (previewHeight == 0) {
            status = "Preview a valid schematic before upload";
            return;
        }
        try {
            long size = Files.size(path);
            if (size == 0 || size > BagSchematicUpload.MAX_BYTES) {
                status = "File must be 1..4 MiB";
                return;
            }
            byte[] content = Files.readAllBytes(path);
            int parts = (content.length + BagSchematicUpload.CHUNK_BYTES - 1) / BagSchematicUpload.CHUNK_BYTES;
            for (int i = 0; i < parts; i++) {
                byte[] piece = java.util.Arrays.copyOfRange(content, i * BagSchematicUpload.CHUNK_BYTES,
                        Math.min(content.length, (i + 1) * BagSchematicUpload.CHUNK_BYTES));
                PacketDistributor.sendToServer(new BagSchematicUpload.Part(
                        path.getFileName().toString(), floorAnchor, i, parts, replaceTargetId, piece));
            }
            libraryBeforeImport = BagSchematicUpload.ClientLibrary.entries();
            status = replaceTargetId.isEmpty() ? "Uploading - awaiting server approval"
                    : "Replacing " + replaceTargetName + " - awaiting server approval";
            replaceTargetId = "";
            replaceTargetName = "";
        } catch (IOException e) {
            status = "Cannot read " + path.getFileName();
        }
    }

    /** Safely preview the local structure without loading blocks into the world. */
    private void loadPreview() {
        previewError = "";
        previewHeight = 0;
        previewTemplate = null;
        if (localIndex < 0 || localIndex >= localFiles.size()) return;
        try {
            Path path = localFiles.get(localIndex);
            if (Files.size(path) > BagSchematicUpload.MAX_BYTES) throw new IOException("File is too large");
            CompoundTag root;
            try (var input = Files.newInputStream(path)) {
                root = NbtIo.readCompressed(input, NbtAccounter.create(8 * 1024 * 1024L));
            }
            ListTag dimensions = root.getList("size", 3);
            if (!roomDimensions(root))
                throw new IOException("Requires 16 x 1..64 x 16 blocks");
            String missing = StarterRoomPreview.missingBlock(root);
            if (missing != null) throw new IOException("Missing block: " + missing);
            previewHeight = dimensions.getInt(1);
            previewTemplate = root;
            floorAnchor = Math.min(floorAnchor, previewHeight - 1);
            sideBlocks = new PreviewBlock[previewHeight][16];
            layerBlocks = new PreviewBlock[previewHeight][16][16];
            ListTag palette = root.getList("palette", 10);
            if (palette.isEmpty()) palette = root.getList("palettes", 9).getList(0);
            PreviewBlock[] previews = new PreviewBlock[palette.size()];
            for (int i = 0; i < previews.length; i++) {
                var state = net.minecraft.nbt.NbtUtils.readBlockState(
                        net.minecraft.core.registries.BuiltInRegistries.BLOCK.asLookup(), palette.getCompound(i));
                if (state.isAir()) continue;
                int rgb = state.getMapColor(net.minecraft.world.level.EmptyBlockGetter.INSTANCE,
                        net.minecraft.core.BlockPos.ZERO).col;
                var model = minecraft.getBlockRenderer().getBlockModel(state);
                previews[i] = new PreviewBlock(
                        previewSprite(model, state, net.minecraft.core.Direction.UP),
                        previewSprite(model, state, net.minecraft.core.Direction.NORTH),
                        rgb == 0 ? 0xFF91A6B9 : 0xFF000000 | rgb);
            }
            ListTag blocks = root.getList("blocks", 10);
            for (int i = 0; i < blocks.size(); i++) {
                CompoundTag block = blocks.getCompound(i);
                ListTag coords = block.getList("pos", 3);
                if (coords.size() != 3) continue;
                int bx = coords.getInt(0), by = coords.getInt(1), bz = coords.getInt(2);
                if (bx < 0 || bx >= 16 || bz < 0 || bz >= 16 || by < 0 || by >= previewHeight) continue;
                int paletteIndex = block.getInt("state");
                if (paletteIndex < 0 || paletteIndex >= previews.length) continue;
                layerBlocks[by][bx][bz] = previews[paletteIndex];
            }
            for (int y = 0; y < previewHeight; y++) {
                for (int x = 0; x < 16; x++) {
                    for (PreviewBlock block : layerBlocks[y][x]) {
                        if (block == null) continue;
                        sideBlocks[y][x] = block;
                        break;
                    }
                }
            }
            refreshPreviewDetails();
            status = "Preview: 16 x " + previewHeight + " x 16";
        } catch (Exception e) {
            previewHeight = 0;
            previewTemplate = null;
            previewError = e.getMessage() == null ? "Cannot preview schematic" : e.getMessage();
        }
    }

    private static net.minecraft.client.renderer.texture.TextureAtlasSprite previewSprite(
            net.minecraft.client.resources.model.BakedModel model,
            net.minecraft.world.level.block.state.BlockState state, net.minecraft.core.Direction face) {
        var quads = model.getQuads(state, face, net.minecraft.util.RandomSource.create(0));
        if (!quads.isEmpty()) return quads.getFirst().getSprite();
        for (var quad : model.getQuads(state, null, net.minecraft.util.RandomSource.create(0)))
            if (quad.getDirection() == face) return quad.getSprite();
        return model.getParticleIcon();
    }

    private void drawPreviewBlock(GuiGraphics g, PreviewBlock block, boolean top, int x, int y, int w, int h) {
        if (block == null) return;
        var sprite = top ? block.top() : block.side();
        g.fill(x, y, x + w, y + h, block.color());
        if (sprite != null && !sprite.contents().name().equals(net.minecraft.client.renderer.texture.MissingTextureAtlasSprite.getLocation()))
            g.blit(x, y, 0, w, h, sprite);
    }

    private void refreshPreviewDetails() {
        previewDetails = previewTemplate == null ? 0 : StarterRoomPreview.inspect(previewTemplate, floorAnchor);
    }

    private boolean customTreasureRoleAvailable() {
        return menu.starter() && menu.step() == 1 && (localTab || savedTab)
                && BagRoomCatalog.get(9).available();
    }

    private String customSummary(int details) {
        if (menu.step() == 0) {
            var arrival = StarterRoomPreview.arrival(details);
            return arrival == null ? "No safe arrival found" : "Arrival: " + arrival.getX() + ", " + arrival.getZ();
        }
        if (menu.step() == 1) {
            if (menu.customAe2()) return StarterRoomPreview.hasInterface(details)
                    ? "ME Interface found" : "ME Interface required";
            return StarterRoomPreview.hasChest(details) ? "Chest found" : "Add a chest for loot transfers";
        }
        return "Entrances: " + StarterRoomPreview.entrances(details);
    }

    private List<BagRoomCatalog.Entry> matches() {
        return BagRoomCatalog.filter(search == null ? "" : search.getValue(), "All").stream()
                .filter(menu::allows).toList();
    }

    private void libraryAction(int action, String id, String name) {
        PacketDistributor.sendToServer(new BagSchematicUpload.LibraryAction(action, id, name));
    }

    private void openBuildReview() {
        String name = localTab || savedTab
                ? BagSchematicUpload.ClientLibrary.entries().stream().filter(BagSchematicUpload.LibraryEntry::active)
                    .map(BagSchematicUpload.LibraryEntry::name).findFirst().orElse("Custom Room")
                : BagRoomCatalog.get(menu.selectedStyle())==null?"Room":BagRoomCatalog.get(menu.selectedStyle()).title();
        buildName.setValue(name.substring(0, Math.min(32, name.length())));
        buildName.setFocused(true);
        confirming = true;
    }

    @Override public boolean charTyped(char character, int modifiers) {
        return confirming ? buildName.charTyped(character, modifiers) : super.charTyped(character, modifiers);
    }

    private void send(int id) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
        }
    }

    private void button(GuiGraphics g, int x, int y, int w, int h, String label, boolean selected) {
        drawChoice(g, x, y, w, h, selected);
        if (font.width(label) > w - 6)
            label = font.plainSubstrByWidth(label, w - 6 - font.width("…")) + "…";
        int textX = x + (w - font.width(label)) / 2;
        int textY = y + (h - font.lineHeight) / 2;
        drawPlannerText(g, label, textX, textY, 0xFFFFFFFF, false);
    }

    private void drawChoice(GuiGraphics g, int x, int y, int width, int height, boolean selected) {
        g.blitSprite(net.minecraft.resources.ResourceLocation.withDefaultNamespace("widget/button"),
                x, y, width, height);
        if (selected) g.renderOutline(x, y, width, height, 0xFFFFFFFF);
    }

    private void drawMerchantScroll(GuiGraphics g, int x, int y, int height, int total, int offset, int visibleRows) {
        g.fill(x, y, x + 7, y + height, 0xFF414141);
        int maximum = total - visibleRows;
        if (maximum <= 0) return;
        int thumbY = y + (height - 27) * offset / maximum;
        g.blitSprite(net.minecraft.resources.ResourceLocation.withDefaultNamespace("container/villager/scroller"),
                x, thumbY, 6, 27);
    }

    private void drawPlannerText(GuiGraphics g, String text, int x, int y, int color, boolean shadow) {
        drawPlannerText(g, Component.literal(text), x, y, color, shadow);
    }

    private void drawPlannerText(GuiGraphics g, Component text, int x, int y, int color, boolean shadow) {
        drawPlannerText(g, text.getVisualOrderText(), x, y, color, shadow);
    }

    private void drawPlannerText(GuiGraphics g, net.minecraft.util.FormattedCharSequence text,
                                 int x, int y, int color, boolean shadow) {
        PanelText.draw(g, font, text, x, y, color, shadow);
    }

    private String climateLabel() {
        int selected = menu.climateSetting() - 1;
        return selected >= 0 && selected < menu.biomeIds().size()
                ? biomeName(menu.biomeIds().get(selected)) : "Template Default";
    }

    private static String biomeName(net.minecraft.resources.ResourceLocation id) {
        return Component.translatableWithFallback(id.toLanguageKey("biome"),
                id.getPath().replace('_', ' ')).getString();
    }

    private EditBox biomeSearch;
    private boolean choosingBiome;
    private int biomeScroll;
    private static final int BIOME_LIST_TOP = 44;
    private static final int BIOME_ROWS = 5;
    private static final int BIOME_LIST_HEIGHT = BIOME_ROWS * 18;
    private static final int BIOME_SCROLL_X = 262;

    private List<Integer> matchingBiomes() {
        String query = biomeSearch.getValue().strip().toLowerCase(java.util.Locale.ROOT);
        List<Integer> entries = new ArrayList<>();
        if ("template default".contains(query)) entries.add(0);
        var ids = menu.biomeIds();
        for (int i = 0; i < ids.size(); i++) {
            var id = ids.get(i);
            if (id.toString().contains(query) || biomeName(id).toLowerCase(java.util.Locale.ROOT).contains(query))
                entries.add(i + 1);
        }
        return entries;
    }

    private void drawBiomes(GuiGraphics g, int mx, int my, float tick) {
        label(g, "Choose Biome", 8, 8, 172);
        drawShopBack(g);
        field(g, biomeSearch, 8, 23, 260, mx, my, tick);
        var entries = matchingBiomes();
        biomeScroll = Math.clamp(biomeScroll, 0, Math.max(0, entries.size() - BIOME_ROWS));
        for (int row = 0; row < BIOME_ROWS && biomeScroll + row < entries.size(); row++) {
            int selection = entries.get(biomeScroll + row);
            int y = BIOME_LIST_TOP + row * 18;
            drawChoice(g, leftPos + 8, topPos + y, 252, 17, selection == menu.climateSetting());
            var id = selection == 0 ? null : menu.biomeIds().get(selection - 1);
            label(g, id == null ? "Template Default" : biomeName(id) + "  ·  " + id.getNamespace(), 13, y + 4, 242);
            actionBounds.add(new net.minecraft.client.renderer.Rect2i(leftPos + 8, topPos + y, 252, 17));
            actions.add(() -> {
                send(BagExpansionPlannerMenu.SELECT_BIOME + selection);
                choosingBiome = false;
            });
        }
        drawMerchantScroll(g, leftPos + BIOME_SCROLL_X, topPos + BIOME_LIST_TOP,
                BIOME_LIST_HEIGHT, entries.size(), biomeScroll, BIOME_ROWS);
        if (entries.isEmpty()) label(g, "No matching biomes", 12, 48, 250);
        action(g, 8, 140, 85, "Back", () -> choosingBiome = false);
        if (biomeScroll > 0) action(g, 105, 140, 76, "Previous", () -> biomeScroll -= BIOME_ROWS);
        if (biomeScroll + BIOME_ROWS < entries.size()) action(g, 192, 140, 76, "Next", () -> biomeScroll += BIOME_ROWS);
    }

    private boolean reviewingObstructions() {
        return BagUiPackets.ClientState.error().startsWith(BagExpansionPlannerMenu.OBSTRUCTION_REVIEW + "\n");
    }

    private final List<net.minecraft.client.renderer.Rect2i> actionBounds = new ArrayList<>();
    private final List<Runnable> actions = new ArrayList<>();
    private boolean options;
    private boolean editingRoomName;

    private void action(GuiGraphics g, int x, int y, int w, String label, Runnable callback) {
        button(g, leftPos + x, topPos + y, w, 17, label, false);
        actionBounds.add(new net.minecraft.client.renderer.Rect2i(leftPos + x, topPos + y, w, 17));
        actions.add(callback);
    }

    private void field(GuiGraphics g, EditBox box, int x, int y, int w, int mx, int my, float tick) {
        box.visible = true;
        box.setX(leftPos + x);
        box.setY(topPos + y);
        box.setWidth(w);
        box.render(g, mx, my, tick);
    }

    private void label(GuiGraphics g, String value, int x, int y, int width) {
        String fitted = font.width(value) <= width ? value
                : font.plainSubstrByWidth(value, Math.max(0, width - font.width("…"))) + "…";
        drawPlannerText(g, fitted, leftPos + x, topPos + y, 0xFFFFFFFF, false);
    }

    private void tab(GuiGraphics g, int x, int w, ItemStack icon, String title, boolean selected, Runnable callback) {
        MerchantVisuals.tab(g, font, leftPos + x, topPos + 21, w, 16, icon, title, selected, false);
        actionBounds.add(new net.minecraft.client.renderer.Rect2i(leftPos + x, topPos + 21, w, 16));
        actions.add(callback);
    }

    private void selectTab(boolean files, boolean saved) {
        localTab = files;
        savedTab = saved;
        options = false;
        deleteArmed = false;
        replaceTargetId = replaceTargetName = "";
        status = "";
    }

    private int listCount() {
        return localTab ? localFiles.size() : savedTab ? BagSchematicUpload.ClientLibrary.entries().size() : matches().size();
    }

    private int listOffset() { return localTab ? localScroll : savedTab ? savedScroll : scrollIndex; }

    private void listOffset(int offset) {
        int clamped = Math.max(0, Math.min(offset, listCount() - visibleRows()));
        if (localTab) localScroll = clamped;
        else if (savedTab) savedScroll = clamped;
        else scrollIndex = clamped;
    }

    private int listTop() { return localTab || savedTab ? 40 : 56; }

    private int visibleRows() { return localTab || savedTab ? 3 : VISIBLE_ROWS; }

    private boolean hasBuildPlot() {
        return menu.selectedChunk() >= 0 && menu.cellState(menu.selectedChunk()) == 2;
    }

    private boolean hasTemplate() {
        if (!savedTab) return !localTab;
        var entries = BagSchematicUpload.ClientLibrary.entries();
        return menu.uploadState() == 1 && savedIndex >= 0 && savedIndex < entries.size()
                && entries.get(savedIndex).active();
    }

    private void updateImportedTemplate() {
        if (libraryBeforeImport == null) return;
        if (menu.uploadState() == 2) {
            libraryBeforeImport = null;
            status = "Import rejected.";
            return;
        }
        var entries = BagSchematicUpload.ClientLibrary.entries();
        if (menu.uploadState() != 1 || entries == libraryBeforeImport) return;
        for (int i = 0; i < entries.size(); i++) {
            if (!entries.get(i).active()) continue;
            selectTab(false, true);
            savedIndex = i;
            savedScroll = i;
            savedName.setValue(entries.get(i).name());
            status = "Template imported.";
            break;
        }
        libraryBeforeImport = null;
    }

    private String selectedPrice() {
        var price = menu.price(localTab || savedTab, menu.selectedStyle());
        if (price.count() == 0) return "Free";
        if (minecraft.player.isCreative()) return price.label() + " · Free in Creative";
        int available = price.available(minecraft.player);
        return price.label() + " · " + available + " available";
    }

    private String missingPayment() {
        if (minecraft.player.isCreative()) return "";
        String missing = menu.price(localTab || savedTab, menu.selectedStyle()).missing(minecraft.player);
        if (missing.isEmpty() && menu.starter() && menu.step() == 3)
            return menu.starterAe2Price().missing(minecraft.player);
        return missing;
    }

    private boolean existingRoomSelected() {
        return !menu.starter() && menu.selectedChunk() >= 0 && menu.cellState(menu.selectedChunk()) == 1;
    }

    private boolean blockedRoomSelected() {
        return !menu.starter() && menu.selectedChunk() >= 0 && menu.cellState(menu.selectedChunk()) == 3;
    }

    private void selectPreviewFloor(int floor) {
        if (previewHeight <= 0) return;
        floorAnchor = Math.max(0, Math.min(floor, previewHeight - 1));
        refreshPreviewDetails();
    }

    private boolean showingCatalog() {
        return !options && !existingRoomSelected() && !blockedRoomSelected();
    }

    private void selectEntry(int i) {
        if (localTab) {
            localIndex = i;
            status = "";
            floorAnchor = 0;
            loadPreview();
        } else if (savedTab) {
            var entry = BagSchematicUpload.ClientLibrary.entries().get(i);
            savedIndex = i;
            deleteArmed = false;
            savedName.setValue(entry.name());
            libraryAction(BagSchematicUpload.LibraryAction.ACTIVATE, entry.id(), "");
        } else send(BagExpansionPlannerMenu.STYLE_BASE + matches().get(i).id());
    }

    private void reviewSelection() {
        if (menu.selectedChunk() < 0 || menu.cellState(menu.selectedChunk()) != 2) {
            status = "Choose a gold plot first.";
            return;
        }
        if (!hasTemplate()) {
            status = menu.uploadState() == 3 ? "Receiving template…" : "Select or upload a template.";
            return;
        }
        openBuildReview();
    }

    private void drawCatalog(GuiGraphics g, int mx, int my, float tick) {
        tab(g, 126, 48, net.minecraft.world.item.Items.CRAFTING_TABLE.getDefaultInstance(), "Rooms",
                !localTab && !savedTab, () -> selectTab(false, false));
        tab(g, 175, 94, net.minecraft.world.item.Items.BOOK.getDefaultInstance(), "My Templates",
                localTab || savedTab, () -> selectTab(false, true));
        if (!localTab && !savedTab) field(g, search, 127, 38, 141, mx, my, tick);
        int top = listTop();
        int rowHeight = localTab || savedTab ? 14 : 19;
        int listHeight = listHeight();
        g.fill(leftPos + 126, topPos + top, leftPos + 269, topPos + top + listHeight, 0xFF414141);
        listOffset(listOffset());
        var rooms = matches();
        int count = listCount();
        var saved = BagSchematicUpload.ClientLibrary.entries();
        for (int row = 0; row < visibleRows() && listOffset() + row < count; row++) {
            int index = listOffset() + row;
            int y = top + row * rowHeight;
            boolean selected = localTab ? index == localIndex : savedTab ? index == savedIndex
                    : rooms.get(index).id() == menu.selectedStyle();
            drawChoice(g, leftPos + 127, topPos + y, 134, rowHeight - 1, selected);
            actionBounds.add(new net.minecraft.client.renderer.Rect2i(leftPos + 127, topPos + y, 134, rowHeight));
            actions.add(() -> selectEntry(index));
            if (localTab || savedTab) {
                String name = localTab
                        ? BagSchematicUpload.replacementDisplayName(localFiles.get(index).getFileName().toString())
                        : saved.get(index).name();
                label(g, name, 131, y + 3, 125);
                if (font.width(name) > 125 && mx >= leftPos + 127 && mx < leftPos + 261
                        && my >= topPos + y && my < topPos + y + rowHeight)
                    g.renderTooltip(font, Component.literal(name), mx, my);
            } else {
                var entry = rooms.get(index);
                var price = menu.price(false, entry.id());
                if (menu.shop() && price.count() > 0) {
                    MerchantVisuals.cost(g, font, price.icon(), price.count(), leftPos + 128, topPos + y);
                    MerchantVisuals.arrow(g, leftPos + 149, topPos + y + 5);
                }
                boolean priced = menu.shop() && price.count() > 0;
                int iconX = priced ? 163 : 130;
                VanillaBagIcons.draw(g, entry.icon().getDefaultInstance(), leftPos + iconX, topPos + y + 1, 16);
                if (priced && font.width(entry.title()) > 75) {
                    var lines = font.split(Component.literal(entry.title()), 76);
                    for (int line = 0; line < Math.min(2, lines.size()); line++)
                        drawPlannerText(g, lines.get(line), leftPos + 182, topPos + y + line * 9, 0xFFFFFFFF, false);
                } else {
                    label(g, entry.title(), iconX + 19, y + 5, priced ? 75 : menu.shop() ? 82 : 108);
                }
                if (menu.shop() && !priced) label(g, "Free", 234, y + 5, 24);
                if (mx >= leftPos + 127 && mx < leftPos + 261 && my >= topPos + y && my < topPos + y + rowHeight)
                    g.renderTooltip(font, List.of(Component.literal(entry.title()), Component.literal(entry.description())),
                            java.util.Optional.empty(), mx, my);
            }
        }
        if (count == 0) label(g, localTab ? "No 16×16 schematics" : savedTab ? "No saved templates" : "No matching rooms", 130, top + 4, 128);
        drawMerchantScroll(g, leftPos + 262, topPos + top, listHeight, count, listOffset(), visibleRows());
        if (localTab) {
            action(g, 127, 83, 61, "Templates", () -> selectTab(false, true));
            action(g, 189, 83, 80, "Refresh Files", this::refreshLocal);
            if (!replaceTargetId.isBlank()) {
                String target = "Replace " + replaceTargetName;
                label(g, target, 128, 103, 140);
                if (font.width(target) > 140 && mx >= leftPos + 128 && mx < leftPos + 268
                        && my >= topPos + 103 && my < topPos + 112)
                    g.renderTooltip(font, Component.literal(target), mx, my);
            } else if (localIndex >= 0) label(g, "Floor layer " + (floorAnchor + 1), 128, 103, 140);
            action(g, 127, 115, 69, "Preview…", () -> {
                if (localIndex >= 0) { loadPreview(); floorBeforePreview = floorAnchor; previewing = true; }
                else status = "Select a file first.";
            });
            action(g, 198, 115, 71, replaceTargetId.isBlank() ? "Import" : "Replace", this::uploadSelected);
        } else if (savedTab) {
            action(g, 127, 83, 142, "Import Schematic…", () -> selectTab(true, false));
            if (savedIndex < 0) label(g, "A schematic is a saved build.", 127, 104, 142);
            if (savedIndex >= 0 && savedIndex < saved.size()) {
                var entry = saved.get(savedIndex);
                field(g, savedName, 127, 101, 141, mx, my, tick);
                action(g, 127, 119, 44, "Rename", () -> {
                    libraryAction(BagSchematicUpload.LibraryAction.RENAME, entry.id(), savedName.getValue());
                    savedIndex = -1;
                });
                action(g, 172, 119, 44, "Replace", () -> {
                    selectTab(true, false);
                    replaceTargetId = entry.id();
                    replaceTargetName = entry.name();
                    localIndex = -1;
                    previewHeight = 0;
                });
                action(g, 217, 119, 51, deleteArmed ? "Confirm" : "Delete…", () -> {
                    if (deleteArmed) {
                        libraryAction(BagSchematicUpload.LibraryAction.DELETE, entry.id(), "");
                        savedIndex = -1;
                    }
                    deleteArmed = !deleteArmed;
                });
            }
        }
        if (localTab) {
            label(g, localIndex < 0 ? "Choose a schematic file." : "Preview, then import.", 127, 137, 142);
            if (libraryBeforeImport != null) label(g, "Importing template…", 127, 150, 142);
            return;
        }
        boolean finishing = menu.starter() && menu.starterCompleted() == 4;
        String missing = !finishing && hasTemplate() ? missingPayment() : "";
        if (!finishing && hasTemplate()) label(g, missing.isEmpty() ? selectedPrice() : missing, 127, 136, 142);
        if (finishing) action(g, 127, 146, 141, "Finish Setup", () -> send(BagExpansionPlannerMenu.BUILD_ROOM));
        else if (hasBuildPlot() && hasTemplate() && missing.isEmpty())
            action(g, 127, 146, 141, menu.starter() ? "Review Selection" : "Review & Build", this::reviewSelection);
        else if (!hasBuildPlot()) label(g, "Pick a gold + square.", 127, 150, 142);
        else if (!hasTemplate()) label(g, "Choose a template.", 127, 150, 142);
    }

    private String roomDisplayName(int index) {
        String custom = menu.plannerRoomName(index);
        if (!custom.isBlank()) return custom;
        var room = BagRoomCatalog.get(menu.cellIcon(index));
        return room == null ? "Room" : room.title();
    }

    private void drawRoomActions(GuiGraphics g, int mx, int my, float tick) {
        boolean existing = existingRoomSelected(), blocked = blockedRoomSelected();
        label(g, blocked ? "Blocked Plot" : existing ? "Room Details" : "Planner Options", 127, 21, 141);
        if (existing) label(g, roomDisplayName(menu.selectedChunk()), 127, 31, 141);
        action(g, 127, 42, 141, "Biome " + climateLabel(), () -> choosingBiome = true);
        if (existing) {
            action(g, 127, 61, 141, "Apply Biome", () -> send(BagExpansionPlannerMenu.APPLY_CLIMATE));
            action(g, 127, 80, 141, "Change Icon", () -> send(BagExpansionPlannerMenu.ROOM_ICON_BASE + menu.selectedChunk()));
            if (mx >= leftPos + 127 && mx < leftPos + 268 && my >= topPos + 80 && my < topPos + 97)
                g.renderTooltip(font, Component.literal("Uses the item in your main hand. Empty hand resets the icon."), mx, my);
            if (editingRoomName) field(g, roomNameInput, 127, 100, 141, mx, my, tick);
            else action(g, 127, 100, 141, "Rename Room…", () -> {
                editingRoomName = true;
                roomNameInput.setValue(roomDisplayName(menu.selectedChunk()));
            });
            if (editingRoomName) action(g, 127, 119, 141, "Save Room Name", () -> {
                PacketDistributor.sendToServer(new BagUiPackets.Rename(BagUiPackets.Rename.ROOM, roomNameInput.getValue()));
                editingRoomName = false;
            });
        } else if (blocked) {
            action(g, 127, 61, 141, "Inspect", () -> send(BagExpansionPlannerMenu.INSPECT_BLOCKED_ROOM));
            if (minecraft.player != null && minecraft.player.hasPermissions(2)) {
                action(g, 127, 80, 141, "Register Room", () -> send(BagExpansionPlannerMenu.REGISTER_EXISTING_ROOM));
                action(g, 127, 99, 141, "Clear Obstructions…", () -> send(BagExpansionPlannerMenu.REVIEW_OBSTRUCTIONS));
            }
        } else if (customTreasureRoleAvailable()) {
            action(g, 127, 61, 141, menu.customAe2() ? "Role  ME Room" : "Role  Treasure Room",
                    () -> send(BagExpansionPlannerMenu.TOGGLE_TREASURE_ROLE));
        }
        action(g, 127, 138, 141, "Back to Rooms", () -> {
            options = false;
            if (existing || blocked) send(BagExpansionPlannerMenu.DESELECT_CHUNK);
        });
    }

    private void drawReview(GuiGraphics g, int mx, int my, float tick) {
        label(g, "Confirm Room Placement", 9, 9, 172);
        drawShopBack(g);
        label(g, "Room name", 10, 36, 250);
        field(g, buildName, 10, 49, 190, mx, my, tick);
        label(g, "Plot (" + menu.chunkX(menu.selectedChunk()) + ", " + menu.chunkZ(menu.selectedChunk()) + ")", 10, 75, 250);
        label(g, "Biome  " + climateLabel(), 10, 91, 190);
        drawReviewPlot(g);
        if (menu.shop()) label(g, selectedPrice(), 10, 107, 250);
        String missing = missingPayment();
        boolean finalStarter = menu.starter() && menu.step() == 3;
        boolean hasAe2Cost = finalStarter && menu.starterAe2Price().count() > 0;
        if (hasAe2Cost) label(g, "+ " + menu.starterAe2Price().label(), 10, 120, 250);
        if (!missing.isEmpty()) label(g, missing, 10, hasAe2Cost ? 129 : 121, 250);
        action(g, 10, 138, 124, "Back", () -> confirming = false);
        if (missing.isEmpty()) action(g, 142, 138, 124,
                menu.starter() && menu.step() < 3 ? "Choose Room"
                        : !minecraft.player.isCreative() && (hasAe2Cost || menu.price(localTab || savedTab, menu.selectedStyle()).count() > 0)
                                ? "Buy & Build" : "Build Room", () -> {
            PacketDistributor.sendToServer(new BagUiPackets.BuildNamedRoom(menu.containerId, localTab || savedTab, buildName.getValue()));
            confirming = false;
        });
    }

    private void drawReviewPlot(GuiGraphics g) {
        int selected = menu.selectedChunk();
        int firstX = Math.clamp(selected % SIDE - 2, 0, SIDE - 5);
        int firstZ = Math.clamp(selected / SIDE - 2, 0, SIDE - 5);
        for (int z = 0; z < 5; z++) {
            for (int x = 0; x < 5; x++) {
                int index = (firstZ + z) * SIDE + firstX + x;
                int px = leftPos + 217 + x * 9, py = topPos + 49 + z * 9;
                int state = menu.cellState(index);
                g.fill(px, py, px + 8, py + 8, state == 3 ? 0xFFAB6357 : COLORS[state]);
                if (index == selected) g.renderOutline(px, py, 8, 8, 0xFFFFFFFF);
            }
        }
    }

    private void cancelPreview() {
        selectPreviewFloor(floorBeforePreview);
        previewing = false;
    }

    private void drawPreview(GuiGraphics g) {
        label(g, "Choose Ground Floor", 9, 9, 172);
        action(g, 183, 3, 85, "Back to Files", this::cancelPreview);
        if (previewHeight <= 0) label(g, previewError, 9, 32, 255);
        else {
            label(g, "Side View", 10, 26, 118);
            g.fill(leftPos + 10, topPos + 31 + 7, leftPos + 15, topPos + 43, 0xFFFFC44E);
            label(g, "Ground floor", 19, 36, 105);
            label(g, "Floor " + (floorAnchor + 1) + " / " + previewHeight, 146, 26, 118);
            int first = Math.max(0, Math.min(floorAnchor - 44, previewHeight - 90));
            int layers = Math.min(84, previewHeight - first);
            int h = Math.min(5, 84 / layers);
            for (int layer = first; layer < first + layers; layer++) {
                int y = topPos + 130 - (layer - first + 1) * h;
                for (int col = 0; col < 16; col++) {
                    int x = leftPos + 10 + col * 7;
                    drawPreviewBlock(g, sideBlocks[layer][col], false, x, y, 7, h);
                }
                if (layer == floorAnchor) g.fill(leftPos + 123, y, leftPos + 128, y + h, 0xFFFFC44E);
            }
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                int px = leftPos + 146 + x * 5, py = topPos + 40 + z * 5;
                drawPreviewBlock(g, layerBlocks[floorAnchor][x][z], true, px, py, 5, 5);
            }
        }
        if (previewHeight > 0 && menu.starter()) {
            if (menu.step() != 0 || StarterRoomPreview.arrival(previewDetails) == null)
                label(g, customSummary(previewDetails), 146, 121, 120);
            if (menu.step() == 0) {
                var arrival = StarterRoomPreview.arrival(previewDetails);
                if (arrival != null) {
                    int x = leftPos + 146 + arrival.getX() * 5;
                    int y = topPos + 40 + arrival.getZ() * 5;
                    g.fill(x, y, x + 4, y + 4, 0xFFFF7828);
                    g.fill(leftPos + 146, topPos + 123, leftPos + 151, topPos + 128, 0xFFFF7828);
                    label(g, "Bag entrance", 155, 121, 110);
                }
            }
        }
        action(g, 10, 139, 60, "Down", () -> selectPreviewFloor(floorAnchor - 1));
        action(g, 74, 139, 60, "Up", () -> selectPreviewFloor(floorAnchor + 1));
        action(g, 146, 139, 120, "Use This Floor", () -> previewing = false);
    }

    private void drawError(GuiGraphics g) {
        String error = BagUiPackets.ClientState.error();
        boolean cleanup = reviewingObstructions();
        String heading = cleanup ? BagExpansionPlannerMenu.OBSTRUCTION_REVIEW : "Room Planner Error";
        String purchase = com.adventurersbag.menu.BagShopPrices.PURCHASE_UNSUCCESSFUL;
        if (cleanup) error = error.substring(heading.length() + 1);
        else if (error.startsWith(purchase + "\n")) {
            heading = purchase;
            error = error.substring(purchase.length() + 1);
        }
        label(g, heading, 9, 9, 255);
        var lines = font.split(Component.literal(error), 238);
        errorScroll = Math.max(0, Math.min(errorScroll, lines.size() - 9));
        g.fill(leftPos + 9, topPos + 23, leftPos + 267, topPos + 132, 0xFF414141);
        for (int i = errorScroll; i < Math.min(lines.size(), errorScroll + 9); i++)
            drawPlannerText(g, lines.get(i), leftPos + 13, topPos + 28 + (i - errorScroll) * 11, 0xFFFFFFFF, false);
        if (lines.size() > 9) {
            drawMerchantScroll(g, leftPos + 259, topPos + 25, 104, lines.size(), errorScroll, 9);
            action(g, 9, 138, 59, "Previous", () -> errorScroll -= 8);
            action(g, 71, 138, 44, "Next", () -> errorScroll += 8);
        }
        if (cleanup) action(g, 119, 138, 65, "Cancel", this::dismissError);
        action(g, 188, 138, 79, cleanup ? "Clear Blocks" : "OK", () -> {
            dismissError();
            if (cleanup) send(BagExpansionPlannerMenu.CLEAR_OBSTRUCTIONS);
        });
    }

    private void dismissError() {
        BagUiPackets.ClientState.dismissError();
        errorScroll = 0;
    }

    @Override public void render(GuiGraphics g, int mx, int my, float tick) {
        renderTransparentBackground(g);
        renderMerchantFrame(g);
        actionBounds.clear();
        actions.clear();
        search.visible = savedName.visible = roomNameInput.visible = biomeSearch.visible = false;
        if (!BagUiPackets.ClientState.error().isBlank()) { drawError(g); return; }
        if (choosingBiome) { drawBiomes(g, mx, my, tick); return; }
        if (previewing) { drawPreview(g); return; }
        if (confirming) { drawReview(g, mx, my, tick); return; }
        if (menu.setupFinished()) { drawSetupComplete(g); return; }
        updateImportedTemplate();
        if (menu.starter() && visibleStarterStep != menu.step()) {
            visibleStarterStep = menu.step();
            selectTab(false, false);
            search.setValue("");
        }
        if (menu.starter()) label(g, menu.stepName() + " · " + (menu.step() + 1) + " of 4", 8, 8, menu.canReturnToShop() ? 170 : 252);
        drawShopBack(g);
        drawMap(g);
        if (showingCatalog()) drawCatalog(g, mx, my, tick);
        else drawRoomActions(g, mx, my, tick);
        String notice = BagUiPackets.ClientState.transferStatus(menu.containerId);
        String guidance = !notice.isBlank() ? notice : !status.isBlank() && !status.endsWith("local schematic(s)") ? status
                : showingCatalog() && hasBuildPlot() ? "Choose a room." : "";
        if (!menu.starter()) label(g, guidance.isBlank() ? "Room Planner" : guidance, 8, 8, menu.canReturnToShop() ? 170 : 252);
        else if (!guidance.isBlank() && (!status.isBlank() || !notice.isBlank()))
            label(g, guidance, 127, 8, menu.canReturnToShop() ? 52 : 141);
        int index = mapIndex(mx, my);
        if (index >= 0) {
            String name = menu.cellState(index) == 1 ? roomDisplayName(index) : "Plot";
            if (menu.arrivalPlot(index)) name += " · Bag entrance";
            g.renderTooltip(font, Component.literal(name + " (" + menu.chunkX(index) + ", " + menu.chunkZ(index) + ")"), mx, my);
        }
    }

    private void drawShopBack(GuiGraphics g) {
        if (menu.canReturnToShop()) action(g, 183, 3, 85, "Back to Shop", () -> send(BagExpansionPlannerMenu.RETURN_TO_SHOP));
    }

    private void drawSetupComplete(GuiGraphics g) {
        label(g, "Your bag is ready", 10, 12, 256);
        VanillaBagIcons.draw(g, VanillaBagIcons.BAG, leftPos + 10, topPos + 34, 18);
        label(g, "Four starter rooms built.", 36, 39, 230);
        label(g, "Open the bag and use the door button to enter.", 10, 70, 256);
        label(g, "Use the door button again to leave.", 10, 86, 256);
        action(g, 10, 138, 124, "Done", this::onClose);
        drawShopBack(g);
    }

    private void drawMap(GuiGraphics g) {
        g.fill(leftPos + 7, topPos + 20, leftPos + 119, topPos + 132, 0xFF373737);
        for (int i = 0; i < BagExpansionPlannerMenu.CELLS; i++) {
            int x = leftPos + 8 + i % SIDE * COMPACT_TILE, y = topPos + 21 + i / SIDE * COMPACT_TILE;
            int state = menu.cellState(i);
            g.fill(x, y, x + 9, y + 9, state == 3 ? 0xFFAB6357 : COLORS[state]);

            var room = BagRoomCatalog.get(menu.cellIcon(i));
            var icon = menu.customIcon(i);
            if (icon == null && room != null) icon = room.icon();
            if (state == 1 && icon != null) VanillaBagIcons.draw(g, icon.getDefaultInstance(), x + 1, y + 1, 7);
            else if (state >= 2) drawPlannerText(g, state == 2 ? "+" : "×", x + 2, y + 1, 0xFF252525, false);
            if (menu.arrivalPlot(i)) g.fill(x, y, x + 3, y + 3, 0xFFFF7828);
            if (i == menu.selectedChunk()) g.renderOutline(x, y, 9, 9, 0xFFFFFFFF);
        }
        if (menu.starter()) {
            if (menu.step() > 0) action(g, 8, 133, 110, "Previous Room", () -> send(BagExpansionPlannerMenu.PREVIOUS_STARTER));
        } else {
            action(g, 8, 133, 21, "←", () -> send(BagExpansionPlannerMenu.PAN_WEST));
            action(g, 30, 133, 21, "↑", () -> send(BagExpansionPlannerMenu.PAN_NORTH));
            action(g, 52, 133, 21, "↓", () -> send(BagExpansionPlannerMenu.PAN_SOUTH));
            action(g, 74, 133, 21, "→", () -> send(BagExpansionPlannerMenu.PAN_EAST));
            action(g, 96, 133, 22, "◎", () -> send(BagExpansionPlannerMenu.CENTER_MAP));
        }
        boolean roomActions = options || existingRoomSelected() || blockedRoomSelected();
        button(g, leftPos + 8, topPos + 151, 110, 12, (roomActions || customTreasureRoleAvailable()) ? "Planner Options…" : "Biome: " + (menu.climateSetting() == 0 ? "Default" : climateLabel()), false);
        actionBounds.add(new net.minecraft.client.renderer.Rect2i(leftPos + 8, topPos + 151, 110, 12));
        actions.add(() -> {
            if (roomActions || customTreasureRoleAvailable()) options = !options;
            else choosingBiome = true;
        });
    }

    private int mapIndex(double mx, double my) {
        double x = mx - leftPos - 8, y = my - topPos - 21;
        return x >= 0 && x < SIDE * COMPACT_TILE && y >= 0 && y < SIDE * COMPACT_TILE
                ? (int) y / COMPACT_TILE * SIDE + (int) x / COMPACT_TILE : -1;
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        boolean modal = menu.setupFinished() || confirming || previewing || !BagUiPackets.ClientState.error().isBlank();
        if (button == 0) {
            if (choosingBiome && biomeSearch.mouseClicked(mx, my, button)) {
                setFocused(biomeSearch);
                return true;
            }
            if (confirming && buildName.mouseClicked(mx, my, button)) {
                buildName.setFocused(true);
                return true;
            }
            if (!modal && !choosingBiome) for (EditBox box : List.of(search, savedName, roomNameInput)) {
                if (box.visible && box.mouseClicked(mx, my, button)) {
                    setFocused(box);
                    return true;
                }
            }
            for (int i = 0; i < actions.size(); i++) {
                if (actionBounds.get(i).contains((int) mx, (int) my)) {
                    setFocused(null);
                    actions.get(i).run();
                    return true;
                }
            }
            if (!modal && choosingBiome && mx >= leftPos + BIOME_SCROLL_X && mx < leftPos + BIOME_SCROLL_X + 7
                    && my >= topPos + BIOME_LIST_TOP && my < topPos + BIOME_LIST_TOP + BIOME_LIST_HEIGHT) {
                draggingScrollbar = true;
                scrollTo(my);
                return true;
            }
            if (!modal && !choosingBiome && showingCatalog() && mx >= leftPos + 262 && mx < leftPos + 269
                    && my >= topPos + listTop() && my < topPos + listTop() + listHeight()) {
                draggingScrollbar = true;
                scrollTo(my);
                return true;
            }
        }
        if (!modal && !choosingBiome) {
            int index = mapIndex(mx, my);
            if (index >= 0) {
                int state = menu.cellState(index);
                if (button == 1 && state == 1) send(BagExpansionPlannerMenu.ROOM_ICON_BASE + index);
                if (button == 0 && (!menu.starter() || state == 1 || state == 2)) {
                    options = false;
                    editingRoomName = false;
                    status = state == 0 ? (menu.unlockedCount() >= 64 ? "Room limit reached." : "Build next to a room.") : "";
                    if (state == 1) roomNameInput.setValue("");
                    send(index);
                }
            }
        }
        return true;
    }

    private int listHeight() { return visibleRows() * (localTab || savedTab ? 14 : 19); }

    private void scrollTo(double my) {
        if (choosingBiome) {
            double fraction = (my - topPos - BIOME_LIST_TOP - 13.5) / (BIOME_LIST_HEIGHT - 27);
            int maximum = Math.max(0, matchingBiomes().size() - BIOME_ROWS);
            biomeScroll = Math.clamp((int) Math.round(fraction * maximum), 0, maximum);
            return;
        }
        double fraction = (my - topPos - listTop() - 13.5) / (listHeight() - 27);
        listOffset((int) Math.round(fraction * Math.max(0, listCount() - visibleRows())));
    }

    @Override public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (!draggingScrollbar || button != 0) return false;
        scrollTo(my);
        return true;
    }

    @Override public boolean mouseReleased(double mx, double my, int button) {
        if (button == 0) draggingScrollbar = false;
        return super.mouseReleased(mx, my, button);
    }

    @Override public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        int direction = (int) Math.signum(scrollY);
        if (!BagUiPackets.ClientState.error().isBlank()) errorScroll -= direction * 3;
        else if (choosingBiome) biomeScroll = Math.max(0, biomeScroll - direction);
        else if (previewing) selectPreviewFloor(floorAnchor + direction);
        else if (!confirming && showingCatalog() && mx >= leftPos + 126 && mx < leftPos + 269
                && my >= topPos + listTop() && my < topPos + listTop() + listHeight())
            listOffset(listOffset() - direction);
        return true;
    }

    @Override protected void renderBg(GuiGraphics g, float delta, int mx, int my) {
        renderMerchantFrame(g);
    }

    private void renderMerchantFrame(GuiGraphics g) {
        g.blit(MERCHANT_TEXTURE, leftPos, topPos + 4, COMPACT_WIDTH, COMPACT_HEIGHT - 8,
                0.0F, 10.0F, COMPACT_WIDTH, 1, 512, 256);
        g.blit(MERCHANT_TEXTURE, leftPos, topPos, 0, 0.0F, 0.0F, COMPACT_WIDTH, 4, 512, 256);
        g.blit(MERCHANT_TEXTURE, leftPos, topPos + 162, 0, 0.0F, 162.0F, COMPACT_WIDTH, 4, 512, 256);
    }
}
