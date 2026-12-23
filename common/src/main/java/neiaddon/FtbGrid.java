package neiaddon;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.renderer.Rect2i;

/**
 * FTB Library 2101's sidebar (1.21.1). Its widget lays the buttons out in fields it fills when the screen is set up, and
 * draws, hovers and clicks from those, so {@link FtbSidebar} moves the block by writing two columns at the new place into
 * them before the screen is drawn. FTB's own {@code ensureGridAlignment} puts it back where FTB had it. Nothing here is
 * written to FTB's config: the user's button order is only read.
 */
final class FtbGrid {

    private static final int CELL = 17;

    private static Object manager;
    private static Method enabledButtons, allButtons, sidebarButton, gridLocation, gridX, gridY, id, addCondition, align;
    private static java.lang.reflect.Constructor<?> location;
    private static Field locations, xStart, yStart, columns, rows, fromRight, fromBottom, editMode, lastDrawn;

    private FtbGrid() {}

    /** Looks up FTB's members; throws when this FTB Library is not laid out this way either. */
    static void resolve(Class<?> widget) throws ReflectiveOperationException {
        String pkg = widget.getPackageName() + ".";
        Class<?> managerClass = Class.forName(pkg + "SidebarButtonManager");
        manager = managerClass.getField("INSTANCE")
            .get(null);
        enabledButtons = managerClass.getMethod("getEnabledButtonList", boolean.class);
        allButtons = managerClass.getMethod("getButtons");
        Class<?> button = Class.forName(pkg + "SidebarGuiButton");
        sidebarButton = button.getMethod("getSidebarButton");
        gridLocation = button.getMethod("getGridLocation");
        Class<?> spot = Class.forName(pkg + "GridLocation");
        location = spot.getConstructor(int.class, int.class);
        gridX = spot.getMethod("x");
        gridY = spot.getMethod("y");
        Class<?> registered = Class.forName(pkg + "RegisteredSidebarButton");
        id = registered.getMethod("getId");
        addCondition = registered.getMethod("addVisibilityCondition", BooleanSupplier.class);
        align = widget.getDeclaredMethod("ensureGridAlignment");
        align.setAccessible(true);
        locations = field(widget, "realLocationMap");
        xStart = field(widget, "xRenderStart");
        yStart = field(widget, "yRenderStart");
        columns = field(widget, "currentGirdWidth"); // FTB's spelling
        rows = field(widget, "currentGridHeight");
        fromRight = field(widget, "gridStartRight");
        fromBottom = field(widget, "gridStartBottom");
        editMode = field(widget, "isEditMode");
        lastDrawn = widget.getField("lastDrawnArea");
    }

    private static Field field(Class<?> c, String name) throws ReflectiveOperationException {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    /**
     * FTB's time, weather and game mode buttons get the condition that hides them while the addon's own are on. FTB makes new
     * button objects on every resource reload, so {@code seen} holds the ones already done.
     */
    static void hideCheats(java.util.Set<Object> seen, BooleanSupplier show) throws ReflectiveOperationException {
        for (Object button : (Iterable<?>) allButtons.invoke(manager)) {
            if (seen.add(button) && String.valueOf(id.invoke(button))
                .startsWith("ftblibrary:toggle/")) addCondition.invoke(button, show);
        }
    }

    /** True while the user rearranges the buttons, which only FTB's own layout works with. */
    static boolean editing(AbstractWidget w) throws ReflectiveOperationException {
        return editMode.getBoolean(w);
    }

    /** The buttons FTB would draw now, row by row in the user's order. */
    static List<Object> visible() throws ReflectiveOperationException {
        List<Object> out = new ArrayList<>((List<?>) enabledButtons.invoke(manager, false));
        Map<Object, int[]> at = new java.util.IdentityHashMap<>();
        for (Object button : out) {
            Object spot = gridLocation.invoke(button);
            at.put(button, new int[] { (Integer) gridY.invoke(spot), (Integer) gridX.invoke(spot) });
        }
        out.sort(Comparator.<Object>comparingInt(b -> at.get(b)[0])
            .thenComparingInt(b -> at.get(b)[1]));
        return out;
    }

    /** The size of the block for this many buttons: two columns, as many rows as needed. */
    static Rect2i size(int x, int y, int buttons) {
        int cols = Math.min(2, buttons);
        return new Rect2i(x, y, cols * CELL, (buttons + 1) / 2 * CELL);
    }

    /** Lays the widget out as two columns in {@code area}. */
    @SuppressWarnings("unchecked")
    static void place(AbstractWidget w, List<Object> buttons, Rect2i area) throws ReflectiveOperationException {
        Map<Object, Object> map = (Map<Object, Object>) locations.get(w);
        map.clear();
        for (int i = 0; i < buttons.size(); i++) map.put(buttons.get(i), location.newInstance(i % 2, i / 2));
        columns.setInt(w, Math.min(2, buttons.size()));
        rows.setInt(w, (buttons.size() + 1) / 2);
        fromRight.setBoolean(w, false);
        fromBottom.setBoolean(w, false);
        xStart.setInt(w, area.getX());
        yStart.setInt(w, area.getY());
        w.setX(area.getX());
        w.setY(area.getY());
        w.setWidth(area.getWidth());
        w.setHeight(area.getHeight());
        // what FTB gives JEI as its area
        lastDrawn.set(null, area);
    }

    /** FTB's own layout again. */
    static void restore(AbstractWidget w) throws ReflectiveOperationException {
        align.invoke(w);
    }
}
