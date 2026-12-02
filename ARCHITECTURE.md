# Rancangan Migrasi Native Henkaten SERVVO

## Target arsitektur

Android (Kotlin + Jetpack Compose)
→ HTTPS POST + token sesi
→ Google Apps Script `doPost()` API bridge
→ fungsi backend Henkaten yang sudah ada
→ Google Sheets dan Google Drive yang sama.

Web app lama tetap memakai `doGet()` + `google.script.run`. API native ditambahkan sebagai jalur kedua, bukan menggantikan web.

## Peta fitur sumber

| Fitur dari sistem lama | Layanan Apps Script yang dipakai | Tampilan native target |
|---|---|---|
| Henkaten 4M | `getHenkatenData`, `tambahHenkaten`, `updateHenkaten`, `getHenkatenDetailForSummary`, `updateGambarOnly` | Dashboard ringkas, daftar kartu, filter 4M, detail, input/edit, foto, ringkasan |
| MoM Weekly Review | `getMomWeeklyData`, `getMomDetailForView`, `tambahMomWeekly`, `updateMomWeekly` | Daftar sesi, form sesi, editor item, impor sesi sebelumnya, detail/cetak |
| Safety Factory | `getSafetyData`, `getSafetyDetail`, `simpanDataSafety`, `updateSafety`, `updateFotoCustom`, `hapusFotoCustom` | Daftar temuan, filter, input/edit, foto evidence dan henkaten, detail, laporan |
| 5S / 5R Factory | `get5RData`, `get5RDetail`, `simpanData5R`, `update5R`, `updateFotoCustom`, `hapusFotoCustom` | Daftar temuan, filter, input/edit, foto, detail, laporan |
| Referensi & Prosedur | `getReferensiData` | Daftar dokumen, buka/download file |
| Backup/restore | Native bridge lintas sheet | Backup ZIP, pemilihan file, konfirmasi restore |
| Download/laporan | Data dari fungsi di atas | CSV, XLSX, PDF native dengan layout mobile/print |

## Navigasi Android

- Bottom navigation: Beranda, Henkaten, MoM, Safety, 5R.
- Menu atas: Referensi & Prosedur, Backup & Restore (Admin), profil/logout.
- Setiap modul memakai halaman penuh, bukan sidebar overlay.
- Daftar memakai kartu pada layar sempit; detail memakai halaman khusus agar tidak terpotong.
- Form memakai komponen native, field bertumpuk, tombol aksi tetap mudah dijangkau.

## Kontrol akses

1. Login memanggil `checkLogin()` di Apps Script.
2. Server mengeluarkan token acak dan menyimpan username/nama/role di ScriptCache.
3. Request berikutnya membawa token.
4. Server mengambil role dari sesi, bukan dari nilai role yang dikirim aplikasi.
5. Aksi Admin (backup/restore dan edit Henkaten sesuai aturan backend) divalidasi server-side.

## Tahap implementasi

1. Fondasi API, autentikasi, navigasi, pembacaan data, dan form tambah dasar (paket preview ini).
2. Detail dan edit seluruh modul, aturan izin setiap tombol, validasi form yang sama dengan web.
3. Upload foto/dokumen, kamera/galeri, preview file dan pengelolaan Drive.
4. Ekspor XLSX/PDF dan cetak dengan format laporan yang setara dengan web.
5. Backup/restore foto penuh, uji beban, uji role, dan regresi dengan web lama.
6. Build release bertanda tangan dan uji lapangan di perangkat Android.

## Batasan yang diketahui dari source

- Fungsi backup/restore lama tidak mencakup seluruh modul Safety dan 5R. Bridge native menambahkan backup lintas lima sheet bisnis, namun ZIP awal mempertahankan URL Drive dan tidak menyertakan bytes foto.
- Native preview belum memigrasikan semua detail, edit, lampiran, XLSX, dan PDF. Jangan gunakan sebagai pengganti produksi sebelum tahap regresi selesai.
