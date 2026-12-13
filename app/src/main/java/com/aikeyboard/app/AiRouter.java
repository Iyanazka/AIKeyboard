package com.aikeyboard.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Mengirim pertanyaan ke AI dengan jawaban mengalir (streaming) supaya teks langsung muncul.
 * Mode "Otomatis": kalau satu AI kena limit / kuota habis / error, langsung pindah ke AI berikutnya.
 */
public class AiRouter {

    public static final String PREFS = "ai_keyboard";

    /** Penyedia cloud + "device" (AI yang berjalan di HP). */
    public static final String[] ALL_IDS = {"groq", "gemini", "openai", "claude", "device"};
    public static final String[] CLOUD_IDS = {"groq", "gemini", "openai", "claude"};
    public static final String DEFAULT_ORDER = "groq,gemini,openai,claude,device";

    public static String displayName(String id) {
        switch (id) {
            case "gemini": return "Gemini";
            case "groq": return "Groq";
            case "claude": return "Claude";
            case "openai": return "ChatGPT";
            case "device": return "AI di HP";
            case "auto": return "Otomatis";
            default: return id;
        }
    }

    public static String defaultModel(String id) {
        switch (id) {
            case "gemini": return "gemini-flash-lite-latest";
            case "groq": return "llama-3.3-70b-versatile";
            case "claude": return "claude-haiku-5-5";
            case "openai": return "gpt-4.1-mini";
            default: return "";
        }
    }

    public interface Listener {
        /** Dipanggil saat mulai mencoba satu AI. */
        void onTrying(String provider);

        /** Teks jawaban sejauh ini (terus bertambah). */
        void onText(String provider, String textSoFar);

        /** Selesai. ok=false kalau semua gagal; text berisi pesan error. */
        void onDone(boolean ok, String provider, String text, String notes);
    }

    static class AiException extends Exception {
        final int code;
        final long retryAfterMs;

        AiException(int code, String msg, long retryAfterMs) {
            super(msg);
            this.code = code;
            this.retryAfterMs = retryAfterMs;
        }
    }

    private final Context ctx;
    private final SharedPreferences prefs;
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private volatile HttpURLConnection current;

