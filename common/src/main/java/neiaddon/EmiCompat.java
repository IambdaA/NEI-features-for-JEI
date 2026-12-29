package neiaddon;

import neiaddon.event.ClientTickEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import neiaddon.event.EventPriority;
import neiaddon.event.ScreenEvent;
import neiaddon.event.SubscribeEvent;
import neiaddon.platform.Platform;

/**
 * The addon's side of EMI, another recipe viewer on top of JEI. EMI is optional, so this class uses no EMI types: the
 * EMI plugin (in the emi package, the only code that touches EMI) sets {@link #hooks} and asks {@link #areas} for the
 * screen areas EMI keeps its sidebars out of. Under EMI the recipe lookups also ask EMI for the recipes JEI does not
 * have (see {@link #recipesFor} and {@link #find}).
 */
public final class EmiCompat {

    /** What the EMI plugin answers for the addon. */
    public interface Hooks {

        boolean cheatMode();

        /** EMI's own give packet for {@code count} of the stack (#36), onto the cursor when toCursor; false when the server has no EMI on it. */
        boolean giveEmi(ItemStack stack, long count, boolean toCursor);

        /** Sets the cursor stack through EMI's own packet (CreateItemC2SPacket mode 1; empty deletes it). False when unavailable. */
        boolean setCursorEmi(ItemStack stack);

        /** The item of EMI's item list (an index or favorites sidebar stack) under the point, empty when none or not an item. */
        ItemStack sidebarStackAt(int x, int y);

        /** Whether EMI shows its own tooltip at the point (the stack under the mouse, as EMI's tooltip finds it). */
        boolean tooltipAt(int x, int y);

        /** Whether EMI has a crafting-grid handler for the open screen, when that screen is this menu's. */
        boolean craftingMenu(AbstractContainerMenu menu);

        /** Every EMI recipe that makes the stack (an item, or a fluid carrier), as shapes; empty when there are none. */
        List<RecipeShape> recipesFor(ItemStack stack);

        /** Every EMI recipe that takes the stack as an input, with its shape and handle; empty when there are none. */
        List<Found> recipesUsing(ItemStack stack);

        /** The EMI recipe with this addon recipe id, as a shape carrying recipeId and a handle, or null. hint = an item it makes. */
        Found find(String recipeId, ItemStack hint);

        /** EMI's picture of the EMI recipe with this addon recipe id (for a recipe JEI has no layout of), or null. hint = an item it makes. */
        Picture picture(String recipeId, ItemStack hint);

        /** Whether EMI has finished loading its recipes. */
        boolean loaded();

        /** The name of the EMI category with this id, or null when EMI has none. */
        String categoryName(String id);

        /** The icon of the EMI category with this id, or null when EMI has none. */
        IDrawable categoryIcon(String id);

        /** Drops the stack (an item, or a fluid carrier) on a target of the open screen through EMI's drag-and-drop handlers; true when one took it. */
        boolean dropStack(Screen screen, ItemStack stack, int x, int y);

        /** Draws EMI's drop targets of the open screen for a stack (an item, or a fluid carrier) as when EMI's list drags it; true when EMI drew. */
        boolean renderDropTargets(Screen screen, ItemStack stack, GuiGraphics g, int mouseX, int mouseY, float delta);

        /** Clears screen-scoped caches on the EMI side when a screen closes or changes. */
        default void clearScreenCache() {}

        /** EMI's player-set default recipe of the item (a stack; a fluid carrier for a fluid), as the addon's recipe id; null when there is none. EMI's built-in defaults do not count. */
        String defaultRecipe(ItemStack item);

        /** The item id (see {@link FluidStacks}) whose EMI default recipe is the one with this addon recipe id, or null. */
        String defaultItemOf(String recipeId);

        /** Makes the EMI recipe with this addon recipe id the default of the item; false when EMI has no such recipe. hint = an item it makes. */
        boolean setDefault(ItemStack item, String recipeId, ItemStack hint);

        /** Removes EMI's player-set default recipe of the item, when it has the addon recipe id onlyRecipeId (any when null). */
        void clearDefault(ItemStack item, String onlyRecipeId);

        /** Removes the player-set default of every other output of the recipe (not keepItemId) that has this recipe. */
        void clearOtherDefaults(String recipeId, String keepItemId);

        /**
         * Once per client tick: the EMI favorites added since the last tick become bookmarks when panelShown (and are
         * removed from EMI's favorites); otherwise they stay EMI's. Favorites with a recipe context are left alone.
         * panelPending: the panel will show but hasn't been laid out yet, so new favorites wait for a later tick.
         */
        void favoritesTick(boolean panelShown, boolean panelPending);

        /** Opens EMI's recipe screen for the item: its recipes (recipes true) or the recipes that use it. */
        void showStack(ItemStack stack, boolean recipes);

        /** Sets EMI's search bar text. */
        void setSearchText(String text);
    }

    /** One EMI recipe as a transfer target. Implementations never throw. */
    public interface RecipeHandle {
        /** Opens the recipe in EMI's recipe screen. */
        void show();

