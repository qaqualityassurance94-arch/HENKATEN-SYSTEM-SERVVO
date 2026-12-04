# Checklist Pengujian Android Native Henkaten SERVVO

## Filter dan dashboard
- [ ] Beranda: filter bulan, tahun, lokasi/area, status; tombol tampil/sembunyi.
- [ ] Henkaten: filter bulan, tahun, lokasi, status, dan kategori multi-pilih.
- [ ] Safety dan 5R: filter bulan, tahun, lokasi/area, status; tombol tampil/sembunyi.
- [ ] Satu record Machine + Material menambah hitungan kedua kategori.

## Henkaten
- [ ] Daftar menampilkan No Dokumen, bukan ID internal.
- [ ] Kategori dapat memilih satu sampai empat pilihan.
- [ ] Verifikasi hanya Verified/Unverified.
- [ ] Status hanya Open/Close/Hold.
- [ ] Tanggal dipilih lewat date picker; Lot Tanggal dapat kosong.
- [ ] Input/edit foto; simpan dan cek tautan foto pada Sheet1.
- [ ] Edit (Admin) memperbarui record yang benar.
- [ ] View PDF menampilkan semua halaman, foto, dan data sebelum simpan.

## MoM Weekly
- [ ] Input MoM dengan beberapa item review.
- [ ] Ambil item dari sesi MoM sebelumnya.
- [ ] Edit MoM, termasuk tambah/hapus item.
- [ ] Upload foto Board/Meeting.
- [ ] View PDF landscape memuat metadata, semua item, dan foto sebelum simpan.

## Safety dan 5R
- [ ] Input/edit status hanya Open/Close.
- [ ] Tanggal Close boleh kosong.
- [ ] Rekomendasi, peraturan/standard, Improvement Activity tampil.
- [ ] Foto sebelum dan sesudah dapat dipilih dan tampil di PDF.
- [ ] Status pada 5R berasal dari kolom Status, bukan URL foto.
- [ ] View PDF menampilkan seluruh halaman dan foto sebelum simpan.

## Keamanan dan regresi
- [ ] Login sesuai akun/role.
- [ ] Web App lama tetap dapat digunakan.
- [ ] Data yang dibuat/diubah Android terlihat di Google Sheets.
- [ ] Uji pada salinan spreadsheet sebelum pemakaian produksi.


## Update 4 — Pemeriksaan tambahan
- [ ] Guest dapat memilih dan memperbarui foto Henkaten tanpa mengubah kolom data lain.
- [ ] Detail Henkaten terbuka sebagai halaman native, bukan popup, dengan urutan field sesuai permintaan.
- [ ] Detail MoM terbuka sebagai halaman native; Tanggal, Ruangan, Peserta tersusun vertikal.
- [ ] Detail MoM menampilkan foto Board, foto Meeting, dan seluruh item JSON.
- [ ] Detail Safety/5R terbuka sebagai halaman native dan menampilkan semua field serta foto.
- [ ] Pratinjau PDF terbuka sebagai halaman penuh, bukan dialog.
- [ ] PDF gabungan Henkaten mengikuti filter yang sedang aktif, menyertakan foto, dan menampilkan tanda tangan QA Supervisor di bagian akhir.
- [ ] Setelah menyimpan PDF, file dapat dibuka dan jumlah halaman sesuai.


## Update 5 checks
- [ ] Login sebagai Guest, buka Henkaten, pilih Update Foto, unggah foto, dan pastikan hanya kolom foto yang berubah.
- [ ] Input/edit MoM hanya menampilkan satu pilihan Foto Meeting dan PDF menampilkan foto Meeting.
- [ ] Filter Safety dan 5R, lalu buat Summary PDF; periksa foto evidence dan tanda tangan.
- [ ] Pastikan data tanggal terbaru tampil di atas pada semua daftar dan Beranda.
- [ ] Aktifkan mode gelap, tutup/buka aplikasi, pastikan pilihan tetap tersimpan.
- [ ] Pastikan filter di Beranda/Henkaten/Safety/5R tersembunyi saat awal.
- [ ] Buka halaman Grafik dari navigasi bawah.


## Update 7 — Pemeriksaan tambahan
- [ ] Grafik: pilih Henkaten, Safety, dan 5R; pastikan data berubah sesuai modul.
- [ ] Grafik: uji filter bulan, tahun, lokasi/area, dan status serta tombol reset.
- [ ] Grafik donat Henkaten: satu record dengan kategori Machine dan Material harus dihitung pada keduanya.
- [ ] Grafik progress: persentase Open/Close/Hold sesuai data yang difilter.
- [ ] Summary Safety: header dua tingkat, kolom foto evidence dan Henkaten, tanggal Open/Close, status, periode/lokasi, dan tanda tangan.
- [ ] Summary 5R: field dan foto mengikuti indeks data 5R; tidak tertukar dengan data Safety.
- [ ] Pratinjau PDF di Android: periksa teks panjang, foto Drive, halaman lanjutan, dan tanda tangan.
