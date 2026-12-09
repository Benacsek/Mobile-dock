package dev.mobiledock;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

/**
 * Functions: the keys a phone keyboard lacks. Keys and arrows on the left, F1 to F12 and the modifiers on the right,
 * shortcuts below. Ctrl, Alt, Shift and Win stick for the next key you tap. Typing is on the Search page, under Type.
 */
final class KeysPanel extends LinearLayout {
    private final DockClient client;
    private final List<Button> modButtons = new ArrayList<Button>();
    private final List<String> mods = new ArrayList<String>();

    KeysPanel(Context c, DockClient client) {
        super(c);
        this.client = client;
        setOrientation(VERTICAL);
        ScrollView scroll = new ScrollView(c);
        Kit.fadeEdges(scroll);  // a small phone sees the rows below fade out, so it knows to scroll
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout page = Ui.column(c);
        page.setPadding(0, 0, 0, Ui.dp(c, 12));
        scroll.addView(page);
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // Two columns of about the same height, so both fit a landscape phone without scrolling.
        LinearLayout columns = Ui.row(c);
        columns.setGravity(Gravity.TOP);
        LinearLayout left = Ui.column(c), right = Ui.column(c);
        columns.addView(left, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1.4f));
        LayoutParams rlp = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        rlp.leftMargin = Ui.dp(c, 16);
        columns.addView(right, rlp);
        page.addView(columns);

        // The arrows sit in an upside-down T under the other keys, like on a real keyboard.
        left.addView(topHeader(c, "Keys"));
        grid(c, left, 3, new View[] {
            key(c, "Esc", "esc"), key(c, "Tab", "tab"), key(c, "Enter", "enter"),
            key(c, "Backspace", "backspace"), key(c, "Delete", "delete"), key(c, "Home", "home"),
            key(c, "End", "end"), key(c, "Page up", "pgup"), key(c, "Page down", "pgdn"),
            null, arrow(c, "↑", "up", "Up"), null,
            arrow(c, "←", "left", "Left"), arrow(c, "↓", "down", "Down"), arrow(c, "→", "right", "Right"),
        });

        right.addView(topHeader(c, "Function keys"));
        View[] fkeys = new View[12];
        for (int i = 0; i < 12; i++) fkeys[i] = key(c, "F" + (i + 1), "f" + (i + 1));
        grid(c, right, 4, fkeys);
        right.addView(Ui.header(c, "Modifier keys"));
        Button win = modButton(c, "Win", "meta");
        win.setContentDescription("Windows or Super key");
        grid(c, right, 4, new View[] {modButton(c, "Ctrl", "ctrl"), modButton(c, "Alt", "alt"),
            modButton(c, "Shift", "shift"), win});

        page.addView(Ui.header(c, "Shortcuts"));
        String[][] shortcuts = {
            {"Copy", "ctrl", "c"}, {"Paste", "ctrl", "v"}, {"Cut", "ctrl", "x"}, {"Undo", "ctrl", "z"},
            {"Select all", "ctrl", "a"}, {"Save", "ctrl", "s"}, {"Close tab", "ctrl", "w"},
            {"Switch app", "alt", "tab"}, {"Close app", "alt", "f4"},
        };
        View[] cuts = new View[shortcuts.length];
        for (int i = 0; i < shortcuts.length; i++) cuts[i] = shortcut(c, shortcuts[i]);
        grid(c, page, 5, cuts);
    }

    /** A header at the top of a column. The switch above already leaves a gap, so it needs less room on top. */
    private static View topHeader(Context c, String s) {
        View h = Ui.header(c, s);
        h.setPadding(h.getPaddingLeft(), Ui.dp(c, 4), h.getPaddingRight(), h.getPaddingBottom());
        return h;
    }

    /**
     * Makes a label smaller when it does not fit its key, as on a small phone or with large text,
     * so "Backspace" stays whole instead of ending in "…".
     */
    private static Button fit(final Button b) {
        b.addOnLayoutChangeListener(new OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int bottom, int ol, int ot, int or, int ob) {
                float room = b.getWidth() - b.getPaddingLeft() - b.getPaddingRight();
                float need = b.getPaint().measureText(b.getText().toString());
                if (room <= 0 || need <= room) return;
                final float px = b.getTextSize() * room / need * 0.97f;
                b.post(new Runnable() {
                    @Override
                    public void run() {
                        b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px);
                    }
                });
            }
        });
        return b;
    }

    /** Rows of equal cells with 8 dp gaps. A null leaves its cell empty. The last row is filled with empty cells. */
    private static void grid(Context c, LinearLayout parent, int cols, View[] cells) {
        LinearLayout row = null;
        int count = (cells.length + cols - 1) / cols * cols;
        for (int i = 0; i < count; i++) {
            if (i % cols == 0) {
                row = Ui.row(c);
                parent.addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            }
            View v = i < cells.length && cells[i] != null ? cells[i] : new View(c);
            row.addView(v, Ui.cell(c, i % cols, cols, Ui.dp(c, 44)));
        }
    }

    private void press(String name) {
        JSONArray m = new JSONArray();
        for (String s : mods) m.put(s);
        client.fire("input.key", DockClient.args("key", name, "mods", m));
        if (!mods.isEmpty()) {
            mods.clear();
            for (Button b : modButtons) b.setSelected(false);
        }
    }

    private Button key(Context c, String label, final String name) {
        Button b = fit(Ui.keyButton(c, label));
        b.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                press(name);
            }
        });
        return b;
    }

    /** An arrow key: the arrow drawn larger, its name for screen readers. */
    private Button arrow(Context c, String glyph, String name, String spoken) {
        Button b = key(c, glyph, name);
        b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 20);
        b.setContentDescription(spoken);
        return b;
    }

    /** Ctrl, Alt, Shift or Win: tap it, then a key. It lights up in the accent color until then. */
    private Button modButton(Context c, String label, final String name) {
        final Button b = fit(Ui.keyButton(c, label));
        b.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (mods.contains(name)) mods.remove(name);
                else mods.add(name);
                b.setSelected(mods.contains(name));
            }
        });
        modButtons.add(b);
        return b;
    }

    private Button shortcut(Context c, final String[] s) {
        Button b = fit(Ui.keyButton(c, s[0]));
        b.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                client.fire("input.key", DockClient.args("key", s[2], "mods", new JSONArray().put(s[1])));
            }
        });
        return b;
    }
}
