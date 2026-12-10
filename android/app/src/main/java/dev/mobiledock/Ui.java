package dev.mobiledock;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Colors, type and small view factories, in the style of Apple's Human Interface Guidelines.
 * The whole UI is built in code, so it works on every Android version.
 *
 * The color names are semantic, like Apple's: BG is the grouped background, SURFACE a card on it,
 * SURFACE_HI a fill for buttons and tracks, LINE a hairline, TEXT, MUTED and FAINT the label levels.
 * loadTheme sets them for light or dark, and every page reads them when it is built.
 */
final class Ui {
    static int BG, SURFACE, SURFACE_HI, PRESSED, LINE, TEXT, MUTED, FAINT;
    /** System orange: things happening right now, such as recording or a running countdown. */
    static int SIGNAL;
    static int DANGER, GREEN;
    /** Floating glass for navigation: tint, bright rim and shadow. Content never uses it. */
    static int GLASS, GLASS_RIM, SELECTED;
    /** Keycap edges: a light line along the top of a tile and its darker side along the bottom. */
    static int KEY_TOP, KEY_EDGE;
    static boolean DARK = true;
    /** Set from the Appearance page. Everything reads it when it is built. ACCENT is for text and icons. */
    static int ACCENT;
    /** The accent behind white text, such as a filled button. Darker than ACCENT in dark mode. */
    static int FILL;
    static float TILE_SCALE = 1f;
    static boolean LABELS = true;

    /**
     * The type scale. Every label in the app uses one of these four sizes, in sp. Only the Playing title,
     * the idle screen and icon glyphs size themselves to their space.
     */
    static final float TYPE_TITLE = 28, TYPE_BODY = 17, TYPE_LABEL = 15, TYPE_CAPTION = 13;
    /** Spacing steps in dp. Gaps and padding in shared pieces use these. */
    static final int SPACE_XS = 4, SPACE_S = 8, SPACE_M = 12, SPACE_L = 16, SPACE_XL = 24;
    /** Corner radii in dp: icon squares, tiles and keys, cards. Buttons and fields are capsules: half their height. */
    static final float RADIUS_S = 8, RADIUS_M = 14, RADIUS_L = 20;
    /** Pass as an icon color for the neutral icon square. Color is kept for meaning, such as red for Shut down. */
    static final int PLAIN = 0;

    /**
     * The accent colors, light then dark, adjusted for contrast: each one reaches 4.5 to 1 as text on
     * every card and button fill of its mode, the WCAG AA level for normal text. Teal is the app's own
     * color and the default. Blue sits last so saved choices of the other colors keep their index.
     */
    static final int[][] ACCENTS = {
        {0xFF00756A, 0xFF2DD4BF}, {0xFF1F7836, 0xFF30D158}, {0xFF5A4EF5, 0xFF7C8AFF}, {0xFFA74F00, 0xFFFF9230},
        {0xFFD30028, 0xFFFF5677}, {0xFF0069C4, 0xFF0D96FF},
    };
    static final String[] ACCENT_NAMES = {"Teal", "Green", "Indigo", "Orange", "Pink", "Blue"};
    static final float[] TILE_SCALES = {0.85f, 1f, 1.2f};
    static final String[] TILE_SCALE_NAMES = {"Small", "Normal", "Large"};
    static final String PREF_THEME = "theme";  // 0 automatic, 1 light, 2 dark
    static final String[] THEME_NAMES = {"Automatic", "Light", "Dark"};

    private static Typeface regular, semibold, bold;

    /** Loads Inter once. Without the font files the system font is used, so nothing breaks. */
    static void init(Context c) {
        if (regular != null) return;
        try {
            regular = Typeface.createFromAsset(c.getAssets(), "fonts/Inter-Regular.ttf");
            semibold = Typeface.createFromAsset(c.getAssets(), "fonts/Inter-SemiBold.ttf");
            bold = Typeface.createFromAsset(c.getAssets(), "fonts/Inter-Bold.ttf");
        } catch (RuntimeException e) {
            regular = Typeface.DEFAULT;
            semibold = Typeface.DEFAULT_BOLD;
            bold = Typeface.DEFAULT_BOLD;
        }
    }

