package com.aikeyboard.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import java.io.File;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Pengunduh model AI yang cepat dan tahan putus:
 * - berjalan sebagai layanan latar depan (tidak dimatikan Android saat layar mati)
 * - 4 koneksi paralel (lebih cepat dari 1 koneksi)
 * - kalau koneksi putus, otomatis menyambung lagi dan MELANJUTKAN dari posisi terakhir
 * - posisi disimpan, jadi kalau aplikasi ditutup bisa dilanjutkan
 */
public class DownloadService extends Service {

    public static final String ACTION_START = "com.aikeyboard.app.DL_START";
    public static final String ACTION_CANCEL = "com.aikeyboard.app.DL_CANCEL";
    public static final String EXTRA_ID = "model_id";

    public static final int RUNNING = 1, DONE = 2, FAILED = 3, CANCELLED = 4;
    private static final int PARTS = 4;
    private static final String CHANNEL = "model_download";
    private static final int NOTIF_ID = 4242;

    public static final class State {
        public volatile int status = RUNNING;
        public volatile long total = 0;
        public final AtomicLong done = new AtomicLong();
        public volatile long speed = 0;      // byte per detik
        public volatile String error = "";
        public volatile boolean cancel = false;
        public volatile int retries = 0;
    }

    public static final ConcurrentHashMap<String, State> STATES = new ConcurrentHashMap<>();

    private PowerManager.WakeLock wake;
    private WifiManager.WifiLock wifi;
    private volatile String currentId = null;

    public static void start(Context ctx, String modelId) {
        Intent i = new Intent(ctx, DownloadService.class).setAction(ACTION_START).putExtra(EXTRA_ID, modelId);
        ctx.startForegroundService(i);
    }

    public static void cancel(Context ctx, String modelId) {
        State st = STATES.get(modelId);
        if (st != null) st.cancel = true;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String id = intent == null ? null : intent.getStringExtra(EXTRA_ID);
        startInForeground("Menyiapkan unduhan…", 0, true);
        if (intent == null || id == null || !ACTION_START.equals(intent.getAction())) {
            stopIfIdle();
            return START_NOT_STICKY;
        }
        State old = STATES.get(id);
        if (old != null && old.status == RUNNING && !old.cancel) return START_NOT_STICKY;   // sedang berjalan
        LocalAi.Model m = LocalAi.find(id);
        if (m == null) {
            stopIfIdle();
            return START_NOT_STICKY;
        }
        State st = new State();
        STATES.put(id, st);
        prefs().edit().putBoolean("dlp_" + id, true).apply();
        acquireLocks();
        currentId = id;
        new Thread(() -> runDownload(m, st), "dl-" + id).start();
        return START_NOT_STICKY;
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(AiRouter.PREFS, MODE_PRIVATE);
    }

    // ------------------------------------------------------------------ inti pengunduhan

