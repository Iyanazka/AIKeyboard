package com.aikeyboard.app;

import android.app.DownloadManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;

/**
 * AI yang berjalan langsung di HP (offline) memakai llama.cpp.
 * Model diunduh dari dalam aplikasi, tidak perlu Termux.
 */
public final class LocalAi {

    public static final class Model {
        public final String id, name, desc, url, file;
        public final long size;

        Model(String id, String name, String desc, String url, String file, long size) {
            this.id = id;
            this.name = name;
            this.desc = desc;
            this.url = url;
            this.file = file;
            this.size = size;
        }

        public String sizeText() {
            return size >= 1_000_000_000L
                    ? String.format(java.util.Locale.US, "%.1f GB", size / 1e9)
                    : (size / 1_000_000L) + " MB";
        }
    }

    private static final String HF = "https://huggingface.co/";

    public static final Model[] MODELS = {
            new Model("qwen05", "Qwen2.5 0.5B (super cepat)",
                    "Paling ringan & cepat. Cocok untuk HP RAM 3–4 GB. Jawaban lebih sederhana.",
                    HF + "Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_0.gguf?download=true",
                    "qwen2.5-0.5b-instruct-q4_0.gguf", 428_730_208L),
            new Model("gemma1b", "Gemma 3 1B (cepat)",
                    "Buatan Google. Cepat dan cukup pintar untuk tugas sekolah. RAM 4 GB+.",
                    HF + "unsloth/gemma-3-1b-it-GGUF/resolve/main/gemma-3-1b-it-Q4_0.gguf?download=true",
                    "gemma-3-1b-it-Q4_0.gguf", 721_918_496L),
            new Model("qwen15", "Qwen2.5 1.5B (disarankan)",
                    "Seimbang: cukup cepat dan bagus untuk matematika & tugas. RAM 4–6 GB.",
                    HF + "Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_0.gguf?download=true",
                    "qwen2.5-1.5b-instruct-q4_0.gguf", 1_066_227_232L),
            new Model("qwen3b", "Qwen2.5 3B (paling pintar)",
                    "Jawaban paling bagus tapi lebih lambat. Butuh HP RAM 8 GB+.",
                    HF + "Qwen/Qwen2.5-3B-Instruct-GGUF/resolve/main/qwen2.5-3b-instruct-q4_0.gguf?download=true",
                    "qwen2.5-3b-instruct-q4_0.gguf", 1_997_879_712L),
    };

    public static Model find(String id) {
        for (Model m : MODELS) if (m.id.equals(id)) return m;
        return null;
    }

    // ------------------------------------------------------------------ file & unduhan

    public static File modelDir(Context ctx) {
        File d = new File(ctx.getExternalFilesDir(null), "models");
        if (!d.exists()) //noinspection ResultOfMethodCallIgnored
            d.mkdirs();
        return d;
    }

    public static File modelFile(Context ctx, Model m) {
        return new File(modelDir(ctx), m.file);
    }

    public static boolean isDownloaded(Context ctx, Model m) {
        if (downloadId(ctx, m) >= 0) downloadProgress(ctx, m);   // bereskan status unduhan yang sudah selesai
        File f = modelFile(ctx, m);
        return f.exists() && f.length() >= m.size * 0.98 && downloadId(ctx, m) < 0;
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(AiRouter.PREFS, Context.MODE_PRIVATE);
    }

    public static long downloadId(Context ctx, Model m) {
        return prefs(ctx).getLong("dl_" + m.id, -1);
    }

    public static void startDownload(Context ctx, Model m) {
        File f = modelFile(ctx, m);
        if (f.exists()) //noinspection ResultOfMethodCallIgnored
            f.delete();
        DownloadManager dm = (DownloadManager) ctx.getSystemService(Context.DOWNLOAD_SERVICE);
        DownloadManager.Request r = new DownloadManager.Request(Uri.parse(m.url));
        r.setTitle("Model AI: " + m.name);
        r.setDescription("CNLI Keyboard sedang mengunduh model AI");
        r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
        r.setDestinationInExternalFilesDir(ctx, "models", m.file);
        long id = dm.enqueue(r);
        prefs(ctx).edit().putLong("dl_" + m.id, id).apply();
    }

    public static void cancelDownload(Context ctx, Model m) {
        long id = downloadId(ctx, m);
        if (id >= 0) {
            DownloadManager dm = (DownloadManager) ctx.getSystemService(Context.DOWNLOAD_SERVICE);
            dm.remove(id);
        }
        prefs(ctx).edit().remove("dl_" + m.id).apply();
        File f = modelFile(ctx, m);
        if (f.exists()) //noinspection ResultOfMethodCallIgnored
            f.delete();
    }

    public static void deleteModel(Context ctx, Model m) {
        synchronized (LOCK) {
            if (m.id.equals(loadedId)) {
                LlamaNative.unload();
                loadedId = null;
            }
        }
        cancelDownload(ctx, m);
    }

