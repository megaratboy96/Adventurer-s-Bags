package com.adventurersbag.dimension;

import com.adventurersbag.AdventurersBagMod;
import com.adventurersbag.data.BagExtrasData;
import com.adventurersbag.rooms.TemplateResourcePolicy;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;

public final class ShopSampleRooms {
    private ShopSampleRooms() {}

    public record Room(DyeColor color, String name, String template, int floorLayer) {
        public boolean available() { return !template.isEmpty(); }
    }

    private static final Room BEDROOM = new Room(DyeColor.WHITE, "Bedroom", "full/bedroom", 0);
    private static final Room WORKSHOP = new Room(null, "Workshop", "full/workshop", 1);
    private static final Room BASE = new Room(DyeColor.MAGENTA, "Base Room", "full/base/magenta", 0);
    private static final Room TREASURE = new Room(DyeColor.YELLOW, "Treasure Room", "full/treasure_room", 0);
    private static final Room VANILLA = new Room(DyeColor.BLUE, "Vanilla Room Collection", "", 0);
    private static final List<Room> GALLERY = List.of(BEDROOM, WORKSHOP, BASE, TREASURE,
            new Room(DyeColor.LIGHT_GRAY, "Cave", "showcase/cave", 56),
            new Room(DyeColor.GRAY, "Forge", "full/forge", 0),
            new Room(DyeColor.BLACK, "Kitchen", "full/kitchen", 1),
            new Room(DyeColor.BROWN, "Library", "showcase/library", 0),
            new Room(DyeColor.RED, "Lava Room", "showcase/lava_room", 0),
            new Room(DyeColor.LIME, "Barn", "showcase/barn", 0),
            new Room(DyeColor.GREEN, "Greenhouse", "full/greenhouse", 1),
            new Room(DyeColor.CYAN, "Pool", "full/pool", 11),
            new Room(DyeColor.LIGHT_BLUE, "Ice Room", "full/ice_room", 0),
            new Room(DyeColor.PINK, "Arboretum", "showcase/arboretum", 1),
            // Add new exhibits at the end so existing galleries retain their room positions.
            new Room(DyeColor.ORANGE, "Garden", "showcase/garden", 1),
            new Room(DyeColor.PURPLE, "Portal Room", "showcase/portals", 6));

    public static Room forDisplayColor(int rgb) {
        if (rgb == -1 || rgb == rgb(DyeColor.BLUE)) return VANILLA;
        return GALLERY.stream().filter(room -> room.color() != null && rgb(room.color()) == rgb)
                .findFirst().orElse(null);
    }

    public static boolean hasRooms(Room room) { return room == VANILLA || room.available(); }

    public static int displayColor(Room room) {
        return room == VANILLA ? -1 : rgb(room.color());
    }

    private static int rgb(DyeColor color) {
        return color.getTextureDiffuseColor() & 0xFFFFFF;
    }

    public static BlockPos initialize(ServerLevel level, UUID bag, Room sample) {
        var interior = BagInteriorData.get(level);
        int existingOrigin = interior.showcaseOrigin();
        if (existingOrigin >= 0 && sample != VANILLA) return new BlockPos(existingOrigin, 0, 0);
        if (interior.setupPending() || !hasRooms(sample)) return null;
        // Keep the four rooms already built in legacy displays and add the exhibit next door.
        int startX = existingOrigin >= 0 ? existingOrigin : interior.isInitialized() ? 2 : 0;
        var rooms = sample == VANILLA ? GALLERY : List.of(sample);
        var chunks = BagUnlockedChunksData.forLevel(level);
        var receipts = BagExpansionRoomsData.forLevel(level);
        if (rooms.size() == 1 && startX == 0) chunks.restrictShowcaseToOrigin();

        record Placement(Room room, int x, int z, BlockPos origin, ResourceLocation id,
                         net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate template) {}
        var pending = new java.util.ArrayList<Placement>();
        var borders = BagTemporaryBorder.forLevel(level);
        for (int i = 0; i < rooms.size(); i++) {
            var room = rooms.get(i);
            int x = startX + i % 2, z = i / 2;
            String kind = "showcase/" + room.template();
            if (receipts.isGenerated(x, z)) {
                if (!kind.equals(receipts.kind(x, z))) return null;
                continue;
            }
            var id = ResourceLocation.fromNamespaceAndPath(AdventurersBagMod.MOD_ID, "rooms/" + room.template());
            var raw = level.getStructureManager().get(id).orElse(null);
            if (raw == null || raw.getSize().getX() != 16 || raw.getSize().getZ() != 16) return null;
            var origin = new BlockPos(x * 16, BagInterior.FLOOR_Y - room.floorLayer(), z * 16);
            for (var pos : BlockPos.betweenClosed(origin, origin.offset(15, raw.getSize().getY() - 1, 15))) {
                var state = level.getBlockState(pos);
                if (!state.isAir() && !borders.isOwnedBorder(pos, state)) return null;
            }
            pending.add(new Placement(room, x, z, origin, id, TemplateResourcePolicy.prepare(level, raw, id)));
        }
        if (pending.isEmpty() && existingOrigin >= 0) return new BlockPos(startX, 0, 0);
        var extras = BagExtrasData.forServer(level.getServer());
        for (var placement : pending) {
            var origin = placement.origin();
            borders.removeInsideChunk(level, placement.x(), placement.z());
            if (!placement.template().placeInWorld(level, origin, origin,
                    new StructurePlaceSettings().addProcessor(com.adventurersbag.rooms.TemplateEntityPlacement.RELOCATE_ENTITIES), level.getRandom(), 3)) return null;
            if (!chunks.isUnlocked(placement.x(), placement.z()) && !chunks.unlockAdjacent(placement.x(), placement.z()))
                return null;
            receipts.markGenerated(placement.x(), placement.z());
            receipts.identify(placement.x(), placement.z(), "showcase/" + placement.room().template());
            extras.setRoomName(bag, placement.x(), placement.z(), placement.room().name());
            BagRoomBiome.applyForTemplate(level, placement.x(), placement.z(), placement.id());
        }
        BlockPos arrival = BagTravel.safeRoomArrival(level, startX, 0);
        if (arrival == null) return null;
        level.getDataStorage().computeIfAbsent(BagLandingData.FACTORY, BagLandingData.STORAGE_ID).initialize(arrival);
        borders.extendAroundUnlocked(level, chunks);
        interior.markShowcase(startX);
        return new BlockPos(startX, 0, 0);
    }
}
