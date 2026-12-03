# Henkaten SERVVO — Android Native

Project Android native (Kotlin + Jetpack Compose) yang memakai Google Apps Script dan Google Sheets Henkaten yang sudah ada. Web App lama tetap dipertahankan.

## Perubahan pada paket ini
- Logo aplikasi digunakan sebagai launcher icon dan logo header; gambar background dan logo login memakai aset yang diberikan pengguna.
- Teks dummy/placeholder penyimpanan pada login dihilangkan. Aplikasi memakai data backend Henkaten yang terhubung.
- Daftar Henkaten menampilkan No Dokumen, sementara ID internal tetap digunakan untuk update data.
- Beranda, Henkaten, Safety, dan 5R memiliki filter bulan, tahun, lokasi/area, dan status yang dapat ditampilkan/disembunyikan.
- Kategori Henkaten dapat memilih Man, Method, Machine, dan Material secara multi-pilih. Perhitungan dashboard menghitung setiap kategori terpilih; satu record Machine + Material menambah hitungan keduanya.
- Verifikasi Henkaten memakai Verified/Unverified; status Henkaten memakai Open/Close/Hold; Safety dan 5R memakai Open/Close.
- Tanggal menggunakan pemilih tanggal native Android; Lot Tanggal dan Tanggal Close boleh dikosongkan.
- Upload foto memakai pemilih galeri native Android dan mengirim file ke helper Google Drive Apps Script.
- Henkaten memiliki Edit (Admin) dan View PDF. Safety dan 5R memiliki Edit serta laporan PDF yang memuat semua field dan foto sebelum/sesudah jika file Drive dapat diakses.
- MoM memiliki edit, item review dinamis, impor item dari sesi sebelumnya, foto Board/Meeting, dan PDF landscape.
- Laporan PDF ditampilkan lebih dulu dalam pratinjau native Android yang mendukung perpindahan halaman sebelum pengguna menyimpan file.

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

## Update PDF Native (3 Desember 2026)
- PDF Henkaten native memakai logo SERVVO terlampir, judul PT SERVVO FIRE INDONESIA, dan LEMBAR RINGKASAN HENKATEN dengan tabel ringkasan dan foto lampiran.
- PDF MoM native menempatkan foto Meeting di kanan atas, informasi tanggal/ruangan/peserta di kiri, dan tabel item review di bawahnya.
- PDF Safety/5R native memakai logo SERVVO di kiri atas dan logo Safety di kanan atas, serta tabel dengan tinggi baris dinamis mengikuti panjang deskripsi dan foto sebelum/sesudah.
- Seluruh PDF tetap dibuat dan dipratinjau di Android; tidak membuka halaman web.


## Update 3 — perbaikan input kategori dan notifikasi foto
- Kategori 5R pada form tambah dan edit kini berupa pilihan tetap: Seiri (Ringkas), Seiton (Rapi), Seiso (Resik), Seiketsu (Rawat), dan Shitsuke (Rajin), sesuai pilihan pada web Henkaten.
- Semua form input/edit yang mendukung foto menampilkan keterangan setelah foto dipilih bahwa foto akan diunggah saat tombol Simpan ditekan.
- Setelah server mengembalikan status sukses, aplikasi menampilkan konfirmasi jumlah foto yang berhasil diunggah ke Google Drive. Jika backend mengembalikan status error, pesan error ditampilkan dan tidak dilaporkan sebagai berhasil.
