package neiaddon.emi;

import dev.emi.emi.api.EmiApi;
import dev.emi.emi.api.recipe.EmiPlayerInventory;
import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.recipe.VanillaEmiRecipeCategories;
import dev.emi.emi.api.recipe.handler.EmiCraftContext;
import dev.emi.emi.api.recipe.handler.EmiRecipeHandler;
import dev.emi.emi.api.recipe.handler.StandardRecipeHandler;
import dev.emi.emi.api.stack.EmiIngredient;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import neiaddon.CraftSlots;
import neiaddon.EmiCompat;
import neiaddon.IntegratedTerminals;
import neiaddon.Lang;
import neiaddon.NeiAddon;
import neiaddon.Rs1Crafting;
import neiaddon.Rs2Crafting;

/**
 * One EMI recipe as a transfer target (see {@link EmiCompat.RecipeHandle}). It shows the recipe in EMI, fills the open
 * crafting grid with EMI's own handler for it, and keeps the JEI recipe it maps to (if any) for the addon's drawings.
 * Failures are logged once per kind and answered with the safe default.
 */
@SuppressWarnings({ "rawtypes", "unchecked" })
final class EmiTarget implements EmiCompat.RecipeHandle {

    private static final String NOT_IN_GRID = "neiaddon.autocraft.why.not_in_grid";
    private static final String FAILED = "neiaddon.autocraft.why.emi_failed";
    private static final String CARRIED = "neiaddon.autocraft.why.carried";

    private static boolean warnedShow;
    private static boolean warnedIcon;
    private static boolean warnedFill;
    /** EMI's filler could not be asked (reflection failed): no recipe is fillable from then on. */
    private static boolean fillBroken;
    /** EMI's handler list could not be asked (reflection failed): no screen has a grid handler from then on. */
    private static boolean gridBroken;
    private static Method firstValidHandler;
    private static Method allHandlers;
    /** The {@link #gridMenu} answer for gridScreen and EMI's reload generation (null: not decided yet). */
    private static Boolean gridAnswer;
    private static AbstractContainerScreen<?> gridScreen;
    private static int gridGeneration = -1;
    /** EMI's handler per recipe id (or recipe, without an id), for the screen in handlersScreen and EMI's reload generation. */
    private static final Map<Object, Optional<EmiRecipeHandler>> handlerCache = new HashMap<>();
    private static AbstractContainerScreen<?> handlersScreen;
    private static int handlersGeneration = -1;
    /** The "not made in this grid" reasons already logged, as "recipe id: reason" (see {@link #noFill}), INFO and debug apart. */
    private static final Set<String> noted = new HashSet<>();
    private static final Set<String> notedDebug = new HashSet<>();
    private static final int MAX_NOTED = 4096;

    static void clearScreenCache() {
        gridScreen = null;
        gridAnswer = null;
        handlersScreen = null;
        handlerCache.clear();
    }

    /** What a fill needs: EMI's handler for the recipe and screen, the inventory, and the craft context. */
    private record Fill(EmiRecipeHandler handler, EmiPlayerInventory inventory, EmiCraftContext context) {}

    private final EmiRecipe recipe;
    private final IRecipeCategory<?> jeiCategory;
    private final Object jeiRecipe;

    EmiTarget(EmiRecipe recipe, IRecipeCategory<?> jeiCategory, Object jeiRecipe) {
        this.recipe = recipe;
        this.jeiCategory = jeiCategory;
        this.jeiRecipe = jeiRecipe;
    }

    @Override
    public void show() {
        try {
            EmiApi.displayRecipe(recipe);
        } catch (RuntimeException | LinkageError e) {
            if (!warnedShow) {
                warnedShow = true;
                NeiAddon.LOGGER.warn("Could not open a recipe in EMI", e);
            }
        }
    }

    @Override
    public IDrawable icon() {
        try {
            return EmiBridge.icon(recipe.getCategory());
        } catch (RuntimeException | LinkageError e) {
            if (!warnedIcon) {
                warnedIcon = true;
                NeiAddon.LOGGER.warn("Could not read the category of an EMI recipe; its icon is left out", e);
            }
            return null;
        }
    }

