package neiaddon.smoketest;

import com.mojang.logging.LogUtils;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

/**
 * The bookmark and EMI side of the test driver: the probes {@code bookmarks}, {@code bookmarkcount}, {@code bookmarkgroups},
 * {@code emifavorites} and {@code tmrv}, and the setup commands that can be run twice ({@code resetbookmarks},
 * {@code bookmark}, {@code unbookmark}, {@code chainmode}, {@code emiunfavorite}, {@code emisearch}). The addon's classes and
 * EMI's are reached by reflection only, as in {@link EmiProbe}.
 *
 * <p>EMI's real names (emi-1.1.24+1.20.1, checked with javap):
 * <ul>
 * <li>{@code dev.emi.emi.runtime.EmiFavorites}: public static {@code List favorites}, {@code removeFavorite(EmiIngredient)}</li>
 * <li>{@code dev.emi.emi.runtime.EmiPersistentData.save()}: EMI calls it after its own favorite changes</li>
 * <li>{@code dev.emi.emi.api.stack.EmiIngredient.getEmiStacks()}, {@code EmiStack.getId()}</li>
 * <li>{@code dev.emi.emi.screen.EmiScreenManager}: public static {@code EmiSearchWidget search} (an {@code EditBox}: the box
 * EMI's own search field uses), {@code getSearchPanel()}</li>
 * <li>{@code EmiScreenManager$SidebarPanel}: public fields {@code pageRight} (a {@code Button}) and {@code page}</li>
 * </ul>
 */
final class Setup {

    private static final Logger LOG = LogUtils.getLogger();
    private static final int NO_GROUP = 0;

    private Setup() {}

    // ---------------------------------------------------------------- probes

    /** The active page's entries as item ids, comma-separated, in order. */
    static String bookmarks() throws ReflectiveOperationException {
        final List<String> ids = new ArrayList<>();
        for (Object e : entries(page())) ids.add(String.valueOf(call(e, "itemId")));
        return String.join(",", ids);
    }

    static String bookmarkCount() throws ReflectiveOperationException {
        return String.valueOf(entries(page()).size());
    }

    /** The number of groups (distinct group ids other than 0) on the active page. */
    static String bookmarkGroups() throws ReflectiveOperationException {
        final java.util.Set<Integer> groups = new java.util.HashSet<>();
        for (Object e : entries(page())) {
            final int gid = intField(e, "groupId");
            if (gid != NO_GROUP) groups.add(gid);
        }
        return String.valueOf(groups.size());
    }

    static String tmrv() throws ReflectiveOperationException {
        return String.valueOf(Class.forName("neiaddon.EmiCompat").getMethod("tmrv").invoke(null));
    }

    /** The EMI favorites as item ids, comma-separated; empty when EMI is not there (one WARN if it fails otherwise). */
    static String emiFavorites() {
        try {
            final List<String> ids = new ArrayList<>();
            for (Object fav : favorites()) {
                final String id = favoriteId(fav);
                if (id != null) ids.add(id);
            }
            return String.join(",", ids);
        } catch (ClassNotFoundException e) {
            return ""; // no EMI
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            LOG.warn("[NEIF-SMOKE] cannot read EMI's favorites: {}", e.toString());
            return "";
        }
    }

    // ---------------------------------------------------------------- bookmark setup

    /** Removes every bookmark, group and page through the addon's own remove and save calls; leaves one empty page. */
    static String resetBookmarks() throws ReflectiveOperationException {
        final Class<?> bookmarks = Class.forName("neiaddon.Bookmarks");
        final Class<?> pageType = Class.forName("neiaddon.Bookmarks$Page");
        final Class<?> entryType = Class.forName("neiaddon.Bookmarks$Entry");
        final Method remove = bookmarks.getMethod("remove", pageType, entryType);
        final Method removeGroup = bookmarks.getMethod("removeGroup", pageType, int.class);
        page(); // loads the file
        final List<?> pages = (List<?>) bookmarks.getField("pages").get(null);
        int entries = 0, groups = 0;
        for (Object page : new ArrayList<>(pages)) {
            entries += entries(page).size();
            final java.util.Set<Integer> gids = new java.util.LinkedHashSet<>();
            for (Object e : entries(page)) {
                final int gid = intField(e, "groupId");
                if (gid != NO_GROUP) gids.add(gid);
            }
            for (int gid : gids) removeGroup.invoke(null, page, gid);
            groups += gids.size();
            for (Object e : new ArrayList<>(entries(page))) remove.invoke(null, page, e);
            ((List<?>) pageType.getField("ghosts").get(page)).clear();
            ((java.util.Map<?, ?>) pageType.getField("metas").get(page)).clear();
        }
        final int pagesBefore = pages.size();
        @SuppressWarnings("unchecked")
        final List<Object> editable = (List<Object>) pages;
        while (editable.size() > 1) editable.remove(editable.size() - 1);
        bookmarks.getField("activePage").setInt(null, 0);
        bookmarks.getMethod("save").invoke(null);
        return "resetbookmarks: removed " + entries + " entries, " + groups + " groups, pages " + pagesBefore + " -> 1";
    }

