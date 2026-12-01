package neiaddon.smoketest;

import net.minecraft.client.gui.components.Button;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

/** NeoForge entry of the test driver ({@link SmokeCore}): ticks and screen setup. */
@Mod(value = "neiaddon_smoketest", dist = Dist.CLIENT)
public final class NeifSmokeTest {

    public NeifSmokeTest() {
        SmokeCore core = new SmokeCore();
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> core.tick());
        NeoForge.EVENT_BUS.addListener((ScreenEvent.Init.Post e) -> {
            Button b = core.fakeWidget(e.getScreen());
            if (b != null) e.addListener(b);
        });
    }
}
