package org.mushaf.app;

import android.content.Context;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import java.util.function.IntConsumer;
import java.util.function.BiConsumer;

final class ReaderFrame extends FrameLayout {
    private final float density;
    private final int touchSlop;
    private final int doubleTapSlop;
    private final Runnable singleTap = this::deliverTap;
    private final Runnable hold = this::deliverHold;
    private final IntConsumer turn;
    private final MetalOrnament ornament;
    private final boolean previous;
    private final boolean next;
    private float startX;
    private float startY;
    private boolean moved;
    private boolean multiple;
    private boolean panning;
    private boolean scrollUp;
    private boolean scrollDown;
    private boolean fillHeight;
    private boolean verticalTurns;
    private boolean borderless;
    private boolean tapPending;
    private boolean doubleTap;
    private boolean held;
    private float lastTapX, lastTapY;
    private Runnable toggleFrame;
    private BiConsumer<Float, Float> selectVerse;
    private View artwork;
    private BiConsumer<Float, Float> reviewTap;

    void setReviewTap(BiConsumer<Float, Float> listener) {
        reviewTap = listener;
        setContentDescription("مراجعة الحفظ. المس آية لإظهارها أو افتح قائمة الآيات.");
    }

    ReaderFrame(Context context, int page, int total, int paper, boolean reversed, IntConsumer turn) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        doubleTapSlop = ViewConfiguration.get(context).getScaledDoubleTapSlop();
        this.turn = turn;
        previous = page > 1;
        next = page < total;
        ornament = new MetalOrnament(density, false, paper, reversed);
        setBackground(ornament);
        setBorderless(false);
        setContentDescription("الصفحة " + page + " من المصحف. اضغط لخيارات القراءة.");
        setFocusable(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    void setPaper(int color) { ornament.setFill(color); }

    void setGlass(boolean glass) { ornament.setGlass(glass); }

    void setBorderless(boolean hidden) {
        borderless = hidden;
        setBackground(hidden ? null : ornament);
        int pad = hidden ? 0 : Math.round(9 * density);
        setPadding(pad, pad, pad, pad);
    }

    void setReaderGestures(Runnable toggleFrame, BiConsumer<Float, Float> selectVerse) {
        this.toggleFrame = toggleFrame;
        this.selectVerse = selectVerse;
    }

    void setVerticalTurns(boolean vertical) { verticalTurns = vertical; }

    void setFillHeight(boolean fill) { fillHeight = fill; }

    void setArtwork(View content) {
        artwork = content;
        if (!(content instanceof VerseTextPane)) {
            content.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        }
        addView(content, new LayoutParams(-1, -1));
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int widthLimit = MeasureSpec.getSize(widthMeasureSpec);
        int heightLimit = MeasureSpec.getSize(heightMeasureSpec);
        int width = Math.min(widthLimit, Math.round(heightLimit * (borderless ? 1f : 0.85f)));
        super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightMeasureSpec);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        float dx = event.getX() - startX;
        float dy = event.getY() - startY;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                beginTap(event.getX(), event.getY());
                startX = event.getX();
                startY = event.getY();
                moved = false;
                multiple = false;
                held = false;
                if (selectVerse != null) postDelayed(hold, ViewConfiguration.getLongPressTimeout());
                scrollUp = artwork != null && artwork.canScrollVertically(-1);
                scrollDown = artwork != null && artwork.canScrollVertically(1);
                panning = fillHeight || canPan();
                super.dispatchTouchEvent(event);
                return true;
            }
            case MotionEvent.ACTION_POINTER_DOWN -> {
                multiple = true;
                removeCallbacks(hold);
            }
            case MotionEvent.ACTION_MOVE -> {
                moved |= dx * dx + dy * dy > touchSlop * touchSlop;
                panning |= canPan();
                if (moved) removeCallbacks(hold);
            }
            case MotionEvent.ACTION_UP -> {
                removeCallbacks(hold);
                if (held) {
                    cancelChildTouch(event);
                    return true;
                }
                float advance = verticalTurns ? -dy : dx;
                float cross = verticalTurns ? dx : dy;
                boolean scrollingText = verticalTurns && artwork instanceof VerseTextPane
                    && (dy < 0 ? scrollDown : scrollUp);
                if (!multiple && !scrollingText && !panning && !canPan()
                        && Math.abs(advance) >= 38 * density && Math.abs(advance) > Math.abs(cross) * 1.4f) {
                    cancelChildTouch(event);
                    if (advance > 0 ? next : previous) turn.accept(advance > 0 ? 1 : -1);
                    return true;
                }
                if (!multiple && !moved && dx * dx + dy * dy <= touchSlop * touchSlop) {
                    cancelChildTouch(event);
                    if (reviewTap == null) finishTap();
                    else if (artwork != null) reviewTap.accept(startX - artwork.getLeft(), startY - artwork.getTop());
                    return true;
                }
            }
            case MotionEvent.ACTION_CANCEL -> removeCallbacks(hold);
            default -> { }
        }
        super.dispatchTouchEvent(event);
        return true;
    }

    private void beginTap(float x, float y) {
        float dx = x - lastTapX, dy = y - lastTapY;
        doubleTap = tapPending && dx * dx + dy * dy <= doubleTapSlop * doubleTapSlop;
        if (tapPending) {
            removeCallbacks(singleTap);
            tapPending = false;
        }
    }

    private void finishTap() {
        if (toggleFrame == null) {
            performClick();
        } else if (doubleTap) {
            toggleFrame.run();
        } else {
            tapPending = true;
            lastTapX = startX;
            lastTapY = startY;
            postDelayed(singleTap, ViewConfiguration.getDoubleTapTimeout());
        }
    }

    private void deliverTap() {
        tapPending = false;
        performClick();
    }

    private void deliverHold() {
        held = true;
        var cancel = MotionEvent.obtain(0, android.os.SystemClock.uptimeMillis(),
            MotionEvent.ACTION_CANCEL, startX, startY, 0);
        try { super.dispatchTouchEvent(cancel); }
        finally { cancel.recycle(); }
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        if (artwork != null) selectVerse.accept(startX - artwork.getLeft(), startY - artwork.getTop());
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(singleTap);
        removeCallbacks(hold);
        tapPending = false;
        super.onDetachedFromWindow();
    }

    private boolean canPan() {
        if (artwork instanceof VerseTextPane) return false;
        return artwork != null && (artwork.canScrollHorizontally(-1) || artwork.canScrollHorizontally(1)
            || artwork.canScrollVertically(-1) || artwork.canScrollVertically(1));
    }

    private void cancelChildTouch(MotionEvent source) {
        MotionEvent cancel = MotionEvent.obtain(source);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        super.dispatchTouchEvent(cancel);
        cancel.recycle();
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setScrollable(previous || next);
        if (next) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
        if (previous) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
    }

    @Override public boolean performAccessibilityAction(int action, Bundle args) {
        if (next && action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) { turn.accept(1); return true; }
        if (previous && action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) { turn.accept(-1); return true; }
        return super.performAccessibilityAction(action, args);
    }
}