    /** Makes sure exactly one plain bookmark of the item exists on the active page; adds it only when it is missing. */
    static String bookmark(String id, String count) throws ReflectiveOperationException {
        final Item item = item(id);
        final long amount = count == null ? 1 : Long.parseLong(count);
        final Class<?> bookmarks = Class.forName("neiaddon.Bookmarks");
        final Class<?> pageType = Class.forName("neiaddon.Bookmarks$Page");
        final Class<?> entryType = Class.forName("neiaddon.Bookmarks$Entry");
        final Object page = page();
        final List<Object> same = plainOf(page, id);
        if (same.isEmpty()) {
            // not Bookmarks.add: it merges into any entry of the same item, a grouped one too, and the amount would grow each run
            final Object key = Class.forName("neiaddon.Calculator$StackKey").getConstructor(ItemStack.class)
                    .newInstance(new ItemStack(item));
            final Object entry = entryType.getConstructor(key.getClass(), long.class, int.class).newInstance(key, amount, NO_GROUP);
            @SuppressWarnings("unchecked")
            final List<Object> list = (List<Object>) entries(page);
            list.add(entry);
            bookmarks.getMethod("save").invoke(null);
            return "bookmark " + id + ": added x" + amount;
        }
        final Method remove = bookmarks.getMethod("remove", pageType, entryType);
        for (int i = 1; i < same.size(); i++) remove.invoke(null, page, same.get(i)); // more than one: keep the first
        final Object kept = same.get(0);
        final Field amountField = entryType.getField("amount");
        String note = "bookmark " + id + ": already there";
        if (same.size() > 1) note += ", removed " + (same.size() - 1) + " more";
        if (count != null && amountField.getLong(kept) != amount) {
            amountField.setLong(kept, amount);
            bookmarks.getMethod("save").invoke(null);
            note += ", amount set to " + amount;
        }
        return note;
    }

