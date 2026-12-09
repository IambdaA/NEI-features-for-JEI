## Panel behaviour notes

- **Hotkeys on Alt:** items (bookmark panel and JEI's item list) and groups show "Hold ALT for hotkeys"; holding Alt lists
  the keys that work, merged and sorted like NEI (`HotkeyTips.format`). Ctrl+C copies the item name, Ctrl+X the item id.
  Over an item of JEI's list: Shift+A bookmarks its favorite recipe, Shift+F saves its favorite recipe tree.
- **Not ported (no equivalent without NEI's server side or 1.7.10 systems):** the OreDictionary (Ctrl+D copies the item's
  tags instead) and recipe collapsing. Pull items (V) is ported.
- **JEI's two buttons at the bottom left:** the bookmark button shows or hides this addon's panel (JEI's own bookmark list is
  replaced). The history button works as in JEI; while the history list is on (left side) the panel leaves room for it.
  The JEI tooltip text of the bookmark button is replaced through `assets/jei/lang/en_us.json`.
- **No green highlight:** JEI paints every drop target green when an item is only hovered; the drop handler turns that off, so
  there is no highlight while dragging an item from JEI's list onto the panel either.
- **Quantity field:** a number box with + / - above JEI's search box (NEI's ItemQuantityField). 0 shows "One stack". It is the
  count of Ctrl+A over a JEI list item and the step of Ctrl+Alt+scroll in the panel. In cheat mode (JEI's, or this addon's
  Cheat Mode) a left click on an item of JEI's list gives that many (0: one stack) and a right click one (`JeiGive`: JEI's own
  give packet, so the server decides whether you may cheat; in creative mode the items are put into the inventory slots
  directly, as the creative screen does, because the game ignores the server's inventory updates while a creative tab other
  than the inventory is shown). A left click on a bookmark gives the bookmark's own amount when it
  is above 1, else this amount, as in NEI (NEI's bookmarks without an amount are 0, here they are 1). As in NEI, Shift+click
  on JEI's list shows recipes instead of giving, nothing is given while JEI's recipe screen is open, and R / U over a bookmark
  still show its recipes (Shift+click on a bookmark stays this addon's reorder). Wheel over it: 1, Shift 10, Ctrl 64.
  Stored in the addon's client config (`itemQuantity`). Its place is a guess at JEI's layout; JEI is asked to keep its item
  grid out of it through the extra-areas handler. With JEI's lookup history on, the history sits above the field: JEI has
  no API for that, so `JeiAreas.keepHistoryAbove` (each frame, after JEI's own layout) moves JEI's history and shrinks
  its item list through JEI's `updateBounds`, and checks the moved history keeps its size. If anything fails (one log
  warning), or the list would have no room left, JEI keeps its layout and the field goes above the history instead.
