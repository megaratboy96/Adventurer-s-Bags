package com.adventurersbag.menu;

import com.adventurersbag.dimension.BagFullRoomTemplates;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import java.util.List;
import java.util.Locale;

/**
 * Catalog metadata is deliberately separate from the map/screen. Each entry
 * refers to an actual, server-supported generator; this catalog must never
 * offer a decorative placeholder that the server cannot construct.
 *
 * All selectable entries now use full author-provided NBT structures.
 * Server room packs extend the built-in registry and synchronize metadata to clients.
 */
public final class BagRoomCatalog {
    public record Entry(int id, String templateName, String title, String category, String description, Item icon) {
        public Item icon() {
            String modItem = switch (templateName) {
                case "ae2" -> "ae2:item_storage_cell_256k";
                case "mekanism_ore_processing" -> "mekanism:ultimate_control_circuit";
                case "botany" -> "botanypots:terracotta_botany_pot";
                default -> null;
            };
            if (modItem == null) return icon;
            return BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(modItem)).orElse(icon);
        }

        public boolean matches(String search, String categoryFilter) {
            if (!"All".equals(categoryFilter) && !category.equals(categoryFilter)) return false;
            String query = search.trim().toLowerCase(Locale.ROOT);
            return title.toLowerCase(Locale.ROOT).contains(query)
                    || description.toLowerCase(Locale.ROOT).contains(query)
                    || category.toLowerCase(Locale.ROOT).contains(query);
        }
        public boolean available() {
            return com.adventurersbag.rooms.pack.RoomPacks.visible(templateName) && available(BagFullRoomTemplates::isModLoaded);
        }
        boolean available(java.util.function.Predicate<String> installed) {
            // Built-in optional rooms remain gated behind their required mods.
            return switch (templateName) {
                case "ae2" -> installed.test("ae2");
                case "mekanism_ore_processing" -> installed.test("mekanism") && installed.test("mekanismgenerators");
                case "botany" -> installed.test("botanypots");
                default -> true;
            };
        }
    }

    public static final List<String> CATEGORIES = List.of("All", "Utility", "Knowledge", "Treasure", "Custom");
    public static final int BUILTIN_COUNT = 12;
    public static final int MAX_ENTRIES = 128;
    public static volatile List<Entry> ENTRIES = List.of(
            new Entry(0, "base", "Base Room", "Custom", "Random carpet color from 15 base designs", Items.WHITE_CARPET),
            new Entry(1, "ice", "Ice Room", "Custom", "Updated ice room (biome effects not yet enabled)", Items.BLUE_ICE),
            new Entry(2, "bedroom", "Bedroom", "Custom", "Furnished bedroom template", Items.RED_BED),
            new Entry(3, "forge", "Forge", "Custom", "Updated forge template (hot biome not yet enabled)", Items.BLAST_FURNACE),
            new Entry(4, "kitchen", "Kitchen", "Custom", "Updated furnished kitchen template", Items.SMOKER),
            new Entry(5, "treasure", "Treasure Room", "Custom", "Original decorated treasure room with armor stands", Items.DIAMOND),
            new Entry(6, "workshop", "Workshop", "Custom", "Updated furnished workshop design, lowered one block", Items.CRAFTING_TABLE),
            new Entry(7, "greenhouse", "Greenhouse", "Custom", "Tall greenhouse with stone underfloor", Items.GLASS),
            new Entry(8, "pool", "Pool", "Custom", "Deep pool; fluid boundaries not yet enforced", Items.WATER_BUCKET),
            new Entry(9, "ae2", "AE2 Treasure Room", "Custom", "Stores loot in your ME network", Items.REDSTONE),
            new Entry(10, "botany", "Botany Pots Room", "Custom", "Requires Botany Pots", Items.FLOWER_POT),
            new Entry(11, "mekanism_ore_processing", "Mekanism Ore Processing", "Utility",
                    "Requires Mekanism and Mekanism Generators", Items.RAW_IRON)
    );

    public static synchronized void setPackEntries(java.util.List<Entry> entries) {
        var all=new java.util.ArrayList<Entry>(ENTRIES.subList(0,BUILTIN_COUNT));all.addAll(entries);ENTRIES=List.copyOf(all);
    }

    private BagRoomCatalog() { }

    static {
        for (int i = 0; i < ENTRIES.size(); i++) {
            if (ENTRIES.get(i).id() != i) {
                throw new IllegalStateException("Room catalog IDs must remain contiguous");
            }
        }
    }

    public static Entry byTemplate(String kind) {
        for (var entry : ENTRIES) if (entry.templateName().equals(kind)) return entry;
        return null;
    }

    public static Entry get(int id) {
        return id < 0 || id >= ENTRIES.size() ? null : ENTRIES.get(id);
    }

    /** Uses the server's RNG so the player cannot choose or reroll base-room colors. */
    public static BagFullRoomTemplates.Selection chooseTemplate(int id, RandomSource random) {
        Entry entry = get(id);
        if(entry==null||!entry.available())return null;
        var pack=com.adventurersbag.rooms.pack.RoomPacks.get(entry.templateName());
        return pack==null?BagFullRoomTemplates.choose(entry.templateName(),random):
                new BagFullRoomTemplates.Selection(pack.structure(),64-pack.floorLayer(),pack.name());
    }

    public static List<Entry> filter(String query, String category) {
        return ENTRIES.stream().filter(Entry::available).filter(e -> e.matches(query, category)).toList();
    }
}
