package neiaddon;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;
import neiaddon.event.EventPriority;
import neiaddon.event.InputEvent;
import neiaddon.event.SubscribeEvent;
import neiaddon.event.ScreenEvent;

/**
 * NEI's item quantity field (ItemQuantityField + the "+" / "-" buttons). The number is how many items "with count"
 * actions use and the step of Ctrl+Alt+scroll; 0 shows "One stack" and means a stack of the item. Sits just above JEI's
 * search box in the item list on the right. Wheel over the field: +/-1, Shift 10, Ctrl 64, like NEI.
 */
public final class QuantityField {

    private static final int H = 20;
    private static final int BTN = 20;
    private static final int GAP = 2;
    private static final int MIN_WIDTH = 70;
    private static final int MARGIN = 6;
    private static final int MAX_DIGITS = 9;

    private static boolean focused;
    private static String text = "";

    private QuantityField() {}

    public static int quantity() {
        return AddonConfig.ITEM_QUANTITY.get();
    }

    /** NEI's NEIClientUtils.getScrollMultiplier: the quantity, or a stack of the item when it is 0. */
    public static long scrollMultiplier(ItemStack stack) {
        int q = quantity();
        return q != 0 ? q : Math.max(1, stack.getMaxStackSize());
    }

    public static boolean focused() {
        return focused;
    }

    /** For the in-game checks: is the bar on the open screen? */
    static boolean shown() {
        return visible(McCompat.screen());
    }

    private static void set(int value) {
        AddonConfig.ITEM_QUANTITY.set(Math.max(0, value));
    }

    static boolean visible(Screen s) {
        return s != null && AddonConfig.QUANTITY_WIDGET.get() && BookmarkPanel.supports(s) && width(s) >= MIN_WIDTH && JeiAreas.listShown();
    }

    // NEI's layout when the search box is not in the row: "-", the field, "+" across the whole item list
    static int x(Screen s) {
        net.minecraft.client.renderer.Rect2i list = JeiAreas.list();
        if (list != null) return list.getX();
        net.minecraft.client.renderer.Rect2i emi = EmiCompat.indexArea();
        if (emi != null) return emi.getX();
        int guiLeft = s instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> c ? neiaddon.platform.ClientPlatform.get().containerBounds(c)[0]
            : (int) (s.width * 0.26);
        return s.width - guiLeft + MARGIN;
    }

    static int width(Screen s) {
        net.minecraft.client.renderer.Rect2i list = JeiAreas.list();
        if (list != null) return list.getWidth();
        net.minecraft.client.renderer.Rect2i emi = EmiCompat.indexArea();
        if (emi != null) return emi.getWidth();
        return s.width - MARGIN - x(s);
    }

    static int y(Screen s) {
        if (JeiAreas.list() == null && EmiCompat.indexArea() != null) {
            // EMI's item list: on EMI's bottom row (its buttons sit 2 pixels above the bottom edge), or just above EMI's
            // search box when that box is under the list; EMI keeps its items out of the field (see EmiCompat.areas)
            net.minecraft.client.renderer.Rect2i search = EmiCompat.searchArea();
            int x = x(s);
            boolean under = search != null && search.getX() < x + width(s) && x < search.getX() + search.getWidth();
            return (under ? search.getY() - 2 : s.height - 2) - H;
        }
        // JEI's history band is moved above the bar (keepHistory); until that has worked, or when it cannot be done, the bar
        // goes above the band instead
        int history = JeiAreas.historyHeight();
        if (history > 0 && !JeiAreas.historyAboveBar()) return s.height - (JeiButtons.searchCentered() ? 0 : MARGIN + H) - history - 4 - H;
        return bottomY(s);
    }

    /** NEI: the bottom row of the item list; with JEI's search box there (the default) the bar goes just above it. */
    private static int bottomY(Screen s) {
        return s.height - MARGIN - H - (JeiButtons.searchCentered() ? 0 : 2 + H);
    }

