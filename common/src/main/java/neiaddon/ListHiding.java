package neiaddon;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.ingredients.IIngredientHelper;
import mezz.jei.api.ingredients.IIngredientType;
import mezz.jei.api.ingredients.subtypes.UidContext;
import mezz.jei.api.runtime.IIngredientFilter;
import mezz.jei.api.runtime.IIngredientManager;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import neiaddon.event.ClientTickEvent;
import neiaddon.event.SubscribeEvent;

/**
 * One record of what the addon takes out of JEI's item list. Several features hide entries (the subsets menu, collapsible
 * item groups), each under its own reason; the entries to hide are the union of the reasons, so one feature never brings
 * back what another hides. Every removal and every re-adding goes through here.
 *
 * <p>
 * Per JEI runtime a snapshot of every entry of every ingredient type is taken, before the first removal: JEI's own
 * {@code getAllIngredients} no longer lists removed entries. A new runtime (world joined, JEI reloaded) has every entry
 * again, so what is removed is forgotten and the wanted set is applied again. Nothing happens while JEI has no runtime.
 */
final class ListHiding {

    /** One entry of JEI's list: its type, the ingredient and the key that names it (type uid, "|", JEI's unique id). */
    record Entry(IIngredientType<?> type, Object ingredient, String key) {}

    private static IJeiRuntime runtime;
    private static List<Entry> snapshot;
    private static Map<String, Entry> byKey = Map.of();
    private static final Map<String, Set<String>> reasons = new LinkedHashMap<>();
    /** Per reason, how often {@link #setHidden} changed its keys. */
    private static final Map<String, Integer> changes = new HashMap<>();
    /** Keys taken out of JEI's list right now. */
    private static final Set<String> removed = new HashSet<>();
    private static boolean failed, searchWarned;
    /** From this many entries in one change, JEI's search is set to {@link #NO_MATCH} meanwhile (see quietSearch). */
    private static final int QUIET_BATCH = 100;
    /** A search no entry matches. */
    private static final String NO_MATCH = "neiaddonmatchesnothing";
    /** The page of JEI's item list before quietSearch, if it could be read. */
    private static boolean pageSaved, pageKeepOff;
    private static Object savedAnchor;
    private static int savedPage;

    private ListHiding() {}

    // ---------------------------------------------------------------- the snapshot

    /** Makes the snapshot of the current runtime when it is a new one; false when JEI has no runtime. */
    private static boolean sync() {
        IJeiRuntime rt = Calculator.runtime;
        if (rt == null) return false;
        if (rt != runtime || snapshot == null) {
            runtime = rt;
            removed.clear();
            failed = false;
            snapshot = take(rt);
            Map<String, Entry> map = new HashMap<>();
            for (Entry e : snapshot) map.putIfAbsent(e.key(), e);
            byKey = map;
        }
        return true;
    }

    private static List<Entry> take(IJeiRuntime rt) {
        List<Entry> out = new ArrayList<>();
        try {
            IIngredientManager mgr = rt.getIngredientManager();
            for (IIngredientType<?> type : mgr.getRegisteredIngredientTypes()) {
                takeType(mgr, type, out);
            }
        } catch (RuntimeException | LinkageError e) {
            NeiAddon.LOGGER.warn("Could not read JEI's ingredient list; item hiding is off for this session", e);
            failed = true;
        }
        return out;
    }

    private static <T> void takeType(IIngredientManager mgr, IIngredientType<T> type, List<Entry> out) {
        IIngredientHelper<T> helper = mgr.getIngredientHelper(type);
        String prefix = typeId(type) + "|";
        for (T ingredient : mgr.getAllIngredients(type)) {
            try {
                String uid = uidOf(helper, ingredient);
                if (uid != null) out.add(new Entry(type, ingredient, prefix + uid));
            } catch (RuntimeException e) {
                // an ingredient without an id is left out
            }
        }
    }

