package neiaddon.chain;

/** The order of a recipe list after the sort buttons (plain Java, so a check can reach it). */
public final class RecipeOrder {

    private RecipeOrder() {}

    /**
     * Where each shown position gets its recipe from: the favorites first, everything else after them, both in the order
     * the list already had (so JEI's own sorting is kept inside each group). {@code result[shown] = source index}.
     */
    public static int[] favoritesFirst(boolean[] favorite) {
        int[] order = new int[favorite.length];
        int next = 0;
        for (int i = 0; i < favorite.length; i++) {
            if (favorite[i]) order[next++] = i;
        }
        for (int i = 0; i < favorite.length; i++) {
            if (!favorite[i]) order[next++] = i;
        }
        return order;
    }

    /** {@link #sorted(boolean[], int[], int)} for the size of whichever array is given (0 when both are null). */
    public static int[] sorted(boolean[] favorite, int[] missing) {
        return sorted(favorite, missing, favorite != null ? favorite.length : missing != null ? missing.length : 0);
    }

    /**
     * Both of NEI's sorters in one stable sort. {@code favorite} (null = favorites first is off): the favorite recipes go
     * first. {@code missing} (null = craftable first is off): the recipes with the fewest missing ingredients go first,
     * 0 meaning craftable now, a negative number meaning unknown (after every known count). Favorites rank above
     * craftability; recipes that tie keep the order the list had. {@code result[shown] = source index}.
     */
    public static int[] sorted(boolean[] favorite, int[] missing, int size) {
        Integer[] idx = new Integer[size];
        for (int i = 0; i < size; i++) idx[i] = i;
        java.util.Arrays.sort(idx, (a, b) -> {
            if (favorite != null && favorite[a] != favorite[b]) return favorite[a] ? -1 : 1;
            if (missing != null) {
                int ma = missing[a] < 0 ? Integer.MAX_VALUE : missing[a];
                int mb = missing[b] < 0 ? Integer.MAX_VALUE : missing[b];
                if (ma != mb) return Integer.compare(ma, mb);
            }
            return 0;
        });
        int[] out = new int[size];
        for (int i = 0; i < size; i++) out[i] = idx[i];
        return out;
    }

    /**
     * The source indices of the shown positions {@code from} (inclusive) to {@code to} (exclusive) of a list of {@code size}
     * recipes whose first {@code order.length} positions were sorted; later positions are unchanged.
     */
    public static int[] slice(int[] order, int from, int to, int size) {
        int end = Math.min(to, size);
        int start = Math.max(from, 0);
        if (end <= start) return new int[0];
        int[] out = new int[end - start];
        for (int i = start; i < end; i++) out[i - start] = i < order.length ? order[i] : i;
        return out;
    }
}
