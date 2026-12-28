// SPDX-License-Identifier: GPL-3.0-or-later
package tenaya.korg1ch.remote.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * Lightweight vector icons drawn on Canvas in a normalized 24x24 coordinate space
 * Material 3 styled procedural icons with zero per-frame allocations.
 */
public final class VectorIcons {
    public static final int BACK = 1;
    public static final int HOME = 2;
    public static final int MIC = 3;
    public static final int MUTE = 4;
    public static final int VOL_DOWN = 5;
    public static final int VOL_UP = 6;
    public static final int CLOSE = 7;
    public static final int TV = 8;
    public static final int CHEVRON_DOWN = 9;
    public static final int CHEVRON_UP = 10;
    public static final int POWER = 11;
    public static final int SWIPE = 12;
    public static final int DPAD = 13;
    public static final int CHECK = 14;
    public static final int KEYBOARD = 15;
    public static final int REMOTE = 16;
    public static final int SELECT_DEVICE = 17;
    public static final int DISCONNECT = 18;
    public static final int SLIDER = 19;
    public static final int TAP_HAND = 20;
    public static final int MEDIA_PLAY_PAUSE = 21;
    public static final int MEDIA_PREV = 22;
    public static final int MEDIA_NEXT = 23;
    public static final int MENU = 24;
    public static final int SEARCH = 25;
    public static final int SETTINGS = 26;
    public static final int PASTE = 27;
    public static final int GAMEPAD = 28;

    private VectorIcons() {}

