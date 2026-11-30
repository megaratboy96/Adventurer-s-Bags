package com.adventurersbag.entity;

import com.adventurersbag.AdventurersBagMod;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacementType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;

public final class AdventurersBagsVillageStructure extends Structure {
    private static final String NAME = "adventurers_bags_village";
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(AdventurersBagMod.MOD_ID, NAME);
    private static final ResourceKey<Structure> KEY = ResourceKey.create(Registries.STRUCTURE, ID);
    private static final MapCodec<AdventurersBagsVillageStructure> CODEC = simpleCodec(AdventurersBagsVillageStructure::new);
    private static final DeferredRegister<StructureType<?>> STRUCTURES =
            DeferredRegister.create(Registries.STRUCTURE_TYPE, AdventurersBagMod.MOD_ID);
    private static final DeferredRegister<StructurePieceType> PIECES =
            DeferredRegister.create(Registries.STRUCTURE_PIECE, AdventurersBagMod.MOD_ID);
    private static final DeferredRegister<StructurePlacementType<?>> PLACEMENTS =
            DeferredRegister.create(Registries.STRUCTURE_PLACEMENT, AdventurersBagMod.MOD_ID);
    private static final java.util.function.Supplier<StructureType<AdventurersBagsVillageStructure>> TYPE =
            STRUCTURES.register(NAME, () -> () -> CODEC);
    private static final java.util.function.Supplier<StructurePieceType> PIECE =
            PIECES.register(NAME, () -> Piece::new);
    private static final java.util.function.Supplier<StructurePlacementType<StarterPlacement>> PLACEMENT =
            PLACEMENTS.register(NAME, () -> () -> StarterPlacement.CODEC);

    // Structure generation runs on chunk workers. Only the selected Overworld's generator state is enabled.
    private static final Map<RandomState, Starter> STARTERS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final ThreadLocal<AdventurersBagsVillage.Plan> DECORATING = new ThreadLocal<>();

    private static final class Starter {
        private final ChunkPos anchor;
        private volatile AdventurersBagsVillage.Plan plan;
        private volatile BoundingBox reservation;

        private Starter(ChunkPos anchor, AdventurersBagsVillage.Plan plan) {
            this.anchor = anchor;
            setPlan(plan);
        }

        private void setPlan(AdventurersBagsVillage.Plan plan) {
            if (this.plan == plan) return;
            var bounds = AdventurersBagsVillage.nativeBounds(plan);
            reservation = new BoundingBox(bounds.minX() - 3, bounds.minY() - 2, bounds.minZ() - 3,
                    bounds.maxX() + 3, bounds.maxY() + 2, bounds.maxZ() + 3);
            this.plan = plan;
        }
    }

    private AdventurersBagsVillageStructure(StructureSettings settings) {
        super(settings);
    }

    public static void register(IEventBus bus) {
        STRUCTURES.register(bus);
        PIECES.register(bus);
        PLACEMENTS.register(bus);
    }

    static void enable(ServerLevel level, ChunkPos anchor) {
        enable(level, anchor, AdventurersBagsVillage.planNative(level, anchor));
    }

    static void enable(ServerLevel level, ChunkPos anchor, AdventurersBagsVillage.Plan plan) {
        STARTERS.put(level.getChunkSource().randomState(), new Starter(anchor, plan));
    }

    static AdventurersBagsVillage.Plan restorePlan(ServerLevel level, ChunkPos anchor) {
        var registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        var structure = registry.get(KEY);
        if (structure == null) return null;
        var start = level.getChunk(anchor.x, anchor.z).getStartForStructure(structure);
        if (start == null || !start.isValid() || !(start.getPieces().getFirst() instanceof Piece piece)) return null;
        remember(level, piece.plan);
        return piece.plan;
    }

    private static void remember(ServerLevel level, AdventurersBagsVillage.Plan plan) {
        var starter = STARTERS.get(level.getChunkSource().randomState());
        if (starter != null) starter.setPlan(plan);
    }

