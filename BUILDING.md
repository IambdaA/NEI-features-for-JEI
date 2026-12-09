# NEI Features for JEI (26.1.2, NeoForge and Fabric) - build notes

Status: builds and runs in game on NeoForge and Fabric. Not every feature has been tried on every loader; bug reports are welcome.

## Build
1. JDK 25 (Gradle itself runs on it; `gradle/gradle-daemon-jvm.properties` makes Gradle find or download one, otherwise point `JAVA_HOME` at a JDK 25). 2. `./gradlew clean build` (Windows: `gradlew.bat clean build`), or `./gradlew :neoforge:build` / `./gradlew :fabric:build` for one loader. 3. `./gradlew :neoforge:runClient` or `./gradlew :fabric:runClient` starts a dev client with JEI included.
Jars: `neoforge/build/libs/neiaddon-neoforge-26.1.2-<version>.jar`, `fabric/build/libs/neiaddon-fabric-26.1.2-<version>.jar`.
Versions are in gradle.properties: `neo_version`, `jei_version`, and for Fabric `loom_version` (1.18-SNAPSHOT), `fabric_loader_version`, `fabric_api_version`, `mezz_config_version` (JEI's config library, needed in the Fabric dev client). Change any of them if the build can't resolve it.
If Loom says it needs another Gradle, run `./gradlew wrapper --gradle-version <that version>` (the wrapper is 9.7.0).

## Layout (multiloader)
- `common/` - the shared code and assets, plain folders: both loader projects compile `common/src/main/java` and `common/src/mc26_1/java` (the few classes that differ between Minecraft versions, `McCompat`) into their own jar, so each jar is complete. It uses only vanilla and JEI API classes (no `net.neoforged`, no `net.fabricmc`).
- `neoforge/` - `NeiAddonNeoForge` / `NeiAddonNeoForgeClient` (the `@Mod` entry points), `NeoEvents` (hooks NeoForge's screen, tick and tooltip events to the addon's bus, one listener per priority), `NeoPlatform`, `NeoClientPlatform`, `neoforge.mods.toml`.
- `fabric/` - `NeiAddonFabric` / `NeiAddonFabricClient` (entry points), `FabricEvents` (the same hooks on Fabric API's per-screen events, in phases ordered like NeoForge's priorities), four small mixins (typed characters, screen drawing, container screen drawing, end of frame), an access widener (container screen size and hovered slot), `fabric.mod.json` (JEI plugin entry point `jei_mod_plugin`).
- What the shared code needs from a loader is in `neiaddon.platform` (config folder, mod names, the optional chat link channel, a container screen's bounds and hovered slot). The handler classes use the addon's own `neiaddon.event` (`@SubscribeEvent`, `EventPriority`, `ScreenEvent`..., same names and getters as NeoForge's, run by `Bus`), and the settings are `neiaddon.config.ConfigSpec`, which reads and writes `config/neiaddon-client.toml`.
- Fabric differences: the settings screen opens from the N button in JEI's bottom-left button row (no Mod Menu entry), and the highlight tips HUD is not hidden by F1.

## Feature notes

One file per feature in `docs/building/`; open only the one you need. Bold names in each file:

- [Features](docs/building/features.md): Highlight tips, Item info pages, Bookmarks (modelled on GTNH NotEnoughItems' BookmarkPanel), Recipe tree (favorites + recipe bookmarks, as NEI), Keys (Controls, NEI defaults), More NEI features (settings under Inventory and Tools, keys in Controls):
- [Added in 1.3.0 (not verified in game yet)](docs/building/added-in-1-3-0.md): Ingredient directory, Subsets, Collapsible item groups, Storage counts, Tools in crafting chains, Give missing ingredients, NTM - Continuum fluids, Cheat mode and the cursor, Bookmark Scale, Bookmark fixes, Recipe pictures and the cursor, Item zoom keeps clear of the bottom controls, Item zoom stays under tooltips, JEI plugin uid, ... (17 in all)
- [Panel behaviour notes](docs/building/panel-behaviour-notes.md): Hotkeys on Alt:, Not ported (no equivalent without NEI's server side or 1.7.10 systems):, JEI's two buttons at the bottom left:, No green highlight:, Quantity field:
- [Autocrafting (Shift+C)](docs/building/autocrafting.md)
- [Chat links (Ctrl+L)](docs/building/chat-links.md)
- [Pull items (V)](docs/building/pull-items.md)
- [Collapsed recipes, tag slots, collapsing the ungrouped items](docs/building/collapsed-recipes.md)
- [Crafting tree (T over a crafting-chain group, or T over a recipe heart)](docs/building/crafting-tree.md)

## Known limits
A plain item's data components are saved for bookmarks (the `c=` column above), so its enchantments or potion type survive a restart; the recipe entries of a chain (results and ingredients) still keep only their id. The panel needs room for at least one 18px column left of the GUI; on narrow windows it hides. The creative inventory is no longer excluded. Collapsed groups show the non-ingredient items that fit on one row (as NEI). Not implemented from NEI: the Shift/Ctrl amount display modes of bookmark slots. Dragging only works on container screens, not JEI's recipe screen. The recipe tree uses the item that has a favorite recipe, else the first.

## License
Author: Iambda. Source: https://github.com/IambdaA/NEI-features-for-JEI

This addon is licensed under the GNU Lesser General Public License, version 3 or (at your option) any later version (`LICENSE.txt`). The recipe tree, the favorites, the crafting-chain maths (`neiaddon.chain`), the bookmark layout rules and the key behaviour are ports of GTNH NotEnoughItems (https://github.com/GTNewHorizons/NotEnoughItems, LGPL-3.0-or-later) by Chicken-Bones, GTNewHorizons and the NotEnoughItems contributors; they keep that license and credit.
