package com.adventurersbag.dimension;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.util.HashMap;
import java.util.Map;

final class MekanismRoomPlacement {
    private static final String BOUNDING = "mekanism:bounding_block";
    private static final String MINER = "mekanism:digital_miner";
    private static final String WIND = "mekanismgenerators:wind_generator";
    private static final String SOLAR = "mekanismgenerators:advanced_solar_generator";

    private MekanismRoomPlacement() {}

    static StructureTemplate prepare(ServerLevel level, StructureTemplate source, BlockPos origin) {
        if (!BagFullRoomTemplates.isModLoaded("mekanism")) return source;
        var structure = source.save(new CompoundTag());
        if (relink(structure, origin) == 0) return source;
        var copy = new StructureTemplate();
        copy.load(level.registryAccess().lookupOrThrow(Registries.BLOCK), structure);
        return copy;
    }

    /**
     * Mekanism bounding blocks store the machine's absolute coordinates in "main".
     * StructureTemplate moves the block itself without translating this NBT field.
     * Resolve the machine from its local footprint because copied templates can
     * contain several different source origins, or even links to other proxies.
     */
    static int relink(CompoundTag structure, BlockPos origin) {
        var blocks = structure.getList("blocks", Tag.TAG_COMPOUND);
        Map<BlockPos, String> machines = new HashMap<>();
        Map<BlockPos, CompoundTag> proxies = new HashMap<>();
        for (int i = 0; i < blocks.size(); i++) {
            var block = blocks.getCompound(i);
            var nbt = block.getCompound("nbt");
            String id = nbt.getString("id");
            if (!id.equals(BOUNDING) && !id.equals(MINER) && !id.equals(WIND) && !id.equals(SOLAR)) continue;
            var pos = block.getList("pos", Tag.TAG_INT);
            if (pos.size() != 3) continue;
            var local = new BlockPos(pos.getInt(0), pos.getInt(1), pos.getInt(2));
            if (id.equals(BOUNDING)) proxies.put(local, nbt);
            else machines.put(local, id);
        }
        int changed = 0;
        for (var proxy : proxies.entrySet()) {
            var owner = findMachine(proxy.getKey(), machines);
            if (owner == null) continue;
            proxy.getValue().put("main", NbtUtils.writeBlockPos(origin.offset(owner)));
            changed++;
        }
        return changed;
    }

    private static BlockPos findMachine(BlockPos proxy, Map<BlockPos, String> machines) {
        BlockPos found = null;
        for (int y = 0; y <= 4; y++) for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
            var candidate = proxy.offset(x, -y, z);
            String type = machines.get(candidate);
            boolean matches = (WIND.equals(type) && x == 0 && z == 0 && y >= 1)
                    || (MINER.equals(type) && y <= 1)
                    || (SOLAR.equals(type) && y >= 1 && y <= 2);
            if (!matches) continue;
            if (found != null) return null;
            found = candidate;
        }
        return found;
    }
}
