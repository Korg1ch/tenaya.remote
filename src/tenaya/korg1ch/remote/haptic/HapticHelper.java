// SPDX-License-Identifier: GPL-3.0-or-later
package tenaya.korg1ch.remote.haptic;

import android.content.Context;
import android.media.AudioAttributes;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Message;
import android.os.SystemClock;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;

/**
 * 3-Tier Adaptive Tactile Choreography Engine (Zero-Allocation Runtime Cache):
 * - Pre-bakes VibrationEffect compositions & cached VibrationAttributes whenever strength
 *   changes so 60-120 Hz swipes, flings, and button taps allocate zero heap objects.
 * - Tier 3 (Flagship X-Axis LRA, API 30/31+): Multi-primitive VibrationEffect.Composition
 *   (LOW_TICK, TICK, CLICK, THUD, QUICK_RISE, QUICK_FALL, SLOW_RISE) with sub-15ms acoustic
 *   spacing for inward tactile dome illusions, directional volume/media/back/toggle signatures,
 *   pre-threshold long-press anticipation, and velocity-coupled scroll-wheel detents.
 * - Tier 2 (Amplitude-capable motor, API 26+): Sculpted multi-stage createWaveform() envelopes.
 * - Tier 1 (Legacy ERM without amplitude control): Precision minimum-spinup micro-bursts
 *   with wide spin-down air gaps and anti-blur throttling.
 */
public final class HapticHelper {
    public static final int LEVELS = 10;
    public static final int DEFAULT_LEVEL = 6; // 7 / 10 = 1.00x reference
    private static final float[] GAIN_TABLE = {
            0.22f, 0.34f, 0.46f, 0.58f, 0.72f, 0.86f, 1.00f, 1.14f, 1.28f, 1.45f
    };

    private static final int TIER_ERM_LEGACY = 0;
    private static final int TIER_AMP_WAVE = 1;
    private static final int TIER_LRA_PRIM = 2;
    private static final int SWIPE_BUCKETS = 8;
    private static final int VOL_REPEAT_BUCKETS = 9;
    private static final int MSG_DISCRETE = 1;
    private static final int MSG_CONT = 2;

    private final Vibrator vibrator;
    private final AudioAttributes legacyAttrs;
    private final VibrationAttributes touchAttrs; // API 33+ cached once
    private final HandlerThread hapticThread;
    private final Handler hapticHandler;

    private final boolean hasTick;
    private final boolean hasLowTick;
    private final boolean hasClick;
    private final boolean hasThud;
    private final boolean hasQuickRise;
    private final boolean hasQuickFall;
    private final boolean hasSlowRise;
    private final boolean hasAmp;
    private final boolean hasHardware;
    private final int tier;
    private final long continuousMinGapMs;

    private boolean on = true;
    private int level = DEFAULT_LEVEL;
    private long lastContinuousMs = 0L;
    private long lastSwipeMs = 0L;
    private int swipeStreak = 0;

    // Pre-baked API 26+ VibrationEffect cache (rebuilt only on init & setLevel)
    private VibrationEffect fxTouchContact;
    private VibrationEffect fxButtonDown;
    private VibrationEffect fxButtonRelease;
    private VibrationEffect fxLongPressHint;
    private VibrationEffect fxOkForceClick;
    private VibrationEffect fxForceDeepPress;
    private VibrationEffect fxElasticSettle;
    private VibrationEffect fxBackStep;
    private VibrationEffect fxHomeAnchor;
    private VibrationEffect fxVoiceAwake;
    private VibrationEffect fxMenuOpen;
    private VibrationEffect fxMuteLatch;
    private VibrationEffect fxVolBoundary;
    private VibrationEffect fxMediaPlay;
    private VibrationEffect fxSkipFwd;
    private VibrationEffect fxSkipPrev;
    private VibrationEffect fxSeekFwd;
    private VibrationEffect fxSeekPrev;
    private VibrationEffect fxPowerTap;
    private VibrationEffect fxPowerCharge;
    private VibrationEffect fxKbOpen;
    private VibrationEffect fxKbClose;
    private VibrationEffect fxKeyChar;
    private VibrationEffect fxKeyBackspace;
    private VibrationEffect fxToggleOn;
    private VibrationEffect fxToggleOff;
    private VibrationEffect fxModeDpad;
    private VibrationEffect fxModeSwipe;
    private VibrationEffect fxSliderEdge;
    private VibrationEffect fxConfirm;
    private VibrationEffect fxReject;
    private VibrationEffect fxTick;
    private VibrationEffect fxClick;
    private VibrationEffect fxHeavy;

    private final VibrationEffect[] fxSwipeH = new VibrationEffect[SWIPE_BUCKETS];
    private final VibrationEffect[] fxSwipeV = new VibrationEffect[SWIPE_BUCKETS];
    private final VibrationEffect[] fxSwipeCrisp = new VibrationEffect[SWIPE_BUCKETS];
    private final VibrationEffect[] fxSwipeCrispAlt = new VibrationEffect[SWIPE_BUCKETS];
    private final VibrationEffect[] fxFling = new VibrationEffect[SWIPE_BUCKETS];
    private final VibrationEffect[] fxVolUp = new VibrationEffect[VOL_REPEAT_BUCKETS];
    private final VibrationEffect[] fxVolDown = new VibrationEffect[VOL_REPEAT_BUCKETS];
    private final VibrationEffect[] fxSliderStep = new VibrationEffect[LEVELS];
    private VibrationEffect fxSwipeBreakout;
    private VibrationEffect fxFlingFinal;
    private VibrationEffect fxVolAccentUp;
    private VibrationEffect fxVolAccentDown;

