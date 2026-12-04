/**
 * HENKATEN SERVVO - Native Android API Bridge
 * Tambahkan seluruh blok ini ke BAGIAN PALING BAWAH Kode.gs yang sekarang.
 * doGet() dan semua fungsi lama tidak diubah.
 *
 * API memakai token server-side (ScriptCache). Android tidak boleh mengirim role
 * sebagai sumber otorisasi; role selalu dibaca ulang dari sesi hasil checkLogin().
 */
function doPost(e) {
  try {
    var req = JSON.parse((e && e.postData && e.postData.contents) || '{}');
    var action = String(req.action || '').trim();
    var args = Array.isArray(req.args) ? req.args : [];
    var token = String(req.token || '');

    if (action === 'login') {
      var loginResult = checkLogin(String(args[0] || ''), String(args[1] || ''));
      if (!loginResult || !loginResult.success) {
        return henkatenNativeJson_({ ok: false, message: (loginResult && loginResult.message) || 'Login gagal.' });
      }
      var tokenValue = Utilities.getUuid().replace(/-/g, '') + Utilities.getUuid().replace(/-/g, '');
      var session = {
        username: loginResult.user.username,
        nama: loginResult.user.nama,
        role: loginResult.user.role,
        createdAt: new Date().toISOString()
      };
      CacheService.getScriptCache().put('HKN_NATIVE_' + tokenValue, JSON.stringify(session), 21600);
      return henkatenNativeJson_({ ok: true, data: { token: tokenValue, user: session } });
    }

    if (action === 'health') {
      return henkatenNativeJson_({ ok: true, data: { service: 'Henkaten SERVVO Native API', version: 1 } });
    }

    var cache = CacheService.getScriptCache();
    var sessionJson = token ? cache.get('HKN_NATIVE_' + token) : null;
    if (!sessionJson) {
      return henkatenNativeJson_({ ok: false, message: 'Sesi berakhir. Silakan login kembali.', code: 'AUTH_REQUIRED' });
    }
    var sessionData = JSON.parse(sessionJson);

    if (action === 'logout') {
      cache.remove('HKN_NATIVE_' + token);
      return henkatenNativeJson_({ ok: true, data: { loggedOut: true } });
    }

    var result = henkatenNativeDispatch_(action, args, sessionData);
    return henkatenNativeJson_({ ok: true, data: result });
  } catch (err) {
    return henkatenNativeJson_({ ok: false, message: String(err && err.message ? err.message : err) });
  }
}

function henkatenNativeJson_(payload) {
  return ContentService.createTextOutput(JSON.stringify(payload))
    .setMimeType(ContentService.MimeType.JSON);
}

function henkatenNativeRequireAdmin_(session) {
  if (!session || String(session.role || '').trim().toLowerCase() !== 'admin') {
    throw new Error('Akses ditolak. Fitur ini hanya untuk Admin.');
  }
}

function henkatenNativeDispatch_(action, a, session) {
  var role = String(session.role || '');
  switch (action) {
    // Henkaten 4M
    case 'getHenkatenData': return getHenkatenData();
    case 'getHenkatenDetailForSummary': return getHenkatenDetailForSummary(a[0]);
    case 'tambahHenkaten': return tambahHenkaten(a[0] || {}, role);
    case 'updateHenkaten': return updateHenkaten(a[0] || {}, role);
    case 'nativeUpdateHenkatenPhoto': return henkatenNativeUpdateHenkatenPhoto_(a[0], a[1] || {}, session);
    case 'updateGambarOnly': henkatenNativeRequireAdmin_(session); return updateGambarOnly(a[0], a[1] || {});

    // MoM Weekly Review
    case 'getMomWeeklyData': return henkatenNativeGetMomWeeklyData_();
    case 'getMomDetailForView': return getMomDetailForView(a[0]);
    case 'tambahMomWeekly': return tambahMomWeekly(a[0] || {}, role);
    case 'updateMomWeekly': return updateMomWeekly(a[0] || {}, role);

    // Referensi & Prosedur
    case 'getReferensiData': return getReferensiData();

    // Safety Factory
    case 'getSafetyData': return getSafetyData();
    case 'getSafetyDetail': return getSafetyDetail(a[0]);
    case 'simpanDataSafety': return simpanDataSafety(a[0] || {}, role);
    case 'updateSafety': return updateSafety(a[0] || {}, role);

    // 5S / 5R Factory
    case 'get5RData': return get5RData();
    case 'get5RDetail': return get5RDetail(a[0]);
    case 'simpanData5R': return simpanData5R(a[0] || {}, role);
    case 'update5R': return update5R(a[0] || {}, role);
    case 'updateFotoCustom': return updateFotoCustom(a[0], a[1], a[2], a[3] || {});
    case 'hapusFotoCustom': return hapusFotoCustom(a[0], a[1], a[2]);

    // Backup & Restore - data pengguna hanya boleh dibaca Admin
    case 'getFullBackupData': henkatenNativeRequireAdmin_(session); return getFullBackupData();
    case 'prosesBackupData': henkatenNativeRequireAdmin_(session); return prosesBackupData(a[0] || {});
    case 'prosesBackupDataZipBaru': return prosesBackupDataZipBaru(a[0] || {}, role);
    case 'restoreFullBackupData': return restoreFullBackupData(a[0] || {}, a[1] || [], role);
    case 'nativeBackupAll': return henkatenNativeBackupAll_(session);
    case 'nativeRestoreAll': return henkatenNativeRestoreAll_(a[0] || {}, session);

    default: throw new Error('Aksi API tidak dikenal: ' + action);
  }
}



