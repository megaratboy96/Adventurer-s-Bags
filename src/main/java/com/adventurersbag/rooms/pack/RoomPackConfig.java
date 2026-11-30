package com.adventurersbag.rooms.pack;

import java.util.List;
import net.minecraft.resources.ResourceLocation;

public final class RoomPackConfig {
    private RoomPackConfig(){}

    public record PriceOverride(ResourceLocation room, ResourceLocation item, int count) {}

    public static PriceOverride parsePriceOverride(Object value) {
        if (!(value instanceof String rule)) return null;
        String[] parts = rule.split("=", -1);
        if (parts.length != 2) return null;
        String[] price = parts[1].split(",", -1);
        if (price.length != 2) return null;
        var room = ResourceLocation.tryParse(parts[0].trim());
        var item = ResourceLocation.tryParse(price[0].trim());
        if (room == null || item == null || item.equals(ResourceLocation.withDefaultNamespace("air"))) return null;
        try {
            int count = Integer.parseInt(price[1].trim());
            return count >= 0 && count <= 64 ? new PriceOverride(room, item, count) : null;
        } catch (NumberFormatException error) {
            return null;
        }
    }
}
