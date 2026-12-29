package neiaddon;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;

/**
 * Server-side reflection helpers for Refined Storage 1.x (1.20.1), Refined Storage 2 (1.21.1+), and Integrated
 * Terminals crafting grids. Used by {@link CraftServer.Job} so whole crafting chains run inside a single server tick,
 * matching AE2's server-side autocrafting speed. Contains no client or JEI imports so it is safe on dedicated servers.
 */
final class TerminalCraftServer {

    private static final String RS1_MENU = "com.refinedmods.refinedstorage.container.GridContainerMenu";
    private static final String RS1_GRID_IFACE = "com.refinedmods.refinedstorage.api.network.grid.IGrid";
    private static final String RS1_NET_GRID_IFACE = "com.refinedmods.refinedstorage.api.network.grid.INetworkAwareGrid";
    private static final String RS1_HANDLER_IFACE = "com.refinedmods.refinedstorage.api.network.grid.handler.IItemGridHandler";
    private static final String RS1_RESULT = "com.refinedmods.refinedstorage.container.slot.grid.ResultCraftingGridSlot";
    private static final String RS1_SLOT = "com.refinedmods.refinedstorage.container.slot.grid.CraftingGridSlot";
    private static final String RS1_STORAGE_CACHE = "com.refinedmods.refinedstorage.api.storage.cache.IStorageCache";
    private static final String RS1_STACK_LIST = "com.refinedmods.refinedstorage.api.util.IStackList";
    private static final String RS1_STACK_ENTRY = "com.refinedmods.refinedstorage.api.util.StackListEntry";
    private static final String RS1_NETWORK = "com.refinedmods.refinedstorage.api.network.INetwork";
    private static final String RS1_COMPARER = "com.refinedmods.refinedstorage.api.util.IComparer";
    private static final String RS1_ACTION = "com.refinedmods.refinedstorage.api.util.Action";

    private static final String RS2_MENU = "com.refinedmods.refinedstorage.common.grid.AbstractCraftingGridContainerMenu";
    private static final String RS2_RESULT = "com.refinedmods.refinedstorage.common.grid.CraftingGridResultSlot";
    private static final String RS2_ITEM_RESOURCE = "com.refinedmods.refinedstorage.common.support.resource.ItemResource";
    private static final String RS2_INSERT_MODE = "com.refinedmods.refinedstorage.api.network.node.grid.GridInsertMode";

    private static final String IT_MENU = "org.cyclops.integratedterminals.inventory.container.ContainerTerminalStorageBase";
    private static final String IT_CRAFTING_TAB = "minecraft:itemstack_crafting";
    private static final String IT_STORAGE_IFACE = "org.cyclops.commoncapabilities.api.ingredient.storage.IIngredientComponentStorage";
    private static final String IT_ITEM_MATCH = "org.cyclops.commoncapabilities.api.capability.itemhandler.ItemMatch";

    // Cached reflection members
    private static Method rs1MenuGetGrid, rs1GetGridType, rs1IsGridActive, rs1OnClear, rs1OnTransfer, rs1MatrixChanged;
    private static Method rs1GetItemHandler, rs1OnInsert, rs1GetStorageCache, rs1CacheGetList, rs1ListGetStacks, rs1EntryGetStack;
    private static Class<?> rs1NetAwareGridClass;
    private static Method rs1NetAwareGetNetwork, rs1NetExtract;
    private static int rs1CompareNbt;
    private static Object rs1ActionPerform;

    private static Method rs2GetMatrixSlots, rs2Clear, rs2OfItemStack, rs2Transfer, rs2OnInsert;
    private static Object rs2EntireResource;

    private static Method itGetSelectedTab, itGetTabServer, itGetTabCommon, itGetSelectedChannel;
    private static Method itGetIngredientNetwork, itGetChannel, itGetSlotCrafting, itGetInventoryCrafting;
    private static Method itStorageInsert, itStorageExtract;
    private static Integer itItemMatchExact;

