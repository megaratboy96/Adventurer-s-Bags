package com.adventurersbag.config;

import com.adventurersbag.AdventurersBagMod;
import com.adventurersbag.menu.BagShopPrices;
import com.adventurersbag.menu.BagShopPrices.Price;
import com.adventurersbag.rooms.pack.RoomPackConfig;
import com.adventurersbag.menu.BagRoomCatalog;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

public final class BagConfigFiles {
    private static final ModConfigSpec.Builder B = new ModConfigSpec.Builder();

    private static final int DEFAULT_MAX_BAGS_PER_PLAYER = 5;
    public static final ModConfigSpec.BooleanValue REPAIR_ENABLED=B.define("repair.enabled",true);
    public static final ModConfigSpec.IntValue REPAIR_INTERVAL=B.comment("Ticks per repair pulse. Default 100 is approximately five seconds.").defineInRange("repair.intervalTicks",100,20,72000);
    public static final ModConfigSpec.IntValue REPAIR_PERCENT=B.comment("Percent of maximum durability restored per pulse.").defineInRange("repair.percentPerPulse",1,1,100);
    public static final ModConfigSpec.IntValue REPAIR_LEVEL_COST=B.comment("Experience levels per bag per successful pulse; zero makes repair free. No charge when nothing is repaired.").defineInRange("repair.levelCost",0,0,100);
    public static final ModConfigSpec.BooleanValue UNCRAFT_ENABLED=B.comment("Enable the uncrafting workbench mode. Disabled modes are omitted from the UI.").define("uncrafting.enabled",true);
    public static final ModConfigSpec.BooleanValue DISENCHANT_ENABLED=B.comment("Enable the disenchanting workbench mode. Disabled modes are omitted from the UI.").define("disenchanting.enabled",true);
    public static final ModConfigSpec.BooleanValue DISENCHANT_REQUIRE_BOOK = B
            .comment("Consume an ordinary book when extracting enchantments.")
            .define("disenchanting.requireBook", false);
    public static final ModConfigSpec.IntValue MAX_BAGS_PER_PLAYER = B
            .comment("Maximum owned bags per player. Existing bags are kept if the limit is lowered.")
            .defineInRange("bags.maxPerPlayer", DEFAULT_MAX_BAGS_PER_PLAYER, 1, 50);
    public static final ModConfigSpec.ConfigValue<List<? extends String>> UNCRAFT_RECIPES=B.comment("Exact recipe IDs that may not be uncrafted.").defineListAllowEmpty("uncrafting.excludedRecipes",List.of(),v->v instanceof String s && net.minecraft.resources.ResourceLocation.tryParse(s)!=null);
    public static final ModConfigSpec.ConfigValue<List<? extends String>> UNCRAFT_ITEMS=B.comment("Item IDs that may not be uncrafted, regardless of recipe.").defineListAllowEmpty("uncrafting.excludedItems",List.of(),v->v instanceof String s && net.minecraft.resources.ResourceLocation.tryParse(s)!=null);
    public static final ModConfigSpec.BooleanValue HOSTILE_TRANSPORT=B.comment("Allow hostile mobs in targeted transfers and companion travel. Passive companions remain supported.").define("transport.allowHostileMobs",true);
    public static final ModConfigSpec.ConfigValue<Object> EXPANDED_LIMIT = B
            .comment("Items per expanded storage slot, from 1 to 2147483647.",
                    "Existing over-limit items are preserved and remain withdrawable.")
            .<Object>define("storage.expandedLimit", Integer.MAX_VALUE, value -> parseExpandedLimit(value) > 0);
    public static final ModConfigSpec.BooleanValue FRESH_MEKANISM=B.comment("Initialize Mekanism machines and transmitters as unused blocks, including built-in rooms. Facing/layout are kept; inventories, upgrades, energy, chemicals and fluids are cleared.").define("templates.freshMekanism",true);
    public static final ModConfigSpec.ConfigValue<List<? extends String>> BLOCK_LIMITS=B.comment("Maximum counts per uploaded room, written as block_id=maximum. Zero forbids that block. Unlisted blocks have no additional count limit.").defineListAllowEmpty("templates.blockLimits",List.of(),BagConfigFiles::validBlockLimit);
    public static final ModConfigSpec.ConfigValue<List<? extends String>> ADDITIONAL_BLOCK_HAZARDS = B
            .comment("Additional unsafe blocks for bag landings, as namespaced block IDs.",
                    "These supplement the built-in hazards. IDs for blocks that are not installed have no effect.")
            .defineListAllowEmpty("exitSafety.additionalBlockHazards", List.of(),
                    value -> value instanceof String id && id.contains(":") && ResourceLocation.tryParse(id) != null);

