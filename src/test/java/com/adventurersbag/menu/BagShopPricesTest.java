package com.adventurersbag.menu;

import com.adventurersbag.rooms.pack.RoomDefinition;
import com.adventurersbag.rooms.pack.RoomPacks;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BagShopPricesTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void standardRoomCurrencyReplacesEmeraldsAndRetainsPremiumPayments() {
        var coins = ResourceLocation.withDefaultNamespace("gold_nugget");
        var id = ResourceLocation.parse("test:room");
        String definition = """
                {"name":"Example","structure":"test:rooms/example","icon":"minecraft:stone",
                 "price":{"item":"%s","count":5}}
                """;
        var emeraldRoom = RoomDefinition.parse(id,
                JsonParser.parseString(definition.formatted("minecraft:emerald")).getAsJsonObject());
        var diamondRoom = RoomDefinition.parse(id,
                JsonParser.parseString(definition.formatted("minecraft:diamond")).getAsJsonObject());
        try {
            RoomPacks.install(List.of(emeraldRoom), true, List.of());
            assertEquals(new BagShopPrices.Price(coins, 5), BagShopPrices.room("base", coins, List.of()));
            assertEquals(new BagShopPrices.Price(coins, 10), BagShopPrices.room("custom", coins, List.of()));
            assertEquals(new BagShopPrices.Price(coins, 5), BagShopPrices.room(id.toString(), coins, List.of()));
            assertEquals(ResourceLocation.parse("ae2:cell_component_256k"), BagShopPrices.room("ae2", coins, List.of()).itemId());
            assertEquals(ResourceLocation.parse("mekanism:digital_miner"),
                    BagShopPrices.room("mekanism_ore_processing", coins, List.of()).itemId());

            var overrides = List.of(
                    "adventurersbag:base=minecraft:diamond,1",
                    "adventurersbag:custom=minecraft:netherite_ingot,1",
                    "adventurersbag:ice=minecraft:emerald,3",
                    "test:room=minecraft:diamond,2",
                    "test:room=minecraft:netherite_ingot,1");
            var diamond = ResourceLocation.withDefaultNamespace("diamond");
            assertEquals(new BagShopPrices.Price(diamond, 1), BagShopPrices.room("base", coins, overrides));
            assertEquals(new BagShopPrices.Price(ResourceLocation.withDefaultNamespace("netherite_ingot"), 1),
                    BagShopPrices.room("custom", coins, overrides));
            assertEquals(new BagShopPrices.Price(ResourceLocation.withDefaultNamespace("emerald"), 3),
                    BagShopPrices.room("ice", coins, overrides));
            assertEquals(new BagShopPrices.Price(diamond, 2), BagShopPrices.room(id.toString(), coins, overrides));
            assertEquals(0, BagShopPrices.room("base", coins, List.of("adventurersbag:base=minecraft:diamond,0")).count());
            assertEquals(new BagShopPrices.Price(coins, 5),
                    BagShopPrices.room("base", coins, List.of("adventurersbag:base=missing:coin,1")));

            RoomPacks.install(List.of(diamondRoom), true, List.of());
            assertEquals(new BagShopPrices.Price(ResourceLocation.withDefaultNamespace("diamond"), 5),
                    BagShopPrices.room(id.toString(), coins, List.of()));
        } finally {
            RoomPacks.install(List.of(), true, List.of());
        }
    }

    @Test
    void currencyMustBeAnAvailableItem() {
        assertEquals(ResourceLocation.withDefaultNamespace("gold_nugget"), BagShopPrices.resolveRoomCurrency("minecraft:gold_nugget"));
        var emerald = ResourceLocation.withDefaultNamespace("emerald");
        assertEquals(emerald, BagShopPrices.resolveRoomCurrency("missing:coin"));
        assertEquals(emerald, BagShopPrices.resolveRoomCurrency("minecraft:air"));
        assertEquals(emerald, BagShopPrices.resolveRoomCurrency("Invalid Name"));
    }
}
