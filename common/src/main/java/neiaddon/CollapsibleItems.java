package neiaddon;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.ingredients.IIngredientHelper;
import mezz.jei.api.ingredients.IIngredientType;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.ingredients.subtypes.UidContext;
import mezz.jei.api.runtime.IIngredientManager;
import mezz.jei.api.runtime.IJeiRuntime;
import neiaddon.event.ClientTickEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import neiaddon.event.EventPriority;
import neiaddon.event.ItemTooltipEvent;
import neiaddon.event.ScreenEvent;
import neiaddon.event.SubscribeEvent;
import neiaddon.platform.Platform;

/**
 * NEI's collapsible item groups: families of items (all wool colours, all spawn eggs, ...) show as one entry in JEI's item
 * list; Alt + click on it shows the whole group, Alt + click again folds it. The groups come from
 * {@code config/neiaddon/collapsibleitems.cfg} (written with defaults the first time): one group per line,
 * {@code Name = filter, filter, ...}, a filter being an item tag ({@code #minecraft:wool}), a mod ({@code @ae2}) or an item
 * id with {@code *} wildcards ({@code *:*_spawn_egg}). The first matching group of an item wins.
 *
 * <p>
 * JEI has no grouping of its own, so the members other than the shown one are taken out of JEI's list at runtime and put
 * back when the group is opened or the setting is turned off. NEI's rules (its ItemsPanelGrid): a closed group shows one
 * entry - the first member that passes JEI's current search, so a narrowing search narrows that entry too; and if the
 * filtered list holds nothing but one group's members, that group shows open for the search. A small "+" in the slot
 * marks a closed group, "-" an open one. Off by default (Settings > Inventory > Collapsible Item Groups).
 */
public final class CollapsibleItems {

    private static final String DEFAULTS = """
        # NEI Features for JEI: collapsible item groups.
        # Off by default: turn on Settings > Inventory > Collapsible Item Groups (not used when EMI is installed).
        # Changes here are read when you join a world, when JEI reloads, or when the setting is turned on.
        # One group per line:  Name = filter, filter, ...
        # A filter is an item tag (#minecraft:wool), a mod (@ae2) or an item id with * wildcards (*:*_spawn_egg).
        # An item joins the first group that matches it. Alt + click on a group in JEI's list opens or closes it.
        # Lines starting with # are ignored. Examples, remove the # in front to use one:
        # Limited Barrels I = sophisticatedstorage:limited_barrel_1
        # AE2 Cables = #ae2:glass_cable, #ae2:covered_cable, #ae2:smart_cable
        # All of Mekanism = @mekanism
        Wool = #minecraft:wool
        Carpets = #minecraft:wool_carpets
        Beds = #minecraft:beds
        Banners = #minecraft:banners
        Candles = #minecraft:candles
        Terracotta = #minecraft:terracotta
        Glazed Terracotta = minecraft:*_glazed_terracotta
        Concrete = minecraft:*_concrete
        Concrete Powder = minecraft:*_concrete_powder
        Stained Glass = minecraft:*_stained_glass
        Stained Glass Panes = minecraft:*_stained_glass_pane
        Shulker Boxes = minecraft:*shulker_box
        Dyes = minecraft:*_dye
        Spawn Eggs = *:*_spawn_egg
        Potions = minecraft:potion
        Splash Potions = minecraft:splash_potion
        Lingering Potions = minecraft:lingering_potion
        Tipped Arrows = minecraft:tipped_arrow
        Enchanted Books = minecraft:enchanted_book
        """;

    /** A group of the file: its name and filters. */
    private record Rule(String name, List<String> filters) {}

    /** A group as found in JEI's list: two or more members; while closed, one entry (the representative) stays shown. */
    private static final class Found {

        final String name;
        final List<ItemStack> members = new ArrayList<>();
        /** JEI list keys of the members, same order as {@code members}; null when JEI has no id for one. */
        final List<String> keys = new ArrayList<>();
        boolean open;
        /** The member that is shown while the group is closed; null while the search shows the whole group. */
        ItemStack rep;
        /** True while the filtered list holds nothing but this group's members: it shows open for the search. */
        boolean expandedBySearch;

