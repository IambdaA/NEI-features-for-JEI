package neiaddon;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.BaseStream;
import java.util.stream.Stream;
import mezz.jei.api.ingredients.ITypedIngredient;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.world.item.ItemStack;

/**
 * Where JEI's item list and lookup history really are (they can be dragged to resize), read from JEI by reflection:
 * {@code IngredientListOverlay.contents.getBackgroundArea()} and {@code lookupHistoryOverlay}. Returns null when JEI's
 * internals differ; callers then fall back to a fixed layout.
 */
public final class JeiAreas {

    // one flag per feature, so one broken lookup cannot switch the others off
    private static boolean failedList, failedHistory, failedMatch, failedHeight;
    private static Field contentsField, historyField;
    private static Method contentsArea;

    private JeiAreas() {}

    /** The item list column (grid and page buttons), or null. */
    public static Rect2i list() {
        if (failedList || Calculator.runtime == null || EmiCompat.tmrv()) return null;
        try {
            Object overlay = Calculator.runtime.getIngredientListOverlay();
            if (contentsField == null) {
                contentsField = field(overlay.getClass(), "contents");
            }
            Object contents = contentsField.get(overlay);
            if (contentsArea == null) {
                contentsArea = contents.getClass()
                    .getMethod("getBackgroundArea");
                contentsArea.setAccessible(true);
            }
            return remember(rect(contentsArea.invoke(contents)));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fail("list", e);
            failedList = true;
            return null;
        }
    }

    // the list column as last seen with items in it, and the screen (and its size) it was on
    private static Rect2i lastList;
    /** Weak: only compared with the open screen, so the column is still known after a visit to the recipe screen. */
    private static WeakReference<Screen> lastListScreen = new WeakReference<>(null);
    private static int lastListW, lastListH;
    private static boolean failedNoMatches;
    private static Field toggleStateField;

    /** While a search matches nothing JEI's list area is empty; the column it had on this screen stands in for it. */
    private static Rect2i remember(Rect2i r) {
        Screen s = McCompat.screen();
        if (r.getWidth() > 0 && r.getHeight() > 0) {
            lastList = r;
            if (lastListScreen.get() != s) lastListScreen = new WeakReference<>(s);
            if (s != null) {
                lastListW = s.width;
                lastListH = s.height;
            }
            return r;
        }
        Rect2i last = lastListOn(s);
        return last != null && noMatches() ? last : r;
    }

    private static Rect2i lastListOn(Screen s) {
        return s != null && s == lastListScreen.get() && s.width == lastListW && s.height == lastListH ? lastList : null;
    }

    /**
     * Is JEI's item list on? JEI's own {@code isListDisplayed()} also turns false while a search matches nothing (a grid of
     * no items has no room), and the buttons and the quantity bar that go with the list would vanish with it (#62).
     */
    public static boolean listShown() {
        if (Calculator.runtime == null) return false;
        if (Calculator.runtime.getIngredientListOverlay()
            .isListDisplayed()) return true;
        return list() != null && lastListOn(McCompat.screen()) != null && noMatches();
    }

    /** True when JEI's overlay is on and its list is off only because the search text matches no item. */
    private static boolean noMatches() {
        if (failedNoMatches || Calculator.runtime == null) return false;
        try {
            mezz.jei.api.runtime.IIngredientFilter filter = Calculator.runtime.getIngredientFilter();
            if (filter.getFilterText()
                .isEmpty()) return false;
            Object overlay = Calculator.runtime.getIngredientListOverlay();
            if (Calculator.runtime.getIngredientListOverlay()
                .isListDisplayed()) return false;
            // the list hidden on purpose (JEI's overlay toggle) stays hidden
            if (toggleStateField == null) toggleStateField = field(overlay.getClass(), "toggleState");
            Object toggle = toggleStateField.get(overlay);
            if (toggle == null || !Boolean.TRUE.equals(invoke(toggle, "isOverlayEnabled"))) return false;
            return filter.getFilteredIngredients(mezz.jei.api.constants.VanillaTypes.ITEM_STACK)
                .isEmpty();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fail("empty search", e);
            failedNoMatches = true;
            return false;
        }
    }

    /** JEI's lookup history list while it is shown, or null. */
    public static Rect2i history() {
        if (failedHistory || Calculator.runtime == null || EmiCompat.tmrv()) return null;
        try {
            Object history = shownHistory();
            return history == null ? null : rect(historyArea(history));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fail("history", e);
            failedHistory = true;
            return null;
        }
    }

    private static Field bookmarkHistoryField;
    private static boolean noBookmarkHistory;

