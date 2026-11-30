package com.adventurersbag.dimension;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Set;

public final class StarterRoomPreview {
    private static final int CHEST = 1, INTERFACE = 2;
    private static final Set<String> INTERFACES = Set.of("ae2:interface", "megacells:mega_interface",
            "extendedae:ex_interface", "extendedae:oversize_interface");
    private static final Set<String> INTERFACE_PARTS = Set.of("ae2:cable_interface",
            "megacells:cable_mega_interface", "extendedae:ex_interface_part", "extendedae:oversize_interface_part");

    private StarterRoomPreview() {}

    public static int inspect(CompoundTag template, int floor) {
        var size = template.getList("size", Tag.TAG_INT);
        if (size.size() != 3 || size.getInt(0) != 16 || size.getInt(2) != 16
                || floor < 0 || floor >= size.getInt(1) || size.getInt(1) > 64) return 0;
        var palette = template.getList("palette", Tag.TAG_COMPOUND);
        var blocks = template.getList("blocks", Tag.TAG_COMPOUND);
        var states = new BlockState[palette.size()];
        var layers = new BlockState[3][16][16];
        int flags = 0;
        for (int i = 0; i < blocks.size(); i++) {
            var block = blocks.getCompound(i);
            int state = block.getInt("state");
            if (state < 0 || state >= states.length) continue;
            if (states[state] == null)
                states[state] = NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), palette.getCompound(state));
            var type = states[state];
            if (type.is(Blocks.CHEST) || type.is(Blocks.TRAPPED_CHEST)) flags |= CHEST;
            String id = BuiltInRegistries.BLOCK.getKey(type.getBlock()).toString();
            if (INTERFACES.contains(id) || (id.equals("ae2:cable_bus") && interfacePart(block.getCompound("nbt"))))
                flags |= INTERFACE;
            var pos = block.getList("pos", Tag.TAG_INT);
            if (pos.size() != 3) continue;
            int x = pos.getInt(0), y = pos.getInt(1) - floor, z = pos.getInt(2);
            if (x >= 0 && x < 16 && z >= 0 && z < 16 && y >= 0 && y < 3)
                layers[y][x][z] = type;
        }
        int nearest = Integer.MAX_VALUE;
        int arrival = 0;
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            var support = layers[0][x][z];
            if (support == null || support.is(Blocks.MAGMA_BLOCK) || support.is(Blocks.CACTUS)
                    || !support.isFaceSturdy(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, Direction.UP)) continue;
            var feet = layers[1][x][z];
            var head = layers[2][x][z];
            if (passable(feet) && passable(head)) {
                if (z == 0) flags |= 4;
                if (x == 15) flags |= 8;
                if (z == 15) flags |= 16;
                if (x == 0) flags |= 32;
            }
            if (x < 2 || x > 13 || z < 2 || z > 13 || !air(feet) || !air(head)) continue;
            int distance = Math.abs(x - 7) + Math.abs(z - 7);
            if (distance < nearest) {
                nearest = distance;
                arrival = 1 + x + 16 * z;
            }
        }
        return flags | (arrival << 6);
    }

    public static String missingBlock(CompoundTag template) {
        var palette = template.getList("palette", Tag.TAG_COMPOUND);
        for (int i = 0; i < palette.size(); i++) {
            String name = palette.getCompound(i).getString("Name");
            var id = ResourceLocation.tryParse(name);
            if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) return name;
        }
        return null;
    }

    public static boolean hasChest(int details) { return (details & CHEST) != 0; }
    public static boolean hasInterface(int details) { return (details & INTERFACE) != 0; }

    public static BlockPos arrival(int details) {
        int cell = (details >> 6) - 1;
        return cell < 0 ? null : new BlockPos(cell % 16, BagInterior.ARRIVAL_Y, cell / 16);
    }

    public static String entrances(int details) {
        String edges = ((details & 4) != 0 ? " N" : "") + ((details & 8) != 0 ? " E" : "")
                + ((details & 16) != 0 ? " S" : "") + ((details & 32) != 0 ? " W" : "");
        return edges.isEmpty() ? "none found" : edges.trim();
    }

    private static boolean air(BlockState state) {
        return state == null || state.isAir() || state.is(Blocks.STRUCTURE_VOID);
    }

    private static boolean passable(BlockState state) {
        return air(state) || state.getBlock() instanceof DoorBlock;
    }

    private static boolean interfacePart(Tag tag) {
        if (tag instanceof CompoundTag compound) {
            if (INTERFACE_PARTS.contains(compound.getString("id"))) return true;
            for (String key : compound.getAllKeys()) {
                if (key.equals("Items") || key.equals("inventory")) continue;
                if (interfacePart(compound.get(key))) return true;
            }
        }
        return false;
    }
}
