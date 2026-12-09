package dev.mobiledock;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/**
 * A rounded highlight that glides from one place to the next, like the thumb of an iOS segmented control.
 * The host view draws it under its children. The first placement jumps, later ones slide.
 */
final class Glide {
    private final View host;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float radius;
    private final RectF now = new RectF();
    private boolean placed;
    private ValueAnimator run;

    Glide(View host, int color, float radiusPx) {
        this.host = host;
        this.radius = radiusPx;
        paint.setColor(color);
    }

    boolean placed() {
        return placed;
    }

    /** Moves the highlight over a child of the host. Without a size yet, it waits for the next layout. */
    void moveTo(View child, boolean animate) {
        if (child == null || child.getWidth() == 0) return;
        moveTo(child.getLeft(), child.getTop(), child.getRight(), child.getBottom(), animate);
    }

    void moveTo(float l, float t, float r, float b, boolean animate) {
        if (run != null) run.cancel();
        if (!placed || !animate) {
            now.set(l, t, r, b);
            placed = true;
            host.invalidate();
            return;
        }
        final RectF from = new RectF(now);
        final RectF to = new RectF(l, t, r, b);
        run = ValueAnimator.ofFloat(0f, 1f);
        run.setDuration(240);
        run.setInterpolator(new DecelerateInterpolator(1.8f));
        run.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                float f = (Float) a.getAnimatedValue();
                now.set(from.left + (to.left - from.left) * f, from.top + (to.top - from.top) * f,
                        from.right + (to.right - from.right) * f, from.bottom + (to.bottom - from.bottom) * f);
                host.invalidate();
            }
        });
        run.start();
    }

    /** No highlight, for example while a page that has no sidebar item is open. */
    void hide() {
        if (run != null) run.cancel();
        placed = false;
        host.invalidate();
    }

    void draw(Canvas c) {
        if (placed) c.drawRoundRect(now, radius, radius, paint);
    }
}
