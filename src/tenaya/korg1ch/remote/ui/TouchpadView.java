// SPDX-License-Identifier: GPL-3.0-or-later
package tenaya.korg1ch.remote.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;

import tenaya.korg1ch.remote.R;
import tenaya.korg1ch.remote.haptic.HapticHelper;
import tenaya.korg1ch.remote.protocol.AtvRemoteClient;

/**
 * 360-degree inertial swipe touchpad (44dp rounded surface, 48dp elastic center indicator,
 * icon+text hints, 5-step sensitivity + 5-step scroll inertia tail, layered haptics)
 * and circular 8-way analog D-pad.
 */
public final class TouchpadView extends View {
    public static final int DEFAULT_SENS = 2; // 0..4 (5 stops)
    public static final int DEFAULT_TAIL = 2; // 0..4 (5 stops, 0 = Off)

    private static final float[] STEP_DP = {68f, 56f, 46f, 36f, 26f};
    private static final int[] TAIL_TICKS = {0, 2, 4, 6, 9};
    private static final float[] TAIL_VEL_MULT = {0f, 0.42f, 0.56f, 0.72f, 0.88f};
    private static final double[] TAIL_DECAY = {0.0001, 0.0005, 0.0018, 0.007, 0.025};

    private static final long LONG_PRESS_HINT_MS = 135L;
    private static final long LONG_PRESS_MS = 280L;
    private static final long DPAD_REPEAT_INITIAL_MS = 240L;
    private static final int[] DIAG_KEYS = {11, 13, 15, 17};
    private static final float[] DIAG_SX = {1f, 1f, -1f, -1f};
    private static final float[] DIAG_SY = {-1f, 1f, 1f, -1f};

    public interface Callback {
        void onKey(int keyCode, int direction);
    }

    private final DynamicTheme theme;
    private final HapticHelper haptic;
    private final Callback callback;
    private final float density;

    private final Paint cardPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pulseRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hintIconStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hintIconFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dpadCenterBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dpadArrowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dpadHighlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF cardRect = new RectF();
    private final RectF dpadOuterRect = new RectF();
    private final RectF tmpRect = new RectF();
    private final Path chevronPath = new Path();
    private final Path iconPath = new Path();

    private final String hintSwipe;
    private final String hintTap;
    private final float hintTextHalfH;
    private final float hintSwipeW;
    private final float hintTapW;

    private boolean dpadMode = false;
    private int sensitivity = DEFAULT_SENS;
    private int scrollTail = DEFAULT_TAIL;

    private int activePointerId = MotionEvent.INVALID_POINTER_ID;
    private float downX, downY;
    private float lastX, lastY;
    private float accumX, accumY;
    private float touchX, touchY;
    private boolean touching = false;
    private boolean dragged = false;
    private boolean twoFingerGesture = false;
    private boolean twoFingerDragged = false;
    private boolean twoFingerConsumed = false;
    private boolean longPressActive = false;

    private float dotOffsetX = 0f;
    private float dotOffsetY = 0f;
    private float touchGlowFrac = 0f;
    private float okPulseFrac = 1f;
    private float okPulseX = 0f;
    private float okPulseY = 0f;
    private ValueAnimator springAnim;
    private ValueAnimator glowAnim;
    private ValueAnimator pulseAnim;

    private VelocityTracker velocityTracker;
    private float flingVx, flingVy;
    private float flingAccumX, flingAccumY;
    private int flingTicksLeft = 0;
    private int flingTicksTotal = 1;
    private long lastFlingTime;

    private int pressedDpadKey = 0; // 0=none, 1=CENTER, 10..17=8-way stick (N,NE,E,SE,S,SW,W,NW)
    private float stickOffsetX = 0f;
    private float stickOffsetY = 0f;
    private float stickMag = 0f;
    private boolean stickDiagPhase = false;
    private ValueAnimator stickSpringAnim;

    private final Runnable longPressHintTask = new Runnable() {
        @Override
        public void run() {
            if (!touching || dragged || twoFingerGesture || longPressActive) return;
            if (dpadMode && pressedDpadKey != KeyEvent.KEYCODE_DPAD_CENTER) return;
            haptic.longPressHint();
        }
    };

    private final Runnable longPressTask = new Runnable() {
        @Override
        public void run() {
            if (!touching || dragged || twoFingerGesture) return;
            if (dpadMode && pressedDpadKey != KeyEvent.KEYCODE_DPAD_CENTER) return;
            longPressActive = true;
            haptic.forceDeepPress();
            emitKey(KeyEvent.KEYCODE_DPAD_CENTER, AtvRemoteClient.DIR_START_LONG);
            triggerPulse(dpadMode ? getWidth() * 0.5f : touchX, dpadMode ? getHeight() * 0.5f : touchY);
            invalidate();
        }
    };

