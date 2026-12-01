package neiaddon.smoketest;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.display.RecipeDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;

/**
 * The two recipe commands of the test driver (26.x, see smoketest/README.md). {@code recipetree} logs the crafting recipes of
 * an item and of the items those recipes need; {@code chainrecipes} makes a bookmark group of named crafting recipes the way
 * Shift + A does in JEI. The addon's classes are reached by reflection only, so the driver still loads without the addon.
 */
final class RecipeTrees {

    /** The most TREE lines one {@code recipetree} logs; past that, one {@code TREE cut} line. */
    static final int MAX_LINES = 400;
    /** The JEI recipe type uid of the vanilla crafting table, as the addon's recipe ids start with it. */
    private static final String CRAFTING_TYPE = "minecraft:crafting";

    /** How many of one item an ingredient list takes, and how many more items the first slot accepts. */
    private static final class Need {

        int count;
        int more;
    }

    private final Minecraft mc;
    private final Consumer<String> report;
    private final Set<String> visited = new HashSet<>();
    private final List<RecipeHolder<CraftingRecipe>> crafting = new ArrayList<>();
    /** Tools.isTool, or null when the addon has no such method (or it failed): stack size 1 and damageable then. */
    private Method isTool;
    private int lines;
    private boolean cut;
    private int errors;

    private RecipeTrees(Minecraft mc, Consumer<String> report) {
        this.mc = mc;
        this.report = report;
    }

    /** {@code recipetree <item id> <max depth>}: logs the TREE lines; returns the number of errors it logged. */
    static int tree(Minecraft mc, String[] a, Consumer<String> report) {
        RecipeTrees t = new RecipeTrees(mc, report);
        try {
            t.runTree(a); // its reflection (Tools.isTool) catches its own failures, so no checked exception gets here
        } catch (RuntimeException | LinkageError e) {
            t.error("recipetree: " + e);
        }
        return t.errors;
    }

    /** {@code chainrecipes <top amount> <recipe id> [<recipe id> ...]}: makes the group; returns the number of errors. */
    static int chain(Minecraft mc, String[] a, Consumer<String> report) {
        RecipeTrees t = new RecipeTrees(mc, report);
        try {
            t.runChain(a);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            t.error("chainrecipes: " + e);
        }
        return t.errors;
    }

    // ---------------------------------------------------------------- recipetree

    private void runTree(String[] a) {
        if (a.length < 3) {
            error("recipetree: usage: recipetree <item id> <max depth>");
            return;
        }
        if (mc.level == null) {
            error("recipetree: no world");
            return;
        }
        Item top = item(a[1]);
        if (top == null) {
            error("recipetree: no item " + a[1]);
            return;
        }
        int maxDepth = Math.max(0, Integer.parseInt(a[2]));
        RecipeManager rm = recipes();
        if (rm == null) {
            error("recipetree: no integrated server (26.x keeps the recipes on the server)");
            return;
        }
        for (RecipeHolder<?> r : rm.getRecipes()) {
            if (r.value() instanceof CraftingRecipe) {
                @SuppressWarnings("unchecked")
                RecipeHolder<CraftingRecipe> held = (RecipeHolder<CraftingRecipe>) r;
                crafting.add(held);
            }
        }
        isTool = toolMethod();
        visit(top, 0, maxDepth);
        report.accept("RECIPETREE " + a[1] + " done: lines=" + lines + " items=" + visited.size() + (cut ? " (cut)" : "")
            + " tools=" + (isTool != null ? "Tools.isTool" : "stack size 1 and damageable"));
    }

    /** One item: its crafting recipes as TREE lines, then each item they need (once per item, to maxDepth). */
    private void visit(Item item, int depth, int maxDepth) {
        if (cut) return;
        String id = idOf(item);
        if (!visited.add(id)) {
            line("TREE " + depth + " " + id + " seen");
            return;
        }
        List<RecipeHolder<CraftingRecipe>> made = new ArrayList<>();
        for (RecipeHolder<CraftingRecipe> r : crafting) {
            if (resultOf(r.value()).getItem() == item) made.add(r);
        }
        if (made.isEmpty()) {
            line("TREE " + depth + " " + id + " none");
            return;
        }
        Set<Item> children = new LinkedHashSet<>();
        for (RecipeHolder<CraftingRecipe> r : made) {
            int count = resultOf(r.value()).getCount();
            line("TREE " + depth + " " + id + " " + r.id().identifier() + " -> " + count + "x : " + ingredients(r.value(), children));
        }
        if (depth < maxDepth) {
            for (Item child : children) visit(child, depth + 1, maxDepth);
        }
    }

