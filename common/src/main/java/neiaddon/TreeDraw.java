package neiaddon;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

/**
 * Drawing helpers of the crafting tree window: pieces of NEI's {@code craftingtree.png}, NEI's small overlay text and a
 * tooltip box with icon lists. Every blit is 1:1 (same size on the texture and on the screen); bigger areas are tiled
 * like NEI's {@code DrawableResource}.
 */
final class TreeDraw {

    static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(NeiAddon.MODID, "textures/gui/craftingtree.png");

    /** A piece of the texture: where it is and how big. */
    record Sprite(int u, int v, int w, int h) {}

    // tree slots (row v=2) and stats slots (row v=26)
    static final Sprite SLOT_DEFAULT = new Sprite(68, 2, 18, 18);
    static final Sprite SLOT_MISSING = new Sprite(92, 2, 18, 18);
    static final Sprite SLOT_CRAFTING = new Sprite(116, 2, 18, 18);
    static final Sprite SLOT_DISABLED = new Sprite(140, 2, 18, 18);
    static final Sprite SLOT_HIGHLIGHTED = new Sprite(164, 2, 18, 18);
    static final int STATS_ROW = 24;

    static final Sprite ICON_CRAFTING = new Sprite(67, 48, 16, 16);
    static final Sprite ICON_REMOVE = new Sprite(85, 48, 16, 16);
    static final Sprite ICON_COLLAPSED = new Sprite(4, 88, 5, 5);
    static final Sprite ICON_COLLAPSED_HOVER = new Sprite(11, 88, 5, 5);
    static final Sprite ICON_EXPANDED = new Sprite(4, 95, 5, 5);
    static final Sprite ICON_EXPANDED_HOVER = new Sprite(11, 95, 5, 5);
    static final Sprite SCROLLBAR_H = new Sprite(0, 88, 2, 24);
    static final Sprite SCROLLBAR_W = new Sprite(0, 84, 24, 2);
    static final Sprite STATS_THUMB = new Sprite(26, 100, 24, 4);
    static final Sprite STATS_TRACK = new Sprite(26, 104, 24, 4);

    private TreeDraw() {}

    /** The same piece one row down (the stats panel uses the slot row at v=26). */
    static Sprite stats(Sprite tree) {
        return new Sprite(tree.u(), tree.v() + STATS_ROW, tree.w(), tree.h());
    }

    static void draw(GuiGraphics g, Sprite s, int x, int y) {
        part(g, s.u(), s.v(), s.w(), s.h(), x, y);
    }

    /** A rectangle of the texture drawn 1:1. */
    static void part(GuiGraphics g, int u, int v, int w, int h, int x, int y) {
        if (w <= 0 || h <= 0) return;
        g.blit(TEXTURE, x, y, (float) u, (float) v, w, h, 256, 256);
    }

    /** NEI's {@code DrawableResource.draw(x, y, w, h)} with slices: corners as they are, edges and middle tiled. */
    static void sliced(GuiGraphics g, Sprite s, int sliceLeft, int sliceRight, int sliceTop, int sliceBottom, int x, int y,
        int width, int height) {
        int middleW = s.w() - sliceLeft - sliceRight;
        int middleH = s.h() - sliceTop - sliceBottom;
        int tileW = width - sliceLeft - sliceRight;
        int tileH = height - sliceTop - sliceBottom;
        if (middleW <= 0 || middleH <= 0 || tileW <= 0 || tileH <= 0) {
            draw(g, s, x, y);
            return;
        }
        int countW = tileW / middleW;
        int remW = tileW - countW * middleW;
        int countH = tileH / middleH;
        int remH = tileH - countH * middleH;

        Pose.batched(g, () -> {
            for (int tw = 0; tw <= countW; tw++) {
                int w = tw == countW ? remW : middleW;
                int px = x + sliceLeft + tw * middleW;
                for (int th = 0; th <= countH; th++) {
                    int h = th == countH ? remH : middleH;
                    part(g, s.u() + sliceLeft, s.v() + sliceTop, w, h, px, y + sliceTop + th * middleH);
                }
                if (sliceTop > 0) part(g, s.u() + sliceLeft, s.v(), w, sliceTop, px, y);
                if (sliceBottom > 0) part(g, s.u() + sliceLeft, s.v() + sliceTop + middleH, w, sliceBottom, px, y + sliceTop + tileH);
            }
            for (int th = 0; th <= countH; th++) {
                int h = th == countH ? remH : middleH;
                int py = y + sliceTop + th * middleH;
                if (sliceLeft > 0) part(g, s.u(), s.v() + sliceTop, sliceLeft, h, x, py);
                if (sliceRight > 0) part(g, s.u() + sliceLeft + middleW, s.v() + sliceTop, sliceRight, h, x + sliceLeft + tileW, py);
            }
            if (sliceLeft > 0 && sliceTop > 0) part(g, s.u(), s.v(), sliceLeft, sliceTop, x, y);
            if (sliceRight > 0 && sliceTop > 0) part(g, s.u() + s.w() - sliceRight, s.v(), sliceRight, sliceTop, x + sliceLeft + tileW, y);
            if (sliceLeft > 0 && sliceBottom > 0) part(g, s.u(), s.v() + s.h() - sliceBottom, sliceLeft, sliceBottom, x, y + sliceTop + tileH);
            if (sliceRight > 0 && sliceBottom > 0) {
                part(g, s.u() + s.w() - sliceRight, s.v() + s.h() - sliceBottom, sliceRight, sliceBottom, x + sliceLeft + tileW, y + sliceTop + tileH);
            }
        });
    }

