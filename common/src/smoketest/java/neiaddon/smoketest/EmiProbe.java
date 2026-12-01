package neiaddon.smoketest;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

/**
 * Probes of the EMI recipe lookups, called with {@code call}. The addon's classes are not on this source set's
 * classpath, so they are reached by reflection (as in {@link SmokeCore}); no EMI types are used here.
 */
final class EmiProbe {

    private EmiProbe() {}

    private static final Class<?>[] NONE = new Class<?>[0];
    private static final Class<?>[] MENU_PLAYER = { AbstractContainerMenu.class, Player.class };

    /** The id of the only recipe making the item (EMI's recipes included), or "null". */
    static String only(String itemId) throws ReflectiveOperationException {
        return String.valueOf(stat("RecipeLookup", "onlyRecipeFor", new Class<?>[] { ItemStack.class }, stackOf(itemId)));
    }

    /** The shape RecipeLookup.find gives, and the step that made it. */
    static String find(String recipeId, String hintItemId) throws ReflectiveOperationException {
        Object shape = stat("RecipeLookup", "find", new Class<?>[] { String.class, ItemStack.class }, recipeId,
            stackOf(hintItemId));
        return describe(shape) + " step=" + lastStep();
    }

    /**
     * The transfer target RecipeLookup gives a recipe: "null", else whether it is EMI's, its icon and layout, and what the
     * open grid says (can take it, and why not).
     */
    static String target(String recipeId, String hintItemId) throws ReflectiveOperationException {
        Object target = stat("RecipeLookup", "findTarget", new Class<?>[] { String.class, ItemStack.class }, recipeId,
            stackOf(hintItemId));
        if (target == null) return "null";
        Player player = Minecraft.getInstance().player;
        if (player == null) return "no player";
        AbstractContainerMenu menu = player.containerMenu;
        Field emi = target.getClass().getDeclaredField("emi");
        emi.setAccessible(true);
        return "emi=" + (emi.get(target) != null) + " icon=" + (call(target, "icon", NONE) != null) + " layout="
            + (call(target, "layout", NONE) != null) + " can=" + call(target, "canTransfer", MENU_PLAYER, menu, player)
            + " why=" + call(target, "whyNot", MENU_PLAYER, menu, player);
    }

    /** What the target's transfer does to the open grid (max: as many crafts as fit): its result, or "null" without a target. */
    static String fill(String recipeId, String hintItemId, boolean max) throws ReflectiveOperationException {
        Object target = stat("RecipeLookup", "findTarget", new Class<?>[] { String.class, ItemStack.class }, recipeId,
            stackOf(hintItemId));
        if (target == null) return "null";
        Player player = Minecraft.getInstance().player;
        if (player == null) return "no player";
        AbstractContainerMenu menu = player.containerMenu;
        return String.valueOf(call(target, "transfer", new Class<?>[] { AbstractContainerMenu.class, Player.class, boolean.class },
            menu, player, max));
    }

    /** Shift+C over the item: autocrafts its favorite recipe's chain in the open grid; whether it started. */
    static String autocraft(String itemId, boolean ignoreInventory) throws ReflectiveOperationException {
        return String.valueOf(stat("RecipeHearts", "autocraftFavorite", new Class<?>[] { ItemStack.class, boolean.class },
            stackOf(itemId), ignoreInventory));
    }

    /**
     * Saves the recipe's tree (from the favorites) as a bookmark group and autocrafts that group as a chain, as the
     * autocraft key over the panel does: "group id started".
     */
    static String chainCraft(String recipeId, String itemId) throws ReflectiveOperationException {
        Object shape = stat("RecipeLookup", "find", new Class<?>[] { String.class, ItemStack.class }, recipeId, stackOf(itemId));
        if (shape == null) return "no recipe";
        int gid = (Integer) stat("RecipeTree", "save", new Class<?>[] { Class.forName("neiaddon.RecipeShape") }, shape);
        Class<?> pageType = Class.forName("neiaddon.Bookmarks$Page");
        Object page = stat("Bookmarks", "page", NONE);
        Object math = stat("Bookmarks", "autocraftChain", new Class<?>[] { pageType, int.class }, page, gid);
        Object started = stat("AutoCraft", "start", new Class<?>[] { Class.forName("neiaddon.chain.ChainMath"), boolean.class },
            math, true);
        return gid + " " + started;
    }

