// SPDX-License-Identifier: GPL-3.0-or-later
package tenaya.korg1ch.remote.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import tenaya.korg1ch.remote.R;
import tenaya.korg1ch.remote.haptic.HapticHelper;
import tenaya.korg1ch.remote.protocol.AtvRemoteClient;

/**
 * Full multi-touch Material 3 Expressive digital gamepad built on pure Android TV Remote v2
 * RemoteKeyInject (START_LONG / END_LONG).
 *
 * Supports up to 6 simultaneous fingers:
 * - Rolling 8-way Cross D-Pad (simultaneous diagonal UP+LEFT / UP+RIGHT / DOWN+LEFT / DOWN+RIGHT)
 * - Rolling A / B / X / Y diamond (hold B and roll onto A seamlessly)
 * - Shoulder bumpers & triggers (L2, L1, R1, R2)
 * - Center system pills (SELECT, HOME, START)
 * - Zero heap allocations in onDraw() and guaranteed END_LONG release on cancel/detach.
 */
public final class GamepadView extends View {
    public interface Callback {
        void onKey(int keyCode, int direction);
    }

    // Bitmask indices for all 15 digital gamepad buttons
    private static final int B_UP = 0;
    private static final int B_DOWN = 1;
    private static final int B_LEFT = 2;
    private static final int B_RIGHT = 3;
    private static final int B_A = 4;
    private static final int B_B = 5;
    private static final int B_X = 6;
    private static final int B_Y = 7;
    private static final int B_L1 = 8;
    private static final int B_R1 = 9;
    private static final int B_L2 = 10;
    private static final int B_R2 = 11;
    private static final int B_SELECT = 12;
    private static final int B_START = 13;
    private static final int B_HOME = 14;
    private static final int BTN_COUNT = 15;

    private static final int[] KEYCODES = {
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_BUTTON_A,
            KeyEvent.KEYCODE_BUTTON_B,
            KeyEvent.KEYCODE_BUTTON_X,
            KeyEvent.KEYCODE_BUTTON_Y,
            KeyEvent.KEYCODE_BUTTON_L1,
            KeyEvent.KEYCODE_BUTTON_R1,
            KeyEvent.KEYCODE_BUTTON_L2,
            KeyEvent.KEYCODE_BUTTON_R2,
            KeyEvent.KEYCODE_BUTTON_SELECT,
            KeyEvent.KEYCODE_BUTTON_START,
            KeyEvent.KEYCODE_HOME
    };

    private static final String[] FACE_LABELS = {"A", "B", "X", "Y"};

    private final DynamicTheme theme;
    private final HapticHelper haptic;
    private final Callback callback;
    private final float density;

    private final Paint surfacePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint surfaceHiPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint accentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint smallLabelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint chevronPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path tmpPath = new Path();
    private final RectF tmpRect = new RectF();

    // Cached geometry recomputed only in onSizeChanged()
    private float dpadCx, dpadCy, dpadOuterR, dpadArmW, dpadArmL;
    private float abxyCx, abxyCy, abxyRingR, faceBtnR;
    private final float[] faceX = new float[4]; // A(bottom), B(right), X(left), Y(top)
    private final float[] faceY = new float[4];
    private final RectF rectL2 = new RectF();
    private final RectF rectL1 = new RectF();
    private final RectF rectR1 = new RectF();
    private final RectF rectR2 = new RectF();
    private final RectF rectSelect = new RectF();
    private final RectF rectHome = new RectF();
    private final RectF rectStart = new RectF();

    private int heldMask = 0;

