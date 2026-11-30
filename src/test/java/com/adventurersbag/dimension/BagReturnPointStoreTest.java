package com.adventurersbag.dimension;

import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BagReturnPointStoreTest {
    private static BagReturnPointStore.Point point(String dimension){
        return new BagReturnPointStore.Point(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(dimension)),new Vec3(6900.994,90,4428.844),-82.2f,7.5f);
    }
    @Test void nestedBagsUnwindToTheMansionWithNoCycle(){
        var outside=point("minecraft:overworld");var a=point("adventurersbag:bag_a");var b=point("adventurersbag:bag_b");
        var history=BagReturnPointStore.entryHistory(java.util.List.of(),outside,a.dimension(),false);
        history=BagReturnPointStore.entryHistory(history,a,b.dimension(),true);
        assertEquals(java.util.List.of(outside,a),history);
        history=BagReturnPointStore.decodeStack(BagReturnPointStore.encodeStack(history));
        var leavingB=BagReturnPointStore.normalized(history,b.dimension());assertEquals(a,leavingB.getLast());
        history=leavingB.subList(0,leavingB.size()-1);
        var leavingA=BagReturnPointStore.normalized(history,a.dimension());assertEquals(outside,leavingA.getLast());
        assertEquals(new Vec3(6900.994,90,4428.844),leavingA.getLast().position());
    }
    @Test void enteringAnAncestorBagUnwindsInsteadOfPushingAnotherVisit(){
        var outside=point("minecraft:overworld");var a=point("adventurersbag:bag_a");var b=point("adventurersbag:bag_b");
        var history=BagReturnPointStore.entryHistory(java.util.List.of(outside,a),b,a.dimension(),true);
        assertEquals(java.util.List.of(outside),history);
        assertEquals(outside,BagReturnPointStore.normalized(history,a.dimension()).getLast());
    }
    @Test void alreadyLoopedSavedHistoryIsRepairedWithoutDiscardingTheOutsidePoint(){
        var outside=point("minecraft:overworld");var a=point("adventurersbag:bag_a");var b=point("adventurersbag:bag_b");
        var saved=BagReturnPointStore.decodeStack(BagReturnPointStore.encodeStack(java.util.List.of(outside,b,a,b)));
        assertEquals(java.util.List.of(outside,b),BagReturnPointStore.normalized(saved,a.dimension()));
        assertEquals(java.util.List.of(outside),BagReturnPointStore.normalized(saved,b.dimension()));
        assertEquals(4,saved.size()); // Planning a return does not mutate persisted history before teleport success.
    }
    @Test void enteringFromOutsideResetsStaleHistoryToTheNewActualOrigin(){
        var outside=point("minecraft:overworld");var a=point("adventurersbag:bag_a");
        assertEquals(java.util.List.of(outside),BagReturnPointStore.entryHistory(java.util.List.of(a),outside,a.dimension(),false));
    }
    @Test
    void returnsOriginalCoordinatesAfterNbtRoundTrip() {
        var source = new BagReturnPointStore.Point(Level.OVERWORLD,
                new Vec3(12.5, 72.0, -34.5), 115.0f, -13.0f);
        var restored = BagReturnPointStore.decode(BagReturnPointStore.encode(source));
        assertNotNull(restored);
        assertEquals(source, restored);
    }

    @Test
    void preservesSubmergedEntryAcrossSerializationAndRestart() {
        var submerged = new BagReturnPointStore.Point(Level.OVERWORLD,
                new Vec3(123.5, 55.3, -20.5), 42.0f, 11.0f, true);
        var restored = BagReturnPointStore.decode(BagReturnPointStore.encode(submerged));
        assertEquals(submerged, restored);
        assertTrue(restored.submerged());
    }

    @Test
    void olderReturnRecordsDefaultToDryWithoutLosingTheirLocation() {
        var point = new BagReturnPointStore.Point(Level.OVERWORLD,
                new Vec3(10.5, 68, 10.5), 0, 0);
        CompoundTag old = BagReturnPointStore.encode(point);
        old.remove("Submerged");
        var restored = BagReturnPointStore.decode(old);
        assertNotNull(restored);
        assertEquals(point.position(), restored.position());
        assertFalse(restored.submerged());
    }

    @Test
    void supportsOtherNonBagDimensions() {
        var custom = ResourceKey.create(Registries.DIMENSION,
                ResourceLocation.fromNamespaceAndPath("minecraft", "the_nether"));
        var restored = BagReturnPointStore.decode(BagReturnPointStore.encode(
                new BagReturnPointStore.Point(custom, new Vec3(1.0, 65.0, 2.0), 0, 0)));
        assertNotNull(restored);
        assertEquals(custom, restored.dimension());
    }

    @Test
    void nestedBagReturnsStayInLastInFirstOutOrder() {
        var outside = new BagReturnPointStore.Point(Level.OVERWORLD,
                new Vec3(5000.5, 80, 1500.5), 90, 0);
        var bagA = new BagReturnPointStore.Point(
                ResourceKey.create(Registries.DIMENSION,
                        ResourceLocation.fromNamespaceAndPath("adventurersbag", "bag_a")),
                new Vec3(2.5, 65, 3.5), 12, -4);
        var bagB = new BagReturnPointStore.Point(
                ResourceKey.create(Registries.DIMENSION,
                        ResourceLocation.fromNamespaceAndPath("adventurersbag", "bag_b")),
                new Vec3(7.5, 65, 2.5), 32, 1);
        var all = java.util.List.of(outside, bagA, bagB);
        var decoded = BagReturnPointStore.decodeStack(BagReturnPointStore.encodeStack(all));
        assertEquals(all, decoded);
        assertEquals(bagB, decoded.get(decoded.size() - 1));
        assertEquals(bagA, decoded.get(decoded.size() - 2));
        assertEquals(outside, decoded.get(0));
    }

    @Test
    void rejectsCorruptedHistoryInsteadOfReturningToWrongDimension() {
        var outside = new BagReturnPointStore.Point(Level.OVERWORLD,
                new Vec3(5000, 70, 900), 0, 0);
        var tag = BagReturnPointStore.encodeStack(java.util.List.of(outside));
        tag.getList("Entries", net.minecraft.nbt.Tag.TAG_COMPOUND)
                .getCompound(0).putDouble("X", Double.NaN);
        assertTrue(BagReturnPointStore.decodeStack(tag).isEmpty());
    }

    @Test
    void emptyHistoryDoesNotInventWorldSpawnAsReturnPoint() {
        assertTrue(BagReturnPointStore.decodeStack(
                BagReturnPointStore.encodeStack(java.util.List.of())).isEmpty());
    }

    @Test
    void rejectsMissingOrCorruptData() {
        assertNull(BagReturnPointStore.decode(new CompoundTag()));
        var original = BagReturnPointStore.encode(new BagReturnPointStore.Point(Level.OVERWORLD,
                new Vec3(1, 65, 2), 0, 0));
        original.putDouble("X", Double.NaN);
        assertNull(BagReturnPointStore.decode(original));
    }
}
