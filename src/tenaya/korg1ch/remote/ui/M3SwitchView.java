// SPDX-License-Identifier: GPL-3.0-or-later
package tenaya.korg1ch.remote.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * Pure Material 3 Expressive Switch (52x32dp track, spring-morphed 16dp <-> 24dp thumb).
 * Zero per-frame allocations; cancels in-flight animator on rapid toggles.
 */
public final class M3SwitchView extends View {
    private final DynamicTheme theme;
    private final float density;
    private final Paint pTrack = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pThumb = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private boolean checked;
    private float frac;
    private ValueAnimator anim;

    public M3SwitchView(Context ctx, DynamicTheme theme, boolean initial) {
        super(ctx);
        this.theme = theme;
        this.density = ctx.getResources().getDisplayMetrics().density;
        this.checked = initial;
        this.frac = initial ? 1f : 0f;
        pTrack.setStyle(Paint.Style.FILL);
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeWidth(1.8f * density);
        pThumb.setStyle(Paint.Style.FILL);
    }

    public boolean isChecked() {
        return checked;
    }

    public void setChecked(boolean next, boolean animate) {
        if (this.checked == next && anim == null) return;
        this.checked = next;
        if (anim != null) {
            anim.cancel();
            anim = null;
        }
        float target = next ? 1f : 0f;
        if (!animate) {
            frac = target;
            invalidate();
            return;
        }
        anim = ValueAnimator.ofFloat(frac, target);
        anim.setDuration(220L);
        anim.setInterpolator(UiDrawables.SPRING_EXPRESSIVE);
        anim.addUpdateListener(a -> {
            frac = (Float) a.getAnimatedValue();
            invalidate();
        });
        anim.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (anim != null) {
            anim.cancel();
            anim = null;
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;
        float f = frac;
        float r = h * 0.5f;

        pTrack.setColor((Integer) UiDrawables.ARGB_EVAL.evaluate(f, theme.surface, theme.accent));
        rect.set(0f, 0f, w, h);
        c.drawRoundRect(rect, r, r, pTrack);

        if (f < 0.99f) {
            float sw = pStroke.getStrokeWidth();
            pStroke.setColor(theme.outline);
            pStroke.setAlpha((int) (255 * (1f - f)));
            rect.set(sw * 0.5f, sw * 0.5f, w - sw * 0.5f, h - sw * 0.5f);
            c.drawRoundRect(rect, r - sw * 0.5f, r - sw * 0.5f, pStroke);
        }

        float offR = 8f * density;
        float onR = 12f * density;
        float thumbR = offR + (onR - offR) * f;
        float startCx = h * 0.5f;
        float endCx = w - h * 0.5f;
        float cx = startCx + (endCx - startCx) * f;

        pThumb.setColor((Integer) UiDrawables.ARGB_EVAL.evaluate(f, theme.muted, theme.onAccent));
        c.drawCircle(cx, h * 0.5f, thumbR, pThumb);
    }
}
