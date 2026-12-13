package neiaddon.forge;

import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;
import neiaddon.event.Bus;
import neiaddon.event.ClientChatReceivedEvent;
import neiaddon.event.ClientTickEvent;
import neiaddon.event.ItemTooltipEvent;
import neiaddon.event.RenderFrameEvent;
import neiaddon.event.ScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import neiaddon.Keys;

/**
 * Hooks Forge's events to the addon's own bus. One Forge listener per priority that has handlers, so the order
 * against other mods' listeners (JEI's) is Forge's own.
 */
final class ForgeEvents {

    private ForgeEvents() {}

    private static EventPriority priority(neiaddon.event.EventPriority p) {
        return switch (p) {
            case HIGHEST -> EventPriority.HIGHEST;
            case HIGH -> EventPriority.HIGH;
            case NORMAL -> EventPriority.NORMAL;
            case LOW -> EventPriority.LOW;
            case LOWEST -> EventPriority.LOWEST;
        };
    }

    /** Listens to {@code nativeType} once per priority that has handlers for {@code ours}; {@code back} carries a cancel over. */
    private static <N extends net.minecraftforge.eventbus.api.Event, E extends neiaddon.event.Event> void bridge(Class<N> nativeType, Class<E> ours,
        Function<N, E> wrap, BiConsumer<N, E> back) {
        for (neiaddon.event.EventPriority p : neiaddon.event.EventPriority.values()) {
            if (!Bus.hasHandlers(ours, p)) continue;
            MinecraftForge.EVENT_BUS.addListener(priority(p), false, nativeType, (N event) -> {
                E mine = wrap.apply(event);
                Bus.post(mine, p);
                back.accept(event, mine);
            });
        }
    }

    /** Forge posts its tick events twice a tick (START and END); the addon's tick and frame events are the END ones. */
    private static <N extends net.minecraftforge.event.TickEvent, E extends neiaddon.event.Event> void bridgeEnd(
        Class<N> nativeType, Class<E> ours, Supplier<E> make) {
        for (neiaddon.event.EventPriority p : neiaddon.event.EventPriority.values()) {
            if (!Bus.hasHandlers(ours, p)) continue;
            MinecraftForge.EVENT_BUS.addListener(priority(p), false, nativeType, (N event) -> {
                if (event.phase == net.minecraftforge.event.TickEvent.Phase.END) Bus.post(make.get(), p);
            });
        }
    }

