package neiaddon.smoketest;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.gui.components.Button;

/** Fabric entry of the test driver ({@link SmokeCore}): ticks and screen setup. */
public final class NeifSmokeTest implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        SmokeCore core = new SmokeCore();
        ClientTickEvents.END_CLIENT_TICK.register(mc -> core.tick());
        ScreenEvents.AFTER_INIT.register((client, screen, sw, sh) -> {
            Button b = core.fakeWidget(screen);
            if (b != null) Screens.getWidgets(screen).add(b);
        });
    }
}
