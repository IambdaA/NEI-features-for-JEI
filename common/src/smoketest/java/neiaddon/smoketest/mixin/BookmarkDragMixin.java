package neiaddon.smoketest.mixin;

import neiaddon.smoketest.SmokeCore;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * The bookmark drag ends as soon as GLFW says the real left button is up (a release that was lost). The driver presses the
 * button only through MouseHandler, never for real, so while its {@code mousedown} holds ({@link SmokeCore#MOUSE_HELD}) the
 * button counts as down here. Test driver only; the addon is targeted by name (the driver is built without it).
 */
@Mixin(targets = "neiaddon.BookmarkDrag", remap = false)
public class BookmarkDragMixin {

    @Redirect(method = "render", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwGetMouseButton(JI)I"), remap = false)
    private static int neiaddon_smoketest$held(long window, int button) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && SmokeCore.MOUSE_HELD) return GLFW.GLFW_PRESS;
        return GLFW.glfwGetMouseButton(window, button);
    }
}
