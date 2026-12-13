package neiaddon;

import java.lang.reflect.Method;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;

/**
 * The optional in-game guide ({@code neiaddon:guide}), shown by GuideME when that mod is installed. GuideME is reached
 * by reflection, so nothing here needs it on the class path: without it (and GuideME has no Fabric build) the settings
 * screen simply has no guide row.
 */
public final class GuideLink {

    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(NeiAddon.MODID, "guide");

    private static boolean looked;
    private static Method getById, openGuide;

    private GuideLink() {}

    /** True when GuideME is installed and has this addon's guide loaded. */
    public static boolean available() {
        look();
        if (getById == null || openGuide == null) return false;
        try {
            return getById.invoke(null, ID) != null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            warn(e);
            return false;
        }
    }

    /** Opens the guide at its start page (GuideME remembers the page the player left it on). */
    public static void open() {
        look();
        Minecraft mc = Minecraft.getInstance();
        if (openGuide == null || mc.player == null) return;
        try {
            openGuide.invoke(null, mc.player, ID);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            warn(e);
        }
    }

    private static void look() {
        if (looked) return;
        looked = true;
        try {
            Class<?> guides = Class.forName("guideme.Guides");
            Class<?> common = Class.forName("guideme.GuidesCommon");
            getById = guides.getMethod("getById", ResourceLocation.class);
            openGuide = common.getMethod("openGuide", net.minecraft.world.entity.player.Player.class, ResourceLocation.class);
        } catch (ClassNotFoundException e) {
            // GuideME is not installed: the normal case on Fabric
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            warn(e);
        }
    }

    private static void warn(Throwable e) {
        NeiAddon.LOGGER.warn("GuideME is installed but its guide API did not match; the guide row stays hidden", e);
        getById = null;
        openGuide = null;
    }
}
