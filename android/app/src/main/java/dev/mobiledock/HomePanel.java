package dev.mobiledock;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Base64;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Home: the tiles you arrange yourself, on up to 5 pages. Apps, shortcuts, PC actions, media,
 * volume, stats and links to other pages. The deck is kept on the PC, which checks every change.
 * Long press a tile to edit: drag to move, tap to resize or remove, + to add.
 */
final class HomePanel extends LinearLayout {
    /** Opens another page of the dock, such as "touchpad" or "type". */
    interface Host {
        void open(String page);

        void launched(String appName);
    }

    // The PC window shows the same tile names, in host deck.py NAMES. A rename changes both places.
    private static final String[] ACTIONS = {"lock", "sleep", "display_off", "desktop", "task_manager", "screenshot", "snip"};
    private static final String[] ACTION_NAMES = {"Lock", "Sleep", "Screen off", "Show desktop", "Task Manager",
        "Screenshot", "Snip"};
    private static final Icon.Kind[] ACTION_ICONS = {Icon.Kind.LOCK, Icon.Kind.MOON, Icon.Kind.MONITOR, Icon.Kind.APPS,
        Icon.Kind.CHART, Icon.Kind.CAMERA, Icon.Kind.SCISSORS};
    private static final String[] MEDIA = {"now", "play_pause", "next", "prev", "mute"};
    private static final String[] MEDIA_NAMES = {"Now Playing", "Play and pause", "Next", "Previous", "Mute"};
    private static final String[] STATS = {"cpu", "gpu", "ram"};
    private static final String[] STAT_NAMES = {"CPU", "GPU", "Memory"};
    private static final int[] STAT_COLORS = {0xFF0A84FF, 0xFFFF453A, 0xFFBF5AF2};
    private static final String[] LINKS = {"touchpad", "functions", "sign", "type", "search", "playing", "shortcuts",
        "controls", "capture", "stats"};
    private static final String[] LINK_NAMES = {"Touchpad", "Functions", "Sign", "Type", "Search", "Playing",
        "Shortcuts", "Controls", "Capture", "Stats"};
    private static final Icon.Kind[] LINK_ICONS = {Icon.Kind.TOUCHPAD, Icon.Kind.KEYBOARD, Icon.Kind.PIN,
        Icon.Kind.KEYBOARD, Icon.Kind.SEARCH, Icon.Kind.MUSIC, Icon.Kind.COMMAND, Icon.Kind.SLIDERS, Icon.Kind.CAMERA,
        Icon.Kind.CHART};
    private static final int MAX_PAGES = 5;

    private final DockClient client;
    private final Host host;
    private final IconCache icons;
    private final LinearLayout dots;
    private final TextView hint;
    private final ImageView add;
    private final Button edit;
    private final ScrollView scroll;
    private final DeckGrid grid;

    /** The deck as the PC sent it: {"pages": [{"tiles": [...]}]}. Edits change it in place until Done. */
    private JSONArray pages = new JSONArray();
    private int page;
    private boolean editing;
    /** The PC app is too old to keep a deck. Home shows the pinned apps and cannot be edited. */
    private boolean pinsOnly;
    private boolean active;

