package neiaddon;

import java.lang.reflect.Method;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * The background of JEI's own buttons, so a button of ours inside one of JEI's tabs looks like its neighbours and follows
 * the same resource packs. JEI's {@code Textures} hands it out in one of three ways: {@code getButtonForState} (JEI 15 and
 * 19), one getter per state (early JEI 29 and 30) or {@code getButtonBackground} (later JEI), each with its own order of
 * arguments.
 */
final class JeiButtonLook {

    private static boolean failed;
    private static Method textures, forState, background, draw;
    private static Method[] states;
    /** The getters, index = pressed * 2 + hovered. */
    private static final String[] GETTERS = { "getButtonEnabled", "getButtonHighlight", "getButtonPressed", "getButtonPressedHighlight" };

    private JeiButtonLook() {}

    /** Draws the button; false (and one warning) when JEI's textures are not reachable. */
    static boolean draw(GuiGraphicsExtractor g, int x, int y, int size, boolean pressed, boolean hovered) {
        if (failed) return false;
        try {
            if (textures == null) lookUp();
            Object all = textures.invoke(null);
            Object look;
            if (forState != null) look = forState.invoke(all, pressed, true, hovered);
            else if (background != null) look = background.invoke(all, true, hovered, pressed);
            else look = states[(pressed ? 2 : 0) + (hovered ? 1 : 0)].invoke(all);
            draw.invoke(look, g, x, y, size, size);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            failed = true;
            NeiAddon.LOGGER.warn("Could not draw JEI's button look; a plain button is drawn instead", e);
            return false;
        }
    }

    private static void lookUp() throws ReflectiveOperationException {
        Method get = Class.forName("mezz.jei.common.Internal")
            .getMethod("getTextures");
        Class<?> type = get.getReturnType();
        forState = stateMethod(type, "getButtonForState");
        background = forState == null ? stateMethod(type, "getButtonBackground") : null;
        if (forState == null && background == null) {
            states = new Method[GETTERS.length];
            for (int i = 0; i < GETTERS.length; i++) states[i] = type.getMethod(GETTERS[i]);
        }
        // every state has the same type; its public draw is looked up once
        Method any = forState != null ? forState : background != null ? background : states[0];
        draw = any.getReturnType()
            .getMethod("draw", GuiGraphicsExtractor.class, int.class, int.class, int.class, int.class);
        textures = get;
    }

    private static Method stateMethod(Class<?> type, String name) {
        try {
            return type.getMethod(name, boolean.class, boolean.class, boolean.class);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }
}
