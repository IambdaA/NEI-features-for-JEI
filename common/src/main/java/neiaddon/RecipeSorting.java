package neiaddon;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Spliterator;
import neiaddon.chain.RecipeOrder;
import neiaddon.event.EventPriority;
import neiaddon.event.ScreenEvent;
import neiaddon.event.SubscribeEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

/**
 * NEI's "favorite recipes first" button: a heart with an up arrow in the tab of JEI's own sort buttons, left of the recipe
 * window, above JEI's two. It puts the recipes that are a favorite (the heart, see {@link RecipeHearts}) at the top of the
 * shown category. Recipes that tie keep the order JEI gave them, so JEI's sort buttons (bookmarked first, craftable first;
 * the second one is NEI's other sorter) still work inside each group.
 *
 * <p>
 * JEI keeps the list of one category in a field of its recipe logic (an {@code IRecipeLayoutList}, rebuilt on every change
 * of category, lookup or sort setting). The field is replaced by a wrapper whose {@code subList} maps positions through the
 * order from {@link RecipeOrder}, and the wrapper is put back whenever JEI built a new list. Only the first
 * {@link #HEAD} recipes of a category are sorted, because reading a recipe's state needs its layout and JEI builds those
 * lazily. The button gets its place from JEI itself (see {@link Roomier}). When JEI's recipe screen is not shaped like
 * this, the button is not shown and one warning goes to the log.
 *
 * <p>
 * Ported from GTNH NotEnoughItems' recipe options (LGPL-3.0-or-later).
 */
public final class RecipeSorting {

    private static final String RECIPES_GUI = "mezz.jei.gui.recipes.RecipesGui";
    private static final int HEAD = 200;
    private static final int B = 16;

    private static boolean failed;
    private static boolean warnedRead;
    /** What the last sort did: the shown order, for the in-game checks (and the log at debug level). */
    static String lastSort = "";
    /** Whether the wrapper is over JEI's list right now, and whether JEI's tab has the button's place (for the in-game checks). */
    static boolean wrapped, seated;
    private static Field logicField;
    private static Field listField;
    private static Method updateLayout;

    private RecipeSorting() {}

    private static boolean visible(Screen s) {
        return s != null && !failed && Calculator.runtime != null && s.getClass()
            .getName()
            .equals(RECIPES_GUI);
    }

    private static void fail(String what, Throwable e) {
        failed = true;
        NeiAddon.LOGGER.warn("Favorite recipes first turned off, JEI's recipe screen differs from what it expects ({})", what, e);
    }

    // ---------------------------------------------------------------- JEI internals (reflection)

    private static boolean hasMethod(Class<?> type, String name) {
        for (Method m : type.getMethods()) {
            if (m.getName()
                .equals(name)) return true;
        }
        return false;
    }

