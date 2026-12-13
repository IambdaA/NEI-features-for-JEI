package neiaddon;

import java.util.ArrayList;
import java.util.List;
import neiaddon.event.ClientTickEvent;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import neiaddon.event.Bus;
import neiaddon.event.SubscribeEvent;

/**
 * Reports the errors {@link Bus} catches: the first error of a handler goes to the log in full, and a handler that is
 * switched off is named once in chat, so a player knows which feature stopped and can report it.
 */
public final class HandlerErrors {

    /** Chat lines waiting for a player (a handler can fail on the title screen). */
    private static final List<String> pending = new ArrayList<>();

    private HandlerErrors() {}

    static void install() {
        Bus.onHandlerError = (name, error) -> NeiAddon.LOGGER.error("Error in {}; it keeps running until it fails {} times", name, Bus.MAX_FAILURES, error);
        Bus.onHandlerDisabled = (name, error) -> {
            NeiAddon.LOGGER.error("{} failed {} times and is switched off until the game restarts", name, Bus.MAX_FAILURES, error);
            synchronized (pending) {
                pending.add(name.substring(name.lastIndexOf('.', name.lastIndexOf('.') - 1) + 1));
            }
        };
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        List<String> names;
        synchronized (pending) {
            if (pending.isEmpty()) return;
            names = new ArrayList<>(pending);
            pending.clear();
        }
        for (String name : names) {
            mc.player.sendSystemMessage(Component.literal(Lang.get("neiaddon.common.prefix") + " " + Lang.get("neiaddon.notes.handler_error", name))
                .withStyle(ChatFormatting.RED));
        }
    }
}
