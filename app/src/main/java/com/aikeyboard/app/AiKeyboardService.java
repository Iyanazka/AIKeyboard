package com.aikeyboard.app;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Keyboard dengan panel Asisten AI.
 * - "Tanya Ketikan": mengirim teks di kolom yang sedang diketik ke AI.
 * - "Tanya Salinan": mengirim isi clipboard ke AI.
 * Jawaban tampil di dalam keyboard dan bisa disisipkan / menggantikan teks / disalin.
 */
public class AiKeyboardService extends InputMethodService {

    // ---- mode AI
    private static final int MODE_JAWAB = 0, MODE_PERBAIKI = 1, MODE_TERJEMAH = 2, MODE_BALAS = 3, MODE_RINGKAS = 4;
    private static final String[] MODE_LABELS = {"💬 Jawab", "✏️ Perbaiki", "🌐 Terjemah", "↩️ Balas", "📝 Ringkas"};

    // ---- layout tombol
    private static final String[][] LETTERS = {
            {"1", "2", "3", "4", "5", "6", "7", "8", "9", "0"},
            {"q", "w", "e", "r", "t", "y", "u", "i", "o", "p"},
            {"a", "s", "d", "f", "g", "h", "j", "k", "l"},
            {"SHIFT", "z", "x", "c", "v", "b", "n", "m", "DEL"},
            {"SYM", ",", "SPACE", ".", "ENTER"}};
    private static final String[][] SYMBOLS1 = {
            {"1", "2", "3", "4", "5", "6", "7", "8", "9", "0"},
            {"@", "#", "Rp", "_", "&", "-", "+", "(", ")", "/"},
            {"*", "\"", "'", ":", ";", "!", "?", "%", "="},
            {"SYM2", "~", "<", ">", "[", "]", "{", "}", "DEL"},
            {"ABC", ",", "SPACE", ".", "ENTER"}};
    private static final String[][] SYMBOLS2 = {
            {"1", "2", "3", "4", "5", "6", "7", "8", "9", "0"},
            {"`", "|", "•", "√", "π", "÷", "×", "¶", "∆", "\\"},
            {"$", "€", "£", "¥", "^", "°", "©", "®", "™"},
            {"SYM", "✓", "…", "«", "»", "¿", "¡", "§", "DEL"},
            {"ABC", ",", "SPACE", ".", "ENTER"}};

    private static final int SHIFT_OFF = 0, SHIFT_ONCE = 1, SHIFT_LOCK = 2;

    // ---- warna
    private static final int C_BG = 0xFF15161E;
    private static final int C_KEY = 0xFF2C2E3B;
    private static final int C_KEY_PRESSED = 0xFF4A4D63;
    private static final int C_KEY_SPECIAL = 0xFF20222D;
    private static final int C_ACCENT = 0xFF7C9CFF;
    private static final int C_TEXT = 0xFFEDEDF4;
    private static final int C_SUB = 0xFF9EA1B5;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    private LinearLayout root;
    private LinearLayout keysContainer;
    private LinearLayout aiPanel;
    private TextView aiStatus;
    private TextView aiAnswer;
    private LinearLayout modeRow;
    private TextView shiftKey;

    private String[][] currentLayout = LETTERS;
    private int shiftState = SHIFT_OFF;
    private int mode = MODE_JAWAB;
    private String lastAnswer = "";
    private String lastSource = "";   // "typed" / "clip"
    private String lastInput = "";
    private int requestId = 0;
    private Runnable repeatDelete;

    // ================================================================ lifecycle

    @Override
    public View onCreateInputView() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(C_BG);
        root.setPadding(dp(3), dp(4), dp(3), dp(6));

        root.addView(buildAiBar());
        aiPanel = buildAiPanel();
        aiPanel.setVisibility(View.GONE);
        root.addView(aiPanel);

