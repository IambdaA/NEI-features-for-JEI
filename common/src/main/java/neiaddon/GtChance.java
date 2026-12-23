package neiaddon;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import mezz.jei.api.gui.IRecipeLayoutDrawable;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;

/**
 * Which GregTech outputs drop only sometimes. JEI draws GregTech's chance through GregTech's own LDLib widgets, so the
 * tooltip lines of the output slots do not show it ({@link RecipeShape#chancedSlot}). This reads the GregTech recipe
 * behind the layout by reflection, so the addon has no GregTech classes at compile time.
 *
 * <p>
 * Checked in GregTech 1.20.1 7.5.3 (Forge): the JEI recipe object is the {@code GTRecipe} itself, with a public
 * {@code outputs} map from a capability to a list of {@code Content}. An item {@code Content.content} is a vanilla
 * {@code Ingredient}; a fluid one is a {@code FluidIngredient}, whose {@code getStacks()} gives Forge fluid stacks.
 * {@code Content.isChanced()} is true for 0 &lt; chance &lt; maxChance, the same test GregTech draws its chance with.
 * {@code GTRecipeWrapper.recipe} holds the same recipe for a wrapper-style layout.
 *
 * <p>
 * Any failure logs one warning and leaves the slots as the tooltip rule read them.
 */
public final class GtChance {

    private static final String RECIPE = "com.gregtechceu.gtceu.api.recipe.GTRecipe";
    private static final String WRAPPER = "com.gregtechceu.gtceu.integration.jei.recipe.GTRecipeWrapper";
    private static final String ITEM_CAP = "com.gregtechceu.gtceu.api.capability.recipe.ItemRecipeCapability";
    private static final String FLUID_CAP = "com.gregtechceu.gtceu.api.capability.recipe.FluidRecipeCapability";

    private static final AtomicBoolean WARNED = new AtomicBoolean();
    /** Reflected members by "class.name", so each is looked up once. */
    private static final Map<String, Field> FIELDS = new ConcurrentHashMap<>();
    private static final Map<String, Method> METHODS = new ConcurrentHashMap<>();
    /** Recipe ids whose ambiguous group was already logged. */
    private static final Set<String> LOGGED = ConcurrentHashMap.newKeySet();

    private GtChance() {}

    /** One GregTech output stack: its item or fluid id, its amount, and whether it drops only sometimes. */
    public record Entry(String id, long amount, boolean chanced) {}

    /** One JEI output slot as the tree reads it: the id of the item or fluid it shows, and its amount. */
    public record Want(String id, long count) {}

    /**
     * The chanced flag of each slot ({@code null} when GregTech lists no output with the slot's id), and the ids whose
     * outputs could not be told apart by amount (all of them are flagged chanced).
     */
    public record Resolution(List<Boolean> flags, List<String> ambiguous) {}

    /**
     * Matches JEI's output slots to GregTech's outputs, by id. An id whose GregTech outputs are all guaranteed (or all
     * chanced) gives every slot of that id the same flag. When both kinds share an id, a slot takes the one GregTech
     * output with its amount, as long as each slot gets exactly one and no two slots share one; otherwise every slot of
     * that id is flagged chanced, since over-crafting is the safe side. A GregTech output with no slot matches nothing.
     */
    public static Resolution resolve(List<Entry> gt, List<Want> wants) {
        List<Boolean> flags = new ArrayList<>(Collections.nCopies(wants.size(), (Boolean) null));
        List<String> ambiguous = new ArrayList<>();
        Set<String> ids = new LinkedHashSet<>();
        for (Want want : wants) ids.add(want.id());
        for (String id : ids) {
            List<Integer> slots = new ArrayList<>();
            for (int s = 0; s < wants.size(); s++) {
                if (wants.get(s).id().equals(id)) slots.add(s);
            }
            List<Integer> group = new ArrayList<>();
            for (int g = 0; g < gt.size(); g++) {
                if (gt.get(g).id().equals(id)) group.add(g);
            }
            if (group.isEmpty()) continue;
            boolean anyChanced = false;
            boolean anyGuaranteed = false;
            for (int g : group) {
                if (gt.get(g).chanced()) anyChanced = true;
                else anyGuaranteed = true;
            }
            if (!(anyChanced && anyGuaranteed)) {
                for (int s : slots) flags.set(s, anyChanced);
                continue;
            }
            // mixed: each slot needs exactly one GregTech output of its amount, and no two slots may share one
            Set<Integer> used = new HashSet<>();
            List<Boolean> picked = new ArrayList<>();
            boolean resolvable = true;
            for (int s : slots) {
                int found = -1;
                int matches = 0;
                for (int g : group) {
                    if (gt.get(g).amount() == wants.get(s).count()) {
                        found = g;
                        matches++;
                    }
                }
                if (matches != 1 || !used.add(found)) {
                    resolvable = false;
                    break;
                }
                picked.add(gt.get(found).chanced());
            }
            if (resolvable) {
                for (int i = 0; i < slots.size(); i++) flags.set(slots.get(i), picked.get(i));
            } else {
                for (int s : slots) flags.set(s, Boolean.TRUE);
                ambiguous.add(id);
            }
        }
        return new Resolution(flags, ambiguous);
    }

