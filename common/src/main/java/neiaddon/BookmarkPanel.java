package neiaddon;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.IRecipeLayoutDrawable;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.recipe.RecipeIngredientRole;
import neiaddon.chain.ChainDetails;
import neiaddon.chain.ChainItem;
import neiaddon.chain.ChainMath;
import neiaddon.chain.TooltipLayout;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import neiaddon.event.EventPriority;
import neiaddon.event.SubscribeEvent;
import neiaddon.event.ScreenEvent;

/**
 * The bookmark panel, laid out like NEI's: a grid of item slots on the left of the screen with a 7px group strip
 * beside the rows, page buttons at the top (grid pages) and bottom (bookmark pages, "namespaces").
 *
 * <ul>
 * <li>Drag in the strip (left button) over rows to make or extend a group; drag with the right button to remove rows
 * from a group.</li>
 * <li>Slot: left click = recipes, right click = uses, middle click or Delete = remove, Shift + drag = move,
 * Ctrl + scroll = amount (on a recipe item: how often the whole recipe runs; Alt = stack size), Alt + click = collapse
 * the group.</li>
 * <li>Recipes (from the JEI heart button): in todo-list view every recipe is one row, its results first, then its
 * ingredients; in a crafting-chain group the amounts are calculated (see {@code neiaddon.chain}); amounts are drawn at
 * half size, the first result of an output recipe gets an {@code xN} marker.</li>
 * <li>Strip: Ctrl + click = crafting chain on/off (green), Alt + click = collapse,
 * Shift + right click = remove the group.</li>
 * <li>Top label (the ungrouped items): click = todo-list view on/off, Alt + click = collapse, right click = chain on/off,
 * scroll = grid page.</li>
 * <li>Bottom: {@code < n/N >} switch bookmark page, {@code +} adds a page.</li>
 * </ul>
 */
public final class BookmarkPanel {

    /** Distance between bookmark slots: 18, smaller with Bookmark Scale (set in {@link #layout}). */
    private static int SLOT = 18;
    private static final int STRIP = 7;
    private static final int PAD = 2;
    private static final int BTN = 16;
    private static final int BAR = 18;

    private static final int HIGHLIGHT = 0xEE555555;
    private static final int DRAG_COLOR = 0x66555555;
    private static final int GROUP_NONE = 0xFF666666;
    private static final int GROUP_CHAIN = 0x6645DA75;
    private static final int SHADOW = 0x66222222;
    private static final int RECIPE_BORDER = 0x99A033A0;
    private static final int RESULT_BG = 0x4045DA75;

    private static final int NEW_GROUP = -1;
    private static final int SPLIT_GROUP = -2;

    /**
     * One drawn slot. {@code entry} is the bookmarked item behind it (for a merged slot of a collapsed recipe the first
     * item that went into it), {@code calc} the chain maths of the slot (null outside crafting chains) and
     * {@code recipe} the recipe it stands for: the collapsed recipe for the slots of a collapsed recipe, null for plain items.
     */
    private record Cell(Bookmarks.Entry entry, ChainDetails.Calc calc, String recipe, int slot, int row, int col,
        int groupId, boolean firstOutput) {}

    /**
     * The item a bookmark stands for. A bee of Productive Bees (see {@link Bees}) has none: everything that shows, gives,
     * pulls or links an item shows nothing for it instead.
     */
    private static ItemStack stackOf(Bookmarks.Entry e) {
        return e.isBee() ? ItemStack.EMPTY : e.key.sample;
    }

    /** NEI's borderGrid: slot -> id of the box (collapsed group or collapsed recipe) drawn around its slots. */
    private static final Map<Integer, String> borderIds = new HashMap<>();

    /** Where a group (or the ungrouped items) is drawn this frame; JEI drag-and-drop target. */
    public record GroupArea(int groupId, Rect2i rect) {}

    private static final List<Cell> cells = new ArrayList<>();
    private static final Map<Integer, Integer> rowGroup = new HashMap<>();
    private static final List<GroupArea> groupAreas = new ArrayList<>();
    private static int totalRows;
    private static int gridPage;
    private static int px, py, pw, gridTop, cols, rows, footY, band, scrW, scrH, top, bottomEdge, columnW;
    private static boolean active;
    /** The column has room for the panel (shown or not): with EMI the column stays reserved while the panel is hidden. */
    private static boolean fits;
    /** The page bar sits in the bottom-left button row instead of under the grid. */
    private static boolean footInRow;
    /** With the page bar in the button row: the x the bar may start at (right of the buttons), 0 when it is under the grid. */
    private static int footMinPrev, footLimit;
    private static boolean laidOut;
    private static final Pose.ItemBatch ITEM_BATCH = new Pose.ItemBatch();
    private static final List<Cell> visCells = new ArrayList<>();
    private static final List<ItemStack> visStacks = new ArrayList<>();
    private static final List<Shown> visShown = new ArrayList<>();
    private static int[] visXs = new int[32];
    private static int[] visYs = new int[32];
    private static int[] visBg = new int[32];
    private static boolean[] visRecipeResult = new boolean[32];
    private static boolean[] visReorder = new boolean[32];
    private static int lastMx, lastMy;

    // strip drag (grouping)
    private static int dragMode; // 0 none, 1 include, 2 remove
    private static int dragStartRow, dragEndRow;
    private static boolean dragMoved;
    private static int dragButton;
    private static double dragPressX, dragPressY;
    // item reorder drag (reorderRecipe: the recipe the dragged slot stands for, null for a plain item)
    private static Bookmarks.Entry reorder;
    private static String reorderRecipe;
    private static Bookmarks.Entry lastReorderSwap;
    private static String lastReorderRecipe;
    // whole-group move (Shift + left drag on the strip)
    private static int moveGroup = -1;
    // a press on a bookmark waits for its release: a click then opens recipes (or gives, in Cheat Mode), and a drag
    // leaves the panel (see BookmarkDrag)
    private static Cell pressed;
    private static int pressedButton;
    private static double pressX, pressY;
    private static boolean draggingOut;
    /** How far (in GUI pixels) the mouse moves with the button down before a press on a bookmark is a drag. */
    private static final int DRAG_START = 4;
    /** Pixels the mouse moves inside one strip row before it counts as a drag that makes a group. */
    private static final int ONE_ROW_DRAG = 6;

    private BookmarkPanel() {}

    /** Container screens and the JEI recipe screen. */
    public static boolean supports(Screen s) {
        return s != null && (s instanceof AbstractContainerScreen<?> || RecipeHearts.isRecipesScreen(s));
    }

    private static boolean applies(Screen s) {
        return supports(s);
    }

    public static boolean isHidden() {
        return !AddonConfig.BM_VISIBLE.get();
    }

    /** Whether the last {@link #layout} found room for the panel (shown and at least one row and column). */
    static boolean isActive() {
        return active;
    }

    /** Whether {@link #layout} has run at least once (before that the panel is not active yet, only not known). */
    static boolean isLaidOut() {
        return laidOut;
    }

    public static void toggleHidden() {
        AddonConfig.BM_VISIBLE.set(!AddonConfig.BM_VISIBLE.get());
        AddonConfig.BM_VISIBLE.save();
    }

    // ---------------------------------------------------------------- layout

    static void layout(Screen screen) {
        SLOT = Math.max(9, Math.round(18 * AddonConfig.BM_SCALE.get() / 100f));
        // the JEI recipe window is centred and about half the screen wide
        int left = screen instanceof AbstractContainerScreen<?> c ? neiaddon.platform.ClientPlatform.get().containerBounds(c)[0] : (int) (screen.width * 0.26);
        // JEI's lookup history list (when on) sits above its two buttons at the bottom left; leave it room
        scrW = screen.width;
        scrH = screen.height;
        band = Math.max(JeiButtons.historyBand(), JeiButtons.rowBand());
        int x0 = PAD + AddonConfig.BM_MARGIN_LEFT.get();
        int x1 = left;
        int y0 = PAD + AddonConfig.BM_MARGIN_TOP.get();
        int y1 = screen.height - band;
        // other mods put buttons and panels beside the inventory (FTB Quests and Teams, for one): the areas they register
        // with JEI, and the buttons on the screen itself; the panel gives way to them instead of covering them
        List<Rect2i> keepClear = new ArrayList<>();
        List<Rect2i> fromJei = JeiAreas.exclusions(screen);
        for (Rect2i r : fromJei) {
            // an area that spans most of the screen is a background, not a tab or button (the rule the widgets below use)
            if (r.getWidth() <= screen.width / 2 && r.getHeight() <= screen.height * 3 / 4
                && !FtbSidebar.leftBehind(r)
            ) keepClear.add(r);
        }
        List<Rect2i> found = ScreenAreas.widgets(screen);
        ScreenAreas.log(screen, fromJei, found);
        for (Rect2i r : found) {
            if (FtbSidebar.leftBehind(r)) continue; // FTB's moved buttons are on the screen too
            keepClear.add(r);
        }
        // JEI's own overlays (the lookup history at the bottom, the item list on a narrow screen) are never covered either
        for (Rect2i jei : new Rect2i[] { JeiAreas.history(), JeiAreas.list() }) {
            if (jei != null && jei.getWidth() > 0 && jei.getHeight() > 0) keepClear.add(jei);
        }
        for (Rect2i r : ScreenAreas.merge(keepClear, 4)) {
            int rx1 = r.getX() + r.getWidth();
            int ry1 = r.getY() + r.getHeight();
            if (r.getX() >= x1 || rx1 <= x0 || r.getY() >= y1 || ry1 <= y0) continue;
            int[][] options = { { x0, r.getX(), y0, y1 }, { rx1, x1, y0, y1 }, { x0, x1, ry1, y1 }, { x0, x1, y0, r.getY() } };
            int best = 0;
            int bestScore = -1;
            for (int i = 0; i < options.length; i++) {
                int score = fits(options[i][1] - options[i][0], options[i][3] - options[i][2]);
                if (score > bestScore) {
                    best = i;
                    bestScore = score;
                }
            }
            x0 = options[best][0];
            x1 = options[best][1];
            y0 = options[best][2];
            y1 = options[best][3];
        }
        top = y0;
        bottomEdge = y1;
        int free = x1 - x0 - PAD;
        columnW = free;
        cols = (free - STRIP) / SLOT;
        px = x0;
        // the utility buttons (cheat mode) take the top of the column; the panel starts below them
        int barH = UtilityBar.layout(x0, y0, free);
        py = y0 + barH;
        pw = Math.max(0, cols) * SLOT + STRIP;
        gridTop = py + BAR;
        rows = (y1 - y0 - PAD - BAR * 2 - barH) / SLOT;
        footY = y1 - PAD - BTN;
        footInRow = false;
        footMinPrev = 0;
        // the page bar goes into the button row below when the column reaches down to it and the buttons leave room
        // beside them, so the grid gets that row of space (#58); JEI's lookup history, when on, stays between the two
        if (y1 == screen.height - band) {
            int[] row = ConfigButton.row(screen);
            int rowFoot = row[0] + (JeiButtons.size() - BTN) / 2;
            if (rowFoot >= y1 && rowFoot + BTN <= screen.height) {
                // a narrow column pushes the bar right, to where the buttons end, as long as it stays clear of the container
                footMinPrev = row[1] + 4;
                footLimit = x1;
                if (nsNextX() + BTN <= x1 && !widgetInRow(found, rowFoot)) {
                    footY = rowFoot;
                    footInRow = true;
                    rows = (y1 - y0 - PAD - BAR - barH) / SLOT;
                } else {
                    footMinPrev = 0;
                }
            }
        }
        // a column too narrow for the page arrows hides the panel instead of drawing them over the container
        fits = cols >= 1 && rows >= 1 && columnW >= 64;
        active = !isHidden() && fits;
        laidOut = true;
    }

    /**
     * Does another mod's widget (ATM9's "Dark Mode" button, for one) sit where the page bar would go in the button row? Then
     * the bar stays under the grid instead of being drawn over that widget.
     */
    private static boolean widgetInRow(List<Rect2i> widgets, int rowFoot) {
        int x0 = nsPrevX();
        int x1 = pullX() + BTN;
        for (Rect2i w : widgets) {
            if (w.getX() < x1 && x0 < w.getX() + w.getWidth() && w.getY() < rowFoot + BTN && rowFoot < w.getY() + w.getHeight()) return true;
        }
        return false;
    }

    /** How many slots a free area of this size holds (what the panel would have there), for picking the best way around an obstacle. */
    private static int fits(int width, int height) {
        int c = (width - PAD - STRIP) / SLOT;
        int r = (height - PAD - BAR * 2) / SLOT;
        return c < 1 || r < 1 ? 0 : c * r;
    }

    private static boolean isCollapsed(Bookmarks.Page page, int gid) {
        Bookmarks.GroupMeta m = page.metas.get(gid);
        return m != null && m.collapsed;
    }

    private static boolean isChain(Bookmarks.Page page, int gid) {
        Bookmarks.GroupMeta m = page.metas.get(gid);
        return m != null && m.chain;
    }

    /**
     * NEI's {@code BookmarkGridGenerator.nextSlotIndex}: the next free slot for an item. A new group starts on a new row.
     * In todo-list view a recipe is one row: its result in the first column, its ingredients right after it; a plain
     * item gets a row of its own; ingredients that do not fit continue on the next row from the second column.
     */
    private static int nextSlot(int index, Bookmarks.Entry prev, Bookmarks.Entry e, boolean todo) {
        int next = nextSlotRaw(index, prev, e, todo);
        // slots under another mod's moved buttons stay empty (the panel keeps its width), see FtbSidebar
        for (int guard = 0; guard < 256 && blocked(next); guard++) next = nextSlotRaw(next + 1, prev, e, todo);
        return next;
    }

    /** Is the slot with this index under the FTB buttons {@link FtbSidebar} drew left of the inventory? */
    private static boolean blocked(int index) {
        Rect2i r = FtbSidebar.movedRect();
        if (r == null || cols < 1 || rows < 1) return false;
        int x = px + STRIP + index % cols * SLOT;
        int y = gridTop + index / cols % rows * SLOT;
        return x < r.getX() + r.getWidth() && r.getX() < x + SLOT && y < r.getY() + r.getHeight() && r.getY() < y + SLOT;
    }

    private static int nextSlotRaw(int index, Bookmarks.Entry prev, Bookmarks.Entry e, boolean todo) {
        index = Math.max(0, index);
        for (int guard = 0; guard < cols * 4 + 4; guard++) {
            boolean firstColumn = index % cols == 0;
            if (!firstColumn && (prev == null || prev.groupId != e.groupId)) {
                index++;
            } else if (!todo) {
                return index;
            } else if (firstColumn && (e.recipeId == null || prev == null || prev.groupId != e.groupId
                || e.type != ChainItem.Type.INGREDIENT || !e.recipeId.equals(prev.recipeId))) {
                return index;
            } else if (!firstColumn && e.isRecipe() && prev.isRecipe() && e.groupId == prev.groupId
                && e.recipeId.equals(prev.recipeId)) {
                return index;
            } else {
                index++;
            }
        }
        return index;
    }

    /** A recipe entry whose recipe the crafting tree's SMART collapse hides (see {@link FinishedSteps}). */
    private static boolean hiddenEntry(Set<String> finished, Bookmarks.Entry e) {
        return e != null && e.isRecipe() && finished.contains(e.recipeId);
    }

    private static Cell cellOf(Bookmarks.Entry item, ChainDetails d, int next, int gid, boolean first) {
        return new Cell(item, d != null ? d.calculated.get(item) : null, item.isRecipe() ? item.recipeId : null, next,
            next / cols, next % cols, gid, first);
    }

    /** What the grid draws for a slot: the calculated amount in a crafting chain, else the stored one. */
    /** Merged slots of a collapsed recipe cannot be edited item by item (tags, reordering). */
    private static boolean single(Cell c) {
        return c.calc() == null || !c.calc().shadow;
    }

    /**
     * Whether a middle click opens the tag chooser on this cell (issue #39): a shown slot of a recipe ingredient that
     * accepts several items, one that can be edited (the wheel gates on the same). Merged and collapsed slots cannot.
     */
    private static boolean chooserCell(Bookmarks.Page page, Cell c) {
        return c != null && Bookmarks.hasOptions(c.entry()) && single(c) && !isCollapsed(page, c.groupId());
    }

    private static long amountOf(Cell c) {
        return c.calc() != null ? c.calc().calculatedAmount() : c.entry().amount;
    }

    // ---------------------------------------------------------------- Ctrl / Shift over the panel (#60)