    /**
     * The ingredient list of one recipe: each distinct first item once, as {@code <count>x<id>}, with {@code |+N} when its slot
     * accepts N more items and {@code tool} when it is a tool. {@code firsts} collects the first items, in order.
     */
    private String ingredients(CraftingRecipe r, Set<Item> firsts) {
        Map<Item, Need> merged = new LinkedHashMap<>();
        for (Ingredient ing : cells(r)) {
            List<ItemStack> items = itemsOf(ing);
            if (items.isEmpty() || items.get(0).isEmpty()) continue;
            Item first = items.get(0).getItem();
            Need n = merged.computeIfAbsent(first, k -> new Need());
            n.count++;
            n.more = Math.max(n.more, items.size() - 1);
            firsts.add(first);
        }
        if (merged.isEmpty()) return "none";
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Item, Need> e : merged.entrySet()) {
            Need n = e.getValue();
            if (sb.length() > 0) sb.append(", ");
            sb.append(n.count).append('x').append(idOf(e.getKey()));
            if (n.more > 0) sb.append("|+").append(n.more);
            if (isToolStack(new ItemStack(e.getKey()))) sb.append(" tool");
        }
        return sb.toString();
    }

    private void line(String text) {
        if (lines >= MAX_LINES) {
            if (!cut) {
                cut = true;
                report.accept("TREE cut");
            }
            return;
        }
        lines++;
        report.accept(text);
    }

    /** Tools.isTool by reflection; a failure falls back to the stack-size rule for the rest of the command. */
    private boolean isToolStack(ItemStack stack) {
        if (isTool != null) {
            try {
                return (Boolean) isTool.invoke(null, stack);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                isTool = null;
                error("recipetree: neiaddon.Tools.isTool failed, marking tools by stack size and damage instead: " + e);
            }
        }
        return stack.getMaxStackSize() == 1 && stack.isDamageableItem();
    }

    private Method toolMethod() {
        try {
            return Class.forName("neiaddon.Tools").getMethod("isTool", ItemStack.class);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            report.accept("NOTE recipetree: neiaddon.Tools.isTool not found, tools are marked by max stack size 1 and damageable instead");
            return null;
        }
    }

    // ---------------------------------------------------------------- chainrecipes

    private void runChain(String[] a) throws ReflectiveOperationException {
        if (a.length < 3) {
            error("chainrecipes: usage: chainrecipes <top amount> <recipe id> [<recipe id> ...]");
            return;
        }
        if (mc.level == null || mc.player == null) {
            error("chainrecipes: no world");
            return;
        }
        long top = Long.parseLong(a[1]);
        if (top < 1) {
            error("chainrecipes: the top amount must be at least 1");
            return;
        }
        RecipeManager rm = recipes();
        if (rm == null) {
            error("chainrecipes: no integrated server (26.x keeps the recipes on the server)");
            return;
        }

        // the addon's own calls: RecipeShape builds the recipe like JEI's recipe layout, Bookmarks adds it like Shift + A
        Class<?> shape = Class.forName("neiaddon.RecipeShape");
        Method of = shape.getMethod("of", String.class, List.class, List.class);
        Method altOf = shape.getMethod("altOf", ItemStack.class, long.class);
        Method idFor = shape.getMethod("idFor", String.class, String.class, List.class, List.class);
        Method toData = shape.getMethod("toData", String.class);
        Class<?> bookmarks = Class.forName("neiaddon.Bookmarks");
        Method page = bookmarks.getMethod("page");
        Class<?> pageClass = page.getReturnType();
        Method addGroup = bookmarks.getMethod("addGroup", List.class, boolean.class, boolean.class);
        Method setMultiplier = bookmarks.getMethod("setRecipeMultiplier", pageClass, String.class, int.class, long.class);
        Method normalize = pageClass.getMethod("normalize");
        Method save = bookmarks.getMethod("save");

        List<Object> datas = new ArrayList<>();
        Set<String> ids = new LinkedHashSet<>();
        String firstId = null;
        long firstFactor = 1;
        // prefer=<item id>,<item id>...: where a slot accepts one of these items, it is the one chosen (e.g. iron tools)
        Set<String> prefer = new HashSet<>();
        for (int i = 2; i < a.length; i++) {
            if (a[i].startsWith("prefer=")) prefer.addAll(Arrays.asList(a[i].substring(7).split(",")));
        }
        for (int i = 2; i < a.length; i++) {
            String raw = a[i];
            if (raw.startsWith("prefer=")) continue;
            // a recipe id as the autocraft logs show it (minecraft:crafting|gtceu:...) or as a plain recipe id
            Identifier rl = Identifier.tryParse(raw.substring(raw.indexOf('|') + 1));
            Recipe<?> recipe = rl == null ? null
                : rm.byKey(ResourceKey.create(Registries.RECIPE, rl)).map(RecipeHolder::value).orElse(null);
            if (recipe == null) {
                error("chainrecipes: unknown recipe " + raw + " (skipped)");
                continue;
            }
            if (!(recipe instanceof CraftingRecipe crafted)) {
                error("chainrecipes: " + raw + " is not a crafting recipe (skipped)");
                continue;
            }
            if (!ids.add(rl.toString())) continue;

            // the slots: every item an ingredient accepts is one alternative; the first is the one chosen
            List<List<Object>> inputs = new ArrayList<>();
            for (Ingredient ing : cells(crafted)) {
                List<Object> alts = new ArrayList<>();
                Set<Item> seen = new HashSet<>();
                for (ItemStack s : itemsOf(ing)) {
                    if (s.isEmpty() || !seen.add(s.getItem())) continue;
                    Object alt = altOf.invoke(null, s, (long) s.getCount());
                    if (prefer.contains(BuiltInRegistries.ITEM.getKey(s.getItem()).toString())) alts.add(0, alt);
                    else alts.add(alt);
                }
                if (!alts.isEmpty()) inputs.add(alts);
            }
            ItemStack result = resultOf(crafted);
            List<Object> output = new ArrayList<>();
            output.add(altOf.invoke(null, result, (long) result.getCount()));
            List<List<Object>> outputs = new ArrayList<>();
            outputs.add(output);

            String id = (String) idFor.invoke(null, CRAFTING_TYPE, rl.toString(), inputs, outputs);
            Object data = toData.invoke(of.invoke(null, id, inputs, outputs), (Object) null);
            datas.add(data);
            if (firstId == null) {
                firstId = id;
                Object part = ((List<?>) data.getClass().getField("results").get(data)).get(0);
                firstFactor = Math.max(1, part.getClass().getField("factor").getLong(part));
            }
        }
        if (datas.isEmpty()) {
            error("chainrecipes: no recipe could be added");
            return;
        }

        // Bookmarks.addGroup: a new group of the active page, todo view and crafting chain on (as the addon's recipe trees)
        int gid = (Integer) addGroup.invoke(null, datas, true, true);
        if (gid == 0) {
            error("chainrecipes: the group got no recipe");
            return;
        }
        // the top amount is the first recipe's first result: runs = ceil(top / result per run), as ctrl + wheel sets the runs
        long runs = Math.max(1, (top + firstFactor - 1) / firstFactor);
        Object pg = page.invoke(null);
        setMultiplier.invoke(null, pg, firstId, gid, runs);
        normalize.invoke(pg);
        save.invoke(null);
        report.accept("CHAIN group=" + gid + " recipes=" + datas.size());
        report.accept("NOTE chainrecipes: " + firstId + " runs=" + runs + " (top " + top + ", " + firstFactor + " per run)");
    }

    // ---------------------------------------------------------------- helpers

    private void error(String what) {
        errors++;
        report.accept("ERROR " + what);
    }

    /** 26.x: the client has no recipe manager; the integrated server's, or null on a server. */
    private RecipeManager recipes() {
        return mc.getSingleplayerServer() == null ? null : mc.getSingleplayerServer().getRecipeManager();
    }

    /** The recipe's filled cells (26.x: a shaped recipe's cells are optional, other recipes list only filled ones). */
    private static List<Ingredient> cells(CraftingRecipe r) {
        List<Ingredient> out = new ArrayList<>();
        if (r instanceof ShapedRecipe shaped) {
            for (java.util.Optional<Ingredient> cell : shaped.getIngredients()) cell.ifPresent(out::add);
        } else {
            out.addAll(r.placementInfo().ingredients());
        }
        return out;
    }

    /** The items an ingredient accepts, one stack each (26.x: an ingredient holds item holders, not stacks). */
    private static List<ItemStack> itemsOf(Ingredient ing) {
        return ing.items().map(ItemStack::new).toList();
    }

    /** The result the recipe names (26.x has no getResultItem): its display's result, or EMPTY. */
    private ItemStack resultOf(CraftingRecipe r) {
        try {
            for (RecipeDisplay display : r.display()) {
                ItemStack stack = display.result().resolveForFirstStack(SlotDisplayContext.fromLevel(mc.level));
                if (!stack.isEmpty()) return stack;
            }
        } catch (RuntimeException e) {
            // a display that can't be read: no result
        }
        return ItemStack.EMPTY;
    }

    private static Item item(String id) {
        Identifier rl = Identifier.tryParse(id);
        return rl == null ? null : BuiltInRegistries.ITEM.getOptional(rl).orElse(null);
    }

    private static String idOf(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }
}
