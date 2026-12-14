package com.aikeyboard.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.GZIPInputStream;

/**
 * Kamus untuk saran kata & koreksi otomatis.
 * Daftar kata berasal dari FrequencyWords (Hermit Dave, CC BY-SA 4.0), diurutkan dari yang paling sering dipakai.
 */
public final class Dictionary {

    public static final String[][] LANGS = {
            {"id", "Bahasa Indonesia"}, {"en", "English"}, {"ms", "Bahasa Melayu"}, {"es", "Español"},
            {"fr", "Français"}, {"de", "Deutsch"}, {"pt", "Português"}, {"it", "Italiano"},
            {"nl", "Nederlands"}, {"tr", "Türkçe"}, {"tl", "Filipino"}, {"pl", "Polski"}};

    public static String langName(String code) {
        for (String[] l : LANGS) if (l[0].equals(code)) return l[1];
        return code;
    }

    public static final class Result {
        public final String typed;
        public final List<String> suggestions;   // [0] = saran utama (tengah)
        public final String autocorrect;         // null kalau tidak perlu dikoreksi
        public final boolean typedKnown;
        public String emoji;                     // emoji yang cocok dengan kata (boleh null)

        Result(String typed, List<String> s, String ac, boolean known) {
            this.typed = typed;
            this.suggestions = s;
            this.autocorrect = ac;
            this.typedKnown = known;
        }
    }

    private final String lang;
    private final Locale locale;
    private String[] byRank = new String[0];
    private final HashMap<String, Integer> rank = new HashMap<>();
    private String[] sorted = new String[0];
    private int[] sortedRank = new int[0];
    private final Set<String> learned = new HashSet<>();
    private final HashMap<String, String[]> emojiMap = new HashMap<>();
    private final HashMap<String, Integer> bigrams = new HashMap<>();
    public boolean loadError = false;
    private int bigramWrites = 0;
    private final SharedPreferences prefs;

    private static volatile Dictionary cached;

    /** Ambil kamus (dimuat sekali, di-cache). Panggil di thread latar belakang. */
    public static synchronized Dictionary get(Context ctx, String lang) {
        if (cached != null && cached.lang.equals(lang)) return cached;
        Dictionary d = new Dictionary(ctx, lang);
        cached = d;
        return d;
    }

    /** Tanpa menunggu: null kalau kamus belum selesai dimuat. */
    public static Dictionary peek(String lang) {
        Dictionary d = cached;
        return (d != null && d.lang.equals(lang)) ? d : null;
    }