    /** The icon and title the crafting tree shows for a recipe type (TreeRecipes.info). */
    static String tree(String typeId) throws ReflectiveOperationException {
        Object info = stat("TreeRecipes", "info", new Class<?>[] { String.class }, typeId);
        return "icon=" + (member(info, "icon") != null) + " title=" + member(info, "title");
    }

    /** What EMI's recipes for the item are: "null" without EMI's answer, else the count and the first 8 recipes. */
    static String emi(String itemId) throws ReflectiveOperationException {
        Object found = stat("EmiCompat", "recipesFor", new Class<?>[] { ItemStack.class }, stackOf(itemId));
        if (found == null) return "null";
        List<?> shapes = (List<?>) found;
        List<String> out = new ArrayList<>();
        for (Object shape : shapes.subList(0, Math.min(8, shapes.size()))) out.add(describe(shape));
        return shapes.size() + " : " + String.join(" ; ", out);
    }

    /**
     * For every EMI recipe making the item: its class and the bridge step that maps it, counted
     * ("JemiRecipe:jemi=12"), and, when a JEI recipe shown by EMI is not mapped by the JEMI step, where that step stops.
     */
    static String steps(String itemId) throws ReflectiveOperationException {
        Class<?> bridge = Class.forName("neiaddon.emi.EmiBridge");
        Class<?> emiStack = Class.forName("dev.emi.emi.api.stack.EmiStack");
        Object stack = bridge.getMethod("emiStackOf", ItemStack.class).invoke(null, stackOf(itemId));
        Object manager = Class.forName("dev.emi.emi.api.EmiApi").getMethod("getRecipeManager").invoke(null);
        List<?> recipes = (List<?>) Class.forName("dev.emi.emi.api.recipe.EmiRecipeManager")
            .getMethod("getRecipesByOutput", emiStack).invoke(manager, stack);
        Method map = bridge.getDeclaredMethod("map", Class.forName("dev.emi.emi.api.recipe.EmiRecipe"));
        map.setAccessible(true);
        Field last = bridge.getDeclaredField("lastStep");
        last.setAccessible(true);
        Map<String, Integer> counts = new TreeMap<>();
        String why = "";
        for (Object r : recipes) {
            last.set(null, null);
            Object shape;
            try {
                shape = map.invoke(null, r);
            } catch (InvocationTargetException e) {
                shape = null;
            }
            String step = shape == null ? "none" : String.valueOf(last.get(null));
            counts.merge(r.getClass().getSimpleName() + ":" + step, 1, Integer::sum);
            if (why.isEmpty() && r.getClass().getName().equals("dev.emi.emi.jemi.JemiRecipe") && !"jemi".equals(step)) {
                why = jemiWhy(bridge, r);
            }
        }
        return counts + (why.isEmpty() ? "" : " | JEMI step: " + why);
    }

    /** The JEMI step's parts run one by one: where it stops for this recipe. */
    private static String jemiWhy(Class<?> bridge, Object r) {
        try {
            Object category = r.getClass().getField("category").get(r);
            Object recipe = r.getClass().getField("recipe").get(r);
            if (category == null || recipe == null) return "category=" + category + " recipe=" + recipe;
            Method jeiShape = bridge.getDeclaredMethod("jeiShape",
                Class.forName("mezz.jei.api.recipe.category.IRecipeCategory"), Object.class);
            jeiShape.setAccessible(true);
            Object shape = jeiShape.invoke(null, category, recipe);
            return shape == null ? "no JEI layout (" + recipe.getClass().getName() + ")" : "made " + describe(shape);
        } catch (InvocationTargetException e) {
            return String.valueOf(e.getCause());
        } catch (Throwable e) {
            // a test probe: whatever goes wrong is the answer
            return String.valueOf(e);
        }
    }