    @Override
    public boolean canFill(AbstractContainerMenu menu) {
        return canFill(menu, false);
    }

    @Override
    public boolean canFillQuietly(AbstractContainerMenu menu) {
        return canFill(menu, true);
    }

    private boolean canFill(AbstractContainerMenu menu, boolean quiet) {
        try {
            if (!menu.getCarried().isEmpty()) return false;
            Fill fill = prepare(menu, 1, quiet);
            return fill != null && fill.handler().canCraft(filled(fill.handler()), fill.context());
        } catch (RuntimeException | LinkageError e) {
            warnFill(e);
            return false;
        }
    }

    /**
     * Puts one craft into the grid, or as many as fit when {@code max}. EMI adds its batches to what the grid already
     * holds (and its own "fill max" amount overflows when the grid isn't empty), while the addon wants the grid
     * replaced, as JEI does: so the grid is emptied first, then filled with 1 or {@link #MAX_BATCHES} batches. Nothing
     * is filled when the grid could not be emptied (no room in the inventory); what was moved stays in the inventory.
     */
    @Override
    public boolean fill(AbstractContainerMenu menu, boolean max) {
        try {
            // EMI fills nothing while an item is on the cursor: leave the grid as it is then
            if (!menu.getCarried().isEmpty()) return false;
            Fill fill = prepare(menu, 1);
            if (fill == null || !fill.handler().canCraft(filled(fill.handler()), fill.context())) return false;
            if (!clearGrid(fill.handler(), menu)) return false;
            fill = prepare(menu, max ? MAX_BATCHES : 1);
            return fill != null && fill.handler().craft(filled(fill.handler()), fill.context());
        } catch (RuntimeException | LinkageError e) {
            warnFill(e);
            return false;
        }
    }

    /** A full stack in every grid slot: EMI fills no more than a stack holds, so this means "as many as fit". */
    private static final int MAX_BATCHES = 64;

    /**
     * Shift-clicks every grid slot that holds something back into the inventory (the click is applied here at once and
     * sent to the server before EMI's fill), as the addon's click path empties a grid. A standard handler names its grid
     * slots; for another handler the grid is the addon's own ({@link CraftSlots#grid}). False when a slot still holds
     * something afterwards (the inventory had no room for it).
     */
    private static boolean clearGrid(EmiRecipeHandler handler, AbstractContainerMenu menu) {
        List<Slot> slots = handler instanceof StandardRecipeHandler standard
            ? standard.getCraftingSlots(menu)
            : CraftSlots.grid(menu);
        if (slots == null) return true;
        boolean hasItems = false;
        for (Slot slot : slots) {
            if (slot != null && slot.hasItem()) {
                hasItems = true;
                break;
            }
        }
        // Integrated Terminals / RS1 / RS2: QUICK_MOVE is a no-op or leaves tools in the grid; use the terminal's own clear
        if (IntegratedTerminals.isCraftingTab(menu)) return !hasItems || IntegratedTerminals.clearGrid(menu);
        if (Rs1Crafting.isTerminal(menu)) return !hasItems || Rs1Crafting.clearGrid(menu);
        if (Rs2Crafting.isTerminal(menu)) return !hasItems || Rs2Crafting.clearGrid(menu);
        Minecraft mc = Minecraft.getInstance();
        boolean empty = true;
        for (Slot slot : slots) {
            if (slot == null || !slot.hasItem()) continue;
            if (mc.gameMode == null || mc.player == null) return false;
            mc.gameMode.handleInventoryMouseClick(menu.containerId, slot.index, 0, ClickType.QUICK_MOVE, mc.player);
            if (slot.hasItem()) empty = false;
        }
        return empty;
    }