    private static WeakReference<MinecraftServer> warnedFor = new WeakReference<>(null);
    private static String warnedName;

    private TerminalCraftServer() {}

    private static boolean hasSuper(AbstractContainerMenu menu, String className) {
        if (menu == null) return false;
        for (Class<?> c = menu.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            if (c.getName().equals(className)) return true;
        }
        return false;
    }

    static List<ItemStack> orderedItems(Ingredient ingredient, Set<Item> preferred) {
        List<ItemStack> all = new ArrayList<>();
        ingredient.items().forEach(holder -> {
            ItemStack s = new ItemStack(holder.value());
            if (!s.isEmpty()) all.add(s);
        });
        if (preferred != null && !preferred.isEmpty() && all.size() > 1) {
            all.sort((a, b) -> Boolean.compare(preferred.contains(b.getItem()), preferred.contains(a.getItem())));
        }
        return all;
    }

    // ------------------------------------------------------------------ Refined Storage 1.x

    private static void ensureRs1GridMethods() throws ReflectiveOperationException {
        if (rs1GetGridType == null) {
            Class<?> gridIface = Class.forName(RS1_GRID_IFACE);
            rs1GetGridType = gridIface.getMethod("getGridType");
            rs1IsGridActive = gridIface.getMethod("isGridActive");
            rs1OnClear = gridIface.getMethod("onClear", Player.class);
            rs1OnTransfer = gridIface.getMethod("onRecipeTransfer", Player.class, ItemStack[][].class);
            rs1MatrixChanged = gridIface.getMethod("onCraftingMatrixChanged");
            rs1GetItemHandler = gridIface.getMethod("getItemHandler");
            rs1GetStorageCache = gridIface.getMethod("getStorageCache");
        }
    }

    static boolean isRs1(AbstractContainerMenu menu) {
        if (!hasSuper(menu, RS1_MENU)) return false;
        try {
            if (rs1MenuGetGrid == null) rs1MenuGetGrid = menu.getClass().getMethod("getGrid");
            Object grid = rs1MenuGetGrid.invoke(menu);
            if (grid == null) return false;
            ensureRs1GridMethods();
            Object type = rs1GetGridType.invoke(grid);
            return "CRAFTING".equalsIgnoreCase(String.valueOf(type));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return false;
        }
    }

    static Object rs1Grid(AbstractContainerMenu menu) throws ReflectiveOperationException {
        if (rs1MenuGetGrid == null) rs1MenuGetGrid = menu.getClass().getMethod("getGrid");
        Object grid = rs1MenuGetGrid.invoke(menu);
        if (grid == null) return null;
        ensureRs1GridMethods();
        return Boolean.TRUE.equals(rs1IsGridActive.invoke(grid)) ? grid : null;
    }

    static Slot rs1Result(AbstractContainerMenu menu) {
        for (Slot slot : menu.slots) {
            if (slot.getClass().getName().equals(RS1_RESULT)) return slot;
        }
        return null;
    }

    static List<Slot> rs1GridSlots(AbstractContainerMenu menu) {
        List<Slot> slots = new ArrayList<>(9);
        for (Slot slot : menu.slots) {
            if (slot.getClass().getName().equals(RS1_SLOT)) slots.add(slot);
        }
        return slots;
    }

    static void rs1Clear(Object grid, Player player) throws ReflectiveOperationException {
        ensureRs1GridMethods();
        rs1OnClear.invoke(grid, player);
    }

    static void rs1Transfer(Object grid, Player player, ItemStack[][] inputs) throws ReflectiveOperationException {
        ensureRs1GridMethods();
        rs1OnTransfer.invoke(grid, player, inputs);
    }

    static void rs1MatrixChanged(Object grid) throws ReflectiveOperationException {
        ensureRs1GridMethods();
        rs1MatrixChanged.invoke(grid);
    }

