package com.adventurersbag.entity;

import com.adventurersbag.AdventurersBagMod;
import com.adventurersbag.block.BagMakerBed;
import com.adventurersbag.menu.BagShopPrices;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorType;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Random;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;

final class AdventurersBagsVillage {
    private static final int STREET_HALF_WIDTH = 1;
    private static final int SETBACK = 6;
    private static final int STRIDE = 22;
    private static final int BORDER_MARGIN = 16;
    private static final ResourceKey<LootTable> SHOP_LOOT = ResourceKey.create(Registries.LOOT_TABLE,
            ResourceLocation.fromNamespaceAndPath(AdventurersBagMod.MOD_ID, "chests/village_shop"));
    private static final TicketType<ChunkPos> PLACEMENT_TICKET =
            TicketType.create("adventurersbag_village", Comparator.comparingLong(ChunkPos::toLong));
    private enum ShopStyle {
        BABY("baby", 3, pos(4, 1, 2), pos(3, 1, 3), pos(5, 1, 3), pos(4, 1, 4)),
        BLACKSMITH("blacksmith", 5, pos(8, 1, 3), pos(7, 1, 6), pos(4, 1, 2), pos(10, 1, 7)),
        SHOP_1("shop_1", 5, pos(7, 1, 2), pos(4, 1, 5), pos(4, 1, 2), pos(9, 1, 7)),
        SHOP_3("shop_3", 10, pos(8, 1, 9), pos(7, 1, 10), pos(9, 1, 2), pos(10, 1, 11)),
        SHOP_5("shop_5", 5, pos(6, 1, 2), pos(4, 1, 6), pos(3, 1, 2), pos(7, 1, 8));

        private final String template;
        private final int door;
        private final BlockPos job, spawn, firstChest, secondChest;

        ShopStyle(String template, int door, BlockPos job, BlockPos spawn, BlockPos firstChest, BlockPos secondChest) {
            this.template = template;
            this.door = door;
            this.job = job;
            this.spawn = spawn;
            this.firstChest = firstChest;
            this.secondChest = secondChest;
        }
    }

    private record Trade(String name, VillagerProfession profession, Block workstation,
                         String crop, Item plantingItem) {
        Trade(String name, VillagerProfession profession, Block workstation) {
            this(name, profession, workstation, null, null);
        }

        String template(ShopStyle style) {
            return crop == null ? "village/variants/" + style.template + "/" + name : "village/farms/" + style.template + "/" + crop;
        }
    }

    private static final List<Trade> TRADES = List.of(
            new Trade("armorer", VillagerProfession.ARMORER, Blocks.BLAST_FURNACE),
            new Trade("butcher", VillagerProfession.BUTCHER, Blocks.SMOKER),
            new Trade("cartographer", VillagerProfession.CARTOGRAPHER, Blocks.CARTOGRAPHY_TABLE),
            new Trade("cleric", VillagerProfession.CLERIC, Blocks.BREWING_STAND),
            new Trade("farmer", VillagerProfession.FARMER, Blocks.COMPOSTER, "wheat", Items.WHEAT_SEEDS),
            new Trade("fisherman", VillagerProfession.FISHERMAN, Blocks.BARREL),
            new Trade("fletcher", VillagerProfession.FLETCHER, Blocks.FLETCHING_TABLE),
            new Trade("leatherworker", VillagerProfession.LEATHERWORKER, Blocks.CAULDRON),
            new Trade("librarian", VillagerProfession.LIBRARIAN, Blocks.LECTERN),
            new Trade("mason", VillagerProfession.MASON, Blocks.STONECUTTER),
            new Trade("shepherd", VillagerProfession.SHEPHERD, Blocks.LOOM),
            new Trade("toolsmith", VillagerProfession.TOOLSMITH, Blocks.SMITHING_TABLE),
            new Trade("weaponsmith", VillagerProfession.WEAPONSMITH, Blocks.GRINDSTONE),
            new Trade("farmer", VillagerProfession.FARMER, Blocks.COMPOSTER, "carrots", Items.CARROT),
            new Trade("farmer", VillagerProfession.FARMER, Blocks.COMPOSTER, "potatoes", Items.POTATO));

    private AdventurersBagsVillage() {}

    private static BlockPos pos(int x, int y, int z) { return new BlockPos(x, y, z); }

    private record Plot(StructureTemplate template, Rotation rotation, BlockPos anchor, int doorZ, Trade trade, ShopStyle style) {
        StructurePlaceSettings settings() { return new StructurePlaceSettings().setRotation(rotation); }
        int minX() { return rotation == Rotation.NONE ? anchor.getX() : anchor.getX() - template.getSize().getX() + 1; }
        int maxX() { return minX() + template.getSize().getX() - 1; }
        int minZ() { return rotation == Rotation.NONE ? anchor.getZ() : anchor.getZ() - template.getSize().getZ() + 1; }
        int maxZ() { return minZ() + template.getSize().getZ() - 1; }
    }