    /** A sprite tiled sideways over {@code width} pixels (the stats scrollbar's track and thumb). */
    static void tiledWide(GuiGraphics g, Sprite s, int x, int y, int width) {
        Pose.batched(g, () -> {
            for (int done = 0; done < width; done += s.w()) {
                part(g, s.u(), s.v(), Math.min(s.w(), width - done), s.h(), x + done, y);
            }
        });
    }

    // ---------------------------------------------------------------- text

    enum Align {
        TOP_LEFT,
        BOTTOM_LEFT,
        BOTTOM_RIGHT
    }

    /**
     * NEI's {@code drawNEIOverlayText}: text at half size inside a rectangle (an amount in the corner of a slot's item).
     */
    static void overlayText(GuiGraphics g, Font font, String text, int rx, int ry, int rw, int rh, int color, Align align) {
        float scale = 0.5f;
        float width = font.width(text) * scale;
        float x = align == Align.BOTTOM_RIGHT ? rx + rw - width : rx;
        float y = align == Align.TOP_LEFT ? ry : ry + rh - 9 * scale;
        Pose pose = Pose.of(g);
        pose.pushMatrix();
        // an amount is drawn in front of the item it belongs to
        pose.translateZ(Pose.OVER);
        pose.translate((float) Math.ceil(x), (float) Math.ceil(y));
        pose.scale(scale, scale);
        g.drawString(font, text, 0, 0, 0xFF000000 | color, true);
        pose.popMatrix();
    }

    // ---------------------------------------------------------------- tooltip

    /** An icon list of a tooltip: a label, then the items with their amounts (NEI's ItemsTooltipLineHandler). */
    record IconLine(String label, List<ItemStack> stacks, List<String> amounts, int active) {}

    static final int TIP_SLOT = 18;
    private static final int TIP_MAX_COLUMNS = 8;

    /** Width of an icon list drawn in a tooltip. */
    private static int iconWidth(IconLine line) {
        return Math.min(line.stacks().size(), TIP_MAX_COLUMNS) * TIP_SLOT;
    }

    private static int iconRows(IconLine line) {
        return (line.stacks().size() + TIP_MAX_COLUMNS - 1) / TIP_MAX_COLUMNS;
    }

    /**
     * Draws a tooltip box at the mouse: text lines, then icon lists, then a free area (a recipe picture) of
     * {@code extraW x extraH} that {@code extra} paints at its top left corner. The first line is the title and gets a
     * little more room, like every tooltip.
     */
    static void tooltip(GuiGraphics g, Font font, int mx, int my, int screenW, int screenH, List<FormattedCharSequence> lines,
        List<IconLine> icons, int extraW, int extraH, ExtraPainter extra) {
        box(g, font, mx, my, false, screenW, screenH, lines, icons, extraW, extraH, extra);
    }

    /** The same box with its content's top left corner at exactly (x, y); the caller keeps it on the screen. */
    static void boxAt(GuiGraphics g, Font font, int x, int y, List<FormattedCharSequence> lines, int extraW, int extraH,
        ExtraPainter extra) {
        box(g, font, x, y, true, 0, 0, lines, List.of(), extraW, extraH, extra);
    }