    public GamepadView(Context ctx, DynamicTheme theme, HapticHelper haptic, Callback callback) {
        super(ctx);
        this.theme = theme;
        this.haptic = haptic;
        this.callback = callback;
        this.density = ctx.getResources().getDisplayMetrics().density;

        surfacePaint.setColor(theme.surface);
        surfacePaint.setStyle(Paint.Style.FILL);

        surfaceHiPaint.setColor(theme.surfaceHi);
        surfaceHiPaint.setStyle(Paint.Style.FILL);

        accentPaint.setColor(theme.accent);
        accentPaint.setStyle(Paint.Style.FILL);

        strokePaint.setColor(theme.cardStroke);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(dp(1.2f));

        glowPaint.setColor((theme.accent & 0x00FFFFFF) | 0x36000000);
        glowPaint.setStyle(Paint.Style.FILL);

        Typeface med = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        labelPaint.setTypeface(med);
        labelPaint.setTextAlign(Paint.Align.CENTER);

        smallLabelPaint.setTypeface(med);
        smallLabelPaint.setTextAlign(Paint.Align.CENTER);

        chevronPaint.setStyle(Paint.Style.STROKE);
        chevronPaint.setStrokeWidth(dp(2.6f));
        chevronPaint.setStrokeCap(Paint.Cap.ROUND);
        chevronPaint.setStrokeJoin(Paint.Join.ROUND);

        iconFillPaint.setStyle(Paint.Style.FILL);
        iconStrokePaint.setStyle(Paint.Style.STROKE);
        iconStrokePaint.setStrokeWidth(1.9f);
        iconStrokePaint.setStrokeCap(Paint.Cap.ROUND);
        iconStrokePaint.setStrokeJoin(Paint.Join.ROUND);

        setFocusable(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        setContentDescription(ctx.getString(R.string.cd_gamepad));
    }

    private float dp(float v) {
        return v * density;
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        releaseAllHeld();
    }

    public void releaseAllHeld() {
        if (heldMask == 0) return;
        int prev = heldMask;
        heldMask = 0;
        for (int i = 0; i < BTN_COUNT; i++) {
            if ((prev & (1 << i)) != 0) {
                emit(KEYCODES[i], AtvRemoteClient.DIR_END_LONG);
            }
        }
        invalidate();
    }

    private void emit(int keyCode, int dir) {
        if (callback != null) callback.onKey(keyCode, dir);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;

        boolean landscape = w > h;
        float padX = dp(landscape ? 22f : 16f);
        float padTop = dp(landscape ? 8f : 12f);
        float shoulderH = dp(landscape ? 42f : 44f);
        float gap = dp(8f);

        if (landscape) {
            // Top bar: [L2][L1]   [SELECT][HOME][START]   [R1][R2]
            float shW = Math.min(dp(86f), (w - padX * 2f) * 0.135f);
            rectL2.set(padX, padTop, padX + shW, padTop + shoulderH);
            rectL1.set(rectL2.right + gap, padTop, rectL2.right + gap + shW, padTop + shoulderH);

            rectR2.set(w - padX - shW, padTop, w - padX, padTop + shoulderH);
            rectR1.set(rectR2.left - gap - shW, padTop, rectR2.left - gap, padTop + shoulderH);

            float sysH = dp(34f);
            float sysY = padTop + (shoulderH - sysH) * 0.5f;
            float sysW = Math.min(dp(72f), (rectR1.left - rectL1.right - gap * 4f) / 3f);
            float homeW = Math.min(dp(44f), sysW);
            float totalSysW = sysW * 2f + homeW + gap * 2f;
            float sx = (w - totalSysW) * 0.5f;
            rectSelect.set(sx, sysY, sx + sysW, sysY + sysH);
            rectHome.set(rectSelect.right + gap, sysY, rectSelect.right + gap + homeW, sysY + sysH);
            rectStart.set(rectHome.right + gap, sysY, rectHome.right + gap + sysW, sysY + sysH);

            float bodyTop = padTop + shoulderH + dp(10f);
            float bodyH = Math.max(dp(120f), h - bodyTop - dp(12f));
            float cy = bodyTop + bodyH * 0.52f;
            float maxR = Math.min(bodyH * 0.45f, (w - padX * 2f) * 0.21f);

            dpadOuterR = Math.max(dp(56f), Math.min(dp(116f), maxR));
            dpadCx = padX + dpadOuterR + dp(14f);
            dpadCy = cy;

            abxyRingR = dpadOuterR * 0.64f;
            faceBtnR = dpadOuterR * 0.34f;
            abxyCx = w - padX - dpadOuterR - dp(14f);
            abxyCy = cy;
        } else {
            // Portrait: ergonomic thumb-zone vertical handheld layout
            // Shoulders sit directly above D-Pad/ABXY; SELECT/HOME/START sit cleanly below
            float halfW = (w - padX * 2f - dp(12f)) * 0.5f;
            dpadOuterR = Math.max(dp(58f), Math.min(halfW * 0.495f, h * 0.19f));

            float sysH = dp(40f);
            float shGap = dp(18f);
            float sysGap = dp(26f);
            float totalBlockH = shoulderH + shGap + dpadOuterR * 2f + sysGap + sysH;
            float blockTop = Math.max(padTop, (h - totalBlockH) * 0.62f);

            // Shoulders directly above left/right thumb clusters
            float shW = (halfW - gap) * 0.5f;
            float shY = blockTop;
            rectL2.set(padX, shY, padX + shW, shY + shoulderH);
            rectL1.set(rectL2.right + gap, shY, rectL2.right + gap + shW, shY + shoulderH);

            float rightStart = w - padX - halfW;
            rectR1.set(rightStart, shY, rightStart + shW, shY + shoulderH);
            rectR2.set(rectR1.right + gap, shY, w - padX, shY + shoulderH);

            // D-Pad (left) + ABXY (right) in natural thumb reach
            float cy = shY + shoulderH + shGap + dpadOuterR;
            dpadCx = padX + halfW * 0.5f;
            dpadCy = cy;

            abxyRingR = dpadOuterR * 0.66f;
            faceBtnR = dpadOuterR * 0.35f;
            abxyCx = w - padX - halfW * 0.5f;
            abxyCy = cy;

            // SELECT / HOME / START anchored below the thumb clusters
            float sysY = cy + dpadOuterR + sysGap;
            float sysW = dp(92f);
            float homeW = dp(56f);
            float totalSysW = sysW * 2f + homeW + gap * 2f;
            float sx = (w - totalSysW) * 0.5f;
            rectSelect.set(sx, sysY, sx + sysW, sysY + sysH);
            rectHome.set(rectSelect.right + gap, sysY, rectSelect.right + gap + homeW, sysY + sysH);
            rectStart.set(rectHome.right + gap, sysY, rectHome.right + gap + sysW, sysY + sysH);
        }

        dpadArmW = dpadOuterR * 0.62f;
        dpadArmL = dpadOuterR * 0.96f;

        // Standard Android / Xbox diamond: A bottom, B right, X left, Y top
        faceX[0] = abxyCx;              faceY[0] = abxyCy + abxyRingR; // A
        faceX[1] = abxyCx + abxyRingR;  faceY[1] = abxyCy;             // B
        faceX[2] = abxyCx - abxyRingR;  faceY[2] = abxyCy;             // X
        faceX[3] = abxyCx;              faceY[3] = abxyCy - abxyRingR; // Y

        labelPaint.setTextSize(faceBtnR * 0.82f);
        smallLabelPaint.setTextSize(dp(landscape ? 12.5f : 12f));
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        int act = ev.getActionMasked();
        if (act == MotionEvent.ACTION_CANCEL) {
            releaseAllHeld();
            return true;
        }

        int upIndex = (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_POINTER_UP)
                ? ev.getActionIndex() : -1;

        int nextMask = 0;
        int count = ev.getPointerCount();
        for (int i = 0; i < count; i++) {
            if (i == upIndex) continue;
            nextMask |= resolvePointerMask(ev.getX(i), ev.getY(i));
        }

        if (nextMask != heldMask) {
            int added = nextMask & ~heldMask;
            int removed = heldMask & ~nextMask;
            heldMask = nextMask;

            // Emit releases first so directional transitions stay crisp
            for (int i = 0; i < BTN_COUNT; i++) {
                if ((removed & (1 << i)) != 0) {
                    emit(KEYCODES[i], AtvRemoteClient.DIR_END_LONG);
                }
            }
            for (int i = 0; i < BTN_COUNT; i++) {
                if ((added & (1 << i)) != 0) {
                    playButtonHaptic(i);
                    emit(KEYCODES[i], AtvRemoteClient.DIR_START_LONG);
                }
            }
            if (added == 0 && removed != 0) {
                haptic.buttonRelease();
            }
            invalidate();
        }
        return true;
    }

    private int resolvePointerMask(float x, float y) {
        // 1. Rolling 8-way D-Pad zone (generous 1.18x hit radius for thumb rolling)
        float dx = x - dpadCx;
        float dy = y - dpadCy;
        float dist = (float) Math.hypot(dx, dy);
        if (dist <= dpadOuterR * 1.18f) {
            if (dist < dpadOuterR * 0.22f) return 0; // deadzone
            double deg = Math.toDegrees(Math.atan2(dy, dx)); // -180..180, 0=E, -90=N
            double shifted = (deg + 90.0 + 22.5 + 360.0) % 360.0;
            int sector = (int) (shifted / 45.0) % 8;
            switch (sector) {
                case 0: return 1 << B_UP;
                case 1: return (1 << B_UP) | (1 << B_RIGHT);
                case 2: return 1 << B_RIGHT;
                case 3: return (1 << B_DOWN) | (1 << B_RIGHT);
                case 4: return 1 << B_DOWN;
                case 5: return (1 << B_DOWN) | (1 << B_LEFT);
                case 6: return 1 << B_LEFT;
                default: return (1 << B_UP) | (1 << B_LEFT);
            }
        }

        // 2. Rolling ABXY face diamond (allows rolling thumb across two adjacent buttons!)
        float adx = x - abxyCx;
        float ady = y - abxyCy;
        if (Math.hypot(adx, ady) <= abxyRingR + faceBtnR * 1.35f) {
            int mask = 0;
            float hitR = faceBtnR * 1.18f;
            for (int i = 0; i < 4; i++) {
                if (Math.hypot(x - faceX[i], y - faceY[i]) <= hitR) {
                    mask |= 1 << (B_A + i);
                }
            }
            if (mask != 0) return mask;
        }

        // 3. Shoulders & system pills (with 6dp forgiving hit slop)
        float slop = dp(6f);
        if (hitRect(rectL2, x, y, slop)) return 1 << B_L2;
        if (hitRect(rectL1, x, y, slop)) return 1 << B_L1;
        if (hitRect(rectR1, x, y, slop)) return 1 << B_R1;
        if (hitRect(rectR2, x, y, slop)) return 1 << B_R2;
        if (hitRect(rectSelect, x, y, slop)) return 1 << B_SELECT;
        if (hitRect(rectHome, x, y, slop)) return 1 << B_HOME;
        if (hitRect(rectStart, x, y, slop)) return 1 << B_START;
        return 0;
    }

    private static boolean hitRect(RectF r, float x, float y, float slop) {
        return x >= r.left - slop && x <= r.right + slop && y >= r.top - slop && y <= r.bottom + slop;
    }

    private void playButtonHaptic(int idx) {
        if (idx <= B_RIGHT) {
            haptic.stickGate(0.75f);
        } else if (idx <= B_Y) {
            haptic.click();
        } else if (idx <= B_R2) {
            haptic.tick();
        } else if (idx == B_HOME) {
            haptic.homeAnchor();
        } else {
            haptic.menuOpen();
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        if (getWidth() <= 0 || getHeight() <= 0) return;

        // 1. Shoulders & System Pills
        drawPillButton(c, rectL2, "L2", isHeld(B_L2), dp(21f));
        drawPillButton(c, rectL1, "L1", isHeld(B_L1), dp(21f));
        drawPillButton(c, rectR1, "R1", isHeld(B_R1), dp(21f));
        drawPillButton(c, rectR2, "R2", isHeld(B_R2), dp(21f));

        drawPillButton(c, rectSelect, "SELECT", isHeld(B_SELECT), dp(17f));
        drawHomePill(c, rectHome, isHeld(B_HOME));
        drawPillButton(c, rectStart, "START", isHeld(B_START), dp(17f));

        // 2. Left 8-Way Cross D-Pad
        drawCrossDpad(c);

        // 3. Right ABXY Diamond
        drawAbxyDiamond(c);
    }

    private boolean isHeld(int bit) {
        return (heldMask & (1 << bit)) != 0;
    }

    private void drawPillButton(Canvas c, RectF r, String label, boolean pressed, float radius) {
        float inset = pressed ? dp(1.5f) : 0f;
        float curR = pressed ? Math.max(dp(10f), radius * 0.62f) : radius;
        tmpRect.set(r.left + inset, r.top + inset, r.right - inset, r.bottom - inset);
        c.drawRoundRect(tmpRect, curR, curR, pressed ? accentPaint : surfacePaint);
        if (!pressed) c.drawRoundRect(tmpRect, curR, curR, strokePaint);

        smallLabelPaint.setColor(pressed ? theme.onAccent : theme.text);
        Paint.FontMetrics fm = smallLabelPaint.getFontMetrics();
        float textY = tmpRect.centerY() - (fm.ascent + fm.descent) * 0.5f;
        c.drawText(label, tmpRect.centerX(), textY, smallLabelPaint);
    }

    private void drawHomePill(Canvas c, RectF r, boolean pressed) {
        float inset = pressed ? dp(1.5f) : 0f;
        float curR = pressed ? dp(10f) : dp(17f);
        tmpRect.set(r.left + inset, r.top + inset, r.right - inset, r.bottom - inset);
        c.drawRoundRect(tmpRect, curR, curR, pressed ? accentPaint : surfacePaint);
        if (!pressed) c.drawRoundRect(tmpRect, curR, curR, strokePaint);

        int col = pressed ? theme.onAccent : theme.text;
        iconFillPaint.setColor(col);
        iconStrokePaint.setColor(col);
        VectorIcons.drawIcon(c, VectorIcons.HOME, tmpRect.centerX(), tmpRect.centerY(),
                dp(17f), iconStrokePaint, iconFillPaint, tmpPath, tmpRect);
    }

    private void drawCrossDpad(Canvas c) {
        // Subtle outer circular base ring
        c.drawCircle(dpadCx, dpadCy, dpadOuterR * 1.04f, surfacePaint);
        c.drawCircle(dpadCx, dpadCy, dpadOuterR * 1.04f, strokePaint);

        float halfW = dpadArmW * 0.5f;
        float corner = dp(12f);

        // Horizontal and vertical cross arms
        tmpRect.set(dpadCx - dpadArmL, dpadCy - halfW, dpadCx + dpadArmL, dpadCy + halfW);
        c.drawRoundRect(tmpRect, corner, corner, surfaceHiPaint);
        tmpRect.set(dpadCx - halfW, dpadCy - dpadArmL, dpadCx + halfW, dpadCy + dpadArmL);
        c.drawRoundRect(tmpRect, corner, corner, surfaceHiPaint);

        // Active directional arm highlights
        if (isHeld(B_UP)) {
            tmpRect.set(dpadCx - halfW, dpadCy - dpadArmL, dpadCx + halfW, dpadCy - halfW * 0.4f);
            c.drawRoundRect(tmpRect, corner, corner, accentPaint);
        }
        if (isHeld(B_DOWN)) {
            tmpRect.set(dpadCx - halfW, dpadCy + halfW * 0.4f, dpadCx + halfW, dpadCy + dpadArmL);
            c.drawRoundRect(tmpRect, corner, corner, accentPaint);
        }
        if (isHeld(B_LEFT)) {
            tmpRect.set(dpadCx - dpadArmL, dpadCy - halfW, dpadCx - halfW * 0.4f, dpadCy + halfW);
            c.drawRoundRect(tmpRect, corner, corner, accentPaint);
        }
        if (isHeld(B_RIGHT)) {
            tmpRect.set(dpadCx + halfW * 0.4f, dpadCy - halfW, dpadCx + dpadArmL, dpadCy + halfW);
            c.drawRoundRect(tmpRect, corner, corner, accentPaint);
        }

        // Concave center dimple
        c.drawCircle(dpadCx, dpadCy, halfW * 0.48f, surfacePaint);

        // Directional chevrons
        float chevOff = dpadArmL * 0.67f;
        float cs = dp(6.5f);
        drawDpadChevron(c, dpadCx, dpadCy - chevOff, cs, 0, isHeld(B_UP));
        drawDpadChevron(c, dpadCx, dpadCy + chevOff, cs, 1, isHeld(B_DOWN));
        drawDpadChevron(c, dpadCx - chevOff, dpadCy, cs, 2, isHeld(B_LEFT));
        drawDpadChevron(c, dpadCx + chevOff, dpadCy, cs, 3, isHeld(B_RIGHT));
    }

    private void drawDpadChevron(Canvas c, float x, float y, float s, int dir, boolean active) {
        chevronPaint.setColor(active ? theme.onAccent : theme.indicator);
        tmpPath.reset();
        switch (dir) {
            case 0:
                tmpPath.moveTo(x - s, y + s * 0.4f);
                tmpPath.lineTo(x, y - s * 0.5f);
                tmpPath.lineTo(x + s, y + s * 0.4f);
                break;
            case 1:
                tmpPath.moveTo(x - s, y - s * 0.4f);
                tmpPath.lineTo(x, y + s * 0.5f);
                tmpPath.lineTo(x + s, y - s * 0.4f);
                break;
            case 2:
                tmpPath.moveTo(x + s * 0.4f, y - s);
                tmpPath.lineTo(x - s * 0.5f, y);
                tmpPath.lineTo(x + s * 0.4f, y + s);
                break;
            default:
                tmpPath.moveTo(x - s * 0.4f, y - s);
                tmpPath.lineTo(x + s * 0.5f, y);
                tmpPath.lineTo(x - s * 0.4f, y + s);
                break;
        }
        c.drawPath(tmpPath, chevronPaint);
    }

    private void drawAbxyDiamond(Canvas c) {
        // Subtle circular anchor halo behind the diamond
        c.drawCircle(abxyCx, abxyCy, abxyRingR + faceBtnR * 1.12f, surfacePaint);
        c.drawCircle(abxyCx, abxyCy, abxyRingR + faceBtnR * 1.12f, strokePaint);

        Paint.FontMetrics fm = labelPaint.getFontMetrics();
        float textHalf = (fm.ascent + fm.descent) * 0.5f;

        for (int i = 0; i < 4; i++) {
            boolean pressed = isHeld(B_A + i);
            boolean isPrimaryA = (i == 0);
            float r = faceBtnR * (pressed ? 0.90f : 1.0f);

            if (pressed) {
                c.drawCircle(faceX[i], faceY[i], faceBtnR * 1.22f, glowPaint);
            }
            Paint bg = (pressed || isPrimaryA) ? accentPaint : surfaceHiPaint;
            c.drawCircle(faceX[i], faceY[i], r, bg);
            if (!pressed && !isPrimaryA) {
                c.drawCircle(faceX[i], faceY[i], r, strokePaint);
            }

            labelPaint.setColor((pressed || isPrimaryA) ? theme.onAccent : theme.text);
            c.drawText(FACE_LABELS[i], faceX[i], faceY[i] - textHalf, labelPaint);
        }
    }
}
