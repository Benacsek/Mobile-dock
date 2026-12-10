package dev.mobiledock;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/**
 * Lays Home tiles out on a grid of square-ish cells. Each child has a width and height in cells,
 * given as a Span. Rules.packDeck decides where each tile goes, in order.
 */
final class DeckGrid extends ViewGroup {
    /** The smallest cell. A phone in landscape fits 5 columns, a tablet more. */
    static final int MIN_CELL_DP = 104;
    /** The space between tiles: 12 dp, so groups of tiles read as groups. */
    static final int GAP_DP = Ui.SPACE_M;
    private final int gap;
    private int viewport;
    private int[][] at = new int[0][];
    private int cell, cellH;

    DeckGrid(Context c) {
        super(c);
        gap = Ui.dp(c, GAP_DP);
    }

    /** The height of the visible area, so three rows fill a landscape phone without scrolling. */
    void setViewport(int height) {
        if (height != viewport) {
            viewport = height;
            requestLayout();
        }
    }

    /** A tile's width and height in cells. */
    static final class Span extends ViewGroup.LayoutParams {
        final int w, h;

        Span(int w, int h) {
            super(WRAP_CONTENT, WRAP_CONTENT);
            this.w = w;
            this.h = h;
        }
    }

    private static int[] span(View v) {
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        return lp instanceof Span ? new int[] {((Span) lp).w, ((Span) lp).h} : new int[] {1, 1};
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        int cols = Rules.deckColumns(width, Ui.dp(getContext(), MIN_CELL_DP * Ui.TILE_SCALE));
        cell = (width - gap * (cols - 1)) / cols;
        // Three rows fill the screen when there is room. Rows never get taller than they are wide,
        // and never shorter than a comfortable touch target.
        int fit = viewport > 0 ? (viewport - gap * 2) / 3 : cell;
        cellH = Math.max(Ui.dp(getContext(), 76), Math.min(cell, fit));
        int n = getChildCount();
        int[] w = new int[n], h = new int[n];
        for (int i = 0; i < n; i++) {
            int[] s = span(getChildAt(i));
            w[i] = s[0];
            h[i] = s[1];
        }
        at = Rules.packDeck(w, h, cols);
        for (int i = 0; i < n; i++) {
            int cw = Math.min(w[i], cols);
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec(cw * cell + (cw - 1) * gap, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(h[i] * cellH + (h[i] - 1) * gap, MeasureSpec.EXACTLY));
        }
        int rows = Rules.deckRows(at, h);
        setMeasuredDimension(width, rows == 0 ? 0 : rows * cellH + (rows - 1) * gap);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        for (int i = 0; i < getChildCount() && i < at.length; i++) {
            View v = getChildAt(i);
            int x = at[i][0] * (cell + gap), y = at[i][1] * (cellH + gap);
            v.layout(x, y, x + v.getMeasuredWidth(), y + v.getMeasuredHeight());
        }
    }

    @Override
    protected ViewGroup.LayoutParams generateDefaultLayoutParams() {
        return new Span(1, 1);
    }

    @Override
    protected boolean checkLayoutParams(ViewGroup.LayoutParams p) {
        return p instanceof Span;
    }

    @Override
    protected ViewGroup.LayoutParams generateLayoutParams(ViewGroup.LayoutParams p) {
        return p instanceof Span ? p : new Span(1, 1);
    }
}