    @SuppressWarnings("deprecation")
    public HapticHelper(Context ctx) {
        if (Build.VERSION.SDK_INT >= 31) {
            VibratorManager vm = (VibratorManager) ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
            this.vibrator = vm != null ? vm.getDefaultVibrator() : null;
        } else {
            this.vibrator = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
        }
        this.legacyAttrs = (Build.VERSION.SDK_INT < 33)
                ? new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                : null;
        this.touchAttrs = (Build.VERSION.SDK_INT >= 33)
                ? VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)
                : null;

        boolean hw = vibrator != null && vibrator.hasVibrator();
        this.hasHardware = hw;

        if (hw) {
            HandlerThread ht = new HandlerThread("tenaya_haptic");
            ht.start();
            this.hapticThread = ht;
            this.hapticHandler = new Handler(ht.getLooper()) {
                @Override
                public void handleMessage(Message msg) {
                    emitNow((VibrationEffect) msg.obj, msg.arg1);
                }
            };
        } else {
            this.hapticThread = null;
            this.hapticHandler = null;
        }

        boolean pTick = false, pLow = false, pClick = false, pThud = false;
        boolean pQRise = false, pQFall = false, pSRise = false;
        boolean amp = false;

        if (hw) {
            if (Build.VERSION.SDK_INT >= 26) {
                try { amp = vibrator.hasAmplitudeControl(); } catch (Throwable ignored) {}
            }
            if (Build.VERSION.SDK_INT >= 30) {
                try {
                    if (Build.VERSION.SDK_INT >= 31) {
                        boolean[] sup = vibrator.arePrimitivesSupported(
                                VibrationEffect.Composition.PRIMITIVE_TICK,
                                VibrationEffect.Composition.PRIMITIVE_CLICK,
                                VibrationEffect.Composition.PRIMITIVE_QUICK_RISE,
                                VibrationEffect.Composition.PRIMITIVE_QUICK_FALL,
                                VibrationEffect.Composition.PRIMITIVE_SLOW_RISE,
                                VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
                                VibrationEffect.Composition.PRIMITIVE_THUD);
                        if (sup != null && sup.length == 7) {
                            pTick = sup[0]; pClick = sup[1]; pQRise = sup[2];
                            pQFall = sup[3]; pSRise = sup[4]; pLow = sup[5]; pThud = sup[6];
                        }
                    } else {
                        boolean[] sup = vibrator.arePrimitivesSupported(
                                VibrationEffect.Composition.PRIMITIVE_TICK,
                                VibrationEffect.Composition.PRIMITIVE_CLICK,
                                VibrationEffect.Composition.PRIMITIVE_QUICK_RISE,
                                VibrationEffect.Composition.PRIMITIVE_QUICK_FALL,
                                VibrationEffect.Composition.PRIMITIVE_SLOW_RISE);
                        if (sup != null && sup.length == 5) {
                            pTick = sup[0]; pClick = sup[1]; pQRise = sup[2];
                            pQFall = sup[3]; pSRise = sup[4];
                        }
                    }
                } catch (Throwable ignored) {}
            }
        }

        this.hasTick = pTick;
        this.hasLowTick = pLow;
        this.hasClick = pClick;
        this.hasThud = pThud;
        this.hasQuickRise = pQRise;
        this.hasQuickFall = pQFall;
        this.hasSlowRise = pSRise;
        this.hasAmp = amp;
        this.tier = (pTick || pClick || pLow) ? TIER_LRA_PRIM : (amp ? TIER_AMP_WAVE : TIER_ERM_LEGACY);

        long minGap = (this.tier == TIER_ERM_LEGACY) ? 30L : 14L;
        if (this.tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 31 && vibrator != null) {
            try {
                int[] durs = vibrator.getPrimitiveDurations(
                        pLow ? VibrationEffect.Composition.PRIMITIVE_LOW_TICK
                             : VibrationEffect.Composition.PRIMITIVE_TICK);
                if (durs != null && durs.length > 0 && durs[0] > 0) {
                    minGap = Math.max(12L, Math.min(28L, durs[0] + 3L));
                }
            } catch (Throwable ignored) {}
        }
        this.continuousMinGapMs = minGap;

