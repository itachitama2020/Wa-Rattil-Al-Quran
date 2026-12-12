package org.mushaf.app;

import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;

final class GoldTheme {
    static final int INK = 0xFF302B21;
    static final int MUTED = 0xFF594C40;
    static final int[] GOLD = {
        0xFFC19852, 0xFFE8C989, 0xFFFFF1C7, 0xFFFFF9DF, 0xFFFFF4D5,
        0xFFF8E8BD, 0xFFEFDAA4, 0xFFEED6A0, 0xFFEED59E, 0xFFEED6A3,
        0xFFEFD8A4, 0xFFEACF92, 0xFFE0BC77, 0xFFFBE5AD, 0xFFB38A45
    };
    static final int[] SILVER = {
        0xFF9BA2A1, 0xFFCFD4D2, 0xFFF1F3EF, 0xFFFFFEFA, 0xFFFAFBF9,
        0xFFF0F2EF, 0xFFE6E9E7, 0xFFE0E4E3, 0xFFDEE3E2, 0xFFE0E5E4,
        0xFFE3E6E4, 0xFFD9DDDC, 0xFFC4CACA, 0xFFF4F6F3, 0xFF949E9E
    };
    static final int[] GLASS_GOLD = {
        0xFFF5E2B9, 0xFFFFFFFF, 0xFFFFFEFB, 0xFFFFF9EA, 0xFFFFF9ED,
        0xFFFFF7E9, 0xFFF9EDD0, 0xFFF7E9C8, 0xFFFAEDCF, 0xFFFFF6E1,
        0xFFF3DFB3, 0xFFD4B67C
    };
    static final int[] GLASS_SILVER = {
        0xFFD9E1E2, 0xFFFFFFFF, 0xFFFCFFFF, 0xFFF5F9FA, 0xFFF6FAFB,
        0xFFF3F6F7, 0xFFE5EBED, 0xFFE2E8EB, 0xFFEBF1F3, 0xFFF7FAFB,
        0xFFDFE7E9, 0xFFB9C6CA
    };
    private static final float[] POLISHED_STOPS = {0,.08f,.17f,.22f,.26f,.30f,.40f,.49f,.58f,.68f,.76f,.84f,.91f,.96f,1};
    private static final float[] GLASS_STOPS = {0,.04f,.13f,.24f,.34f,.39f,.42f,.54f,.67f,.82f,.94f,1};
    static final int GOLD_EDGE = 0xFF97723E;
    static final int SILVER_EDGE = 0xFF818B8B;
    static final int[] CANVAS = {0xFFFDF9EF, 0xFFF5F0E7};
    static final int[] REVERSED_CANVAS = {0xFFF7FAFD, 0xFFEDF0EF};

    private GoldTheme() { }

    static GradientDrawable surface(int[] colors, float radius, float stroke) {
        GradientDrawable drawable = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors);
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            if (colors == GOLD || colors == SILVER) drawable.setColors(colors, POLISHED_STOPS);
            if (colors == GLASS_GOLD || colors == GLASS_SILVER) drawable.setColors(colors, GLASS_STOPS);
        }
        drawable.setCornerRadius(radius);
        boolean silver = colors == SILVER || colors == GLASS_SILVER || colors == REVERSED_CANVAS;
        drawable.setStroke(Math.round(stroke), silver ? SILVER_EDGE : GOLD_EDGE);
        return drawable;
    }

    static int[] polished(boolean silver, boolean glass) {
        if (glass) return silver ? GLASS_SILVER : GLASS_GOLD;
        return silver ? SILVER : GOLD;
    }

    static Drawable bubble(boolean reversed, boolean glass, float unit) {
        var layers = new LayerDrawable(new Drawable[]{
            surface(polished(reversed, glass), 22 * unit, unit),
            surface(polished(!reversed, glass), 19 * unit, unit),
            surface(reversed ? REVERSED_CANVAS : CANVAS, 17 * unit, unit)
        });
        int trim = Math.round(3 * unit), panel = Math.round(5 * unit);
        layers.setLayerInset(1, trim, trim, trim, trim);
        layers.setLayerInset(2, panel, panel, panel, panel);
        return layers;
    }
}
