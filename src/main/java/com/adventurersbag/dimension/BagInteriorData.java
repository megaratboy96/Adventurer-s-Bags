package com.adventurersbag.dimension;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Per-dimension one-time interior-generation marker. This is intentionally
 * distinct from the bag database and arrival anchor: rooms must never be
 * regenerated over a player's changes after a restart.
 */
public final class BagInteriorData extends SavedData {
    public static final String STORAGE_ID = "adventurers_bag_interior";
    public static final Factory<BagInteriorData> FACTORY =
            new Factory<>(BagInteriorData::new, BagInteriorData::load);

    public record Choice(String kind, ResourceLocation structure, int bottomY, int chunkX, int chunkZ, int climate, ResourceLocation biome) {
        public Choice(String kind, ResourceLocation structure, int bottomY, int chunkX, int chunkZ, int climate) {
            this(kind, structure, bottomY, chunkX, chunkZ, climate, null);
        }

        public Choice(String kind, ResourceLocation structure, int bottomY, int chunkX, int chunkZ) {
            this(kind, structure, bottomY, chunkX, chunkZ, 0, null);
        }
    }

    // Saved purchases from before free placement used this fixed room order.

    private boolean initialized;
    private boolean setup;
    private final List<Choice> choices = new ArrayList<>();
    private int placed;
    private int showcaseOrigin = -1;

    public static BagInteriorData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, STORAGE_ID);
    }

    public boolean purchasedBag() { return setup; }
    public boolean setupPending() { return setup && !initialized; }
    public List<Choice> choices() { return List.copyOf(choices); }
    public int placed() { return placed; }

    public Choice choiceAt(int x, int z) {
        for (var choice : choices)
            if (choice.chunkX() == x && choice.chunkZ() == z) return choice;
        return null;
    }

    public void beginSetup() {
        setup = true;
        setDirty();
    }

    public void choose(Choice choice) {
        choices.add(choice);
        setDirty();
    }

    public void undoChoice() {
        if (placed == 0 && !choices.isEmpty()) {
            choices.removeLast();
            setDirty();
        }
    }

    public void roomPlaced() {
        placed++;
        setDirty();
    }

    int showcaseOrigin() { return showcaseOrigin; }

    void markShowcase(int origin) {
        showcaseOrigin = origin;
        markInitialized();
        setDirty();
    }

    public boolean isInitialized() {
        return initialized;
    }

    public void markInitialized() {
        if (initialized) return;
        initialized = true;
        setDirty();
    }

    public static BagInteriorData load(CompoundTag tag, HolderLookup.Provider registries) {
        if (!tag.contains("DataVersion", Tag.TAG_INT) || tag.getInt("DataVersion") != 1
                || !tag.contains("Initialized", Tag.TAG_BYTE)) {
            throw new IllegalStateException("Invalid Adventurer's Bag interior data; refusing to regenerate rooms");
        }
        BagInteriorData data = new BagInteriorData();
        data.initialized = tag.getBoolean("Initialized");
        data.setup = tag.getBoolean("Setup");
        if (tag.contains("ShowcaseOrigin", Tag.TAG_INT)) data.showcaseOrigin = tag.getInt("ShowcaseOrigin");
        for (var entry : tag.getList("Choices", Tag.TAG_COMPOUND)) {
            var choice = (CompoundTag) entry;
            var structure = ResourceLocation.tryParse(choice.getString("Structure"));
            if (structure == null || data.choices.size() >= 4)
                throw new IllegalStateException("Invalid starter room choice");
            if (!choice.contains("X", Tag.TAG_INT) || !choice.contains("Z", Tag.TAG_INT))
                throw new IllegalStateException("Missing starter room location");
            int x = choice.getInt("X"), z = choice.getInt("Z");
            if (!BagInterior.isStartingChunk(x, z) || data.choiceAt(x, z) != null)
                throw new IllegalStateException("Invalid starter room location");
            data.choices.add(new Choice(choice.getString("Kind"), structure, choice.getInt("BottomY"), x, z, Math.clamp(choice.getInt("Climate"), 0, 4), choice.contains("Biome") ? ResourceLocation.tryParse(choice.getString("Biome")) : null));
        }
        data.placed = tag.getInt("Placed");
        if (data.placed < 0 || data.placed > data.choices.size())
            throw new IllegalStateException("Invalid starter room placement progress");
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("DataVersion", 1);
        tag.putBoolean("Initialized", initialized);
        if (showcaseOrigin >= 0) tag.putInt("ShowcaseOrigin", showcaseOrigin);
        if (setup) tag.putBoolean("Setup", true);
        if (setup && !choices.isEmpty()) {
            tag.putInt("Placed", placed);
            ListTag list = new ListTag();
            for (var choice : choices) {
                CompoundTag entry = new CompoundTag();
                entry.putString("Kind", choice.kind());
                entry.putString("Structure", choice.structure().toString());
                entry.putInt("BottomY", choice.bottomY());
                entry.putInt("X", choice.chunkX());
                entry.putInt("Z", choice.chunkZ());
                entry.putInt("Climate", choice.climate());
                if (choice.biome() != null) entry.putString("Biome", choice.biome().toString());
                list.add(entry);
            }
            tag.put("Choices", list);
        }
        return tag;
    }
}
