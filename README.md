# Henkaten SERVVO Android
Proyek WebView Android untuk Google Apps Script AMTP/Henkaten.

## Perbaikan build
Workflow GitHub Actions tidak lagi menjalankan `android-actions/setup-android@v3`. Log sebelumnya menunjukkan action tersebut gagal pada `sdkmanager tools` dengan pesan `Failed to find package 'tools'`. Workflow baru menerima lisensi dan memasang platform/build-tools yang dibutuhkan secara langsung.

## Langkah
1. Ekstrak ZIP.
2. Unggah seluruh isi proyek ke repository GitHub (termasuk folder `.github`).
3. Buka Actions dan jalankan `Build Android APK`.
4. Setelah sukses, unduh artifact `Henkaten-SERVVO-APK`, ekstrak, lalu pasang `app-debug.apk`.
