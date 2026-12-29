package neiaddon;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.recipe.IFocus;
import mezz.jei.api.recipe.IRecipeManager;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import neiaddon.event.EventPriority;
import neiaddon.event.SubscribeEvent;
import neiaddon.event.ScreenEvent;

/**
 * NEI's craftables panel (ItemCraftablesPanel): a strip on the right, just above the quantity field, listing what the
 * open container can craft from the player's inventory right now. A recipe counts when JEI's own transfer handler for
 * this container accepts it with the current inventory (the same check as JEI's "+" button), so the panel shows exactly
 * what the "+" button could fill in. Favorite recipes win over other recipes of the same item and come first.
 *
 * <p>
 * Left click: recipes of the item, right click: its uses, Shift + craft key: autocraft one run of what the inventory is
 * missing (Ctrl crafts it again even if the inventory holds it; #46, NEI has the Ctrl rule the other way),
 * wheel: scroll rows. The scan runs a few milliseconds per frame, at most every
 * 600 ms, and only when the inventory changed (or every 5 s), because creating JEI recipe layouts is slow.
 */
public final class CraftablesPanel {

    private static final int CELL = 18;
    private static final int PAD = 2;
    private static final int GAP_ABOVE_BAR = 4;
    private static final long MIN_INTERVAL_MS = 600;
    private static final long REFRESH_MS = 5000;
    private static final long BUDGET_NANOS = 3_000_000L;
    private static final int MAX_ITEMS_SCANNED = 64;
    private static final int MAX_CACHE = 5000;
    private static final int BACKGROUND = 0xEE555555;
    private static final int HIGHLIGHT = 0x80FFFFFF;

    /** A recipe JEI knows, with what it makes; kept until JEI reloads. */
    private static final class Cached {

        final RecipeLookup.Target<?> target;
        final ItemStack out;
        final String id;
        final String outId;
        /** Required item choices per input slot (empty slots or slots accepting fluids/carriers are omitted to avoid false negatives). */
        final List<Set<Item>> inputItems;
        /** The recipe's shape when it comes from EMI, which has no JEI layout to read it from; else null. */
        final RecipeShape shape;

        Cached(RecipeLookup.Target<?> target, ItemStack out, String id) {
            this(target, out, id, List.of(), null);
        }

        Cached(RecipeLookup.Target<?> target, ItemStack out, String id, List<Set<Item>> inputItems) {
            this(target, out, id, inputItems, null);
        }

        Cached(RecipeLookup.Target<?> target, ItemStack out, String id, List<Set<Item>> inputItems, RecipeShape shape) {
            this.target = target;
            this.out = out;
            this.id = id;
            this.outId = RecipeData.idOf(out);
            this.inputItems = inputItems;
            this.shape = shape;
        }

        boolean hasAvailableInputs(Set<Item> available) {
            for (int i = 0, n = inputItems.size(); i < n; i++) {
                Set<Item> slot = inputItems.get(i);
                boolean hit = false;
                for (Item item : slot) {
                    if (available.contains(item)) {
                        hit = true;
                        break;
                    }
                }
                if (!hit) return false;
            }
            return true;
        }

        private static List<Set<Item>> summarizeInputs(RecipeShape shape) {
            if (shape == null || shape.inputs.isEmpty()) return List.of();
            List<Set<Item>> summary = new ArrayList<>();
            for (RecipeShape.Slot slot : shape.inputs) {
                if (slot.alts.isEmpty()) continue;
                Set<Item> items = Collections.newSetFromMap(new IdentityHashMap<>());
                boolean plainOnly = true;
                for (RecipeShape.Alt alt : slot.alts) {
                    ItemStack st = alt.stack();
                    if (st.isEmpty() || FluidStacks.isFluid(st) || FluidStacks.isIngredient(st)) {
                        plainOnly = false;
                        break;
                    }
                    items.add(st.getItem());
                }
                if (plainOnly && !items.isEmpty()) summary.add(items);
            }
            return summary.isEmpty() ? List.of() : summary;
        }

