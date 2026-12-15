package neiaddon;

import java.util.HashMap;
import java.util.Map;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.recipe.IFocus;
import mezz.jei.api.recipe.IFocusFactory;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.runtime.IIngredientManager;
import mezz.jei.api.runtime.IJeiRuntime;
import java.util.List;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.TooltipFlag;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.helpers.IPlatformFluidHelper;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;

/**
 * Fluids in the bookmark model. Everything the addon stores and calculates is keyed by an item id string and carried as
 * an {@link ItemStack}; a fluid rides along as a <em>carrier</em> stack (a bucket with the fluid's id in its custom data
 * and the fluid's name as its item name) and the id {@code fluid:namespace:path}. So saving, the chain maths and the
 * panels need no second code path; only the places that draw a stack, look an id up in the item registry or ask JEI
 * about a stack have to know about this class.
 *
 * <p>
 * The amount of a fluid is counted in millibuckets (1000 = one bucket).
 */
public final class FluidStacks {

    public static final String PREFIX = "fluid:";
    private static final String TAG = "neiaddon_fluid";

    private FluidStacks() {}

    public static boolean isFluidId(String id) {
        return id != null && id.startsWith(PREFIX);
    }

    public static boolean isFluid(ItemStack stack) {
        return fluidIdOf(stack) != null;
    }

    /** An id of another JEI ingredient type (a Mekanism chemical), see {@link JeiIngredients}. */
    public static boolean isIngredientId(String id) {
        return JeiIngredients.isId(id);
    }

    /** A carrier stack of another JEI ingredient type. */
    public static boolean isIngredient(ItemStack stack) {
        return JeiIngredients.idOf(stack) != null;
    }

    /** A fluid id or an id of another JEI ingredient: what has no item behind it. */
    public static boolean isNonItemId(String id) {
        return isFluidId(id) || isIngredientId(id);
    }

    /** A stack counted in millibuckets: a carrier of a real fluid or other JEI ingredient, or an item that stands for one (NTM - Continuum). */
    public static boolean isMilli(ItemStack stack) {
        if (stack.isEmpty()) return false;
        return isFluid(stack) || isIngredient(stack) || StackIds.anyMilli() && StackIds.isMilli(RecipeData.idOf(stack));
    }

    /** An amount of fluid as short text: {@code 500mB}, then buckets ({@code 12.5B}, {@code 10kB}) once it gets long. */
    public static String milliLabel(long milliBuckets) {
        return AddonConfig.FLUID_COMPACT.get() ? compactLabel(milliBuckets) : longLabel(milliBuckets);
    }

    /**
     * The short form for a slot (at most 5 characters, so neighbors do not run together): {@code 500mB}, then buckets
     * from 1000 mB on ({@code 2.5B}, {@code 12.5B}, {@code 120B}, {@code 10kB}).
     */
    static String compactLabel(long milliBuckets) {
        if (milliBuckets < 1000) return milliBuckets + "mB";
        long buckets = milliBuckets / 1000;
        if (buckets >= 10_000) return (buckets / 1000) + "kB";
        long rest = milliBuckets % 1000;
        if (buckets < 10 && rest != 0) {
            String decimals = String.format("%02d", rest / 10);
            if (decimals.endsWith("0")) decimals = decimals.substring(0, 1);
            if (!decimals.equals("0")) return buckets + "." + decimals + "B";
        } else if (buckets < 100 && rest >= 100) {
            return buckets + "." + (rest / 100) + "B";
        }
        return buckets + "B";
    }

    /** The first form: whole millibuckets up to 9999, so {@code 2500mB} and {@code 5000mB} (what the setting turns back on). */
    static String longLabel(long milliBuckets) {
        if (milliBuckets < 10_000) return milliBuckets + "mB";
        long buckets = milliBuckets / 1000;
        if (buckets >= 10_000) return (buckets / 1000) + "kB";
        if (buckets < 100 && milliBuckets % 1000 != 0) {
            long tenths = (milliBuckets % 1000) / 100;
            if (tenths != 0) return buckets + "." + tenths + "B";
        }
        return buckets + "B";
    }

