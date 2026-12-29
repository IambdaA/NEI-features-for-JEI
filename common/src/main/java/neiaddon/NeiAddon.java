package neiaddon;

import com.mojang.logging.LogUtils;
import neiaddon.event.Bus;
import neiaddon.platform.ClientPlatform;
import neiaddon.platform.Platform;
import org.slf4j.Logger;

/**
 * NEI-style extras that sit next to Just Enough Items. Almost all of it is client side; only chat links ({@link Share})
 * also run on a server, and that channel is optional. The loader modules call {@link #init} (both sides) and
 * {@link #initClient} (client) from their entry points.
 */
public final class NeiAddon {

    public static final String MODID = "neiaddon";
    public static final Logger LOGGER = LogUtils.getLogger();

    /** True once the client side is set up (the settings button waits for it). */
    static boolean clientReady;

    private NeiAddon() {}

    public static void init(Platform platform) {
        Platform.HOLDER.set(platform);
        neiaddon.chain.ChainMath.containerOps = new ContainerRules();
    }

    /** Registers the client event handlers; the loader then hooks its own events to the bus (see {@link Bus}). */
    public static void initClient(ClientPlatform platform) {
        ClientPlatform.HOLDER.set(platform);
        HandlerErrors.install();
        for (Class<?> handlers : new Class<?>[] { Ae2Search.class, AutoCraft.class, BookmarkPanel.class, CalcKeys.class, ChainHighlight.class, ColorPickerScreen.class,
            ConfigButton.class, CraftablesPanel.class, HotkeyTips.class, ItemZoom.class, JeiBookmarks.class, JeiGive.class, IngredientDirectory.class, Subsets.class, ListHiding.class, StorageCounts.class, CollapsibleItems.class, NtmFluids.class, ReleaseGuard.class, HeldItemDelete.class, RecipeButtonsFallback.class, JeiPlusPlusNote.class, ReleaseNote.class, EmiNote.class, KeyDefaults.class, NeiSettings.class,
            QuantityField.class, FtbSidebar.class, RecipeFilter.class, RecipeSorting.class, RecipeHearts.class, RecipePreview.class, ShareClient.class, TreeRecipes.class, TreeShot.class, UtilityBar.class, UtilityEnchantScreen.class, UtilityPotionScreen.class, EmiCompat.class, ScreenCaches.class, HandlerErrors.class }) {
            Bus.register(handlers);
        }
        // #47: the groups file and the subsets folder exist from the first start, with examples
        CollapsibleItems.writeDefaultsIfMissing();
        Subsets.writeExampleIfMissing();
        clientReady = true;
    }
}
