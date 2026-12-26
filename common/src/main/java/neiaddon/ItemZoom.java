package neiaddon;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.Optional;
import mezz.jei.api.ingredients.ITypedIngredient;
import neiaddon.event.ClientTickEvent;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import neiaddon.event.EventPriority;
import neiaddon.event.SubscribeEvent;
import neiaddon.event.ScreenEvent;
import neiaddon.platform.ClientPlatform;

/**
 * NEI's item zoom: the item under the mouse drawn large in the free space beside the inventory (the side the mouse is
 * not on), with its name and the key that toggles it. Sizes and side rules are NEI's: the item fills
 * {@code itemZoomAmount / 1000} of the free width, at least twice its normal size.
 */
public final class ItemZoom {

    private static final int SLOT = 16;
    private static final int MIN_SCALE = 2;
    private static final int MAX_ZOOM = 1000;
    /**
     * The depth the zoom is drawn at: in front of the screen's items and the bookmark panel (its items, counts and small
     * text reach 350) but behind tooltips (400), which are drawn before it. The zoomed item's middle sits here (the game
     * draws an item 150 in front of the pose, see {@link #ITEM_LIFT}); a 3D model reaches about 10 in front of and
     * behind its middle, and the depth is not scaled with the zoom. At 400 the model cut through the tooltip.
     */
    private static final float DEPTH = Pose.TOOLTIP - 25f;
    /** How far in front of the pose the game draws an item (GuiGraphics.renderItem). */
    private static final float ITEM_LIFT = 150f;

    /** NEI: itemzoom.toggle = Z with Shift. */
    public static final KeyMapping TOGGLE = new KeyMapping("key.neiaddon.itemzoom_toggle", InputConstants.Type.KEYSYM, Keys.Z, CalcKeys.CATEGORY);
    public static final KeyMapping HOLD = new KeyMapping("key.neiaddon.itemzoom_hold", InputConstants.Type.KEYSYM, Keys.UNKNOWN, CalcKeys.CATEGORY);
    public static final KeyMapping ZOOM_IN = new KeyMapping("key.neiaddon.itemzoom_in", InputConstants.Type.KEYSYM, Keys.UNKNOWN, CalcKeys.CATEGORY);
    public static final KeyMapping ZOOM_OUT = new KeyMapping("key.neiaddon.itemzoom_out", InputConstants.Type.KEYSYM, Keys.UNKNOWN, CalcKeys.CATEGORY);

    private static boolean holdDown;
    private static boolean boundsFailed;

    private ItemZoom() {}

    // ---------------------------------------------------------------- the inventory's size (for the free side space)

    /** The container screen's own area: its left edge and width, or null when they cannot be read. */
    private static int[] bounds(Screen s) {
        if (boundsFailed) return null;
        try {
            if (s instanceof AbstractContainerScreen<?> c) {
                int[] r = ClientPlatform.get().containerBounds(c);
                if (r != null && r[0] >= 0 && r[2] > 0) return new int[] { r[0], r[2] };
            }
        } catch (RuntimeException e) {
            NeiAddon.LOGGER.warn("Item zoom: could not read the container's size", e);
        }
        boundsFailed = true;
        NeiAddon.LOGGER.warn("Item zoom: could not read the container screen's size, it is switched off");
        return null;
    }

    // ---------------------------------------------------------------- keys

    private static boolean active(Screen s) {
        return s instanceof AbstractContainerScreen<?> && !boundsFailed;
    }