    static Typeface regular() {
        return regular != null ? regular : Typeface.DEFAULT;
    }

    static Typeface semibold() {
        return semibold != null ? semibold : Typeface.DEFAULT_BOLD;
    }

    static Typeface bold() {
        return bold != null ? bold : Typeface.DEFAULT_BOLD;
    }

    /** Dark on Android 9 and older, where the phone has no dark mode setting to follow. */
    static boolean systemDark(Context c) {
        if (android.os.Build.VERSION.SDK_INT < 29) return true;
        int night = c.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
        return night != android.content.res.Configuration.UI_MODE_NIGHT_NO;
    }

    static void loadTheme(Context c, android.content.SharedPreferences p) {
        init(c);
        int mode = p.getInt(PREF_THEME, 0);
        DARK = mode == 2 || (mode == 0 && systemDark(c));
        if (DARK) {
            BG = 0xFF000000; SURFACE = 0xFF1C1C1E; SURFACE_HI = 0xFF2C2C2E; PRESSED = 0xFF3A3A3C;
            LINE = 0xFF38383A; TEXT = 0xFFFFFFFF; MUTED = 0xFF98989F; FAINT = 0xFF636366;
            SIGNAL = 0xFFFF9230; DANGER = 0xFFFF595C; GREEN = 0xFF30D158;
            GLASS = 0xD82C2C30; GLASS_RIM = 0x24FFFFFF; SELECTED = 0x22FFFFFF;
            KEY_TOP = 0xFF48484A; KEY_EDGE = 0xFF0E0E10;
        } else {
            BG = 0xFFF2F2F7; SURFACE = 0xFFFFFFFF; SURFACE_HI = 0xFFE9E9EE; PRESSED = 0xFFD1D1D6;
            LINE = 0xFFC6C6C8; TEXT = 0xFF000000; MUTED = 0xFF68686C; FAINT = 0xFFAEAEB2;
            SIGNAL = 0xFFA74F00; DANGER = 0xFFD40004; GREEN = 0xFF34C759;
            GLASS = 0xD8FAFAFC; GLASS_RIM = 0x99FFFFFF; SELECTED = 0x16000000;
            KEY_TOP = 0xFFFFFFFF; KEY_EDGE = 0xFFC7C7CC;
        }
        int a = Math.max(0, Math.min(ACCENTS.length - 1, p.getInt("accent", 0)));
        ACCENT = ACCENTS[a][DARK ? 1 : 0];
        FILL = fillFor(ACCENT);
        TILE_SCALE = TILE_SCALES[Math.max(0, Math.min(TILE_SCALES.length - 1, p.getInt("tile_scale", 1)))];
        LABELS = p.getBoolean("labels", true);
    }

    /** The accent, a little darker, for the pressed state. */
    static int accentPressed() {
        return android.graphics.Color.rgb(android.graphics.Color.red(FILL) * 4 / 5,
                android.graphics.Color.green(FILL) * 4 / 5, android.graphics.Color.blue(FILL) * 4 / 5);
    }

    /** The color made darker in small steps until white text on it reaches 4.5 to 1. */
    static int fillFor(int color) {
        int c = color;
        while (contrast(0xFFFFFFFF, c) < 4.5) {
            c = android.graphics.Color.rgb(android.graphics.Color.red(c) * 19 / 20,
                    android.graphics.Color.green(c) * 19 / 20, android.graphics.Color.blue(c) * 19 / 20);
        }
        return c;
    }

