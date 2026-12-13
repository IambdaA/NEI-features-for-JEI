## Crafting tree (T over a crafting-chain group, or T over a recipe heart)

Port of NEI's `GuiCraftingTree`. The pure parts are in `chain/` (`TreeMath`, `TreeGraph`, `TreeLayout`, `TreeCamera`,
`TreeStats`, `TreeStatsLayout`, `ReadableNumber`, tested by `checks/java/TreeCheck.java`); the window is `CraftingTreeScreen`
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
