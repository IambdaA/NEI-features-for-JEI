package net.minecraft.client.gui;
import java.util.List;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix3x2fStack;
public class GuiGraphicsExtractor {
  public void fill(int a, int b, int c, int d, int color) {}
  public void text(Font f, String s, int x, int y, int color, boolean shadow) {}
  public void text(Font f, FormattedCharSequence s, int x, int y, int color) {}
  public void fakeItem(ItemStack s, int x, int y) {}
  public void itemDecorations(Font f, ItemStack s, int x, int y, String text) {}
  public void nextStratum() {}
  public void blit(Object pipeline, net.minecraft.resources.Identifier id, int x, int y, float u, float v, int w, int h, int tw, int th) {}
  public void enableScissor(int a, int b, int c, int d) {}
  public void disableScissor() {}
  public Matrix3x2fStack pose() { return new Matrix3x2fStack(); }
  public void setTooltipForNextFrame(Font f, List<FormattedCharSequence> l, int x, int y) {}
}