    static long rs1Insert(Object grid, ServerPlayer player, ItemStack stack, boolean simulate)
        throws ReflectiveOperationException {
        if (grid == null || stack.isEmpty()) return 0;
        ensureRs1GridMethods();
        Object handler = rs1GetItemHandler.invoke(grid);
        if (handler == null) return 0;
        if (rs1OnInsert == null) {
            rs1OnInsert = Class.forName(RS1_HANDLER_IFACE)
                .getMethod("onInsert", ServerPlayer.class, ItemStack.class, boolean.class);
        }
        ItemStack rem = (ItemStack) rs1OnInsert.invoke(handler, player, stack.copy(), simulate);
        return Math.max(0, stack.getCount() - (rem == null ? 0 : rem.getCount()));
    }

    static ItemStack rs1ExtractMatching(Object grid, Ingredient ingredient, Set<Item> preferred)
        throws ReflectiveOperationException {
        if (grid == null || ingredient == null) return ItemStack.EMPTY;
        ensureRs1GridMethods();
        if (rs1NetAwareGridClass == null) {
            rs1NetAwareGridClass = Class.forName(RS1_NET_GRID_IFACE);
            rs1NetAwareGetNetwork = rs1NetAwareGridClass.getMethod("getNetwork");
            rs1CacheGetList = Class.forName(RS1_STORAGE_CACHE).getMethod("getList");
            rs1ListGetStacks = Class.forName(RS1_STACK_LIST).getMethod("getStacks");
            rs1EntryGetStack = Class.forName(RS1_STACK_ENTRY).getMethod("getStack");
            Class<?> actionClass = Class.forName(RS1_ACTION);
            rs1ActionPerform = actionClass.getField("PERFORM").get(null);
            rs1CompareNbt = Class.forName(RS1_COMPARER).getField("COMPARE_NBT").getInt(null);
            rs1NetExtract = Class.forName(RS1_NETWORK)
                .getMethod("extractItem", ItemStack.class, int.class, int.class, actionClass);
        }
        if (!rs1NetAwareGridClass.isInstance(grid)) return ItemStack.EMPTY;
        Object network = rs1NetAwareGetNetwork.invoke(grid);
        Object cache = rs1GetStorageCache.invoke(grid);
        if (network == null || cache == null) return ItemStack.EMPTY;
        Object list = rs1CacheGetList.invoke(cache);
        if (list == null) return ItemStack.EMPTY;
        Collection<?> entries = (Collection<?>) rs1ListGetStacks.invoke(list);
        if (entries == null) return ItemStack.EMPTY;
        ItemStack match = ItemStack.EMPTY;
        for (Object entry : entries) {
            Object raw = rs1EntryGetStack.invoke(entry);
            if (!(raw instanceof ItemStack s) || s.isEmpty() || !ingredient.test(s)) continue;
            if (preferred != null && preferred.contains(s.getItem())) {
                match = s;
                break;
            }
            if (match.isEmpty()) match = s;
        }
        if (match.isEmpty()) return ItemStack.EMPTY;
        ItemStack extracted = (ItemStack) rs1NetExtract.invoke(network, match, 1, rs1CompareNbt, rs1ActionPerform);
        return extracted == null ? ItemStack.EMPTY : extracted;
    }

    // ------------------------------------------------------------------ Refined Storage 2

    static boolean isRs2(AbstractContainerMenu menu) {
        return hasSuper(menu, RS2_MENU);
    }

