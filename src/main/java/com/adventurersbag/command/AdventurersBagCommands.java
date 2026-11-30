package com.adventurersbag.command;

import com.adventurersbag.AdventurersBagMod;
import com.adventurersbag.data.BagRecord;
import com.adventurersbag.data.BagExtrasData;
import com.adventurersbag.data.BagWorldData;
import com.adventurersbag.data.BagWorldDataManager;
import com.adventurersbag.dimension.BagUnlockedChunksData;
import com.adventurersbag.dimension.BagExpansionRoomBuilder;
import com.adventurersbag.menu.BagExpansionPlannerMenu;
import com.adventurersbag.entity.BagMaker;
import com.adventurersbag.entity.BagMakerShop;
import net.minecraft.world.SimpleMenuProvider;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.server.level.ServerLevel;
import com.adventurersbag.dimension.BagTravel;
import com.adventurersbag.inventory.LogicalInventory;
import com.adventurersbag.item.BagItem;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.item.ItemArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.Comparator;
import java.util.UUID;

/** Operator-only inspection and lost-bag recovery commands. */
public final class AdventurersBagCommands {

    private AdventurersBagCommands() { }

    public static void register() {
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                AdventurersBagCommands::onRegisterCommands
        );
    }

    private static boolean developerCommandsEnabled() {
        return !net.neoforged.fml.loading.FMLEnvironment.production
                || Boolean.getBoolean("adventurersbag.developerCommands");
    }

    private static void onRegisterCommands(RegisterCommandsEvent event) {
        var locate = event.getDispatcher().getRoot().getChild("locate");
        var locateStructure = locate == null ? null : locate.getChild("structure");
        if (locateStructure != null) {
            locateStructure.addChild(Commands.literal(com.adventurersbag.entity.AdventurersBagsVillageStructure.ID.toString())
                    .requires(source -> source.hasPermission(2))
                    .executes(context -> BagMakerShop.locateVillage(context.getSource())).build());
        }
        event.getDispatcher().register(Commands.literal("ab")
                .then(Commands.literal("bagmaker")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.literal("kill")
                                .executes(context -> killNearbyBagMaker(context.getSource()))
                                .then(Commands.argument("target", EntityArgument.entity())
                                        .executes(context -> killBagMaker(context.getSource(),
                                                EntityArgument.getEntity(context, "target"))))))
                .then(Commands.literal("fill")
                        .requires(source -> source.hasPermission(2) && developerCommandsEnabled())
                        .then(Commands.argument("item", ItemArgument.item(event.getBuildContext()))
                                .then(Commands.argument("quantity", LongArgumentType.longArg(1))
                                        .executes(context -> fillHeldBag(context.getSource(),
                                                ItemArgument.getItem(context, "item").createItemStack(1, true),
                                                LongArgumentType.getLong(context, "quantity"))))))
                .then(Commands.literal("givebag")
                        .requires(source -> source.hasPermission(2) && developerCommandsEnabled())
                        .executes(context -> createBag(
                                context.getSource(), context.getSource().getPlayerOrException()))
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(context -> createBag(
                                        context.getSource(),
                                        EntityArgument.getPlayer(context, "player")))))
                .then(Commands.literal("platform")
                        .then(Commands.literal("dimension")
                                .executes(context -> BagTravel.platformToDimension(context.getSource().getPlayerOrException())))
                        .then(Commands.literal("spawn")
                                .executes(context -> BagTravel.platformToSpawn(context.getSource().getPlayerOrException()))))
                .then(Commands.literal("enter-held")
                        .executes(context -> BagTravel.enterHeld(context.getSource().getPlayerOrException())))
                .then(Commands.literal("leave")
                        .executes(context -> BagTravel.leave(context.getSource().getPlayerOrException()))
                        .then(Commands.literal("origin")
                                .executes(context -> BagTravel.leaveOrigin(context.getSource().getPlayerOrException())))
                        .then(Commands.literal("platform")
                                .executes(context -> BagTravel.leavePlatform(context.getSource().getPlayerOrException())))
                        .then(Commands.literal("spawn")
                                .executes(context -> BagTravel.leaveSpawn(context.getSource().getPlayerOrException())))
                        .then(Commands.literal("dimension")
                                .executes(context -> BagTravel.leaveDimensionSafe(context.getSource().getPlayerOrException()))))
                .then(Commands.literal("list")
                        .executes(ctx -> listPlayerBags(ctx.getSource(), ctx.getSource().getPlayerOrException(), 1, ""))
                        .then(Commands.argument("filter", com.mojang.brigadier.arguments.StringArgumentType.greedyString())
                                .executes(ctx -> listPlayerBags(ctx.getSource(), ctx.getSource().getPlayerOrException(), 1,
                                        com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "filter"))))
                        .then(Commands.literal("page")
                                .then(Commands.argument("number", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                                        .executes(ctx -> listPlayerBags(ctx.getSource(), ctx.getSource().getPlayerOrException(),
                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "number"), ""))
                                        .then(Commands.argument("query", com.mojang.brigadier.arguments.StringArgumentType.greedyString())
                                                .executes(ctx -> listPlayerBags(ctx.getSource(), ctx.getSource().getPlayerOrException(),
                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "number"),
                                                        com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "query"))))))
                        .then(Commands.literal("player").requires(source -> source.hasPermission(2))
                                .then(Commands.argument("target", EntityArgument.player())
                                        .executes(ctx -> listPlayerBags(ctx.getSource(), EntityArgument.getPlayer(ctx, "target"), 1, ""))
                                        .then(Commands.argument("targetPage", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                                                .executes(ctx -> listPlayerBags(ctx.getSource(), EntityArgument.getPlayer(ctx, "target"),
                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "targetPage"), ""))))))
                .then(Commands.literal("dimensions")
                        .requires(source -> source.hasPermission(2))
                        .executes(context -> listPlayerDimensions(
                                context.getSource(), context.getSource().getPlayerOrException()))
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(context -> listPlayerDimensions(
                                        context.getSource(),
                                        EntityArgument.getPlayer(context, "player")))))
                .then(Commands.literal("info")
                        .then(Commands.argument("bag-id", com.mojang.brigadier.arguments.StringArgumentType.word())
                                .executes(context -> showBagInfo(
                                        context.getSource(),
                                        com.mojang.brigadier.arguments.StringArgumentType.getString(context, "bag-id")))))
                .then(Commands.literal("plan")
                        .requires(source -> source.hasPermission(2) && developerCommandsEnabled())
                        .executes(context -> openPlanner(context.getSource())))
                .then(Commands.literal("biome-diagnostic")
                        .requires(source -> source.hasPermission(2) && developerCommandsEnabled())
                        .executes(context -> inspectBiomeAtPlayer(context.getSource()))
                        .then(Commands.argument("chunkX", IntegerArgumentType.integer())
                                .then(Commands.argument("chunkZ", IntegerArgumentType.integer())
                                        .executes(context -> inspectBiomeChunk(context.getSource(),
                                                IntegerArgumentType.getInteger(context, "chunkX"),
                                                IntegerArgumentType.getInteger(context, "chunkZ"))))))
                .then(Commands.literal("chunks")
                        .requires(source -> source.hasPermission(2) && developerCommandsEnabled())
                        .executes(context -> showUnlockedChunks(context.getSource())))
                .then(Commands.literal("dimension-here")
                        .requires(source -> source.hasPermission(2))
                        .executes(context -> identifyCurrentDimension(context.getSource())))
                .then(Commands.literal("recover")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.argument("bag-id", com.mojang.brigadier.arguments.StringArgumentType.word())
                                .executes(context -> recoverBag(
                                        context.getSource(),
                                        com.mojang.brigadier.arguments.StringArgumentType.getString(context, "bag-id"))))));
    }

    private static int killNearbyBagMaker(CommandSourceStack source) throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        var position = player.position();
        var maker = player.serverLevel().getEntities(BagMaker.TYPE.get(),
                new AABB(position, position).inflate(8),
                candidate -> candidate.isAlive() && candidate.distanceToSqr(position) <= 64)
                .stream().min(Comparator.comparingDouble(candidate -> candidate.distanceToSqr(position))).orElse(null);
        if (maker == null) {
            source.sendFailure(Component.literal("No Bag Maker within 8 blocks."));
            return 0;
        }
        return killBagMaker(source, maker);
    }

    private static int killBagMaker(CommandSourceStack source, Entity target) {
        if (!(target instanceof BagMaker maker) || !maker.isAlive()) {
            source.sendFailure(Component.literal("Select a living Bag Maker."));
            return 0;
        }
        maker.removeByOperator();
        return maker.isRemoved() ? 1 : 0;
    }

    /**
     * Administrator-only bag acquisition for development.
     * New bags start with a null dimension assignment; Phase 5 will give each
     * permanent bag its own pocket dimension without changing its UUID.
     */
    private static ServerLevel currentBagLevel(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        if (BagWorldDataManager.get().getRecordByDimension(level.dimension().location()) == null) {
            source.sendFailure(Component.literal("Run this command while inside a bag dimension."));
            return null;
        }
        return level;
    }

    /** Phase 6f operator test planner; future Bag Maker reuses this UI with payment validation. */
    private static int openPlanner(CommandSourceStack source) {
        ServerLevel level = currentBagLevel(source);
        if (level == null) return 0;
        final ServerPlayer player;
        try { player = source.getPlayerOrException(); }
        catch (com.mojang.brigadier.exceptions.CommandSyntaxException exception) {
            source.sendFailure(Component.literal("Only an in-game player can open the room planner."));
            return 0;
        }
        BagRecord record = BagWorldDataManager.get().getRecordByDimension(level.dimension().location());
        if (record == null) return 0;
        if (!player.hasPermissions(2) && !record.getOwnerId().equals(player.getUUID())) {
            source.sendFailure(Component.literal("Only the bag owner or an operator can plan this dimension."));
            return 0;
        }
        if (com.adventurersbag.dimension.BagInteriorData.get(level).purchasedBag() && !player.hasPermissions(2)) {
            source.sendFailure(Component.literal("Visit the Bag Maker to purchase and plan rooms for this bag."));
            return 0;
        }
        Component title = Component.literal("Bag " + record.getBagId().toString().substring(0, 8) + " - Room Planner");
        player.openMenu(new SimpleMenuProvider((id, inv, viewer) -> new BagExpansionPlannerMenu(id, inv, level), title));
        if (player.containerMenu instanceof BagExpansionPlannerMenu plannerMenu) {
            plannerMenu.sendPlannerRoomNames(player);
            com.adventurersbag.network.BagSchematicUpload.restoreLibrary(player, plannerMenu);
        }
        return 1;
    }

    /** Operator-only diagnostic; never mutates chunk biome data. */
    private static int inspectBiomeAtPlayer(CommandSourceStack source)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        return inspectBiomeChunk(source, player.blockPosition().getX() >> 4,
                player.blockPosition().getZ() >> 4);
    }

    private static int inspectBiomeChunk(CommandSourceStack source, int chunkX, int chunkZ) {
        ServerLevel level = currentBagLevel(source);
        if (level == null) return 0;
        int y = source.getPosition().y < level.getMinBuildHeight()
                ? 65 : (int) Math.floor(source.getPosition().y);
        var result = com.adventurersbag.dimension.BagBiomeDiagnostics.inspect(level, chunkX, chunkZ, y);
        for (String line : com.adventurersbag.dimension.BagBiomeDiagnostics.summarize(result)) {
            source.sendSuccess(() -> Component.literal(line), false);
        }
        return 1;
    }

    private static int showUnlockedChunks(CommandSourceStack source) {
        ServerLevel level = currentBagLevel(source);
        if (level == null) return 0;
        BagUnlockedChunksData chunks = BagUnlockedChunksData.forLevel(level);
        source.sendSuccess(() -> Component.literal("Unlocked room chunks: " + chunks.count()
                + "/" + BagUnlockedChunksData.MAX_CHUNKS + ". Starter rooms: (0,0), (1,0), (0,1), (1,1)."), false);
        return chunks.count();
    }

    /** Safe, operator-only trial for complete room NBT structures. */
    private static int createBag(CommandSourceStack source, ServerPlayer player) {
        BagWorldData database = BagWorldDataManager.get();
        if (!database.canAcquireBag(player.getUUID())) {
            source.sendFailure(Component.literal(BagWorldData.bagLimitMessage()));
            return 0;
        }
        UUID bagId;
        BagRecord record;
        // A UUID collision must never reuse an old record.
        do {
            bagId = UUID.randomUUID();
        } while (database.getRecord(bagId) != null);
        record = new BagRecord(bagId, player.getUUID(), null, new LogicalInventory(false));
        if (!database.registerBag(record)) {
            source.sendFailure(Component.literal("Failed to register bag; no item issued."));
            return 0;
        }
        ItemStack item = BagItem.create(record);
        if (!player.getInventory().add(item)) {
            player.drop(item, false);
            source.sendSuccess(() -> Component.literal(
                    "Player inventory full: bag dropped at player's position."), false);
        }
        final UUID createdId = bagId;
        AdventurersBagMod.LOGGER.info("Administrator {} issued bag {} to {}",
                source.getTextName(), createdId, player.getUUID());
        source.sendSuccess(() -> Component.literal(
                "Created bag " + createdId + " for " + player.getGameProfile().getName()
                        + ". Pocket dimension not yet assigned."), true);
        return 1;
    }

    private static int fillHeldBag(CommandSourceStack source, ItemStack item, long quantity)
            throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        UUID bagId = getHeldBagId(source);
        if (bagId == null) return 0;
        var database = BagWorldDataManager.get();
        var record = database.getRecord(bagId);
        if (record == null || !record.getOwnerId().equals(player.getUUID())) {
            source.sendFailure(Component.literal("You must own the held bag."));
            return 0;
        }
        long inserted = database.fillOwnedBag(bagId, player.getUUID(), item, quantity);
        if (inserted == 0) {
            source.sendFailure(Component.literal("The bag has no available space for this item or the item is prohibited."));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Added " + inserted + " of " + quantity + " requested items (")
                .append(item.getHoverName()).append(")."), true);
        return 1;
    }

    /** Convenience: target the valid physical bag held by the command source. */
    private static UUID getHeldBagId(CommandSourceStack source) {
        final ServerPlayer player;
        try {
            player = source.getPlayerOrException();
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException exception) {
            source.sendFailure(Component.literal("Run this command as a player holding a bag."));
            return null;
        }
        ItemStack held = player.getMainHandItem();
        if (!BagItem.isCurrent(held, BagWorldDataManager.get())) {
            held = player.getOffhandItem();
        }
        if (!BagItem.isCurrent(held, BagWorldDataManager.get())) {
            source.sendFailure(Component.literal("Hold a valid Adventurer's Bag in either hand."));
            return null;
        }
        return BagItem.getBagId(held);
    }

    /** Visible text is the UUID, with a click action that copies it to the clipboard. */
    private static Component copyableId(UUID bagId) {
        String value = bagId.toString();
        return Component.literal(value).withStyle(style -> style
                .withColor(net.minecraft.ChatFormatting.AQUA)
                .withUnderlined(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, value))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                        Component.literal("Click to copy bag UUID"))));
    }

    private static int listPlayerBags(CommandSourceStack source, ServerPlayer player, int requested, String filter) {
        var extras = BagExtrasData.forServer(source.getServer());
        for (var stack : player.getInventory().items) BagItem.observeColor(player, stack);
        for (var stack : player.getInventory().offhand) BagItem.observeColor(player, stack);
        BagItem.observeColor(player, com.adventurersbag.equipment.ShoulderBag.get(player));
        var curios = com.adventurersbag.compat.CuriosRepair.inventory(player);
        if (curios != null) for (int i = 0; i < curios.getSlots(); i++) BagItem.observeColor(player, curios.getStackInSlot(i));
        var records = BagWorldDataManager.get().getRecordsForOwner(player.getUUID());
        records.forEach(record -> extras.bagNumber(record.getBagId()));
        String query = filter.strip().toLowerCase(java.util.Locale.ROOT);
        var matches = records.stream().filter(record -> {
            UUID id = record.getBagId();
            return (extras.displayName(id) + " " + extras.colorName(id)).toLowerCase(java.util.Locale.ROOT).contains(query);
        }).sorted(java.util.Comparator.comparingInt(record -> extras.bagNumber(record.getBagId()))).toList();
        if (matches.isEmpty()) {
            source.sendSuccess(() -> Component.literal(query.isEmpty() ? "No bags found." : "No bags match that search."), false);
            return 0;
        }
        int pages = (matches.size() + 4) / 5;
        int page = Math.min(requested, pages);
        boolean own = player.equals(source.getEntity());
        source.sendSuccess(() -> Component.literal((own ? "Your Bags" : player.getGameProfile().getName() + "'s Bags")
                + " · Page " + page + " of " + pages), false);
        for (var record : matches.subList((page - 1) * 5, Math.min(page * 5, matches.size()))) {
            UUID id = record.getBagId();
            source.sendSuccess(() -> linkedText("#" + extras.bagNumber(id) + "  " + extras.displayName(id)
                    + "  ·  " + extras.colorName(id), "/ab info " + id, "View bag details"), false);
        }
        String prefix = own ? "/ab list page " : "/ab list player " + player.getGameProfile().getName() + " ";
        String suffix = query.isEmpty() ? "" : " " + filter.strip();
        if (pages > 1) {
            var links = Component.empty();
            if (page > 1) links.append(linkedText("[Previous]", prefix + (page - 1) + suffix, "Previous page"));
            if (page < pages) links.append("  ").append(linkedText("[Next]", prefix + (page + 1) + suffix, "Next page"));
            source.sendSuccess(() -> links, false);
        }
        return matches.size();
    }

    private static Component linkedText(String label, String command, String hint) {
        return Component.literal(label).withStyle(style -> style
                .withClickEvent(new net.minecraft.network.chat.ClickEvent(net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND, command))
                .withHoverEvent(new net.minecraft.network.chat.HoverEvent(net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT, Component.literal(hint))));
    }

    private static int listPlayerDimensions(CommandSourceStack source, ServerPlayer player) {
        var records = BagWorldDataManager.get().getRecordsForOwner(player.getUUID());
        source.sendSuccess(() -> Component.literal(
                "Bag dimensions for " + player.getGameProfile().getName() + ":"), false);
        int count = 0;
        for (BagRecord record : records) {
            if (record.getDimensionId() == null) continue;
            count++;
            source.sendSuccess(() -> Component.empty()
                    .append(copyableId(record.getBagId()))
                    .append(Component.literal(" -> " + record.getDimensionId())), false);
        }
        if (count == 0) {
            source.sendFailure(Component.literal("No pocket dimensions are assigned to this player's bags."));
        }
        return count;
    }

    private static int showBagInfo(CommandSourceStack source, String rawId) {
        UUID bagId = parseBagId(source, rawId);
        if (bagId == null) return 0;
        BagRecord record = BagWorldDataManager.get().getRecord(bagId);
        if (record == null) {
            source.sendFailure(Component.literal("No bag is registered with ID " + bagId));
            return 0;
        }
        if (!source.hasPermission(2) && (!(source.getEntity() instanceof ServerPlayer player)
                || !record.getOwnerId().equals(player.getUUID()))) {
            source.sendFailure(Component.literal("You can only view details for bags you own."));
            return 0;
        }
        var extras = BagExtrasData.forServer(source.getServer());
        source.sendSuccess(() -> Component.literal("Dye: " + extras.colorName(bagId)), false);
        source.sendSuccess(() -> Component.literal("Bag name: " + extras.displayName(bagId)),false);
        source.sendSuccess(() -> Component.literal("Bag ID: ")
                .append(copyableId(record.getBagId())), false);
        source.sendSuccess(() -> Component.literal("Owner UUID: " + record.getOwnerId()), false);
        source.sendSuccess(() -> Component.literal("Pocket dimension: "
                + (record.getDimensionId() == null ? "not assigned" : record.getDimensionId())), false);
        source.sendSuccess(() -> Component.literal("Created: " + formatTimestamp(record.getCreatedAt())), false);
        source.sendSuccess(() -> Component.literal("Last accessed: " + formatTimestamp(record.getLastAccessedAt())), false);
        source.sendSuccess(() -> Component.literal("Recovery generation: " + record.getRecoveryGeneration()), false);
        source.sendSuccess(() -> Component.literal("Last recovered: " + formatTimestamp(record.getLastRecoveredAt())), false);
        return 1;
    }

    private static int identifyCurrentDimension(CommandSourceStack source) {
        ResourceLocation dimensionId = source.getLevel().dimension().location();
        BagRecord record = BagWorldDataManager.get().getRecordByDimension(dimensionId);
        if (record == null) {
            source.sendFailure(Component.literal("This dimension is not registered to an Adventurer's Bag: " + dimensionId));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("This is the pocket dimension for bag " + record.getBagId()), false);
        source.sendSuccess(() -> Component.literal("Owner UUID: " + record.getOwnerId()), false);
        source.sendSuccess(() -> Component.literal("Dimension: " + dimensionId), false);
        return 1;
    }

    private static int recoverBag(CommandSourceStack source, String rawId) {
        UUID bagId = parseBagId(source, rawId);
        if (bagId == null) return 0;

        BagWorldData database = BagWorldDataManager.get();
        BagRecord before = database.getRecord(bagId);
        if (before == null) {
            source.sendFailure(Component.literal("No bag is registered with ID " + bagId));
            return 0;
        }

        if (database.recipient(bagId) != null) {
            source.sendFailure(Component.literal("This bag is a pending gift. Its owner can cancel it at the Bag Maker."));
            return 0;
        }

        ServerPlayer owner = source.getServer().getPlayerList().getPlayer(before.getOwnerId());
        if (owner == null) {
            source.sendFailure(Component.literal("The bag owner is offline. The database was not changed; have the owner join before recovery."));
            return 0;
        }

        if (!database.recoverBag(bagId, System.currentTimeMillis())) {
            source.sendFailure(Component.literal("Bag recovery could not be completed."));
            return 0;
        }

        BagRecord recovered = database.getRecord(bagId);
        ItemStack replacement = BagItem.create(recovered);
        com.adventurersbag.network.BagUiPackets.namePhysicalBag(replacement,bagId,
                BagExtrasData.forServer(source.getServer()).bagName(bagId));
        if (!owner.getInventory().add(replacement)) {
            owner.drop(replacement, false);
        }

        AdventurersBagMod.LOGGER.warn(
                "Administrator {} recovered bag {} for owner {}. Recovery generation is now {}.",
                source.getTextName(), bagId, recovered.getOwnerId(), recovered.getRecoveryGeneration());
        source.sendSuccess(() -> Component.literal(
                "Recovered bag " + bagId + " for " + owner.getGameProfile().getName()
                        + ". Its existing pocket dimension remains "
                        + (recovered.getDimensionId() == null ? "unassigned" : recovered.getDimensionId())
                        + ". Older-generation copies are invalid."), true);
        owner.sendSystemMessage(Component.literal("An administrator recovered your Adventurer's Bag (" + bagId + ")."));
        return 1;
    }

    private static UUID parseBagId(CommandSourceStack source, String rawId) {
        try {
            UUID id = UUID.fromString(rawId);
            if (!id.toString().equals(rawId)) throw new IllegalArgumentException("non-canonical");
            return id;
        } catch (IllegalArgumentException exception) {
            source.sendFailure(Component.literal("Invalid bag UUID. Use the full canonical bag ID."));
            return null;
        }
    }

    private static String formatTimestamp(long timestamp) {
        return timestamp == 0L ? "unknown" : java.time.Instant.ofEpochMilli(timestamp).toString();
    }

}
