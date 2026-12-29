package neiaddon;

import java.lang.ref.WeakReference;
import neiaddon.event.ClientTickEvent;
import neiaddon.event.EventPriority;
import neiaddon.event.ScreenEvent;
import neiaddon.event.SubscribeEvent;
import net.minecraft.client.Minecraft;

/**
 * Drops static caches so a closed screen or a left world cannot stay in memory: the per-screen ones when a screen closes
 * or changes, and also the per-player ones when the client player or level changes (respawn, dimension change, logout).
 */
final class ScreenCaches {

    private static final WeakReference<Object> NONE = new WeakReference<>(null);
    private static WeakReference<Object> lastScreen = NONE;
    private static WeakReference<Object> lastPlayer = NONE;
    private static WeakReference<Object> lastLevel = NONE;
    private static boolean dirty;

    private ScreenCaches() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onOpening(ScreenEvent.Opening event) {
        if (event.getNewScreen() == event.getCurrentScreen()) return;
        dirty = true;
        clearScreen();
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        Object screen = McCompat.screen();
        Object player = mc.player;
        Object level = mc.level;
        boolean newWorld = player != lastPlayer.get() || level != lastLevel.get();
        if (newWorld || (dirty && screen == null) || screen != lastScreen.get()) {
            dirty = false;
            lastScreen = screen == null ? NONE : new WeakReference<>(screen);
            lastPlayer = player == null ? NONE : new WeakReference<>(player);
            lastLevel = level == null ? NONE : new WeakReference<>(level);
            if (newWorld) clear();
            else clearScreen();
        }
    }

    /** Everything: for a new player, level or JEI runtime. */
    static void clear() {
        clearScreen();
        // holds the menu and the player, not a screen; kept across screens so reopening the inventory shows it at once
        CraftablesPanel.clearWorldCache();
        // a tree waiting for a recipe holds its container screen; only here, as opening the recipe screen is part of the wait
        TreeRecipes.stopWaiting();
    }

    static void clearScreen() {
        JeiAreas.clearScreenCache();
        ScreenAreas.clearScreenCache();
        StorageCounts.clearScreenCache();
        ChainHighlight.clearScreenCache();
        RecipeHearts.clearScreenCache();
        NeiAddonJeiPlugin.clearScreenCache();
        UtilityBar.clearScreenCache();
        IngredientDirectory.clearScreenCache();
        BookmarkDrag.cancel();
        FtbSidebar.clearScreenCache();
        EmiCompat.clearScreenCache();
    }
}
