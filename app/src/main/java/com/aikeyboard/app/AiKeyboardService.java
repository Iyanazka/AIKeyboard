package com.aikeyboard.app;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Keyboard bergaya Gboard dengan asisten AI tersembunyi.
 * Shortcut AI:
 *  - tombol ⊞ (kiri atas)  : buka panel AI (pilih AI & mode)
 *  - tombol ✦ (kanan atas) : tanya AI tentang teks yang sedang diketik
 *  - tombol papan klip      : riwayat teks yang disalin (ketuk = tempel, AI = tanyakan)
 *  - tombol mic: ketuk = suara jadi teks, tahan = tanya AI pakai suara
 *  - tahan SPASI            : tanya AI tentang teks yang diketik
 */
public class AiKeyboardService extends InputMethodService {

    // ---------------------------------------------------------------- warna (gaya Gboard gelap)
    private static final int C_BG = 0xFF2B2B2B;
    private static final int C_TOOLBAR = 0xFF2B2B2B;
    private static final int C_KEY = 0xFF5A5A5A;
    private static final int C_KEY_PRESSED = 0xFF7E7E7E;
    private static final int C_SPECIAL = 0xFF3D3D3D;
    private static final int C_TEXT = 0xFFFFFFFF;
    private static final int C_HINT = 0xFFD0D0D0;
    private static final int C_SUB = 0xFFAAAAAA;
    private static final int C_BLUE = 0xFF8AB4F8;
    private static final int C_ENTER = 0xFF1A8AE6;
    private static final int C_CHIP = 0xFF3A3A3A;
    private static final int C_PILL = 0xFF424242;

    // ---------------------------------------------------------------- layout
    private static final String[][] LETTERS = {
            {"q", "w", "e", "r", "t", "y", "u", "i", "o", "p"},
            {"a", "s", "d", "f", "g", "h", "j", "k", "l"},
            {"SHIFT", "z", "x", "c", "v", "b", "n", "m", "DEL"},
            {"SYM", "COMMA", "GLOBE", "SPACE", ".", "ENTER"}};
    private static final String[][] LETTER_HINTS = {
            {"1", "2", "3", "4", "5", "6", "7", "8", "9", "0"},
            {"", "", "", "", "", "", "", "", ""},
            {"", "", "", "", "", "", "", "", ""},
            {"", "", "", "", "", ""}};
    private static final String[][] SYMBOLS1 = {
            {"1", "2", "3", "4", "5", "6", "7", "8", "9", "0"},
            {"@", "#", "Rp", "_", "&", "-", "+", "(", ")", "/"},
            {"SYM2", "*", "\"", "'", ":", ";", "!", "?", "DEL"},
            {"ABC", "COMMA", "GLOBE", "SPACE", ".", "ENTER"}};
    private static final String[][] SYMBOLS2 = {
            {"~", "`", "|", "•", "√", "π", "÷", "×", "²", "³"},
            {"£", "€", "$", "¢", "^", "°", "=", "{", "}", "\\"},
            {"SYM", "%", "©", "®", "™", "✓", "[", "]", "DEL"},
            {"ABC", "COMMA", "GLOBE", "SPACE", ".", "ENTER"}};
    private static final String EMOJIS =
            "😀 😁 😂 🤣 😊 😍 🥰 😘 😎 🤩 🥳 😇 🙂 😉 😋 😜 🤪 🤔 🤗 🤭 😐 😑 😶 🙄 😏 😬 😴 😪 😮 😲 "
                    + "🥺 😢 😭 😤 😡 🤬 😱 😨 😰 😓 🤯 😳 🥵 🥶 🤒 🤕 🤢 🤮 🤧 😷 🙏 👍 👎 👌 ✌️ 🤞 🤟 🤙 👏 🙌 "
                    + "💪 👋 🤝 ✍️ 👀 🧠 ❤️ 🧡 💛 💚 💙 💜 🖤 🤍 💔 💯 🔥 ✨ ⭐ 🌟 🎉 🎊 🎁 🎂 🏆 🥇 📚 📖 ✏️ 📝 "
                    + "📌 📎 📅 ⏰ 💡 ✅ ❌ ⚠️ ❓ ❗ 🙈 🙉 🙊 🐱 🐶 🌸 🌹 🌈 ☀️ 🌙 ☕ 🍔 🍕 🍜 🍩 🍉 ⚽ 🎮 🎵 🎧";

    private static final int SHIFT_OFF = 0, SHIFT_ONCE = 1, SHIFT_LOCK = 2;

    // ---------------------------------------------------------------- mode AI
    private static final String[] MODE_IDS = {"tugas", "mtk", "perbaiki", "terjemah", "ringkas", "balas"};
    private static final String[] MODE_LABELS = {"Tugas", "Matematika", "Perbaiki", "Terjemah", "Ringkas", "Balas"};
    private static final String[] CHOICE_IDS = {"auto", "groq", "gemini", "openai", "claude", "device"};

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;

    private FrameLayout frame;          // akar tampilan (transparan saat mode melayang)
    private LinearLayout root;          // kartu keyboard
    private LinearLayout sideLeft, sideRight, modePanel;
    private View dragHandle;
    private String kbMode = "normal";   // normal / left / right / float
    private int navInset = 0;
    private final int[] tmpLoc = new int[2];
    private FrameLayout body;
    private LinearLayout keysContainer;
    private LinearLayout aiPanel;
    private LinearLayout choiceRow, modeRow, modelRow;
    private View modelScroll;
    private String lastSource = "typed";       // typed / selection / clip / voice
    private final StringBuilder recent = new StringBuilder(); // karakter terakhir yang diketik (tanpa IPC)
    private long lastOwnEdit = 0;
    private TextView aiStatus, aiAnswer;
    private ScrollView answerScroll;
    private TextView stopBtn;
    private IconView shiftIcon;
    private KeyboardView kbView;
    private View toolbarIcons;
    private LinearLayout suggestBar;
    private final TextView[] suggestViews = new TextView[3];
    private final ExecutorService suggestWorker = Executors.newSingleThreadExecutor();
    private final StringBuilder word = new StringBuilder();   // kata yang sedang diketik
    private volatile int suggestSeq = 0;
    private Dictionary.Result lastResult;
    private String undoOriginal = null, undoCorrected = null, undoSep = null;   // untuk membatalkan autocorrect
    private boolean suggestAllowed = true;
    private boolean autocorrectAllowed = true;
    private boolean toolsMode = false;
    private View backToSuggest;          // true = bar atas menampilkan ikon alat, bukan saran
    private LinearLayout clipPanel, clipList;
    private IconView micIcon;
    private TextView voiceText;
    private SpeechRecognizer recognizer;
    private boolean listening = false, voiceAsk = false;
    private ClipboardManager.OnPrimaryClipChangedListener clipListener;

    private String[][] layout = LETTERS;
    private boolean emojiMode = false;
    private int shiftState = SHIFT_OFF;
    private String lastAnswer = "";
    private String lastInput = "";
    private int requestId = 0;
    private AiRouter currentRouter;
    private boolean busy = false;
    private Runnable repeatDelete;

