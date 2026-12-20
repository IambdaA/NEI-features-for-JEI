package neiaddon;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import mezz.jei.api.gui.ingredient.IRecipeSlotView;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Refined Storage 2 crafting grids (wired and wireless, any subclass of {@code AbstractCraftingGridContainerMenu})
 * reached by reflection, so autocrafting works even when no JEI transfer handler is registered for the menu.
 * Any reflection failure disables this cleanly with one warning.
 */
public final class Rs2Crafting {

    private static final String MENU = "com.refinedmods.refinedstorage.common.grid.AbstractCraftingGridContainerMenu";
    private static final String RESULT = "com.refinedmods.refinedstorage.common.grid.CraftingGridResultSlot";
    private static final String ITEM_RESOURCE = "com.refinedmods.refinedstorage.common.support.resource.ItemResource";

    private static boolean broken;
    private static Method getMatrixSlots;
    private static Method clearMethod;
    private static Method onInsertMethod;
    private static Object entireResourceMode;
    private static Method getAvailableList;
    private static Method transferMethod;
    private static Method listRemove;
    private static Method ofItemStack;

    private Rs2Crafting() {}

    /** Whether {@code menu} is a Refined Storage 2 crafting grid (or subclass). */
    public static boolean isTerminal(AbstractContainerMenu menu) {
        if (menu == null) return false;
        for (Class<?> c = menu.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            if (c.getName().equals(MENU)) return true;
        }
        return false;
    }

    /** Did an RS2 reflection lookup fail? */
    public static boolean broken() {
        return broken;
    }

    /** Whether {@code slot} is RS2's crafting grid result slot. */
    public static boolean isOutput(Slot slot) {
        return slot != null && slot.getClass().getName().equals(RESULT);
    }

    /** The RS2 crafting grid's result slot, or null. */
    static Slot output(AbstractContainerMenu menu) {
        if (!isTerminal(menu)) return null;
        for (Slot slot : menu.slots) {
            if (isOutput(slot)) return slot;
        }
        for (Slot slot : menu.slots) {
            if (slot instanceof ResultSlot) return slot;
        }
        return null;
    }

