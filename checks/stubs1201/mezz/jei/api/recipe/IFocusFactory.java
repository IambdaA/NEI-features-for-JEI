package mezz.jei.api.recipe;
import mezz.jei.api.ingredients.IIngredientType;
public interface IFocusFactory {
  <V> IFocus<V> createFocus(RecipeIngredientRole role, IIngredientType<V> type, V ingredient);
  IFocusGroup getEmptyFocusGroup();
}
