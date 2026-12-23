package neiaddon.chain;

/** The order of a recipe list after the sort button (plain Java, so a check can reach it). */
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
