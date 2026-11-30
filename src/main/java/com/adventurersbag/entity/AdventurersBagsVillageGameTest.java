package com.adventurersbag.entity;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;

@GameTestHolder("adventurersbag")
@PrefixGameTestTemplate(false)
public final class AdventurersBagsVillageGameTest {
    @GameTest(template = "rooms/sample_lounge", timeoutTicks = 200)
    public static void villagePlacesBothFrontagesAndEveryTrade(GameTestHelper test)
            throws CommandSyntaxException {
        var level = test.getLevel();
        var server = level.getServer();
        var styles = AdventurersBagsVillage.shopStyles(level.getSeed());
        var counts = new java.util.HashMap<Object, Integer>();
        for (Object style : styles) counts.merge(style, 1, Integer::sum);
        test.assertTrue(styles.equals(AdventurersBagsVillage.shopStyles(level.getSeed()))
                        && !styles.equals(AdventurersBagsVillage.shopStyles(level.getSeed() + 1))
                        && counts.size() == 5 && counts.values().stream().allMatch(count -> count == 3),
                "Shuffle all five styles by seed while using three of each");
        var source = server.createCommandSourceStack().withPermission(2).withSuppressedOutput();
        var dispatcher = server.getCommands().getDispatcher();
        if (!com.adventurersbag.compat.MeService.installed())
            test.assertTrue(dispatcher.getRoot().getChild("ab").getChild("me") == null,
                    "Hide ME commands when AE2 is absent");
        if (!server.getWorldData().worldGenOptions().generateStructures()) {
            // The GameTest runner disables worldgen structures. Verify the native plan and the command surface.
            var plan = AdventurersBagsVillage.selectNativeSite(level);
            test.assertTrue(plan != null, "A flat world has room for the complete starter village");
            test.assertTrue(plan.entrance().getZ() < plan.center().getZ(), "The native plan opens at the north road");
            var biomes = level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.BIOME);
            var plains = biomes.getHolderOrThrow(net.minecraft.world.level.biome.Biomes.PLAINS);
            var badlands = biomes.getHolderOrThrow(net.minecraft.world.level.biome.Biomes.BADLANDS);
            test.assertTrue(plan.roadPalette() == VillageTerrainPalette.GRASS
                            && VillageTerrainPalette.forBiome(badlands) == VillageTerrainPalette.BADLANDS
                            && VillageTerrainPalette.forGround(Blocks.RED_TERRACOTTA.defaultBlockState(), plains)
                                    == VillageTerrainPalette.BADLANDS,
                    "Choose the main road from the biome and adapt lot materials to the actual ground");
            var commands = dispatcher.getRoot();
            test.assertTrue(commands.getChild("ab").getChild("village") == null
                            && commands.getChild("locate").getChild("structure")
                                    .getChild("adventurersbag:adventurers_bags_village") != null,
                    "Use the vanilla locate command without a manual placement command");
            test.succeed();
            return;
        }
        test.assertTrue(dispatcher.execute("locate structure adventurersbag:adventurers_bags_village", source) == 1,
                "Vanilla locate finds the generated village");
        var entrance = level.getSharedSpawnPos();
        var rotation = level.getSharedSpawnAngle() == Direction.WEST.toYRot() ? Rotation.CLOCKWISE_90 : Rotation.NONE;
        var forward = rotation.rotate(Direction.SOUTH);
        var right = rotation.rotate(Direction.WEST);
        var left = right.getOpposite();
        var road = new ArrayList<BlockPos>();
        var step = entrance.below();
        var roadBlock = level.getBlockState(step).getBlock();
        while (step != null && road.size() < 256) {
            test.assertTrue(level.getBlockState(step).is(roadBlock)
                            && level.getBlockState(step.relative(right)).is(roadBlock)
                            && level.getBlockState(step.relative(left)).is(roadBlock),
                    "Each cross-section of the main road is three blocks wide");
            road.add(step);
            step = nextPath(level, step, forward);
        }
        test.assertTrue(road.size() >= 159 && road.size() < 256 && road.size() % 2 == 1
                        && nextPath(level, entrance.below(), forward.getOpposite()) == null
                        && level.isEmptyBlock(entrance) && level.isEmptyBlock(entrance.above()),
                "World spawn is the safe north entrance of a continuous, walkable road");
        test.assertTrue(nextPath(level, entrance.below().relative(right), right) == null
                        && nextPath(level, entrance.below().relative(left), left) == null,
                "The road entrance is exactly three blocks wide");
        int midpoint = road.size() / 2;
        var center = road.get(midpoint);
        for (int door : new int[] {-110, -84, -62, -40, 0, 17, 40, 62, 84, 110}) {
            for (Direction side : java.util.List.of(Direction.EAST, Direction.WEST)) {
                if ((door == 17 || door == 110) && side == Direction.WEST
                        || door == -110 && side == Direction.EAST) continue;
                var approach = road.get(midpoint + door).relative(rotation.rotate(side));
                for (int i = 0; i < 5 && approach != null; i++) approach = nextPath(level, approach, rotation.rotate(side));
                test.assertTrue(approach != null, "Every business has a path from the road to its front yard");
            }
        }
        // The fixture runs far from world spawn. Give the village the same entity loading range as a nearby player.
        for (var section : java.util.List.of(center.relative(forward, -96), center.relative(forward, -48), center,
                center.relative(forward, 48), center.relative(forward, 96))) {
            level.getChunkSource().addRegionTicket(TicketType.PORTAL, new ChunkPos(section), 4, section);
        }
        test.succeedWhen(() -> checkVillage(test, center, rotation));
    }

    private static BlockPos nextPath(ServerLevel level, BlockPos ground, Direction direction) {
        var neighbor = ground.relative(direction);
        for (int dy = -1; dy <= 1; dy++) {
            var step = neighbor.offset(0, dy, 0);
            if (VillageTerrainPalette.isPath(level.getBlockState(step))) return step;
        }
        return null;
    }

    private static void checkVillage(GameTestHelper test, BlockPos center, Rotation rotation) {
        var level = test.getLevel();
        var settings = new StructurePlaceSettings();
        var manager = level.getStructureManager();
        var leatherworker = manager.get(ResourceLocation.fromNamespaceAndPath("adventurersbag", "village/variants/shop_1/leatherworker"))
                .orElseThrow();
        var doors = leatherworker.filterBlocks(BlockPos.ZERO, settings, Blocks.OAK_DOOR);
        test.assertTrue(doors.size() == 2 && doors.stream().noneMatch(door -> door.state().getValue(DoorBlock.OPEN)),
                "Both halves of the leatherworker door are saved closed");
        test.assertTrue(leatherworker.filterBlocks(BlockPos.ZERO, settings, Blocks.AIR).stream()
                        .anyMatch(block -> block.pos().equals(new BlockPos(3, 1, 5))),
                "The leatherworker template explicitly clears the air above its floor");
        var entrance = BlockPos.betweenClosedStream(offset(center, rotation, -9, -64, 62), offset(center, rotation, -8, 64, 62))
                .filter(pos -> level.getBlockState(pos).is(Blocks.OAK_DOOR)
                        && level.getBlockState(pos).getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER)
                .findFirst().orElseThrow().immutable();
        test.assertTrue(!level.isEmptyBlock(entrance.relative(rotation.rotate(Direction.WEST)).below())
                        && level.isEmptyBlock(entrance.relative(rotation.rotate(Direction.WEST))),
                "The leatherworker's indoor floor has clear space above it");
        var bounds = rotation == Rotation.NONE ? new AABB(center).inflate(52, 96, 134)
                : new AABB(center).inflate(134, 96, 52);
        var villagers = level.getEntitiesOfClass(Villager.class, bounds);
        test.assertTrue(villagers.size() == 15
                        && villagers.stream().filter(v -> v.getVillagerData().getProfession() == VillagerProfession.FARMER).count() == 3
                        && villagers.stream().map(v -> v.getVillagerData().getProfession()).distinct().count() == 13,
                "Spawn all 13 professions, including exactly three farmers");
        checkField(test, offset(center, rotation, 17, 0, -62), Blocks.WHEAT, rotation);
        checkField(test, offset(center, rotation, -32, 0, -110), Blocks.CARROTS, rotation);
        checkField(test, offset(center, rotation, 17, 0, 110), Blocks.POTATOES, rotation);
        test.assertTrue(BlockPos.betweenClosedStream(offset(center, rotation, 8, -3, 0), offset(center, rotation, 8, 6, 0))
                        .anyMatch(pos -> level.getBlockState(pos).is(Blocks.OAK_DOOR))
                        && BlockPos.betweenClosedStream(offset(center, rotation, -12, -3, 0), offset(center, rotation, -12, 6, 0))
                        .anyMatch(pos -> level.getBlockState(pos).is(Blocks.DARK_OAK_DOOR)),
                "The two entrances face one another across the straight road");
        var stables = AABB.encapsulatingFullBlocks(offset(center, rotation, -23, -8, 4), offset(center, rotation, -9, 8, 22));
        test.assertTrue(level.getEntitiesOfClass(Horse.class, stables).size() == 7,
                "The original stable horses are present");
        var frames = level.getEntitiesOfClass(ItemFrame.class, bounds);
        test.assertTrue(frames.size() == 14 && frames.stream().allMatch(ItemFrame::survives),
                "The rotated inn preserves all 14 item frames on their supports");
        var makers = level.getEntitiesOfClass(BagMaker.class, bounds);
        test.assertTrue(makers.size() == 1 && BlockPos.betweenClosedStream(offset(center, rotation, 12, -2, 0), offset(center, rotation, 12, 6, 0))
                        .anyMatch(pos -> makers.getFirst().sampleAt(pos) != null),
                "The updated shop recognizes its leather sample display");
        int stockedChests = 0;
        int extentX = rotation == Rotation.NONE ? 40 : 125;
        int extentZ = rotation == Rotation.NONE ? 125 : 40;
        for (int x = (center.getX() - extentX) >> 4; x <= (center.getX() + extentX) >> 4; x++) {
            for (int z = (center.getZ() - extentZ) >> 4; z <= (center.getZ() + extentZ) >> 4; z++) {
                for (var blockEntity : level.getChunk(x, z).getBlockEntities().values()) {
                    if (blockEntity instanceof ChestBlockEntity chest && chest.getLootTable() != null
                            && chest.getLootTable().location().equals(ResourceLocation.fromNamespaceAndPath(
                                    "adventurersbag", "chests/village_shop"))) stockedChests++;
                }
            }
        }
        test.assertTrue(stockedChests >= 16 && stockedChests <= 32,
                "The Bag Maker and resident shops have one or two stocked loot chests");
    }

    private static BlockPos offset(BlockPos center, Rotation rotation, int x, int y, int z) {
        return center.offset(new BlockPos(x, y, z).rotate(rotation));
    }

    private static void checkField(GameTestHelper test, BlockPos field, Block crop, Rotation rotation) {
        var level = test.getLevel();
        test.assertTrue(BlockPos.betweenClosedStream(offset(field, rotation, 0, -32, -11), offset(field, rotation, 15, 32, 11))
                        .anyMatch(pos -> level.getBlockState(pos).is(crop)
                                && level.getBlockState(pos.below()).is(Blocks.FARMLAND)),
                "Each farmhouse has its own planted field of " + crop.getName().getString());
    }
}
