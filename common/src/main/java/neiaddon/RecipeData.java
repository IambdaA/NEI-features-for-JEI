package neiaddon;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;

/**
 * One recipe turned into what the bookmark panel stores (no JEI classes, so the model code stays testable).
 *
 * <p>
 * Results: one {@link Part} per distinct item, counts added up. Ingredients: one {@link Part} per distinct
 * <em>chosen</em> item, its factor being the sum over every slot that accepts it (six slots with one iron ingot each =
 * 6), with {@link Part#options} listing every item such a slot accepts (tags).
 */
public final class RecipeData {

    public static final class Part {

        /** The item (count 1). */
        public final ItemStack stack;
        /** How many one run of the recipe makes (results) or uses (ingredients). */
        public final long factor;
        /** Registry ids of every item the slot accepts; contains the id of {@link #stack}. */
        public final List<String> options;
        /** An ingredient whose tag slot the player picked (a saved tag default or a kept pick; #39). */
        public boolean picked;
        /** A result that drops only with a chance below 100%: shown with its recipe, never counted as made. */
        public boolean chanced;

        public Part(ItemStack stack, long factor, List<String> options) {
            this.stack = stack.copyWithCount(1);
            this.factor = Math.max(1, factor);
            this.options = options;
        }

        public String itemId() {
            return idOf(stack);
        }
    }

    public final String recipeId;
    public final List<Part> results = new ArrayList<>();
    public final List<Part> ingredients = new ArrayList<>();

    public RecipeData(String recipeId) {
        this.recipeId = recipeId;
    }

    public static String idOf(ItemStack stack) {
        String fluid = FluidStacks.itemIdOf(stack);
        if (fluid != null) return fluid;
        String subtyped = StackIds.subtypeId(stack);
        if (subtyped != null) return subtyped;
        return itemId(stack.getItem());
    }

    /** The item's registry id as text, built once per item. */
    public static String itemId(net.minecraft.world.item.Item item) {
        String id = ITEM_IDS.get(item);
        if (id == null) {
            id = BuiltInRegistries.ITEM.getKey(item)
                .toString();
            ITEM_IDS.put(item, id);
        }
        return id;
    }

    /** Item ids as text, built once per item (idOf runs per slot in scans and per frame in highlights). */
    private static final java.util.Map<net.minecraft.world.item.Item, String> ITEM_IDS = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * The result the recipe is known by (its icon in the bookmarks): the first one that is not chanced, else the first
     * one. Null when there are no results.
     */
    public Part lead() {
        if (results.isEmpty()) return null;
        for (Part part : results) {
            if (!part.chanced) return part;
        }
        return results.get(0);
    }

    public boolean isEmpty() {
        return results.isEmpty() || ingredients.isEmpty();
    }
}
