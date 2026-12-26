package neiaddon;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.Optional;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.ingredients.IIngredientHelper;
import mezz.jei.api.ingredients.IIngredientType;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.runtime.IIngredientManager;
import mezz.jei.api.runtime.IJeiRuntime;
import neiaddon.event.ClientTickEvent;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import neiaddon.platform.ClientPlatform;
import neiaddon.event.SubscribeEvent;
import neiaddon.event.ScreenEvent;

/** Key bindings with NEI's defaults: A add bookmark, T crafting tree, B hide the panel. */
public final class CalcKeys {

    // 1.21.1: a key category is just its translation key
    static final String CATEGORY = "key.category.neiaddon.main";

    // NEI's defaults: bookmark.add = A, bookmark.open_crafting_tree = T, bookmark.hide = B
    public static final KeyMapping ADD = new KeyMapping("key.neiaddon.bookmark_add", InputConstants.Type.KEYSYM, Keys.A, CATEGORY);
    public static final KeyMapping TREE = new KeyMapping("key.neiaddon.open_crafting_tree", InputConstants.Type.KEYSYM, Keys.T, CATEGORY);
    // NEI: bookmark.favorite = F (Shift+F over an item of the list saves its favorite recipe tree)
    public static final KeyMapping FAVORITE = new KeyMapping("key.neiaddon.bookmark_favorite", InputConstants.Type.KEYSYM, Keys.F, CATEGORY);
    /** NEI's gui.craft_items: with Shift, autocraft what the inventory is missing (#46; with Ctrl, craft
     *  the wanted amount again; NEI has the Ctrl rule the other way). */
    public static final KeyMapping CRAFT = new KeyMapping("key.neiaddon.craft_items", InputConstants.Type.KEYSYM, Keys.C, CATEGORY);
    /** NEI's bookmark.chat_link: with Ctrl, send a link to chat (Ctrl + Shift for a recipe). */
    public static final KeyMapping CHAT_LINK = new KeyMapping("key.neiaddon.chat_link", InputConstants.Type.KEYSYM, Keys.L, CATEGORY);
    /** NEI's bookmark.pull_items: pull the hovered item (or group) out of the open chest; Shift: only what is missing. */
    public static final KeyMapping PULL = new KeyMapping("key.neiaddon.pull_items", InputConstants.Type.KEYSYM, Keys.V, CATEGORY);
    public static final KeyMapping GIVE = new KeyMapping("key.neiaddon.give_missing", InputConstants.Type.KEYSYM, Keys.G, CATEGORY);
    /** Over an item or fluid in an Applied Energistics 2 screen: type its name into the terminal's search box. */
    public static final KeyMapping SEARCH_NAME = new KeyMapping("key.neiaddon.ae2_search", InputConstants.Type.KEYSYM, Keys.T, CATEGORY);
    /** NEI's gui.overlay: over a recipe of the recipe screen, fill the open crafting grid with it (Shift: as many crafts as fit). */
    public static final KeyMapping FILL = new KeyMapping("key.neiaddon.fill_grid", InputConstants.Type.KEYSYM, Keys.S, CATEGORY);
    public static final KeyMapping HIDE = new KeyMapping("key.neiaddon.hide_bookmarks", InputConstants.Type.KEYSYM, Keys.B, CATEGORY);

    // NEI: world.highlight_tips = Numpad 0 (toggle). The position screen has no NEI key; it is unbound by default.
    public static final KeyMapping HUD_TOGGLE = new KeyMapping("key.neiaddon.highlight_tips", InputConstants.Type.KEYSYM, Keys.KP_0, CATEGORY);
    public static final KeyMapping HUD_POSITION = new KeyMapping("key.neiaddon.highlight_tips_position", InputConstants.Type.KEYSYM, Keys.UNKNOWN, CATEGORY);