        Found(String name) {
            this.name = name;
        }
    }

    private static final List<Found> found = new ArrayList<>();
    /** Every filter is item-level, so an item belongs to at most one group. */
    private static final Map<Item, Found> byItem = new IdentityHashMap<>();
    /** A member's JEI list key mapped to its group. */
    private static final Map<String, Found> byKey = new HashMap<>();
    private static Object seenRuntime;
    private static boolean built, searching, applied, failed, filterApiFailed;
    private static String lastText = "";

    /**
     * JEI's filtered list as read for {@code searchText} with every member back in the list: the number of entries, the
     * hits per group and each group's first hit. Putting ~2000 members back into JEI and taking them out again takes
     * seconds in a big modpack, so Alt + click under the same search reuses this read and only changes the clicked
     * group. Null text: nothing read yet, or the read may be stale. JEI's own changes to its list (hiding an item,
     * another mod adding items) don't reset it: a closed group may show an older entry until the search text changes.
     */
    private static String searchText;
    /** {@link ListHiding#changesExcept} when the read was made: the subsets menu hiding more or less makes it stale. */
    private static int searchOthers;
    private static int searchTotal;
    private static final Map<Found, Integer> searchHits = new IdentityHashMap<>();
    private static final Map<Found, String> searchFirst = new IdentityHashMap<>();
    /** A new search text waits until it has stayed the same this many ticks, so typing a word costs one read. */
    private static final int SETTLE_TICKS = 6;
    private static String typedText = "";
    private static int typedTicks;

    private CollapsibleItems() {}

    /** Off with EMI: EMI shows its own item list, which changes to JEI's list don't reach. */
    private static boolean enabled() {
        return AddonConfig.COLLAPSIBLE_ITEMS.get() && !EmiCompat.installed();
    }

    // ---------------------------------------------------------------- the groups

    private static Path file() {
        return Platform.get()
            .configDir()
            .resolve("neiaddon")
            .resolve("collapsibleitems.cfg");
    }

    /**
     * Writes the file with its defaults and examples if it is missing, so a player can find and edit it before turning
     * the setting on (#47: the file was only written once the groups were first built, which needs the
     * setting on and no EMI). Called at client start and before every read; never touches a file that exists.
     */
    public static void writeDefaultsIfMissing() {
        Path file = file();
        try {
            if (!Files.exists(file)) {
                Files.createDirectories(file.getParent());
                Files.writeString(file, DEFAULTS, StandardCharsets.UTF_8);
            }
        } catch (IOException | RuntimeException e) {
            NeiAddon.LOGGER.warn("Could not write {}", file, e);
        }
    }

