// SPDX-License-Identifier: GPL-3.0-or-later
package tenaya.korg1ch.remote.ui;

import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;

/**
 * Resolves Material You dynamic colors on Android 12+ (API 31+) with wallpaper-tinted neutral2
 * surfaces and vivid system_accent1 highlights for both Light and Dark themes, plus curated
 * tonal fallbacks on Android 5.0-11 (API 21-30).
 */
public final class DynamicTheme {
    public static final int MODE_AUTO = 0;
    public static final int MODE_LIGHT = 1;
    public static final int MODE_DARK = 2;

    public final boolean isLight;
    public final int bg;
    public final int surface;
    public final int surfaceMenu;
    public final int surfaceHi;
    public final int cardStroke;
    public final int outline;
    public final int accent;
    public final int accentSoft;
    public final int onAccent;
    public final int accent2;
    public final int onAccent2;
    public final int accentContainerDark;
    public final int text;
    public final int muted;
    public final int indicator;
    public final int divider;

    public DynamicTheme(Context ctx) {
        this(ctx, MODE_AUTO);
    }

    public DynamicTheme(Context ctx, int mode) {
        boolean light;
        if (mode == MODE_LIGHT) {
            light = true;
        } else if (mode == MODE_DARK) {
            light = false;
        } else {
            int uiNight = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            light = (uiNight != Configuration.UI_MODE_NIGHT_YES);
        }
        this.isLight = light;

        if (Build.VERSION.SDK_INT >= 31) {
            if (light) {
                int n10 = safeColor(ctx, android.R.color.system_neutral2_10, 0xFFFCFCFC);
                int n50 = safeColor(ctx, android.R.color.system_neutral2_50, 0xFFF2F4F3);
                int n100 = safeColor(ctx, android.R.color.system_neutral2_100, 0xFFE6EAE7);
                int n200 = safeColor(ctx, android.R.color.system_neutral2_200, 0xFFD5DBD7);
                int n300 = safeColor(ctx, android.R.color.system_neutral2_300, 0xFFB9C1BC);
                int n400 = safeColor(ctx, android.R.color.system_neutral2_400, 0xFF8E9791);
                int a50 = safeColor(ctx, android.R.color.system_accent1_50, 0xFFE8F8EE);
                int a100 = safeColor(ctx, android.R.color.system_accent1_100, 0xFFC5F0D4);
                int a200 = safeColor(ctx, android.R.color.system_accent1_200, 0xFF8CE0A9);
                int a600 = safeColor(ctx, android.R.color.system_accent1_600, 0xFF1D6E3A);
                int a700 = safeColor(ctx, android.R.color.system_accent1_700, 0xFF14532B);

                bg = blend(n50, a50, 0.24f);
                surface = blend(n10, a50, 0.06f);
                surfaceMenu = blend(n10, a50, 0.14f);
                surfaceHi = blend(n100, a100, 0.26f);
                cardStroke = blend(n200, a200, 0.24f);
                outline = blend(n400, a600, 0.26f);

                accent = a600;
                accentSoft = a600;
                onAccent = 0xFFFFFFFF;
                accent2 = safeColor(ctx, android.R.color.system_accent3_600, 0xFF3E6373);
                onAccent2 = 0xFFFFFFFF;
                accentContainerDark = a700;

                text = safeColor(ctx, android.R.color.system_neutral1_900, 0xFF1A1C1E);
                muted = safeColor(ctx, android.R.color.system_neutral2_600, 0xFF5B5F61);
                indicator = blend(n300, a600, 0.22f);
                divider = blend(n200, n300, 0.35f);
            } else {
                int n900 = safeColor(ctx, android.R.color.system_neutral2_900, 0xFF1A1C1E);
                int n800 = safeColor(ctx, android.R.color.system_neutral2_800, 0xFF2E3133);
                int n700 = safeColor(ctx, android.R.color.system_neutral2_700, 0xFF424648);
                int n600 = safeColor(ctx, android.R.color.system_neutral2_600, 0xFF5B5F61);
                int a100 = safeColor(ctx, android.R.color.system_accent1_100, 0xFFB8F3C8);
                int a200 = safeColor(ctx, android.R.color.system_accent1_200, 0xFF6DD58C);
                int a700 = safeColor(ctx, android.R.color.system_accent1_700, 0xFF1F6636);
                int a800 = safeColor(ctx, android.R.color.system_accent1_800, 0xFF154925);
                int a900 = safeColor(ctx, android.R.color.system_accent1_900, 0xFF0A2E14);

                bg = blend(n800, a900, 0.14f);
                surface = blend(n900, a900, 0.10f);
                surfaceMenu = blend(n900, n800, 0.28f);
                surfaceHi = blend(n800, n700, 0.42f);
                cardStroke = blend(n900, 0xFF000000, 0.50f);
                outline = blend(n700, a200, 0.22f);

                accent = a200;
                accentSoft = a100;
                onAccent = a900;
                accent2 = safeColor(ctx, android.R.color.system_accent3_200, 0xFFA6CCE0);
                onAccent2 = safeColor(ctx, android.R.color.system_accent3_900, 0xFF0A2A38);
                accentContainerDark = blend(a800, a700, 0.25f);

                text = safeColor(ctx, android.R.color.system_neutral1_100, 0xFFE3E3E3);
                muted = safeColor(ctx, android.R.color.system_neutral2_300, 0xFF9AA0A6);
                indicator = blend(n700, a200, 0.14f);
                divider = blend(n800, n600, 0.35f);
            }
        } else {
            if (light) {
                bg = 0xFFEEF3F0;
                surface = 0xFFFFFFFF;
                surfaceMenu = 0xFFF7FAF8;
                surfaceHi = 0xFFE1E8E4;
                cardStroke = 0xFFD2DCD6;
                outline = 0xFF7B8E83;
                accent = 0xFF1B6D38;
                accentSoft = 0xFF1B6D38;
                onAccent = 0xFFFFFFFF;
                accent2 = 0xFF3E6373;
                onAccent2 = 0xFFFFFFFF;
                accentContainerDark = 0xFF14522A;
                text = 0xFF191C1A;
                muted = 0xFF5C6560;
                indicator = 0xFFB2C3B8;
                divider = 0xFFD7E0DA;
            } else {
                bg = 0xFF333537;
                surface = 0xFF1B1B1B;
                surfaceMenu = 0xFF1E2022;
                surfaceHi = 0xFF2D2F31;
                cardStroke = 0xFF101111;
                outline = 0xFF4D5852;
                accent = 0xFF6DD58C;
                accentSoft = 0xFFB8F3C8;
                onAccent = 0xFF0A2E14;
                accent2 = 0xFFA6CCE0;
                onAccent2 = 0xFF0A2A38;
                accentContainerDark = 0xFF174D27;
                text = 0xFFE3E3E3;
                muted = 0xFF8E918F;
                indicator = 0xFF444B47;
                divider = 0xFF3E4042;
            }
        }
    }

    private static int safeColor(Context ctx, int resId, int fallback) {
        if (Build.VERSION.SDK_INT < 23) return fallback;
        try {
            return ctx.getColor(resId);
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private static int blend(int c1, int c2, float t) {
        int r = (int) (((c1 >> 16) & 0xFF) * (1f - t) + ((c2 >> 16) & 0xFF) * t);
        int g = (int) (((c1 >> 8) & 0xFF) * (1f - t) + ((c2 >> 8) & 0xFF) * t);
        int b = (int) ((c1 & 0xFF) * (1f - t) + (c2 & 0xFF) * t);
        return (0xFF << 24) | (r << 16) | (g << 8) | b;
    }
}
