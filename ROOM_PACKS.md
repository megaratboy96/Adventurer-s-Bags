# Server room packs

Room packs are **Minecraft 1.21.1 datapacks** for worlds and servers running Adventurer's Bags. Room icons use registered items.

## Complete Lodge catalog

Put [`adventurers-lodge-complete.zip`](examples/room-packs/adventurers-lodge-complete.zip) in `<world>/datapacks/` and replace any individual Lodge ZIPs with it. Restart the world or server, then open the Bag Maker's Build Planner. The complete pack hides the built-in catalog and offers 13 Lodge rooms when all required add-ons are installed. It retains the individual packs' room IDs.

The Lodge ME Vault requires AE2, Applied Mekanistics, Applied Flux, MEGA Cells, Ender Drives, and ExtendedAE. The Lodge Mekanism Oreworks requires Mekanism and Mekanism Generators. See the [Lodge design notes](design/rooms/adventurers-lodge/README.md) for regeneration commands.

An enabled pack can hide the built-in catalog by including an empty JSON object at `data/adventurersbag/room_catalog/replace_builtins.json`. This works alongside the server's disabled-room and price settings. Include enough starter rooms for every setup step. Packs without this file use the server's `showBuiltinRooms` setting.

## Ready-to-install example

`examples/room-packs/village-rooms.zip` is an installable example containing four room definitions and four NBT structures. These demonstrate the format using copies of our existing designs; replace the NBT files to create a different building style.

Put the ZIP in `<world>/datapacks/`, enable it with the normal datapack controls, then run `/reload` or restart the world/server. `/reload` closes an open room planner so its old selection cannot buy a newly renumbered room. No existing rooms are regenerated or deleted.

To offer only pack rooms, edit the world's `serverconfig/adventurersbag/adventurersbag-server.toml`:

```toml
[roomPacks]
showBuiltinRooms = false
disabledRooms = []
priceOverrides = []
```

The default is `showBuiltinRooms = true`.

## File layout

```text
pack.mcmeta
data/village_rooms/adventurersbag/rooms/workshop.json
data/village_rooms/structure/rooms/workshop.nbt
```

The JSON filename gives the room ID `village_rooms:workshop`. The NBT location uses the **singular** `structure` directory used by Minecraft 1.21.1. `pack.mcmeta` uses data pack format 48.

```json
{
  "name": "Village Workshop",
  "structure": "village_rooms:rooms/workshop",
  "icon": "minecraft:anvil",
  "price": { "item": "minecraft:emerald", "count": 20 },
  "role": "workshop",
  "starter": true,
  "floor_layer": 1,
  "required_mods": [],
  "description": "A workshop matching our village."
}
```

- `name`: visible catalog name, up to 80 characters.
- `structure`: the NBT structure resource ID. A pack may also reference an existing mod structure, such as `adventurersbag:rooms/full/bedroom`.
- `icon`: a registered vanilla or modded item ID. No custom image is necessary.
- `price`: one registered item ID and quantity **0–64**. Zero is free. Modded currencies are supported.
- `role`: `bedroom`, `treasure`, `workshop`, `ae2`, `base` (storage), or `ordinary`.
- `starter`: whether this room can be selected during the initial bag setup. The role must also match the current setup step. Supply a bedroom, a treasure/AE2 room, a workshop, and an ordinary/base/treasure extra if replacing all built-ins. The fourth starter slot is free. The AE2 choice in the second starter slot uses its catalog price.
- `floor_layer`: zero-based NBT layer that becomes world Y=64. Example: layer 1 means the structure starts at Y=63. Supported values are 0–32 and must be inside the template's height.
- `required_mods`: hide the entry when any listed mod is absent. `ae2` rooms automatically require AE2. Missing required mods do not become dependencies for the whole pack.
- `description`: optional searchable text, up to 256 characters.

NBT structures must be **16 blocks wide and deep**, and **1–64 blocks high**. All room-pack entries are validated for missing structures, invalid dimensions, unknown block/item IDs and malformed metadata. AE2 rooms must include a supported ME interface; they become treasure rooms and the bag still permits only one AE2 room. Built-in AE2 starter-cell provisioning is not applied automatically to arbitrary pack rooms.

Pack rooms automatically receive their role tags when built. A second purchased bedroom does not replace the player's existing bedroom tag. A room's stable namespaced ID is stored with its purchase record, rather than its temporary menu number. Removing a pack removes its future purchase options; existing placed rooms and their saved role tags remain.

## Admin overrides

```toml
[roomPacks]
showBuiltinRooms = true
disabledRooms = ["adventurersbag:pool", "village_rooms:workshop"]
priceOverrides = ["adventurers_lodge:base=minecraft:diamond,1", "adventurersbag:forge=minecraft:netherite_ingot,1"]
```

Price overrides use `room_id=item_id,count` and accept every catalog room and the `adventurersbag:custom` template price. Use the `adventurersbag:` namespace for built-in rooms. Pack IDs use the namespace and filename from the room definition. The first matching rule takes precedence over both the default room currency and the room's default quantity. The item must be registered and the count must be 0–64. Restart after editing. See the [Bag Maker price settings](CONFIGURATION.md#bag-maker-room-prices) for defaults.

Install multiple packs together. Normal datapack priority resolves duplicate JSON resource IDs; the higher-priority definition wins. Pack IDs cannot replace built-in catalog IDs—hide the built-in and use your own namespaced room ID instead. Up to **116 pack entries plus the 12 built-ins** are supported. Use distinct structure IDs when assigning different room roles.

## Resources, permissions and errors

Pack structures receive the same fresh-machine/resource-clearing treatment as player templates. Stored items, energy, chemicals, fluids, progress, upgrades, equipment and source UUIDs are not duplicated. AE2 cable-bus cable/part identities are retained so its physical network layout survives, while stored part data is cleared. Mekanism proxy links are translated to the destination. Room packs and player uploads preserve valid Mekanism side routing, transmitter settings and operating modes. Frequencies and security identities are initialized separately. Existing rooms are never reset.

Player-upload block-count thresholds apply to **player uploads**. Admin-installed packs define server-authorized building materials and are not constrained by those upload thresholds. Neither route can embed bags or bypass ownership, placement, permission or purchase validation.

Invalid pack entries are skipped with a concise room ID and reason in the server log. Other valid entries remain available. If all built-ins are hidden and no matching starter entry is installed, that setup step has no catalog choice; add the missing role or re-enable built-ins. Removing a pack during unfinished setup may require undoing that room choice and choosing an available replacement.