    private static List<Rule> rules() {
        Path file = file();
        List<Rule> rules = new ArrayList<>();
        writeDefaultsIfMissing();
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                line = line.strip();
                if (line.isEmpty() || line.startsWith("#")) continue;
                int eq = line.indexOf('=');
                if (eq <= 0) continue;
                List<String> filters = new ArrayList<>();
                for (String f : line.substring(eq + 1)
                    .split(",")) {
                    if (!f.isBlank()) filters.add(f.strip());
                }
                if (!filters.isEmpty()) rules.add(new Rule(line.substring(0, eq)
                    .strip(), filters));
            }
        } catch (IOException e) {
            NeiAddon.LOGGER.warn("Could not read {}; no collapsible item groups", file, e);
        }
        return rules;
    }

    /** Does the filter ({@code #tag}, {@code @mod} or an id with wildcards) match the item? {@code id} is its registry id. */
    static boolean matches(String filter, ItemStack stack, String id) {
        if (filter.startsWith("#")) {
            String tag = filter.substring(1);
            return stack.getTags().anyMatch(t -> t.location()
                .toString()
                .equals(tag));
        }
        if (filter.startsWith("@")) return id.startsWith(filter.substring(1) + ":");
        if (filter.indexOf('*') < 0) return id.equals(filter);
        String regex = ("\\Q" + filter + "\\E").replace("*", "\\E.*\\Q");
        return Pattern.matches(regex, id);
    }

    /**
     * The filters of every rule, read once per build: a plain id, {@code @mod} and {@code #tag} map to the first rule
     * that names them, wildcards are compiled once. An item's rule is the lowest rule number any of its keys has, so
     * the first rule with a matching filter still wins, without testing every filter against every item (#56).
     */
    static final class FilterIndex {
        private final Map<String, List<Integer>> ids = new HashMap<>(), mods = new HashMap<>(), tags = new HashMap<>();
        private final List<Pattern> patterns = new ArrayList<>();
        private final List<Integer> patternRules = new ArrayList<>();

        /** {@code rules.get(i)} is the filter list of rule number i. */
        FilterIndex(List<List<String>> rules) {
            for (int i = 0; i < rules.size(); i++) {
                for (String filter : rules.get(i)) {
                    if (filter.startsWith("#")) tags.computeIfAbsent(filter.substring(1), k -> new ArrayList<>()).add(i);
                    else if (filter.startsWith("@")) mods.computeIfAbsent(filter.substring(1), k -> new ArrayList<>()).add(i);
                    else if (filter.indexOf('*') < 0) ids.computeIfAbsent(filter, k -> new ArrayList<>()).add(i);
                    else {
                        patterns.add(Pattern.compile(("\\Q" + filter + "\\E").replace("*", "\\E.*\\Q")));
                        patternRules.add(i);
                    }
                }
            }
        }

        /** Numbers of every rule that has a matching filter, ascending. {@code id} is the item's registry id. */
        java.util.BitSet all(ItemStack stack, String id) {
            java.util.BitSet hit = new java.util.BitSet();
            List<Integer> r = ids.get(id);
            if (r != null) r.forEach(hit::set);
            int colon = id.indexOf(':');
            if (colon >= 0 && !mods.isEmpty()) {
                r = mods.get(id.substring(0, colon));
                if (r != null) r.forEach(hit::set);
            }
            for (int i = 0; i < patterns.size(); i++) {
                if (patterns.get(i).matcher(id).matches()) hit.set(patternRules.get(i));
            }
            if (!tags.isEmpty()) {
                stack.getTags().forEach(k -> {
                    List<Integer> q = tags.get(k.location().toString());
                    if (q != null) q.forEach(hit::set);
                });
            }
            return hit;
        }

        /** Index of the first rule that matches the item, or -1 (avoids allocating a BitSet per item). */
        int first(ItemStack stack, String id) {
            int best = Integer.MAX_VALUE;
            List<Integer> r = ids.get(id);
            if (r != null) {
                for (int i = 0, n = r.size(); i < n; i++) {
                    int v = r.get(i);
                    if (v < best) best = v;
                }
                if (best == 0) return 0;
            }
            int colon = id.indexOf(':');
            if (colon >= 0 && !mods.isEmpty()) {
                r = mods.get(id.substring(0, colon));
                if (r != null) {
                    for (int i = 0, n = r.size(); i < n; i++) {
                        int v = r.get(i);
                        if (v < best) best = v;
                    }
                    if (best == 0) return 0;
                }
            }
            for (int i = 0, n = patterns.size(); i < n; i++) {
                int rule = patternRules.get(i);
                if (rule < best && patterns.get(i).matcher(id).matches()) {
                    best = rule;
                    if (best == 0) return 0;
                }
            }
            if (!tags.isEmpty()) {
                final int[] bestRef = { best };
                stack.getTags().forEach(k -> {
                    List<Integer> q = tags.get(k.location().toString());
                    if (q != null) {
                        for (int i = 0, n = q.size(); i < n; i++) {
                            int v = q.get(i);
                            if (v < bestRef[0]) bestRef[0] = v;
                        }
                    }
                });
                best = bestRef[0];
            }
            return best == Integer.MAX_VALUE ? -1 : best;
        }
    }

    private static void build(IJeiRuntime rt) {
        built = true;
        searchText = null;
        found.clear();
        byItem.clear();
        byKey.clear();
        List<Rule> rules = rules();
        if (rules.isEmpty()) return;
        Map<String, Found> byName = new LinkedHashMap<>();
        Collection<ItemStack> all = ListHiding.items();
        FilterIndex index = new FilterIndex(rules.stream().map(Rule::filters).toList());
        for (ItemStack stack : all) {
            String id = BuiltInRegistries.ITEM.getKey(stack.getItem())
                .toString();
            int rule = index.first(stack, id);
            if (rule >= 0) byName.computeIfAbsent(rules.get(rule).name(), Found::new).members.add(stack.copy());
        }
        for (Found f : byName.values()) {
            if (f.members.size() > 1) {
                found.add(f);
                for (ItemStack m : f.members) {
                    byItem.put(m.getItem(), f);
                    String key = ListHiding.keyOf(m);
                    f.keys.add(key);
                    if (key != null) byKey.put(key, f);
                }
            }
        }
        NeiAddon.LOGGER.info("Collapsible item groups: {} groups from collapsibleitems.cfg", found.size());
    }

    /** Decides which members of closed groups stay out of JEI's list, and brings the list in line (NEI's rules). */
    private static void apply(IJeiRuntime rt, boolean showAll) {
        String text = rt.getIngredientFilter()
            .getFilterText();
        lastText = text;
        searching = !text.isBlank();
        for (Found f : found) {
            f.expandedBySearch = false;
            f.rep = f.members.get(0);
        }
        Set<String> hide = new HashSet<>();
        if (showAll || !searching) searchText = null;
        if (!showAll) {
            if (searching && !filterApiFailed) searchHide(rt, text, hide);
            else if (!searching) for (Found f : found) {
                if (!f.open) hideRest(f, 0, hide);
            }
        }
        ListHiding.setHidden("collapsible", hide);
        if (ListHiding.failed()) {
            failed = true;
            NeiAddon.LOGGER.warn("Could not change JEI's item list; collapsible item groups are off for this session");
        }
        applied = !showAll;
    }

    /**
     * NEI's rules while a search is active (its ItemsPanelGrid groups what the filter left, so we let the filter see
     * every member first): put the members back into JEI's list, read JEI's own filtered list once, then take out what
     * stays out - a closed group keeps only the first member that matches (so a narrowing search narrows the entry, and
     * Alt + click changes the list right away); and a group shows open for the search when the whole filtered list is
     * that one group's members. The read is kept for the search text (see {@link #searchText}), so only a new text puts
     * the members back.
     */
    private static void searchHide(IJeiRuntime rt, String text, Set<String> hide) {
        if (!text.equals(searchText) || searchOthers != ListHiding.changesExcept("collapsible")) {
            searchText = null;
            ListHiding.setHidden("collapsible", Set.of());
            if (ListHiding.failed()) {
                failed = true;
                return;
            }
        }
        IIngredientManager mgr = rt.getIngredientManager();
        try {
            if (searchText == null) {
                searchTotal = 0;
                searchHits.clear();
                searchFirst.clear();
                for (IIngredientType<?> type : mgr.getRegisteredIngredientTypes()) {
                    IIngredientHelper<?> helper = mgr.getIngredientHelper(type);
                    String prefix = type.getUid() + "|";
                    for (Object ingredient : rt.getIngredientFilter()
                        .getFilteredIngredients(type)) {
                        searchTotal++;
                        // only group members can match a group's key: skip the uid of every other item (most of the list)
                        if (ingredient instanceof ItemStack s && !byItem.containsKey(s.getItem())) continue;
                        String uid = uniqueId(helper, ingredient);
                        if (uid == null) continue;
                        String key = prefix + uid;
                        Found g = byKey.get(key);
                        if (g == null) continue;
                        searchHits.merge(g, 1, Integer::sum);
                        searchFirst.putIfAbsent(g, key);
                    }
                }
                searchText = text;
                searchOthers = ListHiding.changesExcept("collapsible");
            }
            for (Found f : found) {
                if (f.open) continue; // an open group's members stay in the list; JEI's filter shows the ones that match
                int hit = searchHits.getOrDefault(f, 0);
                if (hit == 0) {
                    f.rep = null;
                    for (String k : f.keys) {
                        if (k != null) hide.add(k);
                    }
                } else if (hit == searchTotal) {
                    f.rep = null;
                    f.expandedBySearch = true;
                } else {
                    int at = f.keys.indexOf(searchFirst.get(f));
                    f.rep = f.members.get(at < 0 ? 0 : at);
                    hideRest(f, at < 0 ? 0 : at, hide);
                }
            }
        } catch (RuntimeException | LinkageError e) {
            searchText = null;
            filterApiFailed = true;
            hide.clear();
            for (Found f : found) f.rep = f.members.get(0);
            NeiAddon.LOGGER.warn("Could not read JEI's filtered item list; collapsible groups show all their members while you search", e);
        }
    }

    /** Hide every member of the group except index {@code keep}. */
    private static void hideRest(Found f, int keep, Set<String> hide) {
        for (int i = 0; i < f.keys.size(); i++) {
            if (i == keep) continue;
            String k = f.keys.get(i);
            if (k != null) hide.add(k);
        }
    }

    @SuppressWarnings({"unchecked", "deprecation"})
    private static String uniqueId(IIngredientHelper<?> helper, Object ingredient) {
        try {
            return ((IIngredientHelper<Object>)helper).getUniqueId(ingredient, UidContext.Ingredient);
        } catch (RuntimeException e) {
            return null;
        }
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        IJeiRuntime rt = Calculator.runtime;
        if (rt != seenRuntime) {
            // a new JEI runtime (world joined, JEI reloaded) has every item again
            seenRuntime = rt;
            found.clear();
            byItem.clear();
            byKey.clear();
            built = applied = false;
            failed = false;
            filterApiFailed = false;
            lastText = "";
            searchText = null;
            typedText = "";
            typedTicks = 0;
            ListHiding.setHidden("collapsible", Set.of());
        }
        if (rt == null || failed) return;
        if (!enabled()) {
            if (applied) apply(rt, true);
            built = false; // re-read the file when turned on again
            return;
        }
        if (!built) {
            if (applied) apply(rt, true);
            build(rt);
            applied = false;
        }
        String text = rt.getIngredientFilter()
            .getFilterText();
        if (!text.equals(typedText)) {
            typedText = text;
            typedTicks = 0;
        } else if (typedTicks < SETTLE_TICKS) {
            typedTicks++;
        }
        if (!applied || !text.equals(lastText) && typedTicks >= SETTLE_TICKS) apply(rt, false);
    }

    // ---------------------------------------------------------------- JEI's list: marker, click, tooltip

    /** Is the item part of a collapsible group (Alt + click on it in JEI's list opens or closes the group)? */
    static boolean inGroup(ItemStack stack) {
        return enabled() && !failed && groupOf(stack) != null;
    }

    private static Found groupOf(ItemStack stack) {
        return byItem.get(stack.getItem());
    }

    private static boolean isRep(Found f, ItemStack stack) {
        ItemStack rep = f.rep;
        return rep != null && rep.getItem() == stack.getItem() && ItemStack.isSameItemSameComponents(rep, stack);
    }

    private static Optional<ItemStack> hoveredInList() {
        IJeiRuntime rt = Calculator.runtime;
        if (rt == null) return Optional.empty();
        return rt.getIngredientListOverlay()
            .getIngredientUnderMouse()
            .flatMap(ITypedIngredient::getItemStack);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        if (!enabled() || failed || found.isEmpty() || event.getButton() != 0 || !McCompat.alt()) return;
        Optional<ItemStack> stack = hoveredInList();
        if (stack.isEmpty()) return;
        Found f = groupOf(stack.get());
        if (f == null) return;
        if (f.expandedBySearch) return; // NEI: while the search opens the group, the click goes to JEI as normal
        f.open = !f.open;
        IJeiRuntime rt = Calculator.runtime;
        if (rt != null) apply(rt, false);
        event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    static void onTooltip(ItemTooltipEvent event) {
        if (!enabled() || found.isEmpty()) return;
        Optional<ItemStack> hovered = hoveredInList();
        if (hovered.isEmpty() || hovered.get()
            .getItem() != event.getItemStack()
                .getItem()) return;
        Found f = groupOf(event.getItemStack());
        if (f == null) return;
        String line;
        if (f.expandedBySearch) {
            line = "§8" + Lang.get("neiaddon.collapsible.shown_open", f.name, f.members.size());
        } else {
            String key = f.open ? "neiaddon.collapsible.alt_click_close"
                : searching && filterApiFailed ? "neiaddon.collapsible.alt_click_open_searching"
                : "neiaddon.collapsible.alt_click_open";
            line = "§8" + Lang.get(key, f.name, f.members.size());
        }
        event.getToolTip()
            .add(Component.literal(line));
    }

    private static Field contentsField, gridField, rendererField, slotsField, elementField, areaField;
    private static boolean markerFailed;

    /** "+" on a closed group's entry in JEI's list, "-" on an open group's first item. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onRender(ScreenEvent.Render.Post event) {
        if (!enabled() || failed || markerFailed || found.isEmpty() || Calculator.runtime == null || !Calculator.runtime.getIngredientListOverlay()
            .isListDisplayed()) return;
        try {
            Object overlay = Calculator.runtime.getIngredientListOverlay();
            if (contentsField == null) contentsField = JeiAreas.field(overlay.getClass(), "contents");
            Object contents = contentsField.get(overlay);
            if (gridField == null) gridField = JeiAreas.field(contents.getClass(), "ingredientGrid");
            Object grid = gridField.get(contents);
            if (rendererField == null) rendererField = JeiAreas.field(grid.getClass(), "ingredientListRenderer");
            Object renderer = rendererField.get(grid);
            if (slotsField == null) slotsField = JeiAreas.field(renderer.getClass(), "slots");
            Font font = Minecraft.getInstance().font;
            GuiGraphics g = event.getGuiGraphics();
            Pose.front(g);
            Pose pose = Pose.of(g);
            pose.pushMatrix();
            pose.identity();
            pose.translateZ(300f);
            try {
                for (Object slot : (List<?>) slotsField.get(renderer)) {
                    if (elementField == null) {
                        elementField = JeiAreas.field(slot.getClass(), "element");
                        areaField = JeiAreas.field(slot.getClass(), "area");
                    }
                    Object element = elementField.get(slot);
                    if (element == null) continue;
                    Object typed = JeiAreas.invoke(element, "getTypedIngredient");
                    if (!(typed instanceof ITypedIngredient<?> ti)) continue;
                    Optional<ItemStack> stack = ti.getItemStack();
                    if (stack.isEmpty()) continue;
                    Found f = groupOf(stack.get());
                    if (f == null || f.expandedBySearch || !isRep(f, stack.get())) continue;
                    Object area = areaField.get(slot);
                    int sx = ((Number) JeiAreas.invoke(area, "getX")).intValue();
                    int sy = ((Number) JeiAreas.invoke(area, "getY")).intValue();
                    int sw = ((Number) JeiAreas.invoke(area, "getWidth")).intValue();
                    // the marker shows the group's open/closed state and sits on its shown entry (the representative),
                    // so Alt + click is always pointing at the state it will change
                    String mark = f.open ? "-" : "+";
                    g.drawString(font, mark, sx + sw - font.width(mark) - 1, sy, f.open ? 0xFFFFAA00 : 0xFF55FF55, true);
                }
            } finally {
                pose.popMatrix();
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            markerFailed = true;
            NeiAddon.LOGGER.warn("Could not find JEI's item list slots; collapsible groups get no marker", e);
        }
    }
}