    private void runDownload(LocalAi.Model m, State st) {
        File part = LocalAi.partFile(this, m);
        File fin = LocalAi.modelFile(this, m);
        try {
            long total = probeSize(m.url);
            boolean ranges = total > 0;
            if (total <= 0) total = m.size;
            st.total = total;

            SharedPreferences p = prefs();
            // kalau ukuran berubah (file di server diganti), mulai dari awal
            if (p.getLong("dlt_" + m.id, -1) != total) {
                SharedPreferences.Editor ed = p.edit().putLong("dlt_" + m.id, total);
                for (int i = 0; i < PARTS; i++) ed.remove("dls_" + m.id + "_" + i);
                ed.apply();
                if (part.exists()) //noinspection ResultOfMethodCallIgnored
                    part.delete();
            }
            try (RandomAccessFile raf = new RandomAccessFile(part, "rw")) {
                if (raf.length() != total) raf.setLength(total);
            }

            if (!ranges) {
                // server tidak mendukung lanjut-unduh: satu koneksi dari awal
                downloadSegment(m, st, 0, 0, total - 1, part, false);
            } else {
                Thread[] ts = new Thread[PARTS];
                final Exception[] errs = new Exception[PARTS];
                long seg = total / PARTS;
                for (int i = 0; i < PARTS; i++) {
                    final int idx = i;
                    final long start = i * seg;
                    final long end = (i == PARTS - 1) ? total - 1 : (i + 1) * seg - 1;
                    long doneHere = p.getLong("dls_" + m.id + "_" + i, 0);
                    st.done.addAndGet(Math.min(doneHere, end - start + 1));
                    ts[i] = new Thread(() -> {
                        try {
                            downloadSegment(m, st, idx, start, end, part, true);
                        } catch (Exception e) {
                            errs[idx] = e;
                        }
                    }, "dl-" + m.id + "-" + i);
                    ts[i].start();
                }
                Thread speedo = new Thread(() -> speedLoop(m, st));
                speedo.start();
                for (Thread t : ts) t.join();
                speedo.interrupt();
                for (Exception e : errs) if (e != null) throw e;
            }

            if (st.cancel) throw new InterruptedException("dibatalkan");
            if (part.length() != total) throw new Exception("ukuran file tidak cocok");
            if (fin.exists()) //noinspection ResultOfMethodCallIgnored
                fin.delete();
            if (!part.renameTo(fin)) throw new Exception("gagal menyimpan file");
            clearPrefs(m);
            if (LocalAi.activeId(this).isEmpty()) LocalAi.setActive(this, m.id);
            st.status = DONE;
            notifyFinal("Model " + m.name + " siap dipakai ✓");
        } catch (InterruptedException e) {
            st.status = CANCELLED;
            if (st.cancel) {
                clearPrefs(m);
                if (part.exists()) //noinspection ResultOfMethodCallIgnored
                    part.delete();
            }
        } catch (Exception e) {
            st.status = FAILED;
            st.error = String.valueOf(e.getMessage());
            notifyFinal("Unduhan " + m.name + " terhenti. Buka aplikasi lalu tekan Lanjutkan.");
        } finally {
            currentId = null;
            stopIfIdle();
        }
    }