    /**
     * Sets {@link RecipeShape.Slot#chanced} on the output slots of a GregTech recipe, matched to GregTech's outputs by id
     * and amount (see {@link #resolve}). A slot with no GregTech output of its id keeps its tooltip reading. Does nothing
     * for other recipes.
     */
    static void apply(String recipeId, IRecipeLayoutDrawable<?> layout, List<RecipeShape.Slot> outputs) {
        if (outputs.isEmpty()) return;
        try {
            Object recipe = recipeOf(layout.getRecipe());
            if (recipe == null) return;
            List<Want> wants = new ArrayList<>();
            for (RecipeShape.Slot slot : outputs) {
                // the flag follows the alt chosen at read time (the one the tree and the bookmark use)
                RecipeShape.Alt chosen = slot.chosen();
                wants.add(new Want(chosen.id(), chosen.count()));
            }
            Resolution r = resolve(entriesOf(recipe), wants);
            if (!r.ambiguous().isEmpty() && LOGGED.add(recipeId)) {
                NeiAddon.LOGGER.info("GregTech recipe {}: outputs of {} have mixed chances and no matching amounts; all count as chanced",
                    recipeId, r.ambiguous());
            }
            // all lookups worked: only now change the slots
            for (int i = 0; i < outputs.size(); i++) {
                if (r.flags().get(i) != null) outputs.get(i).setChanced(r.flags().get(i));
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (WARNED.compareAndSet(false, true)) {
                NeiAddon.LOGGER.warn("Could not read GregTech's chanced outputs; their slots use the tooltip lines", e);
            }
        }
    }

    /** The GregTech recipe of a JEI recipe object (the recipe itself, or a GregTech wrapper's), or null for others. */
    private static Object recipeOf(Object recipe) throws ReflectiveOperationException {
        if (recipe == null) return null;
        String name = recipe.getClass().getName();
        if (name.equals(RECIPE)) return recipe;
        if (name.equals(WRAPPER)) return field(recipe.getClass(), "recipe").get(recipe);
        return null;
    }

    /** The item and fluid outputs of a GregTech recipe, one entry per stack. */
    private static List<Entry> entriesOf(Object gt) throws ReflectiveOperationException {
        List<Entry> result = new ArrayList<>();
        Map<?, ?> outputs = (Map<?, ?>) field(gt.getClass(), "outputs").get(gt);
        for (Map.Entry<?, ?> entry : outputs.entrySet()) {
            String cap = entry.getKey().getClass().getName();
            if (!cap.equals(ITEM_CAP) && !cap.equals(FLUID_CAP)) continue;
            for (Object content : (Iterable<?>) entry.getValue()) {
                boolean chanced = (Boolean) method(content.getClass(), "isChanced").invoke(content);
                Object value = field(content.getClass(), "content").get(content);
                if (value instanceof Ingredient ingredient) {
                    for (ItemStack stack : ingredient.items().map(ItemStack::new).toList()) {
                        if (!stack.isEmpty()) result.add(new Entry(RecipeData.idOf(stack), stack.getCount(), chanced));
                    }
                } else if (value != null) {
                    Object[] stacks = (Object[]) method(value.getClass(), "getStacks").invoke(value);
                    for (Object fluidStack : stacks) {
                        Fluid fluid = (Fluid) method(fluidStack.getClass(), "getFluid").invoke(fluidStack);
                        if (fluid == null || fluid == Fluids.EMPTY) continue;
                        long amount = (Integer) method(fluidStack.getClass(), "getAmount").invoke(fluidStack);
                        String id = RecipeData.idOf(FluidStacks.carrier(BuiltInRegistries.FLUID.getKey(fluid)));
                        result.add(new Entry(id, amount, chanced));
                    }
                }
            }
        }
        return result;
    }

    private static Field field(Class<?> type, String name) throws NoSuchFieldException {
        String key = type.getName() + "." + name;
        Field f = FIELDS.get(key);
        if (f == null) {
            f = type.getField(name);
            FIELDS.put(key, f);
        }
        return f;
    }

    private static Method method(Class<?> type, String name) throws NoSuchMethodException {
        String key = type.getName() + "#" + name;
        Method m = METHODS.get(key);
        if (m == null) {
            m = type.getMethod(name);
            METHODS.put(key, m);
        }
        return m;
    }
}