    public static void drawIcon(Canvas c, int kind, float cx, float cy, float size, Paint strokePaint, Paint fillPaint, Path path, RectF rect) {
        float scale = size / 24f;
        c.save();
        c.translate(cx - size * 0.5f, cy - size * 0.5f);
        c.scale(scale, scale);
        path.reset();

        switch (kind) {
            case BACK:
                c.drawLine(19f, 12f, 5.5f, 12f, strokePaint);
                path.moveTo(11.5f, 6f);
                path.lineTo(5.5f, 12f);
                path.lineTo(11.5f, 18f);
                c.drawPath(path, strokePaint);
                break;

            case HOME:
                // Filled rounded Material Home icon
                path.moveTo(12f, 3.8f);
                path.lineTo(20f, 10.2f);
                path.lineTo(20f, 19.2f);
                path.quadTo(20f, 20.5f, 18.7f, 20.5f);
                path.lineTo(14.5f, 20.5f);
                path.lineTo(14.5f, 14.8f);
                path.quadTo(14.5f, 13.8f, 13.5f, 13.8f);
                path.lineTo(10.5f, 13.8f);
                path.quadTo(9.5f, 13.8f, 9.5f, 14.8f);
                path.lineTo(9.5f, 20.5f);
                path.lineTo(5.3f, 20.5f);
                path.quadTo(4f, 20.5f, 4f, 19.2f);
                path.lineTo(4f, 10.2f);
                path.close();
                c.drawPath(path, fillPaint);
                break;

            case MIC:
                // Filled capsule + U-arc + stem
                rect.set(9f, 3f, 15f, 13.5f);
                c.drawRoundRect(rect, 3f, 3f, fillPaint);
                rect.set(6.2f, 7.8f, 17.8f, 16.5f);
                c.drawArc(rect, 0f, 180f, false, strokePaint);
                c.drawLine(12f, 16.8f, 12f, 20.6f, strokePaint);
                break;

            case MUTE:
                // Speaker with slash
                path.moveTo(4f, 9.5f);
                path.lineTo(8f, 9.5f);
                path.lineTo(12.5f, 5.5f);
                path.lineTo(12.5f, 18.5f);
                path.lineTo(8f, 14.5f);
                path.lineTo(4f, 14.5f);
                path.close();
                c.drawPath(path, strokePaint);
                rect.set(11.5f, 8.2f, 17f, 15.8f);
                c.drawArc(rect, -42f, 84f, false, strokePaint);
                c.drawLine(4.5f, 4.5f, 19.5f, 19.5f, strokePaint);
                break;

            case VOL_DOWN:
                // Speaker with 1 small wave
                path.moveTo(5.5f, 9.5f);
                path.lineTo(9.5f, 9.5f);
                path.lineTo(14f, 5.5f);
                path.lineTo(14f, 18.5f);
                path.lineTo(9.5f, 14.5f);
                path.lineTo(5.5f, 14.5f);
                path.close();
                c.drawPath(path, strokePaint);
                rect.set(13f, 8.5f, 18.2f, 15.5f);
                c.drawArc(rect, -45f, 90f, false, strokePaint);
                break;

            case VOL_UP:
                // Speaker with 2 waves
                path.moveTo(3.5f, 9.5f);
                path.lineTo(7.5f, 9.5f);
                path.lineTo(12f, 5.5f);
                path.lineTo(12f, 18.5f);
                path.lineTo(7.5f, 14.5f);
                path.lineTo(3.5f, 14.5f);
                path.close();
                c.drawPath(path, strokePaint);
                rect.set(11.2f, 8.5f, 16.4f, 15.5f);
                c.drawArc(rect, -45f, 90f, false, strokePaint);
                rect.set(11.5f, 5.5f, 20.5f, 18.5f);
                c.drawArc(rect, -52f, 104f, false, strokePaint);
                break;

            case CLOSE:
                c.drawLine(6.2f, 6.2f, 17.8f, 17.8f, strokePaint);
                c.drawLine(17.8f, 6.2f, 6.2f, 17.8f, strokePaint);
                break;

            case TV:
                // Filled TV icon (matches split pill and device sheet)
                rect.set(2.5f, 4.5f, 21.5f, 17.2f);
                c.drawRoundRect(rect, 2f, 2f, fillPaint);
                rect.set(8.5f, 18.5f, 15.5f, 20.4f);
                c.drawRoundRect(rect, 0.9f, 0.9f, fillPaint);
                break;

            case CHEVRON_DOWN:
                path.moveTo(6.5f, 9.2f);
                path.lineTo(12f, 14.8f);
                path.lineTo(17.5f, 9.2f);
                c.drawPath(path, strokePaint);
                break;

            case CHEVRON_UP:
                path.moveTo(6.5f, 14.8f);
                path.lineTo(12f, 9.2f);
                path.lineTo(17.5f, 14.8f);
                c.drawPath(path, strokePaint);
                break;

            case POWER:
                rect.set(5f, 5.5f, 19f, 19.5f);
                c.drawArc(rect, -55f, 290f, false, strokePaint);
                c.drawLine(12f, 3.5f, 12f, 11.5f, strokePaint);
                break;

            case SWIPE:
                // Curved swipe arrow above a hand
                rect.set(4.5f, 4.5f, 19.5f, 10.5f);
                c.drawArc(rect, -155f, 130f, false, strokePaint);
                path.moveTo(6.2f, 5.2f);
                path.lineTo(4.2f, 7.6f);
                path.lineTo(7.4f, 8.4f);
                path.moveTo(17.8f, 5.2f);
                path.lineTo(19.8f, 7.6f);
                path.lineTo(16.6f, 8.4f);
                c.drawPath(path, strokePaint);
                // Simplified hand below
                path.reset();
                path.moveTo(10.5f, 15.5f);
                path.lineTo(10.5f, 9.5f);
                path.lineTo(13f, 9.5f);
                path.lineTo(13f, 13f);
                path.lineTo(16.5f, 13.5f);
                path.lineTo(17f, 18.5f);
                path.quadTo(17f, 20.5f, 14.5f, 20.5f);
                path.lineTo(10f, 20.5f);
                path.lineTo(7.2f, 16.5f);
                path.lineTo(8.8f, 15f);
                path.close();
                c.drawPath(path, strokePaint);
                break;

            case TAP_HAND:
                // Tap arc + pointing finger
                rect.set(7.5f, 3.5f, 15.5f, 11.5f);
                c.drawArc(rect, -165f, 150f, false, strokePaint);
                path.moveTo(10.5f, 14.8f);
                path.lineTo(10.5f, 8.2f);
                path.lineTo(12.8f, 8.2f);
                path.lineTo(12.8f, 12.2f);
                path.lineTo(16.5f, 13f);
                path.lineTo(17f, 18.5f);
                path.quadTo(17f, 20.5f, 14.5f, 20.5f);
                path.lineTo(10f, 20.5f);
                path.lineTo(7.4f, 16.5f);
                path.lineTo(8.8f, 15f);
                path.close();
                c.drawPath(path, fillPaint);
                break;

            case DPAD:
                // 4-way D-pad cross icons
                path.moveTo(10f, 4f); path.lineTo(14f, 4f); path.lineTo(14f, 8.2f); path.lineTo(12f, 10.2f); path.lineTo(10f, 8.2f); path.close();
                path.moveTo(10f, 20f); path.lineTo(14f, 20f); path.lineTo(14f, 15.8f); path.lineTo(12f, 13.8f); path.lineTo(10f, 15.8f); path.close();
                path.moveTo(4f, 10f); path.lineTo(4f, 14f); path.lineTo(8.2f, 14f); path.lineTo(10.2f, 12f); path.lineTo(8.2f, 10f); path.close();
                path.moveTo(20f, 10f); path.lineTo(20f, 14f); path.lineTo(15.8f, 14f); path.lineTo(13.8f, 12f); path.lineTo(15.8f, 10f); path.close();
                c.drawPath(path, strokePaint);
                break;

            case CHECK:
                path.moveTo(5f, 12.5f);
                path.lineTo(9.8f, 17.3f);
                path.lineTo(19.2f, 7.5f);
                c.drawPath(path, strokePaint);
                break;

            case KEYBOARD:
                rect.set(2.5f, 5.5f, 21.5f, 18.5f);
                c.drawRoundRect(rect, 2f, 2f, strokePaint);
                c.drawCircle(6.5f, 9.5f, 1.0f, fillPaint);
                c.drawCircle(10.2f, 9.5f, 1.0f, fillPaint);
                c.drawCircle(13.8f, 9.5f, 1.0f, fillPaint);
                c.drawCircle(17.5f, 9.5f, 1.0f, fillPaint);
                c.drawCircle(6.5f, 12.5f, 1.0f, fillPaint);
                c.drawCircle(10.2f, 12.5f, 1.0f, fillPaint);
                c.drawCircle(13.8f, 12.5f, 1.0f, fillPaint);
                c.drawCircle(17.5f, 12.5f, 1.0f, fillPaint);
                c.drawLine(8f, 15.6f, 16f, 15.6f, strokePaint);
                break;

            case REMOTE:
                rect.set(7.5f, 3f, 16.5f, 21f);
                c.drawRoundRect(rect, 3f, 3f, strokePaint);
                c.drawCircle(12f, 8.2f, 1.6f, fillPaint);
                c.drawCircle(10.4f, 13f, 0.9f, fillPaint);
                c.drawCircle(13.6f, 13f, 0.9f, fillPaint);
                c.drawCircle(10.4f, 16.2f, 0.9f, fillPaint);
                c.drawCircle(13.6f, 16.2f, 0.9f, fillPaint);
                break;

            case SELECT_DEVICE:
                // TV + small phone on bottom-right
                path.moveTo(11f, 17f);
                path.lineTo(4f, 17f);
                path.lineTo(4f, 6f);
                path.lineTo(19f, 6f);
                path.lineTo(19f, 9.5f);
                c.drawPath(path, strokePaint);
                rect.set(14.5f, 11.5f, 20.5f, 19.5f);
                c.drawRoundRect(rect, 1.2f, 1.2f, strokePaint);
                break;

            case DISCONNECT:
                rect.set(3.5f, 5.5f, 20.5f, 17f);
                c.drawRoundRect(rect, 2f, 2f, strokePaint);
                c.drawLine(9f, 19.5f, 15f, 19.5f, strokePaint);
                c.drawLine(4f, 4f, 20f, 20f, strokePaint);
                break;

            case SLIDER:
                c.drawLine(4f, 8f, 20f, 8f, strokePaint);
                c.drawLine(4f, 16f, 20f, 16f, strokePaint);
                c.drawCircle(15f, 8f, 2.2f, fillPaint);
                c.drawCircle(9f, 16f, 2.2f, fillPaint);
                break;

            case MEDIA_PLAY_PAUSE:
                // Filled rounded Play triangle on left + two crisp Pause bars on right
                path.moveTo(4.2f, 6.8f);
                path.lineTo(12.2f, 12f);
                path.lineTo(4.2f, 17.2f);
                path.close();
                c.drawPath(path, fillPaint);
                rect.set(14.6f, 6.4f, 16.9f, 17.6f);
                c.drawRoundRect(rect, 1.1f, 1.1f, fillPaint);
                rect.set(18.5f, 6.4f, 20.8f, 17.6f);
                c.drawRoundRect(rect, 1.1f, 1.1f, fillPaint);
                break;

            case MEDIA_PREV:
                // Skip-previous: vertical bar on left + left-pointing filled triangle
                rect.set(5.4f, 6.4f, 7.6f, 17.6f);
                c.drawRoundRect(rect, 1.1f, 1.1f, fillPaint);
                path.moveTo(18.2f, 6.6f);
                path.lineTo(9.6f, 12f);
                path.lineTo(18.2f, 17.4f);
                path.close();
                c.drawPath(path, fillPaint);
                break;

            case MEDIA_NEXT:
                // Skip-next: right-pointing filled triangle + vertical bar on right
                path.moveTo(5.8f, 6.6f);
                path.lineTo(14.4f, 12f);
                path.lineTo(5.8f, 17.4f);
                path.close();
                c.drawPath(path, fillPaint);
                rect.set(16.4f, 6.4f, 18.6f, 17.6f);
                c.drawRoundRect(rect, 1.1f, 1.1f, fillPaint);
                break;

            case MENU:
                // Crisp 3-bar rounded options/menu icon
                c.drawLine(4.8f, 7.2f, 19.2f, 7.2f, strokePaint);
                c.drawLine(4.8f, 12f, 19.2f, 12f, strokePaint);
                c.drawLine(4.8f, 16.8f, 19.2f, 16.8f, strokePaint);
                break;

            case SEARCH:
                // Crisp magnifying glass
                c.drawCircle(10.6f, 10.6f, 5.6f, strokePaint);
                c.drawLine(14.8f, 14.8f, 19.4f, 19.4f, strokePaint);
                break;

            case SETTINGS:
                // Clean Material Symbols settings gear (24x24)
                c.drawCircle(12f, 12f, 3.1f, strokePaint);
                c.drawCircle(12f, 12f, 6.8f, strokePaint);
                for (int i = 0; i < 6; i++) {
                    double rad = Math.toRadians(i * 60.0);
                    float x1 = (float) (12.0 + 6.9 * Math.cos(rad));
                    float y1 = (float) (12.0 + 6.9 * Math.sin(rad));
                    float x2 = (float) (12.0 + 9.2 * Math.cos(rad));
                    float y2 = (float) (12.0 + 9.2 * Math.sin(rad));
                    c.drawLine(x1, y1, x2, y2, strokePaint);
                }
                break;
            case PASTE:
                // Clean Material clipboard paste icon
                rect.set(6f, 5.2f, 18f, 20.2f);
                c.drawRoundRect(rect, 2.2f, 2.2f, strokePaint);
                rect.set(9.2f, 3.2f, 14.8f, 6.4f);
                c.drawRoundRect(rect, 1.2f, 1.2f, strokePaint);
                c.drawLine(9.2f, 11.2f, 14.8f, 11.2f, strokePaint);
                c.drawLine(9.2f, 15.0f, 13.4f, 15.0f, strokePaint);
                break;

            case GAMEPAD:
                // Clean Material 3 controller glyph (pill body + left D-pad cross + right face dots)
                rect.set(2.6f, 6.4f, 21.4f, 17.6f);
                c.drawRoundRect(rect, 5.2f, 5.2f, strokePaint);
                c.drawLine(6.4f, 12f, 10.6f, 12f, strokePaint);
                c.drawLine(8.5f, 9.9f, 8.5f, 14.1f, strokePaint);
                c.drawCircle(15.2f, 13.4f, 1.15f, fillPaint);
                c.drawCircle(17.7f, 10.8f, 1.15f, fillPaint);
                break;
        }
        c.restore();
    }

    public static final class IconView extends View {
        private int kind;
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF rect = new RectF();

        public IconView(Context ctx, int kind, int color) {
            super(ctx);
            this.kind = kind;

            strokePaint.setColor(color);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeWidth(2.0f);
            strokePaint.setStrokeCap(Paint.Cap.ROUND);
            strokePaint.setStrokeJoin(Paint.Join.ROUND);

            fillPaint.setColor(color);
            fillPaint.setStyle(Paint.Style.FILL);
        }

        public void setKind(int kind) {
            if (this.kind == kind) return;
            this.kind = kind;
            invalidate();
        }

        public void setColor(int color) {
            strokePaint.setColor(color);
            fillPaint.setColor(color);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0f || h <= 0f) return;
            drawIcon(c, kind, w * 0.5f, h * 0.5f, Math.min(w, h), strokePaint, fillPaint, path, rect);
        }
    }
}
