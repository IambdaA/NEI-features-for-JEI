package neiaddon;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import neiaddon.event.EventPriority;
import neiaddon.event.SubscribeEvent;
import neiaddon.event.ScreenEvent;
import neiaddon.platform.ClientPlatform;

/**
 * Buttons in JEI's bottom-left button row (after "bookmarks" and "history"): N opens this addon's settings, S the subsets
 * menu ({@link Subsets}). With the Top position the subsets button is "Item Subsets" at the top centre of the screen
 * instead, and the row keeps only N, while the window leaves room above it (otherwise S is back in the row).
 */
public final class ConfigButton {

    private ConfigButton() {}

    /** Is N drawn: the screen has the list's buttons, even while the list is hidden (Ctrl+O), when N alone stays. */
    private static boolean visible(Screen s) {
        return s != null && BookmarkPanel.supports(s) && NeiAddon.clientReady && Calculator.runtime != null;
    }

    /** Is JEI's item list on: S, the top subsets button and JEI's own buttons go with it. */
    private static boolean listOn() {
        return JeiAreas.listShown();
    }

    /** Lang keys, looked up where they are drawn (the language can change while the game runs). */
    private static final String[] LABELS = { "neiaddon.configbutton.label_options", "neiaddon.configbutton.label_subsets", "neiaddon.configbutton.label_bookmarks" };
    private static final String[] TIPS = { "neiaddon.configbutton.tip_options", "neiaddon.configbutton.tip_subsets", "neiaddon.configbutton.tip_bookmarks" };
    private static final String[] MODES = { "neiaddon.options.inventory.cheat_mode.recipe_mode", "neiaddon.options.inventory.cheat_mode.utility_mode",
        "neiaddon.options.inventory.cheat_mode.cheat_mode" };
    /** The top subsets button: NEI's name, 150 x 16, centred at the top of the screen. */
    private static final String TOP_LABEL = "neiaddon.configbutton.top_label";
    private static final int TOP_W = 150;
    private static final int TOP_H = 16;
    private static final int TOP_Y = 2;
    /** The top button is drawn only when the container's window starts more than this many pixels below the screen top. */
    private static final int TOP_ROOM = 20;

    /** NEI's options button tooltip: its name, the cheat mode (gold: utility, red: cheat) and how to change it. */
    private static List<FormattedCharSequence> tipLines(int button) {
        if (button == 2) {
            return List.of(Lang.text(TIPS[2])
                .getVisualOrderText(),
                Lang.text("neiaddon.configbutton.bookmarks_tip")
                    .withStyle(ChatFormatting.GRAY)
                    .getVisualOrderText());
        }
        if (button == 1) {
            return List.of(Lang.text(TIPS[1])
                .getVisualOrderText(),
                Lang.text(EmiCompat.installed() ? "neiaddon.configbutton.subsets_tip_emi" : "neiaddon.configbutton.subsets_tip")
                    .withStyle(ChatFormatting.GRAY)
                    .getVisualOrderText());
        }
        int mode = Math.max(0, Math.min(AddonConfig.CHEAT_MODE.get(), 2));
        ChatFormatting color = mode == 1 ? ChatFormatting.GOLD : mode == 2 ? ChatFormatting.RED : ChatFormatting.WHITE;
        String title = EmiCompat.installed() ? "neiaddon.configbutton.tip_options_emi" : TIPS[0];
        return List.of(Lang.text(title)
            .getVisualOrderText(),
            Lang.text(MODES[mode])
                .withStyle(color)
                .getVisualOrderText(),
            Lang.text("neiaddon.configbutton.cycle_hint")
                .withStyle(ChatFormatting.GRAY)
                .getVisualOrderText());
    }

    /**
     * The top subsets button's rectangle when it is drawn on this screen: the Top position, a screen whose window
     * starts more than 20 px below the screen top, and no other mod's widget where it would be. Otherwise null.
     */
    static Rect2i topRect(Screen s) {
        if (!AddonConfig.SUBSETS.get() || AddonConfig.SUBSETS_POSITION.get() != 1 || !listOn()) return null;
        if (!BookmarkPanel.supports(s)) return null;
        // a container's window must leave room above it; JEI's recipe screen (no container) has its category tabs lower down
        if (s instanceof AbstractContainerScreen<?> c && ClientPlatform.get()
            .containerBounds(c)[1] <= TOP_ROOM) return null;
        Rect2i r = new Rect2i((s.width - TOP_W) / 2, TOP_Y, TOP_W, TOP_H);
        for (Rect2i w : ScreenAreas.widgets(s)) {
            if (w.getX() < r.getX() + r.getWidth() && r.getX() < w.getX() + w.getWidth()
                && w.getY() < r.getY() + r.getHeight() && r.getY() < w.getY() + w.getHeight()) return null;
        }
        return r;
    }

