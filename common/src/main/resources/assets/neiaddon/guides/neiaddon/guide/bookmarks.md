---
navigation:
  title: Bookmarks
  position: 1
---

# Bookmarks

Bookmarks are a shopping list for your builds: items, and recipes if you want them, kept where you can see them. The
bookmark panel is the grid on the left of your inventory and of JEI's recipe screen. Press **B** to hide or show it while an inventory or JEI's recipe screen is open.

## Adding and removing

- **A** over an item bookmarks it, wherever you see it: JEI's list, a recipe, your inventory. **A** over a bookmark
  removes it.
- **Ctrl + A** adds it with a count. For an item in JEI's list the count is the quantity field above JEI's search
  box, or one stack if that is 0. For an item from your inventory or a recipe it is the amount shown there.
- You can also drag an item from JEI's list onto the panel. JEI's own bookmark button fills this panel too.
- **A** over an item inside a recipe saves the recipe with it. By default its tooltip then shows the recipe as a picture
  (*Show Recipe Tooltips in Bookmarks*), and a click on it opens JEI on that recipe. Two different recipes for the same item are two bookmarks.

## Moving things around

- **Click** a bookmark to see its recipes, **right click** for what it is used in. R and U do the same.
- **Shift + drag** moves a bookmark.
- **Ctrl + wheel** changes the amount, **Ctrl + Alt + wheel** changes it in steps of the quantity field.
- **Shift + wheel** over an ingredient that accepts several items (a tag) switches the item.
- The arrows at the top turn pages. The arrows at the bottom switch between separate lists. There is always an empty
  list after the last one, so you can keep one list per project.

## Groups

The thin strip to the left of the slots is for groups.

- **Drag with the left button** along it to put rows into a group. **Drag with the right button** to take rows out.
- **Left click** the strip to switch the group to a to-do list, one recipe per row.
- **Right click** turns the group into a crafting chain ([Crafting chains](crafting-chains.md)).
- **Alt + click** collapses it. **Shift + A** removes it. **Shift + drag** moves it. **Ctrl + wheel** scales every
  amount in it.
- **V** with a chest open pulls the group's items into your inventory. **Shift + V** only pulls what you are missing.

## Panel, scale and saving

- The panel keeps out of the way of other mods' buttons (FTB mods, Curios and others). If something still overlaps, use
  *Panel Margin Top* and *Panel Margin Left* in the settings.
- *Bookmark Scale* makes the slots smaller so a big chain fits on one page.
- *World Specific* gives every world or server its own bookmarks.
- While you type in any search field, the mod's keys stay quiet, so B and A just type.
- Bookmarks are saved in `config/neiaddon/bookmarks.txt`, or one file per world with *World Specific* on.