    private final Runnable dpadRepeatTask = new Runnable() {
        @Override
        public void run() {
            if (!dpadMode || !touching || pressedDpadKey < 10) return;
            emitStickDirection(pressedDpadKey);
            long interval = Math.round(155f - 85f * stickMag);
            postDelayed(this, Math.max(65L, interval));
        }
    };

    private final Runnable flingTask = new Runnable() {
        @Override
        public void run() {
            if (flingTicksLeft <= 0) {
                stopFling();
                return;
            }
            long now = System.nanoTime();
            float dt = (now - lastFlingTime) / 1_000_000_000f;
            lastFlingTime = now;
            if (dt <= 0f || dt > 0.08f) dt = 0.016f;

            flingAccumX += flingVx * dt;
            flingAccumY += flingVy * dt;

            float step = stepPx();
            boolean fired = false;
            while (Math.abs(flingAccumX) >= step && flingTicksLeft > 0) {
                int key = flingAccumX > 0 ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT;
                flingAccumX -= Math.signum(flingAccumX) * step;
                flingTicksLeft--;
                haptic.flingTick((float) flingTicksLeft / Math.max(1, flingTicksTotal), flingTicksLeft == 0);
                emitKey(key, AtvRemoteClient.DIR_SHORT);
                fired = true;
            }
            while (Math.abs(flingAccumY) >= step && flingTicksLeft > 0) {
                int key = flingAccumY > 0 ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP;
                flingAccumY -= Math.signum(flingAccumY) * step;
                flingTicksLeft--;
                if (!fired) {
                    haptic.flingTick((float) flingTicksLeft / Math.max(1, flingTicksTotal), flingTicksLeft == 0);
                }
                emitKey(key, AtvRemoteClient.DIR_SHORT);
            }

            float decay = (float) Math.pow(TAIL_DECAY[scrollTail], dt);
            flingVx *= decay;
            flingVy *= decay;

            if (flingTicksLeft > 0 && Math.hypot(flingVx, flingVy) > dp(280f)) {
                postOnAnimation(this);
            } else {
                stopFling();
            }
        }
    };