    /** Is the S button drawn: the subsets setting is on and the top button is not in its place. */
    private static boolean sShown(Screen s) {
        return AddonConfig.SUBSETS.get() && listOn() && topRect(s) == null;
    }

    /** Is the B button drawn: with EMI, whose bottom-left row has no button that hides the bookmark panel (JEI's own has one). */
    private static boolean bShown(Screen s) {
        return EmiCompat.installed();
    }

    /** How many buttons the N row has: N, then S and B when they are drawn. */
    private static int count(Screen s) {
        return 1 + (sShown(s) ? 1 : 0) + (bShown(s) ? 1 : 0);
    }

    /** Which button the i-th place of the row holds: 0 is N, 1 is S, 2 is B (the index into {@link #LABELS}). */
    private static int kindAt(Screen s, int i) {
        if (i == 0) return 0;
        return i == 1 && sShown(s) ? 1 : 2;
    }

    /** Is the button a menu hangs from still drawn on this screen? {@code downward}: the top button, else the S button. */
    static boolean anchorShown(Screen s, boolean downward) {
        return visible(s) && (downward ? topRect(s) != null : sShown(s));
    }

    private static int buttonX(int i) {
        return startX() + i * (JeiButtons.size() + 2);
    }

    /**
     * After JEI's last button (with EMI: after EMI's own bottom-left buttons), moved further right past any widget another
     * mod put in that row (ATM9's "Dark Mode" button, for one), so the two never sit on top of each other.
     */
    private static int startX() {
        Screen s = Minecraft.getInstance().screen;
        if (cornerMode(s)) return JeiButtons.cornerX();
        List<Rect2i> emi = EmiCompat.buttonAreas();
        Rect2i slot = EmiCompat.buttonSlot();
        int x = !emi.isEmpty() ? emi.get(emi.size() - 1)
            .getX() + emi.get(emi.size() - 1)
                .getWidth() + 2 : slot != null ? slot.getX() : JeiButtons.configX();
        if (s == null) return x;
        int y = rowY(s);
        int size = JeiButtons.size();
        int w = count(s) * (size + 2) - 2;
        List<Rect2i> widgets = ScreenAreas.widgets(s);
        for (int guard = 0; guard < 16; guard++) {
            Rect2i hit = null;
            for (Rect2i r : widgets) {
                if (r.getX() < x + w && x < r.getX() + r.getWidth() && r.getY() < y + size && y < r.getY() + r.getHeight()) {
                    hit = r;
                    break;
                }
            }
            if (hit == null) break;
            x = hit.getX() + hit.getWidth() + 2;
        }
        return x;
    }

    /**
     * With only JEI: the N (and S) buttons sit in the bottom left corner and JEI's buttons follow them, as in NEI. The corner
     * is kept free by moving JEI's buttons ({@link JeiButtons#placeButtons}). Not with EMI
     * (EMI keeps its buttons first) and not when another mod's widget sits in the corner.
     */
    static boolean cornerMode(Screen s) {
        if (s == null || !visible(s)) return false;
        // list hidden (Ctrl+O): JEI's buttons are gone, N takes the corner
        if (!listOn()) return true;
        if (!JeiButtons.canMove()) return false;
        if (!EmiCompat.buttonAreas().isEmpty() || EmiCompat.buttonSlot() != null) return false;
        Rect2i corner = cornerRect(s);
        for (Rect2i r : ScreenAreas.widgets(s)) {
            if (r.getX() < corner.getX() + corner.getWidth() && corner.getX() < r.getX() + r.getWidth()
                && r.getY() < corner.getY() + corner.getHeight() && corner.getY() < r.getY() + r.getHeight()) return false;
        }
        return true;
    }