    private record Column(int x, int z, int clearance, boolean road) {}
    static final class Plan {
        private final List<Plot> plots;
        private final List<Column> columns;
        private final Site site;
        private final long seed;
        private final VillageTerrainPalette roadPalette;
        private final Map<BlockPos, Integer> decorationClearance;

        private Plan(List<Plot> plots, Site site, long seed, VillageTerrainPalette roadPalette) {
            this.plots = List.copyOf(plots);
            this.columns = AdventurersBagsVillage.columns(plots);
            this.site = site;
            this.seed = seed;
            this.roadPalette = roadPalette;
            var clearance = new java.util.HashMap<BlockPos, Integer>();
            for (var column : columns) clearance.put(pos(column.x(), 0, column.z()), column.clearance());
            this.decorationClearance = Map.copyOf(clearance);
        }

        boolean protectsDecorationAt(BlockPos point) {
            var inverse = rotation() == Rotation.NONE ? Rotation.NONE : Rotation.COUNTERCLOCKWISE_90;
            var local = point.subtract(center()).rotate(inverse).atY(0);
            var grade = site.grades().get(local);
            return grade != null && point.getY() >= grade - 1
                    && point.getY() <= grade + decorationClearance.get(local);
        }

        long seed() { return seed; }
        Rotation rotation() { return site.rotation(); }
        VillageTerrainPalette roadPalette() { return roadPalette; }
        int[] nativeGrades() {
            return columns.stream().mapToInt(column -> site.surface(column.x(), column.z()).getY()).toArray();
        }

        BlockPos center() { return site.center(); }
        BlockPos entrance() { return site.surface(0, columns.getFirst().z()).above(); }
    }

    private record Site(BlockPos center, Rotation rotation, Map<BlockPos, Integer> grades) {
        BlockPos surface(int x, int z) {
            return world(x, z).atY(grades.get(pos(x, 0, z)));
        }

        BlockPos world(int x, int z) { return center.offset(pos(x, 0, z).rotate(rotation)); }

        StructurePlaceSettings settings(Plot plot) {
            return plot.settings().setRotation(rotation.getRotated(plot.rotation()));
        }

        BlockPos origin(Plot plot) {
            return surface(plot.anchor().getX(), plot.anchor().getZ());
        }
    }
    record Village(BlockPos center, BlockPos entrance) {}

    private static Plot plot(StructureTemplateManager templates, String name, boolean west, int front, int doorZ, Trade trade, ShopStyle style) {
        var id = ResourceLocation.fromNamespaceAndPath(AdventurersBagMod.MOD_ID, name);
        var template = templates.get(id).orElseThrow(() -> new IllegalStateException("Missing village template " + id));
        return new Plot(template, west ? Rotation.CLOCKWISE_180 : Rotation.NONE,
                pos(west ? -STREET_HALF_WIDTH - SETBACK : STREET_HALF_WIDTH + SETBACK, 0,
                        front + (west ? doorZ : -doorZ)), front, trade, style);
    }

    static List<ShopStyle> shopStyles(long seed) {
        var styles = new ArrayList<ShopStyle>(TRADES.size());
        for (var style : ShopStyle.values()) styles.addAll(Collections.nCopies(3, style));
        Collections.shuffle(styles, new Random(seed ^ 0x68E3B71277AD19F1L));
        return styles;
    }

    private static List<Plot> layout(StructureTemplateManager templates, long seed) {
        var plots = new ArrayList<Plot>();
        plots.add(plot(templates, "bagmaker_shop", false, 0, 5, null, null));
        // Both templates face west in their files. The Swan's stables face east after rotation.
        plots.add(plot(templates, "wayfarers_rest_inn", true, 0, 25, null, null));
        var styles = shopStyles(seed);
        for (int i = 0; i < TRADES.size(); i++) {
            var style = styles.get(i);
            var trade = TRADES.get(i);
            int row = i / 2;
            // Put two farmhouses at opposite ends of the village, with wheat near the main street.
            int front = switch (i) {
                case 12 -> 17;
                case 13 -> -110;
                case 14 -> 110;
                default -> (row % 2 == 0 ? -1 : 1) * (40 + row / 2 * STRIDE);
            };
            plots.add(plot(templates, trade.template(style), i % 2 != 0, front, style.door, trade, style));
        }
        return plots;
    }

    private static final int MAX_CUT_OR_FILL = 7;
    private static final int MAX_EDGE_CHANGE = 6;
    private static final int MAX_STAIR_RUN = 12;
    private static final long SITE_SEARCH_NANOS = java.time.Duration.ofSeconds(8).toNanos();

