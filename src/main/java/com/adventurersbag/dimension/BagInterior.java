package com.adventurersbag.dimension;

import com.adventurersbag.AdventurersBagMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.util.ArrayList;
import java.util.List;

/**
 * The four permanent starter chunks now contain the author's original 16x16
 * structures, rather than Java-generated rooms and stone-brick guard walls.
 * Generation happens once per bag world, and never touches an initialized world.
 */
public final class BagInterior {
    public static final int FLOOR_Y = 64;
    public static final int ARRIVAL_Y = 65;
    public static final int MIN_XZ = 0;
    public static final int MAX_XZ = 31;
    public static final int ROOM_WALL_BOTTOM = 65;
    /** Legacy generated rooms used a higher roof; retained for their safeguards. */
    public static final int ROOM_CEILING_Y = 71;
    public static final BlockPos ARRIVAL = new BlockPos(7, ARRIVAL_Y, 7);

    private BagInterior() { }

    public enum StarterRoom { BEDROOM, WORKSHOP, STORAGE, TREASURE }

    public static StarterRoom roomAtChunk(int chunkX, int chunkZ) {
        if (!isStartingChunk(chunkX, chunkZ))
            throw new IllegalArgumentException("Not a starter chunk: " + chunkX + "," + chunkZ);
        if (chunkX == 0) return chunkZ == 0 ? StarterRoom.BEDROOM : StarterRoom.STORAGE;
        return chunkZ == 0 ? StarterRoom.WORKSHOP : StarterRoom.TREASURE;
    }

    /** The old STORAGE starting area is now an inexpensive random-color Base Room. */
    public static String starterTemplateName(StarterRoom room) {
        return switch (room) {
            case BEDROOM -> "bedroom";
            case WORKSHOP -> "workshop";
            case STORAGE -> "base";
            case TREASURE -> "treasure";
        };
    }

    public static boolean ensureInitialized(ServerLevel level) {
        BagInteriorData data = BagInteriorData.get(level);
        return data.isInitialized() || (!data.setupPending() && initialize(level, data, List.of()));
    }

    public static final List<StarterRoom> SHOP_ORDER = List.of(
            StarterRoom.BEDROOM, StarterRoom.TREASURE, StarterRoom.WORKSHOP, StarterRoom.STORAGE);

    public static boolean finishSetup(ServerLevel level) {
        var data = BagInteriorData.get(level);
        return data.setupPending() && data.choices().size() == SHOP_ORDER.size()
                && initialize(level, data, data.choices());
    }

