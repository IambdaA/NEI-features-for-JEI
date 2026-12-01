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

## This is the Minecraft 1.20.1 (Forge 47) build
Converted from the 1.21.1 copy: Forge's events (now run through the addon's own bus), a `SimpleChannel` instead of payloads for the chat links,
`IGuiOverlay` instead of GUI layers (highlight tips), `TickEvent.ClientTickEvent` (and `TickEvent.RenderTickEvent` for the tree picture), NBT tags instead of data components, and `mods.toml`.
JEI's API is the same as on 1.21.1. Item tag filters in the info pages default to the `forge:` namespace instead of `c:`.
The Mods list "Config" button opens the addon's own settings screen (Forge 1.20.1 has no automatic config screen).

## Features
- **Highlight tips** (as NEI's HUDRenderer): a tooltip-style box with the item and name of the BLOCK under the crosshair (not entities). Off by default; Numpad 0 toggles it, the player-list key (Tab) hides it. Position `hudX`/`hudY` (0..10000, NEI defaults 5000/100) in `neiaddon-client.toml`; bind "Move Highlight Tooltips" in Controls to open NEI's drag-to-position screen. Extras not in NEI (off by default): `hudShowMod`, `hudShowId`.
- **Item info pages**: `config/neiaddon/informationpages.cfg` (created on first start), NEI's `filter = text` format. Filters: `namespace:path` (with `*`), `$namespace:tag` (NEI's `$oredict`; `$name` means `forge:name` here (`c:name` on newer versions)), `@modid`. Lines starting with `#` are comments, as in NEI. Shown in JEI on the item's recipe page.
- **Bookmarks (modelled on GTNH NotEnoughItems' BookmarkPanel)**: a grid of item slots on the left of container screens and JEI's recipe screen. Drag items in from JEI's list.
  - Group strip (7px, left of the slots): drag with the left button to create a group or extend the one you start in, right button to exclude rows. A plain click on a group: LMB = toggle group mode (todo list: one item per row), RMB = toggle crafting chain (green bracket), Alt+LMB = collapse. Shift+LMB drag = move the group. Ctrl+scroll = change the quantity of the whole group (Ctrl+Alt = multiplier 64).
  - Slot: LMB = recipes, RMB = uses (both on release: a left press that moves on is a drag out of the panel instead, which drops the item on the ghost slot under the mouse, see `BookmarkDrag`), Shift+LMB drag = move (a recipe item moves its whole recipe), Ctrl+scroll = amount (Ctrl+Alt = stack size; on a recipe item it changes how often the whole recipe runs), Alt+LMB re-expands a collapsed group; in a crafting chain it collapses/expands the slot's recipe into one merged block (the recipe's results, then what it and the recipes it feeds on need; boxed in purple). Shift+scroll on an ingredient that accepts several items (tag) switches the item. Alt+LMB on the page label collapses the ungrouped items. Amounts are drawn at half size bottom right (only when above 0).
  - Top `< 1/2 >`: grid pages (scroll too). The label is the handle of the ungrouped items: LMB = todo mode, RMB = crafting chain, Ctrl+scroll = quantity. The brackets turn green when the chain is on.
  - Bottom `< 1/3 >`: bookmark pages ("namespaces"). Like NEI there is no add button: an empty page always follows the last used one, and empty pages vanish when you leave them. Scroll over the buttons to switch. Saved in `config/neiaddon/bookmarks.txt`.
