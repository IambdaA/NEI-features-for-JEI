package neiaddon.chain;

import java.util.ArrayList;
import java.util.List;

/**
 * Where the addon's buttons go beside an EMI recipe that has EMI's "+" button and no buttons of its own for them: directly
 * above the "+", as EMI stacks its own (tree on the "+", heart on the tree), and in further columns to the right when the
 * recipe is too short. Plain numbers, so the plain-Java checks reach it. Rectangles are {x, y, width, height} in the
 * recipe's coordinates.
 */
public final class ButtonColumn {

    /** A button's side, and the step from one button to the next, as EMI draws them. */
    public static final int CELL = 12, STEP = 14;
    /** The highest a button goes: the top of EMI's frame around a recipe, above which EMI puts none of its own. */
    private static final int TOP = -4;

    private ButtonColumn() {}

    /**
     * The first free cell from the "+" upwards, then column by column to the right; null when none of {@code columns}
     * columns has one. A column always has the row of the "+" itself, however high that is.
     */
    public static int[] above(int plusX, int plusY, int columns, List<int[]> taken) {
        for (int column = 0; column < columns; column++) {
            int x = plusX + STEP * column;
            for (int y = plusY; y >= Math.min(TOP, plusY); y -= STEP) {
                if (free(x, y, taken)) return new int[] { x, y };
            }
        }
        return null;
    }

    /**
     * A recipe too short for {@code count} of the addon's buttons above its "+" (a smithing recipe is 18 high): EMI's own
     * arrangement for such a recipe, two columns on the bottom of the frame with the "+" moved to the second. Returns the
     * "+"'s new cell, then the addon's from the bottom up; null when they all fit above the "+", or when this arrangement
     * does not fit either. {@code others}: the other widgets beside the recipe, without the "+".
     */
    public static List<int[]> twoColumns(int plusX, int plusY, int height, int count, List<int[]> others) {
        List<int[]> taken = new ArrayList<>(others);
        taken.add(new int[] { plusX, plusY, CELL, CELL });
        boolean fits = true;
        for (int i = 0; i < count && fits; i++) {
            int[] c = above(plusX, plusY, 1, taken);
            if (c == null) fits = false;
            else taken.add(new int[] { c[0], c[1], CELL, CELL });
        }
        if (fits) return null;
        // EMI's height for a column of this many buttons: the frame's bottom, up to 4 pixels higher when there is room
        int bottom = height - 8 - Math.min(8, height + 8 - (count * STEP - 2)) / 2;
        if (bottom - (count - 1) * STEP < TOP) return null;
        List<int[]> cells = new ArrayList<>();
        cells.add(new int[] { plusX + STEP, bottom });
        for (int i = 0; i < count; i++) cells.add(new int[] { plusX, bottom - i * STEP });
        for (int[] c : cells) {
            if (!free(c[0], c[1], others)) return null;
        }
        return cells;
    }

    /**
     * The width EMI has to keep free right of a recipe {@code width} wide for these buttons to stay inside its window, as
     * it counts its own: its columns start 5 pixels right of the recipe, so one column is 13.
     */
    public static int reserve(List<int[]> buttons, int width) {
        int right = width;
        for (int[] b : buttons) right = Math.max(right, b[0] + CELL);
        return right - width - 4;
    }

    private static boolean free(int x, int y, List<int[]> taken) {
        for (int[] r : taken) {
            if (x < r[0] + r[2] && r[0] < x + CELL && y < r[1] + r[3] && r[1] < y + CELL) return false;
        }
        return true;
    }
}
