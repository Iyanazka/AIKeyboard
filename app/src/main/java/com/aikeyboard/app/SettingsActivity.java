package com.aikeyboard.app;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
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
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Pengaturan: aktivasi keyboard, pilihan AI, API key, dan AI di HP (unduh model). */
public class SettingsActivity extends Activity {

    private static final int C_BG = 0xFF161616;
    private static final int C_CARD = 0xFF242424;
    private static final int C_TEXT = 0xFFEDEDED;
    private static final int C_SUB = 0xFFA8A8A8;
    private static final int C_BLUE = 0xFF8AB4F8;

    private SharedPreferences prefs;
    private final Map<String, EditText> keys = new HashMap<>();
    private final Map<String, EditText> keys2 = new HashMap<>();
    private final Map<String, Button> keyModeBtn = new HashMap<>();
    private final Map<String, EditText> models = new HashMap<>();
    private final Map<String, TextView> provStatus = new HashMap<>();
    private final Map<String, LinearLayout> provModels = new HashMap<>();
    private Button autoPasteBtn, replaceBtn;
    private final Map<String, TextView> modelStatus = new HashMap<>();
    private final Map<String, ProgressBar> modelProgress = new HashMap<>();
    private final Map<String, LinearLayout> modelButtons = new HashMap<>();
    private LinearLayout choiceRow;
    private EditText order, gap;
    private TextView status, testOut, micStatus;
    private Button acToggle, sgToggle;
    private LinearLayout dictLangs;
    private LinearLayout langRow;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            refreshModels();
            main.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences(AiRouter.PREFS, Context.MODE_PRIVATE);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(C_BG);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(28), dp(16), dp(40));
        sv.addView(col);

        android.widget.ImageView logo = new android.widget.ImageView(this);
        logo.setImageResource(R.drawable.cnli_logo);
        logo.setAdjustViewBounds(true);
        col.addView(logo, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(150)));
        TextView title = text("CNLI Keyboard", 26, C_TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(title);
        col.addView(text("Asisten belajar di keyboard: tugas sekolah, PR, matematika, dan tulisan.", 14, C_SUB));

        // ---- 1. aktivasi
        LinearLayout setup = card(col, "1. Aktifkan keyboard");
        status = text("", 14, C_TEXT);
        setup.addView(status);
        setup.addView(button("Buka pengaturan keyboard", v ->
                startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))));
        setup.addView(button("Pilih CNLI Keyboard sebagai keyboard utama", v -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showInputMethodPicker();
        }));

        // ---- cara pakai
        LinearLayout how = card(col, "Cara memakai AI");
        how.addView(text("• Ketik soal, lalu TAHAN tombol spasi: AI langsung menjawab dan jawabannya ditempel.\n"
                + "• Kolom masih kosong? TAHAN spasi untuk membuka panel AI (pilih AI, mode, model).\n"
                + "• TAHAN tombol mode (ikon kotak di kanan atas) juga membuka panel AI.\n"
                + "• Ketuk ikon mic = suara jadi teks. TAHAN ikon mic = bertanya ke AI pakai suara, langsung dijawab.\n"
                + "• Ikon papan klip = riwayat teks yang disalin. Ketuk untuk menempel, ✦ untuk ditanyakan ke AI.\n"

                + "• Tahan huruf untuk mengetik angka/simbol kecil di pojoknya.", 13, C_TEXT));

        // ---- koreksi otomatis & saran kata
        LinearLayout ac = card(col, "Koreksi otomatis & saran kata");
        acToggle = button("", v -> {
            prefs.edit().putBoolean("autocorrect_on", !prefs.getBoolean("autocorrect_on", true)).apply();
            refreshTyping();
        });
        ac.addView(acToggle);
        sgToggle = button("", v -> {
            prefs.edit().putBoolean("suggest_on", !prefs.getBoolean("suggest_on", true)).apply();
            refreshTyping();
        });
        ac.addView(sgToggle);
        ac.addView(text("Bahasa kamus (untuk saran & koreksi):", 12, C_SUB));
        dictLangs = new LinearLayout(this);
        dictLangs.setOrientation(LinearLayout.VERTICAL);
        ac.addView(dictLangs);
        for (String[] lg : Dictionary.LANGS) {
            Button lgb = button(lg[1], v -> {
                prefs.edit().putString("dict_lang", lg[0]).apply();
                refreshTyping();
            });
            lgb.setTag(lg[0]);
            dictLangs.addView(lgb);
        }
        ac.addView(text("Tips: kalau kata Anda dikoreksi padahal benar, tekan hapus (⌫) sekali tepat setelahnya, "
                + "kata asli kembali dan diingat. Bahasa juga bisa diganti cepat di keyboard lewat tombol mode. "
                + "Daftar kata: FrequencyWords oleh Hermit Dave (CC BY-SA 4.0).", 12, C_SUB));

        // ---- suara
        LinearLayout voice = card(col, "Suara (mic)");
        micStatus = text("", 14, C_TEXT);
        voice.addView(micStatus);
        voice.addView(button("Izinkan mikrofon", v -> requestMic()));
        voice.addView(text("Bahasa suara:", 12, C_SUB));
        langRow = new LinearLayout(this);
        langRow.setOrientation(LinearLayout.HORIZONTAL);
        voice.addView(langRow);
        String[][] langs = {{"id-ID", "Indonesia"}, {"en-US", "English"}, {"jv-ID", "Jawa"}};
        for (String[] lg : langs) {
            Button lb = smallButton(lg[1], v -> {
                prefs.edit().putString("voice_lang", lg[0]).apply();
                refreshLang();
            });
            lb.setTag(lg[0]);
            langRow.addView(lb);
        }
        voice.addView(text("Suara diubah jadi teks oleh layanan pengenal suara Google di HP. "
                + "Untuk dipakai tanpa internet, unduh bahasa offline di setelan Google → Suara.", 12, C_SUB));

        // ---- 2. pilihan AI
        LinearLayout ch = card(col, "2. Pilihan AI");
        ch.addView(text("Otomatis = pakai AI tercepat yang tersedia; kalau limit habis langsung pindah ke berikutnya.", 12, C_SUB));
        choiceRow = new LinearLayout(this);
        choiceRow.setOrientation(LinearLayout.VERTICAL);
        ch.addView(choiceRow);
        String[] choices = {"auto", "groq", "gemini", "openai", "claude", "device"};
        for (String id : choices) {
            Button bt = button(AiRouter.displayName(id), v -> {
                prefs.edit().putString("choice", id).apply();
                refreshChoice();
            });
            bt.setTag(id);
            choiceRow.addView(bt);
        }
        order = input("Urutan otomatis", prefs.getString("order", AiRouter.DEFAULT_ORDER), false);
        ch.addView(text("Urutan otomatis (nama: groq, gemini, openai, claude, device):", 12, C_SUB));
        ch.addView(order);
        autoPasteBtn = button("", v -> {
            prefs.edit().putBoolean("auto_paste", !prefs.getBoolean("auto_paste", true)).apply();
            refreshToggles();
        });
        ch.addView(autoPasteBtn);
        replaceBtn = button("", v -> {
            prefs.edit().putBoolean("replace_question", !prefs.getBoolean("replace_question", false)).apply();
            refreshToggles();
        });
        ch.addView(replaceBtn);
        ch.addView(button("🔎 Cek semua AI online & modelnya", v -> {
            save();
            testOut.setText("⏳ Mengecek AI yang tersedia…");
            worker.execute(() -> {
                AiRouter r = new AiRouter(this);
                StringBuilder sb = new StringBuilder();
                for (String id : AiRouter.CLOUD_IDS) {
                    if (AiRouter.slots(prefs, id).isEmpty()) {
                        sb.append("— ").append(AiRouter.displayName(id)).append(": belum diisi\n");
                    } else {
                        sb.append(r.checkProvider(id)).append('\n');
                    }
                }
                sb.append(LocalAi.isReady(this) ? "✅ AI di HP: siap" : "— AI di HP: belum ada model");
                main.post(() -> {
                    testOut.setText(sb.toString());
                    for (String id : AiRouter.CLOUD_IDS) {
                        models.get(id).setText(prefs.getString("model_" + id, ""));
                        showProvider(id, false);
                    }
                });
            });
        }));

        // ---- 3. API key
        LinearLayout prov = card(col, "3. AI online (API key)");
        prov.addView(text("Gratis: Groq (console.groq.com/keys, paling cepat) dan Gemini (aistudio.google.com/apikey). "
                + "Berbayar: ChatGPT (platform.openai.com) dan Claude (console.anthropic.com). "
                + "Kolom model boleh dikosongkan.", 12, C_SUB));
        for (String id : AiRouter.CLOUD_IDS) addProvider(prov, id);

        // ---- 4. AI di HP
        LinearLayout loc = card(col, "4. AI di HP (offline)");
        loc.addView(text("Unduh satu model, lalu AI bisa dipakai tanpa internet dan tanpa Termux. "
                + "Unduh pakai Wi-Fi. Model kecil = lebih cepat; model besar = lebih pintar.", 12, C_SUB));
        for (LocalAi.Model m : LocalAi.MODELS) addModel(loc, m);

        // ---- 5. tampilan
        LinearLayout look = card(col, "5. Tampilan");
        look.addView(text("Jarak keyboard dari bawah layar (dp). Naikkan kalau keyboard terlalu mepet bawah.", 12, C_SUB));
        gap = input("Jarak bawah", String.valueOf(prefs.getInt("bottom_gap", 14)), false);
        gap.setInputType(InputType.TYPE_CLASS_NUMBER);
        look.addView(gap);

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
        col.addView(testOut);

        setContentView(sv);
        refreshChoice();
        refreshLang();
        refreshToggles();
        refreshTyping();
        if (getIntent() != null && getIntent().getBooleanExtra("ask_mic", false)) requestMic();
    }

    private void requestMic() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Mikrofon sudah diizinkan", Toast.LENGTH_SHORT).show();
            refreshMic();
            return;
        }
        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 7);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        refreshMic();
    }

    private void refreshMic() {
        boolean ok = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        micStatus.setText(ok ? "✅ Mikrofon diizinkan" : "⬜ Mikrofon belum diizinkan");
    }

    private void refreshTyping() {
        acToggle.setText((prefs.getBoolean("autocorrect_on", true) ? "☑ " : "☐ ") + "Koreksi otomatis (saat menekan spasi)");
        sgToggle.setText((prefs.getBoolean("suggest_on", true) ? "☑ " : "☐ ") + "Tampilkan saran kata di atas keyboard");
        String cur = prefs.getString("dict_lang", "id");
        for (int i = 0; i < dictLangs.getChildCount(); i++) {
            Button b = (Button) dictLangs.getChildAt(i);
            String code = (String) b.getTag();
            b.setText((code.equals(cur) ? "● " : "○ ") + Dictionary.langName(code));
        }
    }

    private void refreshToggles() {
        boolean ap = prefs.getBoolean("auto_paste", true);
        boolean rq = prefs.getBoolean("replace_question", false);
        autoPasteBtn.setText((ap ? "☑ " : "☐ ") + "Tempel jawaban otomatis ke kolom ketik");
        replaceBtn.setText((rq ? "☑ " : "☐ ") + "Jawaban menggantikan pertanyaan yang diketik");
    }

    private void refreshLang() {
        String cur = prefs.getString("voice_lang", "id-ID");
        for (int i = 0; i < langRow.getChildCount(); i++) {
            Button b = (Button) langRow.getChildAt(i);
            String tag = (String) b.getTag();
            String label = b.getText().toString().replace("● ", "");
            b.setText(tag.equals(cur) ? "● " + label : label);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
        refreshMic();
        main.post(poll);
    }

    @Override
    protected void onPause() {
        super.onPause();
        main.removeCallbacks(poll);
        save();
    }

    @Override
    protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }

    // ---------------------------------------------------------------- provider

    private void addProvider(LinearLayout parent, String id) {
        TextView h = text(AiRouter.displayName(id), 16, C_TEXT);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setPadding(0, dp(12), 0, 0);
        parent.addView(h);
        EditText k = input("API key 1 " + AiRouter.displayName(id), prefs.getString("key_" + id, ""), true);
        parent.addView(k);
        keys.put(id, k);
        EditText k2 = input("API key 2 (cadangan, opsional)", prefs.getString("key2_" + id, ""), true);
        parent.addView(k2);
        keys2.put(id, k2);
        Button mode = button("", v -> {
            String cur = prefs.getString("keys_mode_" + id, "2");
            prefs.edit().putString("keys_mode_" + id, "1".equals(cur) ? "2" : "1").apply();
            refreshKeyMode(id);
        });
        parent.addView(mode);
        keyModeBtn.put(id, mode);
        refreshKeyMode(id);
        EditText m = input("Model (bawaan: " + AiRouter.defaultModel(id) + ")", prefs.getString("model_" + id, ""), false);
        parent.addView(m);
        models.put(id, m);
        TextView st = text("", 12, C_BLUE);
        parent.addView(st);
        provStatus.put(id, st);
        parent.addView(button("Cek & pilih model " + AiRouter.displayName(id), v -> checkOne(id)));
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        parent.addView(list);
        provModels.put(id, list);
        showProvider(id, false);
    }

    private void refreshKeyMode(String id) {
        boolean two = !"1".equals(prefs.getString("keys_mode_" + id, "2"));
        keyModeBtn.get(id).setText(two
                ? "Mode: 2 API (kalau API 1 habis, otomatis pakai API 2) — ketuk untuk ganti"
                : "Mode: 1 API saja — ketuk untuk ganti");
    }

    private void checkOne(String id) {
        save();
        TextView st = provStatus.get(id);
        if (AiRouter.slots(prefs, id).isEmpty()) {
            st.setText("Isi API key dulu.");
            return;
        }
        st.setText("⏳ Mengecek " + AiRouter.displayName(id) + "…");
        worker.execute(() -> {
            String r = new AiRouter(this).checkProvider(id);
            main.post(() -> {
                st.setText(r);
                models.get(id).setText(prefs.getString("model_" + id, ""));
                showProvider(id, true);
            });
        });
    }

    /** Tampilkan status dan (kalau diminta) daftar model yang tersedia untuk dipilih. */
    private void showProvider(String id, boolean showList) {
        TextView st = provStatus.get(id);
        if (st.getText().length() == 0 || !showList) {
            st.setText("Status: " + AiRouter.availText(this, prefs, id)
                    + "  ·  model dipakai: " + new AiRouter(this).currentModel(id));
        }
        LinearLayout list = provModels.get(id);
        list.removeAllViews();
        if (!showList) return;
        java.util.List<String> ms = AiRouter.cachedModels(prefs, id);
        if (ms.isEmpty()) return;
        list.addView(text("Model tersedia (ketuk untuk memakai):", 12, C_SUB));
        String cur = new AiRouter(this).currentModel(id);
        for (String mm : ms) {
            Button b = button((mm.equals(cur) ? "● " : "○ ") + mm, v -> {
                prefs.edit().putString("model_" + id, mm).apply();
                models.get(id).setText(mm);
                showProvider(id, true);
                provStatus.get(id).setText("Model dipakai: " + mm);
            });
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            list.addView(b);
        }
    }

    // ---------------------------------------------------------------- model lokal

    private void addModel(LinearLayout parent, LocalAi.Model m) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(12), 0, dp(4));
        TextView name = text(m.name + "  ·  " + m.sizeText(), 15, C_TEXT);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(name);
        box.addView(text(m.desc, 12, C_SUB));
        TextView st = text("", 12, C_BLUE);
        box.addView(st);
        ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100);
        pb.setVisibility(View.GONE);
        box.addView(pb);
        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        box.addView(btns);
        parent.addView(box);
        modelStatus.put(m.id, st);
        modelProgress.put(m.id, pb);
        modelButtons.put(m.id, btns);
    }

    private String lastModelState = "";

    private void refreshModels() {
        StringBuilder state = new StringBuilder();
        LocalAi.Model active = LocalAi.activeModel(this);
        for (LocalAi.Model m : LocalAi.MODELS) {
            long[] prog = LocalAi.downloadProgress(this, m);
            boolean done = LocalAi.isDownloaded(this, m);
            boolean isActive = active != null && active.id.equals(m.id);
            TextView st = modelStatus.get(m.id);
            ProgressBar pb = modelProgress.get(m.id);
            String key;
            if (prog != null && prog[1] == LocalAi.DL_RUNNING) {
                String extra = "";
                DownloadService.State s0 = DownloadService.STATES.get(m.id);
                if (s0 != null && s0.retries > 0 && prog[2] == 0) extra = " · menyambung ulang…";
                st.setText("Mengunduh… " + prog[0] + "% · " + DownloadService.speedText(prog[2]) + extra);
                pb.setVisibility(View.VISIBLE);
                pb.setProgress((int) prog[0]);
                key = "dl";
            } else if (prog != null) {
                String err = LocalAi.downloadError(m);
                st.setText("Terhenti di " + prog[0] + "%. Tekan Lanjutkan (tidak mulai dari awal)."
                        + (err.isEmpty() ? "" : "\n" + err));
                pb.setVisibility(View.VISIBLE);
                pb.setProgress((int) prog[0]);
                key = "paused";
            } else if (done) {
                st.setText(isActive ? "✓ Terpasang · sedang dipakai" : "✓ Terpasang");
                pb.setVisibility(View.GONE);
                key = isActive ? "active" : "done";
            } else {
                st.setText("Belum diunduh");
                pb.setVisibility(View.GONE);
                key = "none";
            }
            state.append(m.id).append('=').append(key).append(';');
        }
        // tombol hanya dibangun ulang kalau status berubah (supaya bisa ditekan)
        if (!state.toString().equals(lastModelState)) {
            lastModelState = state.toString();
            for (LocalAi.Model m : LocalAi.MODELS) buildModelButtons(m);
        }
    }

    private void askNotifPermission() {
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 8);
        }
    }

    private void buildModelButtons(LocalAi.Model m) {
        LinearLayout btns = modelButtons.get(m.id);
        btns.removeAllViews();
        long[] prog = LocalAi.downloadProgress(this, m);
        boolean done = LocalAi.isDownloaded(this, m);
        LocalAi.Model active = LocalAi.activeModel(this);
        if (prog != null && prog[1] == LocalAi.DL_RUNNING) {
            btns.addView(smallButton("Batal", v -> {
                LocalAi.cancelDownload(this, m);
                lastModelState = "";
            }));
        } else if (prog != null) {
            btns.addView(smallButton("Lanjutkan", v -> {
                askNotifPermission();
                LocalAi.startDownload(this, m);
                lastModelState = "";
            }));
            btns.addView(smallButton("Batal", v -> {
                LocalAi.cancelDownload(this, m);
                lastModelState = "";
            }));
        } else if (done) {
            if (active == null || !active.id.equals(m.id)) {
                btns.addView(smallButton("Pakai", v -> {
                    LocalAi.setActive(this, m.id);
                    lastModelState = "";
                }));
            }
            btns.addView(smallButton("Tes", v -> {
                LocalAi.setActive(this, m.id);
                testOut.setText("⏳ Memuat model dan menguji… (pertama kali bisa 5–20 detik)");
                worker.execute(() -> {
                    String r = new AiRouter(this).test("device");
                    main.post(() -> testOut.setText(r));
                });
                lastModelState = "";
            }));
            btns.addView(smallButton("Hapus", v -> {
                LocalAi.deleteModel(this, m);
                lastModelState = "";
            }));
        } else {
            btns.addView(smallButton("Unduh (" + m.sizeText() + ")", v -> {
                askNotifPermission();
                LocalAi.startDownload(this, m);
                Toast.makeText(this, "Mengunduh " + m.name + "… (boleh tinggalkan aplikasi)", Toast.LENGTH_SHORT).show();
                lastModelState = "";
            }));
        }
    }

    // ---------------------------------------------------------------- simpan & tes

    private void refreshChoice() {
        String choice = AiRouter.choice(prefs);
        for (int i = 0; i < choiceRow.getChildCount(); i++) {
            Button bt = (Button) choiceRow.getChildAt(i);
            String id = (String) bt.getTag();
            bt.setText((id.equals(choice) ? "● " : "○ ") + AiRouter.displayName(id));
        }
    }

    private void save() {
        SharedPreferences.Editor ed = prefs.edit();
        for (String id : AiRouter.CLOUD_IDS) {
            if (keys.containsKey(id)) ed.putString("key_" + id, keys.get(id).getText().toString().trim());
            if (keys2.containsKey(id)) ed.putString("key2_" + id, keys2.get(id).getText().toString().trim());
            if (models.containsKey(id)) ed.putString("model_" + id, models.get(id).getText().toString().trim());
        }
        if (order != null) {
            String o = order.getText().toString().trim();
            ed.putString("order", o.isEmpty() ? AiRouter.DEFAULT_ORDER : o);
        }
        if (gap != null) {
            try {
                int g = Integer.parseInt(gap.getText().toString().trim());
                ed.putInt("bottom_gap", Math.max(0, Math.min(80, g)));
            } catch (NumberFormatException ignored) {
            }
        }
        ed.apply();
    }

    private void runTests() {
        testOut.setText("⏳ Menguji…");
        final AiRouter router = new AiRouter(this);
        worker.execute(() -> {
            StringBuilder sb = new StringBuilder();
            for (String id : router.order()) {
                if (!AiRouter.isConfigured(this, prefs, id)) {
                    sb.append("— ").append(AiRouter.displayName(id)).append(": belum diatur\n");
                    continue;
                }
                final String partial = sb.toString();
                main.post(() -> testOut.setText(partial + "⏳ " + AiRouter.displayName(id) + "…"));
                sb.append(router.test(id)).append('\n');
            }
            final String done = sb.toString();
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

    // ---------------------------------------------------------------- helper UI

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
        TextView h = text(heading, 17, C_BLUE);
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
        e.setHintTextColor(0xFF6B6B6B);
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
        lp.topMargin = dp(6);
        b.setLayoutParams(lp);
        return b;
    }

    private Button smallButton(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(0, dp(4), dp(6), 0);
        b.setLayoutParams(lp);
        return b;
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics()));
    }
}