    private static boolean initialize(ServerLevel level, BagInteriorData data, List<BagInteriorData.Choice> choices) {
        record Pending(BlockPos pos, StructureTemplate template, String label) {}
        List<Pending> pending = new ArrayList<>();
        var order = choices.isEmpty() ? List.of(StarterRoom.BEDROOM, StarterRoom.STORAGE,
                StarterRoom.WORKSHOP, StarterRoom.TREASURE) : SHOP_ORDER;
        for (int index = 0; index < order.size(); index++) {
            var room = order.get(index);
            int cx = room == StarterRoom.WORKSHOP || room == StarterRoom.TREASURE ? 1 : 0;
            int cz = room == StarterRoom.STORAGE || room == StarterRoom.TREASURE ? 1 : 0;
            var choice = choices.isEmpty() ? null : choices.get(index);
            if (choice != null) {
                cx = choice.chunkX();
                cz = choice.chunkZ();
            }
            var selected = choice == null ? BagFullRoomTemplates.choose(starterTemplateName(room), level.getRandom())
                    : new BagFullRoomTemplates.Selection(choice.structure(), choice.bottomY(), choice.kind());
            if (selected == null || selected.bottomY() < 32 || selected.bottomY() > 65) return false;
            var found = level.getStructureManager().get(selected.structure());
            if (found.isEmpty()) {
                AdventurersBagMod.LOGGER.error("Missing starter structure {}", selected.structure());
                return false;
            }
            StructureTemplate template = com.adventurersbag.rooms.TemplateResourcePolicy.prepare(level,found.get(),selected.structure());
            if ("ae2".equals(com.adventurersbag.rooms.pack.RoomPacks.role(selected.label()))) {
                if (!BagFullRoomTemplates.isModLoaded("ae2")) return false;
                if (com.adventurersbag.rooms.Ae2RoomProvisioning.appliesTo(selected.structure())) {
                    template = com.adventurersbag.rooms.Ae2RoomProvisioning.prepare(level, template, selected.structure());
                } else if (!StarterRoomPreview.hasInterface(StarterRoomPreview.inspect(
                        template.save(new net.minecraft.nbt.CompoundTag()), FLOOR_Y - selected.bottomY()))) return false;
            }
            if (template.getSize().getX() != 16 || template.getSize().getZ() != 16
                    || template.getSize().getY() < (choice == null ? 6 : 1)
                    || template.getSize().getY() > (choice == null ? 17 : 64)) {
                AdventurersBagMod.LOGGER.error("Bad starter structure size {}: {}", selected.structure(), template.getSize());
                return false;
            }
            var origin = new BlockPos(cx * 16, selected.bottomY(), cz * 16);
            template = MekanismRoomPlacement.prepare(level, template, origin);
            pending.add(new Pending(origin, template, selected.label()));
        }
        // Protect existing worlds even if their prior initialization flag is missing.
        if (data.placed() == 0) for (int x = MIN_XZ; x <= MAX_XZ; x++) for (int z = MIN_XZ; z <= MAX_XZ; z++) {
            level.getChunkAt(new BlockPos(x, FLOOR_Y, z));
            for (int y = 63; y <= ROOM_CEILING_Y; y++) {
                if (!level.getBlockState(new BlockPos(x, y, z)).isAir()) {
                    AdventurersBagMod.LOGGER.debug("Refusing starter-room initialization: occupied {},{},{}", x, y, z);
                    return false;
                }
            }
        }
        for (int i = data.placed(); i < pending.size(); i++) {
            Pending room = pending.get(i);
            if (!room.template().placeInWorld(level, room.pos(), room.pos(),
                    new StructurePlaceSettings().addProcessor(com.adventurersbag.rooms.TemplateEntityPlacement.RELOCATE_ENTITIES), RandomSource.create(), 3)) {
                AdventurersBagMod.LOGGER.error("Starter room {} failed placement at {}; operator inspection required",
                        room.label(), room.pos());
                return false;
            }
            if (!choices.isEmpty()) {
                var choice = choices.get(i);
                if (choice.biome() == null)
                    BagRoomBiome.applyClimate(level, choice.chunkX(), choice.chunkZ(), choice.climate(), choice.structure());
                else BagRoomBiome.applyBiome(level, choice.chunkX(), choice.chunkZ(), choice.biome());
                data.roomPlaced();
            }
        }
        BlockPos arrival = ARRIVAL;
        if (!choices.isEmpty()) {
            var tags = com.adventurersbag.rooms.BagRoomTags.get(level);
            tags.configureStarter(choices);
            var bedroom = choices.getFirst();
            var treasure = choices.get(1);
            if (com.adventurersbag.rooms.pack.RoomPacks.role(treasure.kind()).equals("ae2"))
                com.adventurersbag.compat.MeLinks.get(level).replaceRoom(treasure.chunkX(), treasure.chunkZ());
            BlockPos localArrival = ARRIVAL;
            if (bedroom.structure().getPath().startsWith("uploads/") || com.adventurersbag.rooms.pack.RoomPacks.isPackStructure(bedroom.structure())) {
                var preview = StarterRoomPreview.arrival(StarterRoomPreview.inspect(
                        pending.getFirst().template().save(new net.minecraft.nbt.CompoundTag()), FLOOR_Y - bedroom.bottomY()));
                if (preview != null) localArrival = preview;
            }
            arrival = localArrival.offset(bedroom.chunkX() * 16, 0, bedroom.chunkZ() * 16);
        }
        level.getDataStorage().computeIfAbsent(BagLandingData.FACTORY, BagLandingData.STORAGE_ID)
                .initialize(arrival);
        BagTemporaryBorder.forLevel(level).extendAroundUnlocked(level, BagUnlockedChunksData.forLevel(level));
        data.markInitialized();
        AdventurersBagMod.LOGGER.debug("Initialized author-designed four-room starter interior in {}", level.dimension().location());
        return true;
    }

    public static boolean isStartingChunk(int chunkX, int chunkZ) {
        return chunkX >= 0 && chunkX <= 1 && chunkZ >= 0 && chunkZ <= 1;
    }

    public static boolean isRoomInterior(int x, int z) {
        if (x < MIN_XZ || x > MAX_XZ || z < MIN_XZ || z > MAX_XZ) return false;
        int lx = x & 15, lz = z & 15;
        return lx >= 3 && lx <= 12 && lz >= 3 && lz <= 12;
    }
}
