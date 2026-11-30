package com.adventurersbag.dimension;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.neoforged.fml.ModList;

import java.util.List;
import java.util.Locale;

/**
 * Server-side trial registry for the supplied complete-room NBT designs.
 * These are full 16x16 footprints, NOT Phase 6h's 10x10 decorations.
 * Includes tall structures and mod-gated entries, with room-specific vertical offsets.
 */
public final class BagFullRoomTemplates {
    private BagFullRoomTemplates() { }

    public static final List<String> BASE_COLORS = List.of(
            "black", "blue", "brown", "cyan", "gray", "green", "light_blue",
            "light_green", "magenta", "orange", "pink", "purple", "red", "white", "yellow");

    public record Selection(ResourceLocation structure, int bottomY, String label) { }

    /** Return null for room types the current trial importer does not support. */
    public static Selection choose(String requestedName, RandomSource random) {
        if (requestedName == null) return null;
        String name = requestedName.toLowerCase(Locale.ROOT);
        if ("base".equals(name)) {
            String color = BASE_COLORS.get(random.nextInt(BASE_COLORS.size()));
            return new Selection(id("base/" + color), 64, "Base Room (" + color + ")");
        }
        return switch (name) {
            case "ice" -> new Selection(id("ice_room"), 64, "Updated Ice Room");
            case "bedroom" -> new Selection(id("bedroom"), 64, "Bedroom");
            case "forge" -> new Selection(id("forge"), 64, "Forge");
            case "kitchen" -> new Selection(id("kitchen"), 63, "Kitchen");
            case "treasure" -> new Selection(id("treasure_room"), 64, "Treasure Room");
            case "workshop" -> new Selection(id("workshop"), 63, "Workshop");
            case "greenhouse" -> new Selection(id("greenhouse"), 63, "Greenhouse");
            case "pool" -> new Selection(id("pool"), 53, "Pool");
            case "ae2" -> isModLoaded("ae2") ? new Selection(id("ae2"), 59, "AE2 Room") : null;
            case "mekanism_ore_processing" -> isModLoaded("mekanism") && isModLoaded("mekanismgenerators")
                    ? new Selection(id("mekanism_ore_processing"), 64, "Mekanism Ore Processing") : null;
            case "botany" -> isModLoaded("botanypots") ? new Selection(id("botany_pots"), 59, "Botany Pots Room") : null;
            default -> null;
        };
    }

    /** NeoForge mod detection runs on server AND client; no modded classes are referenced. */
    public static boolean isModLoaded(String modId) {
        ModList mods = ModList.get();
        return mods != null && mods.isLoaded(modId);
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("adventurersbag", "rooms/full/" + path);
    }
}
