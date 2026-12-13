package mezz.jei.api.recipe;
import java.util.Optional;
import mezz.jei.api.gui.IRecipeLayoutDrawable;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.recipe.types.IRecipeType;
import net.minecraft.resources.Identifier;
public interface IRecipeManager {
  <R> IRecipeLookup<R> createRecipeLookup(IRecipeType<R> t);
  <T> IRecipeCategory<T> getRecipeCategory(IRecipeType<T> t);
  <T> Optional<IRecipeLayoutDrawable<T>> createRecipeLayoutDrawable(IRecipeCategory<T> c, T r, IFocusGroup g);
  Optional<IRecipeType<?>> getRecipeType(Identifier uid);
}
