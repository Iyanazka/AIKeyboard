package com.aikeyboard.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.util.SparseArray;
import android.util.TypedValue;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Area tombol keyboard dalam SATU view.
 * - Daerah sentuh setiap tombol mengisi celah di sekitarnya, jadi ketukan di sela tombol tetap kena tombol terdekat.
 * - Mendukung beberapa jari sekaligus (mengetik cepat dengan dua jempol).
 * - Huruf diketik saat jari menyentuh (bukan saat diangkat) supaya terasa cepat.
 */
public class KeyboardView extends View {

    public interface Listener {
        /** Jari menyentuh tombol (huruf langsung diketik di sini). */
        void onKeyDown(String code);

        /** Jari diangkat (untuk tombol khusus). longPressed = sudah ditahan. */
        void onKeyUp(String code, boolean longPressed);

        /** Tombol ditahan. */
        void onLongPress(String code, String hint);

        /** Tombol hapus ditahan: dipanggil berulang. */
        void onRepeat(String code);

        /** Apakah tombol ini punya aksi tahan. */
        boolean hasLongPress(String code, String hint);
    }

    public static final class Key {
        public final String code, hint;
        final float weight;
        final RectF vis = new RectF();
        final RectF hit = new RectF();
        boolean pressed;

        Key(String code, String hint, float weight) {
            this.code = code;
            this.hint = hint;
            this.weight = weight;
        }
    }

    // warna
    public int cBg = 0xFF2B2B2B, cKey = 0xFF5A5A5A, cSpecial = 0xFF3D3D3D, cPressed = 0xFF7E7E7E,
            cText = 0xFFFFFFFF, cHint = 0xFFD0D0D0, cEnter = 0xFF1A8AE6, cEnterPressed = 0xFF4AA3F0;

    private final List<List<Key>> rows = new ArrayList<>();
    private final List<Boolean> indented = new ArrayList<>();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hintP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Handler h = new Handler(Looper.getMainLooper());
    private final SparseArray<Touch> touches = new SparseArray<>();
    private Listener listener;
    private int rowH;
    private int shiftState = 0;          // 0 mati, 1 sekali, 2 kunci
    private String spaceLabel = "";
    private String spaceRight = "";
    private final float gapX, gapY, radius;

    private final class Touch {
        final Key key;
        boolean longDone;
        Runnable longRun, repeatRun;

        Touch(Key k) {
            key = k;
        }
    }

