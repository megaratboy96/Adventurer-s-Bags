package com.adventurersbag.rooms;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorType;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/** Prepares saved entities for their new world position before Minecraft loads them. */
public final class TemplateEntityPlacement {
    private TemplateEntityPlacement() {}

    public static final StructureProcessor RELOCATE_ENTITIES = new StructureProcessor() {
        @Override
        protected StructureProcessorType<?> getType() {
            return StructureProcessorType.NOP;
        }

        @Override
        public StructureTemplate.StructureEntityInfo processEntity(LevelReader level, BlockPos origin,
                StructureTemplate.StructureEntityInfo original, StructureTemplate.StructureEntityInfo placed,
                StructurePlaceSettings settings, StructureTemplate template) {
            var data = placed.nbt.copy();
            data.remove("neoforge:attachments");
            switch (data.getString("id")) {
                case "minecraft:item_frame", "minecraft:glow_item_frame", "minecraft:painting" -> {
                    data.putInt("TileX", placed.blockPos.getX());
                    data.putInt("TileY", placed.blockPos.getY());
                    data.putInt("TileZ", placed.blockPos.getZ());
                }
                default -> { }
            }
            return new StructureTemplate.StructureEntityInfo(placed.pos, placed.blockPos, data);
        }
    };
}