    /**
     * The lookup history overlay that is shown, or null: the item list's, else the one on the bookmark side (JEI 15.59 and
     * later on 1.20.1 give each side its own).
     */
    private static Object shownHistory() throws ReflectiveOperationException {
        Object history = listHistory(Calculator.runtime.getIngredientListOverlay());
        if (history != null && Boolean.TRUE.equals(invoke(history, "isListDisplayed"))) return history;
        Object other = bookmarkHistory();
        return other != null && other != history ? other : null;
    }

    /** The bookmark side's lookup history overlay while it is shown, else null (JEI before 15.59 has none there). */
    private static Object bookmarkHistory() throws ReflectiveOperationException {
        Object bookmarks = Calculator.runtime.getBookmarkOverlay();
        if (bookmarks == null || noBookmarkHistory) return null;
        if (bookmarkHistoryField == null) {
            try {
                bookmarkHistoryField = field(bookmarks.getClass(), "lookupHistoryOverlay");
            } catch (NoSuchFieldException e) {
                noBookmarkHistory = true;
                return null;
            }
        }
        Object other = bookmarkHistoryField.get(bookmarks);
        return other != null && Boolean.TRUE.equals(invoke(other, "isListDisplayed")) ? other : null;
    }

    /** Where a history overlay is: its own getBackgroundArea(), its backgroundArea field (JEI 15.59), or its grid's area. */
    private static Object historyArea(Object history) throws ReflectiveOperationException {
        if (method(history.getClass(), "getBackgroundArea") != null) return invoke(history, "getBackgroundArea");
        Field area = cachedField(history.getClass(), "backgroundArea");
        if (area != null) return area.get(history);
        Field contents = cachedField(history.getClass(), "contents");
        if (contents == null) throw new NoSuchFieldException("backgroundArea / contents of " + history.getClass().getName());
        return invoke(contents.get(history), "getBackgroundArea");
    }

    // ---------------------------------------------------------------- reflection helpers (cached, misses too)

    /** Per class: method name -> the method (or empty when it has none). No key string is built per lookup. */
    private static final ClassValue<Map<String, Optional<Method>>> METHODS = new ClassValue<>() {
        @Override
        protected Map<String, Optional<Method>> computeValue(Class<?> type) {
            return new ConcurrentHashMap<>();
        }
    };
    private static final ClassValue<Map<String, Optional<Field>>> FIELDS = new ClassValue<>() {
        @Override
        protected Map<String, Optional<Field>> computeValue(Class<?> type) {
            return new ConcurrentHashMap<>();
        }
    };

    /** A method without parameters (public, or declared on the class or a superclass), or null. */
    static Method method(Class<?> type, String name) {
        Map<String, Optional<Method>> byName = METHODS.get(type);
        Optional<Method> found = byName.get(name);
        if (found == null) {
            Method m = null;
            try {
                m = type.getMethod(name);
            } catch (NoSuchMethodException ignored) {
                for (Class<?> c = type; c != null && m == null; c = c.getSuperclass()) {
                    try {
                        m = c.getDeclaredMethod(name);
                    } catch (NoSuchMethodException ignored2) {}
                }
            }
            if (m != null) {
                try {
                    m.setAccessible(true);
                } catch (RuntimeException e) {
                    m = null;
                }
            }
            found = Optional.ofNullable(m);
            byName.put(name, found);
        }
        return found.orElse(null);
    }