- **Recipe tree (favorites + recipe bookmarks, as NEI)**: every recipe in JEI's recipe screen has a heart button next to JEI's own buttons (added through JEI's `addRecipeButtonFactory`, so no mixin).
  - Click the heart: this recipe becomes the favorite recipe of its result item (one favorite per item, red heart = favorite; the wheel over the heart picks the result of a multi-result recipe). Saved in `config/neiaddon/favorites.txt` (`itemId <tab> recipeId`).
  - Pages that only show information have no heart, and T, the fill key and recipe bookmarks do nothing there; A or Shift+A over an item there bookmarks that item alone (the heart is hidden, so no recipe is known under the mouse): `RecipeShape.INFO_TYPES` (`jei:information`, GregTech's `ore_processing_diagram`, `ore_vein_diagram`, `bedrock_fluid_diagram`, `bedrock_ore_diagram`, `multiblock_info`, `programmed_circuit`), tested by the type uid (`RecipeShape.infoOnly`). JEI's slot roles cannot tell them apart: GregTech's diagrams register INPUT and OUTPUT slots, JEI's page an INPUT plus invisible OUTPUT ingredients. `usable()` is false for them, `RecipeLookup.onlyRecipeFor` and `EmiBridge.usable` skip them, `Favorites.recipeFor` ignores a saved one (the file keeps it), and `JeiBookmarks` turns JEI's bookmark of one into a plain item bookmark; `CraftablesPanel` skips them.
  - While a crafting tree waits for a recipe (`TreeRecipes.waiting()`: set by `TreeRecipes.lookup` around the tree's item lookup, cleared by `stopWaiting`, `onOpening` on any other screen, or `addToTree`), the heart's `press` calls `RecipeHearts.Controller.pickForTree` instead of toggling. The favorite is `TreeRecipes.waitingItemId()` (the item the lookup was for, `waitingItem`, set by `TreeRecipes.lookup` from `CraftingTreeScreen.lookup` for recipes lookups; else the node's `shown().item` from `ui.replaceRecipeNode` through `CraftingTreeScreen.replacedItemId`; else null) when the recipe's results contain it, else the heart's selected result. `Favorites.set(item, shape.id)` replaces that item's favorite (the click never turns one off; EMI's default follows for EMI recipes); then `TreeRecipes.addToTree` runs `CraftingTreeScreen.addRecipe`, which replaces the node's recipe and returns to the tree. While EMI loads (`EmiCompat.present() && EmiCompat.loading()`) nothing is picked and the wait goes on. A failure in the pick logs one warning and the click is still used. `endWait` clears the wait and its item; a tree opening outside a lookup, `stopWaiting` (from `addRecipe`) and `onOpening` end the wait. The heart's first tooltip line becomes `neiaddon.recipe.tree_pick` while a tree waits. On EMI's screen the same click works on EMI's default button: `EmiRecipeButtons.frameDefault` adds a `Hit` for that rectangle only while `waiting()`, and `click` cancels EMI's event through `EmiCompat`.
  - `Shift+A` while the mouse is over a heart: saves the recipe tree (the recipe, the favorite recipe of each ingredient, and so on, depth 9, nothing is searched automatically) as ONE new bookmark group in todo-list view with the crafting chain on. `T` (or `Shift+T`) over a heart builds the same tree from the current favorites (`RecipeTree.saveOrReplace`) and opens the crafting tree for that group: a crafting-chain group of the active page whose top recipe (its first recipe row, `Bookmarks.treeGroupOf`) is this recipe is refreshed in place (`Bookmarks.replaceGroup`: same id and index, todo/chain flags kept, the top recipe keeps its run count, the other recipes run once, collapsed recipes of the group are normalized away), otherwise a new group is added. `Shift+A` over a recipe: bookmarks / un-bookmarks just that recipe (only the hovered result) in the ungrouped items.
  - EMI's player-set default recipe is the favorite too (`Favorites`; `EmiCompat.Hooks.defaultRecipe / defaultItemOf / setDefault / clearDefault / clearOtherDefaults`, implemented in `EmiBridge` on `dev.emi.emi.bom.BoM`, internal, called by reflection and looked up once: the public map `addedRecipes` (the player-set defaults only; EMI's built-in defaults from `assets/emi/recipe/defaults` are NOT favorites), `addRecipe(ingredient, recipe)`, `removeRecipe(ingredient, recipe)`). One store per favorite: `set(item, recipe)` with EMI ready and an EMI recipe (`EmiBridge.find`) puts it in EMI only (`BoM.addRecipe`) and drops the item's `favorites.txt` entry; otherwise it writes `favorites.txt` and, with EMI ready, removes the item's player-set EMI default (it would hide the file entry). `set(item, null)` removes both. The other items with that recipe lose it: their file entries, and their player-set EMI defaults for it (`clearOtherDefaults`). Reading (`recipeFor`) asks EMI's player-set default first (EMI ready only), else the file, and never writes; per client tick each item is looked up once (`Favorites.clearEmiLookups`, from `EmiCompat.onTick`). `Favorites.sameRecipe` compares recipe ids: equal, or identifier ids (`type|id`) with the same id part. `itemFor` returns an item only when `recipeFor` of it is that recipe. A recipe with a hash id (`uid#hash`) cannot be located without an item, so it is not found by `itemFor` and does not clear the others' EMI defaults (`// shortcut:` comments). EMI is never touched while it loads. Known side effect of EMI's own `removeRecipe`: removing a player-set default of a recipe that EMI still has built in disables that recipe in EMI; that is EMI's own behaviour for its button too.
  - Todo-list view: one recipe per row (result first, then its ingredients; ingredients that do not fit continue from the second column of the next row). In a crafting-chain group the amounts are calculated by the ported NEI chain maths (how often every sub-recipe has to run so the top recipe gets everything it needs; your own plain items are spent first); the first result of an output recipe has a small `xN` marker (N = its multiplier). Normal view of a chain group shows only results and plain items. `Ctrl+wheel` on a recipe item changes how often the whole recipe runs (`Ctrl+Alt` = stack size steps), `Ctrl+wheel` on the group strip scales the whole group, `A` over a recipe item removes it (a recipe's only result removes the whole recipe), `Shift+A` removes the whole recipe, RMB on the strip toggles the crafting chain. Hovering the strip of a chain group lists the raw materials it still needs.
  - Recipe ids: JEI's recipe identifier (`recipeTypeUid|registry id`), or for recipes without one a hash of the category and slots (`recipeTypeUid#hash`). Bookmark file lines: `item <id> <amount> <group> <type 0/1/2> <recipeId|-> <factor> <option ids> [j] [p] [n=<tag>]` (`j`: a plain item from JEI's recipe bookmark button, since 1.3.0; `n=`: a plain item's NBT tag as URL-safe Base64 (no padding) of its SNBT text, not yet verified in game; older versions ignore the columns, and the columns after the options are read by their text, so their order does not matter), group flags in `meta` lines. Lines of uninstalled items are kept untouched and shown as nothing.
  - Storage you open (any `AbstractContainerScreen` while the bookmark panel is shown, `highlightChainItems` on by default, Settings > Bookmarks Panel > Highlight Chain Items) tints, in translucent orange, the slots of its non-player containers holding an item the page's crafting trees still need: only groups with `chain` and `crafting` both on (crafting mode, `GroupMeta.crafting`) count. `ChainHighlight` runs `ChainPull.plan` per such group with the player's inventory counted (the maths of Shift + V, without V's limits: it also tints on screens V does not pull from and with a full inventory), so carried items are not tinted and a fresh `Bookmarks.pullMath` is used each time. Result slots and crafting grids (`CraftingContainer`) are skipped, and the creative inventory is left out (its grid holds the open tab's items). It recomputes at most every 10 client ticks or 500 ms, and at once when the screen or the page changes; the tinted slots are found then, so a frame only fills them. Not checked: AE2 / RS terminals (their item lists are not menu slots, so probably nothing is tinted there). The tint is drawn in `Render.Post` at `Pose.OVER` (above the slot items, below the tooltips at `Pose.TOOLTIP`, which are drawn before it; the depth test keeps the nearer one). Whether the carried item stays on top is not checked yet. A failure logs one warning and tints nothing. Not verified in game.
  - The chain maths is plain Java (`neiaddon.chain`, no Minecraft classes) and is checked by `tools/ChainMathCheck.java`; the model and the layout by `tools/ModelCheck.java` / `tools/LayoutCheck.java` against stand-in classes (`tools/make_stubs.py`, see the headers of those files). These checks never touch the real game: they only catch mistakes in this addon's own code.
- **Keys (Controls, NEI defaults)**: `A` toggles a bookmark for the hovered item or fluid (JEI list, recipe screen or inventory slot; a fluid is bookmarked as one bucket, Ctrl keeps the slot's amount; over a bookmark it removes it; Ctrl+A keeps the stack size), `Shift+A` over a group strip or the page label removes the group, `T` over a group strip or the label opens the crafting tree window when that group is in crafting-chain mode, `B` hides/shows the panel. `R`/`U` are JEI's own keys and already match NEI. Ignored while the JEI search box has focus.
- **More NEI features (settings under Inventory and Tools, keys in Controls):**
  - The settings screen (mod list button, or the N button in JEI's bottom-left button row) is laid out like NEI's options screen: a column of at most 320 px with a thin scroll bar, the page's name at the top and a Back button. The background is vanilla's `renderBackground` (a dark gradient over the world when one is open, the options background at the title screen). The scroll track is drawn only when the page scrolls. Inventory holds Cheat Mode, the Utilities and Gamemodes icon rows (a lit icon is on: left click turns one on, right click off), the sub pages Bookmarks Panel, Recipes GUI, History Panel, Craftables Panel, Item Zoom Panel and Favorites, and the yes/no options with NEI's names and value texts (Yes / No, Enabled / Disabled). A number or a color is a text field (a valid value applies as you type; a color also has a swatch that opens the color picker). The root also has KeyBindings (the controls screen), World (Highlight Tooltips), Tools > Data Dumps, JEI Options and Report Issues (opens the GitHub issue tracker after vanilla's link confirmation). It does not pause the game. Esc goes back one level, the same as the Back button (a sub page to its parent page, the root page to the screen it was opened from). The JEI Options row is hidden when JEI's settings cannot be read (JEI absent, or no world yet; `JeiSettings.available()`). JEI Options (`JeiSettings`: reflection on JEI's config manager, so only in a world) is one page with all of JEI's values in JEI's order, with a title row per JEI config category from JEI's lang key `jei.config.<file>.<category>` (categories with the same title are merged). A true/false value is a Yes / No button, a value with at most 64 valid values cycles (right click goes back), anything else is a text field that goes to JEI on Enter or when the field is left: red when JEI refuses it, Esc throws the typed text away. A text left as it was is not handed back, because JEI's `set` refuses the value it already has. JEI's values are read every frame, so a change to JEI's file shows at once. NEI's Item Panel Sorting, Search Widget, Item IDs, item panel scale, mouse wheel transfer and per-world (W) overrides are not here: this addon has nothing for them.
  - `generateSingleRecipeFavorites` (off, as NEI): an item with exactly one recipe in JEI uses it as its favorite when it has no own favorite (used by Shift+A, Shift+F, the recipe tree and the crafting key). `favoritesDepth` (default 9, 0 to 100): how many levels a saved recipe tree goes down.
  - `recipeTooltipInList` / `recipeTooltipInRecipeScreen` (off): the favorite recipe of the hovered item as a picture in a small box beside its tooltip, in JEI's item list, lookup history and craftables panel (the craftables panel shows the recipe it crafts the item with) / in JEI's recipe screen (JEI draws those tooltips itself, so the picture cannot be a part of them as in NEI).
  - `bookmarkItemsWithRecipe` (on) and `bookmarkRecipeWithCount` (on here, off in NEI): the bookmarks key (A) over an item inside a recipe of JEI's recipe screen saves the recipe with the item, and the item's bookmark tooltip then shows that recipe's picture (same rules as for recipe bookmarks). A recipe saved with Shift+A over a recipe, a favorite item or a heart starts with a count of one run, or without a count when the option is off (Ctrl+Shift+A then saves it with one).
  - `highlightPresentItems` (off): ingredients of the recipes on JEI's recipe screen that the open container's inventory holds (in the amount the recipe needs) get a green tint.
  - Fill key (`S`, "Fill Crafting Grid with Recipe"): over a recipe of JEI's recipe screen it moves that recipe's ingredients into the open crafting grid, like JEI's "+" button; Shift moves as many crafts as fit.
  - `bookmarkTooltipRows` (5, 0 = no limit): most rows of icons in a group's chain tooltip. `bookmarkAnimation` (off): bookmarks slide to their new place when the panel rearranges.
  - `showHotkeys` (on): off removes the hotkey list and the "Hold ALT for hotkeys" line from tooltips.
  - Utility keys, unbound by default, each sends the command that does it (so the server's permissions apply): time to dawn / noon / dusk / midnight (`time set 0/6000/12000/18000`), toggle rain (`weather`), heal and feed (`effect give`), toggle creative (`gamemode`).
  - The options button works like NEI's: the **N** button in JEI's bottom-left row opens the settings, and **Ctrl + click** on it cycles Recipe Mode, Utility Mode and Cheat Mode (its tooltip shows the mode: gold for Utility, red for Cheat). Recipe Mode shows no utility buttons, Utility Mode only the ones ticked in Inventory > Utilities (the Gamemodes row picks the modes the C button goes through, in Utility and Cheat Mode), Cheat Mode all of them. Bookmarks Panel Visibility is a saved setting (the bookmarks key and JEI's bookmarks button switch it).
  - Defaults that differ from NEI's: Cheat Mode (NEI: Cheat Mode, here Recipe Mode), REI Style Animation in Bookmarks, Show Recipe Tooltips in Right Panel, Highlight Present Item and Item Untranslator (NEI: on, here off), Tree Zoom without Ctrl (NEI: off, here on) and Bookmark Recipe With Count (NEI: off, here on).
  - Utility buttons (`cheatMode`, Settings > Inventory > Cheat Mode, off = Recipe Mode): a row of NEI's icon buttons above the bookmark panel for the same commands: rain, game mode (cycles survival, creative, adventure; the modes are picked in the Gamemodes row), dawn / noon / dusk / midnight, heal. Utility Mode shows the ones picked in Settings > Inventory > Utilities, Cheat Mode shows all. NEI's delete, magnet, enchant, potion and item buttons are not here (they need NEI's own server side). The icons are NEI's `nei_sprites.png`.
  - Other mods' buttons: the bookmark panel keeps clear of what other mods put on the inventory screen (FTB Quests, Teams and Utilities, Curios, ...). It reads the areas those mods register with JEI and, independently, the visible buttons on the screen itself (`ScreenAreas`), joins ones that touch into one box and moves around it (to the side where the panel keeps the most room, else below or above). The log line `Bookmark panel on <screen>: N area(s) from JEI, M widget(s) from the screen [x,y WxH ...]` says what it found. Something drawn without a button or a JEI area cannot be found; `bookmarkMarginTop` and `bookmarkMarginLeft` (Settings > Bookmarks Panel > Panel Margin Top / Left) push the panel away by hand for that. Clicks on empty parts of the panel go through to the screen below (a machine UI that reaches under it); only its buttons, page label, group strips and bookmarks take a click. The N button and its neighbours move right past any widget another mod put in JEI's button row (ATM9's Dark Mode button, for one). The panel's buttons use vanilla's button graphics (NEI's way), so resource packs and dark-mode mods restyle them too.
  - JEI's own bookmark button (`jeiBookmarksToPanel`, Settings > Bookmarks Panel): JEI has no API for its bookmark list, so `JeiBookmarks` finds JEI's `BookmarkList` by reflection (by class name, below the runtime), looks at it every tick (and right after each click or key press, so JEI never draws the new entry) and moves what JEI added into the panel: a recipe bookmark (the button on each recipe, or JEI's key over a recipe) becomes what JEI's own list shows for it: the recipe's result as one item with the recipe type's icon in its corner (the category's own icon, else its first crafting station, as JEI does: the crafting table for crafting recipes), whose tooltip says `[Hold "SHIFT" for recipe details]` and shows the recipe picture while Shift is held (only items from JEI's button look like this; an item that the bookmarks key saved with its recipe looks plain, as in NEI, and shows the recipe as `bookmarkRecipeTooltips` says); an item bookmark becomes a plain bookmark; JEI's list stays empty. Pressing JEI's button again for a recipe the panel has takes it out again (JEI's button itself never shows as lit). The panel always leaves JEI's bottom button row free (`JeiButtons.rowBand()`), and JEI's real button positions are read by reflection (JEI classes named `...Button`, log line `JEI's buttons in the bottom left found at ...`), so the "show bookmarks" click and this addon's own N button follow them wherever JEI puts them; without that the fixed bottom-left layout is assumed. An item from JEI's button shows the recipe picture only while Shift is held, whatever `bookmarkRecipeTooltips` says. Bookmarks made with JEI's button before 1.3.0 have no `j` and look plain; pressing JEI's button twice on the recipe brings them back as before. A fluid bookmark becomes one bucket of the fluid; recipes that no longer exist stay in JEI's list. If JEI's list is not found one warning is logged (`Could not move JEI's bookmarks ...`) and JEI keeps its own list. JEI's lookup history and item list areas are also kept clear by the panel now (`JeiAreas.history()` / `list()`).
  - JEI++ (`jei_plus_plus`) changes JEI's bookmark list, bookmark overlay and recipe buttons, the same things this addon works with (its recipe buttons sit on top of ours). When it is installed a chat message says so a few seconds after joining a world, once per game session; its `[Don't show again]` link (handled on the client, nothing is sent to the server) or `warnJeiPlusPlus` (Settings > Bookmarks Panel > Warn About JEI++) turns it off.
  - Mod name line: the addon's own tooltips (bookmark panel, craftables panel, crafting tree, recipe preview) end with the item's mod name like JEI's, unless the tooltip already has that line (another mod may add it).
  - Data Dumps (Settings > Tools > Data Dumps): items, blocks, potion effects, potions, entities, enchantments, biomes and JEI's item list as CSV files in `<game folder>/neiaddon/dumps`.
  - `itemUntranslator` (off): while the game is not in English, JEI's search also finds items by their English name. Read when JEI loads, so a change applies after the next JEI reload (rejoin the world).
  - Not ported: NEI's two toggles "bookmark items with recipe" / "recipe bookmark with count" (a bookmarked recipe here is a group of its own and is always added once), the mob spawner / chunk overlays, mouse-wheel item transfer between slots (vanilla has it), "ignore potion overlap".
- JEI's own bookmark overlay is switched off (it would be a second panel); the panel also appears on JEI's recipe screen. If JEI's internals change and this fails, a warning is logged and JEI's overlay stays.

## Added in 1.3.0 (not verified in game yet)
- **Ingredient directory** (NEI's): middle click on an ingredient slot of JEI's recipe screen that cycles through several
  items (a tag slot) opens a grid of all of them (9 x 6, mouse wheel scrolls). Left click or R shows an item's recipes, right
  click or U its uses; Esc or a click outside closes it. The bookmark and other item keys work on its items too.
- **Subsets** (NEI's `SubsetWidget`; GitHub #34, #37): the **S** button next to N (with "Subsets Widget Position" Top, an
  "Item Subsets" button at the top centre while the container leaves 20 px above it, else S) opens a tree of tags built
  from `ListHiding.entries()` once per JEI runtime: Mod (by namespace), Creative Tabs (each tab's display items), Blocks,
  Items (tool / sword / arrow tags, armor by slot, food, JEI's fluid entries, potions by effect category, brewing
  ingredients), Favorites.Manual (`Favorites.itemIds()`) and custom tags from `config/neiaddon/subsets/*.cfg`. Hovering a
  tag row opens its column beside it; left / right click shows / hides the tag or entry, a double click shows only that
  tag, Shift + click searches (`@mod`, `"%Tab"`, an item's name), Ctrl + click gives. Hidden keys (JEI type uid + unique
  id) are saved per world in `config/neiaddon/subsets-hidden/<world>.txt` and taken out of JEI's list through
  `ListHiding`, the addon's one record (shared with collapsible groups) of what it removes with JEI's
  `removeIngredientsAtRuntime` / `addIngredientsAtRuntime`; the full list stays readable (`StackIds`, the groups). The
  menu closes on any screen change (#37), a click outside, Esc or 10 idle ticks. "Subsets" off shows everything again
  and keeps the file. Not ported: NEI's `%` subset search (JEI owns `%`), Presets, Untranslated, Favorites.Generated
  (a recipe search per item).
- Item list page kept (1.4.0): `ListHiding.quietSearch()` sets JEI's search to `NO_MATCH` while many entries change at once, which sent JEI 15.59+ to page 1
  (`IngredientListOverlay.onFilterTextChanged` resets when the text goes from non-empty to empty). It now notes the overlay's page anchor
  (`getPageAnchorElement()`) and page number (`getPageDelegate().getPageNumber()`) first, and once the player's text is back restores the anchor
  (`setPageAnchorElement` + `updateLayoutKeepingPageAnchorVisible`), else steps `nextPage()` up to the page and stops at the last one (JEI 15.20 and 19.25
  have no anchor, so they use the page steps). All by reflection on the overlay's `contents` field; on a failure one log warning and no restore. Tested in game 2026-12-01 on `1.20.1` (JEI 15.74) and ATM9 Expert (JEI 15.59).
- **Collapsible item groups** (NEI's; `collapsibleItems`, Settings > Inventory, off by default): families of items show as one
  entry in JEI's item list, marked with a green "+" (an open group's shown entry has an orange "-"); the marker and
  tooltip show the group's open/closed state and sit on the entry that represents the group, Alt + click toggles that
  state (its tooltip names it) and that works during a search, where the list changes right away (GitHub #47).
  NEI-parity rules (its `ItemsPanelGrid` groups what the filter left): a closed group shows only the first of its
  members that passes JEI's current filter, so a narrowing search narrows that entry; and a group shows open for the
  search (no marker, Alt + click passes through to JEI) while the whole filtered list - every ingredient type,
  compared by JEI's own unique ids - is that one group's members, which ends when the text changes. Groups are in `config/neiaddon/collapsibleitems.cfg` (written with defaults
  for wool, carpets, beds, banners, candles, terracotta, concrete, glass, shulker boxes, dyes, spawn eggs, potions, tipped
  arrows and enchanted books): `Name = filter, filter`, a filter being an item tag (`#minecraft:wool`), a mod (`@ae2`) or an
  item id with `*` (`*:*_spawn_egg`); an item joins the first group that matches. JEI has no grouping, so the members that
  stay out are taken out of JEI's item list at runtime (JEI's `removeIngredientsAtRuntime`) and put back when a group
  opens or the setting is turned off; each time the search text changes the members go back in for one client tick so
  JEI's own `getFilteredIngredients` can say which of them match, then what stays out is removed again in the same
  tick (no flicker; the id pass costs some work per keystroke). If JEI's filtered list cannot be read the groups fall
  back to showing all their members while you search, and the tooltip says so. The file is read when a world is joined
  or the setting is turned on. Risk: some JEI versions or other mods may treat removed items as gone (for example recipe
  lookups of a hidden item from somewhere else); turn the setting off if anything goes missing.
- **Storage counts**: while an AE2 terminal or a Refined Storage grid (RS 1 on 1.20.1) is open, bookmarks
  show how many of the item the network holds (top left, cyan) and item tooltips get an "In storage: N" line. Read from the
  terminal's own client-side list by reflection; without such a mod, or if its internals changed, nothing is shown.
- **Older JEI** (1.20.1: 15.20 and newer, as in ATM9 and Monifactory; 1.21.1: 19.x, as in ATM10): where JEI has no recipe
  button API (`addRecipeButtonFactory`), the heart is drawn to the right of each recipe instead
  (through a recipe category decorator), with the same clicks and tooltips. JEI features that need newer internals (moving
  JEI's bookmarks, item aliases, JEI's button row) log one warning and stay off.
- **Tools in crafting chains** (1.3.1): in a chain's tooltip a tool is listed by the durability its crafts take (GregTech
  tools usually lose more than 1 per craft), not as one tool per recipe, with the number in blue; it is red when all the
  tools of that kind in the inventory together have less durability left. A worn tool counts as the same tool as a new one in the chain maths.
- **Give missing ingredients** (1.3.1, key `G`, "Give Missing Ingredients" in Controls): over a crafting-chain group's
  strip, in creative mode or cheat mode (only then is it listed in the group's hotkeys), gives what that chain is short
  of: the red ingredients of its Shift tooltip (the amounts plain Shift+C needs), so autocrafting can run. A tool short of
  durability is given as enough new tools to cover it. Uses the same giving as cheat-mode clicks (JEI's give, so the
  server decides; creative puts the items straight into the inventory), always into the inventory whatever JEI's give
  mode says; fluids are skipped. Since 1.3.5 it is not capped at 36 stacks: the whole plan is given, up to a safety ceiling of stacks per item (`JeiGive.ceiling`; config `giveMaxStacks`, default 1000, since 1.4.0), one packet per stack as before; in creative mode what doesn't fit is dropped at the player's feet (`giveCreative`, `handleCreativeModeItemDrop`). The EMI give (`EmiBridge`) follows the same rule.
- **NTM - Continuum fluids** (1.3.1): NTM shows each of its fluids in JEI's item list as a droplet item (`hbm:fluid_icon`);
  its builds before 26.2 also register the fluids with the game, so JEI listed each one a second time as a plain fluid.
  When the droplets are in the list, the plain `hbm` fluids are taken out of it once JEI has loaded (`NtmFluids`), so each
  fluid shows once, as on 26.2. Recipes still show the fluids where NTM puts them.
- **Cheat mode and the cursor** (1.3.1): a press the addon uses up (a cheat-mode give, a click on a bookmark) also keeps
  its release from the screen (`ReleaseGuard`), as JEI does, so an item put on the cursor stays there after the click.
  With an item on the cursor over JEI's list or the bookmark panel, in creative or cheat mode, a left click deletes it
  and a right click takes one off (NEI's HeldItemHandler; tooltip "Click to delete"; over JEI's list only when JEI's own
  cheat mode is off, since JEI then does it). A fluid bookmark is given as filled buckets (its amount in millibuckets,
  rounded up). A left click on a bookmarked recipe's result (or an item from JEI's recipe bookmark button) opens JEI's
  recipe screen with all the item's recipes as usual, turned to that recipe's category and page (by reflection; it
  stays on the first page if that fails).
- **Bookmark Scale** (`bookmarkScale`, Settings > Bookmarks Panel, 50 to 100 %, default 100): smaller bookmark slots, so
  more bookmarks (and big crafting chains) fit on one page.
- **Bookmark fixes** (1.3.1): the bookmarks key over the same item in two different recipes of JEI's recipe screen keeps
  two bookmarks (one per recipe); pressing it again in the same recipe removes that one (`Bookmarks.add/toggle` match
  the recipe too). **Bookmark Output as Recipe** (JEI's own option of that name, read by reflection; JEI versions
  without it, e.g. 15.20, keep bookmarking the item): the key over a recipe's result slot
  bookmarks the recipe the way JEI's own bookmark key does with that option (the output item carrying the recipe:
  the recipe type's icon in its corner, the recipe on Shift), and removes it when pressed again; ingredient slots are
  unchanged. Shift+key still saves the whole recipe.
  **Handler Icon Scale** (`bookmarkHandlerIconScale`, Bookmarks Panel, 50 to 200 %, default 100): size of the recipe
  type's icon in a bookmark's corner, never bigger than the slot.
- **Delete prompt** (1.3.1): while "Click to delete" shows over JEI's list, every other tooltip (JEI's tooltip of the
  ingredient under the mouse, fluids included) is held back (Forge/NeoForge `RenderTooltipEvent.Pre`, Fabric a mixin on
  `GuiGraphics.renderTooltipInternal`).
- **Recipe pictures and the cursor** (1.3.1): a recipe picture in a tooltip is drawn through `Pose.isolated` (1.20.1/1.21.1:
  flushed, in front of the tooltip, and the pose and depth state restored afterwards; 26.x: in a stratum of its own), so
  a recipe category that leaves pose or render state changed (GregTech machines) no longer draws the picture under the
  item or the following bookmarks over the item on the cursor. With an item on the cursor and the delete prompt showing
  over JEI's list, JEI's own item tooltip is emptied (`HeldItemDelete.onTooltip`) so only the prompt shows.
- **Item zoom keeps clear of the bottom controls** (1.4.0): the zoomed item, its name and the hint end 6 above the
  controls at the bottom of their side (the bookmark panel's page bar, or JEI's buttons and lookup history with the
  panel hidden; on the right the quantity field) and move up when they would reach them (`BookmarkPanel.controlsTop`).
  With no room even at the top, the hint is left out.
- **Item zoom stays under tooltips** (1.4.0): the zoomed item's middle is drawn at z 375 (`ItemZoom.DEPTH`,
  `Pose.TOOLTIP - 25`): in front of the item list and the bookmark panel (its items, counts and small text reach 350)
  and behind tooltips (400). The game draws an item 150 in front of the pose and the zoom scales only x and y, so a 3D
  model keeps about 10 of depth on each side of its middle; at 400 (`Pose.OVER` + 150, before) it cut through the
  tooltip. The name and the hint are drawn at the same depth (they were at 0, under the item list's icons).
- **JEI plugin uid** (1.4.0): `neiaddon_jei:main`, not the mod id. EMI skips the JEI plugin of every mod that has an
  EMI plugin, matched by this namespace, and the addon has both (see the EMI section below).
- **Autocrafting checks the result** (1.3.1): before the result is taken (shift-click, single clicks, grid top-up) its item
  is compared with the item the recipe makes. If another recipe with the same ingredients takes priority in the grid
  (a mod's copy of a vanilla tool), autocrafting gives up on the recipe, says so in chat (with both items' ids when
  their names are the same) and puts the grid back, instead of crafting the wrong item again and again. Only the item
  is compared, not its NBT.
- **Release note**: a few seconds after joining a world (once per game session) a chat message says this release is an
  ambitious one and asks for issues on GitHub (the word "GitHub" links to the issue tracker). Its `[Turn off this message]`
  link (handled on the client, nothing is sent to the server) or `releaseNote` (Settings > Inventory > Release Note in Chat)
  turns it off. For a later release that should show it again, rename the setting's key.
- **Apothic Attributes**: the bookmark panel keeps clear of its attributes panel on the inventory screen while it is open.

## Known limits
A plain item's NBT is saved for bookmarks (the `n=` column below), so its enchantments or potion type survive a restart; the recipe entries of a chain (results and ingredients) still keep only their id. The panel needs room for at least one 18px column left of the GUI; on narrow windows it hides. The creative inventory is no longer excluded. Collapsed groups show the non-ingredient items that fit on one row (as NEI). Not implemented from NEI: the Shift/Ctrl amount display modes of bookmark slots. Dragging only works on container screens, not JEI's recipe screen. The recipe tree uses the item that has a favorite recipe, else the first.

## License
Author: Iambda. Source: https://github.com/IambdaA/NEI-features-for-JEI

This addon is licensed under the GNU Lesser General Public License, version 3 or (at your option) any later version (`LICENSE.txt`). The recipe tree, the favorites, the crafting-chain maths (`neiaddon.chain`), the bookmark layout rules and the key behaviour are ports of GTNH NotEnoughItems (https://github.com/GTNewHorizons/NotEnoughItems, LGPL-3.0-or-later) by Chicken-Bones, GTNewHorizons and the NotEnoughItems contributors; they keep that license and credit.


## Panel behaviour notes

- **Hotkeys on Alt:** items (bookmark panel and JEI's item list) and groups show "Hold ALT for hotkeys"; holding Alt lists
  the keys that work, merged and sorted like NEI (`HotkeyTips.format`). Ctrl+C copies the item name, Ctrl+X the item id.
  Over an item of JEI's list: Shift+A bookmarks its favorite recipe, Shift+F saves its favorite recipe tree.
- **Not ported (no equivalent without NEI's server side or 1.7.10 systems):** the OreDictionary (Ctrl+D copies the item's
  tags instead) and recipe collapsing. Pull items (V) is ported.
- **JEI's two buttons at the bottom left:** the bookmark button shows or hides this addon's panel (JEI's own bookmark list is
  replaced). The history button works as in JEI; while the history list is on (left side) the panel leaves room for it.
  The JEI tooltip text of the bookmark button is replaced through `assets/jei/lang/en_us.json`.
- **No green highlight:** JEI paints every drop target green when an item is only hovered; the drop handler turns that off, so
  there is no highlight while dragging an item from JEI's list onto the panel either.
- **Quantity field:** a number box with + / - above JEI's search box (NEI's ItemQuantityField). 0 shows "One stack". It is the
  count of Ctrl+A over a JEI list item and the step of Ctrl+Alt+scroll in the panel. In cheat mode (JEI's, or this addon's
  Cheat Mode) a left click on an item of JEI's list gives that many (0: one stack) and a right click one (`JeiGive`: JEI's own
  give packet, so the server decides whether you may cheat; in creative mode the items are put into the inventory slots
  directly, as the creative screen does, because the game ignores the server's inventory updates while a creative tab other
  than the inventory is shown). A left click on a bookmark gives the bookmark's own amount when it
  is above 1, else this amount, as in NEI (NEI's bookmarks without an amount are 0, here they are 1). As in NEI, Shift+click
  on JEI's list shows recipes instead of giving, nothing is given while JEI's recipe screen is open, and R / U over a bookmark
  still show its recipes (Shift+click on a bookmark stays this addon's reorder). Wheel over it: 1, Shift 10, Ctrl 64.
  Stored in the addon's client config (`itemQuantity`). Its place is a guess at JEI's layout; JEI is asked to keep its item
  grid out of it through the extra-areas handler. With JEI's lookup history on, the history sits above the field: JEI has
  no API for that, so `JeiAreas.keepHistoryAbove` (each frame, after JEI's own layout) moves JEI's history and shrinks
  its item list through JEI's `updateBounds`, and checks the moved history keeps its size. If anything fails (one log
  warning), or the list would have no room left, JEI keeps its layout and the field goes above the history instead.

## Autocrafting (Shift+C)

Ported from NEI's `AutoCraftingManager` / `RecipeChainIterator` (`chain/ChainIterator`, `chain/ChainAutocraft`, tested by
`tools/AutoCraftCheck.java`). Over a crafting-chain group handle it crafts the whole chain, over a recipe's result in the
panel just that recipe, over an item that has a favorite recipe one run of it. Plain Shift+C crafts only what the
inventory is missing; Ctrl (Ctrl+Shift+C) crafts the wanted amount again even if the inventory holds it (GitHub issue
#46; NEI has the Ctrl rule the other way round). Rebind it under Controls ("Craft Items").

Unlike NEI (client-side clicks) each craft uses JEI's recipe transfer to fill the grid, then shift-clicks the result slot,
one step per client tick. So: it needs an open screen with a crafting grid (inventory 2x2 or crafting table), JEI must be on
the server in multiplayer, while more than one run of a recipe is wanted it fills the grid with as many sets as fit (JEI's "max" transfer) and
shift-clicks once, counting the runs done from what the grid lost once the server has answered (the menu's state id moved:
this side's own guess of the click is never counted); when a full grid would make more than is wanted, the rest
of that recipe goes one set at a time (JEI only transfers one set or all that fit, so the last runs of a recipe are still
slow). Since 1.3.5 the grid is always filled (the Faster Autocrafting switch, `autocraftingFast`, is gone; see Autocrafting Speed below)
and the result clicked once per wanted run: each click waits for the server and must have used exactly one set, the
cursor is emptied into the inventory when the next result would not fit on it, and anything unexpected stops it. At the
end, and whenever it stops on its own, the cursor and the grid are put back into the inventory, one checked click at a
time. Recipes with a tool (an item of one per stack that wears instead of being used up: GregTech's hammers, files,
saws...) get only one set from JEI's transfer, so the other grid slots are then topped up from the inventory, one right
click per item, to exactly as many sets as are wanted (at most what the tool's durability, the stack sizes and the
inventory allow; whole or half stacks where they fit, single items for the rest; all those clicks go out at once and
the server's grid is then fetched once), and one shift-click crafts them; the crafts are counted from the other slots (the tool only wears). When
a tool breaks, the next transfer takes another one of its kind from the inventory. It works at any crafting table JEI can move crafting recipes into (1.3.1): besides vanilla's, for example Tinkers'
Crafting Station or Sophisticated Storage's crafting upgrade (`CraftSlots`: the result slot is the game's kind or one
that looks like it; the grid is found from a crafting container, the screen's own recipe slots, or JEI's transfer info;
without a grid it crafts one set at a time). Sophisticated Storage's crafting upgrade keeps its grid and
result slot outside the menu's slot list (clicks still reach them by index): `CraftSlots.upgradeSlots` reads them from
the menu's open crafting upgrade (`getUpgradeContainers()`, else the first one, as its JEI transfer picks), and
autocrafting by clicks turns that upgrade's refill off for the run and back on at its end: `CraftSlots.setRefillsGrid` calls Sophisticated's own
`setRefillCraftingGrid(false)` (the setter of its checkbox, which also syncs to the server) and the run starts once
`shouldRefillCraftingGrid()` reads false, since an upgrade that keeps refilling the grid would keep crafting from the storage and the clicks
could not count the crafts. `Runner.stop()` puts the refill back, whichever way the run ends; when the menu is already gone, a chat line says the
refill was left off. When the class or a method is missing, the toggle never reads off or anything throws, autocrafting refuses to start with a
chat line as before. The server path crafts there as before. Not tested in game on 1.20.1. Leftovers (`GIVE_BACK`, after the
cleanup): once the first sync is done, the counts of the table's own storage (slots not on the player's inventory, not
the grid or the result) and of the player's main inventory are noted; at the end, per item, what the storage gave up
(but no more than the player gained) is moved back with checked clicks, into the slots it came from, else a slot of
the same kind (class, container and item handler) holding it or empty; the rest of a picked-up stack goes back to its
slot; at most 200 clicks. It is needed because JEI clears the grid into its transfer info's inventory slots in order,
and Tinkers lists the player's first. Items are told apart by id only, so when an item was both taken from the storage
and crafted, the storage gets back up to what it gave. Items crafted on the way (results of the chain's recipes that
were not asked for) all go into the storage slots the crafting took from; the player keeps the asked-for amount of the chain's
top recipes' results (only leftovers of those items beyond it go back). A second pass (`reclaiming`) then moves to the player what the storage gained:
all of the asked-for items, and of anything else no more than the player lost (the player's own tools, which a
Sophisticated storage takes from the grid's shift-click), into the slot each came from first. The give-back runs
whenever the table has storage slots, also when they were empty at the start. Verified in game on 1.20.1 (ATM9 Expert, Forge: Tinkers with the old Faster Autocrafting switch on and off, Sophisticated, the refill refusal, the vanilla table; 1.20.1 Fabric: the vanilla
table) and 1.21.1 (ATM10, NeoForge: Sophisticated, the vanilla table); not on 1.21.1 Fabric, 26.1.2 and 26.2.

Server-side crafting at Tinkers' Crafting Station (1.3.5: all four trees; tested in game on 1.20.1 Forge with no chest
beside the station only, the side-chest case is not tested in game): when the server has the addon, the station's own
take crafts each batch on the server, as the vanilla table does, instead of the client clicking. The server finds the
station by its class name and crafts when the menu has the station's nine grid slots and its result slot. The player's
36 slots are the menu's slots whose container is the player's inventory, so they need not come right after the result:
with a single chest beside the station the menu is 73 slots, grid 0-8, result 9, the chest 10-36, the player 37-72.
Every other slot after the result is the side inventory (a chest, a double chest or another mod's inventory), which is
storage, as Sophisticated's is: the fill takes ingredients from it after the player's inventory, the grid's leftovers go
back into it, and the result is counted in the player's inventory and the chest together. A menu without exactly 36
player slots makes the station `UNSUPPORTED_MENU`, and the client clicks. The layout was seen in one game run
(Tinkers 3.12.1, All the Mods 9 Expert); the chest case is not tested in game with this code yet. Before each take the server checks that the station's grid gives the recipe's result, tags and count included,
and afterwards that the inventory and the chest together gained that count once per craft. If the grid and the recipe
disagree on the first craft of a request, the answer is `UNSUPPORTED_MENU` and the client clicks. A later disagreement
(`RESULT_CHANGED`) or a missing ingredient ends the visit as it does for vanilla tables. An error (`ERROR`) puts the
grid back into the inventory and the client clicks from there. An older server answers `UNSUPPORTED_MENU` too, so the
client clicks as well.

Server-side crafting at AE2 crafting terminals (1.3.5: all four trees; tested in game on 1.20.1 Forge): when the server has the addon, a
terminal whose menu is AE2's `CraftingTermMenu` (or a subclass, such as AE2WTLib's wireless one) is crafted on the server
too, one craft per step. `Ae2CraftServer` finds it by class name and reads AE2's grid, result slot and fill packet by
reflection. The server crafts only when the menu has the nine grid slots, one result slot, a network node and an empty
cursor; any other menu makes the client click (`UNSUPPORTED_MENU`). Each step fills the grid with AE2's own fill packet
(the network first, then the player's inventory), takes one craft with AE2's craft action, and checks that the player's
inventory gained the result's count. AE2's fill reads the network's cached inventory, which is stale within a tick, so
before each fill the server moves the grid's items into the player's inventory. The server ignores the chain's preferred items on this path, because AE2's fill picks
its own items. The client skips the store of the inventory's ingredients into the network on this path. An error after a craft
was sent is answered `ERROR` and the client clicks from there. The grid is left as AE2 left it, and the client clears it
at the end of the run as before.

Server-side crafting at Sophisticated Storage's crafting upgrade (1.3.5: all four trees; tested in game on 1.20.1 Forge): when the server
has the addon, a storage menu with exactly one crafting upgrade is crafted on the server too, one craft per step, also
when the upgrade refills its grid from the storage. The server finds the menu and the upgrade by class name and reads
the upgrade's nine grid cells and its result by reflection; the menu's other slots that are not the player's are the
storage.
Each step fills the empty cells from the player's inventory first and then the storage. Each grid write goes to the
upgrade's item handler without the upgrade's recipe lookup (slow when done per write), and one normal write afterwards
recomputes the result. It checks the grid against the
recipe and the result slot before each take, and takes one craft with the menu's own shift-click of the result. The grid
goes back at the end of the step, into the inventory first and then the storage. Clicks cannot count the crafts of an
upgrade that refills its grid, so when the server path gives up (the server lacks the addon, an answer of `UNSUPPORTED_MENU` or `ERROR`,
a missed answer, a chain give-up, a visit with no vanilla recipe) and the refill is on, the client turns the refill off, waits for it to read
off (`Phase.REFILL_WAIT`, `ServerPath.clicksAfterServer`) and goes on by clicks; `stop()` puts it back. Only when the refill cannot be turned
off does the run stop, with a chat line that names the refill option.

Server-side crafting at Ars Nouveau's crafting lectern (1.3.5: all four trees; tested in game on 1.20.1 Forge): when the server has the
addon, the lectern's terminal (`CraftingTerminalMenu`, or a subclass) is crafted on the server: each craft of a step is
one vanilla take, up to the request's count, and the chain's preferred items go with the request. `CraftServer` finds
the menu by class name, the tile (`CraftingLecternTile`, the menu's `te` field) by reflection, and checks that slot 0 is
the result over the tile's result container, that slots 1-9 are the tile's 3x3 cells in order, that the other 36 are the
player's, and that they are all active: the expanded view turns them off, and any other layout makes the client click
(`UNSUPPORTED_MENU`). Each step runs the lectern's own fill (its JEI transfer's method) when the grid does not make the
recipe's result, with each cell's ingredient items, the chosen first; the lectern orders them by its own storage counts,
so the chosen item is a preference only. It then checks the grid against the recipe and the result, and takes one craft
with the vanilla take. The lectern's result slot crafts on that take, but only when its current recipe is this one
(otherwise the result would come for nothing), so the server checks that before the take. An error after the take's
craft started is `ERROR`; a failure before it is `UNSUPPORTED_MENU` and the client clicks. The lectern's own fill first
clears the grid into its storage and drops at the lectern what doesn't fit (everything, with no storage linked), so
the server moves the grid to the player before each lectern fill (the step stops with `INVENTORY_FULL` if anything
stays) and again when each lectern step ends. A shift-click on a lectern grid cell pushes into its storage and keeps
the rest in the cell. No selected tab (`selectedTab` null, meaning all tabs) is accepted. The client counts the lectern's storage (the selected tab's stored
items, `itemList`) in the inventory on both paths, by reflection.

Whole chains on the server (1.3.5: all four trees; tested on 1.20.1 Forge): when the server has the chain channel too, a run
predicts its whole chain at its first pick. `chain/ChainPredict` walks a second `ChainAutocraft` (the planner) against
a simulated inventory: each recipe's craft takes the chain's own per-craft amounts of the items it chose (tools stay,
the leftover of a used item comes back, the results go in). The walk ends at the end of the chain, at the first recipe
the server cannot craft (no vanilla recipe at the open grid), or at a cap (1024 pieces, 16384 crafts). The pieces go
to the server in requests of at most 256 steps and 2048 crafts, every step at most 64 (`Craft.CraftChainRequest`). The
channel is its own: a `SimpleChannel` on Forge (`neiaddon:craft_chain`), two ids on Fabric
(`neiaddon:craft_chain_request` and `_result`), so an older server reports it missing and gets the one-recipe requests.
The server crafts the steps in order in one tick with the one-recipe code (`CraftServer.Job`, one per step) and
answers one entry per step it ran; it stops at the first step that is not DONE. The client replays that answer on the
real walker: the walker's host is swapped to a second simulated host holding the predicted counts, each step is
credited its crafts from the answer, and at the step that stopped the host goes back to the real inventory and the
step is handled as a one-recipe answer is (defer, abandon, give up, or clicks). The predicted pieces after it are
dropped, and the run goes on one recipe at a time. A busy answer resends the whole request; no answer within 200
ticks, or an answer that does not fit the request, falls back to clicks. A lost answer leaves the crafts the server
made uncredited, as it does for one recipe. `tools/AutoCraftCheck.java` checks that the prediction is the step-by-step
walk, that a replay with a partial answer leaves the walker where the step-by-step walk with the same counts does, and
that a deferred recipe comes back later in the run.

Autocrafting Speed (1.3.5, `autocraft/Speed`; setting `autocraftingCraftsPerTick` in `neiaddon-client.toml`, Settings >
Inventory "Autocrafting Speed", 0 to 4096, 0 = no limit, the default): the most crafts one client tick may ask for, over every
path. `Runner.onTick` resets the count each tick (a tick runs up to three phase steps); a path asks `Speed.fits` before it
sends crafts and calls `Speed.spend` when it does. A request bigger than the setting (lowered in the middle of a run)
goes out on a tick that has asked for nothing yet, so a run never waits forever. It replaces Faster Autocrafting
(`autocraftingFast`): batching is always on, and the old line in an existing `neiaddon-client.toml` is ignored and
dropped on the next save. On the click path a full fill holds up to a stack of sets, so a limit from 1 to 63 fills
one set at a time (`ClickPath`, the `speed` check) and a grid with more sets than the limit is crafted by cursor picks;
a tool recipe's top-up is capped by the limit (`Cleanup`). On the server path a limit below a planned step's crafts
drops the chain plan (one recipe per request), and an AE2 stack craft needs `Speed.allowed` to cover the stack.

Server time limit (1.3.5, `ServerConfig`): `config/neiaddon-server.toml`, key `autocraftMillisPerTick` (0 to 1000, default 0 =
no limit), the most server time one player's autocrafting request may use per tick. `ConfigSpec.Builder.build(String)`
builds a spec for another file; `build()` is still the client file. `ServerConfig` is common code that a dedicated
server loads (no client classes), and it reads its file on the first craft request and again when the file's last-modified
time changes (`limitNanos` calls `ConfigSpec.reloadIfChanged`, which checks the file at most once a second; a setting
that doesn't parse keeps its old value and logs a warning, a removed setting goes back to its default, and a file that
can't be read keeps every value). `CraftServer.craftSteps` checks the time
before each step: when the limit is used up and at least one step has run it stops and answers only the steps it ran, and
the client sends the rest in its next request. A step is up to 64 crafts of one recipe, so a request can go over a small
limit by one step. No packet field was added, so an older client on a limited server crafts by clicks.

Code split and `GridMath` (1.3.5): the click path's state machine, once in `AutoCraft`, is the package `neiaddon.autocraft`:
`Runner` (start, stop, the phase machine, one step per tick), `Run` (the run's static state and constants), `ClickPath` (the
grid fill through JEI's transfer, shift-clicks and cursor picks), `ServerPath` (one-recipe and chain requests and their
answers), `Ae2Path` (the AE2 terminal route), `Cleanup` (end of a run, the give-back, the layout restore, a batch's tool
top-up), `ToolCells` (tool recipes), `Visits` (one recipe visit: crafted, deferred, skipped or given up, and what chat
says), `Counting` (crafts counted from the grid and the answers) and `Speed`. `AutoCraft` stays as the small entry point.
`chain/GridMath` holds the click path's pure decisions: grid sizes, where a recipe sits in the 3x3 grid, which cell a
missing tool goes to, and how big a burst of result clicks is. `tools/AutoCraftLogicCheck.java` tests them without
Minecraft classes, against values worked out by hand from the code before the split.

AE2 terminal on the server (1.3.5): before each fill the grid's items go into the network (`CraftServer.gridToNetwork`;
what the network refuses goes to the player's main slots, and what fits nowhere back into its cell), and the network's view is
refreshed first (`Ae2CraftServer.refreshNetworkView`), because AE2 fills from a cached copy that is stale within a tick. Without
network storage or a view that can be refreshed it moves the grid into the inventory as before (`gridToInventory`). Each result
goes into the network first and into the inventory only when the network can't take it (`stowCarried`, `intoNetwork`);
what fits nowhere is dropped at the player's feet. The room check before a craft counts both: it stops with `INVENTORY_FULL`
only when the inventory's free room plus what the network would take (simulated) is below the result's count, and then
logs why (`logAe2NoRoom`). A network call that throws is read back, so nothing is lost or duplicated.

AE2 crafting terminals (1.3.3, `Ae2Crafting`, by reflection on AE2 15 names; a reflection failure logs one warning, lets a
run in progress clean up, and keeps new runs in terminals from starting):
the menu is one whose class extends `appeng.menu.me.items.CraftingTermMenu` (wireless terminals too, by class; not
tested), its grid the `CraftingMatrixSlot`s and its result exactly a `CraftingTermSlot` (the pattern terminal's output
extends it and is not a crafting result). The network's items (read from the screen's `repo` entries) count as
inventory; when the grid or the items cannot be read, autocrafting refuses to start with a chat line. The grid is filled one set at a time by the recipe's transfer (AE2's own, through JEI or EMI), and
each wanted craft is one `InventoryActionPacket(CRAFT_ITEM)` onto the cursor (a click through the screen would read
Shift and craft a stack); AE2 refills the grid from the network after each craft, so a craft is counted when the cursor
grew by one result. An empty result slot means the network ran out; the rest of the recipe is left to the chain. The
cursor is put away when the next result would not fit. What the chain makes on the way (`ae2ToNetwork`: not one of the
items asked for, by item without the subtype) goes into the network first, because AE2 refills the grid from the network
only (left in the inventory, a recipe's next ingredients never reached the grid and the inventory filled up). The put is
the terminal's own, as when the player clicks the empty space of its item grid with a stack held (`MEStorageScreen`
calls `MEStorageMenu.handleInteraction(-1, PICKUP_OR_SET_DOWN)`, which the client sends as
`MEInteractionPacket(containerId, -1, PICKUP_OR_SET_DOWN)`; `Ae2Crafting.putCarriedIntoNetwork`); the cursor is then
waited on to change. When the network refuses a stack three times in a row it goes into the inventory (`ae2Landed`: that
item then skips the network for the rest of the run; the count starts again for the next stack). The items asked for go
into the inventory (a stack of the same item with room first, then an empty slot, as everywhere in `inventorySlotFor`),
and into the network when there is no room. An item that is asked for and also an ingredient of another recipe of the
chain stays in the inventory (not refilled from there). The run stops with the stack on the cursor only when neither the
network nor the inventory takes it. Before a recipe's transfer, one
craft's ingredients (`ChainItem.factor` per run, the options of each slot plus the item; slots with the fewest options
take theirs first) must be in the inventory, the network and the grid together, else the recipe is skipped with a log
line (once per run). Fluids (also NTM's millibucket items) are not checked there (they are not in the grid). Tools are
checked apart, by item in any wear (`ae2MissingTool`; a worn tool's id differs from the recipe's): a recipe whose tool
is nowhere in the inventory, the network or the grid waits, so a tool the chain makes later is made first (tried without
it, the grid made something else, e.g. Steel Nugget for Steel Rod without the file, and the recipe was skipped for the
run). A transfer AE2 refuses (its handler refuses only when it finds every slot missing; seen right after a put into the
network) is asked once more after `AE2_RETRY_TICKS` (10) before the recipe is given up for this pass; the log line says
why (`whyNot`). The end-of-run line names a tool that is nowhere in the inventory, the network or the grid. When the
grid makes another item (`wrongResult`), AE2 does not stop: nothing is crafted, the grid is cleared into the network
(`clearCraftingGrid()`, then waited on to go empty), the recipe is skipped for the rest of the run, and chat names the
ingredients the grid lacks (compared with one craft's ingredients; a tool by item, any wear), also when the run stops
early. Putting the cursor away while clearing gives up after three tries without a change and stops with a chat line
(the grid is left as it is, and the inventory layout is not restored). The end-of-run tool line also counts the cursor,
and is left out when the network's items can't be read. The ingredient check, the skip and the put into the network are
not verified in game. The cleanup calls the menu's `clearCraftingGrid()` (the grid goes back into the network) and waits
for an empty grid (if it stays filled, chat says items were left in the grid); there is no give-back.
`CraftSlots.isResult` now knows the terminal's output, so it is no longer counted as inventory by the panel, hearts,
tree and tool lookups (as a vanilla result slot isn't). After a failure Shift+C is still offered in a terminal and
refused with the chat line. Verified in game on 1.20.1 (ATM9
Expert, AE2 15.4.12 with EMI: logs to pickaxe from the network and the inventory); not without EMI.
Recipes JEI cannot transfer (furnaces,
machines) are skipped. With Restore Inventory Layout (`autocraftingRestoreLayout`, Settings > Inventory, off by
default) the items that were in the inventory when autocrafting started are then moved back to their old slots, one checked
click at a time (a slot is only taken from when it does not already hold its own item; at most 120 clicks); crafted items
stay where they landed and a slot whose item was used up is left as it is. Before it starts, and once more for a recipe whose transfer did nothing, it has the server send the whole screen
(a shift-click on an empty slot with a state id the server does not have), so JEI's transfer never picks an item that
is only shown on this side. It stops when the screen closes or the result will not move (inventory full). Not verified in game.

## Chat links (Ctrl+L)

Ported from NEI's `BookmarkPayload` / `NEIServerUtils.sendChatItemLink` / `CommandBookmarkAdd` (`Share`, `ShareClient`,
`Bookmarks.share*` / `importShared`). Ctrl+L over a group handle sends the group, over an item sends the item (amount =
the list quantity or the bookmark's amount), Ctrl+Shift+L sends a recipe (a panel recipe's result, the recipe under the
mouse on the JEI recipe screen, or a list item's favorite recipe). The client sends the payload to the server, which
broadcasts "<name> Click to add bookmark: [item]" and hands every client the payload; clicking the link is caught by the addon
(`ShareClient.onMousePressed`; Minecraft's own click did nothing here) and imports it. Typing `/neiaddon_bookmark` (a server
command, optionally with an id) imports too (groups keep how they were shown, a recipe that is already in the default group
is not added again, plain items add to the existing amount). The last 64 links are kept per client, like NEI.

**The addon must be installed on the server** (it is now a normal mod on both sides; the channel is optional, so players or
servers without it still connect, they just cannot share). Singleplayer works. Item links do not carry NEI's attached recipe
id (there is no such thing as a plain item with a recipe here). Not verified in game.

## Pull items (V)

Ported from NEI's `BookmarkPanel.pullBookmarkItems`, `DefaultBookmarkContainerHandler` and `FastTransferManager`
(`Pull`, the maths in `chain/ChainPull`, tested by `tools/PullCheck.java`). With a chest open: V over a group handle pulls
the items of the group (a crafting chain pulls the raw materials it needs that the chest holds, the chest's items being
used before anything is made), V over a bookmark pulls it at its amount, V over any other item (list, inventory, recipe
screen) pulls the quantity field's amount of it. Shift+V only pulls what the inventory is missing. The "P" button right
of the bookmark page arrows pulls everything of the ungrouped items.

Like NEI it only works in a chest (`ContainerScreen`; the last 36 menu slots are the inventory). Whole stacks go with one
shift-click, parts are picked up and placed one by one into the slot a shift-click would use (NEI does it with three clicks
per item). Items are matched by registry id. Not verified in game.


## Collapsed recipes, tag slots, collapsing the ungrouped items

- Collapsed recipes and recipe relations are a port of NEI's RecipeChainDetails / BookmarkGridGenerator branch for collapsed recipes (ChainDetails, BookmarkPanel.buildCells, Bookmarks.toggleCollapsedRecipe/removeSlot). Items of merged slots sort by item id (NEI uses its configurable ItemSorter). Dragging, Shift+Remove and Ctrl+scroll treat the collapsed recipe and the recipes it swallows as one. Saved per group in bookmarks.txt and in chat links.
- Not checked in game: all of this was only compiled against stand-in classes and run through the layout/maths checks (tools/LayoutCheck, CollapseCheck).


## Crafting tree (T over a crafting-chain group, or T over a recipe heart)

Port of NEI's `GuiCraftingTree`. The pure parts are in `chain/` (`TreeMath`, `TreeGraph`, `TreeLayout`, `TreeCamera`,
`TreeStats`, `TreeStatsLayout`, `ReadableNumber`, tested by `tools/TreeCheck.java`); the window is `CraftingTreeScreen`
(with `TreeDraw` for the texture pieces, `TreeState` for the settings and the per-group view, `TreeRecipes` for the
picking a recipe in JEI's recipe screen).

- Drag pans, wheel scrolls (Shift sideways), Ctrl+wheel zooms (config `treeZoomWithoutCtrl` = zoom without Ctrl).
- Click an item: recipes (LMB) / usages (RMB), R and U too. A click on a node with children remembers it (`ui.replaceRecipeNode`); the
  next recipe you pick in JEI (its heart, see Recipe tree above) replaces that node's recipes with it. A usages lookup
  picks for the same node, but the recipe rarely makes that node's item, so the heart's selected result is favored instead.
  A lookup from the stats panel (no node) replaces nothing, unless a node was clicked before and not yet replaced.
  Leaf nodes (no children, so no `replaceRecipeNode`) and stats-panel recipe lookups: the pick is for the item looked up
  (`CraftingTreeScreen.lookup` passes `RecipeData.idOf(stack)` to `TreeRecipes.lookup` for a recipes lookup, null for usages,
  and `TreeRecipes.waitingItemId()` returns it, then the replaced node's item, then null).
- Esc on the recipe screen a lookup opened goes back to the tree. Under EMI, after the lookup opened EMI's
  recipe screen, `EmiHistoryReturn.putTreeBelow` replaces the one history entry EMI made (the inventory the recipe screen
  returns to, `RecipeScreen.old`) with the tree, so Esc, E and EMI's back key return to the tree; any other history shape is
  left alone. `CraftingTreeScreen.init` calls `EmiHistoryReturn.removeTree` (next to `TreeRecipes.stopWaiting`) when the tree
  is shown again, which removes the tree and the entries after it from EMI's history, so the recipe screen above it does not
  return into the tree a second time. Under JEI the lookup reuses JEI's one `RecipesGui`, which keeps the tree as its
  `parentScreen`; a tree opened from that screen keeps the screen's own `parentScreen` (read in the constructor), and
  `restoreJeiParent` (from `onClose` and the group-gone branch of `init`) puts it back before the screen is shown, so Esc
  on JEI's screen goes to where it went before. Both paths degrade with one warning.
- Alt+click collapses/expands the recipe, click on the little arrow folds the branch, the badge shows the recipe type
  and turns into a delete button (removes the recipe and the recipes only it needed).
- Ctrl+wheel over a top item changes its amount (Ctrl+Alt+wheel by the quantity field's step), Shift+wheel over a tag
  slot switches the item.
- Toolbar: inventory snapshot, fit to view, collapse mode (expanded / collapse resolved / collapse all), stats panel,
  stats sections, send group to chat. Settings are saved in `config/neiaddon/crafting_tree.properties`
  (NEI keeps them in the world data).
- `FinishedSteps` (display only): with the collapse mode on SMART and the group a crafting chain that counts the inventory
  (`GroupMeta.crafting` or `TreeState.useInventorySnapshot()`), it builds the group's tree headless the way
  `CraftingTreeScreen.rebuildTree` does (`TreeMath` over `Bookmarks.chainItems`, `initialItems` from `readInventory()`,
  `TreeGraph.rebuild`). A node is hidden when a non-root ancestor is folded (has children, none still needing crafting, as in
  `updateCollapsedItems`), and a recipe is hidden when every node with it is. `BookmarkPanel.buildCells` skips the entries of
  the hidden recipes (also inside a collapsed-recipe block). The result is cached per page and group, rebuilt when the chain
  maths, collapsed recipes, collapse mode, snapshot or crafting setting change, and at most every 20 client ticks
  (`McCompat.guiTicks`). A failure logs one warning and hides nothing. Nothing in the bookmark file, the group's amounts, the
  tooltips or the tree screen changes. Not verified in game.
- Crafting mode (toolbar button after the inventory snapshot, crafting table item; no sprite of the texture fits): `GroupMeta.crafting`
  is the last field of the bookmark file's `meta` line (after the collapsed recipes; `split("\t", -1)` keeps an empty
  collapsed-recipes field, and a line without the field reads as off; older versions ignore it). Not in `sharePayload`. While on,
  `inventoryLive()` counts the inventory as the snapshot does (`slotSprite`'s snapshot flag, the stats icons, the node tooltip),
  and `tick()` (Screen's tick, every client tick) re-reads it every `LIVE_TICKS` (20) ticks and calls `inventoryChanged()` only
  when the counts differ: a rebuild that keeps the camera, then the search matches are found again. Not verified in game.
- Stats panel: ingredients, crafting, results, handlers; click a slot to highlight it in the tree (Shift = previous,
  RMB clears).
- A node's pick (middle click chooser or Shift + wheel) changes that node's entry only (`Bookmarks.setOptionForNode` /
  `cycleOptionForNode`, user's call 2026-12-01); the replaced item is noted, and its sub-recipe stays while another node
  still takes it (`staleSubRecipes`' taken-back test). ModelCheck: "node pick, one node only". Tested in game 2026-12-01
  (`1.20.1`, wooden pickaxe + stick group: middle click and Shift + wheel changed one planks node; the bottom bar changed
  the stick's planks only).
- Middle click on an ingredient or craft slot of the stats panel: `IngredientDirectory.openSelectForItem` lists the options of the tree's slots that take the item (union); a pick goes to `Bookmarks.setOptionForItem` (every slot taking it, one save) and `CraftingTreeScreen.itemPickApplied` rebuilds the tree. Ctrl sets the default per option set. Tested in game 2026-12-01 (`1.20.1`, chest tree: oak -> birch planks in node and bar, kept after reopening).
- Search box: words must be in the item's name or id, `@mod`, `$tag`. NEI's search language is NOT ported.
- Not ported: the screenshot button, fluids. Container items (a bucket left behind, a tool that comes back worn) are in the chain maths and tree: a tool node shows its amount as `~n` in orange, and what is left behind is listed under Remainders in the stats panel. GregTech tool stats are not read.
- Chanced outputs (1.4.0): a result that drops only with a chance below 100% is its own `chanced` part (`RecipeShape` slot and alt flag, `RecipeData.Part.chanced`;
  never merged with a guaranteed result of the same item) and no producer in `ChainMath`: `resultsByRecipe`, the multiplier maths, byproducts and
  leftovers skip it, and an item whose only result is chanced counts as missing there. It is detected from `IRecipeSlotDrawable.getTooltip()` lines whose translation key is one of Create's, Farmer's Delight's, GregTech's or CoFH's chance keys, or any key containing
`chance` (not ending `_nc`, not `occultism.jei.miner.chance`) whose first number is below 100; EMI: `EmiStack.getChance() < 1f`.
  Mekanism's sawmill, Immersive Engineering's crusher and arc furnace and Ars Nouveau's crush draw their chance themselves and stay counted. Bookmark files
  mark the result with a `c` column (written last, only when set; older files load as not chanced). The tree's recipe tooltip (Shift) adds
  `neiaddon.tree.items.chanced` ("Chance, not counted"). Tested in game 2026-12-01 on `1.20.1` (GregTech ore grinding) and ATM9 Expert (Create crushing).
- Not checked in game: only compiled against stand-in classes and run through the maths checks. Risks: item and texture
  drawing under the pose scale, the heart's JEI button factory, the inventory snapshot read from the open menu, the
  recipe picture in the badge tooltip.


## EMI (optional, 1.20.1)

- EMI's API is a compile-only dependency of each loader (`emi_version` in gradle.properties); nothing needs EMI at run time. Without EMI no EMI class is loaded.
- EMI skips the JEI plugin of every mod that has an EMI plugin (its `PluginCallerMixin`, matched by the JEI plugin uid's
  namespace against the mod ids from `@EmiEntrypoint` / the `"emi"` entrypoint; same in 1.1.22 and on Fabric). So the
  JEI plugin uid is `neiaddon_jei:main`, not `neiaddon:main`. With `neiaddon:main` the addon got no JEI runtime under EMI
  and nothing that reads the hovered item worked.
- Only the `neiaddon.emi` package uses EMI's types, and only once EMI has loaded `neiaddon.emi.NeiAddonEmiPlugin` itself: Forge through the `@EmiEntrypoint` annotation, Fabric through the `"emi"` entrypoint in fabric.mod.json. `neiaddon.EmiCompat` (no EMI types) holds the hooks it sets.
- Exclusion area: the left column while the bookmark panel is shown (`BookmarkPanel.emiArea`: x 0 to the column's right edge, the full screen height), the quantity field and the craftables panel (`EmiCompat.areas`, each source guarded on its own), so EMI's sidebars are placed around them. EMI's left sidebar (favorites, by default) gets no room at all while the panel is shown, not even a strip above or beside it when another mod's buttons push the panel down; it comes back with B. EMI's own bottom-left buttons are fixed widgets, not moved by exclusion areas. `BookmarkPanel.extraAreas()` stays empty: JEI must not get the panel's area.
- EMI's layout (`emi.EmiLayout`, reads the internal `dev.emi.emi.screen.EmiScreenManager` by reflection through `EmiCompat.layout`): the item list grid (`getSearchPanel().space`: `tx`, `ty` in pixels, `tw`, `th` in 18 px slots; none while the panel's `isVisible()` is false), the search box (`search`) and the bottom-left buttons (`emi`, `tree`, read as vanilla `AbstractWidget`s). Used only when JEI's own list area is missing (`JeiAreas.list()` null, which is the case under EMI): the quantity field takes the item list's x and width and sits on the bottom row, or just above EMI's search box when that box is under the list; the N and S buttons follow EMI's last shown button at its y. A failure, at setup or later, clears the hook with one warning and both go back to their places without EMI.
- EMI note (`EmiNote`, like `ReleaseNote`): with EMI installed, a chat message a few seconds after joining (after the release note) says the addon works with EMI and links the issues page; its "turn off" link runs `/neiaddon_hide_emi_note`, caught in `ShareClient`, and clears `emiNote`.
- EMI favorites into bookmarks (issue 25): EMI reads A in a `KeyboardHandler` mixin before any screen key event, so over EMI's lists A makes an EMI favorite before the addon sees the key. While the bookmark panel is shown (`BookmarkPanel.supports`, not `isHidden`, and `isActive`, the panel's state at its last drawn frame, so not when the window has no room for it), `EmiCompat.onTick` (END) calls `EmiCompat.favoritesTick`, which `EmiBridge.favoritesTick` answers: each favorite of `dev.emi.emi.runtime.EmiFavorites.favorites` that was not there on the last tick and has no recipe context (`EmiFavorite.getRecipe() == null`) becomes a bookmark: its first stack (a fluid as its carrier, 1000 mB), added with `Bookmarks.add` only when `Bookmarks.isBookmarked` is false (no toggle), then removed with `EmiFavorites.removeFavorite` and saved with `EmiPersistentData.save()` as EMI does after its own changes. The first tick after EMI (re)loads its favorites (EMI's reload generation changes) only records them. With the panel hidden the favorites stay EMI's. All of it is reflection, looked up once. A failure turns the conversion off for good with one warning ("Could not turn EMI favorites into bookmarks"); A then makes EMI favorites again.
- Cheat mode: `BookmarkPanel.canGive` also accepts `EmiApi.isCheatMode`, read once per call through `EmiCompat.cheatMode` (a failure logs one warning and counts as off).
- Only EMI API members that exist in EMI 1.1.22 are used (`addGenericExclusionArea`, `EmiExclusionArea`, `Bounds`, `EmiApi.isCheatMode`, `addAlias`, `EmiStack.of`). Must keep working on EMI 1.1.22.
- EMI's recipes (`EmiBridge`, `EmiTarget`): favorites, trees and transfer look recipes up in EMI too. An EMI recipe that
  maps to a JEI recipe is moved into the grid by JEI's own transfer handler when JEI has one for the open screen
  (`RecipeLookup.Target.jeiUnderEmi`, with the slots of JEI's layout of the recipe), else by EMI's filler: EMI wraps the
  same handler, but EMI 1.1.24's wrapper throws AbstractMethodError on JEI 15.59 (`JemiRecipeSlot` lacks
  `getAllIngredientsList`). S over a recipe on EMI's recipe screen goes the same way (`EmiRecipeView.transfer` ->
  `EmiBridge.targetOf` -> `Target.ofEmi`). A JEI failure there logs one warning and leaves every later fill to EMI; a
  failure during the transfer itself counts as a failed fill (no second fill by EMI). EMI's player-set default
  recipes count as favorites (see Recipe tree above): `EmiBridge.locate` is the lookup `find` and the default hooks share.
- EMI recipe slots (`EmiRecipeView.readSlots`): the slots are the `SlotWidget`s in the recipe group's `widgets`. A slot is
  a result when EMI's protected `output` flag is set (that flag only means a large slot) or, when it is no catalyst, it
  has a recipe context and its stack is one of the recipe's `getOutputs()`: GregTech's recipes (LDLib's
  `ModularEmiRecipe`) draw normal-size result slots marked only with `recipeContext`, while EMI's fuel recipes and
  NuclearCraft's placement pages put a recipe context on inputs (NuclearCraft's particle and kugelblitz info pages list
  their one stack as input and output, so it counts as a result there, as the recipe declares). Without that, A over a GregTech result made a plain item bookmark (#27).
- EMI's recipe buttons: `EmiRecipeButtons.wrapButtons` replaces EMI's `RecipeDefaultButtonWidget` and
  `RecipeTreeButtonWidget` in the recipe group's public `widgets` list with delegating widgets (`FavoriteButton`: EMI's
  drawing and click, the heart's `tooltipLines` as the tooltip, so EMI draws one tooltip; `TreeButton`: a left click runs
  `RecipeHearts.openTree`, the addon's tree; while a tree waits it picks the recipe as the heart does; else EMI's click).
  In EMI 1.1.24 only `ResolutionButtonWidget`'s drawing checks `instanceof RecipeDefaultButtonWidget` (a texture offset),
  so a wrapped button can look slightly different there. A failure keeps EMI's buttons (and the old tooltip below EMI's).
- Heart tooltips list their keys through `HotkeyTips.hotkeyLines` ("Hold ALT for hotkeys", the list under Alt; T, Shift+A,
  the result keys).
- Keys and text boxes: `CalcKeys.typing()` also counts any focused `EditBox` of the open screen (its widgets, and its
  `EditBox` fields found once per class: AE2's search, the creative search). `CalcKeys.onKey`, `BookmarkPanel.onKeyPressed`,
  `Ae2Search.onKey` and `ItemZoom` then do nothing, so the key types. EMI's own search box takes every key itself first.
- EMI's recipe screen (`dev.emi.emi.screen.RecipeScreen`, internal): the hearts (`EmiRecipeButtons`,
  reads `currentPage`; where a recipe has EMI's `dev.emi.emi.widget.RecipeDefaultButtonWidget`, matched by class name, no heart is drawn and `frameDefault` only passes that button's rectangle to `RecipeHearts.Controller.frame`, so the keys over it work and EMI keeps its click and tooltip, except while a tree waits: then a click on it picks the recipe for the tree) and the recipe search (`EmiRecipeSearch`, swaps the private `recipes` map and
  re-initialises the screen) are drawn from the addon's own screen events through `EmiCompat`, by reflection. A failure turns that part off
  with one warning. Details and test results: `docs/emi-compat.md` in the project folder.
- EMI's item list: EMI shows its own list and takes clicks on its stacks (and, on container screens, its keys) before
  the addon. `EmiCompat.installed()` (EMI's mod is loaded, from the loader's mod list, so known before EMI loads the
  plugin) turns off what can't work there: `JeiGive` gives nothing from the list, the list hint has no cheat clicks
  and no A line (except on EMI's recipe screen, where the addon reads keys first; elsewhere Shift + A, which EMI
  leaves alone, is listed when the item has no favorite recipe), Subsets hides entries in EMI's
  list instead of JEI's (`emi/EmiSubsetHiding`: a filtered copy of `EmiStackList.filteredStacks`, then
  `EmiSearch.update()`, by reflection; on failure a mod click sets EMI's search) and has no creative tabs, collapsible groups are off. The
  Item Untranslator's English names (`Untranslator.englishNames()`) are added as EMI aliases too.
- Recipe pictures of bookmarks (#27): a bookmark's tooltip draws the recipe next to it (Shift over a recipe
  bookmark, or the recipe picture mode). Without a JEI layout (a mod with its own EMI plugin, e.g. GregTech, which EMI
  draws without JEI's plugin), `BookmarkPanel.emiPicture` asks `EmiCompat.picture` -> `EmiBridge.picture`, which finds the
  EMI recipe like `find` and draws it with EMI's own `EmiRenderHelper.renderRecipe` on `EmiDrawContext.wrap(g)` (both by
  reflection, looked up once; `showMissing` false, overlay colour -1). Its size is the display plus 4 on each side, the box
  EMI's `renderRecipeBackground` draws. A failure to find EMI's drawing turns EMI pictures off for good through
  `EmiCompat.picture` (one warning, "Could not draw an EMI recipe in the bookmark tooltip"); a failure while drawing does
  the same inside `EmiBridge` (one warning); cached pictures are no longer shown then either, and colour writes are unmasked
  afterwards (`renderRecipe` masks them between its passes). Results are cached per recipe id, cleared with the other
  picture caches. Known limit: `renderRecipe` catches a failing EMI widget itself and logs it through `EmiLog` on every
  frame it is drawn, so the addon never sees that failure; EMI's own recipe tooltips do the same. The crafting tree's recipe
  tooltip and the recipe preview beside item tooltips use the same fallback.
- Checked in game with EMI 1.1.24 on both loaders (see `docs/emi-compat.md`). Not checked: giving items through the
  panel in EMI cheat mode (only `canGive` was probed).
- EMI-only recipes (1.4.0): S fill, Shift+C and the craftables panel use EMI's own fill handler when JEI has no transfer for a recipe. `CraftSlots` accepts a
  non-vanilla result slot when EMI has a handler for the menu (also under TooManyRecipeViewers, which skips the JEI check); `EmiBridge.recipesUsing` keeps
  non-crafting EMI recipes the open screen's handler supports; `EmiTarget.prepare` logs why it refused (no handler, wrong menu, recipe not supported) and caches
  the handler per recipe id and screen; `EmiTarget.clearGrid` empties the grid for any handler; Shift+C on a craftables entry from EMI uses the shape EMI gave.
  Tested in game 2026-12-01 on Monifactory (TMRV): Shift+C chain at the 2x2, S fill of an EMI recipe, craftables Shift+C. Not shown: a KubeJS recipe filled with its ingredients in hand.

### TooManyRecipeViewers (TMRV)

- TMRV (mod id `toomanyrecipeviewers`; 0.9.0 with EMI 1.1.22, the fork 0.9.4 with EMI 1.1.24) runs JEI's plugins on EMI. It
  gives the addon JEI's API (`IJeiRuntime`) but none of JEI's GUI internals, so `Calculator.runtime` is set and
  `EmiCompat.present()` is true. `EmiCompat.tmrv()` (cached, through `Platform.modDisplayName`) detects it.
- Tested in game 2026-11-30 on both versions with the 1.4.0 jar from before the changes below: the bookmark panel,
  recipe bookmarks, hearts on EMI's recipe screen, trees and chains, Shift+C autocrafting (server path), settings.
  The changes below are not tested in game yet.
- Not there: JEI's item list overlay, JEI's lookup history row and JEI's bookmark list. With TMRV, `JeiAreas.list()` and
  `history()` return null and `JeiBookmarks` stops before its search, each with one info line instead of a warning. Without TMRV the
  warnings stay as before.
- The middle-click ingredient list on EMI's recipe screen no longer needs a heart: when `RecipeHearts.hoveredSlotAlts()` is
  empty, `EmiCompat.recipeSlotAlts` asks `EmiRecipeButtons.altsAt`, which reads the slot widgets of the group under the mouse
  through a view made without a shape (`EmiRecipeView.altsAt` never reads it). Still 2+ alternatives to open.
- A recipe that gets no heart (`EmiBridge.shapeFor` null, or `Controller.usable()` false) logs one INFO line per recipe class
  (recipe id, class, the failed check; at most ten per session). A recipe with no heart at all (Monifactory's chest recipe) is
  by design: EMI shows its own `RecipeDefaultButtonWidget` there instead (`EmiRecipeButtons.render` and `make` skip it).
- A over EMI's list: `EmiBridge.favoritesTick` compares favorites by identity and by content (EMI's serialized
  stack plus whether it has a recipe; recomputed only when the list's objects change, and a favorite whose stack can't
  be read is never converted), because an EMI reload makes new objects for the saved favorites. Known gap: a recipe
  favorite whose recipe no longer exists after a reload comes back as an item favorite and turns into a bookmark once. The old rule (the first tick
  after a reload only records) dropped a favorite added in the same tick as a reload. The first favorite left as EMI's
  for another reason (panel not shown, recipe context, no stack) logs one INFO line per session.
- R / U over a bookmark under TMRV: TMRV's recipes gui only hands the focus to `EmiApi.displayRecipes` / `displayUses`, so
  `BookmarkPanel.showRecipes` calls EMI directly (`EmiCompat.showStack`) for a plain item, falls back to the JEI focus path,
  and logs one WARN per session when no screen opened. A bookmarked recipe that did not open also falls back to the item's
  recipes. Fluid and ingredient carriers keep the focus path.
