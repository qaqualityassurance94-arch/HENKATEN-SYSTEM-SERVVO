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


## Update 4 — Detail Native, Bulk PDF, dan Foto Guest

Perubahan pada Update 4:
- Detail Henkaten, MoM, Safety, dan 5R dibuka sebagai halaman aplikasi native, bukan dialog View.
- Detail Henkaten memakai susunan dua kolom (ID/Kategori/Lokasi/Status di kiri dan Tanggal/No. Dokumen/Tgl. Implementasi/Verifikasi di kanan), diikuti Deskripsi Perubahan, Reason & Target, Monitoring 3 Bln Stlh Implementasi, dan Foto Lampiran Dokumentasi.
- Detail MoM menampilkan Tanggal, Ruangan, dan Peserta secara vertikal, foto Board/Meeting, serta seluruh item review sebelum tombol View PDF/Edit/Tutup.
- Pratinjau PDF menjadi halaman native penuh sebelum file disimpan.
- Henkaten menyediakan PDF gabungan sesuai filter aktif, termasuk foto lampiran dan tanda tangan QA Supervisor di bagian akhir laporan.
- Guest dapat memperbarui foto lampiran Henkaten melalui aksi khusus yang hanya mengubah kolom foto; data lainnya tidak dapat diubah oleh aksi tersebut.

### Pembaruan Apps Script wajib
Salin versi terbaru `Native_API_Bridge.gs` dari paket ini ke proyek Apps Script Henkaten, menggantikan isi file bridge sebelumnya (jangan mengganti `Kode.gs` atau `Index.html`). Simpan lalu deploy Web App sebagai versi baru. Aksi `nativeUpdateHenkatenPhoto` memeriksa role dari token server-side dan hanya mengizinkan Guest/Admin.

### Pengujian yang perlu dilakukan
1. Login sebagai Guest, buka Henkaten, pilih satu record, pilih foto, lalu upload/update. Pastikan hanya URL foto pada kolom I di `Sheet1` yang berubah.
2. Login sebagai Admin, uji Edit Henkaten.
3. Uji detail MoM dan pastikan semua item serta foto tampil.
4. Terapkan filter bulan/tahun/lokasi/status pada Henkaten, tekan ikon PDF, periksa jumlah halaman dan tanda tangan sebelum menyimpan.
5. Uji View PDF individual Henkaten, MoM, Safety, dan 5R.

Build Android penuh belum dijalankan di lingkungan penyusunan paket ini. Jalankan GitHub Actions `Build Henkaten SERVVO Native APK` untuk kompilasi final dan uji di perangkat.

### Catatan kompatibilitas
Update 4 mempertahankan endpoint Web App yang sama. Hanya file bridge yang ditambahkan/diperbarui; kode `Kode.gs` dan `Index.html` lama tidak perlu diganti. Pastikan versi bridge pada Apps Script sama dengan file dalam paket ini sebelum menguji upload Guest.


## Update 5 (2026-12-03)
- Guest dapat memperbarui foto lampiran Henkaten melalui aksi khusus `nativeUpdateHenkatenPhoto`; hak Guest tetap dibatasi hanya pada foto.
- Form MoM native hanya menyediakan satu input foto Meeting; foto Board tidak lagi diminta untuk input/edit baru.
- Summary PDF native untuk Safety dan 5R mengikuti filter daftar aktif, menampilkan evidence sebelum/sesudah jika URL Drive dapat diakses, pratinjau sebelum simpan, serta blok tanda tangan yang diratakan.
- Data terbaru diurutkan paling atas pada Beranda, Henkaten, MoM, Safety, dan 5R.
- Preferensi mode gelap disimpan pada perangkat.
- Filter Beranda, Henkaten, Safety, dan 5R tertutup secara default saat halaman pertama kali dibuka.
- Menambahkan halaman Grafik khusus pada navigasi bawah.