    public KeyboardView(Context c) {
        super(c);
        gapX = dp(3);
        gapY = dp(6);
        radius = dp(7);
        text.setColor(cText);
        text.setTextAlign(Paint.Align.CENTER);
        hintP.setColor(cHint);
        hintP.setTextAlign(Paint.Align.RIGHT);
        hintP.setTextSize(sp(11));
        iconP.setStyle(Paint.Style.STROKE);
        iconP.setStrokeCap(Paint.Cap.ROUND);
        iconP.setStrokeJoin(Paint.Join.ROUND);
        setHapticFeedbackEnabled(true);
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public void setRowHeight(int px) {
        rowH = px;
        requestLayout();
    }

    public void setSpaceLabels(String left, String right) {
        spaceLabel = left == null ? "" : left;
        spaceRight = right == null ? "" : right;
        invalidate();
    }

    public void setShiftState(int s) {
        if (s != shiftState) {
            shiftState = s;
            invalidate();
        }
    }

    /** Atur tata letak. weightOf memberi lebar relatif tiap tombol. */
    public void setLayout(String[][] layout, String[][] hints, int indentRow, WeightFn weightOf) {
        cancelAll();
        rows.clear();
        indented.clear();
        for (int r = 0; r < layout.length; r++) {
            List<Key> row = new ArrayList<>();
            for (int i = 0; i < layout[r].length; i++) {
                String hint = (hints != null && r < hints.length && i < hints[r].length) ? hints[r][i] : "";
                row.add(new Key(layout[r][i], hint, weightOf.weight(layout[r][i])));
            }
            rows.add(row);
            indented.add(r == indentRow);
        }
        requestLayout();
        computeRects();
        invalidate();
    }

    public interface WeightFn {
        float weight(String code);
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        setMeasuredDimension(w, rows.size() * rowH + (int) dp(4));
    }

    @Override
    protected void onSizeChanged(int w, int hh, int ow, int oh) {
        super.onSizeChanged(w, hh, ow, oh);
        computeRects();
    }

    private void computeRects() {
        float w = getWidth();
        if (w <= 0) return;
        float top = dp(2);
        for (int r = 0; r < rows.size(); r++) {
            List<Key> row = rows.get(r);
            boolean ind = indented.get(r);
            float total = 0;
            for (Key k : row) total += k.weight;
            if (ind) total += 1f;                    // 0.5 kiri + 0.5 kanan
            float unit = w / total;
            float x = ind ? unit * 0.5f : 0;
            for (int i = 0; i < row.size(); i++) {
                Key k = row.get(i);
                float kw = k.weight * unit;
                k.vis.set(x + gapX, top + gapY, x + kw - gapX, top + rowH - gapY);
                // daerah sentuh: seluruh sel, tombol pinggir sampai ke tepi layar
                float hl = (i == 0) ? 0 : x;
                float hr = (i == row.size() - 1) ? w : x + kw;
                float ht = r == 0 ? 0 : top;
                float hb = r == rows.size() - 1 ? getHeight() + dp(40) : top + rowH;
                k.hit.set(hl, ht, hr, hb);
                x += kw;
            }
            top += rowH;
        }
    }

    private Key find(float x, float y) {
        for (List<Key> row : rows) {
            for (Key k : row) if (k.hit.contains(x, y)) return k;
        }
        // cadangan: tombol terdekat
        Key best = null;
        float bestD = Float.MAX_VALUE;
        for (List<Key> row : rows) {
            for (Key k : row) {
                float dx = Math.max(0, Math.max(k.hit.left - x, x - k.hit.right));
                float dy = Math.max(0, Math.max(k.hit.top - y, y - k.hit.bottom));
                float d = dx * dx + dy * dy;
                if (d < bestD) {
                    bestD = d;
                    best = k;
                }
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ sentuhan

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                int idx = e.getActionIndex();
                int pid = e.getPointerId(idx);
                Key k = find(e.getX(idx), e.getY(idx));
                if (k == null) return true;
                Touch old = touches.get(pid);
                if (old != null) release(old, false);
                final Touch t = new Touch(k);
                touches.put(pid, t);
                k.pressed = true;
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                if (listener != null) listener.onKeyDown(k.code);
                if ("DEL".equals(k.code)) {
                    t.repeatRun = new Runnable() {
                        @Override
                        public void run() {
                            if (listener != null) listener.onRepeat(k.code);
                            h.postDelayed(this, 50);
                        }
                    };
                    h.postDelayed(t.repeatRun, 380);
                } else if (listener != null && listener.hasLongPress(k.code, k.hint)) {
                    t.longRun = () -> {
                        t.longDone = true;
                        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                        listener.onLongPress(k.code, k.hint);
                    };
                    h.postDelayed(t.longRun, 380);
                }
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP: {
                int pid = e.getPointerId(e.getActionIndex());
                Touch t = touches.get(pid);
                touches.remove(pid);
                if (t != null) release(t, true);
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                cancelAll();
                invalidate();
                return true;
            default:
                return true;
        }
    }

    private void release(Touch t, boolean fire) {
        if (t.longRun != null) h.removeCallbacks(t.longRun);
        if (t.repeatRun != null) h.removeCallbacks(t.repeatRun);
        t.key.pressed = false;
        if (fire && listener != null) listener.onKeyUp(t.key.code, t.longDone);
    }

    private void cancelAll() {
        for (int i = 0; i < touches.size(); i++) release(touches.valueAt(i), false);
        touches.clear();
        for (List<Key> row : rows) for (Key k : row) k.pressed = false;
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelAll();
        super.onDetachedFromWindow();
    }

    // ------------------------------------------------------------------ gambar

    @Override
    protected void onDraw(Canvas c) {
        c.drawColor(cBg);
        for (List<Key> row : rows) for (Key k : row) drawKey(c, k);
    }

    private boolean isSpecial(String code) {
        switch (code) {
            case "SHIFT": case "DEL": case "SYM": case "SYM2": case "ABC": case "COMMA": case "GLOBE": case ".":
                return true;
            default:
                return false;
        }
    }

    private void drawKey(Canvas c, Key k) {
        RectF r = k.vis;
        String code = k.code;
        boolean pill = code.equals("ENTER") || code.equals("SYM") || code.equals("SYM2") || code.equals("ABC");
        float rad = pill ? r.height() / 2f : radius;
        int color;
        if (code.equals("ENTER")) color = k.pressed ? cEnterPressed : cEnter;
        else if (k.pressed) color = cPressed;
        else color = isSpecial(code) ? cSpecial : cKey;
        fill.setColor(color);
        c.drawRoundRect(r, rad, rad, fill);

        float cx = r.centerX(), cy = r.centerY();
        float isz = Math.min(r.width(), r.height());
        iconP.setColor(cText);
        iconP.setStrokeWidth(Math.max(2f, isz * 0.42f / 11f));
        switch (code) {
            case "SHIFT":
                IconView.drawIcon(c, shiftState == 2 ? IconView.SHIFT_LOCK : shiftState == 1 ? IconView.SHIFT_ON : IconView.SHIFT,
                        cx, cy, isz * 0.42f, iconP, path);
                return;
            case "DEL":
                IconView.drawIcon(c, IconView.DEL, cx, cy, isz * 0.42f, iconP, path);
                return;
            case "ENTER":
                IconView.drawIcon(c, IconView.ENTER, cx, cy, isz * 0.42f, iconP, path);
                return;
            case "GLOBE":
                IconView.drawIcon(c, IconView.GLOBE, cx, cy, isz * 0.45f, iconP, path);
                return;
            case "COMMA": {
                iconP.setStrokeWidth(Math.max(1.5f, isz * 0.3f / 11f));
                IconView.drawIcon(c, IconView.EMOJI, cx, r.top + r.height() * 0.32f, isz * 0.3f, iconP, path);
                text.setTextSize(sp(22));
                text.setTypeface(Typeface.DEFAULT_BOLD);
                c.drawText(",", cx, r.bottom - r.height() * 0.12f, text);
                text.setTypeface(Typeface.DEFAULT);
                return;
            }
            case "SPACE": {
                iconP.setStrokeWidth(2f);
                IconView.drawIcon(c, IconView.SPARKLE, r.left + dp(18), r.top + dp(14), dp(16), iconP, path);
                text.setTextSize(sp(12));
                text.setTextAlign(Paint.Align.LEFT);
                text.setColor(0xFFE6E6E6);
                c.drawText(spaceLabel, r.left + dp(10), r.bottom - dp(9), text);
                text.setTextAlign(Paint.Align.RIGHT);
                c.drawText(spaceRight, r.right - dp(10), r.bottom - dp(9), text);
                text.setTextAlign(Paint.Align.CENTER);
                text.setColor(cText);
                return;
            }
        }
        String label;
        float size;
        switch (code) {
            case "SYM": label = "?123"; size = 18; break;
            case "SYM2": label = "=\\<"; size = 18; break;
            case "ABC": label = "ABC"; size = 18; break;
            default:
                label = code;
                if (label.length() == 1 && Character.isLetter(label.charAt(0))) {
                    label = shiftState != 0 ? label.toUpperCase() : label.toLowerCase();
                }
                size = label.length() > 1 ? 20 : 27;
        }
        text.setTextSize(sp(size));
        if (code.equals(".")) text.setTypeface(Typeface.DEFAULT_BOLD);
        float ty = cy - (text.descent() + text.ascent()) / 2f;
        if (!k.hint.isEmpty()) ty += dp(2);
        c.drawText(label, cx, ty, text);
        text.setTypeface(Typeface.DEFAULT);
        if (!k.hint.isEmpty()) {
            c.drawText(k.hint, r.right - dp(5), r.top + dp(3) - hintP.ascent(), hintP);
        }
    }

    private float dp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private float sp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, getResources().getDisplayMetrics());
    }
}