    static void install() {
        bridge(
            net.minecraftforge.client.event.ScreenEvent.Render.Pre.class,
            ScreenEvent.Render.Pre.class,
            e -> new ScreenEvent.Render.Pre(e.getScreen(), e.getGuiGraphics(), e.getMouseX(), e.getMouseY(), e.getPartialTick()),
            (n, m) -> {});
        bridge(
            net.minecraftforge.client.event.ScreenEvent.Render.Post.class,
            ScreenEvent.Render.Post.class,
            e -> new ScreenEvent.Render.Post(e.getScreen(), e.getGuiGraphics(), e.getMouseX(), e.getMouseY(), e.getPartialTick()),
            (n, m) -> {});
        bridge(
            net.minecraftforge.client.event.ScreenEvent.MouseButtonPressed.Pre.class,
            ScreenEvent.MouseButtonPressed.Pre.class,
            e -> new ScreenEvent.MouseButtonPressed.Pre(e.getScreen(), e.getMouseX(), e.getMouseY(), e.getButton()),
            (n, m) -> {
                if (m.isCanceled()) n.setCanceled(true);
            });
        // a press of a mouse button, before any screen sees it (EMI's item list takes its presses on the way in); presses only
        for (neiaddon.event.EventPriority p : neiaddon.event.EventPriority.values()) {
            if (!Bus.hasHandlers(neiaddon.event.InputEvent.MouseButtonPre.class, p)) continue;
            MinecraftForge.EVENT_BUS.addListener(priority(p), false, net.minecraftforge.client.event.InputEvent.MouseButton.Pre.class,
                (net.minecraftforge.client.event.InputEvent.MouseButton.Pre event) -> {
                    if (event.getAction() != Keys.PRESS) return;
                    neiaddon.event.InputEvent.MouseButtonPre mine = new neiaddon.event.InputEvent.MouseButtonPre(event.getButton());
                    Bus.post(mine, p);
                    if (mine.isCanceled()) event.setCanceled(true);
                });
        }
        bridge(
            net.minecraftforge.client.event.ScreenEvent.MouseButtonReleased.Pre.class,
            ScreenEvent.MouseButtonReleased.Pre.class,
            e -> new ScreenEvent.MouseButtonReleased.Pre(e.getScreen(), e.getMouseX(), e.getMouseY(), e.getButton()),
            (n, m) -> {
                if (m.isCanceled()) n.setCanceled(true);
            });
        bridge(
            net.minecraftforge.client.event.ScreenEvent.MouseDragged.Pre.class,
            ScreenEvent.MouseDragged.Pre.class,
            e -> new ScreenEvent.MouseDragged.Pre(e.getScreen(), e.getMouseX(), e.getMouseY(), e.getMouseButton(), e.getDragX(), e.getDragY()),
            (n, m) -> {
                if (m.isCanceled()) n.setCanceled(true);
            });
        bridge(
            net.minecraftforge.client.event.ScreenEvent.MouseScrolled.Pre.class,
            ScreenEvent.MouseScrolled.Pre.class,
            e -> new ScreenEvent.MouseScrolled.Pre(e.getScreen(), e.getMouseX(), e.getMouseY(), e.getScrollDelta()),
            (n, m) -> {
                if (m.isCanceled()) n.setCanceled(true);
            });
        bridge(
            net.minecraftforge.client.event.ScreenEvent.KeyPressed.Pre.class,
            ScreenEvent.KeyPressed.Pre.class,
            e -> new ScreenEvent.KeyPressed.Pre(e.getScreen(), e.getKeyCode(), e.getScanCode(), e.getModifiers()),
            (n, m) -> {
                if (m.isCanceled()) n.setCanceled(true);
            });
        bridge(
            net.minecraftforge.client.event.ScreenEvent.KeyReleased.Pre.class,
            ScreenEvent.KeyReleased.Pre.class,
            e -> new ScreenEvent.KeyReleased.Pre(e.getScreen(), e.getKeyCode(), e.getScanCode(), e.getModifiers()),
            (n, m) -> {
                if (m.isCanceled()) n.setCanceled(true);
            });
        bridge(
            net.minecraftforge.client.event.ScreenEvent.CharacterTyped.Pre.class,
            ScreenEvent.CharacterTyped.Pre.class,
            e -> new ScreenEvent.CharacterTyped.Pre(e.getScreen(), e.getCodePoint(), e.getModifiers()),
            (n, m) -> {
                if (m.isCanceled()) n.setCanceled(true);
            });
        bridge(
            net.minecraftforge.client.event.ScreenEvent.Opening.class,
            ScreenEvent.Opening.class,
            e -> new ScreenEvent.Opening(e.getCurrentScreen(), e.getNewScreen()),
            (n, m) -> {});
        bridgeEnd(net.minecraftforge.event.TickEvent.ClientTickEvent.class, ClientTickEvent.Post.class, ClientTickEvent.Post::new);
        bridgeEnd(net.minecraftforge.event.TickEvent.RenderTickEvent.class, RenderFrameEvent.Post.class, RenderFrameEvent.Post::new);
        bridge(
            net.minecraftforge.client.event.ClientChatReceivedEvent.class,
            ClientChatReceivedEvent.class,
            e -> new ClientChatReceivedEvent(e.getMessage()),
            (n, m) -> {});
        bridge(
            net.minecraftforge.event.entity.player.ItemTooltipEvent.class,
            ItemTooltipEvent.class,
            e -> new ItemTooltipEvent(e.getItemStack(), e.getToolTip()),
            (n, m) -> {});
    }
}
