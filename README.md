# CNLI Keyboard (Android)

Keyboard Android dengan **Asisten AI di dalam keyboard**. Ketik pertanyaan atau salin (copy) teks, lalu tekan tombol di atas keyboard. Jawaban muncul langsung di keyboard tanpa membuka aplikasi lain.

## Fitur (v2)
- Tampilan mirip Gboard: angka & simbol di pojok tombol (tahan untuk mengetik), emoji, huruf besar otomatis, spasi 2x = titik.
- Keyboard dinaikkan di atas garis navigasi HP (jaraknya bisa diatur).
- AI tersembunyi lewat shortcut: ⊞ (kiri atas) panel AI, ✦ (kanan atas) tanya teks yang diketik, ikon papan klip = tanya teks yang disalin, **tahan spasi** = tanya AI.
- **Papan klip**: riwayat teks yang disalin; ketuk untuk menempel, ✦ untuk ditanyakan ke AI.
- **Suara**: ketuk mic = suara jadi teks; tahan mic = bertanya ke AI pakai suara dan langsung dijawab.
- Pilihan AI: Otomatis, Groq, Gemini, ChatGPT, Claude, **AI di HP**.
- Jawaban **streaming** sehingga teks langsung muncul; Groq jadi pilihan pertama karena paling cepat.
- Mode khusus belajar: Tugas, Matematika (langkah demi langkah), Perbaiki, Terjemah, Ringkas, Balas. AI tidak dipakai untuk membuat kode atau gambar.
- **AI di HP (offline)** memakai llama.cpp: model diunduh langsung dari aplikasi (Qwen2.5 0.5B / 1.5B / 3B, Gemma 3 1B), tanpa Termux.

- Tampilan baru: tombol [✎ Ketik | ✦ AI], pil Suara, tombol bulat ?123 & Enter, koma+emoji, tombol 🌐.
- **Mode satu tangan** (kiri/kanan) dan **mode melayang** (keyboard bisa digeser), plus pilihan ukuran tombol Kecil/Sedang/Besar.

- **2 API key per AI**: mode 2 API (kalau API 1 kena limit otomatis pakai API 2) atau mode 1 API.
- **Pengunduh model baru**: 4 koneksi paralel, otomatis menyambung & melanjutkan kalau koneksi putus, tetap jalan saat layar mati.

- **Saran kata & koreksi otomatis** (bisa dinyalakan/dimatikan) untuk 12 bahasa: Indonesia, English, Melayu, Español, Français, Deutsch, Português, Italiano, Nederlands, Türkçe, Filipino, Polski. Hapus sekali setelah koreksi = kembalikan kata asli.
- **Area tombol baru**: satu tampilan cepat, sela antar tombol ikut bisa disentuh, mendukung dua jempol sekaligus.

- v3.4: tampilan kaca seperti contoh video, chip saran + **saran emoji**, tebakan kata berikutnya, baris alat, tombol suara merah, gelembung huruf, **menu emoji berkategori**.

Data emoji: [unicode-emoji-json](https://github.com/muan/unicode-emoji-json) (MIT) dan Unicode CLDR annotations (Unicode License).
Daftar kata: [FrequencyWords](https://github.com/hermitdave/FrequencyWords) oleh Hermit Dave, CC BY-SA 4.0.

## Build
GitHub Actions otomatis membangun APK (arm64) setiap ada perubahan, lalu menerbitkannya di halaman **Releases**.