        boolean favorite() {
            return Favorites.sameRecipe(id, Favorites.recipeFor(outId));
        }
    }

    private static final Map<Object, Cached> cache = new IdentityHashMap<>();
    /** EMI recipes by their addon id (EMI's recipe objects are made again on each lookup, so they are not keys). */
    private static final Map<String, Cached> emiCache = new HashMap<>();
    /** EMI's recipes per item id (see {@link EmiCompat#recipesUsing}), kept until EMI reloads. */
    private static final Map<String, List<EmiCompat.Found>> emiUsing = new HashMap<>();
    private static int emiGeneration;
    private static final Cached NONE = new Cached(null, ItemStack.EMPTY, "");

    private static final class Job {

        final AbstractContainerMenu menu;
        final Player player;
        final Deque<Runnable> queue = new ArrayDeque<>();
        final Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        final Set<String> seenEmi = new java.util.HashSet<>();
        final List<Cached> craftable = new ArrayList<>();
        final Set<Item> availableItems = Collections.newSetFromMap(new IdentityHashMap<>());

        Job(AbstractContainerMenu menu, Player player) {
            this.menu = menu;
            this.player = player;
            for (Slot slot : menu.slots) {
                ItemStack st = slot.getItem();
                if (!st.isEmpty()) availableItems.add(st.getItem());
            }
        }
    }

    private static Job job;
    private static List<Cached> results = List.of();
    private static AbstractContainerMenu resultMenu;
    private static long lastStart;
    private static int lastSignature = Integer.MIN_VALUE;
    private static int scroll;
    private static int hoverIndex = -1;

    private CraftablesPanel() {}

    public static void reset() {
        cache.clear();
        emiCache.clear();
        emiUsing.clear();
        clearWorldCache();
    }

    /** Forgets the last scan and the menu and player it holds. */
    static void clearWorldCache() {
        resultMenu = null;
        job = null;
        results = List.of();
        lastSignature = Integer.MIN_VALUE;
        hoverIndex = -1;
    }

    // ---------------------------------------------------------------- scanning

    private static int signature(AbstractContainerMenu menu) {
        int h = 1;
        for (Slot slot : menu.slots) {
            if (!(slot.container instanceof Inventory)) continue;
            ItemStack s = slot.getItem();
            h = h * 31 + (s.isEmpty() ? 0 : RecipeData.idOf(s)
                .hashCode() * 7 + s.getCount());
        }
        return h;
    }

    private static void tick(AbstractContainerScreen<?> screen) {
        Minecraft mc = Minecraft.getInstance();
        IJeiRuntime rt = Calculator.runtime;
        if (rt == null || mc.player == null) return;
        AbstractContainerMenu menu = screen.getMenu();
        if (menu != resultMenu) {
            resultMenu = menu;
            results = List.of();
            job = null;
            lastSignature = Integer.MIN_VALUE;
            scroll = 0;
        }
        long now = System.currentTimeMillis();
        if (job == null) {
            // the inventory signature is only read once a scan may start (it was every frame)
            if (now - lastStart < MIN_INTERVAL_MS) return;
            int sig = signature(menu);
            boolean changed = sig != lastSignature;
            if (changed || now - lastStart >= REFRESH_MS) {
                lastStart = now;
                lastSignature = sig;
                job = start(rt, menu, mc.player);
            }
            return;
        }
        long end = System.nanoTime() + BUDGET_NANOS;
        try {
            while (!job.queue.isEmpty() && System.nanoTime() < end) job.queue.poll()
                .run();
        } catch (RuntimeException e) {
            NeiAddon.LOGGER.warn("Craftables scan failed", e);
            job = null;
            return;
        }
        if (job.queue.isEmpty()) {
            results = publish(job.craftable);
            job = null;
        }
    }