    public static final ModConfigSpec.BooleanValue ALLOW_PLAYER_UPLOADS;
    public static final ModConfigSpec.BooleanValue ALLOW_ENTITIES;
    public static final ModConfigSpec.BooleanValue REQUIRE_ADMIN_APPROVAL;
    public static final ModConfigSpec.IntValue MAX_HEIGHT;
    public static final ModConfigSpec.IntValue MAX_FILE_SIZE_MB;
    public static final ModConfigSpec.BooleanValue OWNER_BACKUP_EXPORT;

    static {
        B.push("schematics");
        ALLOW_PLAYER_UPLOADS = B.comment("Let bag owners import their own local Create schematics.")
                .define("allowPlayerUploads", true);
        ALLOW_ENTITIES = B.comment("Preserve approved decorative entities from imported structures.")
                .define("allowEntities", true);
        REQUIRE_ADMIN_APPROVAL = B.comment("Only operators can upload while this is enabled.")
                .define("requireAdminApproval", false);
        MAX_HEIGHT = B.comment("Maximum custom room height, in blocks.")
                .defineInRange("maxHeight", 64, 1, 64);
        MAX_FILE_SIZE_MB = B.comment("Maximum compressed NBT upload size (MiB). Hard limit is 4 MiB.")
                .defineInRange("maxFileSizeMB", 4, 1, 4);
        B.pop();
        OWNER_BACKUP_EXPORT = B.comment("Allow bag owners to export their own bags without operator permissions.")
                .define("backups.allowOwnerBackupExport", false);
    }


    public static final ModConfigSpec.BooleanValue BUILTINS=B.comment("Offer built-in catalog rooms. Existing rooms are never removed.").define("roomPacks.showBuiltinRooms",true);
    public static final ModConfigSpec.ConfigValue<List<? extends String>> DISABLED=B.comment("Hidden room IDs, e.g. adventurersbag:pool or medieval:workshop.").defineListAllowEmpty("roomPacks.disabledRooms",List.of(),v->v instanceof String s&&net.minecraft.resources.ResourceLocation.tryParse(s)!=null);
    public static final ModConfigSpec.ConfigValue<List<? extends String>> PRICES = B.comment(
            "Bag Maker price overrides for built-in, custom, and datapack rooms.",
            "Use room_id=item_id,count, e.g. adventurersbag:base=minecraft:diamond,1. Zero is free.")
            .defineListAllowEmpty("roomPacks.priceOverrides", List.of(), value -> RoomPackConfig.parsePriceOverride(value) != null);

    public static final ModConfigSpec.IntValue VERTICAL_RANGE = B.comment("Nearby pickup height above and below the player. Horizontal range is configured separately.").defineInRange("treasure.verticalRange", 4, 1, 32);
    public static final ModConfigSpec.IntValue HORIZONTAL_RANGE = B.comment("Nearby pickup radius in blocks, measured horizontally from the player.").defineInRange("treasure.horizontalRange", 16, 1, 32);
    public static final ModConfigSpec.IntValue COOLDOWN = B.comment("Ticks between transport actions per player.").defineInRange("treasure.cooldownTicks", 20, 1, 1200);
    public static final ModConfigSpec.BooleanValue TREASURE_TRANSFERS = B
            .comment("Allow manual item, equipment and fluid transfers to treasure rooms.")
            .define("treasure.allowTreasureTransfers", true);
    public static final ModConfigSpec.BooleanValue STRUCTURE_MOVES = B
            .comment("Allow players to move structures into treasure rooms.")
            .define("treasure.allowStructureMoves", true);

    private static final ConfiguredPrice BAG_PRICE;
    private static final ConfiguredPrice UPGRADE_PRIMARY;
    private static final ConfiguredPrice UPGRADE_SECONDARY;

    private record ConfiguredPrice(Price fallback, ModConfigSpec.ConfigValue<String> item,
                                   ModConfigSpec.IntValue count) {
        Price get() {
            if (!SPEC.isLoaded()) return fallback;
            var id = ResourceLocation.tryParse(item.get());
            if (id == null || !BuiltInRegistries.ITEM.containsKey(id)) id = fallback.itemId();
            return new Price(id, count.get());
        }
    }

    private static ConfiguredPrice definePrice(ModConfigSpec.Builder builder, String path, Price fallback) {
        builder.push(path);
        var item = builder.define("item", fallback.itemId().toString(), value ->
                value instanceof String name && ResourceLocation.tryParse(name) != null
                        && !ResourceLocation.parse(name).equals(ResourceLocation.withDefaultNamespace("air")));
        var count = builder.comment("Set to zero to waive this cost.").defineInRange("count", fallback.count(), 0, 64);
        builder.pop();
        return new ConfiguredPrice(fallback, item, count);
    }

    public static Price bagPrice() { return BAG_PRICE.get(); }

    public static List<Price> expandedStoragePrices() {
        return List.of(UPGRADE_PRIMARY.get(), UPGRADE_SECONDARY.get());
    }