    /** {@code namespace:path} of the fluid a carrier stack stands for, or null for anything else. */
    public static String fluidIdOf(ItemStack stack) {
        if (stack.isEmpty() || !stack.is(Items.BUCKET)) return null;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return null;
        String id = data.copyTag()
            .getString(TAG);
        return id.isEmpty() ? null : id;
    }

    /** A filled bucket of the carrier's fluid (what JEI's cheat mode gives for a fluid), or EMPTY when it has none. */
    public static ItemStack bucketOf(ItemStack carrier) {
        String id = fluidIdOf(carrier);
        if (id == null) return ItemStack.EMPTY;
        try {
            return BuiltInRegistries.FLUID.getOptional(net.minecraft.resources.ResourceLocation.parse(id))
                .map(fluid -> new ItemStack(fluid.getBucket()))
                .filter(bucket -> !bucket.isEmpty() && !bucket.is(Items.BUCKET))
                .orElse(ItemStack.EMPTY);
        } catch (RuntimeException e) {
            return ItemStack.EMPTY;
        }
    }

    /** The item id string used everywhere in the model: {@code fluid:ns:path}. */
    public static String itemIdOf(ItemStack stack) {
        String id = fluidIdOf(stack);
        return id == null ? JeiIngredients.idOf(stack) : PREFIX + id;
    }