    private static Job start(IJeiRuntime rt, AbstractContainerMenu menu, Player player) {
        Job j = new Job(menu, player);
        Set<String> ids = new java.util.HashSet<>();
        for (Slot slot : menu.slots) {
            if (!(slot.container instanceof Inventory)) continue;
            ItemStack s = slot.getItem();
            if (s.isEmpty() || ids.size() >= MAX_ITEMS_SCANNED || !ids.add(RecipeData.idOf(s))) continue;
            ItemStack sample = s.copyWithCount(1);
            j.queue.add(() -> gather(rt, j, sample));
        }
        return j;
    }

    private static void gather(IJeiRuntime rt, Job j, ItemStack sample) {
        IRecipeManager manager = rt.getRecipeManager();
        IFocus<ItemStack> focus = rt.getJeiHelpers()
            .getFocusFactory()
            .createFocus(RecipeIngredientRole.INPUT, VanillaTypes.ITEM_STACK, sample);
        List<IFocus<?>> focuses = List.of(focus);
        int found = 0;
        for (IRecipeCategory<?> category : manager.createRecipeCategoryLookup()
            .limitFocus(focuses)
            .get()
            .toList()) {
            found += gatherCategory(rt, j, category, focuses);
        }
        // under EMI JEI has no vanilla recipes: when it gave none for this item, EMI's recipes are used instead
        if (found == 0) gatherEmi(j, sample);
    }

    private static <R> int gatherCategory(IJeiRuntime rt, Job j, IRecipeCategory<R> category, List<IFocus<?>> focuses) {
        // a page that only shows information (JEI's information, GregTech's diagrams) is not a recipe, even with a handler
        if (RecipeShape.infoType(category.getRecipeType().getUid().toString())) return 0;
        // only categories this container can take a recipe from, like JEI's "+" button
        if (rt.getRecipeTransferManager()
            .getRecipeTransferHandler(j.menu, category)
            .isEmpty()) return 0;
        List<R> recipes = rt.getRecipeManager()
            .createRecipeLookup(category.getRecipeType())
            .limitFocus(focuses)
            .get()
            .toList();
        for (R recipe : recipes) {
            if (j.seen.add(recipe)) j.queue.add(() -> evaluate(rt, j, category, recipe));
        }
        return recipes.size();
    }

    /** Drops the EMI caches when EMI has reloaded since they were filled: its recipes may have changed. */
    private static void checkEmi() {
        if (EmiCompat.generation() != emiGeneration) {
            emiGeneration = EmiCompat.generation();
            emiCache.clear();
            emiUsing.clear();
        }
    }

    /** Queues EMI's crafting recipes that take the item; each is checked against the open container like a JEI recipe. */
    private static void gatherEmi(Job j, ItemStack sample) {
        checkEmi();
        String key = RecipeData.idOf(sample);
        List<EmiCompat.Found> recipes = emiUsing.get(key);
        if (recipes == null) {
            // null while EMI loads: nothing is kept then
            recipes = EmiCompat.recipesUsing(sample);
            if (recipes == null) return;
            if (emiUsing.size() >= MAX_CACHE) emiUsing.clear();
            emiUsing.put(key, recipes);
        }
        for (EmiCompat.Found found : recipes) {
            if (j.seenEmi.add(found.shape().id)) j.queue.add(() -> evaluateEmi(j, found));
        }
    }

    /** Like {@link #evaluate} for a recipe found in EMI: EMI's target and the output of its shape. */
    private static void evaluateEmi(Job j, EmiCompat.Found found) {
        checkEmi();
        String id = found.shape().id;
        Cached c = emiCache.get(id);
        if (c == null) {
            c = NONE;
            if (!found.shape().outputs.isEmpty()) {
                RecipeShape.Alt out = found.shape().outputs.get(0).chosen();
                c = new Cached(RecipeLookup.Target.ofEmi(found.handle()),
                    out.stack().copyWithCount(out.count()), id, Cached.summarizeInputs(found.shape()), found.shape());
            }
            if (emiCache.size() >= MAX_CACHE) emiCache.clear();
            emiCache.put(id, c);
        }
        if (c != NONE && c.hasAvailableInputs(j.availableItems) && c.target.canTransfer(j.menu, j.player, true)) j.craftable.add(c);
    }