    @Override
    public String whyNot(AbstractContainerMenu menu) {
        try {
            Fill fill = prepare(menu, 1);
            // prepare() is where a broken filler is found, so this is asked after it
            if (fill == null) return Lang.get(fillBroken ? FAILED : NOT_IN_GRID);
            if (!menu.getCarried().isEmpty()) return Lang.get(CARRIED);
            EmiRecipe filled = filled(fill.handler());
            if (fill.handler().canCraft(filled, fill.context())) return null;
            List<Boolean> available = fill.inventory().getCraftAvailability(filled);
            List<EmiIngredient> inputs = filled.getInputs();
            Map<String, Integer> missing = new LinkedHashMap<>();
            for (int i = 0; i < Math.min(available.size(), inputs.size()); i++) {
                EmiIngredient input = inputs.get(i);
                if (!Boolean.FALSE.equals(available.get(i)) || input.isEmpty() || input.getEmiStacks().isEmpty()) continue;
                missing.merge(input.getEmiStacks().get(0).getName().getString(), 1, Integer::sum);
            }
            if (missing.isEmpty()) return Lang.get("neiaddon.autocraft.why.not_enough");
            StringBuilder out = new StringBuilder();
            for (Map.Entry<String, Integer> e : missing.entrySet()) {
                if (out.length() > 0) out.append(", ");
                out.append(e.getKey());
                if (e.getValue() > 1) out.append(" x")
                    .append(e.getValue());
            }
            return Lang.get("neiaddon.autocraft.why.missing", out);
        } catch (RuntimeException | LinkageError e) {
            warnFill(e);
            return Lang.get(FAILED);
        }
    }

    /** What the handler is asked to fill: see {@link EmiBridge#fillRecipe}; Sophisticated's handler takes the entry. */
    private EmiRecipe filled(EmiRecipeHandler handler) {
        return handler.getClass().getName().startsWith(EmiBridge.SPLIT_ENTRIES) ? recipe : EmiBridge.fillRecipe(recipe);
    }

    @Override
    public IRecipeCategory<?> jeiCategory() {
        return jeiCategory;
    }

    @Override
    public Object jeiRecipe() {
        return jeiRecipe;
    }

    /**
     * What a fill needs for the open screen, or null: the screen is not this menu's, or EMI has no handler for the recipe
     * there (or its handler does not support it). Each reason is logged once per recipe (see {@link #noFill}).
     */
    private Fill prepare(AbstractContainerMenu menu, int amount) {
        return prepare(menu, amount, false);
    }

    private Fill prepare(AbstractContainerMenu menu, int amount, boolean quiet) {
        if (fillBroken) return null;
        AbstractContainerScreen screen = EmiApi.getHandledScreen();
        if (screen == null || screen.getMenu() != menu) return noFill("the open screen is not this menu's", true);
        EmiRecipeHandler handler = handlerFor(recipe, screen);
        if (handler == null) return fillBroken ? null : noFill("EMI has no handler for it on this screen", quiet);
        if (!handler.supportsRecipe(recipe)) return noFill("EMI's handler for this screen does not support it", quiet);
        EmiPlayerInventory inventory = handler.getInventory(screen);
        EmiCraftContext context = new EmiCraftContext(screen, inventory, EmiCraftContext.Type.FILL_BUTTON,
            EmiCraftContext.Destination.NONE, amount);
        return new Fill(handler, inventory, context);
    }

    /**
     * Logs why the recipe is not made in the open grid, once per recipe and reason (so never per frame), and gives null.
     * The screen-is-not-ours case is common and only goes to debug, as does every reason the craftables panel's scan
     * finds; the others are INFO, so the log says why a key press or an autocraft run found no grid.
     */
    private Fill noFill(String reason, boolean debug) {
        String id = recipe.getId() == null ? "(no id)" : recipe.getId().toString();
        // a reason the scan sent to debug is still logged at INFO on a key press, and the scan can't fill the INFO set
        Set<String> seen = debug ? notedDebug : noted;
        if (seen.size() < MAX_NOTED && seen.add(id + ": " + reason)) {
            if (debug) NeiAddon.LOGGER.debug("EMI recipe {} is not made in this crafting grid: {}", id, reason);
            else NeiAddon.LOGGER.info("EMI recipe {} is not made in this crafting grid: {}", id, reason);
        }
        return null;
    }

