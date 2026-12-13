package neiaddon.fabric;

import net.minecraft.client.gui.screens.Screen;

/** The two hooks the mixins call (the mixin package cannot see the package-private {@link FabricEvents}). */
public final class FabricEventsAccess {

    /** False when the client half did not start (no JEI): the mixins then leave the game alone. */
    public static volatile boolean active;

    private FabricEventsAccess() {}

    public static boolean charTyped(Screen screen, char c, int modifiers) {
        return active && FabricEvents.charTyped(screen, c, modifiers);
    }

    public static void opening(Screen current, Screen next) {
        if (active) FabricEvents.opening(current, next);
    }
}
