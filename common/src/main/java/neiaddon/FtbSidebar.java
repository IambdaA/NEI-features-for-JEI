package neiaddon;

import com.google.gson.JsonObject;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import neiaddon.event.EventPriority;
import neiaddon.event.ScreenEvent;
import neiaddon.event.SubscribeEvent;
import neiaddon.platform.ClientPlatform;

/**
 * FTB Library's sidebar buttons (quests, teams, chunk map, claims, and a few cheat buttons) sit in the top left corner of
 * the inventory screen, where this addon's own buttons and the bookmark panel are. Two things happen here, both reached by
 * reflection so FTB stays optional and a changed FTB only turns this off with one log line:
 * <ul>
 * <li>the buttons FTB marks {@code hide_with_nei} (its own time, weather and game mode cheat buttons) are hidden while the
 * addon's cheat buttons are on, since those do the same;</li>
 * <li>the rest of the block is drawn left of the inventory window instead. The bookmark panel is never made narrower for it:
 * its grid just leaves out the slots under the buttons, as NEI's item list does. When another mod's button or panel is in the
 * way, the buttons stay in FTB's corner.</li>
 * </ul>
 * FTB Library has two sidebar layouts. With the 1.20.1 one the widget is taken off the screen and drawn and clicked from
 * here, shifted; with 2101 (1.21.1) it stays on the screen and {@link FtbGrid} lays it out at the new place.
 */
public final class FtbSidebar {

    private static final String PACKAGE = "dev.ftb.mods.ftblibrary.sidebar.";
    private static final int GAP = 2;

    private static boolean failed;
    private static boolean resolved;
    private static Class<?> groupButton;
    private static Field lastDrawn;
    private static Object manager;
    private static Method getGroups, getButtons, getJson, addCondition;
    private static final Set<Object> absorbed = Collections.newSetFromMap(new IdentityHashMap<>());
    private static int tick;
    private static int dx, dy;
    private static boolean moved;
    private static AbstractWidget widget;
    private static Screen claimed;
    private static String why = "not run";
    private static Method isVisible, getId;
    private static java.lang.reflect.Constructor<?> groupCtor;
    private static boolean shaped;
    /** FTB Library 2101's layout, see {@link FtbGrid}; {@link #corner} is where FTB itself had the block. */
    private static boolean grid;
    private static Rect2i corner;
    /** FTB's own spacing between buttons in its grid. */
    private static final int CELL = 17;

    /** For the in-game checks: why the buttons are where they are. */
    public static String status() {
        return why;
    }

    private FtbSidebar() {}

    static void clearScreenCache() {
        widget = null;
        claimed = null;
        moved = false;
        dx = 0;
        dy = 0;
    }

    private static void fail(String what, Throwable e) {
        failed = true;
        NeiAddon.LOGGER.warn("FTB sidebar tweaks turned off, FTB Library differs from what they expect ({})", what, e);
    }

    private static boolean resolve() {
        if (failed) return false;
        if (resolved) return true;
        try {
            groupButton = Class.forName(PACKAGE + "SidebarGroupGuiButton");
        } catch (ClassNotFoundException e) {
            failed = true; // FTB Library is not there (or is a version without this class): nothing to do, nothing to report
            return false;
        }
        try {
            lastDrawn = groupButton.getField("lastDrawnArea");
            Class<?> m = Class.forName(PACKAGE + "SidebarButtonManager");
            manager = m.getField("INSTANCE")
                .get(null);
            getGroups = m.getMethod("getGroups");
            Class<?> group = Class.forName(PACKAGE + "SidebarButtonGroup");
            getButtons = group.getMethod("getButtons");
            Class<?> button = Class.forName(PACKAGE + "SidebarButton");
            getJson = button.getMethod("getJson");
            addCondition = button.getMethod("addVisibilityCondition", BooleanSupplier.class);
            isVisible = button.getMethod("isActuallyVisible");
            getId = group.getMethod("getId");
            // the class itself, not its name: on Fabric the game's classes have other names at run time
            groupCtor = group.getConstructor(net.minecraft.resources.ResourceLocation.class, int.class);
            resolved = true;
            return true;
        } catch (ReflectiveOperationException e) {
            try {
                FtbGrid.resolve(groupButton);
                grid = true;
                resolved = true;
                return true;
            } catch (ReflectiveOperationException other) {
                e = other;
            } catch (RuntimeException | LinkageError other) {
                fail("lookup", other);
                return false;
            }
            // a sidebar layout the tweaks don't know: FTB's buttons stay where FTB puts them. A warning, so the checks see it
            failed = true;
            NeiAddon.LOGGER.warn("FTB sidebar tweaks are not used with this FTB Library version ({})", e.toString());
            return false;
        } catch (RuntimeException | LinkageError e) {
            fail("lookup", e);
            return false;
        }
    }

