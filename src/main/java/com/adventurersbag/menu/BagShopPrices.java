package com.adventurersbag.menu;

import com.adventurersbag.config.BagConfigFiles;
import com.adventurersbag.rooms.pack.RoomPackConfig;
import com.adventurersbag.rooms.pack.RoomPacks;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class BagShopPrices {
    private enum Currency {
        NETHER_STAR("minecraft:nether_star", "Nether Star", "Nether Stars"),
        SHULKER_SHELL("minecraft:shulker_shell", "Shulker Shell", "Shulker Shells"),
        EMERALD("minecraft:emerald", "Emerald", "Emeralds"),
        AE2_COMPONENT("ae2:cell_component_256k", "256k ME Storage Component", "256k ME Storage Components"),
        DIGITAL_MINER("mekanism:digital_miner", "Digital Miner", "Digital Miners");

        private final ResourceLocation id;
        private final String singular, plural;

        Currency(String id, String singular, String plural) {
            this.id = ResourceLocation.parse(id);
            this.singular = singular;
            this.plural = plural;
        }


    }

    public record Price(ResourceLocation itemId,int count) {
        private Price(Currency currency,int count){this(currency.id,count);}
        public Price {
            if(count<0)throw new IllegalArgumentException("Price count cannot be negative");
        }
        private boolean matches(ItemStack stack){return !stack.isEmpty()&&itemId.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));}
        public ItemStack icon(){return BuiltInRegistries.ITEM.getOptional(itemId).map(ItemStack::new).orElse(ItemStack.EMPTY);}
        public int available(Player player){return player.getInventory().items.stream().filter(this::matches).mapToInt(ItemStack::getCount).sum();}
        public String balance(Player player){int available=available(player),missing=count-available;return missing>0?"Need "+missing+" more · "+available+" available":available+" available";}
        private String itemName(int quantity){
            for(var currency:Currency.values())if(currency.id.equals(itemId))return quantity==1?currency.singular:currency.plural;
            var icon=icon();return icon.isEmpty()?itemId.toString():icon.getHoverName().getString();
        }
        public String missing(Player player){int shortage=count-available(player);return shortage<=0?"":"Need "+shortage+" more "+itemName(shortage);}
        public String label(){return count==0?"Included":count+" "+itemName(count);}
    }

    public static final Price BAG = new Price(Currency.NETHER_STAR, 1);
    public static final List<Price> EXPANDED_STORAGE = List.of(BAG, new Price(Currency.SHULKER_SHELL, 8));
    private BagShopPrices() {}

    public static Price bagPrice() { return BagConfigFiles.bagPrice(); }

    public static List<Price> expandedStoragePrices() { return BagConfigFiles.expandedStoragePrices(); }

    public static int secondLootChestChance() { return BagConfigFiles.secondLootChestChance(); }

    public static Price room(String template) {
        boolean loaded = BagConfigFiles.SPEC.isLoaded();
        var currency = resolveRoomCurrency(loaded ? BagConfigFiles.ROOM_CURRENCY.get() : Currency.EMERALD.id.toString());
        return room(template, currency, loaded ? BagConfigFiles.PRICES.get() : List.of());
    }

    static ResourceLocation resolveRoomCurrency(String configured) {
        var id = ResourceLocation.tryParse(configured);
        return id != null && BuiltInRegistries.ITEM.getOptional(id)
                .filter(item -> item != net.minecraft.world.item.Items.AIR).isPresent() ? id : Currency.EMERALD.id;
    }

    static Price room(String template, ResourceLocation standardCurrency, List<? extends String> overrides) {
        String roomId = RoomPacks.canonical(template);
        for (String rule : overrides) {
            var override = RoomPackConfig.parsePriceOverride(rule);
            if (override == null || !override.room().toString().equals(roomId)) continue;
            if (BuiltInRegistries.ITEM.containsKey(override.item()))
                return new Price(override.item(), override.count());
            break;
        }
        var pack = RoomPacks.get(template);
        ResourceLocation currency = pack != null ? pack.priceItem() : switch (template) {
            case "ae2" -> Currency.AE2_COMPONENT.id;
            case "mekanism_ore_processing" -> Currency.DIGITAL_MINER.id;
            default -> Currency.EMERALD.id;
        };
        return new Price(currency.equals(Currency.EMERALD.id) ? standardCurrency : currency,
                pack == null ? BagConfigFiles.builtInRoomCount(template) : pack.priceCount());
    }

    public static boolean canPayAtShop(Player player, List<Price> prices) {
        return player.isCreative() || canPay(player, prices);
    }

    public static void payAtShop(Player player, List<Price> prices) {
        if (!player.isCreative()) pay(player, prices);
    }

    public static boolean canPay(Player player, List<Price> prices) {
        var remaining = totals(prices);
        for (var stack : player.getInventory().items) {
            for (var currency : remaining.keySet()) {
                if (new Price(currency,0).matches(stack)) remaining.merge(currency, -stack.getCount(), Integer::sum);
            }
        }
        return remaining.values().stream().allMatch(count -> count <= 0);
    }

    public static final String PURCHASE_UNSUCCESSFUL = "Purchase unsuccessful";

    public static String insufficientFunds(Player player, List<Price> prices) {
        var missing = new java.util.ArrayList<String>();
        totals(prices).forEach((currency, required) -> {
            int available = new Price(currency, required).available(player);
            if (available < required)
                missing.add(new Price(currency, required).label() + " required, " + available + " available");
        });
        return PURCHASE_UNSUCCESSFUL + "\nYou don't have enough to make this purchase. "
                + String.join(". ", missing) + ".";
    }

    public static void pay(Player player, List<Price> prices) {
        var remaining = totals(prices);
        for (var stack : player.getInventory().items) {
            for (var currency : remaining.keySet()) {
                int due = remaining.get(currency);
                if (due <= 0 || !new Price(currency,0).matches(stack)) continue;
                int count = Math.min(due, stack.getCount());
                stack.shrink(count);
                remaining.put(currency, due - count);
            }
        }
        player.getInventory().setChanged();
    }

    private static Map<ResourceLocation, Integer> totals(List<Price> prices) {
        Map<ResourceLocation, Integer> totals = new LinkedHashMap<>();
        for (var price : prices) {
            if (price.count() > 0) totals.merge(price.itemId(), price.count(), Integer::sum);
        }
        return totals;
    }
}
