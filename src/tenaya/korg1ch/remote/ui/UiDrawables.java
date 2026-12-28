// SPDX-License-Identifier: GPL-3.0-or-later
package tenaya.korg1ch.remote.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.Window;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/**
 * Shared Material 3 Expressive geometry, drawable, spring-physics, and shape-morphing helpers.
 * Zero external dependencies: authentic M3 Emphasized Bezier curves and analytic underdamped springs.
 */
public final class UiDrawables {
    private static final int TAG_RADIUS_ANIM = 0x7F0A0101;
    private static final int TAG_COLOR_ANIM = 0x7F0A0102;

    /** Material 3 Emphasized Decelerate: crisp entry for sheets, menus, keyboard, and touch feedback. */
    public static final Interpolator EMPHASIZED_DECEL = new PathInterpolator(0.05f, 0.7f, 0.1f, 1.0f);

    /** Material 3 Emphasized Accelerate: swift exit for panels and dismiss transitions. */
    public static final Interpolator EMPHASIZED_ACCEL = new PathInterpolator(0.3f, 0.0f, 0.8f, 0.15f);

    /** Material 3 Expressive Fast Spatial Spring (ζ ≈ 0.64, ~3.5% lively settle overshoot). */
    public static final Interpolator SPRING_FAST = makeSpring(0.64f, 14.5f);

    /** Material 3 Expressive Spatial Spring (ζ ≈ 0.56, ~7% physical elastic bounce). */
    public static final Interpolator SPRING_EXPRESSIVE = makeSpring(0.56f, 13.5f);

    public static final ArgbEvaluator ARGB_EVAL = new ArgbEvaluator();

    private UiDrawables() {}

    /** Analytic normalized underdamped spring curve mapped cleanly onto t in [0, 1]. */
    private static Interpolator makeSpring(final float zeta, final float omega) {
        final float wd = (float) (omega * Math.sqrt(Math.max(0.01f, 1f - zeta * zeta)));
        final float k = zeta / (float) Math.sqrt(Math.max(0.01f, 1f - zeta * zeta));
        final float endVal = (float) (1.0 - Math.exp(-zeta * omega) * (Math.cos(wd) + k * Math.sin(wd)));
        final float invEnd = endVal > 0.01f ? (1f / endVal) : 1f;
        return t -> {
            if (t <= 0f) return 0f;
            if (t >= 1f) return 1f;
            double e = Math.exp(-zeta * omega * t);
            double v = 1.0 - e * (Math.cos(wd * t) + k * Math.sin(wd * t));
            return (float) (v * invEnd);
        };
    }

    public static int dp(Context ctx, int value) {
        return Math.round(value * ctx.getResources().getDisplayMetrics().density);
    }

    public static GradientDrawable roundRect(int color, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        return g;
    }

    public static GradientDrawable roundRectWithStroke(Context ctx, int color, int strokeColor, float radiusPx) {
        GradientDrawable g = roundRect(color, radiusPx);
        g.setStroke(dp(ctx, 1), strokeColor);
        return g;
    }