    /** Removes the plain bookmarks of the item from the active page if there are any. */
    static String unbookmark(String id) throws ReflectiveOperationException {
        final ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null || BuiltInRegistries.ITEM.getOptional(rl).isEmpty()) return "unbookmark " + id + ": unknown item, nothing to do";
        final Class<?> bookmarks = Class.forName("neiaddon.Bookmarks");
        final Method remove = bookmarks.getMethod("remove", Class.forName("neiaddon.Bookmarks$Page"),
                Class.forName("neiaddon.Bookmarks$Entry"));
        final Object page = page();
        final List<Object> same = plainOf(page, id);
        for (Object e : same) remove.invoke(null, page, e);
        return "unbookmark " + id + ": " + (same.isEmpty() ? "not bookmarked, nothing to do" : "removed " + same.size());
    }

    /** Sets the page's chain mode (the page label's right-click toggle) to a state; never flips it. */
    static String chainMode(boolean on) throws ReflectiveOperationException {
        final Object page = page();
        final Object meta = page.getClass().getMethod("meta", int.class).invoke(page, NO_GROUP);
        final Field chain = meta.getClass().getField("chain");
        final boolean was = chain.getBoolean(meta);
        chain.setBoolean(meta, on);
        Class.forName("neiaddon.Bookmarks").getMethod("save").invoke(null);
        return "chainmode " + (on ? "on" : "off") + " (was " + (was ? "on" : "off") + ")";
    }

    // ---------------------------------------------------------------- EMI setup

    /** Removes the EMI favorites of the item; nothing without EMI. */
    static String emiUnfavorite(String id) {
        try {
            final Class<?> favorites = Class.forName("dev.emi.emi.runtime.EmiFavorites");
            final Method remove = favorites.getMethod("removeFavorite", Class.forName("dev.emi.emi.api.stack.EmiIngredient"));
            int removed = 0;
            for (Object fav : new ArrayList<>(favorites())) {
                if (id.equals(favoriteId(fav))) {
                    remove.invoke(null, fav);
                    removed++;
                }
            }
            if (removed > 0) Class.forName("dev.emi.emi.runtime.EmiPersistentData").getMethod("save").invoke(null);
            return "emiunfavorite " + id + ": " + (removed == 0 ? "not a favorite, nothing to do" : "removed " + removed);
        } catch (ClassNotFoundException e) {
            return "emiunfavorite " + id + ": no EMI, nothing to do";
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            LOG.warn("[NEIF-SMOKE] cannot remove an EMI favorite: {}", e.toString());
            return "emiunfavorite " + id + ": WARN could not read EMI's favorites (" + e + ")";
        }
    }

    /** Whether EMI's search box exists (EMI's sidebar is on a screen now). */
    static boolean emiSearchReady() {
        try {
            return searchBox() != null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            warnOnce("EMI's search box is not usable", e);
            return false;
        }
    }

    /** EMI's search text, or null when EMI's box is not there. */
    static String emiSearchText() {
        try {
            final EditBox box = searchBox();
            return box == null ? null : box.getValue();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            warnOnce("cannot read EMI's search text", e);
            return null;
        }
    }

    /** Puts text into EMI's search box (its listener starts the search); false without the box (one WARN on a failure). */
    static boolean emiSearch(String text) {
        try {
            final EditBox box = searchBox();
            if (box == null) return false;
            box.setValue(text);
            return true;
        } catch (ClassNotFoundException e) {
            return false; // no EMI
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            LOG.warn("[NEIF-SMOKE] cannot set EMI's search text: {}", e.toString());
            return false;
        }
    }

    /** Clicks the next-page button of EMI's list; false when there is no such button or it is not active. */
    static boolean emiNextPage() {
        try {
            final Object panel = Class.forName("dev.emi.emi.screen.EmiScreenManager").getMethod("getSearchPanel").invoke(null);
            if (panel == null) return false;
            final Button right = (Button) panel.getClass().getField("pageRight").get(panel);
            if (right == null || !right.active) return false;
            right.onPress();
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            LOG.warn("[NEIF-SMOKE] cannot page EMI's list: {}", e.toString());
            return false;
        }
    }

    private static final java.util.Set<String> WARNED = new java.util.HashSet<>();

    /** One WARN per cause (a probe may run every tick). */
    private static void warnOnce(String what, Throwable e) {
        if (WARNED.add(what + e)) LOG.warn("[NEIF-SMOKE] {}: {}", what, e.toString());
    }

    private static EditBox searchBox() throws ReflectiveOperationException {
        final Object box = Class.forName("dev.emi.emi.screen.EmiScreenManager").getField("search").get(null);
        return box instanceof EditBox e ? e : null;
    }

    // ---------------------------------------------------------------- helpers

    private static Object page() throws ReflectiveOperationException {
        return Class.forName("neiaddon.Bookmarks").getMethod("page").invoke(null);
    }

    private static List<?> entries(Object page) throws ReflectiveOperationException {
        return (List<?>) page.getClass().getField("entries").get(page);
    }

    /** The page's plain (not recipe), ungrouped entries of an item. */
    private static List<Object> plainOf(Object page, String id) throws ReflectiveOperationException {
        final List<Object> out = new ArrayList<>();
        for (Object e : entries(page)) {
            if (intField(e, "groupId") == NO_GROUP && Boolean.TRUE.equals(call(e, "isPlain")) && id.equals(call(e, "itemId"))) out.add(e);
        }
        return out;
    }

    private static Object call(Object o, String name) throws ReflectiveOperationException {
        return o.getClass().getMethod(name).invoke(o);
    }

    private static int intField(Object o, String name) throws ReflectiveOperationException {
        return o.getClass().getField(name).getInt(o);
    }

    private static Item item(String id) {
        final ResourceLocation rl = ResourceLocation.tryParse(id);
        final Item item = rl == null ? null : BuiltInRegistries.ITEM.getOptional(rl).orElse(null);
        if (item == null) throw new IllegalArgumentException("no item " + id);
        return item;
    }

    private static List<?> favorites() throws ReflectiveOperationException {
        return (List<?>) Class.forName("dev.emi.emi.runtime.EmiFavorites").getField("favorites").get(null);
    }

    /** The registry id of a favorite's first stack, or null when it has none. */
    private static String favoriteId(Object favorite) throws ReflectiveOperationException {
        final List<?> stacks = (List<?>) Class.forName("dev.emi.emi.api.stack.EmiIngredient").getMethod("getEmiStacks")
                .invoke(favorite);
        if (stacks.isEmpty()) return null;
        final Object first = stacks.get(0);
        final Object id = Class.forName("dev.emi.emi.api.stack.EmiStack").getMethod("getId").invoke(first);
        return String.valueOf(id);
    }
}
