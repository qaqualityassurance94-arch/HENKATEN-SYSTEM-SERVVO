# Checklist uji awal native

## Sebelum build
- [ ] Tambahkan `Native_API_Bridge.gs` ke project Apps Script aktif.
- [ ] Deploy versi baru dari deployment yang sama.
- [ ] Pastikan URL `/exec` tetap sama atau perbarui `APPS_SCRIPT_URL`.
- [ ] Tes `doPost` login dari aplikasi; jangan langsung mencoba restore.

## Uji aplikasi
- [ ] Login Admin dan User.
- [ ] Pastikan role tampil sesuai sheet `Users`.
- [ ] Beranda memuat hitungan dari lima sheet.
- [ ] Daftar Henkaten tampil dan pencarian/filter kategori berfungsi.
- [ ] Input satu data uji Henkaten lalu pastikan muncul di web lama.
- [ ] Input satu MoM, Safety, dan 5R; pastikan data muncul di Google Sheets dan web lama.
- [ ] Buka Referensi dan uji tautan dokumen.
- [ ] Uji CSV pada perangkat Android.
- [ ] Admin membuat backup ZIP; periksa `database.json` di dalam ZIP.
- [ ] Hanya Admin yang dapat menjalankan backup/restore.
- [ ] Jangan uji restore pada database produksi sebelum membuat salinan spreadsheet.

## Uji regresi yang masih harus ditambahkan sebelum rilis
- [ ] Edit seluruh modul.
- [ ] Upload foto/dokumen dari kamera dan galeri.
- [ ] Hasil XLSX dan PDF dibandingkan dengan laporan web lama.
- [ ] Hak akses per aksi dibandingkan dengan UI web lama.
- [ ] Restore pada salinan spreadsheet, termasuk validasi link foto Drive.