    /**
     * Keeps JEI's history band (when on) above the bar, which then sits just above JEI's search box, and above the
     * craftables panel while that is shown.
     */
    private static void keepHistory(Screen s) {
        if (JeiAreas.list() != null) JeiAreas.keepHistoryAbove(s, bottomY(s) - CraftablesPanel.heightAboveBar(s) - GAP);
    }

    // after JEI's own handler for this frame (it flushes JEI's pending layout first) and before JEI draws
    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onRenderStart(ScreenEvent.Render.Pre event) {
        if (visible(event.getScreen())) keepHistory(event.getScreen());
    }

    /** The area JEI should keep its item grid out of, or none. */
    public static java.util.List<net.minecraft.client.renderer.Rect2i> extraAreas() {
        Screen s = McCompat.screen();
        if (!visible(s)) return java.util.List.of();
        // with JEI's history kept above the bar, keepHistory gives the history and the item list their room itself. As an
        // area the bar would push JEI's own history layout aside, and the move would start from a grid of the wrong shape
        if (JeiAreas.historyHeight() > 0 && JeiAreas.historyAboveBar()) return java.util.List.of();
        net.minecraft.client.renderer.Rect2i bar = new net.minecraft.client.renderer.Rect2i(x(s), y(s), width(s), H);
        give(bar);
        return java.util.List.of(bar);
    }

    /** Remembers an area of the bar or the craftables panel that JEI is told about. */
    static void give(net.minecraft.client.renderer.Rect2i area) {
        if (wasGiven(area.getX(), area.getY(), area.getWidth(), area.getHeight())) return;
        if (given.size() >= 16) given.remove(0);
        given.add(area);
    }

    /** The places given to JEI lately: JEI can still hold an old one (see {@code JeiAreas.keepHistoryAbove}). */
    private static final java.util.List<net.minecraft.client.renderer.Rect2i> given = new java.util.ArrayList<>();

    /** Is this an area the bar or the craftables panel gave JEI? */
    static boolean wasGiven(int x, int y, int width, int height) {
        for (net.minecraft.client.renderer.Rect2i r : given) {
            if (r.getX() == x && r.getY() == y && r.getWidth() == width && r.getHeight() == height) return true;
        }
        return false;
    }

    private static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static int step() {
        Minecraft mc = Minecraft.getInstance();
        return McCompat.ctrl() ? 64 : McCompat.shift() ? 10 : 1;
    }

    private static void focus() {
        focused = true;
        text = quantity() == 0 ? "" : Integer.toString(quantity());
    }

    private static void unfocus() {
        if (!focused) return;
        focused = false;
        AddonConfig.ITEM_QUANTITY.save();
    }

    private static void edit(String next) {
        text = next;
        try {
            set(text.isEmpty() ? 0 : Integer.parseInt(text));
        } catch (NumberFormatException e) {
            set(0);
        }
    }

    // ---------------------------------------------------------------- drawing

    @SubscribeEvent(priority = EventPriority.LOW)
    static void onForeground(ScreenEvent.Render.Post event) {
        Screen s = event.getScreen();
        if (!visible(s)) {
            focused = false;
            return;
        }
        if (AddonConfig.HISTORY_MATCH_LIST.get()) JeiAreas.matchHistoryWidth();
        // again, in case JEI laid out once more since the start of the frame
        keepHistory(s);
        GuiGraphics g = event.getGuiGraphics();
        Pose.front(g);
        Pose pose = Pose.of(g);
        pose.pushMatrix();
        pose.identity();
        pose.translateZ(100f);
        try {
            draw(g, s, event.getMouseX(), event.getMouseY());
        } finally {
            pose.popMatrix();
        }
    }

