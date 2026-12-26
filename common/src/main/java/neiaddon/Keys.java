package neiaddon;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import org.lwjgl.sdl.SDLMouse;

/**
 * The key and mouse button numbers the addon uses, the same names in every version. Up to 26.2 Minecraft takes GLFW's
 * numbers; from 26.3 it takes SDL's (a key is its scancode, the buttons count from 1). The addon's own events and code
 * keep the old button numbers: 0 left, 1 right, 2 middle ({@link #legacyButton}, {@link #mcButton} convert at the edge).
 */
public final class Keys {

    private Keys() {}

    public static final int UNKNOWN = 0;
    public static final int ESCAPE = InputConstants.KEY_ESCAPE;
    public static final int ENTER = InputConstants.KEY_RETURN;
    public static final int KP_ENTER = InputConstants.KEY_NUMPADENTER;
    public static final int BACKSPACE = InputConstants.KEY_BACKSPACE;
    public static final int DELETE = InputConstants.KEY_DELETE;
    public static final int HOME = InputConstants.KEY_HOME;
    public static final int END = InputConstants.KEY_END;
    public static final int UP = InputConstants.KEY_UP;
    public static final int DOWN = InputConstants.KEY_DOWN;
    public static final int LEFT = InputConstants.KEY_LEFT;
    public static final int RIGHT = InputConstants.KEY_RIGHT;
    public static final int KP_0 = InputConstants.KEY_NUMPAD0;
    public static final int F7 = InputConstants.KEY_F7;
    public static final int A = InputConstants.KEY_A;
    public static final int B = InputConstants.KEY_B;
    public static final int C = InputConstants.KEY_C;
    public static final int D = InputConstants.KEY_D;
    public static final int F = InputConstants.KEY_F;
    public static final int G = InputConstants.KEY_G;
    public static final int L = InputConstants.KEY_L;
    public static final int P = InputConstants.KEY_P;
    public static final int R = InputConstants.KEY_R;
    public static final int S = InputConstants.KEY_S;
    public static final int T = InputConstants.KEY_T;
    public static final int U = InputConstants.KEY_U;
    public static final int V = InputConstants.KEY_V;
    public static final int X = InputConstants.KEY_X;
    public static final int Z = InputConstants.KEY_Z;
    public static final int PRESS = InputConstants.PRESS;

    /** The left button, as the addon numbers buttons. */
    public static final int MOUSE_LEFT = 0;

    /** A button number as Minecraft reports it, in the addon's numbering (0 left, 1 right, 2 middle, 3 and up the side buttons). */
    public static int legacyButton(int button) {
        return button == InputConstants.MOUSE_BUTTON_LEFT ? 0 : button == InputConstants.MOUSE_BUTTON_RIGHT ? 1
            : button == InputConstants.MOUSE_BUTTON_MIDDLE ? 2 : button - 1;
    }

    /** The addon's button number as Minecraft takes it (the inverse of {@link #legacyButton}). */
    public static int mcButton(int button) {
        return button == 0 ? InputConstants.MOUSE_BUTTON_LEFT : button == 1 ? InputConstants.MOUSE_BUTTON_RIGHT
            : button == 2 ? InputConstants.MOUSE_BUTTON_MIDDLE : button + 1;
    }

    /** Whether a mouse button (the addon's numbering) is down now, read from the system, not from what Minecraft was told. */
    public static boolean mouseDown(int button) {
        int mask = SDLMouse.SDL_GetMouseState((java.nio.FloatBuffer) null, (java.nio.FloatBuffer) null);
        return (mask & (1 << (mcButton(button) - 1))) != 0;
    }
}