    /** WCAG contrast ratio of two opaque colors, from 1 to 21. */
    static double contrast(int a, int b) {
        double la = luminance(a), lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static double luminance(int color) {
        return 0.2126 * channel(android.graphics.Color.red(color)) + 0.7152 * channel(android.graphics.Color.green(color))
                + 0.0722 * channel(android.graphics.Color.blue(color));
    }

    private static double channel(int v) {
        double c = v / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    /** Text on the accent. Apple uses white on every system color. */
    static int onAccent() {
        return 0xFFFFFFFF;
    }

    /** The grouped background. Flat, like iOS: depth comes from cards and the floating sidebar. */
    static Drawable background(Context c) {
        GradientDrawable base = new GradientDrawable();
        base.setColor(BG);
        return base;
    }

    /** Apple's system colors (light values) for placeholder icons, picked from the name. */
    static final int[] TILE_COLORS = {
        0xFF0088FF, 0xFFCB30E0, 0xFFFF383C, 0xFFFF8D28, 0xFF34C759, 0xFF00C0E8, 0xFFFF2D55, 0xFF6155F5,
    };

    private Ui() {
    }

    /** A tablet gets the full sidebar and wider layouts. Phones get the icon rail. */
    static boolean tablet(Context c) {
        android.util.DisplayMetrics m = c.getResources().getDisplayMetrics();
        return !Rules.useRail((int) (Math.min(m.widthPixels, m.heightPixels) / m.density));
    }

    static int dp(Context c, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    static GradientDrawable rounded(Context c, int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    static Drawable pressable(Context c, int color, int pressed, float radiusDp) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[] {android.R.attr.state_pressed}, rounded(c, pressed, radiusDp));
        s.addState(new int[] {android.R.attr.state_selected}, rounded(c, FILL, radiusDp));
        s.addState(new int[] {}, rounded(c, color, radiusDp));
        return s;
    }

    static TextView text(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(regular());
        return t;
    }

    /** Text in Inter SemiBold, for headlines, buttons and the selected row. */
    static TextView strong(Context c, String s, float sp, int color) {
        TextView t = text(c, s, sp, color);
        t.setTypeface(semibold());
        return t;
    }

    /**
     * Labels inside fixed-size tiles grow with the system text size up to 15 percent, then end in "…".
     * Without the cap, large text would cut words in half.
     */
    static void fitLabel(TextView t, float sp) {
        android.util.DisplayMetrics m = t.getResources().getDisplayMetrics();
        float scale = Math.min(t.getResources().getConfiguration().fontScale, 1.15f);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp * m.density * scale);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
    }

    /** The page title: bold, left aligned. Large text makes it at most 15 percent bigger. */
    static TextView title(Context c, String s) {
        TextView t = text(c, s, TYPE_TITLE, TEXT);
        t.setTypeface(bold());
        fitLabel(t, TYPE_TITLE);
        t.setPadding(dp(c, 4), 0, 0, dp(c, 2));
        return t;
    }

    /**
     * The row at the top of a page: the title on the left, at the same place on every page.
     * Buttons or a switch can follow it. The row has no margins, so the title never moves.
     */
    static LinearLayout pageHeader(Context c, String s) {
        LinearLayout row = row(c);
        row.setMinimumHeight(dp(c, 44));
        row.addView(title(c, s));
        return row;
    }

    /**
     * A cell in a row of equal cells: an 8 dp gap between cells and none at the outer edges,
     * so the row lines up with the cards above and below it. Every row of a grid uses the same pattern,
     * so the columns line up too.
     */
    static LinearLayout.LayoutParams cell(Context c, int col, int cols, int height) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, height, 1f);
        int m = dp(c, 4);
        lp.setMargins(col == 0 ? 0 : m, m, col == cols - 1 ? 0 : m, m);
        return lp;
    }

    /** Section header above a grouped card, in sentence case: "Volume mixer". */
    static TextView header(Context c, String s) {
        TextView t = strong(c, s, TYPE_LABEL, TEXT);
        t.setPadding(dp(c, SPACE_L), dp(c, SPACE_M), dp(c, SPACE_L), dp(c, 6));
        return t;
    }

    /** A grouped list card: rows inside are separated by hairlines that start after the icon. */
    static LinearLayout card(Context c) {
        LinearLayout l = column(c);
        l.setBackground(rounded(c, SURFACE, RADIUS_L));
        return l;
    }

    /** A hairline between rows of a card, inset from the left like iOS. */
    static View hairline(Context c, int insetDp) {
        View v = new View(c);
        v.setBackgroundColor(LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1);
        lp.leftMargin = dp(c, insetDp);
        v.setLayoutParams(lp);
        return v;
    }

    /**
     * A rounded square with a line icon. PLAIN gives the neutral square: a gray fill and an icon in the text
     * color. Any other color fills the square and the icon turns white. Use a color only when it means
     * something, such as red for Shut down.
     */
    static View iconTile(Context c, Icon.Kind kind, int color) {
        ImageView v = new ImageView(c);
        v.setImageDrawable(new Icon(kind, color == PLAIN ? TEXT : 0xFFFFFFFF, true));
        int p = dp(c, 4);  // the glyph fills about 60 percent of the square
        v.setPadding(p, p, p, p);
        v.setBackground(rounded(c, color == PLAIN ? SURFACE_HI : color, RADIUS_S));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(c, 30), dp(c, 30));
        lp.rightMargin = dp(c, 12);
        v.setLayoutParams(lp);
        return v;
    }

    /**
     * One row of a grouped card: optional icon tile, label, then a value, a chevron or any view at the end.
     * Rows are at least 44 dp tall, Apple's minimum touch target.
     */
    static LinearLayout listRow(Context c, Icon.Kind kind, int tileColor, String label, View end) {
        LinearLayout row = row(c);
        row.setMinimumHeight(dp(c, 48));
        row.setPadding(dp(c, 12), dp(c, 4), dp(c, 14), dp(c, 4));
        if (kind != null) row.addView(iconTile(c, kind, tileColor));
        else row.setPadding(dp(c, 16), dp(c, 4), dp(c, 14), dp(c, 4));
        TextView t = text(c, label, TYPE_BODY, TEXT);
        row.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (end != null) row.addView(end);
        return row;
    }

    /** Gray value text at the end of a row, such as "Automatic". */
    static TextView value(Context c, String s) {
        TextView t = text(c, s, TYPE_BODY, MUTED);
        t.setPadding(dp(c, 8), 0, 0, 0);
        return t;
    }

    /** A chevron at the end of a row that opens something. */
    static View chevron(Context c) {
        ImageView v = new ImageView(c);
        v.setImageDrawable(new Icon(Icon.Kind.CHEVRON, FAINT));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(c, 14), dp(c, 14));
        lp.leftMargin = dp(c, 8);
        v.setLayoutParams(lp);
        return v;
    }

    /** Makes a whole row pressable, with the iOS gray highlight. */
    static void pressableRow(Context c, View row, View.OnClickListener click) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[] {android.R.attr.state_pressed}, new android.graphics.drawable.ColorDrawable(PRESSED));
        s.addState(new int[] {}, new android.graphics.drawable.ColorDrawable(0x00000000));
        row.setBackground(s);
        row.setClickable(true);
        row.setOnClickListener(click);
    }

    /** iOS 26 buttons are capsules: gray fill with accent text, or the accent fill for the main action. */
    static Button button(Context c, String label) {
        Button b = new Button(c);
        b.setText(label);
        b.setTextColor(ACCENT);
        b.setAllCaps(false);
        b.setTypeface(semibold());
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, TYPE_BODY);
        b.setBackground(pressable(c, SURFACE_HI, PRESSED, 24));
        b.setMinHeight(dp(c, 44));
        b.setMinimumHeight(dp(c, 44));
        b.setPadding(dp(c, 18), 0, dp(c, 18), 0);
        // Flat like the rest of the app: no raised shadow in light mode.
        if (android.os.Build.VERSION.SDK_INT >= 21) b.setStateListAnimator(null);
        Kit.springy(b);
        return b;
    }

    /** A key on the touchpad or keyboard pages: smaller text on one line, so rows of keys fit. */
    static Button keyButton(Context c, String label) {
        Button b = button(c, label);
        // White on the accent while a modifier such as Ctrl is held down.
        b.setTextColor(new android.content.res.ColorStateList(
                new int[][] {{android.R.attr.state_selected}, {}}, new int[] {0xFFFFFFFF, TEXT}));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, TYPE_LABEL);
        b.setSingleLine(true);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setBackground(tileBackground(c));
        b.setPadding(dp(c, 6), 0, dp(c, 6), 0);
        return b;
    }

    /**
     * The one tile material, a keycap: a card-colored face with a light top edge and a darker side below.
     * Pressed, the face darkens and sinks 1 dp, so the dark edge shows at the top instead.
     */
    static Drawable tileBackground(Context c) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[] {android.R.attr.state_pressed}, keycap(c, PRESSED, true));
        s.addState(new int[] {android.R.attr.state_selected}, keycap(c, FILL, false));
        s.addState(new int[] {}, keycap(c, SURFACE, false));
        return s;
    }

    /** One keycap face. Tiles that show values, such as volume and stats, use it without the pressed state. */
    static Drawable keycap(Context c, int face, boolean down) {
        android.graphics.drawable.LayerDrawable l = new android.graphics.drawable.LayerDrawable(new Drawable[] {
            rounded(c, KEY_EDGE, RADIUS_M), rounded(c, down ? KEY_EDGE : KEY_TOP, RADIUS_M), rounded(c, face, RADIUS_M),
        });
        int one = dp(c, 1), two = dp(c, 2);
        if (down) {
            l.setLayerInset(2, 0, two, 0, one);
        } else {
            l.setLayerInset(1, 0, 0, 0, two);
            l.setLayerInset(2, 0, one, 0, two);
        }
        return l;
    }

    /**
     * A tile: an optional icon over its label, on the tile material. Apps, Shortcuts, Controls and the keys
     * on Functions all use this material, so every pressable square in the app looks and moves the same.
     * Without an icon the label is bold and may take two lines, like a shortcut.
     */
    static LinearLayout tile(Context c, Icon.Kind kind, String label, View.OnClickListener click) {
        LinearLayout t = column(c);
        t.setGravity(Gravity.CENTER);
        int p = dp(c, SPACE_S);
        t.setPadding(p, p, p, p);
        t.setBackground(tileBackground(c));
        t.setClickable(true);
        t.setOnClickListener(click);
        t.setContentDescription(label);
        Kit.springy(t);
        if (kind != null) {
            ImageView icon = new ImageView(c);
            icon.setImageDrawable(new Icon(kind, TEXT));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(c, 26), dp(c, 26));
            ilp.bottomMargin = dp(c, SPACE_S);
            t.addView(icon, ilp);
        }
        TextView name = kind != null ? text(c, label, TYPE_CAPTION, TEXT) : strong(c, label, TYPE_LABEL, TEXT);
        fitLabel(name, kind != null ? TYPE_CAPTION : TYPE_LABEL);
        name.setSingleLine(false);
        name.setMaxLines(2);  // "Show desktop" and "Zoom to selection" wrap instead of ending in "…"
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setGravity(Gravity.CENTER);
        // Room for two lines under an icon, so icons sit at the same height whether the label wraps or not.
        if (kind != null) name.setMinLines(2);
        t.addView(name, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        return t;
    }

    static Button accentButton(Context c, String label) {
        Button b = button(c, label);
        b.setBackground(pressable(c, FILL, accentPressed(), 24));
        b.setTextColor(onAccent());
        return b;
    }

    /** Apple's search field: a gray capsule with a magnifier and gray placeholder text. */
    static void searchField(Context c, android.widget.EditText field, String hint) {
        field.setHint(hint);
        field.setSingleLine(true);
        field.setTextColor(TEXT);
        field.setHintTextColor(MUTED);
        field.setTypeface(regular());
        field.setTextSize(TypedValue.COMPLEX_UNIT_SP, TYPE_BODY);
        field.setBackground(rounded(c, SURFACE_HI, 22));
        Icon glass = new Icon(Icon.Kind.SEARCH, MUTED);
        int s = dp(c, 17);
        glass.setBounds(0, 0, s, s);
        field.setCompoundDrawables(glass, null, null, null);
        field.setCompoundDrawablePadding(dp(c, 8));
        field.setPadding(dp(c, 14), 0, dp(c, 14), 0);
        field.setMinHeight(dp(c, 44));
    }

    /** Fills a selected button of a choice with the accent, like a picked option. */
    static void markChosen(Button b) {
        b.setBackground(pressable(b.getContext(), FILL, accentPressed(), 24));
        b.setTextColor(onAccent());
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams weight(float w) {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, w);
    }

    static LinearLayout.LayoutParams wrap(Context c, int marginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        int m = dp(c, marginDp);
        lp.setMargins(m, m, m, m);
        return lp;
    }

    static LinearLayout.LayoutParams fillWidth(Context c, int marginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        int m = dp(c, marginDp);
        lp.setMargins(m, m, m, m);
        return lp;
    }

    static View spacer(Context c) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(0, 0, 1f));
        return v;
    }

    /** Round or rounded icon button. Use a radius of half the size for a circle. */
    static ImageView iconButton(Context c, Icon.Kind kind, int sizeDp, int bg, int pressed, int iconColor) {
        ImageView b = new ImageView(c);
        b.setImageDrawable(new Icon(kind, iconColor));
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int pad = dp(c, sizeDp * 0.22f);
        b.setPadding(pad, pad, pad, pad);
        b.setBackground(pressable(c, bg, pressed, sizeDp / 2f));
        b.setClickable(true);
        b.setFocusable(true);
        b.setContentDescription(spoken(kind));  // screen readers read this, since the button has no text
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        Kit.springy(b);
        return b;
    }

    /** What a screen reader says for an icon-only button. Callers can set a more specific text. */
    static String spoken(Icon.Kind kind) {
        switch (kind) {
            case PLAY: return "Play";
            case PAUSE: return "Pause";
            case PREV: return "Previous track";
            case NEXT: return "Next track";
            case SHUFFLE: return "Shuffle";
            case REPEAT: return "Repeat all";
            case REPEAT_ONE: return "Repeat one";
            case VOL_DOWN: return "Volume down";
            case VOL_UP: return "Volume up";
            case MUTE: return "Mute";
            case BACK: return "Back";
            case PLUS: return "Add";
            case REFRESH: return "Refresh";
            case EXPAND: return "Fullscreen";
            case SHRINK: return "Exit fullscreen";
            case GRIP: return "Arrange apps";
            case BACK5: return "Back 5 seconds";
            case SEARCH: return "Search";
            case FORWARD5: return "Forward 5 seconds";
            default: return kind.name().toLowerCase(java.util.Locale.US).replace('_', ' ');
        }
    }

    /** Plain icon button with no fill until pressed. */
    static ImageView flatIcon(Context c, Icon.Kind kind, int sizeDp) {
        return iconButton(c, kind, sizeDp, 0x00000000, SELECTED, TEXT);
    }

    static String initials(String name) {
        String[] words = name.trim().split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (String w : words) {
            if (w.length() > 0 && Character.isLetterOrDigit(w.charAt(0))) sb.append(Character.toUpperCase(w.charAt(0)));
            if (sb.length() == 2) break;
        }
        return sb.length() == 0 ? "?" : sb.toString();
    }

    static int colorFor(String key) {
        return TILE_COLORS[(key.hashCode() & 0x7FFFFFFF) % TILE_COLORS.length];
    }
}
