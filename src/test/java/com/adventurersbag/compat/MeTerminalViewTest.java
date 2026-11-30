package com.adventurersbag.compat;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class MeTerminalViewTest {
    @Test void previewPacketPreservesOccupiedSlotsAndDistinctComponents() {
        var first = new ItemStack(Items.GOLD_INGOT);
        var second = new ItemStack(Items.GOLD_INGOT);
        var component = net.minecraft.core.component.DataComponents.CUSTOM_NAME;
        first.set(component, net.minecraft.network.chat.Component.literal("First variant"));
        second.set(component, net.minecraft.network.chat.Component.literal("Second variant"));
        var previews = new java.util.ArrayList<>(java.util.Collections.nCopies(54, ItemStack.EMPTY));
        previews.set(0, first);
        previews.set(2, second);
        var counts = new java.util.ArrayList<>(java.util.Collections.nCopies(54, 0L));
        counts.set(0, 1L);
        counts.set(2, 4_000_000_000L);
        var buf = new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(),
                net.minecraft.core.RegistryAccess.fromRegistryOfRegistries(net.minecraft.core.registries.BuiltInRegistries.REGISTRY));
        try {
            MePackets.State.CODEC.encode(buf, new MePackets.State(3, "Online", true, counts, previews));
            var decoded = MePackets.State.CODEC.decode(buf);
            assertTrue(ItemStack.isSameItemSameComponents(first, decoded.previews().get(0)));
            assertTrue(decoded.previews().get(1).isEmpty());
            assertTrue(ItemStack.isSameItemSameComponents(second, decoded.previews().get(2)));
            assertEquals(4_000_000_000L, decoded.counts().get(2));
            assertEquals(0, decoded.matchingCount(0, second),
                    "A new scroll row cannot show the previous variant's count");
            assertEquals(4_000_000_000L, decoded.matchingCount(2, second));
        } finally {
            buf.release();
        }
    }

    static final class Network implements MeNetwork {
        List<Entry> entries=List.of();
        public Object identity(){return this;}
        public List<Entry> contents(){return entries;}
        public int insert(ItemStack stack,boolean simulate){return Math.min(3,stack.getCount());}
        public ItemStack extract(ItemStack template,int count){return template.copyWithCount(Math.min(2,count));}
    }
    @Test void repairedItemKeepsItsTerminalSlot() {
        var network = new Network();
        var old = new ItemStack(Items.DIAMOND_SWORD);
        old.setDamageValue(200);
        var repaired = old.copy();
        repaired.setDamageValue(180);
        var other = new ItemStack(Items.IRON_SWORD);
        network.entries = List.of(new MeNetwork.Entry(old, 1), new MeNetwork.Entry(other, 1));
        var view = new MeTerminalView(() -> network);

        view.repaired(old, repaired);
        network.entries = List.of(new MeNetwork.Entry(other, 1), new MeNetwork.Entry(repaired, 1));
        view.refresh();

        assertEquals(180, view.preview(0).getDamageValue());
        assertTrue(view.preview(1).is(Items.IRON_SWORD));
        assertTrue(view.preview(2).isEmpty());
    }

    @Test void unreportedDurabilityChangesKeepDistinctFilteredVariantsInPlace() {
        var network = new Network();
        var name = net.minecraft.core.component.DataComponents.CUSTOM_NAME;
        var amber = new ItemStack(Items.DIAMOND_SWORD);
        amber.set(name, net.minecraft.network.chat.Component.literal("Amber Ring"));
        amber.setDamageValue(110);
        var silver = amber.copy();
        silver.set(name, net.minecraft.network.chat.Component.literal("Silver Ring"));
        silver.setDamageValue(100);
        network.entries = List.of(new MeNetwork.Entry(amber, 1), new MeNetwork.Entry(silver, 1));
        var view = new MeTerminalView(() -> network);
        view.rebuild("ring");

        for (int pulse = 0; pulse < 60; pulse++) {
            amber = amber.copy();
            amber.setDamageValue(amber.getDamageValue() - 1);
            silver = silver.copy();
            silver.setDamageValue(silver.getDamageValue() - 1);
            network.entries = List.of(new MeNetwork.Entry(silver, 1), new MeNetwork.Entry(amber, 1));
            view.refresh();
            assertTrue(ItemStack.isSameItemSameComponents(amber, view.preview(0)));
            assertTrue(ItemStack.isSameItemSameComponents(silver, view.preview(1)));
            assertEquals(54, view.size());
        }
    }

    @Test void repeatedRepairsKeepFilteredResultsInTheirSlots() {
        var network = new Network();
        var ring = new ItemStack(Items.DIAMOND_SWORD);
        ring.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                net.minecraft.network.chat.Component.literal("Amber Ring"));
        ring.setDamageValue(200);
        network.entries = List.of(new MeNetwork.Entry(ring, 1));
        var view = new MeTerminalView(() -> network);
        view.rebuild("ring");

        for (int damage = 198; damage >= 0; damage -= 2) {
            var intermediate = ring.copy();
            intermediate.setDamageValue(damage + 1);
            var repaired = ring.copy();
            repaired.setDamageValue(damage);
            view.repaired(ring, intermediate);
            view.repaired(intermediate, repaired);
            network.entries = List.of(new MeNetwork.Entry(repaired, 1));
            view.refresh();
            assertEquals(damage, view.preview(0).getDamageValue());
            assertEquals(1, view.count(0));
            assertEquals(54, view.size());
            ring = repaired;
        }
    }

    @Test void repairSplitsReuseVacantSlotsAfterAVariantMerges() {
        var network = new Network();
        var damaged = new ItemStack(Items.DIAMOND_SWORD);
        damaged.setDamageValue(100);
        var merged = damaged.copy();
        merged.setDamageValue(90);
        var split = damaged.copy();
        split.setDamageValue(80);
        network.entries = List.of(new MeNetwork.Entry(damaged, 1), new MeNetwork.Entry(merged, 1));
        var view = new MeTerminalView(() -> network);

        view.repaired(damaged, merged);
        network.entries = List.of(new MeNetwork.Entry(merged, 2));
        view.refresh();
        assertTrue(view.preview(0).isEmpty());
        assertEquals(2, view.count(1));

        view.repaired(merged, split);
        network.entries = List.of(new MeNetwork.Entry(merged, 1), new MeNetwork.Entry(split, 1));
        view.refresh();
        assertEquals(80, view.preview(0).getDamageValue());
        assertEquals(90, view.preview(1).getDamageValue());
        assertTrue(view.preview(2).isEmpty());
    }

    @Test void repairPrefersTheLiveSlotOverAnOldEmptySlotForItsResult() {
        var network = new Network();
        var damaged = new ItemStack(Items.DIAMOND_SWORD);
        damaged.setDamageValue(100);
        var repaired = damaged.copy();
        repaired.setDamageValue(90);
        network.entries = List.of(new MeNetwork.Entry(repaired, 1), new MeNetwork.Entry(damaged, 1));
        var view = new MeTerminalView(() -> network);
        network.entries = List.of(new MeNetwork.Entry(damaged, 1));
        view.refresh();
        assertTrue(view.preview(0).isEmpty());

        view.repaired(damaged, repaired);
        network.entries = List.of(new MeNetwork.Entry(repaired, 1));
        view.refresh();
        assertTrue(view.preview(0).isEmpty());
        assertEquals(90, view.preview(1).getDamageValue());
        assertEquals(1, view.count(1));
    }

    @Test void updatesCountsWithoutMovingKeysAndAppendsNewItems(){
        var network=new Network();network.entries=List.of(new MeNetwork.Entry(new ItemStack(Items.DIAMOND),100));
        var view=new MeTerminalView(()->network);
        assertEquals(100,view.count(0));assertEquals(64,view.preview(0).getCount());
        network.entries=List.of(new MeNetwork.Entry(new ItemStack(Items.APPLE),10),new MeNetwork.Entry(new ItemStack(Items.DIAMOND),8));
        view.refresh();assertEquals(Items.DIAMOND,view.preview(0).getItem());assertEquals(8,view.count(0));assertEquals(Items.APPLE,view.preview(1).getItem());
        network.entries=List.of(new MeNetwork.Entry(new ItemStack(Items.APPLE),10));view.refresh();
        assertTrue(view.preview(0).isEmpty());assertEquals(Items.APPLE,view.preview(1).getItem());
    }
    @Test void largeNetworksStillShowNewKeysPastTheFormerDisplayLimit() {
        var network = new Network();
        var initial = new java.util.ArrayList<MeNetwork.Entry>();
        for (int i = 0; i < 16_384; i++) {
            var item = new ItemStack(Items.PAPER);
            item.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                    net.minecraft.network.chat.Component.literal("Entry " + i));
            initial.add(new MeNetwork.Entry(item, 1));
        }
        network.entries = initial;
        var view = new MeTerminalView(() -> network);

        initial.add(new MeNetwork.Entry(new ItemStack(Items.DIAMOND), 20));
        view.refresh();
        assertEquals(20, view.count(16_384));
        assertTrue(view.preview(16_384).is(Items.DIAMOND));
        view.rebuild("diamond");
        assertEquals(20, view.count(0));
    }
    @Test void offlineCannotWithdrawAndRecoveryOfConnectionPopulatesView(){
        var holder=new AtomicReference<MeNetwork>();var view=new MeTerminalView(holder::get);
        assertTrue(view.extract(0,64).isEmpty());
        var network=new Network();network.entries=List.of(new MeNetwork.Entry(new ItemStack(Items.DIAMOND),100));holder.set(network);view.refresh();
        assertEquals(Items.DIAMOND,view.preview(0).getItem());holder.set(null);view.refresh();assertTrue(view.preview(0).isEmpty());assertTrue(view.extract(0,64).isEmpty());
    }
    @Test void searchAndSortAreViewsAndLargeCountsRemainLong(){
        var network=new Network();network.entries=List.of(new MeNetwork.Entry(new ItemStack(Items.DIAMOND),4_000_000_000L),new MeNetwork.Entry(new ItemStack(Items.APPLE),2));
        var view=new MeTerminalView(()->network);view.rebuild("",3);assertEquals(4_000_000_000L,view.count(0));
        view.rebuild("apple",1);assertEquals(Items.APPLE,view.preview(0).getItem());assertEquals(2,network.entries.size());
    }
    @Test void depositsLeavePartialRemainder(){
        var network=new Network();var view=new MeTerminalView(()->network);var source=new ItemStack(Items.DIAMOND,10);
        assertEquals(7,view.deposit(source).getCount());assertEquals(10,source.getCount());
    }
    @Test void firstDepositIntoEmptyNetworkAppearsImmediatelyInARealSlot() {
        var network = new Network();
        var view = new MeTerminalView(() -> network);
        assertTrue(view.preview(0).isEmpty());
        var cursor = new ItemStack(Items.SHULKER_SHELL, 48);
        assertEquals(45, view.deposit(cursor).getCount());
        assertEquals(Items.SHULKER_SHELL, view.preview(0).getItem());
        assertEquals(3, view.count(0));
        assertEquals(48, cursor.getCount());
        view.deposit(new ItemStack(Items.DIAMOND, 2));
        assertEquals(Items.SHULKER_SHELL, view.preview(0).getItem());
        assertEquals(Items.DIAMOND, view.preview(1).getItem());
        assertEquals(2, view.count(1));
    }

    @Test void offlineDepositLeavesCursorUntouched() {
        var view = new MeTerminalView(() -> null);
        var cursor = new ItemStack(Items.DIAMOND, 48);
        assertEquals(48, view.deposit(cursor).getCount());
        assertEquals(48, cursor.getCount());
        assertTrue(view.preview(0).isEmpty());
    }

    @Test void emptyNetworkPageAcceptsDepositsInBlankSlotsAndShowsTheNewKey() {
        var network = new Network();
        var view = new MeTerminalView(() -> network);
        var db = new com.adventurersbag.data.BagWorldData();
        var id = java.util.UUID.randomUUID();
        db.registerBag(new com.adventurersbag.data.BagRecord(id, java.util.UUID.randomUUID(), null,
                new com.adventurersbag.inventory.LogicalInventory(false)));
        var page = new com.adventurersbag.menu.ReadOnlyBagPage(db, id, java.util.UUID.randomUUID(), 0);
        page.setNetworkMode(view);
        var item = new ItemStack(Items.SHULKER_SHELL, 48);
        assertTrue(page.canPlaceItem(0, item));
        assertTrue(page.canPlaceItem(53, item));
        assertFalse(page.canPlaceItem(54, item));
        view.deposit(item);
        page.refreshFromDatabase();
        assertEquals(Items.SHULKER_SHELL, page.getItem(0).getItem());
        assertEquals(3, page.getItem(0).getCount());
    }

}