    public AiRouter(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        this.prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isConfigured(Context ctx, SharedPreferences p, String id) {
        if ("device".equals(id)) return LocalAi.isReady(ctx);
        return !slots(p, id).isEmpty();
    }

    /**
     * Slot API key yang dipakai: 1 dan/atau 2.
     * Mode "2" (bawaan) = pakai kedua key bergantian kalau satu kena limit; mode "1" = hanya satu key.
     */
    public static List<Integer> slots(SharedPreferences p, String id) {
        List<Integer> out = new ArrayList<>();
        boolean k1 = !p.getString("key_" + id, "").trim().isEmpty();
        boolean k2 = !p.getString("key2_" + id, "").trim().isEmpty();
        boolean two = !"1".equals(p.getString("keys_mode_" + id, "2"));
        if (k1) out.add(1);
        if (k2 && (two || !k1)) out.add(2);
        return out;
    }

    public static String slotKey(SharedPreferences p, String id, int slot) {
        return p.getString((slot == 2 ? "key2_" : "key_") + id, "").trim();
    }

    private static String label(String id, int slot) {
        return displayName(id) + (slot == 2 ? " (API 2)" : "");
    }

    public static String choice(SharedPreferences p) {
        return p.getString("choice", "auto");
    }

    public List<String> order() {
        String raw = prefs.getString("order", DEFAULT_ORDER);
        List<String> out = new ArrayList<>();
        for (String s : raw.split("[,\\s]+")) {
            String id = s.trim().toLowerCase(Locale.ROOT);
            if (id.equals("chatgpt")) id = "openai";
            if (id.equals("local") || id.equals("hp")) id = "device";
            for (String known : ALL_IDS) if (known.equals(id) && !out.contains(id)) out.add(id);
        }
        for (String id : ALL_IDS) if (!out.contains(id)) out.add(id);
        return out;
    }

    public void cancel() {
        cancelled.set(true);
        HttpURLConnection c = current;
        if (c != null) {
            try {
                c.disconnect();
            } catch (Exception ignored) {
            }
        }
        LocalAi.stop();
    }

    /** Dipanggil di thread latar belakang. */
    public void ask(String system, String user, Listener l) {
        cancelled.set(false);
        String choice = choice(prefs);
        List<String> candidates = new ArrayList<>();
        if ("auto".equals(choice)) {
            candidates.addAll(order());
        } else {
            candidates.add(choice);
        }

        StringBuilder notes = new StringBuilder();
        long now = System.currentTimeMillis();
        boolean tried = false;
        boolean auto = "auto".equals(choice);

        for (String id : candidates) {
            if (cancelled.get()) break;
            if (!isConfigured(ctx, prefs, id)) {
                if (!auto) notes.append(displayName(id)).append(" belum diatur. ");
                continue;
            }
            if (auto && !isAvailable(prefs, id)) {
                notes.append(displayName(id)).append(" tidak tersedia; ");
                continue;
            }
            List<Integer> slotList = "device".equals(id) ? java.util.Collections.singletonList(1) : slots(prefs, id);
            for (int slot : slotList) {
                if (cancelled.get()) break;
                String coolKey = "cool_" + id + "_" + slot;
                long until = prefs.getLong(coolKey, 0);
                if (until > now && (auto || slotList.size() > 1)) {
                    notes.append(label(id, slot)).append(" istirahat ").append(formatWait((until - now) / 1000)).append("; ");
                    continue;
                }
                tried = true;
                keyOverride = "device".equals(id) ? null : slotKey(prefs, id, slot);
                l.onTrying(id);
                final StringBuilder got = new StringBuilder();
                try {
                    String text = stream(id, system, user, so -> {
                        got.setLength(0);
                        got.append(so);
                        l.onText(id, so);
                        return !cancelled.get();
                    });
                    if (cancelled.get()) {
                        l.onDone(true, id, got.toString(), "dihentikan");
                        return;
                    }
                    if (text == null || text.trim().isEmpty()) throw new AiException(0, "jawaban kosong", 0);
                    prefs.edit().remove(coolKey).apply();
                    l.onDone(true, id, text.trim(), notes.toString() + (slot == 2 ? "pakai API 2" : ""));
                    return;
                } catch (AiException e) {
                    if (cancelled.get()) {
                        l.onDone(true, id, got.toString(), "dihentikan");
                        return;
                    }
                    prefs.edit().putLong(coolKey, System.currentTimeMillis() + cooldownFor(e)).apply();
                    notes.append(label(id, slot)).append(": ").append(shortReason(e)).append("; ");
                    if (got.length() > 20) { // sudah sempat menjawab sebagian: jangan pindah AI
                        l.onDone(true, id, got.toString().trim(), notes.toString());
                        return;
                    }
                } catch (Exception e) {
                    if (cancelled.get()) {
                        l.onDone(true, id, got.toString(), "dihentikan");
                        return;
                    }
                    notes.append(label(id, slot)).append(": ").append(e.getMessage()).append("; ");
                } finally {
                    keyOverride = null;
                }
            }
        }

        if (!tried && notes.length() == 0) {
            l.onDone(false, null, "Belum ada AI yang siap. Buka aplikasi CNLI Keyboard: isi API key (Groq/Gemini gratis) "
                    + "atau unduh model di bagian AI di HP.", "");
        } else {
            l.onDone(false, null, "Tidak ada AI yang bisa menjawab.\n" + notes, notes.toString());
        }
    }

    /** Tes satu penyedia, semua API key-nya (untuk halaman pengaturan). */
    public String test(String id) {
        if ("device".equals(id)) return testSlot(id, 1);
        StringBuilder sb = new StringBuilder();
        for (int slot : slots(prefs, id)) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(testSlot(id, slot));
        }
        return sb.length() == 0 ? "— " + displayName(id) + ": belum diatur" : sb.toString();
    }