    public TouchpadView(Context ctx, DynamicTheme theme, HapticHelper haptic, Callback callback) {
        super(ctx);
        this.theme = theme;
        this.haptic = haptic;
        this.callback = callback;
        this.density = ctx.getResources().getDisplayMetrics().density;

        this.hintSwipe = ctx.getString(R.string.hint_swipe);
        this.hintTap = ctx.getString(R.string.hint_tap);

        cardPaint.setColor(theme.surface);
        cardPaint.setStyle(Paint.Style.FILL);

        borderPaint.setColor(theme.cardStroke);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(dp(1.2f));

        dotPaint.setColor(theme.indicator);
        dotPaint.setStyle(Paint.Style.FILL);

        glowPaint.setColor(theme.accent);
        glowPaint.setStyle(Paint.Style.FILL);

        pulseRingPaint.setColor(theme.accent);
        pulseRingPaint.setStyle(Paint.Style.STROKE);
        pulseRingPaint.setStrokeWidth(dp(2.4f));

        hintPaint.setColor(theme.muted);
        hintPaint.setTextAlign(Paint.Align.LEFT);
        hintPaint.setTextSize(dp(14f));
        hintPaint.setAlpha(185);
        Paint.FontMetrics fm = hintPaint.getFontMetrics();
        this.hintTextHalfH = (fm.descent + fm.ascent) * 0.5f;
        this.hintSwipeW = hintPaint.measureText(hintSwipe);
        this.hintTapW = hintPaint.measureText(hintTap);

        hintIconStroke.setColor(theme.muted);
        hintIconStroke.setAlpha(185);
        hintIconStroke.setStyle(Paint.Style.STROKE);
        hintIconStroke.setStrokeWidth(1.9f);
        hintIconStroke.setStrokeCap(Paint.Cap.ROUND);
        hintIconStroke.setStrokeJoin(Paint.Join.ROUND);

        hintIconFill.setColor(theme.muted);
        hintIconFill.setAlpha(185);
        hintIconFill.setStyle(Paint.Style.FILL);

        dpadCenterBorderPaint.setColor(theme.cardStroke);
        dpadCenterBorderPaint.setStyle(Paint.Style.STROKE);
        dpadCenterBorderPaint.setStrokeWidth(dp(1.5f));

        dpadArrowPaint.setColor(theme.indicator);
        dpadArrowPaint.setStyle(Paint.Style.STROKE);
        dpadArrowPaint.setStrokeWidth(dp(3.2f));
        dpadArrowPaint.setStrokeCap(Paint.Cap.ROUND);
        dpadArrowPaint.setStrokeJoin(Paint.Join.ROUND);

        dpadHighlightPaint.setColor((theme.accent & 0x00FFFFFF) | 0x2E000000);
        dpadHighlightPaint.setStyle(Paint.Style.FILL);

        setFocusable(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        setContentDescription(ctx.getString(R.string.cd_touchpad));
    }

    public void setDpadMode(boolean enabled) {
        if (this.dpadMode == enabled) return;
        cancelActiveInteractions();
        setContentDescription(getContext().getString(enabled ? R.string.cd_dpad : R.string.cd_touchpad));
        if (getWidth() > 0) {
            animate().cancel();
            animate()
                    .alpha(0f)
                    .scaleX(0.93f)
                    .scaleY(0.93f)
                    .setDuration(110L)
                    .setInterpolator(UiDrawables.EMPHASIZED_ACCEL)
                    .setListener(new AnimatorListenerAdapter() {
                        @Override
                        public void onAnimationEnd(Animator animation) {
                            animate().setListener(null);
                            dpadMode = enabled;
                            invalidate();
                            animate()
                                    .alpha(1f)
                                    .scaleX(1f)
                                    .scaleY(1f)
                                    .setDuration(240L)
                                    .setInterpolator(UiDrawables.SPRING_FAST)
                                    .start();
                        }
                    })
                    .start();
        } else {
            this.dpadMode = enabled;
            invalidate();
        }
    }

    public boolean isDpadMode() {
        return dpadMode;
    }

    public void setSensitivity(int level) {
        this.sensitivity = Math.max(0, Math.min(4, level));
    }

    public int getSensitivity() {
        return sensitivity;
    }

    public void setScrollTail(int level) {
        this.scrollTail = Math.max(0, Math.min(4, level));
    }

    public int getScrollTail() {
        return scrollTail;
    }

    private float stepPx() {
        return dp(STEP_DP[sensitivity]);
    }

    private void stopFling() {
        flingVx = 0f;
        flingVy = 0f;
        flingAccumX = 0f;
        flingAccumY = 0f;
        flingTicksLeft = 0;
    }

    private float dp(float v) {
        return v * density;
    }

    private void emitKey(int keyCode, int dir) {
        if (callback != null) {
            callback.onKey(keyCode, dir);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        cancelActiveInteractions();
    }

    private void cancelActiveInteractions() {
        removeCallbacks(flingTask);
        removeCallbacks(longPressHintTask);
        removeCallbacks(longPressTask);
        removeCallbacks(dpadRepeatTask);
        if (springAnim != null) { springAnim.cancel(); springAnim = null; }
        if (stickSpringAnim != null) { stickSpringAnim.cancel(); stickSpringAnim = null; }
        if (glowAnim != null) { glowAnim.cancel(); glowAnim = null; }
        if (pulseAnim != null) { pulseAnim.cancel(); pulseAnim = null; }
        if (velocityTracker != null) {
            velocityTracker.recycle();
            velocityTracker = null;
        }
        if (longPressActive) {
            longPressActive = false;
            emitKey(KeyEvent.KEYCODE_DPAD_CENTER, AtvRemoteClient.DIR_END_LONG);
        }
        touching = false;
        touchGlowFrac = 0f;
        okPulseFrac = 1f;
        pressedDpadKey = 0;
        activePointerId = MotionEvent.INVALID_POINTER_ID;
        dotOffsetX = 0f;
        dotOffsetY = 0f;
        stickOffsetX = 0f;
        stickOffsetY = 0f;
        stickMag = 0f;
        stopFling();
    }

    private void animateTouchGlow(boolean active) {
        if (glowAnim != null) glowAnim.cancel();
        glowAnim = ValueAnimator.ofFloat(touchGlowFrac, active ? 1f : 0f);
        glowAnim.setDuration(active ? 115L : 220L);
        glowAnim.setInterpolator(UiDrawables.EMPHASIZED_DECEL);
        glowAnim.addUpdateListener(a -> {
            touchGlowFrac = (Float) a.getAnimatedValue();
            invalidate();
        });
        glowAnim.start();
    }

    private void triggerPulse(float x, float y) {
        okPulseX = x;
        okPulseY = y;
        if (pulseAnim != null) pulseAnim.cancel();
        okPulseFrac = 0f;
        pulseAnim = ValueAnimator.ofFloat(0f, 1f);
        pulseAnim.setDuration(290L);
        pulseAnim.setInterpolator(UiDrawables.EMPHASIZED_DECEL);
        pulseAnim.addUpdateListener(a -> {
            okPulseFrac = (Float) a.getAnimatedValue();
            invalidate();
        });
        pulseAnim.start();
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        return dpadMode ? handleDpadTouch(ev) : handleTouchpad(ev);
    }

    private boolean handleTouchpad(MotionEvent ev) {
        int action = ev.getActionMasked();

        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                removeCallbacks(flingTask);
                stopFling();
                removeCallbacks(longPressHintTask);
                removeCallbacks(longPressTask);
                if (springAnim != null) {
                    springAnim.cancel();
                    springAnim = null;
                }
                if (velocityTracker != null) {
                    velocityTracker.recycle();
                }
                velocityTracker = VelocityTracker.obtain();
                velocityTracker.addMovement(ev);

                activePointerId = ev.getPointerId(0);
                downX = ev.getX(0);
                downY = ev.getY(0);
                lastX = downX;
                lastY = downY;
                touchX = downX;
                touchY = downY;
                accumX = 0f;
                accumY = 0f;
                touching = true;
                dragged = false;
                twoFingerGesture = false;
                twoFingerDragged = false;
                twoFingerConsumed = false;
                longPressActive = false;

                haptic.touchContact();
                animateTouchGlow(true);
                postDelayed(longPressHintTask, LONG_PRESS_HINT_MS);
                postDelayed(longPressTask, LONG_PRESS_MS);
                invalidate();
                return true;
            }

            case MotionEvent.ACTION_POINTER_DOWN: {
                if (ev.getPointerCount() >= 2) {
                    twoFingerGesture = true;
                    removeCallbacks(longPressHintTask);
                    removeCallbacks(longPressTask);
                    if (longPressActive) {
                        longPressActive = false;
                        emitKey(KeyEvent.KEYCODE_DPAD_CENTER, AtvRemoteClient.DIR_END_LONG);
                    }
                    int idx = ev.findPointerIndex(activePointerId);
                    if (idx >= 0) {
                        lastX = ev.getX(idx);
                        lastY = ev.getY(idx);
                    }
                    accumX = 0f;
                    accumY = 0f;
                }
                return true;
            }

            case MotionEvent.ACTION_MOVE: {
                if (velocityTracker != null) {
                    velocityTracker.addMovement(ev);
                }
                int idx = ev.findPointerIndex(activePointerId);
                if (idx < 0) return true;

                float x = ev.getX(idx);
                float y = ev.getY(idx);
                float dx = x - lastX;
                float dy = y - lastY;
                lastX = x;
                lastY = y;
                touchX = x;
                touchY = y;

                if (longPressActive) {
                    invalidate();
                    return true;
                }

                float slop = dp(11f);
                if (!dragged && Math.hypot(x - downX, y - downY) > slop) {
                    dragged = true;
                    removeCallbacks(longPressHintTask);
                    removeCallbacks(longPressTask);
                }
                if (twoFingerGesture && !twoFingerDragged && Math.hypot(dx, dy) > dp(4f)) {
                    twoFingerDragged = true;
                }

                float mult = (ev.getPointerCount() >= 2) ? 1.75f : 1.0f;
                accumX += dx * mult;
                accumY += dy * mult;

                // Smooth 360-degree radial thumbstick dot pull (circular clamp)
                float maxPull = dp(36f);
                dotOffsetX += dx * 0.34f;
                dotOffsetY += dy * 0.34f;
                float pullDist = (float) Math.hypot(dotOffsetX, dotOffsetY);
                if (pullDist > maxPull && pullDist > 0.001f) {
                    dotOffsetX = (dotOffsetX / pullDist) * maxPull;
                    dotOffsetY = (dotOffsetY / pullDist) * maxPull;
                }

                // True 360-degree stick logic: both X and Y axes fire independently for smooth diagonal traversal
                float step = stepPx();
                float speedNorm = clamp((float) Math.hypot(dx, dy) / dp(28f), 0f, 1f);
                float hapticPower = 0.42f + 0.38f * speedNorm;
                boolean ticked = false;

                while (Math.abs(accumX) >= step) {
                    int key = accumX > 0 ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT;
                    accumX -= Math.signum(accumX) * step;
                    dragged = true;
                    twoFingerDragged = twoFingerGesture || twoFingerDragged;
                    haptic.navSwipe(false, hapticPower);
                    ticked = true;
                    emitKey(key, AtvRemoteClient.DIR_SHORT);
                }
                while (Math.abs(accumY) >= step) {
                    int key = accumY > 0 ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP;
                    accumY -= Math.signum(accumY) * step;
                    dragged = true;
                    twoFingerDragged = twoFingerGesture || twoFingerDragged;
                    if (!ticked) {
                        haptic.navSwipe(true, hapticPower);
                        ticked = true;
                    }
                    emitKey(key, AtvRemoteClient.DIR_SHORT);
                }

                invalidate();
                return true;
            }

            case MotionEvent.ACTION_POINTER_UP: {
                int upIdx = ev.getActionIndex();
                int upId = ev.getPointerId(upIdx);

                if (twoFingerGesture && !twoFingerDragged && !twoFingerConsumed && ev.getPointerCount() == 2) {
                    twoFingerConsumed = true;
                    haptic.backStep();
                    triggerPulse(getWidth() * 0.5f, getHeight() * 0.5f);
                    emitKey(KeyEvent.KEYCODE_BACK, AtvRemoteClient.DIR_SHORT);
                }

                if (upId == activePointerId) {
                    int newIdx = (upIdx == 0) ? 1 : 0;
                    if (newIdx < ev.getPointerCount()) {
                        activePointerId = ev.getPointerId(newIdx);
                        lastX = ev.getX(newIdx);
                        lastY = ev.getY(newIdx);
                        touchX = lastX;
                        touchY = lastY;
                        accumX = 0f;
                        accumY = 0f;
                        if (velocityTracker != null) {
                            velocityTracker.clear();
                        }
                    }
                }
                return true;
            }

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                removeCallbacks(longPressHintTask);
                removeCallbacks(longPressTask);
                boolean isUp = (action == MotionEvent.ACTION_UP);

                boolean startedFling = false;
                if (longPressActive) {
                    longPressActive = false;
                    haptic.buttonRelease();
                    emitKey(KeyEvent.KEYCODE_DPAD_CENTER, AtvRemoteClient.DIR_END_LONG);
                } else if (isUp && !dragged && !twoFingerGesture && !twoFingerConsumed) {
                    haptic.okForceClick();
                    triggerPulse(touchX, touchY);
                    emitKey(KeyEvent.KEYCODE_DPAD_CENTER, AtvRemoteClient.DIR_SHORT);
                } else if (isUp && dragged && !twoFingerGesture && velocityTracker != null && TAIL_TICKS[scrollTail] > 0) {
                    velocityTracker.computeCurrentVelocity(1000, dp(1800f));
                    float vx = velocityTracker.getXVelocity(activePointerId);
                    float vy = velocityTracker.getYVelocity(activePointerId);
                    if (Math.hypot(vx, vy) > dp(1050f)) {
                        startedFling = true;
                        float mult = TAIL_VEL_MULT[scrollTail];
                        float ax = Math.abs(vx);
                        float ay = Math.abs(vy);
                        // Preserve 2D diagonal fling when both axes are significant (>= 35% of dominant)
                        if (ax >= ay) {
                            flingVx = vx * mult;
                            flingVy = (ay >= ax * 0.35f) ? vy * mult : 0f;
                        } else {
                            flingVy = vy * mult;
                            flingVx = (ax >= ay * 0.35f) ? vx * mult : 0f;
                        }
                        flingAccumX = 0f;
                        flingAccumY = 0f;
                        flingTicksTotal = TAIL_TICKS[scrollTail];
                        flingTicksLeft = flingTicksTotal;
                        lastFlingTime = System.nanoTime();
                        postOnAnimation(flingTask);
                    }
                }

                if (velocityTracker != null) {
                    velocityTracker.recycle();
                    velocityTracker = null;
                }
                touching = false;
                activePointerId = MotionEvent.INVALID_POINTER_ID;
                animateTouchGlow(false);
                boolean deepPull = !startedFling && isUp && Math.hypot(dotOffsetX, dotOffsetY) > dp(22f);
                springDotBack(deepPull);
                invalidate();
                return true;
            }
        }
        return super.onTouchEvent(ev);
    }

    private boolean handleDpadTouch(MotionEvent ev) {
        int action = ev.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                removeCallbacks(longPressHintTask);
                removeCallbacks(longPressTask);
                removeCallbacks(dpadRepeatTask);
                if (stickSpringAnim != null) {
                    stickSpringAnim.cancel();
                    stickSpringAnim = null;
                }
                activePointerId = ev.getPointerId(0);
                touching = true;
                dragged = false;
                longPressActive = false;
                stickDiagPhase = false;
                downX = ev.getX(0);
                downY = ev.getY(0);
                updateStickFromTouch(downX, downY, true);
                invalidate();
                return true;
            }

            case MotionEvent.ACTION_MOVE: {
                if (longPressActive) return true;
                int idx = ev.findPointerIndex(activePointerId);
                if (idx < 0) return true;
                float mx = ev.getX(idx);
                float my = ev.getY(idx);
                if (!dragged && Math.hypot(mx - downX, my - downY) > dp(12f)) {
                    dragged = true;
                    removeCallbacks(longPressHintTask);
                    removeCallbacks(longPressTask);
                }
                updateStickFromTouch(mx, my, false);
                invalidate();
                return true;
            }

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                removeCallbacks(longPressHintTask);
                removeCallbacks(longPressTask);
                removeCallbacks(dpadRepeatTask);
                boolean isUp = (action == MotionEvent.ACTION_UP);

                if (longPressActive) {
                    longPressActive = false;
                    haptic.buttonRelease();
                    emitKey(KeyEvent.KEYCODE_DPAD_CENTER, AtvRemoteClient.DIR_END_LONG);
                } else if (isUp && !dragged && pressedDpadKey == KeyEvent.KEYCODE_DPAD_CENTER) {
                    haptic.okForceClick();
                    triggerPulse(getWidth() * 0.5f, getHeight() * 0.5f);
                    emitKey(KeyEvent.KEYCODE_DPAD_CENTER, AtvRemoteClient.DIR_SHORT);
                }
                touching = false;
                activePointerId = MotionEvent.INVALID_POINTER_ID;
                pressedDpadKey = 0;
                stickMag = 0f;
                springStickBack();
                invalidate();
                return true;
            }
        }
        return super.onTouchEvent(ev);
    }

    private void updateStickFromTouch(float x, float y, boolean isDown) {
        float cx = getWidth() * 0.5f;
        float cy = getHeight() * 0.5f;
        float minDim = Math.min(getWidth(), getHeight());
        float outerR = minDim * 0.495f;
        float okR = outerR * 0.34f;
        float maxTravel = outerR * 0.42f;

        float dx = x - cx;
        float dy = y - cy;
        float dist = (float) Math.hypot(dx, dy);

        if (isDown && dist > outerR) {
            pressedDpadKey = 0;
            return;
        }

        // Move analog knob smoothly toward thumb
        if (dist <= okR * 0.85f && !dragged) {
            stickOffsetX = dx * 0.25f;
            stickOffsetY = dy * 0.25f;
            stickMag = 0f;
            if (isDown) {
                pressedDpadKey = KeyEvent.KEYCODE_DPAD_CENTER;
                haptic.touchContact();
                postDelayed(longPressHintTask, LONG_PRESS_HINT_MS);
                postDelayed(longPressTask, LONG_PRESS_MS);
            }
            return;
        }

        if (dist > 0.001f) {
            float pull = Math.min(dist, maxTravel);
            stickOffsetX = (dx / dist) * pull;
            stickOffsetY = (dy / dist) * pull;
        }

        if (dist <= okR * 0.72f) {
            removeCallbacks(dpadRepeatTask);
            pressedDpadKey = KeyEvent.KEYCODE_DPAD_CENTER;
            stickMag = 0f;
            return;
        }

        removeCallbacks(longPressHintTask);
        removeCallbacks(longPressTask);
        stickMag = clamp((dist - okR * 0.72f) / Math.max(1f, outerR - okR * 0.72f), 0f, 1f);

        // Resolve 8-way direction: 10=N, 11=NE, 12=E, 13=SE, 14=S, 15=SW, 16=W, 17=NW
        double deg = Math.toDegrees(Math.atan2(dy, dx)); // -180..180, 0=E, -90=N
        double shifted = (deg + 90.0 + 22.5 + 360.0) % 360.0;
        int sector = (int) (shifted / 45.0) % 8;
        int nextKey = 10 + sector;

        if (nextKey != pressedDpadKey) {
            boolean crossingSector = (pressedDpadKey >= 10);
            pressedDpadKey = nextKey;
            removeCallbacks(dpadRepeatTask);
            if (crossingSector) {
                haptic.stickGate(stickMag);
            }
            emitStickDirection(pressedDpadKey, !crossingSector);
            postDelayed(dpadRepeatTask, isDown ? DPAD_REPEAT_INITIAL_MS : Math.max(85L, Math.round(160f - 80f * stickMag)));
        }
    }

    private void emitStickDirection(int dir) {
        emitStickDirection(dir, true);
    }

    private void emitStickDirection(int dir, boolean withHaptic) {
        boolean vertical = (dir == 10 || dir == 14);
        if (withHaptic) {
            haptic.navSwipe(vertical, 0.44f + 0.36f * stickMag);
        }
        switch (dir) {
            case 10: emitKey(KeyEvent.KEYCODE_DPAD_UP, AtvRemoteClient.DIR_SHORT); break;
            case 12: emitKey(KeyEvent.KEYCODE_DPAD_RIGHT, AtvRemoteClient.DIR_SHORT); break;
            case 14: emitKey(KeyEvent.KEYCODE_DPAD_DOWN, AtvRemoteClient.DIR_SHORT); break;
            case 16: emitKey(KeyEvent.KEYCODE_DPAD_LEFT, AtvRemoteClient.DIR_SHORT); break;
            case 11: // NE
                emitKey(stickDiagPhase ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_UP, AtvRemoteClient.DIR_SHORT);
                stickDiagPhase = !stickDiagPhase;
                break;
            case 13: // SE
                emitKey(stickDiagPhase ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_DOWN, AtvRemoteClient.DIR_SHORT);
                stickDiagPhase = !stickDiagPhase;
                break;
            case 15: // SW
                emitKey(stickDiagPhase ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_DOWN, AtvRemoteClient.DIR_SHORT);
                stickDiagPhase = !stickDiagPhase;
                break;
            case 17: // NW
                emitKey(stickDiagPhase ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_UP, AtvRemoteClient.DIR_SHORT);
                stickDiagPhase = !stickDiagPhase;
                break;
        }
    }

    private void springStickBack() {
        final float sx = stickOffsetX;
        final float sy = stickOffsetY;
        if (Math.abs(sx) < 0.5f && Math.abs(sy) < 0.5f) {
            stickOffsetX = 0f;
            stickOffsetY = 0f;
            return;
        }
        if (stickSpringAnim != null) stickSpringAnim.cancel();
        stickSpringAnim = ValueAnimator.ofFloat(1f, 0f);
        stickSpringAnim.setDuration(290L);
        stickSpringAnim.setInterpolator(UiDrawables.SPRING_EXPRESSIVE);
        stickSpringAnim.addUpdateListener(a -> {
            float f = (Float) a.getAnimatedValue();
            stickOffsetX = sx * f;
            stickOffsetY = sy * f;
            invalidate();
        });
        stickSpringAnim.start();
    }

    private void springDotBack(final boolean settleTick) {
        final float startX = dotOffsetX;
        final float startY = dotOffsetY;
        if (Math.abs(startX) < 0.5f && Math.abs(startY) < 0.5f) {
            dotOffsetX = 0f;
            dotOffsetY = 0f;
            return;
        }
        if (springAnim != null) springAnim.cancel();
        springAnim = ValueAnimator.ofFloat(1f, 0f);
        springAnim.setDuration(300L);
        springAnim.setInterpolator(UiDrawables.SPRING_EXPRESSIVE);
        springAnim.addUpdateListener(a -> {
            float f = (Float) a.getAnimatedValue();
            dotOffsetX = startX * f;
            dotOffsetY = startY * f;
            invalidate();
        });
        if (settleTick) {
            springAnim.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    if (!touching) haptic.elasticSettle();
                }
            });
        }
        springAnim.start();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        if (dpadMode) {
            drawDpad(c, w, h);
        } else {
            drawTouchpad(c, w, h);
        }
    }

    private void drawTouchpad(Canvas c, float w, float h) {
        float pad = dp(1f);
        float radius = dp(44f);
        cardRect.set(pad, pad, w - pad, h - pad);
        c.drawRoundRect(cardRect, radius, radius, cardPaint);
        c.drawRoundRect(cardRect, radius, radius, borderPaint);

        float cx = w * 0.5f;
        boolean compactH = h < dp(245f);
        boolean hideHints = h < dp(168f);
        float row2Y = h - dp(compactH ? 20f : 38f);
        float row1Y = row2Y - dp(compactH ? 22f : 28f);
        float dotRadiusBase = dp(compactH ? 21f : 24f);
        float cy = hideHints ? (h * 0.5f) : (compactH ? Math.min(h * 0.40f, row1Y - dotRadiusBase - dp(22f)) : (h * 0.5f));

        if (touchGlowFrac > 0.01f) {
            float glowR = dp(longPressActive ? 58f : 38f) * (0.72f + 0.28f * touchGlowFrac);
            glowPaint.setAlpha((int) (46 * touchGlowFrac));
            c.drawCircle(touchX, touchY, glowR, glowPaint);
        }

        // Expanding M3 Expressive tap/long-press pulse ring
        if (okPulseFrac < 0.99f) {
            float ringR = dotRadiusBase + dp(34f * okPulseFrac);
            pulseRingPaint.setAlpha((int) (175 * (1f - okPulseFrac)));
            c.drawCircle(okPulseX, okPulseY, ringR, pulseRingPaint);
        }

        // Solid center dot with smooth color & tactile scale morph
        int dotCol = (touchGlowFrac > 0.01f)
                ? (Integer) UiDrawables.ARGB_EVAL.evaluate(touchGlowFrac, theme.indicator, theme.accent)
                : theme.indicator;
        float dotR = dotRadiusBase + dp((longPressActive ? 4.5f : 2.2f) * touchGlowFrac);
        dotPaint.setColor(dotCol);
        dotPaint.setAlpha((int) (255 - 55 * touchGlowFrac));
        c.drawCircle(cx + dotOffsetX, cy + dotOffsetY, dotR, dotPaint);
        dotPaint.setAlpha(255);
        dotPaint.setColor(theme.indicator);

        // Two centered bottom hint rows (auto-hidden if height is too tight to keep >= 20dp clearance)
        if (!hideHints && (row1Y - (cy + dotRadiusBase)) >= dp(18f)) {
            float iconSz = dp(compactH ? 15f : 17f);
            float gap = dp(8f);
            drawHintRow(c, cx, row1Y, VectorIcons.SWIPE, hintSwipe, hintSwipeW, iconSz, gap);
            drawHintRow(c, cx, row2Y, VectorIcons.TAP_HAND, hintTap, hintTapW, iconSz, gap);
        }
    }

    private void drawHintRow(Canvas c, float cx, float centerY, int iconKind, String label,
                             float textW, float iconSz, float gap) {
        float totalW = iconSz + gap + textW;
        float startX = cx - totalW * 0.5f;
        VectorIcons.drawIcon(c, iconKind, startX + iconSz * 0.5f, centerY, iconSz,
                hintIconStroke, hintIconFill, iconPath, tmpRect);
        c.drawText(label, startX + iconSz + gap, centerY - hintTextHalfH, hintPaint);
    }

    private void drawDpad(Canvas c, float w, float h) {
        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float minDim = Math.min(getWidth(), getHeight());
        float outerR = minDim * 0.495f;
        float okR = outerR * 0.34f;
        float arrowDist = (outerR + okR) * 0.54f;

        dpadOuterRect.set(cx - outerR, cy - outerR, cx + outerR, cy + outerR);

        // Clean outer dark circle
        c.drawCircle(cx, cy, outerR, cardPaint);

        // Active 45-degree 8-way sector highlight
        if (pressedDpadKey >= 10 && pressedDpadKey <= 17) {
            float startDeg = -112.5f + (pressedDpadKey - 10) * 45f;
            c.drawArc(dpadOuterRect, startDeg, 45f, true, dpadHighlightPaint);
        }

        c.drawCircle(cx, cy, outerR, borderPaint);

        // Four cardinal directional chevrons
        drawChevron(c, cx, cy - arrowDist, 0, pressedDpadKey == 10 || pressedDpadKey == 11 || pressedDpadKey == 17);
        drawChevron(c, cx, cy + arrowDist, 1, pressedDpadKey == 14 || pressedDpadKey == 13 || pressedDpadKey == 15);
        drawChevron(c, cx - arrowDist, cy, 2, pressedDpadKey == 16 || pressedDpadKey == 15 || pressedDpadKey == 17);
        drawChevron(c, cx + arrowDist, cy, 3, pressedDpadKey == 12 || pressedDpadKey == 11 || pressedDpadKey == 13);

        // Four subtle diagonal indicator dots at 45 degrees (NE, SE, SW, NW) — zero per-frame allocations
        float diagDist = arrowDist * 0.7071f;
        for (int i = 0; i < 4; i++) {
            boolean active = (pressedDpadKey == DIAG_KEYS[i]);
            dotPaint.setColor(active ? theme.accent : theme.indicator);
            dotPaint.setAlpha(active ? 255 : 150);
            c.drawCircle(cx + DIAG_SX[i] * diagDist, cy + DIAG_SY[i] * diagDist,
                    active ? dp(5.5f) : dp(3.5f), dotPaint);
        }
        dotPaint.setAlpha(255);

        if (okPulseFrac < 0.99f) {
            float ringR = okR + dp(26f * okPulseFrac);
            pulseRingPaint.setAlpha((int) (175 * (1f - okPulseFrac)));
            c.drawCircle(cx, cy, ringR, pulseRingPaint);
        }

        // Movable analog thumbstick center knob
        float knobX = cx + stickOffsetX;
        float knobY = cy + stickOffsetY;
        boolean knobActive = (pressedDpadKey == KeyEvent.KEYCODE_DPAD_CENTER || pressedDpadKey >= 10);
        dotPaint.setColor(knobActive ? theme.accent : theme.indicator);
        dotPaint.setAlpha(knobActive ? 210 : 255);
        c.drawCircle(knobX, knobY, okR, dotPaint);
        dotPaint.setAlpha(255);
        dotPaint.setColor(theme.indicator);
        c.drawCircle(knobX, knobY, okR, dpadCenterBorderPaint);
    }

    private void drawChevron(Canvas c, float x, float y, int dir, boolean active) {
        float s = dp(10.5f);
        dpadArrowPaint.setColor(active ? theme.accent : theme.indicator);
        chevronPath.reset();
        switch (dir) {
            case 0:
                chevronPath.moveTo(x - s, y + s * 0.45f);
                chevronPath.lineTo(x, y - s * 0.55f);
                chevronPath.lineTo(x + s, y + s * 0.45f);
                break;
            case 1:
                chevronPath.moveTo(x - s, y - s * 0.45f);
                chevronPath.lineTo(x, y + s * 0.55f);
                chevronPath.lineTo(x + s, y - s * 0.45f);
                break;
            case 2:
                chevronPath.moveTo(x + s * 0.45f, y - s);
                chevronPath.lineTo(x - s * 0.55f, y);
                chevronPath.lineTo(x + s * 0.45f, y + s);
                break;
            case 3:
                chevronPath.moveTo(x - s * 0.45f, y - s);
                chevronPath.lineTo(x + s * 0.55f, y);
                chevronPath.lineTo(x - s * 0.45f, y + s);
                break;
        }
        c.drawPath(chevronPath, dpadArrowPaint);
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
