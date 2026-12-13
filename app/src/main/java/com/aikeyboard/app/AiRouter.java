package com.aikeyboard.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Mengirim prompt ke beberapa penyedia AI secara berurutan.
 * Kalau satu penyedia kena limit / kuota habis / error, otomatis pindah ke penyedia berikutnya
 * dan penyedia yang gagal "diistirahatkan" (cooldown) sementara.
 */
public class AiRouter {

    public static final String PREFS = "ai_keyboard";

    public static final String[] ALL_IDS = {"gemini", "groq", "claude", "openai", "local"};

    public static String displayName(String id) {
        switch (id) {
            case "gemini": return "Gemini";
            case "groq": return "Groq";
            case "claude": return "Claude";
            case "openai": return "ChatGPT";
            case "local": return "AI Lokal";
            default: return id;
        }
    }

    public static String defaultModel(String id) {
        switch (id) {
            case "gemini": return "gemini-flash-latest";
            case "groq": return "llama-3.3-70b-versatile";
            case "claude": return "claude-haiku-5-5";
            case "openai": return "gpt-5-mini";
            case "local": return "qwen2.5:1.5b";
            default: return "";
        }
    }

    public static final String DEFAULT_LOCAL_URL = "http://127.0.0.1:11434/v1";
    public static final String DEFAULT_ORDER = "gemini,groq,claude,openai,local";

    /** Hasil dari satu permintaan. */
    public static class Result {
        public final boolean ok;
        public final String text;
        public final String provider;
        public final String notes;

        Result(boolean ok, String text, String provider, String notes) {
            this.ok = ok;
            this.text = text;
            this.provider = provider;
            this.notes = notes;
        }
    }

    /** Error dari penyedia AI, membawa kode HTTP supaya bisa dibedakan limit vs error lain. */
    static class AiException extends Exception {
        final int code;
        final long retryAfterMs;

        AiException(int code, String msg, long retryAfterMs) {
            super(msg);
            this.code = code;
            this.retryAfterMs = retryAfterMs;
        }
    }

    private final SharedPreferences prefs;

    public AiRouter(Context ctx) {
        this.prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isEnabled(SharedPreferences p, String id) {
        return p.getBoolean("en_" + id, !"local".equals(id));
    }

    public static boolean isConfigured(SharedPreferences p, String id) {
        if ("local".equals(id)) {
            return !p.getString("url_local", DEFAULT_LOCAL_URL).trim().isEmpty();
        }
        return !p.getString("key_" + id, "").trim().isEmpty();
    }

    public List<String> order() {
        String raw = prefs.getString("order", DEFAULT_ORDER);
        List<String> out = new ArrayList<>();
        for (String s : raw.split("[,\\s]+")) {
            String id = s.trim().toLowerCase(Locale.ROOT);
            if (id.equals("chatgpt")) id = "openai";
            for (String known : ALL_IDS) {
                if (known.equals(id) && !out.contains(id)) out.add(id);
            }
        }
        // penyedia yang tidak disebut di urutan tetap ditaruh di belakang
        for (String id : ALL_IDS) if (!out.contains(id)) out.add(id);
        return out;
    }

    /** Dipanggil dari thread latar belakang. */
    public Result ask(String system, String user) {
        StringBuilder notes = new StringBuilder();
        long now = System.currentTimeMillis();
        boolean triedAny = false;

        for (String id : order()) {
            if (!isEnabled(prefs, id) || !isConfigured(prefs, id)) continue;

            long until = prefs.getLong("cool_" + id, 0);
            if (until > now) {
                long sec = (until - now) / 1000;
                notes.append(displayName(id)).append(" istirahat ").append(formatWait(sec)).append("; ");
                continue;
            }

            triedAny = true;
            try {
                String text = callProvider(id, system, user);
                if (text == null || text.trim().isEmpty()) {
                    throw new AiException(0, "jawaban kosong", 0);
                }
                prefs.edit().remove("cool_" + id).apply();
                return new Result(true, text.trim(), id, notes.toString());
            } catch (AiException e) {
                long cool = cooldownFor(e);
                prefs.edit().putLong("cool_" + id, System.currentTimeMillis() + cool).apply();
                notes.append(displayName(id)).append(": ").append(shortReason(e)).append("; ");
            } catch (Exception e) {
                prefs.edit().putLong("cool_" + id, System.currentTimeMillis() + 20_000).apply();
                notes.append(displayName(id)).append(": ").append(e.getClass().getSimpleName()).append("; ");
            }
        }

        if (!triedAny && notes.length() == 0) {
            return new Result(false,
                    "Belum ada AI yang aktif. Buka aplikasi AI Keyboard lalu isi minimal satu API key.",
                    null, "");
        }
        return new Result(false, "Semua AI sedang tidak bisa dipakai.\n" + notes, null, notes.toString());
    }

    /** Uji satu penyedia saja (untuk tombol Tes di pengaturan). Mengabaikan cooldown. */
    public String test(String id) {
        try {
            String t = callProvider(id, "Jawab sangat singkat.", "Balas hanya dengan kata: OK");
            prefs.edit().remove("cool_" + id).apply();
            return "✅ " + displayName(id) + ": " + (t == null ? "" : t.trim());
        } catch (AiException e) {
            return "❌ " + displayName(id) + ": " + shortReason(e) + " — " + truncate(e.getMessage(), 160);
        } catch (Exception e) {
            return "❌ " + displayName(id) + ": " + e.getClass().getSimpleName() + " " + truncate(String.valueOf(e.getMessage()), 120);
        }
    }

    public void clearCooldowns() {
        SharedPreferences.Editor ed = prefs.edit();
        for (String id : ALL_IDS) ed.remove("cool_" + id);
        ed.apply();
    }

    // ---------------------------------------------------------------- aturan limit

    private static long cooldownFor(AiException e) {
        String m = String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT);
        boolean quota = m.contains("quota") || m.contains("resource_exhausted") || m.contains("insufficient")
                || m.contains("credit") || m.contains("billing") || m.contains("per day") || m.contains("daily");
        if (e.code == 429 || e.code == 529 || quota) {
            if (e.retryAfterMs > 0) return Math.min(e.retryAfterMs, 6 * 3600_000L);
            return quota ? 30 * 60_000L : 60_000L;   // kuota habis: 30 menit; rate limit: 1 menit
        }
        if (e.code == 401 || e.code == 403) return 10 * 60_000L; // API key salah / tidak diizinkan
        if (e.code == 404 || e.code == 400) return 5 * 60_000L;  // nama model salah
        return 20_000L;                                          // server sibuk / jaringan
    }

