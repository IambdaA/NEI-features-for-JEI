import java.util.Arrays;
import neiaddon.chain.TooltipLayout;

/**
 * Checks TooltipLayout (vertical named missing items + grid fallback for #71).
 *
 * Run by the build in every tree (shared/gradle/checks.gradle; on its own: ./gradlew neiChecks).
 */
public class TooltipLayoutCheck {

    static int failures;

    static void check(String what, Object got, Object want) {
        boolean ok = got.equals(want);
        System.out.println((ok ? "ok   " : "FAIL ") + what + (ok ? "" : " got " + got + " want " + want));
        if (!ok) failures++;
    }

    static int[] widths(int n, int each) {
        int[] out = new int[n];
        Arrays.fill(out, each);
        return out;
    }

    static int hiddenW(int hidden) {
        return ("+" + hidden).length() * 6;
    }

    public static void main(String[] args) {
        // 15 items with maxRows=13, maxNamedRows=12 -> 12 named + 3 grid icons on row 13
        TooltipLayout.Result r15 = TooltipLayout.layout(15, 80, widths(15, 60), 13, 12, -1, TooltipLayoutCheck::hiddenW);
        check("15 items nameRows", r15.nameRows(), 12);
        check("15 items gridCount", r15.gridCount(), 3);
        check("15 items total rows", r15.rows(), 13);
        check("15 items shift", r15.shift(), 0);

        // 8 items with maxRows=13, maxNamedRows=12 -> all 8 named, 0 grid
        TooltipLayout.Result r8 = TooltipLayout.layout(8, 80, widths(8, 50), 13, 12, -1, TooltipLayoutCheck::hiddenW);
        check("8 items nameRows", r8.nameRows(), 8);
        check("8 items gridCount", r8.gridCount(), 0);
        check("8 items total rows", r8.rows(), 8);

        // 1 item with maxNamedRows=1 -> 1 named row wide enough for icon + margin + name
        TooltipLayout.Result r1 = TooltipLayout.layout(1, 50, new int[] { 120 }, 5, 1, -1, TooltipLayoutCheck::hiddenW);
        check("1 item nameRows", r1.nameRows(), 1);
        check("1 item gridCount", r1.gridCount(), 0);
        check("1 item rows", r1.rows(), 1);
        check("1 item width covers icon+name", r1.width(), TooltipLayout.SLOT + TooltipLayout.NAME_MARGIN + 120);

        // maxNamedRows=0, 60 items, maxRows=5 -> grid only, reserves column for "+N"
        TooltipLayout.Result r60 = TooltipLayout.layout(60, 60, new int[0], 5, 0, -1, TooltipLayoutCheck::hiddenW);
        check("60 items grid-only nameRows", r60.nameRows(), 0);
        check("60 items grid-only rows", r60.rows(), 5);
        check("60 items grid-only columns", r60.columns(), TooltipLayout.MAX_COLUMNS);
        check("60 items grid-only reserves overflow slot", r60.gridCount() < 55, true);

        // active index scrolls grid mode into view
        TooltipLayout.Result rAct = TooltipLayout.layout(60, 60, new int[0], 2, 0, 40, TooltipLayoutCheck::hiddenW);
        check("active scroll shift > 0", rAct.shift() > 0, true);
        check("active index visible in window", 40 >= rAct.shift() && 40 < rAct.shift() + rAct.gridCount(), true);

        System.out.println(failures == 0 ? "ALL OK" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
