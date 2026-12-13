---
navigation:
  title: Autocrafting
  position: 4
---

# Autocrafting

Open a crafting table, or your inventory for 2x2 recipes, and press **Shift + C** over:

- a crafting chain's strip, to craft the whole chain;
- a bookmarked recipe's result, to craft that recipe;
- an item that has a favorite recipe, to craft it once.

By default it only crafts what you are missing. **Ctrl + Shift + C** crafts the full amount again, even if you already
hold some.

When a run stops early or comes up short, chat says which recipes, how many were made, and why.

## Where it works

With the mod on the server too (this includes single player), the chain goes to the server in one request and is
crafted in one server tick. That works at a crafting table, in your inventory, at a Tinkers' Crafting Station, in AE2
crafting terminals (the network's items count as yours), with Sophisticated Storage's crafting upgrade, and at an Ars
Nouveau storage lectern. With *Autocrafting Speed* set, or when the server's time limit is reached, the rest of a long
chain goes in later requests.

Anywhere else, and on servers without the mod, it crafts by clicking: it moves the ingredients with JEI's recipe
transfer and makes as many sets as fit. JEI has to be on the server for that. Recipes that JEI cannot move into a
crafting grid, such as furnace and machine recipes, are skipped.

## Settings

- *Autocrafting* turns it on or off.
- *Autocrafting Speed* is the most crafts it asks for in one tick. 0 means no limit. Lower it if a server struggles.
  Below 64, crafting by clicks is much slower.
- *Restore Inventory Layout* puts your items back into their old slots afterwards. It is off by default.

Server owners: `config/neiaddon-server.toml` has `autocraftMillisPerTick`, the server time one player's request may use
per tick. It also has `chatLinks` and `chatLinkCooldownSeconds`.
