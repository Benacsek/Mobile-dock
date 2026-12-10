package dev.mobiledock;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

/**
 * A section of the dock with several pages behind one segmented switch: Touch (Touchpad, Functions,
 * Shortcuts, Sign) and PC (Controls, Capture, Stats). The rail names the section, so the switch is the
 * header. A page may bring a small extra for the right of the header, such as the pad button of Shortcuts.
 */
final class SectionPanel extends LinearLayout {
    private final View[] pages;
    private final View[] extras;
    private final LinearLayout seg;
    private int shown = -1;

    SectionPanel(Context c, String[] names, View[] pages, View[] extras, final Kit.OnPick picked) {
        super(c);
        setOrientation(VERTICAL);
        this.pages = pages;
        this.extras = extras;
        FrameLayout body = new FrameLayout(c);
        for (View v : pages) body.addView(v);
        seg = Kit.compactSegmented(c, names, 0, new Kit.OnPick() {
            @Override
            public void picked(int index) {
                show(index);
                picked.picked(index);  // the activity starts and stops the live pages
            }
        });
        LinearLayout header = Ui.row(c);
        header.setMinimumHeight(Ui.dp(c, 44));
        header.addView(seg, new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(c, 44)));
        header.addView(Ui.spacer(c));
        for (View extra : extras) {
            if (extra == null) continue;
            LayoutParams elp = new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(c, 44));
            elp.leftMargin = Ui.dp(c, Ui.SPACE_L);
            header.addView(extra, elp);
        }
        addView(header, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        LayoutParams blp = new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f);
        blp.topMargin = Ui.dp(c, Ui.SPACE_M);
        addView(body, blp);
        show(0);
    }

    /** Opens a page by its place in the switch. */
    void show(int index) {
        if (index < 0 || index >= pages.length) return;
        shown = index;
        Kit.choose(seg, index);
        for (int i = 0; i < pages.length; i++) {
            pages[i].setVisibility(i == index ? VISIBLE : GONE);
            if (extras[i] != null) extras[i].setVisibility(i == index ? VISIBLE : GONE);
        }
    }

    /** The open page, kept while you visit other sections. */
    int shown() {
        return shown;
    }
}
