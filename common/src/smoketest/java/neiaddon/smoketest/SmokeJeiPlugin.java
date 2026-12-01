package neiaddon.smoketest;

import java.util.Optional;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * The JEI side of the test driver: the runtime JEI hands over and the commands that need it ({@code search},
 * {@code finditem}, {@code showrecipes}, {@code showuses}). Only JEI's public API is used.
 *
 * <p>SmokeCore touches this class only through {@link #ready()}, inside a catch of {@link LinkageError}: without JEI this
 * class cannot load (it implements JEI's IModPlugin), and the driver still loads and reports the commands as not ready.
 */
@JeiPlugin
public final class SmokeJeiPlugin implements IModPlugin {

    private static volatile IJeiRuntime runtime;

    /** An entry of JEI's ingredient list: the ingredient object (compared by equality) and its display name. */
    public record Hit(Object ingredient, String name) {}

    @Override
    public ResourceLocation getPluginUid() {
        return ResourceLocation.fromNamespaceAndPath("neiaddon_smoketest", "driver");
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime jeiRuntime) {
        runtime = jeiRuntime;
    }

    @Override
    public void onRuntimeUnavailable() {
        runtime = null;
    }

    /** Whether JEI's runtime is up. */
    static boolean ready() {
        return runtime != null;
    }

    private static IJeiRuntime runtime() {
        IJeiRuntime r = runtime;
        if (r == null) throw new IllegalStateException("JEI runtime not ready");
        return r;
    }

    /** Puts text into JEI's ingredient filter (empty text clears it). */
    static void search(String text) {
        runtime().getIngredientFilter().setFilterText(text);
    }

    /** Opens JEI's recipes for the item as its output ({@code uses} false) or as its input ({@code uses} true). */
    static void show(ItemStack stack, boolean uses) {
        IJeiRuntime r = runtime();
        RecipeIngredientRole role = uses ? RecipeIngredientRole.INPUT : RecipeIngredientRole.OUTPUT;
        r.getRecipesGui().show(r.getJeiHelpers().getFocusFactory().createFocus(role, VanillaTypes.ITEM_STACK, stack));
    }

    /** The ingredient list entry under the mouse (after the game's mouse moved there), or null. */
    static Hit listHit() {
        Optional<ITypedIngredient<?>> under = runtime().getIngredientListOverlay().getIngredientUnderMouse();
        return under.isPresent() ? hit(under.get()) : null;
    }

    private static <T> Hit hit(ITypedIngredient<T> typed) {
        String name = runtime().getJeiHelpers().getIngredientManager()
                .getIngredientHelper(typed.getType()).getDisplayName(typed.getIngredient());
        return new Hit(typed.getIngredient(), name);
    }
}
