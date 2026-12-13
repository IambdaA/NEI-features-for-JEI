package mezz.jei.api.gui.buttons;
import mezz.jei.api.gui.builder.ITooltipBuilder;
import mezz.jei.api.gui.inputs.IJeiUserInput;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.Rect2i;
public interface IIconButtonController {
  boolean onPress(IJeiUserInput input);
  default void getTooltips(ITooltipBuilder tooltip) {}
  default void initState(IButtonState state) { updateState(state); }
  default void updateState(IButtonState state) {}
  default void drawExtras(GuiGraphicsExtractor g, Rect2i buttonArea, int mouseX, int mouseY, float partialTicks) {}
}
