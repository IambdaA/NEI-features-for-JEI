package neiaddon;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import neiaddon.platform.Platform;
import net.minecraft.world.item.ItemStack;

/**
 * NEI's {@code FavoriteRecipes} (manual favorites only): one favorite recipe per result item.
 * Saved to {@code config/neiaddon/favorites.txt}, one {@code itemId <tab> recipeId} per line. Lines of items or
 * recipes that are not installed are kept.
 *
 * <p>
 * Ported from GTNH NotEnoughItems (LGPL-3.0-or-later).
 */
public final class Favorites {

    private static final Map<String, String> byItem = new LinkedHashMap<>();
    private static boolean loaded;
    /** The file had lines that did not read: copy it aside before the first save writes over it. */
    private static boolean keepAside;

    private Favorites() {}

    private static Path file() {
        return Platform.get().configDir()
            .resolve("neiaddon")
            .resolve("favorites.txt");
    }

    private static void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        try {
            Path file = file();
            if (!Files.exists(file)) return;
            for (String line : SafeFiles.readLines(file)) {
                if (SafeFiles.damaged(line)) {
                    keepAside = true;
                    continue;
                }
                String[] p = line.split("\t");
                if (p.length >= 2 && !p[0].isEmpty() && !p[1].isEmpty() && !line.startsWith("#")) byItem.put(p[0], p[1]);
            }
        } catch (IOException | RuntimeException e) {
            NeiAddon.LOGGER.warn("Could not read favorites", e);
            keepAside = true;
        }
    }

    /**
     * Whether two recipe ids name the same recipe: equal, or both identifier ids ({@code type|id}) with the same id part
     * (a recipe saved under another recipe type id is still found).
     */
    public static boolean sameRecipe(String a, String b) {
        if (a == null || b == null) return false;
        if (a.equals(b)) return true;
        String ra = identifierPart(a);
        return ra != null && ra.equals(identifierPart(b));
    }

    /** The item ids that have a favorite recipe saved in the addon's own file (a copy; reads only the file). */
    static java.util.Set<String> itemIds() {
        ensureLoaded();
        return new java.util.HashSet<>(byItem.keySet());
    }

    /** The part after the bar of an identifier id ({@code type|id}), or null for any other id. */
    private static String identifierPart(String id) {
        int bar = id.indexOf('|');
        int hash = id.indexOf('#');
        return bar >= 0 && (hash < 0 || bar < hash) ? id.substring(bar + 1) : null;
    }

    /**
     * The favorite recipe id of an item (registry id), or null. A favorite that is a page which only shows information
     * (saved before that was ruled out) is ignored: null here, and the entry stays in the file, unchanged.
     */
    public static String recipeFor(String itemId) {
        ensureLoaded();
        String saved = byItem.get(itemId);
        return saved == null || RecipeShape.infoOnly(saved) ? null : saved;
    }

    /**
     * The favorite recipe of an item for the recipe tree and the keys: the one set by hand, else, when generated
     * favorites are on, the only recipe that makes the item. {@code stack} is the item (for the search).
     */
    public static String recipeFor(String itemId, ItemStack stack) {
        String manual = recipeFor(itemId);
        if (manual != null || stack == null || !AddonConfig.FAVORITES_AUTO.get()) return manual;
        return RecipeLookup.onlyRecipeFor(stack);
    }

    /** The item a recipe is the favorite of, or null. */
    public static String itemFor(String recipeId) {
        ensureLoaded();
        for (Map.Entry<String, String> e : byItem.entrySet()) {
            if (sameRecipe(e.getValue(), recipeId) && sameRecipe(recipeFor(e.getKey()), recipeId)) return e.getKey();
        }
        return null;
    }

    /**
     * NEI's {@code setFavorite}: removes the item's old favorite and any other item using the same recipe, then
     * stores the new one. A null recipe id just removes the item's favorite.
     */
    public static void set(String itemId, String recipeId) {
        ensureLoaded();
        byItem.remove(itemId);
        if (recipeId != null) {
            byItem.values()
                .removeIf(value -> sameRecipe(value, recipeId));
            byItem.put(itemId, recipeId);
        }
        save();
    }

    private static void save() {
        List<String> lines = new ArrayList<>();
        byItem.forEach((item, recipe) -> lines.add(item + "\t" + recipe.replace('\t', ' ')));
        Path file = file();
        if (keepAside) {
            if (!SafeFiles.keepAside(file)) {
                NeiAddon.LOGGER.warn("Favorites not saved: {} did not read cleanly and could not be copied aside", file);
                return;
            }
            keepAside = false;
        }
        try {
            SafeFiles.writeLines(file, lines);
        } catch (IOException | RuntimeException e) {
            NeiAddon.LOGGER.warn("Could not save favorites", e);
        }
    }
}