    private record Candidate(ChunkPos chunk, long score) {}

    static Plan selectNativeSite(ServerLevel level) {
        var source = level.getChunkSource();
        var origin = new ChunkPos(source.randomState().sampler().findSpawnPosition());
        var generator = source.getGenerator();
        var plots = layout(level.getStructureManager(), level.getSeed());
        var footprint = columns(plots);
        var candidates = new ArrayList<Candidate>();
        long started = System.nanoTime();
        long deadline = started + SITE_SEARCH_NANOS;
        for (var delta : BlockPos.spiralAround(BlockPos.ZERO, 4, Direction.EAST, Direction.SOUTH)) {
            if (!candidates.isEmpty() && System.nanoTime() - started >= SITE_SEARCH_NANOS / 4) break;
            var chunk = new ChunkPos(origin.x + delta.getX() * 7, origin.z + delta.getZ() * 7);
            var center = pos(chunk.getMiddleBlockX(), 0, chunk.getMiddleBlockZ());
            if (!withinBorder(level, center, Rotation.NONE, footprint)) continue;
            long score = nativeScore(generator, source.randomState(), level, center)
                    + (Math.abs(delta.getX()) + Math.abs(delta.getZ())) * 12L;
            candidates.add(new Candidate(chunk, score));
            if (score == 0) break;
        }
        candidates.sort(Comparator.comparingLong(Candidate::score));
        if (candidates.isEmpty()) throw new IllegalStateException(
                "The Overworld border leaves no room for Adventurer's Bags Village near spawn");
        var fallback = planNative(level, candidates.getFirst().chunk());
        for (var candidate : candidates.stream().limit(12).toList()) {
            if (System.nanoTime() - deadline >= 0) break;
            var plan = candidate == candidates.getFirst() ? fallback : planNative(level, candidate.chunk());
            var reason = terrainRejection(level, plan, deadline);
            if (reason == null) return plan;
            AdventurersBagMod.LOGGER.info("Skipped starter village candidate {} because {}", candidate.chunk(), reason);
        }
        AdventurersBagMod.LOGGER.warn("No low-impact site fit within the search budget. "
                + "Generating the required starter village at {} with additional terrain grading.", fallback.center());
        return fallback;
    }

    private static long nativeScore(net.minecraft.world.level.chunk.ChunkGenerator generator,
            net.minecraft.world.level.levelgen.RandomState random, net.minecraft.world.level.LevelHeightAccessor height,
            BlockPos center) {
        int low = Integer.MAX_VALUE;
        int high = Integer.MIN_VALUE;
        long penalty = 0;
        for (int x : new int[] {-23, 0, 23}) {
            for (int z = -112; z <= 112; z += 28) {
                var point = center.offset(x, 0, z);
                int top = generator.getBaseHeight(point.getX(), point.getZ(), Heightmap.Types.WORLD_SURFACE_WG, height, random);
                int floor = generator.getBaseHeight(point.getX(), point.getZ(), Heightmap.Types.OCEAN_FLOOR_WG, height, random);
                if (top > floor) penalty += 48 + 4L * (top - floor);
                low = Math.min(low, top);
                high = Math.max(high, top);
            }
        }
        return (high - low) * 5L + penalty;
    }

    static Plan planNative(ServerLevel level, ChunkPos chunk) {
        var center = pos(chunk.getMiddleBlockX(), 0, chunk.getMiddleBlockZ());
        var generator = level.getChunkSource().getGenerator();
        var random = level.getChunkSource().randomState();
        var plots = layout(level.getStructureManager(), level.getSeed());
        var columns = columns(plots);
        var samples = new java.util.HashMap<BlockPos, Integer>();
        var terrain = new LinkedHashMap<BlockPos, Integer>();
        for (var column : columns) {
            var relative = pos(column.x(), 0, column.z());
            var sample = pos(Math.floorDiv(column.x() + 4, 8) * 8, 0, Math.floorDiv(column.z() + 4, 8) * 8);
            int ground = samples.computeIfAbsent(sample, key -> {
                var point = center.offset(key);
                return generator.getBaseHeight(point.getX(), point.getZ(), Heightmap.Types.WORLD_SURFACE_WG,
                        level, random) - 1;
            });
            terrain.put(relative, ground);
        }
        var grades = planGrades(level, columns, plots, terrain);
        var roadVotes = new java.util.EnumMap<VillageTerrainPalette, Integer>(VillageTerrainPalette.class);
        for (int z = columns.getFirst().z(); z <= -columns.getFirst().z(); z += 8) {
            var point = center.offset(0, grades.get(pos(0, 0, z)), z);
            var biome = generator.getBiomeSource().getNoiseBiome(point.getX() >> 2, point.getY() >> 2,
                    point.getZ() >> 2, random.sampler());
            roadVotes.merge(VillageTerrainPalette.forBiome(biome), 1, Integer::sum);
        }
        var road = roadVotes.entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow().getKey();
        return new Plan(plots, new Site(center.atY(grades.get(BlockPos.ZERO)), Rotation.NONE, grades), level.getSeed(), road);
    }

