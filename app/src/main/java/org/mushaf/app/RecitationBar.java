package org.mushaf.app;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import java.util.function.IntConsumer;

/** Playback controls stay outside the printed page and survive automatic page turns. */
final class RecitationBar extends LinearLayout {
    private final Button previous;
    private final Button pause;
    private final Button stop;
    private final Button next;
    private final Button location;

    RecitationBar(Context context, int[] primary, int[] secondary, Runnable settings) {
        super(context);
        setLayoutDirection(LAYOUT_DIRECTION_RTL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(dp(3), dp(2), dp(3), dp(2));
        setBackground(GoldTheme.surface(primary, dp(22), dp(1)));
        location = control("…", "إعدادات التلاوة", secondary, 1);
        location.setTextSize(13);
        location.setOnClickListener(view -> settings.run());
        previous = control("▶|", "الآية السابقة", primary, 0);
        pause = control("Ⅱ", "إيقاف مؤقت", secondary, 0);
        stop = control("■", "إيقاف التلاوة", primary, 0);
        next = control("|◀", "الآية التالية", secondary, 0);
    }

    private int dp(int value) {
        return Math.round(getResources().getDisplayMetrics().density * value);
    }

    private Button control(String glyph, String description, int[] colors, int weight) {
        var button = new Button(getContext());
        button.setText(glyph);
        button.setTextDirection(View.TEXT_DIRECTION_LTR);
        button.setTextSize(16);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setTextColor(GoldTheme.INK);
        button.setContentDescription(description);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(dp(48));
        button.setPadding(dp(2), 0, dp(2), 0);
        button.setBackground(GoldTheme.surface(colors, dp(22), dp(1)));
        var params = new LayoutParams(weight == 0 ? dp(48) : 0, LayoutParams.WRAP_CONTENT, weight);
        params.setMargins(dp(1), 0, dp(1), 0);
        addView(button, params);
        return button;
    }

    void bind(Runnable toggle, Runnable dismiss, IntConsumer move) {
        pause.setOnClickListener(view -> toggle.run());
        stop.setOnClickListener(view -> dismiss.run());
        previous.setOnClickListener(view -> move.accept(-1));
        next.setOnClickListener(view -> move.accept(1));
    }

    void attach(LinearLayout parent, View footer) {
        detach();
        int index = footer == null ? parent.getChildCount() : parent.indexOfChild(footer);
        parent.addView(this, index, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    void detach() {
        if (getParent() instanceof ViewGroup parent) parent.removeView(this);
    }

    void loading(boolean hasPrevious, boolean hasNext) {
        previous.setEnabled(hasPrevious);
        previous.setAlpha(hasPrevious ? 1f : .48f);
        next.setEnabled(hasNext);
        next.setAlpha(hasNext ? 1f : .48f);
        pause.setEnabled(false);
        pause.setText("…");
        pause.setContentDescription("جارٍ فتح التسجيل");
        location.setText("ياسر سلامة");
    }

    void playing(String surah, int ayah) {
        String label = ayah == 0 ? surah : surah + " · " + java.text.NumberFormat
            .getIntegerInstance(new java.util.Locale("ar", "IQ")).format(ayah);
        var config = getResources().getConfiguration();
        boolean compact = config.fontScale > 1.3f || config.screenWidthDp <= 340;
        location.setText(compact && ayah > 0 ? "آية " + java.text.NumberFormat
            .getIntegerInstance(new java.util.Locale("ar", "IQ")).format(ayah) : label);
        location.setContentDescription("ياسر سلامة، " + label + "، إعدادات التلاوة");
        pause.setEnabled(true);
        paused(false);
    }

    void paused(boolean paused) {
        pause.setText(paused ? "▶" : "Ⅱ");
        pause.setContentDescription(paused ? "استئناف التلاوة" : "إيقاف مؤقت");
    }
}
