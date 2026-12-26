package neiaddon;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import neiaddon.chain.ChainDetails;
import neiaddon.chain.ChainItem;
import neiaddon.chain.ChainMath;
import net.minecraft.client.Minecraft;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import neiaddon.platform.Platform;

/**
 * NEI-style bookmarks: several pages ("namespaces"), each an ordered list of bookmarked items. Consecutive items
 * sharing a group id form a group (drawn as a bracket beside their rows, like NEI). Group id 0 is "no group".
 *
 * <p>
 * An item is either plain (what the player has / wants) or part of a recipe: a result or an ingredient of the recipe
 * {@link Entry#recipeId}. For recipe items {@code amount = factor * multiplier}. In a group with the crafting chain on,
 * {@link #chain} works out how often every recipe has to run (see {@code neiaddon.chain}).
 *
 * <p>
 * Saved to {@code config/neiaddon/bookmarks.txt}. Only the item id is saved (not item components). Lines of items
 * from mods that are not installed are kept and written back unchanged.
 *
 * <p>
 * Recipe-tree handling is ported from GTNH NotEnoughItems (LGPL-3.0-or-later).
 */
public final class Bookmarks {

    public static final int NO_GROUP = 0;

    /**
     * #39: the items the picks of each crafting-chain group replaced, per page, for this game session only (never
     * saved). Forgotten when the group's rows are rebuilt ({@link #replaceGroup}), when the group is gone
     * ({@link Page#normalize}), and when another world's list is loaded ({@link #ensureLoaded}).
     */
    private static final Map<Page, Map<Integer, Set<String>>> REPLACED = new IdentityHashMap<>();

    public static final class Entry {

        /**
         * Null only for ghosts (lines of items that are not installed) and for a bee of Productive Bees (see {@link Bees}),
         * which has no item at all; ghosts never appear in {@link Page#entries}.
         */
        public Calculator.StackKey key;
        /** The item id as written in the file. */
        private final String rawId;
        public long amount;
        public int groupId;
        public ChainItem.Type type = ChainItem.Type.ITEM;
        /** Null for plain items. */
        public String recipeId;
        /** Items one run of the recipe makes (result) or uses (ingredient); 1 for plain items. */
        public long factor = 1;
        /** Registry ids of every item the ingredient slot accepts (tags); empty for plain items and results. */
        public List<String> options = List.of();
        /**
         * A plain item that JEI's recipe bookmark button put here: shown like JEI's own list (the recipe type's icon, the
         * recipe on Shift). An item saved with its recipe by the bookmark key looks like a plain item, as in NEI.
         */
        public boolean jeiRecipe;
        /**
         * The player chose this tag slot's item (the chooser or a recipe-tree refresh kept it). A picked slot takes only
         * its item in the chain maths (see {@link #toChain}); the chooser still lists every item of {@link #options}.
         * #39.
         */
        public boolean picked;
        /**
         * A result that drops only with a chance below 100%: listed with its recipe, never counted as made. Saved
         * as the "c" column; a line without it, as older versions write, is not chanced.
         */
        public boolean chanced;
        /** The "c=" column text of a line that could not be decoded at load time; written back unchanged on save. */
        public String rawComponents;

        public Entry(Calculator.StackKey key, long amount, int groupId) {
            this(key, null, amount, groupId);
        }

        private Entry(Calculator.StackKey key, String rawId, long amount, int groupId) {
            this.key = key;
            this.rawId = rawId;
            this.amount = amount;
            this.groupId = groupId;
        }

        public static Entry ghost(String rawId, long amount, int groupId) {
            return new Entry(null, rawId, amount, groupId);
        }

        /** A bee of Productive Bees (see {@link Bees}): no item behind it, always exactly one of it. */
        public static Entry bee(String rawId, int groupId) {
            return new Entry(null, rawId, 1, groupId);
        }

        /** A bee (see {@link Bees}): it is drawn and tooltipped by its id, and nothing that needs an item applies to it. */
        public boolean isBee() {
            return key == null && rawId != null && rawId.startsWith(Bees.PREFIX);
        }

        public boolean isRecipe() {
            return recipeId != null && type != ChainItem.Type.ITEM;
        }

        public boolean isPlain() {
            return !isRecipe();
        }

        public String itemId() {
            return key != null ? RecipeData.idOf(key.sample) : rawId;
        }

        /** Runs of the recipe this item stands for. */
        public long multiplier() {
            return factor > 0 ? amount / factor : 0;
        }

        public boolean sameRecipe(String recipeId, int groupId) {
            return isRecipe() && this.groupId == groupId && this.recipeId.equals(recipeId);
        }

        ChainItem toChain() {
            if (isRecipe()) {
                // #39: a picked tag slot takes only the item the player picked, so a recipe that makes
                // another accepted item does not link to this slot
                Set<String> accepted = picked && options.contains(itemId()) ? Set.of(itemId()) : new LinkedHashSet<>(options);
                return new ChainItem(itemId(), recipeId, type, factor, multiplier(), accepted, this, 0, chanced);
            }
            return new ChainItem(itemId(), null, ChainItem.Type.ITEM, 1, amount, null, this);
        }
    }

    public static final class GroupMeta {

        public boolean collapsed;
        /** Crafting chain mode (green bracket, calculated amounts, raw materials in the tooltip). */
        public boolean chain;
        /** NEI's "todo list" view mode: one recipe (or one plain item) per row. */
        public boolean todo;
        /** Recipes shown as one merged block in a crafting chain (NEI's collapsedRecipes). */
        public final Set<String> collapsedRecipes = new LinkedHashSet<>();
        /**
         * Crafting mode of the group's crafting tree: its tree counts the player's inventory live, and (with {@link #chain})
         * the storage tint counts its items. Only in the bookmark file, not in a shared group.
         */
        public boolean crafting;
    }

    /** Separates recipe ids in a file line (they can hold any printable character). */
    private static final String ID_SEPARATOR = "\u001f";

    private static String joinRecipes(Set<String> recipes) {
        return recipes.stream()
            .map(Bookmarks::clean)
            .collect(java.util.stream.Collectors.joining(ID_SEPARATOR));
    }

    private static void readRecipes(GroupMeta meta, String text) {
        meta.collapsedRecipes.clear();
        if (text == null || text.isEmpty()) return;
        for (String id : text.split(ID_SEPARATOR)) {
            if (!id.isEmpty()) meta.collapsedRecipes.add(id);
        }
    }

    public static final class Page {

        public final List<Entry> entries = new ArrayList<>();
        /** Lines of items that are not installed; kept so saving does not lose them. */
        public final List<Entry> ghosts = new ArrayList<>();
        public final Map<Integer, GroupMeta> metas = new HashMap<>();

        public GroupMeta meta(int groupId) {
            return metas.computeIfAbsent(groupId, k -> new GroupMeta());
        }

        public int nextGroupId() {
            int max = 0;
            for (Entry e : entries) max = Math.max(max, e.groupId);
            for (Entry e : ghosts) max = Math.max(max, e.groupId);
            for (int id : metas.keySet()) max = Math.max(max, id);
            return max + 1;
        }

        public boolean isEmpty() {
            return entries.isEmpty() && ghosts.isEmpty();
        }

        public boolean hasRecipes(int groupId) {
            for (Entry e : entries) if (e.groupId == groupId && e.isRecipe()) return true;
            return false;
        }

        /**
         * Keeps items of one group together and the items of one recipe together (results before ingredients), merges
         * the rows a merged group holds twice (#52), drops the metadata of groups that no longer exist and turns half
         * recipes (no results or no ingredients left) into plain items.
         */
        public void normalize() {
            List<Entry> out = new ArrayList<>();
            List<Entry> rest = new ArrayList<>(entries);
            while (!rest.isEmpty()) {
                Entry first = rest.remove(0);
                List<Entry> run = new ArrayList<>();
                run.add(first);
                if (first.groupId != NO_GROUP) {
                    List<Entry> same = new ArrayList<>();
                    for (Entry e : rest) if (e.groupId == first.groupId) same.add(e);
                    rest.removeAll(same);
                    run.addAll(same);
                } else {
                    while (!rest.isEmpty() && rest.get(0).groupId == NO_GROUP) run.add(rest.remove(0));
                }
                out.addAll(groupRecipes(mergeDuplicates(run)));
            }
            entries.clear();
            entries.addAll(out);
            cleanHalfRecipes();
            metas.keySet()
                .removeIf(
                    id -> id != NO_GROUP && entries.stream()
                        .noneMatch(e -> e.groupId == id)
                        && ghosts.stream()
                            .noneMatch(e -> e.groupId == id));
            Map<Integer, Set<String>> replacedByGroup = REPLACED.get(this);
            if (replacedByGroup != null) {
                replacedByGroup.keySet()
                    .removeIf(id -> entries.stream()
                        .noneMatch(e -> e.groupId == id));
            }
            // NEI: group.collapsedRecipes.removeIf(recipeId -> !recipeState.containsKey(recipeId))
            metas.forEach((id, m) -> m.collapsedRecipes.removeIf(r -> entries.stream().noneMatch(e -> e.sameRecipe(r, id))));
            // a drag moves items without saving: the chains are worked out again
            chainCache.clear();
        }