    /** What a slot shows while Ctrl or Shift is held over its group: the amount set, the amount still needed, or the usual one. */
    private enum Shown { REAL, SHIFT, CALCULATED }

    /** What is under the mouse while Ctrl or Shift is held: the slot (null over an empty cell of a row), its row, group and recipe. */
    private record Hold(int groupId, int row, Cell cell, String recipe, boolean ctrl, boolean shift) {}

    private static final int SHOWN_INGREDIENT = 0x6645DA75;
    private static final int SHOWN_RESULT = 0x9966CCFF;
    private static final int SHOWN_REMAINDER = 0x55A033A0;

    private static Hold hold(Bookmarks.Page page, Cell hover, int mx, int my) {
        boolean ctrl = ctrl();
        boolean shift = shift();
        if (!ctrl && !shift || dragMode != 0 || reorder != null) return null;
        if (hover != null) return new Hold(hover.groupId(), hover.row(), hover, hover.recipe(), ctrl, shift);
        // an empty cell of a row: the row speaks for its first slot
        if (mx < px + STRIP || mx >= px + STRIP + cols * SLOT || my < gridTop) return null;
        int rel = (my - gridTop) / SLOT;
        if (rel >= rows) return null;
        int row = firstRow() + rel;
        Cell first = null;
        for (Cell c : cells) {
            if (c.row() == row && (first == null || c.col() < first.col())) first = c;
        }
        if (first == null) return null;
        return new Hold(first.groupId(), row, null, isCollapsed(page, first.groupId()) ? null : first.recipe(), ctrl, shift);
    }

    /** NEI's getShownItemType (showShiftItem / showRealItem). */
    private static Shown shownOf(Bookmarks.Page page, Cell c, Hold h) {
        if (h != null && c.groupId() == h.groupId()) {
            Bookmarks.GroupMeta meta = page.metas.get(c.groupId());
            boolean todo = meta != null && meta.todo;
            boolean chain = isChain(page, c.groupId());
            boolean inRecipe = h.recipe() != null && h.recipe().equals(c.recipe());
            if (h.shift() && (c == h.cell() || chain || c.recipe() == null && todo && c.row() == h.row() || inRecipe)) return Shown.SHIFT;
            if (h.ctrl() && (c == h.cell() || isCollapsed(page, c.groupId()) || h.recipe() == null && todo && c.row() == h.row() || inRecipe)) {
                return Shown.REAL;
            }
        }
        return c.calc() != null ? Shown.CALCULATED : null;
    }

    /** NEI's beforeDraw: the background of a slot while Ctrl or Shift shows its amount (green ingredient, blue result, purple remainder), or 0. */
    private static int shownColor(Bookmarks.Page page, Cell c, Shown shown) {
        ChainDetails.Calc calc = c.calc();
        ChainDetails.Calculated type = null;
        if (shown == Shown.REAL) {
            type = realType(page, c);
        } else if (shown == Shown.SHIFT) {
            // a chain slot with nothing left to make stays plain; only a slot outside any chain keeps its colour
            if (calc != null) type = calc.shiftAmount > 0 ? calc.type : null;
            else if (!isChain(page, c.groupId())) type = realType(page, c);
        }
        if (type == null) return 0;
        return switch (type) {
            case INGREDIENT -> SHOWN_INGREDIENT;
            case RESULT -> SHOWN_RESULT;
            case REMAINDER -> SHOWN_REMAINDER;
        };
    }

    /** NEI's realType: what the slot is with the amounts the player set. */
    private static ChainDetails.Calculated realType(Bookmarks.Page page, Cell c) {
        boolean chain = isChain(page, c.groupId());
        if (chain && c.calc() != null) {
            return c.calc().type == ChainDetails.Calculated.INGREDIENT ? ChainDetails.Calculated.INGREDIENT : ChainDetails.Calculated.RESULT;
        }
        return c.entry().type == ChainItem.Type.INGREDIENT || chain && c.recipe() == null ? ChainDetails.Calculated.INGREDIENT
            : ChainDetails.Calculated.RESULT;
    }

    /** NEI's drawStackSize: the amount set (Ctrl, or outside a chain), the amount still needed (Shift) or the calculated one. */
    private static long shownAmount(Cell c, Shown shown) {
        if (shown == null || shown == Shown.REAL || c.calc() == null) return c.entry().amount;
        return shown == Shown.SHIFT ? c.calc().shiftAmount : c.calc().calculatedAmount();
    }

    /**
     * Lays the page's entries out in slots, like NEI's {@code BookmarkGridGenerator.generate}. A collapsed group shows
     * only its results that fit on one row; a crafting-chain group in normal view shows its results and plain items;
     * todo-list view puts one recipe on each row (see {@link #nextSlot}); a collapsed recipe is one block of merged
     * slots (its results, then what it and the recipes it swallows need); everything else is sequential.
     */
    private static void buildCells(Bookmarks.Page page) {
        cells.clear();
        rowGroup.clear();
        borderIds.clear();
        int slot = -1;
        int prevSlot = -2;
        Bookmarks.Entry prev = null;
        int skipUntil = 0; // entries of a run already placed
        for (int index = 0; index < page.entries.size(); index++) {
            if (index < skipUntil) continue;
            Bookmarks.Entry e = page.entries.get(index);
            int gid = e.groupId;
            Bookmarks.GroupMeta meta = page.metas.get(gid);
            ChainDetails d = Bookmarks.chain(page, gid);
            // the steps the crafting tree's SMART collapse folds away are not drawn (display only, see FinishedSteps)
            Set<String> finished = FinishedSteps.hiddenRecipes(page, gid);
            if (hiddenEntry(finished, e)) continue;
            boolean collapsed = meta != null && meta.collapsed;
            boolean todo = meta != null && meta.todo;
            // NEI: in a crafting chain only the items the maths drew a slot for are shown; a collapsed recipe's own
            // items stand in for all of its recipes
            boolean anchor = d != null && e.isRecipe() && e.type != ChainItem.Type.INGREDIENT
                && meta.collapsedRecipes.contains(e.recipeId);
            if (d != null && !anchor && (!d.calculated.containsKey(e)
                || e.isRecipe() && !e.recipeId.equals(d.itemToRecipe.getOrDefault(e, e.recipeId)))) {
                continue;
            }
            if (collapsed || d != null && !todo) {
                // NEI getGroupResults: the run of consecutive items of the group (the ungrouped items can be several runs)
                List<Bookmarks.Entry> sequence = new ArrayList<>();
                int end = index;
                while (end < page.entries.size() && page.entries.get(end).groupId == gid) {
                    Bookmarks.Entry x = page.entries.get(end++);
                    if (x.type != ChainItem.Type.INGREDIENT && (d == null || d.calculated.containsKey(x))
                        && !hiddenEntry(finished, x)) {
                        sequence.add(x);
                    }
                }
                skipUntil = end;
                for (int i = 0; i < sequence.size(); i++) {
                    Bookmarks.Entry item = sequence.get(i);
                    int next = nextSlot(slot + 1, prev, item, false);
                    if (collapsed && i > 0 && next % cols == 0) break;
                    Bookmarks.Entry adjacent = prevSlot == next - 1 ? prev : null;
                    boolean first = item.type == ChainItem.Type.RESULT && item.isRecipe()
                        && (adjacent == null || adjacent.type == ChainItem.Type.INGREDIENT
                            || !Objects.equals(adjacent.recipeId, item.recipeId) || adjacent.groupId != item.groupId);
                    cells.add(cellOf(item, d, next, gid, first));
                    rowGroup.put(next / cols, gid);
                    if (collapsed) borderIds.put(next, "group:" + gid);
                    else if (d != null && item.isRecipe() && d.collapsedItems.containsKey(item.recipeId)) {
                        borderIds.put(next, "recipe:" + item.recipeId);
                    }
                    prev = item;
                    prevSlot = next;
                    slot = next;
                }
            } else if (d != null && e.isRecipe() && d.itemToRecipe.containsValue(e.recipeId)) {
                // a collapsed recipe in todo-list view: one block of merged slots
                String recipe = e.recipeId;
                List<ChainDetails.Calc> block = new ArrayList<>(d.collapsedItems.get(recipe));
                // the recipes the block swallows that are finished are not drawn in it either
                block.removeIf(c -> hiddenEntry(finished, (Bookmarks.Entry) c.item.payload));
                block.sort(
                    Comparator.<ChainDetails.Calc>comparingInt(c -> c.type.toInt())
                        .thenComparing(c -> c.item.item));
                for (int i = 0; i < block.size(); i++) {
                    ChainDetails.Calc calc = block.get(i);
                    Bookmarks.Entry item = (Bookmarks.Entry) calc.item.payload;
                    boolean ingredient = i != 0 || calc.type == ChainDetails.Calculated.INGREDIENT;
                    Bookmarks.Entry shape = new Bookmarks.Entry(null, 0, gid);
                    shape.recipeId = recipe;
                    shape.type = ingredient ? ChainItem.Type.INGREDIENT : ChainItem.Type.RESULT;
                    int next = nextSlot(slot + 1, prev, shape, true);
                    Bookmarks.Entry adjacent = prevSlot == next - 1 ? prev : null;
                    boolean first = !calc.shadow && calc.item.type == ChainItem.Type.RESULT && next % cols == 0
                        && (adjacent == null || adjacent.type == ChainItem.Type.INGREDIENT
                            || !Objects.equals(adjacent.recipeId, recipe) || adjacent.groupId != gid);
                    cells.add(new Cell(item, calc, recipe, next, next / cols, next % cols, gid, first));
                    rowGroup.put(next / cols, gid);
                    borderIds.put(next, "recipe:" + recipe);
                    prev = shape;
                    prevSlot = next;
                    slot = next;
                }
                // NEI: the rest of the recipe's items are not slots of their own
                int end = index;
                while (end < page.entries.size() && page.entries.get(end).sameRecipe(recipe, gid)) end++;
                skipUntil = Math.max(end, index + 1);
            } else {
                int next = nextSlot(slot + 1, prev, e, todo);
                Bookmarks.Entry adjacent = prevSlot == next - 1 ? prev : null;
                boolean first = e.type == ChainItem.Type.RESULT && e.isRecipe() && (next % cols == 0 || !todo)
                    && (adjacent == null || adjacent.type == ChainItem.Type.INGREDIENT
                        || !Objects.equals(adjacent.recipeId, e.recipeId) || adjacent.groupId != e.groupId);
                cells.add(cellOf(e, d, next, gid, first));
                rowGroup.put(next / cols, gid);
                prev = e;
                prevSlot = next;
                slot = next;
            }
        }
        totalRows = slot < 0 ? 0 : slot / cols + 1;
        int pages = gridPages();
        gridPage = Math.max(0, Math.min(gridPage, pages - 1));
    }

    private static int gridPages() {
        return Math.max(1, (totalRows + rows - 1) / rows);
    }

    private static int firstRow() {
        return gridPage * rows;
    }

    private static int cellX(Cell c) {
        return px + STRIP + c.col() * SLOT;
    }

    private static int cellY(Cell c) {
        return gridTop + (c.row() - firstRow()) * SLOT;
    }

    private static Cell cellAt(double mx, double my) {
        for (Cell c : cells) {
            if (c.row() < firstRow() || c.row() >= firstRow() + rows) continue;
            int x = cellX(c);
            int y = cellY(c);
            if (mx >= x && mx < x + SLOT && my >= y && my < y + SLOT) return c;
        }
        return null;
    }

    /** Absolute row under the mouse in the group strip, or -1. */
    private static int stripRowAt(double mx, double my) {
        if (mx < px || mx >= px + STRIP || my < gridTop) return -1;
        int rel = (int) ((my - gridTop) / SLOT);
        int row = firstRow() + rel;
        if (rel >= rows || row >= totalRows) return -1;
        return row;
    }

    private static int clampRow(double my) {
        int rel = (int) Math.floor((my - gridTop) / SLOT);
        rel = Math.max(0, Math.min(rel, rows - 1));
        int row = firstRow() + rel;
        return Math.max(0, Math.min(row, totalRows - 1));
    }

    /**
     * The screen area this panel tells JEI to keep its overlays out of: none. JEI slides its bookmark and history buttons
     * to the right of any area an addon reserves in the left column (with the panel shown they ended up at the edge of
     * the inventory, with it hidden they sat in the bottom left corner), so the panel stays out of JEI's layout and
     * leaves room itself (the bottom strip for the buttons and the history list, see {@link #layout}).
     */
    public static List<Rect2i> extraAreas() {
        return List.of();
    }

    /**
     * The left column as a screen area for EMI, while the panel is shown: from the screen's left edge to the right edge of
     * the column (the cheat-mode buttons can reach past the slots), top to bottom. EMI lays its sidebars around it, so the
     * panel keeps the left column, and EMI's favorites sidebar (EMI's left column) gets no room at all instead of a thin
     * strip above or beside the panel; it stays out while the panel is hidden with B, and comes back only when the panel has no room. EMI's own buttons in the bottom left corner
     * are not moved by this. {@link #extraAreas} stays empty (JEI would move its own buttons).
     */
    static List<Rect2i> emiArea(Screen s) {
        if (!applies(s)) return List.of();
        layout(s);
        // hidden by B: the column stays ours, so EMI's favorites sidebar does not take the room (the B button only
        // hides this panel; it does not bring EMI's panel up) (#65)
        if (!fits) return List.of();
        return List.of(new Rect2i(0, 0, px + Math.max(pw, columnW), s.height));
    }

    /** The bookmarked item under the mouse (for Ctrl+C / Ctrl+X), or empty. */
    public static ItemStack hoveredStack() {
        Screen s = McCompat.screen();
        if (s == null || !applies(s)) return ItemStack.EMPTY;
        layout(s);
        if (!active || !inPanel(lastMx, lastMy)) return ItemStack.EMPTY;
        Cell c = cellAt(lastMx, lastMy);
        return c == null ? ItemStack.EMPTY : stackOf(c.entry());
    }

    public static List<GroupArea> groupAreas() {
        return List.copyOf(groupAreas);
    }

    /**
     * The top of the controls at the bottom of the left column, for the item zoom to keep above: this panel's page bar
     * while it is shown, else JEI's buttons and lookup history.
     */
    static int controlsTop(Screen s) {
        if (!applies(s)) return s.height;
        layout(s);
        return active ? footY : s.height - band;
    }

    /** The panel's right edge while it is shown, else 0: the room right of it is what other buttons may use. */
    static int rightEdge() {
        return active ? px + pw : 0;
    }

    public static Rect2i panelRect() {
        return new Rect2i(px, py, pw, Math.max(1, footY + BTN - py));
    }

    // ---------------------------------------------------------------- drag preview

    /** NEI's {@code GroupingItem.prepareGroups}: the row->group map as it would look if the drag ended now. */
    private static Map<Integer, Integer> preview() {
        // drawn every frame: no copy unless a drag changes it
        if (dragMode == 0 || !dragMoved) return java.util.Collections.unmodifiableMap(rowGroup);
        Map<Integer, Integer> eff = new HashMap<>(rowGroup);
        int lo = Math.min(dragStartRow, dragEndRow);
        int hi = Math.max(dragStartRow, dragEndRow);
        int g0 = rowGroup.getOrDefault(dragStartRow, Bookmarks.NO_GROUP);
        int target;
        if (dragMode == 2) {
            target = Bookmarks.NO_GROUP;
            int above = eff.getOrDefault(lo - 1, Bookmarks.NO_GROUP);
            int below = eff.getOrDefault(hi + 1, Bookmarks.NO_GROUP);
            if (above != Bookmarks.NO_GROUP && above == below) {
                for (int r = hi + 1; eff.getOrDefault(r, -99) == above; r++) eff.put(r, SPLIT_GROUP);
            }
        } else if (g0 != Bookmarks.NO_GROUP) {
            target = g0;
            if (dragEndRow < dragStartRow) {
                for (int r = lo - 1; eff.getOrDefault(r, -99) == g0; r--) eff.put(r, Bookmarks.NO_GROUP);
            } else if (dragEndRow > dragStartRow) {
                for (int r = hi + 1; eff.getOrDefault(r, -99) == g0; r++) eff.put(r, Bookmarks.NO_GROUP);
            }
        } else {
            target = NEW_GROUP;
        }
        for (int r = lo; r <= hi; r++) {
            if (eff.containsKey(r)) eff.put(r, target);
        }
        return eff;
    }

