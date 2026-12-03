# Henkaten SERVVO — Android Native

Project Android native (Kotlin + Jetpack Compose) yang memakai Google Apps Script dan Google Sheets Henkaten yang sudah ada. Web App lama tetap dipertahankan.

## Perubahan pada paket ini
- Logo aplikasi digunakan sebagai launcher icon dan logo header.
- Background login dan logo login memakai gambar PNG/JPEG yang diberikan pengguna.
- Teks placeholder mengenai penyimpanan Google Sheets di halaman login dihapus; aplikasi membaca data dari backend Henkaten yang terhubung.
- Daftar Henkaten menampilkan No Dokumen, bukan ID internal. ID tetap dipakai di belakang untuk update record.
- Form Henkaten memakai date picker; Lot Tanggal boleh dikosongkan.
- Form Henkaten mendukung pilih foto dari galeri dan mengirim file ke Apps Script/Google Drive melalui `fotoFile`.
- Henkaten menyediakan Edit (Admin) dan ekspor detail ke PDF.
- Safety dan 5R menyediakan form edit, date picker, dua slot foto (evidence dan foto sesudah/henkaten), filter status yang dapat disembunyikan, serta ekspor detail ke PDF.
- Pencarian/filter dapat ditampilkan dan disembunyikan.

## Build APK
1. Upload seluruh isi folder proyek ini ke repository GitHub.
2. Pastikan `Native_API_Bridge.gs` sudah ditambahkan ke proyek Apps Script yang aktif dan Web App sudah dideploy sebagai versi terbaru.
3. Buka tab Actions pada GitHub dan jalankan workflow **Build Henkaten SERVVO Native APK**.
4. Unduh artifact APK dari hasil workflow.

## Catatan penting
- Paket ini belum dikompilasi pada Android SDK di lingkungan penyusunan. Jalankan workflow GitHub Actions untuk memverifikasi kompilasi final.
- PDF saat ini berupa ringkasan data satu halaman. Foto yang tersimpan di Drive belum disematkan ke PDF.
- Upload foto dilakukan ke folder Google Drive yang dipakai helper `simpanFotoKeDrive` pada Apps Script. Ukuran file yang sangat besar dapat membuat request lambat; gunakan foto yang wajar.
- Form MoM masih berupa input dasar, belum menyamai semua editor dinamis pada web.
- Hak edit Henkaten mengikuti backend yang mengizinkan Admin. Safety dan 5R mengikuti aturan backend yang tersedia.
- Uji terlebih dahulu pada salinan spreadsheet sebelum menggunakan fitur restore/backup di lingkungan produksi.