        /** EMI's category icon, or null. */
        IDrawable icon();

        /** Whether EMI can fill the open screen's grid with one craft now. */
        boolean canFill(AbstractContainerMenu menu);

        /** The same for a background scan (the craftables panel): why it can't is logged at debug only. */
        default boolean canFillQuietly(AbstractContainerMenu menu) {
            return canFill(menu);
        }

        /** Fills the grid (max: as many crafts as fit); true when done. */
        boolean fill(AbstractContainerMenu menu, boolean max);

        /** Null when canFill, else a short reason for the player. */
        String whyNot(AbstractContainerMenu menu);

        /** The JEI recipe category this EMI recipe maps to, or null (also null for recipes built from EMI's own data). */
        IRecipeCategory<?> jeiCategory();

        /** The JEI recipe this EMI recipe maps to, or null (also null for recipes built from EMI's own data). */
        Object jeiRecipe();
    }

    /** An EMI recipe found for an addon recipe id: its shape, and the handle that shows and fills it. */
    public record Found(RecipeShape shape, RecipeHandle handle) {}

    /** EMI's drawing of one recipe (its box, border included), for a bookmark's tooltip. Implementations never throw. */
    public interface Picture {

        int width();

        int height();

        /** Draws the box with its top left corner at (x, y). */
        void draw(GuiGraphics g, int x, int y);

        /** True once drawing has failed; the picture then draws nothing and should not be shown. */
        boolean broken();
    }

    /**
     * The addon's buttons on EMI's recipe screen (see {@link #recipeScreen}). The screen is EMI's internal class, so the
     * hooks are called from the addon's own screen events, after the screen is drawn. Implementations never throw.
     */
    public interface RecipeScreenHooks {

        /** Draws the buttons over EMI's recipe screen (after the screen is drawn), with the mouse at this point. */
        void render(Screen screen, GuiGraphics g, int mouseX, int mouseY);

        /** A mouse press on EMI's recipe screen: true when one of the buttons took it (the click is then not EMI's). */
        boolean click(Screen screen, double mouseX, double mouseY, int button);

        /** Everything the recipe slot under the point accepts, read from EMI's slot widgets (no heart needed); empty when none. */
        List<RecipeShape.Alt> altsAt(Screen screen, int mouseX, int mouseY);

        /** The addon's own buttons drawn in the last frame, as "hearts=N trees=M" (for the driver's checks). */
        String drawn();
    }

    /**
     * The recipe search field on EMI's recipe screen: it narrows the recipes EMI shows (see {@link RecipeScreenHooks} for
     * the buttons). The hooks are called from the addon's own events, only on EMI's recipe screen. Implementations never throw.
     */
    public interface RecipeSearchHooks {

        /** Once per client tick, with the screen that is open: indexes and applies the search when it is due. */
        void tick(Screen screen);

        /** Draws the field and its button over EMI's recipe screen (after the screen is drawn). */
        void render(Screen screen, GuiGraphics g, int mouseX, int mouseY);

        /** A mouse press: true when the field or its button took it (the click is then not EMI's). */
        boolean click(Screen screen, double mouseX, double mouseY, int button);

        /** A key press: true when the focused field took it (the key is then not EMI's). */
        boolean key(Screen screen, int keyCode);

        /** A typed character: true when the focused field took it (the character is then not EMI's). */
        boolean typed(Screen screen, int codePoint);

        /** The screen is about to be replaced: its recipes go back to the whole lookup before EMI keeps it in its history. */
        void leaving(Screen screen);
    }

    /**
     * Where EMI has put its own widgets on the open screen, read from EMI's internals (see {@link #layout}), so the
     * addon's quantity field and buttons line up with them. Areas are in GUI coordinates; null when EMI shows none.
     */
    public interface LayoutHooks {

        /** EMI's item list (the item grid of the sidebar that holds the search results), or null. */
        Rect2i index();

        /** EMI's search box, or null when it is hidden. */
        Rect2i search();

        /** EMI's own buttons in the bottom-left corner (its settings and recipe tree buttons) that are shown, left to right. */
        List<Rect2i> buttons();

        /** #61: hides EMI's settings and tree buttons; this addon's N button leads to EMI's settings and its own tree replaces EMI's. */
        void hideSettingsButton();

        /** Where EMI's settings button is (shown or not): the place N takes now that EMI's two buttons are hidden, or null. */
        Rect2i firstSlot();
    }

    /** EMI's recipe screen, matched by its class name (EMI's class is not part of this addon's API). */
    private static final String EMI_RECIPE_SCREEN = "dev.emi.emi.screen.RecipeScreen";

    /** Set by the EMI plugin when EMI is installed; null otherwise. */
    public static volatile RecipeScreenHooks recipeScreen;

    /** Set by the EMI plugin when EMI is installed; null otherwise. */
    public static volatile RecipeSearchHooks recipeSearch;

    /** Set by the EMI plugin when EMI is installed; null otherwise. */
    public static volatile Hooks hooks;

    /** Set by the EMI plugin when EMI is installed; null otherwise, and for good after one failure. */
    public static volatile LayoutHooks layout;