    private static String terrainRejection(ServerLevel level, Plan plan, long deadline) {
        var site = plan.site;
        var source = level.getChunkSource();
        var generator = source.getGenerator();
        var random = source.randomState();
        var samples = new java.util.HashMap<BlockPos, Integer>();
        // Check the central buildings first, then all shops and farms against the proposed elevation.
        for (int i = 0; i < plan.plots.size(); i++) {
            int index = i < 2 ? 1 - i : i;
            var plot = plan.plots.get(index);
            String label = index == 0 ? "the Bag Maker's shop" : index == 1 ? "The Wayfarer's Rest" : plot.trade().name();
            int affected = 0;
            int total = 0;
            for (int x = plot.minX(); x <= plot.maxX(); x = Math.min(x + 3, plot.maxX())) {
                for (int z = plot.minZ(); z <= plot.maxZ(); z = Math.min(z + 3, plot.maxZ())) {
                    if (System.nanoTime() - deadline >= 0) return "terrain validation reached its time limit";
                    var base = site.surface(x, z);
                    int difference = base.getY() - naturalHeight(level, generator, random, samples, base);
                    boolean edge = x == plot.minX() || x == plot.maxX() || z == plot.minZ() || z == plot.maxZ();
                    int limit = edge ? MAX_EDGE_CHANGE : MAX_CUT_OR_FILL;
                    if (Math.abs(difference) > limit)
                        return label + " needs a " + Math.abs(difference) + "-block "
                                + (difference < 0 ? "cut" : "fill") + " at " + base.toShortString();
                    if (Math.abs(difference) > 3) affected++;
                    total++;
                    if (z == plot.maxZ()) break;
                }
                if (x == plot.maxX()) break;
            }
            if (affected * 3 > total) return "more than one third of the lot needs substantial grading for " + label;
        }
        int firstZ = plan.columns.getFirst().z();
        int stairRun = 0;
        int previous = site.surface(0, firstZ).getY();
        for (int z = firstZ; z <= -firstZ; z++) {
            var center = site.surface(0, z);
            stairRun = center.getY() == previous ? 0 : stairRun + 1;
            previous = center.getY();
            if (stairRun > MAX_STAIR_RUN) return "the road requires a long staircase at " + center.toShortString();
            if ((z - firstZ) % 2 != 0 && z != -firstZ) continue;
            for (int x = -STREET_HALF_WIDTH; x <= STREET_HALF_WIDTH; x++) {
                if (System.nanoTime() - deadline >= 0) return "terrain validation reached its time limit";
                var base = site.surface(x, z);
                if (Math.abs(base.getY() - naturalHeight(level, generator, random, samples, base)) > MAX_EDGE_CHANGE)
                    return "the road needs a large cut or fill at " + base.toShortString();
            }
        }
        for (var column : plan.columns) {
            if (!column.road() || Math.abs(column.x()) <= STREET_HALF_WIDTH) continue;
            if (System.nanoTime() - deadline >= 0) return "terrain validation reached its time limit";
            var base = site.surface(column.x(), column.z());
            if (Math.abs(base.getY() - naturalHeight(level, generator, random, samples, base)) > MAX_EDGE_CHANGE)
                return "a storefront path needs a large cut or fill at " + base.toShortString();
        }
        return null;
    }

    private static int naturalHeight(ServerLevel level, net.minecraft.world.level.chunk.ChunkGenerator generator,
            net.minecraft.world.level.levelgen.RandomState random, Map<BlockPos, Integer> samples, BlockPos position) {
        return samples.computeIfAbsent(position.atY(0), point -> generator.getBaseHeight(point.getX(), point.getZ(),
                Heightmap.Types.OCEAN_FLOOR_WG, level, random) - 1);
    }

    static Plan readNativePlan(StructureTemplateManager templates, long seed, BlockPos center, Rotation rotation, int[] grades, VillageTerrainPalette road) {
        var plots = layout(templates, seed);
        var columns = columns(plots);
        if (grades.length != columns.size()) throw new IllegalArgumentException("Invalid village grading data");
        var heights = new LinkedHashMap<BlockPos, Integer>();
        for (int i = 0; i < grades.length; i++) {
            var column = columns.get(i);
            heights.put(pos(column.x(), 0, column.z()), grades[i]);
        }
        return new Plan(plots, new Site(center, rotation, heights), seed, road);
    }

