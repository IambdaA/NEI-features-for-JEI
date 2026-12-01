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
 * <p>26.1.x is not obfuscated: the game (NeoForge and Fabric alike) has Mojang's names, so only {@code isKeyDown} is matched,
 * with the signature {@code isKeyDown(Window, int)} of 26.1.2. The driver is not remapped; {@code require} stays 1, so a
 * name or signature that matches nothing fails at startup.
 */
@Mixin(InputConstants.class)
public class InputConstantsMixin {

    @Inject(method = "isKeyDown", at = @At("HEAD"), cancellable = true)
    private static void neiaddon_smoketest$held(Window window, int key, CallbackInfoReturnable<Boolean> cir) {
        if (SmokeCore.HELD.contains(key)) cir.setReturnValue(true);
    }
}