Catatan: lakukan build melalui GitHub Actions dan uji dengan data uji sebelum dipakai operasional. Summary PDF Safety/5R merupakan laporan ringkasan native; lakukan perbandingan visual dengan PDF web sebelum menyatakan hasil identik.

## Update 6 — Layout PDF Henkaten & MoM
- PDF Henkaten individual memakai susunan metadata dua pasang kolom: ID Henkaten/Tanggal, Kategori/No. Dokumen, Lokasi/Tgl Implementasi, Status/Verifikasi.
- Deskripsi Perubahan, Reason & Target, dan Monitoring 3 Bln Stlh Implementasi masing-masing menjadi baris penuh.
- Foto Lampiran Dokumentasi ditempatkan pada bagian paling bawah dalam area terpisah.
- PDF MoM menggunakan bingkai merah dan pita judul merah, metadata Tanggal/Ruangan/Peserta bertumpuk vertikal di kiri, foto Meeting di kanan atas, lalu tabel item di bawahnya. Teks tabel membungkus otomatis dan header diulang saat pindah halaman.
- Perubahan ini khusus tata letak PDF individual Henkaten dan MoM; fungsi backend dan Google Sheets tidak diubah.


## Update 7 — Grafik dan Summary Safety/5R

- Halaman Grafik kini dapat memilih modul Henkaten, Safety, atau 5R.
- Filter grafik: bulan, tahun, lokasi/area, dan status; tersedia tombol reset.
- Grafik donat kategori, progress status, dan distribusi lokasi dihitung dari data yang sedang difilter. Kategori Henkaten 4M dihitung per kategori sehingga satu record dengan beberapa kategori masuk ke setiap kategori yang dipilih.
- PDF Summary Safety dan 5R disusun ulang mengikuti format laporan web: logo kiri, logo Safety kanan, judul dan metadata periode/lokasi, header tabel dua tingkat, foto evidence dan Henkaten pada kolom, status berwarna, serta tanda tangan di bagian bawah.
- PDF tetap dibuat dan dipratinjau secara native Android; tidak membuka halaman web.

Build Android penuh dan pemeriksaan hasil PDF perlu dilakukan melalui GitHub Actions/perangkat Android.


## Update 8 — Tombol Upload Foto Henkaten untuk Guest

- Tombol **UPLOAD / GANTI FOTO HENKATEN** dipindahkan ke bawah foto pada halaman Detail Henkaten agar mudah ditemukan; tidak lagi tersembunyi di deretan tombol bagian bawah.
- Tombol ditampilkan untuk role Guest dan Admin dengan normalisasi huruf besar/kecil, spasi, serta label role yang memiliki awalan Guest/Admin.
- Setelah memilih foto, tombol **SIMPAN FOTO KE GOOGLE DRIVE** tampil tepat di bawahnya.
- Server memvalidasi role dari token sesi Apps Script, bukan dari nilai role yang dikirim aplikasi. Aksi ini hanya mengganti URL foto lampiran pada kolom I di Sheet1; field Henkaten lainnya tidak disentuh.
- Pesan sukses hanya ditampilkan setelah Apps Script mengembalikan respons sukses.

### Pemasangan Update 8
Ganti isi file `Native_API_Bridge` pada Apps Script dengan `Native_API_Bridge.gs` dari paket Update 8, simpan, lalu deploy Web App sebagai versi baru. Jangan mengganti `Kode.gs` atau `Index.html`. Setelah itu perbarui source Android di GitHub menggunakan folder proyek dalam ZIP dan jalankan GitHub Actions.


## Update 10
- Role `User` pada sheet `Users` diperlakukan sebagai akun Guest untuk aksi terbatas memperbarui foto Henkaten saja.
- Grafik: keterangan disederhanakan dan kategori 5R ditampilkan dalam Bahasa Indonesia (Ringkas, Rapi, Resik, Rawat, Rajin).
- Menghapus keterangan bantuan Guest di halaman detail Henkaten.
- Update Apps Script bridge diperlukan agar izin upload foto berlaku di server.