    static BoundingBox nativeBounds(Plan plan) {
        return BoundingBox.encapsulatingPositions(plan.columns.stream().flatMap(column -> {
            var base = plan.site.surface(column.x(), column.z());
            return java.util.stream.Stream.of(base, base.above(column.clearance()));
        }).toList()).orElseThrow();
    }

    static void placeNativeChunk(WorldGenLevel level, Plan plan, BoundingBox writable, RandomSource random) {
        var site = plan.site;
        var ground = new java.util.HashMap<BlockPos, GroundSample>();
        for (var column : plan.columns) {
            var point = site.surface(column.x(), column.z());
            if (writable.isInside(point)) ground.put(point.atY(0), sampleGround(level, point));
        }
        for (var column : plan.columns) {
            var point = site.surface(column.x(), column.z());
            var sample = ground.get(point.atY(0));
            if (sample != null) grade(level, point, sample, column, plan.roadPalette());
        }
        var groundProcessor = groundProcessor(ground);
        for (var plot : plan.plots) {
            var origin = site.origin(plot);
            // Chunk edges and light are not finalized while a structure is being decorated.
            var settings = site.settings(plot).setBoundingBox(writable).setKnownShape(true)
                    .setLiquidSettings(LiquidSettings.IGNORE_WATERLOGGING).addProcessor(groundProcessor);
            if (!plot.template().getBoundingBox(settings, origin).intersects(writable)) continue;
            settings.addProcessor(com.adventurersbag.rooms.TemplateEntityPlacement.RELOCATE_ENTITIES);
            plot.template().placeInWorld(level, origin, origin, settings, random, Block.UPDATE_CLIENTS);
        }
    }

    static Village finishNative(ServerLevel level, Plan plan) {
        var site = plan.site;
        var chunks = new java.util.LinkedHashSet<ChunkPos>();
        for (var column : plan.columns) chunks.add(new ChunkPos(site.world(column.x(), column.z())));
        var source = level.getChunkSource();
        for (var chunk : chunks) source.addRegionTicket(PLACEMENT_TICKET, chunk, 1, chunk);
        try {
            for (var chunk : chunks) level.getChunk(chunk.x, chunk.z);
            var entrance = plan.entrance();
            if (!level.getBlockState(entrance.below()).is(plan.roadPalette().road)
                    || !level.isEmptyBlock(entrance) || !level.isEmptyBlock(entrance.above())) return null;
            for (var plot : plan.plots) {
                var door = frontDoor(site, plot);
                if (door.isEmpty() || !level.getBlockState(door.get().pos()).is(door.get().state().getBlock())
                        || !level.getBlockState(door.get().pos().above()).is(door.get().state().getBlock())) {
                    AdventurersBagMod.LOGGER.error("Generated village storefront is incomplete at {}", site.origin(plot));
                    return null;
                }
            }
            for (var plot : plan.plots) plantNativeField(level, site, plot);
            if (!finishBuildings(level, plan.plots, site)) return null;
            return new Village(site.center(), entrance);
        } finally {
            for (var chunk : chunks) source.removeRegionTicket(PLACEMENT_TICKET, chunk, 1, chunk);
        }
    }

    private static void plantNativeField(ServerLevel level, Site site, Plot plot) {
        if (plot.trade() == null || plot.trade().plantingItem() == null) return;
        var crop = switch (plot.trade().crop()) {
            case "wheat" -> Blocks.WHEAT;
            case "carrots" -> Blocks.CARROTS;
            case "potatoes" -> Blocks.POTATOES;
            default -> throw new IllegalArgumentException("Unknown village crop " + plot.trade().crop());
        };
        for (var plant : plot.template().filterBlocks(site.origin(plot), site.settings(plot), crop)) {
            var point = plant.pos();
            if (!level.getBlockState(point.below()).is(Blocks.FARMLAND) || !level.isEmptyBlock(point)) continue;
            level.setBlockAndUpdate(point, plant.state());
        }
    }

    private static boolean finishBuildings(ServerLevel level, List<Plot> plots, Site site) {
        if (!spawnBagMaker(level, site.origin(plots.getFirst()), plots.getFirst().template(), site.rotation())) return false;
        for (var plot : plots) {
            connectDoor(level, site, plot);
            var origin = site.origin(plot);
            if (plot == plots.getFirst()) {
                stockShop(level, site.settings(plot), origin, pos(4, 1, 2), pos(8, 1, 8));
            } else if (plot.trade() != null) {
                stockShop(level, site.settings(plot), origin, plot.style().firstChest, plot.style().secondChest);
                spawnVillager(level, origin, plot, site.settings(plot));
            }
        }
        return true;
    }

