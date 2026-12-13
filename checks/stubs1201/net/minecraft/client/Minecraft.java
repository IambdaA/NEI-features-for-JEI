package net.minecraft.client;
import net.minecraft.client.gui.screens.Screen;
public class Minecraft {
  public static class Gui { public Screen screen() { return null; } public void setScreen(Screen s) {} }
  public static class Options { public final KeyMapping keyInventory = new KeyMapping(); }
  public final Options options = new Options();
  public net.minecraft.client.sounds.SoundManager getSoundManager() { return new net.minecraft.client.sounds.SoundManager(); }
  public final Gui gui = new Gui();
  public final net.minecraft.client.gui.Font font = new net.minecraft.client.gui.Font();
  public Object level; public net.minecraft.world.entity.player.Player player; public net.minecraft.client.multiplayer.MultiPlayerGameMode gameMode;
  public static Minecraft getInstance() { return new Minecraft(); }
  public boolean hasShiftDown() { return false; }
  public boolean hasControlDown() { return false; }
  public boolean hasAltDown() { return false; }
}
