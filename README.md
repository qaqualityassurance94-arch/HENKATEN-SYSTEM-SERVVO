# Henkaten Management System - SERVVO (Android)

Proyek Android WebView untuk membuka aplikasi Google Apps Script:

https://script.google.com/macros/s/AKfycbyR04yl6eo_pjtOqmtCeBcW8L9Vwe9P-P9gpWknaxy4DW8vO24pVKXNoBizbA9q601C/exec

## Membuat APK melalui GitHub

1. Buat repository baru di GitHub.
2. Ekstrak ZIP ini, lalu unggah seluruh isi folder ke repository (pastikan folder `.github/workflows` ikut terunggah).
3. Buka tab **Actions** pada repository dan jalankan workflow **Build Android APK** atau tunggu build otomatis setelah push.
4. Setelah proses selesai, buka hasil workflow yang sukses.
5. Pada bagian **Artifacts**, unduh `Henkaten-SERVVO-APK`.
6. Ekstrak ZIP artifact dan pasang `app-debug.apk` di HP Android. Jika diminta, izinkan instalasi dari sumber tersebut.

## Catatan

- APK ini adalah aplikasi pembungkus WebView; data dan fungsi tetap berasal dari web app Apps Script.
- Internet diperlukan.
- APK debug cocok untuk uji coba/pemasangan internal. Untuk distribusi luas, buat APK/AAB release yang ditandatangani dengan signing key milik Anda.
- Jika halaman meminta login Google dan login tidak berjalan di WebView, buka deployment Apps Script dengan pengaturan akses yang sesuai atau gunakan browser Chrome.
- Unggah folder dan file proyek, bukan ZIP bersarang.