    /** The field of {@code from} (or a superclass) whose type matches, found by what the type can do, not by JEI's name. */
    private static Field fieldWith(Class<?> from, String... methods) {
        for (Class<?> c = from; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                Class<?> t = f.getType();
                if (t.isPrimitive()) continue;
                boolean all = true;
                for (String m : methods) all &= hasMethod(t, m);
                if (all) {
                    f.setAccessible(true);
                    return f;
                }
            }
        }
        return null;
    }

    private static Object logicOf(Screen s) throws ReflectiveOperationException {
        if (logicField == null) logicField = fieldWith(s.getClass(), "getSelectedRecipeCategory");
        if (logicField == null) throw new NoSuchFieldException("recipe logic");
        return logicField.get(s);
    }

    /** The logic's list of the shown category's layouts: the one field whose type is an interface with these four methods. */
    private static Field listFieldOf(Object logic) throws NoSuchFieldException {
        if (listField == null) {
            for (Class<?> c = logic.getClass(); c != null && c != Object.class && listField == null; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    Class<?> t = f.getType();
                    if (t.isInterface() && hasMethod(t, "size") && hasMethod(t, "subList") && hasMethod(t, "findFirst") && hasMethod(t, "tick")) {
                        f.setAccessible(true);
                        listField = f;
                        break;
                    }
                }
            }
            if (listField == null) throw new NoSuchFieldException("recipe layout list");
        }
        return listField;
    }

    private static boolean isOurs(Object list) {
        return list != null && Proxy.isProxyClass(list.getClass()) && Proxy.getInvocationHandler(list) instanceof Sorted;
    }

    // ---------------------------------------------------------------- the wrapper

    private static final class Sorted implements InvocationHandler {

        final Object inner;
        private int[] order;
        private List<Object> head = List.of();
        private boolean broken;

        Sorted(Object inner) {
            this.inner = inner;
        }

        @Override
        public Object invoke(Object proxy, Method m, Object[] args) throws Throwable {
            try {
                switch (m.getName()) {
                    case "hashCode":
                        return System.identityHashCode(proxy);
                    case "equals":
                        return proxy == args[0];
                    case "toString":
                        return "NEI sorted " + inner;
                    case "subList":
                        if (!broken && args != null && args.length >= 2 && args[0] instanceof Integer from && args[1] instanceof Integer to) {
                            return sorted(m, from, to, args);
                        }
                    default:
                        break;
                }
                return m.invoke(inner, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        }

        private Object sorted(Method subList, int from, int to, Object[] args) throws ReflectiveOperationException {
            if (order == null) read(subList, args);
            if (broken || order.length == 0) return subList.invoke(inner, args);
            int size = sizeOf(subList);
            int[] source = RecipeOrder.slice(order, from, to, size);
            List<Object> out = new ArrayList<>(source.length);
            int rest = -1;
            for (int i = 0; i < source.length; i++) {
                int shown = Math.max(from, 0) + i;
                if (shown < order.length) {
                    out.add(head.get(source[i]));
                } else {
                    rest = shown;
                    break;
                }
            }
            if (rest >= 0) out.addAll((List<?>) subList.invoke(inner, range(args, rest, to)));
            return out;
        }

        /** Builds the order once: reads which of the first recipes are favorites (this makes JEI build those layouts). */
        private int sizeOf(Method subList) throws ReflectiveOperationException {
            return ((Number) subList.getDeclaringClass()
                .getMethod("size")
                .invoke(inner)).intValue();
        }

        /** The arguments of a subList call (JEI 15.x also passes the menu) with another range. */
        private static Object[] range(Object[] args, int from, int to) {
            Object[] out = args.clone();
            out[0] = from;
            out[1] = to;
            return out;
        }

        private void read(Method subList, Object[] args) {
            order = new int[0];
            try {
                int size = sizeOf(subList);
                if (size < 2 || Favorites.itemIds().isEmpty()) return;
                List<?> layouts = new ArrayList<>((List<?>) subList.invoke(inner, range(args, 0, Math.min(size, HEAD))));
                int n = layouts.size();
                List<String> ids = new ArrayList<>();
                boolean[] favorite = new boolean[n];
                for (int i = 0; i < n; i++) favorite[i] = isFavorite(layouts.get(i), ids);
                lastSort = "";
                int[] sorted = RecipeOrder.favoritesFirst(favorite);
                boolean moved = false;
                for (int i = 0; i < n && !moved; i++) moved = sorted[i] != i;
                List<String> shown = new ArrayList<>(n);
                for (int i : sorted) shown.add(i < ids.size() ? ids.get(i) : "?");
                lastSort = java.util.Arrays.toString(sorted) + " " + shown;
                if (!moved) return;
                head = new ArrayList<>(layouts);
                order = sorted;
                NeiAddon.LOGGER.debug("Recipes sorted: {}", lastSort);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                broken = true;
                order = new int[0];
                NeiAddon.LOGGER.warn("Could not sort the recipes (favorites first); JEI's order is kept", e);
            }
        }
    }

    /** Whether a recipe layout (JEI's layout with buttons) is the favorite recipe of one of its results. */
    private static boolean isFavorite(Object layoutWithButtons, List<String> ids) {
        try {
            // JEI 15.20 and 19.25 keep the layout in a record, which names the getter recipeLayout
            var layout = (mezz.jei.api.gui.IRecipeLayoutDrawable<?>) JeiAreas.invoke(layoutWithButtons, "getRecipeLayout", "recipeLayout");
            RecipeShape shape = RecipeShape.read(layout);
            ids.add(shape.id);
            if (RecipeShape.infoOnly(shape.id)) return false;
            for (RecipeShape.Slot result : shape.resultSlots()) {
                if (Favorites.sameRecipe(shape.id, Favorites.recipeFor(result.chosen()
                    .id()))) return true;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (!warnedRead) {
                warnedRead = true;
                NeiAddon.LOGGER.warn("Could not read a recipe's favorite state; that recipe is not sorted up", e);
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- keeping the wrapper in place

    /** Called before JEI draws the screen: puts the wrapper over JEI's current list, or takes it off when the sort is off. */
    @SubscribeEvent
    static void onRenderStart(ScreenEvent.Render.Pre event) {
        Screen s = event.getScreen();
        if (s == null || !s.getClass()
            .getName()
            .equals(RECIPES_GUI)) return;
        if (failed) {
            // no button any more: JEI's tab goes back to its own two
            try {
                seat(s, false);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                // the failure is already in the log
            }
            return;
        }
        try {
            if (visible(s)) seat(s, true);
            Object logic = logicOf(s);
            Field f = listFieldOf(logic);
            Object cur = f.get(logic);
            if (cur == null) return;
            wrapped = isOurs(cur);
            boolean want = visible(s) && AddonConfig.RECIPE_SORT_FAVORITES.get();
            if (isOurs(cur) == want) return;
            f.set(logic, want ? Proxy.newProxyInstance(f.getType()
                .getClassLoader(), new Class<?>[] { f.getType() }, new Sorted(cur)) : ((Sorted) Proxy.getInvocationHandler(cur)).inner);
            wrapped = want;
            refresh(s);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fail("list", e);
        }
    }

    /** Makes JEI read its list again (it keeps the layouts it showed until its next layout update). */
    private static void refresh(Screen s) throws ReflectiveOperationException {
        if (updateLayout == null) {
            for (Class<?> c = s.getClass(); c != null && updateLayout == null; c = c.getSuperclass()) {
                try {
                    updateLayout = c.getDeclaredMethod("updateLayout");
                    updateLayout.setAccessible(true);
                } catch (NoSuchMethodException ignored) {}
            }
            if (updateLayout == null) throw new NoSuchMethodException("updateLayout");
        }
        updateLayout.invoke(s);
    }

    // ---------------------------------------------------------------- the button

    /**
     * JEI's list of sort buttons with one empty place in front. JEI sizes its tab from {@code size()} and lays the buttons
     * out with {@code get(i)}, the later place winning, so the tab grows by one button and JEI's two stay at the bottom; it
     * draws, ticks and clicks them by iterating, which gives each one once. JEI then draws the tab around our button and
     * keeps its catalyst column and other mods' panels clear of it.
     */
    private static final class Roomier extends AbstractList<Object> {

        private final List<Object> own;

        Roomier(List<Object> own) {
            this.own = own;
        }

        @Override
        public int size() {
            return own.size() + 1;
        }

        @Override
        public Object get(int i) {
            return own.get(Math.max(i - 1, 0));
        }

        @Override
        public Iterator<Object> iterator() {
            return own.iterator();
        }

        @Override
        public Spliterator<Object> spliterator() {
            return own.spliterator();
        }
    }

    /** NEI's heart sprite (sort_favorites.png), 32x32 in the gray of JEI's icons, drawn at half size on a 16x16 button. */
    private static final Identifier FAVORITES = Identifier.fromNamespaceAndPath(NeiAddon.MODID, "textures/sort_favorites.png");

    /** Where the button was drawn last (for the in-game checks). */
    static int favX, favY;

    /** Gives JEI's tab its extra place, or takes it back when the button cannot be shown, and returns the tab. */
    private static Object seat(Screen s, boolean want) throws ReflectiveOperationException {
        Field f = JeiAreas.cachedField(s.getClass(), "optionButtons");
        if (f == null) throw new NoSuchFieldException("optionButtons");
        Object tab = f.get(s);
        Field list = JeiAreas.cachedField(tab.getClass(), "buttons");
        if (list == null) throw new NoSuchFieldException("buttons");
        @SuppressWarnings("unchecked")
        List<Object> buttons = (List<Object>) list.get(tab);
        if (buttons instanceof Roomier != want) {
            list.set(tab, want ? new Roomier(buttons) : ((Roomier) buttons).own);
            refresh(s);
        }
        seated = want;
        return tab;
    }

    /** Where the button goes: the top place of JEI's tab. Null when it has none. */
    private static Rect2i place(Screen s) {
        try {
            Object tab = seat(s, true);
            Rect2i a = JeiAreas.rect(JeiAreas.invoke(tab, "getArea"));
            // JEI's buttons sit 6 pixels inside the tab's left and top edges
            return new Rect2i(a.getX() + 6, a.getY() + 6, B, B);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fail("button", e);
            return null;
        }
    }

    private static boolean inside(double mx, double my, int x, int y) {
        return mx >= x && mx < x + B && my >= y && my < y + B;
    }

    private static void icon(GuiGraphicsExtractor g, Identifier texture, int x, int y) {
        Pose pose = Pose.of(g);
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(0.5f, 0.5f);
        g.blit(RenderPipelines.GUI_TEXTURED, texture, 0, 0, 0f, 0f, 32, 32, 32, 32);
        pose.popMatrix();
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    static void onForeground(ScreenEvent.Render.Foreground event) {
        Screen s = event.getScreen();
        if (!visible(s)) return;
        Rect2i r = place(s);
        if (r == null) return;
        favX = r.getX();
        favY = r.getY();
        GuiGraphicsExtractor g = event.getGuiGraphics();
        Font font = Minecraft.getInstance().font;
        int mx = event.getMouseX();
        int my = event.getMouseY();
        boolean on = AddonConfig.RECIPE_SORT_FAVORITES.get();
        boolean over = inside(mx, my, favX, favY);
        Pose.front(g);
        Pose pose = Pose.of(g);
        pose.pushMatrix();
        pose.identity();
        try {
            // JEI's own button, pressed while the sort is on like JEI's two below it
            if (!JeiButtonLook.draw(g, favX, favY, B, on, over)) NeiSettings.button(g, font, favX, favY, B, B, "", over ? 2 : 1);
            icon(g, FAVORITES, favX, favY);
            if (over) {
                List<FormattedCharSequence> tip = List.of(Component.literal(Lang.get(on ? "neiaddon.recipesort.favorites.enabled" : "neiaddon.recipesort.favorites.disabled"))
                    .getVisualOrderText());
                g.setTooltipForNextFrame(font, tip, mx, my);
            }
        } finally {
            pose.popMatrix();
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        Screen s = event.getScreen();
        if (!visible(s)) return;
        Rect2i r = place(s);
        if (r == null) return;
        if (!inside(event.getMouseX(), event.getMouseY(), r.getX(), r.getY())) return;
        if (event.getButton() == 0) {
            AddonConfig.RECIPE_SORT_FAVORITES.set(!AddonConfig.RECIPE_SORT_FAVORITES.get());
            AddonConfig.RECIPE_SORT_FAVORITES.save();
        }
        event.setCanceled(true);
    }
}
