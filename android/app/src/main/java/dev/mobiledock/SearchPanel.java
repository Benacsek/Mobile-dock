package dev.mobiledock;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.text.InputType;
import android.util.Base64;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Search on the PC: type once, and a preset sends it to YouTube, Google, the app in front or Windows.
 * Auto lets the PC decide: a keyword like "yt lofi", a site name, the app in front, then the default.
 * Presets are made on the PC. This page only sends the text and the chosen preset's id.
 */
final class SearchPanel extends LinearLayout {
    private static final String PREF_RECENT = "search_recent";
    private static final int MAX_RECENT = 10;

    private final DockClient client;
    private final SharedPreferences prefs;
    private final EditText field;
    private final LinearLayout chips, recent;
    private final TextView clearAll;
    private final List<View> chipViews = new ArrayList<View>();
    private final Map<String, Bitmap> icons = new HashMap<String, Bitmap>();
    private String chosen = "";  // "" is Auto
    private static final String PREF_LIVE = "search_live";
    private static final String HINT_SEARCH = "Search the web or your PC";
    private static final String HINT_TYPE = "Write here. It appears on the PC as you type.";
    // Type mode is always live: the box is mirrored to the PC as you write. sent is what the PC has from us so far.
    private final LinearLayout mode, top, headRow;
    private final View chipScroll, recentScroll;
    private final android.graphics.drawable.Drawable glass;
    private final Button go;
    private boolean live, ignore;
    private String sent = "";
    // Two-way Type. sync is what the PC said about its focused box: both, one, hidden or none.
    // pcText is the text that box holds as far as the phone knows. The PC wins when the two disagree.
    private static final long QUIET_MS = 400;
    private final TextView fieldLine;
    private String sync = "none", pcText = "";
    private boolean active, watching;
    private int inFlight;
    private long typedAt;
    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            if (!watching) return;
            if (busy()) {
                refreshLater();
                return;
            }
            client.request("type.state", null, new DockClient.Callback() {
                @Override
                public void done(JSONObject r) {
                    if (r.optBoolean("ok") && watching) onState(r);
                }
            });
        }
    };

    SearchPanel(Context c, DockClient client) {
        super(c);
        this.client = client;
        prefs = WatchService.prefs(c);
        setOrientation(VERTICAL);

        // Search and Type are two modes of one page. Each shows only the controls it uses.
        // No title: the rail already says Search, so the switch leads the page as on Touch and PC.
        LinearLayout header = Ui.row(c);
        header.setMinimumHeight(Ui.dp(c, 44));
        mode = Kit.compactSegmented(c, new String[] {"Search", "Type"}, 0, new Kit.OnPick() {
            @Override
            public void picked(int index) {
                setLive(index == 1);
                // The controls of the new mode fade in, like a new page.
                Kit.enter(top);
                if (index == 0) {
                    Kit.enter(chipScroll);
                    Kit.enter(headRow);
                    Kit.enter(recentScroll);
                }
            }
        });
        mode.setContentDescription("Search or type on the PC");
        header.addView(mode, new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(c, 44)));
        addView(header, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        top = Ui.row(c);
        field = new EditText(c);
        Ui.searchField(c, field, HINT_SEARCH);
        glass = field.getCompoundDrawables()[0];
        field.setInputType(InputType.TYPE_CLASS_TEXT);
        field.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int action, KeyEvent e) {
                if (live) enter();  // only on keyboards that still show Go. Return makes a new line in Type.
                else run(field.getText().toString(), chosen);
                return true;
            }
        });
        field.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
                if (!live || ignore) return;
                if ("both".equals(sync)) push(s.toString());
                else mirror(s.toString());
            }
        });
        top.addView(field, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        // Send, in Type mode only: Enter on the PC, which sends a chat message.
        // It sits beside the box at the top, so the phone keyboard never covers it.
        // Search mode has no button: the keyboard's Go key searches, as in Safari.
        go = Ui.accentButton(c, "Send");
        go.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (live) enter();
                else run(field.getText().toString(), chosen);
            }
        });
        LayoutParams glp = new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(c, 44));
        glp.leftMargin = Ui.dp(c, 8);
        top.addView(go, glp);
        // Type only: which PC box the text goes to, and whether changes there come back here.
        fieldLine = Ui.text(c, "", Ui.TYPE_CAPTION, Ui.MUTED);
        fieldLine.setPadding(Ui.dp(c, 16), 0, Ui.dp(c, 16), 0);
        addView(fieldLine, below(c));
        addView(top, below(c));

        // Search mode only: the presets, then Recent.
        HorizontalScrollView scroll = new HorizontalScrollView(c);
        scroll.setHorizontalScrollBarEnabled(false);
        Kit.fadeSideEdges(scroll);  // a chip cut at the edge fades out, so it reads as more to scroll, not a bug
        chips = Ui.row(c);
        scroll.addView(chips);
        chipScroll = scroll;
        addView(scroll, below(c));

        // Recent and Clear share one text baseline. Clear is 48 dp tall, the minimum touch target.
        headRow = Ui.row(c);
        headRow.setGravity(Gravity.TOP);
        TextView head = Ui.header(c, "Recent");
        headRow.addView(head);
        headRow.addView(Ui.spacer(c));
        clearAll = Ui.text(c, "Clear", Ui.TYPE_LABEL, Ui.ACCENT);
        clearAll.setGravity(Gravity.CENTER);
        clearAll.setClickable(true);
        clearAll.setBackground(Ui.pressable(c, 0x00000000, Ui.SELECTED, Ui.RADIUS_M));
        clearAll.setPadding(Ui.dp(c, 12), 0, Ui.dp(c, 12), 0);
        clearAll.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                save(new ArrayList<String>());
                toast("Recent searches cleared");
            }
        });
        headRow.addView(clearAll, new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(c, 48)));
        addView(headRow, Ui.fillWidth(c, 0));
        ScrollView rs = new ScrollView(c);
        recent = Ui.column(c);
        rs.addView(recent);
        recentScroll = rs;
        addView(rs, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
        showRecent();
        setLive(prefs.getBoolean(PREF_LIVE, false));
    }

    /** A full-width row under the one above, 8 dp apart. */
    private static LayoutParams below(Context c) {
        LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(c, 8);
        return lp;
    }

    /** Reloads the presets from the PC. Called when the page opens and when the PC's presets change. */
    void load() {
        client.request("search.presets", null, new DockClient.Callback() {
            @Override
            public void done(JSONObject r) {
                if (r.optBoolean("ok")) showChips(r.optJSONArray("presets"));
            }
        });
    }

    private void showChips(JSONArray presets) {
        Context c = getContext();
        chips.removeAllViews();
        chipViews.clear();
        chips.addView(chip(c, "", "Auto", "", null));
        for (int i = 0; presets != null && i < presets.length(); i++) {
            JSONObject p = presets.optJSONObject(i);
            if (p != null) {
                chips.addView(chip(c, p.optString("id"), p.optString("name"), p.optString("keyword"),
                        p.optString("icon_rev")));
            }
        }
        select(chosen);
    }

    /** Icon and name. Long press puts the keyword in the box, as a reminder of the shortcut. */
    private View chip(final Context c, final String id, String name, final String keyword, String rev) {
        LinearLayout chip = Ui.row(c);
        chip.setTag(id);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setClickable(true);
        Kit.springy(chip);
        chip.setPadding(Ui.dp(c, 6), 0, Ui.dp(c, 6), 0);
        chip.setContentDescription(name);
        // Every icon sits in the same gray tile, so site icons, line icons and letters look alike.
        FrameLayout box = new FrameLayout(c);
        box.setBackground(Ui.rounded(c, Ui.SURFACE_HI, Ui.RADIUS_S));
        int s = Ui.dp(c, 32), in = Ui.dp(c, 5);
        TextView letters = Ui.strong(c, id.length() == 0 ? "" : Ui.initials(name), Ui.TYPE_CAPTION, Ui.TEXT);
        letters.setGravity(Gravity.CENTER);
        box.addView(letters, new FrameLayout.LayoutParams(s, s));
        ImageView image = new ImageView(c);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setPadding(in, in, in, in);
        if (id.length() == 0) image.setImageDrawable(new Icon(Icon.Kind.SEARCH, Ui.ACCENT));
        else image.setVisibility(GONE);
        box.addView(image, new FrameLayout.LayoutParams(s, s));
        chip.addView(box, new LayoutParams(s, s));
        TextView label = Ui.text(c, name, Ui.TYPE_LABEL, Ui.TEXT);
        label.setSingleLine(true);
        label.setPadding(Ui.dp(c, 8), 0, 0, 0);
        chip.addView(label);
        chip.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                select(id);
            }
        });
        chip.setOnLongClickListener(new OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                if (keyword.length() > 0) {
                    field.setText(keyword + " ");
                    field.setSelection(field.getText().length());
                }
                return true;
            }
        });
        if (id.length() > 0) loadIcon(id, rev, image);
        LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(c, 44));
        lp.rightMargin = Ui.dp(c, 8);
        chip.setLayoutParams(lp);
        chipViews.add(chip);
        return chip;
    }

    private void select(String id) {
        chosen = id;
        for (View v : chipViews) {
            boolean on = id.equals(v.getTag());
            // Capsules like iOS scope buttons: the chosen one tinted with the accent.
            v.setBackground(Ui.rounded(getContext(), on ? (Ui.ACCENT & 0x00FFFFFF) | 0x33000000 : Ui.SURFACE, 22));
            TextView label = (TextView) ((LinearLayout) v).getChildAt(1);
            label.setTypeface(on ? Ui.semibold() : Ui.regular());
            label.setTextColor(on ? Ui.ACCENT : Ui.TEXT);
            // Only the chosen engine shows its name, so every engine fits on one line without scrolling.
            label.setVisibility(on ? VISIBLE : GONE);
            v.setPadding(v.getPaddingLeft(), 0, Ui.dp(getContext(), on ? 14 : 6), 0);
        }
    }

    /** Icons come from the PC: the site's own icon, the app's icon, your picture, or a line icon. */
    private void loadIcon(final String id, String rev, final ImageView view) {
        final String key = id + "/" + rev;
        Bitmap cached = icons.get(key);
        if (cached != null) {
            show(view, cached);
            return;
        }
        client.request("search.icon", DockClient.args("id", id), new DockClient.Callback() {
            @Override
            public void done(JSONObject r) {
                if (!r.optBoolean("ok")) return;
                String png = r.optString("png", "");
                if (png.length() > 0) {
                    try {
                        byte[] data = Base64.decode(png, Base64.DEFAULT);
                        Bitmap bmp = BitmapFactory.decodeByteArray(data, 0, data.length);
                        if (bmp != null) {
                            bmp = IconCache.shape(bmp);
                            icons.put(key, bmp);
                            show(view, bmp);
                        }
                    } catch (IllegalArgumentException ignored) {
                        // keep the letters
                    }
                    return;
                }
                Icon.Kind kind = builtin(r.optString("builtin", ""));
                if (kind != null) {
                    view.setImageDrawable(new Icon(kind, Ui.TEXT));
                    reveal(view);
                }
            }
        });
    }

    private static Icon.Kind builtin(String name) {
        if ("search".equals(name)) return Icon.Kind.SEARCH;
        if ("globe".equals(name)) return Icon.Kind.GLOBE;
        if ("pin".equals(name)) return Icon.Kind.PIN;
        if ("windows".equals(name)) return Icon.Kind.APPS;
        return null;
    }

    private static void show(ImageView view, Bitmap bmp) {
        view.setImageBitmap(bmp);
        reveal(view);
    }

    /** Shows the icon and hides the letters under it, which would show through a see-through icon. */
    private static void reveal(ImageView view) {
        view.setVisibility(VISIBLE);
        ((FrameLayout) view.getParent()).getChildAt(0).setVisibility(INVISIBLE);
    }

    private void run(final String text, String preset) {
        if (text.trim().length() == 0) {
            toast("Type something to search for");
            return;
        }
        client.request("search.run", DockClient.args("text", text.trim(), "preset", preset), new DockClient.Callback() {
            @Override
            public void done(JSONObject r) {
                if (!r.optBoolean("ok")) {
                    toast(r.optString("error", "Search failed"));
                    return;
                }
                toast(r.optString("did", "Done"));
                remember(text.trim());
                field.setText("");
            }
        });
    }

    /**
     * Type mode: what you write appears on the PC at once. The box fills the page with Send beside it,
     * and the presets and Recent hide. The keyboard's return key starts a new line. Search mode is the box, the presets and Recent.
     */
    void setLive(boolean on) {
        live = on;
        prefs.edit().putBoolean(PREF_LIVE, on).commit();
        Kit.choose(mode, on ? 1 : 0);
        // Type: several lines, and the phone keyboard's return key starts a new line, sent to the PC as Shift+Enter.
        field.setSingleLine(!on);
        field.setInputType(on ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES : InputType.TYPE_CLASS_TEXT);
        field.setMaxLines(on ? Integer.MAX_VALUE : 1);
        field.setMinHeight(Ui.dp(getContext(), 44));  // setSingleLine resets it to one line of text
        field.setGravity(on ? Gravity.TOP | Gravity.START : Gravity.CENTER_VERTICAL | Gravity.START);
        int pad = on ? Ui.dp(getContext(), 12) : 0;
        field.setPadding(Ui.dp(getContext(), 14), pad, Ui.dp(getContext(), 14), pad);
        // No magnifier while typing: nothing is searched.
        field.setCompoundDrawables(on ? null : glass, null, null, null);
        field.setHint(on ? HINT_TYPE : HINT_SEARCH);
        field.setLayoutParams(new LayoutParams(0, on ? LayoutParams.MATCH_PARENT : LayoutParams.WRAP_CONTENT, 1f));
        LayoutParams tlp = below(getContext());
        if (on) {
            tlp.height = 0;
            tlp.weight = 1f;
        }
        top.setLayoutParams(tlp);
        top.setGravity(on ? Gravity.TOP : Gravity.CENTER_VERTICAL);  // Send stays at the top of the tall box
        go.setVisibility(on ? VISIBLE : GONE);
        chipScroll.setVisibility(on ? GONE : VISIBLE);
        headRow.setVisibility(on ? GONE : VISIBLE);
        recentScroll.setVisibility(on ? GONE : VISIBLE);
        fieldLine.setVisibility(on ? VISIBLE : GONE);
        clearBox();  // the PC's own text, if it can be read, fills the box once the PC answers
        updateWatch();
    }

    /** The Search page is open or closed. The PC reads its text box only while Type is open on screen. */
    void setActive(boolean on) {
        active = on;
        updateWatch();
    }

    /** The PC forgot the old connection, so ask again if Type is open. */
    void reconnected() {
        watching = false;
        updateWatch();
    }

    private void updateWatch() {
        final boolean want = active && live && client.isConnected();
        if (want == watching) return;
        watching = want;
        sync = "none";
        if (!want) {
            removeCallbacks(refresh);
            client.fire("type.watch", DockClient.args("on", false));
            return;
        }
        showSync("none", "");
        client.request("type.watch", DockClient.args("on", true), new DockClient.Callback() {
            @Override
            public void done(JSONObject r) {
                if (!watching) return;
                if (r.optBoolean("ok")) onState(r);
                else showSync("one", "");  // a PC app from before two-way Type: typing still works one way
            }
        });
    }

    /** The PC sent its box because it changed there. */
    void onTypeEvent(JSONObject e) {
        if (watching) onState(e);
    }

    /** What the PC says about its focused box: its kind and, for both, its text. */
    private void onState(JSONObject r) {
        String was = sync;
        showSync(r.optString("sync", "one"), r.optString("field", ""));
        if (!"both".equals(sync)) {
            // The box you were editing lost focus, or the new one can't be read: start fresh.
            if ("both".equals(was)) clearBox();
            return;
        }
        String text = r.optString("text", "");
        if (!"both".equals(was)) {  // a readable box just got focus: its text fills the phone box
            pcText = text;
            show(text);
            return;
        }
        if (text.equals(pcText) && text.equals(field.getText().toString())) return;
        if (busy()) {  // never change the box under your fingers: look again once you pause
            refreshLater();
            return;
        }
        pcText = text;
        show(text);
    }

    private boolean busy() {
        return inFlight > 0 || android.os.SystemClock.uptimeMillis() - typedAt < QUIET_MS;
    }

    private void refreshLater() {
        removeCallbacks(refresh);
        postDelayed(refresh, QUIET_MS + 50);
    }

    /** Puts the PC text in the box. The cursor keeps its place in the text around it. */
    private void show(String text) {
        String old = field.getText().toString();
        if (old.equals(text)) return;
        int caret = Rules.keepCaret(old, text, field.getSelectionEnd());
        ignore = true;
        field.setText(text);
        field.setSelection(Math.min(caret, field.getText().length()));
        ignore = false;
    }

    /** Sends your change as one replacement of what the PC box holds. */
    private void push(String now) {
        if (now.length() > 2000) now = now.substring(0, 2000);
        Object[] edit = Rules.replaceEdit(pcText, now);
        if (edit == null) return;
        typedAt = android.os.SystemClock.uptimeMillis();
        inFlight++;
        String base = pcText;
        pcText = now;  // the next change builds on this one before the PC answers
        client.request("type.edit", DockClient.args("start", edit[0], "end", edit[1], "text", edit[2], "base", base),
                new DockClient.Callback() {
                    @Override
                    public void done(JSONObject r) {
                        inFlight = Math.max(0, inFlight - 1);
                        if (!watching || r.optBoolean("applied")) return;
                        if (!r.optBoolean("ok")) {
                            showSync("one", "");
                            return;
                        }
                        // The PC changed first, so its text wins.
                        pcText = r.optString("text", "");
                        if (inFlight == 0) {
                            typedAt = 0;
                            onState(r);
                            show(pcText);
                        } else {
                            refreshLater();
                        }
                    }
                });
    }

    /** The line above the box: where the text goes, and whether PC changes come back. */
    private void showSync(String kind, String name) {
        sync = kind;
        String where = name.length() > 0 ? "Typing in " + name + ". " : "";
        if ("both".equals(kind)) fieldLine.setText(where + "Changes on the PC show here too.");
        else if ("hidden".equals(kind)) fieldLine.setText("Password box. What you type goes to the PC. Its text stays hidden.");
        else if ("none".equals(kind)) fieldLine.setText("Click a text box on the PC. What you write goes where its cursor is.");
        else fieldLine.setText(where + "One way: this box can't be read, so changes on the PC don't show here.");
    }

    /** CI only: sample text in the box, not sent anywhere, to picture Live with two lines. */
    void demoText(String text) {
        showSync("both", "Discord, Message #general");
        ignore = true;
        field.setText(text);
        ignore = false;
    }

    /** Sends what changed. A line break goes as Shift+Enter, which starts a new line in a chat without sending. */
    private void mirror(String now) {
        if (now.length() > 2000) now = now.substring(0, 2000);
        Object[] edit = Rules.liveEdit(sent, now);
        for (int i = 0; i < (Integer) edit[0]; i++) {
            client.fire("input.key", DockClient.args("key", "backspace", "mods", new JSONArray()));
        }
        String[] lines = ((String) edit[1]).split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) client.fire("input.key", DockClient.args("key", "enter", "mods", new JSONArray().put("shift")));
            if (lines[i].length() > 0) client.fire("input.text", DockClient.args("text", lines[i]));
        }
        sent = now;
    }

    /** Enter on the PC. A readable box shows what the PC did with it, such as an empty chat box. */
    private void enter() {
        client.fire("input.key", DockClient.args("key", "enter", "mods", new JSONArray()));
        if ("both".equals(sync)) refreshLater();
        else clearBox();
    }

    private void clearBox() {
        ignore = true;
        field.setText("");
        ignore = false;
        sent = "";
    }

    private void remember(String text) {
        List<String> list = recentList();
        list.remove(text);
        list.add(0, text);
        while (list.size() > MAX_RECENT) list.remove(list.size() - 1);
        save(list);
    }

    private void forget(String text) {
        List<String> list = recentList();
        list.remove(text);
        save(list);
    }

    private void save(List<String> list) {
        prefs.edit().putString(PREF_RECENT, new JSONArray(list).toString()).commit();
        showRecent();
    }

    private List<String> recentList() {
        List<String> out = new ArrayList<String>();
        try {
            JSONArray a = new JSONArray(prefs.getString(PREF_RECENT, "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.optString(i));
        } catch (org.json.JSONException ignored) {
            // start fresh
        }
        return out;
    }

    /** Recent searches. Tap one to search it again with the chosen preset. */
    private void showRecent() {
        Context c = getContext();
        recent.removeAllViews();
        List<String> list = recentList();
        clearAll.setVisibility(list.isEmpty() ? GONE : VISIBLE);
        if (list.isEmpty()) {
            TextView none = Ui.text(c, "Your searches show here, so you can repeat them with one tap. "
                    + "Tap the X to remove one. Long press a preset to see its keyword.", Ui.TYPE_CAPTION, Ui.MUTED);
            none.setPadding(Ui.dp(c, 16), Ui.dp(c, 4), Ui.dp(c, 16), 0);
            recent.addView(none);
            return;
        }
        // One grouped card, rows split by hairlines, like recent searches on iOS.
        LinearLayout card = Ui.card(c);
        recent.addView(card);
        for (int i = 0; i < list.size(); i++) {
            final String text = list.get(i);
            if (i > 0) card.addView(Ui.hairline(c, 46));
            LinearLayout row = Ui.row(c);
            row.setPadding(Ui.dp(c, 16), 0, Ui.dp(c, 2), 0);
            row.setGravity(Gravity.CENTER_VERTICAL);
            ImageView icon = new ImageView(c);
            icon.setImageDrawable(new Icon(Icon.Kind.CLOCK, Ui.MUTED));
            int s = Ui.dp(c, 18);
            row.addView(icon, new LayoutParams(s, s));
            TextView t = Ui.text(c, text, Ui.TYPE_BODY, Ui.TEXT);
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t.setPadding(Ui.dp(c, 12), 0, 0, 0);
            row.addView(t, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
            Ui.pressableRow(c, row, new OnClickListener() {
                @Override
                public void onClick(View v) {
                    run(text, chosen);
                }
            });
            ImageView remove = new ImageView(c);
            remove.setImageDrawable(new Icon(Icon.Kind.CLOSE, Ui.FAINT));
            int rp = Ui.dp(c, 12);
            remove.setPadding(rp, rp, rp, rp);
            remove.setClickable(true);
            remove.setBackground(Ui.pressable(c, 0x00000000, Ui.SELECTED, 21));
            remove.setContentDescription("Remove " + text);
            final LinearLayout gone = row;
            remove.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    // The row fades and folds shut, then the list is drawn again without it.
                    v.setEnabled(false);
                    Kit.collapse(gone, new Runnable() {
                        @Override
                        public void run() {
                            forget(text);
                        }
                    });
                }
            });
            int rs = Ui.dp(c, 42);
            row.addView(remove, new LayoutParams(rs, rs));
            card.addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(c, 48)));
        }
    }

    private void toast(String s) {
        Toast.makeText(getContext(), s, Toast.LENGTH_SHORT).show();
    }
}
