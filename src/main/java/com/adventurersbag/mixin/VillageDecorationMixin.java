package com.adventurersbag.mixin;

import com.adventurersbag.entity.AdventurersBagsVillageStructure;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ConfiguredFeature.class)
public abstract class VillageDecorationMixin {
    @Redirect(method = "place", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/feature/Feature;"
            + "place(Lnet/minecraft/world/level/levelgen/feature/configurations/FeatureConfiguration;"
            + "Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/world/level/chunk/ChunkGenerator;"
            + "Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;)Z"))
    private <C extends FeatureConfiguration> boolean adventurersbag$protectVillage(
            Feature<C> feature, C config, WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin) {
        var key = BuiltInRegistries.FEATURE.getKey(feature);
        if (key != null && key.getNamespace().equals("productivebees")) {
            return feature.place(config, level, generator, random, origin);
        }
        return AdventurersBagsVillageStructure.placeDecoration(level, origin, () -> feature.place(config, level, generator, random, origin));
    }
}
