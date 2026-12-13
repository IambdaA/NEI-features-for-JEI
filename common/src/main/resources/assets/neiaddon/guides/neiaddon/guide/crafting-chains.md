---
navigation:
  title: Crafting chains
  position: 3
---

# Crafting chains

A crafting chain plans a build for you. Put the recipes of a machine in a group, **right click** the strip and the
group becomes a crafting chain. The strip turns green. From then on the mod works out how many times every
recipe has to run so that the last one gets everything it needs, and it counts what you already have first.

The first result of each recipe shows **xN**, the number of runs.

## The tooltip

Hover the strip. The tooltip lists what the chain makes, which crafts it needs, and the raw items it starts from.

On a chain made from the piston recipe, the tooltip lists 1 piston as the result and 4 cobblestone, 1 iron
ingot, 1 redstone and 3 planks as the ingredients.

Now hold **Shift**. The tooltip counts your inventory: what is missing turns red, and the crafts shrink to what is
still left to do. Hold **Shift + Ctrl** and it plans the full amount again, even what you already hold.

Tools that wear down, such as a GregTech hammer or file, are listed by the durability the chain takes from them. They
turn red when all the tools of that kind in your inventory together do not have enough.

GregTech's chance outputs are listed with their recipe but never counted, so the chain plans as if they did not drop.
Other mods' chance outputs are counted, since the mod cannot read their chance.

## The crafting tree

Press **T** over the strip and the chain opens as a tree. Each recipe is a box, and the boxes of its ingredients hang
below it.

- Scroll to zoom, drag to move around. If you would rather scroll with the wheel and zoom with **Ctrl**, turn off
  *Tree Zoom without Ctrl* in the settings.
- **Ctrl + wheel** over the top box changes how often that recipe runs.
- **Alt + click** a box folds or unfolds its recipe.
- **Click** a raw item to look up its recipes. **Click** a crafted item to pick another recipe for it: JEI's recipe
  screen opens, and the **heart** of the recipe you click becomes the one the tree uses.
- **Middle click** a box that accepts several items to try another, for that box only.

The toolbar has the rest. The crafting table button is **crafting mode**: the tree counts your inventory about once a
second, so the numbers and the greyed items follow what you carry. In crafting mode, any chest you open tints the items
the tree still needs (turn that off with *Highlight Chain Items*). The rest of the toolbar has an inventory snapshot, fit to
window, collapse and expand all, and sending the group to chat. The last button saves the whole tree as a picture in
your screenshots folder.