    private Dictionary(Context ctx, String lang) {
        this.lang = lang;
        this.locale = new Locale(lang);
        this.prefs = ctx.getSharedPreferences(AiRouter.PREFS, Context.MODE_PRIVATE);
        List<String> words = new ArrayList<>(30000);
        // catatan: alat build Android membongkar file .gz di assets, jadi yang ada di APK adalah .txt
        for (String name : new String[]{"dict/" + lang + ".txt", "dict/" + lang + ".txt.gz"}) {
            if (!words.isEmpty()) break;
            try (BufferedReader br = new BufferedReader(new InputStreamReader(name.endsWith(".gz")
                    ? new GZIPInputStream(ctx.getAssets().open(name)) : ctx.getAssets().open(name), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    line = line.trim();
                    if (!line.isEmpty()) words.add(line);
                }
            } catch (Exception ignored) {
                words.clear();
            }
        }
        loadError = words.isEmpty();
        // emoji untuk kata (dari data Unicode CLDR)
        try (BufferedReader br = new BufferedReader(new InputStreamReader(
                ctx.getAssets().open("emoji/kw_" + lang + ".txt"), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                int t = line.indexOf('\t');
                if (t > 0) emojiMap.put(line.substring(0, t), line.substring(t + 1).split(" "));
            }
        } catch (Exception ignored) {
        }
        // pasangan kata yang pernah diketik pengguna (untuk tebakan kata berikutnya)
        for (String l : prefs.getString("bigram_" + lang, "").split("\n")) {
            int t = l.lastIndexOf('\t');
            if (t > 0) {
                try {
                    bigrams.put(l.substring(0, t), Integer.parseInt(l.substring(t + 1)));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        byRank = words.toArray(new String[0]);
        for (int i = 0; i < byRank.length; i++) rank.put(byRank[i], i);
        Integer[] idx = new Integer[byRank.length];
        for (int i = 0; i < idx.length; i++) idx[i] = i;
        Arrays.sort(idx, (a, b) -> byRank[a].compareTo(byRank[b]));
        sorted = new String[idx.length];
        sortedRank = new int[idx.length];
        for (int i = 0; i < idx.length; i++) {
            sorted[i] = byRank[idx[i]];
            sortedRank[i] = idx[i];
        }
        for (String w : prefs.getString("learned_" + lang, "").split("\n")) if (!w.isEmpty()) learned.add(w);
    }

    public boolean isKnown(String lower) {
        return rank.containsKey(lower) || learned.contains(lower);
    }

    /** Simpan kata buatan pengguna supaya tidak dikoreksi lagi. */
    public void learn(String word) {
        String w = word.toLowerCase(locale);
        if (w.length() < 2 || rank.containsKey(w) || !learned.add(w)) return;
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (String x : learned) {
            if (n++ > 2000) break;
            sb.append(x).append('\n');
        }
        prefs.edit().putString("learned_" + lang, sb.toString()).apply();
    }

    // ------------------------------------------------------------------ saran

    public Result suggest(String typed) {
        String lower = typed.toLowerCase(locale);
        boolean known = isKnown(lower);
        List<String> out = new ArrayList<>(3);
        String ac = null;

        // 1. koreksi untuk kata yang tidak dikenal
        String bestFix = null;
        float bestCost = Float.MAX_VALUE;
        String secondFix = null;
        float secondCost = Float.MAX_VALUE;
        int L = lower.length();
        if (!known && L >= 2 && byRank.length > 0) {
            float maxEdit = L <= 3 ? 1.0f : L <= 6 ? 1.6f : 2.2f;
            char a0 = lower.charAt(0), a1 = lower.charAt(1);
            for (int i = 0; i < byRank.length; i++) {
                String w = byRank[i];
                int wl = w.length();
                if (Math.abs(wl - L) > 2 || wl < 2) continue;
                // saringan cepat: huruf pertama harus sama / tertukar / bersebelahan
                char w0 = w.charAt(0);
                if (w0 != a0 && w0 != a1 && w.charAt(1) != a0 && subCost(a0, w0) >= 1f) continue;
                float d = editCost(lower, w, maxEdit);
                if (d > maxEdit) continue;
                float cost = d + 0.22f * (float) Math.log10(i + 10);
                if (cost < bestCost) {
                    secondFix = bestFix;
                    secondCost = bestCost;
                    bestFix = w;
                    bestCost = cost;
                } else if (cost < secondCost) {
                    secondFix = w;
                    secondCost = cost;
                }
            }
            for (String w : learned) {
                float d = editCost(lower, w, 1.0f);
                if (d <= 1.0f && d + 0.3f < bestCost) {
                    secondFix = bestFix;
                    bestFix = w;
                    bestCost = d + 0.3f;
                }
            }
            if (bestFix != null) {
                float rawEdit = editCost(lower, bestFix, 3f);
                float limit = L <= 3 ? 0.7f : L <= 5 ? 1.0f : 1.6f;
                int fixRank = rank.containsKey(bestFix) ? rank.get(bestFix) : 5000;
                boolean ok = rawEdit <= limit;
                if (ok) {
                    // kalau huruf yang diketik adalah awal kata yang lebih umum, anggap kata belum selesai
                    List<String> comp = completions(lower, 1);
                    int compRank = comp.isEmpty() ? Integer.MAX_VALUE : rank.get(comp.get(0));
                    if (L <= 3) ok = fixRank < 300 && compRank > fixRank * 4;
                    else ok = compRank > fixRank;
                }
                if (ok) ac = bestFix;
            }
        }
        // kasus khusus bahasa Inggris: "i" -> "I"
        if ("en".equals(lang) && lower.equals("i") && typed.equals("i")) ac = "I";

        // 2. pelengkap kata (awalan)
        List<String> completions = completions(lower, 4);

        if (ac != null) {
            out.add(applyCase(typed, ac));
            out.add("\"" + typed + "\"");
            if (secondFix != null && !secondFix.equals(ac)) out.add(applyCase(typed, secondFix));
            else for (String c : completions) if (out.size() < 3 && !c.equals(ac)) out.add(applyCase(typed, c));
        } else {
            if (known) out.add(typed);                       // kata sudah benar: tampilkan dulu
            for (String c : completions) {
                if (out.size() >= 3) break;
                if (!c.equals(lower)) out.add(applyCase(typed, c));
            }
            if (!known && bestFix != null && !out.contains(applyCase(typed, bestFix))) {
                if (out.isEmpty()) out.add(applyCase(typed, bestFix));
                else if (out.size() < 3) out.add(applyCase(typed, bestFix));
                else out.set(2, applyCase(typed, bestFix));
            }
            if (!known && out.isEmpty()) out.add(typed);    // kata asing: tampilkan apa adanya (seperti di video)
        }
        while (out.size() > 3) out.remove(out.size() - 1);
        Result res = new Result(typed, out, ac == null ? null : applyCase(typed, ac), known);
        String em = emojiFor(ac != null ? ac.toLowerCase(locale) : lower);
        if (em == null && !out.isEmpty()) em = emojiFor(out.get(0).replace("\"", "").toLowerCase(locale));
        res.emoji = em;
        return res;
    }

    /** Saran saat belum mengetik: tebakan kata berikutnya (dari kebiasaan pengguna) lalu kata paling umum. */
    public Result defaults(boolean capitalize) {
        return predict(null, capitalize);
    }

    public Result predict(String prev, boolean capitalize) {
        List<String> out = new ArrayList<>(3);
        String p = prev == null ? null : prev.toLowerCase(locale);
        if (p != null && !p.isEmpty()) {
            // kata yang paling sering Anda ketik setelah kata sebelumnya
            String pre = p + " ";
            List<java.util.Map.Entry<String, Integer>> hits = new ArrayList<>();
            for (java.util.Map.Entry<String, Integer> e : bigrams.entrySet()) {
                if (e.getKey().startsWith(pre)) hits.add(e);
            }
            hits.sort((a, b) -> b.getValue() - a.getValue());
            for (java.util.Map.Entry<String, Integer> e : hits) {
                if (out.size() >= 2) break;
                out.add(e.getKey().substring(pre.length()));
            }
        }
        for (String w : byRank) {
            if (out.size() >= 3) break;
            if (w.length() < 2 || w.contains("'") || out.contains(w)) continue;
            out.add(w);
        }
        if (capitalize) {
            for (int i = 0; i < out.size(); i++) {
                String w = out.get(i);
                out.set(i, w.substring(0, 1).toUpperCase(locale) + w.substring(1));
            }
        }
        Result r = new Result("", out, null, true);
        r.emoji = p == null ? null : emojiFor(p);
        return r;
    }

    /** Emoji pertama yang cocok dengan kata, atau null. */
    public String emojiFor(String lowerWord) {
        if (lowerWord == null || lowerWord.length() < 2) return null;
        String[] e = emojiMap.get(lowerWord);
        if (e == null && lowerWord.length() > 4 && lowerWord.endsWith("s")) e = emojiMap.get(lowerWord.substring(0, lowerWord.length() - 1));
        return e == null || e.length == 0 ? null : e[0];
    }

    /** Catat pasangan kata (kata sebelumnya -> kata ini) untuk tebakan kata berikutnya. */
    public void learnPair(String prev, String word) {
        if (prev == null || word == null || prev.isEmpty() || word.isEmpty()) return;
        String k = prev.toLowerCase(locale) + " " + word.toLowerCase(locale);
        if (k.length() > 60) return;
        bigrams.put(k, bigrams.getOrDefault(k, 0) + 1);
        if (++bigramWrites % 5 != 0) return;      // simpan sesekali saja (hemat)
        List<java.util.Map.Entry<String, Integer>> all = new ArrayList<>(bigrams.entrySet());
        all.sort((a, b) -> b.getValue() - a.getValue());
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < all.size() && i < 3000; i++) {
            sb.append(all.get(i).getKey()).append('\t').append(all.get(i).getValue()).append('\n');
        }
        prefs.edit().putString("bigram_" + lang, sb.toString()).apply();
    }

    /** Kata yang diawali prefix, urut dari yang paling sering. */
    private List<String> completions(String prefix, int max) {
        List<String> res = new ArrayList<>();
        if (prefix.isEmpty() || sorted.length == 0) return res;
        int lo = Arrays.binarySearch(sorted, prefix);
        if (lo < 0) lo = -lo - 1;
        int[] bestR = new int[max];
        String[] bestW = new String[max];
        Arrays.fill(bestR, Integer.MAX_VALUE);
        int scanned = 0;
        for (int i = lo; i < sorted.length && scanned < 4000; i++, scanned++) {
            String w = sorted[i];
            if (!w.startsWith(prefix)) break;
            int r = sortedRank[i];
            for (int j = 0; j < max; j++) {
                if (r < bestR[j]) {
                    for (int k = max - 1; k > j; k--) {
                        bestR[k] = bestR[k - 1];
                        bestW[k] = bestW[k - 1];
                    }
                    bestR[j] = r;
                    bestW[j] = w;
                    break;
                }
            }
        }
        for (String w : bestW) if (w != null) res.add(w);
        return res;
    }

    private String applyCase(String typed, String word) {
        if (typed.isEmpty()) return word;
        boolean allUpper = typed.length() > 1 && typed.equals(typed.toUpperCase(locale))
                && !typed.equals(typed.toLowerCase(locale));
        if (allUpper) return word.toUpperCase(locale);
        if (Character.isUpperCase(typed.charAt(0))) {
            return word.substring(0, 1).toUpperCase(locale) + word.substring(1);
        }
        return word;
    }

    // ------------------------------------------------------------------ jarak ketik (dengan kedekatan tombol)

    private static final String[] ROWS = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
    private static final float[][] POS = new float[128][];

    static {
        float[] off = {0f, 0.5f, 1.5f};
        for (int r = 0; r < ROWS.length; r++) {
            for (int c = 0; c < ROWS[r].length(); c++) {
                POS[ROWS[r].charAt(c)] = new float[]{c + off[r], r};
            }
        }
    }

    private static float subCost(char a, char b) {
        if (a == b) return 0f;
        char ba = base(a), bb = base(b);
        if (ba == bb) return 0.15f;                         // huruf beraksen: e vs é
        if (ba < 128 && bb < 128 && POS[ba] != null && POS[bb] != null) {
            float dx = POS[ba][0] - POS[bb][0], dy = POS[ba][1] - POS[bb][1];
            if (dx * dx + dy * dy <= 1.3f) return 0.55f;    // tombol bersebelahan
        }
        return 1f;
    }

    private static char base(char c) {
        String s = java.text.Normalizer.normalize(String.valueOf(c), java.text.Normalizer.Form.NFD);
        return s.isEmpty() ? c : s.charAt(0);
    }

    /** Damerau-Levenshtein berbobot, berhenti lebih awal kalau sudah melebihi batas. */
    static float editCost(String a, String b, float max) {
        int n = a.length(), m = b.length();
        float[] prev2 = new float[m + 1], prev = new float[m + 1], cur = new float[m + 1];
        for (int j = 0; j <= m; j++) prev[j] = j;
        for (int i = 1; i <= n; i++) {
            cur[0] = i;
            float rowMin = cur[0];
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= m; j++) {
                char cb = b.charAt(j - 1);
                float v = Math.min(prev[j] + 1f, cur[j - 1] + 1f);
                v = Math.min(v, prev[j - 1] + subCost(ca, cb));
                if (i > 1 && j > 1 && ca == b.charAt(j - 2) && a.charAt(i - 2) == cb) {
                    v = Math.min(v, prev2[j - 2] + 0.6f);
                }
                cur[j] = v;
                if (v < rowMin) rowMin = v;
            }
            if (rowMin > max) return rowMin;
            float[] t = prev2;
            prev2 = prev;
            prev = cur;
            cur = t;
        }
        return prev[m];
    }
}