    /**
     * Status unduhan: [persen 0..100, status DownloadManager] atau null kalau tidak sedang mengunduh.
     * Sekaligus membereskan status kalau unduhan sudah selesai/gagal.
     */
    public static int[] downloadProgress(Context ctx, Model m) {
        long id = downloadId(ctx, m);
        if (id < 0) return null;
        DownloadManager dm = (DownloadManager) ctx.getSystemService(Context.DOWNLOAD_SERVICE);
        Cursor c = dm.query(new DownloadManager.Query().setFilterById(id));
        try {
            if (c == null || !c.moveToFirst()) {
                prefs(ctx).edit().remove("dl_" + m.id).apply();
                return null;
            }
            int status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
            long done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
            long total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
            if (total <= 0) total = m.size;
            if (status == DownloadManager.STATUS_SUCCESSFUL) {
                prefs(ctx).edit().remove("dl_" + m.id).apply();
                return null;
            }
            if (status == DownloadManager.STATUS_FAILED) {
                prefs(ctx).edit().remove("dl_" + m.id).apply();
                return new int[]{-1, status};
            }
            return new int[]{(int) Math.min(100, done * 100 / Math.max(1, total)), status};
        } finally {
            if (c != null) c.close();
        }
    }

    // ------------------------------------------------------------------ pemakaian

    public static String activeId(Context ctx) {
        return prefs(ctx).getString("local_model", "");
    }

    public static void setActive(Context ctx, String id) {
        prefs(ctx).edit().putString("local_model", id).apply();
    }

    /** Model aktif yang sudah terunduh, atau null. */
    public static Model activeModel(Context ctx) {
        Model m = find(activeId(ctx));
        if (m != null && isDownloaded(ctx, m)) return m;
        for (Model x : MODELS) if (isDownloaded(ctx, x)) return x;
        return null;
    }

    public static boolean isReady(Context ctx) {
        return activeModel(ctx) != null;
    }

    private static final Object LOCK = new Object();
    private static String loadedId = null;
    private static boolean backendReady = false;

    /** Memuat model ke memori (dipanggil di thread latar belakang). */
    public static void ensureLoaded(Context ctx) throws Exception {
        Model m = activeModel(ctx);
        if (m == null) throw new Exception("Belum ada model AI di HP. Unduh dulu di aplikasi CNLI Keyboard → AI di HP.");
        synchronized (LOCK) {
            if (!LlamaNative.ensureLoaded()) {
                throw new Exception("Mesin AI di HP gagal dimuat: " + LlamaNative.loadErrorMessage());
            }
            if (!backendReady) {
                LlamaNative.initBackend(ctx.getApplicationInfo().nativeLibraryDir);
                backendReady = true;
            }
            if (m.id.equals(loadedId)) return;
            int threads = prefs(ctx).getInt("local_threads", 0);
            int rc = LlamaNative.loadModel(modelFile(ctx, m).getAbsolutePath(), 2048, threads);
            if (rc != 0) {
                loadedId = null;
                throw new Exception("Model gagal dibuka (kode " + rc + "). Coba unduh ulang atau pilih model lebih kecil.");
            }
            loadedId = m.id;
        }
    }

    public static String loadedName(Context ctx) {
        Model m = find(loadedId == null ? "" : loadedId);
        return m == null ? "" : m.name;
    }

    public interface Stream {
        /** @return false untuk berhenti. */
        boolean onText(String fullTextSoFar);
    }

    /** Menjawab di HP. Dipanggil di thread latar belakang. */
    public static String generate(Context ctx, String system, String user, int maxTokens, Stream s) throws Exception {
        ensureLoaded(ctx);
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        final String[] last = {""};
        int rc;
        synchronized (LOCK) {
            rc = LlamaNative.generate(system, user, maxTokens, 0.2f, piece -> {
                bytes.write(piece, 0, piece.length);
                String txt = decode(bytes.toByteArray());
                last[0] = txt;
                return s == null || s.onText(txt);
            });
        }
        if (rc != 0 && last[0].isEmpty()) throw new Exception("AI di HP error (kode " + rc + ")");
        return decode(bytes.toByteArray());
    }

    public static void stop() {
        if (LlamaNative.ensureLoaded()) LlamaNative.stop();
    }

    /** Decode UTF-8, buang byte terakhir yang belum lengkap (misalnya emoji yang terpotong). */
    private static String decode(byte[] b) {
        int end = b.length;
        // mundur maksimal 3 byte untuk mencari awal karakter multi-byte yang belum lengkap
        for (int i = Math.max(0, b.length - 3); i < b.length; i++) {
            int v = b[i] & 0xFF;
            int need = v >= 0xF0 ? 4 : v >= 0xE0 ? 3 : v >= 0xC0 ? 2 : 1;
            if (need > 1 && i + need > b.length) {
                end = i;
                break;
            }
        }
        return new String(b, 0, end, StandardCharsets.UTF_8);
    }
}