    @SubscribeEvent
    static void onKey(ScreenEvent.KeyPressed.Pre event) {
        Screen s = event.getScreen();
        if (!active(s) || CalcKeys.typing()) return;
        InputConstants.Key key = InputConstants.Type.KEYSYM.getOrCreate(event.getKeyCode());
        if (McCompat.shift() && McCompat.matches(TOGGLE, key)) {
            AddonConfig.ZOOM_ENABLED.set(!AddonConfig.ZOOM_ENABLED.get());
            AddonConfig.ZOOM_ENABLED.save();
            event.setCanceled(true);
            return;
        }
        if (McCompat.matches(HOLD, key)) holdDown = true;
        boolean in = McCompat.matches(ZOOM_IN, key);
        if ((in || McCompat.matches(ZOOM_OUT, key)) && !zoomed(s).isEmpty()) {
            int[] b = bounds(s);
            if (b != null) changeZoom(s, b, in ? 1 : -1);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    static void onKeyReleased(ScreenEvent.KeyReleased.Pre event) {
        if (McCompat.matches(HOLD, InputConstants.Type.KEYSYM.getOrCreate(event.getKeyCode()))) holdDown = false;
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        if (holdDown && !(McCompat.screen() instanceof AbstractContainerScreen<?>)) holdDown = false;
    }

    // ---------------------------------------------------------------- size and side

    private static float pointSize(Screen s, int[] b) {
        return Math.max(0, s.width - b[1]) / 2f / MAX_ZOOM;
    }

    private static int zoomAmount(float pointSize) {
        return Math.max(Math.round(SLOT * MIN_SCALE / pointSize), AddonConfig.ZOOM_AMOUNT.get());
    }

    private static void changeZoom(Screen s, int[] b, int direction) {
        float point = pointSize(s, b);
        if (point <= 0) return;
        int scale = Math.round(zoomAmount(point) * point / SLOT);
        int next = direction > 0 ? Math.min(MAX_ZOOM, Math.round((scale + 1) / (point / SLOT)))
            : Math.max(0, Math.round(Math.max(MIN_SCALE, scale - 1) / (point / SLOT)));
        AddonConfig.ZOOM_AMOUNT.set(next);
        AddonConfig.ZOOM_AMOUNT.save();
    }

    /** Auto: NEI's choice when the mouse is on neither side, the side with fewer items; the JEI list always has more. */
    private static boolean autoPrefersLeft() {
        int left = BookmarkPanel.isHidden() ? 0 : Bookmarks.page().entries.size();
        boolean listShown = Calculator.runtime != null && Calculator.runtime.getIngredientListOverlay()
            .isListDisplayed();
        return left <= (listShown ? Integer.MAX_VALUE : 0);
    }

    /**
     * The stack to zoom: the hovered item, else a fluid or another JEI ingredient (a Mekanism chemical) under the mouse as
     * its carrier stack. With "overlays only" just JEI's item list counts for those, not recipe slots.
     */
    private static ItemStack zoomed(Screen s) {
        if (Subsets.hovered()) return ItemStack.EMPTY;
        boolean overlaysOnly = AddonConfig.ZOOM_OVERLAYS_ONLY.get();
        ItemStack stack = CalcKeys.hoveredStack(s, overlaysOnly);
        if (!stack.isEmpty() || !Calculator.available()) return stack;
        try {
            Optional<ITypedIngredient<?>> listed = Calculator.runtime.getIngredientListOverlay()
                .getIngredientUnderMouse();
            if (listed.isPresent()) {
                JeiFluids.Hit fluid = JeiFluids.of(listed.get());
                if (fluid != null) return fluid.carrier();
                JeiIngredients.Hit other = JeiIngredients.of(listed.get());
                return other != null ? other.carrier() : ItemStack.EMPTY;
            }
            // recipe slots are only looked at on JEI's recipe screen
            if (overlaysOnly || !RecipeHearts.isRecipesScreen(s)) return ItemStack.EMPTY;
            JeiFluids.Hit fluid = JeiFluids.underMouse();
            if (fluid != null) return fluid.carrier();
            JeiIngredients.Hit other = JeiIngredients.underMouse();
            return other != null ? other.carrier() : ItemStack.EMPTY;
        } catch (RuntimeException | LinkageError e) {
            if (!lookupWarned) {
                lookupWarned = true;
                NeiAddon.LOGGER.warn("Item Zoom could not look up the JEI ingredient under the mouse", e);
            }
            return ItemStack.EMPTY;
        }
    }

    private static boolean lookupWarned;

    private static boolean solid(ItemStack stack) {
        return stack.getItem() instanceof BlockItem item && item.getBlock()
            .defaultBlockState()
            .canOcclude();
    }

    // ---------------------------------------------------------------- drawing

    /**
     * JEI draws its item list after the screen's foreground, so the zoom draws on the event that comes after it
     * (ScreenEvent.Render.Post), last of all.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onRender(ScreenEvent.Render.Post event) {
        draw(event);
    }

    /** The height of the text under the item: a gap, its name, then the two hint lines after another gap. */
    private static int textHeight(Font font, boolean name, boolean help) {
        if (!name && !help) return 0;
        return 10 + (name ? font.lineHeight : 0) + (help ? 10 + 2 * font.lineHeight : 0);
    }

    private static void draw(ScreenEvent.Render event) {
        Screen s = event.getScreen();
        if (!active(s) || !(AddonConfig.ZOOM_ENABLED.get() || holdDown)) return;
        ItemStack stack = zoomed(s);
        if (stack.isEmpty() || AddonConfig.ZOOM_ONLY_SOLID.get() && !solid(stack)) return;
        int[] b = bounds(s);
        if (b == null) return;
        int avail = (s.width - b[1]) / 2;
        if (avail < SLOT * 2) return;

        float point = pointSize(s, b);
        int scale = Math.round(zoomAmount(point) * point / SLOT);
        float size = SLOT * scale;
        float y = (s.height - size) / 2f;
        float x = (avail - size) / 2f;
        int mouseX = event.getMouseX();
        boolean leftFree = avail < mouseX;
        boolean rightFree = mouseX < s.width - avail;
        // Left and Right are fixed; Auto keeps to the side the mouse is not on
        int side = AddonConfig.ZOOM_SIDE.get();
        boolean right = side == 1 ? false : side == 2 ? true : leftFree && rightFree ? !autoPrefersLeft() : !leftFree;
        if (right) x += s.width - avail;

        Font font = Minecraft.getInstance().font;
        boolean showName = AddonConfig.ZOOM_NAME.get();
        boolean showHelp = AddonConfig.ZOOM_ENABLED.get() && AddonConfig.ZOOM_HELP.get();
        // the zoom keeps 6 above the controls at the bottom of its side (the bookmark panel's page bar, the quantity
        // field): moved up when its text would reach them, and without the hint when even that leaves no room
        int limit = (right ? (QuantityField.visible(s) ? QuantityField.y(s) : s.height) : BookmarkPanel.controlsTop(s)) - 6;
        if (showHelp && size + textHeight(font, showName, true) > limit) showHelp = false;
        float height = size + textHeight(font, showName, showHelp);
        if (y + height > limit) y = Math.max(0, limit - height);
        GuiGraphics g = event.getGuiGraphics();
        Pose pose = Pose.of(g);
        pose.pushMatrix();
        pose.identity();
        pose.translateZ(DEPTH - ITEM_LIFT);
        try {
            pose.translate(x, y);
            pose.scale(scale, scale);
            // renderFakeItem lifts an item by ITEM_LIFT itself; JEI's picture of a fluid or chemical gets the same lift here
            pose.pushMatrix();
            pose.translateZ(ITEM_LIFT);
            boolean drawn = FluidStacks.jeiPicture(g, stack, 0, 0);
            pose.popMatrix();
            if (!drawn) g.renderFakeItem(stack, 0, 0);
            // the name and the hint at the same depth, so the item list's icons don't cover them
            pose.identity();
            pose.translateZ(DEPTH);
            float centerX = x + size / 2;
            int textY = (int) (y + size) + 10;
            if (showName) {
                String name = font.plainSubstrByWidth(FluidStacks.name(stack)
                    .getString(), avail);
                g.drawString(font, name, (int) (centerX - font.width(name) / 2f), textY, 0xFF000000 | AddonConfig.ZOOM_NAME_COLOR.get(), true);
                textY += font.lineHeight;
            }
            if (showHelp) {
                String[] lines = { Lang.get("neiaddon.itemzoom.help_title"), Lang.get("neiaddon.itemzoom.help_toggle", TOGGLE.getTranslatedKeyMessage()
                    .getString()) };
                textY += 10;
                for (String line : lines) {
                    String cropped = font.plainSubstrByWidth(line, avail);
                    g.drawString(font, cropped, (int) (centerX - font.width(cropped) / 2f), textY, 0xFF777777, false);
                    textY += font.lineHeight;
                }
            }
        } finally {
            pose.popMatrix();
        }
    }
}
