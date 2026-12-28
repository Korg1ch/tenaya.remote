// SPDX-License-Identifier: GPL-3.0-or-later
package tenaya.korg1ch.remote.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Build;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

import tenaya.korg1ch.remote.haptic.HapticHelper;

/**
 * Custom Material 3 Expressive discrete slider:
 * - Spring-animated thumb glide between magnetic stops
 * - Expressive thumb morph while dragging (narrows 4dp -> 2.4dp, stretches 28dp -> 33dp)
 * - Subtle active track expansion (12dp -> 14dp) + stop indicator dots + per-stop haptics
 */
public final class M3SliderView extends View {
    public interface OnStepChange {
        void onChanged(int step);
    }

    private final HapticHelper haptic;
    private final int steps;
    private int value;
    private final OnStepChange listener;
    private final boolean autoHaptic;
    private final float density;

    private final Paint activePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint inactivePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotActivePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotInactivePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF trackRect = new RectF();

    private float animFrac;
    private float pressFrac = 0f;
    private ValueAnimator posAnim;
    private ValueAnimator pressAnim;

    public M3SliderView(Context ctx, DynamicTheme theme, HapticHelper haptic,
                        int steps, int initial, OnStepChange listener) {
        this(ctx, theme, haptic, steps, initial, listener, true);
    }

    public M3SliderView(Context ctx, DynamicTheme theme, HapticHelper haptic,
                        int steps, int initial, OnStepChange listener, boolean autoHaptic) {
        super(ctx);
        this.haptic = haptic;
        this.steps = Math.max(2, steps);
        this.value = Math.max(0, Math.min(this.steps - 1, initial));
        this.animFrac = (float) this.value / (this.steps - 1);
        this.listener = listener;
        this.autoHaptic = autoHaptic;
        this.density = ctx.getResources().getDisplayMetrics().density;

        activePaint.setColor(theme.accent);
        inactivePaint.setColor(theme.surfaceHi);
        dotActivePaint.setColor(theme.onAccent);
        dotActivePaint.setAlpha(155);
        dotInactivePaint.setColor(theme.muted);
        dotInactivePaint.setAlpha(160);
        thumbPaint.setColor(theme.accent);

        setFocusable(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        setAccessibilityDelegate(new AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName("android.widget.SeekBar");
                info.setScrollable(true);
                if (Build.VERSION.SDK_INT >= 30) {
                    info.setStateDescription((value + 1) + " / " + M3SliderView.this.steps);
                }
                if (value < M3SliderView.this.steps - 1) {
                    info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
                }
                if (value > 0) {
                    info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
                }
            }

            @Override
            public boolean performAccessibilityAction(View host, int action, Bundle args) {
                if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD && value < M3SliderView.this.steps - 1) {
                    applyStep(value + 1);
                    return true;
                }
                if (action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD && value > 0) {
                    applyStep(value - 1);
                    return true;
                }
                return super.performAccessibilityAction(host, action, args);
            }
        });
    }

    private void applyStep(int next) {
        if (next == value) return;
        value = next;
        animateToStep(value);
        if (autoHaptic && haptic != null) {
            haptic.sliderDetent(value, steps - 1);
        }
        if (listener != null) {
            listener.onChanged(value);
        }
        announceForAccessibility((value + 1) + " / " + steps);
    }

    private float dp(float v) {
        return v * density;
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (posAnim != null) { posAnim.cancel(); posAnim = null; }
        if (pressAnim != null) { pressAnim.cancel(); pressAnim = null; }
    }

    private void animateToStep(int step) {
        float target = (float) step / (steps - 1);
        if (posAnim != null) posAnim.cancel();
        posAnim = ValueAnimator.ofFloat(animFrac, target);
        posAnim.setDuration(210L);
        posAnim.setInterpolator(UiDrawables.SPRING_FAST);
        posAnim.addUpdateListener(a -> {
            animFrac = (Float) a.getAnimatedValue();
            invalidate();
        });
        posAnim.start();
    }

    private void animatePressed(boolean pressed) {
        if (pressAnim != null) pressAnim.cancel();
        pressAnim = ValueAnimator.ofFloat(pressFrac, pressed ? 1f : 0f);
        pressAnim.setDuration(pressed ? 95L : 220L);
        pressAnim.setInterpolator(pressed ? UiDrawables.EMPHASIZED_DECEL : UiDrawables.SPRING_FAST);
        pressAnim.addUpdateListener(a -> {
            pressFrac = (Float) a.getAnimatedValue();
            invalidate();
        });
        pressAnim.start();
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        int act = ev.getActionMasked();
        if (act == MotionEvent.ACTION_DOWN) {
            getParent().requestDisallowInterceptTouchEvent(true);
            animatePressed(true);
            if (autoHaptic && haptic != null) haptic.buttonDown();
        }
        if (act == MotionEvent.ACTION_DOWN || act == MotionEvent.ACTION_MOVE) {
            float pad = dp(10f);
            float usable = Math.max(1f, getWidth() - pad * 2f);
            float frac = Math.max(0f, Math.min(1f, (ev.getX() - pad) / usable));
            int next = Math.round(frac * (steps - 1));
            if (next != value) {
                value = next;
                animateToStep(value);
                if (autoHaptic && haptic != null) {
                    haptic.sliderDetent(value, steps - 1);
                }
                if (listener != null) {
                    listener.onChanged(value);
                }
            }
            return true;
        }
        if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
            animatePressed(false);
            if (autoHaptic && haptic != null) haptic.buttonRelease();
            return true;
        }
        return true;
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        float pad = dp(10f);
        float cy = h * 0.5f;
        float trackH = dp(12f + 2.2f * pressFrac);
        float halfTrack = trackH * 0.5f;
        float usable = Math.max(1f, w - pad * 2f);
        float thumbX = pad + usable * animFrac;
        float gap = dp(6f);

        // Active track (left of thumb)
        if (thumbX - gap > pad) {
            trackRect.set(pad, cy - halfTrack, thumbX - gap, cy + halfTrack);
            c.drawRoundRect(trackRect, halfTrack, halfTrack, activePaint);
        }
        // Inactive track (right of thumb)
        if (thumbX + gap < w - pad) {
            trackRect.set(thumbX + gap, cy - halfTrack, w - pad, cy + halfTrack);
            c.drawRoundRect(trackRect, halfTrack, halfTrack, inactivePaint);
        }

        // Discrete stop indicator dots
        float dotR = dp(2f);
        for (int i = 0; i < steps; i++) {
            float sx = pad + (usable * i / (steps - 1));
            if (Math.abs(sx - thumbX) < gap + dotR) continue;
            c.drawCircle(sx, cy, dotR, sx < thumbX ? dotActivePaint : dotInactivePaint);
        }

        // Vertical Material 3 Expressive pill thumb (morphs narrower & taller while dragging)
        float thumbW = dp(4f - 1.5f * pressFrac);
        float thumbH = dp(28f + 5f * pressFrac);
        trackRect.set(thumbX - thumbW * 0.5f, cy - thumbH * 0.5f, thumbX + thumbW * 0.5f, cy + thumbH * 0.5f);
        c.drawRoundRect(trackRect, thumbW * 0.5f, thumbW * 0.5f, thumbPaint);
    }
}