    /** Mengunduh satu bagian; terus mencoba sampai selesai (dengan jeda makin lama). */
    private void downloadSegment(LocalAi.Model m, State st, int idx, long start, long end, File part,
                                 boolean ranges) throws Exception {
        SharedPreferences p = prefs();
        String key = "dls_" + m.id + "_" + idx;
        long done = ranges ? Math.min(p.getLong(key, 0), end - start + 1) : 0;
        int fails = 0;
        byte[] buf = new byte[256 * 1024];
        while (start + done <= end) {
            if (st.cancel) throw new InterruptedException();
            HttpURLConnection c = null;
            try {
                c = open(m.url);
                if (ranges) c.setRequestProperty("Range", "bytes=" + (start + done) + "-" + end);
                int code = c.getResponseCode();
                if (ranges && code != 206) throw new Exception("server tidak mendukung lanjut-unduh (HTTP " + code + ")");
                if (!ranges && code != 200) throw new Exception("HTTP " + code);
                try (InputStream in = c.getInputStream(); RandomAccessFile raf = new RandomAccessFile(part, "rw")) {
                    raf.seek(start + done);
                    long sinceSave = 0;
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        if (st.cancel) throw new InterruptedException();
                        long room = end - (start + done) + 1;
                        if (n > room) n = (int) room;
                        raf.write(buf, 0, n);
                        done += n;
                        st.done.addAndGet(n);
                        sinceSave += n;
                        fails = 0;
                        if (sinceSave >= 4L * 1024 * 1024) {
                            sinceSave = 0;
                            if (ranges) p.edit().putLong(key, done).apply();
                        }
                        if (start + done > end) break;
                    }
                }
                if (ranges) p.edit().putLong(key, done).apply();
                if (!ranges && start + done <= end) throw new Exception("koneksi terputus");
            } catch (InterruptedException e) {
                throw e;
            } catch (Exception e) {
                if (ranges) p.edit().putLong(key, done).apply();
                if (!ranges) {
                    // tanpa dukungan lanjut-unduh: ulang dari awal
                    st.done.addAndGet(-done);
                    done = 0;
                }
                fails++;
                st.retries++;
                st.error = String.valueOf(e.getMessage());
                if (fails > 60) throw new Exception("gagal terus: " + e.getMessage());
                long wait = Math.min(30_000L, 1000L * (1L << Math.min(fails, 5)));
                Thread.sleep(wait);   // tunggu lalu sambung lagi (alamat unduhan diminta ulang)
            } finally {
                if (c != null) c.disconnect();
            }
        }
    }

    private HttpURLConnection open(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(true);
        c.setConnectTimeout(20_000);
        c.setReadTimeout(30_000);
        c.setRequestProperty("User-Agent", "CNLI-Keyboard/3 (Android)");
        c.setRequestProperty("Accept-Encoding", "identity");
        return c;
    }

    /** Ukuran file dari server (dengan meminta 1 byte pertama). -1 kalau server tidak mendukung range. */
    private long probeSize(String url) {
        for (int attempt = 0; attempt < 5; attempt++) {
            HttpURLConnection c = null;
            try {
                c = open(url);
                c.setRequestProperty("Range", "bytes=0-0");
                int code = c.getResponseCode();
                if (code == 206) {
                    String cr = c.getHeaderField("Content-Range");   // bytes 0-0/12345
                    if (cr != null && cr.contains("/")) {
                        return Long.parseLong(cr.substring(cr.lastIndexOf('/') + 1).trim());
                    }
                }
                if (code == 200) return -1;
            } catch (Exception ignored) {
            } finally {
                if (c != null) c.disconnect();
            }
            try {
                Thread.sleep(2000L * (attempt + 1));
            } catch (InterruptedException e) {
                return -1;
            }
        }
        return -1;
    }

    private void speedLoop(LocalAi.Model m, State st) {
        long last = st.done.get();
        long lastT = System.currentTimeMillis();
        try {
            while (st.status == RUNNING && !st.cancel) {
                Thread.sleep(1000);
                long now = System.currentTimeMillis();
                long d = st.done.get();
                long sp = (d - last) * 1000 / Math.max(1, now - lastT);
                st.speed = st.speed == 0 ? sp : (st.speed * 2 + sp) / 3;
                last = d;
                lastT = now;
                int pct = (int) (d * 100 / Math.max(1, st.total));
                startInForeground(m.name + " · " + pct + "% · " + speedText(st.speed), pct, false);
            }
        } catch (InterruptedException ignored) {
        }
    }

    public static String speedText(long bps) {
        if (bps >= 1024 * 1024) return String.format(Locale.US, "%.1f MB/s", bps / 1048576.0);
        return (bps / 1024) + " KB/s";
    }

    private void clearPrefs(LocalAi.Model m) {
        SharedPreferences.Editor ed = prefs().edit().remove("dlp_" + m.id).remove("dlt_" + m.id);
        for (int i = 0; i < PARTS; i++) ed.remove("dls_" + m.id + "_" + i);
        ed.apply();
    }

    // ------------------------------------------------------------------ notifikasi & kunci

    private void acquireLocks() {
        try {
            if (wake == null) {
                PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "cnli:download");
                wake.setReferenceCounted(false);
            }
            wake.acquire(3 * 60 * 60 * 1000L);
            if (wifi == null) {
                WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                if (wm != null) {
                    wifi = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "cnli:download");
                    wifi.setReferenceCounted(false);
                }
            }
            if (wifi != null) wifi.acquire();
        } catch (Exception ignored) {
        }
    }

    private void releaseLocks() {
        try {
            if (wake != null && wake.isHeld()) wake.release();
            if (wifi != null && wifi.isHeld()) wifi.release();
        } catch (Exception ignored) {
        }
    }

    private void stopIfIdle() {
        for (State s : STATES.values()) if (s.status == RUNNING && !s.cancel) return;
        releaseLocks();
        stopForeground(STOP_FOREGROUND_DETACH);
        stopSelf();
    }

    private Notification.Builder builder() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Unduhan model AI",
                    NotificationManager.IMPORTANCE_LOW));
        }
        Intent open = new Intent(this, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("CNLI Keyboard")
                .setContentIntent(pi)
                .setOnlyAlertOnce(true);
    }

    private void startInForeground(String text, int pct, boolean indeterminate) {
        Notification n = builder().setContentText(text).setOngoing(true)
                .setProgress(100, pct, indeterminate).build();
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(NOTIF_ID, n);
            }
        } catch (Exception ignored) {
        }
    }

    private void notifyFinal(String text) {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            nm.notify(NOTIF_ID + 1, builder().setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentText(text).setAutoCancel(true).build());
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onDestroy() {
        releaseLocks();
        super.onDestroy();
    }
}
