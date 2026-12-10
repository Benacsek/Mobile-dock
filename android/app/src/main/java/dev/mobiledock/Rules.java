package dev.mobiledock;

/**
 * Small decisions with no Android code in them, so plain unit tests can check them.
 */
final class Rules {
    private Rules() {
    }

    /**
     * Live typing: how many characters to delete on the PC and what to type, to turn sent into now.
     * Only the changed end is redone, so an autocorrected word costs a few Backspaces, not the whole line.
     * Deletes count whole characters, so an emoji is one Backspace.
     */
    static Object[] liveEdit(String sent, String now) {
        int p = 0, max = Math.min(sent.length(), now.length());
        while (p < max && sent.charAt(p) == now.charAt(p)) p++;
        if (p > 0 && p < sent.length() && Character.isHighSurrogate(sent.charAt(p - 1))) p--;
        return new Object[] {sent.codePointCount(p, sent.length()), now.substring(p)};
    }

    /**
     * Two-way Type: the one replacement that turns base into now, as {start, end, text}. start and end are
     * positions in base, counted in code points as the PC counts them. Null when nothing changed.
     * A pair of surrogates, such as an emoji, is never split.
     */
    static Object[] replaceEdit(String base, String now) {
        if (base.equals(now)) return null;
        int p = 0, max = Math.min(base.length(), now.length());
        while (p < max && base.charAt(p) == now.charAt(p)) p++;
        if (p > 0 && Character.isHighSurrogate(base.charAt(p - 1))) p--;
        int a = base.length(), b = now.length();
        while (a > p && b > p && base.charAt(a - 1) == now.charAt(b - 1)) {
            a--;
            b--;
        }
        if (a < base.length() && Character.isLowSurrogate(base.charAt(a))) {
            a++;
            b++;
        }
        return new Object[] {base.codePointCount(0, p), base.codePointCount(0, a), now.substring(p, b)};
    }

    /**
     * Where the cursor goes when the box changes from old to now under it. Before the change it stays,
     * after the change it keeps its distance from the end, inside the change it goes to the end of the new part.
     */
    static int keepCaret(String old, String now, int caret) {
        caret = Math.max(0, Math.min(caret, old.length()));
        int p = 0, max = Math.min(old.length(), now.length());
        while (p < max && old.charAt(p) == now.charAt(p)) p++;
        if (caret <= p) return Math.min(caret, now.length());
        int s = 0;
        while (s < max - p && old.charAt(old.length() - 1 - s) == now.charAt(now.length() - 1 - s)) s++;
        if (caret >= old.length() - s) return now.length() - (old.length() - caret);
        return now.length() - s;
    }

    /** Private network addresses only, the same ranges the PC accepts. Used for QR pairing links. */
    static boolean isLocalAddress(String host) {
        if (host == null || !host.matches("\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}")) return false;
        String[] p = host.split("\\.");
        for (String part : p) if (Integer.parseInt(part) > 255) return false;
        int a = Integer.parseInt(p[0]), b = Integer.parseInt(p[1]);
        return a == 10 || a == 127 || (a == 172 && b >= 16 && b <= 31) || (a == 192 && b == 168)
                || (a == 169 && b == 254) || (a == 100 && b >= 64 && b <= 127);
    }

    /**
     * Columns for the app grid: as many as fit, then spread evenly over the rows needed,
     * so 8 apps make two rows of 4 instead of 6 and a ragged 2. Never fewer than 3.
     */
    /**
     * How much bigger the app tiles may grow, from 1 up to max, so the rows still fit the height.
     * A tablet uses it to fill its screen instead of showing one thin row of small icons.
     */
    static float fillScale(int width, int height, int minTile, int rowHeight, int apps, float max) {
        for (float s = max; s > 1f; s -= 0.05f) {
            int cols = balancedColumns(width, Math.round(minTile * s), apps);
            int rows = Math.max(1, (apps + cols - 1) / cols);
            if (rows * rowHeight * s <= height) return s;
        }
        return 1f;
    }

    static int balancedColumns(int width, int minTile, int apps) {
        int max = Math.max(3, width / Math.max(1, minTile));
        if (apps <= 0) return max;
        int rows = (apps + max - 1) / max;
        return Math.max(3, (apps + rows - 1) / rows);
    }

    /**
     * Whether a file another app hands us may be read and sent to the PC. It must never point into
     * Mobile Dock's own storage or its own provider, where the pairing keys live: a malicious app could
     * otherwise "share" those and have them copied to the PC. Old Android file pickers still return
     * file:// paths, so those are allowed when they lie outside our data folder.
     *
     * @param canonicalPath the file's canonical path for file://, or null
     * @param ourDataDir our app's canonical data folder, such as /data/data/dev.mobiledock
     */
    static boolean isSafeShare(String scheme, String authority, String canonicalPath, String ourPackage,
                               String ourDataDir) {
        if ("content".equals(scheme)) {
            return authority != null && authority.length() > 0
                    && !authority.equals(ourPackage) && !authority.startsWith(ourPackage + ".");
        }
        if ("file".equals(scheme)) {
            if (canonicalPath == null || ourDataDir == null || ourDataDir.length() == 0) return false;
            return !canonicalPath.equals(ourDataDir) && !canonicalPath.startsWith(ourDataDir + "/");
        }
        return false;
    }

    /** A press counts as a tap when the finger stayed within the slop and lifted before a long press. */
    static boolean isTap(float dx, float dy, float slop, long heldMs, long longPressMs) {
        return Math.abs(dx) <= slop && Math.abs(dy) <= slop && heldMs < longPressMs;
    }