    private static void stockShop(ServerLevel level, StructurePlaceSettings settings, BlockPos origin, BlockPos first, BlockPos second) {
        var random = RandomSource.create(level.getSeed() ^ origin.asLong());
        boolean extra = random.nextInt(100) < BagShopPrices.secondLootChestChance();
        placeLootChest(level, settings, origin, first, random.nextLong());
        if (extra) placeLootChest(level, settings, origin, second, random.nextLong());
    }

    private static void placeLootChest(ServerLevel level, StructurePlaceSettings settings, BlockPos origin, BlockPos local, long seed) {
        var point = origin.offset(StructureTemplate.calculateRelativePosition(settings, local));
        if (!level.isEmptyBlock(point) || !level.isEmptyBlock(point.above())) {
            AdventurersBagMod.LOGGER.warn("Village loot chest position is obstructed at {}", point);
            return;
        }
        var facing = settings.getRotation().rotate(Direction.WEST);
        level.setBlockAndUpdate(point, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, facing));
        if (level.getBlockEntity(point) instanceof ChestBlockEntity chest) chest.setLootTable(SHOP_LOOT, seed);
    }

    private static List<Column> columns(List<Plot> plots) {
        var columns = new ArrayList<Column>();
        int halfLength = plots.stream().mapToInt(plot -> Math.max(-plot.minZ(), plot.maxZ())).max().orElseThrow() + 2;
        for (int z = -halfLength; z <= halfLength; z++)
            for (int x = -STREET_HALF_WIDTH; x <= STREET_HALF_WIDTH; x++)
                columns.add(new Column(x, z, 3, true));
        for (var plot : plots) {
            for (int x = plot.minX(); x <= plot.maxX(); x++)
                for (int z = plot.minZ(); z <= plot.maxZ(); z++)
                    columns.add(new Column(x, z, plot.template().getSize().getY(), false));
            for (int x = STREET_HALF_WIDTH + 1; x < STREET_HALF_WIDTH + SETBACK; x++)
                for (int z = plot.doorZ() - 1; z <= plot.doorZ() + 1; z++)
                    columns.add(new Column(plot.rotation() == Rotation.NONE ? x : -x, z, 3, true));
        }
        return columns;
    }

    private static boolean withinBorder(ServerLevel level, BlockPos center, Rotation rotation, List<Column> columns) {
        int minX = columns.stream().mapToInt(Column::x).min().orElseThrow() - BORDER_MARGIN;
        int maxX = columns.stream().mapToInt(Column::x).max().orElseThrow() + BORDER_MARGIN;
        int edge = -columns.getFirst().z() + BORDER_MARGIN;
        return level.getWorldBorder().isWithinBounds(center.offset(pos(minX, 0, -edge).rotate(rotation)))
                && level.getWorldBorder().isWithinBounds(center.offset(pos(maxX, 0, edge).rotate(rotation)));
    }

    private static Map<BlockPos, Integer> planGrades(net.minecraft.world.level.LevelHeightAccessor level, List<Column> columns, List<Plot> plots,
            Map<BlockPos, Integer> terrain) {
        int halfLength = -columns.getFirst().z();
        int[] surface = new int[halfLength * 2 + 1];
        int[] road = new int[surface.length];
        int tallest = plots.stream().mapToInt(plot -> plot.template().getSize().getY()).max().orElseThrow();
        int maxGrade = level.getMaxBuildHeight() - tallest - SETBACK;
        for (int i = 0; i < surface.length; i++) {
            int z = i - halfLength;
            int[] row = {terrain.get(pos(-1, 0, z)), terrain.get(pos(0, 0, z)), terrain.get(pos(1, 0, z))};
            Arrays.sort(row);
            surface[i] = row[1];
        }
        for (int i = 0; i < road.length; i++) {
            // Averaging neighboring rows smooths pits without lifting the entire street to the highest hill.
            int from = Math.max(0, i - 3), to = Math.min(road.length - 1, i + 3);
            int sum = 0;
            for (int row = from; row <= to; row++) sum += surface[row];
            road[i] = Math.min(Math.round((float) sum / (to - from + 1)), maxGrade);
        }
        for (int i = 1; i < road.length; i++) road[i] = Math.max(road[i], road[i - 1] - 1);
        for (int i = road.length - 2; i >= 0; i--) road[i] = Math.max(road[i], road[i + 1] - 1);
        var grades = new LinkedHashMap<BlockPos, Integer>();
        for (int z = -halfLength; z <= halfLength; z++)
            for (int x = -STREET_HALF_WIDTH; x <= STREET_HALF_WIDTH; x++)
                grades.put(pos(x, 0, z), road[z + halfLength]);

        for (var plot : plots) {
            int[] lot = new int[plot.template().getSize().getX() * plot.template().getSize().getZ()];
            int i = 0;
            for (int x = plot.minX(); x <= plot.maxX(); x++) {
                for (int z = plot.minZ(); z <= plot.maxZ(); z++) {
                    var point = pos(x, 0, z);
                    lot[i++] = terrain.get(point);
                }
            }
            Arrays.sort(lot);
            int junction = road[plot.doorZ() + halfLength];
            int rise = SETBACK - 2;
            int floor = Math.clamp(Math.max(lot[lot.length / 2], level.getMinBuildHeight()), junction - rise, junction + rise);
            for (int x = plot.minX(); x <= plot.maxX(); x++)
                for (int z = plot.minZ(); z <= plot.maxZ(); z++) grades.put(pos(x, 0, z), floor);
            int side = Integer.signum(plot.anchor().getX());
            for (int z = plot.doorZ() - 1; z <= plot.doorZ() + 1; z++) {
                int start = road[z + halfLength];
                for (int iStep = 1; iStep < SETBACK; iStep++) {
                    int y = start + Math.round((float) (floor - start) * iStep / SETBACK);
                    grades.put(pos(side * (STREET_HALF_WIDTH + iStep), 0, z), y);
                }
            }
        }
        return grades;
    }

    private static void connectDoor(ServerLevel level, Site site, Plot plot) {
        var alongLot = site.rotation().rotate(plot.anchor().getX() < 0 ? Direction.WEST : Direction.EAST);
        frontDoor(site, plot).ifPresent(door -> {
            var start = site.world(plot.anchor().getX(), plot.doorZ()).atY(door.pos().getY() - 1);
            int distance = start.distManhattan(door.pos().below());
            if (!start.relative(alongLot, distance).equals(door.pos().below())) return;
            for (int step = 0; step < distance; step++) {
                var base = start.relative(alongLot, step);
                var ground = level.getBlockState(base);
                if (level.isEmptyBlock(base.above()) && (ground.is(BlockTags.DIRT) || ground.is(BlockTags.SAND)
                        || ground.is(BlockTags.TERRACOTTA) || ground.is(BlockTags.BASE_STONE_OVERWORLD))) {
                    var palette = VillageTerrainPalette.forGround(ground, level.getBiome(base));
                    level.setBlockAndUpdate(base, palette.road.defaultBlockState());
                }
            }
        });
    }

    private static java.util.Optional<StructureTemplate.StructureBlockInfo> frontDoor(Site site, Plot plot) {
        var material = plot.rotation() != Rotation.NONE && plot.trade() == null ? Blocks.DARK_OAK_DOOR : Blocks.OAK_DOOR;
        var frontage = site.world(plot.anchor().getX(), plot.doorZ());
        boolean northSouth = site.rotation() == Rotation.NONE;
        return plot.template().filterBlocks(site.origin(plot), site.settings(plot), material).stream()
                .filter(door -> (northSouth ? door.pos().getZ() == frontage.getZ() : door.pos().getX() == frontage.getX())
                        && door.state().getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER)
                .min(Comparator.comparingInt(door -> door.pos().distManhattan(site.center().atY(door.pos().getY()))));
    }

    private record GroundSample(int height, BlockState surface, BlockState foundation, VillageTerrainPalette palette) {}

    private static GroundSample sampleGround(WorldGenLevel level, BlockPos point) {
        int y = level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, point.getX(), point.getZ()) - 1;
        var ground = point.atY(y);
        var state = level.getBlockState(ground);
        var biome = level.getBiome(ground);
        var palette = VillageTerrainPalette.forGround(state, biome);
        boolean usable = usableGround(level, ground, state);
        boolean soil = state.is(BlockTags.DIRT);
        var surface = usable && !(soil && palette == VillageTerrainPalette.BADLANDS)
                ? state.getBlock().defaultBlockState()
                : (palette == VillageTerrainPalette.GRASS ? Blocks.GRASS_BLOCK : palette.soil).defaultBlockState();
        // Reuse local, solid substrate for modded stone and terracotta. Keep loose sand out of foundations.
        var support = usable && !soil && !(state.getBlock() instanceof FallingBlock)
                ? surface : palette.foundation.defaultBlockState();
        return new GroundSample(y, surface, support, palette);
    }

    private static boolean usableGround(WorldGenLevel level, BlockPos point, BlockState state) {
        return !state.isAir() && !state.hasBlockEntity() && state.getFluidState().isEmpty()
                && state.isCollisionShapeFullBlock(level, point) && !state.is(BlockTags.LOGS)
                && !state.is(Blocks.BEDROCK);
    }

    private static StructureProcessor groundProcessor(Map<BlockPos, GroundSample> ground) {
        return new StructureProcessor() {
            @Override protected StructureProcessorType<?> getType() { return StructureProcessorType.NOP; }

            @Override public StructureTemplate.StructureBlockInfo processBlock(LevelReader level, BlockPos offset,
                    BlockPos origin, StructureTemplate.StructureBlockInfo original,
                    StructureTemplate.StructureBlockInfo placed, StructurePlaceSettings settings) {
                if (original.pos().getY() != 0) return placed;
                var sample = ground.get(placed.pos().atY(0));
                if (sample == null) return placed;
                var state = placed.state();
                if (state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.DIRT)) state = sample.surface();
                else if (state.is(Blocks.DIRT_PATH)) state = sample.palette().road.defaultBlockState();
                else if (state.is(Blocks.STONE_BRICKS)) state = sample.foundation();
                return new StructureTemplate.StructureBlockInfo(placed.pos(), state, placed.nbt());
            }
        };
    }

    private static void grade(WorldGenLevel level, BlockPos base, GroundSample ground, Column column,
                              VillageTerrainPalette road) {
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, base.getX(), base.getZ()) - 1;
        int clearTop = Math.max(top, base.getY() + column.clearance() - 1);
        for (int y = base.getY() + 1; y <= clearTop; y++) {
            var point = base.atY(y);
            if (!level.isEmptyBlock(point)) level.setBlock(point, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        for (int y = ground.height() + 1; y < base.getY(); y++) {
            var state = base.getY() - y <= 3 ? ground.palette().soil.defaultBlockState() : ground.foundation();
            level.setBlock(base.atY(y), state, Block.UPDATE_CLIENTS);
        }
        var surface = ground.surface();
        if (column.road()) {
            var palette = Math.abs(column.x()) <= STREET_HALF_WIDTH ? road : ground.palette();
            surface = palette.road.defaultBlockState();
        } else if (surface.getBlock() instanceof FallingBlock
                && base.getY() <= ground.height() && !usableGround(level, base.below(), level.getBlockState(base.below()))) {
            surface = ground.foundation();
        }
        level.setBlock(base, surface, Block.UPDATE_ALL);
    }

    private static boolean spawnBagMaker(ServerLevel level, BlockPos origin, StructureTemplate template, Rotation rotation) {
        var maker = BagMaker.TYPE.get().create(level);
        if (maker == null) return false;
        BlockPos bed = origin.offset(pos(2, 5, 4).rotate(rotation));
        BagMakerBed.reserve(level, bed);
        maker.bindShop(origin, new BlockPos(template.getSize()), bed, rotation);
        maker.moveTo(Vec3.atBottomCenterOf(maker.counterPosition()), rotation.rotate(Direction.WEST).toYRot(), 0);
        return level.addFreshEntity(maker);
    }

    private static void spawnVillager(ServerLevel level, BlockPos origin, Plot plot, StructurePlaceSettings settings) {
        var trade = plot.trade();
        var job = origin.offset(StructureTemplate.calculateRelativePosition(settings, plot.style().job));
        var villager = EntityType.VILLAGER.create(level);
        if (villager == null || !level.getBlockState(job).is(trade.workstation())) {
            AdventurersBagMod.LOGGER.warn("Could not assign village profession {} at {}", trade.name(), job);
            return;
        }
        villager.setVillagerData(villager.getVillagerData().setProfession(trade.profession()));
        // Vanilla drops a novice's profession when its job-site memory is lost before its first trade.
        villager.setVillagerXp(1);
        villager.setPersistenceRequired();
        villager.moveTo(Vec3.atBottomCenterOf(origin.offset(StructureTemplate.calculateRelativePosition(settings, plot.style().spawn))), 0, 0);
        if (trade.plantingItem() != null) villager.getInventory().addItem(new ItemStack(trade.plantingItem(), 16));
        claim(level, job).ifPresent(pos -> villager.getBrain().setMemory(MemoryModuleType.JOB_SITE,
                GlobalPos.of(level.dimension(), pos)));
        plot.template().filterBlocks(origin, settings, Blocks.WHITE_BED).stream()
                .filter(bed -> bed.state().getValue(BedBlock.PART) == BedPart.HEAD).findFirst()
                .flatMap(bed -> claim(level, bed.pos())).ifPresent(pos -> villager.getBrain().setMemory(MemoryModuleType.HOME,
                        GlobalPos.of(level.dimension(), pos)));
        level.addFreshEntity(villager);
    }

    private static java.util.Optional<BlockPos> claim(ServerLevel level, BlockPos pos) {
        var pois = level.getPoiManager();
        if (pois.getType(pos).isEmpty()) PoiTypes.forState(level.getBlockState(pos)).ifPresent(type -> pois.add(pos, type));
        return pois.take(type -> true, (type, found) -> pos.equals(found), pos, 1);
    }
}
