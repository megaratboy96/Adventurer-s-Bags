# Adventurer's Bags server configuration

All server settings are in `adventurersbag-server.toml`.

## Balance defaults

```toml
[repair]
enabled = true
intervalTicks = 100
percentPerPulse = 1
levelCost = 0

[uncrafting]
enabled = true
excludedRecipes = []
excludedItems = []

[disenchanting]
enabled = true
requireBook = false

[bags]
maxPerPlayer = 5

[transport]
allowHostileMobs = true

[storage]
expandedLimit = 2147483647

[templates]
freshMekanism = true
blockLimits = []
```

- Repair defaults to 1% of maximum durability (rounded up) every five seconds at 20 TPS, free of charge. Admins may increase `intervalTicks` or set `levelCost` above zero. The cost is XP **levels**, not points, per carried/equipped owned bag per successful pulse. No damage repaired means no charge. Insufficient levels pauses paid repair. Repair remains a base feature; no upgrade is needed. It still targets stored bag items, supported containers in loaded, unlocked bag rooms and AE2 items, not player armor/inventory.
- Set `uncrafting.enabled = false` or `disenchanting.enabled = false` to disable either mode independently. The mode switch skips disabled modes; if both are disabled, the switch is hidden and ordinary crafting stays available. Existing saved inputs and outputs are preserved. Server checks also block requests from modified clients or an already-open disabled workbench.
- Uncraft exclusions use exact recipe IDs or item IDs. Example: `excludedRecipes = ["minecraft:oak_planks"]` or `excludedItems = ["minecraft:diamond_sword"]`. The server rechecks the selected recipe before consuming inputs.
- Set `bags.maxPerPlayer` from 1 to 50. Purchases, new creative bags, gift claims, and backup imports count toward the same ownership limit. Bags placed in the world, nested bags, and gifts awaiting pickup still count for their owner. Shop displays and guest access are excluded. Lowering the limit preserves existing bags and recovery, and blocks acquiring another bag until the player is below the limit.
- Hostile transport defaults to enabled. When disabled, hostile-mob restrictions apply to targeted Shift-right-click and companion/passenger travel. Passive companions retain existing ownership and safe-landing requirements.
- Expanded storage defaults to 2,147,483,647 items per slot. Set `storage.expandedLimit` to any whole number from 1 to 2147483647, such as `expandedLimit = 10000`. Existing configs with named limits still load at the same capacity. These affect expanded storage only. Lowering a limit does not delete existing over-limit stacks, prevent loading backups, or prevent withdrawals. Over-limit slots accept no additional items; sorting only changes contents if the entire result fits.
- No extra block-count limits apply by default. Admin-configured block limits apply per player-uploaded room, including its floor/walls. Each entry is an exact registered block ID followed by `=maximum`. Zero forbids the block. Example: `["minecraft:diamond_block=2", "minecraft:netherite_block=0", "mekanism:digital_miner=1"]`. Unlisted blocks have no additional count restriction. Duplicate rules use the strictest limit. Templates are checked at upload and again at construction, including previously saved uploads. Duplicate positions and invalid palette references are rejected.

## Template resources and Mekanism

Player-uploaded block entities are always replaced with fresh default block-entity data; saved inventories, upgrades, loot tables, storage cells, fluids, chemicals, energy and machine progress are not duplicated. Decorative entities retain their pose but lose held/displayed items, equipment and source UUIDs. Player templates cannot embed bags or bag identities. These protections do not depend on operator status.

Templates preserve block types, tiers, positions and facing. Mekanism uploads also keep valid side routing, transmitter modes and operating settings. Machines start unowned with empty storage. Set up frequencies, filters and upgrades after construction. Unsupported third-party block-entity factories stop placement.

With `freshMekanism = true`, built-in Mekanism machines and transmitters also start fresh. Placement relinks Mekanism multiblock proxies to the new room. The built-in AE2 room and the Lodge ME Vault provision their configured cells separately.

## Disenchanting

Disenchanting creates an enchanted book without an extra input by default. Set `disenchanting.requireBook = true` to require and consume one ordinary book per operation. Equipment transfers its enchantments together. An enchanted book transfers one enchantment (in stable registry-ID order) to the new book; the remaining enchantments stay on the other output book. Removing the last enchantment leaves an ordinary book. Inputs and the extra book are only consumed when both outputs fit.

## Bag world settings

In the bag screen, open **Rooms → Manage → Bag Settings & Permissions**. Owners can turn **Villager Farming & Doors** on for that bag. It defaults to off. Hostile mobs cannot use mob griefing actions in bag dimensions. Hostile explosions still affect entities.

Bag storage supports one layer of nesting for bags with the same owner. An outer bag can hold multiple bags, provided none of them holds another bag. Take nested bags out before gifting or exporting the outer bag. You can enter a second bag from inside the first and return to the first when you leave.

## Config file locations

The default file is `config/adventurersbag/adventurersbag-server.toml`. A world can override it at `<world>/serverconfig/adventurersbag/adventurersbag-server.toml`.

When updating from a build that used separate files, stop the server and remove the old Adventurer’s Bags TOMLs from those folders to regenerate defaults. To keep custom values, copy them into the corresponding sections of the new file.

Restart the server/world after changing policy. Configured restrictions affect future actions; they do not retroactively destroy player property.

## Bag Maker bag and storage prices

Set the item IDs and counts under `[shop]` in the server config. Each count can be 0–64. Use zero to waive that part of the price. Paid bags retain their original purchase price for refunds and paid restores in the same world.

```toml
[shop.bag]
item = "minecraft:nether_star"
count = 1

[shop.expandedStorage.primary]
item = "minecraft:nether_star"
count = 1

[shop.expandedStorage.secondary]
item = "minecraft:shulker_shell"
count = 8
```

## Treasure transfer policy

These settings are in the `[treasure]` section. Each can be turned off independently.

```toml
[treasure]
allowTreasureTransfers = true
allowStructureMoves = true
```

Move Structure carries irrigation water, flowing water, waterlogged blocks, and saved block-entity data such as tank contents. Include the farm’s floor and any walls that should contain the water after landing. Exposed lava and modded fluids still need to be drained before a move.

## Ender Drives backups

Export uses the installed mod's tape checkpoint API when available. If that API is unavailable, the archive keeps the tape items and the rest of the bag. The exporter and import review warn that the tape contents are missing from the archive. Keep the original world or its tape data in this case.

## Bag Maker room prices

The `[shop.rooms]` section accepts quantities from 0 to 64. Use 0 to make a room free and -1 to use its default price.

```toml
[shop]
roomCurrency = "minecraft:emerald"

[shop.rooms]
base = 5
custom = 10
ae2 = 1
mekanism_ore_processing = 1
```

Set `roomCurrency` to a registered item ID such as `myserver:coin` to replace emeralds on default room prices. An explicit room override takes precedence, including an override that explicitly charges emeralds. Unavailable or invalid default items fall back to emeralds. Restart the world or server after editing.

Base Room expansions default to 5 units of the room currency. Most other built-in rooms and custom rooms default to 10. Bag purchases, storage upgrades, and specialty room payments keep their existing payment items. The fourth starter slot is included, and the AE2 choice in the second starter slot uses its configured price.

Set any individual room's payment item and quantity with `priceOverrides` under `[roomPacks]`. For example:

```toml
[roomPacks]
priceOverrides = [
    "adventurers_lodge:base=minecraft:diamond,1",
    "adventurers_lodge_utility:library=minecraft:netherite_ingot,1",
    "adventurersbag:custom=minecraft:gold_ingot,4",
]
```