    private static void draw(GuiGraphics g, Screen s, int mx, int my) {
        Font font = Minecraft.getInstance().font;
        int x = x(s) + BTN + GAP;
        int w = width(s) - 2 * (BTN + GAP);
        int y = y(s);
        g.fill(x, y, x + w, y + H, focused ? 0xFFFFFFFF : 0xFFA0A0A0);
        g.fill(x + 1, y + 1, x + w - 1, y + H - 1, 0xFF000000);
        String shown;
        int color = 0xFFE0E0E0;
        if (focused) {
            shown = text + ((System.currentTimeMillis() / 500) % 2 == 0 ? "_" : "");
        } else if (quantity() == 0) {
            shown = Lang.get("neiaddon.quantityfield.one_stack");
            color = 0xFF808080;
        } else {
            shown = Integer.toString(quantity());
        }
        // left-aligned, so the blinking cursor does not shift the number while typing (#59)
        g.drawString(font, shown, x + 4, y + (H - 8) / 2, color, true);
        int less = x(s);
        int more = x(s) + width(s) - BTN;
        BookmarkPanel.button(g, font, less, y, BTN, H, "-", in(mx, my, less, y, BTN, H));
        BookmarkPanel.button(g, font, more, y, BTN, H, "+", in(mx, my, more, y, BTN, H));
    }

    // ---------------------------------------------------------------- input

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        Screen s = event.getScreen();
        if (!visible(s)) return;
        double mx = event.getMouseX();
        double my = event.getMouseY();
        int x = x(s);
        int y = y(s);
        int more = x + width(s) - BTN;
        if (in(mx, my, x + BTN + GAP, y, width(s) - 2 * (BTN + GAP), H)) {
            if (!focused) focus();
            event.setCanceled(true);
        } else if (in(mx, my, x, y, BTN, H) || in(mx, my, more, y, BTN, H)) {
            if (event.getButton() == 0) {
                ConfigButton.clickSound();
                set(quantity() + (mx >= more ? step() : -step()));
                AddonConfig.ITEM_QUANTITY.save();
                // the box shows the typed text while selected: show the new amount there too
                if (focused) text = quantity() == 0 ? "" : Integer.toString(quantity());
            }
            event.setCanceled(true);
        } else {
            unfocus();
        }
    }

    /** Unfocuses the field when clicking anywhere outside it, including EMI's search box (which consumes the screen event). */
    @SubscribeEvent
    static void onMouseDown(InputEvent.MouseButtonPre event) {
        if (!focused) return;
        Screen s = McCompat.screen();
        if (!visible(s)) {
            focused = false;
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        double mx = mc.mouseHandler.xpos() * mc.getWindow().getGuiScaledWidth() / mc.getWindow().getScreenWidth();
        double my = mc.mouseHandler.ypos() * mc.getWindow().getGuiScaledHeight() / mc.getWindow().getScreenHeight();
        if (!in(mx, my, x(s), y(s), width(s), H)) unfocus();
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onScroll(ScreenEvent.MouseScrolled.Pre event) {
        Screen s = event.getScreen();
        if (!visible(s) || !in(event.getMouseX(), event.getMouseY(), x(s) + BTN + GAP, y(s), width(s) - 2 * (BTN + GAP), H)) return;
        int dir = (int) Math.signum(event.getScrollDeltaY());
        if (dir != 0) {
            set(quantity() + dir * step());
            AddonConfig.ITEM_QUANTITY.save();
            if (focused) text = quantity() == 0 ? "" : Integer.toString(quantity());
        }
        event.setCanceled(true);
    }

    /** While the field has focus every key belongs to it (so A, E, T... do not trigger anything). */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    static void onKey(ScreenEvent.KeyPressed.Pre event) {
        if (!focused) return;
        event.setCanceled(true);
        int code = event.getKeyCode();
        if (code == Keys.ESCAPE || code == Keys.ENTER || code == Keys.KP_ENTER) {
            unfocus();
        } else if (code == Keys.BACKSPACE) {
            if (!text.isEmpty()) edit(text.substring(0, text.length() - 1));
        } else if (code == Keys.UP || code == Keys.DOWN) {
            edit(Integer.toString(Math.max(0, quantity() + (code == Keys.UP ? 1 : -1))));
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    static void onChar(ScreenEvent.CharacterTyped.Pre event) {
        if (!focused) return;
        event.setCanceled(true);
        int c = event.getCodePoint();
        if (c >= '0' && c <= '9' && text.length() < MAX_DIGITS) edit(text + (char) c);
    }
}
