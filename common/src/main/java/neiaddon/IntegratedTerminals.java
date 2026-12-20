package neiaddon;

import java.lang.reflect.Method;
import net.minecraft.world.inventory.AbstractContainerMenu;

/**
 * Integrated Terminals storage terminal checks, all by reflection (the addon has no compile-time dependency on
 * Integrated Terminals).
 */
public final class IntegratedTerminals {

    private static final String MENU = "org.cyclops.integratedterminals.inventory.container.ContainerTerminalStorageBase";
    private static final String CRAFTING_TAB = "minecraft:itemstack_crafting";
    private static final String CLEAR_BTN = "org.cyclops.integratedterminals.core.terminalstorage.button.TerminalButtonItemStackCraftingGridClear";
    private static final String CRAFTING_COMMON = "org.cyclops.integratedterminals.core.terminalstorage.TerminalStorageTabIngredientComponentItemStackCraftingCommon";

    private static Method getSelectedTab;
    private static Method getSelectedChannel;
    private static Method getTabCommon;
    private static Method getTabClient;
    private static Method clearGridMethod;
    private static Method handleClickMethod;
    private static boolean tabWarned;
    private static boolean clearWarned;
    private static boolean putWarned;

    private IntegratedTerminals() {}

    /** Whether {@code menu} is an Integrated Terminals storage terminal (or subclass). */
    public static boolean isTerminal(AbstractContainerMenu menu) {
        if (menu == null) return false;
        for (Class<?> c = menu.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            if (c.getName().equals(MENU)) return true;
        }
        return false;
    }

    /** Whether {@code menu} is an Integrated Terminals storage terminal with its crafting tab selected. */
    public static boolean isCraftingTab(AbstractContainerMenu menu) {
        if (!isTerminal(menu)) return false;
        try {
            if (getSelectedTab == null) {
                getSelectedTab = menu.getClass().getMethod("getSelectedTab");
            }
            return CRAFTING_TAB.equals(getSelectedTab.invoke(menu));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (!tabWarned) {
                tabWarned = true;
                NeiAddon.LOGGER.warn("Could not read the selected tab of the Integrated Terminals storage terminal", e);
            }
            return false;
        }
    }

    /** Clears the crafting tab's grid into Integrated Dynamics storage through the terminal's own clear action. */
    public static boolean clearGrid(AbstractContainerMenu menu) {
        if (!isCraftingTab(menu)) return false;
        try {
            if (getTabCommon == null) {
                getTabCommon = menu.getClass().getMethod("getTabCommon", String.class);
            }
            if (getSelectedChannel == null) {
                getSelectedChannel = menu.getClass().getMethod("getSelectedChannel");
            }
            Object tabCommon = getTabCommon.invoke(menu, CRAFTING_TAB);
            if (tabCommon == null) return false;
            int channel = (Integer) getSelectedChannel.invoke(menu);
            if (clearGridMethod == null) {
                Class<?> clearCls = Class.forName(CLEAR_BTN);
                Class<?> commonCls = Class.forName(CRAFTING_COMMON);
                clearGridMethod = clearCls.getMethod("clearGrid", commonCls, int.class, boolean.class);
            }
            clearGridMethod.invoke(null, tabCommon, channel, true);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (!clearWarned) {
                clearWarned = true;
                NeiAddon.LOGGER.warn("Could not clear the Integrated Terminals crafting grid", e);
            }
            return false;
        }
    }

    /**
     * Inserts the cursor's full stack into Integrated Dynamics storage using the terminal tab's own
     * {@code PLAYER_PLACE_STORAGE} click handler. Note: this drains {@code menu.getCarried()} synchronously on the client
     * and sends the click packet to the server.
     */
    public static boolean putCarriedIntoStorage(AbstractContainerMenu menu) {
        if (!isCraftingTab(menu) || menu.getCarried().isEmpty()) return false;
        try {
            if (getTabClient == null) {
                getTabClient = menu.getClass().getMethod("getTabClient", String.class);
            }
            if (getSelectedChannel == null) {
                getSelectedChannel = menu.getClass().getMethod("getSelectedChannel");
            }
            Object tabClient = getTabClient.invoke(menu, CRAFTING_TAB);
            if (tabClient == null) return false;
            int channel = (Integer) getSelectedChannel.invoke(menu);
            if (handleClickMethod == null || !handleClickMethod.getDeclaringClass().isInstance(tabClient)) {
                handleClickMethod = tabClient.getClass().getMethod(
                    "handleClick",
                    AbstractContainerMenu.class, int.class, int.class, int.class,
                    boolean.class, boolean.class, int.class, boolean.class);
            }
            return Boolean.TRUE.equals(handleClickMethod.invoke(tabClient, menu, channel, -1, 0, false, true, -1, false));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (!putWarned) {
                putWarned = true;
                NeiAddon.LOGGER.warn("Could not insert the cursor stack into Integrated Terminals storage", e);
            }
            return false;
        }
    }
}
