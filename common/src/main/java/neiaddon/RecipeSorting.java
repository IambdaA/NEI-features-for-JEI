package neiaddon;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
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
 * NEI's recipe sort buttons: "favorite recipes first" and "craftable first", two buttons with NEI's sprites above JEI's own
 * sort buttons under the recipe window. Favorites first puts the recipes that are a favorite (the heart, see
 * {@link RecipeHearts}) at the top of the shown category. Craftable first puts the recipes JEI says can be filled in from the
 * inventory at the top, then the ones missing the fewest ingredients (JEI's own count). With both on, favorites rank first.
 * Recipes that tie keep the order JEI gave them, so JEI's own sort buttons still work inside each group.
 *
 * <p>
 * JEI keeps the list of one category in a field of its recipe logic (an {@code IRecipeLayoutList}, rebuilt on every change
 * of category, lookup or sort setting). The field is replaced by a wrapper whose {@code subList} maps positions through the
 * order from {@link RecipeOrder}, and the wrapper is put back whenever JEI built a new list. Only the first
 * {@link #HEAD} recipes of a category are sorted, because reading a recipe's state needs its layout and JEI builds those
 * lazily. When JEI's recipe screen is not shaped like this, the buttons are not shown and one warning goes to the log.
 *
 * <p>
 * Needs Settings > World > Experimental Features. Ported from GTNH NotEnoughItems' recipe options (LGPL-3.0-or-later).
 */
public final class RecipeSorting {

    private static final String RECIPES_GUI = "mezz.jei.gui.recipes.RecipesGui";
    private static final int HEAD = 200;
    private static final int B = 16;

    private static boolean failed;
    private static boolean warnedRead;
    /** What the last sort did: the shown order, for the in-game checks (and the log at debug level). */
    static String lastSort = "";
    /** Whether the wrapper is over JEI's list right now, and where the button was drawn last (for the in-game checks). */
    static boolean wrapped;
    static int buttonX, buttonY;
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
        final boolean favorites;
        final boolean craftable;
        private int[] order;
        private List<Object> head = List.of();
        private boolean broken;

        Sorted(Object inner, boolean favorites, boolean craftable) {
            this.inner = inner;
            this.favorites = favorites;
            this.craftable = craftable;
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
                if (size < 2) return;
                boolean useFavorites = favorites && !Favorites.itemIds().isEmpty();
                if (!useFavorites && !craftable) return;
                List<?> layouts = new ArrayList<>((List<?>) subList.invoke(inner, range(args, 0, Math.min(size, HEAD))));
                int n = layouts.size();
                List<String> ids = new ArrayList<>();
                boolean[] favorite = useFavorites ? new boolean[n] : null;
                int[] missing = craftable ? new int[n] : null;
                for (int i = 0; i < n; i++) {
                    if (favorite != null) favorite[i] = isFavorite(layouts.get(i), ids);
                    if (missing != null) missing[i] = missingOf(layouts.get(i));
                }
                lastSort = "";
                int[] sorted = RecipeOrder.sorted(favorite, missing, n);
                boolean moved = false;
                for (int i = 0; i < n && !moved; i++) moved = sorted[i] != i;
                lastSort = java.util.Arrays.toString(sorted) + " " + ids + (missing != null ? " missing=" + java.util.Arrays.toString(missing) : "");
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

    /**
     * How many ingredients of a recipe layout the player is missing (JEI's own count: 0 = can be filled in now), or -1 when
     * JEI cannot tell. JEI keeps this up to date for the layouts it shows; for the others it is refreshed first.
     */
    private static int missingOf(Object layoutWithButtons) {
        try {
            var player = Minecraft.getInstance().player;
            if (player == null) return -1;
            for (Method m : layoutWithButtons.getClass()
                .getMethods()) {
                if (m.getName()
                    .equals("updateTransferButton") && m.getParameterCount() == 2) {
                    m.setAccessible(true);
                    m.invoke(layoutWithButtons, player.containerMenu, player);
                    break;
                }
            }
            Method hint = JeiAreas.method(layoutWithButtons.getClass(), "getMissingCountHint");
            return hint == null ? -1 : ((Number) hint.invoke(layoutWithButtons)).intValue();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return -1;
        }
    }

    /** Whether a recipe layout (JEI's layout with buttons) is the favorite recipe of one of its results. */
    private static boolean isFavorite(Object layoutWithButtons, List<String> ids) {
        try {
            Method get = JeiAreas.method(layoutWithButtons.getClass(), "getRecipeLayout");
            if (get == null) return false;
            var layout = (mezz.jei.api.gui.IRecipeLayoutDrawable<?>) get.invoke(layoutWithButtons);
            RecipeShape shape = RecipeShape.read(layout);
            ids.add(shape.id);
            if (RecipeShape.infoOnly(shape.id)) return false;
            for (RecipeData.Part part : shape.toData(null).results) {
                if (Favorites.sameRecipe(shape.id, Favorites.recipeFor(part.itemId()))) return true;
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
        if (s == null || failed || !s.getClass()
            .getName()
            .equals(RECIPES_GUI)) return;
        try {
            Object logic = logicOf(s);
            Field f = listFieldOf(logic);
            Object cur = f.get(logic);
            if (cur == null) return;
            wrapped = isOurs(cur);
            boolean fav = visible(s) && AddonConfig.RECIPE_SORT_FAVORITES.get();
            boolean craft = visible(s) && AddonConfig.RECIPE_SORT_CRAFTABLE.get();
            boolean want = fav || craft;
            Object base = cur;
            if (isOurs(cur)) {
                Sorted now = (Sorted) Proxy.getInvocationHandler(cur);
                // a button was switched: build the wrapper again over JEI's own list
                if (now.favorites == fav && now.craftable == craft && want) return;
                base = now.inner;
                f.set(logic, base);
                wrapped = false;
            }
            if (want) {
                f.set(logic, Proxy.newProxyInstance(f.getType()
                    .getClassLoader(), new Class<?>[] { f.getType() }, new Sorted(base, fav, craft)));
                wrapped = true;
            }
            if (base != cur || want) refresh(s);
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

    // ---------------------------------------------------------------- the buttons

    private static final int GAP = 2;
    /** NEI's sprites (sort_favorites.png, sort_craftable.png): 32x32 white-on-clear, drawn at half size on a 16x16 button. */
    private static final Identifier FAVORITES = Identifier.fromNamespaceAndPath(NeiAddon.MODID, "textures/sort_favorites.png");
    private static final Identifier CRAFTABLE = Identifier.fromNamespaceAndPath(NeiAddon.MODID, "textures/sort_craftable.png");

    /** Where each button is drawn last (for the click and the in-game checks); craftable sits right above JEI's buttons. */
    static int favX, favY, craftX, craftY;

    /** The place of the lower button: above JEI's sort buttons (the screen's option buttons), or null when not found. */
    private static Rect2i place(Screen s) {
        try {
            Field f = JeiAreas.cachedField(s.getClass(), "optionButtons");
            if (f == null) return null;
            Object buttons = f.get(s);
            if (buttons == null) return null;
            Rect2i a = JeiAreas.rect(JeiAreas.invoke(buttons, "getArea"));
            return new Rect2i(a.getX() + (a.getWidth() - B) / 2, a.getY() - B - GAP, B, B);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fail("buttons", e);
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

    private static void drawButton(GuiGraphicsExtractor g, Font font, Identifier texture, int x, int y, boolean on, boolean over, String text, int mx, int my) {
        // like NEI: a pressed (lit) button when the sort is on, a dim one when it is off
        NeiSettings.button(g, font, x, y, B, B, "", over ? 2 : on ? 1 : 0);
        icon(g, texture, x, y);
        if (over) {
            List<FormattedCharSequence> tip = List.of(Component.literal(text)
                .getVisualOrderText());
            g.setTooltipForNextFrame(font, tip, mx, my);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    static void onForeground(ScreenEvent.Render.Foreground event) {
        Screen s = event.getScreen();
        if (!visible(s)) return;
        Rect2i r = place(s);
        if (r == null) return;
        craftX = r.getX();
        craftY = r.getY();
        favX = r.getX();
        favY = r.getY() - B - GAP;
        GuiGraphicsExtractor g = event.getGuiGraphics();
        Font font = Minecraft.getInstance().font;
        int mx = event.getMouseX();
        int my = event.getMouseY();
        Pose.front(g);
        Pose pose = Pose.of(g);
        pose.pushMatrix();
        pose.identity();
        try {
            drawButton(g, font, FAVORITES, favX, favY, AddonConfig.RECIPE_SORT_FAVORITES.get(), inside(mx, my, favX, favY), Lang.get(AddonConfig.RECIPE_SORT_FAVORITES.get() ? "neiaddon.recipesort.favorites.enabled" : "neiaddon.recipesort.favorites.disabled"), mx, my);
            drawButton(g, font, CRAFTABLE, craftX, craftY, AddonConfig.RECIPE_SORT_CRAFTABLE.get(), inside(mx, my, craftX, craftY), Lang.get(AddonConfig.RECIPE_SORT_CRAFTABLE.get() ? "neiaddon.recipesort.craftable.enabled" : "neiaddon.recipesort.craftable.disabled"), mx, my);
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
        double mx = event.getMouseX();
        double my = event.getMouseY();
        var value = inside(mx, my, r.getX(), r.getY() - B - GAP) ? AddonConfig.RECIPE_SORT_FAVORITES
            : inside(mx, my, r.getX(), r.getY()) ? AddonConfig.RECIPE_SORT_CRAFTABLE : null;
        if (value == null) return;
        if (event.getButton() == 0) {
            value.set(!value.get());
            value.save();
        }
        event.setCanceled(true);
    }
}