    // NEI's utility keys (world.dawn / noon / dusk / midnight / rain / heal, creative toggle): all unbound by default.
    // They send the matching command, so they work wherever the player may use it.
    public static final KeyMapping TIME_DAWN = unbound("key.neiaddon.time_dawn");
    public static final KeyMapping TIME_NOON = unbound("key.neiaddon.time_noon");
    public static final KeyMapping TIME_DUSK = unbound("key.neiaddon.time_dusk");
    public static final KeyMapping TIME_MIDNIGHT = unbound("key.neiaddon.time_midnight");
    public static final KeyMapping RAIN = unbound("key.neiaddon.toggle_rain");
    public static final KeyMapping HEAL = unbound("key.neiaddon.heal");
    public static final KeyMapping CREATIVE = unbound("key.neiaddon.toggle_creative");
    public static final KeyMapping ENCHANT = new KeyMapping("key.neiaddon.enchant", InputConstants.Type.KEYSYM, Keys.X, CATEGORY);
    public static final KeyMapping POTION = new KeyMapping("key.neiaddon.potion", InputConstants.Type.KEYSYM, Keys.P, CATEGORY);

    /** For the in-game checks: a test driver cannot ask the key itself by name on a remapped game. */
    static boolean addUnbound() {
        return ADD.isUnbound();
    }

    /**
     * The key that adds or removes a bookmark over the panel: ours, or JEI's own bookmark key while ours is unbound
     * (FTB Continuum 2 ships "Add Bookmark" unbound in its default options, which left no way to remove a bookmark).
     */
    public static boolean isAddKey(InputConstants.Key key) {
        if (!ADD.isUnbound()) return McCompat.matches(ADD, key);
        KeyMapping jei = jeiBookmarkKey();
        return jei != null && !jei.isUnbound() && McCompat.matches(jei, key);
    }

    /** The key's name for the hints: ours, or JEI's bookmark key while ours is unbound. */
    public static String addKeyName() {
        KeyMapping jei = ADD.isUnbound() ? jeiBookmarkKey() : null;
        return (jei != null && !jei.isUnbound() ? jei : ADD).getTranslatedKeyMessage()
            .getString();
    }

    private static KeyMapping jeiBookmarkKey() {
        for (KeyMapping k : Minecraft.getInstance().options.keyMappings) {
            if (k.getName()
                .equals("key.jei.bookmark")) return k;
        }
        return null;
    }

    /** JEI's show-recipes keys ("key.jei.showRecipe", "key.jei.showRecipe2"); R when JEI has none. */
    public static boolean isShowRecipe(InputConstants.Key key) {
        return jeiKey(key, "key.jei.showRecipe", Keys.R);
    }

    /** JEI's show-uses keys ("key.jei.showUses", "key.jei.showUses2"); U when JEI has none. */
    public static boolean isShowUses(InputConstants.Key key) {
        return jeiKey(key, "key.jei.showUses", Keys.U);
    }

    /** The name of the key that shows recipes, for the hints; null when all of JEI's are unbound or on the mouse. */
    public static String showRecipeName() {
        return jeiKeyName("key.jei.showRecipe", "R");
    }

    /** The name of the key that shows uses, for the hints; null when all of JEI's are unbound or on the mouse. */
    public static String showUsesName() {
        return jeiKeyName("key.jei.showUses", "U");
    }

    /** Whether the key is one of JEI's keys whose name starts with {@code prefix}; the fallback key when JEI has none. */
    private static boolean jeiKey(InputConstants.Key key, String prefix, int fallback) {
        boolean any = false;
        for (KeyMapping k : Minecraft.getInstance().options.keyMappings) {
            if (!k.getName()
                .startsWith(prefix)) continue;
            any = true;
            if (McCompat.matches(k, key)) return true;
        }
        return !any && key.getType() == InputConstants.Type.KEYSYM && key.getValue() == fallback;
    }

    /** The first of those JEI keys that is bound to a keyboard key, by name; the fallback name when JEI has none. */
    private static String jeiKeyName(String prefix, String fallback) {
        boolean any = false;
        for (KeyMapping k : Minecraft.getInstance().options.keyMappings) {
            if (!k.getName()
                .startsWith(prefix)) continue;
            any = true;
            if (!k.isUnbound() && k.saveString()
                .startsWith("key.keyboard.")) return k.getTranslatedKeyMessage()
                    .getString();
        }
        return any ? null : fallback;
    }

    private static java.lang.reflect.Method setBookmarkEnabled;
    private static java.lang.reflect.Method isBookmarkEnabled;
    private static Object toggleState;
    private static boolean toggleFailed;

