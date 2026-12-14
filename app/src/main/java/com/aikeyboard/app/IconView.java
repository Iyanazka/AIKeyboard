package com.aikeyboard.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Ikon sederhana yang digambar langsung (gaya garis seperti Gboard). */
public class IconView extends View {

    public static final int GRID = 1, SPARKLE = 2, CLIP = 3, ENTER = 4, SHIFT = 5, SHIFT_LOCK = 6,
            DEL = 7, EMOJI = 8, KEYBOARD = 9, GEAR = 10, STOP = 11, MIC = 12, TRASH = 13, PENCIL = 14, GLOBE = 15, ONEHAND = 16, FLOAT = 17, SHIFT_ON = 18, FULL = 19, BACK = 20, BARS = 21;

    private int icon;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private float sizeFrac = 0.42f;

    public IconView(Context c, int icon, int color) {
        super(c);
        this.icon = icon;
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
    }

    public void setIcon(int icon) {
        this.icon = icon;
        invalidate();
    }

    public void setColor(int color) {
        p.setColor(color);
        invalidate();
    }

    public void setSizeFrac(float f) {
        sizeFrac = f;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        drawIcon(c, icon, w / 2f, h / 2f, Math.min(w, h) * sizeFrac, p, path);
    }

    /** Menggambar ikon di posisi (cx, cy) dengan ukuran s. Dipakai juga oleh KeyboardView. */
    public static void drawIcon(Canvas c, int icon, float cx, float cy, float s, Paint p, Path path) {
        float l = cx - s / 2f, t = cy - s / 2f, r = cx + s / 2f, b = cy + s / 2f;
        float sw = Math.max(2f, s / 11f);
        p.setStrokeWidth(sw);
        p.setStyle(Paint.Style.STROKE);
        path.reset();

        switch (icon) {
            case GRID: {
                float g = s * 0.14f, q = (s - g) / 2f, rr = s * 0.1f;
                p.setStyle(Paint.Style.STROKE);
                c.drawRoundRect(new RectF(l, t, l + q, t + q), rr, rr, p);
                c.drawRoundRect(new RectF(r - q, t, r, t + q), rr, rr, p);
                c.drawRoundRect(new RectF(l, b - q, l + q, b), rr, rr, p);
                c.drawRoundRect(new RectF(r - q, b - q, r, b), rr, rr, p);
                break;
            }
            case SPARKLE: {
                star(path, cx - s * 0.08f, cy + s * 0.05f, s * 0.42f);
                star(path, r - s * 0.08f, t + s * 0.1f, s * 0.16f);
                p.setStyle(Paint.Style.FILL);
                c.drawPath(path, p);
                break;
            }
            case CLIP: {
                float rr = s * 0.1f;
                c.drawRoundRect(new RectF(l + s * 0.1f, t + s * 0.08f, r - s * 0.1f, b), rr, rr, p);
                c.drawRoundRect(new RectF(cx - s * 0.2f, t - s * 0.04f, cx + s * 0.2f, t + s * 0.16f), rr, rr, p);
                c.drawLine(l + s * 0.3f, cy, r - s * 0.3f, cy, p);
                c.drawLine(l + s * 0.3f, cy + s * 0.22f, r - s * 0.4f, cy + s * 0.22f, p);
                break;
            }
            case ENTER: {
                path.moveTo(r, t + s * 0.1f);
                path.lineTo(r, cy + s * 0.1f);
                path.lineTo(l + s * 0.05f, cy + s * 0.1f);
                c.drawPath(path, p);
                path.reset();
                path.moveTo(l + s * 0.35f, cy - s * 0.2f);
                path.lineTo(l + s * 0.05f, cy + s * 0.1f);
                path.lineTo(l + s * 0.35f, cy + s * 0.4f);
                c.drawPath(path, p);
                break;
            }
            case SHIFT:
            case SHIFT_ON:
            case SHIFT_LOCK: {
                path.moveTo(cx, t);
                path.lineTo(r, cy);
                path.lineTo(cx + s * 0.22f, cy);
                path.lineTo(cx + s * 0.22f, b - (icon == SHIFT_LOCK ? s * 0.2f : 0));
                path.lineTo(cx - s * 0.22f, b - (icon == SHIFT_LOCK ? s * 0.2f : 0));
                path.lineTo(cx - s * 0.22f, cy);
                path.lineTo(l, cy);
                path.close();
                if (icon == SHIFT_LOCK || icon == SHIFT_ON) {
                    p.setStyle(Paint.Style.FILL_AND_STROKE);
                    c.drawPath(path, p);
                    p.setStyle(Paint.Style.STROKE);
                    if (icon == SHIFT_LOCK) c.drawLine(cx - s * 0.22f, b, cx + s * 0.22f, b, p);
                } else {
                    c.drawPath(path, p);
                }
                break;
            }
            case DEL: {
                path.moveTo(l + s * 0.3f, t + s * 0.12f);
                path.lineTo(r, t + s * 0.12f);
                path.lineTo(r, b - s * 0.12f);
                path.lineTo(l + s * 0.3f, b - s * 0.12f);
                path.lineTo(l - s * 0.05f, cy);
                path.close();
                c.drawPath(path, p);
                float xc = cx + s * 0.15f, d = s * 0.14f;
                c.drawLine(xc - d, cy - d, xc + d, cy + d, p);
                c.drawLine(xc - d, cy + d, xc + d, cy - d, p);
                break;
            }
            case EMOJI: {
                c.drawCircle(cx, cy, s / 2f, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx - s * 0.17f, cy - s * 0.1f, sw * 0.9f, p);
                c.drawCircle(cx + s * 0.17f, cy - s * 0.1f, sw * 0.9f, p);
                p.setStyle(Paint.Style.STROKE);
                c.drawArc(new RectF(cx - s * 0.25f, cy - s * 0.1f, cx + s * 0.25f, cy + s * 0.28f), 20, 140, false, p);
                break;
            }
            case KEYBOARD: {
                float rr = s * 0.1f;
                c.drawRoundRect(new RectF(l - s * 0.1f, t + s * 0.15f, r + s * 0.1f, b - s * 0.1f), rr, rr, p);
                p.setStyle(Paint.Style.FILL);
                for (int i = 0; i < 4; i++) {
                    c.drawCircle(l + s * (0.12f + i * 0.25f), cy - s * 0.08f, sw * 0.7f, p);
                }
                p.setStyle(Paint.Style.STROKE);
                c.drawLine(l + s * 0.25f, cy + s * 0.18f, r - s * 0.25f, cy + s * 0.18f, p);
                break;
            }
            case GEAR: {
                c.drawCircle(cx, cy, s * 0.18f, p);
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI * i / 4;
                    c.drawLine(cx + (float) Math.cos(a) * s * 0.32f, cy + (float) Math.sin(a) * s * 0.32f,
                            cx + (float) Math.cos(a) * s * 0.5f, cy + (float) Math.sin(a) * s * 0.5f, p);
                }
                c.drawCircle(cx, cy, s * 0.33f, p);
                break;
            }
            case MIC: {
                float mw = s * 0.36f;
                c.drawRoundRect(new RectF(cx - mw / 2f, t, cx + mw / 2f, cy + s * 0.12f), mw / 2f, mw / 2f, p);
                c.drawArc(new RectF(cx - s * 0.36f, cy - s * 0.3f, cx + s * 0.36f, cy + s * 0.32f), 0, 180, false, p);
                c.drawLine(cx, cy + s * 0.32f, cx, b, p);
                c.drawLine(cx - s * 0.2f, b, cx + s * 0.2f, b, p);
                break;
            }
            case TRASH: {
                c.drawLine(l, t + s * 0.15f, r, t + s * 0.15f, p);
                c.drawLine(cx - s * 0.15f, t, cx + s * 0.15f, t, p);
                path.moveTo(l + s * 0.12f, t + s * 0.15f);
                path.lineTo(l + s * 0.2f, b);
                path.lineTo(r - s * 0.2f, b);
                path.lineTo(r - s * 0.12f, t + s * 0.15f);
                c.drawPath(path, p);
                break;
            }
            case PENCIL: {
                p.setStyle(Paint.Style.FILL_AND_STROKE);
                path.moveTo(r - s * 0.2f, t);
                path.lineTo(r, t + s * 0.2f);
                path.lineTo(l + s * 0.25f, b - s * 0.05f);
                path.lineTo(l, b);
                path.lineTo(l + s * 0.05f, b - s * 0.25f);
                path.close();
                c.drawPath(path, p);
                break;
            }
            case GLOBE: {
                c.drawCircle(cx, cy, s / 2f, p);
                c.drawLine(l, cy, r, cy, p);
                c.drawOval(new RectF(cx - s * 0.2f, t, cx + s * 0.2f, b), p);
                c.drawLine(l + s * 0.12f, cy - s * 0.25f, r - s * 0.12f, cy - s * 0.25f, p);
                c.drawLine(l + s * 0.12f, cy + s * 0.25f, r - s * 0.12f, cy + s * 0.25f, p);
                break;
            }
            case ONEHAND: {
                float rr = s * 0.08f;
                c.drawRoundRect(new RectF(l, t + s * 0.15f, r, b - s * 0.15f), rr, rr, p);
                p.setStyle(Paint.Style.FILL);
                c.drawRoundRect(new RectF(l, t + s * 0.15f, cx, b - s * 0.15f), rr, rr, p);
                break;
            }
            case FLOAT: {
                float rr = s * 0.08f;
                c.drawRoundRect(new RectF(l, t + s * 0.3f, r, b), rr, rr, p);
                c.drawLine(cx - s * 0.2f, t + s * 0.08f, cx + s * 0.2f, t + s * 0.08f, p);
                break;
            }
            case FULL: {
                float rr = s * 0.08f;
                c.drawRoundRect(new RectF(l - s * 0.1f, t + s * 0.15f, r + s * 0.1f, b - s * 0.15f), rr, rr, p);
                c.drawLine(l + s * 0.15f, cy, r - s * 0.15f, cy, p);
                break;
            }
            case BACK: {
                path.moveTo(cx + s * 0.18f, t + s * 0.08f);
                path.lineTo(cx - s * 0.22f, cy);
                path.lineTo(cx + s * 0.18f, b - s * 0.08f);
                c.drawPath(path, p);
                break;
            }
            case BARS: {
                float bw = s * 0.12f;
                float[] hs = {0.45f, 0.85f, 0.6f};
                p.setStrokeWidth(bw);
                for (int i = 0; i < 3; i++) {
                    float x = cx + (i - 1) * s * 0.28f;
                    float hh = s * hs[i] / 2f;
                    c.drawLine(x, cy - hh, x, cy + hh, p);
                }
                break;
            }
            case STOP: {
                p.setStyle(Paint.Style.FILL);
                float q = s * 0.35f;
                c.drawRoundRect(new RectF(cx - q, cy - q, cx + q, cy + q), s * 0.08f, s * 0.08f, p);
                break;
            }
        }
    }

    private static void star(Path path, float x, float y, float rad) {
        float in = rad * 0.28f;
        path.moveTo(x, y - rad);
        path.quadTo(x + in * 0.4f, y - in * 0.4f, x + rad, y);
        path.quadTo(x + in * 0.4f, y + in * 0.4f, x, y + rad);
        path.quadTo(x - in * 0.4f, y + in * 0.4f, x - rad, y);
        path.quadTo(x - in * 0.4f, y - in * 0.4f, x, y - rad);
        path.close();
    }
}