    /**
     * Whether the EMI plugin's drag-and-drop handler for the bookmark panel is registered and working. While it is, EMI takes
     * the drops onto the panel and draws the drop targets, so JEI's own panel targets stand aside; false otherwise (also
     * after that handler fails, so JEI's targets take over again).
     */
    public static volatile boolean panelDropLive;

    /**
     * Counts the EMI reloads: the EMI plugin calls {@link #reloaded} when one starts (EMI's loading thread) and
     * {@link #loading} when it sees one end (game thread). A lost increment between the two still changes the number.
     */
    private static volatile int generation;

    private static boolean failed;
    private static boolean recipesFailed;
    /** Whether EMI is installed, once known (see {@link #installed()}). */
    private static volatile Boolean installed;
    /** Whether EMI was loading at the last check (see {@link #loading}). */
    private static volatile boolean wasLoading;
    private static final boolean[] warnedAreas = new boolean[4];
    private static boolean warnedRender;
    private static boolean tooltipFailed;
    private static boolean craftingFailed;
    private static boolean warnedClick;
    private static boolean warnedSearchTick;
    private static boolean warnedSearchRender;
    private static boolean warnedSearchClick;
    private static boolean warnedSearchKey;
    private static boolean warnedSearchTyped;
    private static boolean warnedSearchLeaving;

    private EmiCompat() {}

    /** Called when an EMI reload starts (by the EMI plugin) and when one is seen to end (by {@link #loading}). */
    public static void reloaded() {
        generation++;
    }

    /** How many times EMI has reloaded; a changed number means EMI's recipes may differ now. */
    public static int generation() {
        return generation;
    }

    public static boolean present() {
        return hooks != null;
    }

    /**
     * Whether EMI shows a tooltip at the point. The addon's overlays that draw near the mouse use this to stand clear of
     * it (the preview). False without EMI, and after one failure (logged once).
     */
    public static boolean emiTooltipAt(int x, int y) {
        Hooks h = hooks;
        if (h == null || tooltipFailed) return false;
        try {
            return h.tooltipAt(x, y);
        } catch (RuntimeException | LinkageError e) {
            tooltipFailed = true;
            NeiAddon.LOGGER.warn("Could not ask EMI for its tooltip; the preview stops checking it", e);
            return false;
        }
    }

    /**
     * Whether EMI has a crafting-grid handler for the open screen, when that screen is this menu's. A result slot of such a
     * menu can take the grid's crafts as a JEI transfer would. False without EMI, and after one failure (logged once).
     */
    public static boolean emiCraftingMenu(AbstractContainerMenu menu) {
        Hooks h = hooks;
        if (h == null || craftingFailed) return false;
        try {
            return h.craftingMenu(menu);
        } catch (RuntimeException | LinkageError e) {
            craftingFailed = true;
            NeiAddon.LOGGER.warn("Could not ask EMI for its crafting handlers; its grids are not used as transfer targets", e);
            return false;
        }
    }

    /**
     * Whether EMI is installed, known from the start of the game (unlike {@link #present()}, which waits for EMI to load the
     * addon's plugin). EMI then shows its own item list instead of JEI's, so the features built on JEI's list stand aside.
     */
    public static boolean installed() {
        Boolean known = installed;
        if (known != null) return known;
        try {
            known = present() || Platform.get()
                .modDisplayName("emi")
                .isPresent();
        } catch (RuntimeException | LinkageError e) {
            // the loader's entry point has not run yet, or its mod list is not ready: ask again later
            return present();
        }
        installed = known;
        return known;
    }

    /** Whether TooManyRecipeViewers (EMI running JEI's plugins) is installed; cached once the loader can answer. */
    private static volatile Boolean tmrv;

    /**
     * Whether TooManyRecipeViewers is installed. It gives the addon JEI's API but none of JEI's screens, so the lookups
     * that read JEI's list overlay, lookup history and bookmark list stand aside instead of warning.
     */
    public static boolean tmrv() {
        Boolean known = tmrv;
        if (known != null) return known;
        try {
            known = Platform.get()
                .modDisplayName("toomanyrecipeviewers")
                .isPresent();
        } catch (RuntimeException | LinkageError e) {
            // the loader's mod list is not ready yet: ask again later
            return false;
        }
        tmrv = known;
        if (known) NeiAddon.LOGGER.info("TooManyRecipeViewers found: JEI's item list, lookup history and bookmark list are not there, the addon uses EMI's");
        return known;
    }

    private static boolean altsAtFailed;

    /**
     * The alternatives of the slot of EMI's recipe screen under the point, read straight from EMI's slot widgets, so it works
     * for a recipe that got no heart. Empty without EMI, off its recipe screen, and for good after one failure (logged once).
     */
    public static List<RecipeShape.Alt> recipeSlotAlts(Screen screen, int x, int y) {
        RecipeScreenHooks h = recipeScreen;
        if (h == null || altsAtFailed || !isRecipeScreen(screen)) return List.of();
        try {
            List<RecipeShape.Alt> alts = h.altsAt(screen, x, y);
            return alts == null ? List.of() : alts;
        } catch (RuntimeException | LinkageError e) {
            altsAtFailed = true;
            NeiAddon.LOGGER.warn("Could not read the slot under the mouse on EMI's recipe screen; the ingredient list there needs a heart", e);
            return List.of();
        }
    }

