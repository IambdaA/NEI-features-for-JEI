# NEI Features for JEI (1.20.1, Forge and Fabric) - build notes

Status: builds and runs in game on Forge and Fabric. Not every feature has been tried on every loader; bug reports are welcome.

## Build
1. Gradle itself runs on JDK 25 (Loom 1.18 needs it; `gradle/gradle-daemon-jvm.properties` makes Gradle find or download one, and the mod is still compiled for Java 17). If that download fails, point `JAVA_HOME` at a JDK 25. 2. `./gradlew clean build` (Windows: `gradlew.bat clean build`), or `./gradlew :forge:build` / `./gradlew :fabric:build` for one loader. 3. `./gradlew :forge:runClient` or `./gradlew :fabric:runClient` starts a dev client with JEI included.
Jars: `forge/build/libs/neiaddon-forge-1.20.1-<version>.jar` (the legacy Forge plugin reobfuscates it automatically), `fabric/build/libs/neiaddon-fabric-1.20.1-<version>.jar`.
The versions are in gradle.properties: `forge_version` 47.4.23, `jei_version` 15.+, and for Fabric `loom_version` 1.18-SNAPSHOT, `fabric_loader_version` 0.19.4, `fabric_api_version` 0.92.11+1.20.1 (the versions JEI itself is built with; JEI also needs its `mezz_config` library, `mezz_config_version` 0.6.6, in the dev client). Change any of them if the build can't resolve it. The Gradle wrapper is 9.7.0 (what Loom 1.18.4 asks for). If Gradle says it cannot find the plugin `net.fabricmc.fabric-loom-remap`, use `fabric-loom` instead in the root `build.gradle` and `fabric/build.gradle`.

## Layout (multiloader)
- `common/` - all the shared code and assets, plain folders: both loader projects compile `common/src/main/java` into their own jar, so each jar is complete. It uses only vanilla and JEI API classes (no `net.minecraftforge`, no `net.fabricmc`).
- `forge/` - `NeiAddonForge` (the `@Mod` entry point), `ForgeClient`, `ForgeEvents` (hooks Forge's screen, tick and tooltip events to the addon's bus, one listener per priority so the order against JEI's listeners is Forge's), `ForgeNetwork` (the chat link `SimpleChannel`), `ForgePlatform`, `ForgeClientPlatform`, `mods.toml`.
- `fabric/` - `NeiAddonFabric` / `NeiAddonFabricClient` (entry points, chat link channel as plain packets), `FabricEvents` (the same hooks on Fabric API's per-screen events, in phases ordered like Forge's priorities), three small mixins (typed characters, a screen opening, the container screen's size and hovered slot), `fabric.mod.json` (JEI plugin entry point `jei_mod_plugin`).
- What the shared code needs from a loader is in `neiaddon.platform` (config folder, mod names, a crafting remainder, the optional chat link channel, a container screen's bounds and hovered slot). The handler classes use the addon's own `neiaddon.event` (`@SubscribeEvent`, `EventPriority`, `ScreenEvent`..., same names and getters as Forge's, run by `Bus`), and the settings are `neiaddon.config.ConfigSpec`, which reads and writes `config/neiaddon-client.toml` (the file Forge wrote before, so settings carry over).
- Fabric differences to know: the settings screen opens from the gear button on container screens (there is no Mod Menu entry), and dragging (bookmarks, the colour picker) is followed once per frame because Fabric has no drag event. Both loaders build and start in game with JEI; only the first look has been done, so not every feature has been tried on Fabric.

## Feature notes

One file per feature in `docs/building/`; open only the one you need. Bold names in each file:

- [This is the Minecraft 1.20.1 (Forge 47) build](docs/building/this-is-the-minecraft-1-20-1.md)
- [Features](docs/building/features.md): Highlight tips, Item info pages, Bookmarks (modelled on GTNH NotEnoughItems' BookmarkPanel), Recipe tree (favorites + recipe bookmarks, as NEI), Keys (Controls, NEI defaults), More NEI features (settings under Inventory and Tools, keys in Controls):
- [Added in 1.3.0 (not verified in game yet)](docs/building/added-in-1-3-0.md): Ingredient directory, Subsets, Collapsible item groups, Storage counts, Older JEI, Tools in crafting chains, Give missing ingredients, NTM - Continuum fluids, Cheat mode and the cursor, Bookmark Scale, Bookmark fixes, Delete prompt, Recipe pictures and the cursor, Item zoom keeps clear of the bottom controls, ... (19 in all)
- [Panel behaviour notes](docs/building/panel-behaviour-notes.md): Hotkeys on Alt:, Not ported (no equivalent without NEI's server side or 1.7.10 systems):, JEI's two buttons at the bottom left:, No green highlight:, Quantity field:
- [Autocrafting (Shift+C)](docs/building/autocrafting.md)
- [Chat links (Ctrl+L)](docs/building/chat-links.md)
- [Pull items (V)](docs/building/pull-items.md)
- [Collapsed recipes, tag slots, collapsing the ungrouped items](docs/building/collapsed-recipes.md)
- [Crafting tree (T over a crafting-chain group, or T over a recipe heart)](docs/building/crafting-tree.md)
- [EMI (optional, 1.20.1)](docs/building/emi.md)

## Known limits
A plain item's NBT is saved for bookmarks (the `n=` column below), so its enchantments or potion type survive a restart; the recipe entries of a chain (results and ingredients) still keep only their id. The panel needs room for at least one 18px column left of the GUI; on narrow windows it hides. The creative inventory is no longer excluded. Collapsed groups show the non-ingredient items that fit on one row (as NEI). Not implemented from NEI: the Shift/Ctrl amount display modes of bookmark slots. Dragging only works on container screens, not JEI's recipe screen. The recipe tree uses the item that has a favorite recipe, else the first.

## License
Author: Iambda. Source: https://github.com/IambdaA/NEI-features-for-JEI

This addon is licensed under the GNU Lesser General Public License, version 3 or (at your option) any later version (`LICENSE.txt`). The recipe tree, the favorites, the crafting-chain maths (`neiaddon.chain`), the bookmark layout rules and the key behaviour are ports of GTNH NotEnoughItems (https://github.com/GTNewHorizons/NotEnoughItems, LGPL-3.0-or-later) by Chicken-Bones, GTNewHorizons and the NotEnoughItems contributors; they keep that license and credit.
