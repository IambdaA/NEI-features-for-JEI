## Collapsed recipes, tag slots, collapsing the ungrouped items

- Collapsed recipes and recipe relations are a port of NEI's RecipeChainDetails / BookmarkGridGenerator branch for collapsed recipes (ChainDetails, BookmarkPanel.buildCells, Bookmarks.toggleCollapsedRecipe/removeSlot). Items of merged slots sort by item id (NEI uses its configurable ItemSorter). Dragging, Shift+Remove and Ctrl+scroll treat the collapsed recipe and the recipes it swallows as one. Saved per group in bookmarks.txt and in chat links.
- Not checked in game: all of this was only compiled against stand-in classes and run through the layout/maths checks (tools/LayoutCheck, CollapseCheck).
