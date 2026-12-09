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