    // Live tiles, found again after each rebuild.
    private final List<ImageView> playButtons = new ArrayList<ImageView>();
    private final List<View> nowTiles = new ArrayList<View>();
    private final List<LinearLayout> strips = new ArrayList<LinearLayout>();  // App shortcuts tiles
    private JSONArray pads = new JSONArray();  // the PC's shortcut pads, for the App shortcuts strip
    private JSONObject context = new JSONObject();  // the app in front of the PC and its pad
    private final List<Object[]> volumes = new ArrayList<Object[]>();  // {target, VolumeRow}
    private final List<Object[]> stats = new ArrayList<Object[]>();  // {stat, TextView, GraphView or null}
    private JSONObject media = new JSONObject();
    private JSONObject perf, volume, mixer;  // the last replies, painted again after a rebuild
    private String artId = "";
    private Bitmap art;

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            refreshLive();
            postDelayed(this, 2000);
        }
    };

    HomePanel(Context c, DockClient client, Host host) {
        super(c);
        this.client = client;
        this.host = host;
        icons = new IconCache(c, client);
        setOrientation(VERTICAL);

        // No big title: the rail already says where you are. The page dots and Edit take the row.
        LinearLayout header = Ui.row(c);
        header.setMinimumHeight(Ui.dp(c, 44));
        dots = Ui.row(c);
        dots.setPadding(Ui.dp(c, Ui.SPACE_XS), 0, 0, 0);
        header.addView(dots);
        hint = Ui.text(c, "", Ui.TYPE_CAPTION, Ui.MUTED);
        hint.setSingleLine(true);
        hint.setEllipsize(android.text.TextUtils.TruncateAt.END);
        hint.setPadding(Ui.dp(c, Ui.SPACE_M), 0, Ui.dp(c, Ui.SPACE_S), 0);
        header.addView(hint, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        add = Ui.iconButton(c, Icon.Kind.PLUS, 44, Ui.SURFACE_HI, Ui.PRESSED, Ui.ACCENT);
        add.setContentDescription("Add a tile");
        add.setVisibility(GONE);
        add.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                chooseType();
            }
        });
        header.addView(add);
        // Edit is plain accent text, as in iOS, so it does not compete with the tiles.
        edit = Ui.button(c, "Edit");
        edit.setBackground(Ui.pressable(c, 0x00000000, Ui.PRESSED, 24));
        edit.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                setEditing(!editing);
            }
        });
        LayoutParams elp = new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(c, 44));
        elp.leftMargin = Ui.dp(c, Ui.SPACE_S);
        header.addView(edit, elp);
        LayoutParams hlp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = Ui.dp(c, Ui.SPACE_S);
        addView(header, hlp);

        grid = new DeckGrid(c);
        scroll = new ScrollView(c) {
            private float downX, downY;
            private boolean swiping;
            private final int slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();

            // A sideways swipe turns the page. Up and down still scroll a long page.
            @Override
            public boolean onInterceptTouchEvent(MotionEvent e) {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    downX = e.getX();
                    downY = e.getY();
                    swiping = false;
                } else if (e.getActionMasked() == MotionEvent.ACTION_MOVE && !swiping) {
                    float dx = e.getX() - downX, dy = e.getY() - downY;
                    if (Math.abs(dx) > slop * 2 && Math.abs(dx) > Math.abs(dy) * 2 && pages.length() > 1) swiping = true;
                }
                return swiping || super.onInterceptTouchEvent(e);
            }

            @Override
            public boolean onTouchEvent(MotionEvent e) {
                if (!swiping) return super.onTouchEvent(e);
                if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                    swiping = false;
                    float dx = e.getX() - downX;
                    if (Math.abs(dx) > Ui.dp(getContext(), 48)) showPage(page + (dx < 0 ? 1 : -1), dx < 0 ? 1 : -1);
                } else if (e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                    swiping = false;
                }
                return true;
            }

            @Override
            protected void onSizeChanged(int w, int h, int ow, int oh) {
                super.onSizeChanged(w, h, ow, oh);
                grid.setViewport(h);
            }
        };
        scroll.setVerticalScrollBarEnabled(false);
        Kit.fadeEdges(scroll);
        scroll.addView(grid, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
    }

    // Loading -----------------------------------------------------------------

    void load() {
        loadPads();
        client.request("deck.get", null, new DockClient.Callback() {
            @Override
            public void done(JSONObject reply) {
                JSONObject deck = reply.optJSONObject("deck");
                if (reply.optBoolean("ok") && deck != null) {
                    pinsOnly = false;
                    if (!editing) show(deck.optJSONArray("pages"));
                    return;
                }
                loadPins();  // a PC app from before Home: show its pinned apps
            }
        });
    }

    /** The PC's pads and the app in front, for the App shortcuts strip. */
    void loadPads() {
        client.request("pads.list", null, new DockClient.Callback() {
            @Override
            public void done(JSONObject r) {
                if (!r.optBoolean("ok")) return;
                JSONArray list = r.optJSONArray("pads");
                pads = list == null ? new JSONArray() : list;
                JSONObject ctx = r.optJSONObject("context");
                if (ctx != null) context = ctx;
                fillStrips();
            }
        });
    }

    /** Another app came to the front on the PC. */
    void onContext(JSONObject event) {
        context = event;
        fillStrips();
    }

    private void loadPins() {
        client.request("apps.pinned", null, new DockClient.Callback() {
            @Override
            public void done(JSONObject reply) {
                JSONArray apps = reply.optJSONArray("apps");
                if (!reply.optBoolean("ok") || apps == null) return;
                pinsOnly = true;
                JSONArray tiles = new JSONArray();
                for (int i = 0; i < apps.length(); i++) {
                    JSONObject a = apps.optJSONObject(i);
                    if (a != null) tiles.put(tile("app", "app", a.optString("id"), "name", a.optString("name")));
                }
                JSONObject only = emptyPage();
                put(only, "tiles", tiles);
                show(new JSONArray().put(only));
            }
        });
    }

    private void show(JSONArray list) {
        pages = list != null && list.length() > 0 ? list : new JSONArray().put(emptyPage());
        page = Math.min(page, pages.length() - 1);
        rebuild();
    }

    /** Starts or stops the live tiles. On while Home shows. */
    void setActive(boolean on) {
        active = on;
        removeCallbacks(poll);
        if (on) post(poll);
        else if (editing) setEditing(false);
    }

    boolean editing() {
        return editing;
    }

    // Pages -------------------------------------------------------------------

    private JSONArray tiles() {
        JSONObject p = pages.optJSONObject(page);
        JSONArray t = p == null ? null : p.optJSONArray("tiles");
        return t == null ? new JSONArray() : t;
    }

    /** Demo mode only: opens another page, for the CI pictures. */
    void demoPage(int to) {
        showPage(to, 1);
    }

    private void showPage(int to, int direction) {
        if (to < 0 || to >= pages.length() || to == page) return;
        page = to;
        rebuild();
        scroll.scrollTo(0, 0);
        // The new page slides in from the side you swiped toward.
        grid.setTranslationX(direction * Ui.dp(getContext(), 48));
        grid.setAlpha(0f);
        grid.animate().translationX(0).alpha(1f).setDuration(220)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f)).start();
    }

    private void rebuildDots() {
        Context c = getContext();
        dots.removeAllViews();
        int n = pages.length();
        if (n < 2 && !editing) return;
        for (int i = 0; i < n; i++) {
            final int target = i;
            View dot = new View(c);
            dot.setBackground(Ui.rounded(c, i == page ? Ui.TEXT : Ui.FAINT, 4));
            dot.setContentDescription("Page " + (i + 1) + " of " + n);
            FrameLayout box = new FrameLayout(c);  // a 32 dp target around an 8 dp dot
            box.addView(dot, new FrameLayout.LayoutParams(Ui.dp(c, 8), Ui.dp(c, 8), Gravity.CENTER));
            box.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    showPage(target, target > page ? 1 : -1);
                }
            });
            dots.addView(box, new LayoutParams(Ui.dp(c, 24), Ui.dp(c, 32)));
        }
    }

    private void rebuild() {
        Context c = getContext();
        grid.removeAllViews();
        playButtons.clear();
        nowTiles.clear();
        strips.clear();
        volumes.clear();
        stats.clear();
        JSONArray list = tiles();
        for (int i = 0; i < list.length(); i++) {
            JSONObject t = list.optJSONObject(i);
            if (t == null) continue;
            View v = build(t);
            int[] span = span(t.optString("size", "1x1"));
            grid.addView(v, new DeckGrid.Span(span[0], span[1]));
            wireEdit(v, i);
        }
        if (list.length() == 0) {
            TextView none = Ui.text(c, editing ? "Tap + to add a tile to this page."
                    : "This page is empty. Tap Edit, then +.", Ui.TYPE_LABEL, Ui.MUTED);
            none.setGravity(Gravity.CENTER);
            none.setPadding(0, Ui.dp(c, 40), 0, 0);
            grid.addView(none, new DeckGrid.Span(99, 1));
        }
        rebuildDots();
        updateHint();
        showLive();
        if (perf != null) showStats(perf);
        showVolumes();
    }

    private static int[] span(String size) {
        if ("3x2".equals(size)) return new int[] {3, 2};
        if ("3x1".equals(size)) return new int[] {3, 1};
        if ("2x2".equals(size)) return new int[] {2, 2};
        if ("2x1".equals(size)) return new int[] {2, 1};
        if ("row".equals(size)) return new int[] {Rules.ROW, 1};
        return new int[] {1, 1};
    }

    // Tiles -------------------------------------------------------------------

    private View build(final JSONObject t) {
        View v = buildTile(t);
        if ("2x2".equals(t.optString("size"))) grow(v);
        return v;
    }

    /** A large tile of the icon and name kind gets a bigger icon and name, so it reads from further away. */
    private void grow(View v) {
        if (!(v instanceof LinearLayout) || v.getTag() != null) return;  // Now Playing and stats lay out their own
        LinearLayout t = (LinearLayout) v;
        for (int i = 0; i < t.getChildCount(); i++) {
            View child = t.getChildAt(i);
            if (child instanceof ImageView && child.getLayoutParams() != null) {
                child.getLayoutParams().width = Ui.dp(getContext(), 48);
                child.getLayoutParams().height = Ui.dp(getContext(), 48);
            } else if (child instanceof TextView && i <= 1) {
                ((TextView) child).setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, Ui.TYPE_BODY);
            }
        }
    }

    private View buildTile(final JSONObject t) {
        Context c = getContext();
        String type = t.optString("type");
        if ("app".equals(type)) return appTile(t);
        if ("keys".equals(type)) {
            LinearLayout v = Ui.tile(c, null, t.optString("label"), new OnClickListener() {
                @Override
                public void onClick(View view) {
                    pressKeys(t.optString("keys"));
                }
            });
            v.addView(keysLine(c, t.optString("keys")), new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            return v;
        }
        if ("action".equals(type)) {
            final int k = indexOf(ACTIONS, t.optString("action"));
            return Ui.tile(c, ACTION_ICONS[Math.max(0, k)], k < 0 ? "?" : ACTION_NAMES[k], new OnClickListener() {
                @Override
                public void onClick(View view) {
                    if (k >= 0) runAction(ACTIONS[k]);
                }
            });
        }
        if ("media".equals(type)) {
            String m = t.optString("media");
            if ("now".equals(m)) return nowTile(t.optString("size"));
            return mediaButton(m);
        }
        if ("volume".equals(type)) return volumeTile(t.optString("target", "pc"), t.optString("name"));
        if ("stat".equals(type)) return statTile(t.optString("stat"), !"1x1".equals(t.optString("size", "1x1")));
        if ("link".equals(type)) {
            final int k = indexOf(LINKS, t.optString("page"));
            return Ui.tile(c, LINK_ICONS[Math.max(0, k)], k < 0 ? "?" : LINK_NAMES[k], new OnClickListener() {
                @Override
                public void onClick(View view) {
                    if (k >= 0) host.open(LINKS[k]);
                }
            });
        }
        if ("context".equals(type)) return stripTile();
        return Ui.tile(c, null, "Needs a newer app", null);
    }

    /** Shows the keys of a shortcut under its name, such as "Ctrl Z". */
    private static TextView keysLine(Context c, String keys) {
        TextView line = Ui.text(c, keys.replace("+", " "), Ui.TYPE_CAPTION, Ui.MUTED);
        line.setSingleLine(true);
        line.setEllipsize(android.text.TextUtils.TruncateAt.END);
        line.setGravity(Gravity.CENTER);
        return line;
    }

    /**
     * App shortcuts: a whole row with the first shortcuts of the pad for the app in front of the PC.
     * It has one cell per column of the grid, so its keys line up with the tiles above. The last cell
     * names the app and opens the Shortcuts page with all of them.
     */
    private View stripTile() {
        final LinearLayout row = Ui.row(getContext());
        row.setContentDescription("App shortcuts");
        row.addOnLayoutChangeListener(new OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View view, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                if (r - l != or - ol) {
                    view.post(new Runnable() {
                        @Override
                        public void run() {
                            fillStrip(row);
                        }
                    });
                }
            }
        });
        strips.add(row);
        return row;
    }

    private void fillStrips() {
        for (LinearLayout row : strips) fillStrip(row);
    }

    private JSONObject frontPad() {
        String id = context.optString("pad");
        for (int i = 0; i < pads.length(); i++) {
            JSONObject p = pads.optJSONObject(i);
            if (p != null && p.optString("id").equals(id)) return p;
        }
        return null;
    }

    private void fillStrip(LinearLayout row) {
        Context c = getContext();
        if (row.getWidth() == 0) return;  // the layout listener fills it once it has a width
        row.removeAllViews();
        int slots = Rules.deckColumns(row.getWidth(), Ui.dp(c, DeckGrid.MIN_CELL_DP * Ui.TILE_SCALE));
        final JSONObject pad = frontPad();
        JSONArray tiles = pad == null ? null : pad.optJSONArray("tiles");
        int shown = tiles == null ? 0 : Math.min(tiles.length(), slots - 1);
        for (int i = 0; i < slots - 1; i++) {
            View cell;
            if (i < shown) {
                final int index = i;
                JSONObject t = tiles.optJSONObject(i);
                LinearLayout key = Ui.tile(c, null, t.optString("label"), new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        runPad(pad.optString("id"), index);
                    }
                });
                String keys = t.optString("keys");
                if (keys.length() > 0) key.addView(keysLine(c, keys), new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
                cell = key;
            } else {
                cell = new View(c);  // keeps the More cell in the last column
            }
            row.addView(cell, stripCell(c, i));
        }
        String name = pad != null ? pad.optString("name") : "Shortcuts";
        LinearLayout more = Ui.tile(c, Icon.Kind.COMMAND, name, new OnClickListener() {
            @Override
            public void onClick(View v) {
                host.open("shortcuts");
            }
        });
        more.setContentDescription("All shortcuts for " + name);
        row.addView(more, stripCell(c, slots - 1));
        // In Edit a tap on the strip opens its options: only its cells turn off, not the row itself.
        if (editing) for (int i = 0; i < row.getChildCount(); i++) disable(row.getChildAt(i));
    }

    private static LayoutParams stripCell(Context c, int i) {
        LayoutParams lp = new LayoutParams(0, LayoutParams.MATCH_PARENT, 1f);
        lp.leftMargin = i == 0 ? 0 : Ui.dp(c, DeckGrid.GAP_DP);  // the same gap as the grid
        return lp;
    }

    private void runPad(String pad, int index) {
        client.request("pad.run", DockClient.args("pad", pad, "index", index), new DockClient.Callback() {
            @Override
            public void done(JSONObject r) {
                if (!r.optBoolean("ok")) {
                    toast(r.optString("error", "Failed"));
                    loadPads();
                }
            }
        });
    }

    private View appTile(JSONObject t) {
        Context c = getContext();
        final String id = t.optString("app"), name = t.optString("name");
        LinearLayout v = Ui.column(c);
        v.setGravity(Gravity.CENTER);
        v.setBackground(Ui.tileBackground(c));
        int p = Ui.dp(c, Ui.SPACE_S);
        v.setPadding(p, p, p, p);
        v.setClickable(true);
        v.setContentDescription(name);
        Kit.springy(v);
        boolean large = "2x2".equals(t.optString("size"));
        final int size = Ui.dp(c, (Ui.LABELS ? 44 : 56) * Ui.TILE_SCALE * (large ? 2 : 1));
        FrameLayout box = new FrameLayout(c);
        TextView letters = Ui.strong(c, Ui.initials(name), Ui.TYPE_BODY, 0xFFFFFFFF);
        letters.setGravity(Gravity.CENTER);
        letters.setBackground(Ui.rounded(c, Ui.colorFor(id), Ui.RADIUS_S * Ui.TILE_SCALE));
        box.addView(letters, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        ImageView image = new ImageView(c);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setVisibility(GONE);
        box.addView(image, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        icons.load(id, image);
        final LayoutParams blp = new LayoutParams(size, size);
        v.addView(box, blp);
        if (Ui.LABELS) {
            TextView label = Ui.text(c, name, Ui.TYPE_CAPTION, Ui.TEXT);
            Ui.fitLabel(label, Ui.TYPE_CAPTION);
            label.setGravity(Gravity.CENTER);
            LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(c, 6);
            v.addView(label, lp);
        }
        // On a short screen the rows are short too: the icon shrinks so the name still fits.
        v.addOnLayoutChangeListener(new OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View view, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                final ViewGroup g = (ViewGroup) view;
                int room = b - t - g.getPaddingTop() - g.getPaddingBottom();
                if (g.getChildCount() > 1) {
                    // Its full height, not the measured one: a label without room is measured clipped.
                    TextView label = (TextView) g.getChildAt(1);
                    room -= label.getLineHeight() + label.getPaddingTop() + label.getPaddingBottom()
                            + ((LayoutParams) label.getLayoutParams()).topMargin;
                }
                final int side = Math.max(size / 2, Math.min(size, room));
                if (blp.width != side) {
                    view.post(new Runnable() {
                        @Override
                        public void run() {
                            blp.width = side;
                            blp.height = side;
                            g.getChildAt(0).requestLayout();
                        }
                    });
                }
            }
        });
        v.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                client.request("apps.launch", DockClient.args("app", id), new DockClient.Callback() {
                    @Override
                    public void done(JSONObject reply) {
                        if (!reply.optBoolean("ok")) toast(reply.optString("error", "Could not open " + name));
                    }
                });
                toast("Opening " + name);
                host.launched(name);
            }
        });
        return v;
    }

    private View mediaButton(final String action) {
        Context c = getContext();
        int k = indexOf(MEDIA, action);
        Icon.Kind kind = "next".equals(action) ? Icon.Kind.NEXT : "prev".equals(action) ? Icon.Kind.PREV
                : "mute".equals(action) ? Icon.Kind.MUTE : Icon.Kind.PLAY;
        LinearLayout v = Ui.tile(c, kind, "play_pause".equals(action) ? "Play" : MEDIA_NAMES[Math.max(0, k)],
                new OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        mediaAction(action);
                    }
                });
        if ("play_pause".equals(action)) playButtons.add((ImageView) v.getChildAt(0));
        return v;
    }

    /**
     * Now Playing: the cover, the song, and previous, play and next. A tap anywhere else opens the Playing page.
     * Wide (2x1): cover, song, buttons in one line. Large (2x2): cover with the buttons beside it and the song
     * under them. Extra large (3x2): a big cover on the left, the song and the buttons beside it.
     */
    private View nowTile(String size) {
        Context c = getContext();
        final boolean wide = "2x1".equals(size), xl = "3x2".equals(size);
        LinearLayout v = Ui.column(c);
        v.setGravity(Gravity.CENTER_VERTICAL);
        // A card, not a key: it holds its own buttons, so the keycap edge would only add noise.
        v.setBackground(Ui.pressable(c, Ui.SURFACE, Ui.PRESSED, Ui.RADIUS_M));
        int p = Ui.dp(c, Ui.SPACE_M);
        v.setPadding(p, p, p, p);
        v.setClickable(true);
        v.setContentDescription("Now Playing");
        v.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                host.open("playing");
            }
        });
        final ImageView cover = new ImageView(c);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setBackground(Ui.rounded(c, Ui.SURFACE_HI, Ui.RADIUS_S));
        if (android.os.Build.VERSION.SDK_INT >= 21) cover.setClipToOutline(true);
        LinearLayout text = Ui.column(c);
        TextView title = Ui.strong(c, "", xl ? Ui.TYPE_TITLE : Ui.TYPE_BODY, Ui.TEXT);
        title.setMaxLines(xl ? 2 : 1);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        TextView artist = Ui.text(c, "", Ui.TYPE_LABEL, Ui.MUTED);
        artist.setSingleLine(true);
        artist.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.addView(title);
        text.addView(artist);
        // Previous, play and next share the room they have, so all three fit on a small phone too.
        LinearLayout buttons = Ui.row(c);
        buttons.setGravity(Gravity.CENTER);
        Icon.Kind[] kinds = {Icon.Kind.PREV, Icon.Kind.PLAY, Icon.Kind.NEXT};
        String[] actions = {"prev", "play_pause", "next"};
        for (int i = 0; i < 3; i++) {
            ImageView b = Ui.flatIcon(c, kinds[i], 44);
            b.setOnClickListener(click(actions[i]));
            buttons.addView(b, new LayoutParams(0, Ui.dp(c, 44), 1f));
            if (i == 1) playButtons.add(b);
        }
        LinearLayout top = Ui.row(c);
        top.setGravity(Gravity.CENTER_VERTICAL);
        final LayoutParams clp = new LayoutParams(0, 0);
        top.addView(cover, clp);
        LayoutParams side = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        side.leftMargin = Ui.dp(c, Ui.SPACE_M);
        v.addView(top, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        if (wide) {
            top.addView(text, side);
            top.addView(buttons, new LayoutParams(Ui.dp(c, 132), LayoutParams.WRAP_CONTENT));
        } else if (xl) {
            LinearLayout right = Ui.column(c);
            right.addView(text);
            LayoutParams blp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            blp.topMargin = Ui.dp(c, Ui.SPACE_M);
            right.addView(buttons, blp);
            top.addView(right, side);
        } else {
            top.addView(buttons, side);
            LayoutParams tlp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            tlp.topMargin = Ui.dp(c, Ui.SPACE_S);
            v.addView(text, tlp);
        }
        v.addOnLayoutChangeListener(new OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View view, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                int w = r - l - view.getPaddingLeft() - view.getPaddingRight();
                int h = b - t - view.getPaddingTop() - view.getPaddingBottom();
                final int side = wide ? (int) Math.min(h, w * 0.25f)
                        : xl ? (int) Math.min(h, w * 0.45f) : (int) Math.min(h * 0.55f, w * 0.4f);
                if (clp.width != side) {
                    view.post(new Runnable() {
                        @Override
                        public void run() {
                            clp.width = side;
                            clp.height = side;
                            cover.requestLayout();
                        }
                    });
                }
            }
        });
        v.setTag(new Object[] {cover, title, artist});
        nowTiles.add(v);
        return v;
    }

    private OnClickListener click(final String action) {
        return new OnClickListener() {
            @Override
            public void onClick(View v) {
                mediaAction(action);
            }
        };
    }

    private View volumeTile(final String target, String name) {
        Context c = getContext();
        LinearLayout v = Ui.column(c);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setBackground(Ui.rounded(c, Ui.SURFACE, Ui.RADIUS_M));  // it shows a value: a flat card, no key
        v.setPadding(Ui.dp(c, Ui.SPACE_M), Ui.dp(c, Ui.SPACE_S), Ui.dp(c, Ui.SPACE_XS), Ui.dp(c, Ui.SPACE_S));
        boolean pc = "pc".equals(target);
        TextView label = Ui.strong(c, pc ? "PC volume" : name, Ui.TYPE_LABEL, Ui.TEXT);
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        v.addView(label);
        VolumeRow row = new VolumeRow(c, null, new VolumeRow.Sink() {
            @Override
            public void send(JSONObject change) {
                if ("pc".equals(target)) {
                    client.fire("volume.set", change);
                    return;
                }
                try {
                    change.put("id", target);
                } catch (JSONException e) {
                    return;
                }
                client.fire("mixer.set", change);
            }
        });
        v.addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        volumes.add(new Object[] {target, row});
        return v;
    }

    private View statTile(String stat, boolean wide) {
        Context c = getContext();
        int k = Math.max(0, indexOf(STATS, stat));
        LinearLayout v = Ui.column(c);
        v.setBackground(Ui.rounded(c, Ui.SURFACE, Ui.RADIUS_M));  // it shows a value: a flat card, no key
        int p = Ui.dp(c, Ui.SPACE_M);
        v.setPadding(p, p, p, p);
        v.setGravity(wide ? Gravity.TOP : Gravity.CENTER);
        TextView name = Ui.strong(c, STAT_NAMES[k], Ui.TYPE_CAPTION, STAT_COLORS[k]);
        final TextView value = Ui.strong(c, "–", Ui.TYPE_TITLE, Ui.TEXT);
        value.setTypeface(Ui.bold());
        value.setSingleLine(true);
        v.addView(name);
        v.addView(value);
        // The value is as big as the tile allows: "100%" always fits on one line, inside the box.
        final float full = value.getTextSize();
        v.addOnLayoutChangeListener(new OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View view, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                int room = r - l - view.getPaddingLeft() - view.getPaddingRight();
                android.graphics.Paint paint = new android.graphics.Paint(value.getPaint());
                paint.setTextSize(full);
                float need = paint.measureText("100%");
                final float px = need <= room ? full : full * room / need;
                if (Math.abs(value.getTextSize() - px) > 0.5f) {
                    view.post(new Runnable() {
                        @Override
                        public void run() {
                            value.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px);
                        }
                    });
                }
            }
        });
        GraphView graph = null;
        if (wide) {
            graph = new GraphView(c, 100, STAT_COLORS[k]);
            LayoutParams glp = new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f);
            glp.topMargin = Ui.dp(c, Ui.SPACE_XS);
            v.addView(graph, glp);
        }
        stats.add(new Object[] {STATS[k], value, graph});
        v.setTag(STATS[k]);
        return v;
    }

    // Actions -----------------------------------------------------------------

    private void pressKeys(String keys) {
        client.request("keys.press", DockClient.args("keys", keys), new DockClient.Callback() {
            @Override
            public void done(JSONObject reply) {
                if (!reply.optBoolean("ok")) toast(reply.optString("error", "Failed"));
            }
        });
    }

    private void runAction(final String action) {
        if ("screenshot".equals(action)) {
            client.request("screenshot", null, new DockClient.Callback() {
                @Override
                public void done(JSONObject reply) {
                    toast(reply.optBoolean("ok") ? "Screenshot saved on the PC" : reply.optString("error", "Failed"));
                }
            });
            return;
        }
        if ("snip".equals(action)) {
            // Opens the snipping bar on Windows. The result goes to the PC clipboard.
            client.fire("input.key", DockClient.args("key", "s", "mods", new JSONArray().put("meta").put("shift")));
            return;
        }
        if ("sleep".equals(action)) {
            new AlertDialog.Builder(getContext()).setTitle("Put the PC to sleep?")
                    .setPositiveButton("Sleep", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface d, int w) {
                            system("sleep");
                        }
                    }).setNegativeButton("Cancel", null).show();
            return;
        }
        system(action);
    }

    private void system(String action) {
        client.request("system", DockClient.args("action", action), new DockClient.Callback() {
            @Override
            public void done(JSONObject reply) {
                if (!reply.optBoolean("ok")) toast(reply.optString("error", "Failed"));
            }
        });
    }

    private void mediaAction(String action) {
        client.request("media", DockClient.args("action", action), new DockClient.Callback() {
            @Override
            public void done(JSONObject reply) {
                if (reply.optBoolean("ok")) refreshMedia();
            }
        });
    }

    // Live tiles --------------------------------------------------------------

    private void refreshLive() {
        if (!active || editing) return;
        if (!playButtons.isEmpty() || !nowTiles.isEmpty()) refreshMedia();
        if (!volumes.isEmpty()) refreshVolumes();
        if (!stats.isEmpty()) {
            client.request("perf", null, new DockClient.Callback() {
                @Override
                public void done(JSONObject r) {
                    if (r.optBoolean("ok")) showStats(r);
                }
            });
        }
    }

    private void refreshMedia() {
        client.request("media.status", null, new DockClient.Callback() {
            @Override
            public void done(JSONObject r) {
                if (!r.optBoolean("ok")) return;
                media = r;
                String id = r.optString("art_id");
                if (!id.equals(artId)) {
                    artId = id;
                    art = null;
                    if (id.length() > 0 && !nowTiles.isEmpty()) loadArt();
                }
                showLive();
            }
        });
    }

    private void loadArt() {
        client.request("media.art", null, new DockClient.Callback() {
            @Override
            public void done(JSONObject r) {
                String b64 = r.optString("art");
                if (b64.length() == 0) return;
                try {
                    byte[] bytes = Base64.decode(b64, Base64.DEFAULT);
                    art = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                } catch (IllegalArgumentException e) {
                    art = null;
                }
                showLive();
            }
        });
    }

    private void refreshVolumes() {
        client.request("volume.get", null, new DockClient.Callback() {
            @Override
            public void done(JSONObject r) {
                if (!r.optBoolean("ok")) return;
                volume = r;
                showVolumes();
            }
        });
        boolean apps = false;
        for (Object[] v : volumes) apps |= !"pc".equals(v[0]);
        if (!apps) return;
        client.request("mixer.list", null, new DockClient.Callback() {
            @Override
            public void done(JSONObject r) {
                if (r.optJSONArray("apps") == null) return;
                mixer = r;
                showVolumes();
            }
        });
    }

    private void showVolumes() {
        for (Object[] v : volumes) {
            if ("pc".equals(v[0]) && volume != null) ((VolumeRow) v[1]).show(volume.optInt("volume"), volume.optBoolean("muted"));
        }
        JSONArray list = mixer == null ? null : mixer.optJSONArray("apps");
        if (list == null) return;
        for (int i = 0; i < list.length(); i++) {
            JSONObject a = list.optJSONObject(i);
            if (a == null) continue;
            for (Object[] v : volumes) {
                if (a.optString("id").equals(v[0])) ((VolumeRow) v[1]).show(a.optInt("volume"), a.optBoolean("muted"));
            }
        }
    }

    private void showStats(JSONObject r) {
        perf = r;
        for (Object[] s : stats) {
            float value;
            if ("cpu".equals(s[0])) value = (float) r.optDouble("cpu", -1);
            else if ("gpu".equals(s[0])) value = (float) r.optDouble("gpu", -1);
            else {
                double total = r.optDouble("ram_total", 0);
                value = total > 0 ? (float) (100 * r.optDouble("ram_used", 0) / total) : -1;
            }
            ((TextView) s[1]).setText(value < 0 ? "–" : Math.round(value) + "%");
            if (s[2] != null && value >= 0) ((GraphView) s[2]).add(value);
        }
    }

    /** Paints the last media status into the play buttons and Now Playing tiles. */
    private void showLive() {
        boolean playing = media.optBoolean("playing");
        for (ImageView b : playButtons) {
            b.setImageDrawable(new Icon(playing ? Icon.Kind.PAUSE : Icon.Kind.PLAY, Ui.TEXT));
            b.setContentDescription(playing ? "Pause" : "Play");
            ViewGroup parent = (ViewGroup) b.getParent();
            View label = parent.getChildAt(parent.indexOfChild(b) + 1);
            if (label instanceof TextView) ((TextView) label).setText(playing ? "Pause" : "Play");
        }
        String title = media.optString("title");
        for (View v : nowTiles) {
            Object[] parts = (Object[]) v.getTag();
            ((ImageView) parts[0]).setImageBitmap(art);
            ((TextView) parts[1]).setText(title.length() > 0 ? title : "Nothing playing");
            ((TextView) parts[2]).setText(media.optString("artist"));
        }
    }

    // Edit mode ---------------------------------------------------------------

    /** Edit: tiles wobble, + adds, a tap opens a tile's options and a drag moves it. Done saves to the PC. */
    void setEditing(boolean on) {
        if (on && pinsOnly) {
            toast("Update the PC app to edit Home");
            return;
        }
        if (on == editing) return;
        editing = on;
        edit.setText(on ? "Done" : "Edit");
        add.setVisibility(on ? VISIBLE : GONE);
        if (!on) save();
        rebuild();
    }

    private void updateHint() {
        if (editing) {
            hint.setText("Drag to move. Tap a tile for its size or to remove it.");
            hint.setTextColor(Ui.ACCENT);
        } else {
            hint.setText(pinsOnly ? "Update the PC app to arrange Home" : "");
            hint.setTextColor(Ui.MUTED);
        }
    }

    private void wireEdit(final View v, final int index) {
        if (editing) {
            v.setRotation(index % 2 == 0 ? -1.2f : 1.2f);
            disable(v);  // in Edit a tap never runs the tile
            v.setEnabled(true);
            v.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View view) {
                    tileOptions(index);
                }
            });
        }
        v.setOnLongClickListener(new OnLongClickListener() {
            @Override
            public boolean onLongClick(View view) {
                if (!editing) {
                    setEditing(true);
                    return true;
                }
                startMove(view, index);
                return true;
            }
        });
        v.setOnDragListener(new OnDragListener() {
            @Override
            public boolean onDrag(View view, DragEvent e) {
                switch (e.getAction()) {
                    case DragEvent.ACTION_DRAG_STARTED:
                        return e.getLocalState() instanceof Integer;
                    case DragEvent.ACTION_DRAG_ENTERED:
                        view.setAlpha(0.6f);
                        return true;
                    case DragEvent.ACTION_DRAG_EXITED:
                    case DragEvent.ACTION_DRAG_ENDED:
                        view.setAlpha(1f);
                        return true;
                    case DragEvent.ACTION_DROP:
                        move((Integer) e.getLocalState(), index);
                        return true;
                    default:
                        return true;
                }
            }
        });
    }

    /** Turns off the buttons and sliders inside a tile, so Edit only moves and opens options. */
    private static void disable(View v) {
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) disable(g.getChildAt(i));
        }
        v.setEnabled(false);
        v.setClickable(false);
        v.setLongClickable(false);
    }

    @SuppressWarnings("deprecation")
    private void startMove(View v, int index) {
        v.setAlpha(0.35f);
        if (!v.startDrag(ClipData.newPlainText("tile", String.valueOf(index)), new DragShadowBuilder(v), index, 0)) {
            v.setAlpha(1f);
        }
    }

    private void move(int from, int to) {
        JSONArray list = tiles();
        if (from == to || from < 0 || from >= list.length()) return;
        List<JSONObject> items = items(list);
        JSONObject moved = items.remove(from);
        items.add(Math.min(to, items.size()), moved);
        setTiles(items);
        post(new Runnable() {
            @Override
            public void run() {
                rebuild();
            }
        });
    }

    /** Size, move to another page, or remove. */
    private void tileOptions(final int index) {
        final JSONObject t = tiles().optJSONObject(index);
        if (t == null) return;
        final List<String> labels = new ArrayList<String>();
        final List<Runnable> runs = new ArrayList<Runnable>();
        for (final String size : sizes(t)) {
            if (size.equals(t.optString("size", "1x1"))) continue;
            labels.add("Make it " + sizeName(size));
            runs.add(new Runnable() {
                @Override
                public void run() {
                    put(t, "size", size);
                    rebuild();
                }
            });
        }
        for (int i = 0; i <= pages.length() && i < MAX_PAGES; i++) {
            if (i == page) continue;
            final int target = i;
            labels.add(i == pages.length() ? "Move to a new page" : "Move to page " + (i + 1));
            runs.add(new Runnable() {
                @Override
                public void run() {
                    if (target == pages.length()) pages.put(emptyPage());
                    List<JSONObject> items = items(tiles());
                    items.remove(index);
                    setTiles(items);
                    pages.optJSONObject(target).optJSONArray("tiles").put(t);
                    rebuild();
                }
            });
        }
        labels.add("Remove");
        runs.add(new Runnable() {
            @Override
            public void run() {
                List<JSONObject> items = items(tiles());
                items.remove(index);
                setTiles(items);
                rebuild();
            }
        });
        new AlertDialog.Builder(getContext()).setTitle(describe(t))
                .setItems(labels.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        runs.get(which).run();
                    }
                }).setNegativeButton("Cancel", null).show();
    }

    /** The sizes a tile may have, as deck.sizes on the PC. Change both together. */
    private static String[] sizes(JSONObject t) {
        String type = t.optString("type");
        if ("media".equals(type) && "now".equals(t.optString("media"))) return new String[] {"2x1", "2x2", "3x2"};
        if ("volume".equals(type)) return new String[] {"2x1", "3x1"};
        if ("context".equals(type)) return new String[] {"row"};
        return new String[] {"1x1", "2x1", "2x2"};
    }

    private static String sizeName(String size) {
        if ("3x2".equals(size)) return "extra large";
        if ("3x1".equals(size)) return "extra wide";
        return "2x2".equals(size) ? "large" : "2x1".equals(size) ? "wide" : "small";
    }

    private String describe(JSONObject t) {
        String type = t.optString("type");
        if ("app".equals(type)) return t.optString("name");
        if ("keys".equals(type)) return t.optString("label");
        if ("action".equals(type)) return name(ACTIONS, ACTION_NAMES, t.optString("action"));
        if ("media".equals(type)) return name(MEDIA, MEDIA_NAMES, t.optString("media"));
        if ("volume".equals(type)) return "pc".equals(t.optString("target")) ? "PC volume" : t.optString("name") + " volume";
        if ("stat".equals(type)) return name(STATS, STAT_NAMES, t.optString("stat"));
        if ("link".equals(type)) return name(LINKS, LINK_NAMES, t.optString("page"));
        if ("context".equals(type)) return "App shortcuts";
        return "Tile";
    }

    /** Sends the deck to the PC. Empty pages go, except the first. */
    private void save() {
        JSONArray kept = new JSONArray();
        for (int i = 0; i < pages.length(); i++) {
            JSONObject p = pages.optJSONObject(i);
            JSONArray t = p == null ? null : p.optJSONArray("tiles");
            if (t != null && t.length() > 0) kept.put(p);
        }
        if (kept.length() == 0) kept.put(emptyPage());
        pages = kept;
        page = Math.min(page, pages.length() - 1);
        JSONObject deck = new JSONObject();
        put(deck, "pages", pages);
        client.request("deck.set", DockClient.args("deck", deck), new DockClient.Callback() {
            @Override
            public void done(JSONObject reply) {
                if (reply.optBoolean("ok")) {
                    JSONObject deck = reply.optJSONObject("deck");
                    if (deck != null && !editing) show(deck.optJSONArray("pages"));
                } else {
                    toast(reply.optString("error", "Could not save Home"));
                    load();
                }
            }
        });
    }

    // Adding tiles ------------------------------------------------------------

    private void chooseType() {
        final String[] types = {"App", "Shortcut", "App shortcuts", "PC action", "Media", "Volume", "Stat", "Page"};
        new AlertDialog.Builder(getContext()).setTitle("Add a tile")
                .setItems(types, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        switch (which) {
                            case 0: pickApp(); break;
                            case 1: askShortcut(); break;
                            case 2: append(tile("context")); break;
                            case 3: pickFrom("PC action", ACTION_NAMES, "action", "action", ACTIONS); break;
                            case 4: pickFrom("Media", MEDIA_NAMES, "media", "media", MEDIA); break;
                            case 5: pickVolume(); break;
                            case 6: pickFrom("Stat", STAT_NAMES, "stat", "stat", STATS); break;
                            default: pickFrom("Open a page", LINK_NAMES, "link", "page", LINKS); break;
                        }
                    }
                }).setNegativeButton("Cancel", null).show();
    }

    private void pickFrom(String title, String[] names, final String type, final String field, final String[] values) {
        new AlertDialog.Builder(getContext()).setTitle(title)
                .setItems(names, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        JSONObject t = tile(type, field, values[which]);
                        if ("now".equals(values[which])) put(t, "size", "3x2");  // Now Playing starts extra large
                        append(t);
                    }
                }).setNegativeButton("Cancel", null).show();
    }

    private void append(JSONObject t) {
        if (!t.has("size")) put(t, "size", sizes(t)[0]);
        tiles().put(t);
        rebuild();
        scroll.post(new Runnable() {
            @Override
            public void run() {
                scroll.fullScroll(FOCUS_DOWN);
            }
        });
    }

    /** A key combo such as Ctrl+Shift+Z. The PC checks it when you tap Done. */
    private void askShortcut() {
        Context c = getContext();
        LinearLayout box = Ui.column(c);
        box.setPadding(Ui.dp(c, 20), Ui.dp(c, 8), Ui.dp(c, 20), 0);
        final EditText name = new EditText(c);
        name.setHint("Name, such as Undo");
        name.setSingleLine(true);
        final EditText keys = new EditText(c);
        keys.setHint("Keys, such as Ctrl+Z");
        keys.setSingleLine(true);
        box.addView(name);
        box.addView(keys);
        TextView note = Ui.text(c, "Use + between keys. Separate several presses with a comma.", Ui.TYPE_CAPTION, Ui.MUTED);
        box.addView(note);
        new AlertDialog.Builder(c).setTitle("Shortcut").setView(box)
                .setPositiveButton("Add", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        String n = name.getText().toString().trim(), k = keys.getText().toString().trim();
                        if (n.length() == 0 || k.length() == 0) {
                            toast("A shortcut needs a name and keys");
                            return;
                        }
                        append(tile("keys", "label", n, "keys", k));
                    }
                }).setNegativeButton("Cancel", null).show();
    }

    private void pickVolume() {
        client.request("mixer.list", null, new DockClient.Callback() {
            @Override
            public void done(JSONObject r) {
                final List<String[]> choices = new ArrayList<String[]>();
                choices.add(new String[] {"pc", "PC volume"});
                JSONArray list = r.optJSONArray("apps");
                for (int i = 0; list != null && i < list.length(); i++) {
                    JSONObject a = list.optJSONObject(i);
                    if (a != null) choices.add(new String[] {a.optString("id"), a.optString("name")});
                }
                String[] names = new String[choices.size()];
                for (int i = 0; i < names.length; i++) names[i] = choices.get(i)[1];
                new AlertDialog.Builder(getContext()).setTitle("Volume")
                        .setItems(names, new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int which) {
                                String[] pick = choices.get(which);
                                append(tile("volume", "target", pick[0], "name", "pc".equals(pick[0]) ? "" : pick[1]));
                            }
                        }).setNegativeButton("Cancel", null).show();
            }
        });
    }

    private void pickApp() {
        final Context c = getContext();
        final Toast wait = Toast.makeText(c, "Loading apps from the PC", Toast.LENGTH_SHORT);
        wait.show();
        client.request("apps.available", null, new DockClient.Callback() {
            @Override
            public void done(JSONObject reply) {
                wait.cancel();
                JSONArray arr = reply.optJSONArray("apps");
                if (!reply.optBoolean("ok") || arr == null) {
                    toast(reply.optString("error", "Could not list apps"));
                    return;
                }
                List<String[]> all = new ArrayList<String[]>();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject a = arr.optJSONObject(i);
                    if (a != null) all.add(new String[] {a.optString("id"), a.optString("name")});
                }
                openAppPicker(all);
            }
        });
    }

    private void openAppPicker(final List<String[]> all) {
        final Context c = getContext();
        LinearLayout box = Ui.column(c);
        box.setPadding(Ui.dp(c, 16), Ui.dp(c, 8), Ui.dp(c, 16), 0);
        final EditText search = new EditText(c);
        Ui.searchField(c, search, "Search apps on the PC");
        box.addView(search, Ui.fillWidth(c, 0));
        final ListView list = new ListView(c);
        final ArrayAdapter<String[]> adapter = new ArrayAdapter<String[]>(c, android.R.layout.simple_list_item_1,
                new ArrayList<String[]>(all)) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                LinearLayout row = convertView instanceof LinearLayout ? (LinearLayout) convertView : null;
                if (row == null) {
                    row = Ui.row(c);
                    int p = Ui.dp(c, 8);
                    row.setPadding(p, p, p, p);
                    row.addView(new ImageView(c), new LayoutParams(Ui.dp(c, 32), Ui.dp(c, 32)));
                    TextView name = Ui.text(c, "", Ui.TYPE_BODY, Ui.TEXT);
                    name.setPadding(Ui.dp(c, 12), 0, 0, 0);
                    name.setSingleLine(true);
                    row.addView(name, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
                }
                String[] a = getItem(position);
                ImageView img = (ImageView) row.getChildAt(0);
                img.setImageDrawable(null);
                img.setVisibility(INVISIBLE);
                icons.load(a[0], img);
                ((TextView) row.getChildAt(1)).setText(a[1]);
                return row;
            }
        };
        list.setAdapter(adapter);
        TextView none = Ui.text(c, "No apps match your search.", Ui.TYPE_LABEL, Ui.MUTED);
        none.setGravity(Gravity.CENTER);
        none.setPadding(0, Ui.dp(c, 24), 0, Ui.dp(c, 24));
        box.addView(none, Ui.fillWidth(c, 0));
        list.setEmptyView(none);
        box.addView(list, new LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(c, 260)));
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int d) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int d) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                String q = s.toString().toLowerCase(java.util.Locale.ROOT);
                adapter.clear();
                for (String[] a : all) {
                    if (a[1].toLowerCase(java.util.Locale.ROOT).contains(q)) adapter.add(a);
                }
            }
        });
        final AlertDialog dialog = new AlertDialog.Builder(c).setTitle("Add an app").setView(box)
                .setNegativeButton("Close", null).create();
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                String[] a = adapter.getItem(position);
                append(tile("app", "app", a[0], "name", a[1]));
                dialog.dismiss();
            }
        });
        dialog.show();
    }

    // JSON helpers ------------------------------------------------------------

    private static JSONObject tile(String type, String... fields) {
        JSONObject t = new JSONObject();
        put(t, "type", type);
        for (int i = 0; i + 1 < fields.length; i += 2) put(t, fields[i], fields[i + 1]);
        return t;
    }

    private static void put(JSONObject o, String key, Object value) {
        try {
            o.put(key, value);
        } catch (JSONException e) {
            // keys are never null, so this does not happen
        }
    }

    private static JSONObject emptyPage() {
        JSONObject p = new JSONObject();
        put(p, "tiles", new JSONArray());
        return p;
    }

    private static List<JSONObject> items(JSONArray list) {
        List<JSONObject> out = new ArrayList<JSONObject>();
        for (int i = 0; i < list.length(); i++) {
            JSONObject t = list.optJSONObject(i);
            if (t != null) out.add(t);
        }
        return out;
    }

    private void setTiles(List<JSONObject> items) {
        JSONArray list = new JSONArray();
        for (JSONObject t : items) list.put(t);
        put(pages.optJSONObject(page), "tiles", list);
    }

    private static int indexOf(String[] list, String value) {
        for (int i = 0; i < list.length; i++) if (list[i].equals(value)) return i;
        return -1;
    }

    private static String name(String[] values, String[] names, String value) {
        int k = indexOf(values, value);
        return k < 0 ? value : names[k];
    }

    private void toast(String s) {
        Toast.makeText(getContext(), s, Toast.LENGTH_SHORT).show();
    }
}