    private static void box(GuiGraphics g, Font font, int mx, int my, boolean exact, int screenW, int screenH,
        List<FormattedCharSequence> lines, List<IconLine> icons, int extraW, int extraH, ExtraPainter extra) {
        int textW = 0;
        for (FormattedCharSequence line : lines) textW = Math.max(textW, font.width(line));
        int width = textW;
        for (IconLine icon : icons) {
            width = Math.max(width, Math.max(iconWidth(icon), font.width(seq(icon.label() + ":"))));
        }
        width = Math.max(width, extraW);

        int height = lines.isEmpty() ? 0 : 10 * lines.size() + (lines.size() > 1 ? 2 : 0);
        for (IconLine icon : icons) height += 2 + 11 + iconRows(icon) * TIP_SLOT;
        if (extraH > 0) height += 2 + extraH;

        int x = mx;
        int y = my;
        if (!exact) {
            x = mx + 12;
            y = my - 12;
            if (x + width + 6 > screenW) x = mx - 12 - width;
            if (y + height + 6 > screenH) y = screenH - height - 6;
            y = Math.max(y, 6);
            x = Math.max(x, 6);
        }

        // a box that does not fit the screen is drawn smaller, its top left corner kept on the screen
        int fitW = exact ? guiWidth() : screenW;
        int fitH = exact ? guiHeight() : screenH;
        float fit = fitScale(width, height, fitW, fitH);
        boolean scaled = fit < 1f;
        if (scaled) {
            x = Math.max(6, Math.min(x, fitW - 6 - Math.round(width * fit)));
            y = exact ? Math.max(6, Math.min(y, fitH - 6 - Math.round(height * fit))) : 6;
        }

        Pose.begin(g, Pose.TOOLTIP);
        if (scaled) {
            Pose scale = Pose.of(g);
            scale.pushMatrix();
            scale.translate(x, y);
            scale.scale(fit, fit);
            x = 0;
            y = 0;
        }
        tooltipBackground(g, x, y, width, height);

        int ty = y;
        for (int i = 0; i < lines.size(); i++) {
            g.drawString(font, lines.get(i), x, ty, 0xFFFFFFFF);
            ty += i == 0 && lines.size() > 1 ? 12 : 10;
        }
        for (IconLine icon : icons) {
            ty += 2;
            g.drawString(font, seq(icon.label() + ":"), x, ty, 0xFFFFFFFF);
            ty += 11;
            for (int n = 0; n < icon.stacks().size(); n++) {
                int sx = x + (n % TIP_MAX_COLUMNS) * TIP_SLOT;
                int sy = ty + (n / TIP_MAX_COLUMNS) * TIP_SLOT;
                if (n == icon.active()) g.fill(sx, sy, sx + TIP_SLOT, sy + TIP_SLOT, 0x66555555);
                FluidStacks.item(g, icon.stacks().get(n), sx + 1, sy + 1);
                String amount = n < icon.amounts().size() ? icon.amounts().get(n) : "";
                if (!amount.isEmpty()) overlayText(g, font, amount, sx + 1, sy + 1, 16, 16, 0xFFFFFF, Align.BOTTOM_RIGHT);
            }
            ty += iconRows(icon) * TIP_SLOT;
        }
        if (extraH > 0 && extra != null) {
            ty += 2;
            extra.paint(g, x, ty);
        }
        if (scaled) Pose.of(g).popMatrix();
        Pose.end(g);
    }

    /**
     * The frame of a tooltip around a content area, the way the game draws its own: the dark fill with the purple border
     * that fades from top to bottom (before 26.1), or the game's own tooltip sprites (26.1 and later, so a resource pack's
     * tooltip style applies here too).
     */
    static void tooltipBackground(GuiGraphics g, int x, int y, int width, int height) {
        int bg = 0xF0100010;
        int top = 0x505000FF;
        int bottom = 0x5028007F;
        g.fill(x - 3, y - 4, x + width + 3, y - 3, bg);
        g.fill(x - 3, y + height + 3, x + width + 3, y + height + 4, bg);
        g.fill(x - 3, y - 3, x + width + 3, y + height + 3, bg);
        g.fill(x - 4, y - 3, x - 3, y + height + 3, bg);
        g.fill(x + width + 3, y - 3, x + width + 4, y + height + 3, bg);
        g.fillGradient(x - 3, y - 2, x - 2, y + height + 2, top, bottom);
        g.fillGradient(x + width + 2, y - 2, x + width + 3, y + height + 2, top, bottom);
        g.fill(x - 3, y - 3, x + width + 3, y - 2, top);
        g.fill(x - 3, y + height + 2, x + width + 3, y + height + 3, bottom);
    }

    /**
     * The scale a tooltip box of {@code width x height} (its content, without the 4 px frame) needs to fit a
     * {@code screenW x screenH} screen: 1 when it fits, else the smaller of the two ratios, never above 1.
     */
    static float fitScale(int width, int height, int screenW, int screenH) {
        if (height + 12 <= screenH && width + 12 <= screenW) return 1f;
        float s = Math.min((screenH - 12f) / (height + 8), (screenW - 12f) / (width + 8));
        return Math.max(0.1f, Math.min(1f, s));
    }

    /** The GUI size of the window (the screen size of a box placed by its caller). */
    private static int guiWidth() {
        return Minecraft.getInstance().getWindow().getGuiScaledWidth();
    }

    private static int guiHeight() {
        return Minecraft.getInstance().getWindow().getGuiScaledHeight();
    }

    /** A string with legacy colour codes (section sign) as drawable text. */
    static FormattedCharSequence seq(String text) {
        return Component.literal(text)
            .getVisualOrderText();
    }

    interface ExtraPainter {

        void paint(GuiGraphics g, int x, int y);
    }
}
