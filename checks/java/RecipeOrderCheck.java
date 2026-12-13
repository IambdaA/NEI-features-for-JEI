import java.util.Arrays;
import neiaddon.chain.RecipeOrder;

public class RecipeOrderCheck {
  static int bad;
  static void is(String what, int[] want, int[] got) {
    if (!Arrays.equals(want, got)) { bad++; System.out.println("FAIL " + what + ": wanted " + Arrays.toString(want) + ", got " + Arrays.toString(got)); }
  }
  static boolean[] b(String s) {
    boolean[] r = new boolean[s.length()];
    for (int i = 0; i < r.length; i++) r[i] = s.charAt(i) == 'x';
    return r;
  }
  public static void main(String[] a) {
    // favorites move to the front, everything else keeps its order (JEI's own order, e.g. craftable first, stays)
    is("none", new int[] { 0, 1, 2, 3 }, RecipeOrder.favoritesFirst(b("....")));
    is("all", new int[] { 0, 1, 2 }, RecipeOrder.favoritesFirst(b("xxx")));
    is("one in the middle", new int[] { 2, 0, 1, 3 }, RecipeOrder.favoritesFirst(b("..x.")));
    is("two", new int[] { 1, 3, 0, 2, 4 }, RecipeOrder.favoritesFirst(b(".x.x.")));
    is("already first", new int[] { 0, 1, 2 }, RecipeOrder.favoritesFirst(b("x..")));
    is("empty", new int[] {}, RecipeOrder.favoritesFirst(b("")));
    // the order maps a shown position to the source index, and is a permutation
    int[] p = RecipeOrder.favoritesFirst(b("..x.x"));
    boolean[] seen = new boolean[5];
    for (int i : p) seen[i] = true;
    for (boolean s : seen) if (!s) { bad++; System.out.println("FAIL not a permutation " + Arrays.toString(p)); break; }
    // positions past the sorted head pass through unchanged
    is("past the head", new int[] { 1, 0 }, RecipeOrder.slice(new int[] { 1, 0 }, 0, 2, 2));
    is("slice crossing the head", new int[] { 0, 2, 3 }, RecipeOrder.slice(new int[] { 1, 0 }, 1, 4, 4));
    is("slice inside", new int[] { 0 }, RecipeOrder.slice(new int[] { 1, 0 }, 1, 2, 2));
    is("slice past the end clamps", new int[] { 1, 0, 2 }, RecipeOrder.slice(new int[] { 1, 0 }, 0, 9, 3));
    is("empty slice", new int[] {}, RecipeOrder.slice(new int[] { 1, 0 }, 2, 2, 5));
    // both sorters (null = that button is off): favorites first, then the fewest missing ingredients; ties keep their order
    is("craftable only", new int[] { 1, 2, 0 }, RecipeOrder.sorted(null, new int[] { 2, 0, 0 }));
    is("craftable by missing count", new int[] { 2, 1, 0 }, RecipeOrder.sorted(null, new int[] { 3, 1, 0 }));
    is("unknown (-1) after everything", new int[] { 1, 2, 0 }, RecipeOrder.sorted(null, new int[] { -1, 0, 4 }));
    is("favorites beat craftable", new int[] { 0, 1, 2 }, RecipeOrder.sorted(b("x.."), new int[] { 5, 0, 0 }));
    is("favorites only", new int[] { 1, 0, 2 }, RecipeOrder.sorted(b(".x."), null));
    is("both off", new int[] { 0, 1 }, RecipeOrder.sorted(null, null, 2));
    is("favorites, then craftable inside each group", new int[] { 3, 1, 0, 2 }, RecipeOrder.sorted(b(".x.x"), new int[] { 0, 2, 0, 1 }));
    if (bad > 0) { System.out.println("FAIL " + bad + " wrong"); System.exit(1); }
    System.out.println("ALL OK");
  }
}