    /** The RS2 crafting grid's 3x3 matrix slots. */
    static List<Slot> grid(AbstractContainerMenu menu) {
        if (!isTerminal(menu)) return List.of();
        if (!broken) {
            try {
                if (getMatrixSlots == null) {
                    getMatrixSlots = menu.getClass().getMethod("getCraftingMatrixSlots");
                }
                if (getMatrixSlots.invoke(menu) instanceof List<?> list && !list.isEmpty()) {
                    List<Slot> slots = new ArrayList<>(list.size());
                    for (Object o : list) {
                        if (o instanceof Slot s) slots.add(s);
                    }
                    if (!slots.isEmpty()) return slots;
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                broke("could not read the crafting grid matrix slots", e);
            }
        }
        List<Slot> fallback = new ArrayList<>();
        for (Slot slot : menu.slots) {
            if (slot.container instanceof CraftingContainer) fallback.add(slot);
        }
        return fallback;
    }

    /** Puts the RS2 crafting grid's items back into the storage network ({@code menu.clear(false)}). */
    public static boolean clearGrid(AbstractContainerMenu menu) {
        if (broken || !isTerminal(menu)) return false;
        try {
            if (clearMethod == null) {
                clearMethod = menu.getClass().getMethod("clear", boolean.class);
            }
            clearMethod.invoke(menu, false);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broke("could not clear the crafting grid", e);
            return false;
        }
    }

    /** Inserts the cursor's full stack into the RS2 storage network ({@code menu.onInsert(ENTIRE_RESOURCE, false)}). */
    public static boolean putCarriedIntoNetwork(AbstractContainerMenu menu) {
        if (broken || !isTerminal(menu) || menu.getCarried().isEmpty()) return false;
        try {
            if (onInsertMethod == null) {
                Class<?> insertMode = Class.forName("com.refinedmods.refinedstorage.api.network.node.grid.GridInsertMode");
                for (Object constant : insertMode.getEnumConstants()) {
                    if ("ENTIRE_RESOURCE".equals(String.valueOf(constant))) {
                        entireResourceMode = constant;
                        break;
                    }
                }
                if (entireResourceMode == null) return false;
                onInsertMethod = menu.getClass().getMethod("onInsert", insertMode, boolean.class);
            }
            return Boolean.TRUE.equals(onInsertMethod.invoke(menu, entireResourceMode, false));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broke("could not insert the cursor stack into the network", e);
            return false;
        }
    }

    /** Whether {@code category} is the vanilla crafting category RS2's crafting grid accepts. */
    public static boolean isCraftingCategory(IRecipeCategory<?> category) {
        return category != null && "minecraft:crafting".equals(category.getRecipeType().getUid().toString());
    }

    private static void ensureTransferMethods(AbstractContainerMenu menu) throws ReflectiveOperationException {
        if (ofItemStack == null) {
            Class<?> itemRes = Class.forName(ITEM_RESOURCE);
            ofItemStack = itemRes.getMethod("ofItemStack", ItemStack.class);
        }
        if (getAvailableList == null) {
            getAvailableList = menu.getClass().getMethod("getAvailableListForRecipeTransfer");
        }
        if (listRemove == null) {
            Class<?> resourceList = Class.forName("com.refinedmods.refinedstorage.api.resource.list.MutableResourceList");
            Class<?> resourceKey = Class.forName("com.refinedmods.refinedstorage.api.resource.ResourceKey");
            listRemove = resourceList.getMethod("remove", resourceKey, long.class);
        }
        if (transferMethod == null) {
            transferMethod = menu.getClass().getMethod("transferRecipe", List.class);
        }
    }

    /** Checks whether RS2's network + grid + player inventory cover one craft of {@code slots}. */
    public static boolean canTransfer(AbstractContainerMenu menu, IRecipeCategory<?> category, IRecipeSlotsView slots) {
        if (broken || !isTerminal(menu) || !isCraftingCategory(category) || slots == null) return false;
        try {
            ensureTransferMethods(menu);
            Object available = getAvailableList.invoke(menu);
            for (IRecipeSlotView slotView : slots.getSlotViews(RecipeIngredientRole.INPUT)) {
                if (slotView.isEmpty()) continue;
                boolean found = false;
                for (ItemStack possibility : slotView.getItemStacks().toList()) {
                    if (possibility.isEmpty()) continue;
                    Object key = ofItemStack.invoke(null, possibility);
                    if (listRemove.invoke(available, key, 1L) != null) {
                        found = true;
                        break;
                    }
                }
                if (!found) return false;
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broke("could not check recipe transfer availability", e);
            return false;
        }
    }

    /** Explains which recipe inputs RS2's network + grid + player inventory are short of, or null when craftable. */
    public static String whyNot(IJeiRuntime rt, AbstractContainerMenu menu, IRecipeCategory<?> category, IRecipeSlotsView slots) {
        if (!isCraftingCategory(category)) return Lang.get("neiaddon.autocraft.why.not_in_grid");
        if (broken || !isTerminal(menu) || slots == null) return Lang.get("neiaddon.autocraft.why.not_in_grid");
        try {
            ensureTransferMethods(menu);
            Object available = getAvailableList.invoke(menu);
            Map<String, Integer> missing = new LinkedHashMap<>();
            for (IRecipeSlotView slotView : slots.getSlotViews(RecipeIngredientRole.INPUT)) {
                if (slotView.isEmpty()) continue;
                List<ItemStack> possibilities = slotView.getItemStacks().toList();
                boolean found = false;
                for (ItemStack possibility : possibilities) {
                    if (possibility.isEmpty()) continue;
                    Object key = ofItemStack.invoke(null, possibility);
                    if (listRemove.invoke(available, key, 1L) != null) {
                        found = true;
                        break;
                    }
                }
                if (!found) {
                    String name = displayedName(rt, slotView, possibilities);
                    missing.merge(name, 1, Integer::sum);
                }
            }
            if (missing.isEmpty()) return null;
            StringBuilder out = new StringBuilder();
            for (Map.Entry<String, Integer> e : missing.entrySet()) {
                if (out.length() > 0) out.append(", ");
                out.append(e.getKey());
                if (e.getValue() > 1) out.append(" x").append(e.getValue());
            }
            return Lang.get("neiaddon.autocraft.why.missing", out);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broke("could not check missing recipe inputs", e);
            return Lang.get("neiaddon.autocraft.why.not_in_grid");
        }
    }

    /** Sends RS2's crafting grid recipe transfer packet directly via {@code menu.transferRecipe(inputs)}. */
    public static boolean transfer(AbstractContainerMenu menu, IRecipeCategory<?> category, IRecipeSlotsView slots) {
        if (broken || !isTerminal(menu) || !isCraftingCategory(category) || slots == null) return false;
        try {
            ensureTransferMethods(menu);
            List<List<Object>> inputs = new ArrayList<>();
            for (IRecipeSlotView slotView : slots.getSlotViews(RecipeIngredientRole.INPUT)) {
                List<ItemStack> stacks = new ArrayList<>(slotView.getItemStacks().toList());
                Optional<ItemStack> displayed = slotView.getDisplayedIngredient().flatMap(ITypedIngredient::getItemStack);
                if (displayed.isPresent()) {
                    ItemStack d = displayed.get();
                    int idx = -1;
                    for (int i = 0; i < stacks.size(); i++) {
                        if (ItemStack.isSameItemSameComponents(stacks.get(i), d)) {
                            idx = i;
                            break;
                        }
                    }
                    if (idx > 0) {
                        stacks.remove(idx);
                        stacks.add(0, d);
                    }
                }
                List<Object> slotResources = new ArrayList<>(stacks.size());
                for (ItemStack s : stacks) {
                    if (!s.isEmpty()) slotResources.add(ofItemStack.invoke(null, s));
                }
                inputs.add(slotResources);
            }
            transferMethod.invoke(menu, inputs);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broke("could not transfer recipe into crafting grid", e);
            return false;
        }
    }

    private static String displayedName(IJeiRuntime rt, IRecipeSlotView slotView, List<ItemStack> possibilities) {
        Optional<ITypedIngredient<?>> displayed = slotView.getDisplayedIngredient();
        if (displayed.isPresent() && rt != null) {
            return ingredientName(rt, displayed.get());
        }
        if (!possibilities.isEmpty()) {
            return possibilities.get(0).getHoverName().getString();
        }
        return "?";
    }

    private static <I> String ingredientName(IJeiRuntime rt, ITypedIngredient<I> ingredient) {
        return rt.getIngredientManager()
            .getIngredientHelper(ingredient.getType())
            .getDisplayName(ingredient.getIngredient());
    }

    private static void broke(String what, Throwable e) {
        if (!broken) {
            broken = true;
            NeiAddon.LOGGER.warn("Refined Storage 2 crafting grid fallback is off: {}", what, e);
        }
    }
}