        /**
         * #52: dragging one bookmark group into another, or dropping a recipe of another group into it, can leave the
         * same recipe in one group twice. Nothing else notices, and the chain maths then counts that recipe once per
         * copy, so two copies square the raw amounts and the group summary. A copy has one row per result item, so a
         * result that shows up twice means the recipe is there twice. A copy's rows are its results, then its
         * ingredients, so a new copy starts at a result that follows an ingredient or repeats one of the copy's
         * results. The first copy stays whole, picks included (two trees can choose different hammers for "any
         * hammer"). Every copy of one recipe needs the same ingredients, so the other copies' ingredients go; their
         * results stay only when the first copy lacks that result (a tree that wanted the recipe's other output). When
         * the rows don't split into such copies (a bookmarks.txt saved with both copies interleaved), only rows that
         * repeat the kind and item of an earlier row go. The rows left run as often as the largest of the copies. Plain
         * items are left alone, two bookmarks of one item stay two rows.
         */
        private static List<Entry> mergeDuplicates(List<Entry> run) {
            Map<String, List<Entry>> byRecipe = new LinkedHashMap<>();
            for (Entry e : run) {
                if (e.isRecipe()) byRecipe.computeIfAbsent(e.recipeId, k -> new ArrayList<>()).add(e);
            }

            Set<Entry> dropped = Collections.newSetFromMap(new IdentityHashMap<>());
            for (List<Entry> rows : byRecipe.values()) {
                Map<String, Integer> results = new HashMap<>();
                int most = 0;
                long runs = 0;
                for (Entry e : rows) {
                    if (e.type == ChainItem.Type.RESULT) most = Math.max(most, results.merge(e.itemId(), 1, Integer::sum));
                    runs = Math.max(runs, e.multiplier());
                }
                if (most < 2) continue;

                List<List<Entry>> copies = new ArrayList<>();
                List<Entry> copy = null;
                for (Entry e : rows) {
                    boolean starts = copy == null || e.type == ChainItem.Type.RESULT
                        && copy.stream().anyMatch(k -> k.type == ChainItem.Type.INGREDIENT || k.itemId().equals(e.itemId()));
                    if (starts) copies.add(copy = new ArrayList<>());
                    copy.add(e);
                }
                boolean split = copies.stream().allMatch(c -> c.stream().anyMatch(k -> k.type == ChainItem.Type.RESULT)
                    && c.stream().anyMatch(k -> k.type == ChainItem.Type.INGREDIENT));

                Set<String> seen = new HashSet<>();
                if (split) {
                    for (Entry k : copies.get(0)) seen.add(k.type.toInt() + "|" + k.itemId());
                    for (List<Entry> later : copies.subList(1, copies.size())) {
                        for (Entry e : later) {
                            if (e.type == ChainItem.Type.RESULT && seen.add(e.type.toInt() + "|" + e.itemId())) continue;
                            dropped.add(e);
                        }
                    }
                } else {
                    for (Entry e : rows) {
                        if (!seen.add(e.type.toInt() + "|" + e.itemId())) dropped.add(e);
                    }
                }
                // the same merge the maths make of the multiplier a recipe is set to
                for (Entry e : rows) {
                    if (!dropped.contains(e) && e.multiplier() < runs) e.amount = plannedAmount(e.chanced, e.factor, runs);
                }
            }

            List<Entry> out = new ArrayList<>();
            for (Entry e : run) {
                if (!dropped.contains(e)) out.add(e);
            }
            return out;
        }

        private static List<Entry> groupRecipes(List<Entry> run) {
            List<Entry> out = new ArrayList<>();
            Set<String> done = new HashSet<>();
            for (Entry e : run) {
                if (!e.isRecipe()) {
                    out.add(e);
                } else if (done.add(e.recipeId)) {
                    for (Entry x : run) {
                        if (x.isRecipe() && x.recipeId.equals(e.recipeId) && x.type == ChainItem.Type.RESULT) out.add(x);
                    }
                    for (Entry x : run) {
                        if (x.isRecipe() && x.recipeId.equals(e.recipeId) && x.type == ChainItem.Type.INGREDIENT) out.add(x);
                    }
                }
            }
            return out;
        }

        private void cleanHalfRecipes() {
            Map<String, boolean[]> seen = new HashMap<>();
            for (Entry e : entries) {
                if (e.isRecipe()) {
                    boolean[] f = seen.computeIfAbsent(e.groupId + "|" + e.recipeId, k -> new boolean[2]);
                    f[e.type == ChainItem.Type.RESULT ? 0 : 1] = true;
                }
            }
            for (Entry e : ghosts) {
                if (e.isRecipe()) {
                    boolean[] f = seen.get(e.groupId + "|" + e.recipeId);
                    if (f != null) f[e.type == ChainItem.Type.RESULT ? 0 : 1] = true;
                }
            }
            for (Entry e : entries) {
                if (e.isRecipe()) {
                    boolean[] f = seen.get(e.groupId + "|" + e.recipeId);
                    if (!f[0] || !f[1]) {
                        e.type = ChainItem.Type.ITEM;
                        e.recipeId = null;
                        e.factor = 1;
                        e.options = List.of();
                        e.picked = false;
                        e.chanced = false;
                    }
                }
            }
        }
    }

    public static final List<Page> pages = new ArrayList<>();
    public static int activePage;
    private static boolean loaded;
    /** The loaded file had lines (or bytes) that did not read: copy it aside before the first save writes over it. */
    private static boolean keepAside;
    /** Set once a load has logged a bookmark components column that does not read (one warning per load). */
    private static boolean badTagWarned;
    /** Set once a save has logged a components column it could not write (one warning per save). */
    private static boolean badWriteWarned;
    private static final Map<Page, Map<Integer, ChainDetails>> chainCache = new IdentityHashMap<>();

    private Bookmarks() {}

    private static Path loadedFile;

    private static Path file() {
        String key = AddonConfig.BM_WORLD_SPECIFIC.get() ? McCompat.worldKey() : null;
        // asked several times a frame: the path is only built again when the world key changes
        Path last = lastFile;
        if (last != null && java.util.Objects.equals(key, lastFileKey)) return last;
        String name = key == null ? "bookmarks.txt" : "bookmarks-" + key.replaceAll("[^A-Za-z0-9._-]", "_") + ".txt";
        Path file = Platform.get().configDir()
            .resolve("neiaddon")
            .resolve(name);
        lastFileKey = key;
        lastFile = file;
        return file;
    }

    private static String lastFileKey;
    private static Path lastFile;

    private static String clean(String s) {
        return s.replace('\t', ' ')
            .replace('\n', ' ')
            .replace('\r', ' ');
    }

    public static void ensureLoaded() {
        Path file = file();
        if (loaded && file.equals(loadedFile)) return;
        flushSoon(); // a pending change belongs to the list loaded so far
        if (loaded) {
            // another world (or the setting changed): start from that list
            pages.clear();
            REPLACED.clear();
            activePage = 0;
            chainCache.clear();
        }
        loaded = true;
        loadedFile = file;
        badTagWarned = false;
        keepAside = false;
        if (Files.exists(file)) {
            List<String> lines;
            try {
                lines = SafeFiles.readLines(file);
            } catch (IOException | RuntimeException e) {
                NeiAddon.LOGGER.warn("Could not read bookmarks; {} is not saved over until it is copied aside", file, e);
                lines = List.of();
                keepAside = true;
            }
            Page current = null;
            int legacyGroup = 0;
            int currentGroup = NO_GROUP;
            int skipped = 0;
            for (int n = 0; n < lines.size(); n++) {
                String line = lines.get(n);
                try {
                    if (SafeFiles.damaged(line)) throw new IllegalArgumentException("bytes that are not UTF-8");
                    String[] p = line.split("\t", -1);
                    if (p.length >= 1 && p[0].equals("page")) {
                        current = new Page();
                        pages.add(current);
                        currentGroup = NO_GROUP;
                    } else if (p.length >= 4 && p[0].equals("meta") && current != null) {
                        GroupMeta m = current.meta(Integer.parseInt(p[1].trim()));
                        m.collapsed = Boolean.parseBoolean(p[2]);
                        m.chain = Boolean.parseBoolean(p[3]);
                        if (p.length >= 5) m.todo = Boolean.parseBoolean(p[4]);
                        if (p.length >= 6) readRecipes(m, p[5]);
                        if (p.length >= 7) m.crafting = Boolean.parseBoolean(p[6]);
                    } else if (p.length >= 4 && p[0].equals("item") && current != null) {
                        readItem(current, p, Integer.parseInt(p[3].trim()));
                    } else if (p.length >= 3 && p[0].equals("group")) {
                        // version 1 file: one group per "group" line
                        if (current == null) {
                            current = new Page();
                            pages.add(current);
                        }
                        currentGroup = ++legacyGroup;
                        current.meta(currentGroup).collapsed = Boolean.parseBoolean(p[2]);
                    } else if (p.length >= 3 && p[0].equals("item") && current != null) {
                        readItem(current, p, currentGroup);
                    }
                } catch (RuntimeException e) {
                    // one bad line costs that line only; the file is copied aside before the next save drops it
                    if (skipped++ == 0) NeiAddon.LOGGER.warn("Skipped bookmark line {} of {}: {}", n + 1, file, e.toString());
                    keepAside = true;
                }
            }
            if (skipped > 1) NeiAddon.LOGGER.warn("Skipped {} bookmark lines of {} in all", skipped, file);
        }
        if (pages.isEmpty()) pages.add(new Page());
        for (Page p : pages) p.normalize();
        activePage = Math.max(0, Math.min(activePage, pages.size() - 1));
    }

