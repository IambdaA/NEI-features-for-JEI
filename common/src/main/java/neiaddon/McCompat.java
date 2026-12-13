package neiaddon;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;

/**
 * The client calls that differ between Minecraft versions, so the code that uses them reads the same in every version.
 * A difference used in one place stays there as an //#if block; one used in many places belongs here.
 */
public final class McCompat {

    private McCompat() {}

    /** The open screen, or null. */
    public static Screen screen() {
        return Minecraft.getInstance().gui.screen();
    }

    static void setScreen(Screen screen) {
        Minecraft.getInstance().gui.setScreen(screen);
    }

    /**
     * Whether the key pressed is the one this mapping is bound to (NeoForge's isActiveAndMatches, without its conflict
     * contexts and modifiers, which these mappings do not use; vanilla's own check works the same on every loader).
     */
    static boolean matches(KeyMapping mapping, InputConstants.Key key) {
        return key.getType() == InputConstants.Type.KEYBOARD && mapping.matches(new KeyEvent(key.getValue(), 0, 0
            , false
            ));
    }

    /** The partial tick of the frame being drawn (26.4 no longer passes it to the draw methods). */
    public static float partialTick() {
        return Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
    }

    /** Whether Shift is held. */
    public static boolean shift() {
        return Minecraft.getInstance().hasShiftDown();
    }

    /** Whether Ctrl (Cmd on a Mac) is held. */
    public static boolean ctrl() {
        return Minecraft.getInstance().hasControlDown();
    }

    /** Whether Alt is held. */
    public static boolean alt() {
        return Minecraft.getInstance().hasAltDown();
    }

    static ChatComponent chat() {
        return Minecraft.getInstance().gui.hud.getChat();
    }

    /** A file-name safe id of the world or server being played, or null in menus. */
    static String worldKey() {
        Minecraft mc = Minecraft.getInstance();
        try {
            if (mc.getSingleplayerServer() != null) {
                return "sp-" + mc.getSingleplayerServer()
                    .getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                    .normalize()
                    .getFileName();
            }
            if (mc.getCurrentServer() != null) return "mp-" + mc.getCurrentServer().ip;
        } catch (RuntimeException ignored) {}
        return null;
    }

    static int guiTicks() {
        return Minecraft.getInstance().gui.hud.getGuiTicks();
    }
}
