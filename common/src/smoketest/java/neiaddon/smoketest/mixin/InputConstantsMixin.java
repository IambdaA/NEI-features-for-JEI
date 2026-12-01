package neiaddon.smoketest.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import neiaddon.smoketest.SmokeCore;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Keys the driver holds ({@link SmokeCore#HELD}: {@code press}, and the modifiers of {@code key} / {@code click}) count as down
 * for vanilla's checks, such as Screen.hasShiftDown() and hasControlDown(), which ask InputConstants.isKeyDown.
 *
 * <p>26.2 is not obfuscated: the method is {@code isKeyDown(Window, int)} with Mojang's name on NeoForge and Fabric alike, so
 * there is no refmap and no remapping. {@code require} stays 1, so a name that matches nothing fails at startup.
 */
@Mixin(InputConstants.class)
public class InputConstantsMixin {

    @Inject(method = "isKeyDown", at = @At("HEAD"), cancellable = true)
    private static void neiaddon_smoketest$held(Window window, int key, CallbackInfoReturnable<Boolean> cir) {
        if (SmokeCore.HELD.contains(key)) cir.setReturnValue(true);
    }
}
