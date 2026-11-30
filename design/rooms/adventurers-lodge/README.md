# Adventurer's Lodge design notes

The four original vanilla rooms established the Lodge's timber framing, stone bases, and matching archways. They are part of the 13-room catalog.

| Room | Role | Furnishing |
|---|---|---|
| Wayfarer's Bedchamber | Bedroom | Two red beds, bedside lanterns, enclosed hearth, reading nook, barrel wardrobe and bench |
| Guild Treasury | Treasure | Paired chests, tiered chest racks, barrel storage, sorting counter, two empty armor stands, blackstone/gold floor accents |
| Artisan's Workshop | Workshop | Two crafting tables, cartography table, loom, furnace, blast furnace, smoker, anvil, fletching table, stonecutter and storage |
| Hearth Hall | Base/storage | Dining table and benches, enclosed hearth, reading corner, sideboard, chests, barrels and plants |

## Install

Use the [complete Lodge catalog](../../../ROOM_PACKS.md#complete-lodge-catalog) for gameplay testing. The individual archives are build inputs and can also be tested independently.

The four loose `lodge_*.nbt` files can instead be copied into your instance's `schematics` folder and imported through the planner. Select **layer 0** as the ground floor. When imported this way, use the planner's normal starter role assignment; the datapack's metadata is not carried inside a loose NBT file.

## Dimensions and matching

- Each of the four original rooms is **16 × 8 × 16** with floor layer **0**.
- All four sides have matching centered two-block-wide archways with three blocks of clear headroom.
- A four-block-wide cross through the middle remains clear for arrival and movement.
- Actual NBT files include solid floors and full ceilings. The generated concept pictures remove the roof/front walls for visibility; forests and exterior presentation backdrops are not part of the structures.
- The NBT follows the furniture zones, block palette and major features shown in the concepts. Small furniture details are adapted to real vanilla stairs/slabs and block dimensions; AI concept pictures are not Minecraft screenshots.
- All containers and machines start empty. The treasury's sixteen gold accent blocks are building materials, not chest contents. The two armor stands start empty.
- The hearths use lit campfires behind two-high iron grates, with stone sides and backing. No lava or exposed fire blocks are used.

`all-room-floorplans.png` and the individual `*-floorplan.png` images are deterministic layout previews made from the delivered NBT. They omit the roof and overhead fixtures and are not in-game screenshots.

## Verification and regeneration

The Java regression suite checks actual registered block names and property values, valid structure dimensions, room entry paths, clear central aisles, complete floors/ceilings, bed pairing, double chest connections, lid clearance, empty stands and hearth containment.

From the project root, regenerate the source packs and assemble the complete ZIP with:

```sh
python3 tools/build_lodge_rooms.py
python3 tools/build_lodge_override.py
python3 tools/build_lodge_expansion.py
python3 tools/build_lodge_utility.py
python3 tools/build_lodge_me.py
python3 tools/build_lodge_complete.py
```

Regenerate the floorplan previews with `python3 tools/preview_lodge_rooms.py /path/to/minecraft-1.21.1-client.jar` using Pillow 10.1 or later. Concept art was generated with the built-in image generation tool; its generation specifications are in `PROMPTS.md`.

These checks do not replace an in-game visual inspection. Try the pack in a test bag before replacing a favorite build.