    /**
     * EMI's handler for the recipe on this screen (the one EMI's own fill button uses), or null. Cached per recipe id and
     * screen; the cache is dropped when the screen object or EMI's reload generation changes. A null answer is cached too.
     */
    static EmiRecipeHandler handlerFor(EmiRecipe recipe, AbstractContainerScreen screen) {
        if (fillBroken) return null;
        int generation = EmiCompat.generation();
        if (screen != handlersScreen || generation != handlersGeneration) {
            handlerCache.clear();
            handlersScreen = screen;
            handlersGeneration = generation;
        }
        Object key = recipe.getId() != null ? recipe.getId() : recipe;
        Optional<EmiRecipeHandler> cached = handlerCache.get(key);
        if (cached != null) return cached.orElse(null);
        EmiRecipeHandler found = firstValidHandler(recipe, screen);
        if (!fillBroken) handlerCache.put(key, Optional.ofNullable(found));
        return found;
    }

    /** Whether EMI's handler for the recipe on this screen supports it: what the addon's recipe lists check. */
    static boolean fillableOn(EmiRecipe recipe, AbstractContainerScreen screen) {
        EmiRecipeHandler handler = handlerFor(recipe, screen);
        return handler != null && handler.supportsRecipe(recipe);
    }

    /**
     * Whether the open screen, when it is this menu's, has an EMI grid: a standard handler that names grid slots for the menu
     * and supports one of EMI's crafting recipes. EMI's result slot then takes the grid's crafts. A furnace's cooking handler
     * fails the crafting test, so its output is not used. The answer is kept per screen and EMI reload generation, and not
     * kept while EMI has no crafting recipes yet. False after one failure, always.
     */
    static boolean gridMenu(AbstractContainerMenu menu) {
        if (gridBroken) return false;
        AbstractContainerScreen<?> screen = EmiApi.getHandledScreen();
        if (screen == null || screen.getMenu() != menu) return false;
        int generation = EmiCompat.generation();
        if (screen != gridScreen || generation != gridGeneration) {
            gridAnswer = null;
            gridScreen = screen;
            gridGeneration = generation;
        }
        if (gridAnswer != null) return gridAnswer;
        try {
            Boolean found = findGrid(screen, menu);
            if (found == null) return false;
            gridAnswer = found;
            return found;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            gridBroken = true;
            NeiAddon.LOGGER.warn("Could not ask EMI for its crafting handlers; its grids are not used as transfer targets", e);
            return false;
        }
    }

    /** The {@link #gridMenu} answer for the screen; null when EMI has no crafting recipes yet (nothing is decided then). */
    private static Boolean findGrid(AbstractContainerScreen<?> screen, AbstractContainerMenu menu)
        throws ReflectiveOperationException {
        if (allHandlers == null) {
            allHandlers = Class.forName("dev.emi.emi.registry.EmiRecipeFiller")
                .getMethod("getAllHandlers", AbstractContainerScreen.class);
        }
        if (!(allHandlers.invoke(null, screen) instanceof List<?> handlers)) return false;
        List<EmiRecipe> crafting = EmiApi.getRecipeManager()
            .getRecipes(VanillaEmiRecipeCategories.CRAFTING);
        if (crafting == null || crafting.isEmpty()) return null;
        for (Object o : handlers) {
            if (!(o instanceof StandardRecipeHandler handler)) continue;
            List<?> grid = handler.getCraftingSlots(menu);
            if (grid == null || grid.isEmpty()) continue;
            for (EmiRecipe r : crafting) {
                if (handler.supportsRecipe(r)) return true;
            }
        }
        return false;
    }

    /** EMI's first handler for the recipe on this screen, which EMI's own fill button uses; found by reflection (cached). */
    private static EmiRecipeHandler firstValidHandler(EmiRecipe recipe, AbstractContainerScreen screen) {
        try {
            if (firstValidHandler == null) {
                firstValidHandler = Class.forName("dev.emi.emi.registry.EmiRecipeFiller")
                    .getMethod("getFirstValidHandler", EmiRecipe.class, AbstractContainerScreen.class);
            }
            return (EmiRecipeHandler) firstValidHandler.invoke(null, recipe, screen);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fillBroken = true;
            warnFill(e);
            return null;
        }
    }

    /** One warning for the first fill failure; later failures are answered quietly with the safe default. */
    private static void warnFill(Throwable e) {
        if (!warnedFill) {
            warnedFill = true;
            NeiAddon.LOGGER.warn("Could not fill the crafting grid from EMI's recipes; they are not fillable from the addon", e);
        }
    }
}