    private static <R> void evaluate(IJeiRuntime rt, Job j, IRecipeCategory<R> category, R recipe) {
        Cached c = cache.get(recipe);
        if (c == null) {
            c = NONE;
            var layout = rt.getRecipeManager()
                .createRecipeLayoutDrawable(
                    category,
                    recipe,
                    rt.getJeiHelpers()
                        .getFocusFactory()
                        .getEmptyFocusGroup());
            if (layout.isPresent()) {
                var slots = layout.get()
                    .getRecipeSlotsView();
                String id = RecipeShape.idOf(category, recipe, slots);
                RecipeShape shape = RecipeShape.read(slots, id);
                if (!shape.outputs.isEmpty()) {
                    RecipeShape.Alt out = shape.outputs.get(0)
                        .chosen();
                    c = new Cached(new RecipeLookup.Target<>(category, recipe, slots), out.stack()
                        .copyWithCount(out.count()), id, Cached.summarizeInputs(shape));
                }
            }
            if (cache.size() >= MAX_CACHE) cache.clear();
            cache.put(recipe, c);
        }
        if (c != NONE && c.hasAvailableInputs(j.availableItems) && c.target.canTransfer(j.menu, j.player, true)) j.craftable.add(c);
    }

    private static List<Cached> publish(List<Cached> found) {
        Map<String, Cached> byItem = new LinkedHashMap<>();
        for (Cached c : found) {
            Cached old = byItem.get(c.outId);
            if (old == null || !old.favorite() && c.favorite()) byItem.put(c.outId, c);
        }
        List<Cached> list = new ArrayList<>(byItem.values());
        if (AddonConfig.CRAFTABLES_FAVORITES_ONLY.get()) list.removeIf(c -> !c.favorite());
        list.sort((a, b) -> Boolean.compare(b.favorite(), a.favorite()));
        return list;
    }

    // ---------------------------------------------------------------- layout

    private static boolean enabled(Screen s) {
        return AddonConfig.CRAFTABLES_ENABLED.get() && s instanceof AbstractContainerScreen<?> && QuantityField.visible(s);
    }

    private static int cols(Screen s) {
        return Math.max(1, (QuantityField.width(s) - 2 * PAD) / CELL);
    }

    private static int visibleRows(Screen s) {
        int rowsNeeded = (results.size() + cols(s) - 1) / cols(s);
        return Math.min(AddonConfig.CRAFTABLES_ROWS.get(), rowsNeeded);
    }

    /** The panel's rectangle, or null when it is hidden (off, or nothing can be crafted). */
    private static Rect2i rect(Screen s) {
        if (!enabled(s) || results.isEmpty()) return null;
        int w = cols(s) * CELL + 2 * PAD;
        int h = visibleRows(s) * CELL + 2 * PAD;
        int x = QuantityField.x(s);
        int y = QuantityField.y(s) - GAP_ABOVE_BAR - h;
        return new Rect2i(x, y, w, h);
    }

    /** The panel's top edge, or -1 when it is not shown. */
    static int top(Screen s) {
        Rect2i r = rect(s);
        return r == null ? -1 : r.getY();
    }

    public static List<Rect2i> extraAreas() {
        Rect2i r = rect(McCompat.screen());
        if (r == null) return List.of();
        // like the quantity bar: with JEI's history kept above the panel, the item list already ends above both. As an
        // area the panel would push the history out to the side of the item list
        if (JeiAreas.historyHeight() > 0 && JeiAreas.historyAboveBar()) return List.of();
        QuantityField.give(r);
        return List.of(r);
    }

    /** The room the panel takes above the quantity bar, 0 when it is not shown. */
    static int heightAboveBar(Screen s) {
        Rect2i r = rect(s);
        return r == null ? 0 : r.getHeight() + GAP_ABOVE_BAR;
    }

