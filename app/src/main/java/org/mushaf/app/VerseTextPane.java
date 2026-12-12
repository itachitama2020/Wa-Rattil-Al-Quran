package org.mushaf.app;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.function.Consumer;

/** Each verse owns its touch target and stays readable with the system font scale. */
final class VerseTextPane extends ScrollView {
    private final LinearLayout rows;
    private final int selectionColor;
    private TextView selected;

    VerseTextPane(Context context, int paper, boolean night) {
        super(context);
        rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        addView(rows, new LayoutParams(-1, -2));
        setBackgroundColor(paper);
        selectionColor = night ? 0xFF554A33 : 0x66DDB454;
    }

    void addVerse(PrintIndex.Address address, TextView text, Consumer<PrintIndex.Address> listener) {
        text.setTag(address);
        text.setGravity(Gravity.RIGHT | Gravity.TOP);
        text.setOnLongClickListener(view -> {
            listener.accept(address);
            return true;
        });
        rows.addView(text, new LinearLayout.LayoutParams(-1, -2));
    }

    PrintIndex.Address verseAt(float x, float y) {
        if (x < 0 || x >= getWidth() || y < 0 || y >= getHeight()) return null;
        float position = y + getScrollY() - rows.getTop();
        for (int i = 0; i < rows.getChildCount(); i++) {
            View row = rows.getChildAt(i);
            if (position >= row.getTop() && position < row.getBottom()) return (PrintIndex.Address) row.getTag();
        }
        return null;
    }

    void highlight(PrintIndex.Address address) {
        if (selected != null) selected.setBackgroundColor(Color.TRANSPARENT);
        selected = address == null ? null : rows.findViewWithTag(address);
        if (selected == null) return;
        selected.setBackgroundColor(selectionColor);
        post(() -> {
            if (selected == null || !isAttachedToWindow()) return;
            if (selected.getTop() >= getScrollY() + getHeight() || selected.getBottom() <= getScrollY()) {
                scrollTo(0, selected.getTop());
            }
        });
    }
}