    static String describe(Object shape) throws ReflectiveOperationException {
        if (shape == null) return "null";
        return member(shape, "id") + " in=[" + slots((List<?>) member(shape, "inputs")) + "] out=["
            + slots((List<?>) member(shape, "outputs")) + "]";
    }

    /** Each slot as its first three alternatives' ids, "+n" for the rest, and the count of the first one. */
    private static String slots(List<?> slots) throws ReflectiveOperationException {
        List<String> out = new ArrayList<>();
        for (Object slot : slots) {
            List<?> alts = (List<?>) member(slot, "alts");
            if (alts.isEmpty()) continue;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < Math.min(3, alts.size()); i++) {
                if (i > 0) sb.append('|');
                sb.append(member(alts.get(i), "id"));
            }
            if (alts.size() > 3) sb.append("+").append(alts.size() - 3);
            sb.append("x").append(member(alts.get(0), "count"));
            out.add(sb.toString());
        }
        return String.join(", ", out);
    }

    private static ItemStack stackOf(String itemId) throws ReflectiveOperationException {
        return (ItemStack) stat("FluidStacks", "stackOf", new Class<?>[] { String.class }, itemId);
    }

    /** A public static method of a neiaddon class. */
    private static Object stat(String owner, String name, Class<?>[] types, Object... args) throws ReflectiveOperationException {
        Method m = Class.forName("neiaddon." + owner).getMethod(name, types);
        return m.invoke(null, args);
    }

    /** A public method of a neiaddon object, called by name. */
    private static Object call(Object target, String name, Class<?>[] types, Object... args) throws ReflectiveOperationException {
        return target.getClass().getMethod(name, types).invoke(target, args);
    }

    /** A public accessor (a record component or a method) or a public field of a neiaddon object. */
    private static Object member(Object target, String name) throws ReflectiveOperationException {
        try {
            return target.getClass().getMethod(name).invoke(target);
        } catch (NoSuchMethodException e) {
            Field f = target.getClass().getField(name);
            return f.get(target);
        }
    }

    /** The recipes the hearts report as drawn (RecipeHearts.visible): their count, then each one's shape id. */
    static String hearts() throws ReflectiveOperationException {
        Field visibleField = Class.forName("neiaddon.RecipeHearts").getDeclaredField("visible");
        visibleField.setAccessible(true);
        List<?> visible = (List<?>) visibleField.get(null);
        List<String> ids = new ArrayList<>();
        for (Object controller : visible) {
            Field shapeField = controller.getClass().getDeclaredField("shape");
            shapeField.setAccessible(true);
            ids.add(String.valueOf(member(shapeField.get(controller), "id")));
        }
        return visible.size() + " : " + String.join(" ; ", ids);
    }

    /** The recipe id the mouse is over on the recipe screen (RecipeHearts.hoveredRecipeId), and whether it is over one. */
    static String hovered() throws ReflectiveOperationException {
        return "id=" + stat("RecipeHearts", "hoveredRecipeId", NONE) + " hovering=" + stat("RecipeHearts", "hovering", NONE);
    }

    /**
     * The recipe search on EMI's recipe screen (EmiRecipeSearch.describe): open, focused, text, matchCount, total, filtered,
     * and the number of categories in the recipe map of the screen shown now.
     */
    static String search() throws ReflectiveOperationException {
        Method m = Class.forName("neiaddon.emi.EmiRecipeSearch").getDeclaredMethod("describe");
        m.setAccessible(true);
        return String.valueOf(m.invoke(null));
    }

    /** The step of the last EMI recipe the bridge made, or "-" when it cannot be read. */
    private static String lastStep() {
        try {
            Field f = Class.forName("neiaddon.emi.EmiBridge").getDeclaredField("lastStep");
            f.setAccessible(true);
            Object value = f.get(null);
            return value == null ? "-" : value.toString();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return "-";
        }
    }
}
