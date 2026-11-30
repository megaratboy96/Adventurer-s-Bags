package com.adventurersbag.compat;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import java.util.*;

/** Stable key identities for the life of a view; never reorders under a click. */
public final class MeTerminalView {
    private final java.util.function.Supplier<MeNetwork> provider;
    private List<MeNetwork.Entry> entries=List.of();
    private final Map<MeItemKey, MeItemKey> repairs = new LinkedHashMap<>();
    public void repaired(ItemStack before, ItemStack after) {
        repairs.put(new MeItemKey(before), new MeItemKey(after));
    }
    private String search="";
    private String searchText="";
    private int sort=1;
    public MeTerminalView(ServerPlayer player,UUID bag){this(()->MeService.linkedNetwork(player,bag));}
    MeTerminalView(java.util.function.Supplier<MeNetwork> provider){this.provider=provider;rebuild("");}
    public String search() { return searchText; }
    public int size(){return Math.max(54,entries.size()+1);}
    public void rebuild(String search){rebuild(search,sort);}
    public void rebuild(String search,int sort){
        repairs.clear();
        this.sort=sort;
        searchText = search;
        this.search=search.toLowerCase(Locale.ROOT);
        var network=provider.get();
        if(network==null){entries=List.of();return;}
        Comparator<MeNetwork.Entry> name=Comparator.comparing(e->e.item().getHoverName().getString().toLowerCase(Locale.ROOT));
        Comparator<MeNetwork.Entry> order=sort==3?Comparator.comparingLong(MeNetwork.Entry::count).reversed().thenComparing(name)
            :sort==2?Comparator.comparing((MeNetwork.Entry e)->net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(e.item().getItem()).getNamespace()).thenComparing(name):name;
        entries=new ArrayList<>(network.contents().stream().filter(e->matches(e.item())).sorted(order).toList());
    }
    private boolean matches(ItemStack stack){return search.isEmpty()||stack.getHoverName().getString().toLowerCase(Locale.ROOT).contains(search)
        ||net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().contains(search);}
    public void refresh(){
        var network=provider.get();
        Map<MeItemKey,MeNetwork.Entry> current=new LinkedHashMap<>();
        if(network!=null)for(var entry:network.contents())current.put(new MeItemKey(entry.item()),entry);
        List<MeNetwork.Entry> next = new ArrayList<>(entries.size());
        // Claim surviving exact variants before following repairs. This also handles a repair
        // that merged into an already visible stack without shifting that stack's slot.
        for (var old : entries) {
            var latest = old.count() > 0 ? current.remove(new MeItemKey(old.item())) : null;
            next.add(latest == null ? new MeNetwork.Entry(old.item(), 0) : latest);
        }
        if (!repairs.isEmpty()) {
            for (int slot = 0; slot < next.size(); slot++) {
                var old = next.get(slot);
                if (old.count() > 0 || entries.get(slot).count() == 0) continue;
                var key = new MeItemKey(old.item());
                for (int step = 0; step < repairs.size(); step++) {
                    key = repairs.get(key);
                    if (key == null) break;
                    var latest = current.get(key);
                    if (latest != null && matches(latest.item())) {
                        next.set(slot, current.remove(key));
                        break;
                    }
                }
            }
        }
        matchUnreportedRepairs(current, next);
        // A previously empty variant slot is only reclaimed after active repairs have kept their positions.
        for (int slot = 0; slot < next.size(); slot++) {
            var entry = next.get(slot);
            if (entry.count() > 0) continue;
            var latest = current.remove(new MeItemKey(entry.item()));
            if (latest != null) next.set(slot, latest);
        }
        if (!repairs.isEmpty()) {
            // If one repaired item split off a stack, reuse a vacant slot for the
            // same item and components whenever possible instead of growing blank rows.
            var vacant = new HashMap<MeItemKey, ArrayDeque<Integer>>();
            for (int slot = 0; slot < next.size(); slot++) {
                var entry = next.get(slot);
                if (entry.count() == 0 && entry.item().isDamageableItem()) {
                    vacant.computeIfAbsent(withoutDamage(entry.item()), ignored -> new ArrayDeque<>()).add(slot);
                }
            }
            for (var target : new LinkedHashSet<>(repairs.values())) {
                var latest = current.get(target);
                if (latest == null || !matches(latest.item())) continue;
                var slots = vacant.get(withoutDamage(latest.item()));
                if (slots != null && !slots.isEmpty()) next.set(slots.removeFirst(), current.remove(target));
            }
            repairs.clear();
        }
        // New keys append; existing slot identities never move during periodic updates.
        for(var entry:current.values())if(matches(entry.item()))next.add(entry);
        entries=next;
    }

