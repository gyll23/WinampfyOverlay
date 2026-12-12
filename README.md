# Winampify Overlay v2.3 (Android)

Aplikasi *floating overlay* bergaya **Winamp 2.x** untuk Android (Kotlin) yang mendukung semua pemutar musik (Spotify, YouTube Music, Apple Music, browser, dll.) serta menampilkan lirik tersinkronisasi.

## Fitur Utama
- **Universal Media Reader (`MediaSessionManager` & `NotificationListenerService`)**: Membaca lagu yang sedang diputar di pemutar musik apa pun, lengkap dengan kontrol Play, Pause, Stop, Next, Previous, dan SeekBar interaktif.
- **Synced Lyrics (LRCLIB) + Offset Sync**: Lirik otomatis tersinkronisasi dengan tombol koreksi waktu `-0.5s` / `+0.5s` per lagu dan tombol `CARI` untuk pencarian lirik manual.
- **4 Tema Skin Klasik + Transparansi**: Tombol `SKN` untuk berganti antara *Classic*, *Amber*, *Matrix*, dan *Cyber*, plus slider Opacity (`50%–100%`).
- **Auto-Snap & Mini Bubble**: Otomatis menempel di tepi layar saat digeser dan bisa diringkas ke mode bubble (`●`) atau *Windowshade* (`_`).
- **Mini Volume Slider (`VOL`) & Ad-Mute**: Mengatur volume media langsung dari overlay dan membisukan iklan Spotify secara otomatis.
- **Eco OLED Lock Screen Lyrics**: Lirik hemat daya berlatar hitam murni saat layar terkunci.

## Cara Build APK Otomatis via GitHub Actions
1. Buat repositori baru di GitHub.
2. Upload seluruh isi folder `WinampifyOverlay` (termasuk `.gitignore` dan `.github/workflows/build.yml`).
3. Buka tab **Actions** di GitHub → pilih **Build Android APK** → klik **Run workflow** (atau otomatis berjalan saat *push* ke branch `main`/`master`).
4. Setelah selesai, unduh **WinampifyOverlay-debug-apk** di bagian *Artifacts*.

## Cara Pakai di HP
1. Pasang APK (untuk versi dengan *Notification Access* di Android, gunakan `adb install -r <nama-file>.apk`).
2. Buka aplikasi **Winampify Overlay** → aktifkan **Display Over Other Apps** dan **Notification Access**.
3. Tekan **LUNCURKAN WINAMP OVERLAY** dan putar lagu di pemutar musik favoritmu.