    public String testSlot(String id, int slot) {
        keyOverride = "device".equals(id) ? null : slotKey(prefs, id, slot);
        try {
            long t0 = System.currentTimeMillis();
            String t = stream(id, "Jawab sangat singkat.", "Balas hanya dengan kata: OK", null);
            prefs.edit().remove("cool_" + id + "_" + slot).apply();
            long ms = System.currentTimeMillis() - t0;
            return "✅ " + label(id, slot) + " (" + ms + " ms): " + truncate(t == null ? "" : t.trim(), 40);
        } catch (AiException e) {
            return "❌ " + label(id, slot) + ": " + shortReason(e) + " — " + truncate(e.getMessage(), 160);
        } catch (Exception e) {
            return "❌ " + label(id, slot) + ": " + truncate(String.valueOf(e.getMessage()), 160);
        } finally {
            keyOverride = null;
        }
    }

    public void clearCooldowns() {
        SharedPreferences.Editor ed = prefs.edit();
        for (String id : ALL_IDS) {
            ed.remove("cool_" + id);
            ed.remove("cool_" + id + "_1");
            ed.remove("cool_" + id + "_2");
        }
        ed.apply();
    }

    // ---------------------------------------------------------------- cek ketersediaan & daftar model

    public static final long CHECK_TTL = 10 * 60_000L;

    /** Tersedia = belum pernah dicek, atau hasil cek terakhir OK. */
    public static boolean isAvailable(SharedPreferences p, String id) {
        if ("device".equals(id)) return true;
        return !p.getString("avail_" + id, "").startsWith("bad");
    }

    /** Teks status singkat untuk ditampilkan. */
    public static String availText(Context ctx, SharedPreferences p, String id) {
        if (!isConfigured(ctx, p, id)) return "belum diatur";
        if ("device".equals(id)) return "siap";
        String a = p.getString("avail_" + id, "");
        if (a.isEmpty()) return "belum dicek";
        if (a.startsWith("bad:")) return a.substring(4);
        return "tersedia";
    }

    public static List<String> cachedModels(SharedPreferences p, String id) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(p.getString("models_" + id, "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (Exception ignored) {
        }
        return out;
    }

    public String currentModel(String id) {
        return model(id);
    }

    public void setModel(String id, String m) {
        prefs.edit().putString("model_" + id, m).apply();
    }

    /** Cek semua AI online yang sudah diisi key-nya (di thread latar belakang). */
    public void checkAll(boolean force) {
        long now = System.currentTimeMillis();
        for (String id : CLOUD_IDS) {
            if (!isConfigured(ctx, prefs, id)) continue;
            if (!force && now - prefs.getLong("avail_time_" + id, 0) < CHECK_TTL) continue;
            checkProvider(id);
        }
    }