    /** The middle of the first cell on the open screen, or -1 (for the in-game tests: Rect2i's getters are obfuscated in 1.20.1). */
    static int firstCellX() {
        Rect2i r = rect(McCompat.screen());
        return r == null ? -1 : r.getX() + PAD + CELL / 2;
    }

    static int firstCellY() {
        Rect2i r = rect(McCompat.screen());
        return r == null ? -1 : r.getY() + PAD + CELL / 2;
    }

    private static int indexAt(Screen s, double mx, double my) {
        Rect2i r = rect(s);
        if (r == null || mx < r.getX() + PAD || my < r.getY() + PAD || mx >= r.getX() + PAD + cols(s) * CELL
            || my >= r.getY() + PAD + visibleRows(s) * CELL) return -1;
        int col = (int) (mx - r.getX() - PAD) / CELL;
        int row = (int) (my - r.getY() - PAD) / CELL;
        int index = (scroll + row) * cols(s) + col;
        return index < results.size() ? index : -1;
    }

    /** A key acts where the mouse is now, not where the last frame drew it (a frame can show a stale position). */
    private static void syncHover(Screen s) {
        var w = Minecraft.getInstance().getWindow();
        if (w.getScreenWidth() <= 0 || w.getScreenHeight() <= 0) return;
        var mh = Minecraft.getInstance().mouseHandler;
        hoverIndex = indexAt(s, mh.xpos() * w.getGuiScaledWidth() / w.getScreenWidth(),
            mh.ypos() * w.getGuiScaledHeight() / w.getScreenHeight());
    }

    /** The item of the cell under the mouse, for the hotkeys. */
    public static ItemStack hoveredStack() {
        Screen s = McCompat.screen();
        if (s == null || rect(s) == null) return ItemStack.EMPTY;
        syncHover(s);
        int index = hoverIndex;
        return index >= 0 && index < results.size() ? results.get(index).out.copyWithCount(1) : ItemStack.EMPTY;
    }

    /** Shift + craft key over a cell: autocrafts one run of the cell's recipe. */
    public static boolean autocraft(ItemStack stack, boolean ignoreInventory) {
        Screen current = McCompat.screen();
        if (current != null && rect(current) != null) syncHover(current);
        if (hoverIndex < 0 || hoverIndex >= results.size()) return false;
        Cached c = results.get(hoverIndex);
        if (!c.outId.equals(RecipeData.idOf(stack))) return false;
        RecipeShape shape = c.shape;
        if (shape == null) {
            var layout = c.target.layout();
            if (layout == null) return false;
            shape = RecipeShape.read(layout);
        }
        return AutoCraft.start(Bookmarks.autocraftRecipe(shape.toData(c.outId)), ignoreInventory);
    }

    // ---------------------------------------------------------------- drawing and input

    @SubscribeEvent(priority = EventPriority.LOW)
    static void onForeground(ScreenEvent.Render.Post event) {
        Screen s = event.getScreen();
        hoverIndex = -1;
        if (!enabled(s)) return;
        tick((AbstractContainerScreen<?>) s);
        Rect2i r = rect(s);
        if (r == null) return;
        int pages = Math.max(0, (results.size() + cols(s) - 1) / cols(s) - visibleRows(s));
        scroll = Math.max(0, Math.min(scroll, pages));
        hoverIndex = indexAt(s, event.getMouseX(), event.getMouseY());
        GuiGraphics g = event.getGuiGraphics();
        Pose.front(g);
        Pose pose = Pose.of(g);
        pose.pushMatrix();
        pose.identity();
        pose.translateZ(100f);
        try {
            draw(g, s, r, event.getMouseX(), event.getMouseY());
        } finally {
            pose.popMatrix();
        }
    }

