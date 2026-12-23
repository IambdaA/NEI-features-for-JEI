package neiaddon;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.renderer.Rect2i;

/**
 * JEI draws two buttons in the bottom left corner of the screen: "show bookmarks" and "lookup history". JEI's own
 * bookmark list is replaced by this addon's panel, so the first button toggles that panel instead, and the history list
 * (drawn above the buttons on the left) gets room below the panel.
 *
 * <p>
 * JEI lays the buttons out like this (BookmarkOverlay): 6 px from the left and bottom edge, 20 px wide, 2 px apart. The
 * history list height and state are read from JEI by reflection; if that fails the history simply gets no reserved room.
 */
public final class JeiButtons {

    /** JEI's border margin and button size. */
    private static final int MARGIN = 6;
    private static final int SIZE = 20;
    private static final int GAP = 2;

    private static boolean failed;
    private static Field historyOverlayField;
    private static boolean noHistory;

    private JeiButtons() {}

    /**
     * The strip at the bottom that JEI's button row needs, always (the history list adds its own height on top, see
     * {@link #historyBand}). JEI moves its buttons to the right of any area an addon reserves in their row, so the panel
     * must stay above it, or the buttons leave the left corner and the "show bookmarks" button is no longer where it is read.
     */
    public static int rowBand() {
        return MARGIN + SIZE + 2;
    }

    // ---------------------------------------------------------------- where JEI really puts its buttons

    private static Object scannedFor;
    private static List<Object> found = List.of();
    private static long nextScan;
    private static boolean loggedButtons;

    /**
     * JEI's own buttons in the bottom left, left to right, as JEI has placed them (it moves them for areas other mods
     * reserve, and the position differs between versions). Found by reflection below the runtime (JEI's classes called
     * "...Button"); empty when that does not work, then the fixed layout above is used.
     */
    private static List<Rect2i> actual(int screenHeight) {
        Object runtime = Calculator.runtime;
        if (runtime == null) return List.of();
        // asked many times a frame (config button, quantity field, hit tests): read the buttons at most once per 50 ms
        long nanos = System.nanoTime();
        int guiWidth = Minecraft.getInstance()
            .getWindow()
            .getGuiScaledWidth();
        if (lastActual != null && lastActualRuntime == runtime && lastActualHeight == screenHeight && lastActualWidth == guiWidth
            && nanos - lastActualNanos < 50_000_000L) return lastActual;
        List<Rect2i> out = read(runtime, screenHeight, guiWidth);
        lastActual = out;
        lastActualRuntime = runtime;
        lastActualHeight = screenHeight;
        lastActualWidth = guiWidth;
        lastActualNanos = nanos;
        return out;
    }

    private static List<Rect2i> lastActual;
    private static Object lastActualRuntime;
    private static int lastActualHeight, lastActualWidth;
    private static long lastActualNanos;

    private static List<Rect2i> read(Object runtime, int screenHeight, int guiWidth) {
        long now = System.currentTimeMillis();
        if (scannedFor != runtime || found.isEmpty() && now >= nextScan) {
            scannedFor = runtime;
            nextScan = now + 2000;
            try {
                found = scan();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                found = List.of();
            }
        }
        List<Rect2i> out = new ArrayList<>();
        for (Object button : found) {
            try {
                Rect2i r = rectOf(button);
                if (r.getWidth() >= 16 && r.getWidth() <= 24 && r.getHeight() >= 16 && r.getHeight() <= 24
                    && r.getY() + r.getHeight() >= screenHeight - 40 && r.getX() < guiWidth / 2) out.add(r);
            } catch (ReflectiveOperationException | RuntimeException e) {
                // a button that cannot be read is left out
            }
        }
        out.sort(Comparator.comparingInt(Rect2i::getX));
        out = List.copyOf(out);
        if (!out.isEmpty() && !loggedButtons) {
            loggedButtons = true;
            StringBuilder sb = new StringBuilder();
            for (Rect2i r : out) sb.append(' ').append(r.getX()).append(',').append(r.getY());
            NeiAddon.LOGGER.info("JEI's buttons in the bottom left found at{} (class {})", sb, found.get(0).getClass().getName());
        }
        return out;
    }