    private static String shortReason(AiException e) {
        String m = String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT);
        if (e.code == 429 || m.contains("quota") || m.contains("resource_exhausted")) return "limit habis";
        if (e.code == 401 || e.code == 403) return "API key ditolak";
        if (e.code == 404) return "model tidak ditemukan";
        if (e.code == 400) return "permintaan ditolak (cek nama model)";
        if (e.code == 529 || e.code >= 500) return "server sibuk";
        if (e.code == -1) return "tidak bisa terhubung";
        return truncate(e.getMessage(), 60);
    }

    private static String formatWait(long sec) {
        if (sec >= 3600) return (sec / 3600) + " jam";
        if (sec >= 60) return (sec / 60) + " mnt";
        return sec + " dtk";
    }

    private static String truncate(String s, int n) {
        if (s == null) return "";
        return s.length() <= n ? s : s.substring(0, n) + "…";
    }

    // ---------------------------------------------------------------- penyedia

    private String model(String id) {
        String m = prefs.getString("model_" + id, "").trim();
        return m.isEmpty() ? defaultModel(id) : m;
    }

    private String key(String id) {
        return prefs.getString("key_" + id, "").trim();
    }

    private String callProvider(String id, String system, String user) throws Exception {
        switch (id) {
            case "gemini": return callGemini(system, user);
            case "claude": return callClaude(system, user);
            case "groq": return callOpenAiCompat("https://api.groq.com/openai/v1", key("groq"), model("groq"), system, user, true);
            case "openai": return callOpenAiCompat("https://api.openai.com/v1", key("openai"), model("openai"), system, user, false);
            case "local": {
                String base = prefs.getString("url_local", DEFAULT_LOCAL_URL).trim();
                return callOpenAiCompat(base, key("local"), model("local"), system, user, true);
            }
            default: throw new AiException(0, "penyedia tidak dikenal", 0);
        }
    }

    private String callGemini(String system, String user) throws Exception {
        String url = "https://generativelanguage.googleapis.com/v1beta/models/"
                + URLEncoder.encode(model("gemini"), "UTF-8") + ":generateContent";
        JSONObject body = new JSONObject();
        body.put("systemInstruction", new JSONObject().put("parts",
                new JSONArray().put(new JSONObject().put("text", system))));
        body.put("contents", new JSONArray().put(new JSONObject()
                .put("role", "user")
                .put("parts", new JSONArray().put(new JSONObject().put("text", user)))));

        JSONObject res = post(url, body, new String[][]{{"x-goog-api-key", key("gemini")}});
        JSONArray cands = res.optJSONArray("candidates");
        if (cands == null || cands.length() == 0) {
            JSONObject fb = res.optJSONObject("promptFeedback");
            throw new AiException(0, "tidak ada jawaban" + (fb != null ? " (" + fb.optString("blockReason") + ")" : ""), 0);
        }
        JSONObject content = cands.getJSONObject(0).optJSONObject("content");
        StringBuilder sb = new StringBuilder();
        if (content != null) {
            JSONArray parts = content.optJSONArray("parts");
            if (parts != null) {
                for (int i = 0; i < parts.length(); i++) {
                    JSONObject p = parts.getJSONObject(i);
                    if (p.optBoolean("thought", false)) continue;
                    sb.append(p.optString("text", ""));
                }
            }
        }
        return sb.toString();
    }

    private String callClaude(String system, String user) throws Exception {
        JSONObject body = new JSONObject();
        body.put("model", model("claude"));
        body.put("max_tokens", 1024);
        body.put("system", system);
        body.put("messages", new JSONArray().put(new JSONObject().put("role", "user").put("content", user)));

        JSONObject res = post("https://api.anthropic.com/v1/messages", body, new String[][]{
                {"x-api-key", key("claude")},
                {"anthropic-version", "2023-06-01"}});
        JSONArray content = res.optJSONArray("content");
        StringBuilder sb = new StringBuilder();
        if (content != null) {
            for (int i = 0; i < content.length(); i++) {
                JSONObject c = content.getJSONObject(i);
                if ("text".equals(c.optString("type"))) sb.append(c.optString("text", ""));
            }
        }
        return sb.toString();
    }

    private String callOpenAiCompat(String base, String apiKey, String model, String system, String user,
                                    boolean sendMaxTokens) throws Exception {
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        JSONObject body = new JSONObject();
        body.put("model", model);
        if (sendMaxTokens) body.put("max_tokens", 1024);
        body.put("messages", new JSONArray()
                .put(new JSONObject().put("role", "system").put("content", system))
                .put(new JSONObject().put("role", "user").put("content", user)));

        String[][] headers = apiKey.isEmpty()
                ? new String[0][]
                : new String[][]{{"Authorization", "Bearer " + apiKey}};
        JSONObject res = post(base + "/chat/completions", body, headers);
        JSONArray choices = res.optJSONArray("choices");
        if (choices == null || choices.length() == 0) throw new AiException(0, "tidak ada jawaban", 0);
        JSONObject msg = choices.getJSONObject(0).optJSONObject("message");
        String text = msg == null ? "" : msg.optString("content", "");
        // beberapa model lokal menaruh proses berpikir di <think>...</think>
        return text.replaceAll("(?s)<think>.*?</think>", "").trim();
    }

    // ---------------------------------------------------------------- HTTP

    private static JSONObject post(String url, JSONObject body, String[][] headers) throws Exception {
        HttpURLConnection c;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
        } catch (Exception e) {
            throw new AiException(-1, "URL tidak valid: " + url, 0);
        }
        c.setRequestMethod("POST");
        c.setConnectTimeout(15_000);
        c.setReadTimeout(60_000);
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        c.setRequestProperty("Accept", "application/json");
        for (String[] h : headers) c.setRequestProperty(h[0], h[1]);

        int code;
        String text;
        String ra = null;
        try {
            byte[] out = body.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = c.getOutputStream()) {
                os.write(out);
            }
            code = c.getResponseCode();
            ra = c.getHeaderField("Retry-After");
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            text = in == null ? "" : readAll(in);
        } catch (SocketTimeoutException e) {
            throw new AiException(-1, "waktu habis menunggu jawaban", 0);
        } catch (java.io.IOException e) {
            throw new AiException(-1, "jaringan: " + e.getMessage(), 0);
        } finally {
            c.disconnect();
        }

        if (code >= 400) {
            long retry = 0;
            if (ra != null) {
                try {
                    retry = (long) (Double.parseDouble(ra.trim()) * 1000);
                } catch (NumberFormatException ignored) {
                }
            }
            String msg = text;
            try {
                JSONObject j = new JSONObject(text);
                Object err = j.opt("error");
                if (err instanceof JSONObject) {
                    JSONObject eo = (JSONObject) err;
                    msg = eo.optString("message", text) + " " + eo.optString("status", "") + " " + eo.optString("type", "");
                } else if (err instanceof String) {
                    msg = (String) err;
                }
            } catch (Exception ignored) {
            }
            throw new AiException(code, "HTTP " + code + ": " + msg.trim(), retry);
        }
        try {
            return new JSONObject(text);
        } catch (Exception e) {
            throw new AiException(0, "jawaban bukan JSON: " + truncate(text, 80), 0);
        }
    }

    private static String readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        return bo.toString("UTF-8");
    }
}
