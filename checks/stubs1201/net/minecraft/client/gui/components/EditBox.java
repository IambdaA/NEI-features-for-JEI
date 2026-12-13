package net.minecraft.client.gui.components;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.*;
import net.minecraft.network.chat.Component;
public class EditBox {
  public EditBox(Font f, int x, int y, int w, int h, Component c) {}
  public void setMaxLength(int n) {}
  public void setResponder(java.util.function.Consumer<String> r) {}
  public String getValue() { return ""; } public void setValue(String s) {}
  public void setFocused(boolean b) {} public boolean isFocused() { return false; }
  public int getX() { return 0; } public int getY() { return 0; } public int getWidth() { return 0; } public int getHeight() { return 0; }
  public boolean keyPressed(KeyEvent e) { return false; } public boolean charTyped(CharacterEvent e) { return false; }
  public boolean mouseClicked(MouseButtonEvent e, boolean d) { return false; }
  public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float d) {}
}
