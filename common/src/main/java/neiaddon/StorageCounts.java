package neiaddon;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import neiaddon.event.EventPriority;
import neiaddon.event.ItemTooltipEvent;
import neiaddon.event.SubscribeEvent;

/**
 * How many of an item the storage network holds, while one of its terminals is open: the client knows nothing of a
 * network otherwise. Read from AE2's terminals (every version here), Refined Storage 1.x grids, Refined Storage 2 grids,
 * and Integrated Terminals storage terminals, all by reflection, so a missing or changed mod just gives no counts. Shown
 * as a "In storage" tooltip line, as a small number on the bookmarks, and fed into chain tooltips and autocrafting.
 */
public final class StorageCounts {

    private static final long REFRESH_NANOS = 250_000_000L;

    private static Map<String, Long> counts;
    private static Map<String, Long> exactCounts;
    private static Screen countedScreen;
    private static long countedAt;
    private static long refreshNanos = REFRESH_NANOS;
    private static boolean aeFailed, rs1Failed, rs2Failed, itFailed;

    private static Field aeRepo, aeEntries;
    private static Method aeWhat, aeAmount, aeId, aePerUnit, aeType, aeToStack;
    private static Method rsView, rsAll, rsIngredient, rsQuantity, rsFluid;
    private static Method rs2Repository, rs2CopyBacking, rs2CopyState, rs2Resource, rs2Amount;
    private static Method rs2ToItemStack, rs2Fluid;
    private static Method itSelectedChannel, itSelectedTab, itTabsClient;
    private static Method itGetComponent, itGetCompName, itGetMatcher, itGetRawView;
    private static final ClassValue<Method> itGetQuantity = new ClassValue<>() {
        @Override
        protected Method computeValue(Class<?> type) {
            for (Method m : type.getMethods()) {
                if (m.getName().equals("getQuantity") && m.getParameterCount() == 1) return m;
            }
            return null;
        }
    };
    private static final ClassValue<Method> fluidGetter = new ClassValue<>() {
        @Override
        protected Method computeValue(Class<?> type) {
            try {
                return type.getMethod("getFluid");
            } catch (NoSuchMethodException e) {
                return null;
            }
        }
    };

    private StorageCounts() {}

    static void clearScreenCache() {
        countedScreen = null;
        counts = null;
        exactCounts = null;
        countedAt = 0;
    }

    /**
     * The amount in the network of the open terminal (millibuckets for a fluid), 0 when the network has none, or -1 when no
     * terminal is open.
     */
    public static long count(ItemStack stack) {
        // a chemical is no item and no fluid of the network: no count (its carrier is a glass bottle)
        if (stack.isEmpty() || FluidStacks.isIngredient(stack)) return -1;
        Screen s = McCompat.screen();
        if (s == null) return -1;
        Map<String, Long> m = counts(s, false);
        return m == null ? -1 : m.getOrDefault(key(stack), 0L);
    }

    /**
     * Exact item id ({@link RecipeData#idOf}) and fluid id ({@code fluid:<id>}) counts of the open storage terminal's
     * network, or null when no supported storage terminal is open.
     */
    public static Map<String, Long> networkItems(Screen s) {
        if (s == null) return null;
        counts(s, false);
        return exactCounts;
    }

    /**
     * Same as {@link #networkItems(Screen)}, bypassing the 250 ms cache so autocrafting sees live counts immediately
     * after depositing items or clearing a terminal grid.
     */
    public static Map<String, Long> networkItemsLive(Screen s) {
        if (s == null) return null;
        counts(s, true);
        return exactCounts;
    }

    private static String key(ItemStack stack) {
        if (FluidStacks.isFluid(stack)) return FluidStacks.PREFIX + FluidStacks.fluidIdOf(stack);
        return RecipeData.itemId(stack.getItem());
    }

    private static Class<?> superNamed(Class<?> c, String simpleName) {
        for (; c != null && c != Object.class; c = c.getSuperclass()) {
            if (c.getSimpleName()
                .equals(simpleName)) return c;
        }
        return null;
    }