    /** Cek satu AI: apakah API key berlaku, dan model apa saja yang tersedia. */
    public String checkProvider(String id) {
        SharedPreferences.Editor ed = prefs.edit();
        ed.putLong("avail_time_" + id, System.currentTimeMillis());
        try {
            List<String> models = null;
            AiException last = null;
            StringBuilder perKey = new StringBuilder();
            for (int slot : slots(prefs, id)) {
                keyOverride = slotKey(prefs, id, slot);
                try {
                    List<String> ms = fetchModels(id);
                    if (models == null) models = ms;
                    perKey.append(slot == 1 ? " · API 1 OK" : " · API 2 OK");
                } catch (AiException e) {
                    if (e.code == 429 && models == null) models = cachedModels(prefs, id);
                    last = e;
                    perKey.append(slot == 1 ? " · API 1 " : " · API 2 ").append(shortReason(e));
                } finally {
                    keyOverride = null;
                }
            }
            if (models == null) throw last != null ? last : new AiException(0, "belum ada API key", 0);
            lastCheckDetail = perKey.toString();
            JSONArray a = new JSONArray();
            for (String m : models) a.put(m);
            ed.putString("models_" + id, a.toString());
            ed.putString("avail_" + id, "ok");
            String cur = model(id);
            if (!models.isEmpty() && !models.contains(cur)) {
                ed.putString("model_" + id, pickDefault(id, models));
            }
            ed.apply();
            return "✅ " + displayName(id) + ": tersedia, " + models.size() + " model" + lastCheckDetail;
        } catch (AiException e) {
            String why = shortReason(e);
            // limit habis berarti key-nya tetap berlaku
            ed.putString("avail_" + id, e.code == 429 ? "ok" : "bad:" + why);
            ed.apply();
            return "❌ " + displayName(id) + ": " + why;
        } catch (Exception e) {
            ed.putString("avail_" + id, "bad:error");
            ed.apply();
            return "❌ " + displayName(id) + ": " + e.getMessage();
        }
    }

    private static String pickDefault(String id, List<String> models) {
        String[] pref;
        switch (id) {
            case "groq": pref = new String[]{"llama-3.3-70b-versatile", "openai/gpt-oss-120b", "llama-3.1-8b-instant"}; break;
            case "gemini": pref = new String[]{"gemini-flash-lite-latest", "gemini-flash-latest", "gemini-2.5-flash-lite", "gemini-2.5-flash"}; break;
            case "openai": pref = new String[]{"gpt-4.1-mini", "gpt-5-mini", "gpt-4o-mini", "gpt-5-nano"}; break;
            case "claude": pref = new String[]{"claude-haiku-5-5", "claude-haiku-4-5", "claude-3-5-haiku-latest"}; break;
            default: pref = new String[0];
        }
        for (String p : pref) if (models.contains(p)) return p;
        for (String m : models) if (m.contains("mini") || m.contains("flash") || m.contains("haiku") || m.contains("instant")) return m;
        return models.get(0);
    }

    public List<String> fetchModels(String id) throws Exception {
        List<String> out = new ArrayList<>();
        switch (id) {
            case "groq": {
                JSONObject j = get("https://api.groq.com/openai/v1/models", new String[][]{{"Authorization", "Bearer " + key("groq")}});
                JSONArray d = j.optJSONArray("data");
                for (int i = 0; d != null && i < d.length(); i++) {
                    JSONObject m = d.getJSONObject(i);
                    String mid = m.optString("id");
                    String low = mid.toLowerCase(Locale.ROOT);
                    if (!m.optBoolean("active", true)) continue;
                    if (low.contains("whisper") || low.contains("guard") || low.contains("tts") || low.contains("playai")
                            || low.contains("orpheus") || low.contains("embed") || low.contains("compound")
                            || low.contains("distil") || low.contains("prompt")) continue;
                    out.add(mid);
                }
                break;
            }
            case "openai": {
                JSONObject j = get("https://api.openai.com/v1/models", new String[][]{{"Authorization", "Bearer " + key("openai")}});
                JSONArray d = j.optJSONArray("data");
                for (int i = 0; d != null && i < d.length(); i++) {
                    String mid = d.getJSONObject(i).optString("id");
                    String low = mid.toLowerCase(Locale.ROOT);
                    boolean chat = low.startsWith("gpt-") || low.startsWith("o3") || low.startsWith("o4") || low.startsWith("chatgpt");
                    if (!chat) continue;
                    if (low.contains("audio") || low.contains("realtime") || low.contains("tts") || low.contains("transcribe")
                            || low.contains("image") || low.contains("search") || low.contains("instruct")
                            || low.contains("codex") || low.matches(".*-\\d{4}-\\d{2}-\\d{2}$")) continue;
                    out.add(mid);
                }
                break;
            }
            case "gemini": {
                JSONObject j = get("https://generativelanguage.googleapis.com/v1beta/models?pageSize=200",
                        new String[][]{{"x-goog-api-key", key("gemini")}});
                JSONArray d = j.optJSONArray("models");
                for (int i = 0; d != null && i < d.length(); i++) {
                    JSONObject m = d.getJSONObject(i);
                    String name = m.optString("name").replace("models/", "");
                    String low = name.toLowerCase(Locale.ROOT);
                    JSONArray meth = m.optJSONArray("supportedGenerationMethods");
                    boolean gen = meth != null && meth.toString().contains("generateContent");
                    if (!gen || !low.startsWith("gemini")) continue;
                    if (low.contains("tts") || low.contains("image") || low.contains("embedding") || low.contains("live")
                            || low.contains("audio") || low.contains("robotics") || low.contains("computer-use")) continue;
                    out.add(name);
                }
                break;
            }
            case "claude": {
                JSONObject j = get("https://api.anthropic.com/v1/models?limit=100", new String[][]{
                        {"x-api-key", key("claude")}, {"anthropic-version", "2023-06-01"}});
                JSONArray d = j.optJSONArray("data");
                for (int i = 0; d != null && i < d.length(); i++) out.add(d.getJSONObject(i).optString("id"));
                break;
            }
            default:
                throw new AiException(0, "tidak ada daftar model", 0);
        }
        Collections.sort(out);
        return out;
    }