    private static void draw(GuiGraphics g, Screen s, Rect2i r, int mx, int my) {
        Font font = Minecraft.getInstance().font;
        int cols = cols(s);
        int rows = visibleRows(s);
        Pose.batched(g, () -> {
            g.fill(r.getX(), r.getY(), r.getX() + r.getWidth(), r.getY() + r.getHeight(), BACKGROUND);
            // NEI marks the top edge with a dashed line
            for (int x = r.getX(); x < r.getX() + r.getWidth(); x += 4) {
                g.fill(x, r.getY(), Math.min(x + 2, r.getX() + r.getWidth()), r.getY() + 1, 0xFFA0A0A0);
            }
            if (hoverIndex >= 0 && hoverIndex < results.size()) {
                int rel = hoverIndex - scroll * cols;
                if (rel >= 0 && rel < rows * cols) {
                    int hx = r.getX() + PAD + (rel % cols) * CELL;
                    int hy = r.getY() + PAD + (rel / cols) * CELL;
                    g.fill(hx, hy, hx + CELL, hy + CELL, HIGHLIGHT);
                }
            }
        });
        for (int row = 0; row < rows; row++) {
            for (int col = 0; col < cols; col++) {
                int index = (scroll + row) * cols + col;
                if (index >= results.size()) return;
                int x = r.getX() + PAD + col * CELL;
                int y = r.getY() + PAD + row * CELL;
                ItemStack out = results.get(index).out;
                FluidStacks.item(g, out, x + 1, y + 1);
                g.renderItemDecorations(font, out, x + 1, y + 1, null);
            }
        }
        if (hoverIndex >= 0 && hoverIndex < results.size()) tooltip(g, font, results.get(hoverIndex), mx, my);
    }

    private static void tooltip(GuiGraphics g, Font font, Cached c, int mx, int my) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        List<Component> body;
        HotkeyTips.building = true;
        try {
            body = new ArrayList<>(
                c.out.getTooltipLines(net.minecraft.world.item.Item.TooltipContext.of(mc.level), mc.player,
                    net.minecraft.world.item.TooltipFlag.Default.NORMAL));
        } finally {
            HotkeyTips.building = false;
        }
        List<Component> tip = new ArrayList<>(body);
        if (tip.isEmpty()) tip.add(FluidStacks.name(c.out));
        tip.add(Component.literal("§7" + Lang.get(c.favorite() ? "neiaddon.craftables.favorite" : "neiaddon.craftables.can_craft")));
        HotkeyTips.addModName(tip, c.out);
        List<FormattedCharSequence> lines = new ArrayList<>();
        for (Component line : tip) lines.addAll(font.split(line, 260));
        tipLines = lines;
        g.renderTooltip(font, lines, mx, my);
    }

    /** The lines of the tooltip drawn last, so the recipe picture can sit beside it. */
    private static List<FormattedCharSequence> tipLines = List.of();

    /** The tooltip lines of the cell under the mouse (empty when there is none). */
    static List<FormattedCharSequence> hoveredTooltipLines() {
        return hoverIndex >= 0 && hoverIndex < results.size() ? tipLines : List.of();
    }

    /** The id of the recipe the cell under the mouse crafts its item with, or null. */
    static String hoveredRecipeId() {
        Screen s = McCompat.screen();
        if (s == null || rect(s) == null) return null;
        int index = hoverIndex;
        return index >= 0 && index < results.size() ? results.get(index).id : null;
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        Screen s = event.getScreen();
        if (!enabled(s)) return;
        Rect2i r = rect(s);
        if (r == null || !r.contains((int) event.getMouseX(), (int) event.getMouseY())) return;
        int index = indexAt(s, event.getMouseX(), event.getMouseY());
        if (index >= 0 && event.getButton() <= 1) {
            BookmarkPanel.showRecipes(
                results.get(index).out.copyWithCount(1),
                event.getButton() == 0 ? RecipeIngredientRole.OUTPUT : RecipeIngredientRole.INPUT);
        }
        event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onScroll(ScreenEvent.MouseScrolled.Pre event) {
        Screen s = event.getScreen();
        Rect2i r = enabled(s) ? rect(s) : null;
        if (r == null || !r.contains((int) event.getMouseX(), (int) event.getMouseY())) return;
        scroll -= (int) Math.signum(event.getScrollDeltaY());
        event.setCanceled(true);
    }
}