    private void matchUnreportedRepairs(Map<MeItemKey, MeNetwork.Entry> current, List<MeNetwork.Entry> next) {
        var missing = new HashMap<MeItemKey, List<Integer>>();
        for (int slot = 0; slot < next.size(); slot++) {
            var old = entries.get(slot);
            if (next.get(slot).count() == 0 && old.count() > 0 && old.item().isDamaged())
                missing.computeIfAbsent(withoutDamage(old.item()), ignored -> new ArrayList<>()).add(slot);
        }
        if (missing.isEmpty()) return;
        var replacements = new HashMap<MeItemKey, NavigableMap<Integer, MeItemKey>>();
        for (var entry : current.entrySet()) {
            var stack = entry.getValue().item();
            if (!stack.isDamageableItem() || !matches(stack)) continue;
            var family = withoutDamage(stack);
            if (missing.containsKey(family)) {
                replacements.computeIfAbsent(family, ignored -> new TreeMap<>())
                        .put(stack.getDamageValue(), entry.getKey());
            }
        }
        missing.forEach((family, slots) -> {
            var candidates = replacements.get(family);
            if (candidates == null) return;
            // Match less-worn sources first, so a heavily worn variant cannot steal a closer replacement.
            slots.sort(Comparator.comparingInt(slot -> entries.get(slot).item().getDamageValue()));
            for (int slot : slots) {
                int damage = entries.get(slot).item().getDamageValue();
                var candidate = candidates.lowerEntry(damage);
                if (candidate == null) continue;
                candidates.remove(candidate.getKey());
                next.set(slot, current.remove(candidate.getValue()));
            }
        });
    }
    private static MeItemKey withoutDamage(ItemStack stack) {
        var normalized = stack.copy();
        normalized.setDamageValue(0);
        return new MeItemKey(normalized);
    }

    public boolean contains(ItemStack stack) {
        return entries.stream().anyMatch(entry -> entry.count() > 0
                && ItemStack.isSameItemSameComponents(entry.item(), stack));
    }
    public long count(int slot){return slot<0||slot>=entries.size()?0:entries.get(slot).count();}
    public ItemStack preview(int slot) {
        long quantity = count(slot);
        if (quantity <= 0) return ItemStack.EMPTY;
        ItemStack item = entries.get(slot).item();
        return item.copyWithCount((int) Math.min(quantity, Math.max(1, item.getMaxStackSize())));
    }
    public ItemStack extract(int slot,int amount){
        var network=provider.get();
        if(network==null||count(slot)<=0)return ItemStack.EMPTY;
        var old=entries.get(slot);var result=network.extract(old.item(),amount);
        if(!result.isEmpty())entries.set(slot,new MeNetwork.Entry(old.item(),Math.max(0,old.count()-result.getCount())));
        return result;
    }
    public ItemStack deposit(ItemStack offered){
        var network=provider.get();
        var remainder=offered.copy();
        if(network==null || offered.isEmpty() || offered.getItem() instanceof com.adventurersbag.item.BagItem) return remainder;
        int accepted=Math.clamp(network.insert(offered.copy(),false),0,offered.getCount());
        remainder.shrink(accepted);
        if(accepted>0){
            int matchingSlot = -1;
            for(int i=0;i<entries.size();i++){
                var old=entries.get(i);
                if(ItemStack.isSameItemSameComponents(old.item(),offered)){
                    if (matchingSlot < 0 || old.count() > 0) matchingSlot = i;
                    if (old.count() > 0) break;
                }
            }
            if (matchingSlot >= 0) {
                var old = entries.get(matchingSlot);
                long count = old.count() > Long.MAX_VALUE - accepted ? Long.MAX_VALUE : old.count() + accepted;
                entries.set(matchingSlot, new MeNetwork.Entry(old.item(), count));
            } else if(matches(offered)) {
                // An empty network still has deposit slots. Show new item keys
                // immediately without moving existing keys under the cursor.
                entries=new ArrayList<>(entries);
                entries.add(new MeNetwork.Entry(offered.copyWithCount(1),accepted));
            }
        }
        return remainder;
    }
}
