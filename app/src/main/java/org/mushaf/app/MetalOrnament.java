package org.mushaf.app;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

final class MetalOrnament extends Drawable {
    private static final int[] GOLD_RAIL = {0xFF9C5C09, 0xFFFFBF26, 0xFFFFFFDC, 0xFFFFE572,
        0xFF98600F, 0xFFFFC82B, 0xFFFFFFE8, 0xFFD39721, 0xFFFFD65B};
    private static final int[] SILVER_RAIL = {0xFF637487, 0xFFE3ECF7, 0xFFFFFFFF, 0xFFC2D0E0,
        0xFF65788D, 0xFFE4EFFA, 0xFFFFFFFF, 0xFF8599AD, 0xFFEDF4FC};
    private static final float[] REFLECTIONS = {0f, 0.16f, 0.23f, 0.26f, 0.43f, 0.64f, 0.72f, 0.83f, 1f};
    private static final int[] CLEAR_GOLD = {0xFFB67E30, 0xFFFFDA7C, 0xFFFFFFFF, 0xFFFFF5D3,
        0xFFD99C40, 0xFFFFD78A, 0xFFFFFFFF, 0xFFF3CD6E, 0xFFFFEEB6};
    private static final int[] CLEAR_SILVER = {0xFF88A9C4, 0xFFD9F2FF, 0xFFFFFFFF, 0xFFEAF6FF,
        0xFFA0BDD7, 0xFFD8F1FF, 0xFFFFFFFF, 0xFFB6D2E8, 0xFFEAF7FF};
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path leaf = new Path();
    private final RectF ring = new RectF();
    private final float density;
    private final boolean miniature;
    private final boolean reversed;
    private boolean glass;
    private Shader goldRail;
    private Shader silverRail;
    private int fill;
    private final Shader goldLeaf;
    private final Shader silverLeaf;

    MetalOrnament(float density, boolean miniature, int fill, boolean reversed) {
        this.density = density;
        this.miniature = miniature;
        this.fill = fill;
        this.reversed = reversed;
        goldLeaf = foil(GOLD_RAIL);
        silverLeaf = foil(SILVER_RAIL);
        leaf.moveTo(0f, -3f);
        leaf.cubicTo(2.1f, -2.9f, 2.4f, -0.4f, 0f, 3f);
        leaf.cubicTo(-2.4f, -0.4f, -2.1f, -2.9f, 0f, -3f);
        leaf.close();
    }

    private static Shader foil(int[] stops) {
        return new LinearGradient(-2, -3, 2, 3, stops, null, Shader.TileMode.CLAMP);
    }

    @Override protected void onBoundsChange(Rect bounds) {
        float w = Math.max(1, bounds.width()) / density;
        float h = Math.max(1, bounds.height()) / density;
        goldRail = new LinearGradient(0, 0, w, h * 0.72f, glass ? CLEAR_GOLD : GOLD_RAIL, REFLECTIONS, Shader.TileMode.CLAMP);
        silverRail = new LinearGradient(w, 0, 0, h * 0.72f, glass ? CLEAR_SILVER : SILVER_RAIL, REFLECTIONS, Shader.TileMode.CLAMP);
    }

    void setGlass(boolean enabled) {
        glass = enabled;
        onBoundsChange(getBounds());
        invalidateSelf();
    }

    void setFill(int color) {
        fill = color;
        invalidateSelf();
    }

    @Override public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        float width = bounds.width() / density, height = bounds.height() / density;
        if (width < 20 || height < 20) return;
        int save = canvas.save();
        canvas.translate(bounds.left, bounds.top);
        canvas.scale(density, density);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(fill);
        canvas.drawRoundRect(new RectF(0, 0, width, height), 4, 4, paint);
        int outerEdge = reversed ? GoldTheme.SILVER_EDGE : GoldTheme.GOLD_EDGE;
        int innerEdge = reversed ? GoldTheme.GOLD_EDGE : GoldTheme.SILVER_EDGE;
        Shader outerRail = reversed ? silverRail : goldRail;
        Shader innerRail = reversed ? goldRail : silverRail;
        float trim = miniature ? 0.62f : 1f;
        line(canvas, width, height, 1.8f * trim, 3.3f * trim, outerEdge, null);
        line(canvas, width, height, 1.8f * trim, 2.55f * trim, 0xFFFFFFFF, outerRail);
        line(canvas, width, height, 0.83f * trim, 0.45f, 0xFFFCF5D8, null);
        line(canvas, width, height, 4.8f * trim, 3.0f * trim, innerEdge, null);
        line(canvas, width, height, 4.7f * trim, 2.35f * trim, 0xFFFFFFFF, innerRail);
        line(canvas, width, height, 3.75f * trim, 0.5f, 0xFFFBFCFE, null);
        if (glass) {
            line(canvas, width, height, 3.15f * trim, .9f, 0xF5FFFFFF, null);
            line(canvas, width, height, 6.4f * trim, .6f, 0xCCFFFFFF, null);
        }
        if (!miniature) {
            float gutter = 4.3f;
            bloomsAlong(canvas, gutter, gutter, width - 2 * gutter, 0, 0.78f);
            bloomsAlong(canvas, width - gutter, gutter, height - 2 * gutter, 90, 0.78f);
            bloomsAlong(canvas, width - gutter, height - gutter, width - 2 * gutter, 180, 0.78f);
            bloomsAlong(canvas, gutter, height - gutter, height - 2 * gutter, 270, 0.78f);
            for (int i = 0; i < 4; i++) {
                float x = i < 2 ? gutter : width - gutter;
                float y = i % 2 == 0 ? gutter : height - gutter;
                bloom(canvas, x, y, i * 90 + 45, 1.16f);
                if (glass && (i == 0 || i == 3)) {
                    paint.setColor(0xECFFFFFF);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(.8f);
                    canvas.drawLine(x - 2, y - 2, x + 2, y + 2, paint);
                }
            }
        }
        canvas.restoreToCount(save);
    }

    private void line(Canvas canvas, float w, float h, float inset, float stroke, int color, Shader shader) {
        paint.setColor(color);
        paint.setShader(shader);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(stroke);
        ring.set(inset, inset, w - inset, h - inset);
        canvas.drawRoundRect(ring, 2.5f, 2.5f, paint);
        paint.setShader(null);
    }

    private void bloomsAlong(Canvas canvas, float x, float y, float length, int angle, float scale) {
        int count = (int) (length / 32f);
        for (int i = 1; i <= count; i++) {
            float distance = length * i / (count + 1);
            float px = x + (angle == 0 ? distance : angle == 180 ? -distance : 0);
            float py = y + (angle == 90 ? distance : angle == 270 ? -distance : 0);
            bloom(canvas, px, py, angle, scale);
        }
    }

    private void bloom(Canvas canvas, float x, float y, int angle, float scale) {
        int save = canvas.save();
        canvas.translate(x, y);
        canvas.rotate(angle);
        canvas.scale(scale, scale);
        for (int i = 0; i < 4; i++) {
            boolean silver = (i % 2 != 0) != reversed;
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(silver ? silverLeaf : goldLeaf);
            canvas.drawPath(leaf, paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(0.42f);
            paint.setColor(silver ? GoldTheme.SILVER_EDGE : GoldTheme.GOLD_EDGE);
            canvas.drawPath(leaf, paint);
            canvas.rotate(90f);
        }
        canvas.restoreToCount(save);
    }

    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
