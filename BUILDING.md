# NEI Features for JEI (1.21.1, NeoForge and Fabric) - build notes

Status: builds and runs in game on NeoForge and Fabric. Not every feature has been tried on every loader; bug reports are welcome.

## Build
1. Gradle itself runs on JDK 25 (Loom 1.18 needs it; `gradle/gradle-daemon-jvm.properties` makes Gradle find or download one, and the mod is still compiled for Java 21). If that download fails, point `JAVA_HOME` at a JDK 25. 2. `./gradlew clean build` (Windows: `gradlew.bat clean build`), or `./gradlew :neoforge:build` / `./gradlew :fabric:build` for one loader. 3. `./gradlew :neoforge:runClient` or `./gradlew :fabric:runClient` starts a dev client with JEI included.
Jars: `neoforge/build/libs/neiaddon-neoforge-1.21.1-<version>.jar`, `fabric/build/libs/neiaddon-fabric-1.21.1-<version>.jar`.
The versions are in gradle.properties: `neo_version` 21.1.264 (the mod accepts 21.1.1 and newer: it also compiles against 21.1.1, 21.1.172 and 21.1.215, and ATM10 runs 21.1.215), `jei_version` 19.69.0.457, and for Fabric `loom_version` 1.18-SNAPSHOT (JEI's Fabric jar was built with Loom 1.18.2, and Loom refuses mods built with a newer Loom than its own), `fabric_loader_version` 0.19.5, `fabric_api_version` 0.116.17+1.21.1 (the versions JEI 19.69 itself is built with; JEI needs Fabric API 0.116.5+ and its `mezz_config` library, `mezz_config_version` 0.6.6, in the dev client). Change any of them if the build can't resolve it (the three Fabric ones were not checked against the Fabric maven when this was written).
The Gradle wrapper is 9.7.0 for Loom 1.18.4; if Loom says it needs another Gradle, run `./gradlew wrapper --gradle-version <that version>`.
If Gradle says it cannot find the plugin `net.fabricmc.fabric-loom-remap`, use `fabric-loom` instead in the root `build.gradle` and `fabric/build.gradle`.

## Layout (multiloader)
- `common/` - all the shared code and assets, plain folders: both loader projects compile `common/src/main/java` into their own jar, so each jar is complete. It uses only vanilla and JEI API classes (no `net.neoforged`, no `net.fabricmc`).
- `neoforge/` - `NeiAddonNeoForge` / `NeiAddonNeoForgeClient` (the `@Mod` entry points), `NeoEvents` (hooks NeoForge's screen, tick and tooltip events to the addon's bus, one listener per priority so the order against JEI's listeners is NeoForge's), `NeoPlatform`, `NeoClientPlatform`, `neoforge.mods.toml`.
- `fabric/` - `NeiAddonFabric` / `NeiAddonFabricClient` (entry points), `FabricEvents` (the same hooks on Fabric API's per-screen events, in phases ordered like NeoForge's priorities), three small mixins (typed characters, a screen opening, the container screen's size and hovered slot), `fabric.mod.json` (JEI plugin entry point `jei_mod_plugin`).
- What the shared code needs from a loader is in `neiaddon.platform` (config folder, mod names, a crafting remainder, the optional chat link channel, a container screen's bounds and hovered slot). The handler classes use the addon's own `neiaddon.event` (`@SubscribeEvent`, `EventPriority`, `ScreenEvent`..., same names and getters as NeoForge's, run by `Bus`), and the settings are `neiaddon.config.ConfigSpec`, which reads and writes `config/neiaddon-client.toml` (the file NeoForge wrote before, so settings carry over).
- Fabric differences to know: the settings screen opens from the gear button on container screens (there is no Mod Menu entry), and dragging (bookmarks, the colour picker) is followed once per frame because Fabric has no drag event. Fabric builds and starts in game with JEI; only the first look at it has been done, so not every feature has been tried there.

## Feature notes

One file per feature in `docs/building/`; open only the one you need. Bold names in each file:

- [This is the Minecraft 1.21.1 build](docs/building/this-is-the-minecraft-1-21-1-build.md)
- [Features](docs/building/features.md): Highlight tips, Item info pages, Bookmarks (modelled on GTNH NotEnoughItems' BookmarkPanel), Recipe tree (favorites + recipe bookmarks, as NEI), Keys (Controls, NEI defaults), More NEI features (settings under Inventory and Tools, keys in Controls):
- [Added in 1.3.0 (not verified in game yet)](docs/building/added-in-1-3-0.md): Ingredient directory, Subsets, Collapsible item groups, Storage counts, Older JEI, Tools in crafting chains, Give missing ingredients, NTM - Continuum fluids, Cheat mode and the cursor, Bookmark Scale, Bookmark fixes, Delete prompt, Recipe pictures and the cursor, Item zoom keeps clear of the bottom controls, ... (19 in all)
- [Panel behaviour notes](docs/building/panel-behaviour-notes.md): Hotkeys on Alt:, Not ported (no equivalent without NEI's server side or 1.7.10 systems):, JEI's two buttons at the bottom left:, No green highlight:, Quantity field:
- [Autocrafting (Shift+C)](docs/building/autocrafting.md)
- [Chat links (Ctrl+L)](docs/building/chat-links.md)
- [Pull items (V)](docs/building/pull-items.md)
- [Collapsed recipes, tag slots, collapsing the ungrouped items](docs/building/collapsed-recipes.md)
- [Crafting tree (T over a crafting-chain group, or T over a recipe heart)](docs/building/crafting-tree.md)
- [EMI (optional, 1.21.1)](docs/building/emi.md)

## Known limits
A plain item's data components are saved for bookmarks (the `c=` column above), so its enchantments or potion type survive a restart; the recipe entries of a chain (results and ingredients) still keep only their id. The panel needs room for at least one 18px column left of the GUI; on narrow windows it hides. The creative inventory is no longer excluded. Collapsed groups show the non-ingredient items that fit on one row (as NEI). Not implemented from NEI: the Shift/Ctrl amount display modes of bookmark slots. Dragging only works on container screens, not JEI's recipe screen. The recipe tree uses the item that has a favorite recipe, else the first.

## License
Author: Iambda. Source: https://github.com/IambdaA/NEI-features-for-JEI

This addon is licensed under the GNU Lesser General Public License, version 3 or (at your option) any later version (`LICENSE.txt`). The recipe tree, the favorites, the crafting-chain maths (`neiaddon.chain`), the bookmark layout rules and the key behaviour are ports of GTNH NotEnoughItems (https://github.com/GTNewHorizons/NotEnoughItems, LGPL-3.0-or-later) by Chicken-Bones, GTNewHorizons and the NotEnoughItems contributors; they keep that license and credit.
