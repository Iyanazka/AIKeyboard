package com.aikeyboard.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Halaman pengaturan: aktifkan keyboard, isi API key, model, dan urutan cadangan AI. */
public class SettingsActivity extends Activity {

    private static final int C_BG = 0xFF15161E;
    private static final int C_CARD = 0xFF1F2130;
    private static final int C_TEXT = 0xFFEDEDF4;
    private static final int C_SUB = 0xFF9EA1B5;
    private static final int C_ACCENT = 0xFF7C9CFF;

    private SharedPreferences prefs;
    private final Map<String, CheckBox> enabled = new HashMap<>();
    private final Map<String, EditText> keys = new HashMap<>();
    private final Map<String, EditText> models = new HashMap<>();
    private EditText localUrl;
    private EditText order;
    private TextView status;
    private TextView testOut;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences(AiRouter.PREFS, Context.MODE_PRIVATE);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(C_BG);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(24), dp(16), dp(32));
        sv.addView(col);

        TextView title = text("AI Keyboard", 26, C_TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(title);
        col.addView(text("Keyboard dengan asisten AI. Ketik atau salin teks, lalu tekan ✨ / 📋 di atas keyboard — "
                + "jawaban muncul langsung di keyboard.", 14, C_SUB));

        // ---- langkah aktivasi
        LinearLayout setup = card(col, "1. Aktifkan keyboard");
        status = text("", 14, C_TEXT);
        setup.addView(status);
        setup.addView(button("Buka pengaturan keyboard (aktifkan AI Keyboard)", v ->
                startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))));
        setup.addView(button("Pilih AI Keyboard sebagai keyboard utama", v -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showInputMethodPicker();
        }));
        setup.addView(text("Saat Android memberi peringatan bahwa keyboard bisa membaca teks yang diketik, "
                + "itu peringatan standar untuk semua keyboard pihak ketiga. Teks hanya dikirim ke AI "
                + "saat Anda menekan tombol ✨ atau 📋.", 12, C_SUB));

        // ---- penyedia
        LinearLayout prov = card(col, "2. API key (isi minimal satu)");
        prov.addView(text("Gratis: Gemini (aistudio.google.com/apikey) dan Groq (console.groq.com/keys). "
                + "Berbayar: Claude (console.anthropic.com) dan ChatGPT (platform.openai.com). "
                + "Model boleh dikosongkan untuk memakai bawaan.", 12, C_SUB));
        for (String id : AiRouter.ALL_IDS) {
            if (id.equals("local")) continue;
            addProvider(prov, id);
        }

        LinearLayout local = card(col, "3. AI lokal (opsional)");
        local.addView(text("Untuk model yang diunduh dan dijalankan sendiri dengan server yang kompatibel OpenAI: "
                + "Ollama di Termux (http://127.0.0.1:11434/v1), llama.cpp server, atau LM Studio di PC "
                + "satu Wi-Fi (http://IP-PC:1234/v1). API key biasanya dikosongkan.", 12, C_SUB));
        addProvider(local, "local");
        localUrl = input("Alamat server", prefs.getString("url_local", AiRouter.DEFAULT_LOCAL_URL), false);
        local.addView(localUrl);

        // ---- urutan
        LinearLayout ord = card(col, "4. Urutan cadangan otomatis");
        ord.addView(text("AI dicoba dari kiri ke kanan. Kalau satu kena limit / kuota habis / error, otomatis "
                + "pindah ke berikutnya, dan yang kena limit diistirahatkan sementara (rate limit ±1 menit, "
                + "kuota harian ±30 menit, atau sesuai waktu dari server).", 12, C_SUB));
        order = input("Urutan", prefs.getString("order", AiRouter.DEFAULT_ORDER), false);
        ord.addView(order);
        ord.addView(text("Nama yang dipakai: gemini, groq, claude, openai, local", 12, C_SUB));

        // ---- tombol
        col.addView(button("💾 Simpan", v -> {
            save();
            Toast.makeText(this, "Tersimpan", Toast.LENGTH_SHORT).show();
        }));
        col.addView(button("🧪 Simpan & tes semua AI", v -> {
            save();
            runTests();
        }));
        col.addView(button("♻️ Reset status limit", v -> {
            new AiRouter(this).clearCooldowns();
            Toast.makeText(this, "Status limit direset", Toast.LENGTH_SHORT).show();
        }));
        testOut = text("", 13, C_TEXT);
        testOut.setPadding(0, dp(8), 0, 0);
        col.addView(testOut);

        setContentView(sv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    @Override
    protected void onPause() {
        super.onPause();
        save();
    }

    @Override
    protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }

    private void addProvider(LinearLayout parent, String id) {
        CheckBox cb = new CheckBox(this);
        cb.setText(AiRouter.displayName(id));
        cb.setTextColor(C_TEXT);
        cb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        cb.setChecked(AiRouter.isEnabled(prefs, id));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        parent.addView(cb, lp);
        enabled.put(id, cb);

        EditText k = input("API key " + AiRouter.displayName(id) + (id.equals("local") ? " (opsional)" : ""),
                prefs.getString("key_" + id, ""), true);
        parent.addView(k);
        keys.put(id, k);

        EditText m = input("Model (bawaan: " + AiRouter.defaultModel(id) + ")",
                prefs.getString("model_" + id, ""), false);
        parent.addView(m);
        models.put(id, m);
    }

    private void save() {
        SharedPreferences.Editor ed = prefs.edit();
        for (String id : AiRouter.ALL_IDS) {
            if (enabled.containsKey(id)) ed.putBoolean("en_" + id, enabled.get(id).isChecked());
            if (keys.containsKey(id)) ed.putString("key_" + id, keys.get(id).getText().toString().trim());
            if (models.containsKey(id)) ed.putString("model_" + id, models.get(id).getText().toString().trim());
        }
        if (localUrl != null) ed.putString("url_local", localUrl.getText().toString().trim());
        if (order != null) {
            String o = order.getText().toString().trim();
            ed.putString("order", o.isEmpty() ? AiRouter.DEFAULT_ORDER : o);
        }
        ed.apply();
    }

    private void runTests() {
        testOut.setText("⏳ Menguji…");
        final AiRouter router = new AiRouter(this);
        worker.execute(() -> {
            StringBuilder sb = new StringBuilder();
            for (String id : router.order()) {
                if (!AiRouter.isEnabled(prefs, id)) continue;
                if (!AiRouter.isConfigured(prefs, id)) {
                    sb.append("— ").append(AiRouter.displayName(id)).append(": belum diisi\n");
                    continue;
                }
                final String line = router.test(id);
                sb.append(line).append('\n');
                final String partial = sb.toString();
                main.post(() -> testOut.setText(partial + "⏳ …"));
            }
            final String done = sb.length() == 0 ? "Tidak ada AI yang aktif." : sb.toString();
            main.post(() -> testOut.setText(done));
        });
    }

    private void refreshStatus() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        boolean on = false;
        if (imm != null) {
            for (InputMethodInfo info : imm.getEnabledInputMethodList()) {
                if (info.getPackageName().equals(getPackageName())) on = true;
            }
        }
        String current = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        boolean isDefault = current != null && current.startsWith(getPackageName() + "/");
        status.setText((on ? "✅ Keyboard sudah diaktifkan" : "⬜ Keyboard belum diaktifkan")
                + "\n" + (isDefault ? "✅ Sedang dipakai sebagai keyboard utama" : "⬜ Belum dipilih sebagai keyboard utama"));
    }

    // ---------------------------------------------------------------- helpers UI

    private LinearLayout card(LinearLayout parent, String heading) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(14), dp(12), dp(14), dp(14));
        GradientDrawable g = new GradientDrawable();
        g.setColor(C_CARD);
        g.setCornerRadius(dp(14));
        c.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(16);
        parent.addView(c, lp);
        TextView h = text(heading, 17, C_ACCENT);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        c.addView(h);
        return c;
    }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setPadding(0, dp(4), 0, dp(4));
        return t;
    }

    private EditText input(String hint, String value, boolean secret) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
        e.setSingleLine(true);
        e.setTextColor(C_TEXT);
        e.setHintTextColor(0xFF6B6E82);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        e.setInputType(secret
                ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        return e;
    }

    private Button button(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setGravity(Gravity.CENTER);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        b.setLayoutParams(lp);
        return b;
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics()));
    }
}
