# Muse.ai Manager (Android)

Aplikasi Android untuk mengelola **4 akun Muse.ai** (hingga maksimal 6 slot) dalam satu aplikasi dengan **sesi login terisolasi** untuk setiap akun.

## Fitur Utama
- **Sesi Terisolasi per Akun (`:acc1` .. `:acc6`)**: Setiap slot akun menggunakan proses Android dan direktori WebView (`WebView.setDataDirectorySuffix`) terpisah. Cookie, `localStorage`, dan sesi login antar 4 akun tidak saling bertabrakan.
- **Quick Switcher ("Ganti Akun")**: Pindah dari Akun 1 ke Akun 2/3/4 langsung dari toolbar WebView tanpa perlu logout-login ulang.
- **Penyimpanan Terenkripsi Lokal**: Email, catatan plan/kuota, dan API Key opsional disimpan secara lokal menggunakan `EncryptedSharedPreferences` (AES-256).
- **Upload File dari HP**: Mendukung pemilihan file/video langsung dari WebView untuk upload ke Muse.ai.
- **Reset Sesi per Akun**: Hapus cookie/cache untuk 1 slot saja tanpa mengganggu akun lainnya.

## Cara Build Menjadi `.apk`

### Opsi 1: Otomatis via GitHub Actions (Tanpa Install Android SDK di PC)
1. Upload/push folder project ini ke repository GitHub.
2. Buka tab **Actions** -> pilih workflow **Build Android APK** -> klik **Run workflow**.
3. Setelah selesai, download file `muse-ai-manager-debug-apk` (`app-debug.apk`) dari halaman Artifacts, lalu install di HP Android Anda.

### Opsi 2: Lokal dengan Android Studio
1. Buka folder `d:\bot\ekstensi chrome\apk` di **Android Studio**.
2. Tunggu Gradle sync selesai.
3. Klik menu **Build -> Build Bundle(s) / APK(s) -> Build APK(s)**.
4. File APK akan muncul di `app/build/outputs/apk/debug/app-debug.apk`.
5. Bisa langsung di-install ke HP via `adb install app/build/outputs/apk/debug/app-debug.apk`.
