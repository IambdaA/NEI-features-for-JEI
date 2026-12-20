package neiaddon.chain;

import java.util.function.IntUnaryOperator;

/**
 * Row/column layout for a tooltip section of item icons, with optional named vertical rows above a compact icon grid
 * (ported from GTNH NotEnoughItems' {@code ItemsTooltipLineHandler.layoutWithNames} / {@code layoutAsGrid}).
 */
public final class TooltipLayout {

    public static final int SLOT = 18;
    public static final int MAX_COLUMNS = 11;
    public static final int NAME_MARGIN = 2;
    public static final int LABEL_MARGIN = 15;

    public record Result(int rows, int nameRows, int columns, int gridCount, int shift, int width) {}

    private TooltipLayout() {}

    /**
     * Lays out {@code length} items in a tooltip section.
     *
     * @param length       total number of items
     * @param labelWidth   minimum width from the section header (already including {@link #LABEL_MARGIN})
     * @param nameWidths   pixel widths of item names (may be empty/shorter when {@code maxNamedRows == 0})
     * @param maxRows      maximum rows allowed ({@link Integer#MAX_VALUE} for no limit)
     * @param maxNamedRows maximum vertical named rows allowed (0 for grid-only)
     * @param active       index of highlighted item for scrolling grid mode (-1 for none)
     * @param hiddenWidth  returns the pixel width of the {@code "+N"} overflow label for {@code N} hidden items
     */
    public static Result layout(int length, int labelWidth, int[] nameWidths, int maxRows, int maxNamedRows,
        int active, IntUnaryOperator hiddenWidth) {
        if (length <= 0) {
            return new Result(0, 0, 1, 0, 0, labelWidth);
        }
        int safeMaxRows = maxRows <= 0 ? Integer.MAX_VALUE : maxRows;
        if (maxNamedRows > 0 && nameWidths != null && nameWidths.length > 0) {
            int maxNames = Math.min(maxNamedRows, Math.min(nameWidths.length,
                length <= safeMaxRows ? length : Math.max(0, safeMaxRows - 1)));
            int[] lineWidth = new int[maxNames + 1];
            lineWidth[0] = labelWidth;
            for (int i = 0; i < maxNames; i++) {
                lineWidth[i + 1] = Math.max(lineWidth[i], SLOT + NAME_MARGIN + nameWidths[i]);
            }
            for (int named = maxNames; named >= 0; named--) {
                int rest = length - named;
                int width = Math.max(lineWidth[named], Math.min(rest, MAX_COLUMNS) * SLOT);
                int cols = Math.max(1, width / SLOT);
                int restRows = rest == 0 ? 0 : (rest + cols - 1) / cols;
                if (named + restRows <= safeMaxRows) {
                    return new Result(named + restRows, named, cols, rest, 0, width);
                }
            }
        }
        int cols = Math.min(MAX_COLUMNS, length);
        int rows = Math.min(safeMaxRows, (length + cols - 1) / cols);
        int count = Math.min(length, cols * rows);
        int width = Math.max(cols * SLOT, labelWidth);
        if (count < length) {
            int reserved = (int) Math.ceil((hiddenWidth.applyAsInt(length - count) - 2) / (float) SLOT);
            count = Math.max(0, count - reserved);
        }
        int shift = active < 0 ? 0 : Math.max(0, Math.min(length - count, active - count + 2));
        return new Result(rows, 0, cols, count, shift, width);
    }
}