    public static boolean placeDecoration(WorldGenLevel level, BlockPos origin, BooleanSupplier place) {
        if (!(level instanceof WorldGenRegion region)) return place.getAsBoolean();
        var starter = STARTERS.get(region.getLevel().getChunkSource().randomState());
        var plan = starter == null ? null : starter.plan;
        if (plan == null) return place.getAsBoolean();
        if (plan.protectsDecorationAt(origin)) return false;
        var enclosing = DECORATING.get();
        DECORATING.set(plan);
        try {
            return place.getAsBoolean();
        } finally {
            if (enclosing == null) DECORATING.remove();
            else DECORATING.set(enclosing);
        }
    }

    public static boolean protectsDecorationAt(BlockPos pos) {
        var plan = DECORATING.get();
        return plan != null && plan.protectsDecorationAt(pos);
    }

    public static boolean blocksStructure(RandomState random, StructureStart start) {
        if (!start.isValid() || start.getStructure() instanceof AdventurersBagsVillageStructure) return false;
        var starter = STARTERS.get(random);
        if (starter == null || !start.getBoundingBox().intersects(starter.reservation)) return false;
        return start.getPieces().stream().anyMatch(piece -> piece.getBoundingBox().intersects(starter.reservation));
    }

    @Override
    public StructureType<?> type() {
        return TYPE.get();
    }

    @Override
    protected Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        var starter = STARTERS.get(context.randomState());
        if (starter == null || !starter.anchor.equals(context.chunkPos())) return Optional.empty();
        var plan = starter.plan;
        return Optional.of(new GenerationStub(plan.center(), builder -> builder.addPiece(new Piece(plan))));
    }

    private static final class StarterPlacement extends StructurePlacement {
        private static final MapCodec<StarterPlacement> CODEC = MapCodec.unit(StarterPlacement::new);

        StarterPlacement() {
            super(Vec3i.ZERO, FrequencyReductionMethod.DEFAULT, 1, 0, Optional.empty());
        }

        @Override
        protected boolean isPlacementChunk(ChunkGeneratorStructureState state, int x, int z) {
            var starter = STARTERS.get(state.randomState());
            return starter != null && starter.anchor.x == x && starter.anchor.z == z;
        }

        @Override
        public StructurePlacementType<?> type() {
            return PLACEMENT.get();
        }
    }

    private static final class Piece extends StructurePiece {
        private final AdventurersBagsVillage.Plan plan;

        Piece(AdventurersBagsVillage.Plan plan) {
            super(PIECE.get(), 0, AdventurersBagsVillage.nativeBounds(plan));
            this.plan = plan;
        }

        Piece(StructurePieceSerializationContext context, CompoundTag tag) {
            super(PIECE.get(), tag);
            var center = BlockPos.of(tag.getLong("Center"));
            var rotation = tag.getBoolean("EastWest") ? Rotation.CLOCKWISE_90 : Rotation.NONE;
            plan = AdventurersBagsVillage.readNativePlan(context.structureTemplateManager(), tag.getLong("Seed"),
                    center, rotation, tag.getIntArray("Grades"), VillageTerrainPalette.read(tag.getString("RoadPalette")));
        }

        @Override
        protected void addAdditionalSaveData(StructurePieceSerializationContext context, CompoundTag tag) {
            tag.putLong("Center", plan.center().asLong());
            tag.putBoolean("EastWest", plan.rotation() == Rotation.CLOCKWISE_90);
            tag.putLong("Seed", plan.seed());
            tag.putIntArray("Grades", plan.nativeGrades());
            tag.putString("RoadPalette", plan.roadPalette().name());
        }

        @Override
        public void postProcess(WorldGenLevel level, StructureManager structures, ChunkGenerator generator,
                                RandomSource random, BoundingBox box, ChunkPos chunk, BlockPos origin) {
            remember(level.getLevel(), plan);
            AdventurersBagsVillage.placeNativeChunk(level, plan, box, random);
        }
    }
}