    /** Item and fluid ids -> amounts of the open storage terminal, refreshed a few times a second unless {@code fresh}. */
    private static Map<String, Long> counts(Screen s, boolean fresh) {
        long now = System.nanoTime();
        if (!fresh && s == countedScreen && now - countedAt < refreshNanos) return counts;
        countedScreen = s;
        countedAt = now;
        counts = null;
        exactCounts = null;
        try {
            read(s);
        } finally {
            // a big network takes a while to read: wait at least 20 times the reading time before the next read, so
            // the counts never take more than about 5% of the frame time (a small one still refreshes every 250 ms)
            refreshNanos = Math.max(REFRESH_NANOS, Math.min(5_000_000_000L, (System.nanoTime() - now) * 20));
        }
        return counts;
    }

    private static void read(Screen s) {
        if (!aeFailed) {
            Class<?> terminal = superNamed(s.getClass(), "MEStorageScreen");
            if (terminal != null) readAe2(s, terminal);
        }
        if (counts == null && !rs1Failed && s.getClass()
            .getName()
            .startsWith("com.refinedmods.")) {
            Class<?> grid = superNamed(s.getClass(), "GridScreen");
            if (grid != null) readRs1(s);
        }
        if (counts == null && !rs2Failed && s instanceof AbstractContainerScreen<?> cs
            && s.getClass().getName().startsWith("com.refinedmods.refinedstorage.common.")) {
            readRs2(cs);
        }
        if (counts == null && !itFailed && s instanceof AbstractContainerScreen<?> cs
            && IntegratedTerminals.isTerminal(cs.getMenu())) {
            readIntegratedTerminals(cs);
        }
    }

    private static void readAe2(Screen s, Class<?> terminal) {
        try {
            if (aeRepo == null) aeRepo = JeiAreas.field(terminal, "repo");
            Object repo = aeRepo.get(s);
            if (aeEntries == null) aeEntries = JeiAreas.field(repo.getClass(), "entries");
            Map<String, Long> out = new HashMap<>();
            Map<String, Long> exact = new HashMap<>();
            for (Object entry : ((Map<?, ?>) aeEntries.get(repo)).values()) {
                if (aeWhat == null) {
                    aeWhat = entry.getClass()
                        .getMethod("getWhat");
                    aeAmount = entry.getClass()
                        .getMethod("getStoredAmount");
                }
                Object what = aeWhat.invoke(entry);
                long amount = (Long) aeAmount.invoke(entry);
                if (what == null || amount <= 0) continue;
                if (aeId == null) {
                    Class<?> key = Class.forName("appeng.api.stacks.AEKey");
                    aeId = key.getMethod("getId");
                    aeType = key.getMethod("getType");
                    aePerUnit = key.getMethod("getAmountPerUnit");
                    try {
                        aeToStack = Class.forName("appeng.api.stacks.AEItemKey").getMethod("toStack");
                    } catch (ReflectiveOperationException ignored) {
                        aeToStack = null;
                    }
                }
                String id = aeId.invoke(what)
                    .toString();
                if (what.getClass()
                    .getSimpleName()
                    .contains("Fluid")) {
                    // AE2 counts fluids in the platform's units per bucket (1000 or 81000): this addon in millibuckets
                    int perUnit = Math.max(1, (Integer) aePerUnit.invoke(what));
                    long mb = amount * 1000 / perUnit;
                    String fid = FluidStacks.PREFIX + id;
                    out.merge(fid, mb, Long::sum);
                    exact.merge(fid, mb, Long::sum);
                } else {
                    out.merge(id, amount, Long::sum);
                    if (aeToStack != null && aeToStack.getDeclaringClass().isInstance(what)) {
                        ItemStack stack = (ItemStack) aeToStack.invoke(what);
                        if (!stack.isEmpty()) exact.merge(RecipeData.idOf(stack), amount, Long::sum);
                    } else {
                        exact.merge(id, amount, Long::sum);
                    }
                }
            }
            counts = out;
            exactCounts = exact;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            aeFailed = true;
            NeiAddon.LOGGER.warn("Could not read the AE2 terminal's items; no storage counts from AE2", e);
        }
    }

