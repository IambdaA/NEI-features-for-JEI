# Test driver (development only)

`common/src/smoketest` plus a small entry class per loader (`neoforge/src/smoketest`, `fabric/src/smoketest`) build a test driver:
its own mod jar, never part of the addon's jar and never meant for a normal game. It creates or opens a test world, runs
scripted clicks, keys and screenshots, and writes PASS / FAIL lines. Use it only in a **test** instance, with the addon and
the other mods of that instance installed.

The driver does not depend on the addon or on JEI: without them it still loads, and the JEI commands report
`ERROR JEI runtime not ready`.

## Build

```
./gradlew build :neoforge:smoketestJar :fabric:smoketestJar
```

- NeoForge: `neoforge/build/libs/neiaddon-smoketest-neoforge-26.2-<version>.jar` (the plain jar: NeoForge runs with Mojang names).
- Fabric: `fabric/build/libs/neiaddon-smoketest-fabric-26.2-<version>.jar` (the plain jar: 26.x is not obfuscated, nothing to remap).

Put the driver jar of the loader into the test instance's `mods` folder, next to the addon. Only copy jars in while the game
is closed.

## Files (in the game directory)

- `neif-smoketest/script.txt`: the commands to run, read when the game starts. The system property
  `neif.smoketest.script` names another file instead.
- `neif-smoketest/commands.txt`: lines appended while the game runs are read as more commands.
- `neif-smoketest/out.log`: every result line (also in the game log, prefix `[NEIF-SMOKE]`). Rewritten at each start.
- `neif-smoketest/shots/`: the screenshots (`shot <name>`).

The test world is `neiftest`. If it does not exist, `world` creates it: a flat world of four sandstone blocks (no bedrock),
desert biome, no structures, creative, cheats on, peaceful. The driver then runs `/gamerule advance_time false`,
`/gamerule advance_weather false` and `/gamerule spawn_mobs false` (daylight, weather and mob spawning off). 26.2 takes the rules
from the creation screen, not from the level settings, so the driver sets them with commands once the world is open.
`world normal` makes `neiftest-normal` with the normal preset instead (same rules).

End a script with `quit`: it writes `QUIT errors=N passes=N fails=N` and closes the game.

## Commands

Coordinates are GUI-scaled (screenshot pixel / GUI scale). Clicks move first and press on the next tick, letter keys also type
their character (unless Ctrl or Alt is held), and `close` closes a screen as Esc does, so the game sees what a hand would do.
The driver puts its mouse position back before keys and screenshots, but real mouse movement still gets in between: do not
touch the mouse while a test runs.