    /** Hides FTB's cheat buttons while the addon's own are on (see the class comment); runs a few times a second. */
    @SubscribeEvent
    static void onTick(neiaddon.event.ClientTickEvent.Post event) {
        if (!NeiAddon.clientReady || ++tick % 20 != 0 || !resolve()) return;
        try {
            if (grid) {
                FtbGrid.hideCheats(absorbed, () -> !(AddonConfig.FTB_ABSORB.get() && AddonConfig.CHEAT_MODE.get() != 0));
                return;
            }
            for (Object group : (List<?>) getGroups.invoke(manager)) {
                for (Object button : (List<?>) getButtons.invoke(group)) {
                    if (absorbed.contains(button)) continue;
                    absorbed.add(button);
                    JsonObject json = (JsonObject) getJson.invoke(button);
                    if (json != null && json.has("hide_with_nei") && json.get("hide_with_nei")
                        .getAsBoolean()) {
                        addCondition.invoke(button, (BooleanSupplier) () -> !(AddonConfig.FTB_ABSORB.get() && AddonConfig.CHEAT_MODE.get() != 0));
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fail("cheat buttons", e);
        }
    }

    private static AbstractWidget find(Screen s) {
        for (GuiEventListener c : s.children()) {
            if (groupButton.isInstance(c)) return (AbstractWidget) c;
        }
        return null;
    }

    /**
     * Takes FTB's block over for this screen: its widget draws itself whatever {@code visible} says, so it is taken out of the
     * screen's own lists (found by type, so no obfuscated field name is needed) and drawn and clicked from here, shifted.
     */
    @SuppressWarnings("unchecked")
    private static boolean claim(Screen s, AbstractWidget w) {
        try {
            boolean removed = false;
            for (Class<?> c = s.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (!List.class.isAssignableFrom(f.getType()) || java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                    f.setAccessible(true);
                    Object v = f.get(s);
                    if (v instanceof List<?> list && list.contains(w)) {
                        ((List<Object>) list).remove(w);
                        removed = true;
                    }
                }
            }
            if (!removed) return false;
            widget = w;
            claimed = s;
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            fail("claiming the widget", e);
            return false;
        }
    }

    /** FTB's block as it was drawn last (in FTB's own corner coordinates), or null. */
    private static Rect2i drawn() {
        try {
            return (Rect2i) lastDrawn.get(null);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /** FTB's sidebar area when it is still sitting in the top-left corner, or null. */
    static Rect2i topLeftArea() {
        if (failed || !resolved || moved) return null;
        return drawn();
    }

    /** The visible buttons of FTB's groups, in drawing order, and how many groups (rows) and buttons per group (columns) FTB draws. */
    private static List<Object> visibleButtons(int[] colsRows) throws ReflectiveOperationException {
        List<Object> out = new java.util.ArrayList<>();
        int cols = 0, rows = 0;
        for (Object group : (List<?>) getGroups.invoke(manager)) {
            int n = 0;
            for (Object button : (List<?>) getButtons.invoke(group)) {
                if (Boolean.TRUE.equals(isVisible.invoke(button))) {
                    out.add(button);
                    n++;
                }
            }
            if (n > 0) rows++;
            cols = Math.max(cols, n);
        }
        colsRows[0] = cols;
        colsRows[1] = rows;
        return out;
    }

    /**
     * What the block measures once its buttons are put in two columns (as many rows as needed): FTB draws one row per button
     * group, which makes a wide, low block; left of the inventory a narrow, tall one fits better. Worked out from the area
     * FTB drew, whatever shape that has now.
     */
    private static Rect2i twoColumns(Rect2i area) {
        if (area == null) return null;
        try {
            int[] cr = new int[2];
            int n = visibleButtons(cr).size();
            if (n < 3) return area;
            int cols = shaped ? 2 : cr[0];
            int rows = shaped ? (n + 1) / 2 : cr[1];
            return new Rect2i(area.getX(), area.getY(), area.getWidth() - (cols - 2) * CELL, area.getHeight() + ((n + 1) / 2 - rows) * CELL);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return area;
        }
    }

    /**
     * Draws the widget with FTB's groups swapped for ones that hold two buttons each (FTB rebuilds its grid from the groups
     * on every draw, so this is the only place to change it); the real groups are put back right after.
     */
    @SuppressWarnings("unchecked")
    private static void renderTwoColumns(GuiGraphics g, int mx, int my) throws ReflectiveOperationException {
        List<Object> groups = (List<Object>) getGroups.invoke(manager);
        int[] cr = new int[2];
        List<Object> visible = visibleButtons(cr);
        if (visible.size() < 3) {
            shaped = false;
            widget.render(g, mx, my, 0f);
            return;
        }
        List<Object> original = new java.util.ArrayList<>(groups);
        List<Object> regrouped = new java.util.ArrayList<>();
        Object first = original.get(0);
        for (int i = 0; i < visible.size(); i += 2) {
            Object group = groupCtor.newInstance(getId.invoke(first), i / 2);
            List<Object> list = (List<Object>) getButtons.invoke(group);
            list.add(visible.get(i));
            if (i + 1 < visible.size()) list.add(visible.get(i + 1));
            regrouped.add(group);
        }
        groups.clear();
        groups.addAll(regrouped);
        try {
            shaped = true;
            widget.render(g, mx, my, 0f);
        } finally {
            groups.clear();
            groups.addAll(original);
        }
    }

    /** Where the block goes now, or null to leave it in FTB's corner. Sets {@link #dx} and {@link #dy}. */
    private static boolean target(Screen s, Rect2i area) {
        if (!(s instanceof AbstractContainerScreen<?> c) || area == null || area.getWidth() <= 0 || area.getHeight() <= 0) {
            why = "no area";
            return false;
        }
        int[] b = ClientPlatform.get()
            .containerBounds(c);
        int x = b[0] - GAP - area.getWidth();
        int y = b[1];
        // the bookmark panel keeps its width: its grid leaves out the slots under the buttons (BookmarkPanel.blocked)
        if (x < 0 || y + area.getHeight() > s.height) {
            why = "no room x=" + x + " y=" + y;
            return false;
        }
        // never on another mod's buttons or panels there (Curios, Trinkets, Apothic Attributes, ...): then the buttons stay in the corner
        Rect2i spot = new Rect2i(x, y, area.getWidth(), area.getHeight());
        for (Rect2i r : ScreenAreas.widgets(s)) {
            if (!own(r, area, spot) && overlaps(r, spot)) {
                why = "widget in the way " + r.getX() + "," + r.getY() + " " + r.getWidth() + "x" + r.getHeight();
                return false;
            }
        }
        for (Rect2i r : JeiAreas.exclusions(s)) {
            if (r.getWidth() <= s.width / 2 && r.getHeight() <= s.height * 3 / 4 && !own(r, area, spot) && overlaps(r, spot)) {
                why = "jei area in the way " + r.getX() + "," + r.getY() + " " + r.getWidth() + "x" + r.getHeight();
                return false;
            }
        }
        dx = x - area.getX();
        dy = y - area.getY();
        why = "moved by " + dx + "," + dy;
        return true;
    }

    /** Is this rectangle FTB's own block, which is not in its own way? */
    private static boolean own(Rect2i r, Rect2i area, Rect2i spot) {
        // the widget is on the screen and in JEI's areas, at FTB's corner or (cached, or a button more or less) at the spot
        if (grid) return (corner != null && sameAs(r, corner)) || (drawn() != null && sameAs(r, drawn()))
            || (r.getX() == spot.getX() && r.getY() == spot.getY() && r.getWidth() == spot.getWidth());
        return sameAs(r, area);
    }

    private static boolean sameAs(Rect2i a, Rect2i b) {
        return a.getX() == b.getX() && a.getY() == b.getY() && a.getWidth() == b.getWidth() && a.getHeight() == b.getHeight();
    }

    private static boolean overlaps(Rect2i a, Rect2i b) {
        return a.getX() < b.getX() + b.getWidth() && b.getX() < a.getX() + a.getWidth()
            && a.getY() < b.getY() + b.getHeight() && b.getY() < a.getY() + a.getHeight();
    }

    /** The block's rectangle on screen while it is moved, else null. */
    public static Rect2i movedRect() {
        Rect2i a = moved ? drawn() : null;
        return a == null ? null : new Rect2i(a.getX() + dx, a.getY() + dy, a.getWidth(), a.getHeight());
    }

    /** Is this area FTB's own block, which the panel does not give way to (its slots under it stay empty instead)? */
    static boolean leftBehind(Rect2i r) {
        if (!moved) return false;
        // FTB's corner can still be in JEI's cached areas for a moment after the block has moved
        if (grid && corner != null && sameAs(r, corner)) return true;
        Rect2i a = drawn();
        return a != null && a.getX() == r.getX() && a.getY() == r.getY() && a.getWidth() == r.getWidth() && a.getHeight() == r.getHeight();
    }

    /** FTB Library 2101: the widget is laid out where it goes before the screen is drawn, and then works as FTB made it. */
    @SubscribeEvent
    static void onBeforeRender(ScreenEvent.Render.Pre event) {
        Screen s = event.getScreen();
        if (s == null || !NeiAddon.clientReady || !resolve() || !grid) return;
        AbstractWidget w = find(s);
        boolean placed = moved && w == widget;
        widget = w;
        moved = false;
        dx = 0;
        dy = 0;
        if (w == null) return;
        try {
            // right-click opens FTB's editor, which has put its own layout back
            if (FtbGrid.editing(w)) {
                why = "editing";
                return;
            }
            if (!placed) corner = new Rect2i(w.getX(), w.getY(), w.getWidth(), w.getHeight());
            List<Object> buttons = FtbGrid.visible();
            if (AddonConfig.FTB_MOVE.get() && !buttons.isEmpty() && target(s, FtbGrid.size(0, 0, buttons.size()))) {
                FtbGrid.place(w, buttons, FtbGrid.size(dx, dy, buttons.size()));
                why = "moved to " + dx + "," + dy;
                dx = 0;
                dy = 0;
                moved = true;
            } else if (placed) {
                FtbGrid.restore(w);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fail("layout", e);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    static void onForeground(ScreenEvent.Render.Post event) {
        Screen s = event.getScreen();
        if (s == null || !NeiAddon.clientReady || !resolve()) return;
        if (grid) return;
        if (claimed != s) {
            claimed = null;
            widget = null;
            moved = false;
            AbstractWidget w = find(s);
            if (w == null || !AddonConfig.FTB_MOVE.get() || !target(s, twoColumns(drawn())) || !claim(s, w)) return;
        }
        // the screen was set up again (a window resize): FTB added a new widget, take that one too
        AbstractWidget fresh = find(s);
        if (fresh != null && fresh != widget) claim(s, fresh);
        moved = AddonConfig.FTB_MOVE.get() && target(s, twoColumns(drawn()));
        if (!moved) {
            dx = 0;
            dy = 0;
        }
        try {
            GuiGraphics g = event.getGuiGraphics();
            Pose.front(g);
            Pose pose = Pose.of(g);
            pose.pushMatrix();
            pose.identity();
            pose.translateZ(100f);
            pose.translate(dx, dy);
            try {
                if (moved) renderTwoColumns(g, event.getMouseX() - dx, event.getMouseY() - dy);
                else {
                    shaped = false;
                    widget.render(g, event.getMouseX() - dx, event.getMouseY() - dy, 0f);
                }
            } finally {
                pose.popMatrix();
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fail("drawing", e);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        Screen s = event.getScreen();
        if (s == null || claimed != s || widget == null) return;
        Rect2i a = drawn();
        double mx = event.getMouseX();
        double my = event.getMouseY();
        if (a == null || mx < a.getX() + dx || my < a.getY() + dy || mx >= a.getX() + a.getWidth() + dx || my >= a.getY() + a.getHeight() + dy) return;
        widget.mouseClicked(mx - dx, my - dy, event.getButton());
        event.setCanceled(true);
    }
}
