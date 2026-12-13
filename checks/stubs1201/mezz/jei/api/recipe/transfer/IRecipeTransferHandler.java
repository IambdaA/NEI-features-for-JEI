package mezz.jei.api.recipe.transfer;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
public interface IRecipeTransferHandler<C extends AbstractContainerMenu, R> {
  @Deprecated(since = "30.30.0", forRemoval = true)
  IRecipeTransferError transferRecipe(C container, R recipe, IRecipeSlotsView recipeSlots, Player player, boolean maxTransfer, boolean doTransfer);
}