    private static Rect2i cornerRect(Screen s) {
        int size = JeiButtons.size();
        return new Rect2i(JeiButtons.cornerX(), s.height - JeiButtons.cornerX() - size, count(s) * (size + 2) - 2, size);
    }

    /** How far JEI's buttons move right to leave the corner to N and S. */
    private static int cornerShift(Screen s) {
        return count(s) * (JeiButtons.size() + 2);
    }

    /** Keeps JEI's two bottom-left buttons where {@link #cornerMode} wants them: right of N and S, or back where JEI put them. */
    private static void placeJeiButtons() {
        Screen s = Minecraft.getInstance().screen;
        JeiButtons.placeButtons(cornerMode(s) ? JeiButtons.cornerX() + cornerShift(s) : -1);
    }

    /** The row's top: EMI's last bottom-left button's (the one the row follows) when EMI shows them, else JEI's button row's. */
    private static int rowY(Screen s) {
        List<Rect2i> emi = EmiCompat.buttonAreas();
        Rect2i slot = EmiCompat.buttonSlot();
        if (!listOn()) return JeiButtons.configY(s.height);
        return !emi.isEmpty() ? emi.get(emi.size() - 1)
            .getY() : slot != null ? slot.getY() : JeiButtons.configY(s.height);
    }

    /**
     * The bottom-left button row (JEI's or EMI's buttons, then N and S while they are drawn): its top and its right edge,
     * for the bookmark page bar to go beside it ({@link BookmarkPanel#layout}).
     */
    static int[] row(Screen s) {
        int y = rowY(s);
        int right = cornerMode(s) ? (listOn() ? JeiButtons.lastRight() : JeiButtons.cornerX() + JeiButtons.size()) : visible(s) ? buttonX(count(s) - 1) + JeiButtons.size() : startX() - 2;
        return new int[] { y, right };
    }

    private static boolean inside(Rect2i r, double mx, double my) {
        return mx >= r.getX() && mx < r.getX() + r.getWidth() && my >= r.getY() && my < r.getY() + r.getHeight();
    }

    /** Is the point over the subsets button (the top one, or S)? */
    static boolean overSubsets(Screen s, double mx, double my) {
        if (!visible(s)) return false;
        Rect2i top = topRect(s);
        if (top != null) return inside(top, mx, my);
        return sShown(s) && over(s, mx, my) == 1;
    }

    /** Over one of the row's buttons (N, S, ...): the bookmark panel leaves such a click alone. */
    static boolean overButton(Screen s, double mx, double my) {
        return visible(s) && over(s, mx, my) >= 0;
    }

    private static int over(Screen s, double mx, double my) {
        int y = rowY(s);
        if (my < y || my >= y + JeiButtons.size()) return -1;
        for (int i = 0; i < count(s); i++) {
            if (mx >= buttonX(i) && mx < buttonX(i) + JeiButtons.size()) return kindAt(s, i);
        }
        return -1;
    }