    private static void readRs1(Screen s) {
        try {
            if (rsView == null) rsView = s.getClass()
                .getMethod("getView");
            Object view = rsView.invoke(s);
            if (rsAll == null) rsAll = view.getClass()
                .getMethod("getAllStacks");
            Map<String, Long> out = new HashMap<>();
            Map<String, Long> exact = new HashMap<>();
            for (Object stack : (Collection<?>) rsAll.invoke(view)) {
                if (rsIngredient == null) {
                    rsIngredient = stack.getClass()
                        .getMethod("getIngredient");
                    rsQuantity = stack.getClass()
                        .getMethod("getQuantity");
                }
                Object ingredient = rsIngredient.invoke(stack);
                long amount = ((Number) rsQuantity.invoke(stack)).longValue();
                if (amount <= 0) continue;
                if (ingredient instanceof ItemStack item) {
                    if (!item.isEmpty()) {
                        out.merge(RecipeData.itemId(item.getItem()), amount, Long::sum);
                        exact.merge(RecipeData.idOf(item), amount, Long::sum);
                    }
                } else if (ingredient != null) {
                    // a FluidStack: its fluid's id, the amount already in millibuckets
                    if (rsFluid == null) rsFluid = ingredient.getClass().getMethod("getFluid");
                    Object fluid = rsFluid.invoke(ingredient);
                    if (fluid instanceof Fluid f) {
                        String fid = FluidStacks.PREFIX + BuiltInRegistries.FLUID.getKey(f);
                        out.merge(fid, amount, Long::sum);
                        exact.merge(fid, amount, Long::sum);
                    }
                }
            }
            counts = out;
            exactCounts = exact;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            rs1Failed = true;
            NeiAddon.LOGGER.warn("Could not read the Refined Storage grid's items; no storage counts from it", e);
        }
    }

    /** Refined Storage 2: reads the grid repository's backing list in one cached pass (items and fluids). */
    private static void readRs2(AbstractContainerScreen<?> screen) {
        Object menu = screen.getMenu();
        try {
            if (rs2Repository == null) {
                rs2Repository = menu.getClass().getMethod("getRepository");
            }
            Object repo = rs2Repository.invoke(menu);
            if (repo == null) return;
            if (rs2CopyBacking == null) {
                rs2CopyBacking = repo.getClass().getMethod("copyBackingList");
            }
            Object backing = rs2CopyBacking.invoke(repo);
            if (backing == null) return;
            if (rs2CopyState == null) {
                rs2CopyState = backing.getClass().getMethod("copyState");
            }
            Collection<?> state = (Collection<?>) rs2CopyState.invoke(backing);
            Map<String, Long> out = new HashMap<>();
            Map<String, Long> exact = new HashMap<>();
            for (Object ra : state) {
                if (rs2Resource == null) {
                    rs2Resource = ra.getClass().getMethod("resource");
                    rs2Amount = ra.getClass().getMethod("amount");
                }
                Object key = rs2Resource.invoke(ra);
                long amount = ((Number) rs2Amount.invoke(ra)).longValue();
                if (key == null || amount <= 0) continue;
                String className = key.getClass().getName();
                if (className.equals("com.refinedmods.refinedstorage.common.support.resource.ItemResource")) {
                    if (rs2ToItemStack == null) rs2ToItemStack = key.getClass().getMethod("toItemStack");
                    ItemStack stack = (ItemStack) rs2ToItemStack.invoke(key);
                    if (!stack.isEmpty()) {
                        out.merge(RecipeData.itemId(stack.getItem()), amount, Long::sum);
                        exact.merge(RecipeData.idOf(stack), amount, Long::sum);
                    }
                } else if (key.getClass().getSimpleName().contains("FluidResource")) {
                    if (rs2Fluid == null) rs2Fluid = key.getClass().getMethod("fluid");
                    Object fluid = rs2Fluid.invoke(key);
                    if (fluid instanceof Fluid f) {
                        String fid = FluidStacks.PREFIX + BuiltInRegistries.FLUID.getKey(f);
                        out.merge(fid, amount, Long::sum);
                        exact.merge(fid, amount, Long::sum);
                    }
                }
            }
            counts = out;
            exactCounts = exact;
        } catch (NoSuchMethodException e) {
            // a Refined Storage screen that is not a grid
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            rs2Failed = true;
            NeiAddon.LOGGER.warn("Could not read the Refined Storage grid's items; no storage counts from it", e);
        }
    }