    /** EMI's item list, or null (no EMI, no list shown, or the layout could not be read). */
    public static Rect2i indexArea() {
        LayoutHooks h = layout;
        if (h == null) return null;
        try {
            return h.index();
        } catch (RuntimeException | LinkageError e) {
            layoutFailed(e);
            return null;
        }
    }

    /** EMI's search box, or null (no EMI, hidden, or the layout could not be read). */
    public static Rect2i searchArea() {
        LayoutHooks h = layout;
        if (h == null) return null;
        try {
            return h.search();
        } catch (RuntimeException | LinkageError e) {
            layoutFailed(e);
            return null;
        }
    }

    /** EMI's bottom-left buttons that are shown, left to right; empty without EMI or when the layout could not be read. */
    public static List<Rect2i> buttonAreas() {
        LayoutHooks h = layout;
        if (h == null) return List.of();
        try {
            return h.buttons();
        } catch (RuntimeException | LinkageError e) {
            layoutFailed(e);
            return List.of();
        }
    }

    /** Where EMI's first bottom-left button sits, shown or hidden; null without EMI or when the layout could not be read. */
    public static Rect2i buttonSlot() {
        LayoutHooks h = layout;
        if (h == null) return null;
        try {
            return h.firstSlot();
        } catch (RuntimeException | LinkageError e) {
            layoutFailed(e);
            return null;
        }
    }

    /** The addon's own heart and tree buttons drawn on EMI's recipe screen in the last frame ("hearts=N trees=M"). */
    public static String recipeButtonsDrawn() {
        RecipeScreenHooks h = recipeScreen;
        return h == null ? "none" : h.drawn();
    }

    private static boolean settingsFailed;

    /** Opens EMI's own settings screen over {@code parent}; false (with one log warning) when EMI's screen is not there. */
    public static boolean openSettings(Screen parent) {
        try {
            Object screen = Class.forName("dev.emi.emi.screen.ConfigScreen")
                .getConstructor(Screen.class)
                .newInstance(parent);
            McCompat.setScreen((Screen) screen);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (!settingsFailed) {
                settingsFailed = true;
                NeiAddon.LOGGER.warn("Could not open EMI's settings screen", e);
            }
            return false;
        }
    }

    /** #61: keeps EMI's own settings button hidden (called every tick); the "EMI Settings" row of NEI Options replaces it. */
    public static void hideSettingsButton() {
        LayoutHooks h = layout;
        if (h == null) return;
        try {
            h.hideSettingsButton();
        } catch (RuntimeException | LinkageError e) {
            layoutFailed(e);
        }
    }

    private static boolean defaultsFailed;

    /**
     * Whether EMI's default recipes can be read now: EMI is there, its recipes are loaded and the defaults have not failed.
     * Without it, an item with no EMI default may still have one, so the favorites file must not be trusted to be
     * out of date (see {@link Favorites}).
     */
    public static boolean defaultsReady() {
        return hooks != null && !defaultsFailed && !loading();
    }

    /** EMI's default recipe of the item, as the addon's recipe id; null when EMI has none (or is not ready). */
    public static String defaultRecipe(ItemStack item) {
        Hooks h = hooks;
        if (h == null || !defaultsReady()) return null;
        try {
            return h.defaultRecipe(item);
        } catch (RuntimeException | LinkageError e) {
            defaultsFailed(e);
            return null;
        }
    }

    /** The item id whose EMI default recipe is the one with this addon recipe id; null when there is none (or EMI is not ready). */
    public static String defaultItemOf(String recipeId) {
        Hooks h = hooks;
        if (h == null || !defaultsReady()) return null;
        try {
            return h.defaultItemOf(recipeId);
        } catch (RuntimeException | LinkageError e) {
            defaultsFailed(e);
            return null;
        }
    }

    /** Makes the EMI recipe with this addon id the default of the item; false when EMI has no such recipe or cannot take it. */
    public static boolean setDefault(ItemStack item, String recipeId, ItemStack hint) {
        Hooks h = hooks;
        if (h == null || defaultsFailed || loading()) return false;
        try {
            return h.setDefault(item, recipeId, hint);
        } catch (RuntimeException | LinkageError e) {
            defaultsFailed(e);
            return false;
        }
    }

    /** Removes EMI's player-set default of the item, when it is the one with this addon id (any when null). Not while EMI loads. */
    public static void clearDefault(ItemStack item, String onlyRecipeId) {
        Hooks h = hooks;
        if (h == null || defaultsFailed || loading()) return;
        try {
            h.clearDefault(item, onlyRecipeId);
        } catch (RuntimeException | LinkageError e) {
            defaultsFailed(e);
        }
    }

