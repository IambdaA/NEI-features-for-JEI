package net.neoforged.neoforge.client.event;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
public class ScreenEvent {
  public static class Base { public Screen getScreen() { return null; } public void setCanceled(boolean b) {} }
  public static class MouseButtonBase extends Base { public double getMouseX() { return 0; } public double getMouseY() { return 0; } public int getButton() { return 0; } }
  public static class MouseScrolled { public static class Pre extends MouseButtonBase { public double getScrollDeltaY() { return 0; } } }
  public static class MouseButtonPressed { public static class Pre extends MouseButtonBase {} }
  public static class MouseButtonReleased { public static class Pre extends MouseButtonBase {} }
  public static class MouseDragged { public static class Pre extends MouseButtonBase {} }
  public static class Opening extends Base { public Screen getNewScreen() { return null; } }
  public static class CharacterTyped { public static class Pre extends Base { public int getCodePoint() { return 0; } } }
  public static class KeyPressed { public static class Pre extends Base { public int getKeyCode() { return 0; } } }
  public static class Render { public static class Foreground extends Base { public GuiGraphicsExtractor getGuiGraphics() { return null; }
     public int getMouseX() { return 0; } public int getMouseY() { return 0; } } }
}