    private static List<Object> scan() throws ReflectiveOperationException {
        return scan(false);
    }

    /** JEI's buttons below the runtime; {@code config}: only the wrench (the one whose own class or controller is "Config..."). */
    private static List<Object> scan(boolean config) throws ReflectiveOperationException {
        List<Object> roots = new ArrayList<>();
        for (Object o : new Object[] { Calculator.runtime.getBookmarkOverlay(), Calculator.runtime.getIngredientListOverlay(),
            Calculator.runtime }) {
            if (o != null) roots.add(o);
        }
        List<Object> buttons = new ArrayList<>();
        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<Object[]> queue = new ArrayDeque<>();
        for (Object root : roots) {
            if (seen.add(root)) queue.add(new Object[] { root, 0 });
        }
        while (!queue.isEmpty()) {
            Object[] entry = queue.poll();
            Object o = entry[0];
            int depth = (Integer) entry[1];
            String name = o.getClass()
                .getName();
            if (name.startsWith("mezz.jei.") && o.getClass()
                .getSimpleName()
                .contains("Button")) {
                if (!config || isConfigButton(o)) buttons.add(o);
                continue;
            }
            if (depth >= 5) continue;
            for (Class<?> c = o.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers()) || f.getType()
                        .isPrimitive()) continue;
                    try {
                        f.setAccessible(true);
                        Object v = f.get(o);
                        if (v == null) continue;
                        if (v instanceof Collection<?> col) {
                            int n = 0;
                            for (Object element : col) {
                                if (n++ == 60) break;
                                if (element != null && element.getClass()
                                    .getName()
                                    .startsWith("mezz.jei.") && seen.add(element)) queue.add(new Object[] { element, depth + 1 });
                            }
                        } else if (v.getClass()
                            .getName()
                            .startsWith("mezz.jei.") && seen.add(v)) {
                            queue.add(new Object[] { v, depth + 1 });
                        }
                    } catch (RuntimeException ignored) {}
                }
            }
        }
        return buttons;
    }

    private static boolean isConfigButton(Object button) {
        // the button itself, not its controller (ConfigButtonController has no visibility to set)
        if (!button.getClass()
            .getSimpleName()
            .endsWith("Button")) return false;
        if (button.getClass()
            .getSimpleName()
            .contains("Config")) return true;
        for (Class<?> c = button.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || f.getType()
                    .isPrimitive()) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(button);
                    if (v != null && v.getClass()
                        .getSimpleName()
                        .contains("ConfigButton")) return true;
                } catch (RuntimeException | ReflectiveOperationException ignored) {}
            }
        }
        return false;
    }

    private static Object configScannedFor;
    private static List<Object> configButtons = List.of();
    private static long nextConfigScan;
    private static boolean configHideFailed;
    private static boolean loggedConfig;
    private static boolean loggedNone;
    private static List<Runnable> configHiders;
    private static List<Object> configHidersFor;

    private static boolean searchWidenFailed;

    /**
     * #61: the wrench's place is empty once it is hidden; JEI's search box takes it (the box grows to the right edge the wrench
     * had). Only when the wrench sits right beside the box, in its row, so a layout this does not know is left alone.
     */
    private static void widenSearch() {
        if (searchWidenFailed || configButtons.isEmpty()) return;
        try {
            Object overlay = Calculator.runtime.getIngredientListOverlay();
            java.lang.reflect.Field f = overlay == null ? null : JeiAreas.cachedField(overlay.getClass(), "searchField");
            if (f == null || !(f.get(overlay) instanceof AbstractWidget box)) return;
            Object wrench = configButtons.get(0);
            Rect2i r;
            try {
                r = JeiAreas.rect(wrench);
            } catch (ReflectiveOperationException e) {
                Method area = JeiAreas.method(wrench.getClass(), "getArea");
                if (area == null) return;
                r = JeiAreas.rect(area.invoke(wrench));
            }
            if (r.getWidth() <= 0 || Math.abs(r.getY() - box.getY()) > 6) return;
            int gap = r.getX() - (box.getX() + box.getWidth());
            if (gap < 0 || gap > 8) return;
            int target = r.getX() + r.getWidth() - box.getX();
            if (box.getWidth() != target) box.setWidth(target);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            searchWidenFailed = true;
            NeiAddon.LOGGER.debug("Could not widen JEI's search box over the hidden wrench", e);
        }
    }

    private static Runnable hider(Object button) throws ReflectiveOperationException {
        Object target = button;
        if (!(target instanceof AbstractWidget) && JeiAreas.methodTaking(target.getClass(), "setVisible") == null) {
            // JEI's wrapper (IconButton, GuiIconToggleButton) holds the widget in a field called "button"
            target = JeiAreas.field(target.getClass(), "button")
                .get(button);
        }
        if (target instanceof AbstractWidget w) return () -> {
            w.visible = false;
        };
        Method set = JeiAreas.methodTaking(target.getClass(), "setVisible");
        if (set == null) throw new NoSuchMethodException(target.getClass().getName() + ".setVisible");
        Object t = target;
        return () -> {
            try {
                set.invoke(t, false);
            } catch (ReflectiveOperationException | RuntimeException e) {
                // the widget is gone with its screen; the next scan finds the new one
            }
        };
    }

    /**
     * #61: JEI's wrench (config) button is hidden: this addon's N button reaches JEI's settings too (NEI Options, "JEI
     * Options"). JEI's icon button draws and takes clicks only while its widget is visible, so each tick the widget is set
     * invisible. Where the button or its setVisible cannot be found, the wrench stays (one debug line).
     * Returns how many buttons were hidden.
     */
    public static int hideConfigButton() {
        Object runtime = Calculator.runtime;
        if (runtime == null || configHideFailed) return 0;
        long now = System.currentTimeMillis();
        if (configScannedFor != runtime || configButtons.isEmpty() && now >= nextConfigScan) {
            configScannedFor = runtime;
            nextConfigScan = now + 2000;
            try {
                configButtons = scan(true);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                configButtons = List.of();
            }
        }
        int n = 0;
        if (configButtons.isEmpty() && !loggedNone && now > nextConfigScan - 1000) {
            loggedNone = true;
            NeiAddon.LOGGER.debug("JEI's config button not found (scan came up empty)");
        }
        if (configHiders == null || configHidersFor != configButtons) {
            // resolved once per scan: the widget (or its setVisible) each found button hides through
            List<Runnable> hiders = new ArrayList<>();
            for (Object button : configButtons) {
                try {
                    hiders.add(hider(button));
                } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                    configHideFailed = true;
                    if (JeiAreas.emiActive()) NeiAddon.LOGGER.debug("Could not hide JEI's config button", e);
                    else NeiAddon.LOGGER.warn("Could not hide JEI's config button; it stays", e);
                }
            }
            configHiders = hiders;
            configHidersFor = configButtons;
        }
        for (Runnable h : configHiders) {
            h.run();
            n++;
        }
        if (n > 0) widenSearch();
        if (n > 0 && !loggedConfig) {
            loggedConfig = true;
            NeiAddon.LOGGER.info("JEI's config button hidden ({} found)", n);
        }
        return n;
    }

    /** Is the point over the "show bookmarks" button (JEI's first one)? */
    public static boolean overBookmarkButton(double mx, double my, int screenHeight) {
        List<Rect2i> real = actual(screenHeight);
        if (!real.isEmpty()) {
            Rect2i r = real.get(0);
            return inside(mx, my, r.getX(), r.getY(), r.getWidth(), r.getHeight());
        }
        // #44: with EMI's own buttons in the corner nothing is drawn at the fixed box, and EMI takes the
        // clicks on its widgets: the gaps between them must not toggle the panel, so the box is not claimed
        if (!EmiCompat.buttonAreas().isEmpty()) return false;
        return inside(mx, my, MARGIN, screenHeight - MARGIN - SIZE, SIZE, SIZE);
    }

    // ---------------------------------------------------------------- moving JEI's buttons (N and S take the corner)

    /** Per button: {x JEI gave it, x it is at now, shift applied}. */
    private static final Map<Object, int[]> placed = new IdentityHashMap<>();
    private static Object placedFor;
    private static boolean moveFailed;

    /** False once moving JEI's buttons failed: N and S then follow them as before. */
    public static boolean canMove() {
        return !moveFailed;
    }

    /**
     * Moves JEI's bottom-left buttons so the first one starts at {@code firstX} (a negative value puts them back where JEI laid
     * them out), so N and S can take the corner. JEI lays them out again only when the screen changes, so this runs every tick and frame and does
     * nothing while they are where they should be. Tells JEI the new bounds (its own {@code updateBounds}), so what JEI
     * draws and where a click lands move together.
     */
    public static void placeButtons(int firstX) {
        if (moveFailed || Calculator.runtime == null) return;
        Minecraft mc = Minecraft.getInstance();
        int height = mc.getWindow()
            .getGuiScaledHeight();
        int guiWidth = mc.getWindow()
            .getGuiScaledWidth();
        actual(height);
        if (placedFor != Calculator.runtime) {
            placed.clear();
            placedFor = Calculator.runtime;
        }
        // where JEI put its first button; the shift moves it to firstX (negative: back where JEI put it), so a mod that
        // already pushed JEI's buttons right still leaves the corner to N and S
        int natural = Integer.MAX_VALUE;
        for (Object button : found) {
            try {
                Rect2i r = rectOf(button);
                int[] st = placed.get(button);
                if (st != null && r.getX() == st[1]) natural = Math.min(natural, st[0]);
                else if (inButtonRow(r, height, guiWidth)) natural = Math.min(natural, r.getX());
            } catch (ReflectiveOperationException | RuntimeException e) {
                // not a button with an area
            }
        }
        int shift = firstX < 0 || natural == Integer.MAX_VALUE ? 0 : firstX - natural;
        for (Object button : found) {
            Rect2i r;
            try {
                r = rectOf(button);
            } catch (ReflectiveOperationException | RuntimeException e) {
                continue; // not a button with an area (the scan also finds JEI's button controllers)
            }
            try {
                int[] st = placed.get(button);
                if (st == null) {
                    if (!inButtonRow(r, height, guiWidth)) continue;
                    st = new int[] { r.getX(), r.getX(), 0 };
                    placed.put(button, st);
                } else if (r.getX() != st[1]) {
                    // JEI laid the button out again
                    st[0] = r.getX();
                    st[1] = r.getX();
                    st[2] = 0;
                }
                if (st[2] == shift) continue;
                int target = st[0] + shift;
                moveTo(button, r, target);
                if (rectOf(button).getX() != target) throw new IllegalStateException("the button did not move");
                st[1] = target;
                st[2] = shift;
                lastActual = null;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                moveFailed = true;
                NeiAddon.LOGGER.warn("Could not move JEI's buttons to make room for the options button; it follows them instead", e);
                restoreButtons();
                return;
            }
        }
    }

    /** After a failure: every button moved so far goes back where JEI put it (best effort). */
    private static void restoreButtons() {
        for (Map.Entry<Object, int[]> e : placed.entrySet()) {
            try {
                if (e.getValue()[2] != 0) moveTo(e.getKey(), rectOf(e.getKey()), e.getValue()[0]);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                // JEI lays the button out again on the next screen anyway
            }
        }
        placed.clear();
        lastActual = null;
    }

    private static boolean inButtonRow(Rect2i r, int screenHeight, int guiWidth) {
        return r.getWidth() >= 16 && r.getWidth() <= 24 && r.getHeight() >= 16 && r.getHeight() <= 24
            && r.getY() + r.getHeight() >= screenHeight - 40 && r.getX() < guiWidth / 2;
    }

    /** A button's rectangle: its own x / y / width / height, else its getArea(), else (JEI 15.x) its private {@code area} field. */
    private static Rect2i rectOf(Object button) throws ReflectiveOperationException {
        try {
            return JeiAreas.rect(button);
        } catch (ReflectiveOperationException e) {
            Method area = JeiAreas.method(button.getClass(), "getArea");
            if (area != null) return JeiAreas.rect(area.invoke(button));
            Object field = JeiAreas.field(button.getClass(), "area")
                .get(button);
            if (field == null) throw e;
            return JeiAreas.rect(field);
        }
    }

    private static final Map<Class<?>, Method> BOUNDS = new IdentityHashMap<>();

    /** JEI's {@code updateBounds(area)}: a vanilla Rect2i in some versions, JEI's own ImmutableRect2i (x, y, width, height) in others. */
    private static void moveTo(Object button, Rect2i r, int x) throws ReflectiveOperationException {
        Method update = BOUNDS.get(button.getClass());
        if (update == null) {
            Method any = null;
            for (Method m : button.getClass()
                .getMethods()) {
                if (!m.getName()
                    .equals("updateBounds") || m.getParameterCount() != 1) continue;
                if (m.getParameterTypes()[0] == Rect2i.class) {
                    any = m;
                    break;
                }
                if (any == null) any = m;
            }
            if (any == null) throw new NoSuchMethodException(button.getClass()
                .getName() + ".updateBounds(area)");
            update = any;
            BOUNDS.put(button.getClass(), update);
        }
        Class<?> type = update.getParameterTypes()[0];
        Object area = type == Rect2i.class ? new Rect2i(x, r.getY(), r.getWidth(), r.getHeight())
            : type.getConstructor(int.class, int.class, int.class, int.class)
                .newInstance(x, r.getY(), r.getWidth(), r.getHeight());
        update.invoke(button, area);
    }

    /** Left edge and top of this addon's own button: after JEI's last one in the row. */
    public static int configX() {
        Minecraft mc = Minecraft.getInstance();
        List<Rect2i> real = actual(mc.getWindow()
            .getGuiScaledHeight());
        if (!real.isEmpty()) {
            Rect2i last = real.get(real.size() - 1);
            return last.getX() + last.getWidth() + GAP;
        }
        return MARGIN + 2 * (SIZE + GAP);
    }

    /** Where the corner (the left edge of JEI's first button when nothing is reserved there) is. */
    public static int cornerX() {
        return MARGIN;
    }

    /** The right edge of JEI's last button (the fixed layout when they cannot be read). */
    public static int lastRight() {
        return configX() - GAP;
    }

    public static int configY(int screenHeight) {
        List<Rect2i> real = actual(screenHeight);
        return real.isEmpty() ? screenHeight - MARGIN - SIZE : real.get(0)
            .getY();
    }

    public static int size() {
        return SIZE;
    }

    /** Is the point over any of the buttons (with a little slack)? */
    public static boolean overButtonRow(double mx, double my, int screenHeight) {
        List<Rect2i> real = actual(screenHeight);
        if (!real.isEmpty()) {
            Rect2i last = real.get(real.size() - 1);
            int x = Math.min(real.get(0).getX(), MARGIN) - 2;
            int right = configX() + 4 * (SIZE + GAP);
            return inside(mx, my, x, last.getY() - 2, Math.max(right, last.getX() + last.getWidth()) - x, SIZE + 4);
        }
        // #44: the same corner with EMI's buttons: EMI's widgets already ate their own clicks, so the
        // fixed row rect must not stand the panel aside over it
        if (!EmiCompat.buttonAreas().isEmpty()) return false;
        return inside(mx, my, MARGIN - 2, screenHeight - MARGIN - SIZE - 2, SIZE * 4 + GAP * 3 + 4, SIZE + 4);
    }

    /** Over one of JEI's drawn buttons itself, not the gaps or the room the row keeps beside them. */
    public static boolean overRealButton(double mx, double my, int screenHeight) {
        for (Rect2i r : actual(screenHeight))
            if (inside(mx, my, r.getX(), r.getY(), r.getWidth(), r.getHeight())) return true;
        return false;
    }

    private static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static Method configsGetter;

    /** JEI's client config: Internal.getClientConfigs() (getJeiClientConfigs() on JEI 15.59), then getClientConfig(). */
    static Object clientConfig() throws ReflectiveOperationException {
        if (configsGetter == null) {
            Class<?> internal = Class.forName("mezz.jei.common.Internal");
            configsGetter = JeiAreas.method(internal, "getClientConfigs");
            if (configsGetter == null) configsGetter = JeiAreas.method(internal, "getJeiClientConfigs");
            if (configsGetter == null) throw new NoSuchMethodException("mezz.jei.common.Internal.getClientConfigs / getJeiClientConfigs()");
        }
        return JeiAreas.invoke(configsGetter.invoke(null), "getClientConfig");
    }

    /** A config value: a plain boolean on JEI 15.59, else a value holder read with get(). */
    private static Object configValue(Object config, String... names) throws ReflectiveOperationException {
        Object value = JeiAreas.invoke(config, names);
        return value instanceof Boolean || value == null ? value : JeiAreas.invoke(value, "get");
    }

    /** JEI's "Bookmark Output as Recipe" (config: bookmarks); null when this JEI version has no such option or it is unreadable. */
    public static Boolean bookmarkOutputAsRecipe() {
        try {
            Object value = configValue(clientConfig(), "isBookmarkOutputAsRecipeEnabled", "bookmarkOutputAsRecipe");
            return value instanceof Boolean b ? b : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
    }

    /** Is JEI's search bar set to "Bottom Center" (config: search / centerSearch)? False when unreadable. */
    public static boolean searchCentered() {
        try {
            Object value = configValue(clientConfig(), "searchBarPosition", "isCenterSearchBarEnabled");
            return Boolean.TRUE.equals(value) || "CENTERED".equals(String.valueOf(value));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return false;
        }
    }

    /**
     * How much of the bottom of the left side JEI's lookup history list needs (0 when it is off, on the other side, or
     * unreadable). Includes the button row below it.
     */
    public static int historyBand() {
        if (failed || noHistory || Calculator.runtime == null) return 0;
        try {
            Object overlay = Calculator.runtime.getBookmarkOverlay();
            if (historyOverlayField == null) {
                try {
                    historyOverlayField = JeiAreas.field(overlay.getClass(), "lookupHistoryOverlay");
                } catch (NoSuchFieldException e) {
                    noHistory = true; // JEI before 15.59 on 1.20.1 has no lookup history: nothing to make room for
                    return 0;
                }
            }
            if (!Boolean.TRUE.equals(configValue(clientConfig(), "lookupHistoryEnabled", "isLookupHistoryEnabled"))) return 0;
            Object history = historyOverlayField.get(overlay);
            if (!Boolean.TRUE.equals(JeiAreas.invoke(history, "isDisplayedOnThisSide", "isOnSide"))) return 0;
            int height = ((Number) JeiAreas.invoke(history, "getDisplayHeight")).intValue();
            return height + MARGIN + SIZE + 2;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            failed = true;
            if (JeiAreas.emiActive()) NeiAddon.LOGGER.debug("JEI's lookup history is not there (EMI is the active recipe viewer)", e);
            else NeiAddon.LOGGER.warn("Could not read JEI's lookup history state; the history list gets no reserved room", e);
            return 0;
        }
    }
}
