package neiaddon;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

/**
 * The key and mouse button numbers the addon uses, the same names in every version. Up to 26.2 Minecraft takes GLFW's
 * numbers; from 26.3 it takes SDL's (a key is its scancode, the buttons count from 1). The addon's own events and code
 * keep the old button numbers: 0 left, 1 right, 2 middle ({@link #legacyButton}, {@link #mcButton} convert at the edge).
 */
public final class Keys {

    private Keys() {}

    public static final int UNKNOWN = GLFW.GLFW_KEY_UNKNOWN;
    public static final int ESCAPE = GLFW.GLFW_KEY_ESCAPE;
    public static final int ENTER = GLFW.GLFW_KEY_ENTER;
    public static final int KP_ENTER = GLFW.GLFW_KEY_KP_ENTER;
    public static final int BACKSPACE = GLFW.GLFW_KEY_BACKSPACE;
    public static final int DELETE = GLFW.GLFW_KEY_DELETE;
    public static final int HOME = GLFW.GLFW_KEY_HOME;
    public static final int END = GLFW.GLFW_KEY_END;
    public static final int UP = GLFW.GLFW_KEY_UP;
    public static final int DOWN = GLFW.GLFW_KEY_DOWN;
    public static final int LEFT = GLFW.GLFW_KEY_LEFT;
    public static final int RIGHT = GLFW.GLFW_KEY_RIGHT;
    public static final int KP_0 = GLFW.GLFW_KEY_KP_0;
    public static final int F7 = GLFW.GLFW_KEY_F7;
    public static final int A = GLFW.GLFW_KEY_A;
    public static final int B = GLFW.GLFW_KEY_B;
    public static final int C = GLFW.GLFW_KEY_C;
    public static final int D = GLFW.GLFW_KEY_D;
    public static final int F = GLFW.GLFW_KEY_F;
    public static final int G = GLFW.GLFW_KEY_G;
    public static final int L = GLFW.GLFW_KEY_L;
    public static final int P = GLFW.GLFW_KEY_P;
    public static final int R = GLFW.GLFW_KEY_R;
    public static final int S = GLFW.GLFW_KEY_S;
    public static final int T = GLFW.GLFW_KEY_T;
    public static final int U = GLFW.GLFW_KEY_U;
    public static final int V = GLFW.GLFW_KEY_V;
    public static final int X = GLFW.GLFW_KEY_X;
    public static final int Z = GLFW.GLFW_KEY_Z;
    public static final int PRESS = GLFW.GLFW_PRESS;

    /** The left button, as the addon numbers buttons. */
    public static final int MOUSE_LEFT = 0;

    /** A button number as Minecraft reports it, in the addon's numbering (0 left, 1 right, 2 middle, 3 and up the side buttons). */
    public static int legacyButton(int button) {
        return button;
    }

    /** The addon's button number as Minecraft takes it (the inverse of {@link #legacyButton}). */
    public static int mcButton(int button) {
        return button;
    }

    /** Whether a mouse button (the addon's numbering) is down now, read from the system, not from what Minecraft was told. */
    public static boolean mouseDown(int button) {
        return GLFW.glfwGetMouseButton(Minecraft.getInstance().getWindow().getWindow(), button) == GLFW.GLFW_PRESS;
    }
}
