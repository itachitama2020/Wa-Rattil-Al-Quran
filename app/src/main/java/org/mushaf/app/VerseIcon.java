package org.mushaf.app;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

/** A small, scalable icon set for the reader's verse controls. */
enum VerseIcon {
    MARK(true, "5,3 19,3 19,21 12,17 5,21"),
    UPDATE(false, "20,10 19,7 16,4 12,3 8,4 5,7 4,10|4,5 4,10 9,10|4,14 5,17 8,20 12,21 16,20 19,17 20,14|15,14 20,14 20,19"),
    PLAY(true, "7,3 21,12 7,21"),
    SHARE(false, "6,12 17,5|6,12 17,19"),
    COPY(false, "7,6 3,6 3,21 15,21 15,18|8,3 20,3 20,17 8,17 8,3"),
    QUIZ(false, "8,8 8,6 10,4 14,4 16,6 16,9 12,12 12,14|12,18 12,18.2"),
    NOTE(false, "3,4 21,4 21,17 10,17 5,21 5,17 3,17 3,4|7,9 17,9|7,12 15,12"),
    BOOK(false, "12,6 8,4 3,4 2,5 2,19 7,18 12,20 17,18 22,19 22,5 21,4 16,4 12,6 12,20"),
    CLOSE(false, "6,6 18,18|6,18 18,6");

    static final int WHEEL_SIZE = 164;
    private final Path path = new Path();
    private final boolean filled;

    VerseIcon(boolean filled, String contours) {
        this.filled = filled;
        for (String contour : contours.split("\\|")) {
            boolean first = true;
            for (String point : contour.split(" ")) {
                String[] xy = point.split(",");
                float x = Float.parseFloat(xy[0]), y = Float.parseFloat(xy[1]);
                if (first) path.moveTo(x, y);
                else path.lineTo(x, y);
                first = false;
            }
            if (filled) path.close();
        }
    }

    Drawable drawable(int color) {
        return new Drawable() {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private int opacity = 255;

            @Override public void draw(Canvas canvas) {
                var bounds = getBounds();
                int saved = canvas.save();
                canvas.translate(bounds.left, bounds.top);
                canvas.scale(bounds.width() / 24f, bounds.height() / 24f);
                paint.setColor(color);
                paint.setAlpha(opacity);
                paint.setStyle(filled ? Paint.Style.FILL : Paint.Style.STROKE);
                paint.setStrokeWidth(2.2f);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeJoin(Paint.Join.ROUND);
                canvas.drawPath(path, paint);
                if (VerseIcon.this == SHARE) {
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(5, 12, 3, paint);
                    canvas.drawCircle(18, 5, 3, paint);
                    canvas.drawCircle(18, 19, 3, paint);
                }
                canvas.restoreToCount(saved);
            }

            @Override public int getIntrinsicWidth() { return 24; }
            @Override public int getIntrinsicHeight() { return 24; }
            @Override public void setAlpha(int alpha) { opacity = alpha; invalidateSelf(); }
            @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        };
    }
}