    private static final int DEFAULT_EMERALDS = 10;
    private static final Map<String, ModConfigSpec.IntValue> ROOMS = new LinkedHashMap<>();
    public static final ModConfigSpec.ConfigValue<String> ROOM_CURRENCY;
    private static final int DEFAULT_SECOND_CHEST_CHANCE = 25;
    private static final ModConfigSpec.IntValue SECOND_LOOT_CHEST_CHANCE;

    static {
        var builder = B;
        builder.push("shop");
        BAG_PRICE = definePrice(builder, "bag", BagShopPrices.BAG);
        builder.push("expandedStorage");
        UPGRADE_PRIMARY = definePrice(builder, "primary", BagShopPrices.EXPANDED_STORAGE.get(0));
        UPGRADE_SECONDARY = definePrice(builder, "secondary", BagShopPrices.EXPANDED_STORAGE.get(1));
        builder.pop();
        ROOM_CURRENCY = builder.comment("Registered item used for emerald-priced rooms. Other payment items keep their own prices.")
                .define("roomCurrency", "minecraft:emerald", value -> {
                    var id = value instanceof String name ? ResourceLocation.tryParse(name) : null;
                    return id != null && !ResourceLocation.withDefaultNamespace("air").equals(id);
                });
        builder.comment("Bag Maker room prices. -1 uses the room default; 0 is free. The fourth starter room is included.",
                        "Standard room prices use roomCurrency. AE2 uses 256k ME Storage Components and Mekanism uses Digital Miners.")
                .push("rooms");
        for (var room : BagRoomCatalog.ENTRIES.subList(0, BagRoomCatalog.BUILTIN_COUNT)) {
            String template = room.templateName();
            ROOMS.put(template, builder.defineInRange(template, defaultRoomCount(template), -1, 64));
        }
        ROOMS.put("custom", builder.defineInRange("custom", DEFAULT_EMERALDS, -1, 64));
        builder.pop();
        builder.pop();
        builder.push("village");
        SECOND_LOOT_CHEST_CHANCE = builder.comment("Percent chance for a newly generated village shop to have a second loot chest.")
                .defineInRange("secondLootChestChance", DEFAULT_SECOND_CHEST_CHANCE, 0, 100);
        builder.pop();
    }


    public static int secondLootChestChance() {
        return SPEC.isLoaded() ? SECOND_LOOT_CHEST_CHANCE.get() : DEFAULT_SECOND_CHEST_CHANCE;
    }

    private static int defaultRoomCount(String template) {
        return switch (template) {
            case "base" -> 5;
            case "ae2", "mekanism_ore_processing" -> 1;
            default -> DEFAULT_EMERALDS;
        };
    }

    public static int builtInRoomCount(String template) {
        var setting = ROOMS.get(template);
        int price = setting == null || !SPEC.isLoaded() ? -1 : setting.get();
        return price >= 0 ? price : defaultRoomCount(template);
    }


    public static final ModConfigSpec SPEC = B.build();

    private BagConfigFiles() {}

    public static void register(ModContainer container) {
        String modId = AdventurersBagMod.MOD_ID;
        container.registerConfig(ModConfig.Type.SERVER, SPEC, modId + "/" + modId + "-server.toml");
    }

    public static boolean validBlockLimit(Object value){
        if(!(value instanceof String s))return false;
        var parts=s.split("=",-1);
        if(parts.length!=2||net.minecraft.resources.ResourceLocation.tryParse(parts[0].trim())==null)return false;
        try{return Integer.parseInt(parts[1].trim())>=0;}catch(NumberFormatException e){return false;}
    }
    public static int maxBagsPerPlayer() {
        return SPEC.isLoaded() ? MAX_BAGS_PER_PLAYER.get() : DEFAULT_MAX_BAGS_PER_PLAYER;
    }

    public static boolean disenchantingRequiresBook() {
        return SPEC.isLoaded() && DISENCHANT_REQUIRE_BOOK.get();
    }

    public static int expandedLimit() {
        return SPEC.isLoaded() ? parseExpandedLimit(EXPANDED_LIMIT.get()) : Integer.MAX_VALUE;
    }

    private static int parseExpandedLimit(Object value) {
        if (value instanceof Integer number) return number;
        if (value instanceof String legacy) {
            return switch (legacy) {
                case "FOUR_K" -> 4096;
                case "EIGHT_K" -> 8192;
                case "SIXTEEN_K" -> 16384;
                case "THIRTY_TWO_K" -> 32768;
                case "SIXTY_FOUR_K" -> 65536;
                case "ONE_TWENTY_EIGHT_K" -> 131072;
                case "MAXIMUM" -> Integer.MAX_VALUE;
                default -> 0;
            };
        }
        return 0;
    }
    public static boolean hostileTransport(){return !SPEC.isLoaded()||HOSTILE_TRANSPORT.get();}
    public static boolean excludedRecipe(String id,String item){return SPEC.isLoaded()&&(UNCRAFT_RECIPES.get().contains(id)||UNCRAFT_ITEMS.get().contains(item));}
}
