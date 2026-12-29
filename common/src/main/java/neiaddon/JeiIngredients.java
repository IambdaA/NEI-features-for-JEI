package neiaddon;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.client.Minecraft;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.ingredients.IIngredientHelper;
import mezz.jei.api.ingredients.IIngredientRenderer;
import mezz.jei.api.ingredients.IIngredientType;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.ingredients.subtypes.UidContext;
import mezz.jei.api.recipe.IFocus;
import mezz.jei.api.recipe.IFocusFactory;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.runtime.IIngredientManager;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;

/**
 * Any other JEI ingredient type (Mekanism gases, infusions, pigments and slurries, or whatever a mod registers) in the
 * bookmark model, the way {@link FluidStacks} does it for fluids: an id string {@code ingredient:<type uid>|<ingredient uid>}
 * and a carrier stack (a glass bottle with the id in its custom data and JEI's display name as its item name). The
 * amount is counted in millibuckets. {@link FluidStacks} hands the calls for these ids to this class.
 *
 * <p>
 * Every JEI call here falls back (stored name, fake item, item tooltip) instead of throwing, and each kind of failure
 * is logged once.
 */
final class JeiIngredients {

    /** The tooltip lines JEI's renderer gives an ingredient (26.4's JEI wants the tooltip context and the player as well). */
    @SuppressWarnings({ "deprecation", "removal" })
    static <V> List<Component> rendererTooltip(IIngredientRenderer<V> renderer, V ingredient, TooltipFlag flag) {
        Minecraft mc = Minecraft.getInstance();
        return renderer.getTooltip(ingredient, net.minecraft.world.item.Item.TooltipContext.of(mc.level), mc.player, flag);
    }

    static final String PREFIX = "ingredient:";
    private static final String TAG = "neiaddon_ingredient";

    /** The carrier stack of the ingredient and how much of it the slot showed, in millibuckets. */
    record Hit(ItemStack carrier, long milliBuckets) {}

    /** An id looked up in JEI: its type, the ingredient and its display name. */
    record Ref<V>(IIngredientType<V> type, V value, String name) {}

    private static final Map<String, Ref<?>> refs = new HashMap<>();
    private static final Map<String, IDrawable> drawables = new HashMap<>();
    private static final Map<Class<?>, Optional<Method>> amountGetters = new HashMap<>();
    private static final Set<String> warned = new HashSet<>();

    private JeiIngredients() {}

    static void reset() {
        refs.clear();
        indexes.clear();
        drawables.clear();
    }

    private static void warnOnce(String kind, Throwable e) {
        if (warned.add(kind)) NeiAddon.LOGGER.warn("Could not use a JEI ingredient ({}); falling back", kind, e);
    }

    // ---------------------------------------------------------------- ids and carriers

    static boolean isId(String id) {
        return id != null && id.startsWith(PREFIX);
    }

    /** The id an ingredient carrier stands for, or null for any other stack. */
    static String idOf(ItemStack stack) {
        if (stack.isEmpty() || !stack.is(Items.GLASS_BOTTLE)) return null;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return null;
        String id = data.copyTag()
            .getStringOr(TAG, "");
        return isId(id) ? id : null;
    }

    /** The id of a type and an ingredient uid, or null when it would not survive the bookmark file and its lists. */
    static String makeId(String typeUid, String uid) {
        if (!usablePart(typeUid) || !usablePart(uid) || typeUid.indexOf('|') >= 0) return null;
        return PREFIX + typeUid + "|" + uid;
    }

    // tab and line breaks would break bookmarks.txt, a comma the options list of an entry
    private static boolean usablePart(String part) {
        if (part == null || part.isEmpty()) return false;
        for (int i = 0; i < part.length(); i++) {
            char c = part.charAt(i);
            if (c == '\t' || c == '\r' || c == '\n' || c == ',') return false;
        }
        return true;
    }

    /** {@code [type uid, ingredient uid]} of an id (split at the first bar), or null. */
    static String[] split(String id) {
        if (!isId(id)) return null;
        String rest = id.substring(PREFIX.length());
        int bar = rest.indexOf('|');
        if (bar <= 0 || bar == rest.length() - 1) return null;
        return new String[] { rest.substring(0, bar), rest.substring(bar + 1) };
    }

