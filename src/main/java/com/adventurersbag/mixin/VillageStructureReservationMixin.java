package com.adventurersbag.mixin;

import com.adventurersbag.AdventurersBagMod;
import com.adventurersbag.entity.AdventurersBagsVillageStructure;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.function.Predicate;

@Mixin(ChunkGenerator.class)
public abstract class VillageStructureReservationMixin {
    @Redirect(method = "tryGenerateStructure", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/levelgen/structure/Structure;generate("
                    + "Lnet/minecraft/core/RegistryAccess;Lnet/minecraft/world/level/chunk/ChunkGenerator;"
                    + "Lnet/minecraft/world/level/biome/BiomeSource;Lnet/minecraft/world/level/levelgen/RandomState;"
                    + "Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplateManager;J"
                    + "Lnet/minecraft/world/level/ChunkPos;ILnet/minecraft/world/level/LevelHeightAccessor;"
                    + "Ljava/util/function/Predicate;)Lnet/minecraft/world/level/levelgen/structure/StructureStart;"))
    private StructureStart adventurersbag$reserveVillage(Structure structure, RegistryAccess registries,
            ChunkGenerator generator, BiomeSource biomes, RandomState random, StructureTemplateManager templates,
            long seed, ChunkPos chunk, int references, LevelHeightAccessor height, Predicate<Holder<Biome>> validBiome) {
        var start = structure.generate(registries, generator, biomes, random, templates, seed, chunk, references, height, validBiome);
        if (!AdventurersBagsVillageStructure.blocksStructure(random, start)) return start;
        AdventurersBagMod.LOGGER.info("Skipped structure {} in chunk {} because it overlaps the starter village",
                registries.registryOrThrow(Registries.STRUCTURE).getKey(structure), chunk);
        return StructureStart.INVALID_START;
    }
}