    public static GradientDrawable roundRectRadii(int color, float tl, float tr, float br, float bl) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadii(new float[]{tl, tl, tr, tr, br, br, bl, bl});
        return g;
    }

    public static GradientDrawable roundRectRadiiWithStroke(
            Context ctx, int color, int strokeColor, float tl, float tr, float br, float bl) {
        GradientDrawable g = roundRectRadii(color, tl, tr, br, bl);
        g.setStroke(dp(ctx, 1), strokeColor);
        return g;
    }

    public static LinearLayout.LayoutParams lp(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(l, t, r, b);
        return p;
    }

    /** Returns true if touch event (x, y) is still inside the view (with small forgiving slop). */
    public static boolean isTouchInside(View v, MotionEvent ev) {
        float slop = 14f * v.getResources().getDisplayMetrics().density;
        float x = ev.getX();
        float y = ev.getY();
        return x >= -slop && y >= -slop && x <= v.getWidth() + slop && y <= v.getHeight() + slop;
    }

    /** M3 Expressive spring scale press (without consuming click events). */
    public static void attachPressScale(final View target, final float pressedScale) {
        attachPressScale(target, pressedScale, null);
    }

    public static void attachPressScale(final View target, final float pressedScale, final Runnable onDown) {
        target.setOnTouchListener((v, ev) -> {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                if (onDown != null) onDown.run();
                animateScale(target, pressedScale, true);
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                animateScale(target, 1f, false);
            }
            return false;
        });
    }

    /**
     * M3 Expressive press with BOTH spring scale AND corner-radius squircle morph
     * (e.g., circle/pill squishes toward rounded square on press, springs back on release).
     */
    public static void attachExpressivePress(final View target, final GradientDrawable bg,
                                             final float restRadius, final float pressedRadius,
                                             final float pressedScale, final Runnable onDown) {
        target.setOnTouchListener((v, ev) -> {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                if (onDown != null) onDown.run();
                animateExpressivePress(target, bg, restRadius, pressedRadius, pressedScale, true);
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                animateExpressivePress(target, bg, restRadius, pressedRadius, pressedScale, false);
            }
            return false;
        });
    }

    public static void animateScale(View target, float toScale, boolean pressing) {
        target.animate()
                .scaleX(toScale)
                .scaleY(toScale)
                .setDuration(pressing ? 75L : 250L)
                .setInterpolator(pressing ? EMPHASIZED_DECEL : SPRING_FAST)
                .start();
    }

    public static void animateExpressivePress(View target, GradientDrawable bg,
                                              float restRadius, float pressedRadius,
                                              float pressedScale, boolean pressing) {
        animateScale(target, pressing ? pressedScale : 1f, pressing);
        if (bg == null || Math.abs(restRadius - pressedRadius) < 0.5f) return;
        float toR = pressing ? pressedRadius : restRadius;
        float fromR = pressing ? restRadius : pressedRadius;
        Object prev = target.getTag(TAG_RADIUS_ANIM);
        if (prev instanceof ValueAnimator) {
            ValueAnimator pa = (ValueAnimator) prev;
            Object cur = pa.getAnimatedValue();
            if (cur instanceof Float) fromR = (Float) cur;
            pa.cancel();
        }
        ValueAnimator va = ValueAnimator.ofFloat(fromR, toR);
        va.setDuration(pressing ? 85L : 240L);
        va.setInterpolator(pressing ? EMPHASIZED_DECEL : SPRING_FAST);
        va.addUpdateListener(a -> bg.setCornerRadius((Float) a.getAnimatedValue()));
        target.setTag(TAG_RADIUS_ANIM, va);
        va.start();
    }

    /** M3 Expressive inner-corner morph for split pills (Vol-/Vol+, Prev/Next, Split Header). */
    public static void animateSplitPress(View target, GradientDrawable bg, boolean isLeft,
                                         float outerRadius, float restInner, float pressedInner,
                                         float pressedScale, boolean pressing) {
        animateScale(target, pressing ? pressedScale : 1f, pressing);
        if (bg == null) return;
        float toIn = pressing ? pressedInner : restInner;
        float fromIn = pressing ? restInner : pressedInner;
        Object prev = target.getTag(TAG_RADIUS_ANIM);
        if (prev instanceof ValueAnimator) {
            ValueAnimator pa = (ValueAnimator) prev;
            Object cur = pa.getAnimatedValue();
            if (cur instanceof Float) fromIn = (Float) cur;
            pa.cancel();
        }
        final float[] radii = new float[8];
        ValueAnimator va = ValueAnimator.ofFloat(fromIn, toIn);
        va.setDuration(pressing ? 85L : 240L);
        va.setInterpolator(pressing ? EMPHASIZED_DECEL : SPRING_FAST);
        va.addUpdateListener(a -> {
            float inR = (Float) a.getAnimatedValue();
            if (isLeft) {
                radii[0] = outerRadius; radii[1] = outerRadius;
                radii[2] = inR;         radii[3] = inR;
                radii[4] = inR;         radii[5] = inR;
                radii[6] = outerRadius; radii[7] = outerRadius;
            } else {
                radii[0] = inR;         radii[1] = inR;
                radii[2] = outerRadius; radii[3] = outerRadius;
                radii[4] = outerRadius; radii[5] = outerRadius;
                radii[6] = inR;         radii[7] = inR;
            }
            bg.setCornerRadii(radii);
        });
        target.setTag(TAG_RADIUS_ANIM, va);
        va.start();
    }

    /** Smoothly animates a GradientDrawable fill color transition. */
    public static void animateFillColor(View host, GradientDrawable bg, int fromColor, int toColor, long durationMs) {
        if (bg == null || fromColor == toColor) {
            if (bg != null) bg.setColor(toColor);
            return;
        }
        Object prev = host.getTag(TAG_COLOR_ANIM);
        if (prev instanceof ValueAnimator) ((ValueAnimator) prev).cancel();
        ValueAnimator va = ValueAnimator.ofObject(ARGB_EVAL, fromColor, toColor);
        va.setDuration(durationMs);
        va.setInterpolator(EMPHASIZED_DECEL);
        va.addUpdateListener(a -> bg.setColor((Integer) a.getAnimatedValue()));
        host.setTag(TAG_COLOR_ANIM, va);
        va.start();
    }

    /** Material 3 Emphasized full slide-up from below the bottom edge for bottom sheets. */
    public static void animateSheetEnter(final View sheetView) {
        sheetView.setAlpha(1f);
        sheetView.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                sheetView.getViewTreeObserver().removeOnPreDrawListener(this);
                float h = sheetView.getHeight();
                if (h <= 0f) h = 360f * sheetView.getResources().getDisplayMetrics().density;
                sheetView.setTranslationY(h);
                sheetView.animate()
                        .translationY(0f)
                        .setDuration(320L)
                        .setInterpolator(EMPHASIZED_DECEL)
                        .start();
                return true;
            }
        });
    }

    /** Material 3 Expressive spring-scale entrance for modal dialogs. */
    public static void animateDialogEnter(View cardView) {
        cardView.setScaleX(0.92f);
        cardView.setScaleY(0.92f);
        cardView.setAlpha(0f);
        cardView.animate()
                .scaleX(1f)
                .scaleY(1f)
                .alpha(1f)
                .setDuration(260L)
                .setInterpolator(SPRING_FAST)
                .start();
    }

    /** Material 3 Emphasized dropdown reveal from top-center pivot. */
    public static void animatePopupEnter(View menuView) {
        float shift = -10f * menuView.getResources().getDisplayMetrics().density;
        menuView.setPivotY(0f);
        menuView.setScaleX(0.94f);
        menuView.setScaleY(0.88f);
        menuView.setTranslationY(shift);
        menuView.setAlpha(0f);
        menuView.animate()
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .alpha(1f)
                .setDuration(210L)
                .setInterpolator(EMPHASIZED_DECEL)
                .start();
    }

    /** Crossfade + subtle vertical slide between two full-height mode views (Navigation <-> Live Keyboard). */
    public static void crossfadePanels(final View hideView, final View showView, boolean upward) {
        float shift = (upward ? 16f : -16f) * showView.getResources().getDisplayMetrics().density;
        hideView.animate().cancel();
        showView.animate().cancel();

        hideView.animate()
                .alpha(0f)
                .translationY(-shift * 0.5f)
                .setDuration(130L)
                .setInterpolator(EMPHASIZED_ACCEL)
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        hideView.setVisibility(View.GONE);
                        hideView.setAlpha(1f);
                        hideView.setTranslationY(0f);
                        hideView.animate().setListener(null);
                    }
                })
                .start();

        showView.setVisibility(View.VISIBLE);
        showView.setAlpha(0f);
        showView.setTranslationY(shift);
        showView.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(220L)
                .setInterpolator(EMPHASIZED_DECEL)
                .setListener(null)
                .start();
    }

    /**
     * Wraps a bottom-sheet view in an interactive swipe-down-to-dismiss container.
     * Cooperates cleanly with an optional inner ScrollView (intercepts downward drags only when
     * scrolled to the top), fades the window dim proportionally, snaps back via SPRING_FAST,
     * and slides off cleanly via EMPHASIZED_ACCEL when pulled past threshold or flung downward.
     */
    public static View wrapSwipeDismissSheet(Context ctx, final Dialog dialog, final View content,
                                             final ScrollView innerScroll, final Runnable onDismissHaptic) {
        return wrapSwipeDismissSheet(ctx, dialog, content, innerScroll, onDismissHaptic, null);
    }

    public static View wrapSwipeDismissSheet(Context ctx, final Dialog dialog, final View content,
                                             final ScrollView innerScroll, final Runnable onDismissHaptic,
                                             final Runnable onSnapBackHaptic) {
        final float density = ctx.getResources().getDisplayMetrics().density;
        final float touchSlop = ViewConfiguration.get(ctx).getScaledTouchSlop();
        final float dismissVel = 900f * density;
        final float snapBackUpVel = -240f * density;

        FrameLayout wrapper = new FrameLayout(ctx) {
            private float startY;
            private float startX;
            private float dragY;
            private boolean dragging;
            private VelocityTracker vt;

            private boolean canPullDown() {
                return innerScroll == null || innerScroll.getScrollY() <= 0;
            }

            @Override
            public boolean onInterceptTouchEvent(MotionEvent ev) {
                int act = ev.getActionMasked();
                if (act == MotionEvent.ACTION_DOWN) {
                    startX = ev.getRawX();
                    startY = ev.getRawY();
                    dragY = 0f;
                    dragging = false;
                    if (vt != null) vt.recycle();
                    vt = VelocityTracker.obtain();
                    vt.addMovement(ev);
                    return false;
                }
                if (act == MotionEvent.ACTION_MOVE) {
                    if (vt != null) vt.addMovement(ev);
                    float dx = Math.abs(ev.getRawX() - startX);
                    float dy = ev.getRawY() - startY;
                    if (dy > touchSlop && dy > dx * 1.15f && canPullDown()) {
                        dragging = true;
                        startY = ev.getRawY();
                        return true;
                    }
                }
                if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                    if (vt != null) { vt.recycle(); vt = null; }
                    dragging = false;
                }
                return false;
            }

            @Override
            public boolean onTouchEvent(MotionEvent ev) {
                int act = ev.getActionMasked();
                if (act == MotionEvent.ACTION_DOWN) {
                    startX = ev.getRawX();
                    startY = ev.getRawY();
                    dragY = 0f;
                    dragging = false;
                    if (vt != null) vt.recycle();
                    vt = VelocityTracker.obtain();
                    vt.addMovement(ev);
                    return true;
                }
                if (vt == null) vt = VelocityTracker.obtain();
                vt.addMovement(ev);

                if (act == MotionEvent.ACTION_MOVE) {
                    if (!dragging) {
                        float dx = Math.abs(ev.getRawX() - startX);
                        float dy = ev.getRawY() - startY;
                        if (dy > touchSlop && dy > dx * 1.15f && canPullDown()) {
                            dragging = true;
                            startY = ev.getRawY();
                        } else {
                            return true;
                        }
                    }
                    float dy = ev.getRawY() - startY;
                    dragY = dy >= 0f ? dy : dy * 0.14f; // subtle rubber-band upward
                    setTranslationY(dragY);
                    updateDim(dragY);
                    return true;
                }
                if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                    vt.computeCurrentVelocity(1000);
                    float vy = vt.getYVelocity();
                    vt.recycle();
                    vt = null;
                    boolean wasDragging = dragging;
                    dragging = false;

                    // Adaptive dismiss threshold (~30% of sheet height, clamped 96..180dp).
                    // An explicit upward flick (vy < -240 dp/s) ALWAYS cancels dismiss and snaps back!
                    float threshold = Math.max(96f * density, Math.min(180f * density, getHeight() * 0.30f));
                    boolean flickingUp = vy < snapBackUpVel;
                    boolean shouldDismiss = wasDragging && act == MotionEvent.ACTION_UP && !flickingUp
                            && (dragY > threshold || (vy > dismissVel && dragY > 24f * density));

                    if (shouldDismiss) {
                        if (onDismissHaptic != null) onDismissHaptic.run();
                        float offY = Math.max(getHeight(), 320f * density);
                        animate()
                                .translationY(offY)
                                .alpha(0.35f)
                                .setDuration(175L)
                                .setInterpolator(EMPHASIZED_ACCEL)
                                .setListener(new AnimatorListenerAdapter() {
                                    @Override
                                    public void onAnimationEnd(Animator animation) {
                                        animate().setListener(null);
                                        if (dialog.isShowing()) dialog.dismiss();
                                    }
                                })
                                .start();
                    } else if (wasDragging || dragY != 0f) {
                        if (onSnapBackHaptic != null && dragY > 28f * density) onSnapBackHaptic.run();
                        animate()
                                .translationY(0f)
                                .setDuration(250L)
                                .setInterpolator(SPRING_FAST)
                                .setListener(null)
                                .start();
                        updateDim(0f);
                    }
                    return true;
                }
                return super.onTouchEvent(ev);
            }

            @Override
            protected void onDetachedFromWindow() {
                super.onDetachedFromWindow();
                if (vt != null) {
                    vt.recycle();
                    vt = null;
                }
            }

            private void updateDim(float ty) {
                Window w = dialog.getWindow();
                if (w == null) return;
                float h = Math.max(getHeight(), 280f * density);
                float frac = Math.max(0f, Math.min(1f, ty / h));
                w.setDimAmount(0.55f * (1f - frac * 0.85f));
            }
        };
        wrapper.addView(content, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        return wrapper;
    }
}