    private JSONObject get(String url, String[][] headers) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8_000);
        c.setReadTimeout(12_000);
        for (String[] h : headers) c.setRequestProperty(h[0], h[1]);
        try {
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String text = in == null ? "" : readAll(in);
            if (code >= 400) throw new AiException(code, "HTTP " + code + ": " + errorMessage(text), 0);
            return new JSONObject(text);
        } catch (SocketTimeoutException e) {
            throw new AiException(-1, "waktu habis", 0);
        } catch (java.io.IOException e) {
            throw new AiException(-1, "jaringan: " + e.getMessage(), 0);
        } finally {
            c.disconnect();
        }
    }

    // ---------------------------------------------------------------- aturan limit

    private static long cooldownFor(AiException e) {
        String m = String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT);
        boolean quota = m.contains("quota") || m.contains("resource_exhausted") || m.contains("insufficient")
                || m.contains("credit") || m.contains("billing") || m.contains("per day") || m.contains("daily");
        if (e.code == 429 || e.code == 529 || quota) {
            if (e.retryAfterMs > 0) return Math.min(e.retryAfterMs, 6 * 3600_000L);
            return quota ? 30 * 60_000L : 60_000L;
        }
        if (e.code == 401 || e.code == 403) return 10 * 60_000L;
        if (e.code == 404 || e.code == 400) return 5 * 60_000L;
        return 15_000L;
    }

    private static String shortReason(AiException e) {
        String m = String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT);
        if (e.code == 429 || m.contains("quota") || m.contains("resource_exhausted")) return "limit habis";
        if (e.code == 401 || e.code == 403) return "API key ditolak";
        if (e.code == 404) return "model tidak ditemukan";
        if (e.code == 400) return "permintaan ditolak (cek nama model)";
        if (e.code == 529 || e.code >= 500) return "server sibuk";
        if (e.code == -1) return "tidak ada internet / tidak bisa terhubung";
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

    interface Sink {
        boolean accept(String textSoFar);
    }

    private String model(String id) {
        String m = prefs.getString("model_" + id, "").trim();
        return m.isEmpty() ? defaultModel(id) : m;
    }

    private volatile String keyOverride = null;
    private String lastCheckDetail = "";

    private String key(String id) {
        if (keyOverride != null) return keyOverride;
        for (int slot : slots(prefs, id)) return slotKey(prefs, id, slot);
        return prefs.getString("key_" + id, "").trim();
    }

    private static final int MAX_TOKENS = 900;

    private String stream(String id, String system, String user, Sink sink) throws Exception {
        switch (id) {
            case "device": {
                try {
                    return LocalAi.generate(ctx, system, user, 700, so -> sink == null || sink.accept(so));
                } catch (Exception e) {
                    throw new AiException(0, e.getMessage(), 0);
                }
            }
            case "gemini": return streamGemini(system, user, sink);
            case "claude": return streamClaude(system, user, sink);
            case "groq": return streamOpenAi("https://api.groq.com/openai/v1", key("groq"), model("groq"), system, user, sink);
            case "openai": return streamOpenAi("https://api.openai.com/v1", key("openai"), model("openai"), system, user, sink);
            default: throw new AiException(0, "penyedia tidak dikenal", 0);
        }
    }

    private String streamGemini(String system, String user, Sink sink) throws Exception {
        String url = "https://generativelanguage.googleapis.com/v1beta/models/"
                + URLEncoder.encode(model("gemini"), "UTF-8") + ":streamGenerateContent?alt=sse";
        JSONObject body = new JSONObject();
        body.put("systemInstruction", new JSONObject().put("parts",
                new JSONArray().put(new JSONObject().put("text", system))));
        body.put("contents", new JSONArray().put(new JSONObject()
                .put("role", "user")
                .put("parts", new JSONArray().put(new JSONObject().put("text", user)))));
        body.put("generationConfig", new JSONObject().put("maxOutputTokens", MAX_TOKENS));

        final StringBuilder sb = new StringBuilder();
        sse(url, body, new String[][]{{"x-goog-api-key", key("gemini")}}, data -> {
            JSONObject j = new JSONObject(data);
            JSONArray cands = j.optJSONArray("candidates");
            if (cands == null || cands.length() == 0) return true;
            JSONObject content = cands.getJSONObject(0).optJSONObject("content");
            if (content == null) return true;
            JSONArray parts = content.optJSONArray("parts");
            if (parts == null) return true;
            for (int i = 0; i < parts.length(); i++) {
                JSONObject p = parts.getJSONObject(i);
                if (p.optBoolean("thought", false)) continue;
                sb.append(p.optString("text", ""));
            }
            return sink == null || sink.accept(sb.toString());
        });
        return sb.toString();
    }

    private String streamClaude(String system, String user, Sink sink) throws Exception {
        JSONObject body = new JSONObject();
        body.put("model", model("claude"));
        body.put("max_tokens", MAX_TOKENS);
        body.put("stream", true);
        body.put("system", system);
        body.put("messages", new JSONArray().put(new JSONObject().put("role", "user").put("content", user)));

        final StringBuilder sb = new StringBuilder();
        sse("https://api.anthropic.com/v1/messages", body, new String[][]{
                {"x-api-key", key("claude")},
                {"anthropic-version", "2023-06-01"}}, data -> {
            JSONObject j = new JSONObject(data);
            String type = j.optString("type");
            if ("content_block_delta".equals(type)) {
                JSONObject d = j.optJSONObject("delta");
                if (d != null && "text_delta".equals(d.optString("type"))) {
                    sb.append(d.optString("text", ""));
                    return sink == null || sink.accept(sb.toString());
                }
            } else if ("error".equals(type)) {
                JSONObject e = j.optJSONObject("error");
                String msg = e == null ? "error" : e.optString("type") + " " + e.optString("message");
                throw new AiException(msg.contains("overloaded") ? 529 : 0, msg, 0);
            }
            return true;
        });
        return sb.toString();
    }

    private String streamOpenAi(String base, String apiKey, String model, String system, String user,
                                Sink sink) throws Exception {
        JSONObject body = new JSONObject();
        body.put("model", model);
        body.put("stream", true);
        boolean openai = base.contains("api.openai.com");
        String ml = model.toLowerCase(Locale.ROOT);
        boolean reasoning = openai && (ml.startsWith("gpt-5") || ml.startsWith("o3") || ml.startsWith("o4"));
        if (openai) {
            // model OpenAI baru memakai max_completion_tokens; model "berpikir" diberi usaha rendah agar cepat
            body.put("max_completion_tokens", reasoning ? 3000 : MAX_TOKENS);
            if (reasoning) body.put("reasoning_effort", "low");
        } else {
            body.put("max_tokens", MAX_TOKENS);
        }
        body.put("messages", new JSONArray()
                .put(new JSONObject().put("role", "system").put("content", system))
                .put(new JSONObject().put("role", "user").put("content", user)));

        final StringBuilder sb = new StringBuilder();
        sse(base + "/chat/completions", body, new String[][]{{"Authorization", "Bearer " + apiKey}}, data -> {
            JSONObject j = new JSONObject(data);
            JSONArray choices = j.optJSONArray("choices");
            if (choices == null || choices.length() == 0) return true;
            JSONObject delta = choices.getJSONObject(0).optJSONObject("delta");
            if (delta == null) return true;
            Object c = delta.opt("content");
            if (c instanceof String) {
                sb.append((String) c);
                return sink == null || sink.accept(sb.toString());
            }
            return true;
        });
        return sb.toString();
    }

    // ---------------------------------------------------------------- HTTP + SSE

    interface DataHandler {
        /** @return false untuk berhenti membaca. */
        boolean onData(String data) throws Exception;
    }

    private void sse(String url, JSONObject body, String[][] headers, DataHandler h) throws Exception {
        HttpURLConnection c;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
        } catch (Exception e) {
            throw new AiException(-1, "URL tidak valid", 0);
        }
        current = c;
        c.setRequestMethod("POST");
        c.setConnectTimeout(10_000);
        c.setReadTimeout(45_000);
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        c.setRequestProperty("Accept", "text/event-stream");
        for (String[] hh : headers) c.setRequestProperty(hh[0], hh[1]);

        try {
            byte[] out = body.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = c.getOutputStream()) {
                os.write(out);
            }
            int code = c.getResponseCode();
            if (code >= 400) {
                String ra = c.getHeaderField("Retry-After");
                InputStream es = c.getErrorStream();
                String text = es == null ? "" : readAll(es);
                long retry = 0;
                if (ra != null) {
                    try {
                        retry = (long) (Double.parseDouble(ra.trim()) * 1000);
                    } catch (NumberFormatException ignored) {
                    }
                }
                throw new AiException(code, "HTTP " + code + ": " + errorMessage(text), retry);
            }
            try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (cancelled.get()) break;
                    if (!line.startsWith("data:")) continue;
                    String data = line.substring(5).trim();
                    if (data.isEmpty()) continue;
                    if (data.equals("[DONE]")) break;
                    try {
                        if (!h.onData(data)) break;
                    } catch (AiException e) {
                        throw e;
                    } catch (Exception ignored) {
                        // potongan yang tidak bisa dibaca dilewati
                    }
                }
            }
        } catch (SocketTimeoutException e) {
            throw new AiException(-1, "waktu habis", 0);
        } catch (java.io.IOException e) {
            if (cancelled.get()) return;
            throw new AiException(-1, "jaringan: " + e.getMessage(), 0);
        } finally {
            current = null;
            c.disconnect();
        }
    }

    private static String errorMessage(String text) {
        try {
            JSONObject j = new JSONObject(text);
            Object err = j.opt("error");
            if (err instanceof JSONObject) {
                JSONObject eo = (JSONObject) err;
                return (eo.optString("message", text) + " " + eo.optString("status", "") + " " + eo.optString("type", "")).trim();
            }
            if (err instanceof String) return (String) err;
        } catch (Exception ignored) {
        }
        return truncate(text, 200);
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