    /**
     * A month as 6 rows of 7 days for the calendar tile. 0 means an empty cell.
     * month is 0 for January. firstDay is the locale's first weekday: 1 Sunday, 2 Monday, as in Calendar.
     */
    static int[] monthGrid(int year, int month, int firstDay) {
        java.util.Calendar c = new java.util.GregorianCalendar(year, month, 1);
        int offset = (c.get(java.util.Calendar.DAY_OF_WEEK) - firstDay + 7) % 7;
        int days = c.getActualMaximum(java.util.Calendar.DAY_OF_MONTH);
        int[] cells = new int[42];
        for (int d = 1; d <= days; d++) cells[offset + d - 1] = d;
        return cells;
    }

    /** The idle side tiles that are checked in mask (bit 1 << tile), in the order given, at most max of them. */
    static int[] checkedTiles(int mask, int[] order, int max) {
        int[] out = new int[Math.min(max, Integer.bitCount(mask))];
        int n = 0;
        for (int tile : order) if (n < out.length && (mask & (1 << tile)) != 0) out[n++] = tile;
        return n == out.length ? out : java.util.Arrays.copyOf(out, n);
    }

    /** Turns the two side tiles of version 2.2.0 into a checklist mask, so nobody loses their choice. */
    static int legacyTileMask(int side, int side2, int none, int count) {
        int mask = 0;
        for (int s : new int[] {side, side2}) if (s >= 0 && s < count && s != none) mask |= 1 << s;
        return mask;
    }

    /** Phones get the narrow icon rail, tablets keep the sidebar with labels. Uses the screen's short side in dp. */
    static boolean useRail(int shortSideDp) {
        return shortSideDp < 600;
    }

    /** How many side tiles sit in each row: one or two stack, three put one wide tile over two, four make 2 x 2. */
    static int[] gridRows(int n) {
        if (n <= 0) return new int[0];
        if (n <= 2) return n == 1 ? new int[] {1} : new int[] {1, 1};
        return n == 3 ? new int[] {1, 2} : new int[] {2, 2};
    }

    /** The saved tile order, such as "3,5,0,1,2". Unknown or repeated tiles are dropped, missing ones added. */
    static int[] tileOrder(String saved, int[] defaults) {
        int[] out = new int[defaults.length];
        int n = 0;
        for (String part : (saved == null ? "" : saved).split(",")) {
            try {
                int tile = Integer.parseInt(part.trim());
                if (indexOf(defaults, tile) >= 0 && indexOf(java.util.Arrays.copyOf(out, n), tile) < 0) out[n++] = tile;
            } catch (NumberFormatException ignored) {
                // skip it
            }
        }
        for (int tile : defaults) if (indexOf(java.util.Arrays.copyOf(out, n), tile) < 0) out[n++] = tile;
        return out;
    }

    /** Moves a checked tile one place up (-1) or down (+1) among the checked tiles. */
    static int[] moveTile(int[] order, int mask, int tile, int dir) {
        int[] out = order.clone();
        int at = indexOf(out, tile);
        for (int i = at + dir; at >= 0 && i >= 0 && i < out.length; i += dir) {
            if ((mask & (1 << out[i])) == 0) continue;
            out[at] = out[i];
            out[i] = tile;
            break;
        }
        return out;
    }

    static String joinOrder(int[] order) {
        StringBuilder sb = new StringBuilder();
        for (int tile : order) sb.append(sb.length() > 0 ? "," : "").append(tile);
        return sb.toString();
    }

    /** A width that means "the whole row": wider than any grid, so packDeck clamps it to the columns. */
    static final int ROW = 99;

    /**
     * Packs Home tiles into a grid of the given columns, in order. The PC preview has a copy, deck.pack,
     * and docs/deck-pack-cases.txt checks both. Each tile takes the first free place
     * from the top left where it fits, so a small tile after a big one fills the gap beside it.
     * widths and heights are in cells (1 or 2). A tile wider than the grid is made as wide as the grid.
     * Returns {column, row} for each tile.
     */
    static int[][] packDeck(int[] widths, int[] heights, int columns) {
        int cols = Math.max(1, columns);
        int[][] at = new int[widths.length][];
        java.util.List<boolean[]> used = new java.util.ArrayList<boolean[]>();
        for (int i = 0; i < widths.length; i++) {
            int w = Math.max(1, Math.min(widths[i], cols)), h = Math.max(1, heights[i]);
            for (int cell = 0; at[i] == null; cell++) {
                int r = cell / cols, c = cell % cols;
                if (c + w > cols || !free(used, r, c, w, h)) continue;
                for (int y = r; y < r + h; y++) {
                    while (used.size() <= y) used.add(new boolean[cols]);
                    for (int x = c; x < c + w; x++) used.get(y)[x] = true;
                }
                at[i] = new int[] {c, r};
            }
        }
        return at;
    }

    private static boolean free(java.util.List<boolean[]> used, int r, int c, int w, int h) {
        for (int y = r; y < r + h && y < used.size(); y++) {
            for (int x = c; x < c + w; x++) if (used.get(y)[x]) return false;
        }
        return true;
    }

    /** Rows a packed deck takes: the lowest bottom edge of its tiles. */
    static int deckRows(int[][] at, int[] heights) {
        int rows = 0;
        for (int i = 0; i < at.length; i++) rows = Math.max(rows, at[i][1] + Math.max(1, heights[i]));
        return rows;
    }

    /** Home columns: as many cells of at least minCell as fit, and never fewer than 3. */
    static int deckColumns(int width, int minCell) {
        return Math.max(3, width / Math.max(1, minCell));
    }

    private static int indexOf(int[] a, int v) {
        for (int i = 0; i < a.length; i++) if (a[i] == v) return i;
        return -1;
    }
}