    private CalcKeys() {}

    private static KeyMapping unbound(String name) {
        return new KeyMapping(name, InputConstants.Type.KEYSYM, Keys.UNKNOWN, CATEGORY);
    }

    /** Every key mapping of the addon, for the loader to register. */
    public static java.util.List<KeyMapping> all() {
        return java.util.List.of(ADD, TREE, SEARCH_NAME, FAVORITE, CRAFT, FILL, CHAT_LINK, PULL, GIVE, HIDE, HUD_TOGGLE, HUD_POSITION, TIME_DAWN, TIME_NOON,
            TIME_DUSK, TIME_MIDNIGHT, RAIN, HEAL, CREATIVE, ENCHANT, POTION, ItemZoom.TOGGLE, ItemZoom.HOLD, ItemZoom.ZOOM_IN, ItemZoom.ZOOM_OUT);
    }

    /**
     * JEI has its own bookmark overlay (and switches it back on whenever its list is non-empty). This addon replaces
     * it, so keep it off. Uses JEI internals by reflection; if that fails, JEI's overlay just stays.
     */
    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        while (HUD_TOGGLE.consumeClick()) {
            AddonConfig.HUD_ENABLED.set(!AddonConfig.HUD_ENABLED.get());
            AddonConfig.HUD_ENABLED.save();
        }
        while (HUD_POSITION.consumeClick()) {
            HudPositionScreen.open();
        }
        utilityKeys();
        if (toggleFailed) return;
        try {
            if (toggleState == null) {
                Class<?> internal = Class.forName("mezz.jei.common.Internal");
                toggleState = internal.getMethod("getClientToggleState")
                    .invoke(null);
                isBookmarkEnabled = JeiAreas.method(toggleState.getClass(), "isBookmarkEnabled");
                if (isBookmarkEnabled == null) isBookmarkEnabled = toggleState.getClass()
                    .getMethod("isBookmarkOverlayEnabled");
                setBookmarkEnabled = toggleState.getClass()
                    .getMethod("setBookmarkEnabled", boolean.class);
            }
            if ((boolean) isBookmarkEnabled.invoke(toggleState)) {
                setBookmarkEnabled.invoke(toggleState, false);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            toggleFailed = true;
            NeiAddon.LOGGER.warn("Could not switch off JEI's bookmark overlay; both panels will show", e);
        }
    }

    /** The unbound-by-default utility keys: each sends the command that does it. */
    private static void utilityKeys() {
        Minecraft mc = Minecraft.getInstance();
        while (TIME_DAWN.consumeClick()) UtilityCommands.run("time set 0");
        while (TIME_NOON.consumeClick()) UtilityCommands.run("time set 6000");
        while (TIME_DUSK.consumeClick()) UtilityCommands.run("time set 12000");
        while (TIME_MIDNIGHT.consumeClick()) UtilityCommands.run("time set 18000");
        while (RAIN.consumeClick()) {
            boolean raining = mc.level != null && mc.level.isRaining();
            UtilityCommands.run(raining ? "weather clear" : "weather rain");
        }
        while (HEAL.consumeClick()) {
            UtilityCommands.run("effect give @s minecraft:instant_health 1 10 true");
            UtilityCommands.run("effect give @s minecraft:saturation 1 10 true");
        }
        while (CREATIVE.consumeClick()) {
            UtilityCommands.run(mc.player != null && mc.player.isCreative() ? "gamemode survival" : "gamemode creative");
        }
    }

    static boolean typing() {
        return QuantityField.focused() || Calculator.runtime != null && Calculator.runtime.getIngredientListOverlay()
            .hasKeyboardFocus() || textFieldFocused(McCompat.screen());
    }

    private static boolean warnedTextFields;
    private static boolean warnedIngredientCopy;