    public static ItemStack carrier(ResourceLocation fluidId) {
        ItemStack stack = new ItemStack(Items.BUCKET);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.EMPTY.update(tag -> tag.putString(TAG, fluidId.toString())));
        stack.set(DataComponents.ITEM_NAME, nameOf(fluidId));
        return stack;
    }

    /**
     * The stack for an id of the model: a carrier for {@code fluid:ns:path} (when that fluid exists), else the item of
     * that registry id; {@link ItemStack#EMPTY} when it is unknown (the mod is not installed).
     */
    public static ItemStack stackOf(String id) {
        try {
            if (isFluidId(id)) {
                ResourceLocation fluid = ResourceLocation.parse(id.substring(PREFIX.length()));
                if (BuiltInRegistries.FLUID.getOptional(fluid)
                    .filter(f -> f != Fluids.EMPTY)
                    .isEmpty()) return ItemStack.EMPTY;
                return carrier(fluid);
            }
            if (isIngredientId(id)) return JeiIngredients.stackOf(id);
            return StackIds.parse(id);
        } catch (RuntimeException e) {
            return ItemStack.EMPTY;
        }
    }

    /**
     * Like {@link #stackOf}, but safe on a dedicated server: it reads only the registries, never StackIds (whose
     * client and JEI types a server cannot link). A subtyped id (after {@code ~}) gives its plain item without the data.
     */
    public static ItemStack serverStackOf(String id) {
        try {
            if (isFluidId(id)) return stackOf(id);
            if (id.startsWith(JeiIngredients.PREFIX)) return ItemStack.EMPTY; // constant, inlined: no JEI class is loaded
            int at = id.indexOf('~');
            String name = at < 0 ? id : id.substring(0, at);
            ResourceLocation key = ResourceLocation.tryParse(name);
            if (key == null) return ItemStack.EMPTY;
            return BuiltInRegistries.ITEM.getOptional(key)
                .map(ItemStack::new)
                .orElse(ItemStack.EMPTY);
        } catch (RuntimeException e) {
            return ItemStack.EMPTY;
        }
    }

    /** The fluid's own name where it has a block ("Water"), else its id. */
    private static Component nameOf(ResourceLocation id) {
        try {
            Fluid fluid = BuiltInRegistries.FLUID.getOptional(id)
                .orElse(Fluids.EMPTY);
            var block = fluid.defaultFluidState()
                .createLegacyBlock()
                .getBlock();
            if (block != net.minecraft.world.level.block.Blocks.AIR) return block.getName();
        } catch (RuntimeException ignored) {
            // falls back to the id
        }
        return Component.literal(id.toString());
    }

    // ---------------------------------------------------------------- drawing

    private static final Map<String, IDrawable> drawables = new HashMap<>();

    public static void reset() {
        drawables.clear();
        JeiIngredients.reset();
        StackIds.reset();
    }

    /** {@code g.renderFakeItem(stack, x, y)}, or the fluid's picture (as JEI draws it in its list) for a carrier stack. */
    public static void item(GuiGraphics g, ItemStack stack, int x, int y) {
        if (!jeiPicture(g, stack, x, y)) g.renderFakeItem(stack, x, y);
    }

    /**
     * Draws JEI's picture of a fluid or other ingredient carrier and returns true; false (nothing drawn) for an item or when
     * JEI has no picture for it. A failed picture is remembered, so it is not rebuilt every frame.
     */
    private static boolean drawWarned;

    public static boolean jeiPicture(GuiGraphics g, ItemStack stack, int x, int y) {
        String id = fluidIdOf(stack);
        if (id != null && Calculator.available()) {
            if (!drawables.containsKey(id)) drawables.put(id, makeDrawable(id));
            IDrawable d = drawables.get(id);
            if (d == null) return false;
            try {
                d.draw(g, x, y);
                return true;
            } catch (RuntimeException | LinkageError e) {
                // never again for this fluid: the item picture is drawn instead
                drawables.put(id, null);
                if (!drawWarned) {
                    drawWarned = true;
                    NeiAddon.LOGGER.warn("Could not draw fluid {}; fluids that fail are drawn as items", id, e);
                }
                return false;
            }
        }
        return isIngredient(stack) && JeiIngredients.draw(g, stack, x, y);
    }

    private static IDrawable makeDrawable(String id) {
        try {
            var helpers = Calculator.runtime.getJeiHelpers();
            Holder<Fluid> fluid = BuiltInRegistries.FLUID.getHolder(ResourceLocation.parse(id))
                .map(h -> (Holder<Fluid>) h)
                .orElse(null);
            if (fluid == null) return null;
            return drawable(helpers.getPlatformFluidHelper(), helpers.getGuiHelper(), fluid);
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    private static <T> IDrawable drawable(IPlatformFluidHelper<T> helper, IGuiHelper gui, Holder<Fluid> fluid) {
        return gui.createDrawableIngredient(helper.getFluidIngredientType(), helper.create(fluid, helper.bucketVolume()));
    }

    // ---------------------------------------------------------------- names and tooltips

    /** The stack's name: a fluid's own display name as JEI shows it ("Petroleum Gas"), else the item's hover name. */
    public static Component name(ItemStack stack) {
        String id = fluidIdOf(stack);
        if (id != null && Calculator.available()) {
            try {
                Holder<Fluid> fluid = fluidHolder(id);
                if (fluid != null) {
                    var helpers = Calculator.runtime.getJeiHelpers();
                    return Component.literal(
                        displayName(helpers.getPlatformFluidHelper(), Calculator.runtime.getIngredientManager(), fluid));
                }
            } catch (RuntimeException ignored) {
                // falls back to the stored name
            }
        }
        if (isIngredient(stack)) return JeiIngredients.name(stack);
        return stack.getHoverName();
    }

    private static <T> String displayName(IPlatformFluidHelper<T> helper, IIngredientManager manager, Holder<Fluid> fluid) {
        return manager.getIngredientHelper(helper.getFluidIngredientType())
            .getDisplayName(helper.create(fluid, helper.bucketVolume()));
    }

    /**
     * The tooltip lines of a stack: for a fluid what JEI shows for it (its traits, then the amount in millibuckets),
     * else the item's own tooltip.
     */
    public static List<Component> tooltip(ItemStack stack, long milliBuckets, Item.TooltipContext context, Player player,
        TooltipFlag flag) {
        // drawn every frame while a bookmark or tree node is hovered, and every mod adds its lines: the lines are kept
        // for 100 ms for the same stack, amount and held keys (Shift, Ctrl and Alt can change what mods show)
        long now = System.nanoTime();
        int keys = (flag.isAdvanced() ? 1 : 0) | (McCompat.shift() ? 2 : 0) | (McCompat.ctrl() ? 4 : 0) | (McCompat.alt() ? 8 : 0);
        if (tipLines != null && now - tipAt < 100_000_000L && tipAmount == milliBuckets && tipKeys == keys
            && (tipStack == stack || ItemStack.matches(tipStack, stack))) return tipLines;
        List<Component> lines = tooltipNow(stack, milliBuckets, context, player, flag);
        tipBuilt++;
        tipStack = stack;
        tipAmount = milliBuckets;
        tipKeys = keys;
        tipAt = now;
        tipLines = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(lines));
        return tipLines;
    }

    private static ItemStack tipStack;
    /** How many times the lines were built (the test driver reads it to see the reuse work). */
    static int tipBuilt;
    private static long tipAmount, tipAt;
    private static int tipKeys;
    private static List<Component> tipLines;

    private static List<Component> tooltipNow(ItemStack stack, long milliBuckets, Item.TooltipContext context, Player player,
        TooltipFlag flag) {
        String id = fluidIdOf(stack);
        if (id != null && Calculator.available()) {
            try {
                Holder<Fluid> fluid = fluidHolder(id);
                if (fluid != null) {
                    var helpers = Calculator.runtime.getJeiHelpers();
                    return fluidTooltip(helpers.getPlatformFluidHelper(), Calculator.runtime.getIngredientManager(), fluid,
                        Math.max(1, milliBuckets), flag);
                }
            } catch (RuntimeException e) {
                NeiAddon.LOGGER.debug("Could not build the tooltip of fluid {}", id, e);
            }
        }
        if (isIngredient(stack)) {
            List<Component> shown = JeiIngredients.tooltip(stack, milliBuckets, flag);
            if (shown != null) return shown;
        }
        List<Component> lines = stack.getTooltipLines(context, player, flag);
        if (milliBuckets > 0 && StackIds.anyMilli() && isMilli(stack)) {
            lines = new java.util.ArrayList<>(lines);
            StackIds.replaceMilliLine(lines, milliBuckets);
        }
        return lines;
    }

    @SuppressWarnings("deprecation")
    private static <T> List<Component> fluidTooltip(IPlatformFluidHelper<T> helper, IIngredientManager manager,
        Holder<Fluid> fluid, long milliBuckets, TooltipFlag flag) {
        long units = Math.max(1, helper.bucketVolume() / 1000) * milliBuckets;
        return JeiIngredients.rendererTooltip(manager.getIngredientRenderer(helper.getFluidIngredientType()), helper.create(fluid, units), flag);
    }

    private static Holder<Fluid> fluidHolder(String id) {
        return BuiltInRegistries.FLUID.getHolder(ResourceLocation.parse(id))
            .map(h -> (Holder<Fluid>) h)
            .orElse(null);
    }

    /** The namespace the item or fluid comes from. */
    public static String namespaceOf(ItemStack stack) {
        String id = fluidIdOf(stack);
        if (id != null) return ResourceLocation.parse(id)
            .getNamespace();
        if (isIngredient(stack)) return JeiIngredients.namespaceOf(stack);
        return BuiltInRegistries.ITEM.getKey(stack.getItem())
            .getNamespace();
    }

    /** A JEI focus on this stack: the fluid for a carrier stack, the item otherwise. */
    public static IFocus<?> focus(IJeiRuntime rt, RecipeIngredientRole role, ItemStack stack) {
        var helpers = rt.getJeiHelpers();
        String id = fluidIdOf(stack);
        if (id != null) {
            Holder<Fluid> fluid = BuiltInRegistries.FLUID.getHolder(ResourceLocation.parse(id))
                .map(h -> (Holder<Fluid>) h)
                .orElse(null);
            if (fluid != null) return fluidFocus(helpers.getPlatformFluidHelper(), helpers.getFocusFactory(), role, fluid);
        }
        if (isIngredient(stack)) {
            IFocus<?> other = JeiIngredients.focus(rt, role, stack);
            if (other != null) return other;
        }
        return helpers.getFocusFactory()
            .createFocus(role, VanillaTypes.ITEM_STACK, stack);
    }

    private static <T> IFocus<T> fluidFocus(IPlatformFluidHelper<T> helper, IFocusFactory factory, RecipeIngredientRole role,
        Holder<Fluid> fluid) {
        return factory.createFocus(role, helper.getFluidIngredientType(), helper.create(fluid, helper.bucketVolume()));
    }

    /** Whether this id can be handled by the item-only features (autocraft, pull, chat links of items). */
    public static boolean usable(String id) {
        return !isNonItemId(id);
    }
}