/** Baca MoM native langsung dari sheet dan lewati satu baris header saja.
 * Ini menghindari data baris pertama terlewat oleh helper web lama. */
function henkatenNativeGetMomWeeklyData_() {
  var sh = SpreadsheetApp.getActiveSpreadsheet().getSheetByName('MOM_Weekly');
  if (!sh) return [];
  var values = sh.getDataRange().getValues();
  if (values.length <= 1) return [];
  values.shift();
  return values.map(function(row) {
    var date = row[1];
    if (date instanceof Date) date = Utilities.formatDate(date, Session.getScriptTimeZone(), 'yyyy-MM-dd');
    return [row[0], date, row[2], row[3], row[4], row[5], row[6]];
  });
}

/**
 * Guest hanya diberi izin memperbarui foto lampiran Henkaten, bukan mengubah
 * field data lainnya. Admin juga dapat memakai jalur foto khusus ini.
 */
function henkatenNativeUpdateHenkatenPhoto_(id, fileObj, session) {
  var role = String(session && session.role || '').trim().toLowerCase().replace(/[^a-z]/g, '');
  // Pada sheet Users, akun Guest yang dipakai di aplikasi tersimpan dengan Role "User".
  // Karena itu role User diperlakukan sebagai Guest untuk aksi terbatas memperbarui foto saja.
  var canUpdatePhoto = role === 'guest' || role.indexOf('guest') === 0 ||
                      role === 'user' || role.indexOf('user') === 0 ||
                      role === 'admin' || role.indexOf('admin') === 0;
  if (!canUpdatePhoto) {
    throw new Error('Akses ditolak. Fitur Update Foto Henkaten tersedia untuk akun Guest (Role User) atau Admin. Role sesi saat ini: ' + String(session && session.role || '(kosong)'));
  }
  if (!id || !fileObj || !fileObj.data) throw new Error('ID Henkaten dan file foto wajib diisi.');
  var ss = SpreadsheetApp.getActiveSpreadsheet();
  var sh = ss.getSheetByName('Sheet1');
  if (!sh) throw new Error('Sheet Henkaten tidak ditemukan.');
  var values = sh.getDataRange().getValues();
  for (var i = 1; i < values.length; i++) {
    if (String(values[i][0]).trim() === String(id).trim()) {
      var url = simpanFotoKeDrive(fileObj);
      if (!url || String(url).indexOf('Error Upload Foto:') === 0) {
        throw new Error(String(url || 'Upload foto gagal.'));
      }
      sh.getRange(i + 1, 9).setValue(url);
      return { status: 'success', message: 'Foto lampiran Henkaten berhasil diperbarui.' };
    }
  }
  throw new Error('Data Henkaten tidak ditemukan.');
}

/** Backup/restore native lintas modul. File foto tetap berada di folder Google Drive
 * yang sama; URL foto dalam setiap sheet ikut tersimpan dan dipulihkan. */
function henkatenNativeBackupAll_(session) {
  henkatenNativeRequireAdmin_(session);
  var ss = SpreadsheetApp.getActiveSpreadsheet();
  var names = ['Sheet1', 'MOM_Weekly', 'Referensi_Prosedur', 'Safety_Data', 'Data_5R'];
  var db = {};
  names.forEach(function(name) {
    var sh = ss.getSheetByName(name);
    db[name] = sh ? sh.getDataRange().getValues().map(function(row) {
      return row.map(function(value) {
        return value instanceof Date ? Utilities.formatDate(value, Session.getScriptTimeZone(), "yyyy-MM-dd'T'HH:mm:ss") : value;
      });
    }) : [];
  });
  var json = JSON.stringify({ format: 'HENKATEN_SERVVO_NATIVE_BACKUP_V1', createdAt: new Date().toISOString(), sheets: db });
  var blob = Utilities.newBlob(json, 'application/json', 'database.json');
  var zip = Utilities.zip([blob], 'HENKATEN_SERVVO_NATIVE_BACKUP_' + Utilities.formatDate(new Date(), Session.getScriptTimeZone(), 'yyyyMMdd_HHmmss') + '.zip');
  return {
    success: true,
    fileName: zip.getName(),
    mimeType: 'application/zip',
    base64: Utilities.base64Encode(zip.getBytes()),
    note: 'URL foto/dokumen tetap menunjuk ke file yang ada di Google Drive; file biner foto tidak disalin ke ZIP ini.'
  };
}

function henkatenNativeRestoreAll_(backupObject, session) {
  henkatenNativeRequireAdmin_(session);
  if (!backupObject || !backupObject.sheets) throw new Error('Format backup tidak valid.');
  var ss = SpreadsheetApp.getActiveSpreadsheet();
  var allowed = ['Sheet1', 'MOM_Weekly', 'Referensi_Prosedur', 'Safety_Data', 'Data_5R'];
  var restored = [];
  allowed.forEach(function(name) {
    var rows = backupObject.sheets[name];
    if (!Array.isArray(rows) || rows.length === 0) return;
    var sh = ss.getSheetByName(name) || ss.insertSheet(name);
    sh.clearContents();
    var width = Math.max.apply(null, rows.map(function(row) { return Array.isArray(row) ? row.length : 0; }));
    var values = rows.map(function(row) {
      var out = Array.isArray(row) ? row.slice() : [];
      while (out.length < width) out.push('');
      return out;
    });
    if (width > 0) sh.getRange(1, 1, values.length, width).setValues(values);
    restored.push(name);
  });
  return { success: true, message: 'Restore selesai untuk: ' + restored.join(', '), sheets: restored };
}
