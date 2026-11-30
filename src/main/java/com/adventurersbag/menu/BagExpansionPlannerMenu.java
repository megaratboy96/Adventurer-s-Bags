package com.adventurersbag.menu;

import com.adventurersbag.data.BagWorldDataManager;
import com.adventurersbag.data.BagRecord;
import com.adventurersbag.dimension.BagExpansionRoomBuilder;
import com.adventurersbag.dimension.BagInterior;
import com.adventurersbag.dimension.StarterRoomPreview;
import com.adventurersbag.dimension.BagExpansionRoomsData;
import com.adventurersbag.rooms.BagRoomTags;
import com.adventurersbag.rooms.pack.RoomPacks;
import com.adventurersbag.dimension.BagInteriorData;
import net.minecraft.world.SimpleMenuProvider;
import com.adventurersbag.dimension.BagFullRoomTemplates;
import com.adventurersbag.dimension.BagRoomBiome;
import com.adventurersbag.dimension.BagUnlockedChunksData;
import com.adventurersbag.network.BagSchematicUpload;
import com.adventurersbag.network.BagUiPackets;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;

/**
 * Server-authoritative visual room planner. No client-supplied chunk coordinates:
 * a button ID is resolved against the viewport held by the server.
 * The Bag Maker and starter setup share this server-authoritative catalog.
 */
public final class BagExpansionPlannerMenu extends AbstractContainerMenu {
    public static final int SIDE = BagExpansionPlannerLayout.SIDE;
    public static final int CELLS = BagExpansionPlannerLayout.CELLS;
    public static final int OFFSET_X = CELLS;
    public static final int OFFSET_Z = CELLS + 1;
    public static final int SELECTED_STYLE = CELLS + 2;
    public static final int COUNT = CELLS + 3;
    public static final int SELECTED_CHUNK = CELLS + 4;
    public static final int CLIMATE_SETTING = CELLS + 6;
    public static final int UPLOAD_STATE = CELLS + 5; // 0 idle, 1 accepted, 2 rejected, 3 receiving
    private static final int MODE = CELLS + 7, STEP = CELLS + 8, PRICES = CELLS + 9;
    private static final int CUSTOM_PRICE = PRICES + BagRoomCatalog.MAX_ENTRIES;
    private static final int TEMPLATE_DETAILS = CUSTOM_PRICE + 1;
    private static final int STARTER_COMPLETED = TEMPLATE_DETAILS + 1;
    private static final int CUSTOM_ICONS = STARTER_COMPLETED + 1;
    public static final int ROOM_ICON_BASE = 400;
    public static final int PREVIOUS_STARTER = 344;
    public static final int TOGGLE_TREASURE_ROLE = 345;
    public static final int BUILD_ROOM = 340;
    public static final int BUILD_CUSTOM = 341;
    public static final int CYCLE_CLIMATE = 342;
    public static final int APPLY_CLIMATE = 343;
    public static final int STYLE_BASE = 20000;
    public static final int PAN_WEST = 330;
    public static final int PAN_EAST = 331;
    public static final int PAN_NORTH = 332;
    public static final int PAN_SOUTH = 333;
    public static final int CENTER_MAP = 334;
    public static final int DESELECT_CHUNK = 335;

    private static final int SHOP_RETURN = CUSTOM_ICONS + 2 * CELLS;
    private static final int STARTER_AE2_COST = SHOP_RETURN + 1;
    private static final int STARTER_AE2_STYLE = STARTER_AE2_COST + 1;
    private static final int ROOM_CURRENCIES = STARTER_AE2_STYLE + 1;
    private final SimpleContainerData data = new SimpleContainerData(ROOM_CURRENCIES + 2 * (BagRoomCatalog.MAX_ENTRIES + 1));
    private final int catalogRevision=com.adventurersbag.rooms.pack.RoomPacks.revision();
    private final ServerLevel level;
    private final java.util.List<net.minecraft.resources.ResourceLocation> biomeIds;
    private final Player viewer;
    private final ServerLevel openedFrom;
    private final boolean shop;
    private final com.adventurersbag.entity.BagMaker maker;
    public static final int RETURN_TO_SHOP = 350;
    public static final int SELECT_BIOME = 1000;

    public BagExpansionPlannerMenu(int id, Inventory inventory) {
        this(id, inventory, null);
    }

    public BagExpansionPlannerMenu(int id, Inventory inventory, ServerLevel level) {
        this(id, inventory, level, false, null);
    }