    /** #61: JEI's wrench button stays hidden (see {@link JeiButtons#hideConfigButton}); EMI draws no such button. */
    @SubscribeEvent
    static void onTick(neiaddon.event.ClientTickEvent.Post event) {
        if (!NeiAddon.clientReady) return;
        JeiButtons.hideConfigButton();
        placeJeiButtons();
        EmiCompat.hideSettingsButton();
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    static void onForeground(ScreenEvent.Render.Post event) {
        Screen s = event.getScreen();
        if (!visible(s)) return;
        placeJeiButtons();
        GuiGraphics g = event.getGuiGraphics();
        Pose.front(g);
        Pose pose = Pose.of(g);
        pose.pushMatrix();
        pose.identity();
        pose.translateZ(100f);
        try {
            int mx = event.getMouseX();
            int my = event.getMouseY();
            Rect2i top = topRect(s);
            boolean topHover = top != null && inside(top, mx, my);
            int hover = over(s, mx, my);
            if (top != null) {
                BookmarkPanel.button(g, Minecraft.getInstance().font, top.getX(), top.getY(), top.getWidth(), top.getHeight(),
                    Lang.get(TOP_LABEL), topHover);
            }
            for (int i = 0; i < count(s); i++) {
                BookmarkPanel.button(g, Minecraft.getInstance().font, buttonX(i), rowY(s), JeiButtons.size(),
                    JeiButtons.size(), i == 0 || kindAt(s, i) == 2 ? "" : Lang.get(LABELS[kindAt(s, i)]), hover == kindAt(s, i));
            if (kindAt(s, i) == 2) {
                bookmarkIcon(g, buttonX(i), rowY(s), JeiButtons.size());
            }
            if (i == 0) {
                wrench(g, buttonX(0), rowY(s), JeiButtons.size(), hover == 0);
            }
            }
            if (topHover) {
                g.renderTooltip(Minecraft.getInstance().font,
                    tipLines(1), mx, my);
            } else if (hover >= 0) {
                g.renderTooltip(Minecraft.getInstance().font,
                    tipLines(hover), mx, my);
            }
        } finally {
            pose.popMatrix();
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        Screen s = event.getScreen();
        if (!visible(s)) return;
        Rect2i top = topRect(s);
        if (top != null && inside(top, event.getMouseX(), event.getMouseY())) {
            if (event.getButton() == 0) {
                clickSound();
                Subsets.click(s, top.getX(), top.getY() + top.getHeight(), true);
            }
            event.setCanceled(true);
            return;
        }
        int hit = over(s, event.getMouseX(), event.getMouseY());
        if (hit < 0) return;
        if (hit == 2) {
            if (event.getButton() == 0) {
                clickSound();
                BookmarkPanel.toggleHidden();
            }
            event.setCanceled(true);
            return;
        }
        if (hit == 1) {
            if (event.getButton() == 0) {
                clickSound();
                Subsets.click(s, buttonX(1), rowY(s), false);
            }
            event.setCanceled(true);
            return;
        }
        if (event.getButton() == 0) {
            clickSound();
            if (McCompat.ctrl()) {
                // NEI: Ctrl + click on the options button cycles Recipe, Utility and Cheat Mode
                AddonConfig.CHEAT_MODE.set((AddonConfig.CHEAT_MODE.get() + 1) % 3);
                AddonConfig.CHEAT_MODE.save();
            } else {
                NeiSettings.open(s);
            }
        }
        event.setCanceled(true);
    }

    /** NEI's own wrench sprites (nei_sprites.png, 32 x 32 each at x 64 / 96 / 128): grey in Recipe Mode, gold in Utility Mode, red in Cheat Mode. */
    private static final ResourceLocation SPRITES = ResourceLocation.fromNamespaceAndPath(NeiAddon.MODID, "textures/nei_sprites.png");

    /** The grey Recipe Mode wrench in the colours of EMI's hovered settings button (pink, green, cyan); used under EMI. */
    private static final ResourceLocation SPRITE_EMI = ResourceLocation.fromNamespaceAndPath(NeiAddon.MODID, "textures/wrench_emi.png");

    private static void wrench(GuiGraphics g, int x, int y, int size, boolean hover) {
        int mode = Math.max(0, Math.min(AddonConfig.CHEAT_MODE.get(), 2));
        boolean emiColours = mode == 0 && EmiCompat.installed();
        Pose pose = Pose.of(g);
        pose.pushMatrix();
        pose.translate(x + (size - 16) / 2, y + (size - 16) / 2);
        pose.scale(0.5f, 0.5f);
        if (emiColours) g.blit(SPRITE_EMI, 0, 0, 0f, 0f, 32, 32, 32, 32);
        else g.blit(SPRITES, 0, 0, (float) (64 + 32 * mode), 72f, 32, 32, 512, 512);
        pose.popMatrix();
    }

    /** NEI's bookmark button icon (nei_sprites.png, 32 x 32 at y 72: x 0 plus when hidden, x 32 minus when visible). */
    private static void bookmarkIcon(GuiGraphics g, int x, int y, int size) {
        float u = BookmarkPanel.isHidden() ? 0f : 32f;
        Pose pose = Pose.of(g);
        pose.pushMatrix();
        pose.translate(x + (size - 16) / 2, y + (size - 16) / 2);
        pose.scale(0.5f, 0.5f);
        g.blit(SPRITES, 0, 0, u, 72f, 32, 32, 512, 512);
        pose.popMatrix();
    }

    /** The default button click, as every other button plays it. */
    static void clickSound() {
        Minecraft.getInstance()
            .getSoundManager()
            .play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }
}