    /** Removes the player-set defaults of the recipe's other outputs (not keepItemId). Not while EMI loads. */
    public static void clearOtherDefaults(String recipeId, String keepItemId) {
        Hooks h = hooks;
        if (h == null || defaultsFailed || loading()) return;
        try {
            h.clearOtherDefaults(recipeId, keepItemId);
        } catch (RuntimeException | LinkageError e) {
            defaultsFailed(e);
        }
    }

    /** EMI's default recipes are not used from now on; one warning is logged. */
    private static void defaultsFailed(Throwable e) {
        if (!defaultsFailed) {
            defaultsFailed = true;
            NeiAddon.LOGGER.warn("Could not read or change EMI's default recipes; the favorites file is used alone", e);
        }
    }

    /** One warning, then the addon's widgets keep their own places next to EMI. */
    private static void layoutFailed(Throwable e) {
        layout = null;
        NeiAddon.LOGGER.warn("Could not read where EMI put its item list and buttons; the quantity field and the N/S buttons keep their own places", e);
    }

    /** EMI's cheat mode; false without EMI, and for good after one failure (one warning is logged). */
    public static boolean cheatMode() {
        Hooks h = hooks;
        if (h == null || failed) return false;
        try {
            return h.cheatMode();
        } catch (RuntimeException | LinkageError e) {
            failed = true;
            NeiAddon.LOGGER.warn("Could not read EMI's cheat mode; it counts as off", e);
            return false;
        }
    }

    private static boolean giveEmiFailed;

    /**
     * Gives through EMI's own give packet (#36): its server takes it for operators and creative players
     * only, whatever EMI's setting says. {@code toCursor}: one stack onto the cursor, else into the inventory (JEI's give
     * mode, see JeiGive). False without EMI, when the server has no EMI on it (EMI's own Ctrl + click
     * gives nothing there either), and for good after one failure (one warning is logged).
     */
    public static boolean giveEmi(ItemStack stack, long count, boolean toCursor) {
        Hooks h = hooks;
        if (h == null || giveEmiFailed) return false;
        try {
            return h.giveEmi(stack, count, toCursor);
        } catch (RuntimeException | LinkageError e) {
            giveEmiFailed = true;
            NeiAddon.LOGGER.warn("Could not give through EMI; the give keeps JEI's way", e);
            return false;
        }
    }

    /**
     * Sets the cursor stack through EMI's own packet (mode 1): non-empty replaces the cursor, empty deletes it.
     * False without EMI, when the server has no EMI on it, and for good after one failure (one warning is logged).
     */
    public static boolean setCursorEmi(ItemStack stack) {
        Hooks h = hooks;
        if (h == null || giveEmiFailed) return false;
        try {
            return h.setCursorEmi(stack == null ? ItemStack.EMPTY : stack);
        } catch (RuntimeException | LinkageError e) {
            giveEmiFailed = true;
            NeiAddon.LOGGER.warn("Could not update the cursor through EMI; cursor actions keep JEI's way", e);
            return false;
        }
    }

    /** Sets EMI's search bar text; no-op without EMI or after a failure. */
    public static void setSearchText(String text) {
        Hooks h = hooks;
        if (h == null) return;
        try {
            h.setSearchText(text == null ? "" : text);
        } catch (RuntimeException | LinkageError e) {
            NeiAddon.LOGGER.warn("Could not set EMI's search text", e);
        }
    }

    private static boolean sidebarFailed;

    /**
     * The item of EMI's item list under the point (GUI coordinates), empty without EMI, when no sidebar stack is there, or
     * when it is not an item. Off for good after one failure (one warning is logged).
     */
    public static ItemStack sidebarStackAt(int x, int y) {
        Hooks h = hooks;
        if (h == null || sidebarFailed) return ItemStack.EMPTY;
        try {
            ItemStack stack = h.sidebarStackAt(x, y);
            return stack == null ? ItemStack.EMPTY : stack;
        } catch (RuntimeException | LinkageError e) {
            sidebarFailed = true;
            NeiAddon.LOGGER.warn("Could not ask EMI which item list stack is under the mouse; clicks on EMI's list are left to EMI", e);
            return ItemStack.EMPTY;
        }
    }

    private static boolean dropFailed;

    /**
     * Drops a stack that was dragged out of the bookmark panel on a target of the open screen through EMI's own drag-and-drop
     * handlers (the slots other mods let EMI's item list drop on). False without EMI, when no handler takes it, and for good
     * after one failure (one warning is logged).
     */
    public static boolean dropStack(Screen screen, ItemStack stack, int x, int y) {
        Hooks h = hooks;
        if (h == null || dropFailed) return false;
        try {
            return h.dropStack(screen, stack, x, y);
        } catch (RuntimeException | LinkageError e) {
            dropFailed = true;
            NeiAddon.LOGGER.warn("Could not drop a bookmark through EMI's drag and drop; only JEI's drop targets are used", e);
            return false;
        }
    }

    private static boolean renderFailed;

