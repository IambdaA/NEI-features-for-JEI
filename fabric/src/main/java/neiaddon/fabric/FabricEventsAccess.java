package neiaddon.fabric;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;

/** The hooks the mixins call (the mixin package cannot see the package-private {@link FabricEvents}). */
public final class FabricEventsAccess {

    /** False when the client half did not start (no JEI): the mixins then leave the game alone. */
    public static volatile boolean active;

    private FabricEventsAccess() {}

    public static boolean charTyped(Screen screen, int codePoint, int modifiers) {
        return active && FabricEvents.charTyped(screen, codePoint, modifiers);
    }

    public static void pre(Screen screen, GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        if (active) FabricEvents.pre(screen, graphics, mouseX, mouseY, partialTick);
    }

    public static void foreground(Screen screen, GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        if (active) FabricEvents.foreground(screen, graphics, mouseX, mouseY, partialTick);
    }

    public static void post(Screen screen, GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        if (active) FabricEvents.post(screen, graphics, mouseX, mouseY, partialTick);
    }

    public static void tooltip(GuiGraphicsExtractor graphics) {
        if (active) FabricEvents.tooltip(graphics);
    }

    public static void frameDone() {
        if (active) FabricEvents.frameDone();
    }
}