    /** Per screen class, its text box fields (AE2's search, the creative search): looked up once. */
    private static final ClassValue<java.util.List<java.lang.reflect.Field>> TEXT_FIELDS = new ClassValue<>() {

        @Override
        protected java.util.List<java.lang.reflect.Field> computeValue(Class<?> type) {
            java.util.List<java.lang.reflect.Field> out = new java.util.ArrayList<>();
            for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
                try {
                    for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                        if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || !EditBox.class.isAssignableFrom(f.getType())) continue;
                        f.setAccessible(true);
                        out.add(f);
                    }
                } catch (RuntimeException | LinkageError e) {
                    // a class whose fields cannot be read: its text boxes are found among the screen's widgets only
                    if (!warnedTextFields) {
                        warnedTextFields = true;
                        NeiAddon.LOGGER.warn("Could not read the text box fields of {}; only its widgets are checked for typing", c.getName(), e);
                    }
                }
            }
            return out;
        }
    };

    /**
     * Whether a text box of the open screen takes typing now (a search field of AE2, the creative inventory, another
     * mod): then the addon's keys stay out of the way, as over JEI's search. Its widgets and its text box fields count.
     */
    private static boolean textFieldFocused(Screen screen) {
        if (screen == null) return false;
        try {
            for (net.minecraft.client.gui.components.events.GuiEventListener child : screen.children()) {
                if (child instanceof EditBox box && box.canConsumeInput()) return true;
            }
            for (java.lang.reflect.Field f : TEXT_FIELDS.get(screen.getClass())) {
                if (f.get(screen) instanceof EditBox box && box.canConsumeInput()) return true;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (!warnedTextFields) {
                warnedTextFields = true;
                NeiAddon.LOGGER.warn("Could not check the screen's text boxes; the addon's keys may act while typing there", e);
            }
        }
        return false;
    }

    /**
     * The name (or the id) of the ingredient under the mouse when it is none of the item or fluid kinds handled by the
     * caller: JEI's list, its bookmark list, then a recipe slot. Null when there is none or JEI would not tell.
     */
    private static String copyAnyIngredient(boolean name) {
        if (!Calculator.available()) return null;
        try {
            IJeiRuntime rt = Calculator.runtime;
            IIngredientManager manager = rt.getIngredientManager();
            Optional<ITypedIngredient<?>> hit = rt.getIngredientListOverlay()
                .getIngredientUnderMouse();
            if (hit.isEmpty()) {
                hit = rt.getBookmarkOverlay()
                    .getIngredientUnderMouse();
            }
            if (hit.isPresent()) return copyText(manager, hit.get(), name);
            for (IIngredientType<?> type : manager.getRegisteredIngredientTypes()) {
                String text = copyText(rt, manager, type, name);
                if (text != null) return text;
            }
        } catch (RuntimeException | LinkageError e) {
            if (!warnedIngredientCopy) {
                warnedIngredientCopy = true;
                NeiAddon.LOGGER.warn("Could not copy the name or id of a JEI ingredient; nothing was copied", e);
            }
        }
        return null;
    }

    private static <T> String copyText(IJeiRuntime rt, IIngredientManager manager, IIngredientType<T> type, boolean name) {
        // items and fluids are the caller's job
        if (type == VanillaTypes.ITEM_STACK || type == rt.getJeiHelpers()
            .getPlatformFluidHelper()
            .getFluidIngredientType()) return null;
        Optional<T> under = rt.getRecipesGui()
            .getIngredientUnderMouse(type);
        return under.isPresent() ? copyText(manager.getIngredientHelper(type), under.get(), name) : null;
    }

    private static <T> String copyText(IIngredientManager manager, ITypedIngredient<T> typed, boolean name) {
        IIngredientType<T> type = typed.getType();
        if (type == VanillaTypes.ITEM_STACK || type == Calculator.runtime.getJeiHelpers()
            .getPlatformFluidHelper()
            .getFluidIngredientType()) return null;
        return copyText(manager.getIngredientHelper(type), typed.getIngredient(), name);
    }

    private static <T> String copyText(IIngredientHelper<T> helper, T ingredient, boolean name) {
        String text = name ? helper.getDisplayName(ingredient)
            : String.valueOf(helper.getResourceLocation(ingredient));
        return text == null || text.isBlank() || text.equals("null") ? null : text;
    }

    /** While a screen (inventory, JEI recipes...) is open. */
    @SubscribeEvent
    static void onKey(ScreenEvent.KeyPressed.Pre event) {
        Screen screen = event.getScreen();
        if (typing()) return;
        if (screen instanceof CraftingTreeScreen tree && tree.searchFocused()) return;
        InputConstants.Key key = InputConstants.Type.KEYSYM.getOrCreate(event.getKeyCode());
        boolean shift = McCompat.shift();
        int code = event.getKeyCode();
        if (!shift && McCompat.ctrl() && (code == Keys.C || code == Keys.X || code == Keys.D)) {
            // NEI: Ctrl+C copies the name, Ctrl+X the id, Ctrl+D the ore dictionary names (here: tags); since #50 also
            // for fluids. A filled bucket stays an item: fluidIdOf only answers for the addon's own carriers.
            ItemStack copy = hoveredStack(screen);
            String fluidId = FluidStacks.fluidIdOf(copy);
            if (fluidId != null || FluidStacks.isIngredient(copy)) {
                // a fluid or other JEI ingredient (chemical) carrier of one of our panels or of the tree; Ctrl+D stays
                // "nothing copied", the bucket's or bottle's item tags say nothing about it. A chemical's id is the one
                // JEI gives it (nothing is copied while JEI cannot say).
                if (code != Keys.D) {
                    String text = code == Keys.C ? FluidStacks.name(copy)
                        .getString()
                        : fluidId != null ? fluidId : JeiIngredients.resourceId(copy);
                    if (text != null) {
                        Minecraft.getInstance().keyboardHandler.setClipboard(text);
                        event.setCanceled(true);
                        return;
                    }
                }
            } else if (!copy.isEmpty()) {
                String text = code == Keys.C ? FluidStacks.name(copy)
                    .getString()
                    : code == Keys.D ? tagsOf(copy)
                        : BuiltInRegistries.ITEM.getKey(copy.getItem())
                            .toString();
                Minecraft.getInstance().keyboardHandler.setClipboard(text);
                event.setCanceled(true);
                return;
            } else {
                // no item under the mouse: a fluid of JEI's list or of a recipe slot, the same hit the A key
                // bookmarks above; Ctrl+X gives the plain id (gtceu:molten_steel), and Ctrl+D copies nothing
                JeiFluids.Hit fluid = JeiFluids.underMouse();
                if (fluid != null && code != Keys.D) {
                    Minecraft.getInstance().keyboardHandler
                        .setClipboard(code == Keys.C ? FluidStacks.name(fluid.carrier())
                            .getString()
                            : FluidStacks.fluidIdOf(fluid.carrier()));
                    event.setCanceled(true);
                    return;
                }
                if (fluid == null && code != Keys.D) {
                    // any other JEI ingredient type (Mekanism chemicals, ...): name or id through JEI's own helper
                    String other = copyAnyIngredient(code == Keys.C);
                    if (other != null) {
                        Minecraft.getInstance().keyboardHandler.setClipboard(other);
                        event.setCanceled(true);
                        return;
                    }
                }
            }
        }
        Optional<ItemStack> listed = HotkeyTips.hoveredInList();
        if (McCompat.ctrl() && McCompat.matches(CHAT_LINK, key)) {
            // NEI sendRecipeInChatLink: Ctrl+Shift sends the hovered (or favorite) recipe, otherwise the item
            ItemStack stack = hoveredStack(screen);
            if (!stack.isEmpty()) {
                String payload = null;
                if (shift) {
                    RecipeData recipe = RecipeHearts.sharedRecipe(stack, listed.isPresent());
                    if (recipe != null) payload = Bookmarks.shareRecipe(recipe, RecipeData.idOf(stack));
                }
                if (payload == null) {
                    payload = Bookmarks.shareItem(stack, listed.isPresent() ? QuantityField.scrollMultiplier(stack) : Math.max(1, stack.getCount()));
                }
                if (ShareClient.send(payload)) {
                    event.setCanceled(true);
                    return;
                }
            }
        }
        if (shift && McCompat.matches(FAVORITE, key) && RecipeHearts.onFavoriteResultKey()) {
            // over a result slot of a recipe: that result's favorite recipe
            event.setCanceled(true);
            return;
        }
        if (shift && listed.isPresent() && McCompat.matches(FAVORITE, key)) {
            // NEI saveFavoriteTree: only over the item list; the key is used up even when the item has no favorite
            RecipeHearts.onShiftFavoriteKey(listed.get());
            event.setCanceled(true);
            return;
        }
        if (shift && McCompat.matches(CRAFT, key)) {
            // #46: plain Shift + C crafts only what the inventory is missing; Ctrl crafts the wanted
            // amount again even if the inventory already holds it (NEI has the Ctrl modifier the other way)
            ItemStack stack = hoveredStack(screen);
            if (!stack.isEmpty() && (CraftablesPanel.autocraft(stack, McCompat.ctrl())
                || RecipeHearts.autocraftFavorite(stack, McCompat.ctrl()))) {
                event.setCanceled(true);
                return;
            }
        }
        if (McCompat.matches(FILL, key) && RecipeHearts.onFillKey(shift)) {
            // NEI gui.overlay: the recipe under the mouse into the open crafting grid
            event.setCanceled(true);
            return;
        }
        if (McCompat.matches(PULL, key) && BookmarkPanel.hoveredStack().isEmpty()) {
            // NEI pullRecipeItems over anything but a bookmark: the quantity field's amount of the item
            ItemStack stack = hoveredStack(screen);
            if (!stack.isEmpty() && Pull.pullItem(stack, QuantityField.scrollMultiplier(stack), shift)) {
                event.setCanceled(true);
                return;
            }
        }
        if (BookmarkPanel.supports(screen) && AddonConfig.CHEAT_MODE.get() > 0) {
            boolean all = AddonConfig.CHEAT_MODE.get() == 2;
            if (McCompat.matches(ENCHANT, key) && (all || AddonConfig.UTIL_ENCHANT.get())) {
                UtilityEnchantScreen.open(screen);
                event.setCanceled(true);
                return;
            }
            if (McCompat.matches(POTION, key) && (all || AddonConfig.UTIL_POTION.get())) {
                UtilityPotionScreen.open(screen);
                event.setCanceled(true);
                return;
            }
        }
        if (McCompat.matches(TREE, key) && RecipeHearts.onTreeKey()) {
            // the tree key over a heart (or EMI's default button) builds the recipe tree from the favorites and opens it.
            // The AE2 search (also T, HIGH priority) still gets T first on AE2 screens; no heart is on those screens.
            event.setCanceled(true);
        } else if (McCompat.matches(ADD, key)) {
            if (shift && RecipeHearts.onShiftBookmarkKey()) {
                // NEI: Shift + the bookmark key over a heart saves a recipe tree, over a recipe saves just that recipe
                event.setCanceled(true);
                return;
            }
            if (shift && listed.isPresent() && RecipeHearts.onShiftListItem(listed.get())) {
                // NEI saveRecipeInBookmark with saveIngredients: the item's favorite recipe
                event.setCanceled(true);
                return;
            }
            if (listed.isEmpty() && RecipeHearts.onBookmarkOutputKey(hoveredStack(screen))) {
                // JEI's "Bookmark Output as Recipe": a recipe's result bookmarks the recipe, not the item
                event.setCanceled(true);
                return;
            }
            ItemStack stack = hoveredStack(screen);
            if (!stack.isEmpty()) {
                // NEI bookmark.add toggles: plain A adds 0 (undefined qty); Shift+A/Ctrl+A uses Quantity Modifier on item list or stack count in inventory.
                long amount = (shift || McCompat.ctrl())
                    ? (listed.isPresent() ? QuantityField.scrollMultiplier(stack) : Math.max(1, stack.getCount()))
                    : 0;
                // NEI bookmarkItemsWithRecipe: over an item inside a recipe of the recipe screen the item keeps that recipe
                Bookmarks.toggle(stack, amount, AddonConfig.BM_ITEMS_WITH_RECIPE.get() ? RecipeHearts.hoveredRecipeId() : null);
                event.setCanceled(true);
            } else {
                // a fluid of JEI's item list or of a recipe: its carrier is bookmarked here (0 by default, Shift/Ctrl keeps the slot's amount)
                // and the key is used up, or JEI would put the fluid into its own bookmark list
                JeiFluids.Hit fluid = JeiFluids.underMouse();
                if (fluid != null) {
                    long amount = (shift || McCompat.ctrl()) ? (fluid.milliBuckets() > 0 ? fluid.milliBuckets() : 1000) : 0;
                    Bookmarks.toggle(
                        fluid.carrier(),
                        amount,
                        AddonConfig.BM_ITEMS_WITH_RECIPE.get() ? RecipeHearts.hoveredRecipeId() : null);
                    event.setCanceled(true);
                    return;
                }
                // in an item's place a bee of Productive Bees (its own ingredient type): an entry of its own (see Bees),
                // always one of it, and the key is used up here too, or JEI would put the bee into its own bookmark list
                String bee = Bees.underMouse();
                if (bee != null) {
                    Bookmarks.toggleBee(bee, AddonConfig.BM_ITEMS_WITH_RECIPE.get() ? RecipeHearts.hoveredRecipeId() : null);
                    event.setCanceled(true);
                    return;
                }
                // any other JEI ingredient type (Mekanism chemicals, ...): a carrier like a fluid's, counted in mB
                JeiIngredients.Hit other = JeiIngredients.underMouse();
                if (other == null) return;
                long amount = (shift || McCompat.ctrl()) ? (other.milliBuckets() > 0 ? other.milliBuckets() : 1000) : 0;
                Bookmarks.toggle(
                    other.carrier(),
                    amount,
                    AddonConfig.BM_ITEMS_WITH_RECIPE.get() ? RecipeHearts.hoveredRecipeId() : null);
                event.setCanceled(true);
            }
        } else if (McCompat.matches(HIDE, key) && BookmarkPanel.supports(screen)) {
            BookmarkPanel.toggleHidden();
            event.setCanceled(true);
        }
    }

    /** NEI's copy.oredict, with item tags in place of the ore dictionary: comma separated, sorted. */
    private static String tagsOf(ItemStack stack) {
        return BuiltInRegistries.ITEM.wrapAsHolder(stack.getItem())
            .tags()
            .map(
                t -> t.location()
                    .toString())
            .sorted()
            .collect(java.util.stream.Collectors.joining(","));
    }

    /** What the zoom may show: the bookmark panel, the craftables panel and the JEI item list (no inventory slots, no recipes). */
    static ItemStack hoveredStack(Screen screen, boolean overlaysOnly) {
        if (!overlaysOnly) return hoveredStack(screen);
        if (!IngredientDirectory.hoveredStack()
            .isEmpty()) return IngredientDirectory.hoveredStack();
        ItemStack fromPanel = BookmarkPanel.hoveredStack();
        if (!fromPanel.isEmpty()) return fromPanel;
        ItemStack fromCraftables = CraftablesPanel.hoveredStack();
        if (!fromCraftables.isEmpty()) return fromCraftables;
        return HotkeyTips.hoveredInList()
            .orElse(ItemStack.EMPTY);
    }

    private static ItemStack hoveredStack(Screen screen) {
        ItemStack fromDirectory = IngredientDirectory.hoveredStack();
        if (!fromDirectory.isEmpty()) return fromDirectory;
        ItemStack fromPanel = BookmarkPanel.hoveredStack();
        if (!fromPanel.isEmpty()) return fromPanel;
        ItemStack fromCraftables = CraftablesPanel.hoveredStack();
        if (!fromCraftables.isEmpty()) return fromCraftables;
        if (screen instanceof CraftingTreeScreen tree) return tree.hoveredStack();
        if (Calculator.runtime != null) {
            Optional<ItemStack> fromList = Calculator.runtime.getIngredientListOverlay()
                .getIngredientUnderMouse()
                .flatMap(ITypedIngredient::getItemStack);
            if (fromList.isPresent()) return fromList.get();
            Optional<ItemStack> fromRecipes = Calculator.runtime.getRecipesGui()
                .getIngredientUnderMouse(VanillaTypes.ITEM_STACK);
            if (fromRecipes.isPresent()) return fromRecipes.get();
        }
        if (screen instanceof AbstractContainerScreen<?> container) {
            Slot slot = ClientPlatform.get().hoveredSlot(container);
            if (slot != null && slot.hasItem()) return slot.getItem();
        }
        return ItemStack.EMPTY;
    }
}
