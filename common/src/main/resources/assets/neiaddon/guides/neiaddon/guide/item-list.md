---
navigation:
  title: The item list
  position: 5
---

# The item list

## Subsets

Subsets let you hide whole parts of a crowded item list, such as every item of one mod.

The **S** button next to the settings button opens a menu of item groups: blocks, items, one entry per mod, creative
tabs and favorites. Hover a group to open it beside the menu.

- **Left click** shows a group or item. **Right click** hides it. **Double click** shows only that group.
- Hidden items leave JEI's list (EMI's, with EMI), but their recipes still open. They stay hidden in that world.
- **Shift + click** a mod or creative tab searches for it.
- **Double click** the S button to show everything again.

*Subsets* in the settings turns the whole thing off. Your own groups go in `config/neiaddon/subsets/`, one file per
set, and the example file written when that folder is missing explains the format.

## Collapsible item groups

Families of items such as wool, dyes and spawn eggs can show as one entry. **Alt + click** opens or
closes it. This is off by default: turn on *Collapsible Item Groups*. The groups are listed in
`config/neiaddon/collapsibleitems.cfg`, and you can edit them there.

## Other tools

- The **quantity field** above JEI's search box sets the amount for Ctrl + A, for giving items in cheat mode and for
  Ctrl + Alt + wheel. Type a number, use + and -, or scroll over it. 0 means one stack.
- **Ctrl + C**, **Ctrl + D** and **Ctrl + X** over an item copy its name, tags or id.
- **Ctrl + L** sends an item to chat as a link that other players can click to bookmark it. **Ctrl + Shift + L** sends
  a recipe. Over a group's strip, Ctrl + L sends the group. This needs the mod on the server.
- *Item Untranslator* lets JEI's search find items by their English name when the game is in another language.
- **Shift + Z** draws the item under the mouse large beside the inventory (the *Item Zoom Panel* settings change how).
- **Numpad 0**, in the world, shows the block under your crosshair in a small box. Bind *Move Highlight Tooltips* in
  the controls to drag the box into place.
- Extra info pages for items can be written in `config/neiaddon/informationpages.cfg`.