    static Slot rs2Result(AbstractContainerMenu menu) {
        for (Slot slot : menu.slots) {
            if (slot.getClass().getName().equals(RS2_RESULT)) return slot;
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    static List<Slot> rs2GridSlots(AbstractContainerMenu menu) throws ReflectiveOperationException {
        if (rs2GetMatrixSlots == null) rs2GetMatrixSlots = menu.getClass().getMethod("getCraftingMatrixSlots");
        Object list = rs2GetMatrixSlots.invoke(menu);
        return list instanceof List<?> raw ? new ArrayList<>((List<Slot>) raw) : List.of();
    }

    static void rs2Clear(AbstractContainerMenu menu) throws ReflectiveOperationException {
        if (rs2Clear == null) rs2Clear = menu.getClass().getMethod("clear", boolean.class);
        rs2Clear.invoke(menu, false);
    }

    static void rs2Transfer(AbstractContainerMenu menu, Ingredient[] target, Set<Item> preferred)
        throws ReflectiveOperationException {
        if (rs2OfItemStack == null) {
            rs2OfItemStack = Class.forName(RS2_ITEM_RESOURCE).getMethod("ofItemStack", ItemStack.class);
            rs2Transfer = menu.getClass().getMethod("transferRecipe", List.class);
        }
        List<List<Object>> inputs = new ArrayList<>(target.length);
        for (Ingredient ingredient : target) {
            List<Object> slotResources = new ArrayList<>();
            if (ingredient != null) {
                for (ItemStack s : orderedItems(ingredient, preferred)) {
                    slotResources.add(rs2OfItemStack.invoke(null, s));
                }
            }
            inputs.add(slotResources);
        }
        rs2Transfer.invoke(menu, inputs);
    }

    static long rs2InsertCarried(AbstractContainerMenu menu, ItemStack stack) throws ReflectiveOperationException {
        if (stack.isEmpty()) return 0;
        if (rs2OnInsert == null) {
            Class<?> insertMode = Class.forName(RS2_INSERT_MODE);
            for (Object constant : insertMode.getEnumConstants()) {
                if ("ENTIRE_RESOURCE".equals(String.valueOf(constant))) {
                    rs2EntireResource = constant;
                    break;
                }
            }
            if (rs2EntireResource == null) return 0;
            rs2OnInsert = menu.getClass().getMethod("onInsert", insertMode, boolean.class);
        }
        menu.setCarried(stack.copy());
        try {
            rs2OnInsert.invoke(menu, rs2EntireResource, false);
            ItemStack rem = menu.getCarried();
            return Math.max(0, stack.getCount() - rem.getCount());
        } finally {
            menu.setCarried(ItemStack.EMPTY);
        }
    }

    // ------------------------------------------------------------------ Integrated Terminals

    private static void ensureItMenuMethods(AbstractContainerMenu menu) throws ReflectiveOperationException {
        if (itGetSelectedTab == null) {
            itGetSelectedTab = menu.getClass().getMethod("getSelectedTab");
            itGetTabServer = menu.getClass().getMethod("getTabServer", String.class);
            itGetTabCommon = menu.getClass().getMethod("getTabCommon", String.class);
            itGetSelectedChannel = menu.getClass().getMethod("getSelectedChannel");
        }
    }

    static boolean isIntegratedTerminal(AbstractContainerMenu menu) {
        if (!hasSuper(menu, IT_MENU)) return false;
        try {
            ensureItMenuMethods(menu);
            return IT_CRAFTING_TAB.equals(itGetSelectedTab.invoke(menu));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return false;
        }
    }

    static Object itStorage(AbstractContainerMenu menu) throws ReflectiveOperationException {
        ensureItMenuMethods(menu);
        Object tabServer = itGetTabServer.invoke(menu, IT_CRAFTING_TAB);
        if (tabServer == null) return null;
        int channel = (Integer) itGetSelectedChannel.invoke(menu);
        if (itGetIngredientNetwork == null) {
            itGetIngredientNetwork = tabServer.getClass().getMethod("getIngredientNetwork");
        }
        Object network = itGetIngredientNetwork.invoke(tabServer);
        if (network == null) return null;
        if (itGetChannel == null) {
            itGetChannel = network.getClass().getMethod("getChannel", int.class);
        }
        return itGetChannel.invoke(network, channel);
    }

    static Slot itResult(AbstractContainerMenu menu) throws ReflectiveOperationException {
        ensureItMenuMethods(menu);
        Object tabCommon = itGetTabCommon.invoke(menu, IT_CRAFTING_TAB);
        if (tabCommon == null) return null;
        if (itGetSlotCrafting == null) {
            itGetSlotCrafting = tabCommon.getClass().getMethod("getSlotCrafting");
            itGetInventoryCrafting = tabCommon.getClass().getMethod("getInventoryCrafting");
        }
        return (Slot) itGetSlotCrafting.invoke(tabCommon);
    }

    static List<Slot> itGridSlots(AbstractContainerMenu menu) throws ReflectiveOperationException {
        ensureItMenuMethods(menu);
        Object tabCommon = itGetTabCommon.invoke(menu, IT_CRAFTING_TAB);
        if (tabCommon == null) return List.of();
        if (itGetInventoryCrafting == null) {
            itGetSlotCrafting = tabCommon.getClass().getMethod("getSlotCrafting");
            itGetInventoryCrafting = tabCommon.getClass().getMethod("getInventoryCrafting");
        }
        Object crafting = itGetInventoryCrafting.invoke(tabCommon);
        if (!(crafting instanceof Container container)) return List.of();
        List<Slot> slots = new ArrayList<>(9);
        for (Slot slot : menu.slots) {
            if (slot.container == container) slots.add(slot);
        }
        slots.sort(Comparator.comparingInt(Slot::getContainerSlot));
        return slots;
    }

    private static void ensureItStorageMethods() throws ReflectiveOperationException {
        if (itStorageInsert == null) {
            Class<?> storageIface = Class.forName(IT_STORAGE_IFACE);
            itStorageInsert = storageIface.getMethod("insert", Object.class, boolean.class);
            itStorageExtract = storageIface.getMethod("extract", Object.class, Object.class, boolean.class);
            itItemMatchExact = Class.forName(IT_ITEM_MATCH).getField("EXACT").getInt(null);
        }
    }

    static long itInsert(Object storage, ItemStack stack, boolean simulate) throws ReflectiveOperationException {
        if (storage == null || stack.isEmpty()) return 0;
        ensureItStorageMethods();
        Object rem = itStorageInsert.invoke(storage, stack.copy(), simulate);
        int left = rem instanceof ItemStack s ? s.getCount() : 0;
        return Math.max(0, stack.getCount() - left);
    }

    static ItemStack itExtractMatching(Object storage, Ingredient ingredient, Set<Item> preferred)
        throws ReflectiveOperationException {
        if (storage == null || ingredient == null || !(storage instanceof Iterable<?> iterable)) return ItemStack.EMPTY;
        ItemStack match = ItemStack.EMPTY;
        for (Object entry : iterable) {
            if (!(entry instanceof ItemStack s) || s.isEmpty() || !ingredient.test(s)) continue;
            if (preferred != null && preferred.contains(s.getItem())) {
                match = s;
                break;
            }
            if (match.isEmpty()) match = s;
        }
        if (match.isEmpty()) return ItemStack.EMPTY;
        ensureItStorageMethods();
        Object extracted = itStorageExtract.invoke(storage, match.copyWithCount(1), itItemMatchExact, false);
        return extracted instanceof ItemStack s ? s : ItemStack.EMPTY;
    }

    // ------------------------------------------------------------------ Logging

    static void warnOnce(MinecraftServer server, String name, String what, Throwable cause) {
        if (warnedFor.get() == server && name.equals(warnedName)) return;
        warnedFor = new WeakReference<>(server);
        warnedName = name;
        String text = "Server-side autocrafting at a {} terminal failed: {}; the client clicks instead";
        if (cause == null) NeiAddon.LOGGER.warn(text, name, what);
        else NeiAddon.LOGGER.warn(text, name, what, cause);
    }
}