        if (hw && Build.VERSION.SDK_INT >= 26) {
            rebuildCache();
        }
    }

    /** Strength 0..9 (10 stops): perceptual curve 0.22x .. 1.45x, stop 6 (7/10) = 1.00x. */
    public void setLevel(int l) {
        int clamped = Math.max(0, Math.min(LEVELS - 1, l));
        if (this.level == clamped && fxClick != null) return;
        this.level = clamped;
        if (hasHardware && Build.VERSION.SDK_INT >= 26) {
            rebuildCache();
        }
    }

    public int getLevel() {
        return level;
    }

    public void setEnabled(boolean en) {
        this.on = en;
    }

    public boolean isEnabled() {
        return on;
    }

    public void release() {
        if (hapticHandler != null) {
            hapticHandler.removeCallbacksAndMessages(null);
        }
        if (hapticThread != null) {
            try { hapticThread.quitSafely(); } catch (Throwable ignored) {}
        }
    }

    private float gain() {
        return GAIN_TABLE[level];
    }

    private float pScale(float base) {
        float g = gain();
        float raw = base * g;
        // Soft-knee saturation above 0.85 on boost stops (8..10) preserves contrast between medium & strong effects
        if (g > 1.0f && raw > 0.85f) {
            raw = 0.85f + 0.15f * ((raw - 0.85f) / (raw - 0.85f + 0.35f));
        }
        return Math.max(0.10f, Math.min(1.0f, raw));
    }

    private int aScale(int baseAmp) {
        return Math.max(1, Math.min(255, Math.round(baseAmp * gain())));
    }

    private long ermMs(long baseMs) {
        return Math.max(7L, Math.round(baseMs * (0.70f + 0.30f * gain())));
    }

    private boolean allowContinuous() {
        long now = SystemClock.uptimeMillis();
        if (now - lastContinuousMs < continuousMinGapMs) return false;
        lastContinuousMs = now;
        return true;
    }

    private boolean ready() {
        return on && hasHardware;
    }

    // -------------------------------------------------------------------------
    // Zero-Allocation Effect Cache Builder (API 26+)
    // -------------------------------------------------------------------------

    private void rebuildCache() {
        if (Build.VERSION.SDK_INT < 26) return;
        fxTouchContact = buildLraOnlyPrim(true, 0.16f);
        fxElasticSettle = buildLraOnlyPrim(true, 0.19f);
        fxLongPressHint = buildLraOnlyPrim(true, 0.21f);

        fxButtonDown = buildButtonDown();
        fxButtonRelease = buildButtonRelease();
        fxOkForceClick = buildOkForceClick();
        fxForceDeepPress = buildForceDeepPress();
        fxBackStep = buildBackStep();
        fxHomeAnchor = buildHomeAnchor();
        fxVoiceAwake = buildVoiceAwake();
        fxMenuOpen = buildMenuOpen();
        fxMuteLatch = buildMuteLatch();
        fxVolBoundary = buildVolBoundary();
        fxMediaPlay = buildMediaPlay();
        fxSkipFwd = buildSkip(true);
        fxSkipPrev = buildSkip(false);
        fxSeekFwd = buildSeekTick(true);
        fxSeekPrev = buildSeekTick(false);
        fxPowerTap = buildPowerTap();
        fxPowerCharge = buildPowerCharge();
        fxKbOpen = buildKeyboard(true);
        fxKbClose = buildKeyboard(false);
        fxKeyChar = buildKeystroke(false);
        fxKeyBackspace = buildKeystroke(true);
        fxToggleOn = buildToggle(true);
        fxToggleOff = buildToggle(false);
        fxModeDpad = buildModeSwitch(true);
        fxModeSwipe = buildModeSwitch(false);
        fxSliderEdge = buildSliderEdge();
        fxConfirm = buildConfirm();
        fxReject = buildReject();
        fxTick = buildTick();
        fxClick = buildClick();
        fxHeavy = buildHeavy();

        fxSwipeBreakout = buildSwipeBreakout();
        fxFlingFinal = buildFlingFinal();
        fxVolAccentUp = buildVolAccent(true);
        fxVolAccentDown = buildVolAccent(false);

        for (int i = 0; i < SWIPE_BUCKETS; i++) {
            float intensity = 0.24f + (0.68f * i / (SWIPE_BUCKETS - 1));
            fxSwipeH[i] = buildNavSwipe(false, intensity);
            fxSwipeV[i] = buildNavSwipe(true, intensity);
            fxSwipeCrisp[i] = buildCrispEncoder(intensity, false);
            fxSwipeCrispAlt[i] = buildCrispEncoder(intensity, true);
            float p = (float) i / (SWIPE_BUCKETS - 1);
            float flingScale = (i == 0) ? 0.16f : (0.19f + 0.48f * (float) Math.pow(p, 1.40));
            fxFling[i] = buildFlingBucket(flingScale, i == 0);
        }
        for (int r = 0; r < VOL_REPEAT_BUCKETS; r++) {
            fxVolUp[r] = buildVolStep(true, r);
            fxVolDown[r] = buildVolStep(false, r);
        }
        for (int s = 0; s < LEVELS; s++) {
            fxSliderStep[s] = buildSliderMid((float) s / (LEVELS - 1));
        }
    }

    private VibrationEffect comp1(int prim, float scale) {
        return VibrationEffect.startComposition().addPrimitive(prim, pScale(scale)).compose();
    }

    private VibrationEffect comp2(int p1, float s1, int p2, float s2, int delayMs) {
        return VibrationEffect.startComposition()
                .addPrimitive(p1, pScale(s1))
                .addPrimitive(p2, pScale(s2), delayMs)
                .compose();
    }

    private VibrationEffect comp3(int p1, float s1, int p2, float s2, int d2, int p3, float s3, int d3) {
        return VibrationEffect.startComposition()
                .addPrimitive(p1, pScale(s1))
                .addPrimitive(p2, pScale(s2), d2)
                .addPrimitive(p3, pScale(s3), d3)
                .compose();
    }

    private VibrationEffect wave(long[] t, int[] a) {
        return VibrationEffect.createWaveform(t, a, -1);
    }

    private VibrationEffect oneShot(long ms, int baseAmp) {
        return VibrationEffect.createOneShot(ms, aScale(baseAmp));
    }

    private VibrationEffect ermOne(long ms) {
        return VibrationEffect.createOneShot(Math.max(8L, ermMs(ms)), VibrationEffect.DEFAULT_AMPLITUDE);
    }

    private VibrationEffect ermW(long... t) {
        return VibrationEffect.createWaveform(t, -1);
    }

    private VibrationEffect buildLraOnlyPrim(boolean lowTick, float scale) {
        if (tier != TIER_LRA_PRIM) return null;
        if (lowTick && Build.VERSION.SDK_INT >= 31 && hasLowTick) {
            return comp1(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, scale);
        }
        if (Build.VERSION.SDK_INT >= 30 && hasTick) {
            return comp1(VibrationEffect.Composition.PRIMITIVE_TICK, scale * 0.72f);
        }
        return null;
    }

    private VibrationEffect buildButtonDown() {
        if (tier == TIER_ERM_LEGACY) return null;
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30) {
            int p = (Build.VERSION.SDK_INT >= 31 && hasLowTick) ? VibrationEffect.Composition.PRIMITIVE_LOW_TICK
                    : (hasTick ? VibrationEffect.Composition.PRIMITIVE_TICK : VibrationEffect.Composition.PRIMITIVE_CLICK);
            return comp1(p, 0.26f);
        }
        return oneShot(6, 90);
    }

    private VibrationEffect buildButtonRelease() {
        if (tier == TIER_ERM_LEGACY) return null;
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30 && hasTick) {
            return comp1(VibrationEffect.Composition.PRIMITIVE_TICK, 0.24f);
        }
        return oneShot(5, 72);
    }

    private VibrationEffect buildOkForceClick() {
        // 3-phase mechanical dome switch: pre-tension -> crisp collapse -> micro membrane rebound
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 31 && hasLowTick && hasClick && hasTick) {
            return comp3(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.30f,
                    VibrationEffect.Composition.PRIMITIVE_CLICK, 0.92f, 7,
                    VibrationEffect.Composition.PRIMITIVE_TICK, 0.24f, 18);
        }
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 31 && hasThud && hasClick) {
            return comp2(VibrationEffect.Composition.PRIMITIVE_THUD, 0.44f,
                    VibrationEffect.Composition.PRIMITIVE_CLICK, 0.92f, 9);
        }
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30 && hasClick) {
            return hasTick
                    ? comp2(VibrationEffect.Composition.PRIMITIVE_TICK, 0.36f,
                    VibrationEffect.Composition.PRIMITIVE_CLICK, 0.92f, 9)
                    : comp1(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.88f);
        }
        return hasAmp
                ? wave(new long[]{0, 4, 5, 9, 10, 5},
                new int[]{0, aScale(95), 0, aScale(245), 0, aScale(72)})
                : ermOne(14);
    }

    private VibrationEffect buildForceDeepPress() {
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 31 && hasThud) {
            if (hasQuickRise && hasLowTick) {
                return comp3(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.48f,
                        VibrationEffect.Composition.PRIMITIVE_THUD, 0.96f, 10,
                        VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.34f, 24);
            }
            if (hasQuickRise) return comp2(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.54f,
                    VibrationEffect.Composition.PRIMITIVE_THUD, 0.96f, 12);
            if (hasClick) return comp2(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.60f,
                    VibrationEffect.Composition.PRIMITIVE_THUD, 0.96f, 16);
            return comp1(VibrationEffect.Composition.PRIMITIVE_THUD, 0.95f);
        }
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30 && hasClick) {
            return hasQuickRise
                    ? comp2(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.55f,
                    VibrationEffect.Composition.PRIMITIVE_CLICK, 1.0f, 14)
                    : comp1(VibrationEffect.Composition.PRIMITIVE_CLICK, 1.0f);
        }
        return hasAmp
                ? wave(new long[]{0, 8, 8, 13, 12, 6},
                new int[]{0, aScale(105), aScale(175), aScale(255), 0, aScale(88)})
                : ermW(0, ermMs(13), 46, ermMs(20));
    }

    private VibrationEffect buildSwipeBreakout() {
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 31 && hasLowTick && hasTick) {
            return comp2(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.40f,
                    VibrationEffect.Composition.PRIMITIVE_TICK, 0.56f, 8);
        }
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30 && hasTick) {
            return comp1(VibrationEffect.Composition.PRIMITIVE_TICK, 0.54f);
        }
        return hasAmp
                ? wave(new long[]{0, 5, 7, 6}, new int[]{0, aScale(110), 0, aScale(165)})
                : ermOne(11);
    }

    private VibrationEffect buildCrispEncoder(float intensity, boolean altPhase) {
        // High-frequency mechanical click-wheel feel with alternating micro-groove modulation
        float w = Math.min(0.86f, intensity * (altPhase ? 0.72f : 0.86f));
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30 && hasTick) {
            return comp1(VibrationEffect.Composition.PRIMITIVE_TICK, w);
        }
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 31 && hasLowTick) {
            return comp1(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, w * 0.90f);
        }
        return hasAmp ? oneShot(5L, (int) (75 + w * 115)) : ermOne(9);
    }

    private VibrationEffect buildFlingFinal() {
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 31 && hasLowTick && hasTick) {
            return comp2(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.22f,
                    VibrationEffect.Composition.PRIMITIVE_TICK, 0.14f, 14);
        }
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30 && hasTick) {
            return comp1(VibrationEffect.Composition.PRIMITIVE_TICK, 0.16f);
        }
        return hasAmp ? oneShot(5L, 62) : null;
    }

    private VibrationEffect buildVolAccent(boolean up) {
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 31 && hasLowTick && hasTick) {
            return up
                    ? comp2(VibrationEffect.Composition.PRIMITIVE_TICK, 0.70f,
                    VibrationEffect.Composition.PRIMITIVE_CLICK, 0.42f, 10)
                    : comp2(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.62f,
                    VibrationEffect.Composition.PRIMITIVE_THUD, 0.34f, 12);
        }
        return buildVolStep(up, 4);
    }

    private VibrationEffect buildNavSwipe(boolean vertical, float intensity) {
        float w = vertical ? Math.min(0.94f, intensity * 1.12f) : intensity * 0.92f;
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 31 && hasLowTick) {
            return comp1(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, w);
        }
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30 && hasTick) {
            return comp1(VibrationEffect.Composition.PRIMITIVE_TICK, w * 0.78f);
        }
        return hasAmp
                ? oneShot(vertical ? 8L : 6L, (int) (85 + w * 105))
                : ermOne(vertical ? 12L : 10L);
    }

    private VibrationEffect buildFlingBucket(float scale, boolean isFinal) {
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 31 && hasLowTick) {
            return comp1(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, scale);
        }
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30 && hasTick) {
            return comp1(VibrationEffect.Composition.PRIMITIVE_TICK, scale * 0.78f);
        }
        if (hasAmp) return oneShot(6, (int) (65 + scale * 115));
        return isFinal ? null : ermOne(10);
    }

    private VibrationEffect buildBackStep() {
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30) {
            if (Build.VERSION.SDK_INT >= 31 && hasTick && hasQuickFall && hasLowTick) {
                return comp3(VibrationEffect.Composition.PRIMITIVE_TICK, 0.64f,
                        VibrationEffect.Composition.PRIMITIVE_QUICK_FALL, 0.56f, 9,
                        VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.26f, 22);
            }
            if (hasQuickFall) return comp1(VibrationEffect.Composition.PRIMITIVE_QUICK_FALL, 0.68f);
            if (Build.VERSION.SDK_INT >= 31 && hasTick && hasLowTick) {
                return comp2(VibrationEffect.Composition.PRIMITIVE_TICK, 0.66f,
                        VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.36f, 22);
            }
            if (hasClick) return comp1(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.68f);
        }
        return hasAmp
                ? wave(new long[]{0, 8, 12, 8, 14, 6},
                new int[]{0, aScale(210), 0, aScale(135), 0, aScale(65)})
                : ermW(0, ermMs(13), 42, ermMs(10));
    }

    private VibrationEffect buildHomeAnchor() {
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 31 && hasThud && hasClick && hasLowTick) {
            return comp3(VibrationEffect.Composition.PRIMITIVE_THUD, 0.68f,
                    VibrationEffect.Composition.PRIMITIVE_CLICK, 0.84f, 12,
                    VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.28f, 25);
        }
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 31 && hasThud && hasClick) {
            return comp2(VibrationEffect.Composition.PRIMITIVE_THUD, 0.70f,
                    VibrationEffect.Composition.PRIMITIVE_CLICK, 0.76f, 14);
        }
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30 && hasClick) {
            return comp1(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.86f);
        }
        return hasAmp
                ? wave(new long[]{0, 11, 10, 9, 12, 6},
                new int[]{0, aScale(200), 0, aScale(238), 0, aScale(78)})
                : ermOne(16);
    }

    private VibrationEffect buildVoiceAwake() {
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30) {
            if (hasQuickRise && hasTick) return comp2(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.66f,
                    VibrationEffect.Composition.PRIMITIVE_TICK, 0.74f, 18);
            if (hasTick && hasClick) return comp2(VibrationEffect.Composition.PRIMITIVE_TICK, 0.42f,
                    VibrationEffect.Composition.PRIMITIVE_CLICK, 0.82f, 26);
        }
        return hasAmp
                ? wave(new long[]{0, 8, 8, 12, 14, 8},
                new int[]{0, aScale(90), aScale(155), aScale(220), 0, aScale(250)})
                : ermW(0, ermMs(11), 44, ermMs(15));
    }

    private VibrationEffect buildMenuOpen() {
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 31 && hasLowTick && hasTick) {
            return comp2(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.34f,
                    VibrationEffect.Composition.PRIMITIVE_TICK, 0.60f, 16);
        }
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30 && hasTick) {
            return comp2(VibrationEffect.Composition.PRIMITIVE_TICK, 0.36f,
                    VibrationEffect.Composition.PRIMITIVE_TICK, 0.62f, 18);
        }
        return hasAmp
                ? wave(new long[]{0, 6, 16, 8}, new int[]{0, aScale(115), 0, aScale(190)})
                : ermOne(11);
    }

    private VibrationEffect buildVolStep(boolean up, int r) {
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30) {
            if (up) {
                int p = hasTick ? VibrationEffect.Composition.PRIMITIVE_TICK : VibrationEffect.Composition.PRIMITIVE_CLICK;
                return comp1(p, 0.54f + 0.03f * r);
            }
            float s = Math.max(0.34f, 0.58f - 0.025f * r);
            if (Build.VERSION.SDK_INT >= 31 && hasLowTick) return comp1(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, s);
            if (hasTick) return comp1(VibrationEffect.Composition.PRIMITIVE_TICK, s * 0.72f);
            return comp1(VibrationEffect.Composition.PRIMITIVE_CLICK, s * 0.65f);
        }
        if (hasAmp) {
            return up
                    ? oneShot(7, 185 + r * 8)
                    : oneShot(10, Math.max(85, 140 - r * 6));
        }
        return ermOne(up ? 12L : 10L);
    }

    private VibrationEffect buildVolBoundary() {
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 31 && hasThud) {
            return comp1(VibrationEffect.Composition.PRIMITIVE_THUD, 0.52f);
        }
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30 && hasClick) {
            return comp1(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.50f);
        }
        return hasAmp ? oneShot(14, 165) : ermOne(14);
    }

    private VibrationEffect buildMuteLatch() {
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 31 && hasClick && hasThud) {
            return comp2(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.88f,
                    VibrationEffect.Composition.PRIMITIVE_THUD, 0.60f, 16);
        }
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30 && hasClick) {
            return comp1(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.88f);
        }
        return hasAmp
                ? wave(new long[]{0, 10, 16, 12}, new int[]{0, aScale(255), 0, aScale(140)})
                : ermW(0, ermMs(14), 45, ermMs(12));
    }

    private VibrationEffect buildMediaPlay() {
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30 && hasClick) {
            return comp1(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.84f);
        }
        return hasAmp ? oneShot(9, 230) : ermOne(13);
    }

    private VibrationEffect buildSkip(boolean forward) {
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 31 && hasLowTick && hasTick) {
            return forward
                    ? comp2(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.45f,
                    VibrationEffect.Composition.PRIMITIVE_TICK, 0.78f, 18)
                    : comp2(VibrationEffect.Composition.PRIMITIVE_TICK, 0.72f,
                    VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.45f, 18);
        }
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30 && hasTick) {
            return forward
                    ? comp2(VibrationEffect.Composition.PRIMITIVE_TICK, 0.40f,
                    VibrationEffect.Composition.PRIMITIVE_TICK, 0.76f, 18)
                    : comp2(VibrationEffect.Composition.PRIMITIVE_TICK, 0.72f,
                    VibrationEffect.Composition.PRIMITIVE_TICK, 0.40f, 18);
        }
        return hasAmp
                ? wave(new long[]{0, 7, 18, 9},
                forward ? new int[]{0, aScale(130), 0, aScale(225)}
                        : new int[]{0, aScale(220), 0, aScale(125)})
                : ermW(0, ermMs(11), 40, ermMs(13));
    }

    private VibrationEffect buildSeekTick(boolean forward) {
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30) {
            if (forward && hasTick) return comp1(VibrationEffect.Composition.PRIMITIVE_TICK, 0.52f);
            if (!forward && Build.VERSION.SDK_INT >= 31 && hasLowTick) {
                return comp1(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.54f);
            }
            if (hasTick) return comp1(VibrationEffect.Composition.PRIMITIVE_TICK, 0.42f);
            if (hasClick) return comp1(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.44f);
        }
        return hasAmp ? oneShot(6, forward ? 165 : 130) : ermOne(10);
    }

    private VibrationEffect buildPowerTap() {
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 31 && hasClick && hasThud) {
            return comp2(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.86f,
                    VibrationEffect.Composition.PRIMITIVE_THUD, 0.64f, 20);
        }
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30 && hasClick) {
            return comp1(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.90f);
        }
        return hasAmp ? wave(new long[]{0, 12, 16, 14}, new int[]{0, aScale(240), 0, aScale(170)}) : ermOne(16);
    }

    private VibrationEffect buildPowerCharge() {
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 31 && hasThud) {
            if (hasSlowRise) return comp2(VibrationEffect.Composition.PRIMITIVE_SLOW_RISE, 0.70f,
                    VibrationEffect.Composition.PRIMITIVE_THUD, 1.0f, 22);
            if (hasQuickRise) return comp2(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.80f,
                    VibrationEffect.Composition.PRIMITIVE_THUD, 1.0f, 20);
            return comp1(VibrationEffect.Composition.PRIMITIVE_THUD, 1.0f);
        }
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30 && hasClick) {
            if (hasSlowRise) return comp2(VibrationEffect.Composition.PRIMITIVE_SLOW_RISE, 0.70f,
                    VibrationEffect.Composition.PRIMITIVE_CLICK, 1.0f, 22);
            if (hasQuickRise) return comp2(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.80f,
                    VibrationEffect.Composition.PRIMITIVE_CLICK, 1.0f, 20);
            return comp1(VibrationEffect.Composition.PRIMITIVE_CLICK, 1.0f);
        }
        return hasAmp
                ? wave(new long[]{0, 14, 14, 14, 18, 22},
                new int[]{0, aScale(90), aScale(150), aScale(210), 0, aScale(255)})
                : ermW(0, ermMs(13), 42, ermMs(14), 45, ermMs(22));
    }

    private VibrationEffect buildKeyboard(boolean opening) {
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 31 && hasLowTick && hasTick) {
            return opening
                    ? comp2(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.36f,
                    VibrationEffect.Composition.PRIMITIVE_TICK, 0.66f, 24)
                    : comp2(VibrationEffect.Composition.PRIMITIVE_TICK, 0.50f,
                    VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.34f, 24);
        }
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30 && hasTick) {
            return opening
                    ? comp2(VibrationEffect.Composition.PRIMITIVE_TICK, 0.32f,
                    VibrationEffect.Composition.PRIMITIVE_TICK, 0.66f, 24)
                    : comp2(VibrationEffect.Composition.PRIMITIVE_TICK, 0.50f,
                    VibrationEffect.Composition.PRIMITIVE_TICK, 0.30f, 24);
        }
        return hasAmp
                ? wave(new long[]{0, 7, 22, 8},
                opening ? new int[]{0, aScale(110), 0, aScale(195)}
                        : new int[]{0, aScale(175), 0, aScale(105)})
                : ermOne(12);
    }

    private VibrationEffect buildKeystroke(boolean isBackspace) {
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30) {
            if (isBackspace && Build.VERSION.SDK_INT >= 31 && hasLowTick) {
                return comp1(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.54f);
            }
            if (hasTick) return comp1(VibrationEffect.Composition.PRIMITIVE_TICK, isBackspace ? 0.50f : 0.34f);
        }
        return hasAmp
                ? oneShot(isBackspace ? 8L : 5L, isBackspace ? 150 : 105)
                : ermOne(isBackspace ? 11L : 9L);
    }

    private VibrationEffect buildToggle(boolean enabling) {
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 31 && hasLowTick && hasTick) {
            return enabling
                    ? comp2(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.32f,
                    VibrationEffect.Composition.PRIMITIVE_TICK, 0.68f, 14)
                    : comp2(VibrationEffect.Composition.PRIMITIVE_TICK, 0.52f,
                    VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.30f, 14);
        }
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30 && hasClick) {
            return comp1(VibrationEffect.Composition.PRIMITIVE_CLICK, enabling ? 0.78f : 0.54f);
        }
        return hasAmp
                ? wave(new long[]{0, 7, 14, 8},
                enabling ? new int[]{0, aScale(115), 0, aScale(210)}
                         : new int[]{0, aScale(185), 0, aScale(105)})
                : ermOne(enabling ? 13L : 10L);
    }

    private VibrationEffect buildModeSwitch(boolean toDpad) {
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 31 && hasLowTick && hasClick) {
            return toDpad
                    ? comp2(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.42f,
                    VibrationEffect.Composition.PRIMITIVE_CLICK, 0.84f, 18)
                    : comp2(VibrationEffect.Composition.PRIMITIVE_TICK, 0.60f,
                    VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.36f, 20);
        }
        return buildToggle(toDpad);
    }

    private VibrationEffect buildSliderEdge() {
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 31 && hasThud && hasClick) {
            return comp2(VibrationEffect.Composition.PRIMITIVE_THUD, 0.46f,
                    VibrationEffect.Composition.PRIMITIVE_CLICK, 0.82f, 12);
        }
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30 && hasClick) {
            return comp1(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.82f);
        }
        return hasAmp ? wave(new long[]{0, 8, 12, 10}, new int[]{0, aScale(150), 0, aScale(235)}) : ermOne(14);
    }

    private VibrationEffect buildSliderMid(float prog) {
        float scale = 0.36f + 0.36f * prog;
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30) {
            int p = hasTick ? VibrationEffect.Composition.PRIMITIVE_TICK
                    : (Build.VERSION.SDK_INT >= 31 && hasLowTick
                    ? VibrationEffect.Composition.PRIMITIVE_LOW_TICK
                    : VibrationEffect.Composition.PRIMITIVE_CLICK);
            return comp1(p, scale);
        }
        return hasAmp ? oneShot(7, (int) (115 + prog * 95)) : ermOne(10);
    }

    private VibrationEffect buildConfirm() {
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30) {
            if (Build.VERSION.SDK_INT >= 31 && hasLowTick && hasTick && hasClick) {
                return VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, pScale(0.38f))
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, pScale(0.62f), 30)
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, pScale(0.90f), 36)
                        .compose();
            }
            if (hasTick && hasClick) {
                return comp2(VibrationEffect.Composition.PRIMITIVE_TICK, 0.48f,
                        VibrationEffect.Composition.PRIMITIVE_CLICK, 0.88f, 36);
            }
        }
        return hasAmp
                ? wave(new long[]{0, 7, 26, 9, 30, 12},
                new int[]{0, aScale(105), 0, aScale(175), 0, aScale(250)})
                : ermW(0, ermMs(11), 46, ermMs(15));
    }

    private VibrationEffect buildReject() {
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 31 && hasThud) {
            return comp2(VibrationEffect.Composition.PRIMITIVE_THUD, 0.58f,
                    VibrationEffect.Composition.PRIMITIVE_THUD, 0.42f, 52);
        }
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30 && hasClick) {
            return comp2(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.56f,
                    VibrationEffect.Composition.PRIMITIVE_CLICK, 0.40f, 52);
        }
        return hasAmp
                ? wave(new long[]{0, 13, 46, 11}, new int[]{0, aScale(185), 0, aScale(135)})
                : ermW(0, ermMs(14), 54, ermMs(12));
    }

    private VibrationEffect buildTick() {
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30 && hasTick) {
            return comp1(VibrationEffect.Composition.PRIMITIVE_TICK, 0.52f);
        }
        return hasAmp ? oneShot(7, 125) : ermOne(10);
    }

    private VibrationEffect buildClick() {
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30 && hasClick) {
            return comp1(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.76f);
        }
        return hasAmp ? oneShot(10, 195) : ermOne(13);
    }

    private VibrationEffect buildHeavy() {
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 31 && hasThud) {
            return comp1(VibrationEffect.Composition.PRIMITIVE_THUD, 0.92f);
        }
        if (tier == TIER_LRA_PRIM && Build.VERSION.SDK_INT >= 30 && hasClick) {
            return comp1(VibrationEffect.Composition.PRIMITIVE_CLICK, 1.0f);
        }
        return hasAmp ? oneShot(18, 245) : ermOne(18);
    }

    // -------------------------------------------------------------------------
    // Public Semantic Triggers (Zero Heap Allocations on API 26+)
    // -------------------------------------------------------------------------

    public void touchContact() { emitCached(fxTouchContact, 0); }
    public void buttonDown() { emitCached(fxButtonDown, 0); }
    public void buttonRelease() { emitCached(fxButtonRelease, 0); }
    public void longPressHint() { emitCached(fxLongPressHint, 0); }
    public void okForceClick() { emitCached(fxOkForceClick, 14); }
    public void forceDeepPress() { emitCached(fxForceDeepPress, 18); }
    public void elasticSettle() { emitCached(fxElasticSettle, 0); }
    public void backStep() { emitCached(fxBackStep, 12); }
    public void homeAnchor() { emitCached(fxHomeAnchor, 16); }
    public void voiceAwake() { emitCached(fxVoiceAwake, 14); }
    public void menuOpen() { emitCached(fxMenuOpen, 11); }
    public void muteLatch() { emitCached(fxMuteLatch, 14); }
    public void volumeBoundary() { emitCached(fxVolBoundary, 14); }
    public void mediaPlayToggle() { emitCached(fxMediaPlay, 13); }
    public void powerTap() { emitCached(fxPowerTap, 16); }
    public void powerMenuCharge() { emitCached(fxPowerCharge, 20); }
    public void keyboardOpen(boolean opening) { emitCached(opening ? fxKbOpen : fxKbClose, 12); }
    public void toggleSwitch(boolean enabling) { emitCached(enabling ? fxToggleOn : fxToggleOff, 11); }
    public void modeSwitch(boolean toDpad) { emitCached(toDpad ? fxModeDpad : fxModeSwipe, 12); }
    public void confirm() { emitCached(fxConfirm, 14); }
    public void reject() { emitCached(fxReject, 14); }
    public void tick() { emitCached(fxTick, 10); }
    public void click() { emitCached(fxClick, 13); }
    public void heavy() { emitCached(fxHeavy, 18); }

    public void navSwipe(boolean vertical, float intensity) {
        if (!ready() || !allowContinuous()) return;
        long now = SystemClock.uptimeMillis();
        long dt = now - lastSwipeMs;
        lastSwipeMs = now;
        if (dt > 240L) {
            swipeStreak = 0;
            emitContinuous(fxSwipeBreakout, 11);
            return;
        }
        swipeStreak = Math.min(32, swipeStreak + 1);
        float norm = Math.max(0f, Math.min(1f, (intensity - 0.24f) / 0.68f));
        int idx = Math.round(norm * (SWIPE_BUCKETS - 1));
        if (dt < 85L && swipeStreak >= 2) {
            boolean alt = (swipeStreak & 1) == 1;
            emitContinuous(alt ? fxSwipeCrispAlt[idx] : fxSwipeCrisp[idx], 9);
        } else {
            emitContinuous(vertical ? fxSwipeV[idx] : fxSwipeH[idx], vertical ? 12 : 10);
        }
    }

    public void flingTick(float progressRemaining, boolean isFinalTick) {
        if (!ready()) return;
        if (isFinalTick) {
            emitContinuous(fxFlingFinal, 0);
            return;
        }
        if (!allowContinuous()) return;
        int idx = Math.max(1, Math.min(SWIPE_BUCKETS - 1,
                Math.round(Math.max(0f, Math.min(1f, progressRemaining)) * (SWIPE_BUCKETS - 1))));
        emitContinuous(fxFling[idx], 10);
    }

    public void stickGate(float magnitude) {
        if (!ready() || !allowContinuous()) return;
        float norm = Math.max(0f, Math.min(1f, magnitude));
        int idx = Math.max(2, Math.min(SWIPE_BUCKETS - 1, 2 + Math.round(norm * (SWIPE_BUCKETS - 3))));
        emitContinuous(fxSwipeH[idx], 11);
    }

    public void volumeStep(boolean up, int repeatCount) {
        if (!ready()) return;
        if (repeatCount > 0 && !allowContinuous()) return;
        if (repeatCount == 4 || repeatCount == 8) {
            emitContinuous(up ? fxVolAccentUp : fxVolAccentDown, 13);
            return;
        }
        int r = Math.max(0, Math.min(VOL_REPEAT_BUCKETS - 1, repeatCount));
        if (repeatCount > 0) emitContinuous(up ? fxVolUp[r] : fxVolDown[r], up ? 12 : 10);
        else emitCached(up ? fxVolUp[r] : fxVolDown[r], up ? 12 : 10);
    }

    public void mediaSkip(boolean forward, boolean isSeekTick) {
        if (!ready()) return;
        if (isSeekTick) {
            if (!allowContinuous()) return;
            emitContinuous(forward ? fxSeekFwd : fxSeekPrev, 10);
        } else {
            emitCached(forward ? fxSkipFwd : fxSkipPrev, 12);
        }
    }

    public void keystroke(boolean isBackspace) {
        if (!ready() || !allowContinuous()) return;
        emitContinuous(isBackspace ? fxKeyBackspace : fxKeyChar, isBackspace ? 11 : 9);
    }

    public void sliderDetent(int step, int maxStep) {
        if (!ready()) return;
        if (step <= 0 || step >= maxStep) {
            emitCached(fxSliderEdge, 14);
            return;
        }
        float prog = maxStep > 0 ? ((float) step / maxStep) : 0.5f;
        int idx = Math.max(0, Math.min(LEVELS - 1, Math.round(prog * (LEVELS - 1))));
        emitContinuous(fxSliderStep[idx], 10);
    }

    // -------------------------------------------------------------------------
    // Low-Level Off-UI-Thread Emission (Coalesced Continuous + Guaranteed Discrete)
    // -------------------------------------------------------------------------

    private void emitCached(VibrationEffect fx, long legacyMs) {
        if (!ready() || hapticHandler == null) return;
        if (Build.VERSION.SDK_INT >= 26 && fx == null) return;
        if (Build.VERSION.SDK_INT < 26 && legacyMs <= 0) return;
        // Drop any pending continuous tick so discrete button/confirm haptics land crisply
        hapticHandler.removeMessages(MSG_CONT);
        hapticHandler.obtainMessage(MSG_DISCRETE, (int) legacyMs, 0, fx).sendToTarget();
    }

    private void emitContinuous(VibrationEffect fx, long legacyMs) {
        if (!ready() || hapticHandler == null) return;
        if (Build.VERSION.SDK_INT >= 26 && fx == null) return;
        if (Build.VERSION.SDK_INT < 26 && legacyMs <= 0) return;
        hapticHandler.removeMessages(MSG_CONT);
        hapticHandler.obtainMessage(MSG_CONT, (int) legacyMs, 0, fx).sendToTarget();
    }

    @SuppressWarnings("deprecation")
    private void emitNow(VibrationEffect fx, long legacyMs) {
        if (!ready()) return;
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                if (fx == null) return;
                if (Build.VERSION.SDK_INT >= 33 && touchAttrs != null) {
                    vibrator.vibrate(fx, touchAttrs);
                } else {
                    vibrator.vibrate(fx, legacyAttrs);
                }
            } else if (legacyMs > 0) {
                vibrator.vibrate(Math.max(8L, ermMs(legacyMs)), legacyAttrs);
            }
        } catch (Throwable ignored) {}
    }
}