        keysContainer = new LinearLayout(this);
        keysContainer.setOrientation(LinearLayout.VERTICAL);
        root.addView(keysContainer);
        renderKeys();
        return root;
    }

    @Override
    public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        int cls = info.inputType & EditorInfo.TYPE_MASK_CLASS;
        currentLayout = (cls == EditorInfo.TYPE_CLASS_NUMBER || cls == EditorInfo.TYPE_CLASS_PHONE) ? SYMBOLS1 : LETTERS;
        shiftState = SHIFT_OFF;
        if (keysContainer != null) renderKeys();
    }

    @Override
    public void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }

    // ================================================================ AI bar & panel

    private View buildAiBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        hs.addView(chips);

        chips.addView(chip("✨ Tanya Ketikan", true, v -> askFromTyped()));
        chips.addView(chip("📋 Tanya Salinan", true, v -> askFromClipboard()));
        chips.addView(chip("🤖 Panel AI", false, v -> toggleAiPanel()));
        chips.addView(chip("⚙️", false, v -> openSettings()));
        chips.addView(chip("🌐", false, v -> switchKeyboard()));

        bar.addView(hs, new LinearLayout.LayoutParams(0, dp(40), 1f));
        return bar;
    }

    private LinearLayout buildAiPanel() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setPadding(dp(4), dp(4), dp(4), dp(4));
        p.setBackground(rounded(0xFF1D1F2A, dp(10)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(2), dp(2), dp(2), dp(4));
        p.setLayoutParams(lp);

        // pilihan mode
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < MODE_LABELS.length; i++) {
            final int m = i;
            modeRow.addView(chip(MODE_LABELS[i], false, v -> {
                mode = m;
                refreshModeRow();
            }));
        }
        hs.addView(modeRow);
        p.addView(hs);
        refreshModeRow();

        aiStatus = new TextView(this);
        aiStatus.setTextColor(C_SUB);
        aiStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        aiStatus.setPadding(dp(6), dp(4), dp(6), dp(2));
        aiStatus.setText("Pilih mode, lalu tekan ✨ Tanya Ketikan atau 📋 Tanya Salinan.");
        p.addView(aiStatus);

        ScrollView sv = new ScrollView(this);
        aiAnswer = new TextView(this);
        aiAnswer.setTextColor(C_TEXT);
        aiAnswer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        aiAnswer.setPadding(dp(6), dp(4), dp(6), dp(4));
        aiAnswer.setTextIsSelectable(false);
        sv.addView(aiAnswer);
        p.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(130)));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.addView(action("⬇️ Sisipkan", v -> insertAnswer(false)), weight());
        actions.addView(action("🔁 Ganti Teks", v -> insertAnswer(true)), weight());
        actions.addView(action("📄 Salin", v -> copyAnswer()), weight());
        actions.addView(action("↻ Ulang", v -> retry()), weight());
        actions.addView(action("✕", v -> aiPanel.setVisibility(View.GONE)), weight());
        p.addView(actions);
        return p;
    }

    private void refreshModeRow() {
        if (modeRow == null) return;
        for (int i = 0; i < modeRow.getChildCount(); i++) {
            View c = modeRow.getChildAt(i);
            c.setBackground(rounded(i == mode ? C_ACCENT : C_KEY, dp(16)));
            ((TextView) c).setTextColor(i == mode ? 0xFF0E1020 : C_TEXT);
        }
    }

    private void toggleAiPanel() {
        aiPanel.setVisibility(aiPanel.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
    }

    // ================================================================ AI actions

    private void askFromTyped() {
        String text = getTypedText();
        if (TextUtils.isEmpty(text.trim())) {
            showPanelMessage("Belum ada teks di kolom ketik. Ketik pertanyaan dulu, lalu tekan ✨ Tanya Ketikan.");
            return;
        }
        lastSource = "typed";
        ask(text);
    }

    private void askFromClipboard() {
        String text = getClipboardText();
        if (TextUtils.isEmpty(text.trim())) {
            showPanelMessage("Clipboard kosong. Salin (copy) teks dulu, lalu tekan 📋 Tanya Salinan.");
            return;
        }
        lastSource = "clip";
        ask(text);
    }

    private void retry() {
        if (TextUtils.isEmpty(lastInput)) {
            showPanelMessage("Belum ada pertanyaan sebelumnya.");
            return;
        }
        ask(lastInput);
    }

    private void ask(String input) {
        lastInput = input;
        aiPanel.setVisibility(View.VISIBLE);
        aiStatus.setText("⏳ Sedang bertanya ke AI…");
        aiAnswer.setText(input.length() > 200 ? input.substring(0, 200) + "…" : input);
        aiAnswer.setTextColor(C_SUB);
        final int myId = ++requestId;
        final String system = systemPrompt(mode);
        final String user = input;
        final AiRouter router = new AiRouter(this);
        worker.execute(() -> {
            final AiRouter.Result r = router.ask(system, user);
            main.post(() -> {
                if (myId != requestId || aiAnswer == null) return;
                aiAnswer.setTextColor(C_TEXT);
                if (r.ok) {
                    lastAnswer = r.text;
                    aiAnswer.setText(r.text);
                    String s = "✅ Dijawab oleh " + AiRouter.displayName(r.provider);
                    if (!TextUtils.isEmpty(r.notes)) s += "  •  dilewati: " + r.notes;
                    aiStatus.setText(s);
                } else {
                    lastAnswer = "";
                    aiAnswer.setText(r.text);
                    aiStatus.setText("⚠️ Gagal");
                }
            });
        });
    }

    private static String systemPrompt(int mode) {
        String base = "Kamu adalah asisten AI di dalam keyboard HP. Jawaban akan langsung ditempel ke kolom ketik, "
                + "jadi jangan pakai format Markdown (tanpa **, #, atau tabel), jangan pakai kalimat pembuka. ";
        switch (mode) {
            case MODE_PERBAIKI:
                return base + "Tugasmu: perbaiki ejaan, tata bahasa, dan tanda baca teks pengguna tanpa mengubah maksud "
                        + "dan bahasanya. Keluarkan HANYA teks yang sudah diperbaiki.";
            case MODE_TERJEMAH:
                return base + "Tugasmu: terjemahkan teks. Jika teks berbahasa Indonesia, terjemahkan ke bahasa Inggris. "
                        + "Jika bahasa lain, terjemahkan ke bahasa Indonesia. Keluarkan HANYA hasil terjemahan.";
            case MODE_BALAS:
                return base + "Tugasmu: tuliskan balasan yang sopan dan natural untuk pesan yang diberikan pengguna, "
                        + "dalam bahasa yang sama dengan pesan itu. Keluarkan HANYA isi balasan.";
            case MODE_RINGKAS:
                return base + "Tugasmu: ringkas teks pengguna menjadi poin-poin singkat yang jelas, dalam bahasa yang sama.";
            default:
                return base + "Jawab pertanyaan atau permintaan pengguna dengan singkat, jelas, dan akurat, "
                        + "dalam bahasa yang sama dengan pertanyaannya.";
        }
    }

    private void insertAnswer(boolean replaceAll) {
        if (TextUtils.isEmpty(lastAnswer)) {
            toast("Belum ada jawaban.");
            return;
        }
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        ic.beginBatchEdit();
        if (replaceAll) {
            ic.performContextMenuAction(android.R.id.selectAll);
            ic.commitText(lastAnswer, 1);
        } else {
            CharSequence before = ic.getTextBeforeCursor(1, 0);
            String sep = (before != null && before.length() > 0 && !Character.isWhitespace(before.charAt(0))) ? " " : "";
            ic.commitText(sep + lastAnswer, 1);
        }
        ic.endBatchEdit();
    }

    private void copyAnswer() {
        if (TextUtils.isEmpty(lastAnswer)) {
            toast("Belum ada jawaban.");
            return;
        }
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Jawaban AI", lastAnswer));
        if (Build.VERSION.SDK_INT < 33) toast("Jawaban disalin");
    }

    private void showPanelMessage(String msg) {
        aiPanel.setVisibility(View.VISIBLE);
        aiStatus.setText("ℹ️ Info");
        aiAnswer.setTextColor(C_TEXT);
        aiAnswer.setText(msg);
    }

    private String getTypedText() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return "";
        CharSequence sel = ic.getSelectedText(0);
        if (sel != null && sel.length() > 0) return sel.toString();
        ExtractedText et = ic.getExtractedText(new ExtractedTextRequest(), 0);
        if (et != null && et.text != null && et.text.length() > 0) return et.text.toString();
        CharSequence b = ic.getTextBeforeCursor(4000, 0);
        CharSequence a = ic.getTextAfterCursor(4000, 0);
        return (b == null ? "" : b.toString()) + (a == null ? "" : a.toString());
    }

    private String getClipboardText() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null || !cm.hasPrimaryClip()) return "";
        ClipData clip = cm.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) return "";
        CharSequence t = clip.getItemAt(0).coerceToText(this);
        return t == null ? "" : t.toString();
    }

    private void openSettings() {
        android.content.Intent i = new android.content.Intent(this, SettingsActivity.class);
        i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
    }

    private void switchKeyboard() {
        if (Build.VERSION.SDK_INT >= 28) {
            if (!switchToNextInputMethod(false)) showPicker();
        } else {
            showPicker();
        }
    }

    private void showPicker() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showInputMethodPicker();
    }

    // ================================================================ keys

    private void renderKeys() {
        keysContainer.removeAllViews();
        shiftKey = null;
        for (String[] row : currentLayout) {
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_HORIZONTAL);
            boolean isNumberRow = row.length == 10 && row[0].equals("1");
            int h = dp(isNumberRow ? 38 : 46);
            if (row.length == 9 && !row[0].equals("SHIFT") && !row[0].startsWith("SYM")) {
                // baris tengah: beri ruang kosong kiri-kanan agar rapi
                r.addView(new View(this), new LinearLayout.LayoutParams(0, h, 0.5f));
            }
            for (String k : row) r.addView(makeKey(k), keyParams(k, h));
            if (row.length == 9 && !row[0].equals("SHIFT") && !row[0].startsWith("SYM")) {
                r.addView(new View(this), new LinearLayout.LayoutParams(0, h, 0.5f));
            }
            keysContainer.addView(r);
        }
        updateShiftLabels();
    }

    private LinearLayout.LayoutParams keyParams(String k, int h) {
        float w;
        switch (k) {
            case "SPACE": w = 5f; break;
            case "SHIFT": case "DEL": case "SYM": case "SYM2": case "ABC": w = 1.5f; break;
            case "ENTER": w = 1.8f; break;
            default: w = 1f;
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, h, w);
        lp.setMargins(dp(2), dp(3), dp(2), dp(3));
        return lp;
    }

    private TextView makeKey(final String k) {
        final TextView t = new TextView(this);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(C_TEXT);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        t.setIncludeFontPadding(false);
        boolean special = k.length() > 1 && !k.equals("Rp");
        t.setBackground(keyBg(special ? C_KEY_SPECIAL : C_KEY));
        switch (k) {
            case "SHIFT": t.setText("⇧"); shiftKey = t; break;
            case "DEL": t.setText("⌫"); break;
            case "SYM": t.setText("?123"); t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14); break;
            case "SYM2": t.setText("=\\<"); t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14); break;
            case "ABC": t.setText("ABC"); t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14); break;
            case "SPACE": t.setText("AI Keyboard"); t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12); t.setTextColor(C_SUB); break;
            case "ENTER": t.setText("⏎"); t.setBackground(keyBg(C_ACCENT)); t.setTextColor(0xFF0E1020); break;
            default: t.setText(k);
        }
        if (k.equals("Rp")) t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);

        if (k.equals("DEL")) {
            t.setOnTouchListener((v, e) -> {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        v.setPressed(true);
                        haptic(v);
                        deleteOne();
                        repeatDelete = new Runnable() {
                            @Override
                            public void run() {
                                deleteOne();
                                main.postDelayed(this, 60);
                            }
                        };
                        main.postDelayed(repeatDelete, 400);
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        v.setPressed(false);
                        if (repeatDelete != null) main.removeCallbacks(repeatDelete);
                        return true;
                }
                return false;
            });
        } else {
            t.setOnClickListener(v -> {
                haptic(v);
                onKey(k);
            });
            if (k.equals("SPACE")) {
                t.setOnLongClickListener(v -> {
                    showPicker();
                    return true;
                });
            }
            if (k.equals("SHIFT")) {
                t.setOnLongClickListener(v -> {
                    shiftState = SHIFT_LOCK;
                    updateShiftLabels();
                    return true;
                });
            }
        }
        return t;
    }

    private void onKey(String k) {
        InputConnection ic = getCurrentInputConnection();
        switch (k) {
            case "SHIFT":
                shiftState = shiftState == SHIFT_OFF ? SHIFT_ONCE : SHIFT_OFF;
                updateShiftLabels();
                return;
            case "SYM": currentLayout = SYMBOLS1; renderKeys(); return;
            case "SYM2": currentLayout = SYMBOLS2; renderKeys(); return;
            case "ABC": currentLayout = LETTERS; renderKeys(); return;
            case "SPACE":
                if (ic != null) ic.commitText(" ", 1);
                return;
            case "ENTER":
                handleEnter(ic);
                return;
        }
        if (ic == null) return;
        String out = k;
        if (currentLayout == LETTERS && shiftState != SHIFT_OFF) out = k.toUpperCase();
        ic.commitText(out, 1);
        if (shiftState == SHIFT_ONCE && currentLayout == LETTERS) {
            shiftState = SHIFT_OFF;
            updateShiftLabels();
        }
    }

    private void handleEnter(InputConnection ic) {
        if (ic == null) return;
        EditorInfo ei = getCurrentInputEditorInfo();
        int action = ei == null ? EditorInfo.IME_ACTION_NONE : (ei.imeOptions & EditorInfo.IME_MASK_ACTION);
        boolean noEnterAction = ei != null && (ei.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0;
        boolean multiLine = ei != null && (ei.inputType & EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE) != 0;
        if (!noEnterAction && !multiLine && action != EditorInfo.IME_ACTION_NONE
                && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            ic.performEditorAction(action);
        } else {
            ic.commitText("\n", 1);
        }
    }

    private void deleteOne() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        CharSequence sel = ic.getSelectedText(0);
        if (sel != null && sel.length() > 0) {
            ic.commitText("", 1);
            return;
        }
        // hapus satu karakter (termasuk emoji / surrogate pair)
        CharSequence before = ic.getTextBeforeCursor(2, 0);
        int n = 1;
        if (before != null && before.length() == 2 && Character.isSurrogatePair(before.charAt(0), before.charAt(1))) n = 2;
        if (before == null || before.length() == 0) {
            ic.sendKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_DEL));
            ic.sendKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_DEL));
        } else {
            ic.deleteSurroundingText(n, 0);
        }
    }

    private void updateShiftLabels() {
        if (currentLayout != LETTERS) return;
        for (int i = 0; i < keysContainer.getChildCount(); i++) {
            ViewGroup row = (ViewGroup) keysContainer.getChildAt(i);
            for (int j = 0; j < row.getChildCount(); j++) {
                View v = row.getChildAt(j);
                if (!(v instanceof TextView) || v == shiftKey) continue;
                TextView t = (TextView) v;
                CharSequence s = t.getText();
                if (s.length() == 1 && Character.isLetter(s.charAt(0))) {
                    t.setText(shiftState == SHIFT_OFF ? s.toString().toLowerCase() : s.toString().toUpperCase());
                }
            }
        }
        if (shiftKey != null) {
            shiftKey.setText(shiftState == SHIFT_LOCK ? "⇪" : "⇧");
            shiftKey.setTextColor(shiftState == SHIFT_OFF ? C_TEXT : C_ACCENT);
        }
    }

    // ================================================================ helpers UI

    private TextView chip(String label, boolean accent, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(accent ? 0xFF0E1020 : C_TEXT);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(12), dp(6), dp(12), dp(6));
        t.setBackground(rounded(accent ? C_ACCENT : C_KEY, dp(16)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32));
        lp.setMargins(dp(3), dp(4), dp(3), dp(4));
        t.setLayoutParams(lp);
        t.setOnClickListener(v -> {
            haptic(v);
            l.onClick(v);
        });
        return t;
    }

    private TextView action(String label, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        t.setTextColor(C_TEXT);
        t.setGravity(Gravity.CENTER);
        t.setMaxLines(1);
        t.setBackground(keyBg(C_KEY));
        t.setOnClickListener(v -> {
            haptic(v);
            l.onClick(v);
        });
        return t;
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(36), 1f);
        lp.setMargins(dp(2), dp(4), dp(2), dp(0));
        return lp;
    }

    private StateListDrawable keyBg(int color) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, rounded(C_KEY_PRESSED, dp(7)));
        s.addState(new int[]{}, rounded(color, dp(7)));
        return s;
    }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        return g;
    }

    private void haptic(View v) {
        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics()));
    }
}
