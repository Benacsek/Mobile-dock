package dev.mobiledock;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

/** Touch & sign: touchpad, function keys and signature pad behind one segmented switch. */
final class TouchPanel extends LinearLayout {
    private final List<View> pages = new ArrayList<View>();
    private final LinearLayout seg;

    TouchPanel(Context c, DockClient client, SignPanel.Sender sender) {
        super(c);
        setOrientation(VERTICAL);
        FrameLayout body = new FrameLayout(c);
        View[] views = {new PadPanel(c, client), new KeysPanel(c, client), new SignPanel(c, sender)};
        for (View v : views) {
            pages.add(v);
            body.addView(v);
        }
        seg = Kit.segmented(c, new String[] {"Touchpad", "Functions", "Sign"}, 0, new Kit.OnPick() {
            @Override
            public void picked(int index) {
                show(index);
            }
        });
        // The page name on the left, the switch beside it, like the Search page.
        LinearLayout header = Ui.pageHeader(c, "Touch");
        LayoutParams slp = new LayoutParams(0, Ui.dp(c, 40), 1f);
        slp.leftMargin = Ui.dp(c, 16);
        header.addView(seg, slp);
        addView(header, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        LayoutParams blp = new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f);
        blp.topMargin = Ui.dp(c, 8);
        addView(body, blp);
        show(0);
    }

    /** Opens a tab: 0 Touchpad, 1 Functions, 2 Sign. */
    void show(int index) {
        Kit.choose(seg, index);
        for (int i = 0; i < pages.size(); i++) pages.get(i).setVisibility(i == index ? VISIBLE : GONE);
    }
}
