## Autocrafting (Shift+C)

Ported from NEI's `AutoCraftingManager` / `RecipeChainIterator` (`chain/ChainIterator`, `chain/ChainAutocraft`, tested by
`checks/java/AutoCraftCheck.java`). Over a crafting-chain group handle it crafts the whole chain, over a recipe's result in the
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

Tom's Simple Storage's crafting terminal (block and wireless terminal; 1.20.1 names: menu `com.tom.storagemod.gui.CraftingTerminalMenu`,
46 slots or 47, block entity `com.tom.storagemod.tile.CraftingTerminalBlockEntity`, `com.tom.storagemod.util.StoredItemStack`;
`CraftServer.runToms`): our own fill from the terminal's storage by `pullStack`, then the inventory; `setCraftSlot(int, int, ItemStack)`
(cell i = x i % 3, y i / 3); the terminal's `currentRecipe` is a private `PlatformRecipe` record whose `recipe()` must be the requested
recipe object. After a craft the terminal refills each used cell from its storage only, so a cell whose ingredient
the chain made earlier (it sits in the player's inventory) stays empty: the next fill keeps every cell that already
holds what the recipe takes there (a worn tool keeps its cell), clears the others, and fills only the empty cells. At
the end of a step the whole grid goes back into the storage (tools too, user's call 2026-12-08: tools in the inventory were a nuisance). The storage's cached item list
is read again only on its next tick, so a worn tool put there is found by the next fill with Tom's `pullStackFuzzy` (1.20 only: same item, any tags unless enchanted) instead of the cached list (seen 2026-12-07 on ATM9
Expert: Steel Bolt with a buzzsaw and Copper Wire with a wire cutter gave up after one craft). Tom's own JEI transfer
check wants each item exactly as the recipe shows it, so it refuses a worn tool; when the run goes one recipe at a
time (after a step the server gave up), `Runner`'s `canCraft` at Tom's terminal on the server path ignores that refusal
when `Visits.shortFor` finds nothing short (the inventory, the grid and the storage, a worn tool as its plain item). Results go into the terminal's storage first (`tomsTake`, like the AE2 path's network), then the inventory, and only what both refuse is
dropped, because a chain of 64 cutters (11307 crafts) filled the inventory with copper plates and stopped ("no room left"; user's
test 2026-12-08). The finished items of the chain therefore end in the storage, which the client counts as available. Without the mod on the server
the client refuses to start, and whatever would send the run on by clicks there (no answer, UNSUPPORTED_MENU, ERROR) stops it with a
chat line. Not tested in game.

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
made uncredited, as it does for one recipe. `checks/java/AutoCraftCheck.java` checks that the prediction is the step-by-step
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

Server time limit (1.3.5, `ServerConfig`): `config/neiaddon-server.toml`, key `autocraftMillisPerTick` (0 to 1000, 0 =
no limit; default 20 since the 2026-12 review, 0 before: a file that already has the line keeps its value), the most server time one player's autocrafting request may use per tick. `ConfigSpec.Builder.build(String)`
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
missing tool goes to, and how big a burst of result clicks is. `checks/java/AutoCraftLogicCheck.java` tests them without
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