    /** A method of one parameter (any type) with this name, declared on the class or a superclass, or null. */
    static Method methodTaking(Class<?> type, String name) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName()
                    .equals(name) && m.getParameterCount() == 1) {
                    m.setAccessible(true);
                    return m;
                }
            }
        }
        return null;
    }

    /** {@link #field}, looked up once per class and name (misses too); null when there is none. */
    static Field cachedField(Class<?> type, String name) {
        Map<String, Optional<Field>> byName = FIELDS.get(type);
        Optional<Field> found = byName.get(name);
        if (found == null) {
            try {
                found = Optional.of(field(type, name));
            } catch (NoSuchFieldException | RuntimeException e) {
                found = Optional.empty();
            }
            byName.put(name, found);
        }
        return found.orElse(null);
    }

    /** Calls the first of these parameterless methods the object has (JEI renames them between versions). */
    static Object invoke(Object o, String... names) throws ReflectiveOperationException {
        for (String name : names) {
            Method m = method(o.getClass(), name);
            if (m != null) return m.invoke(o);
        }
        throw new NoSuchMethodException(o.getClass()
            .getName() + "." + String.join(" / ", names) + "()");
    }

    /** True while JEI is asked for the areas other mods keep free; our own area handler answers nothing then. */
    static volatile boolean querying;

    private static boolean failedExclusions, warnedExclusionCall;
    private static Object exclusionOwner;
    private static Method exclusionMethod;
    private static Screen exclusionScreen;
    private static long exclusionStamp;
    private static List<Rect2i> exclusionCache = List.of();

    /**
     * The areas of the screen that other mods (FTB Quests and Teams, Sophisticated Storage's upgrade tabs, and so on) have
     * asked JEI to keep free: the same list JEI moves its own overlays out of and keeps its item list's slots out of. Read
     * from JEI's screen helper ({@code getGuiExclusionAreas(Screen)}, a Stream in JEI 15 to 30), found by name below the
     * runtime, so a JEI that differs just gives an empty list (one logged warning). Cached for a moment because the panel
     * layout asks every frame.
     */
    public static List<Rect2i> exclusions(Screen screen) {
        if (querying || failedExclusions || Calculator.runtime == null || screen == null) return List.of();
        long now = System.currentTimeMillis();
        if (screen == exclusionScreen && now - exclusionStamp < 250) return exclusionCache;
        querying = true;
        try {
            try {
                if (exclusionMethod == null) findExclusions();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                fail("exclusions", e);
                failedExclusions = true;
                return List.of();
            }
            List<Rect2i> out = new ArrayList<>();
            try {
                Object result = exclusionMethod.invoke(exclusionOwner, screen);
                Iterator<?> areas = result instanceof BaseStream<?, ?> stream ? stream.iterator()
                    : result instanceof Iterable<?> iterable ? iterable.iterator() : Collections.emptyIterator();
                while (areas.hasNext()) {
                    Object area = areas.next();
                    if (area == null) continue;
                    // vanilla's Rect2i directly: its getters have other names in the game (SRG on Forge,
                    // intermediary on Fabric)
                    Rect2i r = area instanceof Rect2i plain ? plain : rect(area);
                    if (r.getWidth() > 0 && r.getHeight() > 0) out.add(r);
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                // the areas come from every mod's handler, run while the stream is read; one of them failing on
                // this screen gives no areas this time, and the next call (after the cache moment) asks again
                if (!warnedExclusionCall) {
                    warnedExclusionCall = true;
                    NeiAddon.LOGGER.warn("Could not read the screen areas other mods keep free from JEI; "
                        + "the addon may cover them", e);
                }
                out = List.of();
            }
            exclusionScreen = screen;
            exclusionStamp = now;
            exclusionCache = out;
            return out;
        } finally {
            querying = false;
        }
    }

    /** Forgets the cached {@link #exclusions}, so the next call asks JEI again (a click must see a tab opened just now). */
    static void forgetExclusions() {
        exclusionScreen = null;
        exclusionStamp = 0;
        exclusionCache = List.of();
    }

    /** Clears screen-scoped caches so closed screens cannot stay pinned in memory. */
    static void clearScreenCache() {
        forgetExclusions();
    }

    /** Drops JEI runtime references when the runtime changes or goes away. */
    static void resetRuntime() {
        exclusionOwner = null;
        exclusionMethod = null;
        failedExclusions = false;
        clearScreenCache();
    }

    /** Is the point inside one of the areas other mods asked JEI to keep free on this screen? */
    static boolean inExclusion(Screen screen, double x, double y) {
        for (Rect2i r : exclusions(screen)) {
            if (x >= r.getX() && x < r.getX() + r.getWidth() && y >= r.getY() && y < r.getY() + r.getHeight()) return true;
        }
        return false;
    }

    private static void findExclusions() throws ReflectiveOperationException {
        List<Object> roots = new ArrayList<>();
        try {
            Object helper = Calculator.runtime.getClass()
                .getMethod("getScreenHelper")
                .invoke(Calculator.runtime);
            if (helper != null) roots.add(helper);
        } catch (ReflectiveOperationException | RuntimeException ignored) {}
        roots.add(Calculator.runtime);
        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<Object[]> queue = new ArrayDeque<>();
        for (Object root : roots) {
            if (seen.add(root)) queue.add(new Object[] { root, 0 });
        }
        while (!queue.isEmpty()) {
            Object[] entry = queue.poll();
            Object o = entry[0];
            int depth = (Integer) entry[1];
            for (Class<?> c = o.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                for (Method m : c.getDeclaredMethods()) {
                    if (m.getName()
                        .equals("getGuiExclusionAreas") && m.getParameterCount() == 1
                        && m.getParameterTypes()[0].isAssignableFrom(Screen.class)) {
                        m.setAccessible(true);
                        exclusionOwner = o;
                        exclusionMethod = m;
                        return;
                    }
                }
                if (depth >= 3) continue;
                for (Field f : c.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers()) || f.getType()
                        .isPrimitive()) continue;
                    try {
                        f.setAccessible(true);
                        Object v = f.get(o);
                        if (v == null) continue;
                        String name = v.getClass()
                            .getName();
                        if (name.startsWith("java.") || name.startsWith("net.minecraft.") || name.startsWith("com.mojang.")) continue;
                        if (seen.add(v)) queue.add(new Object[] { v, depth + 1 });
                    } catch (RuntimeException ignored) {}
                }
            }
        }
        throw new NoSuchMethodException("getGuiExclusionAreas");
    }

    private static boolean failedHover;
    private static Method historyHover;

    /**
     * The item under the mouse in JEI's lookup history list, while that list is shown and the mouse is over it. Asked
     * of the history overlay itself ({@code getIngredientUnderMouse(double, double)}), so an empty result simply means
     * "not over an item", and a JEI whose internals differ switches this off after one logged failure.
     */
    public static Optional<ItemStack> historyHovered(int mouseX, int mouseY) {
        if (failedHover || Calculator.runtime == null) return Optional.empty();
        try {
            Rect2i area = history();
            if (area == null || !area.contains(mouseX, mouseY)) return Optional.empty();
            Object history = shownHistory();
            if (history == null) return Optional.empty();
            if (historyHover == null) {
                for (Method m : history.getClass()
                    .getMethods()) {
                    Class<?>[] p = m.getParameterTypes();
                    if (m.getName()
                        .equals("getIngredientUnderMouse") && p.length == 2 && p[0] == double.class && p[1] == double.class) {
                        historyHover = m;
                        break;
                    }
                }
                if (historyHover == null) throw new NoSuchMethodException("getIngredientUnderMouse(double, double)");
                historyHover.setAccessible(true);
            }
            return itemOf(historyHover.invoke(history, (double) mouseX, (double) mouseY));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fail("historyHovered", e);
            failedHover = true;
            return Optional.empty();
        }
    }

    /** Unwraps what JEI's lookup gives (an Optional or a Stream of a typed or clickable ingredient) to an item. */
    private static Optional<ItemStack> itemOf(Object result) throws ReflectiveOperationException {
        if (result instanceof Optional<?> o) result = o.orElse(null);
        else if (result instanceof Stream<?> st) result = st.findFirst()
            .orElse(null);
        if (result == null) return Optional.empty();
        if (!(result instanceof ITypedIngredient<?>)) {
            Method m = result.getClass()
                .getMethod("getTypedIngredient");
            m.setAccessible(true);
            result = m.invoke(result);
        }
        return result instanceof ITypedIngredient<?> t ? t.getItemStack() : Optional.empty();
    }

    private static Field historyConfigField;
    private static Method gridArea, valueGet, valueSet;
    private static long lastMatch;
    private static int pendingColumns = -1;

    /**
     * Sets JEI's history list to as many columns as the panel on its side: the item list on the right, the bookmark
     * panel on the left (JEI 15.59 and later can show the history there). Both sides share JEI's one column setting, and
     * JEI shows the history on one side at a time. Runs at most twice a second; does nothing when the history is off,
     * when it is on the left and the bookmark panel is hidden or has no room, or when JEI's internals differ.
     */
    public static void matchHistoryWidth() {
        long now = System.currentTimeMillis();
        if (failedMatch || Calculator.runtime == null || now - lastMatch < 500) return;
        lastMatch = now;
        try {
            Object overlay = Calculator.runtime.getIngredientListOverlay();
            Object history = listHistory(overlay);
            if (history == null) return; // a JEI without lookup history (before 15.59 on 1.20.1)
            int columns;
            if (history != null && Boolean.TRUE.equals(invoke(history, "isListDisplayed"))) {
                columns = listColumns(overlay);
            } else {
                // the history on the bookmark side: as wide as the bookmark panel (JEI's slots are 18 wide)
                history = bookmarkHistory();
                Screen s = McCompat.screen();
                if (history == null || BookmarkPanel.isHidden() || !BookmarkPanel.supports(s)) return;
                BookmarkPanel.layout(s);
                if (!BookmarkPanel.isActive()) return;
                columns = BookmarkPanel.panelRect()
                    .getWidth() / 18;
            }
            if (columns < 1) return;
            // JEI lays the list out a moment after the screen opens or a setting changes: only trust a value seen twice in a row
            if (columns != pendingColumns) {
                pendingColumns = columns;
                return;
            }
            Object config = historyConfig(history);
            Method columnsGetter = method(config.getClass(), "maxColumns");
            Object value = columnsGetter != null ? columnsGetter.invoke(config) : cachedField(config.getClass(), "maxColumns").get(config);
            if (valueGet == null) {
                valueGet = value.getClass()
                    .getMethod("get");
                valueGet.setAccessible(true);
                for (Method m : value.getClass()
                    .getMethods()) {
                    if (m.getName()
                        .equals("set") && m.getParameterCount() == 1 && !m.getParameterTypes()[0].isPrimitive()) valueSet = m;
                }
                if (valueSet == null) throw new NoSuchMethodException("set");
                valueSet.setAccessible(true);
            }
            if (((Number) valueGet.invoke(value)).intValue() != columns) valueSet.invoke(value, columns);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fail("matchHistoryWidth", e);
            failedMatch = true;
        }
    }

    /** How many of JEI's 18-wide columns the item list shows. */
    private static int listColumns(Object overlay) throws ReflectiveOperationException {
        if (contentsField == null) contentsField = field(overlay.getClass(), "contents");
        Object contents = contentsField.get(overlay);
        if (gridArea == null) {
            try {
                gridArea = contents.getClass()
                    .getMethod("getIngredientGridArea");
            } catch (NoSuchMethodException e) {
                gridArea = contents.getClass()
                    .getMethod("getBackgroundArea");
            }
            gridArea.setAccessible(true);
        }
        return num(gridArea.invoke(contents), "width", "getWidth") / 18;
    }

    /**
     * Height of JEI's lookup history band on the item list side (JEI puts it just above its search row, across the whole
     * column) while JEI has it on and on that side, else 0. It comes from JEI's config, not from where things were drawn,
     * so using it does not feed back; it also counts while the quantity bar covers the band (JEI then gives it no slots).
     */
    public static int historyHeight() {
        if (failedHeight || Calculator.runtime == null) return 0;
        try {
            Object history = listHistory(Calculator.runtime.getIngredientListOverlay());
            return history != null && historyWanted(history) ? historyDisplayHeight(history) : 0;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fail("historyHeight", e);
            failedHeight = true;
            return 0;
        }
    }

    private static boolean noListHistory;

    /** The item list's lookup history overlay, or null when this JEI has none (JEI before 15.59 on 1.20.1). */
    private static Object listHistory(Object overlay) throws ReflectiveOperationException {
        if (noListHistory) return null;
        if (historyField == null) {
            try {
                historyField = field(overlay.getClass(), "lookupHistoryOverlay");
            } catch (NoSuchFieldException e) {
                noListHistory = true;
                return null;
            }
        }
        return historyField.get(overlay);
    }

    /**
     * Does JEI have the history on, on this overlay's side? Read from JEI's config ({@code isLookupHistoryEnabled}, and
     * {@code isOnSide} or {@code isDisplayedOnThisSide} from JEI 15.74), not from {@code isListDisplayed}, which turns
     * false while something covers all of the band's slots. When the config cannot be read (one logged warning), falls
     * back to {@code isListDisplayed}, and the band is not moved (see {@link #keepHistoryAbove}).
     */
    private static boolean historyWanted(Object history) throws ReflectiveOperationException {
        if (!failedWanted) {
            try {
                Field configField = cachedField(history.getClass(), "clientConfig");
                if (configField == null) throw new NoSuchFieldException("clientConfig");
                Object config = configField.get(history);
                return Boolean.TRUE.equals(configBoolean(config, "isLookupHistoryEnabled", "lookupHistoryEnabled"))
                    && Boolean.TRUE.equals(invoke(history, "isOnSide", "isDisplayedOnThisSide"));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                fail("historyWanted", e);
                failedWanted = true;
            }
        }
        return Boolean.TRUE.equals(invoke(history, "isListDisplayed"));
    }

    private static boolean failedWanted;

    /**
     * A JEI client setting: the plain getter (older JEI, e.g. {@code isLookupHistoryEnabled()}), else the config value
     * (newer JEI, e.g. {@code lookupHistoryEnabled().get()}).
     */
    private static Object configBoolean(Object config, String getter, String valueName) throws ReflectiveOperationException {
        if (method(config.getClass(), getter) != null) return invoke(config, getter);
        Object value = invoke(config, valueName);
        Method get = value.getClass().getMethod("get");
        get.setAccessible(true);
        return get.invoke(value);
    }

    /** The history band's height: JEI's {@code getDisplayHeight()}, or its row count times 18 (JEI 19.25 has no getter). */
    private static int historyDisplayHeight(Object history) throws ReflectiveOperationException {
        if (method(history.getClass(), "getDisplayHeight") != null) return ((Number) invoke(history, "getDisplayHeight")).intValue();
        Field configField = cachedField(history.getClass(), "clientConfig");
        if (configField == null) throw new NoSuchMethodException("getDisplayHeight / clientConfig");
        return ((Number) invoke(configField.get(history), "getMaxLookupHistoryRows")).intValue() * 18;
    }

    // ---------------------------------------------------------------- the history band above the quantity bar

    private static boolean failedMove, movedOnce, noRoom;
    private static int movedTo;
    private static List<Integer> noRoomKey;

    /**
     * Is JEI's history band kept above the quantity bar? False until it has been moved once (so the bar never starts out
     * on top of the band), after a failure, and on a screen where the item list would have no room left.
     */
    public static boolean historyAboveBar() {
        return movedOnce && !failedMove && !failedWanted && !noRoom;
    }

    /** For the in-game checks: the history grid on the item list side, or null. */
    private static Rect2i historyGrid() throws ReflectiveOperationException {
        Object history = Calculator.runtime == null ? null : listHistory(Calculator.runtime.getIngredientListOverlay());
        return history == null ? null : rect(invoke(history, "getArea"));
    }

    /**
     * For the in-game checks: is the history under the item list, in its column, and above the craftables panel (or the
     * quantity bar when the panel is not shown)? Logs where everything is when it is not.
     */
    static boolean historyUnderList() throws ReflectiveOperationException {
        Screen s = McCompat.screen();
        Rect2i list = list();
        Rect2i grid = historyGrid();
        if (s == null || list == null || grid == null) return false;
        int panel = CraftablesPanel.top(s);
        int floor = panel >= 0 ? panel : QuantityField.y(s);
        boolean under = grid.getX() >= list.getX() - 8 && grid.getX() + grid.getWidth() <= list.getX() + list.getWidth() + 8
            && grid.getY() >= list.getY() + list.getHeight() - 1 && grid.getY() + grid.getHeight() <= floor;
        if (!under) NeiAddon.LOGGER.info("history {},{} {}x{}, item list {},{} {}x{}, floor {}", grid.getX(), grid.getY(),
            grid.getWidth(), grid.getHeight(), list.getX(), list.getY(), list.getWidth(), list.getHeight(), floor);
        return under;
    }

    private static int notedHistoryTop = -1;

    /** For the in-game checks: remembers where the history is, for {@link #historyTopAsNoted}. */
    static void noteHistoryTop() throws ReflectiveOperationException {
        Rect2i grid = historyGrid();
        notedHistoryTop = grid == null ? -1 : grid.getY();
    }

    static boolean historyTopAsNoted() throws ReflectiveOperationException {
        Rect2i grid = historyGrid();
        boolean same = grid != null && grid.getY() == notedHistoryTop;
        if (!same) NeiAddon.LOGGER.info("history top {}, noted {}", grid == null ? -1 : grid.getY(), notedHistoryTop);
        return same;
    }

    /**
     * Keeps JEI's lookup history band on the item list side above {@code bottom} (the quantity bar's top less a gap).
     * JEI puts the band just above its search row and lays it out again whenever the screen, the areas kept free or its
     * settings change, so this runs every frame and only acts when the band's grid reaches below {@code bottom}: the band
     * and the item list then get new bounds through JEI's own {@code updateBounds}, the band just above {@code bottom}
     * in the same column and as high, the item list ending above it. JEI 15.59 insets the band 6 from the column's edges
     * and JEI 15.74 does not, so both are tried and the one that leaves the grid where it was is kept. Anything unexpected
     * puts JEI's own layout back and switches this off (one logged warning); a screen where the item list would lose all
     * its room keeps JEI's layout.
     */
    public static void keepHistoryAbove(Screen screen, int bottom) {
        if (failedMove || failedWanted || Calculator.runtime == null || screen == null) return;
        Object overlay = null;
        try {
            overlay = Calculator.runtime.getIngredientListOverlay();
            // JEI 15.74 and later lay out lazily: do a pending layout now, so it is not drawn before it is moved
            Method pending = method(overlay.getClass(), "updateScreenPropertiesIfDirty");
            if (pending != null) pending.invoke(overlay);
            Object history = listHistory(overlay);
            int height = history != null && historyWanted(history) ? historyDisplayHeight(history) : 0;
            Optional<mezz.jei.api.gui.handlers.IGuiProperties> found = height > 0 ? Calculator.runtime.getScreenHelper()
                .getGuiProperties(screen) : Optional.empty();
            if (found.isEmpty()) {
                noRoom = false;
                return;
            }
            mezz.jei.api.gui.handlers.IGuiProperties gui = found.get();
            // JEI's column: right of the GUI, the whole screen height
            int left = gui.getGuiLeft() + gui.getGuiXSize();
            int width = gui.getScreenWidth() - left;
            List<Integer> key = List.of(System.identityHashCode(screen), gui.getScreenWidth(), gui.getScreenHeight(), left, bottom, height);
            noRoom = key.equals(noRoomKey);
            if (noRoom) return;
            if (movedOnce && bottom > movedTo) {
                // there is more room below than at the last move (the craftables panel shrank or went): from JEI's layout
                movedTo = bottom;
                relayout(overlay);
                return;
            }
            Rect2i grid = rect(invoke(history, "getArea"));
            if (grid.getWidth() <= 0 || grid.getHeight() <= 0) return;
            if (grid.getY() + grid.getHeight() <= bottom) {
                // already above the bar (moved before, or JEI put it there)
                movedOnce = true;
                movedTo = bottom;
                return;
            }

            if (contentsField == null) contentsField = field(overlay.getClass(), "contents");
            Object contents = contentsField.get(overlay);
            // the areas JEI last kept the item list out of
            Field excluded = cachedField(contents.getClass(), "guiExclusionAreas");
            Object exclusions = excluded == null ? null : excluded.get(contents);
            if (exclusions == null) exclusions = Set.of();
            // the quantity bar and the craftables panel must not push the history aside. JEI can still hold the place where
            // one waited before the first move: the band then came out beside it and the move failed (JEI 19.70 on Fabric)
            exclusions = withoutOwnAreas((Set<?>) exclusions);
            Method historyBounds = boundsMethod(history.getClass());
            Method listBounds = boundsMethod(contents.getClass());
            java.lang.reflect.Constructor<?> area = historyBounds.getParameterTypes()[0].getConstructor(int.class, int.class, int.class, int.class);
            int top = bottom - height;
            if (top - 4 <= 0) {
                // the band would not fit above the bar with any item list left: JEI's own layout, the bar above the band
                noRoomKey = key;
                noRoom = true;
                relayout(overlay);
                return;
            }
            // { inset from the column's edges, gap left above the band for the item list }: JEI 15.59, then JEI 15.74
            Rect2i column = rect(invoke(contents, "getBackgroundArea"));
            int[] chosen = null;
            int off = 9; // how far the chosen grid's right edge is from the item list's
            String tried = "";
            for (int[] layout : new int[][] { { 6, 4 }, { 0, 0 } }) {
                historyBounds.invoke(history, area.newInstance(left + layout[0], top, width - 2 * layout[0], height), exclusions, null);
                Rect2i moved = rect(invoke(history, "getArea"));
                tried += " " + moved.getX() + "," + moved.getY() + " " + moved.getWidth() + "x" + moved.getHeight();
                // wider or higher is fine: JEI had laid the band out around something, and at its new place it has the room
                if (moved.getWidth() < grid.getWidth() || moved.getHeight() < grid.getHeight()) continue;
                // where JEI had it: this is the inset this JEI uses
                if (moved.getX() == grid.getX() && moved.getHeight() == grid.getHeight()) {
                    chosen = layout;
                    break;
                }
                // JEI had it beside something: the item list's column says where it belongs
                int d = Math.abs(moved.getX() + moved.getWidth() - column.getX() - column.getWidth());
                if (d < off) {
                    off = d;
                    chosen = layout;
                }
            }
            if (chosen == null) {
                throw new IllegalStateException("the history grid at " + grid.getX() + "," + grid.getY() + " " + grid.getWidth() + "x"
                    + grid.getHeight() + " does not fit the column when moved (tried top " + top + ", height " + height + ", got" + tried + ")");
            }
            int[] layout = chosen;
            historyBounds.invoke(history, area.newInstance(left + layout[0], top, width - 2 * layout[0], height), exclusions, null);
            if (method(history.getClass(), "updateLayout") != null) invoke(history, "updateLayout");
            Object anchor = method(contents.getClass(), "getPageAnchorElement") != null ? invoke(contents, "getPageAnchorElement") : null;
            listBounds.invoke(contents, area.newInstance(left, 0, width, top - layout[1]), exclusions, null);
            Method keepAnchor = withParameters(contents.getClass(), "updateLayoutKeepingPageAnchorVisible", 1);
            if (anchor != null && keepAnchor != null) {
                keepAnchor.invoke(contents, anchor);
            } else {
                // no anchor: a search that matches nothing, or a JEI without anchors (newer JEI has no updateLayout(boolean))
                Method first = withParameters(contents.getClass(), "updateLayoutToFirstPage", 0);
                Method relayout = withParameters(contents.getClass(), "updateLayout", 1);
                if (first != null) first.invoke(contents);
                else if (relayout != null) relayout.invoke(contents, false);
                else throw new NoSuchMethodException("updateLayout(boolean)");
            }
            if (method(contents.getClass(), "hasRoom") != null && !Boolean.TRUE.equals(invoke(contents, "hasRoom"))) {
                // the item list would have no room left on this screen: JEI's own layout, the bar above the band
                noRoomKey = key;
                noRoom = true;
                relayout(overlay);
                return;
            }
            movedOnce = true;
            movedTo = bottom;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fail("keepHistoryAbove", e);
            failedMove = true;
            relayout(overlay);
        }
    }

    /** JEI's exclusion areas without the addon's quantity bar and craftables panel, at any place JEI noted them. */
    private static Set<Object> withoutOwnAreas(Set<?> areas) throws ReflectiveOperationException {
        Set<Object> kept = new java.util.LinkedHashSet<>();
        for (Object area : areas) {
            Rect2i r = rect(area);
            if (!QuantityField.wasGiven(r.getX(), r.getY(), r.getWidth(), r.getHeight())) kept.add(area);
        }
        return kept;
    }

    /** {@code updateBounds(area, exclusion areas, mouse point)} on this class. */
    private static Method boundsMethod(Class<?> type) throws NoSuchMethodException {
        for (Method m : type.getMethods()) {
            if (m.getName()
                .equals("updateBounds") && m.getParameterCount() == 3 && Set.class.isAssignableFrom(m.getParameterTypes()[1])) {
                m.setAccessible(true);
                return m;
            }
        }
        throw new NoSuchMethodException(type.getName() + ".updateBounds(area, Set, point)");
    }

    /** A public method with this many parameters, or null. */
    private static Method withParameters(Class<?> type, String name, int count) {
        for (Method m : type.getMethods()) {
            if (m.getName()
                .equals(name) && m.getParameterCount() == count) {
                m.setAccessible(true);
                return m;
            }
        }
        return null;
    }

    /** Has JEI lay its item list column out again ({@code onScreenPropertiesChanged}, or JEI 15.74's dirty flag). */
    private static void relayout(Object overlay) {
        if (overlay == null) return;
        try {
            invoke(overlay, "onScreenPropertiesChanged", "markScreenPropertiesDirty");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
    }

    /** The history's grid config: JEI's field name for it may differ, so take the first field that has maxColumns(). */
    private static Object historyConfig(Object history) throws ReflectiveOperationException {
        if (historyConfigField == null) {
            for (Class<?> c = history.getClass(); c != null && historyConfigField == null; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    try {
                        f.setAccessible(true);
                        Object v = f.get(history);
                        // a maxColumns() value (older JEI), or a maxColumns field (JEI 15.59 keeps its values private)
                        if (v != null && (method(v.getClass(), "maxColumns") != null || cachedField(v.getClass(), "maxColumns") != null)) {
                            historyConfigField = f;
                            break;
                        }
                    } catch (ReflectiveOperationException | RuntimeException ignored) {}
                }
            }
            if (historyConfigField == null) throw new NoSuchFieldException("history grid config");
        }
        return historyConfigField.get(history);
    }

    static Field field(Class<?> type, String name) throws NoSuchFieldException {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {}
        }
        throw new NoSuchFieldException(name);
    }

    static Rect2i rect(Object area) throws ReflectiveOperationException {
        return new Rect2i(num(area, "x", "getX"), num(area, "y", "getY"), num(area, "width", "getWidth"), num(area, "height", "getHeight"));
    }

    private static int num(Object o, String a, String b) throws ReflectiveOperationException {
        // record accessor first (x()), then the getter (getX()); both looked up once per class (this runs every frame)
        Method m = method(o.getClass(), a);
        if (m == null) m = method(o.getClass(), b);
        if (m == null) throw new NoSuchMethodException(o.getClass()
            .getName() + "." + a + " / " + b + "()");
        return ((Number) m.invoke(o)).intValue();
    }

    private static void fail(String what, Throwable e) {
        if (emiActive()) {
            NeiAddon.LOGGER.debug("JEI layout lookup '{}' failed (EMI is the active recipe viewer)", what, e);
            return;
        }
        NeiAddon.LOGGER.warn("JEI layout lookup '{}' failed; this part falls back to a fixed layout", what, e);
    }

    /**
     * Whether EMI draws the item list. JEI's own overlay is not built then, so its reflected fields are missing on purpose
     * and a failed lookup is expected, not a warning.
     */
    static boolean emiActive() {
        return EmiCompat.installed();
    }
}