    /**
     * {@code item id amount group [type recipeId factor options [j] [p] [c=components] [c]]}; unknown items become
     * ghosts. Columns 8 and 9 are "j" for an item from JEI's button and "p" for a picked tag slot (#39); "c=" is the
     * item's data components; a bare "c" marks a result that drops only with a chance below 100%. The columns after the
     * options are found by their text, so their order does not matter; versions that do not know a column ignore it.
     */
    private static void readItem(Page page, String[] p, int gid) {
        long amount = parseAmount(p[2]);
        ChainItem.Type type = ChainItem.Type.ITEM;
        String recipeId = null;
        long factor = 1;
        List<String> options = List.of();
        if (p.length >= 7) {
            type = ChainItem.Type.fromInt((int) parseLong(p[4], 0));
            recipeId = p[5].isEmpty() || p[5].equals("-") ? null : p[5];
            factor = Math.max(1, parseLong(p[6], 1));
            if (p.length >= 8 && !p[7].isEmpty()) options = Arrays.asList(p[7].split(","));
        }
        // columns after the options (versions before 1.3.0 write none, and ignore them): "j" for an item from JEI's button,
        // "p" for a picked tag slot, "c=" for the components of an item
        boolean jeiRecipe = false;
        boolean picked = false;
        boolean chanced = false;
        String tagText = null;
        for (int i = 8; i < p.length; i++) {
            if (p[i].equals("j")) jeiRecipe = true;
            else if (p[i].equals("p")) picked = true;
            else if (p[i].equals("c")) chanced = true;
            else if (p[i].startsWith("c=")) tagText = p[i].substring(2);
        }
        if (recipeId == null) {
            type = ChainItem.Type.ITEM;
            factor = 1;
            options = List.of();
        }
        Entry entry;
        ItemStack parsed = FluidStacks.stackOf(p[1]);
        String rawText = null;
        if (tagText != null && type == ChainItem.Type.ITEM && !parsed.isEmpty() && !FluidStacks.isNonItemId(p[1])) {
            // applied after the id is resolved; a file without the column keeps the stack the id gave
            DataComponentPatch patch = readComponents(tagText);
            if (patch != null) parsed.applyComponents(patch);
            else rawText = tagText;
        } else if (tagText != null && type == ChainItem.Type.ITEM && !FluidStacks.isNonItemId(p[1])) {
            // an uninstalled item (a ghost): its column stays as it is and is written back on save
            rawText = tagText;
        }
        if (Bees.isBeeId(p[1])) {
            // a bee of Productive Bees (see Bees): an entry of its own, not a ghost, whatever the file says
            // its amount, type or options are; only a remembered recipe applies
            entry = Entry.bee(p[1], gid);
            page.entries.add(entry);
        } else if (!parsed.isEmpty()) {
            entry = new Entry(new Calculator.StackKey(parsed), amount, gid);
            page.entries.add(entry);
        } else {
            entry = Entry.ghost(p[1], amount, gid);
            page.ghosts.add(entry);
        }
        entry.recipeId = recipeId;
        if (!entry.isBee()) {
            entry.type = type;
            entry.factor = factor;
            entry.options = options;
            entry.jeiRecipe = jeiRecipe && recipeId != null && type == ChainItem.Type.ITEM;
            entry.picked = picked && recipeId != null && type == ChainItem.Type.INGREDIENT;
            entry.chanced = chanced && recipeId != null && type == ChainItem.Type.RESULT;
            entry.rawComponents = rawText;
        }
    }

    private static long parseAmount(String s) {
        return Math.max(0, parseLong(s, 1));
    }

