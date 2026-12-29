package neiaddon;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * AE2's crafting terminals (the terminal part, and wireless ones whose menu extends AE2's) for autocrafting: the grid
 * fills from the network (AE2's own recipe transfer, through JEI or EMI), each craft refills it from the network, and the
 * network's items count as the player's. All by reflection on AE2 15 (1.20.1) names; any failure turns this off with one
 * warning, and the terminal is then simply not a crafting grid for autocrafting.
 */
public final class Ae2Crafting {

    private static final String OUTPUT = "appeng.menu.slot.CraftingTermSlot";
    private static final String MATRIX = "appeng.menu.slot.CraftingMatrixSlot";

    private static boolean broken;
    private static Constructor<?> packet, interaction;
    private static Object craftItem, craftStackAction, setDown;
    private static boolean stackLooked;
    private static Method instance, sendMethod;
    private static Field repo, entries;
    private static Method what, amount, toStack;

    private Ae2Crafting() {}

    private static boolean named(Class<?> c, String name) {
        for (; c != null && c != Object.class; c = c.getSuperclass()) {
            if (c.getName()
                .equals(name)) return true;
        }
        return false;
    }

    /**
     * Is this an AE2 crafting terminal's menu? True also after a failure, so a run that broke still finds its grid and
     * cleans up; {@link #broken()} keeps a new run from starting.
     */
    public static boolean isTerminal(AbstractContainerMenu menu) {
        return menu != null && Ae2CraftServer.isTerminal(menu);
    }

    /** Did an AE2 access fail (autocrafting in terminals is then off)? */
    public static boolean broken() {
        return broken;
    }

    /** The terminal's crafting output slot, or null. */
    static Slot output(AbstractContainerMenu menu) {
        if (!isTerminal(menu)) return null;
        for (Slot slot : menu.slots) {
            // ExtendedAE's first result slot is the crafting one; the ones after it belong to its other modes
            if (named(slot.getClass(), OUTPUT) || named(slot.getClass(), Ae2CraftServer.EX_RESULT)) return slot;
        }
        return null;
    }

    /** The crafting terminal's output slot class exactly: AE2's pattern terminal output extends it. */
    static boolean isOutput(Slot slot) {
        return slot.getClass()
            .getName()
            .equals(OUTPUT);
    }

    /** The terminal's 3x3 grid. */
    static List<Slot> grid(AbstractContainerMenu menu) {
        List<Slot> grid = new ArrayList<>();
        // in ExtendedAE's other modes the nine slots are not in use
        if (!isTerminal(menu) || !Ae2CraftServer.inCraftingMode(menu)) return grid;
        for (Slot slot : menu.slots) {
            if (named(slot.getClass(), MATRIX)) grid.add(slot);
            if (grid.size() == 9) break; // ExtendedAE's terminal has more of these after the nine, for its other modes
        }
        if (grid.isEmpty()) broke("no crafting grid slots found", null);
        return grid;
    }

    /**
     * Crafts once onto the cursor, as a plain click on the output does (AE2's CRAFT_ITEM action; a click through the screen
     * would read Shift and craft a stack). The server refills the grid from the network afterwards. False when it could not
     * be sent.
     */
    public static boolean craftOne(Slot output) {
        return craft(output, false);
    }

    /**
     * Crafts up to a stack onto the empty cursor in one click (AE2's CRAFT_STACK action): the server crafts again and
     * again, refilling the grid from the network each time, until the cursor holds a stack or the result changes (a
     * tool broke, an ingredient ran out). False when it could not be sent.
     */
    public static boolean craftStack(Slot output) {
        return canCraftStack() && craft(output, true);
    }

    /**
     * Whether this AE2 has the stack craft action. Looked up once and on its own: an AE2 without it keeps the single
     * craft and the rest of the terminal support, with one warning in the log.
     */
    public static boolean canCraftStack() {
        if (!stackLooked) {
            stackLooked = true;
            try {
                craftStackAction = Class.forName("appeng.helpers.InventoryAction")
                    .getField("CRAFT_STACK")
                    .get(null);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                NeiAddon.LOGGER.warn("AE2 has no stack craft action; autocrafting in its terminal crafts one at a time",
                    e);
            }
        }
        return craftStackAction != null;
    }

    private static boolean craft(Slot output, boolean stack) {
        try {
            if (packet == null) {
                Class<?> action = Class.forName("appeng.helpers.InventoryAction");
                craftItem = action.getField("CRAFT_ITEM")
                    .get(null);
                packet = Class.forName("appeng.core.sync.packets.InventoryActionPacket")
                    .getConstructor(action, int.class, long.class);
            }
            sendToServer(packet.newInstance(stack ? craftStackAction : craftItem, output.index, 0L));
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broke("could not send AE2's craft action", e);
            return false;
        }
    }

    /**
     * Puts the cursor's stack into the network, as the terminal does when the player clicks the empty space of its item grid
     * with a stack held (AE2's {@code MEStorageScreen} sends {@code PICKUP_OR_SET_DOWN} with serial -1): the network takes
     * what it can, the rest stays on the cursor. False when it could not be sent.
     */
    public static boolean putCarriedIntoNetwork(AbstractContainerMenu menu) {
        try {
            if (interaction == null) {
                Class<?> action = Class.forName("appeng.helpers.InventoryAction");
                setDown = action.getField("PICKUP_OR_SET_DOWN")
                    .get(null);
                interaction = Class.forName("appeng.core.sync.packets.MEInteractionPacket")
                    .getConstructor(int.class, long.class, action);
            }
            sendToServer(interaction.newInstance(menu.containerId, -1L, setDown));
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broke("could not send AE2's put-into-network action", e);
            return false;
        }
    }

    /** Sends a packet to the server through AE2's network handler (its methods are looked up once). */
    private static void sendToServer(Object packet) throws ReflectiveOperationException {
        if (instance == null) {
            Class<?> handler = Class.forName("appeng.core.sync.network.NetworkHandler");
            instance = handler.getMethod("instance");
            sendMethod = handler.getMethod("sendToServer", Class.forName("appeng.core.sync.BasePacket"));
        }
        sendMethod.invoke(instance.invoke(null), packet);
    }

    /** Puts the grid back into the network (the terminal's own "clear" action). False when it could not be asked. */
    public static boolean clearGrid(AbstractContainerMenu menu) {
        try {
            menu.getClass()
                .getMethod("clearCraftingGrid")
                .invoke(menu);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broke("could not clear AE2's crafting grid", e);
            return false;
        }
    }

    /**
     * The network's items as the open terminal screen knows them, keyed like the addon's item ids ({@link RecipeData#idOf});
     * fluids and other kinds are left out. Null when the screen is no AE2 terminal or it cannot be read.
     */
    public static Map<String, Long> networkItems(Screen screen) {
        Map<String, Long> out = new HashMap<>();
        if (broken || screen == null) return null;
        try {
            if (repo == null) {
                Class<?> terminal = null;
                for (Class<?> c = screen.getClass(); c != null && c != Object.class && terminal == null; c = c.getSuperclass()) {
                    if (c.getSimpleName()
                        .equals("MEStorageScreen")) terminal = c;
                }
                if (terminal == null) return null;
                repo = JeiAreas.field(terminal, "repo");
            }
            if (!repo.getDeclaringClass()
                .isInstance(screen)) return null;
            Object r = repo.get(screen);
            if (entries == null) entries = JeiAreas.field(r.getClass(), "entries");
            for (Object entry : ((Map<?, ?>) entries.get(r)).values()) {
                if (what == null) {
                    what = entry.getClass()
                        .getMethod("getWhat");
                    amount = entry.getClass()
                        .getMethod("getStoredAmount");
                    toStack = Class.forName("appeng.api.stacks.AEItemKey")
                        .getMethod("toStack");
                }
                Object key = what.invoke(entry);
                long n = (Long) amount.invoke(entry);
                if (n <= 0 || !toStack.getDeclaringClass()
                    .isInstance(key)) continue;
                ItemStack stack = (ItemStack) toStack.invoke(key);
                if (!stack.isEmpty()) out.merge(RecipeData.idOf(stack), n, Long::sum);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broke("could not read the AE2 terminal's items", e);
            return null;
        }
        return out;
    }

    private static void broke(String what, Throwable e) {
        if (!broken) {
            broken = true;
            NeiAddon.LOGGER.warn("Autocrafting in AE2 crafting terminals is off: {}", what, e);
        }
    }
}
