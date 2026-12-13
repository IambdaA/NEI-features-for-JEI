package neiaddon;

import neiaddon.event.ClientTickEvent;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import neiaddon.event.SubscribeEvent;

/**
 * A chat message on joining a world: it asks players to report anything that works differently from NEI on GitHub. Shown
 * once per game session, a few seconds after joining (after the JEI++ note, if that one shows); the "turn off" link
 * (caught in {@link ShareClient}, nothing is sent to the server) or the setting (Inventory > Release Note in Chat) turns
 * it off.
 */
public final class ReleaseNote {

    /** The command the "turn off" link carries; it never reaches the server. */
    static final String COMMAND = "neiaddon_hide_release_note";
    /** The issue tracker; also opened by Settings > Report Issues. */
    static final String URL = "https://github.com/IambdaA/NEI-features-for-JEI/issues/";
    private static final int DELAY_TICKS = 100;

    private static boolean shown;
    private static int inWorldTicks;

    private ReleaseNote() {}

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        if (shown) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            inWorldTicks = 0;
            return;
        }
        if (++inWorldTicks < DELAY_TICKS) return;
        shown = true;
        if (!AddonConfig.RELEASE_NOTE.get()) return;
        mc.player.sendSystemMessage(message());
    }

    private static Component message() {
        MutableComponent github = Component.literal("GitHub")
            .withStyle(style -> style.withColor(ChatFormatting.AQUA)
                .withUnderlined(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, URL))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(URL))));
        MutableComponent hide = Lang.text("neiaddon.notes.turn_off")
            .withStyle(style -> style.withColor(ChatFormatting.GRAY)
                .withUnderlined(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/" + COMMAND))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Lang.text("neiaddon.notes.release_turn_off_hover"))));
        return Component.literal(Lang.get("neiaddon.common.prefix") + " ")
            .withStyle(ChatFormatting.GOLD)
            .append(withLink("neiaddon.notes.release", github, ChatFormatting.YELLOW))
            .append(hide);
    }

    /**
     * The text of {@code key} (one {@code %s} where the link goes) as a coloured component with {@code link} put in at
     * that place, so a translation can move the link.
     */
    static MutableComponent withLink(String key, Component link, ChatFormatting color) {
        String mark = "\u0001";
        String text = Lang.get(key, mark);
        int at = text.indexOf(mark);
        if (at < 0) return Component.literal(text).withStyle(color);
        return Component.literal(text.substring(0, at)).withStyle(color)
            .append(link)
            .append(Component.literal(text.substring(at + mark.length())).withStyle(color));
    }

    /** The "turn off" link was clicked. */
    static void dismiss() {
        AddonConfig.RELEASE_NOTE.set(false);
        AddonConfig.RELEASE_NOTE.save();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.sendSystemMessage(Component.literal(Lang.get("neiaddon.common.prefix") + " " + Lang.get("neiaddon.notes.release_off"))
                .withStyle(ChatFormatting.GRAY));
        }
    }
}
