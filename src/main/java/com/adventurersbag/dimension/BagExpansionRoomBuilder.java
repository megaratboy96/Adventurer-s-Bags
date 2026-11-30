package com.adventurersbag.dimension;

import com.adventurersbag.AdventurersBagMod;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.util.RandomSource;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/** Places a full NBT room in a new adjacent chunk after checking its footprint. */
public final class BagExpansionRoomBuilder {
    private BagExpansionRoomBuilder() { }

    public static boolean buildFullTemplateAndUnlock(ServerLevel level, int chunkX, int chunkZ,
                                                      ResourceLocation templateId, int bottomY) {
        java.util.Objects.requireNonNull(templateId, "templateId");
        if(com.adventurersbag.rooms.pack.RoomPacks.structureRole(templateId).equals("ae2")&&com.adventurersbag.rooms.BagRoomTags.get(level).ae2Purchased())return false;
        var found = level.getStructureManager().get(templateId);
        if (found.isEmpty()) {
            AdventurersBagMod.LOGGER.debug("Missing full-room NBT {}", templateId);
            return false;
        }
        StructureTemplate template = com.adventurersbag.rooms.TemplateResourcePolicy.prepare(level,found.get(),templateId);
        if (com.adventurersbag.rooms.Ae2RoomProvisioning.appliesTo(templateId))
            template = com.adventurersbag.rooms.Ae2RoomProvisioning.prepare(level, template, templateId);
        if (template.getSize().getX() != 16 || template.getSize().getY() < 1
                || template.getSize().getY() > 64 || template.getSize().getZ() != 16
                || bottomY < 32 || bottomY > 65) {
            AdventurersBagMod.LOGGER.debug("Refusing unsupported full-room geometry {}: {} at Y={}",
                    templateId, template.getSize(), bottomY);
            return false;
        }

        BagUnlockedChunksData unlocked = BagUnlockedChunksData.forLevel(level);
        BagExpansionRoomsData receipts = BagExpansionRoomsData.forLevel(level);
        BagTemporaryBorder borders = BagTemporaryBorder.forLevel(level);
        if (!unlocked.canUnlockAdjacent(chunkX, chunkZ)
                || BagInterior.isStartingChunk(chunkX, chunkZ)
                || receipts.isGenerated(chunkX, chunkZ)) return false;

        int originX = chunkX * 16, originZ = chunkZ * 16;
        level.getChunkAt(new BlockPos(originX + 8, bottomY, originZ + 8));
        // A full room must not overwrite player construction. Only the
        // persisted temporary border blocks in a locked chunk may be replaced.
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                // Scan the entire incoming structure height, including the Y63
                // foundation of lowered rooms and the tall Pool roof.
                for (int y = Math.min(bottomY, BagInterior.FLOOR_Y);
                     y <= Math.max(BagInterior.ROOM_CEILING_Y, bottomY + template.getSize().getY() - 1); y++) {
                    BlockPos pos = new BlockPos(originX + lx, y, originZ + lz);
                    BlockState state = level.getBlockState(pos);
                    if (!state.isAir() && !borders.isOwnedBorder(pos, state)) {
                        AdventurersBagMod.LOGGER.debug("Full-room placement {} refused occupied block {},{},{}",
                                templateId, originX + lx, y, originZ + lz);
                        return false;
                    }
                }
            }
        }
        if(com.adventurersbag.rooms.pack.RoomPacks.structureRole(templateId).equals("ae2")
                && !StarterRoomPreview.hasInterface(StarterRoomPreview.inspect(template.save(new net.minecraft.nbt.CompoundTag()),64-bottomY)))
            throw new IllegalArgumentException("An AE2 room must contain a supported ME interface.");
        BlockPos origin = new BlockPos(originX, bottomY, originZ);
        template = MekanismRoomPlacement.prepare(level, template, origin);

        // The only pre-existing blocks permitted are owned temporary stone/fence
        // borders in this locked chunk. The authored NBT controls all entrances.
        borders.removeInsideChunk(level, chunkX, chunkZ);

        // Don't suppress entities: this is required for authored armor stands,
        // displayed equipment and item frames. No loot rerolls occur here.
        if (!template.placeInWorld(level, origin, origin,
                new StructurePlaceSettings().addProcessor(com.adventurersbag.rooms.TemplateEntityPlacement.RELOCATE_ENTITIES), RandomSource.create(), 3)) {
            AdventurersBagMod.LOGGER.error("Full-room {} partially failed at {},{}; operator inspection required",
                    templateId, chunkX, chunkZ);
            return false;
        }

        // No stone-brick guard walls and no automatic doorway carving:
        // the authored 16x16 structure defines the exact room edge.
        if (!unlocked.unlockAdjacent(chunkX, chunkZ)) {
            throw new IllegalStateException("Full room generated but unlock state changed unexpectedly");
        }
        receipts.markGenerated(chunkX, chunkZ);

        // Applied after successful placement: only this room's chunk is changed.
        // The chunk biome palette is persisted by Minecraft's normal chunk save.
        com.adventurersbag.rooms.pack.RoomPacks.applyRole(level,chunkX,chunkZ,templateId);
        BagRoomBiome.applyForTemplate(level, chunkX, chunkZ, templateId);
        borders.extendAroundUnlocked(level, unlocked);
        AdventurersBagMod.LOGGER.debug("Placed full room {} at ({},{}) in {}",
                templateId, chunkX, chunkZ, level.dimension().location());
        return true;
    }
}