    // ================================================================ lifecycle

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences(AiRouter.PREFS, MODE_PRIVATE);
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            clipListener = this::captureClip;
            cm.addPrimaryClipChangedListener(clipListener);
        }
    }

    @Override
    public View onCreateInputView() {
        frame = new FrameLayout(this);

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(C_BG);

        // pegangan untuk menggeser keyboard melayang
        dragHandle = buildDragHandle();
        root.addView(dragHandle);
        FrameLayout top = new FrameLayout(this);
        toolbarIcons = buildToolbar();
        backToSuggest = toolbarIcon(IconView.GRID, true);
        backToSuggest.setOnClickListener(v -> {
            haptic(v);
            toolsMode = false;
            refreshTopBar();
        });
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(dp(40), dp(40));
        bl.rightMargin = dp(4);
        ((LinearLayout) toolbarIcons).addView(backToSuggest, 0, bl);
        top.addView(toolbarIcons);
        suggestBar = buildSuggestBar();
        suggestBar.setVisibility(View.GONE);
        top.addView(suggestBar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));
        root.addView(top);

        LinearLayout bodyRow = new LinearLayout(this);
        bodyRow.setOrientation(LinearLayout.HORIZONTAL);
        sideLeft = buildSideColumn();
        sideRight = buildSideColumn();

        body = new FrameLayout(this);
        keysContainer = new LinearLayout(this);
        keysContainer.setOrientation(LinearLayout.VERTICAL);
        keysContainer.setPadding(dp(3), dp(2), dp(3), dp(2));
        body.addView(keysContainer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        aiPanel = buildAiPanel();
        aiPanel.setVisibility(View.GONE);
        body.addView(aiPanel, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        clipPanel = buildClipPanel();
        clipPanel.setVisibility(View.GONE);
        body.addView(clipPanel, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        modePanel = buildModePanel();
        modePanel.setVisibility(View.GONE);
        body.addView(modePanel, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        bodyRow.addView(sideLeft, new LinearLayout.LayoutParams(dp(52), ViewGroup.LayoutParams.MATCH_PARENT));
        bodyRow.addView(body, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bodyRow.addView(sideRight, new LinearLayout.LayoutParams(dp(52), ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(bodyRow);

        frame.addView(root, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        // naikkan keyboard di atas garis navigasi / gesture bar
        frame.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                navInset = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
            } else {
                navInset = insets.getSystemWindowInsetBottom();
            }
            applyMode();
            return insets;
        });

        kbMode = prefs.getString("kb_mode", "normal");
        renderKeys();
        applyMode();
        refreshSegment(false);
        return frame;
    }

    @Override
    public boolean onEvaluateFullscreenMode() {
        return false;   // jangan pakai layar penuh saat HP miring
    }

    // ================================================================ mode keyboard

    private int screenW() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        return dm.widthPixels;
    }

    private int screenH() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        return dm.heightPixels;
    }

    /** Terapkan mode: normal / satu tangan kiri / kanan / melayang. */
    private void applyMode() {
        if (frame == null) return;
        int extra = dp(prefs.getInt("bottom_gap", 14));
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) root.getLayoutParams();
        boolean floating = "float".equals(kbMode);
        sideLeft.setVisibility("right".equals(kbMode) ? View.VISIBLE : View.GONE);
        sideRight.setVisibility("left".equals(kbMode) ? View.VISIBLE : View.GONE);
        dragHandle.setVisibility(floating ? View.VISIBLE : View.GONE);

        if (floating) {
            if (getWindow() != null && getWindow().getWindow() != null) {
                getWindow().getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            }
            frame.setBackgroundColor(Color.TRANSPARENT);
            frame.setPadding(0, 0, 0, 0);
            frame.setMinimumHeight((int) (screenH() * 0.72f));
            int w = (int) (screenW() * prefs.getFloat("float_w", 0.86f));
            lp.width = w;
            lp.gravity = Gravity.TOP | Gravity.START;
            int x = prefs.getInt("float_x", (screenW() - w) / 2);
            int y = prefs.getInt("float_y", -1);
            int maxY = (int) (screenH() * 0.72f) - dp(330);
            if (y < 0 || y > maxY) y = Math.max(0, maxY);
            lp.leftMargin = Math.max(0, Math.min(x, screenW() - w));
            lp.topMargin = y;
            GradientDrawable g = new GradientDrawable();
            g.setColor(C_BG);
            g.setCornerRadius(dp(18));
            root.setBackground(g);
            root.setElevation(dp(8));
            root.setClipToOutline(true);
            root.setPadding(0, 0, 0, dp(8));
        } else {
            frame.setBackgroundColor(C_BG);
            frame.setMinimumHeight(0);
            frame.setPadding(0, 0, 0, navInset + extra);
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.gravity = Gravity.BOTTOM;
            lp.leftMargin = 0;
            lp.topMargin = 0;
            root.setBackgroundColor(C_BG);
            root.setElevation(0);
            root.setPadding(0, 0, 0, 0);
        }
        root.setLayoutParams(lp);
    }

    private void setMode(String mode) {
        kbMode = mode;
        prefs.edit().putString("kb_mode", mode).apply();
        applyMode();
        showKeys();
    }

    @Override
    public void onComputeInsets(Insets outInsets) {
        super.onComputeInsets(outInsets);
        if (!"float".equals(kbMode) || frame == null || root == null) return;
        // aplikasi di belakang tetap memakai seluruh layar; hanya kartu keyboard yang bisa disentuh
        View decor = getWindow() != null && getWindow().getWindow() != null
                ? getWindow().getWindow().getDecorView() : null;
        int h = decor != null ? decor.getHeight() : screenH();
        outInsets.contentTopInsets = h;
        outInsets.visibleTopInsets = h;
        root.getLocationInWindow(tmpLoc);
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION;
        outInsets.touchableRegion.set(new Rect(tmpLoc[0], tmpLoc[1],
                tmpLoc[0] + root.getWidth(), tmpLoc[1] + root.getHeight()));
    }

    private View buildDragHandle() {
        FrameLayout h = new FrameLayout(this);
        View pill = new View(this);
        pill.setBackground(rounded(0xFF8A8A8A, dp(3)));
        h.addView(pill, new FrameLayout.LayoutParams(dp(44), dp(5), Gravity.CENTER));
        h.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(22)));
        final float[] start = new float[4];
        h.setOnTouchListener((v, e) -> {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) root.getLayoutParams();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    start[0] = e.getRawX();
                    start[1] = e.getRawY();
                    start[2] = lp.leftMargin;
                    start[3] = lp.topMargin;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    int nx = (int) (start[2] + e.getRawX() - start[0]);
                    int ny = (int) (start[3] + e.getRawY() - start[1]);
                    nx = Math.max(0, Math.min(nx, frame.getWidth() - root.getWidth()));
                    ny = Math.max(0, Math.min(ny, frame.getHeight() - root.getHeight()));
                    lp.leftMargin = nx;
                    lp.topMargin = ny;
                    root.setLayoutParams(lp);
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    prefs.edit().putInt("float_x", lp.leftMargin).putInt("float_y", lp.topMargin).apply();
                    return true;
            }
            return false;
        });
        return h;
    }

    /** Kolom samping untuk mode satu tangan: pindah sisi & kembali ke ukuran penuh. */
    private LinearLayout buildSideColumn() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER);
        c.setVisibility(View.GONE);
        IconView full = new IconView(this, IconView.FULL, C_TEXT);
        full.setSizeFrac(0.5f);
        full.setBackground(keyBg(C_SPECIAL));
        full.setOnClickListener(v -> {
            haptic(v);
            setMode("normal");
        });
        LinearLayout.LayoutParams a = new LinearLayout.LayoutParams(dp(44), dp(56));
        a.setMargins(dp(4), dp(6), dp(4), dp(6));
        c.addView(full, a);
        IconView swap = new IconView(this, IconView.ONEHAND, C_TEXT);
        swap.setSizeFrac(0.5f);
        swap.setBackground(keyBg(C_SPECIAL));
        swap.setOnClickListener(v -> {
            haptic(v);
            setMode("left".equals(kbMode) ? "right" : "left");
        });
        LinearLayout.LayoutParams b = new LinearLayout.LayoutParams(dp(44), dp(56));
        b.setMargins(dp(4), dp(6), dp(4), dp(6));
        c.addView(swap, b);
        return c;
    }

    /** Panel pilihan mode & ukuran keyboard. */
    private LinearLayout buildModePanel() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setBackgroundColor(C_BG);
        p.setPadding(dp(8), dp(6), dp(8), dp(6));

        TextView t1 = new TextView(this);
        t1.setText("Mode keyboard");
        t1.setTextColor(C_TEXT);
        t1.setTypeface(Typeface.DEFAULT_BOLD);
        t1.setPadding(dp(4), dp(2), 0, dp(4));
        p.addView(t1);
        LinearLayout r1 = new LinearLayout(this);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        r1.addView(modeButton(IconView.FULL, "Normal", "normal"), weight(1f, 64));
        r1.addView(modeButton(IconView.ONEHAND, "1 tangan kiri", "left"), weight(1f, 64));
        r1.addView(modeButton(IconView.ONEHAND, "1 tangan kanan", "right"), weight(1f, 64));
        r1.addView(modeButton(IconView.FLOAT, "Melayang", "float"), weight(1f, 64));
        p.addView(r1);

        TextView t2 = new TextView(this);
        t2.setText("Ukuran tombol");
        t2.setTextColor(C_TEXT);
        t2.setTypeface(Typeface.DEFAULT_BOLD);
        t2.setPadding(dp(4), dp(10), 0, dp(4));
        p.addView(t2);
        LinearLayout r2 = new LinearLayout(this);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        String[][] sizes = {{"Kecil", "44"}, {"Sedang", "49"}, {"Besar", "55"}};
        for (String[] sz : sizes) {
            r2.addView(action(sz[0], v -> {
                prefs.edit().putInt("key_h", Integer.parseInt(sz[1])).apply();
                renderKeys();
                showKeys();
            }), weight(1f, 44));
        }
        p.addView(r2);

        LinearLayout r4 = new LinearLayout(this);
        r4.setOrientation(LinearLayout.HORIZONTAL);
        final TextView acBtn = action("", null);
        final TextView sgBtn = action("", null);
        final TextView lgBtn = action("", null);
        Runnable refresh = () -> {
            acBtn.setText((prefs.getBoolean("autocorrect_on", true) ? "☑" : "☐") + " Koreksi otomatis");
            sgBtn.setText((prefs.getBoolean("suggest_on", true) ? "☑" : "☐") + " Saran kata");
            lgBtn.setText("🌐 " + Dictionary.langName(lang()));
        };
        acBtn.setOnClickListener(v -> {
            haptic(v);
            prefs.edit().putBoolean("autocorrect_on", !prefs.getBoolean("autocorrect_on", true)).apply();
            refresh.run();
        });
        sgBtn.setOnClickListener(v -> {
            haptic(v);
            prefs.edit().putBoolean("suggest_on", !prefs.getBoolean("suggest_on", true)).apply();
            refresh.run();
        });
        lgBtn.setOnClickListener(v -> {
            haptic(v);
            // ganti ke bahasa berikutnya
            String cur = lang();
            int idx = 0;
            for (int i = 0; i < Dictionary.LANGS.length; i++) if (Dictionary.LANGS[i][0].equals(cur)) idx = i;
            String next = Dictionary.LANGS[(idx + 1) % Dictionary.LANGS.length][0];
            prefs.edit().putString("dict_lang", next).apply();
            refresh.run();
            preloadDictionary();
            if (kbView != null) kbView.setSpaceLabels(Dictionary.langName(next), "CNLI");
        });
        refresh.run();
        r4.addView(acBtn, weight(1.2f, 44));
        r4.addView(sgBtn, weight(1f, 44));
        r4.addView(lgBtn, weight(1.2f, 44));
        p.addView(r4);

        LinearLayout r3 = new LinearLayout(this);
        r3.setOrientation(LinearLayout.HORIZONTAL);
        r3.addView(action("Panel AI", v -> showAiPanel()), weight(1f, 44));
        r3.addView(action("Pengaturan", v -> openSettings()), weight(1f, 44));
        r3.addView(action("Kembali ke keyboard", v -> showKeys()), weight(1.4f, 44));
        p.addView(r3);
        // dibungkus ScrollView supaya semua pilihan tetap terlihat
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(C_BG);
        ScrollView sv = new ScrollView(this);
        sv.addView(p);
        wrap.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return wrap;
    }

    private View modeButton(int icon, String label, String mode) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setGravity(Gravity.CENTER);
        b.setBackground(keyBg(C_SPECIAL));
        IconView iv = new IconView(this, icon, C_TEXT);
        iv.setSizeFrac(0.7f);
        if ("left".equals(mode)) iv.setScaleX(1f);
        if ("right".equals(mode)) iv.setScaleX(-1f);
        b.addView(iv, new LinearLayout.LayoutParams(dp(30), dp(28)));
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(C_TEXT);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        t.setGravity(Gravity.CENTER);
        b.addView(t);
        b.setOnClickListener(v -> {
            haptic(v);
            setMode(mode);
        });
        return b;
    }

    private LinearLayout.LayoutParams weight(float w, int hDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(hDp), w);
        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        return lp;
    }

    private int keyH() {
        return dp(prefs.getInt("key_h", 49));
    }

    @Override
    public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        int cls = info.inputType & EditorInfo.TYPE_MASK_CLASS;
        emojiMode = false;
        layout = (cls == EditorInfo.TYPE_CLASS_NUMBER || cls == EditorInfo.TYPE_CLASS_PHONE) ? SYMBOLS1 : LETTERS;
        shiftState = SHIFT_OFF;
        recent.setLength(0);
        lastOwnEdit = 0;
        int var = info.inputType & EditorInfo.TYPE_MASK_VARIATION;
        boolean password = cls == EditorInfo.TYPE_CLASS_TEXT && (var == EditorInfo.TYPE_TEXT_VARIATION_PASSWORD
                || var == EditorInfo.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || var == EditorInfo.TYPE_TEXT_VARIATION_WEB_PASSWORD);
        boolean noSug = (info.inputType & EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0;
        boolean special = cls == EditorInfo.TYPE_CLASS_TEXT && (var == EditorInfo.TYPE_TEXT_VARIATION_URI
                || var == EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS || var == EditorInfo.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS);
        suggestAllowed = cls == EditorInfo.TYPE_CLASS_TEXT && !password && !special;
        autocorrectAllowed = suggestAllowed && !noSug;
        toolsMode = false;
        word.setLength(0);
        undoOriginal = null;
        lastResult = null;
        preloadDictionary();
        updateSuggestions();
        if (keysContainer != null) {
            showKeys();
            renderKeys();
            autoCaps();
        }
        if (frame != null) {
            frame.requestApplyInsets();
            applyMode();
        }
        captureClip();
    }

    @Override
    public void onFinishInputView(boolean finishingInput) {
        super.onFinishInputView(finishingInput);
        if (listening) stopVoice();
    }

    @Override
    public void onDestroy() {
        if (currentRouter != null) currentRouter.cancel();
        if (recognizer != null) recognizer.destroy();
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null && clipListener != null) cm.removePrimaryClipChangedListener(clipListener);
        worker.shutdownNow();
        super.onDestroy();
    }

    // ================================================================ toolbar

    // ================================================================ saran kata & koreksi otomatis

    private LinearLayout buildSuggestBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(C_TOOLBAR);
        bar.setPadding(dp(6), 0, dp(6), 0);
        // tombol kecil di kiri: tampilkan alat (mode, papan klip, suara)
        IconView tools = toolbarIcon(IconView.GRID, true);
        tools.setOnClickListener(v -> {
            haptic(v);
            toolsMode = true;
            refreshTopBar();
        });
        tools.setOnLongClickListener(v -> {     // shortcut tersembunyi: tahan = panel AI
            haptic(v);
            showAiPanel();
            return true;
        });
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(dp(40), dp(40));
        tl.rightMargin = dp(4);
        bar.addView(tools, tl);
        int[] order = {1, 0, 2};   // kiri, tengah, kanan  (indeks saran)
        for (int i = 0; i < 3; i++) {
            if (i > 0) {
                View div = new View(this);
                div.setBackgroundColor(0xFF555555);
                bar.addView(div, new LinearLayout.LayoutParams(dp(1), dp(26)));
            }
            final int slot = order[i];
            TextView t = new TextView(this);
            t.setGravity(Gravity.CENTER);
            t.setTextColor(C_TEXT);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setBackground(keyBg(0x00000000, dp(8)));
            t.setOnClickListener(v -> {
                haptic(v);
                pickSuggestion(slot);
            });
            suggestViews[slot] = t;
            bar.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }
        return bar;
    }

    private boolean suggestOn() {
        return suggestAllowed && prefs.getBoolean("suggest_on", true) && layout == LETTERS && !emojiMode;
    }

    private boolean autocorrectOn() {
        return autocorrectAllowed && prefs.getBoolean("autocorrect_on", true);
    }

    private String lang() {
        return prefs.getString("dict_lang", "id");
    }

    /** Hitung saran untuk kata saat ini di thread terpisah (tidak menghambat ketikan). */
    private void updateSuggestions() {
        if (suggestBar == null) return;
        if (!suggestOn()) {
            lastResult = null;
            refreshTopBar();
            return;
        }
        final String w = word.toString();
        final int seq = ++suggestSeq;
        final String lang = lang();
        final boolean cap = shiftState != SHIFT_OFF;
        Dictionary ready = Dictionary.peek(lang);
        if (w.isEmpty() && ready != null) {
            // belum mengetik: tampilkan kata yang paling sering dipakai (seperti Gboard)
            lastResult = ready.defaults(cap);
            renderSuggestions(lastResult);
            return;
        }
        suggestWorker.execute(() -> {
            if (seq != suggestSeq) return;
            Dictionary d = Dictionary.get(getApplicationContext(), lang);
            final Dictionary.Result r = w.isEmpty() ? d.defaults(cap) : d.suggest(w);
            main.post(() -> {
                if (seq != suggestSeq || !w.contentEquals(word)) return;
                lastResult = r;
                renderSuggestions(r);
            });
        });
    }

    private void renderSuggestions(Dictionary.Result r) {
        for (int i = 0; i < 3; i++) {
            String txt = i < r.suggestions.size() ? r.suggestions.get(i) : "";
            suggestViews[i].setText(txt);
            boolean bold = i == 0 && r.autocorrect != null && autocorrectOn();
            suggestViews[i].setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            suggestViews[i].setTextColor(bold ? 0xFFFFFFFF : 0xFFDDDDDD);
        }
        refreshTopBar();
    }

    /** Bar atas: saran kata (bawaan) atau ikon alat. */
    private void refreshTopBar() {
        if (suggestBar == null || toolbarIcons == null) return;
        boolean showSug = suggestOn() && !toolsMode && !listening;
        suggestBar.setVisibility(showSug ? View.VISIBLE : View.GONE);
        toolbarIcons.setVisibility(showSug ? View.INVISIBLE : View.VISIBLE);
        if (backToSuggest != null) backToSuggest.setVisibility(suggestOn() && !listening ? View.VISIBLE : View.GONE);
    }

    private void showSuggestBar(boolean show) {
        refreshTopBar();
    }

    /** Ketuk saran: ganti kata yang sedang diketik. */
    private void pickSuggestion(int slot) {
        Dictionary.Result r = lastResult;
        if (r == null || slot >= r.suggestions.size()) return;
        String pick = r.suggestions.get(slot);
        if (pick.isEmpty()) return;
        boolean original = pick.startsWith("\"") && pick.endsWith("\"") && pick.length() >= 2;
        if (original) {
            pick = pick.substring(1, pick.length() - 1);
            Dictionary d = Dictionary.peek(lang());
            if (d != null) d.learn(pick);
        }
        replaceWord(word.length(), pick + " ");
        resetWord();
        autoCapsLocal();
    }

    private void replaceWord(int oldLen, String text) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        ic.beginBatchEdit();
        if (oldLen > 0) ic.deleteSurroundingText(oldLen, 0);
        ic.commitText(text, 1);
        ic.endBatchEdit();
        lastOwnEdit = System.currentTimeMillis();
        trimRecent(oldLen);
        recent.append(text);
    }

    private void resetWord() {
        word.setLength(0);
        suggestSeq++;
        lastResult = null;
        updateSuggestions();
    }

    /** Dipanggil sebelum mengetik pemisah (spasi, titik, koma, enter): koreksi kata kalau perlu. */
    private void finishWord(String sep) {
        undoOriginal = null;
        if (word.length() == 0) return;
        String w = word.toString();
        if (autocorrectOn() && layout == LETTERS) {
            Dictionary.Result r = lastResult;
            if (r == null || !w.equals(r.typed)) {
                Dictionary d = Dictionary.peek(lang());
                if (d != null && w.length() <= 30) r = d.suggest(w);   // hitung cepat kalau belum siap
            }
            if (r != null && r.autocorrect != null && !r.autocorrect.equals(w)) {
                replaceWord(w.length(), r.autocorrect);
                undoOriginal = w;
                undoCorrected = r.autocorrect;
                undoSep = sep;
            }
        }
        resetWord();
    }

    /** Tombol hapus tepat setelah koreksi otomatis: kembalikan kata asli. */
    private boolean undoAutocorrect() {
        if (undoOriginal == null) return false;
        String orig = undoOriginal, corr = undoCorrected, sep = undoSep;
        undoOriginal = null;
        int n = recent.length();
        String expect = corr + sep;
        if (n < expect.length() || !recent.substring(n - expect.length()).equals(expect)) return false;
        replaceWord(expect.length(), orig);
        Dictionary d = Dictionary.peek(lang());
        if (d != null) d.learn(orig);
        word.setLength(0);
        word.append(orig);
        updateSuggestions();
        return true;
    }

    private void preloadDictionary() {
        if (!prefs.getBoolean("suggest_on", true) && !prefs.getBoolean("autocorrect_on", true)) return;
        final String lang = lang();
        suggestWorker.execute(() -> Dictionary.get(getApplicationContext(), lang));
    }

    private View buildToolbar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(C_TOOLBAR);
        bar.setPadding(dp(10), dp(6), dp(10), dp(6));
        bar.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));

        voiceText = new TextView(this);
        voiceText.setTextColor(C_BLUE);
        voiceText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        voiceText.setSingleLine(true);
        voiceText.setEllipsize(TextUtils.TruncateAt.START);
        voiceText.setGravity(Gravity.CENTER);
        voiceText.setPadding(dp(6), 0, dp(6), 0);
        bar.addView(voiceText, new LinearLayout.LayoutParams(0, dp(42), 1f));

        IconView layoutBtn = toolbarIcon(IconView.ONEHAND, true);
        layoutBtn.setOnClickListener(v -> {
            haptic(v);
            if (modePanel.getVisibility() == View.VISIBLE) showKeys();
            else showPanel(modePanel);
        });
        layoutBtn.setOnLongClickListener(v -> {      // shortcut tersembunyi: tahan = panel AI
            haptic(v);
            showAiPanel();
            return true;
        });
        LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(dp(42), dp(42));
        lb.rightMargin = dp(8);
        bar.addView(layoutBtn, lb);

        IconView clip = toolbarIcon(IconView.CLIP, true);
        clip.setOnClickListener(v -> {
            haptic(v);
            toggleClipPanel();
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(42), dp(42));
        clp.rightMargin = dp(8);
        bar.addView(clip, clp);

        // tombol "Suara" berbentuk pil: ketuk = dikte, tahan = tanya AI
        LinearLayout voice = new LinearLayout(this);
        voice.setOrientation(LinearLayout.HORIZONTAL);
        voice.setGravity(Gravity.CENTER);
        voice.setPadding(dp(10), 0, dp(14), 0);
        StateListDrawable vb = new StateListDrawable();
        GradientDrawable vbn = new GradientDrawable();
        vbn.setColor(C_PILL);
        vbn.setCornerRadius(dp(22));
        vbn.setStroke(dp(1), 0xFF5C5C5C);
        GradientDrawable vbp = new GradientDrawable();
        vbp.setColor(0xFF5A5A5A);
        vbp.setCornerRadius(dp(22));
        vb.addState(new int[]{android.R.attr.state_pressed}, vbp);
        vb.addState(new int[]{}, vbn);
        voice.setBackground(vb);
        micIcon = new IconView(this, IconView.MIC, 0xFFE3E3E3);
        micIcon.setSizeFrac(0.6f);
        voice.addView(micIcon, new LinearLayout.LayoutParams(dp(28), dp(28)));
        TextView vt = new TextView(this);
        vt.setText("Suara");
        vt.setTextColor(C_TEXT);
        vt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        vt.setPadding(dp(4), 0, 0, 0);
        voice.addView(vt);
        voice.setOnClickListener(v -> {
            haptic(v);
            startVoice(false);
        });
        voice.setOnLongClickListener(v -> {
            haptic(v);
            startVoice(true);
            return true;
        });
        bar.addView(voice, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42)));
        return bar;
    }

    /** Tombol Ketik/AI sudah dihapus; dibiarkan kosong supaya pemanggil lama tetap aman. */
    private void refreshSegment(boolean aiOn) {
    }

    private IconView toolbarIcon(int icon, boolean circle) {
        IconView iv = new IconView(this, icon, 0xFFE3E3E3);
        iv.setSizeFrac(0.46f);
        StateListDrawable s = new StateListDrawable();
        GradientDrawable pressed = new GradientDrawable();
        pressed.setShape(GradientDrawable.OVAL);
        pressed.setColor(0xFF4A4A4A);
        GradientDrawable normal = new GradientDrawable();
        normal.setShape(GradientDrawable.OVAL);
        normal.setColor(circle ? 0xFF3A3A3A : 0x00000000);
        s.addState(new int[]{android.R.attr.state_pressed}, pressed);
        s.addState(new int[]{}, normal);
        iv.setBackground(s);
        iv.setClickable(true);
        return iv;
    }

    // ================================================================ panel AI

    private LinearLayout buildAiPanel() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setBackgroundColor(C_BG);
        p.setPadding(dp(6), dp(4), dp(6), dp(4));

        choiceRow = chipRow(p);
        for (int i = 0; i < CHOICE_IDS.length; i++) {
            final String id = CHOICE_IDS[i];
            choiceRow.addView(chip(AiRouter.displayName(id), v -> {
                prefs.edit().putString("choice", id).apply();
                refreshChips();
                if ("device".equals(id)) preloadLocal();
                else if (!"auto".equals(id)) checkAvailability(false);
            }));
        }
        modeRow = chipRow(p);
        for (int i = 0; i < MODE_IDS.length; i++) {
            final String id = MODE_IDS[i];
            modeRow.addView(chip(MODE_LABELS[i], v -> {
                prefs.edit().putString("mode", id).apply();
                refreshChips();
            }));
        }
        modelRow = chipRow(p);
        modelScroll = (View) modelRow.getParent();
        refreshChips();

        aiStatus = new TextView(this);
        aiStatus.setTextColor(C_SUB);
        aiStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        aiStatus.setSingleLine(true);
        aiStatus.setEllipsize(TextUtils.TruncateAt.END);
        aiStatus.setPadding(dp(4), dp(2), dp(4), dp(2));
        p.addView(aiStatus);

        answerScroll = new ScrollView(this);
        aiAnswer = new TextView(this);
        aiAnswer.setTextColor(C_TEXT);
        aiAnswer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        aiAnswer.setLineSpacing(0, 1.1f);
        aiAnswer.setPadding(dp(10), dp(8), dp(10), dp(8));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFF1C1C1C);
        g.setCornerRadius(dp(12));
        answerScroll.setBackground(g);
        answerScroll.addView(aiAnswer);
        p.addView(answerScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.addView(action("Tanya ketikan", v -> askFromTyped()), weight(1.3f));
        actions.addView(action("Tanya suara", v -> startVoice(true)), weight(1.2f));
        actions.addView(action("Sisipkan", v -> insertAnswer(false)), weight(1f));
        actions.addView(action("Ganti", v -> insertAnswer(true)), weight(0.8f));
        actions.addView(action("Salin", v -> copyAnswer()), weight(0.8f));
        stopBtn = action("Stop", v -> stopOrRetry());
        actions.addView(stopBtn, weight(0.8f));
        IconView kb = new IconView(this, IconView.KEYBOARD, C_TEXT);
        kb.setSizeFrac(0.55f);
        kb.setBackground(keyBg(C_SPECIAL));
        kb.setOnClickListener(v -> {
            haptic(v);
            showKeys();
        });
        actions.addView(kb, weight(0.8f));
        p.addView(actions);

        aiStatus.setText("Pilih AI, mode, dan model. Tahan spasi untuk bertanya.");
        return p;
    }

    private LinearLayout chipRow(LinearLayout parent) {
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        hs.addView(row);
        parent.addView(hs);
        return row;
    }

    private void refreshChips() {
        if (choiceRow == null) return;
        String choice = AiRouter.choice(prefs);
        for (int i = 0; i < choiceRow.getChildCount(); i++) {
            String id = CHOICE_IDS[i];
            TextView t = (TextView) choiceRow.getChildAt(i);
            String mark = "";
            if (!"auto".equals(id)) {
                String a = AiRouter.availText(this, prefs, id);
                if (a.equals("tersedia") || a.equals("siap")) mark = " ✓";
                else if (!a.equals("belum dicek")) mark = " ✕";
            }
            t.setText(AiRouter.displayName(id) + mark);
            styleChip(t, id.equals(choice));
        }
        String mode = prefs.getString("mode", "tugas");
        for (int i = 0; i < modeRow.getChildCount(); i++) styleChip((TextView) modeRow.getChildAt(i), MODE_IDS[i].equals(mode));

        // daftar model untuk AI yang dipilih
        modelRow.removeAllViews();
        boolean cloud = false;
        for (String c : AiRouter.CLOUD_IDS) if (c.equals(choice)) cloud = true;
        java.util.List<String> models = cloud ? AiRouter.cachedModels(prefs, choice) : new ArrayList<>();
        if (models.isEmpty()) {
            modelScroll.setVisibility(View.GONE);
            return;
        }
        modelScroll.setVisibility(View.VISIBLE);
        final AiRouter r = new AiRouter(this);
        String cur = r.currentModel(choice);
        for (final String m : models) {
            TextView t = chip(m, v -> {
                r.setModel(choice, m);
                refreshChips();
            });
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            styleChip(t, m.equals(cur));
            modelRow.addView(t);
        }
    }

    private void styleChip(TextView t, boolean on) {
        t.setBackground(rounded(on ? C_BLUE : C_CHIP, dp(16)));
        t.setTextColor(on ? 0xFF0B1B33 : C_TEXT);
    }

    private void toggleAiPanel() {
        if (aiPanel.getVisibility() == View.VISIBLE) showKeys();
        else showAiPanel();
    }

    private void showAiPanel() {
        showPanel(aiPanel);
        refreshChips();
        if ("device".equals(AiRouter.choice(prefs))) preloadLocal();
        checkAvailability(false);
    }

    private boolean checking = false;

    /** Cek AI mana yang tersedia + daftar modelnya (hasil disimpan 10 menit). */
    private void checkAvailability(boolean force) {
        if (checking) return;
        checking = true;
        final AiRouter r = new AiRouter(this);
        new Thread(() -> {
            try {
                r.checkAll(force);
            } finally {
                main.post(() -> {
                    checking = false;
                    refreshChips();
                });
            }
        }).start();
    }

    private void showPanel(View panel) {
        int h = keysContainer.getHeight();
        if (h <= 0) h = 4 * (keyH() + dp(10)) + dp(4);
        for (View p : new View[]{aiPanel, clipPanel, modePanel}) {
            ViewGroup.LayoutParams lp = p.getLayoutParams();
            lp.height = h;
            p.setLayoutParams(lp);
            p.setVisibility(p == panel ? View.VISIBLE : View.GONE);
        }
        keysContainer.setVisibility(View.INVISIBLE);
        refreshSegment(panel == aiPanel);
    }

    private void showKeys() {
        if (aiPanel == null) return;
        aiPanel.setVisibility(View.GONE);
        clipPanel.setVisibility(View.GONE);
        modePanel.setVisibility(View.GONE);
        keysContainer.setVisibility(View.VISIBLE);
        refreshSegment(false);
    }

    private void toggleClipPanel() {
        if (clipPanel.getVisibility() == View.VISIBLE) {
            showKeys();
        } else {
            captureClip();
            renderClipList();
            showPanel(clipPanel);
        }
    }

    // ================================================================ papan klip

    private static final int CLIP_MAX = 30;

    private List<String> loadClips() {
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs.getString("clip_history", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (Exception ignored) {
        }
        return out;
    }

    private void saveClips(List<String> list) {
        JSONArray a = new JSONArray();
        for (int i = 0; i < list.size() && i < CLIP_MAX; i++) a.put(list.get(i));
        prefs.edit().putString("clip_history", a.toString()).apply();
    }

    /** Simpan isi clipboard terbaru ke riwayat (kecuali yang ditandai sensitif seperti password). */
    private void captureClip() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null || !cm.hasPrimaryClip()) return;
            ClipData clip = cm.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) return;
            ClipDescription d = clip.getDescription();
            if (d != null && Build.VERSION.SDK_INT >= 24) {
                PersistableBundle ex = d.getExtras();
                if (ex != null && ex.getBoolean("android.content.extra.IS_SENSITIVE", false)) return;
            }
            CharSequence t = clip.getItemAt(0).coerceToText(this);
            if (t == null) return;
            String txt = t.toString();
            if (txt.trim().isEmpty() || txt.length() > 5000) return;
            List<String> list = loadClips();
            list.remove(txt);
            list.add(0, txt);
            saveClips(list);
            if (clipPanel != null && clipPanel.getVisibility() == View.VISIBLE) renderClipList();
        } catch (Exception ignored) {
        }
    }

    private LinearLayout buildClipPanel() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setBackgroundColor(C_BG);
        p.setPadding(dp(6), dp(4), dp(6), dp(4));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("Papan klip");
        title.setTextColor(C_TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        title.setPadding(dp(6), 0, 0, 0);
        head.addView(title, new LinearLayout.LayoutParams(0, dp(40), 1f));
        title.setGravity(Gravity.CENTER_VERTICAL);
        TextView clear = action("Hapus semua", v -> {
            saveClips(new ArrayList<>());
            renderClipList();
        });
        head.addView(clear, new LinearLayout.LayoutParams(dp(110), dp(36)));
        IconView kb = new IconView(this, IconView.KEYBOARD, C_TEXT);
        kb.setSizeFrac(0.55f);
        kb.setBackground(keyBg(C_SPECIAL));
        kb.setOnClickListener(v -> {
            haptic(v);
            showKeys();
        });
        LinearLayout.LayoutParams kbl = new LinearLayout.LayoutParams(dp(52), dp(36));
        kbl.leftMargin = dp(6);
        head.addView(kb, kbl);
        p.addView(head);

        ScrollView sv = new ScrollView(this);
        clipList = new LinearLayout(this);
        clipList.setOrientation(LinearLayout.VERTICAL);
        sv.addView(clipList);
        p.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return p;
    }

    private void renderClipList() {
        if (clipList == null) return;
        clipList.removeAllViews();
        List<String> list = loadClips();
        if (list.isEmpty()) {
            TextView t = new TextView(this);
            t.setText("Belum ada. Salin (copy) teks di aplikasi mana saja, nanti muncul di sini.");
            t.setTextColor(C_SUB);
            t.setPadding(dp(10), dp(16), dp(10), dp(16));
            clipList.addView(t);
            return;
        }
        for (final String item : list) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(rounded(0xFF333333, dp(10)));
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            rl.setMargins(dp(2), dp(3), dp(2), dp(3));

            TextView t = new TextView(this);
            t.setText(item);
            t.setTextColor(C_TEXT);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            t.setMaxLines(3);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setPadding(dp(12), dp(10), dp(8), dp(10));
            t.setBackground(keyBg(0x00000000));
            t.setOnClickListener(v -> {
                haptic(v);
                commit(item);
            });
            row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            IconView ai = new IconView(this, IconView.SPARKLE, C_BLUE);
            ai.setSizeFrac(0.5f);
            ai.setBackground(keyBg(0x00000000));
            ai.setOnClickListener(v -> {
                haptic(v);
                lastSource = "clip";
                ask(item);
            });
            row.addView(ai, new LinearLayout.LayoutParams(dp(44), dp(44)));

            IconView del = new IconView(this, IconView.TRASH, C_SUB);
            del.setSizeFrac(0.42f);
            del.setBackground(keyBg(0x00000000));
            del.setOnClickListener(v -> {
                haptic(v);
                List<String> l = loadClips();
                l.remove(item);
                saveClips(l);
                renderClipList();
            });
            row.addView(del, new LinearLayout.LayoutParams(dp(40), dp(44)));
            clipList.addView(row, rl);
        }
    }

    // ================================================================ suara

    private void startVoice(boolean ask) {
        if (listening) {
            stopVoice();
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Intent i = new Intent(this, SettingsActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            i.putExtra("ask_mic", true);
            startActivity(i);
            toast("Izinkan mikrofon dulu, lalu coba lagi");
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            showPanelMessage("Pengenal suara tidak tersedia di HP ini. Pastikan aplikasi Google terpasang dan aktif.");
            return;
        }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(new VoiceListener());
        }
        voiceAsk = ask;
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        String lang = prefs.getString("voice_lang", "id-ID");
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang);
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
        try {
            recognizer.startListening(i);
            listening = true;
            refreshTopBar();
            micIcon.setColor(C_BLUE);
            voiceText.setText(ask ? "🎤 Ucapkan pertanyaan…" : "🎤 Bicara sekarang…");
        } catch (Exception e) {
            listening = false;
            voiceText.setText("");
            toast("Mic tidak bisa dipakai: " + e.getMessage());
        }
    }

    private void stopVoice() {
        listening = false;
        if (recognizer != null) {
            try {
                recognizer.stopListening();
            } catch (Exception ignored) {
            }
        }
        if (micIcon != null) micIcon.setColor(0xFFE3E3E3);
    }

    private void endVoiceUi() {
        main.post(this::refreshTopBar);
        listening = false;
        if (micIcon != null) micIcon.setColor(0xFFE3E3E3);
        if (voiceText != null) voiceText.setText("");
    }

    private class VoiceListener implements RecognitionListener {
        @Override public void onReadyForSpeech(Bundle params) { }
        @Override public void onBeginningOfSpeech() { }
        @Override public void onRmsChanged(float rmsdB) { }
        @Override public void onBufferReceived(byte[] buffer) { }
        @Override public void onEndOfSpeech() {
            if (voiceText != null) voiceText.setText("⏳ Memproses suara…");
        }
        @Override public void onEvent(int eventType, Bundle params) { }

        @Override
        public void onPartialResults(Bundle partial) {
            String t = first(partial);
            if (!t.isEmpty() && voiceText != null) voiceText.setText("🎤 " + t);
        }

        @Override
        public void onResults(Bundle results) {
            String t = first(results);
            endVoiceUi();
            if (t.isEmpty()) {
                toast("Suara tidak terdengar, coba lagi");
                return;
            }
            if (voiceAsk) {
                lastSource = "voice";
                ask(t);
            } else {
                InputConnection ic = getCurrentInputConnection();
                if (ic == null) return;
                CharSequence before = ic.getTextBeforeCursor(1, 0);
                boolean needSpace = before != null && before.length() > 0 && !Character.isWhitespace(before.charAt(0));
                String out = t;
                if (before == null || before.length() == 0 || shiftState != SHIFT_OFF) {
                    out = Character.toUpperCase(t.charAt(0)) + t.substring(1);
                }
                ic.commitText((needSpace ? " " : "") + out, 1);
                if (shiftState == SHIFT_ONCE) {
                    shiftState = SHIFT_OFF;
                    updateShift();
                }
            }
        }

        @Override
        public void onError(int error) {
            endVoiceUi();
            String msg;
            switch (error) {
                case SpeechRecognizer.ERROR_NO_MATCH:
                case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                    msg = "Suara tidak terdengar, coba lagi";
                    break;
                case SpeechRecognizer.ERROR_NETWORK:
                case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
                    msg = "Pengenal suara butuh internet (atau unduh bahasa offline di setelan Google)";
                    break;
                case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                    msg = "Izin mikrofon belum diberikan";
                    break;
                case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                    msg = "Mic sedang dipakai, coba lagi";
                    break;
                default:
                    msg = "Suara gagal dikenali (kode " + error + ")";
            }
            toast(msg);
        }

        private String first(Bundle b) {
            if (b == null) return "";
            ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            return (r == null || r.isEmpty() || r.get(0) == null) ? "" : r.get(0).trim();
        }
    }

    private void preloadLocal() {
        if (!LocalAi.isReady(this)) return;
        worker.execute(() -> {
            try {
                LocalAi.ensureLoaded(getApplicationContext());
            } catch (Exception ignored) {
            }
        });
    }

    // ================================================================ AI

    private void askFromTyped() {
        InputConnection ic = getCurrentInputConnection();
        CharSequence sel = ic == null ? null : ic.getSelectedText(0);
        String text = getTypedText();
        if (TextUtils.isEmpty(text.trim())) {
            // kolom kosong: buka panel AI (pilih AI, mode, model)
            showPanelMessage("Panel AI. Ketik soal lalu TAHAN SPASI untuk bertanya, TAHAN tombol Suara untuk bertanya "
                    + "pakai suara, atau buka papan klip lalu ketuk ✦ pada teks yang disalin.");
            return;
        }
        lastSource = (sel != null && sel.length() > 0) ? "selection" : "typed";
        ask(text);
    }

    private void stopOrRetry() {
        if (busy) {
            if (currentRouter != null) currentRouter.cancel();
        } else if (!TextUtils.isEmpty(lastInput)) {
            ask(lastInput);
        }
    }

    private void ask(String input) {
        lastInput = input;
        showAiPanel();
        if (currentRouter != null) currentRouter.cancel();
        final int myId = ++requestId;
        final String mode = prefs.getString("mode", "tugas");
        final String system = Prompts.system(mode);
        final String user = Prompts.user(mode, input);
        final AiRouter router = new AiRouter(this);
        currentRouter = router;
        setBusy(true);
        aiAnswer.setTextColor(C_SUB);
        aiAnswer.setText(input.length() > 160 ? input.substring(0, 160) + "…" : input);
        aiStatus.setText("⏳ Menyiapkan…");
        lastAnswer = "";

        worker.execute(() -> router.ask(system, user, new AiRouter.Listener() {
            long lastUi = 0;

            @Override
            public void onTrying(String provider) {
                main.post(() -> {
                    if (myId != requestId) return;
                    String extra = "device".equals(provider) && LocalAi.loadedName(AiKeyboardService.this).isEmpty()
                            ? " (memuat model, tunggu sebentar…)" : "…";
                    aiStatus.setText("⏳ " + AiRouter.displayName(provider) + " sedang menjawab" + extra);
                });
            }

            @Override
            public void onText(String provider, String textSoFar) {
                long now = System.currentTimeMillis();
                if (now - lastUi < 40) return;   // batasi update layar agar tetap lancar
                lastUi = now;
                main.post(() -> {
                    if (myId != requestId) return;
                    aiAnswer.setTextColor(C_TEXT);
                    aiAnswer.setText(textSoFar);
                    lastAnswer = textSoFar;
                    answerScroll.post(() -> answerScroll.fullScroll(View.FOCUS_DOWN));
                });
            }

            @Override
            public void onDone(boolean ok, String provider, String text, String notes) {
                main.post(() -> {
                    if (myId != requestId) return;
                    setBusy(false);
                    aiAnswer.setTextColor(C_TEXT);
                    aiAnswer.setText(text);
                    if (ok) {
                        lastAnswer = text;
                        String s = "✓ " + AiRouter.displayName(provider);
                        if (!TextUtils.isEmpty(notes)) s += " · " + notes;
                        aiStatus.setText(s);
                        if (prefs.getBoolean("auto_paste", true) && !"dihentikan".equals(notes) && !text.isEmpty()) {
                            autoPaste(text, provider);
                        }
                    } else {
                        lastAnswer = "";
                        aiStatus.setText("⚠ Gagal");
                    }
                });
            }
        }));
    }

    /** Tempel jawaban langsung ke kolom ketik. */
    private void autoPaste(String answer, String provider) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        resetWord();
        boolean replace = prefs.getBoolean("replace_question", false);
        ic.beginBatchEdit();
        if (replace && "selection".equals(lastSource)) {
            ic.commitText(answer, 1);                       // menggantikan teks yang diblok
        } else if (replace && "typed".equals(lastSource)) {
            ic.performContextMenuAction(android.R.id.selectAll);
            ic.commitText(answer, 1);
        } else {
            CharSequence before = ic.getTextBeforeCursor(1, 0);
            boolean hasText = before != null && before.length() > 0;
            String sep = !hasText ? "" : ("typed".equals(lastSource) || "selection".equals(lastSource)) ? "\n" : " ";
            if (hasText && Character.isWhitespace(before.charAt(0))) sep = "";
            ic.commitText(sep + answer, 1);
        }
        ic.endBatchEdit();
        showKeys();
        flashToolbar("✓ Jawaban " + AiRouter.displayName(provider) + " ditempel");
    }

    private void flashToolbar(String msg) {
        if (voiceText == null || listening) return;
        voiceText.setText(msg);
        main.postDelayed(() -> {
            if (!listening && voiceText != null && msg.contentEquals(voiceText.getText())) voiceText.setText("");
        }, 3000);
    }

    private void setBusy(boolean b) {
        busy = b;
        if (stopBtn != null) stopBtn.setText(b ? "Stop" : "Ulang");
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
            String sep = (before != null && before.length() > 0 && !Character.isWhitespace(before.charAt(0))) ? "\n" : "";
            ic.commitText(sep + lastAnswer, 1);
        }
        ic.endBatchEdit();
        showKeys();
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
        showAiPanel();
        aiStatus.setText("ℹ Info");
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

    // ================================================================ tombol

    private void renderKeys() {
        keysContainer.removeAllViews();
        shiftIcon = null;
        if (emojiMode) {
            renderEmoji();
            return;
        }
        if (kbView == null) {
            kbView = new KeyboardView(this);
            kbView.cBg = C_BG;
            kbView.cKey = C_KEY;
            kbView.cSpecial = C_SPECIAL;
            kbView.cPressed = C_KEY_PRESSED;
            kbView.cEnter = C_ENTER;
            kbView.setListener(new KeyboardView.Listener() {
                @Override
                public void onKeyDown(String code) {
                    // tombol yang sering dipakai cepat langsung bekerja saat disentuh (urutan ketikan tetap benar)
                    if (isCharKey(code)) {
                        typeChar(code);
                    } else if (code.equals("DEL")) {
                        if (!undoAutocorrect()) deleteOne();
                    } else if (actsOnDown(code)) {
                        onKey(code);
                    }
                }

                @Override
                public void onKeyUp(String code, boolean longPressed) {
                    if (!isCharKey(code) && !code.equals("DEL") && !actsOnDown(code) && !longPressed) onKey(code);
                }

                @Override
                public void onLongPress(String code, String hint) {
                    if (isCharKey(code)) {
                        if (!TextUtils.isEmpty(hint)) replaceLastChar(hint);
                    } else {
                        AiKeyboardService.this.onLongPress(code, hint);
                    }
                }

                @Override
                public void onRepeat(String code) {
                    deleteOne();
                }

                @Override
                public boolean hasLongPress(String code, String hint) {
                    if (isCharKey(code)) return !TextUtils.isEmpty(hint);
                    switch (code) {
                        case "SPACE": case "SHIFT": case "ENTER": case "COMMA": case "GLOBE": case "SYM": case "ABC":
                            return true;
                        default:
                            return false;
                    }
                }
            });
        }
        // tombol DEL: hapus pertama terjadi saat disentuh
        kbView.setRowHeight(keyH() + dp(12));
        kbView.setSpaceLabels(Dictionary.langName(lang()), "CNLI");
        kbView.setLayout(layout, layout == LETTERS ? LETTER_HINTS : null, layout == LETTERS ? 1 : -1, this::keyWeight);
        keysContainer.addView(kbView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        updateShift();
    }

    private static boolean actsOnDown(String code) {
        return code.equals("SPACE") || code.equals("SHIFT") || code.equals("COMMA");
    }

    private float keyWeight(String k) {
        switch (k) {
            case "SPACE": return 4.5f;
            case "SHIFT": case "DEL": case "SYM": case "SYM2": case "ABC": case "ENTER": return 1.58f;
            default: return 1f;
        }
    }

    /** Tahan huruf: ganti huruf yang baru diketik dengan karakter di pojoknya. */
    private void replaceLastChar(String hint) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null || recent.length() == 0) return;
        ic.beginBatchEdit();
        ic.deleteSurroundingText(1, 0);
        ic.commitText(hint, 1);
        ic.endBatchEdit();
        lastOwnEdit = System.currentTimeMillis();
        trimRecent(1);
        recent.append(hint);
        if (word.length() > 0) word.setLength(word.length() - 1);
        if (Character.isLetter(hint.charAt(0))) word.append(hint);
        else finishWordNoCorrect();
        updateSuggestions();
    }

    private void finishWordNoCorrect() {
        undoOriginal = null;
        resetWord();
    }

    private void renderEmoji() {
        ScrollView sv = new ScrollView(this);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        String[] list = EMOJIS.trim().split("\\s+");
        int perRow = 8;
        for (int i = 0; i < list.length; i += perRow) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int j = i; j < i + perRow; j++) {
                TextView t = new TextView(this);
                t.setGravity(Gravity.CENTER);
                t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
                if (j < list.length) {
                    final String e = list[j];
                    t.setText(e);
                    t.setBackground(keyBg(0x00000000));
                    t.setOnClickListener(v -> {
                        haptic(v);
                        commit(e);
                    });
                }
                row.addView(t, new LinearLayout.LayoutParams(0, dp(48), 1f));
            }
            grid.addView(row);
        }
        sv.addView(grid);
        keysContainer.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 3 * (keyH() + dp(10))));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        String[] keys = {"ABC", "SPACE", "DEL"};
        for (String k : keys) bottom.addView(makeKey(k, ""), keyParams(k, keyH()));
        keysContainer.addView(bottom);
    }

    private LinearLayout.LayoutParams keyParams(String k, int h) {
        float w;
        switch (k) {
            case "SPACE": w = emojiMode ? 6f : 4.5f; break;
            case "SHIFT": case "DEL": w = 1.58f; break;
            case "SYM": case "SYM2": case "ABC": w = 1.58f; break;
            case "ENTER": w = 1.58f; break;
            default: w = 1f;
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, h, w);
        lp.setMargins(dp(3), dp(6), dp(3), dp(6));
        return lp;
    }

    private View makeKey(final String k, final String hint) {
        boolean special = isSpecial(k);
        FrameLayout key = new FrameLayout(this);
        int radius = dp(7);
        key.setBackground(keyBg(special ? C_SPECIAL : C_KEY, radius));

        switch (k) {
            case "SHIFT": {
                shiftIcon = new IconView(this, IconView.SHIFT, C_TEXT);
                key.addView(shiftIcon, matchParent());
                break;
            }
            case "DEL":
                key.addView(new IconView(this, IconView.DEL, C_TEXT), matchParent());
                break;
            case "ENTER": {
                key.setBackground(keyBg(C_ENTER, keyH() / 2));
                IconView ic = new IconView(this, IconView.ENTER, C_TEXT);
                ic.setSizeFrac(0.5f);
                key.addView(ic, matchParent());
                break;
            }
            case "GLOBE": {
                IconView ic = new IconView(this, IconView.GLOBE, C_TEXT);
                ic.setSizeFrac(0.5f);
                key.addView(ic, matchParent());
                break;
            }
            case "COMMA": {
                // ☺ kecil di atas, koma di bawah (ketuk = koma, tahan = emoji)
                IconView em = new IconView(this, IconView.EMOJI, C_TEXT);
                em.setSizeFrac(0.7f);
                FrameLayout.LayoutParams el = new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
                el.topMargin = dp(6);
                key.addView(em, el);
                TextView c = new TextView(this);
                c.setText(",");
                c.setTextColor(C_TEXT);
                c.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
                c.setTypeface(Typeface.DEFAULT_BOLD);
                FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
                cl.bottomMargin = dp(2);
                key.addView(c, cl);
                break;
            }
            case "SPACE": {
                key.setBackground(keyBg(C_KEY, radius));
                IconView sp = new IconView(this, IconView.SPARKLE, C_TEXT);
                sp.setSizeFrac(0.8f);
                FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.TOP | Gravity.START);
                sl.setMargins(dp(10), dp(6), 0, 0);
                key.addView(sp, sl);
                TextView t = new TextView(this);
                t.setText(prefs.getString("space_label", "Bahasa Indonesia"));
                t.setTextColor(0xFFE6E6E6);
                t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
                tl.setMargins(dp(10), 0, 0, dp(6));
                key.addView(t, tl);
                TextView ai = new TextView(this);
                ai.setText("CNLI");
                ai.setTextColor(0xFFE6E6E6);
                ai.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                FrameLayout.LayoutParams al = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
                al.setMargins(0, 0, dp(10), dp(6));
                key.addView(ai, al);
                break;
            }
            default: {
                TextView t = new TextView(this);
                t.setGravity(Gravity.CENTER);
                t.setTextColor(C_TEXT);
                t.setIncludeFontPadding(false);
                switch (k) {
                    case "SYM":
                    case "SYM2":
                    case "ABC":
                        t.setText(k.equals("SYM") ? "?123" : k.equals("SYM2") ? "=\\<" : "ABC");
                        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
                        key.setBackground(keyBg(C_SPECIAL, keyH() / 2));
                        break;
                    case ".":
                        t.setText(".");
                        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
                        t.setTypeface(Typeface.DEFAULT_BOLD);
                        break;
                    default:
                        t.setText(k);
                        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, k.length() > 1 ? 20 : 29);
                }
                key.addView(t, matchParent());
                if (!TextUtils.isEmpty(hint)) {
                    TextView h = new TextView(this);
                    h.setText(hint);
                    h.setTextColor(C_HINT);
                    h.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                    h.setIncludeFontPadding(false);
                    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
                    lp.setMargins(0, dp(3), dp(5), 0);
                    key.addView(h, lp);
                }
            }
        }

        attachTouch(key, k, hint);
        return key;
    }

    private boolean isSpecial(String k) {
        switch (k) {
            case "SHIFT": case "DEL": case "ENTER": case "SYM": case "SYM2": case "ABC": case "EMOJI": case ",": case ".":
            case "<": case ">": case "COMMA": case "GLOBE":
                return true;
            default:
                return false;
        }
    }

    private FrameLayout.LayoutParams matchParent() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    /** Karakter biasa diketik saat jari MENYENTUH (lebih cepat, tidak ada huruf hilang). Tahan = karakter di pojok. */
    private void attachTouch(final View key, final String k, final String hint) {
        final boolean isChar = isCharKey(k);
        final boolean[] longDone = {false};
        final String[] typed = {null};
        final Runnable longPress = () -> {
            longDone[0] = true;
            haptic(key);
            if (isChar && typed[0] != null && !TextUtils.isEmpty(hint)) {
                // ganti huruf yang sudah diketik dengan karakter di pojok
                InputConnection ic = getCurrentInputConnection();
                if (ic != null) {
                    ic.beginBatchEdit();
                    ic.deleteSurroundingText(typed[0].length(), 0);
                    ic.commitText(hint, 1);
                    ic.endBatchEdit();
                    lastOwnEdit = System.currentTimeMillis();
                    trimRecent(typed[0].length());
                    recent.append(hint);
                }
                return;
            }
            if (!isChar) onLongPress(k, hint);
        };
        key.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    v.setPressed(true);
                    longDone[0] = false;
                    typed[0] = null;
                    haptic(v);
                    if (k.equals("DEL")) {
                        deleteOne();
                        repeatDelete = new Runnable() {
                            @Override
                            public void run() {
                                deleteOne();
                                main.postDelayed(this, 50);
                            }
                        };
                        main.postDelayed(repeatDelete, 380);
                        return true;
                    }
                    if (isChar) typed[0] = typeChar(k);
                    if (!isChar || !TextUtils.isEmpty(hint)) main.postDelayed(longPress, 360);
                    return true;
                case MotionEvent.ACTION_UP:
                    v.setPressed(false);
                    main.removeCallbacks(longPress);
                    if (k.equals("DEL")) {
                        if (repeatDelete != null) main.removeCallbacks(repeatDelete);
                    } else if (!isChar && !longDone[0]) {
                        onKey(k);
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    v.setPressed(false);
                    main.removeCallbacks(longPress);
                    if (repeatDelete != null) main.removeCallbacks(repeatDelete);
                    return true;
            }
            return false;
        });
    }

    private boolean isCharKey(String k) {
        switch (k) {
            case "SHIFT": case "DEL": case "ENTER": case "SYM": case "SYM2": case "ABC": case "EMOJI": case "SPACE":
            case "COMMA": case "GLOBE":
                return false;
            default:
                return true;
        }
    }

    /** Ketik satu karakter. Mengembalikan teks yang benar-benar diketik. */
    private String typeChar(String k) {
        String out = k;
        if (layout == LETTERS && shiftState != SHIFT_OFF) out = k.toUpperCase();
        char c0 = out.charAt(0);
        boolean wordChar = Character.isLetterOrDigit(c0) || (c0 == '\'' && word.length() > 0) || (c0 == '-' && word.length() > 0);
        if (!wordChar) finishWord(out);
        else undoOriginal = null;
        commit(out);
        if (wordChar) {
            word.append(out);
            toolsMode = false;
            updateSuggestions();
        }
        if (shiftState == SHIFT_ONCE && layout == LETTERS) {
            shiftState = SHIFT_OFF;
            updateShift();
        }
        if (c0 == '.' || c0 == '?' || c0 == '!') autoCapsLocal();
        return out;
    }

    private void onLongPress(String k, String hint) {
        if (k.equals("SPACE")) {
            // spasi sudah terketik saat disentuh: hapus dulu, lalu tanya AI
            if (recent.length() > 0 && recent.charAt(recent.length() - 1) == ' ') deleteOne();
            askFromTyped();               // shortcut AI tersembunyi
            return;
        }
        if (k.equals("SHIFT")) {
            shiftState = SHIFT_LOCK;
            updateShift();
            return;
        }
        if (k.equals("ENTER")) {
            commit("\n");
            return;
        }
        if (k.equals("COMMA")) {
            if (recent.length() > 0 && recent.charAt(recent.length() - 1) == ',') deleteOne();
            emojiMode = true;
            renderKeys();
            return;
        }
        if (k.equals("EMOJI") || k.equals("SYM") || k.equals("ABC") || k.equals("GLOBE")) {
            showPicker();
        }
    }

    private void onKey(String k) {
        InputConnection ic = getCurrentInputConnection();
        switch (k) {
            case "SHIFT":
                shiftState = shiftState == SHIFT_OFF ? SHIFT_ONCE : SHIFT_OFF;
                updateShift();
                return;
            case "SYM": emojiMode = false; layout = SYMBOLS1; renderKeys(); return;
            case "SYM2": emojiMode = false; layout = SYMBOLS2; renderKeys(); return;
            case "ABC": emojiMode = false; layout = LETTERS; renderKeys(); autoCapsLocal(); return;
            case "EMOJI": emojiMode = true; renderKeys(); return;
            case "COMMA": typeChar(","); return;
            case "GLOBE":
                if (Build.VERSION.SDK_INT >= 28) {
                    if (!switchToNextInputMethod(false)) showPicker();
                } else {
                    showPicker();
                }
                return;
            case "SPACE": {
                if (ic == null) return;
                boolean hadWord = word.length() > 0;
                finishWord(" ");
                if (hadWord) {
                    commit(" ");
                    autoCapsLocal();
                    return;
                }
                undoOriginal = null;
                // spasi dua kali = titik (dicek dari catatan lokal, tanpa bertanya ke aplikasi)
                int n = recent.length();
                if (layout == LETTERS && n >= 2 && recent.charAt(n - 1) == ' '
                        && Character.isLetterOrDigit(recent.charAt(n - 2))) {
                    ic.beginBatchEdit();
                    ic.deleteSurroundingText(1, 0);
                    ic.commitText(". ", 1);
                    ic.endBatchEdit();
                    lastOwnEdit = System.currentTimeMillis();
                    trimRecent(1);
                    recent.append(". ");
                } else {
                    commit(" ");
                }
                autoCapsLocal();
                return;
            }
            case "ENTER":
                finishWord("\n");
                undoOriginal = null;
                handleEnter(ic);
                recent.append('\n');
                autoCapsLocal();
                return;
        }
        typeChar(k);
    }

    private void commit(String s) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        ic.commitText(s, 1);
        lastOwnEdit = System.currentTimeMillis();
        recent.append(s);
        if (recent.length() > 40) recent.delete(0, recent.length() - 20);
    }

    private void trimRecent(int n) {
        recent.setLength(Math.max(0, recent.length() - n));
    }

    /** Huruf besar otomatis di awal kalimat, memakai catatan lokal (cepat). */
    private void autoCapsLocal() {
        if (layout != LETTERS || shiftState == SHIFT_LOCK) return;
        EditorInfo ei = getCurrentInputEditorInfo();
        if (ei == null || (ei.inputType & EditorInfo.TYPE_TEXT_FLAG_CAP_SENTENCES) == 0) return;
        int n = recent.length();
        boolean cap;
        if (n == 0) {
            cap = false;
        } else {
            char last = recent.charAt(n - 1);
            char prev = n >= 2 ? recent.charAt(n - 2) : ' ';
            cap = last == '\n' || (last == ' ' && (prev == '.' || prev == '?' || prev == '!'));
        }
        int want = cap ? SHIFT_ONCE : SHIFT_OFF;
        if (want != shiftState) {
            shiftState = want;
            updateShift();
        }
    }

    /** Huruf besar otomatis dengan bertanya ke aplikasi (dipakai hanya saat mulai mengetik). */
    private void autoCaps() {
        if (layout != LETTERS || shiftState == SHIFT_LOCK) return;
        InputConnection ic = getCurrentInputConnection();
        EditorInfo ei = getCurrentInputEditorInfo();
        if (ic == null || ei == null) return;
        int caps = ic.getCursorCapsMode(ei.inputType);
        shiftState = caps != 0 ? SHIFT_ONCE : SHIFT_OFF;
        updateShift();
    }

    @Override
    public void onUpdateSelection(int oldSelStart, int oldSelEnd, int newSelStart, int newSelEnd,
                                  int candidatesStart, int candidatesEnd) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd);
        if (System.currentTimeMillis() - lastOwnEdit < 400) return;   // perubahan dari ketikan sendiri
        // kursor dipindah oleh pengguna / aplikasi: catatan lokal tidak berlaku lagi
        recent.setLength(0);
        undoOriginal = null;
        if (word.length() > 0) resetWord();
        if (newSelStart == 0 && newSelEnd == 0) autoCaps();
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
            lastOwnEdit = System.currentTimeMillis();
        }
    }

    /** Hapus memakai tombol DEL asli: cepat, aman untuk emoji dan teks yang diblok. */
    private void deleteOne() {
        undoOriginal = null;
        sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
        lastOwnEdit = System.currentTimeMillis();
        trimRecent(1);
        if (word.length() > 0) {
            word.setLength(word.length() - 1);
            updateSuggestions();
        }
    }

    private void updateShift() {
        if (kbView != null) kbView.setShiftState(shiftState == SHIFT_LOCK ? 2 : shiftState == SHIFT_ONCE ? 1 : 0);
        if (word.length() == 0 && suggestBar != null) updateSuggestions();   // huruf besar/kecil saran awal
        if (shiftIcon != null) {
            shiftIcon.setIcon(shiftState == SHIFT_LOCK ? IconView.SHIFT_LOCK
                    : shiftState == SHIFT_ONCE ? IconView.SHIFT_ON : IconView.SHIFT);
            shiftIcon.setColor(C_TEXT);
        }
    }

    private void showPicker() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showInputMethodPicker();
    }

    @SuppressWarnings("unused")
    private void openSettings() {
        Intent i = new Intent(this, SettingsActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
    }

    // ================================================================ helper UI

    private TextView chip(String label, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(14), 0, dp(14), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32));
        lp.setMargins(dp(3), dp(4), dp(3), dp(2));
        t.setLayoutParams(lp);
        t.setOnClickListener(v -> {
            haptic(v);
            l.onClick(v);
        });
        styleChip(t, false);
        return t;
    }

    private TextView action(String label, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        t.setTextColor(C_TEXT);
        t.setGravity(Gravity.CENTER);
        t.setMaxLines(2);
        t.setBackground(keyBg(C_SPECIAL));
        t.setOnClickListener(v -> {
            haptic(v);
            l.onClick(v);
        });
        return t;
    }

    private LinearLayout.LayoutParams weight(float w) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), w);
        lp.setMargins(dp(2), dp(6), dp(2), dp(2));
        return lp;
    }

    private StateListDrawable keyBg(int color) {
        return keyBg(color, dp(10));
    }

    private StateListDrawable keyBg(int color, int radius) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, rounded(color == C_ENTER ? 0xFF4AA3F0 : C_KEY_PRESSED, radius));
        s.addState(new int[]{}, rounded(color, radius));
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