    /** Integrated Terminals storage terminal: reads the selected channel's client tabs once per refresh. */
    private static void readIntegratedTerminals(AbstractContainerScreen<?> screen) {
        Object menu = screen.getMenu();
        try {
            if (itSelectedChannel == null) {
                itSelectedChannel = menu.getClass().getMethod("getSelectedChannel");
                itSelectedTab = menu.getClass().getMethod("getSelectedTab");
                itTabsClient = menu.getClass().getMethod("getTabsClient");
            }
            int channel = ((Number) itSelectedChannel.invoke(menu)).intValue();
            String selected = (String) itSelectedTab.invoke(menu);
            if (!(itTabsClient.invoke(menu) instanceof Map<?, ?> tabsMap)) return;
            List<Object> ordered = new ArrayList<>(tabsMap.size());
            if (selected != null && tabsMap.containsKey(selected)) ordered.add(tabsMap.get(selected));
            for (Map.Entry<?, ?> entry : tabsMap.entrySet()) {
                if (selected == null || !selected.equals(entry.getKey())) ordered.add(entry.getValue());
            }
            Set<String> seenComponents = new HashSet<>();
            Map<String, Long> out = new HashMap<>();
            Map<String, Long> exact = new HashMap<>();
            for (Object tab : ordered) {
                if (tab == null) continue;
                Method getComp;
                Method getRaw;
                try {
                    getComp = itGetComponent != null && itGetComponent.getDeclaringClass().isInstance(tab)
                        ? itGetComponent : tab.getClass().getMethod("getIngredientComponent");
                    getRaw = itGetRawView != null && itGetRawView.getDeclaringClass().isInstance(tab)
                        ? itGetRawView : tab.getClass().getMethod("getRawUnfilteredIngredientsView", int.class);
                    itGetComponent = getComp;
                    itGetRawView = getRaw;
                } catch (NoSuchMethodException e) {
                    continue;
                }
                Object comp = getComp.invoke(tab);
                if (comp == null) continue;
                if (itGetCompName == null) itGetCompName = comp.getClass().getMethod("getName");
                String compName = String.valueOf(itGetCompName.invoke(comp));
                // minecraft:itemstack and minecraft:itemstack_crafting share the same ingredient component: count once
                if (!seenComponents.add(compName)) continue;
                if (itGetMatcher == null) itGetMatcher = comp.getClass().getMethod("getMatcher");
                Object matcher = itGetMatcher.invoke(comp);
                Method getQty = matcher != null ? itGetQuantity.get(matcher.getClass()) : null;
                if (getQty == null) continue;
                Object rawView = getRaw.invoke(tab, channel);
                if (!(rawView instanceof Iterable<?> iterable)) continue;
                for (Object inst : iterable) {
                    if (inst == null) continue;
                    long qty = ((Number) getQty.invoke(matcher, inst)).longValue();
                    if (qty <= 0) continue;
                    if (inst instanceof ItemStack item) {
                        if (!item.isEmpty()) {
                            out.merge(RecipeData.itemId(item.getItem()), qty, Long::sum);
                            exact.merge(RecipeData.idOf(item), qty, Long::sum);
                        }
                    } else {
                        Method gf = fluidGetter.get(inst.getClass());
                        if (gf != null && gf.invoke(inst) instanceof Fluid f) {
                            String fid = FluidStacks.PREFIX + BuiltInRegistries.FLUID.getKey(f);
                            out.merge(fid, qty, Long::sum);
                            exact.merge(fid, qty, Long::sum);
                        }
                    }
                }
            }
            counts = out;
            exactCounts = exact;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            itFailed = true;
            NeiAddon.LOGGER.warn("Could not read the Integrated Terminals storage terminal's items; no storage counts from it", e);
        }
    }

    static String format(ItemStack stack, long amount) {
        String n = NumberFormat.getIntegerInstance()
            .format(amount);
        return FluidStacks.isFluid(stack) || FluidStacks.isIngredient(stack) ? n + " mB" : n;
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    static void onTooltip(ItemTooltipEvent event) {
        long n = count(event.getItemStack());
        if (n >= 0) event.getToolTip()
            .add(Component.literal("§b" + Lang.get("neiaddon.storage.in_storage", format(event.getItemStack(), n))));
    }
}
