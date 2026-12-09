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
    // Live typing: the box is mirrored to the PC as you write. sent is what the PC has from us so far.
    private final Kit.Switch liveSwitch;
    private final Button go, type;
    private boolean live, ignore;
    private String sent = "";

    SearchPanel(Context c, DockClient client) {
        super(c);
        this.client = client;
        prefs = WatchService.prefs(c);
        setOrientation(VERTICAL);

        addView(Ui.title(c, "Search"));
        LinearLayout top = Ui.row(c);
        field = new EditText(c);
        Ui.searchField(c, field, "Search on the PC, or w Eiffel Tower");
        field.setInputType(InputType.TYPE_CLASS_TEXT);
        field.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int action, KeyEvent e) {
                if (live) enter();  // only on keyboards that still show Go. Return makes a new line in Live.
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
                if (live && !ignore) mirror(s.toString());
            }
        });
        // Live mode grows the box to 4 lines, so earlier lines of a message stay in view.
        top.addView(field, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        go = Ui.accentButton(c, "Search");
        go.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                run(field.getText().toString(), chosen);
            }
        });
        LayoutParams glp = new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(c, 44));
        glp.leftMargin = Ui.dp(c, 8);
        top.addView(go, glp);
        // Type on PC writes the box into whatever has the cursor on the PC, such as a chat, and never sends.
        type = Ui.button(c, "Type on PC");
        type.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                typeOnPc(field.getText().toString());
            }
        });
        // Their own row, so the search box keeps its width and nothing is cut off at large text.
        LinearLayout typing = Ui.row(c);
        typing.addView(type, new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(c, 44)));
        // Enter on the PC: sends a chat message, or starts a new line in Word.
        Button enter = Ui.button(c, "Enter");
        enter.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (live) enter();
                else client.request("input.key", DockClient.args("key", "enter", "mods", new JSONArray()), failed());
            }
        });
        typing.addView(enter, glp);
        // Shift+Enter: a new line in chats such as Messenger, where Enter sends. In Word it breaks the line too.
        Button newLine = Ui.button(c, "New line");
        newLine.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                JSONArray shift = new JSONArray().put("shift");
                if (live) {
                    // A line break in the box. mirror() turns it into Shift+Enter on the PC.
                    field.getText().insert(field.getSelectionEnd() < 0 ? field.length() : field.getSelectionEnd(), "\n");
                } else {
                    client.request("input.key", DockClient.args("key", "enter", "mods", shift), failed());
                }
            }
        });
        typing.addView(newLine, glp);
        typing.addView(Ui.spacer(c));
        typing.addView(Ui.text(c, "Live", 17, Ui.TEXT));
        liveSwitch = new Kit.Switch(c, prefs.getBoolean(PREF_LIVE, false));
        liveSwitch.setContentDescription("Live typing on the PC");
        liveSwitch.setOnFlip(new Kit.OnFlip() {
            @Override
            public void flipped(boolean on) {
                setLive(on);
            }
        });
        typing.addView(liveSwitch);
        addView(top, Ui.fillWidth(c, 4));
        addView(typing, Ui.fillWidth(c, 4));
        setLive(prefs.getBoolean(PREF_LIVE, false));

        HorizontalScrollView scroll = new HorizontalScrollView(c);
        scroll.setHorizontalScrollBarEnabled(false);
        chips = Ui.row(c);
        scroll.addView(chips);
        addView(scroll, Ui.fillWidth(c, 4));

        LinearLayout headRow = Ui.row(c);
        headRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView head = Ui.header(c, "Recent");
        headRow.addView(head);
        headRow.addView(Ui.spacer(c));
        clearAll = Ui.text(c, "Clear", 15, Ui.ACCENT);
        clearAll.setGravity(Gravity.CENTER);
        clearAll.setClickable(true);
        clearAll.setBackground(Ui.pressable(c, 0x00000000, Ui.SELECTED, 12));
        clearAll.setPadding(Ui.dp(c, 12), 0, Ui.dp(c, 12), 0);
        clearAll.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                save(new ArrayList<String>());
                toast("Recent searches cleared");
            }
        });
        headRow.addView(clearAll, new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(c, 40)));
        addView(headRow, Ui.fillWidth(c, 0));
        ScrollView rs = new ScrollView(c);
        recent = Ui.column(c);
        rs.addView(recent);
        addView(rs, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
        showRecent();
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
        chip.setPadding(Ui.dp(c, 8), 0, Ui.dp(c, 14), 0);
        chip.setContentDescription(name);
        FrameLayout box = new FrameLayout(c);
        int s = Ui.dp(c, 30);
        TextView letters = Ui.strong(c, id.length() == 0 ? "" : Ui.initials(name), 12, 0xFFFFFFFF);
        letters.setGravity(Gravity.CENTER);
        if (id.length() > 0) letters.setBackground(Ui.rounded(c, Ui.colorFor(id), 8));
        box.addView(letters, new FrameLayout.LayoutParams(s, s));
        ImageView image = new ImageView(c);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        if (id.length() == 0) image.setImageDrawable(new Icon(Icon.Kind.SEARCH, Ui.ACCENT));
        else image.setVisibility(GONE);
        box.addView(image, new FrameLayout.LayoutParams(s, s));
        chip.addView(box, new LayoutParams(s, s));
        TextView label = Ui.text(c, name, 15, Ui.TEXT);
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
                    view.setPadding(Ui.dp(getContext(), 3), Ui.dp(getContext(), 3), Ui.dp(getContext(), 3),
                            Ui.dp(getContext(), 3));
                    view.setBackground(Ui.rounded(getContext(), Ui.SURFACE_HI, 8));
                    view.setVisibility(VISIBLE);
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
        view.setVisibility(VISIBLE);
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

    /** Live on: what you write appears on the PC at once. Search and Type on PC hide, the text is already there. */
    void setLive(boolean on) {
        live = on;
        prefs.edit().putBoolean(PREF_LIVE, on).commit();
        if (liveSwitch.isOn() != on) liveSwitch.set(on, false);
        // Live: several lines, and the phone keyboard's return key starts a new line like New line does.
        field.setSingleLine(!on);
        field.setInputType(on ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES : InputType.TYPE_CLASS_TEXT);
        field.setMaxLines(on ? 4 : 1);
        field.setMinHeight(Ui.dp(getContext(), 44));  // setSingleLine resets it to one line of text
        int pad = on ? Ui.dp(getContext(), 10) : 0;
        field.setPadding(Ui.dp(getContext(), 14), pad, Ui.dp(getContext(), 14), pad);
        go.setVisibility(on ? GONE : VISIBLE);
        type.setVisibility(on ? GONE : VISIBLE);
        field.setHint(on ? "Live: what you write appears on the PC" : "Search on the PC, or w Eiffel Tower");
        clearBox();  // text written before is not on the PC, so live starts from an empty box
    }

    /** CI only: sample text in the box, not sent anywhere, to picture Live with two lines. */
    void demoText(String text) {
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

    /** Enter on the PC, then a fresh box: the line is sent or finished there. */
    private void enter() {
        client.fire("input.key", DockClient.args("key", "enter", "mods", new JSONArray()));
        clearBox();
    }

    private void clearBox() {
        ignore = true;
        field.setText("");
        ignore = false;
        sent = "";
    }

    /** Typed text is a message, not a search, so it stays out of Recent. */
    private void typeOnPc(String text) {
        if (text.length() == 0) {
            toast("Write something to type on the PC");
            return;
        }
        client.request("input.text", DockClient.args("text", Rules.forTyping(text)), new DockClient.Callback() {
            @Override
            public void done(JSONObject r) {
                if (!r.optBoolean("ok")) {
                    toast(r.optString("error", "Typing failed"));
                    return;
                }
                field.setText("");
            }
        });
    }

    private DockClient.Callback failed() {
        return new DockClient.Callback() {
            @Override
            public void done(JSONObject r) {
                if (!r.optBoolean("ok")) toast(r.optString("error", "Failed"));
            }
        };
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
                    + "Tap the X to remove one. Long press a preset to see its keyword.", 13, Ui.MUTED);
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
            TextView t = Ui.text(c, text, 17, Ui.TEXT);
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
            remove.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    forget(text);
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