- `world`: opens `neiftest`, creating it first if needed.
- `wait <ticks>`, `inv`, `close`, `screen`, `carried`, `use` (right-click the block the player looks at).
- `window <width> <height>`: resizes the game window (leaves fullscreen first; Prism's own size setting is not reliable).
- `move x y`, `moveby dx dy`, `click x y [left|right|middle] [shift|ctrl|alt]`, `clicknow ...` (no delay), `drag x1 y1 x2 y2`,
  `mousedown x y` / `mouseup x y`, `scroll x y amount` (or `scroll here amount`).
- `key <name> [mods]`, `press <key>` / `release <key>`, `type <text>`, `cmd <command>`. `press` holds a key until `release`;
  the modifiers of `key` and `click` (`shift`, `ctrl`, `alt`) are held while their press and release are sent, then let go
  (a modifier that `press` already holds stays held). Held keys count as really down for the game's own checks, such as
  `hasShiftDown()`, `hasControlDown()` and `hasAltDown()`, through a mixin on `InputConstants.isKeyDown` (in the driver jar
  only). So `key a shift` is a real Shift+A for code that reads the modifiers, and `press shift` / `release shift` hold Shift
  across several commands.
- `shot <name>`: the screenshot is written at the end of the frame, and its `SHOT` line is logged then.
- `clickpath <x path> <y path> <dx> <dy> [right]` / `movepath ...`: a spot a probe names (e.g. a recorded position).
- `clickbottom <x> <distance from the bottom> [right]`: buttons along the bottom edge of the screen.
- `clickwindow <dx> <dy> [right]`: a click relative to the container window's top-left corner.
- `clickhere [right]`: click where the mouse is (after `finditem`).
- `clickinv <player slot> [right]` / `moveinv <player slot>`: a player inventory slot (0-8 hotbar, 9-35 main inventory).
- `clickmenu <menu slot> [pickup|quickmove] [n] [stale]`: a container click sent straight to the open screen's menu, as the
  addon's autocrafting sends one: no mouse movement, no delay, and all `n` clicks (default 1) inside one client tick. The slot is
  the raw menu index (a crafting table: result 0, grid 1-9); `pickup` (default) is a plain click, `quickmove` a shift-click, both
  with button 0 and the cursor stack as the client already sees it. `stale` moves the menu's state id on before every click, as the
  addon's autocrafting does, so the server answers each click with the menu's full contents; without it the state id is untouched.
  Logs `CLICKMENU <mode> slot=<n> n=<n> stale|fresh state=<id>`; no container screen or a slot out of range is an `ERROR`.
- `dumpmenu`: writes the open menu out: `MENU class=<menu class> state=<state id> slots=<count>`, `MENU carried <item id> x<count>`
  (or `MENU carried empty`), and one `MENU <slot> <item id> x<count>[ damage=<n>]` line for every non-empty slot. The state id is
  the menu's own: the client sends it with every click, and its `gameMode` has no state id of its own yet.
- `recipetree <item id> <max depth>`: logs the crafting-table recipes of the item (the integrated server's recipe manager,
  since 26.x keeps recipes on the server, so single player only; every crafting recipe whose result is that item), then the items those recipes need, to the given depth, each item
  once. One line per recipe: `TREE <depth> <item id> <recipe id> -> <result count>x : <ingredients>`. An ingredient is
  `<count>x<item id>` (the first item its slots accept), `|+N` when its slot accepts N more items, and ` tool` when
  `neiaddon.Tools.isTool` says it is a tool (without that method: max stack size 1 and damageable). A repeated item logs
  `TREE <depth> <item id> seen`, an item with no crafting recipe `... none`. At most 400 TREE lines, then `TREE cut`.
  Ends with `RECIPETREE <item> done: lines=N items=N`.
- `chainrecipes <top amount> <recipe id> [<recipe id> ...]`: makes a new bookmark group of the active page with the crafting
  chain on (todo view, as the addon's own recipe trees), with each named crafting recipe added the way Shift + A adds one
  (`RecipeShape.altOf` / `idFor` / `of` / `toData`, then `Bookmarks.addGroup`). The first recipe's amount is then set with
  `Bookmarks.setRecipeMultiplier`: runs = top amount / the first result's count per run, rounded up, as ctrl + wheel sets
  the runs. Ids may be `minecraft:crafting|<recipe id>` or plain. Logs `CHAIN group=<id> recipes=<n>`; an unknown or
  non-crafting recipe is an `ERROR` and is skipped. Single player only, as `recipetree`. An argument `prefer=<item id>,<item id>...` (anywhere after the amount)
  makes those items the chosen ones in every slot that accepts them, e.g. `prefer=gtceu:iron_hammer,gtceu:iron_file` for
  iron tools; other slots keep their first item.
- `fakewidget x y w h | off`: a stand-in button on the next container screen (for another mod's widget).
- `search <text>`: JEI's ingredient filter (empty text clears it).
- `finditem <name>`: moves the mouse onto that entry of JEI's ingredient list (exact name, else containing; the name is JEI's
  display name). Logs `FOUND '<name>' at x,y`.
- `finditem BOOKMARKS <name>`: the same in the addon's bookmark panel.
- `showrecipes <item id>` / `showuses <item id>`: opens JEI's recipes for the item as output / as input.
- `requires <item id>` / `unless <item id>`: skip the rest of the section (up to the next `section` or `quit`) unless the item
  exists (`requires`) or when it does (`unless`).
- `section <name>`: names the checks that follow.
- `expect <value> <op> <expected>`: a check, logged as `PASS` or `FAIL ... -> got: ...`.
- `call <path>`: runs a method of the addon's classes, for setup (e.g. `call AddonConfig.ITEM_QUANTITY.set(1)`).
- `chatmark`: remembers where the game log ends, so `expect chat ...` reads only what came after.
- `log <text>`, `probe <value>` (logs a probe's value).
- `scrolluntil <value> <text> <max>`: scrolls where the mouse is until the value contains the text.
- `waituntil <value> <text> <max checks>`: waits (5 ticks a check) until the value contains the text.
- `serverpath off|on`: `off` makes the addon think the server cannot craft (`canSendToServer` is false for the craft packets), so autocrafting
  takes the click path in single player; `on` puts the original back. Prints `serverpath off` / `serverpath on`. Not tested in game yet.
- `quit`.

## Checks

`expect <value> <op> <expected>`: ops `==`, `!=`, `contains`, `!contains`, `>`, `<`, `>=`, `<=`.

A value is a probe or a path:

- `carried` (the stack on the cursor, `empty` for none), `carriedcount`, `inv:<item id>` (the player's count in the main
  inventory and hotbar), `screen` (the open screen's class), `screenkind` (creative, inventory, merchant, chest, crafting,
  container, other, none), `chat` (chat lines since `chatmark`), `clipboard`, `raining`, `gamemode`, `health`,
  `daytime` (0 - 23999), `fps`, `file:<path>` (whether the file exists, relative to the game directory).
- `menuslot<n>` / `menucount<n>`: one slot of the open menu by its raw menu index (a crafting table: result 0, grid 1-9), as
  `minecraft:stone x3 damage=0` or `empty`, / as its count alone (0 when empty). The menu is the player's own `containerMenu`: the
  open container's, or the inventory menu when no container is open.
- A path into the addon's classes, starting at a class of `neiaddon` or its sub-packages (`neiaddon.chain`, `config`, `event`,
  `search`, `platform`): dot-separated fields and methods, with literal arguments, private members included, e.g.
  `Bookmarks.pages.size()`.

A `section` of checks should not depend on the window size or on the instance's settings: use `finditem` and `clickhere` for
positions.

## Notes

- The driver is compiled without the addon: the addon's classes are reached by name and reflection only, so a path that
  names a missing class or field fails that check, not the driver.
- Only JEI's public API is used, and only once JEI's runtime exists. The JEI classes are not touched without JEI installed.
- Fabric: the driver's entry uses Fabric API's events, so Fabric API must be installed too (every test instance of the addon
  has it).
- The dev run configurations of the 1.20.1 and 1.21.1 trees (a `smokeTest` run) are not in this tree: only the source set and the jars.
