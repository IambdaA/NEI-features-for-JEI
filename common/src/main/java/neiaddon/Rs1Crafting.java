package neiaddon;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;

/**
 * Refined Storage 1.x crafting grids (1.20.1, {@code GridContainerMenu} with {@code GridType.CRAFTING}), reached purely
 * by reflection so the addon has no compile-time dependency on Refined Storage. Any reflection failure disables this
 * cleanly with one warning.
 */
public final class Rs1Crafting {

    private static final String MENU = "com.refinedmods.refinedstorage.container.GridContainerMenu";
    private static final String RESULT = "com.refinedmods.refinedstorage.container.slot.grid.ResultCraftingGridSlot";
    private static final String GRID = "com.refinedmods.refinedstorage.container.slot.grid.CraftingGridSlot";

    private static boolean broken;
    private static Method getGrid;
    private static Method getGridType;
    private static Field networkHandler;
    private static Method sendToServer;
    private static Constructor<?> clearMsgCtor;
    private static Constructor<?> insertHeldCtor;

    private Rs1Crafting() {}

    /** Whether {@code menu} is a Refined Storage 1.x crafting grid (or subclass). */
    public static boolean isTerminal(AbstractContainerMenu menu) {
        if (menu == null) return false;
        boolean isMenu = false;
        for (Class<?> c = menu.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            if (c.getName().equals(MENU)) {
                isMenu = true;
                break;
            }
        }
        if (!isMenu || broken) return false;
        try {
            if (getGrid == null) getGrid = menu.getClass().getMethod("getGrid");
            Object grid = getGrid.invoke(menu);
            if (grid == null) return false;
            if (getGridType == null) {
                getGridType = Class.forName("com.refinedmods.refinedstorage.api.network.grid.IGrid")
                    .getMethod("getGridType");
            }
            return "CRAFTING".equalsIgnoreCase(String.valueOf(getGridType.invoke(grid)));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broke("could not read the grid type", e);
            return false;
        }
    }

    /** Did an RS1 reflection lookup fail? */
    public static boolean broken() {
        return broken;
    }

    /** Whether {@code slot} is RS1's crafting grid result slot. */
    public static boolean isOutput(Slot slot) {
        return slot != null && slot.getClass().getName().equals(RESULT);
    }

    /** The RS1 crafting grid's result slot, or null. */
    static Slot output(AbstractContainerMenu menu) {
        if (!isTerminal(menu)) return null;
        for (Slot slot : menu.slots) {
            if (isOutput(slot)) return slot;
        }
        return null;
    }

    /** The RS1 crafting grid's 3x3 matrix slots. */
    static List<Slot> grid(AbstractContainerMenu menu) {
        if (!isTerminal(menu)) return List.of();
        List<Slot> slots = new ArrayList<>(9);
        for (Slot slot : menu.slots) {
            if (slot.getClass().getName().equals(GRID)) slots.add(slot);
        }
        return slots;
    }

    private static void send(Object message) throws ReflectiveOperationException {
        if (networkHandler == null) {
            networkHandler = Class.forName("com.refinedmods.refinedstorage.RS").getField("NETWORK_HANDLER");
        }
        Object handler = networkHandler.get(null);
        if (sendToServer == null) {
            sendToServer = handler.getClass().getMethod("sendToServer", Object.class);
        }
        sendToServer.invoke(handler, message);
    }

    /** Clears the RS1 crafting grid back into the storage network ({@code GridClearMessage}). */
    public static boolean clearGrid(AbstractContainerMenu menu) {
        if (broken || !isTerminal(menu)) return false;
        try {
            if (clearMsgCtor == null) {
                clearMsgCtor = Class.forName("com.refinedmods.refinedstorage.network.grid.GridClearMessage")
                    .getConstructor();
            }
            send(clearMsgCtor.newInstance());
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broke("could not clear the crafting grid", e);
            return false;
        }
    }

    /** Inserts the cursor's full stack into the RS1 storage network ({@code GridItemInsertHeldMessage(false)}). */
    public static boolean putCarriedIntoNetwork(AbstractContainerMenu menu) {
        if (broken || !isTerminal(menu) || menu.getCarried().isEmpty()) return false;
        try {
            if (insertHeldCtor == null) {
                insertHeldCtor = Class.forName("com.refinedmods.refinedstorage.network.grid.GridItemInsertHeldMessage")
                    .getConstructor(boolean.class);
            }
            send(insertHeldCtor.newInstance(false));
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broke("could not insert the cursor stack into the network", e);
            return false;
        }
    }

    private static void broke(String what, Throwable e) {
        if (!broken) {
            broken = true;
            NeiAddon.LOGGER.warn("Refined Storage 1 crafting grid support is off: {}", what, e);
        }
    }
}