    /**
     * The carrier holds only the id: bookmarks compare whole tags, so a name stored in it would make a carrier built before
     * JEI was ready differ from one built after. {@link #name} asks JEI for the name instead.
     */
    static ItemStack carrier(String id) {
        ItemStack stack = new ItemStack(Items.GLASS_BOTTLE);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.EMPTY.update(tag -> tag.putString(TAG, id)));
        return stack;
    }

    /** JEI 29 gives the unique id as an object (a string, an identifier...); its text is what the id holds. */
    private static <V> String uidOf(IIngredientHelper<V> helper, V value) {
        return String.valueOf(helper.getUid(helper.normalizeIngredient(helper.copyIngredient(value)), UidContext.Ingredient));
    }

    /** The id of an ingredient: its type and its normalized unique id, so any amount of it gets the same one. */
    private static <V> String idFor(IIngredientHelper<V> helper, IIngredientType<V> type, V value) {
        String uid = uidOf(helper, value);
        return makeId(type.getUid(), uid);
    }

    // ---------------------------------------------------------------- from an id to JEI's ingredient

    /** The stack for an id; see {@link FluidStacks#stackOf}. */
    static ItemStack stackOf(String id) {
        if (split(id) == null) return ItemStack.EMPTY;
        if (!Calculator.available()) return carrier(id);
        Ref<?> ref = resolve(id);
        return ref == null ? ItemStack.EMPTY : carrier(id);
    }

    /** What JEI has for the id, or null when the runtime is not there or does not know the type or the ingredient. */
    static Ref<?> resolve(String id) {
        if (!Calculator.available() || !isId(id)) return null;
        if (refs.containsKey(id)) return refs.get(id);
        Ref<?> ref = null;
        try {
            String[] parts = split(id);
            if (parts != null) {
                IIngredientManager manager = Calculator.runtime.getIngredientManager();
                Optional<IIngredientType<?>> type = manager.getIngredientTypeForUid(parts[0]);
                if (type.isPresent()) ref = lookup(manager, type.get(), parts[1]);
            }
        } catch (RuntimeException | LinkageError e) {
            warnOnce("lookup", e);
        }
        refs.put(id, ref);
        return ref;
    }

    private static final Map<IIngredientType<?>, Map<String, ?>> indexes = new HashMap<>();

    @SuppressWarnings("unchecked")
    private static <V> Map<String, V> index(IIngredientManager manager, IIngredientType<V> type) {
        Map<String, ?> known = indexes.get(type);
        if (known != null) return (Map<String, V>) known;
        Map<String, V> byUid = new HashMap<>();
        IIngredientHelper<V> helper = manager.getIngredientHelper(type);
        for (V value : manager.getAllIngredients(type)) {
            try {
                byUid.putIfAbsent(uidOf(helper, value), value);
            } catch (RuntimeException e) {
                warnOnce("uid", e);
            }
        }
        indexes.put(type, byUid);
        return byUid;
    }

    private static <V> Ref<V> lookup(IIngredientManager manager, IIngredientType<V> type, String uid) {
        // JEI 29 has no lookup by unique id: the type's ingredients are indexed by it once, until reset
        Map<String, V> byUid = index(manager, type);
        V value = byUid.get(uid);
        if (value == null) return null;
        return new Ref<>(type, value, manager.getIngredientHelper(type)
            .getDisplayName(value));
    }

    /** JEI's display name of the carrier's ingredient, or its id when JEI cannot say. */
    static Component name(ItemStack stack) {
        Ref<?> ref = resolve(idOf(stack));
        if (ref != null && ref.name() != null && !ref.name()
            .isBlank()) return Component.literal(ref.name());
        String id = idOf(stack);
        return id != null ? Component.literal(id) : stack.getHoverName();
    }

    /** The namespace of the ingredient; never throws. */
    static String namespaceOf(ItemStack stack) {
        String id = idOf(stack);
        try {
            Ref<?> ref = resolve(id);
            if (ref != null) {
                String ns = namespaceOf(ref);
                if (ns != null) return ns;
            }
        } catch (RuntimeException | LinkageError e) {
            warnOnce("namespace", e);
        }
        String[] parts = split(id);
        if (parts == null) return "";
        if (parts[1].indexOf(':') > 0) {
            Identifier rl = Identifier.tryParse(parts[1]);
            if (rl != null) return rl.getNamespace();
        }
        return parts[0];
    }

    private static <V> String namespaceOf(Ref<V> ref) {
        Identifier rl = Calculator.runtime.getIngredientManager()
            .getIngredientHelper(ref.type())
            .getIdentifier(ref.value());
        return rl == null ? null : rl.getNamespace();
    }

    /** The ingredient's resource location as JEI gives it (what Ctrl + X copies), or null. */
    static String resourceId(ItemStack stack) {
        Ref<?> ref = resolve(idOf(stack));
        if (ref == null) return null;
        try {
            Identifier rl = resourceOf(ref);
            return rl == null ? null : rl.toString();
        } catch (RuntimeException | LinkageError e) {
            warnOnce("resource id", e);
            return null;
        }
    }

    private static <V> Identifier resourceOf(Ref<V> ref) {
        return Calculator.runtime.getIngredientManager()
            .getIngredientHelper(ref.type())
            .getIdentifier(ref.value());
    }

    // ---------------------------------------------------------------- drawing, tooltips, focus

    /** Draws the ingredient where an item would be; false when it cannot (the caller draws the carrier item). */
    static boolean draw(GuiGraphicsExtractor g, ItemStack stack, int x, int y) {
        String id = idOf(stack);
        if (id == null || !Calculator.available()) return false;
        IDrawable drawable;
        if (drawables.containsKey(id)) drawable = drawables.get(id);
        else {
            drawable = makeDrawable(id);
            drawables.put(id, drawable);
        }
        if (drawable == null) return false;
        try {
            // an item's box is 16x16; keep a differently sized picture in the middle of it
            drawable.draw(g, x + (16 - drawable.getWidth()) / 2, y + (16 - drawable.getHeight()) / 2);
            return true;
        } catch (RuntimeException | LinkageError e) {
            warnOnce("draw", e);
            drawables.put(id, null);
            return false;
        }
    }

    private static IDrawable makeDrawable(String id) {
        try {
            Ref<?> ref = resolve(id);
            if (ref == null) return null;
            return drawable(Calculator.runtime.getJeiHelpers()
                .getGuiHelper(), ref);
        } catch (RuntimeException | LinkageError e) {
            warnOnce("drawable", e);
            return null;
        }
    }

    private static <V> IDrawable drawable(IGuiHelper gui, Ref<V> ref) {
        return gui.createDrawableIngredient(ref.type(), ref.value());
    }

    /** What JEI shows for the ingredient at that amount, or null when it cannot say (the caller shows the item's tooltip). */
    static List<Component> tooltip(ItemStack stack, long milliBuckets, TooltipFlag flag) {
        Ref<?> ref = resolve(idOf(stack));
        if (ref == null) return null;
        try {
            return tooltipOf(Calculator.runtime.getIngredientManager(), ref, Math.max(1, milliBuckets), flag);
        } catch (RuntimeException | LinkageError e) {
            warnOnce("tooltip", e);
            return null;
        }
    }

    @SuppressWarnings("deprecation")
    private static <V> List<Component> tooltipOf(IIngredientManager manager, Ref<V> ref, long milliBuckets, TooltipFlag flag) {
        // copyWithAmount may hand back the same object on JEI's default; that is fine for a tooltip
        V copy = manager.getIngredientHelper(ref.type())
            .copyWithAmount(ref.value(), milliBuckets);
        return new ArrayList<>(rendererTooltip(manager.getIngredientRenderer(ref.type()), copy, flag));
    }

    /** A JEI focus on the ingredient, or null when it cannot be had. */
    static IFocus<?> focus(IJeiRuntime rt, RecipeIngredientRole role, ItemStack stack) {
        Ref<?> ref = resolve(idOf(stack));
        if (ref == null) return null;
        try {
            return focusOf(rt.getJeiHelpers()
                .getFocusFactory(), role, ref);
        } catch (RuntimeException | LinkageError e) {
            warnOnce("focus", e);
            return null;
        }
    }

    private static <V> IFocus<V> focusOf(IFocusFactory factory, RecipeIngredientRole role, Ref<V> ref) {
        return factory.createFocus(role, ref.type(), ref.value());
    }

    // ---------------------------------------------------------------- getting one from JEI

    /** Not an item, not the platform's fluid: the types this class is for (bees are told apart by the caller). */
    static boolean isOther(IJeiRuntime rt, IIngredientType<?> type) {
        return type != VanillaTypes.ITEM_STACK && type != rt.getJeiHelpers()
            .getPlatformFluidHelper()
            .getFluidIngredientType();
    }

    /** The other ingredient of a JEI ingredient, or null when it is an item, a fluid, a bee or no id can be made. */
    static Hit of(ITypedIngredient<?> ingredient) {
        if (!Calculator.available()) return null;
        try {
            return ofTyped(Calculator.runtime, ingredient);
        } catch (RuntimeException | LinkageError e) {
            warnOnce("hit", e);
            return null;
        }
    }

    private static <V> Hit ofTyped(IJeiRuntime rt, ITypedIngredient<V> ingredient) {
        return hit(rt, ingredient.getType(), ingredient.getIngredient());
    }

    private static <V> Hit hit(IJeiRuntime rt, IIngredientType<V> type, V value) {
        if (value == null || !isOther(rt, type) || Bees.idOf(value) != null) return null;
        IIngredientHelper<V> helper = rt.getIngredientManager()
            .getIngredientHelper(type);
        String id = idFor(helper, type, value);
        if (id == null) return null;
        return new Hit(carrier(id), amountOf(helper, value));
    }

    /** The amount in millibuckets: JEI's own, else the ingredient's {@code getAmount()}, else one bucket. */
    private static <V> long amountOf(IIngredientHelper<V> helper, V value) {
        long amount = helper.getAmount(value);
        if (amount > 1) return amount;
        Number own = ownAmount(value);
        if (own != null && own.longValue() > 1) return own.longValue();
        return 1000;
    }

    private static Number ownAmount(Object value) {
        Optional<Method> getter = amountGetters.computeIfAbsent(value.getClass(), c -> {
            try {
                Method m = c.getMethod("getAmount");
                if (!Number.class.isAssignableFrom(boxed(m.getReturnType()))) return Optional.empty();
                m.setAccessible(true);
                return Optional.of(m);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                return Optional.empty();
            }
        });
        if (getter.isEmpty()) return null;
        try {
            return (Number) getter.get()
                .invoke(value);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            warnOnce("amount", e);
            return null;
        }
    }

    private static Class<?> boxed(Class<?> c) {
        if (c == long.class) return Long.class;
        if (c == int.class) return Integer.class;
        if (c == double.class) return Double.class;
        if (c == float.class) return Float.class;
        if (c == short.class) return Short.class;
        return c;
    }

    /** The other ingredient under the mouse in JEI's item list, else in a recipe of its recipe screen; or null. */
    static Hit underMouse() {
        if (!Calculator.available()) return null;
        try {
            IJeiRuntime rt = Calculator.runtime;
            // the list's untyped lookup (the typed one differs between JEI versions), then the recipe screen's typed one
            Optional<ITypedIngredient<?>> listed = rt.getIngredientListOverlay()
                .getIngredientUnderMouse();
            if (listed.isPresent()) return of(listed.get());
            for (IIngredientType<?> type : rt.getIngredientManager()
                .getRegisteredIngredientTypes()) {
                if (!isOther(rt, type)) continue;
                Hit hit = inRecipes(rt, type);
                if (hit != null) return hit;
            }
        } catch (RuntimeException | LinkageError e) {
            warnOnce("under the mouse", e);
        }
        return null;
    }

    private static <V> Hit inRecipes(IJeiRuntime rt, IIngredientType<V> type) {
        Optional<V> under = rt.getRecipesGui()
            .getIngredientUnderMouse(type);
        return under.isPresent() ? hit(rt, type, under.get()) : null;
    }

    /**
     * The carrier of {@code value} when it is the ingredient under the mouse in JEI's item list (not in a recipe slot, a
     * bookmark or the addon's panel), else EMPTY. For the hotkey tips of the list.
     */
    static <V> ItemStack listedCarrier(IIngredientType<V> type, V value) {
        if (!Calculator.available() || value == null || HotkeyTips.lookingUp) return ItemStack.EMPTY;
        IJeiRuntime rt = Calculator.runtime;
        Optional<ITypedIngredient<?>> listed;
        HotkeyTips.lookingUp = true; // this runs while a tooltip is built, see the flag
        try {
            listed = rt.getIngredientListOverlay()
                .getIngredientUnderMouse();
        } finally {
            HotkeyTips.lookingUp = false;
        }
        if (listed.isEmpty() || listed.get()
            .getType() != type) return ItemStack.EMPTY;
        Object other = listed.get()
            .getIngredient();
        if (!type.getIngredientClass()
            .isInstance(other)) return ItemStack.EMPTY;
        if (!isOther(rt, type) || Bees.idOf(value) != null) return ItemStack.EMPTY;
        IIngredientHelper<V> helper = rt.getIngredientManager()
            .getIngredientHelper(type);
        String id = idFor(helper, type, value);
        if (id == null || !id.equals(idFor(helper, type, type.getIngredientClass()
            .cast(other)))) return ItemStack.EMPTY;
        return carrier(id);
    }
}
