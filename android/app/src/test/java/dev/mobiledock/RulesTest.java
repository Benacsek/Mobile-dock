package dev.mobiledock;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RulesTest {
    @Test
    public void liveTypingRedoesOnlyTheChangedEnd() {
        assertArrayEquals(new Object[] {0, "a"}, Rules.liveEdit("", "a"));
        assertArrayEquals(new Object[] {1, "lo "}, Rules.liveEdit("helo", "hello "));  // autocorrect
        assertArrayEquals(new Object[] {1, ""}, Rules.liveEdit("hi!", "hi"));  // Backspace
        assertArrayEquals(new Object[] {0, ""}, Rules.liveEdit("same", "same"));
        assertArrayEquals(new Object[] {0, "\nb"}, Rules.liveEdit("a", "a\nb"));  // New line, then a letter
        assertArrayEquals(new Object[] {2, ""}, Rules.liveEdit("a\nb", "a"));  // the line break is one Backspace
        assertArrayEquals(new Object[] {1, "\ud83d\ude03"}, Rules.liveEdit("a\ud83d\ude00", "a\ud83d\ude03"));  // one emoji
    }

    @Test
    public void twoWayTypeSendsOneReplacement() {
        assertNull(Rules.replaceEdit("same", "same"));
        assertArrayEquals(new Object[] {0, 0, "a"}, Rules.replaceEdit("", "a"));
        assertArrayEquals(new Object[] {2, 3, ""}, Rules.replaceEdit("hi!", "hi"));  // Backspace
        assertArrayEquals(new Object[] {3, 3, "l"}, Rules.replaceEdit("helo you", "hello you"));  // in the middle
        assertArrayEquals(new Object[] {6, 11, "there"}, Rules.replaceEdit("Hello world", "Hello there"));
        assertArrayEquals(new Object[] {0, 6, ""}, Rules.replaceEdit("Hello world", "world"));
        // Positions count an emoji as one character, like the PC, and the pair is never split.
        assertArrayEquals(new Object[] {2, 3, "\ud83d\ude03"}, Rules.replaceEdit("ax\ud83d\ude00", "ax\ud83d\ude03"));
        assertArrayEquals(new Object[] {1, 2, ""}, Rules.replaceEdit("a\ud83d\ude00b", "ab"));
    }

    @Test
    public void cursorStaysPutWhenThePcChangesTheText() {
        assertEquals(2, Rules.keepCaret("hello", "hello world", 2));  // added after the cursor
        assertEquals(9, Rules.keepCaret("hello", "oh, hello", 5));  // added before: still at the end
        assertEquals(3, Rules.keepCaret("ab cd", "ab xyz cd", 3));  // added right at the cursor: it stays before it
        assertEquals(9, Rules.keepCaret("ab cd", "ab xyz cd", 5));  // after the change: same distance from the end
        assertEquals(0, Rules.keepCaret("text", "", 4));  // cleared, such as a sent chat message
        assertEquals(3, Rules.keepCaret("abc", "abc", 9));  // out of range is clamped
    }

    @Test
    public void pairingLinksOnlyReachPrivateAddresses() {
        for (String ok : new String[] {"192.168.1.20", "10.0.0.5", "172.16.0.1", "172.31.9.9", "127.0.0.1",
            "169.254.3.3", "100.64.0.1"}) {
            assertTrue(ok, Rules.isLocalAddress(ok));
        }
        for (String bad : new String[] {"8.8.8.8", "172.32.0.1", "192.169.1.1", "192.168.1.300", "evil.example",
            "", null, "1.2.3", "192.168.1.1.5"}) {
            assertFalse(String.valueOf(bad), Rules.isLocalAddress(bad));
        }
    }

    @Test
    public void appsSpreadEvenlyOverRows() {
        // 640 dp wide with 112 dp tiles fits 5. 8 apps then make two rows of 4, not 5 and 3.
        assertEquals(4, Rules.balancedColumns(640, 112, 8));
        assertEquals(5, Rules.balancedColumns(640, 112, 5));
        assertEquals(3, Rules.balancedColumns(640, 112, 2));  // never fewer than 3
        assertEquals(5, Rules.balancedColumns(640, 112, 0));
        assertEquals(3, Rules.balancedColumns(100, 112, 9));  // tiny screens still get 3
    }

    @Test
    public void tabletTilesGrowToFillTheHeight() {
        assertEquals(2f, Rules.fillScale(1040, 680, 112, 124, 8, 2f), 0.001f);  // two big rows of 4
        assertEquals(1f, Rules.fillScale(560, 250, 112, 124, 8, 2f), 0.001f);  // a phone: no room to grow
        float s = Rules.fillScale(1040, 680, 112, 124, 20, 2f);
        int cols = Rules.balancedColumns(1040, Math.round(112 * s), 20);
        assertTrue(((20 + cols - 1) / cols) * 124 * s <= 680);  // many apps: as big as still fits
        assertTrue(s > 1f);
    }

    @Test
    public void onlyRealTapsBuzz() {
        assertTrue(Rules.isTap(2, 3, 8, 120, 500));
        assertFalse(Rules.isTap(20, 0, 8, 120, 500));  // a scroll that started on a button
        assertFalse(Rules.isTap(0, 0, 8, 600, 500));  // a long press, for example dragging an app
    }

    @Test
    public void magicPacketRepeatsTheAddress() {
        byte[] p = WakeOnLan.packet("aa:bb:cc:dd:ee:0f");
        assertEquals(102, p.length);
        for (int i = 0; i < 6; i++) assertEquals((byte) 0xFF, p[i]);
        byte[] mac = {(byte) 0xaa, (byte) 0xbb, (byte) 0xcc, (byte) 0xdd, (byte) 0xee, (byte) 0x0f};
        for (int r = 0; r < 16; r++) {
            byte[] copy = new byte[6];
            System.arraycopy(p, 6 + r * 6, copy, 0, 6);
            assertArrayEquals(mac, copy);
        }
    }

    @Test
    public void sharedFilesCannotReachOurOwnStorage() {
        String pkg = "dev.mobiledock", data = "/data/data/dev.mobiledock";
        assertTrue(Rules.isSafeShare("content", "com.android.providers.media.documents", null, pkg, data));
        assertTrue(Rules.isSafeShare("file", null, "/storage/emulated/0/DCIM/photo.jpg", pkg, data));
        // Our own provider and our own private files, where the pairing keys are.
        assertFalse(Rules.isSafeShare("content", "dev.mobiledock.apk", null, pkg, data));
        assertFalse(Rules.isSafeShare("content", "dev.mobiledock", null, pkg, data));
        assertFalse(Rules.isSafeShare("file", null, "/data/data/dev.mobiledock/shared_prefs/dock.xml", pkg, data));
        assertFalse(Rules.isSafeShare("file", null, "/data/data/dev.mobiledock", pkg, data));
        assertTrue(Rules.isSafeShare("file", null, "/data/data/dev.mobiledockother/x", pkg, data));  // not a prefix trick
        assertFalse(Rules.isSafeShare("file", null, null, pkg, data));
        assertFalse(Rules.isSafeShare("http", "example.com", null, pkg, data));
        assertFalse(Rules.isSafeShare("content", null, null, pkg, data));
    }

    @Test(expected = IllegalArgumentException.class)
    public void badMacIsRejected() {
        WakeOnLan.packet("not-a-mac");
    }

    @Test
    public void monthGridStartsOnTheRightWeekday() {
        // November 2026 starts on a Sunday and has 30 days.
        int[] mondayFirst = Rules.monthGrid(2026, 10, java.util.Calendar.MONDAY);
        assertEquals(0, mondayFirst[5]);
        assertEquals(1, mondayFirst[6]);  // Sunday is the last column when weeks start on Monday
        assertEquals(30, mondayFirst[35]);
        assertEquals(0, mondayFirst[36]);
        int[] sundayFirst = Rules.monthGrid(2026, 10, java.util.Calendar.SUNDAY);
        assertEquals(1, sundayFirst[0]);
        assertEquals(30, sundayFirst[29]);
        // February 2028 is a leap month: 29 days, starting on a Tuesday.
        int[] leap = Rules.monthGrid(2028, 1, java.util.Calendar.MONDAY);
        assertEquals(1, leap[1]);
        assertEquals(29, leap[29]);
        assertEquals(0, leap[30]);
    }

    @Test
    public void idleTilesFollowTheChecklist() {
        int[] order = {5, 0, 1, 2, 3};  // Clock, Date, Calendar, Playing, Battery
        int all = (1 << 5) | 1 | 2 | 4 | 8;
        assertArrayEquals(new int[] {5, 0, 1, 2}, Rules.checkedTiles(all, order, 4));  // at most 4
        assertArrayEquals(new int[] {2, 3}, Rules.checkedTiles(4 | 8, order, 4));
        assertArrayEquals(new int[0], Rules.checkedTiles(0, order, 4));
        // 2.2.0 kept two slots. Date and None become just Date, Playing and Battery stay both.
        assertEquals(1, Rules.legacyTileMask(0, 4, 4, 6));
        assertEquals(4 | 8, Rules.legacyTileMask(2, 3, 4, 6));
        assertEquals(0, Rules.legacyTileMask(4, 4, 4, 6));
        assertArrayEquals(new int[] {1, 1}, Rules.gridRows(2));
        assertArrayEquals(new int[] {1, 2}, Rules.gridRows(3));  // one wide tile over two
        assertArrayEquals(new int[] {2, 2}, Rules.gridRows(4));
    }

    @Test
    public void idleTilesKeepTheirOrder() {
        int[] defaults = {5, 0, 1, 2, 3};
        assertArrayEquals(defaults, Rules.tileOrder(null, defaults));
        assertArrayEquals(new int[] {2, 5, 0, 1, 3}, Rules.tileOrder("2,5", defaults));  // missing ones follow
        assertArrayEquals(new int[] {3, 5, 0, 1, 2}, Rules.tileOrder("3,9,3,x", defaults));  // bad parts dropped
        assertEquals("2,5,0,1,3", Rules.joinOrder(new int[] {2, 5, 0, 1, 3}));
        // Clock, Playing and Battery checked. Playing moves up past the unchecked Date and Calendar.
        int mask = (1 << 5) | 4 | 8;
        assertArrayEquals(new int[] {2, 0, 1, 5, 3}, Rules.moveTile(defaults, mask, 2, -1));
        assertArrayEquals(new int[] {5, 0, 1, 3, 2}, Rules.moveTile(defaults, mask, 2, 1));
        assertArrayEquals(defaults, Rules.moveTile(defaults, mask, 5, -1));  // already first
        assertArrayEquals(new int[] {2, 5, 3}, Rules.checkedTiles(mask, Rules.moveTile(defaults, mask, 2, -1), 4));
    }

    @Test
    public void phonesGetTheRailAndTabletsTheSidebar() {
        assertTrue(Rules.useRail(320));  // the small-phone check in CI
        assertTrue(Rules.useRail(360));  // the CI phone
        assertTrue(Rules.useRail(412));  // a Pixel 7 in landscape
        assertFalse(Rules.useRail(600));
        assertFalse(Rules.useRail(800));  // a 10 inch tablet
    }

    @Test
    public void homeTilesPackFromTheTopLeft() {
        // Now Playing 2x2, then six small tiles and a 2x1 volume, on 5 columns.
        int[] w = {2, 1, 1, 1, 1, 1, 1, 2, 1};
        int[] h = {2, 1, 1, 1, 1, 1, 1, 1, 1};
        int[][] at = Rules.packDeck(w, h, 5);
        assertArrayEquals(new int[] {0, 0}, at[0]);
        assertArrayEquals(new int[] {2, 0}, at[1]);
        assertArrayEquals(new int[] {4, 0}, at[3]);
        assertArrayEquals(new int[] {2, 1}, at[4]);  // beside the big tile, not under it
        assertArrayEquals(new int[] {0, 2}, at[7]);  // the 2x1 starts the third row
        assertArrayEquals(new int[] {2, 2}, at[8]);
        assertEquals(3, Rules.deckRows(at, h));
    }

    @Test
    public void homeTilesFillGapsAndClampToNarrowGrids() {
        // A wide tile that does not fit at the end of a row moves down. The next small tile fills the gap.
        int[][] at = Rules.packDeck(new int[] {1, 1, 2, 1}, new int[] {1, 1, 1, 1}, 3);
        assertArrayEquals(new int[] {0, 1}, at[2]);
        assertArrayEquals(new int[] {2, 0}, at[3]);
        // On one column a 2x2 tile is one column wide.
        int[][] one = Rules.packDeck(new int[] {2, 1}, new int[] {2, 1}, 1);
        assertArrayEquals(new int[] {0, 2}, one[1]);
        assertEquals(0, Rules.deckRows(new int[0][], new int[0]));
        assertEquals(5, Rules.deckColumns(560, 104));
        assertEquals(3, Rules.deckColumns(200, 104));
    }

    @Test
    public void homeRowTileTakesAWholeRow() {
        // The App shortcuts strip is as wide as the grid on any screen. Tiles after it start below it.
        int[][] at = Rules.packDeck(new int[] {1, Rules.ROW, 1}, new int[] {1, 1, 1}, 5);
        assertArrayEquals(new int[] {0, 1}, at[1]);
        assertArrayEquals(new int[] {1, 0}, at[2]);  // the small tile fills the gap in the first row
        int[][] wide = Rules.packDeck(new int[] {Rules.ROW, 1}, new int[] {1, 1}, 9);
        assertArrayEquals(new int[] {0, 1}, wide[1]);
    }

    @Test
    public void homeLayoutCasesSharedWithThePc() throws java.io.IOException {
        // docs/deck-pack-cases.txt is also checked by the PC's test_deck.py, so its preview matches.
        java.io.File dir = new java.io.File(System.getProperty("user.dir")).getAbsoluteFile();
        while (!new java.io.File(dir, "docs/deck-pack-cases.txt").exists()) dir = dir.getParentFile();
        java.io.BufferedReader in = new java.io.BufferedReader(
                new java.io.FileReader(new java.io.File(dir, "docs/deck-pack-cases.txt")));
        int checked = 0;
        for (String line; (line = in.readLine()) != null; ) {
            if (line.trim().isEmpty() || line.startsWith("#")) continue;
            String[] part = line.split("\\|");
            String[] tiles = part[1].trim().split(" "), want = part[2].trim().split(" ");
            int[] w = new int[tiles.length], h = new int[tiles.length];
            for (int i = 0; i < tiles.length; i++) {
                String[] wh = tiles[i].split(",");
                w[i] = Integer.parseInt(wh[0]);
                h[i] = Integer.parseInt(wh[1]);
            }
            int[][] at = Rules.packDeck(w, h, Integer.parseInt(part[0].trim()));
            for (int i = 0; i < want.length; i++) {
                String[] cr = want[i].split(",");
                assertArrayEquals(line, new int[] {Integer.parseInt(cr[0]), Integer.parseInt(cr[1])}, at[i]);
            }
            checked++;
        }
        in.close();
        assertTrue(checked > 0);
    }
}