    private BagExpansionPlannerMenu(int id, Inventory inventory, ServerLevel level, boolean shop, com.adventurersbag.entity.BagMaker maker) {
        super(AdventurersBagMenus.EXPANSION_PLANNER.get(), id);
        this.level = level;
        this.viewer = inventory.player;
        biomeIds = viewer.level().registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.BIOME)
                .keySet().stream().sorted().toList();
        this.maker = maker;
        this.shop = shop;
        this.openedFrom = viewer.level() instanceof ServerLevel origin ? origin : null;
        addDataSlots(data);
        data.set(SHOP_RETURN, maker == null ? 0 : 1);
        data.set(SELECTED_CHUNK, -1);
        data.set(SELECTED_STYLE,BagRoomCatalog.ENTRIES.stream().filter(BagRoomCatalog.Entry::available).mapToInt(BagRoomCatalog.Entry::id).findFirst().orElse(-1));
        if (level != null) {
            if (shop) {
                data.set(MODE, BagInteriorData.get(level).setupPending() ? 2 : 1);
                for (var entry : BagRoomCatalog.ENTRIES)
                    setRoomPrice(PRICES + entry.id(), BagShopPrices.room(entry.templateName()));
                setRoomPrice(CUSTOM_PRICE, BagShopPrices.room("custom"));
                if (starter()) updateStarter();
                else data.set(SELECTED_STYLE,BagRoomCatalog.ENTRIES.stream().filter(BagRoomCatalog.Entry::available).mapToInt(BagRoomCatalog.Entry::id).findFirst().orElse(-1));
            }
            updateCells();
        }
    }

    public boolean canReturnToShop() { return data.get(SHOP_RETURN) != 0; }

    public static boolean openShopPlanner(ServerPlayer player, ServerLevel level) {
        return openShopPlanner(player, level, null);
    }

    public static boolean openShopPlanner(ServerPlayer player, ServerLevel level, com.adventurersbag.entity.BagMaker maker) {
        if (!BagInteriorData.get(level).setupPending() && !BagInterior.ensureInitialized(level)) {
            return error(player, "This bag's starter rooms could not be loaded.");
        }
        // Switch directly from the shop to the planner without recapturing the pointer.
        if (player.containerMenu instanceof BagMakerMenu) player.doCloseContainer();
        player.openMenu(new SimpleMenuProvider((id, inv, viewer) ->
                new BagExpansionPlannerMenu(id, inv, level, true, maker), Component.literal("Bag Maker - Room Planner")));
        if (player.containerMenu instanceof BagExpansionPlannerMenu menu) {
            menu.sendPlannerRoomNames(player);
            BagSchematicUpload.restoreLibrary(player, menu);
            return true;
        }
        return false;
    }

    public boolean shop() { return data.get(MODE) != 0; }
    public boolean setupFinished() { return data.get(MODE) == 3; }
    public boolean starter() { return data.get(MODE) == 2; }
    public int starterCompleted() { return data.get(STARTER_COMPLETED); }
    public int step() { return data.get(STEP); }
    public boolean customAe2() { return starter() && step() == 1 && selectedStyle() == 9; }
    public int templateDetails() { return data.get(TEMPLATE_DETAILS); }

    private String customKind() {
        if (!starter()) return "custom";
        return switch (step()) {
            case 0 -> "bedroom";
            case 1 -> customAe2() ? "ae2" : "treasure";
            case 2 -> "workshop";
            default -> "base";
        };
    }
    public String stepName() {
        return switch (step()) {
            case 0 -> "Bedroom";
            case 1 -> "Treasure Room";
            case 2 -> "Workshop";
            default -> "Extra Room";
        };
    }

    public boolean allows(BagRoomCatalog.Entry entry) {
        return !starter()||com.adventurersbag.rooms.pack.RoomPacks.starterAllowed(entry.templateName(),step());
    }

    private void setRoomPrice(int priceSlot, BagShopPrices.Price price) {
        data.set(priceSlot, price.count());
        int currencySlot = ROOM_CURRENCIES + 2 * (priceSlot - PRICES);
        int id = BuiltInRegistries.ITEM.getId(BuiltInRegistries.ITEM.get(price.itemId()));
        data.set(currencySlot, (short) id);
        data.set(currencySlot + 1, (short) (id >>> 16));
    }

    private BagShopPrices.Price roomPrice(int priceSlot, int count) {
        int currencySlot = ROOM_CURRENCIES + 2 * (priceSlot - PRICES);
        int id = (data.get(currencySlot) & 0xFFFF) | ((data.get(currencySlot + 1) & 0xFFFF) << 16);
        var item = BuiltInRegistries.ITEM.byId(id);
        return new BagShopPrices.Price(item == null ? ResourceLocation.withDefaultNamespace("air")
                : BuiltInRegistries.ITEM.getKey(item), count);
    }

    public BagShopPrices.Price price(boolean custom, int style) {
        var entry = BagRoomCatalog.get(style);
        String kind = custom ? customKind() : entry == null ? "custom" : entry.templateName();
        int priceSlot = starter() && custom && customAe2() ? PRICES + 9
                : custom || entry == null ? CUSTOM_PRICE : PRICES + style;
        int count = shop() && (!starter() || RoomPacks.starterUsesCatalogPrice(kind, step()))
                ? data.get(priceSlot) : 0;
        return roomPrice(priceSlot, count);
    }

    public BagShopPrices.Price starterAe2Price() {
        var entry = BagRoomCatalog.get(data.get(STARTER_AE2_STYLE));
        return roomPrice(PRICES + (entry == null ? 9 : entry.id()), data.get(STARTER_AE2_COST));
    }

    private void updateStarter() {
        var choices = BagInteriorData.get(level).choices();
        data.set(STARTER_COMPLETED, choices.size());
        var ae2Entry=choices.size()>1?BagRoomCatalog.byTemplate(choices.get(1).kind()):null;
        data.set(STARTER_AE2_STYLE,ae2Entry==null?9:ae2Entry.id());
        data.set(STARTER_AE2_COST,choices.size()>1&&com.adventurersbag.rooms.pack.RoomPacks.role(choices.get(1).kind()).equals("ae2")
                ? data.get(PRICES+(ae2Entry==null?9:ae2Entry.id())):0);
        int step = Math.min(choices.size(), 3);
        data.set(STEP, step);
        data.set(SELECTED_STYLE, BagRoomCatalog.ENTRIES.stream().filter(BagRoomCatalog.Entry::available).filter(this::allows).mapToInt(BagRoomCatalog.Entry::id).findFirst().orElse(-1));
        int selected = -1;
        data.set(CLIMATE_SETTING, 0);
        if (choices.size() == 4) {
            var last = choices.getLast();
            int biomeIndex = last.biome() == null ? -1 : biomeIds.indexOf(last.biome());
            data.set(CLIMATE_SETTING, biomeIndex + 1);
            var entry = BagRoomCatalog.byTemplate(last.kind());
            if (entry != null) data.set(SELECTED_STYLE, entry.id());
            selected = (SIDE / 2 + last.chunkZ()) * SIDE + SIDE / 2 + last.chunkX();
        }
        data.set(SELECTED_CHUNK, selected);
        updateCells();
    }

    private boolean chooseStarter(ServerPlayer player, boolean custom) {
        var progress = BagInteriorData.get(level);
        var choices = progress.choices();
        if (choices.size() < 4) {
            int target = selectedChunk();
            if (target < 0 || target >= CELLS || cellState(target) != 2)
                return error(player, "Select an empty starter chunk on the map.");
            int x = chunkX(target), z = chunkZ(target);
            BagInteriorData.Choice choice;
            String roomName;
            if (custom) {
                var uploaded = BagSchematicUpload.prepared(player);
                if (uploaded == null || 64 - uploaded.anchor() < 32)
                    return error(player, "Select a valid personal template for this room.");
                var found = level.getStructureManager().get(uploaded.id());
                if (found.isEmpty()) return error(player, "The personal template is missing.");
                var structure = found.get().save(new net.minecraft.nbt.CompoundTag());
                int details = StarterRoomPreview.inspect(structure, uploaded.anchor());
                String kind = customKind();
                if (kind.equals("bedroom") && StarterRoomPreview.arrival(details) == null)
                    return error(player, "Your bedroom needs a solid floor with two clear blocks above it for arrival.");
                if (com.adventurersbag.rooms.pack.RoomPacks.role(kind).equals("ae2") && (!BagFullRoomTemplates.isModLoaded("ae2")
                        || !StarterRoomPreview.hasInterface(details)))
                    return error(player, "An AE2 starter room needs a placed ME Interface in its template.");
                if (kind.equals("treasure") && !StarterRoomPreview.hasChest(details))
                    BagUiPackets.sendError(player, "This Treasure Room has no chest. Add one to receive loot.");
                roomName = uploaded.name();
                choice = new BagInteriorData.Choice(kind, uploaded.id(), 64 - uploaded.anchor(), x, z, 0, selectedBiome());
            } else {
                var entry = BagRoomCatalog.get(selectedStyle());
                if (entry == null || !allows(entry) || !entry.available()) return error(player, "This room is unavailable.");
                var template = BagRoomCatalog.chooseTemplate(entry.id(), level.getRandom());
                if (template == null || level.getStructureManager().get(template.structure()).isEmpty())
                    return error(player, "This room template is unavailable.");
                roomName = entry.title();
                choice = new BagInteriorData.Choice(entry.templateName(), template.structure(), template.bottomY(), x, z, 0, selectedBiome());
            }
            if (!BagShopPrices.canPayAtShop(player, starterPrices(choices, choice)))
                return error(player, BagShopPrices.insufficientFunds(player, starterPrices(choices, choice)));
            progress.choose(choice);
            nameRoom(player, x, z, roomName);
            updateStarter();
            broadcastChanges();
            if (progress.choices().size() < 4) {
                return true;
            }
        }
        var price = starterPrices(progress.choices(), null);
        if (!BagShopPrices.canPayAtShop(player, price))
            return error(player, BagShopPrices.insufficientFunds(player, price));
        try {
            if (!BagInterior.finishSetup(level))
                return error(player, "Starter rooms could not be placed. Check the server log and retry.");
        } catch (RuntimeException error) {
            com.adventurersbag.AdventurersBagMod.LOGGER.debug("Starter room placement failed", error);
            return error(player, "Starter rooms could not be placed. Check the server log and retry.");
        }
        BagShopPrices.payAtShop(player, price);
        player.inventoryMenu.broadcastFullState();
        data.set(MODE, 3);
        updateCells();
        broadcastChanges();
        return true;
    }

    private java.util.List<BagShopPrices.Price> starterPrices(
            java.util.List<BagInteriorData.Choice> choices, BagInteriorData.Choice next) {
        var prices = new java.util.ArrayList<BagShopPrices.Price>();
        for (int index = 0; index < choices.size() + (next == null ? 0 : 1); index++) {
            String kind = (index < choices.size() ? choices.get(index) : next).kind();
            if (!RoomPacks.starterUsesCatalogPrice(kind, index)) continue;
            var entry = BagRoomCatalog.byTemplate(kind);
            int priceSlot = entry == null ? CUSTOM_PRICE : PRICES + entry.id();
            prices.add(roomPrice(priceSlot, data.get(priceSlot)));
        }
        return prices;
    }

    private static boolean error(ServerPlayer player, String message) {
        BagUiPackets.sendError(player, message);
        return false;
    }

    public int cellState(int index) { return data.get(index) & 3; }
    private static final int ARRIVAL_FLAG = 1 << 14;
    public boolean arrivalPlot(int index) { return (data.get(index) & ARRIVAL_FLAG) != 0; }
    public int cellIcon(int index) { return ((data.get(index) & (ARRIVAL_FLAG - 1)) >> 2) - 1; }
    public static final int GENERIC_ROOM_ICON = BagRoomCatalog.MAX_ENTRIES;
    public int offsetX() { return data.get(OFFSET_X); }
    public int offsetZ() { return data.get(OFFSET_Z); }
    public int selectedStyle() { return data.get(SELECTED_STYLE); }
    public int unlockedCount() { return data.get(COUNT); }
    public int selectedChunk() { return data.get(SELECTED_CHUNK); }
    public java.util.List<net.minecraft.resources.ResourceLocation> biomeIds() {
        return biomeIds;
    }

    private net.minecraft.resources.ResourceLocation selectedBiome() {
        int selection = climateSetting();
        return selection > 0 && selection <= biomeIds.size() ? biomeIds.get(selection - 1) : null;
    }

    public int climateSetting() { return data.get(CLIMATE_SETTING); }
    public int uploadState() { return data.get(UPLOAD_STATE); }
    public void setUploadState(int state) {
        if (level == null) return;
        data.set(UPLOAD_STATE, state);
        int details = 0;
        if (state == 1 && viewer instanceof ServerPlayer player) {
            var template = BagSchematicUpload.prepared(player);
            if (template != null) details = level.getStructureManager().get(template.id())
                    .map(found -> StarterRoomPreview.inspect(found.save(new net.minecraft.nbt.CompoundTag()), template.anchor()))
                    .orElse(0);
        }
        data.set(TEMPLATE_DETAILS, details);
        broadcastChanges();
    }
    public int chunkX(int index) { return BagExpansionPlannerLayout.chunkX(index, offsetX()); }
    public int chunkZ(int index) { return BagExpansionPlannerLayout.chunkZ(index, offsetZ()); }

    private boolean occupiedChunk(int x, int z) {
        return BagExpansionRoomsData.forLevel(level).isGenerated(x, z) || firstObstruction(x, z) != null;
    }

    private static boolean waterlogged(net.minecraft.world.level.block.state.BlockState state) {
        return state.getOptionalValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED)
                .orElse(false);
    }

    private net.minecraft.core.BlockPos firstObstruction(int x, int z) {
        var chunk = level.getChunk(x, z);
        var border = com.adventurersbag.dimension.BagTemporaryBorder.forLevel(level);
        var pos = new net.minecraft.core.BlockPos.MutableBlockPos();
        for (int y = 32; y <= BagInterior.FLOOR_Y + 63; y++) {
            if (chunk.getSection(chunk.getSectionIndex(y)).hasOnlyAir()) continue;
            for (int dx = 0; dx < 16; dx++) for (int dz = 0; dz < 16; dz++) {
                pos.set(x * 16 + dx, y, z * 16 + dz);
                var state = chunk.getBlockState(pos);
                if (!state.isAir() && (waterlogged(state) || !border.isOwnedBorder(pos, state))) return pos.immutable();
            }
        }
        return null;
    }

    private void updateCells() {
        var chunks = BagUnlockedChunksData.forLevel(level);
        var interior = BagInteriorData.get(level);
        var choices = interior.choices();
        var expansions = BagExpansionRoomsData.forLevel(level);
        var tags = starter() ? null : BagRoomTags.get(level);
        var bedroom = choices.isEmpty() ? null : choices.getFirst();
        var landing = level.getDataStorage().get(com.adventurersbag.dimension.BagLandingData.FACTORY,
                com.adventurersbag.dimension.BagLandingData.STORAGE_ID);
        var anchor = landing == null ? null : landing.getAnchor();
        for (int i = 0; i < CELLS; i++) {
            int x = chunkX(i), z = chunkZ(i);
            var choice = interior.choiceAt(x, z);
            int state = starter()
                    ? (!BagInterior.isStartingChunk(x, z) ? 0 : choice == null ? 2 : 1)
                    : chunks.isUnlocked(x, z) ? 1 : chunks.canUnlockAdjacent(x, z) ? (occupiedChunk(x, z) ? 3 : 2) : 0;
            int icon = -1;
            if (state == 1) {
                String kind = choice == null ? expansions.kind(x, z) : choice.kind();
                if ("custom".equals(kind) && choice != null)
                    kind = choices.indexOf(choice) == 0 ? "bedroom" : "workshop";
                if (kind == null && tags != null) kind = taggedKind(tags, x, z);
                var entry = BagRoomCatalog.byTemplate(kind);
                icon = entry == null ? GENERIC_ROOM_ICON : entry.id();
            }
            boolean arrival = anchor != null ? x == (anchor.getX() >> 4) && z == (anchor.getZ() >> 4)
                    : bedroom != null && x == bedroom.chunkX() && z == bedroom.chunkZ();
            data.set(i, state | ((icon + 1) << 2) | (arrival ? ARRIVAL_FLAG : 0));
            var iconId = state == 1 ? expansions.icon(x, z) : null;
            int itemId = iconId == null ? 0 : net.minecraft.core.registries.BuiltInRegistries.ITEM
                    .getOptional(iconId).map(item -> net.minecraft.core.registries.BuiltInRegistries.ITEM.getId(item) + 1)
                    .orElse(0);
            data.set(CUSTOM_ICONS + i * 2, (short) itemId);
            data.set(CUSTOM_ICONS + i * 2 + 1, (short) (itemId >>> 16));
        }
        data.set(COUNT, chunks.count());
    }

    public net.minecraft.world.item.Item customIcon(int index) {
        int id = (data.get(CUSTOM_ICONS + index * 2) & 0xFFFF)
                | ((data.get(CUSTOM_ICONS + index * 2 + 1) & 0xFFFF) << 16);
        return id == 0 ? null : net.minecraft.core.registries.BuiltInRegistries.ITEM.byId(id - 1);
    }

    private java.util.Map<Long, String> plannerRoomNames = java.util.Map.of();

    public void setPlannerRoomNames(java.util.List<BagUiPackets.RoomEntry> entries) {
        var names = new java.util.HashMap<Long, String>();
        for (var entry : entries) names.put(BagRoomTags.key(entry.x(), entry.z()), entry.name());
        plannerRoomNames = java.util.Map.copyOf(names);
    }

    public String plannerRoomName(int index) {
        return plannerRoomNames.getOrDefault(BagRoomTags.key(chunkX(index), chunkZ(index)), "");
    }

    public void sendPlannerRoomNames(ServerPlayer player) {
        var bag = BagWorldDataManager.get().getRecordByDimension(level.dimension().location());
        if (bag == null) return;
        var extras = com.adventurersbag.data.BagExtrasData.forServer(player.getServer());
        var rooms = new java.util.HashSet<>(BagUnlockedChunksData.forLevel(level).snapshot());
        for (var choice : BagInteriorData.get(level).choices()) rooms.add(BagRoomTags.key(choice.chunkX(), choice.chunkZ()));
        var entries = new java.util.ArrayList<BagUiPackets.RoomEntry>();
        for (long key : rooms) {
            int x = (int) (key >> 32), z = (int) key;
            String name = extras.roomName(bag.getBagId(), x, z);
            if (!name.isBlank()) entries.add(new BagUiPackets.RoomEntry(x, z, name));
        }
        BagUiPackets.sendRoomDirectory(player, bag.getBagId(), entries);
    }

    public void renameSelectedRoom(ServerPlayer player, String name) {
        int index = selectedChunk();
        if (level == null || starter() || !stillValid(player) || index < 0 || cellState(index) != 1) return;
        int x = chunkX(index), z = chunkZ(index);
        var record = BagWorldDataManager.get().getRecordByDimension(level.dimension().location());
        if (record == null) return;
        var extras = com.adventurersbag.data.BagExtrasData.forServer(player.getServer());
        if (!extras.setRoomName(record.getBagId(), x, z, name)) {
            error(player, "Enter a room name with 1–32 visible characters.");
            return;
        }
        sendPlannerRoomNames(player);
        BagUiPackets.sendTransferStatus(player, "Room renamed.");
    }

    private void nameRoom(ServerPlayer player, int x, int z, String name) {
        var record = BagWorldDataManager.get().getRecordByDimension(level.dimension().location());
        if (record == null) return;
        var extras = com.adventurersbag.data.BagExtrasData.forServer(player.getServer());
        extras.setRoomName(record.getBagId(), x, z,
                name.substring(0, Math.min(name.length(), com.adventurersbag.data.BagExtrasData.NAME_LENGTH)));
    }

    private static String taggedKind(BagRoomTags tags, int x, int z) {
        for (var role : java.util.List.of(BagRoomTags.Role.AE2, BagRoomTags.Role.BEDROOM,
                BagRoomTags.Role.WORKSHOP, BagRoomTags.Role.TREASURE, BagRoomTags.Role.STORAGE)) {
            if (tags.has(x, z, role)) return role == BagRoomTags.Role.STORAGE
                    ? "base" : role.name().toLowerCase(java.util.Locale.ROOT);
        }
        return null;
    }

    public boolean isFor(com.adventurersbag.entity.BagMaker bagMaker) { return maker == bagMaker; }

    @Override public boolean stillValid(Player player) {
        if (level == null) return true; // Client-side display only.
        if (player != viewer || player.level() != (shop() ? openedFrom : level) || !(player instanceof ServerPlayer serverPlayer)) return false;
        BagRecord bag = BagWorldDataManager.get().getRecordByDimension(level.dimension().location());
        return bag != null && (shop() ? bag.getOwnerId().equals(serverPlayer.getUUID())
                : serverPlayer.hasPermissions(2) || bag.getOwnerId().equals(serverPlayer.getUUID()));
    }

    @Override public ItemStack quickMoveStack(Player player, int index) { return ItemStack.EMPTY; }

    public static final int INSPECT_BLOCKED_ROOM = 346;
    public static final int REGISTER_EXISTING_ROOM = 347;

    public static final int REVIEW_OBSTRUCTIONS = 348;
    public static final int CLEAR_OBSTRUCTIONS = 349;
    public static final String OBSTRUCTION_REVIEW = "Clear obstructions?";
    private record ObstructionReview(int x, int z,
            java.util.Map<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState> blocks) {}
    private ObstructionReview obstructionReview;

    private boolean clearObstructions(ServerPlayer player, boolean confirm) {
        var review = obstructionReview;
        obstructionReview = null;
        int selected = selectedChunk();
        if (!player.hasPermissions(2) || starter() || selected < 0 || selected >= CELLS) return false;
        int x = chunkX(selected), z = chunkZ(selected);
        if (!BagUnlockedChunksData.forLevel(level).canUnlockAdjacent(x, z)
                || BagExpansionRoomsData.forLevel(level).isGenerated(x, z))
            return error(player, "Only locked expansion chunks can be cleared.");

        var blocks = new java.util.LinkedHashMap<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState>();
        var border = com.adventurersbag.dimension.BagTemporaryBorder.forLevel(level);
        var cursor = new net.minecraft.core.BlockPos.MutableBlockPos();
        int solids = 0;
        for (int y = 32; y <= BagInterior.FLOOR_Y + 63; y++) {
            for (int dx = 0; dx < 16; dx++) for (int dz = 0; dz < 16; dz++) {
                cursor.set(x * 16 + dx, y, z * 16 + dz);
                var state = level.getBlockState(cursor);
                if (state.isAir() || (border.isOwnedBorder(cursor, state) && !waterlogged(state))) continue;
                if (state.hasBlockEntity() || (!state.liquid() && !waterlogged(state) && ++solids > 64))
                    return error(player, "This chunk contains a block entity or more than 64 solid obstructions. Inspect and clear it manually.");
                blocks.put(cursor.immutable(), state);
            }
        }
        // A tracked perimeter fence just across the chunk boundary can refill
        // the selected chunk. Include it in the review and drain it in place.
        for (var direction : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            for (int edge = 0; edge < 16; edge++) {
                int dx = direction.getStepX();
                int dz = direction.getStepZ();
                int bx = x * 16 + (dx == 0 ? edge : dx < 0 ? -1 : 16);
                int bz = z * 16 + (dz == 0 ? edge : dz < 0 ? -1 : 16);
                var pos = new net.minecraft.core.BlockPos(bx, BagInterior.ARRIVAL_Y, bz);
                var state = level.getBlockState(pos);
                if (waterlogged(state) && border.isOwnedBorder(pos, state)) blocks.put(pos, state);
            }
        }
        if (blocks.isEmpty()) return error(player, "There are no obstructions to clear.");
        if (!confirm) {
            obstructionReview = new ObstructionReview(x, z, blocks);
            var details = new StringBuilder(OBSTRUCTION_REVIEW).append("\nChunk (").append(x).append(", ").append(z)
                    .append(") · ").append(blocks.size()).append(" blocks will be drained or removed, including listed perimeter fences across the edge.\n");
            long liquids = blocks.values().stream().filter(state -> state.liquid()).count();
            if (liquids > 0) details.append("\n").append(liquids).append(" liquid blocks inside this chunk at review time. Flowing liquid may move before clearing.");
            blocks.forEach((pos, state) -> {
                if (!state.liquid()) details.append("\n").append(waterlogged(state) ? "Drain " : "Remove ").append(state.getBlock().getName().getString())
                        .append(" at ").append(pos.toShortString());
            });
            return error(player, details.toString());
        }
        if (review == null || review.x() != x || review.z() != z || !review.blocks().entrySet().stream().filter(entry -> !entry.getValue().liquid()).allMatch(entry ->
                        entry.getValue().equals(blocks.get(entry.getKey())))
                || blocks.entrySet().stream().filter(entry -> !entry.getValue().liquid()).anyMatch(entry ->
                        !entry.getValue().equals(review.blocks().get(entry.getKey()))))
            return error(player, "The obstructions changed. Review them again before clearing.");
        // Apply the reviewed changes before notifying neighbors, so draining a fence
        // cannot change a later target while the cleanup is still running.
        for (var entry : blocks.entrySet()) {
            var state = entry.getValue();
            var replacement = waterlogged(state)
                    ? state.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED, false)
                    : net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
            level.setBlock(entry.getKey(), replacement, net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        }
        updateCells();
        broadcastChanges();
        var remaining = firstObstruction(x, z);
        if (remaining != null) {
            return error(player, "Still blocked by " + level.getBlockState(remaining).getBlock().getName().getString()
                    + " at " + remaining.toShortString() + ".");
        }
        BagUiPackets.sendTransferStatus(player, "Obstructions cleared. This chunk is available.");
        return true;
    }

    private boolean recoverExistingRoom(ServerPlayer player, boolean register) {
        int selected = selectedChunk();
        if (starter() || selected < 0 || selected >= CELLS) return false;
        int x = chunkX(selected), z = chunkZ(selected);
        var chunks = BagUnlockedChunksData.forLevel(level);
        if (!chunks.canUnlockAdjacent(x, z)) return error(player, "This chunk is no longer available for recovery.");
        var obstruction = firstObstruction(x, z);
        if (obstruction == null) return error(player, "No existing construction was found.");
        if (!register) {
            var pending = BagExpansionRoomsData.forLevel(level).pendingPlacement(x, z);
            String prefix = pending == null ? "" : "Room placement interrupted: " + pending.template() + ".\n";
            var block = level.getBlockState(obstruction).getBlock().getName().getString();
            return error(player, prefix + "First blocking block: " + block + " at " + obstruction.toShortString()
                    + ". An operator can register an existing room without replacing its blocks.");
        }
        if (!player.hasPermissions(2)) return false;
        var receipts = BagExpansionRoomsData.forLevel(level);
        if (!chunks.unlockAdjacent(x, z)) return false;
        receipts.markGenerated(x, z);
        receipts.identify(x, z, "custom");
        receipts.finishPlacement(x, z);
        nameRoom(player, x, z, "Recovered Room");
        updateCells();
        broadcastChanges();
        BagUiPackets.sendTransferStatus(player, "Registered the existing room at (" + x + ", " + z + ").");
        return true;
    }

    private boolean placeWithRecord(int x, int z, String template, int floor,
                                    java.util.function.BooleanSupplier placement) {
        var rooms = BagExpansionRoomsData.forLevel(level);
        rooms.beginPlacement(x, z, new BagExpansionRoomsData.Placement(template, floor, shop));
        try {
            level.getDataStorage().save();
            return placement.getAsBoolean();
        } catch (RuntimeException failure) {
            com.adventurersbag.AdventurersBagMod.LOGGER.debug(
                    "Room placement interrupted at ({}, {}) in {}", x, z, level.dimension().location(), failure);
            return rooms.isGenerated(x, z);
        } finally {
            updateCells();
            broadcastChanges();
        }
    }

    public void buildNamedRoom(ServerPlayer player, boolean custom, String name) {
        String title = name.strip();
        if (title.isEmpty() || title.length() > 32 || title.codePoints().anyMatch(Character::isISOControl)) {
            error(player, "Enter a room name with 1–32 visible characters.");
            return;
        }
        int target = selectedChunk();
        if (target < 0 || target >= CELLS || !stillValid(player)) return;
        int x = chunkX(target), z = chunkZ(target);
        boolean selectingStarter = starter();
        if (clickMenuButton(player, custom ? BUILD_CUSTOM : BUILD_ROOM)) {
            nameRoom(player, x, z, title);
            sendPlannerRoomNames(player);
            if (!selectingStarter) {
                var bag = BagWorldDataManager.get().getRecordByDimension(level.dimension().location());
                if (bag != null) BagUiPackets.sendNames(player, bag.getBagId(), x, z);
                BagUiPackets.sendTransferStatus(player, title + " built.");
            }
        }
    }

    @Override public boolean clickMenuButton(Player player, int id) {
        if(catalogRevision!=com.adventurersbag.rooms.pack.RoomPacks.revision())return false;
        if (level == null || !stillValid(player) || !(player instanceof ServerPlayer serverPlayer)) return false;
        if (id == RETURN_TO_SHOP) {
            if (maker == null || !maker.isAlive() || maker.level() != player.level()
                    || player.distanceToSqr(maker) > 64 || player.isSpectator())
                return error(serverPlayer, "Go back to the Bag Maker to reopen the shop.");
            serverPlayer.doCloseContainer();
            BagMakerMenu.open(serverPlayer, maker, -1);
            return true;
        }
        if (setupFinished()) return false;
        if (id >= SELECT_BIOME && id < STYLE_BASE) {
            int selection = id - SELECT_BIOME;
            if (selection > biomeIds().size()) return false;
            data.set(CLIMATE_SETTING, selection);
            broadcastChanges();
            return true;
        }
        if (id == REVIEW_OBSTRUCTIONS || id == CLEAR_OBSTRUCTIONS)
            return clearObstructions(serverPlayer, id == CLEAR_OBSTRUCTIONS);
        obstructionReview = null;
        if (id == INSPECT_BLOCKED_ROOM || id == REGISTER_EXISTING_ROOM)
            return recoverExistingRoom(serverPlayer, id == REGISTER_EXISTING_ROOM);
        if (id >= ROOM_ICON_BASE && id < ROOM_ICON_BASE + CELLS) {
            int index = id - ROOM_ICON_BASE;
            if (cellState(index) != 1) return false;
            ItemStack held = player.getMainHandItem();
            BagExpansionRoomsData.forLevel(level).setIcon(chunkX(index), chunkZ(index), held.isEmpty()
                    ? null : net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(held.getItem()));
            updateCells();
            broadcastChanges();
            return true;
        }
        if (id >= STYLE_BASE && id < STYLE_BASE + BagRoomCatalog.ENTRIES.size()) {
            BagRoomCatalog.Entry requested = BagRoomCatalog.get(id - STYLE_BASE);
            if (requested == null || !requested.available() || !allows(requested)
                    || (starter() && BagInteriorData.get(level).choices().size() == 4)) return false;
            data.set(SELECTED_STYLE, requested.id());
        } else if (starter()) {
            if (id == TOGGLE_TREASURE_ROLE && step() == 1 && BagFullRoomTemplates.isModLoaded("ae2")) {
                data.set(SELECTED_STYLE, customAe2() ? 5 : 9);
                broadcastChanges();
                return true;
            }
            if (id >= 0 && id < CELLS && cellState(id) == 2) {
                data.set(SELECTED_CHUNK, id);
                broadcastChanges();
                return true;
            }
            if (id == PREVIOUS_STARTER) {
                BagInteriorData.get(level).undoChoice();
                updateStarter();
                broadcastChanges();
                return true;
            }
            return (id == BUILD_ROOM || id == BUILD_CUSTOM) && chooseStarter(serverPlayer, id == BUILD_CUSTOM);
        } else if (id == DESELECT_CHUNK) {
            data.set(SELECTED_CHUNK, -1);
        } else if (id >= PAN_WEST && id <= CENTER_MAP) {
            int x = offsetX(), z = offsetZ();
            switch (id) {
                case PAN_WEST -> x -= 4;
                case PAN_EAST -> x += 4;
                case PAN_NORTH -> z -= 4;
                case PAN_SOUTH -> z += 4;
                case CENTER_MAP -> { x = 0; z = 0; }
                default -> { }
            }
            data.set(SELECTED_CHUNK, -1);
            data.set(OFFSET_X, BagExpansionPlannerLayout.pan(0, x));
            data.set(OFFSET_Z, BagExpansionPlannerLayout.pan(0, z));
        } else if (id >= 0 && id < CELLS) {
            int x = chunkX(id), z = chunkZ(id);
            data.set(SELECTED_CHUNK, id);
            BagRecord selectedBag = BagWorldDataManager.get().getRecordByDimension(level.dimension().location());
            if (selectedBag != null) BagUiPackets.sendNames(serverPlayer,selectedBag.getBagId(),x,z);
        } else if (id == APPLY_CLIMATE) {
            int target = selectedChunk();
            if (target < 0 || target >= CELLS) {
                return error(serverPlayer, "Select an already built (green) chunk before applying biome.");
            }
            int x = chunkX(target), z = chunkZ(target);
            if (!BagUnlockedChunksData.forLevel(level).isUnlocked(x, z)) {
                return error(serverPlayer, "Set Climate is for existing rooms. New rooms use the climate selected when built.");
            }
            if (climateSetting() == 0) {
                return error(serverPlayer, "Choose a biome other than Template Default to update an existing room.");
            }
            BagRoomBiome.applyBiome(level, x, z, selectedBiome());
            BagUiPackets.sendTransferStatus(serverPlayer, "Updated chunk (" + x + ", " + z + ") climate to "
                    + selectedBiome());
        } else if (id == BUILD_ROOM || id == BUILD_CUSTOM) {
            int target = selectedChunk();
            if (target < 0 || target >= CELLS) {
                return error(serverPlayer, "Select a gold chunk on the map before building.");
            }
            int x = chunkX(target), z = chunkZ(target);
            var chunks = BagUnlockedChunksData.forLevel(level);
            var receipts = BagExpansionRoomsData.forLevel(level);
            if (chunks.isUnlocked(x, z) || receipts.isGenerated(x, z) || occupiedChunk(x, z))
                return error(serverPlayer, "This chunk already has a room. No payment was taken.");
            if (!chunks.canUnlockAdjacent(x, z))
                return error(serverPlayer, "That chunk is no longer available. No payment was taken.");
            var price = price(id == BUILD_CUSTOM, selectedStyle());
            var charges = java.util.List.of(price);
            if (shop && !BagShopPrices.canPayAtShop(player, charges))
                return error(serverPlayer, BagShopPrices.insufficientFunds(player, charges));
            boolean placed;
            String label;
            if (id == BUILD_CUSTOM) {
                BagSchematicUpload.Prepared uploaded = BagSchematicUpload.prepared(serverPlayer);
                if (uploaded == null) {
                    return error(serverPlayer, "Upload a local schematic first.");
                }
                label = uploaded.name();
                try {
                    placed = placeWithRecord(x, z, uploaded.id().toString(), 64 - uploaded.anchor(),
                            () -> BagExpansionRoomBuilder.buildFullTemplateAndUnlock(level, x, z,
                                    uploaded.id(), 64 - uploaded.anchor()));
                } catch (RuntimeException ex) {
                    // Some modded block entities can throw during NBT restore.
                    // Log the whole stack trace and keep the template selected;
                    // never report construction success or mark an unbuilt room.
                    com.adventurersbag.AdventurersBagMod.LOGGER.debug(
                            "Personal schematic placement failed: {} at chunk ({},{}) in {}",
                            uploaded.id(), x, z, level.dimension().location(), ex);
                    String error = "Custom room placement failed: " + ex.getClass().getSimpleName()
                            + ": " + String.valueOf(ex.getMessage()) + ". The upload is still available."
                            + " Check server latest.log for the full stack trace.";
                    BagUiPackets.sendError(serverPlayer,error);
                    return false;
                }
            } else {
                BagRoomCatalog.Entry selection = BagRoomCatalog.get(selectedStyle());
                if (selection == null || !selection.available()) return error(serverPlayer, "This room is unavailable.");
                if("ae2".equals(com.adventurersbag.rooms.pack.RoomPacks.role(selection.templateName()))&&com.adventurersbag.rooms.BagRoomTags.get(level).ae2Purchased()){
                    String message="This bag already has its AE2 room. Only one AE2 room can be placed per bag.";
                    BagUiPackets.sendError(serverPlayer,message);return false;
                }
                BagFullRoomTemplates.Selection template = BagRoomCatalog.chooseTemplate(selection.id(), level.getRandom());
                if (template == null) return error(serverPlayer, "This room template is unavailable.");
                placed = placeWithRecord(x, z, template.structure().toString(), template.bottomY(),
                        () -> BagExpansionRoomBuilder.buildFullTemplateAndUnlock(
                                level, x, z, template.structure(), template.bottomY()));
                label = template.label();
            }
            if (!placed) {
                if (firstObstruction(x, z) == null)
                    return error(serverPlayer, "Placement stopped before leaving blocking blocks. You can retry from Review & Build. No payment was taken.");
                return error(serverPlayer, "Room placement interrupted. Select the red square and click Inspect. No payment was taken.");
            }
            BagExpansionRoomsData.forLevel(level).identify(x, z, id == BUILD_CUSTOM ? "custom"
                    : BagRoomCatalog.get(selectedStyle()).templateName());
            if (id == BUILD_CUSTOM) nameRoom(serverPlayer, x, z, label);
            if (shop) {
                BagShopPrices.payAtShop(player, charges);
                serverPlayer.inventoryMenu.broadcastFullState();
            }
            receipts.finishPlacement(x, z);
            data.set(SELECTED_CHUNK, target);
            updateCells();
            broadcastChanges();
            if (climateSetting() != 0) {
                BagRoomBiome.applyBiome(level, x, z, selectedBiome());
            }
            // Retain the uploaded selection after successful construction.
            String roles=BagFullRoomTemplates.isModLoaded("ae2")&&com.adventurersbag.rooms.BagRoomTags.get(level).has(x,z,com.adventurersbag.rooms.BagRoomTags.Role.AE2)?" Tagged AE2 and Treasure; default storage.":"";
            BagUiPackets.sendTransferStatus(serverPlayer, "Built " + label + " at (" + x + ", " + z + ")." + roles);
        } else return false;
        updateCells();
        broadcastChanges();
        return true;
    }
}
