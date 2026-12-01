package neiaddon.smoketest.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import neiaddon.smoketest.SmokeCore;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Keys the driver holds ({@link SmokeCore#HELD}: {@code press}, and the modifiers of {@code key} / {@code click}) count as down
 * for vanilla's checks, such as Screen.hasShiftDown() and hasControlDown(), which ask InputConstants.isKeyDown.
 *
 * <p>The method names: {@code isKeyDown} (Mojang names: NeoForge runs and dev runs) and {@code method_15987} (Fabric's
 * intermediary names, from the Loom layered mappings of 1.21.1: {@code m (JI)Z a method_15987 isKeyDown}). NeoForge has no
 * SRG names in 1.21.1, so there is no third name. The driver is built without a refmap ({@code remap = false}), so the names
 * are matched as written; {@code require} stays 1, so a name that matches nothing fails at startup.
 */
@Mixin(value = InputConstants.class, remap = false)
public class InputConstantsMixin {

    @Inject(method = {"isKeyDown", "method_15987"}, at = @At("HEAD"), cancellable = true, remap = false)
    private static void neiaddon_smoketest$held(long window, int key, CallbackInfoReturnable<Boolean> cir) {
        if (SmokeCore.HELD.contains(key)) cir.setReturnValue(true);
    }
}
