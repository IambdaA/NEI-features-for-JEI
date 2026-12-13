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
 * A chat message on joining a world, shown only with EMI installed: the addon works with EMI, and it asks players to
 * report anything missing or off on GitHub. Shown once per game session, a few seconds after joining (after the release
 * note, if that one shows); the "turn off" link (caught in {@link ShareClient}, nothing is sent to the server) or the
 * setting (Inventory > EMI Note in Chat) turns it off.
 */
public final class EmiNote {

    /** The command the "turn off" link carries; it never reaches the server. */
    static final String COMMAND = "neiaddon_hide_emi_note";
    private static final int DELAY_TICKS = 140;

    private static boolean shown;
    private static int inWorldTicks;

    private EmiNote() {}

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
        if (!EmiCompat.installed() || !AddonConfig.EMI_NOTE.get()) return;
        mc.player.sendSystemMessage(message());
    }

    private static Component message() {
        MutableComponent github = Component.literal("GitHub")
            .withStyle(style -> style.withColor(ChatFormatting.AQUA)
                .withUnderlined(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, ReleaseNote.URL))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(ReleaseNote.URL))));
        MutableComponent hide = Lang.text("neiaddon.notes.turn_off")
            .withStyle(style -> style.withColor(ChatFormatting.GRAY)
                .withUnderlined(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/" + COMMAND))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Lang.text("neiaddon.notes.emi_turn_off_hover"))));
        return Component.literal(Lang.get("neiaddon.common.prefix") + " ")
            .withStyle(ChatFormatting.GOLD)
            .append(ReleaseNote.withLink("neiaddon.notes.emi", github, ChatFormatting.YELLOW))
            .append(hide);
    }

    /** The "turn off" link was clicked. */
    static void dismiss() {
        AddonConfig.EMI_NOTE.set(false);
        AddonConfig.EMI_NOTE.save();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.sendSystemMessage(Component.literal(Lang.get("neiaddon.common.prefix") + " " + Lang.get("neiaddon.notes.emi_off"))
                .withStyle(ChatFormatting.GRAY));
        }
    }
}