    private static void applyDrag(Bookmarks.Page page) {
        Map<Integer, Integer> eff = preview();
        int fresh = page.nextGroupId();
        int newId = fresh;
        int splitId = fresh + 1;
        Set<Bookmarks.Entry> touched = new HashSet<>();
        for (Cell c : cells) {
            int want = eff.getOrDefault(c.row(), c.groupId());
            if (want == c.groupId()) continue;
            int gid = want == NEW_GROUP ? newId : want == SPLIT_GROUP ? splitId : want;
            if (isCollapsed(page, c.groupId())) {
                // the collapsed row stands for the run of consecutive items of the group (the ungrouped items can be several)
                int at = page.entries.indexOf(c.entry());
                int from = at;
                while (from > 0 && page.entries.get(from - 1).groupId == c.groupId()) from--;
                for (int i = from; i < page.entries.size() && page.entries.get(i).groupId == c.groupId(); i++) {
                    if (touched.add(page.entries.get(i))) page.entries.get(i).groupId = gid;
                }
            } else if (touched.add(c.entry())) {
                int from = c.entry().groupId;
                String recipe = c.recipe();
                Set<String> family = recipe != null ? family(page, from, recipe) : Set.of();
                c.entry().groupId = gid;
                if (recipe != null) {
                    // the rest of the recipe (also items not drawn in normal view, and the recipes a collapsed recipe swallows) goes along
                    for (Bookmarks.Entry e : page.entries) {
                        if (e.isRecipe() && e.groupId == from && family.contains(e.recipeId) && touched.add(e)) e.groupId = gid;
                    }
                }
            }
        }
        // a split-off part inherits the chain flag of the group it came from
        if (eff.containsValue(SPLIT_GROUP)) {
            int from = rowGroup.getOrDefault(dragStartRow, Bookmarks.NO_GROUP);
            int above = rowGroup.getOrDefault(Math.min(dragStartRow, dragEndRow) - 1, Bookmarks.NO_GROUP);
            Bookmarks.GroupMeta src = page.metas.get(above != Bookmarks.NO_GROUP ? above : from);
            if (src != null) {
                Bookmarks.GroupMeta m = page.meta(splitId);
                m.chain = src.chain;
                m.collapsed = src.collapsed;
                m.crafting = src.crafting;
            }
        }
        page.normalize();
        Bookmarks.save();
    }

    // ---------------------------------------------------------------- drawing

    @SubscribeEvent(priority = EventPriority.LOW)
    static void onForeground(ScreenEvent.Render.Post event) {
        Screen screen = event.getScreen();
        if (!applies(screen)) return;
        Bookmarks.ensureLoaded();
        layout(screen);
        if (!active) return;
        GuiGraphics g = event.getGuiGraphics();
        Pose.front(g);
        Pose pose = Pose.of(g);
        pose.pushMatrix();
        pose.identity();
        pose.translateZ(PANEL_Z);
        try {
            draw(g, event.getMouseX(), event.getMouseY());
            // the item being dragged out of the panel, and the slots it can be dropped on
            BookmarkDrag.render(g, event.getMouseX(), event.getMouseY());
        } finally {
            pose.popMatrix();
        }
    }

    /**
     * The addon's buttons are drawn with vanilla's button sprites (NEI's way, see {@link NeiSettings}), not as flat
     * colors: resource packs and mods that restyle the game's buttons (ATM9's dark mode, for one) restyle these too.
     */
    static void button(GuiGraphics g, Font font, int x, int y, int w, int h, String label, boolean over) {
        button(g, font, x, y, w, h, label, over, true);
    }

    static void button(GuiGraphics g, Font font, int x, int y, int w, int h, String label, boolean over, boolean enabled) {
        NeiSettings.button(g, font, x, y, w, h, label, !enabled ? 0 : over ? 2 : 1);
    }

    /** 1.21.1 draws with a depth test: the panel sits in front of the container's own items. */
    static final float PANEL_Z = 100f;

    private static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    /**
     * Width of the header and footer bars: the panel's width, or 64 px for the page arrows when the slots are narrower
     * (the bars then reach into the free column beside the slots, never past it).
     */
    private static int barW() {
        return Math.max(pw, Math.min(columnW, 64));
    }

    // top bar: grid page buttons
    private static int hdrPrevX() {
        return px;
    }

    private static int hdrNextX() {
        return px + barW() - BTN;
    }

    private static int hdrY() {
        return py;
    }

    // bottom bar: bookmark page ("namespace") buttons
    private static int nsLabelW() {
        return 28;
    }

    /** Keeps the bookmark-page buttons clear of JEI's own toggle buttons in the bottom-left corner. */
    private static int nsCenter() {
        int bw = barW();
        int reserve = band == 0 && bw >= 150 ? 92 : 0;
        int center = px + reserve + (bw - reserve) / 2;
        // leave room on the right for the P button (pull items); narrow panels (big GUI scales) shift the whole row left
        int latest = px + bw - (nsLabelW() / 2 + 2 + BTN + 2 + BTN);
        int c = Math.max(px + nsLabelW() / 2 + 2 + BTN, Math.min(center, latest));
        return footMinPrev > 0 ? Math.max(c, footMinPrev + nsLabelW() / 2 + 2 + BTN) : c;
    }

    private static int nsPrevX() {
        return nsCenter() - nsLabelW() / 2 - 2 - BTN;
    }

    private static int nsNextX() {
        return nsCenter() + nsLabelW() / 2 + 2;
    }

    /** NEI hides the bookmark page switch while nothing is bookmarked; here it also stays once there is a second page. */
    private static boolean nsShown(Bookmarks.Page page) {
        return Bookmarks.pageCount() > 1 || !page.entries.isEmpty();
    }

    /** NEI's "P" button: right of the bookmark page arrows. */
    private static int pullX() {
        return nsNextX() + BTN + 2;
    }

    /** NEI shows it only with a chest open and bookmarks to pull. */
    private static boolean pullShown(Bookmarks.Page page) {
        return Pull.available() && !page.entries.isEmpty() && pullX() + BTN <= (footMinPrev > 0 ? Math.max(px + barW(), footLimit) : px + barW());
    }

