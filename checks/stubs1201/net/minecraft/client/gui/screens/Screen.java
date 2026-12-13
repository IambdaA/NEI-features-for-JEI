package net.minecraft.client.gui.screens;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.*;
import net.minecraft.network.chat.Component;
public class Screen {
  public int width; public int height; protected Font font = new Font();
  protected Screen(Component title) {}
  protected void init() {}
  public void onClose() {}
  public boolean isPauseScreen() { return true; }
  public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float d) {}
  public boolean mouseClicked(MouseButtonEvent e, boolean dbl) { return false; }
  public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) { return false; }
  public boolean mouseReleased(MouseButtonEvent e) { return false; }
  public boolean mouseScrolled(double x, double y, double sx, double sy) { return false; }
  public boolean keyPressed(KeyEvent e) { return false; }
  public boolean charTyped(CharacterEvent e) { return false; }
}