    private static long parseLong(String s, long fallback) {
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** The registry access of the client's level or connection; null before a world is joined. */
    private static RegistryAccess registries() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) return mc.level.registryAccess();
        return mc.getConnection() != null ? mc.getConnection().registryAccess() : null;
    }

    /**
     * The component patch of a "c=" column (URL-safe Base64 of the SNBT of a {@code DataComponentPatch}); null when no
     * registry access is there yet or the text does not read. Logged once per load; the caller keeps the raw text.
     */
    private static DataComponentPatch readComponents(String text) {
        try {
            RegistryAccess access = registries();
            if (access == null) throw new IllegalStateException("no registry access yet");
            String snbt = new String(Base64.getUrlDecoder().decode(text), StandardCharsets.UTF_8);
            Tag tag = TagParser.create(NbtOps.INSTANCE).parseFully(snbt);
            return DataComponentPatch.CODEC.parse(access.createSerializationContext(NbtOps.INSTANCE), tag).getOrThrow();
        } catch (CommandSyntaxException | RuntimeException e) {
            if (!badTagWarned) {
                badTagWarned = true;
                NeiAddon.LOGGER.warn("Could not read the components of a bookmark; it is shown as the plain item and kept in the file", e);
            }
            return null;
        }
    }

    /** The "c=" column of an item's components (URL-safe Base64 of their SNBT, no padding); null for a stack without any. */
    private static String componentColumn(Entry e) {
        if (e.type != ChainItem.Type.ITEM || FluidStacks.isNonItemId(e.itemId())) return null;
        // ghosts and components that did not decode write their text back as it was read
        if (e.rawComponents != null) return "c=" + e.rawComponents;
        if (e.key == null || e.key.patch == null || e.key.patch.isEmpty()) return null;
        try {
            RegistryAccess access = registries();
            if (access == null) {
                if (e.rawComponents == null) warnWrite("no registry access (no world joined)", null);
                return e.rawComponents == null ? null : "c=" + e.rawComponents;
            }
            Tag tag = DataComponentPatch.CODEC.encodeStart(access.createSerializationContext(NbtOps.INSTANCE), e.key.patch).getOrThrow();
            return "c=" + Base64.getUrlEncoder().withoutPadding().encodeToString(tag.toString().getBytes(StandardCharsets.UTF_8));
        } catch (RuntimeException ex) {
            warnWrite("the codec failed", ex);
            return e.rawComponents == null ? null : "c=" + e.rawComponents;
        }
    }

    /** One warning per save for a "c=" column that cannot be written; that item is saved without it. */
    private static void warnWrite(String why, RuntimeException ex) {
        if (badWriteWarned) return;
        badWriteWarned = true;
        NeiAddon.LOGGER.warn("Could not write the components of a bookmark ({}); it is saved as the plain item", why, ex);
    }

    /**
     * {@link #save} at the end of this client tick: for changes that come many at a time (a wheel flick changes an
     * amount once per notch), so the file is written once instead of once per notch. The chain maths sees the change at
     * once; {@link #flushSoon} (every client tick, before another world's list is loaded, and from {@link #save})
     * writes it.
     */
    public static void saveSoon() {
        chainCache.clear();
        savePending = true;
    }

    /** Writes a {@link #saveSoon} change, if there is one. */
    public static void flushSoon() {
        if (savePending) save();
    }

    private static boolean savePending;

    public static void save() {
        savePending = false;
        chainCache.clear();
        badWriteWarned = false;
        Path file = loadedFile != null ? loadedFile : file();
        List<String> lines = new ArrayList<>();
        for (Page page : pages) {
            if (page.isEmpty()) continue;
            lines.add("page");
            page.metas.forEach((id, m) -> lines.add("meta\t" + id + "\t" + m.collapsed + "\t" + m.chain + "\t" + m.todo + "\t" + joinRecipes(m.collapsedRecipes) + "\t" + m.crafting));
            for (Entry e : page.entries) lines.add(line(e));
            for (Entry e : page.ghosts) lines.add(line(e));
        }
        if (keepAside && file.equals(loadedFile)) {
            if (!SafeFiles.keepAside(file)) {
                NeiAddon.LOGGER.warn("Bookmarks not saved: {} did not read cleanly and could not be copied aside", file);
                return;
            }
            keepAside = false;
        }
        try {
            SafeFiles.writeLines(file, lines);
        } catch (IOException | RuntimeException ex) {
            NeiAddon.LOGGER.warn("Could not save bookmarks", ex);
        }
    }

    private static String line(Entry e) {
        return line(e, e.groupId);
    }

    private static String line(Entry e, int groupId) {
        // "j" (column 8) and "p" (column 9) are written only when set, so a line without them is the same as before;
        // a line with the "c=" column writes both (empty when unset) so the column stays in place
        // "c" (a chanced result) is written last and only when set, so an older version reads the line as before
        String tag = componentColumn(e);
        return "item\t" + clean(e.itemId()) + "\t" + e.amount + "\t" + groupId + "\t" + e.type.toInt() + "\t"
            + (e.recipeId == null ? "-" : clean(e.recipeId)) + "\t" + e.factor + "\t" + String.join(",", e.options)
            + (e.jeiRecipe || e.picked || tag != null ? "\t" + (e.jeiRecipe ? "j" : "") : "")
            + (e.picked || tag != null ? "\t" + (e.picked ? "p" : "") : "")
            + (tag != null ? "\t" + tag : "")
            + (e.chanced && e.type == ChainItem.Type.RESULT ? "\tc" : "");
    }

    public static Page page() {
        ensureLoaded();
        // the list can end up empty (cleared from outside); keep one page so the panel always has one to draw
        if (pages.isEmpty()) pages.add(new Page());
        activePage = Math.max(0, Math.min(activePage, pages.size() - 1));
        return pages.get(activePage);
    }

    /** Adds an item to the active page. An item already on the page just gets its amount increased. */
    public static void add(ItemStack stack, long amount) {
        add(stack, amount, NO_GROUP);
    }

    /** Adds an item to a group of the active page (NO_GROUP = ungrouped, appended at the end). */
    public static void add(ItemStack stack, long amount, int groupId) {
        add(stack, amount, groupId, null);
    }

    /**
     * Like {@link #add(ItemStack, long, int)}, and a plain item can remember the recipe it was bookmarked from
     * ({@code recipeId}, NEI bookmarkItemsWithRecipe): its tooltip then shows that recipe. It is not part of a recipe
     * (no chain), so it keeps type ITEM; an item that is already there keeps the recipe it has, or gets this one.
     */
    public static void add(ItemStack stack, long amount, int groupId, String recipeId) {
        add(stack, amount, groupId, recipeId, false);
    }

    /** {@link #add(ItemStack, long, int, String)}; {@code jeiRecipe}: it came from JEI's recipe bookmark button. */
    public static void add(ItemStack stack, long amount, int groupId, String recipeId, boolean jeiRecipe) {
        if (stack.isEmpty()) return;
        Page page = page();
        Calculator.StackKey key = new Calculator.StackKey(stack);
        for (Entry e : page.entries) {
            if (e.isPlain() && !e.isBee() && e.key.equals(key) && sameRecipeOrNone(e.recipeId, recipeId)) {
                e.amount += amount;
                if (e.recipeId == null) e.recipeId = recipeId;
                if (jeiRecipe && recipeId != null && recipeId.equals(e.recipeId)) e.jeiRecipe = true;
                save();
                return;
            }
        }
        Entry added = new Entry(key, amount, groupId);
        added.recipeId = recipeId;
        added.jeiRecipe = jeiRecipe && recipeId != null;
        page.entries.add(insertIndex(page, groupId), added);
        save();
    }

    /** Adds the output item as a recipe bookmark like JEI's own (see {@link #add}), or removes that bookmark if it is there. */
    public static void toggleJeiRecipe(ItemStack stack, String recipeId) {
        if (stack.isEmpty() || recipeId == null) return;
        Page page = page();
        Calculator.StackKey key = new Calculator.StackKey(stack);
        for (Entry e : page.entries) {
            if (e.isPlain() && !e.isBee() && e.key.equals(key) && recipeId.equals(e.recipeId) && e.jeiRecipe) {
                remove(page, e);
                return;
            }
        }
        Entry added = new Entry(key, 1, NO_GROUP);
        added.recipeId = recipeId;
        added.jeiRecipe = true;
        page.entries.add(insertIndex(page, NO_GROUP), added);
        save();
    }

    /** The same item bookmarked from two different recipes is two bookmarks; a bookmark without a recipe matches any. */
    private static boolean sameRecipeOrNone(String a, String b) {
        return a == null || b == null || a.equals(b);
    }

    private static int insertIndex(Page page, int groupId) {
        int at = page.entries.size();
        if (groupId != NO_GROUP) {
            for (int i = 0; i < page.entries.size(); i++) {
                if (page.entries.get(i).groupId == groupId) at = i + 1;
            }
        }
        return at;
    }

    public static void remove(Page page, Entry entry) {
        page.entries.remove(entry);
        page.normalize();
        save();
    }

    // ---------------------------------------------------------------- pages (NEI "namespaces")

    /**
     * Like NEI's {@code BookmarkStorage.getNamespaceSize}: there is always one empty page after the last used one, so
     * there is no "new page" button; the trailing empty page disappears again when it is no longer needed.
     */
    public static int pageCount() {
        ensureLoaded();
        if (pages.isEmpty()) pages.add(new Page());
        Page last = pages.get(pages.size() - 1);
        if (!last.isEmpty()) {
            pages.add(new Page());
        } else if (activePage == pages.size() - 2 && page().isEmpty()) {
            pages.remove(pages.size() - 1);
        }
        return pages.size();
    }

    private static boolean removeEmptyPages() {
        // never remove the last page left
        if (pages.size() <= 1) return false;
        if (activePage != pages.size() - 1 && page().isEmpty()) {
            pages.remove(activePage);
            activePage = Math.min(activePage, pages.size() - 1);
            return true;
        }
        return false;
    }

    public static void nextPage() {
        ensureLoaded();
        if (removeEmptyPages()) return;
        activePage = activePage == pageCount() - 1 ? 0 : activePage + 1;
    }

    public static void prevPage() {
        pageCount();
        removeEmptyPages();
        activePage = activePage == 0 ? pageCount() - 1 : activePage - 1;
    }

    // ---------------------------------------------------------------- NEI "A" key and group helpers

    /** NEI's bookmark.add key: removes the item if it is already bookmarked, otherwise adds it. */
    public static void toggle(ItemStack stack, long amount) {
        toggle(stack, amount, null);
    }

    /** {@link #toggle(ItemStack, long)}; an item that gets added remembers {@code recipeId} (may be null). */
    public static void toggle(ItemStack stack, long amount, String recipeId) {
        if (stack.isEmpty()) return;
        Page page = page();
        Calculator.StackKey key = new Calculator.StackKey(stack);
        for (Entry e : page.entries) {
            if (e.isPlain() && !e.isBee() && e.key.equals(key) && sameRecipeOrNone(e.recipeId, recipeId)) {
                remove(page, e);
                return;
            }
        }
        add(stack, amount, NO_GROUP, recipeId);
    }

    /**
     * The bookmark key over a bee of Productive Bees (see {@link Bees}): adds it as an entry of its own, or takes it out
     * again. Like {@link #toggle(ItemStack, long, String)} except that a bee is known by its id and is always one of it:
     * the amount keys, the chain maths and everything else that needs an item do not apply to it.
     */
    public static void toggleBee(String beeId, String recipeId) {
        if (beeId == null) return;
        Page page = page();
        for (Entry e : page.entries) {
            if (e.isBee() && e.isPlain() && e.itemId().equals(beeId) && sameRecipeOrNone(e.recipeId, recipeId)) {
                remove(page, e);
                return;
            }
        }
        Entry added = Entry.bee(beeId, NO_GROUP);
        added.recipeId = recipeId;
        page.entries.add(insertIndex(page, NO_GROUP), added);
        save();
    }

    /** Is this item bookmarked as a plain item on the active page? */
    public static boolean isBookmarked(ItemStack stack) {
        if (stack.isEmpty()) return false;
        Calculator.StackKey key = new Calculator.StackKey(stack);
        for (Entry e : page().entries) {
            if (e.isPlain() && !e.isBee() && e.key.equals(key)) return true;
        }
        return false;
    }

    public static void removeGroup(Page page, int groupId) {
        page.entries.removeIf(e -> e.groupId == groupId);
        page.ghosts.removeIf(e -> e.groupId == groupId);
        page.metas.remove(groupId);
        page.normalize();
        save();
    }

    // ---------------------------------------------------------------- recipes

    public static boolean existsRecipe(Page page, String recipeId, int groupId) {
        for (Entry e : page.entries) if (e.sameRecipe(recipeId, groupId)) return true;
        return false;
    }

    /**
     * NEI's {@code BookmarkGrid.addRecipe}: appends the results, then the ingredients of the recipe to the group, each
     * item with {@code amount = factor * multiplier}. Does nothing (returns false) if the recipe is already there.
     */
    public static boolean addRecipe(Page page, RecipeData recipe, long multiplier, int groupId) {
        if (recipe.isEmpty() || existsRecipe(page, recipe.recipeId, groupId)) return false;
        int at = insertIndex(page, groupId);
        for (RecipeData.Part part : recipe.results) {
            page.entries.add(at++, recipeEntry(part, recipe.recipeId, ChainItem.Type.RESULT, multiplier, groupId));
        }
        for (RecipeData.Part part : recipe.ingredients) {
            page.entries.add(at++, recipeEntry(part, recipe.recipeId, ChainItem.Type.INGREDIENT, multiplier, groupId));
        }
        return true;
    }

    private static Entry recipeEntry(RecipeData.Part part, String recipeId, ChainItem.Type type, long multiplier,
        int groupId) {
        boolean chanced = type == ChainItem.Type.RESULT && part.chanced;
        Entry e = new Entry(new Calculator.StackKey(part.stack), plannedAmount(chanced, part.factor, multiplier), groupId);
        e.type = type;
        e.recipeId = recipeId;
        e.factor = part.factor;
        e.options = type == ChainItem.Type.INGREDIENT ? List.copyOf(part.options) : List.of();
        // a tag slot whose item the tree took as the player's pick (#39), not from a favorite
        e.picked = type == ChainItem.Type.INGREDIENT && part.picked;
        e.chanced = type == ChainItem.Type.RESULT && part.chanced;
        return e;
    }

    /**
     * NEI's {@code BookmarkPanel.addGroup}: saves recipes (a recipe tree, top recipe first) as one new group of the
     * active page, in todo-list view with the crafting chain on. Returns the group id, or 0 if nothing was added.
     */
    public static int addGroup(List<RecipeData> recipes, boolean todo, boolean chain) {
        Page page = page();
        int gid = page.nextGroupId();
        int before = page.entries.size();
        Set<String> unique = new HashSet<>();
        for (RecipeData r : recipes) {
            if (unique.add(r.recipeId)) addRecipe(page, r, 1, gid);
        }
        if (page.entries.size() == before) return NO_GROUP;
        GroupMeta m = page.meta(gid);
        m.todo = todo;
        m.chain = chain;
        page.normalize();
        save();
        return gid;
    }

    /**
     * The crafting-chain group of the page whose top recipe (its first recipe row) is {@code recipeId}: the first such group
     * in page order, or NO_GROUP when there is none.
     */
    public static int treeGroupOf(Page page, String recipeId) {
        Set<Integer> looked = new HashSet<>();
        for (Entry e : page.entries) {
            // only the first recipe row of each group counts, so the first entry of the group that is a recipe
            if (!e.isRecipe() || e.groupId == NO_GROUP || !looked.add(e.groupId)) continue;
            GroupMeta m = page.metas.get(e.groupId);
            if (m != null && m.chain && Favorites.sameRecipe(recipeId, e.recipeId)) return e.groupId;
        }
        return NO_GROUP;
    }

    /**
     * Replaces the recipes of a crafting-chain group with a new recipe tree (top recipe first), written as {@link #addGroup}
     * writes them, but into the same group and place: the group keeps its view flags and its plain items, the top recipe
     * keeps its run count (the other recipes run once), and collapsed recipes that are no longer in the group are dropped.
     *
     * @return the group id, or NO_GROUP (nothing changed) when the tree has no recipe
     */
    public static int replaceGroup(Page page, int groupId, List<RecipeData> recipes) {
        String top = null;
        for (Entry e : page.entries) {
            if (e.groupId == groupId && e.isRecipe()) {
                top = e.recipeId;
                break;
            }
        }
        long topRuns = top == null ? 1 : recipeMultiplier(page, top, groupId);
        List<Entry> fresh = new ArrayList<>();
        Set<String> unique = new HashSet<>();
        for (RecipeData r : recipes) {
            if (r.isEmpty() || !unique.add(r.recipeId)) continue;
            long runs = Favorites.sameRecipe(r.recipeId, top) ? topRuns : 1;
            for (RecipeData.Part part : r.results) {
                fresh.add(recipeEntry(part, r.recipeId, ChainItem.Type.RESULT, runs, groupId));
            }
            for (RecipeData.Part part : r.ingredients) {
                fresh.add(recipeEntry(part, r.recipeId, ChainItem.Type.INGREDIENT, runs, groupId));
            }
        }
        if (fresh.isEmpty()) return NO_GROUP;
        forgetReplaced(page, groupId);
        // the rows are rebuilt, so a picked tag slot keeps its pick over the rebuild (#39)
        Set<String> picks = new HashSet<>();
        for (Entry e : page.entries) {
            if (e.groupId == groupId && e.picked) picks.add(e.recipeId + ID_SEPARATOR + e.itemId());
        }
        for (Entry e : fresh) {
            if (e.type == ChainItem.Type.INGREDIENT && picks.contains(e.recipeId + ID_SEPARATOR + e.itemId())) e.picked = true;
        }
        // the place of the group: where its first item is now (the recipes go back to that index)
        int at = page.entries.size();
        for (int i = 0; i < page.entries.size(); i++) {
            if (page.entries.get(i).groupId == groupId) {
                at = i;
                break;
            }
        }
        // only the installed recipe rows go; ghost lines (rows of uninstalled mods) stay as they are
        page.entries.removeIf(e -> e.groupId == groupId && e.isRecipe());
        page.entries.addAll(at, fresh);
        // normalize() also drops the collapsed recipes that are no longer in the group
        page.normalize();
        save();
        return groupId;
    }

    public static boolean removeRecipe(Page page, String recipeId, int groupId) {
        boolean removed = page.entries.removeIf(e -> e.sameRecipe(recipeId, groupId));
        removed |= page.ghosts.removeIf(e -> e.sameRecipe(recipeId, groupId));
        if (removed) {
            page.normalize();
            save();
        }
        return removed;
    }

    /**
     * Removes one bookmarked item. A recipe's only result removes the whole recipe, and so does {@code wholeRecipe}
     * (Shift) for any item of a recipe, like NEI's {@code BookmarkGrid.removeRecipe}.
     */
    public static void removeEntry(Page page, Entry entry, boolean wholeRecipe) {
        if (entry.isRecipe()) {
            if (!wholeRecipe && entry.type == ChainItem.Type.RESULT) {
                wholeRecipe = page.entries.stream()
                    .noneMatch(m -> m != entry && m.type == ChainItem.Type.RESULT && m.sameRecipe(entry.recipeId, entry.groupId));
            }
            if (wholeRecipe) {
                removeRecipe(page, entry.recipeId, entry.groupId);
                return;
            }
        }
        remove(page, entry);
    }

    /**
     * NEI's {@code BookmarkPanel.removeSlot} for a recipe item in a crafting-chain group: the recipes a collapsed
     * recipe swallows go together. Returns the recipes to remove, or empty when the item is not in a collapsed recipe.
     */
    public static Set<String> collapsedFamily(Page page, int groupId, String recipeId) {
        ChainDetails d = chain(page, groupId);
        if (d == null || recipeId == null) return Set.of();
        Set<String> recipes = d.recipeRelations.getOrDefault(recipeId, Set.of());
        if (recipes.isEmpty()) {
            for (Map.Entry<String, Set<String>> r : d.recipeRelations.entrySet()) {
                if (r.getValue().contains(recipeId)) {
                    recipes = r.getValue();
                    break;
                }
            }
        }
        return recipes;
    }

    /**
     * NEI's {@code BookmarkGrid.toggleCollapsedRecipe}: Alt + click on a recipe item of a crafting chain. A recipe that
     * a collapsed recipe swallows toggles that collapsed recipe. A recipe in the middle of the chain runs 0 times when
     * collapsed (its parent asks for it) and once again when expanded.
     */
    public static void toggleCollapsedRecipe(Page page, int groupId, String recipeId) {
        ChainDetails d = chain(page, groupId);
        if (d == null) return;
        String target = recipeId;
        for (Map.Entry<String, Set<String>> r : d.recipeRelations.entrySet()) {
            if (r.getValue().contains(recipeId)) {
                target = r.getKey();
                break;
            }
        }
        GroupMeta m = page.meta(groupId);
        boolean nowCollapsed = m.collapsedRecipes.add(target);
        if (!nowCollapsed) m.collapsedRecipes.remove(target);
        if (d.recipeInMiddle.contains(target)) {
            for (Entry e : page.entries) {
                if (e.sameRecipe(target, groupId)) {
                    if (nowCollapsed && e.multiplier() == 1) e.amount = 0;
                    else if (!nowCollapsed && e.multiplier() == 0 && !e.chanced) e.amount = e.factor;
                }
            }
        }
        save();
    }

    /**
     * NEI's {@code BookmarkPanel.removeSlot}: the Remove key over a slot. {@code slotRecipe} is the recipe the slot
     * stands for (null for a plain item). In a collapsed crafting chain only Shift removes (the whole group); a slot of
     * a collapsed recipe removes the recipes it swallows with it, and only with Shift.
     */
    public static void removeSlot(Page page, Entry entry, String slotRecipe, boolean removeFull) {
        GroupMeta m = page.metas.get(entry.groupId);
        if (m != null && m.chain && m.collapsed && page.hasRecipes(entry.groupId)) {
            if (removeFull) removeGroup(page, entry.groupId);
            return;
        }
        if (slotRecipe != null) {
            Set<String> family = collapsedFamily(page, entry.groupId, slotRecipe);
            if (!family.isEmpty()) {
                if (!removeFull) return;
                for (String r : new ArrayList<>(family)) removeRecipe(page, r, entry.groupId);
                return;
            }
        }
        removeEntry(page, entry, removeFull);
    }

    /** How often the recipe is set to run: the largest multiplier of its results. */
    public static long recipeMultiplier(Page page, String recipeId, int groupId) {
        long best = 0;
        for (Entry e : page.entries) {
            if (e.sameRecipe(recipeId, groupId) && e.type == ChainItem.Type.RESULT) best = Math.max(best, e.multiplier());
        }
        return best;
    }

    public static void setRecipeMultiplier(Page page, String recipeId, int groupId, long multiplier) {
        for (Entry e : page.entries) {
            if (e.sameRecipe(recipeId, groupId)) e.amount = plannedAmount(e.chanced, e.factor, multiplier);
        }
    }

    // ---------------------------------------------------------------- crafting chain

    private static ChainDetails computeChain(Page page, int groupId) {
        List<ChainItem> items = new ArrayList<>();
        boolean recipes = false;
        for (Entry e : page.entries) {
            if (e.groupId == groupId) {
                // a bee (see Bees) has no item behind it: it takes no part in the chain maths, the panel only shows it
                if (e.isBee()) continue;
                items.add(e.toChain());
                recipes |= e.isRecipe();
            }
        }
        GroupMeta meta = page.metas.get(groupId);
        return recipes ? ChainDetails.of(items, meta != null ? meta.collapsedRecipes : Set.of()) : null;
    }

    // ---------------------------------------------------------------- sharing (Ctrl+L chat links)

    /**
     * What a chat link carries (NEI's BookmarkPayload), in the bookmark file's own line format:
     * {@code share<TAB>kind<TAB>collapsed<TAB>chain<TAB>todo}, an optional {@code target<TAB>itemId} (the item the chat
     * link shows), then one {@code item} line per entry. Kind is {@code item}, {@code recipe} or {@code group}.
     */
    private static String sharePayload(String kind, GroupMeta meta, String targetId, List<Entry> entries) {
        List<String> lines = new ArrayList<>();
        lines.add(
            "share\t" + kind + "\t" + (meta != null && meta.collapsed) + "\t" + (meta != null && meta.chain) + "\t"
                + (meta != null && meta.todo) + "\t" + (meta != null ? joinRecipes(meta.collapsedRecipes) : ""));
        if (targetId != null) lines.add("target\t" + clean(targetId));
        for (Entry e : entries) lines.add(line(e, NO_GROUP));
        return String.join("\n", lines);
    }

    /** NEI BookmarkPayload.of(groupId): every item of the group, with how the group is shown. */
    public static String shareGroup(Page page, int groupId) {
        List<Entry> entries = new ArrayList<>();
        for (Entry e : page.entries) if (e.groupId == groupId) entries.add(e);
        for (Entry e : page.ghosts) if (e.groupId == groupId) entries.add(e);
        return entries.isEmpty() ? null : sharePayload("group", page.metas.get(groupId), null, entries);
    }

    /** NEI BookmarkPayload.of(BookmarkItem) for a recipe item: every item of that recipe in its group. */
    public static String shareRecipe(Page page, Entry entry) {
        if (!entry.isRecipe()) return null;
        List<Entry> entries = new ArrayList<>();
        for (Entry e : page.entries) if (e.sameRecipe(entry.recipeId, entry.groupId)) entries.add(e);
        return sharePayload("recipe", null, entry.itemId(), entries);
    }

    /** NEI BookmarkPayload.of(Recipe): a recipe that is not bookmarked (hovered in the recipe screen, or a favorite). */
    public static String shareRecipe(RecipeData recipe, String targetId) {
        Page scratch = new Page();
        if (!addRecipe(scratch, recipe, 1, NO_GROUP)) return null;
        return sharePayload("recipe", null, targetId, scratch.entries);
    }

    /** NEI BookmarkPayload.of(stack, recipeId) without the recipe: one plain item. */
    public static String shareItem(ItemStack stack, long amount) {
        if (stack.isEmpty()) return null;
        Entry e = new Entry(new Calculator.StackKey(stack), Math.max(1, amount), NO_GROUP);
        return sharePayload("item", null, RecipeData.idOf(stack), List.of(e));
    }

    /**
     * NEI's /nei_bookmark: adds what a chat link carries to the active page. A group becomes a new group (shown the
     * way the sender had it), a recipe goes to the default group unless it is already there, an item is added to the
     * default group (amount added to an existing plain item). Returns false for a payload it cannot read.
     */
    public static boolean importShared(String payload) {
        String[] lines = payload.split("\n");
        String[] head = lines[0].split("\t", -1);
        if (head.length < 5 || !head[0].equals("share")) return false;
        String kind = head[1];
        if (!kind.equals("item") && !kind.equals("recipe") && !kind.equals("group")) return false;
        Page page = page();
        int gid = NO_GROUP;
        if (kind.equals("group")) {
            gid = page.nextGroupId();
            GroupMeta m = page.meta(gid);
            m.collapsed = Boolean.parseBoolean(head[2]);
            m.chain = Boolean.parseBoolean(head[3]);
            m.todo = Boolean.parseBoolean(head[4]);
            if (head.length >= 6) readRecipes(m, head[5]);
        }
        boolean added = false;
        Set<String> alreadyThere = new HashSet<>();
        if (kind.equals("recipe")) {
            for (int i = 1; i < lines.length; i++) {
                String[] p = lines[i].split("\t", -1);
                if (p.length >= 7 && !p[5].equals("-") && existsRecipe(page, p[5], gid)) alreadyThere.add(p[5]);
            }
        }
        for (int i = 1; i < lines.length; i++) {
            String[] p = lines[i].split("\t", -1);
            if (p.length < 4 || !p[0].equals("item")) continue;
            boolean recipeItem = p.length >= 7 && !p[5].isEmpty() && !p[5].equals("-");
            if (recipeItem && alreadyThere.contains(p[5])) continue;
            if (!recipeItem && !kind.equals("group")) {
                ItemStack parsed = FluidStacks.stackOf(p[1]);
                if (!parsed.isEmpty()) {
                    add(parsed, Math.max(1, parseLong(p[2], 1)), NO_GROUP);
                    added = true;
                    continue;
                }
            }
            readItem(page, p, gid);
            added = true;
        }
        if (added) {
            page.normalize();
            save();
        }
        // a valid link whose recipe is already bookmarked still counts as handled
        return true;
    }

    /** Whether the wheel can switch this entry's item: an ingredient of a bookmarked recipe that accepts several items. */
    public static boolean hasOptions(Entry entry) {
        return entry.key != null && entry.isRecipe() && entry.type == ChainItem.Type.INGREDIENT && entry.options.size() > 1;
    }

    /**
     * NEI's Shift + wheel over an ingredient with several permutations (tag slot): the next accepted item
     * ({@code items.get((size - shift + index) % size)}, wheel up = the one before). The recipe is the same, the item
     * and so the chain maths change.
     */
    public static boolean cycleOption(Entry entry, int wheel) {
        String id = nextOption(entry, wheel);
        if (id == null) return false;
        ItemStack chosen = FluidStacks.stackOf(id);
        if (chosen.isEmpty()) return false;
        entry.key = new Calculator.StackKey(chosen);
        entry.rawComponents = null;
        // a wheel step is a pick too, as the chooser's click is (#39)
        entry.picked = true;
        save();
        return true;
    }

    /** The accepted item one wheel step away from the entry's item, or null when the entry has no options. */
    private static String nextOption(Entry entry, int wheel) {
        if (!hasOptions(entry)) return null;
        int size = entry.options.size();
        int at = Math.max(0, entry.options.indexOf(entry.itemId()));
        return entry.options.get((((at - wheel) % size) + size) % size);
    }

    /**
     * The tag chooser's left click (#39): this accepted item for this entry, picked by id instead of
     * stepping around the list like {@link #cycleOption}. A false return means nothing changed.
     */
    public static boolean setOption(Entry entry, String itemId) {
        if (!hasOptions(entry) || !entry.options.contains(itemId)) return false;
        boolean changed = applyOption(entry, itemId);
        if (changed) save();
        return changed;
    }

    /**
     * A wheel step on a tree node (Shift + wheel): {@link #cycleOption}'s next item, for that node only, as
     * {@link #setOptionForNode} does. A false return means nothing changed.
     */
    public static boolean cycleOptionForNode(Page page, int groupId, Entry source, int wheel) {
        String id = nextOption(source, wheel);
        return id != null && setOptionForNode(page, groupId, source, id);
    }

    /**
     * A pick made on a crafting tree node: {@link #setOption} for that node's entry only. Other slots that take the
     * same tag keep their item; a middle click on the bottom bar changes them all ({@link #setOptionForItem}). The
     * replaced item is noted for the group, so its sub-recipe rows stay in the saved group but leave the tree (see
     * {@link #staleSubRecipes}). A false return means nothing changed.
     */
    public static boolean setOptionForNode(Page page, int groupId, Entry source, String itemId) {
        if (!hasOptions(source) || !source.options.contains(itemId)) return false;
        Set<String> replaced = new HashSet<>();
        boolean changed = applyPick(source, itemId, replaced);
        if (changed) {
            noteReplaced(page, groupId, replaced);
            save();
        }
        return changed;
    }

    /**
     * The option sets of the entries of {@code groupId} on {@code page} that take {@code itemId} now, one per distinct
     * set, in the order found. Empty when no entry does. Feeds the chooser of a middle click on a bottom-bar item.
     */
    public static List<List<String>> optionSetsOfItem(Page page, int groupId, String itemId) {
        List<List<String>> sets = new ArrayList<>();
        Set<Set<String>> seen = new HashSet<>();
        for (Entry e : page.entries) {
            if (e.groupId != groupId || !hasOptions(e) || !itemId.equals(e.itemId())) continue;
            if (seen.add(new HashSet<>(e.options))) sets.add(e.options);
        }
        return sets;
    }

    /**
     * A pick from a crafting tree's bottom bar: {@code toItem} for every entry of {@code groupId} on {@code page} that
     * takes {@code fromItem} now and accepts {@code toItem}. The other entries stay as they are. One save. A false
     * return means nothing changed.
     */
    public static boolean setOptionForItem(Page page, int groupId, String fromItem, String toItem) {
        Set<String> replaced = new HashSet<>();
        boolean changed = false;
        for (Entry e : page.entries) {
            if (e.groupId != groupId || !hasOptions(e) || !fromItem.equals(e.itemId()) || !e.options.contains(toItem)) {
                continue;
            }
            changed |= applyPick(e, toItem, replaced);
        }
        if (changed) {
            noteReplaced(page, groupId, replaced);
            save();
        }
        return changed;
    }

    /** The items the picks of a group have replaced in this session (see {@link #REPLACED}); empty when none. */
    public static Set<String> replacedItems(Page page, int groupId) {
        Map<Integer, Set<String>> byGroup = REPLACED.get(page);
        Set<String> items = byGroup == null ? null : byGroup.get(groupId);
        return items == null ? Set.of() : Collections.unmodifiableSet(items);
    }

    private static void noteReplaced(Page page, int groupId, Set<String> items) {
        if (items.isEmpty()) return;
        REPLACED.computeIfAbsent(page, k -> new HashMap<>())
            .computeIfAbsent(groupId, k -> new HashSet<>())
            .addAll(items);
    }

    private static void forgetReplaced(Page page, int groupId) {
        Map<Integer, Set<String>> byGroup = REPLACED.get(page);
        if (byGroup != null) byGroup.remove(groupId);
    }

    /** {@link #applyOption}, and the item it replaced is noted in {@code replaced}. */
    private static boolean applyPick(Entry entry, String itemId, Set<String> replaced) {
        String before = entry.itemId();
        boolean changed = applyOption(entry, itemId);
        if (changed && !before.equals(entry.itemId())) replaced.add(before);
        return changed;
    }

    /**
     * #39: after a pick that replaced some items, the recipes that only made those items (or an ingredient of such a
     * recipe, recursively) are stale: drawn unlinked in the tree until the next T-refresh. The replaced items are the
     * session's ({@link #replacedItems}). This returns the recipe ids
     * of those recipes: a recipe whose results include a replaced item, or an ingredient of a stale recipe, and that
     * no other recipe of the group takes any result of. The group's top recipe (its first recipe row) is never stale,
     * and plain items are never touched. Read-only: the saved rows stay as they are.
     *
     * <p>
     * Saved rows carry no mark of a tree row, so a recipe the player added by hand that makes a replaced item, and that
     * nothing else of the group takes, is hidden from the tree too, though it is not deleted.
     * </p>
     */
    public static Set<String> staleSubRecipes(Page page, int groupId) {
        Set<String> stale = new HashSet<>();
        Set<String> replaced = replacedItems(page, groupId);
        if (replaced.isEmpty()) return stale;
        String top = null;
        for (Entry e : page.entries) {
            if (e.groupId == groupId && e.isRecipe()) {
                top = e.recipeId;
                break;
            }
        }
        Set<String> gone = new HashSet<>(replaced);
        boolean found = true;
        while (found) {
            found = false;
            Set<String> needed = new HashSet<>();
            Map<String, List<Entry>> rows = new LinkedHashMap<>();
            for (Entry e : page.entries) {
                if (e.groupId != groupId || !e.isRecipe() || stale.contains(e.recipeId)) continue;
                if (e.type == ChainItem.Type.INGREDIENT) needed.add(e.itemId());
                if (!e.recipeId.equals(top)) rows.computeIfAbsent(e.recipeId, k -> new ArrayList<>()).add(e);
            }
            for (Map.Entry<String, List<Entry>> recipe : rows.entrySet()) {
                List<Entry> recipeRows = recipe.getValue();
                boolean madeGone = recipeRows.stream()
                    .anyMatch(e -> e.type == ChainItem.Type.RESULT && gone.contains(e.itemId()));
                boolean takenBack = recipeRows.stream()
                    .anyMatch(e -> e.type == ChainItem.Type.RESULT && needed.contains(e.itemId()));
                if (!madeGone || takenBack) continue;
                stale.add(recipe.getKey());
                for (Entry e : recipeRows) {
                    if (e.type == ChainItem.Type.INGREDIENT) gone.add(e.itemId());
                }
                found = true;
            }
        }
        return stale;
    }

    /** Sets the item and the picked flag of an option entry, without saving. False when the item cannot be made. */
    private static boolean applyOption(Entry entry, String itemId) {
        boolean changed = false;
        if (!itemId.equals(entry.itemId())) {
            ItemStack chosen = FluidStacks.stackOf(itemId);
            if (chosen.isEmpty()) return false;
            entry.key = new Calculator.StackKey(chosen);
            entry.rawComponents = null;
            changed = true;
        }
        // the player's pick also counts when it is the item already shown: the slot then keeps it (#39)
        if (!entry.picked) {
            entry.picked = true;
            changed = true;
        }
        return changed;
    }

    /** Fresh chain maths of a crafting-chain group for autocrafting (which changes it), or null. */
    public static ChainMath autocraftChain(Page page, int groupId) {
        if (chain(page, groupId) == null) return null;
        List<ChainItem> items = new ArrayList<>();
        for (Entry e : page.entries) {
            if (e.groupId == groupId && !e.isBee()) items.add(e.toChain());
        }
        return ChainMath.of(items, page.meta(groupId).collapsedRecipes);
    }

    /**
     * NEI's createRecipeChainMath(groupId) as pulling items uses it: a crafting-chain group keeps its recipes, any other
     * group is just its items, each at the amount it shows. Null when the group is empty.
     */
    public static ChainMath pullMath(Page page, int groupId) {
        GroupMeta m = page.metas.get(groupId);
        boolean chain = m != null && m.chain;
        List<ChainItem> items = new ArrayList<>();
        for (Entry e : page.entries) {
            if (e.groupId != groupId || e.isBee()) continue;
            ChainItem c = e.toChain();
            items.add(chain ? c : new ChainItem(e.itemId(), null, ChainItem.Type.ITEM, 1, c.amount(), null, e));
        }
        return items.isEmpty() ? null : ChainMath.of(items, chain ? m.collapsedRecipes : Set.of());
    }

    /** NEI's pullRecipeItems: a single item and the amount wanted. */
    public static ChainMath pullMath(String itemId, long amount) {
        return ChainMath.of(List.of(new ChainItem(itemId, null, ChainItem.Type.ITEM, 1, Math.max(1, amount), null, null)));
    }

    /**
     * NEI's Shift+C over a recipe's result in the panel: just that recipe, run as often as the chain calculates for it
     * (as often as it is set to outside a chain, at least once). Null for items that are not a recipe's result.
     */
    public static ChainMath autocraftRecipe(Page page, Entry entry) {
        if (!entry.isRecipe() || entry.type == ChainItem.Type.INGREDIENT) return null;
        // NEI createRecipeChainMath(groupId, recipeId): a collapsed recipe takes the recipes it swallows along, and in
        // a collapsed group the whole group is the chain
        GroupMeta m = page.metas.get(entry.groupId);
        boolean chain = m != null && m.chain;
        boolean wholeGroup = m != null && m.collapsed;
        String top = entry.recipeId;
        Set<String> family = Set.of(top);
        ChainDetails d = chain && !wholeGroup ? chain(page, entry.groupId) : null;
        if (d != null) {
            for (Map.Entry<String, Set<String>> relation : d.recipeRelations.entrySet()) {
                if (relation.getValue().contains(top)) {
                    top = relation.getKey();
                    break;
                }
            }
            family = d.recipeRelations.getOrDefault(top, Set.of(top));
        }
        List<ChainItem> items = new ArrayList<>();
        for (Entry e : page.entries) {
            if (e.groupId != entry.groupId || e.isBee()) continue;
            if (!wholeGroup && (e.recipeId == null || !family.contains(e.recipeId))) continue;
            ChainDetails.Calc c = wholeGroup ? null : calc(page, e);
            if (!wholeGroup && top.equals(e.recipeId)) {
                items.add(e.toChain().copyWithMultiplier(c != null ? c.calculatedMultiplier() : Math.max(1, e.multiplier())));
            } else {
                items.add(e.toChain());
            }
        }
        return ChainMath.of(items, wholeGroup && chain ? m.collapsedRecipes : Set.of());
    }

    /** Autocrafting a recipe that is not bookmarked (a favorite recipe over JEI's list): one run of it. */
    public static ChainMath autocraftRecipe(RecipeData recipe) {
        Page scratch = new Page();
        if (!addRecipe(scratch, recipe, 1, NO_GROUP)) return null;
        List<ChainItem> items = new ArrayList<>();
        for (Entry e : scratch.entries) items.add(e.toChain());
        return ChainMath.of(items);
    }

    /** The chain maths of the group, or null when its crafting chain is off or it has no recipes. Cached until the next change. */
    public static ChainDetails chain(Page page, int groupId) {
        GroupMeta m = page.metas.get(groupId);
        if (m == null || !m.chain) return null;
        Map<Integer, ChainDetails> perPage = chainCache.computeIfAbsent(page, k -> new HashMap<>());
        if (!perPage.containsKey(groupId)) perPage.put(groupId, computeChain(page, groupId));
        return perPage.get(groupId);
    }

    /**
     * NEI's {@code createChainItems}: the items of a crafting-chain group as the chain maths takes them (each one
     * carries its {@link Entry} as payload). Empty when the group's crafting chain is off or has no recipes.
     */
    public static List<ChainItem> chainItems(Page page, int groupId) {
        return chainItems(page, groupId, Set.of());
    }

    /**
     * {@link #chainItems(Page, int)} for the tree and the steps view: without the rows of the stale sub-recipes (see
     * {@link #staleSubRecipes}), so the group shows no sub-recipe row that a pick has left behind.
     */
    public static List<ChainItem> treeChainItems(Page page, int groupId) {
        return chainItems(page, groupId, staleSubRecipes(page, groupId));
    }

    private static List<ChainItem> chainItems(Page page, int groupId, Set<String> excluded) {
        List<ChainItem> items = new ArrayList<>();
        if (chain(page, groupId) == null) return items;
        for (Entry e : page.entries) {
            if (e.isRecipe() && excluded.contains(e.recipeId)) continue;
            // #39: the crafting tree's maths take a tag slot's ingredient as exactly the item its slot
            // chose, without the other items it also accepts. Kept wide, a favorited sub-recipe of another accepted
            // item went on supplying the slot after a chooser pick (its result still matched through the options), so
            // the pick never showed in the tree and its maths. The panel chain, pulling and autocrafting keep the
            // accepted items (they use Entry.toChain, not these chain items).
            if (e.groupId == groupId && !e.isBee()) items.add(hasOptions(e) ? pickedChain(e) : e.toChain());
        }
        return items;
    }

    /** #39: the chain item of a picked tag slot: the chosen item only, not every item the slot accepts. */
    private static ChainItem pickedChain(Entry e) {
        return new ChainItem(e.itemId(), e.recipeId, e.type, e.factor, e.multiplier(), null, e, 0, e.chanced);
    }

    /**
     * #39: the ingredient entries of a chain group's tag slots (each one holds the item its slot
     * picked). Feeds {@link RecipeTree#build(RecipeShape, int, List)} when a tree group is refreshed, so a refresh
     * keeps the player's picks.
     */
    public static List<Entry> slotPicks(Page page, int groupId) {
        List<Entry> picks = new ArrayList<>();
        for (Entry e : page.entries) {
            if (e.groupId == groupId && !e.isBee() && hasOptions(e)) picks.add(e);
        }
        return picks;
    }

    /** Is the group still there (the page can be removed, or the group emptied, while a recipe screen is open)? */
    public static boolean groupExists(Page page, int groupId) {
        return pages.contains(page) && page.entries.stream()
            .anyMatch(e -> e.groupId == groupId);
    }

    public static ChainDetails.Calc calc(Page page, Entry entry) {
        ChainDetails d = chain(page, entry.groupId);
        return d == null ? null : d.calculated.get(entry);
    }

    /**
     * The planned amount of a recipe row. A chanced result is never planned (it may not drop), so its amount stays 0 and
     * the panel draws no number for it.
     */
    public static long plannedAmount(boolean chanced, long factor, long runs) {
        return chanced ? 0 : factor * runs;
    }

    /** The amount to draw: the calculated one in a crafting-chain group, else the stored one. */
    public static long displayAmount(Page page, Entry entry) {
        ChainDetails.Calc c = calc(page, entry);
        return c != null ? c.calculatedAmount() : entry.amount;
    }

    // ---------------------------------------------------------------- amounts

    /**
     * Ctrl + wheel: {@code multiplier + shift}; a step up from below the step lands on the step itself (1 + 64 = 64), a
     * step down never goes below the minimum (from above 1 it stops at 1). Amounts are not rounded to a multiple of the
     * step: 64 + 3 = 67, 66 - 63 = 3.
     */
    static long shiftMultiplier(long multiplier, long shift, long minMultiplier) {
        long current = shift > 0 && multiplier < shift ? shift : multiplier + shift;
        return Math.min(Integer.MAX_VALUE, current <= 0 && multiplier > 1 ? 1 : Math.max(minMultiplier, current));
    }

    /** NEI's shiftRecipeAmount: Ctrl + wheel on a recipe item changes how often the whole recipe runs. */
    public static void shiftRecipeAmount(Page page, int groupId, String recipeId, long shift) {
        ChainDetails d = chain(page, groupId);
        boolean middle = d != null && d.recipeInMiddle.contains(recipeId);
        long multiplier = Integer.MAX_VALUE;
        for (Entry e : page.entries) {
            if (e.sameRecipe(recipeId, groupId)) {
                multiplier = Math.min(
                    shiftMultiplier(Math.max(middle ? 1 : 0, e.multiplier()), shift, middle ? 1 : 0),
                    multiplier);
            }
        }
        setRecipeMultiplier(page, recipeId, groupId, multiplier);
        saveSoon();
    }

    /** NEI's shiftItemAmount for a plain item. */
    public static void shiftItemAmount(Page page, Entry entry, long shift) {
        // a bee (see Bees) stands for exactly one of itself: its amount is never changed
        if (entry.isBee()) return;
        entry.amount = shiftMultiplier(entry.amount, shift, 0);
        saveSoon();
    }

    /**
     * NEI's shiftGroupAmount. A plain group scales all amounts together, keeping their ratio; a crafting-chain group
     * with recipes changes how often its output recipes run.
     */
    public static void shiftGroupAmount(Page page, int groupId, long shift) {
        ChainDetails d = page.hasRecipes(groupId) ? chain(page, groupId) : null;
        if (d != null) {
            Map<String, Long> multipliers = new LinkedHashMap<>();
            for (Entry e : page.entries) {
                if (e.isRecipe() && e.groupId == groupId && d.outputRecipes.contains(e.recipeId)) {
                    boolean middle = d.recipeInMiddle.contains(e.recipeId);
                    long m = shiftMultiplier(Math.max(middle ? 1 : 0, e.multiplier()), shift, middle ? 1 : 0);
                    multipliers.merge(e.recipeId, m, Math::min);
                }
            }
            for (Entry e : page.entries) {
                if (e.isRecipe() && e.groupId == groupId && multipliers.containsKey(e.recipeId)) {
                    e.amount = plannedAmount(e.chanced, e.factor, multipliers.get(e.recipeId));
                }
            }
            saveSoon();
            return;
        }
        List<Entry> items = new ArrayList<>();
        long gcd = 0;
        for (Entry e : page.entries) {
            if (e.groupId == groupId && !e.isBee() && e.amount > 0) {
                items.add(e);
                gcd = gcd(gcd, e.amount);
            }
        }
        if (items.isEmpty() || gcd <= 0) return;
        long factor = Math.max(1, gcd + shift);
        for (Entry e : items) {
            e.amount = Math.max(1, e.amount / gcd * factor);
        }
        saveSoon();
    }

    private static long gcd(long a, long b) {
        return b == 0 ? a : gcd(b, a % b);
    }
}