    /** Giving needs creative mode or cheat mode (JEI's, EMI's or this addon's). */
    static boolean canGive() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && mc.player.isCreative() || JeiGive.cheating() || EmiCompat.cheatMode();
    }

    /**
     * The give key over a crafting-chain group's strip: gives what the chain is missing from outside (the red ingredients
     * of its Shift + Ctrl tooltip), so autocrafting can run: base items in the amounts that are short, and for a tool that is
     * short of durability as many new tools as cover it. Always into the inventory (JEI's "give to the mouse" mode would
     * leave only the last item on the cursor). Fluids are skipped (they cannot be given as items).
     */
    private static boolean giveMissing(Bookmarks.Page page, int gid) {
        Map<String, Object[]> give = new LinkedHashMap<>();
        try {
            // the give plan keeps the crafted-again-on-top amount it always had (the Shift + Ctrl tooltip), not the Shift + C one
            computeShift(page, gid, true, give);
        } catch (RuntimeException e) {
            NeiAddon.LOGGER.warn("Could not work out the missing ingredients of group {}", gid, e);
            return false;
        }
        int given = 0;
        StringBuilder what = new StringBuilder();
        int listed = 0;
        for (Map.Entry<String, Object[]> e : give.entrySet()) {
            // #46: the amounts given, so the give plan can be compared with the crafting plan in the
            // log; a GregTech chain can list a lot of kinds, so the line lists at most 60 and counts the rest
            if (listed++ < 60) {
                what.append(", ").append(e.getKey()).append(" x").append(e.getValue()[1]);
            }
            if (JeiGive.give((ItemStack) e.getValue()[0], (Long) e.getValue()[1], true)) given++;
        }
        if (give.size() > 60) {
            what.append(" (+").append(give.size() - 60).append(" more)");
        }
        NeiAddon.LOGGER.info("Gave the missing ingredients of bookmark group {}: {} of {} item kind(s){}", gid, given,
            give.size(), what);
        return true;
    }

    /**
     * #103: the give key over a plain (non-chain) bookmark group's strip or the page label: gives every bookmarked item
     * in the group into the inventory at its bookmarked amount (or the Stack Controls amount for a bookmark without an
     * explicit count).
     */
    private static boolean giveGroupItems(Bookmarks.Page page, int gid) {
        Map<String, Object[]> give = new LinkedHashMap<>();
        for (Bookmarks.Entry e : page.entries) {
            if (e.groupId != gid || e.isBee() || e.key == null || e.type == ChainItem.Type.INGREDIENT) continue;
            ItemStack stack = stackOf(e);
            if (stack.isEmpty() || (!FluidStacks.isFluid(stack) && FluidStacks.isMilli(stack))) continue;
            String id = e.itemId();
            if (id == null) continue;
            long qty = e.amount > 0 ? e.amount : QuantityField.scrollMultiplier(stack);
            Object[] slot = give.computeIfAbsent(id, k -> new Object[] { stack, 0L });
            slot[1] = (Long) slot[1] + qty;
        }
        if (give.isEmpty()) return false;
        int given = 0;
        StringBuilder what = new StringBuilder();
        int listed = 0;
        for (Map.Entry<String, Object[]> e : give.entrySet()) {
            if (listed++ < 60) {
                what.append(", ").append(e.getKey()).append(" x").append(e.getValue()[1]);
            }
            if (JeiGive.give((ItemStack) e.getValue()[0], (Long) e.getValue()[1], true)) given++;
        }
        if (give.size() > 60) {
            what.append(" (+").append(give.size() - 60).append(" more)");
        }
        NeiAddon.LOGGER.info("Gave items of bookmark group {}: {} of {} item kind(s){}", gid, given,
            give.size(), what);
        return given > 0;
    }

    private static void draw(GuiGraphics g, int mx, int my) {
        Font font = Minecraft.getInstance().font;
        lastMx = mx;
        lastMy = my;
        Bookmarks.Page page = Bookmarks.page();
        buildCells(page);
        groupAreas.clear();
        List<String> tip = null;
        GroupTip groupTip = null;
        ItemStack tipStack = ItemStack.EMPTY;

        // top bar
        int pages = gridPages();
        boolean overPrev = in(mx, my, hdrPrevX(), hdrY(), BTN, BTN);
        boolean overNext = in(mx, my, hdrNextX(), hdrY(), BTN, BTN);
        int labX = px + BTN;
        int labW = barW() - BTN * 2;
        boolean overLabel = in(mx, my, labX, hdrY(), labW, BTN);
        if (pages > 1 || !page.entries.isEmpty()) {
            boolean canGridPage = pages > 1;
            button(g, font, hdrPrevX(), hdrY(), BTN, BTN, "<", overPrev && canGridPage, canGridPage);
            button(g, font, hdrNextX(), hdrY(), BTN, BTN, ">", overNext && canGridPage, canGridPage);
            String label = isChain(page, Bookmarks.NO_GROUP) ? "§2[§r" + (gridPage + 1) + "/" + pages + "§2]§r"
                : (gridPage + 1) + "/" + pages;
            g.drawString(font, label, labX + (labW - font.width(label)) / 2, hdrY() + 4, 0xFFFFFFFF, true);
        }
        if (overLabel && !page.entries.isEmpty()) {
            groupTip = groupTip(page, Bookmarks.NO_GROUP, true);
        }

        // bottom bar
        boolean nsOn = nsShown(page);
        boolean canNsPrev = Bookmarks.pageCount() > 1;
        boolean canNsNext = Bookmarks.pageCount() > 1 || !page.entries.isEmpty();
        boolean overNsPrev = nsOn && in(mx, my, nsPrevX(), footY, BTN, BTN);
        boolean overNsNext = nsOn && in(mx, my, nsNextX(), footY, BTN, BTN);
        String ns = (Bookmarks.activePage + 1) + "/" + Bookmarks.pageCount();
        if (nsOn) {
            button(g, font, nsPrevX(), footY, BTN, BTN, "<", overNsPrev && canNsPrev, canNsPrev);
            button(g, font, nsNextX(), footY, BTN, BTN, ">", overNsNext && canNsNext, canNsNext);
            g.drawString(font, ns, nsCenter() - font.width(ns) / 2, footY + 4, 0xFFFFFFFF, true);
        }
        if (overNsPrev || overNsNext) tip = List.of(Lang.get("neiaddon.bookmarks.page", ns), "§7" + Lang.get("neiaddon.bookmarks.page_scroll"));
        boolean overPull = pullShown(page) && in(mx, my, pullX(), footY, BTN, BTN);
        if (pullShown(page)) button(g, font, pullX(), footY, BTN, BTN, "P", overPull);
        if (overPull) tip = List.of(Lang.get("neiaddon.bookmarks.pull"), "§7" + Lang.get("neiaddon.bookmarks.pull_missing"));

        // group strip
        Map<Integer, Integer> eff = preview();
        int first = firstRow();
        int last = Math.min(totalRows, first + rows);
        int hoverStripRow = (dragMode == 0 && reorder == null && moveGroup < 0) ? stripRowAt(mx, my) : -1;
        if (hoverStripRow >= 0) {
            int gid = rowGroup.getOrDefault(hoverStripRow, Bookmarks.NO_GROUP);
            groupTip = groupTip(page, gid, false);
        }
        final int fHoverStripRow = hoverStripRow;
        final int fMoveTargetRow = moveGroup > 0 ? clampRow(my) : -1;
        Pose.batched(g, () -> {
            if (fHoverStripRow >= 0) {
                int y = gridTop + (fHoverStripRow - first) * SLOT;
                g.fill(px, y, px + STRIP, y + SLOT, HIGHLIGHT);
            } else if (dragMode != 0 && dragMoved) {
                int lo = Math.min(dragStartRow, dragEndRow);
                int hi = Math.max(dragStartRow, dragEndRow);
                for (int r = Math.max(lo, first); r <= Math.min(hi, last - 1); r++) {
                    g.fill(px, gridTop + (r - first) * SLOT, px + STRIP, gridTop + (r - first + 1) * SLOT, DRAG_COLOR);
                }
            }
            if (moveGroup > 0) {
                for (int rr = first; rr < last; rr++) {
                    if (rowGroup.getOrDefault(rr, Bookmarks.NO_GROUP) == moveGroup) {
                        g.fill(px, gridTop + (rr - first) * SLOT, px + STRIP, gridTop + (rr - first + 1) * SLOT, DRAG_COLOR);
                    }
                }
            }
            int r = 0;
            while (r < totalRows) {
                int gid = eff.getOrDefault(r, Bookmarks.NO_GROUP);
                int end = r;
                while (end + 1 < totalRows && eff.getOrDefault(end + 1, Bookmarks.NO_GROUP) == gid) end++;
                int cs = Math.max(r, first);
                int ce = Math.min(end, last - 1);
                if (cs <= ce) {
                    int top = gridTop + (cs - first) * SLOT;
                    int height = (ce - cs + 1) * SLOT;
                    if (gid > 0) {
                        int color = isChain(page, gid) ? GROUP_CHAIN : GROUP_NONE;
                        drawBracket(g, top, height, r >= first, end < last, color);
                        groupAreas.add(new GroupArea(gid, new Rect2i(px, top, pw, height)));
                    } else {
                        g.fill(px + 3, top + 2, px + 4, top + height - 2, SHADOW);
                    }
                }
                r = end + 1;
            }
        });

        // slots
        // block items need the GUI's 3D light; something drawn before this panel (EMI's list, one of its tooltips) can leave
        // the flat light set, and the items then show without their shading until a tooltip resets it (#68)
        com.mojang.blaze3d.platform.Lighting.setupFor3DItems();
        Cell hover = reorder == null ? cellAt(mx, my) : null;
        Hold hold = hold(page, hover, mx, my);
        visCells.clear();
        visStacks.clear();
        visShown.clear();
        int visCount = 0;
        beginSlide(page);
        beginAppear(page);
        Set<String> reorderFamily = (reorder != null && reorderRecipe != null) ? family(page, reorder.groupId, reorderRecipe) : Set.of();
        for (Cell c : cells) {
            if (c.row() < first || c.row() >= last) continue;
            int x = cellX(c);
            int y = cellY(c);
            if (AddonConfig.BM_ANIMATION.get()) {
                int[] at = slideTo(new SlideKey(c.entry(), slideOcc.getOrDefault(c, 0)), x, y);
                x = at[0];
                y = at[1];
            }
            boolean isReorderSlot = reorder != null && (c.entry() == reorder
                || (!reorderFamily.isEmpty() && c.entry().isRecipe() && c.entry().groupId == reorder.groupId && reorderFamily.contains(c.entry().recipeId)));
            boolean hovered = c == hover || isReorderSlot;
            boolean recipeResult = c.recipe() != null && c.entry().type != ChainItem.Type.INGREDIENT;
            Shown shown = shownOf(page, c, hold);
            int shownColor = shownColor(page, c, shown);
            int bg = 0;
            if (isReorderSlot) bg = 0;
            else if (shownColor != 0) bg = shownColor;
            else if (hovered) bg = HIGHLIGHT;
            else if (recipeResult && shown != Shown.SHIFT && AddonConfig.BM_MARKER_MODE.get() == 2) bg = RESULT_BG;
            ItemStack stack = stackOf(c.entry());
            if (visCount == visXs.length) {
                int next = visCount << 1;
                visXs = java.util.Arrays.copyOf(visXs, next);
                visYs = java.util.Arrays.copyOf(visYs, next);
                visBg = java.util.Arrays.copyOf(visBg, next);
                visRecipeResult = java.util.Arrays.copyOf(visRecipeResult, next);
                visReorder = java.util.Arrays.copyOf(visReorder, next);
            }
            visCells.add(c);
            visStacks.add(stack);
            visShown.add(shown);
            visXs[visCount] = x;
            visYs[visCount] = y;
            visBg[visCount] = bg;
            visRecipeResult[visCount] = recipeResult;
            visReorder[visCount] = isReorderSlot;
            visCount++;
            if (c == hover) tipStack = stack;
        }
        endSlide();
        final int fVisCount = visCount;
        Pose.batched(g, () -> {
            for (int i = 0; i < fVisCount; i++) {
                int bg = visBg[i];
                if (bg != 0) {
                    g.fill(visXs[i], visYs[i], visXs[i] + SLOT, visYs[i] + SLOT, bg);
                }
            }
        });
        ITEM_BATCH.reset();
        for (int i = 0; i < visCount; i++) {
            if (visReorder[i]) continue;
            Cell c = visCells.get(i);
            ItemStack stack = visStacks.get(i);
            float scale = AddonConfig.BM_APPEAR_ANIMATION.get()
                ? appearScale(new SlideKey(c.entry(), slideOcc.getOrDefault(c, 0))) : 1f;
            if (scale < 1f || c.entry().isBee() || !ITEM_BATCH.add(stack, visXs[i], visYs[i])) {
                Pose cellPose = Pose.of(g);
                cellPose.pushMatrix();
                cellPose.translate(visXs[i], visYs[i]);
                if (scale < 1f) {
                    cellPose.translate(SLOT * (1f - scale) * 0.5f, SLOT * (1f - scale) * 0.5f);
                    cellPose.scale(scale, scale);
                }
                cellPose.scale(SLOT / 18f, SLOT / 18f);
                if (c.entry().isBee()) Bees.draw(g, c.entry().itemId(), 1, 1);
                else FluidStacks.item(g, stack, 1, 1);
                cellPose.popMatrix();
            }
        }
        ITEM_BATCH.flush(g, SLOT);
        endAppear();
        for (int i = 0; i < visCount; i++) {
            if (visReorder[i]) continue;
            Cell c = visCells.get(i);
            ItemStack stack = visStacks.get(i);
            Shown shown = visShown.get(i);
            boolean recipeResult = visRecipeResult[i];
            Pose cellPose = Pose.of(g);
            cellPose.pushMatrix();
            cellPose.translate(visXs[i], visYs[i]);
            cellPose.scale(SLOT / 18f, SLOT / 18f);
            g.renderItemDecorations(font, stack, 1, 1, null);
            long amount = shownAmount(c, shown);
            if (amount > 0 || (shown == Shown.REAL && !c.entry().isBee())) {
                String text = FluidStacks.isMilli(stack) ? FluidStacks.milliLabel(amount) : format(amount);
                drawSmall(g, font, text, 1 + 16 - font.width(text) * 0.5f, 1 + 16 - 9 * 0.5f, 0xFFFFFFFF);
            }
            long stored = StorageCounts.count(stack);
            if (stored > 0 && !c.firstOutput()) drawSmall(g, font, format(stored), 1, 1, 0xFF55FFFF);
            if (c.firstOutput()) {
                ChainDetails.Calc calc = c.calc();
                boolean output = calc != null && Bookmarks.chain(page, c.groupId()).outputRecipes.contains(calc.item.recipeId);
                long real = calc != null ? calc.realMultiplier : c.entry().multiplier();
                if (shown == Shown.REAL) drawSmall(g, font, "x" + format(real), 1, 1, 0xFFFFFFFF);
                else if (shown == Shown.SHIFT) drawSmall(g, font, "x" + format(calc != null ? calc.calculatedMultiplier() : real), 1, 1, 0xFFFFFFFF);
                else if (output || real > 1) drawSmall(g, font, "x" + format(real), 1, 1, 0xFF000000 | AddonConfig.BM_MARKER_COLOR.get());
            }
            if (recipeResult && (c.firstOutput() || AddonConfig.BM_MARKER_MODE.get() == 1)) drawRecipeMarker(g, font, c, 0, 0);
            else if (jeiStyle(c)) drawRecipeMarker(g, font, c, 0, 0);
            if (chooserCell(page, c)) drawSmall(g, font, "*", 1, 1 + 16 - 9 * 0.5f, 0xFFE0E0E0);
            cellPose.popMatrix();
        }
        visCells.clear();
        visStacks.clear();
        visShown.clear();
        drawBorders(g, page, first, last);

        // tooltips (none while an item on the cursor would be deleted or while Item Subsets is under the mouse)
        if (HeldItemDelete.active(McCompat.screen(), mx, my) || Subsets.contains(mx, my)) {
            // see HeldItemDelete / Subsets
        } else if (reorder != null) {
            Pose.begin(g, Pose.OVER);
            if (reorder.isBee()) Bees.draw(g, reorder.itemId(), mx - 8, my - 8);
            else FluidStacks.item(g, stackOf(reorder), mx - 8, my - 8);
            Pose.end(g);
        } else if (hover != null && hover.entry().isBee() && dragMode == 0) {
            beeTooltip(g, font, hover, mx, my);
        } else if (!tipStack.isEmpty() && dragMode == 0) {
            itemTooltip(g, font, tipStack, hover, mx, my);
        } else if (groupTip != null && dragMode == 0 && tip == null) {
            drawGroupTip(g, font, groupTip, mx, my);
        } else if (tip != null && dragMode == 0) {
            List<FormattedCharSequence> lines = new ArrayList<>();
            for (String s : tip) lines.add(Component.literal(s).getVisualOrderText());
            g.renderTooltip(font, lines, mx, my);
        }
    }

    /** NEI's slot borders: a box around the slots of a collapsed group or a collapsed recipe. */
    private static void drawBorders(GuiGraphics g, Bookmarks.Page page, int first, int last) {
        Pose.batched(g, () -> {
            for (Cell c : cells) {
                if (c.row() < first || c.row() >= last) continue;
                String id = borderIds.get(c.slot());
                if (id == null) continue;
                int color = !isChain(page, c.groupId()) ? 0xFF666666 : isCollapsed(page, c.groupId()) ? GROUP_CHAIN : RECIPE_BORDER;
                int x = cellX(c);
                int y = cellY(c);
                if (c.col() == 0 || !id.equals(borderIds.get(c.slot() - 1))) g.fill(x, y, x + 1, y + SLOT, color);
                if (c.col() + 1 == cols || !id.equals(borderIds.get(c.slot() + 1))) g.fill(x + SLOT - 1, y, x + SLOT, y + SLOT, color);
                if (c.row() == first || !id.equals(borderIds.get(c.slot() - cols))) g.fill(x, y, x + SLOT, y + 1, color);
                if (c.row() == last - 1 || !id.equals(borderIds.get(c.slot() + cols))) g.fill(x, y + SLOT - 1, x + SLOT, y + SLOT, color);
            }
        });
    }

    private static void drawBracket(GuiGraphics g, int top, int height, boolean startsHere, boolean endsHere,
        int color) {
        int half = STRIP / 2;
        int pad = SLOT / 4;
        int left = px + STRIP - half - 1;
        int bottom = top + height;
        int lineTop = top;
        int lineBottom = bottom;
        if (startsHere) {
            g.fill(left, top + pad, left + half, top + pad + 1, color);
            lineTop = top + pad + 1;
        }
        if (endsHere) {
            g.fill(left, bottom - pad, left + half, bottom - pad + 1, color);
            lineBottom = bottom - pad;
        }
        g.fill(left, lineTop, left + 1, lineBottom, color);
    }

    // ---------------------------------------------------------------- recipe markers and pictures

    private static Object cacheOwner;
    private static int cacheGeneration;
    private static final Map<String, Optional<IDrawable>> icons = new HashMap<>();
    private static final Map<String, IRecipeLayoutDrawable<?>> pictures = new HashMap<>();
    private static final java.util.Set<String> noPicture = new java.util.HashSet<>();
    private static final Map<String, EmiCompat.Picture> emiPictures = new HashMap<>();
    private static final java.util.Set<String> noEmiPicture = new java.util.HashSet<>();

    private static void checkCaches() {
        // the recipe lookup's generation also moves when EMI (re)loads its recipes
        if (cacheOwner != Calculator.runtime || cacheGeneration != RecipeLookup.generation()) {
            cacheOwner = Calculator.runtime;
            cacheGeneration = RecipeLookup.generation();
            icons.clear();
            pictures.clear();
            noPicture.clear();
            emiPictures.clear();
            noEmiPicture.clear();
        }
    }

    /** NEI's drawRecipeMarker: the recipe type's icon (when asked for) or an "R", small in the top right corner. */
    private static void drawRecipeMarker(GuiGraphics g, Font font, Cell c, int x, int y) {
        checkCaches();
        IDrawable icon = null;
        // a plain item from JEI's recipe bookmark button always shows the recipe type's icon, like JEI's own list
        boolean plain = c.recipe() == null;
        String recipe = tipRecipe(c);
        // a bee has no item stack to aim the lookup at: it just gets the "R", and must not poison the icon cache
        if (recipe != null && !c.entry().isBee() && (plain || AddonConfig.BM_HANDLER_ICON.get())) {
            icon = icons.computeIfAbsent(recipe, id -> {
                try {
                    RecipeLookup.Target<?> target = RecipeLookup.findTarget(id, c.entry().key.sample);
                    return Optional.ofNullable(target == null ? null : target.icon());
                } catch (RuntimeException e) {
                    return Optional.empty();
                }
            }).orElse(null);
        }
        if (icon != null && icon.getWidth() > 0 && icon.getHeight() > 0) {
            int biggest = Math.max(icon.getWidth(), icon.getHeight());
            // the Handler Icon Scale setting, never bigger than the slot
            float f = Math.min(6.4f * AddonConfig.BM_HANDLER_ICON_SCALE.get() / 100f, 16f) / biggest;
            Pose pose = Pose.of(g);
            pose.pushMatrix();
            // an item icon draws 150 above the pose: this puts it just in front of the slot's item and well behind tooltips (400)
            pose.translateZ(60f);
            pose.translate(x + 17 - icon.getWidth() * f, y + 1);
            pose.scale(f, f);
            icon.draw(g, 0, 0);
            pose.popMatrix();
        } else if (!plain && AddonConfig.BM_MARKER_MODE.get() == 1) {
            drawSmall(g, font, "R", x + 17 - font.width("R") * 0.5f, y + 1, 0xFF000000 | AddonConfig.BM_MARKER_COLOR.get());
        }
    }

    /** NEI recipeTooltipsMode: 0 never, 1 default view, 2 todo-list view, 3 always. */
    private static boolean recipePictureWanted(Bookmarks.Page page, Cell cell, String recipeId) {
        int mode = AddonConfig.BM_TOOLTIP_MODE.get();
        Bookmarks.GroupMeta meta = page.meta(cell.groupId());
        boolean todo = meta != null && meta.todo;
        return recipeId != null && (mode == 3 || mode == 1 && !todo || mode == 2 && todo);
    }

    /**
     * Is this a plain item from JEI's recipe bookmark button? It is shown like JEI's own list: the recipe type's icon, and
     * the recipe in its tooltip while Shift is held. An item saved with its recipe by the bookmark key (NEI
     * bookmarkItemsWithRecipe) looks like a plain item and shows the recipe as NEI's recipe tooltip mode says.
     */
    private static boolean jeiStyle(Cell cell) {
        return cell.recipe() == null && cell.entry().isPlain() && cell.entry().recipeId != null && cell.entry().jeiRecipe;
    }

    /** The recipe a tooltip shows: the recipe of a recipe item, or the one a plain item was bookmarked with. */
    private static String tipRecipe(Cell cell) {
        return cell.recipe() != null ? cell.recipe() : cell.entry().isPlain() ? cell.entry().recipeId : null;
    }

    private static IRecipeLayoutDrawable<?> picture(String recipeId, ItemStack hint) {
        checkCaches();
        if (pictures.containsKey(recipeId)) return pictures.get(recipeId);
        if (noPicture.contains(recipeId)) return null;
        try {
            RecipeLookup.Target<?> target = RecipeLookup.findTarget(recipeId, hint);
            IRecipeLayoutDrawable<?> layout = target == null ? null : target.layout();
            if (layout != null) {
                pictures.put(recipeId, layout);
                return layout;
            }
        } catch (RuntimeException e) {
            NeiAddon.LOGGER.warn("Could not draw recipe {} in the bookmark tooltip", recipeId, e);
        }
        noPicture.add(recipeId);
        return null;
    }

    /** EMI's picture of a recipe JEI has no layout of (under EMI, e.g. GregTech's); null without EMI or when EMI has none. */
    static EmiCompat.Picture emiPicture(String recipeId, ItemStack hint) {
        checkCaches();
        if (recipeId == null || EmiCompat.picturesFailed()) return null;
        if (emiPictures.containsKey(recipeId)) {
            EmiCompat.Picture cached = emiPictures.get(recipeId);
            return cached.broken() ? null : cached;
        }
        if (noEmiPicture.contains(recipeId)) return null;
        EmiCompat.Picture picture = EmiCompat.picture(recipeId, hint);
        if (picture != null) {
            emiPictures.put(recipeId, picture);
            return picture;
        }
        noEmiPicture.add(recipeId);
        return null;
    }

    /** Text at half size ({@code scale 0.5}) with its top left corner at (x, y), like NEI's {@code drawNEIOverlayText}. */
    private static void drawSmall(GuiGraphics g, Font font, String text, float x, float y, int color) {
        Pose pose = Pose.of(g);
        pose.pushMatrix();
        pose.translateZ(Pose.OVER);
        pose.translate(x, y);
        pose.scale(0.5f, 0.5f);
        g.drawString(font, text, 0, 0, color, true);
        pose.popMatrix();
    }

    // ---------------------------------------------------------------- animation (NEI's REI style animation)

    /** A bookmark and which of its slots (an item can fill several in a crafting chain), not the slot's number: that moves. */
    private record SlideKey(Bookmarks.Entry entry, int occurrence) {}

    private static final Map<Cell, Integer> slideOcc = new IdentityHashMap<>();

    private static Map<SlideKey, float[]> slideNow = new HashMap<>();
    private static Map<SlideKey, float[]> slideNext = new HashMap<>();
    private static Object slideKeyPage;
    private static int slideKeyGrid = -1;
    private static long slideStamp;
    private static float slideStep;

    private static void beginSlide(Bookmarks.Page page) {
        long now = System.nanoTime();
        float dt = slideStamp == 0 ? 0.05f : Math.min(0.1f, (now - slideStamp) / 1e9f);
        if (slideStamp != 0 && now - slideStamp > 500_000_000L) slideNow.clear();
        slideStamp = now;
        slideStep = 1f - (float) Math.exp(-dt * 16f);
        // a different page or a scrolled grid shows other bookmarks: they appear where they are
        if (slideKeyPage != page || slideKeyGrid != gridPage) {
            slideNow.clear();
            slideKeyPage = page;
            slideKeyGrid = gridPage;
        }
        slideNext.clear();
        slideOcc.clear();
        // the occurrence counts are only read by the animations
        if (!AddonConfig.BM_ANIMATION.get() && !AddonConfig.BM_APPEAR_ANIMATION.get()) return;
        Map<Bookmarks.Entry, Integer> counts = new IdentityHashMap<>();
        for (Cell c : cells) slideOcc.put(c, counts.merge(c.entry(), 1, Integer::sum) - 1);
    }

    private static final Map<SlideKey, Long> appearStart = new HashMap<>();
    private static Set<SlideKey> appearPrev = new HashSet<>();
    private static Set<SlideKey> appearNext = new HashSet<>();
    private static Object appearPage;
    private static int appearGrid = -1;
    private static long appearStamp;
    private static long appearNow;

    private static void beginAppear(Bookmarks.Page page) {
        if (!AddonConfig.BM_APPEAR_ANIMATION.get()) {
            appearStart.clear();
            appearPrev.clear();
            appearNext.clear();
            return;
        }
        appearNow = System.nanoTime();
        if (appearPage != page || appearGrid != gridPage || (appearStamp != 0 && appearNow - appearStamp > 500_000_000L)) {
            appearPrev.clear();
            appearStart.clear();
            // what the page already holds does not pop in when it is opened or switched to
            for (Cell c : cells) appearPrev.add(new SlideKey(c.entry(), slideOcc.getOrDefault(c, 0)));
            appearPage = page;
            appearGrid = gridPage;
        }
        appearStamp = appearNow;
        appearNext.clear();
        // every cell of the page, drawn or not: a row scrolled into view is not a new bookmark
        for (Cell c : cells) appearNext.add(new SlideKey(c.entry(), slideOcc.getOrDefault(c, 0)));
    }

    private static float appearScale(SlideKey key) {
        if (!appearPrev.contains(key)) appearStart.putIfAbsent(key, appearNow);
        Long start = appearStart.get(key);
        if (start == null) return 1f;
        float t = Math.min(1f, (appearNow - start) / 180_000_000f);
        if (t >= 1f) {
            appearStart.remove(key);
            return 1f;
        }
        float inv = 1f - t;
        return Math.max(0.05f, 1f - inv * inv * inv);
    }

    private static void endAppear() {
        Set<SlideKey> done = appearPrev;
        appearPrev = appearNext;
        appearNext = done;
        appearStart.keySet().retainAll(appearPrev);
    }

    private static int[] slideTo(SlideKey key, int x, int y) {
        float[] at = slideNow.get(key);
        if (at == null) {
            at = new float[] { x, y };
        } else {
            at[0] += (x - at[0]) * slideStep;
            at[1] += (y - at[1]) * slideStep;
            if (Math.abs(x - at[0]) < 0.5f) at[0] = x;
            if (Math.abs(y - at[1]) < 0.5f) at[1] = y;
        }
        slideNext.put(key, at);
        return new int[] { Math.round(at[0]), Math.round(at[1]) };
    }

    private static void endSlide() {
        Map<SlideKey, float[]> done = slideNow;
        slideNow = slideNext;
        slideNext = done;
    }

    private static String format(long amount) {
        if (amount >= 10_000_000) return (amount / 1_000_000) + "M";
        if (amount >= 10_000) return (amount / 1000) + "k";
        return Long.toString(amount);
    }

    /** A tooltip over a group: text lines, then icon sections (what NEI's RecipeChainTooltipLineHandler draws). */
    private record GroupTip(List<String> lines, List<Section> sections) {}

    /**
     * One icon list of a tooltip (NEI's ItemsTooltipLineHandler): {@code amounts} is empty when no amounts are drawn,
     * {@code active} is the highlighted item (-1 for none).
     */
    /** {@code durability}: indices of tools, whose amount is durability (drawn blue) instead of a count. */
    private record Section(String label, String labelColor, List<ItemStack> stacks, List<Long> amounts,
        int maxRows, int maxNamedRows, int active, int missing, java.util.Set<Integer> durability) {

        Section(String label, List<ItemStack> stacks, List<Long> amounts, int maxRows, int active, int missing,
            java.util.Set<Integer> durability) {
            this(label, "§7", stacks, amounts, maxRows, 0, active, missing, durability);
        }

        Section(String label, List<ItemStack> stacks, List<Long> amounts, int maxRows, int active, int missing) {
            this(label, "§7", stacks, amounts, maxRows, 0, active, missing, java.util.Set.of());
        }
    }

    /** NEI's tooltip over the group strip / page label: "Bookmarks Group", its hotkeys, then the crafting chain. */
    private static GroupTip groupTip(Bookmarks.Page page, int gid, boolean label) {
        List<String> tip = new ArrayList<>();
        tip.add(Lang.get("neiaddon.bookmarks.group"));
        Map<String, String> k = new HashMap<>();
        String add = HotkeyTips.addKey();
        if (!label) k.put(HotkeyTips.keys("LMB", "Drag"), Lang.get("neiaddon.bookmarks.group_create"));
        if (gid > 0 || label) {
            k.put(HotkeyTips.keys("CTRL", "Scroll"), Lang.get("neiaddon.tree.change_quantity"));
            k.put(HotkeyTips.keys("CTRL", "ALT", "Scroll"), Lang.get("neiaddon.tree.change_quantity_step"));
            k.put("LMB", Lang.get("neiaddon.bookmarks.toggle_group_mode"));
            k.put("RMB", Lang.get("neiaddon.bookmarks.toggle_chain"));
            k.put(HotkeyTips.keys("SHIFT", add), Lang.get("neiaddon.bookmarks.remove_group"));
            k.put(HotkeyTips.keys("CTRL", HotkeyTips.chatKey()), Lang.get("neiaddon.tree.toolbar.link"));
            k.put(HotkeyTips.keys("ALT", "LMB"), Lang.get("neiaddon.bookmarks.toggle_collapse"));
            if (isChain(page, gid)) {
                k.put(CalcKeys.TREE.getTranslatedKeyMessage()
                    .getString(), Lang.get("key.neiaddon.open_crafting_tree"));
                HotkeyTips.craftKeys(k);
                if (canGive()) k.put(CalcKeys.GIVE.getTranslatedKeyMessage()
                    .getString(), Lang.get(page.hasRecipes(gid) ? "neiaddon.bookmarks.give_missing" : "neiaddon.bookmarks.give_group"));
            } else if (canGive()) {
                k.put(CalcKeys.GIVE.getTranslatedKeyMessage()
                    .getString(), Lang.get("neiaddon.bookmarks.give_group"));
            }
            HotkeyTips.pullKeys(k);
        }
        if (!label && gid > 0) {
            k.put(HotkeyTips.keys("RMB", "Drag"), Lang.get("neiaddon.bookmarks.remove_exclude_group"));
            k.put(HotkeyTips.keys("SHIFT", "LMB", "Drag"), Lang.get("neiaddon.bookmarks.move_position"));
        }
        tip.addAll(HotkeyTips.hotkeyLines(k));
        boolean chain = isChain(page, gid);
        List<Section> sections = chain ? chainSections(page, gid)
            : (AddonConfig.BM_GROUP_MISSING.get() && (gid > 0 || label)) ? plainGroupMissingSections(page, gid)
                : List.of();
        if (chain && !sections.isEmpty() && !AddonConfig.BM_TIP_VERTICAL.get()) tip.add("§b" + Lang.get("neiaddon.bookmarks.crafting_chain"));
        return new GroupTip(tip, sections);
    }

    /** #88: missing items / ingredients when holding Shift over a plain (non-chain) group or the top bar. */
    private static List<Section> plainGroupMissingSections(Bookmarks.Page page, int gid) {
        if (!shift()) return List.of();
        Map<String, Object[]> wanted = new LinkedHashMap<>();
        for (Bookmarks.Entry e : page.entries) {
            if (e.groupId != gid || e.isBee() || e.key == null || e.type == ChainItem.Type.INGREDIENT) continue;
            String id = e.itemId();
            if (id == null) continue;
            long qty = Math.max(1L, e.amount);
            Object[] slot = wanted.computeIfAbsent(id, k -> new Object[] { e.key.sample, 0L });
            slot[1] = (Long) slot[1] + qty;
        }
        if (wanted.isEmpty()) return List.of();
        boolean vertical = AddonConfig.BM_TIP_VERTICAL.get();
        int maxRows = vertical ? verticalMaxRows() : tipRows();
        int namedRows = vertical ? verticalNamedRows(maxRows) : 0;
        Map<String, Long> have = inventoryCounts();
        List<Map.Entry<String, Object[]>> missing = new ArrayList<>();
        List<Map.Entry<String, Object[]>> available = new ArrayList<>();
        for (Map.Entry<String, Object[]> e : wanted.entrySet()) {
            long need = (Long) e.getValue()[1];
            long inv = have.getOrDefault(e.getKey(), 0L);
            long shortBy = need - inv;
            if (shortBy > 0) missing.add(Map.entry(e.getKey(), new Object[] { e.getValue()[0], shortBy }));
            if (inv > 0) available.add(Map.entry(e.getKey(), new Object[] { e.getValue()[0], Math.min(need, inv) }));
        }
        List<Section> out = new ArrayList<>();
        if (!missing.isEmpty()) out.add(sectionOf(Lang.get("neiaddon.bookmarks.missing_items"), "§c", missing, maxRows, namedRows, missing.size()));
        if (!available.isEmpty()) out.add(sectionOf(Lang.get("neiaddon.tree.items.ingredients"), "§e", available, maxRows, namedRows, 0));
        return out;
    }

    /** NEI's RecipeChainTooltipLineHandler.createLines without Shift: what the chain makes and what it needs. */
    private static List<Section> chainSections(Bookmarks.Page page, int gid) {
        if (McCompat.shift()) {
            // plain Shift plans only what is still missing (as Shift + C does); Shift + Ctrl crafts the full amount again
            List<Section> counted = chainSectionsShift(page, gid, McCompat.ctrl());
            if (!counted.isEmpty()) return counted;
        }
        ChainDetails details = page.hasRecipes(gid) ? Bookmarks.chain(page, gid) : null;
        if (details == null) return List.of();
        ChainMath math = details.math;
        Map<String, Object[]> outputs = new LinkedHashMap<>();
        Map<String, Object[]> inputs = new LinkedHashMap<>();
        for (ChainItem item : math.recipeResults) {
            long amount = item.amount() - math.requiredAmount.getOrDefault(item, 0L);
            if (amount > 0 && math.outputRecipes.containsKey(item.recipeId)) sum(outputs, item, amount);
        }
        for (ChainItem item : math.initialItems) {
            long amount = math.requiredAmount.getOrDefault(item, 0L);
            if (amount > 0) sum(inputs, item, amount);
        }
        for (ChainItem item : math.recipeIngredients) {
            long amount = math.requiredAmount.containsKey(math.preferredItems.get(item)) ? 0
                : math.requiredAmount.getOrDefault(item, item.amount());
            if (amount > 0) sum(inputs, item, amount);
        }
        toolsByDurability(math, inputs, inputs, null);
        List<Section> out = new ArrayList<>();
        if (AddonConfig.BM_TIP_VERTICAL.get()) {
            int maxRows = verticalMaxRows();
            if (!outputs.isEmpty()) out.add(sectionOf(Lang.get("neiaddon.bookmarks.crafting_chain"), "§b", byAmount(outputs),
                tipRows(), outputs.size() == 1 ? 1 : 0, 0));
            if (!inputs.isEmpty()) out.add(sectionOf(Lang.get("neiaddon.tree.items.ingredients"), "§e", byAmount(inputs),
                maxRows, 0, 0));
        } else {
            addSection(out, Lang.get("neiaddon.tree.items.results"), outputs);
            addSection(out, Lang.get("neiaddon.tree.items.ingredients"), inputs);
        }
        return out;
    }

    // ---- Shift: the chain with the inventory counted (NEI's RecipeChainTooltipLineHandler with the Shift key held)

    private record ShiftCache(Bookmarks.Page page, int gid, boolean again, long at, List<Section> sections) {}

    private static ShiftCache shiftCache;

    /** Everything the open menu holds (no crafting result slot), as item id to count. */
    private static Map<String, Long> inventoryCounts() {
        Map<String, Long> have = new LinkedHashMap<>();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return have;
        for (net.minecraft.world.inventory.Slot slot : mc.player.containerMenu.slots) {
            if (slot.hasItem() && !CraftSlots.isResult(slot) && slot.mayPickup(mc.player)) {
                have.merge(RecipeData.idOf(slot.getItem()), (long) slot.getItem().getCount(), Long::sum);
            }
        }
        Map<String, Long> network = StorageCounts.networkItems(McCompat.screen());
        if (network != null) network.forEach((id, n) -> have.merge(id, n, Long::sum));
        return have;
    }

    private static ItemStack stackFor(ChainItem item) {
        if (item.payload instanceof Bookmarks.Entry e) return e.key.sample;
        return FluidStacks.stackOf(item.item);
    }

    private static void sumInto(Map<String, Object[]> into, ChainItem item, long amount) {
        ItemStack stack = stackFor(item);
        if (stack.isEmpty()) return;
        Object[] slot = into.computeIfAbsent(item.item, k -> new Object[] { stack, 0L });
        slot[1] = (Long) slot[1] + amount;
    }

    private static List<Map.Entry<String, Object[]>> byAmount(Map<String, Object[]> items) {
        List<Map.Entry<String, Object[]>> sorted = new ArrayList<>(items.entrySet());
        sorted.sort((a, b) -> {
            int c = Long.compare((Long) b.getValue()[1], (Long) a.getValue()[1]);
            return c != 0 ? c : a.getKey().compareTo(b.getKey());
        });
        return sorted;
    }

    private static Section sectionOf(String label, List<Map.Entry<String, Object[]>> entries, int missing) {
        return sectionOf(label, "§7", entries, tipRows(), 0, missing);
    }

    private static Section sectionOf(String label, String labelColor, List<Map.Entry<String, Object[]>> entries,
        int maxRows, int maxNamedRows, int missing) {
        List<ItemStack> stacks = new ArrayList<>();
        List<Long> amounts = new ArrayList<>();
        java.util.Set<Integer> durability = new java.util.HashSet<>();
        for (Map.Entry<String, Object[]> e : entries) {
            if (e.getValue().length > 2) durability.add(stacks.size());
            stacks.add((ItemStack) e.getValue()[0]);
            amounts.add((Long) e.getValue()[1]);
        }
        return new Section(label, labelColor, stacks, amounts, maxRows, maxNamedRows, -1, missing, durability);
    }

    /** Recomputed twice a second, not every frame. */
    private static List<Section> chainSectionsShift(Bookmarks.Page page, int gid, boolean again) {
        long now = System.currentTimeMillis();
        ShiftCache c = shiftCache;
        if (c != null && c.page() == page && c.gid() == gid && c.again() == again && now - c.at() < 500) return c.sections();
        List<Section> result;
        try {
            result = computeShift(page, gid, again);
        } catch (RuntimeException e) {
            NeiAddon.LOGGER.warn("Chain tooltip with inventory failed", e);
            result = List.of();
        }
        shiftCache = new ShiftCache(page, gid, again, now, result);
        return result;
    }

    /** {@code again}: what the inventory holds is crafted again on top (Shift + Ctrl + C); otherwise only what is missing (Shift + C). */
    private static List<Section> computeShift(Bookmarks.Page page, int gid, boolean again) {
        return computeShift(page, gid, again, null);
    }

    /** {@code give}, when not null, gets what is short: id -> {stack, how many to give}. */
    private static List<Section> computeShift(Bookmarks.Page page, int gid, boolean again, Map<String, Object[]> give) {
        ChainMath m = page.hasRecipes(gid) ? Bookmarks.autocraftChain(page, gid) : null;
        if (m == null) return List.of();
        Map<String, Long> have = inventoryCounts();
        m.initialItems.clear();
        if (again) {
            // Shift + Ctrl + C: what the inventory already holds is crafted again on top
            for (ChainItem item : m.recipeResults) {
                // a chanced result may not drop, so it never raises the runs of its recipe
                if (item.emptyFactor() || item.chanced || !m.outputRecipes.containsKey(item.recipeId)) continue;
                long amount = have.getOrDefault(item.item, 0L);
                if (amount < item.amount()) continue;
                long itemAmount = item.amount(m.outputRecipes.get(item.recipeId));
                if (itemAmount > 0) amount += itemAmount - amount % itemAmount;
                m.outputRecipes.put(item.recipeId, Math.max(m.outputRecipes.get(item.recipeId), item.multiplierFromAmount(amount)));
            }
        }
        for (Map.Entry<String, Long> e : have.entrySet()) {
            m.initialItems.add(new ChainItem(e.getKey(), null, ChainItem.Type.ITEM, 1, e.getValue(), null, null));
        }
        m.refresh();

        Map<String, Object[]> available = new LinkedHashMap<>();
        Map<String, Object[]> inputs = new LinkedHashMap<>();
        Map<String, Object[]> outputs = new LinkedHashMap<>();
        Map<String, Object[]> remainder = new LinkedHashMap<>();
        Map<String, Object[]> needed = new LinkedHashMap<>();
        for (ChainItem item : m.initialItems) {
            long amount = m.requiredAmount.getOrDefault(item, 0L);
            if (amount > 0) sumInto(available, item, amount);
        }
        for (ChainItem item : m.recipeIngredients) {
            long amount = m.requiredAmount.containsKey(m.preferredItems.get(item)) ? 0 : m.requiredAmount.getOrDefault(item, item.amount());
            if (amount > 0) sumInto(inputs, item, amount);
        }
        for (ChainItem item : m.recipeResults) {
            long amount = item.amount() - m.requiredAmount.getOrDefault(item, 0L);
            if (amount > 0) sumInto(m.outputRecipes.containsKey(item.recipeId) ? outputs : remainder, item, amount);
        }
        for (Map.Entry<ChainItem, Long> e : m.requiredAmount.entrySet()) {
            if (e.getKey().type == ChainItem.Type.RESULT && e.getValue() != 0) sumInto(needed, e.getKey(), e.getValue());
        }

        Map<String, Object[]> shortTools = new LinkedHashMap<>();
        toolsByDurability(m, inputs, available, shortTools);
        if (give != null) {
            for (Map.Entry<String, Object[]> e : inputs.entrySet()) {
                Object[] v = shortTools.containsKey(e.getKey()) ? shortTools.get(e.getKey()) : e.getValue();
                if (v.length > 2) continue; // a tool with enough durability (never in inputs, but be sure)
                give.put(e.getKey(), new Object[] { v[0], v[1] });
            }
        }

        // items that are short stay on top of the ingredients, the ones the inventory covers follow
        Map<String, Object[]> results = new LinkedHashMap<>(outputs);
        remainder.forEach(results::putIfAbsent);

        List<Section> out = new ArrayList<>();
        if (AddonConfig.BM_TIP_VERTICAL.get()) {
            int maxRows = verticalMaxRows();
            int namedRows = verticalNamedRows(maxRows);
            List<Map.Entry<String, Object[]>> resultList = byAmount(results);
            if (!resultList.isEmpty()) out.add(sectionOf(Lang.get("neiaddon.bookmarks.crafting_chain"), "§b", resultList,
                tipRows(), resultList.size() == 1 ? 1 : 0, 0));
            if (!needed.isEmpty()) out.add(sectionOf(Lang.get("neiaddon.bookmarks.required_crafts"), "§9", byAmount(needed),
                tipRows(), 0, 0));
            List<Map.Entry<String, Object[]>> missingList = byAmount(inputs);
            if (!missingList.isEmpty()) out.add(sectionOf(Lang.get("neiaddon.bookmarks.missing_items"), "§c", missingList,
                maxRows, namedRows, missingList.size()));
            List<Map.Entry<String, Object[]>> availList = new ArrayList<>();
            for (Map.Entry<String, Object[]> e : byAmount(available)) {
                if (!inputs.containsKey(e.getKey())) availList.add(e);
            }
            if (!availList.isEmpty()) out.add(sectionOf(Lang.get("neiaddon.tree.items.ingredients"), "§e", availList,
                maxRows, namedRows, 0));
        } else {
            List<Map.Entry<String, Object[]>> ingredients = new ArrayList<>(byAmount(inputs));
            int missing = ingredients.size();
            for (Map.Entry<String, Object[]> e : byAmount(available)) {
                if (!inputs.containsKey(e.getKey())) ingredients.add(e);
            }
            if (!results.isEmpty()) out.add(sectionOf(Lang.get("neiaddon.tree.items.results"), byAmount(results), 0));
            if (!needed.isEmpty()) out.add(sectionOf(Lang.get("neiaddon.bookmarks.required_crafts"), byAmount(needed), 0));
            if (!ingredients.isEmpty()) out.add(sectionOf(Lang.get("neiaddon.tree.items.ingredients"), ingredients, missing));
        }
        return out;
    }

    /**
     * Tools (a hammer, a file) are listed by the durability the chain's crafts take from them instead of by how many
     * there are: one tool does every craft that uses it until it wears out. Short (red) when the tools of that kind in
     * the inventory have less durability left than that.
     */
    private static void toolsByDurability(ChainMath m, Map<String, Object[]> inputs, Map<String, Object[]> available,
        Map<String, Object[]> shortTools) {
        Map<String, java.util.Set<String>> options = new LinkedHashMap<>();
        Map<String, long[]> need = new LinkedHashMap<>();
        Map<String, ItemStack> samples = new LinkedHashMap<>();
        for (ChainItem item : m.recipeIngredients) {
            ChainItem pref = m.preferredItems.get(item);
            if (pref != null && m.requiredAmount.containsKey(pref)) continue; // the chain crafts this one
            ItemStack stack = stackFor(item);
            if (!Tools.isTool(stack) || item.amount() <= 0) continue;
            String key = item.item;
            options.computeIfAbsent(key, k -> new java.util.HashSet<>(item.options))
                .addAll(item.options);
            samples.putIfAbsent(key, stack);
            long per = Math.max(1, Tools.durabilityPerCraft(stack));
            need.computeIfAbsent(key, k -> new long[1])[0] += item.amount() * per;
        }
        for (Map.Entry<String, long[]> e : need.entrySet()) {
            java.util.Set<String> ids = options.get(e.getKey());
            ids.add(e.getKey());
            for (String id : ids) {
                inputs.remove(id);
                available.remove(id);
            }
            long needed = e.getValue()[0];
            long have = Tools.durabilityInInventory(ids);
            (have >= needed ? available : inputs).put(e.getKey(), new Object[] { samples.get(e.getKey()), needed, "durability" });
            if (have < needed && shortTools != null) {
                // new tools to cover the durability that is short
                ItemStack sample = samples.get(e.getKey());
                long perTool = Math.max(1, sample.getMaxDamage() - sample.getDamageValue());
                shortTools.put(e.getKey(), new Object[] { sample, (needed - have + perTool - 1) / perTool });
            }
        }
    }

    private static void sum(Map<String, Object[]> into, ChainItem item, long amount) {
        Object[] slot = into.computeIfAbsent(item.item, k -> new Object[] { ((Bookmarks.Entry) item.payload).key.sample, 0L });
        slot[1] = (Long) slot[1] + amount;
    }

    /** Biggest amount first, like NEI's comparator (amount descending, then name). */
    private static void addSection(List<Section> out, String label, Map<String, Object[]> items) {
        if (items.isEmpty()) return;
        List<Map.Entry<String, Object[]>> sorted = new ArrayList<>(items.entrySet());
        sorted.sort((a, b) -> {
            int c = Long.compare((Long) b.getValue()[1], (Long) a.getValue()[1]);
            return c != 0 ? c : a.getKey().compareTo(b.getKey());
        });
        List<ItemStack> stacks = new ArrayList<>();
        List<Long> amounts = new ArrayList<>();
        java.util.Set<Integer> durability = new java.util.HashSet<>();
        for (Map.Entry<String, Object[]> e : sorted) {
            if (e.getValue().length > 2) durability.add(stacks.size());
            stacks.add((ItemStack) e.getValue()[0]);
            amounts.add((Long) e.getValue()[1]);
        }
        out.add(new Section(label, stacks, amounts, tipRows(), -1, 0, durability));
    }

    private static final int TIP_SLOT = TooltipLayout.SLOT;
    private static int tipRows() {
        int rows = AddonConfig.BM_TIP_ROWS.get();
        return rows <= 0 ? Integer.MAX_VALUE : rows;
    }

    private static int verticalMaxRows() {
        int cfg = AddonConfig.BM_TIP_ROWS.get();
        return cfg <= 0 ? Integer.MAX_VALUE : (cfg == 5 ? 13 : cfg);
    }

    private static int verticalNamedRows(int maxRows) {
        return maxRows == Integer.MAX_VALUE ? 12 : Math.min(12, Math.max(1, maxRows - 1));
    }

    /** How a section's icons (and optional named rows) are laid out: see {@link TooltipLayout}. */
    private record SectionLayout(TooltipLayout.Result layout, List<String> names) {}

    private static SectionLayout layoutOf(Font font, Section sec) {
        int length = sec.stacks().size();
        int labelWidth = font.width(sec.label()) + TooltipLayout.LABEL_MARGIN;
        int[] nameWidths = new int[0];
        List<String> names = List.of();
        if (sec.maxNamedRows() > 0 && length > 0) {
            int n = Math.min(sec.maxNamedRows(), length);
            nameWidths = new int[n];
            List<String> list = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                String name = FluidStacks.name(sec.stacks().get(i)).getString();
                list.add(name);
                nameWidths[i] = font.width(name);
            }
            names = list;
        }
        TooltipLayout.Result res = TooltipLayout.layout(length, labelWidth, nameWidths,
            sec.maxRows(), sec.maxNamedRows(), sec.active(), h -> font.width("+" + h));
        return new SectionLayout(res, names);
    }

    private static void drawTipSlot(GuiGraphics g, Font font, Section sec, int sx, int sy, int index) {
        if (index == sec.active()) g.fill(sx, sy, sx + TIP_SLOT, sy + TIP_SLOT, 0x66555555);
        FluidStacks.item(g, sec.stacks().get(index), sx + 1, sy + 1);
        if (!sec.amounts().isEmpty()) {
            String amount = format(sec.amounts().get(index));
            int color = index < sec.missing() ? 0xFFFF5555 : sec.durability().contains(index) ? 0xFF6EB6FF : 0xFFFFFFFF;
            drawSmall(g, font, amount, sx + 17 - font.width(amount) * 0.5f, sy + 17 - 9 * 0.5f, color);
        }
    }

    /** A group tooltip: its lines are plain strings. */
    private static void drawGroupTip(GuiGraphics g, Font font, GroupTip tip, int mx, int my) {
        List<FormattedCharSequence> lines = new ArrayList<>();
        for (String line : tip.lines()) lines.add(Component.literal(line).getVisualOrderText());
        drawTip(g, font, lines, tip.sections(), mx, my);
    }

    /** Draws the tooltip by hand because it holds item icons. Layout numbers from NEI's ItemsTooltipLineHandler. */
    private static void drawTip(GuiGraphics g, Font font, List<FormattedCharSequence> tipLines, List<Section> sections, int mx, int my) {
        int width = 0;
        for (FormattedCharSequence line : tipLines) width = Math.max(width, font.width(line));
        int height = tipLines.size() * 10 + (tipLines.size() > 1 ? 2 : 0);
        List<SectionLayout> layouts = new ArrayList<>();
        for (Section sec : sections) {
            SectionLayout layout = layoutOf(font, sec);
            layouts.add(layout);
            width = Math.max(width, layout.layout().width());
            height += 2 + 9 + 2 + layout.layout().rows() * TIP_SLOT;
        }
        int x = mx + 12;
        int y = my - 12;
        if (x + width + 6 > scrW) x = mx - 12 - width;
        if (y + height + 6 > scrH) y = scrH - height - 6;
        y = Math.max(y, 6);
        x = Math.max(x, 6);
        // a tooltip taller or wider than the screen is drawn smaller, its top left corner kept on the screen
        float fit = TreeDraw.fitScale(width, height, scrW, scrH);
        boolean scaled = fit < 1f;
        if (scaled) {
            x = Math.max(6, Math.min(x, scrW - 6 - Math.round(width * fit)));
            y = 6;
        }

        Pose.begin(g, Pose.TOOLTIP);
        if (scaled) {
            Pose scale = Pose.of(g);
            scale.pushMatrix();
            scale.translate(x, y);
            scale.scale(fit, fit);
            x = 0;
            y = 0;
        }
        TreeDraw.tooltipBackground(g, x, y, width, height);
        int ty = y;
        for (int i = 0; i < tipLines.size(); i++) {
            g.drawString(font, tipLines.get(i), x, ty, 0xFFFFFFFF);
            ty += i == 0 ? 12 : 10;
        }
        for (int i = 0; i < sections.size(); i++) {
            Section sec = sections.get(i);
            SectionLayout sl = layouts.get(i);
            TooltipLayout.Result layout = sl.layout();
            ty += 2;
            g.drawString(font, Component.literal(sec.labelColor() + sec.label() + ":").getVisualOrderText(), x, ty, 0xFFFFFFFF);
            ty += 11;
            for (int n = 0; n < layout.nameRows(); n++) {
                int sy = ty + n * TIP_SLOT;
                drawTipSlot(g, font, sec, x, sy, n);
                g.drawString(font, sl.names().get(n), x + TIP_SLOT + TooltipLayout.NAME_MARGIN, sy + 5, 0xFFAAAAAA, true);
            }
            for (int n = 0; n < layout.gridCount(); n++) {
                int index = layout.nameRows() + layout.shift() + n;
                int sx = x + (n % layout.columns()) * TIP_SLOT;
                int sy = ty + (layout.nameRows() + n / layout.columns()) * TIP_SLOT;
                drawTipSlot(g, font, sec, sx, sy, index);
            }
            int hidden = sec.stacks().size() - layout.nameRows() - layout.gridCount();
            if (hidden > 0) {
                String more = "§7+" + hidden;
                g.drawString(font, more, x + layout.width() - font.width(more) - 2, ty + (layout.rows() - 1) * TIP_SLOT + 5, 0xFFFFFFFF, true);
            }
            ty += layout.rows() * TIP_SLOT;
        }
        if (scaled) Pose.of(g).popMatrix();
        Pose.end(g);
    }

    /** The tooltip of a bookmarked bee: Productive Bees' own tooltip of that bee (see {@link Bees}). */
    private static void beeTooltip(GuiGraphics g, Font font, Cell cell, int mx, int my) {
        List<FormattedCharSequence> lines = new ArrayList<>();
        for (Component line : Bees.tooltip(cell.entry().itemId())) lines.addAll(font.split(line, 260));
        if (lines.isEmpty()) return;
        g.renderTooltip(font, lines, mx, my);
    }

    private static void itemTooltip(GuiGraphics g, Font font, ItemStack stack, Cell cell, int mx, int my) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        Bookmarks.Page page = Bookmarks.page();
        Bookmarks.Entry entry = cell.entry();
        List<Component> body;
        HotkeyTips.building = true;
        try {
            body = new ArrayList<>(FluidStacks.tooltip(stack, amountOf(cell), Item.TooltipContext.of(mc.level), mc.player, TooltipFlag.Default.NORMAL));
        } finally {
            HotkeyTips.building = false;
        }
        List<Component> tip = new ArrayList<>();
        tip.add(body.isEmpty() ? FluidStacks.name(stack) : body.get(0));
        for (String line : HotkeyTips.hotkeyLinesOf(() ->
            HotkeyTips.panelKeys(page, entry, isCollapsed(page, cell.groupId()), isChain(page, cell.groupId()), single(cell),
                tipRecipe(cell) != null && entry.type != ChainItem.Type.INGREDIENT))) {
            tip.add(Component.literal(line));
        }
        if (chooserCell(page, cell)) tip.add(Component.literal("§7" + Lang.get("neiaddon.bookmarks.choose_accepted")));
        for (int i = 1; i < body.size(); i++) tip.add(body.get(i));
        if (cell.recipe() != null) {
            ChainDetails.Calc calc = cell.calc();
            long multiplier = calc != null ? calc.realMultiplier : entry.multiplier();
            ChainItem.Type type = calc != null ? calc.item.type : entry.type;
            tip.add(Component.literal("§7" + Lang.get(type == ChainItem.Type.RESULT ? "neiaddon.bookmarks.recipe_result" : "neiaddon.bookmarks.recipe_ingredient", multiplier)));
        }
        boolean jei = jeiStyle(cell);
        boolean shiftPicture = jei && McCompat.shift();
        boolean modePicture = !jei && recipePictureWanted(page, cell, tipRecipe(cell));
        if (jei && !shiftPicture) {
            // JEI's own wording for a bookmarked recipe
            tip.add(Component.literal("§7§o" + Lang.get("neiaddon.bookmarks.recipe_details")));
        }
        HotkeyTips.addModName(tip, stack);
        List<FormattedCharSequence> lines = new ArrayList<>();
        for (Component line : tip) lines.addAll(font.split(line, 260));
        if (shiftPicture || modePicture) {
            String recipe = tipRecipe(cell);
            IRecipeLayoutDrawable<?> picture = picture(recipe, stack);
            // a recipe JEI has no layout of (under EMI, a mod's own EMI plugin) is drawn by EMI
            EmiCompat.Picture emi = picture == null ? emiPicture(recipe, stack) : null;
            Screen screen = McCompat.screen();
            if (picture != null && screen != null) {
                Rect2i r = picture.getRect();
                TreeDraw.tooltip(g, font, mx, my, screen.width, screen.height, lines, List.of(), r.getWidth(), r.getHeight(), (g2, px2, py2) -> {
                    picture.setPosition(px2, py2);
                    Pose.isolated(g2, () -> picture.drawRecipe(g2, -1000, -1000));
                });
                return;
            }
            if (emi != null && screen != null) {
                TreeDraw.tooltip(g, font, mx, my, screen.width, screen.height, lines, List.of(), emi.width(), emi.height(), (g2, px2, py2) ->
                    Pose.isolated(g2, () -> emi.draw(g2, px2, py2)));
                return;
            }
        }
        if (single(cell) && Bookmarks.hasOptions(entry)) {
            // NEI AcceptsFollowingTooltipLineHandler: every item the slot accepts, the chosen one highlighted
            List<ItemStack> accepted = new ArrayList<>();
            int active = 0;
            for (String id : entry.options) {
                ItemStack option = FluidStacks.stackOf(id);
                if (option.isEmpty()) continue;
                if (id.equals(entry.itemId())) active = accepted.size();
                accepted.add(option);
            }
            if (accepted.size() > 1) {
                drawTip(g, font, lines, List.of(new Section(Lang.get("neiaddon.tree.accepts"), accepted, List.of(), 2, active, 0)), mx, my);
                return;
            }
        }
        g.renderTooltip(font, lines, mx, my);
    }

    // ---------------------------------------------------------------- input

    /** Is the point over the panel (laid out for the screen)? */
    static boolean contains(Screen s, double mx, double my) {
        if (!applies(s)) return false;
        layout(s);
        return inPanel(mx, my);
    }

    private static boolean inPanel(double mx, double my) {
        if (!active) return false;
        // the slots take the panel's own width; only the header and footer bars may reach wider (barW)
        if (!in(mx, my, px, py, pw, footY + BTN - py) && !in(mx, my, px, hdrY(), barW(), BTN)
            && !in(mx, my, px, footY, barW(), BTN) && !(footInRow && in(mx, my, nsPrevX(), footY, pullX() + BTN - nsPrevX(), BTN))) return false;
        // JEI's own button row (bookmarks / history) at the bottom left stays JEI's
        Screen s = McCompat.screen();
        if (s == null) return true;
        // the page arrows and P can sit in the room kept for that row when the panel is narrow: they lose a click
        // only to a JEI button actually under them
        if (in(mx, my, nsPrevX(), footY, BTN, BTN) || in(mx, my, nsNextX(), footY, BTN, BTN)
            || in(mx, my, pullX(), footY, BTN, BTN)) return !JeiButtons.overRealButton(mx, my, s.height);
        return !JeiButtons.overButtonRow(mx, my, s.height);
    }

    private static boolean ctrl() {
        return McCompat.ctrl();
    }

    private static boolean alt() {
        return McCompat.alt();
    }

    private static boolean shift() {
        return McCompat.shift();
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        Screen screen = event.getScreen();
        if (!applies(screen)) return;
        if (Subsets.contains(event.getMouseX(), event.getMouseY())) return;
        // a new press starts over (the release of an earlier one may have gone elsewhere)
        pressed = null;
        if (draggingOut) {
            draggingOut = false;
            BookmarkDrag.cancel();
        }
        Bookmarks.ensureLoaded();
        layout(screen);
        double mx = event.getMouseX();
        double my = event.getMouseY();
        // the N button can sit over the spot where JEI's bookmark button is read with EMI: N keeps the click
        if (ConfigButton.overButton(screen, mx, my)) return;
        if (JeiButtons.overBookmarkButton(mx, my, screen.height)) {
            // JEI's "show bookmarks" button: JEI's own list is replaced by this panel, so it toggles the panel
            if (event.getButton() == 0) {
                toggleHidden();
                event.setCanceled(true);
            }
            return;
        }
        if (!inPanel(mx, my)) return;
        int button = event.getButton();
        Bookmarks.Page page = Bookmarks.page();
        buildCells(page);
        // only a click on something of the panel is used up: the empty rest of it lets the click through to the screen
        // below (a machine UI that reaches under the panel, GregTech's for one)
        if (!overControl(page, mx, my)) return;
        event.setCanceled(true);

        // bottom bar
        if (nsShown(page) && in(mx, my, nsPrevX(), footY, BTN, BTN)) {
            if (button == 0 && Bookmarks.pageCount() > 1) {
                ConfigButton.clickSound();
                Bookmarks.prevPage();
            }
            return;
        }
        if (nsShown(page) && in(mx, my, nsNextX(), footY, BTN, BTN)) {
            if (button == 0 && (Bookmarks.pageCount() > 1 || !page.entries.isEmpty())) {
                ConfigButton.clickSound();
                Bookmarks.nextPage();
            }
            return;
        }
        if (pullShown(page) && in(mx, my, pullX(), footY, BTN, BTN)) {
            if (button == 0) {
                ConfigButton.clickSound();
                Pull.pull(Bookmarks.pullMath(page, Bookmarks.NO_GROUP), shift());
            }
            return;
        }
        // top bar
        if (in(mx, my, hdrPrevX(), hdrY(), BTN, BTN)) {
            if (button == 0 && gridPages() > 1) {
                ConfigButton.clickSound();
                gridPage = gridPage == 0 ? gridPages() - 1 : gridPage - 1;
            }
            return;
        }
        if (in(mx, my, hdrNextX(), hdrY(), BTN, BTN)) {
            if (button == 0 && gridPages() > 1) {
                ConfigButton.clickSound();
                gridPage = gridPage >= gridPages() - 1 ? 0 : gridPage + 1;
            }
            return;
        }
        if (in(mx, my, px + BTN, hdrY(), barW() - BTN * 2, BTN)) {
            // NEI: the page label is the handle of the default (ungrouped) group
            if (button == 0 && alt()) {
                ConfigButton.clickSound();
                Bookmarks.GroupMeta m = page.meta(Bookmarks.NO_GROUP);
                m.collapsed = !m.collapsed;
                Bookmarks.save();
            } else if (button == 0) {
                ConfigButton.clickSound();
                Bookmarks.GroupMeta m = page.meta(Bookmarks.NO_GROUP);
                m.todo = !m.todo;
                Bookmarks.save();
            } else if (button == 1) {
                ConfigButton.clickSound();
                Bookmarks.GroupMeta m = page.meta(Bookmarks.NO_GROUP);
                m.chain = !m.chain;
                Bookmarks.save();
            }
            return;
        }

        // group strip: drag = create/include (left) or exclude (right); a plain click toggles the mode
        int sr = stripRowAt(mx, my);
        if (sr >= 0) {
            int gid = rowGroup.getOrDefault(sr, Bookmarks.NO_GROUP);
            if (button == 0 && shift() && gid > 0) {
                moveGroup = gid;
            } else if (button == 0 || button == 1) {
                dragMode = button == 0 ? 1 : 2;
                dragButton = button;
                dragMoved = false;
                dragPressX = mx;
                dragPressY = my;
                dragStartRow = dragEndRow = sr;
            }
            return;
        }

        // slots
        Cell c = cellAt(mx, my);
        if (c == null) return;
        Bookmarks.Entry e = c.entry();
        if (button == 0 && alt()) {
            // NEI: Alt+click on a slot re-expands a collapsed group, in a crafting chain it collapses/expands the slot's recipe
            if (isCollapsed(page, c.groupId())) {
                page.meta(c.groupId()).collapsed = false;
                Bookmarks.save();
            } else if (isChain(page, c.groupId()) && c.recipe() != null) {
                Bookmarks.toggleCollapsedRecipe(page, c.groupId(), c.recipe());
            }
        } else if (button == 0 && shift()) {
            if (!isCollapsed(page, c.groupId())) {
                reorder = e;
                reorderRecipe = c.recipe();
                lastReorderSwap = null;
            }
        } else if (button == 2 && chooserCell(page, c)) {
            // issue #39: a middle click opens the tag chooser for a slot whose ingredient accepts several items
            IngredientDirectory.openSelect(e, screen, mx, my);
        } else if (button == 0 || button == 1) {
            // acted on at the release (see clickCell), so that the press can become a drag out of the panel instead
            pressed = c;
            pressedButton = button;
            pressX = mx;
            pressY = my;
        }
    }

    /**
     * Does a click on a bookmark give it? Without EMI: in JEI's or this addon's cheat mode, on any click. With EMI: in cheat mode
     * (see {@link JeiGive#cheatingForClicks}) only with Ctrl held and not Shift or Alt, so a plain click shows the recipes as
     * on EMI's list.
     */
    private static boolean giveClick() {
        if (!EmiCompat.installed()) return JeiGive.cheating();
        return JeiGive.cheatingForClicks() && McCompat.ctrl() && !McCompat.shift() && !McCompat.alt();
    }

    /** A click on a bookmark (its press and release both on it, the mouse not dragged away): gives it or shows its recipes. */
    private static void clickCell(Screen screen, Cell c, int button) {
        Bookmarks.Entry e = c.entry();
        if (e.isBee()) {
            // a bee (see Bees) has no item to give in Cheat Mode; the click asks JEI for its recipes through Productive
            // Bees' own ingredient, as a click on any other bookmark does
            Bees.showRecipes(e.itemId(), button == 0 ? RecipeIngredientRole.OUTPUT : RecipeIngredientRole.INPUT);
            return;
        }
        // NEI Cheat Mode (not in the recipe screen): a click gives the item (left: see cheatAmount, right: one);
        // JEI's show-recipes / show-uses keys over the bookmark still show its recipes
        if (!RecipeHearts.isRecipesScreen(screen) && giveClick()
            && JeiGive.give(stackOf(e), button == 0 ? cheatAmount(c) : 1, EmiCompat.installed())) {
            return;
        }
        if (button == 0) {
            // the recipe the bookmark was made from (a recipe's result, or an item from JEI's recipe bookmark button), else its recipes
            if (!showBookmarkedRecipe(c)) showRecipesOf(e, RecipeIngredientRole.OUTPUT);
        } else {
            showRecipesOf(e, RecipeIngredientRole.INPUT);
        }
    }

    /**
     * What a left click on a bookmark gives in Cheat Mode: NEI gives the bookmark's own amount, or the Stack Controls amount
     * when it has none. A bookmark without an amount is saved as 0 (as 1 up to 1.4.6, so 1 counts as none too).
     */
    private static long cheatAmount(Cell c) {
        long own = amountOf(c);
        return own > 1 ? own : QuantityField.scrollMultiplier(stackOf(c.entry()));
    }

    /** Is the point over one of the panel's buttons, its page label, a group strip row or a bookmark? */
    private static boolean overControl(Bookmarks.Page page, double mx, double my) {
        if (nsShown(page) && (in(mx, my, nsPrevX(), footY, BTN, BTN) || in(mx, my, nsNextX(), footY, BTN, BTN))) return true;
        if (pullShown(page) && in(mx, my, pullX(), footY, BTN, BTN)) return true;
        if (in(mx, my, px, hdrY(), barW(), BTN)) return true;
        return stripRowAt(mx, my) >= 0 || cellAt(mx, my) != null;
    }

    /** A click on a bookmarked recipe's result opens JEI on that recipe; false when the bookmark has no recipe. */
    private static boolean showBookmarkedRecipe(Cell c) {
        String recipeId = tipRecipe(c);
        var rt = Calculator.runtime;
        if (recipeId == null || rt == null || c.entry().isBee() || c.entry().type == ChainItem.Type.INGREDIENT) return false;
        try {
            RecipeLookup.Target<?> target = RecipeLookup.findTarget(recipeId, c.entry().key.sample);
            if (target == null) return false;
            Screen before = McCompat.screen();
            target.show(List.of(FluidStacks.focus(rt, RecipeIngredientRole.OUTPUT, c.entry().key.sample)));
            // under TooManyRecipeViewers a recipe that did not open falls back to the item's recipes
            return !(EmiCompat.tmrv() && McCompat.screen() == before);
        } catch (RuntimeException ex) {
            if (!warnedBookmarkedRecipe) {
                warnedBookmarkedRecipe = true;
                NeiAddon.LOGGER.warn("Could not open the bookmarked recipe {} (this is logged once per session)", recipeId, ex);
            }
            return false;
        }
    }

    /** JEI's recipe screen of a bookmark: the item it stands for, or a bee of Productive Bees (see {@link Bees}). */
    private static void showRecipesOf(Bookmarks.Entry e, RecipeIngredientRole role) {
        if (e.isBee()) Bees.showRecipes(e.itemId(), role);
        else showRecipes(e.key.sample, role);
    }

    private static boolean warnedShowNothing;
    private static boolean warnedBookmarkedRecipe;

    static void showRecipes(ItemStack stack, RecipeIngredientRole role) {
        var rt = Calculator.runtime;
        // nothing to ask JEI about (a bookmark with no item behind it, see Bees)
        if (rt == null || stack.isEmpty()) return;
        // TooManyRecipeViewers: its recipes gui only hands the focus to EMI, so ask EMI directly for a plain item
        // (not a fluid or other ingredient carrier, which keep the focus path) and check that a screen opened
        boolean tmrv = EmiCompat.tmrv() && EmiCompat.present();
        Screen before = McCompat.screen();
        if (tmrv && FluidStacks.fluidIdOf(stack) == null && !FluidStacks.isIngredient(stack)
            && EmiCompat.showStack(stack, role == RecipeIngredientRole.OUTPUT)) return;
        var focus = FluidStacks.focus(rt, role, stack);
        rt.getRecipesGui()
            .show(focus);
        if (tmrv && McCompat.screen() == before && !warnedShowNothing) {
            warnedShowNothing = true;
            NeiAddon.LOGGER.warn(
                "No recipe screen opened for the bookmark {} ({}); it has no recipes, or EMI could not show them (this is logged once per session)",
                stack.getItem(),
                role);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onMouseDragged(ScreenEvent.MouseDragged.Pre event) {
        if (!applies(event.getScreen()) || !active) return;
        if (dragMode != 0) {
            int row = clampRow(event.getMouseY());
            // a drag inside one row makes a group from an ungrouped row (two bookmarks side by side are one row, issue #54);
            // a click on a group's row, and any right click, keeps its meaning however much the hand moves
            double dx = event.getMouseX() - dragPressX;
            double dy = event.getMouseY() - dragPressY;
            boolean oneRow = dragMode == 1 && rowGroup.getOrDefault(dragStartRow, Bookmarks.NO_GROUP) == Bookmarks.NO_GROUP
                && dx * dx + dy * dy > ONE_ROW_DRAG * ONE_ROW_DRAG;
            if (row != dragStartRow || oneRow) dragMoved = true;
            if (dragMoved) dragEndRow = row;
            event.setCanceled(true);
        } else if (reorder != null) {
            Bookmarks.Page page = Bookmarks.page();
            buildCells(page);
            Cell target = reorderTargetAt(event.getMouseX(), event.getMouseY());
            if (target == null || target.entry() == reorder) {
                lastReorderSwap = null;
            } else if (!isCollapsed(page, target.groupId()) && !swappedOver(target)) {
                if (reorderRecipe != null) {
                    int over = target.entry().groupId;
                    Set<String> moving = family(page, reorder.groupId, reorderRecipe);
                    boolean inSelf = target.entry().isRecipe() && over == reorder.groupId && moving.contains(target.entry().recipeId);
                    // a group that has the same recipe: only a drop there merges the two, passing over it must not
                    boolean twin = over != reorder.groupId && moving.stream().anyMatch(r -> Bookmarks.existsRecipe(page, r, over));
                    if (inSelf) {
                        lastReorderSwap = null;
                    } else if (!twin) {
                        moveRecipeTo(page, reorder, reorderRecipe, target.entry(), target.recipe());
                        lastReorderSwap = target.entry();
                        lastReorderRecipe = target.recipe();
                        page.normalize();
                    }
                } else {
                    int to = page.entries.indexOf(target.entry());
                    page.entries.remove(reorder);
                    reorder.groupId = target.groupId();
                    page.entries.add(Math.min(to, page.entries.size()), reorder);
                    lastReorderSwap = target.entry();
                    page.normalize();
                }
            }
            event.setCanceled(true);
        } else if (moveGroup >= 0) {
            Bookmarks.Page page = Bookmarks.page();
            buildCells(page);
            moveGroupLive(page, moveGroup, clampRow(event.getMouseY()));
            event.setCanceled(true);
        } else if (pressed != null && pressedButton == 0) {
            // a left press on a bookmark that moves on is a drag out of the panel (onto another mod's ghost slot)
            if (!draggingOut && event.getScreen() instanceof AbstractContainerScreen<?>) {
                double dx = event.getMouseX() - pressX;
                double dy = event.getMouseY() - pressY;
                if (dx * dx + dy * dy > DRAG_START * DRAG_START && !pressed.entry().isBee()) {
                    // a bee (see Bees) has no item to hand to another mod's slot, so it is not dragged out of the panel;
                    // moving it inside the panel, in its order and between groups, works as it does for any other bookmark
                    draggingOut = true;
                    BookmarkDrag.start(event.getScreen(), pressed.entry().key.sample);
                }
            }
            if (draggingOut) event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onMouseReleased(ScreenEvent.MouseButtonReleased.Pre event) {
        if (!applies(event.getScreen()) || !active) return;
        Bookmarks.Page page = Bookmarks.page();
        if (dragMode != 0) {
            buildCells(page);
            if (dragMoved) {
                dragEndRow = clampRow(event.getMouseY());
                applyDrag(page);
            } else {
                // NEI mouseUp on a group row: LMB toggles the group mode, Alt+LMB collapses, RMB toggles the chain
                int gid = rowGroup.getOrDefault(dragStartRow, Bookmarks.NO_GROUP);
                if (gid > 0) {
                    Bookmarks.GroupMeta m = page.meta(gid);
                    if (dragButton == 0 && alt()) m.collapsed = !m.collapsed;
                    else if (dragButton == 0) m.todo = !m.todo;
                    else if (dragButton == 1) m.chain = !m.chain;
                    Bookmarks.save();
                }
            }
            dragMode = 0;
            dragMoved = false;
            event.setCanceled(true);
        } else if (moveGroup >= 0) {
            buildCells(page);
            moveGroupTo(page, moveGroup, clampRow(event.getMouseY()));
            moveGroup = -1;
            event.setCanceled(true);
        } else if (reorder != null) {
            buildCells(page);
            Cell target = cellAt(event.getMouseX(), event.getMouseY());
            if (target != null && target.entry() != reorder && !isCollapsed(page, target.groupId()) && !swappedOver(target)) {
                if (reorderRecipe != null) {
                    moveRecipeTo(page, reorder, reorderRecipe, target.entry(), target.recipe());
                } else {
                    int to = page.entries.indexOf(target.entry());
                    page.entries.remove(reorder);
                    reorder.groupId = target.groupId();
                    page.entries.add(Math.min(to, page.entries.size()), reorder);
                }
            }
            page.normalize();
            Bookmarks.save();
            reorder = null;
            reorderRecipe = null;
            lastReorderSwap = null;
            event.setCanceled(true);
        } else if (pressed != null && event.getButton() == pressedButton) {
            Cell cell = pressed;
            pressed = null;
            if (draggingOut) {
                draggingOut = false;
                // let go over the panel itself: nothing is dropped
                if (inPanel(event.getMouseX(), event.getMouseY())) BookmarkDrag.cancel();
                else BookmarkDrag.drop(event.getScreen(), event.getMouseX(), event.getMouseY());
            } else {
                clickCell(event.getScreen(), cell, event.getButton());
            }
            event.setCanceled(true);
        }
    }

    /** The recipes a slot's recipe moves/is removed with: a collapsed recipe and the ones it swallows, else just itself. */
    private static Set<String> family(Bookmarks.Page page, int groupId, String recipe) {
        Set<String> f = Bookmarks.collapsedFamily(page, groupId, recipe);
        return f.isEmpty() ? Set.of(recipe) : f;
    }

    /**
     * NEI's SortableItem for a recipe item: the whole recipe (with the recipes a collapsed recipe swallows) moves,
     * before or after the recipe it is dropped on.
     */
    private static void moveRecipeTo(Bookmarks.Page page, Bookmarks.Entry dragged, String draggedRecipe,
        Bookmarks.Entry target, String targetRecipe) {
        Set<String> moving = family(page, dragged.groupId, draggedRecipe);
        List<Bookmarks.Entry> block = new ArrayList<>();
        for (Bookmarks.Entry e : page.entries) {
            if (e.isRecipe() && e.groupId == dragged.groupId && moving.contains(e.recipeId)) block.add(e);
        }
        if (block.isEmpty() || block.contains(target)) return;
        int blockStart = page.entries.indexOf(block.get(0));
        boolean down = page.entries.indexOf(target) > blockStart;
        int targetGroup = target.groupId;
        List<Bookmarks.Entry> around = new ArrayList<>();
        if (targetRecipe != null) {
            Set<String> there = family(page, target.groupId, targetRecipe);
            for (Bookmarks.Entry e : page.entries) {
                if (e.isRecipe() && e.groupId == target.groupId && there.contains(e.recipeId)) around.add(e);
            }
        } else {
            around.add(target);
        }
        if (around.isEmpty()) around.add(target);
        page.entries.removeAll(block);
        int at = down ? page.entries.indexOf(around.get(around.size() - 1)) + 1 : page.entries.indexOf(around.get(0));
        for (Bookmarks.Entry e : block) e.groupId = targetGroup;
        page.entries.addAll(Math.max(0, Math.min(at, page.entries.size())), block);
    }

    /**
     * Is this what the dragged bookmark just changed places with? A dragged recipe counts every slot of the other recipe:
     * the slots shift under the cursor, and the next slot of the same recipe would move it straight back.
     */
    private static boolean swappedOver(Cell target) {
        if (lastReorderSwap == null) return false;
        return target.entry() == lastReorderSwap || reorderRecipe != null && target.recipe() != null
            && target.recipe().equals(lastReorderRecipe) && target.groupId() == lastReorderSwap.groupId;
    }

    /** Cell under the cursor for live reorder dragging, falling back to the last cell on the row (or page) past the end. */
    private static Cell reorderTargetAt(double mx, double my) {
        Cell direct = cellAt(mx, my);
        if (direct != null) return direct;
        if (mx < px + STRIP || mx >= px + STRIP + cols * SLOT || my < gridTop) return null;
        int rel = (int) ((my - gridTop) / SLOT);
        if (rel < 0 || rel >= rows) return null;
        int row = firstRow() + rel;
        Cell lastOnRow = null;
        Cell lastVisible = null;
        int first = firstRow();
        int last = Math.min(totalRows, first + rows);
        for (Cell c : cells) {
            if (c.row() < first || c.row() >= last) continue;
            lastVisible = c;
            if (c.row() == row) lastOnRow = c;
        }
        return lastOnRow != null ? lastOnRow : lastVisible;
    }

    /** NEI's SortableGroup: moves a whole group to where the dragged row is (without saving during drag). */
    private static void moveGroupLive(Bookmarks.Page page, int gid, int targetRow) {
        int fromRow = -1;
        for (Cell c : cells) {
            if (c.groupId() == gid) {
                fromRow = c.row();
                break;
            }
        }
        if (fromRow < 0 || rowGroup.getOrDefault(targetRow, -1) == gid) return;
        boolean down = targetRow > fromRow;
        // NEI: past a group of several rows only at its far row, or the two groups change places on every mouse move
        int over = rowGroup.getOrDefault(targetRow, Bookmarks.NO_GROUP);
        boolean edge = targetRow == (down ? firstRow() + rows - 1 : firstRow());
        if (over != Bookmarks.NO_GROUP && !edge && rowGroup.getOrDefault(targetRow + (down ? 1 : -1), -1) == over) return;
        Bookmarks.Entry anchor = null;
        for (Cell c : cells) {
            if (c.row() == targetRow && (anchor == null || down)) anchor = c.entry();
        }
        if (anchor == null) return;
        List<Bookmarks.Entry> block = new ArrayList<>();
        for (Bookmarks.Entry e : page.entries) if (e.groupId == gid) block.add(e);
        page.entries.removeAll(block);
        int at = page.entries.indexOf(anchor);
        int ag = anchor.groupId;
        if (down) {
            at++;
            while (ag != Bookmarks.NO_GROUP && at < page.entries.size() && page.entries.get(at).groupId == ag) at++;
        } else {
            while (ag != Bookmarks.NO_GROUP && at > 0 && page.entries.get(at - 1).groupId == ag) at--;
        }
        page.entries.addAll(Math.max(0, Math.min(at, page.entries.size())), block);
        page.normalize();
    }

    /** NEI's SortableGroup: moves a whole group to where the dragged row is and saves. */
    private static void moveGroupTo(Bookmarks.Page page, int gid, int targetRow) {
        moveGroupLive(page, gid, targetRow);
        Bookmarks.save();
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onMouseScrolled(ScreenEvent.MouseScrolled.Pre event) {
        Screen screen = event.getScreen();
        if (!applies(screen)) return;
        layout(screen);
        double mx = event.getMouseX();
        double my = event.getMouseY();
        if (!inPanel(mx, my)) return;
        int dir = (int) Math.signum(event.getScrollDeltaY());
        if (dir == 0) return;
        Bookmarks.Page page = Bookmarks.page();
        buildCells(page);
        // NEI: scrolling over the bookmark-page buttons switches the page
        if (nsShown(page) && in(mx, my, nsPrevX(), footY, nsNextX() + BTN - nsPrevX(), BTN)) {
            if (dir > 0) Bookmarks.prevPage();
            else Bookmarks.nextPage();
            event.setCanceled(true);
            return;
        }
        if (shift() && !ctrl()) {
            // NEI: Shift + wheel over an ingredient that accepts several items switches the item
            Cell c = cellAt(mx, my);
            if (c != null && single(c) && !isCollapsed(page, c.groupId()) && Bookmarks.cycleOption(c.entry(), dir)) {
                event.setCanceled(true);
                return;
            }
        }
        if (ctrl()) {
            Cell c = cellAt(mx, my);
            if (c != null) {
                if (isCollapsed(page, c.groupId())) {
                    Bookmarks.shiftGroupAmount(page, c.groupId(), dir);
                } else {
                    // Ctrl+Alt uses the item's stack size as the multiplier
                    long step = alt() ? QuantityField.scrollMultiplier(stackOf(c.entry())) : 1;
                    if (c.recipe() != null) {
                        // NEI: Ctrl + wheel on a recipe item changes how often the whole recipe runs (a collapsed recipe: the collapsed one)
                        Bookmarks.shiftRecipeAmount(page, c.groupId(), c.recipe(), dir * step);
                    } else {
                        Bookmarks.shiftItemAmount(page, c.entry(), dir * step);
                    }
                }
                event.setCanceled(true);
                return;
            }
            int gid = hoveredGroup(page, mx, my);
            if (gid >= 0) {
                Bookmarks.shiftGroupAmount(page, gid, (alt() ? (QuantityField.quantity() != 0 ? QuantityField.quantity() : 64L) : 1L) * dir);
                event.setCanceled(true);
                return;
            }
        }
        int pages = gridPages();
        gridPage = Math.max(0, Math.min(pages - 1, gridPage - dir));
        if (dragMode != 0 && dragMoved) dragEndRow = clampRow(my);
        event.setCanceled(true);
    }

    /** NEI's getHoveredGroupId(true): a group strip row, or 0 for the page label (default group); -1 otherwise. */
    private static int hoveredGroup(Bookmarks.Page page, double mx, double my) {
        int sr = stripRowAt(mx, my);
        if (sr >= 0) {
            int gid = rowGroup.getOrDefault(sr, Bookmarks.NO_GROUP);
            return gid == Bookmarks.NO_GROUP ? -1 : gid;
        }
        if (!page.entries.isEmpty() && in(mx, my, px + BTN, hdrY(), barW() - BTN * 2, BTN)) return Bookmarks.NO_GROUP;
        return -1;
    }

    /**
     * A key acts where the mouse is when it is pressed, not where it was in the last frame drawn (the mouse may have moved
     * since, and a frame can show a stale position).
     */
    private static void syncMouse() {
        Minecraft mc = Minecraft.getInstance();
        var w = mc.getWindow();
        if (w.getScreenWidth() <= 0 || w.getScreenHeight() <= 0) return;
        lastMx = (int) (mc.mouseHandler.xpos() * w.getGuiScaledWidth() / w.getScreenWidth());
        lastMy = (int) (mc.mouseHandler.ypos() * w.getGuiScaledHeight() / w.getScreenHeight());
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onKeyPressed(ScreenEvent.KeyPressed.Pre event) {
        Screen screen = event.getScreen();
        if (!applies(screen)) return;
        // typing in a text box (JEI's, the quantity field, AE2's or the creative search): the keys type
        if (CalcKeys.typing()) return;
        layout(screen);
        syncMouse();
        if (!active || !inPanel(lastMx, lastMy)) return;
        int code = event.getKeyCode();
        InputConstants.Key key = InputConstants.Type.KEYSYM.getOrCreate(code);
        Bookmarks.Page page = Bookmarks.page();
        buildCells(page);
        Cell c = cellAt(lastMx, lastMy);
        final int gid = hoveredGroup(page, lastMx, lastMy);
        if (c != null && CalcKeys.isShowRecipe(key) && showBookmarkedRecipe(c)) {
            // JEI's show-recipes key (R by default) over a bookmarked recipe opens it, like a left click
            event.setCanceled(true);
            return;
        }

        if (ctrl() && McCompat.matches(CalcKeys.CHAT_LINK, key)) {
            // NEI: over a group handle the whole group, over a recipe's result with Shift that recipe, else the item
            String payload = gid >= 0 ? Bookmarks.shareGroup(page, gid)
                : c == null ? null
                : shift() && c.entry().type == ChainItem.Type.RESULT ? Bookmarks.shareRecipe(page, c.entry())
                : Bookmarks.shareItem(stackOf(c.entry()), amountOf(c));
            if (ShareClient.send(payload)) event.setCanceled(true);
            return;
        }
        if (gid >= 0 && McCompat.matches(CalcKeys.GIVE, key) && canGive()) {
            boolean gave = isChain(page, gid) && page.hasRecipes(gid) ? giveMissing(page, gid) : giveGroupItems(page, gid);
            if (gave) event.setCanceled(true);
            return;
        }
        if (McCompat.matches(CalcKeys.PULL, key)) {
            // NEI: over a group handle every item of the group, over an item that item at its amount; Shift: only what is missing
            boolean pulled = gid >= 0 ? Pull.pull(Bookmarks.pullMath(page, gid), shift())
                : c != null && Pull.pullItem(stackOf(c.entry()), amountOf(c), shift());
            if (pulled) event.setCanceled(true);
            return;
        }
        if (shift() && McCompat.matches(CalcKeys.CRAFT, key)) {
            // NEI: over a crafting-chain group handle it crafts the whole chain, over a recipe's result just that
            // recipe; #46: only what the inventory is missing is crafted, Ctrl crafts the wanted amount
            // again even if the inventory already holds it (NEI has the Ctrl modifier the other way)
            ChainMath math = gid >= 0 && isChain(page, gid) ? Bookmarks.autocraftChain(page, gid)
                : c != null ? Bookmarks.autocraftRecipe(page, c.entry()) : null;
            NeiAddon.LOGGER.info(
                "Autocrafting key over the panel: group={} chain={} item={} type={} recipe={}",
                gid,
                gid >= 0 && isChain(page, gid),
                c == null ? null : c.entry().itemId(),
                c == null ? null : c.entry().type,
                c == null ? null : c.entry().recipeId);
            if (AutoCraft.start(math, ctrl())) event.setCanceled(true);
            return;
        }
        if (CalcKeys.isAddKey(key)) {
            if (gid >= 0 && shift()) {
                // NEI bookmark.remove_recipe: Shift + the add key over a group handle removes the group
                Bookmarks.removeGroup(page, gid);
                event.setCanceled(true);
            } else if (c != null) {
                // NEI bookmark.add over a bookmarked item removes it; Shift removes the whole recipe
                Bookmarks.removeSlot(page, c.entry(), c.recipe(), shift());
                event.setCanceled(true);
            }
        } else if (c != null && !ctrl() && (CalcKeys.isShowRecipe(key) || CalcKeys.isShowUses(key))) {
            // NEI recipe.recipe / recipe.usage over a bookmarked item: JEI's show-recipes / show-uses keys (R / U by default; JEI's own handling only knows its own lists)
            showRecipesOf(c.entry(), CalcKeys.isShowRecipe(key) ? RecipeIngredientRole.OUTPUT : RecipeIngredientRole.INPUT);
            event.setCanceled(true);
        } else if (McCompat.matches(CalcKeys.TREE, key) && gid >= 0 && isChain(page, gid) && Calculator.available()) {
            // NEI bookmark.open_crafting_tree: only for groups in crafting-chain mode
            CraftingTreeScreen.open(page, gid);
            event.setCanceled(true);
        }
    }
}