    /**
     * JEI 29's id of an entry: its registry id, and for a stack with subtype data also the data (JEI's uid of such a stack
     * is a list of the item and the data; a plain stack's uid is just the item). Null when it has none.
     */
    static <T> String uidOf(IIngredientHelper<T> helper, T ingredient) {
        Identifier id = helper.getIdentifier(ingredient);
        if (id == null) return null;
        Object uid = helper.getUid(ingredient, UidContext.Ingredient);
        if (uid instanceof List<?> parts && parts.size() >= 2) return id + "#" + parts.get(1);
        return id.toString();
    }

    private static String typeId(IIngredientType<?> type) {
        return type.getUid();
    }

    /** The full list of the current runtime, hidden entries included (empty without JEI). */
    static List<Entry> entries() {
        return sync() ? snapshot : List.of();
    }

    /** The item stacks of {@link #entries()}. */
    static List<ItemStack> items() {
        List<ItemStack> out = new ArrayList<>();
        for (Entry e : entries()) {
            if (e.ingredient() instanceof ItemStack s) out.add(s);
        }
        return out;
    }

    /** The key of an item stack, or null when JEI is not there or has no id for it. */
    static String keyOf(ItemStack stack) {
        IJeiRuntime rt = Calculator.runtime;
        if (rt == null || stack.isEmpty()) return null;
        try {
            String uid = uidOf(rt.getIngredientManager()
                .getIngredientHelper(VanillaTypes.ITEM_STACK), stack);
            return uid == null ? null : typeId(VanillaTypes.ITEM_STACK) + "|" + uid;
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    /** Is the key wanted hidden by any reason (whether or not JEI has been told yet)? */
    static boolean isHidden(String key) {
        for (Set<String> keys : reasons.values()) {
            if (keys.contains(key)) return true;
        }
        return false;
    }

    /** Did a change to JEI's list fail in this runtime (hiding is off until JEI reloads)? */
    static boolean failed() {
        return sync() && failed;
    }

    // ---------------------------------------------------------------- hiding

    /** Sets the keys one reason wants hidden (empty: none), then brings JEI's list in line with all reasons. */
    static void setHidden(String reason, Collection<String> keys) {
        if (keys.isEmpty()) {
            if (reasons.remove(reason) == null) return;
            changes.merge(reason, 1, Integer::sum);
        } else {
            Set<String> set = new LinkedHashSet<>(keys);
            if (!set.equals(reasons.put(reason, set))) changes.merge(reason, 1, Integer::sum);
        }
        apply();
    }

    /**
     * How often the reasons other than {@code reason} changed their keys. A feature that keeps a read of JEI's list
     * (collapsible groups while searching) reads again when this differs.
     */
    static int changesExcept(String reason) {
        int n = 0;
        for (Map.Entry<String, Integer> e : changes.entrySet()) {
            if (!e.getKey().equals(reason)) n += e.getValue();
        }
        return n;
    }

    /** Compares what is wanted with what is removed now and makes the difference, one JEI call per type and direction. */
    static void apply() {
        if (!sync() || failed) return;
        Set<String> wanted = new HashSet<>();
        for (Set<String> keys : reasons.values()) {
            for (String k : keys) {
                if (byKey.containsKey(k)) wanted.add(k);
            }
        }
        Map<IIngredientType<?>, List<Object>> remove = new LinkedHashMap<>();
        Map<IIngredientType<?>, List<Object>> add = new LinkedHashMap<>();
        Map<IIngredientType<?>, List<String>> removeKeys = new LinkedHashMap<>();
        Map<IIngredientType<?>, List<String>> addKeys = new LinkedHashMap<>();
        for (String k : wanted) {
            if (!removed.contains(k)) {
                Entry e = byKey.get(k);
                remove.computeIfAbsent(e.type(), t -> new ArrayList<>())
                    .add(e.ingredient());
                removeKeys.computeIfAbsent(e.type(), t -> new ArrayList<>())
                    .add(k);
            }
        }
        for (String k : removed) {
            if (!wanted.contains(k)) {
                Entry e = byKey.get(k);
                if (e == null) continue;
                add.computeIfAbsent(e.type(), t -> new ArrayList<>())
                    .add(e.ingredient());
                addKeys.computeIfAbsent(e.type(), t -> new ArrayList<>())
                    .add(k);
            }
        }
        if (remove.isEmpty() && add.isEmpty()) return;
        int count = 0;
        for (List<Object> list : remove.values()) count += list.size();
        for (List<Object> list : add.values()) count += list.size();
        String text = count >= QUIET_BATCH ? quietSearch() : null;
        try {
            IIngredientManager mgr = runtime.getIngredientManager();
            for (Map.Entry<IIngredientType<?>, List<Object>> e : add.entrySet()) {
                change(mgr, e.getKey(), e.getValue(), false);
                removed.removeAll(addKeys.get(e.getKey()));
            }
            for (Map.Entry<IIngredientType<?>, List<Object>> e : remove.entrySet()) {
                change(mgr, e.getKey(), e.getValue(), true);
                removed.addAll(removeKeys.get(e.getKey()));
            }
        } catch (RuntimeException | LinkageError e) {
            failed = true;
            NeiAddon.LOGGER.warn("Could not change JEI's item list; hiding items is off for this session", e);
        } finally {
            if (text != null) {
                setSearch(text);
                restorePage();
            }
        }
    }

    /**
     * JEI tells its item list about every added or removed entry on its own, and each time the list filters and sorts
     * all its entries again when the search is empty (~80k entries in a big modpack, so 2000 entries take 15-20 s).
     * With a search that matches nothing only the empty result is sorted. Sets that search and returns the player's
     * text to put back, or null when JEI's search can't be read or set.
     */
    private static String quietSearch() {
        String text;
        try {
            text = runtime.getIngredientFilter()
                .getFilterText();
        } catch (RuntimeException | LinkageError e) {
            warnSearch("Could not read JEI's search; big changes to its item list may be slow", e);
            return null;
        }
        savePage();
        try {
            runtime.getIngredientFilter()
                .setFilterText(NO_MATCH);
            return text;
        } catch (RuntimeException | LinkageError e) {
            warnSearch("Could not set JEI's search; big changes to its item list may be slow", e);
            setSearch(text); // in case JEI took the text before it threw
            restorePage();
            return null;
        }
    }

    /** JEI's item list overlay's grid, read by reflection (its field is named "contents" in every version). */
    private static Object listGrid() throws ReflectiveOperationException {
        Object overlay = runtime.getIngredientListOverlay();
        return JeiAreas.field(overlay.getClass(), "contents")
            .get(overlay);
    }

    /**
     * Notes the page JEI's item list shows, before the search changes: the page anchor element on newer JEI, and the
     * page number. Any failure turns the page keeping off for the session (one warning).
     */
    private static void savePage() {
        clearPage();
        if (pageKeepOff) return;
        Object grid;
        try {
            grid = listGrid();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            pageFailed("Could not read JEI's item list", e);
            return;
        }
        try {
            Method anchor = JeiAreas.method(grid.getClass(), "getPageAnchorElement");
            if (anchor != null) savedAnchor = anchor.invoke(grid);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            pageFailed("Could not read JEI's item list page anchor", e);
            return;
        }
        try {
            Object delegate = JeiAreas.invoke(grid, "getPageDelegate");
            savedPage = (Integer) JeiAreas.invoke(delegate, "getPageNumber");
            pageSaved = true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            pageFailed("Could not read JEI's item list page number", e);
        }
    }

    /**
     * Puts JEI's item list back on the page {@link #savePage} noted. The saved page number is the target, clamped to
     * the last page. The anchor element is set first when one was saved; when the list still isn't on the target, it
     * goes to the first page and steps forward. JEI's own next-page call refreshes the anchor, so the list keeps the
     * page when it is laid out again.
     */
    private static void restorePage() {
        boolean saved = pageSaved;
        Object anchor = savedAnchor;
        int page = savedPage;
        clearPage();
        if (!saved || pageKeepOff) return;
        try {
            Object grid = listGrid();
            Object delegate = JeiAreas.invoke(grid, "getPageDelegate");
            int count = pageCount(delegate);
            int target = count > 0 ? Math.min(page, count - 1) : page;
            if (anchor != null) restoreAnchor(grid, anchor);
            if (currentPage(delegate) == target) return;
            int cap = count > 0 ? count + 1 : 2000;
            firstPage(grid, delegate, cap);
            for (int steps = 0; steps < cap && currentPage(delegate) < target; steps++) {
                if (!(Boolean) JeiAreas.invoke(delegate, "hasNext")) return;
                JeiAreas.invoke(delegate, "nextPage");
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            pageFailed("Could not put JEI's item list back on its page", e);
        }
    }

    private static int currentPage(Object delegate) throws ReflectiveOperationException {
        return (Integer) JeiAreas.invoke(delegate, "getPageNumber");
    }

    /** JEI's page count, or -1 when this JEI doesn't report one. */
    private static int pageCount(Object delegate) throws ReflectiveOperationException {
        if (JeiAreas.method(delegate.getClass(), "getPageCount") == null) return -1;
        return (Integer) JeiAreas.invoke(delegate, "getPageCount");
    }

    /** Goes to the first page: JEI's own call when it has one, else steps back while there is a previous page. */
    private static void firstPage(Object grid, Object delegate, int cap) throws ReflectiveOperationException {
        Method first = JeiAreas.method(grid.getClass(), "updateLayoutToFirstPage");
        if (first != null) {
            first.invoke(grid);
            return;
        }
        if (JeiAreas.method(delegate.getClass(), "previousPage") == null
            || JeiAreas.method(delegate.getClass(), "hasPrevious") == null) return;
        for (int steps = 0; steps < cap && (Boolean) JeiAreas.invoke(delegate, "hasPrevious"); steps++) {
            JeiAreas.invoke(delegate, "previousPage");
        }
    }

    /** Sets the anchor element and keeps it visible; does nothing when this JEI has no such methods. */
    private static void restoreAnchor(Object grid, Object anchor) throws ReflectiveOperationException {
        Method set = JeiAreas.methodTaking(grid.getClass(), "setPageAnchorElement");
        Method keep = JeiAreas.methodTaking(grid.getClass(), "updateLayoutKeepingPageAnchorVisible");
        if (set == null || keep == null) return;
        set.invoke(grid, anchor);
        keep.invoke(grid, anchor);
    }

    private static void clearPage() {
        pageSaved = false;
        savedAnchor = null;
        savedPage = 0;
    }

    /** After any failure, page keeping stays off for the session. */
    private static void pageFailed(String message, Throwable e) {
        clearPage();
        pageKeepOff = true;
        NeiAddon.LOGGER.warn(message + ". After any failure, page keeping stays off for the session.", e);
    }

    /** Puts the player's search back; if JEI refuses it, clears the search so it never stays on {@link #NO_MATCH}. */
    private static void setSearch(String text) {
        try {
            runtime.getIngredientFilter()
                .setFilterText(text);
        } catch (RuntimeException | LinkageError e) {
            warnSearch("Could not put JEI's search text back after changing its item list; clearing the search", e);
            try {
                runtime.getIngredientFilter()
                    .setFilterText("");
            } catch (RuntimeException | LinkageError e2) {
                // JEI refuses any search text: nothing more to do
            }
        }
    }

    private static void warnSearch(String message, Throwable e) {
        if (searchWarned) return;
        searchWarned = true;
        NeiAddon.LOGGER.warn(message, e);
    }

    @SuppressWarnings("unchecked")
    private static <T> void change(IIngredientManager mgr, IIngredientType<T> type, List<Object> list, boolean remove) {
        if (list.isEmpty()) return; // JEI throws on an empty list
        List<T> typed = (List<T>) list;
        if (remove) mgr.removeIngredientsAtRuntime(type, typed);
        else mgr.addIngredientsAtRuntime(type, typed);
    }

    /** A new JEI runtime has every entry again: what was removed is forgotten and the wanted set is applied again. */
    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        IJeiRuntime rt = Calculator.runtime;
        if (rt != null && rt != runtime && !reasons.isEmpty()) apply();
    }
}
