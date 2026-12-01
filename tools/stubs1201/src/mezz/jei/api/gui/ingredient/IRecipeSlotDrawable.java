package mezz.jei.api.gui.ingredient;
import java.util.List;
import net.minecraft.network.chat.Component;
/** Stub for the plain-Java checks (1.20.1): the tooltip call RecipeShape makes on an output slot (L13). */
public interface IRecipeSlotDrawable extends IRecipeSlotView {
    List<Component> getTooltip();
}