    /**
     * Draws EMI's drop targets of the open screen for a stack dragged out of the bookmark panel, as EMI draws them for a drag
     * from its own list (see {@link Hooks#renderDropTargets}). False without EMI, when EMI draws nothing, and for good after
     * one failure (one warning is logged).
     */
    public static boolean renderDropTargets(Screen screen, ItemStack stack, GuiGraphics g, int mouseX, int mouseY, float delta) {
        Hooks h = hooks;
        if (h == null || renderFailed || screen == null) return false;
        try {
            return h.renderDropTargets(screen, stack, g, mouseX, mouseY, delta);
        } catch (RuntimeException | LinkageError e) {
            renderFailed = true;
            NeiAddon.LOGGER.warn("Could not draw EMI's drop targets for a bookmark drag; the addon draws its own targets from now on", e);
            return false;
        }
    }

    private static boolean favoritesFailed;
    private static boolean showFailed;

    /**
     * Opens EMI's own recipe screen for an item (EmiApi.displayRecipes / displayUses). True when the screen changed, false
     * without EMI, after a failure (one warning), or when EMI had nothing to open.
     */
    public static boolean showStack(ItemStack stack, boolean recipes) {
        Hooks h = hooks;
        if (h == null || showFailed || stack.isEmpty() || !recipesAvailable() || loading()) return false;
        Screen before = McCompat.screen();
        try {
            h.showStack(stack, recipes);
        } catch (RuntimeException | LinkageError e) {
            showFailed = true;
            NeiAddon.LOGGER.warn("Could not open EMI's recipe screen for an item", e);
            return false;
        }
        return McCompat.screen() != before;
    }

    /**
     * Turns the EMI favorites added since the last tick into bookmarks while the bookmark panel is shown (see
     * {@link Hooks#favoritesTick}). Not while EMI loads. A failure turns it off for good (one warning is logged).
     */
    static void favoritesTick(boolean panelShown, boolean panelPending) {
        Hooks h = hooks;
        if (h == null || favoritesFailed || !recipesAvailable() || loading()) return;
        try {
            h.favoritesTick(panelShown, panelPending);
        } catch (RuntimeException | LinkageError e) {
            favoritesFailed = true;
            NeiAddon.LOGGER.warn("Could not turn EMI favorites into bookmarks; A over EMI's lists makes EMI favorites again", e);
        }
    }

    /** Whether EMI's recipes can be read: EMI is there and reading them has not failed. */
    public static boolean recipesAvailable() {
        return hooks != null && !recipesFailed;
    }

    /**
     * Whether EMI is still loading its recipes (then the addon must not cache an answer yet). The end of a load counts as
     * a reload, so the caches made while it loaded are dropped.
     */
    public static boolean loading() {
        if (!recipesAvailable()) return false;
        try {
            boolean now = !hooks.loaded();
            if (wasLoading && !now) reloaded();
            wasLoading = now;
            return now;
        } catch (RuntimeException | LinkageError e) {
            recipesFailed(e);
            return false;
        }
    }

    /** Every EMI recipe that makes the stack, as shapes; null when EMI's recipes cannot be used right now. */
    public static List<RecipeShape> recipesFor(ItemStack stack) {
        if (!recipesAvailable() || loading()) return null;
        try {
            return hooks.recipesFor(stack);
        } catch (RuntimeException | LinkageError e) {
            recipesFailed(e);
            return null;
        }
    }

    /** Every EMI recipe that takes the stack as an input, or null when EMI's recipes cannot be used right now. */
    public static List<Found> recipesUsing(ItemStack stack) {
        if (!recipesAvailable() || loading()) return null;
        try {
            return hooks.recipesUsing(stack);
        } catch (RuntimeException | LinkageError e) {
            recipesFailed(e);
            return null;
        }
    }

    /** The EMI recipe with this addon recipe id, or null (also when EMI's recipes cannot be used right now). */
    public static Found find(String recipeId, ItemStack hint) {
        if (!recipesAvailable() || loading()) return null;
        try {
            return hooks.find(recipeId, hint);
        } catch (RuntimeException | LinkageError e) {
            recipesFailed(e);
            return null;
        }
    }

    private static boolean pictureFailed;

    /** True once {@link #picture} has failed; pictures cached before that must not be shown any more. */
    public static boolean picturesFailed() {
        return pictureFailed;
    }

    /**
     * EMI's picture of the EMI recipe with this addon recipe id, or null when EMI has none or its recipes cannot be used right
     * now. A failure turns EMI's pictures off for good (one warning is logged).
     */
    public static Picture picture(String recipeId, ItemStack hint) {
        Hooks h = hooks;
        if (h == null || pictureFailed || !recipesAvailable() || loading()) return null;
        try {
            return h.picture(recipeId, hint);
        } catch (RuntimeException | LinkageError e) {
            pictureFailed = true;
            NeiAddon.LOGGER.warn("Could not draw an EMI recipe in the bookmark tooltip; EMI pictures are off from now on", e);
            return null;
        }
    }

    /** The name of the EMI category with this id, or null (also when EMI's recipes cannot be used right now). */
    public static String categoryName(String id) {
        if (!recipesAvailable() || loading()) return null;
        try {
            return hooks.categoryName(id);
        } catch (RuntimeException | LinkageError e) {
            recipesFailed(e);
            return null;
        }
    }

