package mezz.jei.api.recipe.advanced;
import mezz.jei.api.gui.IRecipeLayoutDrawable;
import mezz.jei.api.gui.buttons.IIconButtonController;
public interface IRecipeButtonControllerFactory { <T> IIconButtonController createButtonController(IRecipeLayoutDrawable<T> layout); }
