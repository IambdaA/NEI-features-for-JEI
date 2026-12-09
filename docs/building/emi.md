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