    /** The icon of the EMI category with this id, or null (also when EMI's recipes cannot be used right now). */
    public static IDrawable categoryIcon(String id) {
        if (!recipesAvailable() || loading()) return null;
        try {
            return hooks.categoryIcon(id);
        } catch (RuntimeException | LinkageError e) {
            recipesFailed(e);
            return null;
        }
    }

    /** Is {@code s} EMI's recipe screen? (By class name: EMI's class is not part of this addon's API.) */
    public static boolean isRecipeScreen(Screen s) {
        return s != null && s.getClass()
            .getName()
            .equals(EMI_RECIPE_SCREEN);
    }

    /**
     * Draws the addon's buttons over EMI's recipe screen, after the screen is drawn: the hearts, then the recipe search
     * (so the field and its tooltip are on top). One warning per kind if either fails.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onRender(ScreenEvent.Render.Post event) {
        Screen screen = event.getScreen();
        if (!isRecipeScreen(screen)) return;
        RecipeScreenHooks hooks = recipeScreen;
        if (hooks != null) {
            try {
                hooks.render(screen, event.getGuiGraphics(), event.getMouseX(), event.getMouseY());
            } catch (RuntimeException | LinkageError e) {
                if (!warnedRender) {
                    warnedRender = true;
                    NeiAddon.LOGGER.warn("Could not draw the favorite hearts on EMI's recipe screen", e);
                }
            }
        }
        RecipeSearchHooks search = recipeSearch;
        if (search != null) {
            try {
                search.render(screen, event.getGuiGraphics(), event.getMouseX(), event.getMouseY());
            } catch (RuntimeException | LinkageError e) {
                if (!warnedSearchRender) {
                    warnedSearchRender = true;
                    NeiAddon.LOGGER.warn("Could not draw the recipe search on EMI's recipe screen", e);
                }
            }
        }
    }

    /**
     * A click on EMI's recipe screen goes to the recipe search first, then to the addon's hearts; one warning per kind if
     * either fails.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onClick(ScreenEvent.MouseButtonPressed.Pre event) {
        Screen screen = event.getScreen();
        if (!isRecipeScreen(screen)) return;
        RecipeSearchHooks search = recipeSearch;
        if (search != null) {
            try {
                if (search.click(screen, event.getMouseX(), event.getMouseY(), event.getButton())) {
                    event.setCanceled(true);
                    return;
                }
            } catch (RuntimeException | LinkageError e) {
                if (!warnedSearchClick) {
                    warnedSearchClick = true;
                    NeiAddon.LOGGER.warn("Could not click the recipe search on EMI's recipe screen", e);
                }
            }
        }
        RecipeScreenHooks hooks = recipeScreen;
        if (hooks == null) return;
        try {
            if (hooks.click(screen, event.getMouseX(), event.getMouseY(), event.getButton())) {
                event.setCanceled(true);
            }
        } catch (RuntimeException | LinkageError e) {
            if (!warnedClick) {
                warnedClick = true;
                NeiAddon.LOGGER.warn("Could not click the favorite hearts on EMI's recipe screen", e);
            }
        }
    }

    /** A key on EMI's recipe screen goes to the focused recipe search field first; one warning if that fails. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    static void onKey(ScreenEvent.KeyPressed.Pre event) {
        Screen screen = event.getScreen();
        RecipeSearchHooks search = recipeSearch;
        if (search == null || !isRecipeScreen(screen)) return;
        try {
            if (search.key(screen, event.getKeyCode())) event.setCanceled(true);
        } catch (RuntimeException | LinkageError e) {
            if (!warnedSearchKey) {
                warnedSearchKey = true;
                NeiAddon.LOGGER.warn("Could not read a key for the recipe search on EMI's recipe screen", e);
            }
        }
    }

    /** A typed character on EMI's recipe screen goes to the focused recipe search field first; one warning if that fails. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    static void onChar(ScreenEvent.CharacterTyped.Pre event) {
        Screen screen = event.getScreen();
        RecipeSearchHooks search = recipeSearch;
        if (search == null || !isRecipeScreen(screen)) return;
        try {
            if (search.typed(screen, event.getCodePoint())) event.setCanceled(true);
        } catch (RuntimeException | LinkageError e) {
            if (!warnedSearchTyped) {
                warnedSearchTyped = true;
                NeiAddon.LOGGER.warn("Could not read a typed character for the recipe search on EMI's recipe screen", e);
            }
        }
    }

    /** Once per client tick, on EMI's recipe screen: the recipe search applies its filter here (never while drawing). */
    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        // once per tick, so each item's EMI default is looked up at most once per frame (see Favorites.recipeFor)
        Favorites.clearEmiLookups();
        if (present()) {
            // EMI reads A over its lists first and makes a favorite; while the bookmark panel is shown that favorite
            // becomes a bookmark (isActive: drawn at its last frame, so not when the window has no room for it)
            Screen shown = McCompat.screen();
            boolean wanted = BookmarkPanel.supports(shown) && !BookmarkPanel.isHidden();
            favoritesTick(wanted && BookmarkPanel.isActive(), wanted && !BookmarkPanel.isLaidOut());
        }
        RecipeSearchHooks search = recipeSearch;
        if (search == null) return;
        Screen screen = McCompat.screen();
        if (!isRecipeScreen(screen)) return;
        try {
            search.tick(screen);
        } catch (RuntimeException | LinkageError e) {
            if (!warnedSearchTick) {
                warnedSearchTick = true;
                NeiAddon.LOGGER.warn("Could not update the recipe search on EMI's recipe screen", e);
            }
        }
    }

    /** EMI's recipe screen is about to be replaced: the recipe search gives its recipes back first. */
    @SubscribeEvent
    static void onOpening(ScreenEvent.Opening event) {
        Screen screen = event.getCurrentScreen();
        RecipeSearchHooks search = recipeSearch;
        if (search == null || !isRecipeScreen(screen)) return;
        try {
            search.leaving(screen);
        } catch (RuntimeException | LinkageError e) {
            if (!warnedSearchLeaving) {
                warnedSearchLeaving = true;
                NeiAddon.LOGGER.warn("Could not give back the recipes of the recipe search on EMI's recipe screen", e);
            }
        }
    }

    static void clearScreenCache() {
        Hooks h = hooks;
        if (h != null) {
            try {
                h.clearScreenCache();
            } catch (RuntimeException | LinkageError ignored) {}
        }
    }

    /**
     * Draws one of the addon's buttons (the vanilla-style button of the addon's panels) for the EMI package, which cannot
     * reach {@link BookmarkPanel}.
     */
    public static void button(GuiGraphics g, Font font, int x, int y, int w, int h, boolean over) {
        BookmarkPanel.button(g, font, x, y, w, h, "", over);
    }

    /** EMI's recipes are not used from now on; one warning is logged. */
    private static void recipesFailed(Throwable e) {
        if (!recipesFailed) {
            recipesFailed = true;
            NeiAddon.LOGGER.warn("Could not read EMI's recipes; the addon uses only JEI's from now on", e);
        }
    }

    /** The areas of the screen EMI must keep its sidebars out of. EMI calls this every frame, so it never throws. */
    public static List<Rect2i> areas(Screen screen) {
        // asked while the bookmark panel reads the areas other mods keep free (a JEI stand-in on EMI, such as
        // TooManyRecipeViewers, may answer with EMI's areas, ours among them): the panel must not make room for itself
        if (JeiAreas.querying) return List.of();
        List<Rect2i> out = new ArrayList<>();
        add(out, 0, "bookmark panel", () -> BookmarkPanel.emiArea(screen));
        add(out, 1, "quantity field", QuantityField::extraAreas);
        add(out, 2, "craftables panel", CraftablesPanel::extraAreas);
        add(out, 3, "FTB Library buttons", () -> ftbButtons(screen));
        return out;
    }

    private static java.lang.reflect.Field ftbArea;
    private static java.lang.reflect.Method ftbVisible;
    private static boolean ftbLooked, ftbFailed;

    /**
     * FTB Library's sidebar buttons. Its Forge build tells JEI about them, which EMI passes on; its Fabric build does
     * not, so EMI's favorites header would sit over them. Nothing without FTB Library. Where EMI already knows the area
     * the same rectangle is given twice, which does no harm.
     */
    private static List<Rect2i> ftbButtons(Screen screen) {
        if (ftbFailed) return List.of();
        try {
            if (!ftbLooked) {
                ftbLooked = true;
                Class<?> button;
                Class<?> client;
                try {
                    button = Class.forName("dev.ftb.mods.ftblibrary.sidebar.SidebarGroupGuiButton");
                    client = Class.forName("dev.ftb.mods.ftblibrary.FTBLibraryClient");
                } catch (ClassNotFoundException e) {
                    ftbFailed = true;
                    return List.of();
                }
                ftbArea = button.getField("lastDrawnArea");
                ftbVisible = client.getMethod("areButtonsVisible", Screen.class);
            }
            if (ftbArea == null || !(Boolean) ftbVisible.invoke(null, screen)) return List.of();
            Object area = ftbArea.get(null);
            if (!(area instanceof Rect2i r) || r.getWidth() <= 0 || r.getHeight() <= 0) return List.of();
            return List.of(r);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            ftbFailed = true;
            NeiAddon.LOGGER.warn("Could not read where FTB Library's sidebar buttons are; EMI may cover them", e);
            return List.of();
        }
    }

    /** One source of areas: a failure leaves out only that source and logs one warning for it. */
    private static void add(List<Rect2i> out, int source, String name, Supplier<List<Rect2i>> areas) {
        try {
            out.addAll(areas.get());
        } catch (RuntimeException | LinkageError e) {
            if (!warnedAreas[source]) {
                warnedAreas[source] = true;
                NeiAddon.LOGGER.warn("Could not work out where the {} is for EMI; EMI may cover it", name, e);
            }
        }
    }
}
