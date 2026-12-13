# AI Keyboard (Android)

Keyboard Android dengan **Asisten AI di dalam keyboard**. Ketik pertanyaan atau salin (copy) teks, lalu tekan tombol di atas keyboard. Jawaban muncul langsung di keyboard tanpa membuka aplikasi lain.

## Fitur
- **✨ Tanya Ketikan**: mengirim teks di kolom yang sedang diketik (atau teks yang diblok) ke AI.
- **📋 Tanya Salinan**: mengirim isi clipboard ke AI.
- Mode: 💬 Jawab · ✏️ Perbaiki ejaan · 🌐 Terjemah (ID⇄EN) · ↩️ Buat balasan · 📝 Ringkas.
- Jawaban bisa **Disisipkan**, **Mengganti teks**, **Disalin**, atau **Diulang**.
- Mendukung **Gemini, Groq, Claude, ChatGPT, dan AI lokal** (server kompatibel OpenAI seperti Ollama, llama.cpp, LM Studio).
- **Pindah otomatis**: kalau satu AI kena limit, kuota habis, API key ditolak, atau server error, keyboard langsung mencoba AI berikutnya sesuai urutan. AI yang kena limit diistirahatkan sementara: sesuai `Retry-After` dari server, kira-kira 1 menit untuk rate limit, atau 30 menit untuk kuota harian.
- Keyboard QWERTY lengkap: baris angka, shift/caps lock (tahan ⇧), 2 halaman simbol, hapus berulang (tahan ⌫), tahan spasi untuk ganti keyboard.

## Cara membuat APK (tanpa Android Studio) lewat GitHub
1. Buat repository baru di github.com (boleh private).
2. Upload **seluruh isi folder ini**, termasuk folder `.github`.
3. Buka tab **Actions**. Workflow **Build APK** berjalan otomatis, kurang lebih 3–6 menit.
4. Setelah selesai (centang hijau), klik run-nya. Di bagian **Artifacts**, unduh **AIKeyboard-apk**, lalu ekstrak zip-nya untuk mendapatkan file `.apk`.

Atau dengan Android Studio: *Open* folder ini → *Build → Build APK(s)*.

## Cara pakai di HP
1. Instal APK (izinkan "instal dari sumber tidak dikenal").
2. Buka aplikasi **AI Keyboard**, lalu:
   - tekan **Buka pengaturan keyboard** dan aktifkan *AI Keyboard*;
   - tekan **Pilih AI Keyboard sebagai keyboard utama**.
3. Isi minimal satu API key:
   - Gemini (gratis): https://aistudio.google.com/apikey
   - Groq (gratis): https://console.groq.com/keys
   - Claude: https://console.anthropic.com
   - ChatGPT/OpenAI: https://platform.openai.com/api-keys
4. Tekan **Simpan & tes semua AI**, lalu cek bahwa muncul ✅.
5. Atur urutan cadangan, misalnya `groq,gemini,claude,openai,local`.

## AI lokal
Keyboard ini terhubung ke **server AI lokal** yang kompatibel OpenAI. Modelnya tidak berjalan di dalam APK.
- **Ollama di Termux** (di HP yang sama): `pkg install ollama`, lalu `ollama serve &` dan `ollama pull qwen2.5:1.5b`.
  Alamat: `http://127.0.0.1:11434/v1`, model: `qwen2.5:1.5b`.
- **LM Studio / llama.cpp di PC** (satu Wi-Fi): alamat `http://IP-PC:1234/v1` (LM Studio) atau `http://IP-PC:8080/v1` (llama.cpp).

## Catatan
- Nama model bawaan bisa diubah kapan saja di pengaturan, karena penyedia AI sering mengganti nama model.
- API key disimpan di penyimpanan privat aplikasi di HP. Teks hanya dikirim ke AI saat Anda menekan ✨ atau 📋.
- Peringatan Android bahwa keyboard bisa membaca teks yang diketik adalah peringatan standar untuk semua keyboard pihak ketiga.
