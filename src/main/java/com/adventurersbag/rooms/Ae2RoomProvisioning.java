package com.adventurersbag.rooms;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import java.util.*;
import java.util.function.Predicate;

/** Starter cells are supplied once, on a detached template, never on world load. */
public final class Ae2RoomProvisioning {
    private Ae2RoomProvisioning() {}

    private static final ResourceLocation BUILTIN = ResourceLocation.parse("adventurersbag:rooms/full/ae2");
    private static final ResourceLocation LODGE = ResourceLocation.parse("adventurers_lodge_me:rooms/me_vault");
    private static final List<String> LODGE_CELLS = List.of(
            "megacells:item_storage_cell_256m", "megacells:fluid_storage_cell_256m",
            "megacells:chemical_storage_cell_256m", "appflux:fe_256m_cell",
            "megacells:radioactive_chemical_cell", "enderdrives:tape_disk");
    private static final List<String> INFINITY_CELLS = List.of(
            "extendedae:infinity_water_cell", "extendedae:infinity_cobblestone_cell");

    public static boolean appliesTo(ResourceLocation structure) {
        return BUILTIN.equals(structure) || LODGE.equals(structure);
    }

    public static List<String> cells(Predicate<String> registered) {
        List<String> result = new ArrayList<>();
        for (String type : List.of("item", "fluid")) {
            String mega = "megacells:" + type + "_storage_cell_256m";
            result.add(registered.test(mega) ? mega : "ae2:" + type + "_storage_cell_256k");
        }
        if (registered.test("enderdrives:tape_disk")) result.add("enderdrives:tape_disk");
        List<String> chemicals = new ArrayList<>();
        for (String tier : List.of("256m", "64m", "16m", "4m", "1m"))
            chemicals.add("megacells:chemical_storage_cell_" + tier);
        for (String tier : List.of("256k", "64k", "16k", "4k", "1k"))
            chemicals.add("appmek:chemical_storage_cell_" + tier);
        chemicals.stream().filter(registered).findFirst().ifPresent(result::add);
        List<String> flux = new ArrayList<>();
        for (String tier : List.of("256m", "64m", "16m", "4m", "1m", "256k", "64k", "16k", "4k", "1k"))
            flux.add("appflux:fe_" + tier + "_cell");
        flux.stream().filter(registered).findFirst().ifPresent(result::add);
        return List.copyOf(result);
    }

    public static StructureTemplate prepare(ServerLevel level, StructureTemplate source, ResourceLocation structure) {
        CompoundTag root = source.save(new CompoundTag());
        if (LODGE.equals(structure)) {
            populate(root, freshStacks(level, LODGE_CELLS), "ae2:drive");
            populate(root, freshStacks(level, INFINITY_CELLS), "extendedae:ex_drive");
        } else {
            populate(root, freshStacks(level, cells(name -> BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(name)))));
        }
        StructureTemplate copy = new StructureTemplate();
        copy.load(level.registryAccess().lookupOrThrow(Registries.BLOCK), root);
        return copy;
    }

    private static List<CompoundTag> freshStacks(ServerLevel level, List<String> ids) {
        List<CompoundTag> stacks = new ArrayList<>();
        for (String id : ids) {
            // Fresh stacks: never copy a tape's identity or another cell's stored contents.
            var item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(id))
                    .orElseThrow(() -> new IllegalArgumentException("Missing AE2 room cell: " + id));
            var stack = new ItemStack(item);
            stacks.add((CompoundTag) stack.save(level.registryAccess()));
        }
        return stacks;
    }

    static void populate(CompoundTag root, List<CompoundTag> stacks) {
        populate(root, stacks, "ae2:drive");
    }

    static void populate(CompoundTag root, List<CompoundTag> stacks, String driveId) {
        var palette = root.getList("palette", Tag.TAG_COMPOUND);
        int next = 0;
        for (var value : root.getList("blocks", Tag.TAG_COMPOUND)) {
            var block = (CompoundTag) value;
            if (!palette.getCompound(block.getInt("state")).getString("Name").equals(driveId)) continue;
            var nbt = block.getCompound("nbt");
            // AE2 DriveBlockEntity reads the per-slot itemN compounds under inv.
            var inventory = new CompoundTag();
            for (int slot = 0; slot < 10 && next < stacks.size(); slot++) {
                inventory.put("item" + slot, stacks.get(next++).copy());
            }
            nbt.put("inv", inventory);
            block.put("nbt", nbt);
        }
        if (next != stacks.size()) throw new IllegalArgumentException("AE2 room has insufficient drive slots");
    }
}
