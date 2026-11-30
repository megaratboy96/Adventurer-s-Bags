# Adventurer's Bags

Carry a pocket base in a wearable bag. Visit the Bag Maker in **Adventurer's Bags Village** to buy your first bag, choose starter rooms, and expand your storage as you explore. This mod was written using Codex and does contain AI generated content.

## What you can do

- **Build a pocket base.** Enter your bag and expand it through the Room Planner. Choose furnished rooms such as bedrooms, workshops, and treasure rooms, or add your own designs through [room datapacks](ROOM_PACKS.md).
- **Store and work with loot.** Search and sort the bag inventory, upgrade its per-slot capacity, and use the built-in workbench to craft, uncraft, or extract enchantments. The bag can also repair stored equipment over time.
- **Move loot and structures.** Send items from supported inventories directly to your Treasure Room. Use **Move Structure** to select part of a build and preview its landing spot before moving it. Irrigation water and waterlogged blocks can move with a farm.
- **Link an ME network.** With AE2 installed, browse and craft from linked ME storage in the bag UI or transfer a chosen quantity to your bag inventory. JEI adds recipe transfer when installed. With supported Sophisticated tanks or backpack tank upgrades, you can also send fluids to a linked ME network or compatible storage in the Treasure Room.
- **Share, gift, and back up bags.** Grant friends viewing or building access, give a bag through the Bag Maker, or export a copy of its rooms and inventory when server policy allows it. Operators can import backups.

## Install

Use **Minecraft 1.21.1**, **Java 21**, and **NeoForge 21.1.265 or newer for Minecraft 1.21.1**. Install the mod on the client and server alongside [Dynamic Dimensions](https://modrinth.com/project/qbUzidyB) and [Bad Packets](https://modrinth.com/mod/badpackets).

AE2, JEI, Mekanism, Lootr, and the Sophisticated mods are optional. AE2 enables ME storage integration. JEI adds recipe transfer into the bag's crafting grid. Some room templates require other mods and appear when their dependencies are installed.

## Getting started

On a new Overworld with structure generation enabled, players start at the village road entrance. The Wayfarer's Rest inn sits across from the Bag Maker's shop. Operators can locate the village with:

```mcfunction
/locate structure adventurersbag:adventurers_bags_village
```

Open the Bag Maker’s **Room Planner** to choose rooms and expand your bag. Server admins can set prices, storage limits, and transfer rules in the [server configuration](CONFIGURATION.md).

## Build

From a fresh checkout, run `./gradlew build` on Linux or macOS, or `gradlew.bat build` on Windows. The wrapper downloads the build dependencies and writes the mod JAR to `build/libs/`. To run the Minecraft GameTest server, use `./gradlew runGameTestServer`.

An existing offline development workspace can add `--offline -PlocalModDependencies` if it already has the JEI and AE2 compile JARs in `run/mods/`.

## License

Adventurer's Bags is available under the [MIT License](LICENSE). The original NeoForge template notice is in [TEMPLATE_LICENSE.txt](TEMPLATE_LICENSE.txt).
