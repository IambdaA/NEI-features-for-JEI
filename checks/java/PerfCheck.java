import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import neiaddon.chain.ChainDetails;
import neiaddon.chain.ChainItem;
import neiaddon.chain.ChainItem.Type;
import neiaddon.chain.ChainMath;
import neiaddon.search.SearchQuery;
import neiaddon.search.SearchQuery.Item;

/**
 * Timing check for the code that works on big inputs: the NEI search language over a modpack-sized item list, and the
 * chain maths over a deep recipe chain. Plain Java, no Minecraft classes.
 *
 * Each case prints its time. A case fails when it takes longer than its budget; the budgets are several times what the
 * code needs on a slow machine, so only a real slowdown (an accidental quadratic loop, a regex compiled per item) trips
 * them. Raise a budget only with a reason. Run by the build in every tree (shared/gradle/checks.gradle).
 */
public class PerfCheck {

    static int failures;

    record Thing(String name, String mod, String tags) implements Item {

        @Override
        public boolean test(char prefix, String text, boolean regex) {
            String h = prefix == 0 ? name : prefix == '@' ? mod : prefix == '$' ? tags : prefix == '&' ? mod + ":" + name.replace(' ', '_') : "";
            return SearchQuery.textMatches(h, text, regex);
        }
    }

    static void time(String what, long budgetMs, Runnable work) {
        work.run(); // warm up the JIT, as the running game has been warm for a long time by the time a player types
        long best = Long.MAX_VALUE;
        for (int i = 0; i < 3; i++) {
            long start = System.nanoTime();
            work.run();
            best = Math.min(best, System.nanoTime() - start);
        }
        long ms = best / 1_000_000;
        System.out.println(what + ": " + ms + " ms (budget " + budgetMs + ")" + (what.startsWith("search") ? ", " + hits + " hits" : ""));
        if (what.startsWith("search") && hits == 0) {
            failures++;
            System.out.println("FAIL " + what + ": no item matched, so the timing means nothing");
        }
        if (ms > budgetMs) {
            failures++;
            System.out.println("FAIL " + what + ": " + ms + " ms is over the budget of " + budgetMs + " ms");
        }
    }

    static int hits;

    static void search(List<Thing> things, String query, long budgetMs) {
        SearchQuery.Node q = SearchQuery.parse(query);
        time("search '" + query + "' over " + things.size() + " items", budgetMs, () -> {
            int n = 0;
            for (Thing t : things) if (q.matches(t)) n++;
            hits = n;
        });
    }

    static List<ChainItem> deepChain(int depth) {
        List<ChainItem> g = new ArrayList<>();
        for (int i = 0; i < depth; i++) {
            String recipe = "r" + i;
            g.add(new ChainItem("i" + i, recipe, Type.RESULT, 2, i == 0 ? 3 : 1, Set.of(), recipe + ":out"));
            g.add(new ChainItem("i" + (i + 1), recipe, Type.INGREDIENT, 3, i == 0 ? 3 : 1, Set.of(), recipe + ":in"));
            g.add(new ChainItem("raw" + (i % 7), recipe, Type.INGREDIENT, 1, i == 0 ? 3 : 1, Set.of(), recipe + ":raw"));
        }
        return g;
    }

    public static void main(String[] args) {
        List<Thing> things = new ArrayList<>();
        String[] mods = { "minecraft", "create", "gtceu", "ae2", "mekanism", "thermal", "botania", "ars_nouveau" };
        for (int i = 0; i < 60_000; i++) {
            String mod = mods[i % mods.length];
            things.add(new Thing("Sample Thing Number " + i + (i % 3 == 0 ? " Ingot" : " Plate"), mod, "c:things/" + (i % 50)));
        }
        search(things, "ingot", 60);
        search(things, "@create ingot", 60);
        search(things, "ingot|plate -number", 80);
        search(things, "$c:things/7", 60);
        search(things, "/thing number [0-9]+5 ingot/", 250);
        search(things, "&gtceu:sample", 60);

        List<ChainItem> chain = deepChain(300);
        ChainDetails once = ChainDetails.of(chain);
        System.out.println("chain: " + once.outputRecipes.size() + " output recipe, " + once.recipeInMiddle.size() + " middle recipes, "
            + once.calculated.size() + " amounts");
        if (once.outputRecipes.size() != 1 || once.recipeInMiddle.size() != 299 || once.calculated.isEmpty()) {
            failures++;
            System.out.println("FAIL chain: the maths did not walk the whole chain, so the timing below would mean nothing");
        }
        time("chain maths over " + chain.size() + " chain items (300 recipes deep)", 200, () -> {
            hits = ChainDetails.of(chain).calculated.size();
            ChainMath.of(chain);
        });

        if (failures > 0) {
            System.out.println(failures + " FAIL");
            System.exit(1);
        }
        System.out.println("perf ok");
    }
}
