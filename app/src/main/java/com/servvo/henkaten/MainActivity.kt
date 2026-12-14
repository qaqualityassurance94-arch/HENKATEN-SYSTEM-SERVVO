package com.servvo.henkaten

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.graphics.Paint
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.ParcelFileDescriptor
import android.graphics.pdf.PdfRenderer
import java.io.File
import android.graphics.pdf.PdfDocument
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.*
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayInputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.ZipInputStream

private val ServvoRed = Color(0xFFE31E24)
private val LocalDarkMode = compositionLocalOf { false }
@Composable private fun inkColor() = if (LocalDarkMode.current) Color(0xFFE8ECF4) else Color(0xFF172033)
@Composable private fun mutedColor() = if (LocalDarkMode.current) Color(0xFFADB7C8) else Color(0xFF687386)
@Composable private fun pageColor() = if (LocalDarkMode.current) Color(0xFF101722) else Color(0xFFF5F7FA)
@Composable private fun cardColor() = if (LocalDarkMode.current) Color(0xFF1C2735) else Color.White
private val gson = Gson()

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(245, 247, 250)
        window.navigationBarColor = android.graphics.Color.WHITE
        window.decorView.systemUiVisibility = android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        setContent { HenkatenNativeApp() }
    }
}

private data class UserSession(val token: String, val username: String, val nama: String, val role: String)

/** Guest/Admin boleh memperbarui foto lampiran saja. Pemeriksaan server tetap wajib. */
private fun canUpdateHenkatenPhoto(role: String): Boolean {
    val normalized = role.trim().lowercase().replace(Regex("[^a-z]"), "")
    return normalized == "guest" || normalized.startsWith("guest") || normalized == "user" || normalized.startsWith("user") || normalized == "admin" || normalized.startsWith("admin")
}

private object SessionStore {
    private const val PREF = "henkaten_native_session"
    fun load(context: Context): UserSession? {
        val p = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val token = p.getString("token", null) ?: return null
        return UserSession(token, p.getString("username", "") ?: "", p.getString("nama", "") ?: "", p.getString("role", "User") ?: "User")
    }
    fun save(context: Context, s: UserSession) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("token", s.token).putString("username", s.username)
            .putString("nama", s.nama).putString("role", s.role).apply()
    }
    fun clear(context: Context) { context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().clear().apply() }
}

private object HenkatenApi {
    private val client = OkHttpClient.Builder().followRedirects(true).followSslRedirects(true).build()
    private val media = "application/json; charset=utf-8".toMediaType()

    suspend fun call(action: String, args: List<Any?> = emptyList(), token: String? = null): JsonElement = withContext(Dispatchers.IO) {
        val payload = mapOf("action" to action, "args" to args, "token" to (token ?: ""))
        val body = gson.toJson(payload).toRequestBody(media)
        val request = Request.Builder().url(BuildConfig.APPS_SCRIPT_URL).post(body).build()
        client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) error("Server HTTP ${response.code}: ${raw.take(250)}")
            val parsed = JsonParser.parseString(raw).asJsonObject
            if (parsed.get("ok")?.asBoolean != true) {
                val code = parsed.get("code")?.asString
                val message = parsed.get("message")?.asString ?: "Permintaan gagal."
                if (code == "AUTH_REQUIRED") error("AUTH_REQUIRED:$message") else error(message)
            }
            parsed.get("data") ?: JsonObject()
        }
    }
}

private fun JsonElement?.str(default: String = "-"): String = try {
    if (this == null || this.isJsonNull) default else if (this.isJsonPrimitive) this.asString else this.toString()
} catch (_: Exception) { default }
private fun JsonElement?.rows(): List<JsonArray> = try {
    this?.asJsonArray?.mapNotNull { if (it.isJsonArray) it.asJsonArray else null } ?: emptyList()
} catch (_: Exception) { emptyList() }
private fun JsonArray.cell(i: Int): String = try { get(i).str("") } catch (_: Exception) { "" }
private fun csvEscape(v: String) = "\"${v.replace("\"", "\"\"")}\""
private fun saveResultMessage(result: JsonObject, form: Map<String, Any?>, fallback: String): String {
    val status = result.get("status").str("").trim()
    val message = result.get("message").str(fallback)
    if (status.equals("error", true) || status.equals("failed", true)) throw IllegalStateException(message)
    val photoKeys = listOf("fotoFile", "fotoHenkatenFile", "fotoBoard", "fotoMeeting")
    val uploaded = photoKeys.count { key ->
        val photo = form[key] as? Map<*, *>
        val data = photo?.get("data")?.toString().orEmpty()
        data.isNotBlank() && data != "null"
    }
    return if (uploaded > 0) "$message $uploaded foto berhasil diunggah ke Google Drive." else message
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HenkatenNativeApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var session by remember { mutableStateOf(SessionStore.load(context)) }
    var page by remember { mutableStateOf("Beranda") }
    var darkMode by remember { mutableStateOf(context.getSharedPreferences("henkaten_ui", Context.MODE_PRIVATE).getBoolean("dark_mode", false)) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var info by remember { mutableStateOf("") }
    var henkaten by remember { mutableStateOf(emptyList<JsonArray>()) }
    var mom by remember { mutableStateOf(emptyList<JsonArray>()) }
    var safety by remember { mutableStateOf(emptyList<JsonArray>()) }
    var fiveR by remember { mutableStateOf(emptyList<JsonArray>()) }
    var references by remember { mutableStateOf(emptyList<JsonArray>()) }
    var showMore by remember { mutableStateOf(false) }
    var exportBytes by remember { mutableStateOf<ByteArray?>(null) }
    var exportName by remember { mutableStateOf("Henkaten") }
    var pdfPreviewPages by remember { mutableStateOf<List<Bitmap>>(emptyList()) }; var pdfPreviewPage by remember { mutableStateOf(0) }
    var pdfPreviewName by remember { mutableStateOf("Laporan.pdf") }

    suspend fun refreshAll(s: UserSession) {
        loading = true; error = ""
        try {
            henkaten = HenkatenApi.call("getHenkatenData", token = s.token).rows()
            mom = HenkatenApi.call("getMomWeeklyData", token = s.token).rows()
            safety = HenkatenApi.call("getSafetyData", token = s.token).rows()
            fiveR = HenkatenApi.call("get5RData", token = s.token).rows()
            references = HenkatenApi.call("getReferensiData", token = s.token).rows()
        } catch (e: Exception) {
            val msg = e.message ?: "Gagal memuat data."
            if (msg.startsWith("AUTH_REQUIRED:")) {
                SessionStore.clear(context); session = null
            } else error = msg
        } finally { loading = false }
    }

    LaunchedEffect(session?.token) { session?.let { refreshAll(it) } }

    if (session == null) {
        LoginScreen(loading = loading, error = error, onLogin = { username, password ->
            scope.launch {
                loading = true; error = ""
                try {
                    val data = HenkatenApi.call("login", listOf(username, password)).asJsonObject
                    val u = data.getAsJsonObject("user")
                    val s = UserSession(data.get("token").asString, u.get("username").str(""), u.get("nama").str(""), u.get("role").str("User"))
                    SessionStore.save(context, s); session = s; page = "Beranda"
                } catch (e: Exception) { error = e.message ?: "Login gagal." }
                finally { loading = false }
            }
        })
        return
    }

    val activeSession = session!!
    val createDocument = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val bytes = exportBytes
        if (uri != null && bytes != null) {
            runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }; info = "Backup berhasil disimpan." }
                .onFailure { error = "Gagal menyimpan file: ${it.message}" }
        }
        exportBytes = null
    }
    val createCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val bytes = exportBytes
        if (uri != null && bytes != null) {
            runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }; info = "File CSV berhasil disimpan." }
                .onFailure { error = "Gagal menyimpan CSV: ${it.message}" }
        }
        exportBytes = null
    }
    val createPdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val bytes = exportBytes
        if (uri != null && bytes != null) {
            runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }; info = "PDF berhasil disimpan." }
                .onFailure { error = "Gagal menyimpan PDF: ${it.message}" }
        }
        exportBytes = null
    }
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            loading = true; error = ""
            try {
                val jsonText = withContext(Dispatchers.IO) {
                    val input = context.contentResolver.openInputStream(uri) ?: throw IllegalStateException("File tidak dapat dibuka")
                    var found = ""
                    ZipInputStream(input).use { zip ->
                        while (true) {
                            val entry = zip.nextEntry ?: break
                            if (entry.name.endsWith("database.json")) {
                                val out = ByteArrayOutputStream(); zip.copyTo(out); found = out.toString("UTF-8"); break
                            }
                        }
                    }
                    if (found.isBlank()) throw IllegalStateException("database.json tidak ditemukan di dalam ZIP.")
                    found
                }
                val db = JsonParser.parseString(jsonText)
                HenkatenApi.call("nativeRestoreAll", listOf(db), activeSession.token)
                refreshAll(activeSession); info = "Restore database lintas modul berhasil. Foto tetap menggunakan tautan Google Drive yang tersimpan di database."
            } catch (e: Exception) { error = e.message ?: "Restore gagal." }
            finally { loading = false }
        }
    }

    CompositionLocalProvider(LocalDarkMode provides darkMode) {
    Scaffold(
        containerColor = pageColor(),
        topBar = {
            if (pdfPreviewPages.isEmpty()) TopAppBar(
                title = { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) { Image(painterResource(R.drawable.app_logo), null, Modifier.size(38.dp)); Column { Text("HENKATEN SERVVO", fontWeight = FontWeight.Black, fontSize = 17.sp, color = ServvoRed); Text("Quality Assurance Dept.", fontSize = 10.sp, color = mutedColor()) } } },
                actions = {
                    IconButton(onClick = { darkMode = !darkMode; context.getSharedPreferences("henkaten_ui", Context.MODE_PRIVATE).edit().putBoolean("dark_mode", darkMode).apply() }) { Icon(if (darkMode) Icons.Default.LightMode else Icons.Default.DarkMode, "Ganti mode terang/gelap") }
                    IconButton(onClick = { scope.launch { refreshAll(activeSession) } }) { Icon(Icons.Default.Refresh, "Refresh") }
                    Box {
                        IconButton(onClick = { showMore = true }) { Icon(Icons.Default.MoreVert, "Menu lainnya") }
                        DropdownMenu(expanded = showMore, onDismissRequest = { showMore = false }) {
                            DropdownMenuItem(text = { Text("Referensi & Prosedur") }, leadingIcon = { Icon(Icons.Default.MenuBook, null) }, onClick = { page = "Referensi"; showMore = false })
                            if (activeSession.role.equals("Admin", true)) DropdownMenuItem(text = { Text("Backup & Restore") }, leadingIcon = { Icon(Icons.Default.Backup, null) }, onClick = { page = "Backup"; showMore = false })
                            DropdownMenuItem(text = { Text("Keluar (${activeSession.nama})") }, leadingIcon = { Icon(Icons.Default.Logout, null) }, onClick = {
                                scope.launch { runCatching { HenkatenApi.call("logout", token = activeSession.token) }; SessionStore.clear(context); session = null }
                                showMore = false
                            })
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = cardColor())
            )
        },
        bottomBar = {
            if (pdfPreviewPages.isEmpty()) NavigationBar(containerColor = cardColor()) {
                val nav = listOf("Beranda" to Icons.Default.Dashboard, "Grafik" to Icons.Default.BarChart, "Henkaten" to Icons.Default.ChangeCircle, "MoM" to Icons.Default.Groups, "Safety" to Icons.Default.HealthAndSafety, "5R" to Icons.Default.CleaningServices)
                nav.forEach { (name, icon) ->
                    NavigationBarItem(selected = page == name, onClick = { page = name }, icon = { Icon(icon, null) }, label = { Text(name, fontSize = 10.sp) })
                }
            }
        }
    ) { padding ->
        if (pdfPreviewPages.isNotEmpty() && exportBytes != null) {
            PdfPreviewScreen(pdfPreviewPages, pdfPreviewPage, pdfPreviewName, Modifier.padding(padding),
                onPageChange = { pdfPreviewPage = it },
                onSave = { createPdf.launch(pdfPreviewName); pdfPreviewPages = emptyList() },
                onClose = { pdfPreviewPages = emptyList(); exportBytes = null })
        } else Column(Modifier.fillMaxSize().padding(padding)) {
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = ServvoRed)
            if (error.isNotBlank()) MessageStrip(error, true) { error = "" }
            if (info.isNotBlank()) MessageStrip(info, false) { info = "" }
            when (page) {
                "Beranda" -> DashboardScreen(henkaten, mom, safety, fiveR, activeSession)
                "Grafik" -> GraphicsScreen(henkaten, safety, fiveR)
                "Henkaten" -> HenkatenScreen(henkaten, activeSession, onRefresh = { scope.launch { refreshAll(activeSession) } }, onInfo = { info = it }, onError = { error = it }, onPdf = { row -> scope.launch { val bytes=withContext(Dispatchers.IO) { makeRecordPdf(context, "Henkaten 4M", row) }; exportBytes=bytes; pdfPreviewName="Henkaten_${row.cell(3).ifBlank { row.cell(0) }}.pdf"; pdfPreviewPages=withContext(Dispatchers.IO) { renderPdfPages(context,bytes) }; pdfPreviewPage=0 } }, onBulkPdf = { filtered, monthValue, yearValue, locationValue, statusValue -> scope.launch { try { if (filtered.isEmpty()) error = "Tidak ada data Henkaten sesuai filter." else { val bytes = withContext(Dispatchers.IO) { makeBulkHenkatenPdf(context, filtered, monthValue, yearValue, locationValue, statusValue) }; exportBytes = bytes; pdfPreviewName = "Laporan_Henkaten_Filter.pdf"; pdfPreviewPages = withContext(Dispatchers.IO) { renderPdfPages(context, bytes) }; pdfPreviewPage = 0 } } catch (e: Exception) { error = e.message ?: "Gagal membuat PDF laporan." } } })
                "MoM" -> GenericModuleScreen("MoM Weekly Review", "MOM", mom, listOf("ID", "Tanggal", "Ruangan", "Peserta"), activeSession, onRefresh = { scope.launch { refreshAll(activeSession) } }, onExport = { exportRows("MoM", mom, createCsv, { exportBytes = it }, { exportName = it }) }, onBulkPdf = {}, onInfo = { info = it }, onError = { error = it }, onPdf = { row -> scope.launch { val bytes=withContext(Dispatchers.IO) { makeRecordPdf(context, "MoM Weekly Review", row) }; exportBytes=bytes; pdfPreviewName="MoM_${row.cell(0)}.pdf"; pdfPreviewPages=withContext(Dispatchers.IO) { renderPdfPages(context,bytes) }; pdfPreviewPage=0 } })
                "Safety" -> GenericModuleScreen("Safety Factory", "SAFETY", safety, listOf("ID", "Tanggal Open", "Tanggal Close", "Lokasi", "Area", "Temuan Bahaya", "Saran / Rekomendasi", "Foto Sebelum (Evidence)", "Status", "Peraturan Perundangan", "Foto Sesudah (Henkaten)", "Improvement Activity"), activeSession, onRefresh = { scope.launch { refreshAll(activeSession) } }, onExport = { exportRows("Safety", safety, createCsv, { exportBytes = it }, { exportName = it }) }, onBulkPdf = { rows -> scope.launch { try { if (rows.isEmpty()) error = "Tidak ada data Safety sesuai filter." else { val bytes = withContext(Dispatchers.IO) { makeBulkSafety5RPdf(context, "SAFETY", rows) }; exportBytes = bytes; pdfPreviewName = "Summary_Safety.pdf"; pdfPreviewPages = withContext(Dispatchers.IO) { renderPdfPages(context, bytes) }; pdfPreviewPage = 0 } } catch (e: Exception) { error = e.message ?: "Gagal membuat summary Safety." } } }, onInfo = { info = it }, onError = { error = it }, onPdf = { row -> scope.launch { val bytes=withContext(Dispatchers.IO) { makeRecordPdf(context, "Safety Factory", row) }; exportBytes=bytes; pdfPreviewName="Safety_${row.cell(0)}.pdf"; pdfPreviewPages=withContext(Dispatchers.IO) { renderPdfPages(context,bytes) }; pdfPreviewPage=0 } })
                "5R" -> GenericModuleScreen("Temuan 5S / 5R Factory", "5R", fiveR, listOf("ID", "Tanggal Open", "Tanggal Close", "Area", "Temuan Negatif", "Rekomendasi / Standard", "Foto Sebelum (Evidence)", "Status", "Peraturan / Standard", "Kategori 5R", "Foto Sesudah (Henkaten)", "Improvement Activity"), activeSession, onRefresh = { scope.launch { refreshAll(activeSession) } }, onExport = { exportRows("5R", fiveR, createCsv, { exportBytes = it }, { exportName = it }) }, onBulkPdf = { rows -> scope.launch { try { if (rows.isEmpty()) error = "Tidak ada data 5R sesuai filter." else { val bytes = withContext(Dispatchers.IO) { makeBulkSafety5RPdf(context, "5R", rows) }; exportBytes = bytes; pdfPreviewName = "Summary_5R.pdf"; pdfPreviewPages = withContext(Dispatchers.IO) { renderPdfPages(context, bytes) }; pdfPreviewPage = 0 } } catch (e: Exception) { error = e.message ?: "Gagal membuat summary 5R." } } }, onInfo = { info = it }, onError = { error = it }, onPdf = { row -> scope.launch { val bytes=withContext(Dispatchers.IO) { makeRecordPdf(context, "Temuan 5R", row) }; exportBytes=bytes; pdfPreviewName="5R_${row.cell(0)}.pdf"; pdfPreviewPages=withContext(Dispatchers.IO) { renderPdfPages(context,bytes) }; pdfPreviewPage=0 } })
                "Referensi" -> ReferenceScreen(references) { url -> runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.onFailure { error = "Tidak dapat membuka tautan." } }
                "Backup" -> BackupScreen(activeSession, onBackup = {
                    scope.launch {
                        loading = true; error = ""
                        try {
                            val res = HenkatenApi.call("nativeBackupAll", token = activeSession.token).asJsonObject
                            if (res.get("success")?.asBoolean == true) {
                                exportBytes = Base64.getDecoder().decode(res.get("base64").asString)
                                createDocument.launch(res.get("fileName").asString)
                            } else error = res.get("message").str("Backup gagal")
                        } catch (e: Exception) { error = e.message ?: "Backup gagal." }
                        finally { loading = false }
                    }
                }, onRestore = { restorePicker.launch(arrayOf("application/zip", "application/octet-stream")) }, onExport = {
                    exportRows("Henkaten", henkaten, createCsv, { exportBytes = it }, { exportName = it })
                })
                else -> DashboardScreen(henkaten, mom, safety, fiveR, activeSession)
            }
        }
    }
    }
}

@Composable
private fun PdfPreviewScreen(pages: List<Bitmap>, page: Int, name: String, modifier: Modifier = Modifier, onPageChange: (Int) -> Unit, onSave: () -> Unit, onClose: () -> Unit) {
    Column(modifier.fillMaxSize().background(pageColor()).padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Default.ArrowBack, "Kembali") }
            Column(Modifier.weight(1f)) { Text("Pratinjau PDF", fontWeight = FontWeight.Bold, color = inkColor()); Text(name, color = mutedColor(), fontSize = 11.sp) }
            Button(onClick = onSave, colors = ButtonDefaults.buttonColors(containerColor = ServvoRed)) { Icon(Icons.Default.Download, null); Text("Simpan") }
        }
        Text("Periksa seluruh halaman sebelum menyimpan", color = mutedColor(), fontSize = 12.sp, modifier = Modifier.padding(8.dp))
        if (pages.isNotEmpty()) Image(pages[page.coerceIn(pages.indices)].asImageBitmap(), contentDescription = "Pratinjau PDF halaman ${page+1}", modifier = Modifier.weight(1f).fillMaxWidth(), contentScale = ContentScale.Fit)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(enabled = page > 0, onClick = { onPageChange(page - 1) }) { Text("Sebelumnya") }
            Text("Halaman ${page + 1} / ${pages.size}", color = mutedColor(), fontSize = 12.sp)
            TextButton(enabled = page < pages.lastIndex, onClick = { onPageChange(page + 1) }) { Text("Berikutnya") }
        }
        OutlinedButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("Tutup Pratinjau") }
    }
}

@Composable
private fun DetailSection(title: String, value: String) {
    Card(colors = CardDefaults.cardColors(containerColor = cardColor()), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, fontWeight = FontWeight.Bold, color = inkColor(), fontSize = 13.sp)
            Text(value.ifBlank { "-" }, color = inkColor(), fontSize = 13.sp)
        }
    }
}

@Composable
private fun RemotePhoto(url: String, modifier: Modifier = Modifier) {
    var bitmap by remember(url) { mutableStateOf<Bitmap?>(null) }
    var loading by remember(url) { mutableStateOf(true) }
    LaunchedEffect(url) {
        loading = true
        bitmap = withContext(Dispatchers.IO) { fetchReportBitmap(url) }
        loading = false
    }
    Card(modifier = modifier, colors = CardDefaults.cardColors(containerColor = cardColor())) {
        Box(Modifier.fillMaxWidth().heightIn(min = 110.dp), contentAlignment = Alignment.Center) {
            when { bitmap != null -> Image(bitmap!!.asImageBitmap(), null, Modifier.fillMaxWidth().heightIn(max = 230.dp), contentScale = ContentScale.Fit)
                loading -> CircularProgressIndicator(color = ServvoRed, modifier = Modifier.padding(24.dp))
                else -> Text("Foto tidak tersedia", color = mutedColor(), modifier = Modifier.padding(24.dp)) }
        }
    }
}

private fun makeBulkHenkatenPdf(context: Context, rows: List<JsonArray>, month: String, year: String, location: String, status: String): ByteArray {
    require(rows.isNotEmpty()) { "Tidak ada data sesuai filter." }
    val pageW = 842; val pageH = 595; val doc = PdfDocument()
    val black = android.graphics.Color.BLACK; val gray = android.graphics.Color.rgb(225, 225, 225)
    val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = black; style = Paint.Style.STROKE; strokeWidth = 0.65f }
    val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = black; textSize = 7.3f }
    val bold = Paint(body).apply { typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD) }
    val logo = BitmapFactory.decodeResource(context.resources, R.drawable.pdf_servvo_logo)
    val widths = floatArrayOf(25f, 76f, 48f, 55f, 60f, 48f, 116f, 58f, 100f, 72f, 48f)
    val heads = listOf("No", "ID", "Tanggal", "Kategori", "No Dokumen", "Lokasi", "Deskripsi Perubahan", "Tgl Implementasi", "Reason & Target", "Foto Lampiran", "Status")
    val margin = 22f; val totalWidth = widths.sum(); val startX = (pageW - totalWidth) / 2f
    var page: PdfDocument.Page? = null; var pageNo = 0; var y = 0f
    fun wrap(text: String, paint: Paint, max: Float): List<String> {
        val words = text.ifBlank { "-" }.replace("\n", " ").split(Regex("\\s+")); val out = mutableListOf<String>(); var lineText = ""
        words.forEach { word -> val candidate = if (lineText.isBlank()) word else "$lineText $word"; if (paint.measureText(candidate) > max && lineText.isNotBlank()) { out.add(lineText); lineText = word } else lineText = candidate }
        if (lineText.isNotBlank()) out.add(lineText); return out.ifEmpty { listOf("-") }
    }
    fun cell(c: android.graphics.Canvas, text: String, rect: android.graphics.RectF, paint: Paint, pad: Float = 3f, lh: Float = 9f) {
        c.drawRect(rect, line); var yy = rect.top + pad + paint.textSize
        wrap(text, paint, rect.width() - pad * 2).forEach { t -> if (yy < rect.bottom - 1f) c.drawText(t, rect.left + pad, yy, paint); yy += lh }
    }
    fun startPage() {
        pageNo++; page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNo).create()); y = 18f
        val c = page!!.canvas
        val scale = minOf(116f / logo.width, 38f / logo.height); val w = logo.width * scale; val h = logo.height * scale
        c.drawBitmap(logo, null, android.graphics.RectF(24f, y, 24f + w, y + h), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        val center = pageW / 2f
        val t = Paint(bold).apply { textSize = 13f; textAlign = Paint.Align.CENTER }
        val st = Paint(bold).apply { textSize = 9f; textAlign = Paint.Align.CENTER; color = android.graphics.Color.rgb(227,30,36) }
        c.drawText("PT SERVVO FIRE INDONESIA", center, y + 16f, t)
        c.drawText("LAPORAN HENKATEN (4M)", center, y + 31f, st)
        c.drawText("Periode: ${listOf(month.takeIf { it != "Semua" }, year.takeIf { it.isNotBlank() }).filterNotNull().joinToString("/").ifBlank { "Semua" }}     Lokasi: ${location.ifBlank { "Semua Lokasi" }}     Status: $status", center, y + 47f, body)
        y += 57f
        var x = startX
        heads.forEachIndexed { i, htxt -> val r = android.graphics.RectF(x, y, x + widths[i], y + 28f); c.drawRect(r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = gray; style = Paint.Style.FILL }); c.drawRect(r, line); cell(c, htxt, r, bold, 2f, 8f); x += widths[i] }
        y += 28f
    }
    fun finishPage() { page?.let { doc.finishPage(it) }; page = null }
    startPage()
    rows.forEachIndexed { idx, row ->
        val values = listOf((idx+1).toString(), row.cell(0), row.cell(1), row.cell(2), row.cell(3), row.cell(4), row.cell(5), row.cell(6), row.cell(7), "", row.cell(10))
        val wrapped = values.mapIndexed { i, v -> if (i == 9) emptyList() else wrap(v, body, widths[i] - 6f) }
        val h = maxOf(46f, (wrapped.maxOfOrNull { it.size } ?: 1) * 8.5f + 8f)
        if (y + h > pageH - 92f) { finishPage(); startPage() }
        var x = startX
        values.forEachIndexed { i, v ->
            val r = android.graphics.RectF(x, y, x + widths[i], y + h)
            if (i == 9) {
                page!!.canvas.drawRect(r, line)
                val photo = fetchReportBitmap(row.cell(8))
                if (photo != null) { val scale = minOf((r.width()-6f)/photo.width, (r.height()-6f)/photo.height); val w=photo.width*scale; val hh=photo.height*scale; page!!.canvas.drawBitmap(photo,null,android.graphics.RectF(r.centerX()-w/2,r.centerY()-hh/2,r.centerX()+w/2,r.centerY()+hh/2),Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)); photo.recycle() }
                else cell(page!!.canvas, "-", r, body)
            } else cell(page!!.canvas, v, r, body)
            x += widths[i]
        }
        y += h
    }
    // Tanda tangan mengikuti blok tanda tangan di bagian akhir laporan web.
    val sign = Paint(bold).apply { textSize = 9f; textAlign = Paint.Align.CENTER }
    val sx = pageW - 115f
    page!!.canvas.drawText("Dilaporkan Oleh,", sx, pageH - 58f, sign)
    page!!.canvas.drawText("Hermawan .s", sx, pageH - 25f, sign)
    page!!.canvas.drawText("QA Supervisor", sx, pageH - 13f, sign)
    finishPage(); logo.recycle()
    val out = ByteArrayOutputStream(); doc.writeTo(out); doc.close(); return out.toByteArray()
}

@Composable
private fun GraphicsScreen(h: List<JsonArray>, safety: List<JsonArray>, fiveR: List<JsonArray>) {
    var module by remember { mutableStateOf("Henkaten") }
    var month by remember { mutableStateOf("Semua") }
    var year by remember { mutableStateOf("") }
    var location by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Semua") }
    var showFilters by remember { mutableStateOf(false) }
    val source = when (module) { "Safety" -> safety; "5R" -> fiveR; else -> h }
    val dateIndex = 1
    val locationIndex = if (module == "Henkaten") 4 else 3
    val statusIndex = when (module) { "Henkaten" -> 10; "Safety" -> 8; else -> 7 }
    val filtered = source.filter { row ->
        val date = row.cell(dateIndex)
        (month == "Semua" || date.drop(5).take(2) == month) &&
        (year.isBlank() || date.startsWith(year)) &&
        (location.isBlank() || row.cell(locationIndex).contains(location, true)) &&
        (status == "Semua" || row.cell(statusIndex).equals(status, true))
    }
    val statusOptions = if (module == "Henkaten") listOf("Semua", "OPEN", "CLOSE", "HOLD") else listOf("Semua", "OPEN", "CLOSE")
    val categoryNames: List<String>
    val categoryCounts: List<Int>
    when (module) {
        "Henkaten" -> {
            categoryNames = listOf("Man", "Method", "Machine", "Material")
            categoryCounts = categoryNames.map { c -> filtered.count { row -> row.cell(2).contains(c, true) } }
        }
        "5R" -> {
            val categorySourceNames = listOf("Seiri", "Seiton", "Seiso", "Seiketsu", "Shitsuke")
            categoryNames = listOf("Ringkas", "Rapi", "Resik", "Rawat", "Rajin")
            categoryCounts = categorySourceNames.map { sourceName ->
                val indonesiaName = when (sourceName) {
                    "Seiri" -> "Ringkas"
                    "Seiton" -> "Rapi"
                    "Seiso" -> "Resik"
                    "Seiketsu" -> "Rawat"
                    else -> "Rajin"
                }
                filtered.count { row ->
                    row.cell(9).contains(sourceName, true) || row.cell(9).contains(indonesiaName, true)
                }
            }
        }
        else -> {
            val areas = filtered.map { it.cell(4).ifBlank { "Lainnya" } }.distinct().sorted().take(6)
            categoryNames = if (areas.isEmpty()) listOf("Belum ada data") else areas
            categoryCounts = if (areas.isEmpty()) listOf(0) else areas.map { a -> filtered.count { it.cell(4).ifBlank { "Lainnya" } == a } }
        }
    }
    val statusNames = if (module == "Henkaten") listOf("Close", "Open", "Hold") else listOf("Close", "Open")
    val statusCounts = statusNames.map { st -> filtered.count { it.cell(statusIndex).equals(st, true) } }
    val locations = filtered.map { it.cell(locationIndex).ifBlank { "Lainnya" } }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(6)
    val palette = listOf(Color(0xFFE31E24), Color(0xFF198754), Color(0xFFFFC107), Color(0xFF0D6EFD), Color(0xFF7C3AED), Color(0xFF0891B2))
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentPadding = PaddingValues(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Text("Grafik & Analisis", color = inkColor(), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("Pantau Henkaten, Safety, dan 5R berdasarkan data", color = mutedColor(), fontSize = 12.sp)
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = cardColor()), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Pilih modul", color = inkColor(), fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) { listOf("Henkaten", "Safety", "5R").forEach { v -> FilterChip(selected = module == v, onClick = { module = v; status = "Semua" }, label = { Text(v) }) } }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Filter grafik", color = inkColor(), fontWeight = FontWeight.SemiBold)
                        TextButton(onClick = { showFilters = !showFilters }) {
                            Text(if (showFilters) "Sembunyikan Filter" else "Tampilkan Filter")
                        }
                    }
                    if (showFilters) {
                        NativeFilters(month, { month = it }, year, { year = it }, location, { location = it }, status, { status = it }, statusOptions)
                        TextButton(onClick = { month = "Semua"; year = ""; location = ""; status = "Semua" }) { Text("Reset filter") }
                    }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                MetricCard("Total $module", filtered.size, Icons.Default.Assessment, Modifier.weight(1f))
                MetricCard("Lokasi", locations.size, Icons.Default.Place, Modifier.weight(1f))
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = cardColor()), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(if (module == "Henkaten") "Persentase Kategori 4M" else if (module == "5R") "Persentase Kategori 5R" else "Distribusi Temuan per Area", color = inkColor(), fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        DonutChart(categoryCounts, palette, Modifier.size(148.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            categoryNames.forEachIndexed { i, name -> Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(9.dp).background(palette[i % palette.size], CircleShape))
                                Text(name, color = inkColor(), fontSize = 11.sp, modifier = Modifier.weight(1f).padding(start = 6.dp))
                                Text("${categoryCounts[i]}", color = inkColor(), fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            } }
                        }
                    }
                    Text("Persentase dihitung dari jumlah kategori yang tercatat; satu data Henkaten dapat masuk ke lebih dari satu kategori.", color = mutedColor(), fontSize = 10.sp)
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = cardColor()), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Status Progress", color = inkColor(), fontWeight = FontWeight.Bold)
                    statusNames.forEachIndexed { i, name ->
                        val color = when (name) { "Close" -> Color(0xFF198754); "Open" -> Color(0xFFFFB020); else -> Color(0xFFE31E24) }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(name, color = inkColor(), fontSize = 12.sp); Text("${statusCounts[i]} (${if (filtered.isEmpty()) 0 else statusCounts[i] * 100 / filtered.size}%)", color = inkColor(), fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                            LinearProgressIndicator(progress = { if (filtered.isEmpty()) 0f else statusCounts[i].toFloat() / filtered.size }, modifier = Modifier.fillMaxWidth().height(10.dp), color = color, trackColor = pageColor())
                        }
                    }
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = cardColor()), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Distribusi per Lokasi", color = inkColor(), fontWeight = FontWeight.Bold)
                    if (locations.isEmpty()) Text("Belum ada data lokasi untuk filter ini.", color = mutedColor(), fontSize = 12.sp)
                    locations.forEach { entry -> Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(entry.key, color = inkColor(), fontSize = 11.sp); Text(entry.value.toString(), color = inkColor(), fontWeight = FontWeight.Bold, fontSize = 11.sp) }
                        LinearProgressIndicator(progress = { entry.value.toFloat() / (locations.maxOfOrNull { it.value } ?: 1).coerceAtLeast(1) }, modifier = Modifier.fillMaxWidth().height(7.dp), color = ServvoRed, trackColor = pageColor())
                    } }
                }
            }
        }
    }
}

@Composable
private fun DonutChart(values: List<Int>, colors: List<Color>, modifier: Modifier = Modifier) {
    val total = values.sum()
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(8.dp)) {
            var start = -90f
            val stroke = Stroke(width = size.minDimension * 0.20f)
            if (total <= 0) drawArc(color = Color.LightGray.copy(alpha = 0.45f), startAngle = 0f, sweepAngle = 360f, useCenter = false, style = stroke)
            else values.forEachIndexed { i, value ->
                if (value > 0) { val sweep = value.toFloat() / total * 360f; drawArc(color = colors[i % colors.size], startAngle = start, sweepAngle = sweep, useCenter = false, style = stroke); start += sweep }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(total.toString(), color = inkColor(), fontWeight = FontWeight.Black, fontSize = 22.sp)
            Text("Total", color = mutedColor(), fontSize = 10.sp)
        }
    }
}

private fun makeBulkSafety5RPdf(context: Context, module: String, rows: List<JsonArray>): ByteArray {
    require(rows.isNotEmpty()) { "Tidak ada data untuk dibuatkan summary." }
    val isSafety = module.equals("SAFETY", true)
    val doc = PdfDocument()
    // Kanvas lebar mengikuti lembar summary web agar seluruh kolom terbaca dalam satu halaman landscape.
    val pageW = 1365; val pageH = 768
    val black = android.graphics.Color.BLACK
    val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = black; textSize = 8.5f }
    val small = Paint(body).apply { textSize = 7.5f }
    val bold = Paint(body).apply { typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD) }
    val tinyBold = Paint(bold).apply { textSize = 7.5f }
    val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = black; style = Paint.Style.STROKE; strokeWidth = .7f }
    val headerFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(224, 226, 230); style = Paint.Style.FILL }
    val greenFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(25, 135, 84); style = Paint.Style.FILL }
    val whiteBold = Paint(bold).apply { color = android.graphics.Color.WHITE; textSize = 8f; textAlign = Paint.Align.CENTER }
    val logo = BitmapFactory.decodeResource(context.resources, R.drawable.pdf_servvo_logo)
    val safetyLogo = BitmapFactory.decodeResource(context.resources, R.drawable.pdf_safety_logo)
    val widths = floatArrayOf(45f, 92f, 205f, 120f, 178f, 170f, 120f, 178f, 78f, 78f, 76f)
    val headers = listOf("No", "Periode/Bulan", "Temuan Negatif", "Evidence", "Saran / Rekomendasi", "Peraturan / Perundangan", "Henkaten", "Improvement Activity", "Open", "Close", "Status")
    val totalWidth = widths.sum()
    val left = (pageW - totalWidth) / 2f
    var page: PdfDocument.Page? = null
    var y = 0f
    var pageNo = 0

    fun wrap(text: String, maxWidth: Float, paint: Paint): List<String> {
        val result = mutableListOf<String>(); var line = ""
        text.ifBlank { "-" }.replace("\n", " ").split(Regex("\\s+")).forEach { word ->
            val next = if (line.isBlank()) word else "$line $word"
            if (paint.measureText(next) > maxWidth && line.isNotBlank()) { result.add(line); line = word } else line = next
        }
        if (line.isNotBlank()) result.add(line)
        return result.ifEmpty { listOf("-") }
    }
    fun drawCell(canvas: android.graphics.Canvas, rect: android.graphics.RectF, text: String, paint: Paint, center: Boolean = false) {
        canvas.drawRect(rect, border)
        val lines = wrap(text, rect.width() - 8f, paint)
        val lineHeight = paint.textSize + 2f
        val maxLines = ((rect.height() - 6f) / lineHeight).toInt().coerceAtLeast(1)
        val shown = lines.take(maxLines)
        var yy = rect.centerY() - (shown.size * lineHeight) / 2f + paint.textSize
        shown.forEach { line ->
            val x = if (center) rect.centerX() else rect.left + 4f
            val p = if (center) Paint(paint).apply { textAlign = Paint.Align.CENTER } else paint
            canvas.drawText(line, x, yy, p); yy += lineHeight
        }
    }
    fun drawPhoto(canvas: android.graphics.Canvas, url: String, rect: android.graphics.RectF) {
        canvas.drawRect(rect, border)
        val bitmap = fetchReportBitmap(url)
        if (bitmap != null) {
            val scale = minOf((rect.width() - 8f) / bitmap.width, (rect.height() - 8f) / bitmap.height)
            val dw = bitmap.width * scale; val dh = bitmap.height * scale
            canvas.drawBitmap(bitmap, null, android.graphics.RectF(rect.centerX() - dw/2f, rect.centerY() - dh/2f, rect.centerX() + dw/2f, rect.centerY() + dh/2f), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            bitmap.recycle()
        } else {
            val p = Paint(body).apply { textAlign = Paint.Align.CENTER; color = android.graphics.Color.GRAY }
            canvas.drawText("-", rect.centerX(), rect.centerY() + 3f, p)
        }
    }
    fun startPage() {
        pageNo++
        page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNo).create())
        val c = page!!.canvas
        c.drawColor(android.graphics.Color.WHITE)
        val logoScale = minOf(112f / logo.width, 36f / logo.height)
        c.drawBitmap(logo, null, android.graphics.RectF(14f, 8f, 14f + logo.width * logoScale, 8f + logo.height * logoScale), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        val safetyScale = minOf(42f / safetyLogo.width, 42f / safetyLogo.height)
        c.drawBitmap(safetyLogo, null, android.graphics.RectF(pageW - 52f - safetyLogo.width * safetyScale, 3f, pageW - 52f, 3f + safetyLogo.height * safetyScale), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        val title = Paint(bold).apply { textSize = 13f; textAlign = Paint.Align.CENTER }
        c.drawText(if (isSafety) "HENKATEN TEMUAN SAFETY FACTORY" else "HENKATEN TEMUAN 5S FACTORY", pageW/2f, 19f, title)
        val sub = Paint(body).apply { textSize = 9f; textAlign = Paint.Align.CENTER }
        c.drawText("PT Servvo Fire Indonesia", pageW/2f, 31f, sub)
        c.drawText("2026", pageW/2f, 42f, sub)
        val meta = Paint(bold).apply { textSize = 9f }
        val periods = rows.map { it.cell(1).take(7) }.filter { it.isNotBlank() }.distinct()
        c.drawText("Periode : ${if (periods.size == 1) periods.first() else "Semua Periode"}", 8f, 58f, meta)
        val locIndex = if (isSafety) 3 else 3
        val locText = rows.map { it.cell(locIndex) }.filter { it.isNotBlank() }.distinct().let { if (it.size == 1) it.first() else "Semua Lokasi" }
        val rightMeta = Paint(meta).apply { textAlign = Paint.Align.RIGHT }
        c.drawText("Lokasi : $locText", pageW - 8f, 58f, rightMeta)
        y = 65f
        val top = y; val h1 = 20f; val h2 = 19f
        var x = left
        // Header dua tingkat seperti file web: Temuan dan Tanggal memiliki subkolom.
        val groups = listOf(0 to 1, 1 to 1, 2 to 2, 4 to 1, 5 to 1, 6 to 1, 7 to 1, 8 to 2, 10 to 1)
        val labels = listOf("No", "Periode/Bulan", "Temuan", "Saran / Rekomendasi", "Peraturan Perundangan", "Henkaten", "Improvement Activity", "Tanggal", "Status")
        var col = 0
        groups.forEachIndexed { gi, pair ->
            val span = pair.second; val ww = (col until col + span).sumOf { widths[it].toDouble() }.toFloat()
            val rect = android.graphics.RectF(x, top, x + ww, top + if (gi == 2 || gi == 7) h1 else h1 + h2)
            c.drawRect(rect, headerFill); c.drawRect(rect, border)
            val p = Paint(tinyBold).apply { textAlign = Paint.Align.CENTER }
            c.drawText(labels[gi], rect.centerX(), rect.top + 13f, p)
            if (gi == 2) { val splitX = x + widths[col]; c.drawLine(splitX, top + h1, splitX, top + h1 + h2, border); c.drawText("Negatif", x + widths[col]/2f, top + h1 + 13f, p); c.drawText("Evidence", splitX + widths[col+1]/2f, top + h1 + 13f, p) }
            if (gi == 7) { val splitX = x + widths[col]; c.drawLine(splitX, top + h1, splitX, top + h1 + h2, border); c.drawText("Open", x + widths[col]/2f, top + h1 + 13f, p); c.drawText("Close", splitX + widths[col+1]/2f, top + h1 + 13f, p) }
            x += ww; col += span
        }
        y += h1 + h2
    }
    startPage()
    rows.forEachIndexed { index, row ->
        val values = if (isSafety) listOf((index+1).toString(), row.cell(1), row.cell(5), "", row.cell(6), row.cell(9), "", row.cell(11), row.cell(1), row.cell(2), row.cell(8))
            else listOf((index+1).toString(), row.cell(1), row.cell(4), "", row.cell(5), row.cell(8), "", row.cell(11), row.cell(1), row.cell(2), row.cell(7))
        val textIndices = listOf(0,1,2,4,5,7,8,9,10)
        val linesNeeded = textIndices.map { i -> wrap(values[i], widths[i] - 8f, if (i == 2 || i == 4 || i == 5 || i == 7) small else body).size }.maxOrNull() ?: 1
        val rowHeight = maxOf(88f, linesNeeded * 10f + 12f)
        if (y + rowHeight > pageH - 92f) { doc.finishPage(page!!); startPage() }
        val canvas = page!!.canvas
        var x = left
        for (i in values.indices) {
            val rect = android.graphics.RectF(x, y, x + widths[i], y + rowHeight)
            when (i) {
                3 -> drawPhoto(canvas, row.cell(if (isSafety) 7 else 6), rect)
                6 -> drawPhoto(canvas, row.cell(10), rect)
                10 -> { canvas.drawRect(rect, if (values[i].equals("CLOSE", true)) greenFill else headerFill); canvas.drawRect(rect, border); val p = Paint(whiteBold).apply { textSize = 8f }; canvas.drawText(values[i].uppercase().ifBlank { "OPEN" }, rect.centerX(), rect.centerY()+3f, p) }
                else -> drawCell(canvas, rect, values[i], if (i == 2 || i == 4 || i == 5 || i == 7) small else body, center = i == 0 || i == 1 || i == 8 || i == 9)
            }
            x += widths[i]
        }
        y += rowHeight
    }
    if (y > pageH - 86f) { doc.finishPage(page!!); startPage() }
    val sign = Paint(bold).apply { textSize = 9f; textAlign = Paint.Align.CENTER }
    val signX = pageW - 96f
    page!!.canvas.drawText("Dilaporkan Oleh,", signX, pageH - 48f, sign)
    page!!.canvas.drawText(if (isSafety) "Agung Juni K." else "Agung Juni K.", signX, pageH - 20f, sign)
    page!!.canvas.drawText(if (isSafety) "HSE Supervisor" else "HSE Supervisor", signX, pageH - 8f, Paint(body).apply { textSize = 8f; textAlign = Paint.Align.CENTER })
    doc.finishPage(page!!)
    logo.recycle(); safetyLogo.recycle()
    val out = ByteArrayOutputStream(); doc.writeTo(out); doc.close(); return out.toByteArray()
}

@Composable
private fun LoginScreen(loading: Boolean, error: String, onLogin: (String, String) -> Unit) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    Box(Modifier.fillMaxSize()) {
        Image(painterResource(R.drawable.login_background), null, Modifier.fillMaxSize(), alignment = Alignment.CenterEnd, contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.38f)))
        Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = cardColor().copy(alpha = 0.97f)), elevation = CardDefaults.cardElevation(8.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).align(Alignment.Center)) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Image(painterResource(R.drawable.login_logo), "Logo SERVVO", Modifier.size(92.dp), contentScale = ContentScale.Fit)
                Text("HENKATEN SERVVO", fontSize = 22.sp, fontWeight = FontWeight.Black, color = ServvoRed)
                Text("Quality Assurance Dept.", color = mutedColor(), fontSize = 12.sp)
                OutlinedTextField(username, { username = it }, label = { Text("Username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                if (error.isNotBlank()) Text(error, color = ServvoRed, fontSize = 12.sp)
                Button(onClick = { onLogin(username.trim(), password) }, enabled = !loading && username.isNotBlank() && password.isNotBlank(), modifier = Modifier.fillMaxWidth().height(52.dp), colors = ButtonDefaults.buttonColors(containerColor = ServvoRed), shape = RoundedCornerShape(14.dp)) {
                    if (loading) CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp) else Text("Masuk", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun DashboardScreen(h: List<JsonArray>, m: List<JsonArray>, s: List<JsonArray>, r: List<JsonArray>, user: UserSession) {
    var showFilters by remember { mutableStateOf(false) }; var month by remember { mutableStateOf("Semua") }; var year by remember { mutableStateOf("") }; var location by remember { mutableStateOf("") }; var status by remember { mutableStateOf("Semua") }
    val fh=h.filter { filterNativeRow(it,1,4,10,month,year,location,status) }.sortedByDescending { it.cell(1) }; val fs=s.filter { filterNativeRow(it,1,3,8,month,year,location,status) }.sortedByDescending { it.cell(1) }; val fr=r.filter { filterNativeRow(it,1,3,7,month,year,location,status) }.sortedByDescending { it.cell(1) }
    val fm=m.filter { row -> val date=row.cell(1); val parsed=runCatching { JsonParser.parseString(row.cell(6)).asJsonArray }.getOrNull(); (month=="Semua" || date.drop(5).take(2)==month) && (year.isBlank() || date.startsWith(year)) && (location.isBlank() || row.cell(2).contains(location,true)) && (status=="Semua" || parsed?.any { it.isJsonObject && it.asJsonObject.get("status").str("").equals(status,true) }==true) }.sortedByDescending { it.cell(1) }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal=16.dp), contentPadding=PaddingValues(top=14.dp,bottom=20.dp), verticalArrangement=Arrangement.spacedBy(12.dp)) {
        item { Text("Selamat datang, ${user.nama}",color=inkColor(),fontSize=20.sp,fontWeight=FontWeight.Bold); Text("Ringkasan Henkaten Management System",color=mutedColor(),fontSize=12.sp) }
        item { Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) { SectionTitle("Filter Beranda"); TextButton(onClick={showFilters=!showFilters}) { Text(if(showFilters) "Sembunyikan" else "Tampilkan") } }; if(showFilters) NativeFilters(month,{month=it},year,{year=it},location,{location=it},status,{status=it},listOf("Semua","OPEN","CLOSE","HOLD")) }
        item { Column(verticalArrangement=Arrangement.spacedBy(10.dp)) { Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) { MetricCard("Henkaten 4M",fh.size,Icons.Default.ChangeCircle,Modifier.weight(1f)); MetricCard("MoM Weekly",fm.size,Icons.Default.Groups,Modifier.weight(1f)) }; Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) { MetricCard("Safety",fs.size,Icons.Default.HealthAndSafety,Modifier.weight(1f)); MetricCard("5S / 5R",fr.size,Icons.Default.CleaningServices,Modifier.weight(1f)) } } }
        item { SectionTitle("Distribusi Kategori Henkaten") }
        item { val cats=listOf("Man","Method","Machine","Material"); Card(colors=CardDefaults.cardColors(containerColor=cardColor()),shape=RoundedCornerShape(18.dp)) { Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) { cats.forEach { cat -> val count=fh.count { row -> row.cell(2).split(Regex("[,;/|]")).any { it.trim().equals(cat,true) } }; Column { Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) { Text(cat,fontWeight=FontWeight.SemiBold,color=inkColor()); Text("$count",color=mutedColor()) }; LinearProgressIndicator(progress={if(fh.isEmpty()) 0f else count.toFloat()/fh.size},modifier=Modifier.fillMaxWidth().height(8.dp),color=ServvoRed,trackColor=pageColor()) } } } } }
        item { SectionTitle("Data Henkaten Terbaru") }; items(fh.take(5)) { row -> RecordCard(row.cell(3).ifBlank{row.cell(0)},row.cell(2),row.cell(5),row.cell(4),row.cell(1),row.cell(10)) }; if(fh.isEmpty()) item { EmptyState("Tidak ada data sesuai filter") }
    }
}
private fun filterNativeRow(row: JsonArray, di:Int, li:Int, si:Int, month:String, year:String, location:String, status:String):Boolean { val d=row.cell(di); return (month=="Semua" || d.drop(5).take(2)==month) && (year.isBlank() || d.startsWith(year)) && (location.isBlank() || row.cell(li).contains(location,true)) && (status=="Semua" || row.cell(si).equals(status,true)) }

@Composable
private fun NativeFilters(month: String, onMonth: (String) -> Unit, year: String, onYear: (String) -> Unit, location: String, onLocation: (String) -> Unit, status: String, onStatus: (String) -> Unit, statuses: List<String>) {
    var menu by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.fillMaxWidth()) {
            Box(Modifier.weight(1f)) {
                OutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth()) { Text(if (month == "Semua") "Semua Bulan" else "Bulan $month") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) { (listOf("Semua") + (1..12).map { it.toString().padStart(2,'0') }).forEach { v -> DropdownMenuItem(text = { Text(v) }, onClick = { onMonth(v); menu = false }) } }
            }
            OutlinedTextField(year, onYear, modifier = Modifier.weight(1f), singleLine = true, label = { Text("Tahun") })
        }
        OutlinedTextField(location, onLocation, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Lokasi / Area") }, trailingIcon = { if (location.isNotBlank()) IconButton(onClick = { onLocation("") }) { Icon(Icons.Default.Close, null) } })
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { statuses.forEach { v -> FilterChip(selected = status == v, onClick = { onStatus(v) }, label = { Text(v) }) } }
    }
}

@Composable
private fun MetricCard(title: String, value: Int, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = cardColor()), shape = RoundedCornerShape(18.dp), elevation = CardDefaults.cardElevation(1.dp)) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(icon, null, tint = ServvoRed, modifier = Modifier.size(22.dp))
            Text(value.toString(), color = inkColor(), fontSize = 26.sp, fontWeight = FontWeight.Black)
            Text(title, color = mutedColor(), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun HenkatenScreen(
    rows: List<JsonArray>, user: UserSession,
    onRefresh: () -> Unit, onInfo: (String) -> Unit, onError: (String) -> Unit,
    onPdf: (JsonArray) -> Unit,
    onBulkPdf: (List<JsonArray>, String, String, String, String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Semua") }
    var formOpen by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<JsonArray?>(null) }
    var showFilters by remember { mutableStateOf(false) }
    var editMode by remember { mutableStateOf(false) }
    var month by remember { mutableStateOf("Semua") }; var year by remember { mutableStateOf("") }; var location by remember { mutableStateOf("") }; var status by remember { mutableStateOf("Semua") }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var photoToUpload by remember { mutableStateOf<Map<String, String>?>(null) }
    var uploadTarget by remember { mutableStateOf<JsonArray?>(null) }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) runCatching {
            val bytes = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            photoToUpload = mapOf("name" to "henkaten_guest_${System.currentTimeMillis()}.jpg", "mimeType" to (context.contentResolver.getType(uri) ?: "image/jpeg"), "data" to Base64.getEncoder().encodeToString(bytes))
        }.onFailure { onError("Gagal membaca foto: ${it.message}") }
    }
    val filtered = rows.filter { row -> val cats=row.cell(2).split(Regex("[,;/|]")).map { it.trim() }; val date=row.cell(1)
        (category == "Semua" || cats.any { it.equals(category,true) }) && (month == "Semua" || date.drop(5).take(2)==month) && (year.isBlank() || date.startsWith(year)) &&
        (location.isBlank() || row.cell(4).contains(location,true)) && (status=="Semua" || row.cell(10).equals(status,true)) && (query.isBlank() || row.toString().contains(query,true)) }.sortedByDescending { it.cell(1) }

    if (selected != null) {
        val row = selected!!
        Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { selected = null; editMode = false }) { Icon(Icons.Default.ArrowBack, "Kembali") }
                Column(Modifier.weight(1f)) { Text("Detail Henkaten", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = inkColor()); Text(row.cell(3).ifBlank { row.cell(0) }, color = mutedColor(), fontSize = 11.sp) }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Card(colors = CardDefaults.cardColors(containerColor = cardColor())) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        listOf(
                            listOf("ID Henkaten" to row.cell(0), "Tanggal" to row.cell(1)),
                            listOf("Kategori" to row.cell(2), "No. Dokumen" to row.cell(3)),
                            listOf("Lokasi" to row.cell(4), "Tgl Implementasi" to row.cell(6)),
                            listOf("Status" to row.cell(10), "Verifikasi" to row.cell(9))
                        ).forEach { pair -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { (label, value) -> Column(Modifier.weight(1f).padding(vertical = 7.dp)) { Text(label, color = mutedColor(), fontSize = 10.sp); Text(value.ifBlank { "-" }, color = inkColor(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold) } }
                        }; Divider(color = Color(0xFFE8EBF0)) }
                    }
                }
                DetailSection("Deskripsi Perubahan", row.cell(5))
                DetailSection("Reason & Target", row.cell(7))
                DetailSection("Monitoring 3 Bln Stlh Implementasi", row.cell(11))
                Text("Foto Lampiran Dokumentasi:", fontWeight = FontWeight.Bold, color = inkColor())
                RemotePhoto(row.cell(8), Modifier.fillMaxWidth().heightIn(min = 150.dp, max = 260.dp))
                if (user.token.isNotBlank()) {
                    OutlinedButton(
                        onClick = { uploadTarget = row; photoPicker.launch("image/*") },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.AddPhotoAlternate, null)
                        Spacer(Modifier.width(8.dp))
                        Text("UPLOAD / GANTI FOTO HENKATEN")
                    }
                }
                if (photoToUpload != null && uploadTarget?.cell(0) == row.cell(0)) {
                    Text("Foto baru sudah dipilih. Tekan tombol di bawah untuk mengunggah ke Google Drive.", color = Color(0xFF16803C), fontSize = 12.sp)
                    Button(onClick = {
                        val target = uploadTarget!!
                        val file = photoToUpload!!
                        scope.launch {
                            try {
                                val result = HenkatenApi.call("nativeUpdateHenkatenPhoto", listOf(target.cell(0), file), user.token).asJsonObject
                                onInfo(result.get("message").str("Foto lampiran Henkaten berhasil diperbarui."))
                                photoToUpload = null
                                uploadTarget = null
                                onRefresh()
                                selected = null
                            } catch (e: Exception) {
                                onError(e.message ?: "Gagal memperbarui foto Henkaten")
                            }
                        }
                    }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = ServvoRed)) {
                        Icon(Icons.Default.CloudUpload, null)
                        Spacer(Modifier.width(8.dp))
                        Text("SIMPAN FOTO KE GOOGLE DRIVE")
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { onPdf(row) }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.PictureAsPdf, null); Text("View PDF") }
                if (user.role.equals("Admin", true)) OutlinedButton(onClick = { editMode = true }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.Edit, null); Text("Edit") }
            }
            if (editMode) HenkatenFormDialog(row, onDismiss = { editMode = false }, onSave = { form -> scope.launch {
                try { val result = HenkatenApi.call("updateHenkaten", listOf(form), user.token).asJsonObject; onInfo(saveResultMessage(result, form, "Data diperbarui")); editMode = false; selected = null; onRefresh() }
                catch (e: Exception) { onError(e.message ?: "Gagal memperbarui Henkaten") }
            } })
        }
        return
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column { Text("Henkaten 4M", fontWeight = FontWeight.Bold, fontSize = 19.sp, color = inkColor()); Text("${filtered.size} data ditemukan", color = mutedColor(), fontSize = 11.sp) }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, "Refresh") }
                IconButton(onClick = { onBulkPdf(filtered, month, year, location, status) }) { Icon(Icons.Default.PictureAsPdf, "PDF data sesuai filter", tint = ServvoRed) }
                if (user.role.equals("Admin", true)) FilledTonalButton(onClick = { formOpen = true }) { Icon(Icons.Default.Add, null); Text("Input") }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(query, { query = it }, modifier = Modifier.weight(1f), singleLine = true, placeholder = { Text("Cari No Dokumen, lokasi, deskripsi...") }, leadingIcon = { Icon(Icons.Default.Search, null) })
            IconButton(onClick = { showFilters = !showFilters }) { Icon(if (showFilters) Icons.Default.FilterListOff else Icons.Default.FilterList, "Tampilkan/sembunyikan filter") }
        }
        if (showFilters) Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            NativeFilters(month,{month=it},year,{year=it},location,{location=it},status,{status=it},listOf("Semua","OPEN","CLOSE","HOLD"))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("Semua", "Man", "Method", "Machine", "Material").forEach { c -> FilterChip(selected = category == c, onClick = { category = c }, label = { Text(c) }) } }
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            items(filtered) { row -> RecordCard(row.cell(3).ifBlank { row.cell(0) }, row.cell(2), row.cell(5), row.cell(4), row.cell(1), row.cell(10), onClick = { selected = row; editMode = false }) }
            if (filtered.isEmpty()) item { EmptyState("Data Henkaten tidak ditemukan") }
        }
    }
    if (formOpen) HenkatenFormDialog(null, onDismiss = { formOpen = false }, onSave = { form -> scope.launch {
        try { val res = HenkatenApi.call("tambahHenkaten", listOf(form), user.token).asJsonObject; onInfo(saveResultMessage(res, form, "Selesai")); formOpen = false; onRefresh() }
        catch (e: Exception) { onError(e.message ?: "Gagal menyimpan") }
    } })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HenkatenFormDialog(existing: JsonArray?, onDismiss: () -> Unit, onSave: (Map<String, Any?>) -> Unit) {
    val fields = listOf("tanggal", "kategori", "noDokumen", "lokasi", "deskripsi", "lotTgl", "alasan", "verifikasi", "status", "keterangan")
    val labels = listOf("Tanggal", "Kategori (Man/Method/Machine/Material)", "No Dokumen", "Lokasi", "Deskripsi", "Lot Tanggal", "Alasan", "Verifikasi", "Status", "Keterangan")
    val indexes = listOf(1,2,3,4,5,6,7,9,10,11)
    val values = remember(existing) { mutableStateListOf<String>().also { list -> fields.indices.forEach { i -> list.add(existing?.cell(indexes[i]) ?: if (fields[i] == "status") "Open" else "") } } }
    val context = LocalContext.current
    var photoFile by remember { mutableStateOf<Map<String, String>?>(null) }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) runCatching { val bytes = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }; val mime = context.contentResolver.getType(uri) ?: "image/jpeg"; photoFile = mapOf("name" to "henkaten_${System.currentTimeMillis()}.jpg", "mimeType" to mime, "data" to Base64.getEncoder().encodeToString(bytes)) }
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (existing == null) "Input Henkaten" else "Edit Henkaten") }, text = {
        Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            fields.indices.forEach { i ->
                if (fields[i] == "tanggal" || fields[i] == "lotTgl") DateField(labels[i], values[i], { values[i] = it }, optional = fields[i] == "lotTgl")
                else if (fields[i] == "kategori") {
                    Text(labels[i], color = inkColor(), fontWeight = FontWeight.SemiBold)
                    listOf("Man", "Method", "Machine", "Material").forEach { cat ->
                        val selectedCat = values[i].split(Regex("[,;/|]")).map { it.trim() }.contains(cat)
                        Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(checked = selectedCat, onCheckedChange = { checked -> val set = values[i].split(Regex("[,;/|]")).map { it.trim() }.filter { it.isNotBlank() }.toMutableSet(); if (checked) set.add(cat) else set.remove(cat); values[i] = listOf("Man","Method","Machine","Material").filter { it in set }.joinToString(", ") }); Text(cat) }
                    }
                } else if (fields[i] == "verifikasi" || fields[i] == "status") {
                    var expanded by remember { mutableStateOf(false) }; val options = if (fields[i] == "verifikasi") listOf("Verified","Unverified") else listOf("Open","Close","Hold")
                    ExposedDropdownMenuBox(expanded=expanded,onExpandedChange={expanded=it}) { OutlinedTextField(values[i],{},readOnly=true,label={Text(labels[i])},modifier=Modifier.menuAnchor().fillMaxWidth(),trailingIcon={ExposedDropdownMenuDefaults.TrailingIcon(expanded)}); ExposedDropdownMenu(expanded=expanded,onDismissRequest={expanded=false}) { options.forEach { v -> DropdownMenuItem(text={Text(v)},onClick={values[i]=v;expanded=false}) } } }
                } else OutlinedTextField(values[i], { values[i] = it }, label = { Text(labels[i]) }, modifier = Modifier.fillMaxWidth(), minLines = if (fields[i] in listOf("deskripsi", "alasan", "keterangan")) 2 else 1)
            }
            OutlinedButton(onClick = { photoPicker.launch("image/*") }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.AddPhotoAlternate, null); Spacer(Modifier.width(8.dp)); Text(if (photoFile == null) "Pilih / Upload Foto" else "Foto siap diunggah") }
            if (photoFile != null) Text("Foto berhasil dipilih. Foto akan diunggah saat Anda menekan Simpan.", color = Color(0xFF16803C), fontSize = 12.sp)
        }
    }, confirmButton = { Button(onClick = {
        val map = mutableMapOf<String, Any?>()
        fields.indices.forEach { map[fields[it]] = values[it] }
        map["fotoFile"] = photoFile
        if (existing != null) map["id"] = existing.cell(0)
        onSave(map)
    }, colors = ButtonDefaults.buttonColors(containerColor = ServvoRed)) { Text("Simpan") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } })
}

@Composable
private fun GenericModuleScreen(title: String, module: String, rows: List<JsonArray>, labels: List<String>, user: UserSession, onRefresh: () -> Unit, onExport: () -> Unit, onBulkPdf: (List<JsonArray>) -> Unit, onInfo: (String) -> Unit, onError: (String) -> Unit, onPdf: (JsonArray) -> Unit) {
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<JsonArray?>(null) }
    var formOpen by remember { mutableStateOf(false) }
    var showFilters by remember { mutableStateOf(false) }
    var filterStatus by remember { mutableStateOf("Semua") }; var month by remember { mutableStateOf("Semua") }; var year by remember { mutableStateOf("") }; var location by remember { mutableStateOf("") }
    var editRow by remember { mutableStateOf<JsonArray?>(null) }
    val scope = rememberCoroutineScope()
    val statusIndex = if (module == "SAFETY") 8 else if (module == "5R") 7 else -1
    val locationIndex = if (module == "SAFETY") 3 else if (module == "5R") 3 else 2
    val filtered = rows.filter { row -> val date=row.cell(1); (filterStatus == "Semua" || statusIndex < 0 || row.cell(statusIndex).equals(filterStatus,true)) &&
        (month == "Semua" || date.drop(5).take(2)==month) && (year.isBlank() || date.startsWith(year)) && (location.isBlank() || row.cell(locationIndex).contains(location,true)) && (query.isBlank() || row.toString().contains(query,true)) }.sortedByDescending { it.cell(1) }

    if (selected != null) {
        val row = selected!!
        Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { selected = null }) { Icon(Icons.Default.ArrowBack, "Kembali") }
                Column(Modifier.weight(1f)) { Text("Detail $title", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = inkColor()); Text(row.cell(0), color = mutedColor(), fontSize = 11.sp) }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                if (module == "MOM") {
                    DetailSection("Tanggal :", row.cell(1)); DetailSection("Ruangan :", row.cell(2)); DetailSection("Peserta :", row.cell(3))
                    Text("Foto Meeting", fontWeight = FontWeight.Bold, color = inkColor()); RemotePhoto(row.cell(5), Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 230.dp))
                    Text("Item Review", fontWeight = FontWeight.Bold, color = inkColor(), fontSize = 16.sp)
                    val parsed = remember(row) { runCatching { JsonParser.parseString(row.cell(6)).asJsonArray.toList() }.getOrDefault(emptyList()) }
                    parsed.forEachIndexed { idx, el ->
                        if (el.isJsonObject) {
                            val o = el.asJsonObject
                            Card(colors = CardDefaults.cardColors(containerColor = cardColor())) { Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text("Item ${idx + 1}: ${o.get("item").str("-")}", fontWeight = FontWeight.Bold, color = inkColor())
                                DetailLine("Keterangan", o.get("keterangan").str("-")); DetailLine("Action Plan", o.get("action").str("-")); DetailLine("PIC", o.get("pic").str("-")); DetailLine("Due Date", o.get("dueDate").str("-")); DetailLine("Status", o.get("status").str("-"))
                            } }
                        }
                    }
                } else {
                    labels.forEachIndexed { i, label -> if (i !in listOf(if (module == "SAFETY") 7 else 6, if (module == "SAFETY") 10 else 10)) DetailLine(label, row.cell(i)) }
                    Text("Foto Sebelum / Evidence", fontWeight = FontWeight.Bold, color = inkColor()); RemotePhoto(row.cell(if (module == "SAFETY") 7 else 6), Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 230.dp))
                    Text("Foto Sesudah / Henkaten", fontWeight = FontWeight.Bold, color = inkColor()); RemotePhoto(row.cell(10), Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 230.dp))
                    if (module == "SAFETY") DetailLine("Improvement Activity", row.cell(11)) else DetailLine("Improvement Activity", row.cell(11))
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onPdf(row) }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.PictureAsPdf, null); Text("View PDF") }
                OutlinedButton(onClick = { editRow = row }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.Edit, null); Text("Edit") }
                OutlinedButton(onClick = { selected = null }, modifier = Modifier.weight(1f)) { Text("Tutup") }
            }
        }
        if (editRow != null) ModuleEditDialog(module, editRow!!, onDismiss = { editRow = null }, onSave = { form -> scope.launch {
            try { val action = when (module) { "MOM" -> "updateMomWeekly"; "SAFETY" -> "updateSafety"; else -> "update5R" }; val result = HenkatenApi.call(action, listOf(form), user.token).asJsonObject; onInfo(saveResultMessage(result, form, "Data diperbarui")); editRow = null; selected = null; onRefresh() }
            catch (e: Exception) { onError(e.message ?: "Gagal memperbarui data") }
        } })
        return
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) { Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = inkColor()); Text("${filtered.size} data", color = mutedColor(), fontSize = 11.sp) }
            IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, null) }
            IconButton(onClick = onExport) { Icon(Icons.Default.FileDownload, null, tint = ServvoRed) }
            if (module == "SAFETY" || module == "5R") IconButton(onClick = { onBulkPdf(filtered) }) { Icon(Icons.Default.PictureAsPdf, "Download summary PDF", tint = ServvoRed) }
            FilledTonalButton(onClick = { formOpen = true }) { Icon(Icons.Default.Add, null); Text("Input") }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(query, { query = it }, modifier = Modifier.weight(1f), singleLine = true, placeholder = { Text("Cari data...") }, leadingIcon = { Icon(Icons.Default.Search, null) })
            IconButton(onClick = { showFilters = !showFilters }) { Icon(if (showFilters) Icons.Default.FilterListOff else Icons.Default.FilterList, "Tampilkan/sembunyikan filter") }
        }
        if (showFilters) NativeFilters(month,{month=it},year,{year=it},location,{location=it},filterStatus,{filterStatus=it},if(module=="MOM") listOf("Semua","Open","Close") else listOf("Semua","OPEN","CLOSE"))
        LazyColumn(Modifier.fillMaxSize().padding(top = 10.dp), contentPadding = PaddingValues(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            items(filtered) { row ->
                val id = row.cell(0); val main = when (module) { "MOM" -> row.cell(2); "SAFETY" -> row.cell(5); else -> row.cell(4) }; val subtitle = when (module) { "MOM" -> row.cell(3); "SAFETY" -> row.cell(4); else -> row.cell(3) }; val status = when (module) { "SAFETY" -> row.cell(8); "5R" -> row.cell(7); else -> "SESI" }
                RecordCard(id, title, main, subtitle, row.cell(1), status, placeIconOnDescription = module == "MOM", onClick = { selected = row })
            }
            if (filtered.isEmpty()) item { EmptyState("Belum ada data") }
        }
    }
    if (formOpen) ModuleFormDialog(module, rows, onDismiss = { formOpen = false }, onSave = { form -> scope.launch {
        try { val action = when (module) { "MOM" -> "tambahMomWeekly"; "SAFETY" -> "simpanDataSafety"; else -> "simpanData5R" }; val result = HenkatenApi.call(action, listOf(form), user.token).asJsonObject
            onInfo(saveResultMessage(result, form, "Data berhasil disimpan.")); formOpen = false; onRefresh()
        } catch (e: Exception) { onError(e.message ?: "Gagal menyimpan data.") }
    } })
}

private fun momItemState(item: JsonObject? = null) = androidx.compose.runtime.mutableStateListOf(
    item?.get("item").str(""), item?.get("keterangan").str(""), item?.get("action").str(""),
    item?.get("pic").str(""), item?.get("dueDate").str(""), item?.get("status").str("Open")
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MomFormDialog(existing: JsonArray?, previousRows: List<JsonArray>, onDismiss: () -> Unit, onSave: (Map<String, Any?>) -> Unit) {
    val date = remember(existing) { mutableStateOf(existing?.cell(1)?.takeIf { it.isNotBlank() && it != "-" } ?: java.time.LocalDate.now().toString()) }
    val room = remember(existing) { mutableStateOf(existing?.cell(2) ?: "") }
    val people = remember(existing) { mutableStateOf(existing?.cell(3) ?: "") }
    val items = remember(existing) { androidx.compose.runtime.mutableStateListOf<androidx.compose.runtime.snapshots.SnapshotStateList<String>>().also { list ->
        val parsed = runCatching { JsonParser.parseString(existing?.cell(6) ?: "[]").asJsonArray }.getOrNull()
        parsed?.forEach { el -> if (el.isJsonObject) list.add(momItemState(el.asJsonObject)) }
        if (list.isEmpty()) list.add(momItemState())
    } }
    var previousMenu by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var photoMeeting by remember { mutableStateOf<Map<String,String>?>(null) }
    fun readPhoto(uri: Uri?, label: String): Map<String,String>? = if (uri == null) null else runCatching { val bytes=context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }; mapOf("name" to "mom_${label}_${System.currentTimeMillis()}.jpg", "mimeType" to (context.contentResolver.getType(uri) ?: "image/jpeg"), "data" to Base64.getEncoder().encodeToString(bytes)) }.getOrNull()
    val meetingPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { photoMeeting = readPhoto(it,"meeting") }
    AlertDialog(onDismissRequest=onDismiss, title={ Text(if(existing==null) "Input MoM Weekly Review" else "Edit MoM Weekly Review") }, text={
        Column(Modifier.heightIn(max=560.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            DateField("Tanggal",date.value,{date.value=it})
            OutlinedTextField(room.value,{room.value=it},label={Text("Ruangan")},modifier=Modifier.fillMaxWidth())
            OutlinedTextField(people.value,{people.value=it},label={Text("Peserta")},modifier=Modifier.fillMaxWidth(),minLines=2)
            if (existing == null && previousRows.isNotEmpty()) {
                Box { OutlinedButton(onClick={previousMenu=true},modifier=Modifier.fillMaxWidth()) { Text("Ambil Data Sebelumnya") }; DropdownMenu(expanded=previousMenu,onDismissRequest={previousMenu=false}) {
                    previousRows.forEach { prev -> DropdownMenuItem(text={Text("${prev.cell(1)} · ${prev.cell(2)}")},onClick={
                        val parsed=runCatching { JsonParser.parseString(prev.cell(6)).asJsonArray }.getOrNull(); items.clear(); parsed?.forEach { el -> if(el.isJsonObject) items.add(momItemState(el.asJsonObject)) }; if(items.isEmpty()) items.add(momItemState()); previousMenu=false
                    }) }
                } }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) { Text("Item Review",fontWeight=FontWeight.Bold,color=inkColor()); TextButton(onClick={items.add(momItemState())}) { Icon(Icons.Default.Add,null); Text("Tambah Baris") } }
            items.forEachIndexed { index, row ->
                Card(colors=CardDefaults.cardColors(containerColor=cardColor())) { Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) { Text("Item ${index+1}",fontWeight=FontWeight.Bold); if(items.size>1) IconButton(onClick={items.removeAt(index)}) { Icon(Icons.Default.Delete,null,tint=ServvoRed) } }
                    val names=listOf("Item Review","Keterangan","Action Plan","PIC","Due Date","Status")
                    row.indices.forEach { i -> if(i==4) DateField(names[i],row[i],{row[i]=it},optional=true) else if(i==5) { var expanded by remember { mutableStateOf(false) }; ExposedDropdownMenuBox(expanded=expanded,onExpandedChange={expanded=it}) { OutlinedTextField(row[i],{},readOnly=true,label={Text(names[i])},modifier=Modifier.menuAnchor().fillMaxWidth(),trailingIcon={ExposedDropdownMenuDefaults.TrailingIcon(expanded)}); ExposedDropdownMenu(expanded=expanded,onDismissRequest={expanded=false}) { listOf("Open","Close").forEach { v -> DropdownMenuItem(text={Text(v)},onClick={row[i]=v;expanded=false}) } } } } else OutlinedTextField(row[i],{row[i]=it},label={Text(names[i])},modifier=Modifier.fillMaxWidth(),minLines=if(i<3) 2 else 1) }
                } }
            }
            OutlinedButton(onClick={meetingPicker.launch("image/*")},modifier=Modifier.fillMaxWidth()) { Text(if(photoMeeting==null) "Pilih Foto Meeting" else "Foto Meeting siap diunggah") }
            if (photoMeeting != null) Text("Foto Meeting berhasil dipilih dan akan diunggah saat Simpan.", color=Color(0xFF16803C), fontSize=12.sp)
        }
    },confirmButton={ Button(onClick={
        val payload=mutableMapOf<String,Any?>("tanggal" to date.value,"ruangan" to room.value,"peserta" to people.value,
            "items" to items.map { mapOf("item" to it[0],"keterangan" to it[1],"action" to it[2],"pic" to it[3],"dueDate" to it[4],"status" to it[5]) },
            "fotoMeeting" to photoMeeting)
        if(existing!=null) payload["id"]=existing.cell(0)
        onSave(payload)
    },colors=ButtonDefaults.buttonColors(containerColor=ServvoRed)) { Text("Simpan") } },dismissButton={TextButton(onClick=onDismiss){Text("Batal")}})
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModuleFormDialog(module: String, rows: List<JsonArray>, onDismiss: () -> Unit, onSave: (Map<String, Any?>) -> Unit) {
    if (module == "MOM") { MomFormDialog(null, rows, onDismiss, onSave); return }
    val fields = when (module) {
        "MOM" -> listOf("tanggal", "ruangan", "peserta", "item", "keterangan", "action", "pic", "dueDate", "status")
        "SAFETY" -> listOf("tanggal", "tglClose", "lokasi", "area", "temuan", "saran", "peraturan", "improvement", "status")
        else -> listOf("tanggal", "tglClose", "area", "kategori", "temuan", "standard", "peraturan", "improvement", "status")
    }
    val labels = when (module) {
        "MOM" -> listOf("Tanggal", "Ruangan", "Peserta", "Item Review", "Keterangan", "Action Plan", "PIC", "Due Date", "Status")
        "SAFETY" -> listOf("Tanggal Open", "Tanggal Close", "Lokasi", "Area", "Temuan Bahaya", "Saran / Rekomendasi", "Peraturan", "Improvement Activity", "Status")
        else -> listOf("Tanggal Open", "Tanggal Close", "Area", "Kategori", "Temuan Negatif", "Saran / Rekomendasi", "Peraturan / Standard", "Improvement Activity", "Status")
    }
    val values = remember(module) { mutableStateListOf<String>().also { list -> fields.forEach { f -> list.add(when (f) { "tanggal" -> java.time.LocalDate.now().toString(); "status" -> "OPEN"; else -> "" }) } } }
    val context = LocalContext.current
    var photoEvidence by remember { mutableStateOf<Map<String,String>?>(null) }
    var photoAfter by remember { mutableStateOf<Map<String,String>?>(null) }
    fun photoResult(uri: Uri?): Map<String,String>? = if (uri == null) null else runCatching { val bytes=context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }; mapOf("name" to "${module.lowercase()}_${System.currentTimeMillis()}.jpg", "mimeType" to (context.contentResolver.getType(uri) ?: "image/jpeg"), "data" to Base64.getEncoder().encodeToString(bytes)) }.getOrNull()
    val pickerEvidence = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { photoEvidence = photoResult(it) }
    val pickerAfter = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { photoAfter = photoResult(it) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(when (module) { "MOM" -> "Input MoM Weekly Review"; "SAFETY" -> "Input Temuan Safety"; else -> "Input Temuan 5S / 5R" }) }, text = {
        Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            fields.indices.forEach { i ->
                if (fields[i] == "tanggal" || fields[i] == "tglClose" || fields[i] == "dueDate") DateField(labels[i], values[i], { values[i] = it }, optional = fields[i] != "tanggal")
                else if (fields[i] == "kategori" && module == "5R") { var expanded by remember { mutableStateOf(false) }; ExposedDropdownMenuBox(expanded=expanded,onExpandedChange={expanded=it}) { OutlinedTextField(values[i],{},readOnly=true,label={Text(labels[i])},modifier=Modifier.menuAnchor().fillMaxWidth(),trailingIcon={ExposedDropdownMenuDefaults.TrailingIcon(expanded)}); ExposedDropdownMenu(expanded=expanded,onDismissRequest={expanded=false}) { listOf("Seiri (Ringkas)","Seiton (Rapi)","Seiso (Resik)","Seiketsu (Rawat)","Shitsuke (Rajin)").forEach { v -> DropdownMenuItem(text={Text(v)},onClick={values[i]=v;expanded=false}) } } } }
                else if (fields[i] == "status" && module != "MOM") { var expanded by remember { mutableStateOf(false) }; ExposedDropdownMenuBox(expanded=expanded,onExpandedChange={expanded=it}) { OutlinedTextField(values[i],{},readOnly=true,label={Text(labels[i])},modifier=Modifier.menuAnchor().fillMaxWidth(),trailingIcon={ExposedDropdownMenuDefaults.TrailingIcon(expanded)}); ExposedDropdownMenu(expanded=expanded,onDismissRequest={expanded=false}) { listOf("Open","Close").forEach { v -> DropdownMenuItem(text={Text(v)},onClick={values[i]=v;expanded=false}) } } } }
                else OutlinedTextField(values[i], { values[i] = it }, label = { Text(labels[i]) }, modifier = Modifier.fillMaxWidth(), minLines = if (fields[i] in listOf("peserta", "item", "keterangan", "action", "temuan", "saran", "standard", "improvement")) 2 else 1)
            }
            if (module != "MOM") {
                OutlinedButton(onClick = { pickerEvidence.launch("image/*") }, modifier = Modifier.fillMaxWidth()) { Text(if (photoEvidence == null) "Pilih Foto Evidence" else "Foto Evidence siap diunggah") }
                if (photoEvidence != null) Text("Foto Evidence berhasil dipilih. Akan diunggah saat Simpan.", color=Color(0xFF16803C), fontSize=12.sp)
                OutlinedButton(onClick = { pickerAfter.launch("image/*") }, modifier = Modifier.fillMaxWidth()) { Text(if (photoAfter == null) "Pilih Foto Sesudah / Henkaten" else "Foto Sesudah siap diunggah") }
                if (photoAfter != null) Text("Foto Sesudah berhasil dipilih. Akan diunggah saat Simpan.", color=Color(0xFF16803C), fontSize=12.sp)
            }
        }
    }, confirmButton = { Button(onClick = {
        val map = mutableMapOf<String, Any?>()
        fields.indices.forEach { map[fields[it]] = values[it] }
        when (module) {
            "MOM" -> { map["items"] = listOf(mapOf("item" to values[3], "keterangan" to values[4], "action" to values[5], "pic" to values[6], "dueDate" to values[7], "status" to values[8])); map["fotoBoard"] = photoEvidence; map["fotoMeeting"] = photoAfter }
            "SAFETY" -> { map["fotoFile"] = photoEvidence; map["fotoHenkatenFile"] = photoAfter }
            else -> { map["fotoFile"] = photoEvidence; map["fotoHenkatenFile"] = photoAfter }
        }
        onSave(map)
    }, colors = ButtonDefaults.buttonColors(containerColor = ServvoRed)) { Text("Simpan") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModuleEditDialog(module: String, row: JsonArray, onDismiss: () -> Unit, onSave: (Map<String, Any?>) -> Unit) {
    if (module == "MOM") { MomFormDialog(row, emptyList(), onDismiss, onSave); return }
    val fields = if (module == "SAFETY") listOf("tanggal","tglClose","lokasi","area","temuan","saran","peraturan","improvement","status") else listOf("tanggal","tglClose","area","kategori","temuan","standard","peraturan","improvement","status")
    val indices = if (module == "SAFETY") listOf(1,2,3,4,5,6,9,11,8) else listOf(1,2,3,9,4,5,8,11,7)
    val labels = if (module == "SAFETY") listOf("Tanggal Open","Tanggal Close","Lokasi","Area","Temuan","Saran / Rekomendasi","Peraturan","Improvement","Status") else listOf("Tanggal Open","Tanggal Close","Area","Kategori","Temuan","Standard","Peraturan","Improvement","Status")
    val values = remember(row) { mutableStateListOf<String>().also { l -> indices.forEach { l.add(row.cell(it)) } } }
    val context = LocalContext.current
    var photoEvidence by remember { mutableStateOf<Map<String,String>?>(null) }
    var photoAfter by remember { mutableStateOf<Map<String,String>?>(null) }
    fun readPhoto(uri: Uri?, suffix: String): Map<String,String>? = if (uri == null) null else runCatching { val bytes=context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }; mapOf("name" to "${module.lowercase()}_${suffix}_${System.currentTimeMillis()}.jpg", "mimeType" to (context.contentResolver.getType(uri) ?: "image/jpeg"), "data" to Base64.getEncoder().encodeToString(bytes)) }.getOrNull()
    val evidencePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { photoEvidence = readPhoto(it, "evidence") }
    val afterPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { photoAfter = readPhoto(it, "after") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Edit ${if (module == "SAFETY") "Safety" else "5R"}") }, text = {
        Column(Modifier.heightIn(max=520.dp).verticalScroll(rememberScrollState()), verticalArrangement=Arrangement.spacedBy(8.dp)) {
            fields.indices.forEach { i ->
                if (fields[i] == "tanggal" || fields[i] == "tglClose") DateField(labels[i], values[i], { values[i] = it }, optional = fields[i] == "tglClose")
                else if (fields[i] == "kategori" && module == "5R") { var expanded by remember { mutableStateOf(false) }; ExposedDropdownMenuBox(expanded=expanded,onExpandedChange={expanded=it}) { OutlinedTextField(values[i],{},readOnly=true,label={Text(labels[i])},modifier=Modifier.menuAnchor().fillMaxWidth(),trailingIcon={ExposedDropdownMenuDefaults.TrailingIcon(expanded)}); ExposedDropdownMenu(expanded=expanded,onDismissRequest={expanded=false}) { listOf("Seiri (Ringkas)","Seiton (Rapi)","Seiso (Resik)","Seiketsu (Rawat)","Shitsuke (Rajin)").forEach { v -> DropdownMenuItem(text={Text(v)},onClick={values[i]=v;expanded=false}) } } } }
                else if (fields[i] == "status") { var expanded by remember { mutableStateOf(false) }; ExposedDropdownMenuBox(expanded=expanded,onExpandedChange={expanded=it}) { OutlinedTextField(values[i],{},readOnly=true,label={Text(labels[i])},modifier=Modifier.menuAnchor().fillMaxWidth(),trailingIcon={ExposedDropdownMenuDefaults.TrailingIcon(expanded)}); ExposedDropdownMenu(expanded=expanded,onDismissRequest={expanded=false}) { listOf("Open","Close").forEach { v -> DropdownMenuItem(text={Text(v)},onClick={values[i]=v;expanded=false}) } } } }
                else OutlinedTextField(values[i], { values[i] = it }, label={Text(labels[i])}, modifier=Modifier.fillMaxWidth(), minLines=if (i in listOf(4,5,7)) 2 else 1)
            }
            OutlinedButton(onClick = { evidencePicker.launch("image/*") }, modifier=Modifier.fillMaxWidth()) { Text(if (photoEvidence == null) "Ganti Foto Evidence" else "Foto Evidence siap diunggah") }
            if (photoEvidence != null) Text("Foto Evidence berhasil dipilih. Akan diunggah saat Simpan.", color=Color(0xFF16803C), fontSize=12.sp)
            OutlinedButton(onClick = { afterPicker.launch("image/*") }, modifier=Modifier.fillMaxWidth()) { Text(if (photoAfter == null) "Ganti Foto Sesudah / Henkaten" else "Foto Sesudah siap diunggah") }
            if (photoAfter != null) Text("Foto Sesudah berhasil dipilih. Akan diunggah saat Simpan.", color=Color(0xFF16803C), fontSize=12.sp)
        }
    }, confirmButton = { Button(onClick = { val map = mutableMapOf<String,Any?>(); fields.indices.forEach { map[fields[it]]=values[it] }; map["id"]=row.cell(0); map["fotoFile"]=photoEvidence; map["fotoHenkatenFile"]=photoAfter; onSave(map) }, colors=ButtonDefaults.buttonColors(containerColor=ServvoRed)) { Text("Simpan") } }, dismissButton={TextButton(onClick=onDismiss){Text("Batal")}})
}

private fun fetchReportBitmap(urlRaw: String): Bitmap? {
    if (urlRaw.isBlank() || urlRaw == "-") return null
    val id = Regex("/d/([a-zA-Z0-9_-]+)").find(urlRaw)?.groupValues?.getOrNull(1)
        ?: Regex("[?&]id=([a-zA-Z0-9_-]+)").find(urlRaw)?.groupValues?.getOrNull(1)
    val url = if (id != null) "https://drive.google.com/uc?export=download&id=$id" else urlRaw
    return runCatching { OkHttpClient.Builder().followRedirects(true).build().newCall(Request.Builder().url(url).build()).execute().use { res -> if(res.isSuccessful) res.body?.byteStream()?.use { BitmapFactory.decodeStream(it) } else null } }.getOrNull()
}

private fun makeRecordPdf(context: Context, title: String, row: JsonArray): ByteArray {
    val isMom = title.contains("MoM", true)
    val isSafety = title.contains("Safety", true)
    val isFiveR = title.contains("5R", true)
    val isHenkaten = !isMom && !isSafety && !isFiveR
    val landscape = isMom || isSafety || isFiveR
    val pageW = if (landscape) 842 else 595
    val pageH = if (landscape) 595 else 842
    val doc = PdfDocument()
    val black = android.graphics.Color.BLACK
    val gray = android.graphics.Color.rgb(242, 242, 242)
    val red = android.graphics.Color.rgb(227, 30, 36)
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = black; style = Paint.Style.STROKE; strokeWidth = 0.8f }
    val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = black; textSize = if (landscape) 9f else 10f; typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL) }
    val boldPaint = Paint(bodyPaint).apply { typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD) }
    val titlePaint = Paint(boldPaint).apply { color = black; textSize = 15f; textAlign = Paint.Align.CENTER }
    val smallPaint = Paint(bodyPaint).apply { textSize = 8f }
    val servvoLogo = BitmapFactory.decodeResource(context.resources, R.drawable.pdf_servvo_logo)
    val safetyLogo = BitmapFactory.decodeResource(context.resources, R.drawable.pdf_safety_logo)
    var pageNo = 0
    var page: PdfDocument.Page? = null
    var y = 0f

    fun startPage() {
        pageNo++
        page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNo).create())
        y = 24f
    }
    fun finishPage() { page?.let { doc.finishPage(it) }; page = null }
    fun wrap(text: String, paint: Paint, maxWidth: Float): List<String> {
        val clean = text.ifBlank { "-" }.replace("\r", " ").replace("\n", " ").trim()
        val words = clean.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val out = mutableListOf<String>()
        var line = ""
        words.forEach { word ->
            val candidate = if (line.isEmpty()) word else "$line $word"
            if (paint.measureText(candidate) > maxWidth && line.isNotEmpty()) { out.add(line); line = word }
            else line = candidate
        }
        if (line.isNotEmpty()) out.add(line)
        return if (out.isEmpty()) listOf("-") else out
    }
    fun drawLogo(canvas: android.graphics.Canvas, bitmap: Bitmap, left: Float, top: Float, maxW: Float, maxH: Float) {
        val scale = minOf(maxW / bitmap.width.toFloat(), maxH / bitmap.height.toFloat())
        val w = bitmap.width * scale; val h = bitmap.height * scale
        canvas.drawBitmap(bitmap, null, android.graphics.RectF(left, top, left + w, top + h), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    }
    fun headerHenkaten() {
        val c = page!!.canvas
        drawLogo(c, servvoLogo, 28f, y, 150f, 48f)
        val center = pageW / 2f
        c.drawText("PT SERVVO FIRE INDONESIA", center, y + 20f, titlePaint)
        c.drawText("LEMBAR RINGKASAN HENKATEN", center, y + 39f, Paint(titlePaint).apply { color = red; textSize = 12f })
        y += 65f
        c.drawLine(28f, y, pageW - 28f, y, borderPaint); y += 12f
    }
    fun headerMom() {
        val c = page!!.canvas
        drawLogo(c, servvoLogo, 24f, y, 120f, 38f)
        c.drawText("MOM WEEKLY REVIEW HENKATEN", pageW / 2f, y + 16f, Paint(titlePaint).apply { textSize = 16f })
        c.drawText("PT SERVVO FIRE INDONESIA", pageW / 2f, y + 31f, Paint(boldPaint).apply { textSize = 9f; textAlign = Paint.Align.CENTER })
        c.drawText("FOSMT.MOM.01", pageW - 28f, y + 18f, smallPaint.apply { textAlign = Paint.Align.RIGHT })
        y += 48f
        c.drawLine(24f, y, pageW - 24f, y, borderPaint); y += 10f
    }
    fun drawCellText(canvas: android.graphics.Canvas, text: String, rect: android.graphics.RectF, paint: Paint, padding: Float = 5f, lineHeight: Float = 12f) {
        val lines = wrap(text, paint, rect.width() - padding * 2)
        var ty = rect.top + padding + paint.textSize
        lines.forEach { ln ->
            if (ty <= rect.bottom - 2f) canvas.drawText(ln, rect.left + padding, ty, paint)
            ty += lineHeight
        }
    }
    fun drawGridRow(labels: List<String>, values: List<String>, widths: FloatArray, startX: Float, fontSize: Float = 9f) {
        val p = Paint(bodyPaint).apply { textSize = fontSize }
        val hp = Paint(boldPaint).apply { textSize = fontSize; color = black }
        val wrapped = values.indices.map { wrap(values[it], p, widths[it] - 10f) }
        val height = maxOf(34f, (wrapped.maxOfOrNull { it.size } ?: 1) * (fontSize + 3f) + 12f)
        if (y + height > pageH - 28f && pageNo > 0) { finishPage(); startPage() }
        var x = startX
        labels.forEachIndexed { i, label ->
            val r = android.graphics.RectF(x, y, x + widths[i], y + height)
            page!!.canvas.drawRect(r, borderPaint)
            val headR = android.graphics.RectF(x, y, x + widths[i], y + 18f)
            page!!.canvas.drawRect(headR, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = gray; style = Paint.Style.FILL })
            page!!.canvas.drawRect(headR, borderPaint)
            drawCellText(page!!.canvas, label, headR, hp, 4f, 10f)
            drawCellText(page!!.canvas, values[i], android.graphics.RectF(x, y + 18f, x + widths[i], y + height), p, 4f, fontSize + 3f)
            x += widths[i]
        }
        y += height
    }
    fun drawImageCell(canvas: android.graphics.Canvas, bitmap: Bitmap?, rect: android.graphics.RectF, label: String) {
        canvas.drawRect(rect, borderPaint)
        if (bitmap == null) { drawCellText(canvas, "Foto tidak tersedia", rect, smallPaint, 4f, 10f); return }
        val maxW = rect.width() - 8f; val maxH = rect.height() - 8f
        val scale = minOf(maxW / bitmap.width.toFloat(), maxH / bitmap.height.toFloat())
        val w = bitmap.width * scale; val h = bitmap.height * scale
        val left = rect.left + (rect.width() - w) / 2f
        val top = rect.top + (rect.height() - h) / 2f
        canvas.drawBitmap(bitmap, null, android.graphics.RectF(left, top, left + w, top + h), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    }

    startPage()
    when {
        isHenkaten -> {
            headerHenkaten()
            val c = page!!.canvas
            val margin = 28f
            val totalW = pageW - margin * 2
            val labelPaint = Paint(boldPaint).apply { textSize = 9f }
            val valuePaint = Paint(bodyPaint).apply { textSize = 9f }
            val labelFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(245, 248, 251); style = Paint.Style.FILL }
            fun pairedRow(items: List<Pair<String, String>>) {
                val colWidths = floatArrayOf(145f, 105f, 145f, totalW - 395f)
                val wrapped = items.mapIndexed { i, item -> wrap(item.second, valuePaint, colWidths[i * 2 + 1] - 12f) }
                val height = maxOf(34f, (wrapped.maxOfOrNull { it.size } ?: 1) * 12f + 12f)
                var x = margin
                items.forEachIndexed { i, item ->
                    val lw = colWidths[i * 2]; val vw = colWidths[i * 2 + 1]
                    val lr = android.graphics.RectF(x, y, x + lw, y + height)
                    val vr = android.graphics.RectF(x + lw, y, x + lw + vw, y + height)
                    c.drawRect(lr, labelFill); c.drawRect(lr, borderPaint)
                    c.drawRect(vr, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; style = Paint.Style.FILL }); c.drawRect(vr, borderPaint)
                    drawCellText(c, item.first, lr, labelPaint, 7f, 11f)
                    drawCellText(c, item.second, vr, valuePaint, 7f, 11f)
                    x += lw + vw
                }
                y += height
            }
            fun fullRow(label: String, value: String) {
                val labelW = 145f
                val lines = wrap(value, valuePaint, totalW - labelW - 14f)
                val height = maxOf(34f, lines.size * 12f + 12f)
                val lr = android.graphics.RectF(margin, y, margin + labelW, y + height)
                val vr = android.graphics.RectF(margin + labelW, y, margin + totalW, y + height)
                c.drawRect(lr, labelFill); c.drawRect(lr, borderPaint)
                c.drawRect(vr, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; style = Paint.Style.FILL }); c.drawRect(vr, borderPaint)
                drawCellText(c, label, lr, labelPaint, 7f, 11f)
                drawCellText(c, value, vr, valuePaint, 7f, 11f)
                y += height
            }
            // Susunan metadata dibuat dua pasangan kolom seperti contoh dari versi web.
            pairedRow(listOf("ID Henkaten" to row.cell(0), "Tanggal" to row.cell(1)))
            pairedRow(listOf("Kategori" to row.cell(2), "No. Dokumen" to row.cell(3)))
            pairedRow(listOf("Lokasi" to row.cell(4), "Tgl Implementasi" to row.cell(6)))
            pairedRow(listOf("Status" to row.cell(10), "Verifikasi" to row.cell(9)))
            fullRow("Deskripsi Perubahan", row.cell(5))
            fullRow("Reason & Target", row.cell(7))
            fullRow("Monitoring 3 Bln Stlh Implementasi", row.cell(11))
            y += 14f
            val photo = fetchReportBitmap(row.cell(8))
            val photoTitle = Paint(boldPaint).apply { textSize = 10f; textAlign = Paint.Align.CENTER }
            c.drawText("Foto Lampiran Dokumentasi:", pageW / 2f, y + 12f, photoTitle)
            y += 20f
            val photoH = 220f
            val box = android.graphics.RectF(margin, y, pageW - margin, y + photoH)
            c.drawRoundRect(box, 5f, 5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(248, 250, 252); style = Paint.Style.FILL })
            c.drawRoundRect(box, 5f, 5f, Paint(borderPaint).apply { color = android.graphics.Color.rgb(190, 205, 220); pathEffect = android.graphics.DashPathEffect(floatArrayOf(4f, 3f), 0f) })
            if (photo != null) {
                val scale = minOf((box.width() - 20f) / photo.width, (box.height() - 20f) / photo.height)
                val w = photo.width * scale; val h = photo.height * scale
                c.drawBitmap(photo, null, android.graphics.RectF(box.centerX() - w / 2f, box.centerY() - h / 2f, box.centerX() + w / 2f, box.centerY() + h / 2f), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                photo.recycle()
            } else drawCellText(c, "Foto tidak tersedia", box, bodyPaint)
        }
        isMom -> {
            var c = page!!.canvas
            val margin = 42f
            val right = pageW - margin
            val redFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(185, 25, 29); style = Paint.Style.FILL }
            val redStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(185, 25, 29); style = Paint.Style.STROKE; strokeWidth = 1.2f }
            val outer = android.graphics.RectF(28f, 14f, pageW - 28f, pageH - 14f)
            c.drawRect(outer, redStroke)
            val titleRect = android.graphics.RectF(margin, 28f, right, 57f)
            c.drawRect(titleRect, redFill)
            c.drawText("MOM WEEKLY REVIEW HENKATEN", pageW / 2f, 47f, Paint(titlePaint).apply { color = android.graphics.Color.WHITE; textSize = 14f })
            y = 68f
            val metaPaint = Paint(bodyPaint).apply { textSize = 9f }
            val metaBold = Paint(boldPaint).apply { textSize = 9f }
            val meeting = fetchReportBitmap(row.cell(5))
            val photoRect = android.graphics.RectF(right - 105f, y - 5f, right - 2f, y + 76f)
            // Metadata vertikal, bukan satu baris memanjang.
            c.drawText("Tanggal : ${row.cell(1)}", margin + 6f, y + 2f, metaBold)
            c.drawText("Ruangan : ${row.cell(2)}", margin + 6f, y + 18f, metaPaint)
            val participantLines = wrap("Peserta : ${row.cell(3)}", metaPaint, right - margin - 130f)
            participantLines.forEachIndexed { i, line -> c.drawText(line, margin + 6f, y + 34f + i * 12f, metaPaint) }
            drawImageCell(c, meeting, photoRect, "Foto Meeting")
            meeting?.recycle()
            y += 82f
            c.drawLine(margin, y, right, y, Paint(borderPaint).apply { color = android.graphics.Color.rgb(205, 205, 205); strokeWidth = 0.7f })
            y += 8f
            val tableX = margin
            val widths = floatArrayOf(28f, 142f, 174f, 174f, 48f, 72f, (right - margin) - 638f)
            val heads = listOf("NO", "ITEM", "KETERANGAN", "ACTION", "PIC", "DUE DATE", "STATUS")
            val headH = 27f
            fun drawMomHeader() {
                var x = tableX
                heads.forEachIndexed { i, head ->
                    val r = android.graphics.RectF(x, y, x + widths[i], y + headH)
                    c.drawRect(r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(242, 242, 242); style = Paint.Style.FILL })
                    c.drawRect(r, borderPaint)
                    val centered = Paint(boldPaint).apply { textSize = 8f; textAlign = Paint.Align.CENTER }
                    val lines = wrap(head, centered, r.width() - 4f)
                    lines.forEachIndexed { li, line -> c.drawText(line, r.centerX(), r.top + 10f + li * 9f, centered) }
                    x += widths[i]
                }
                y += headH
            }
            fun newMomPage() {
                finishPage(); startPage()
                c = page!!.canvas
                c.drawRect(android.graphics.RectF(28f, 14f, pageW - 28f, pageH - 14f), redStroke)
                c.drawRect(android.graphics.RectF(margin, 28f, right, 57f), redFill)
                c.drawText("MOM WEEKLY REVIEW HENKATEN (LANJUTAN)", pageW / 2f, 47f, Paint(titlePaint).apply { color = android.graphics.Color.WHITE; textSize = 13f })
                y = 70f
                drawMomHeader()
            }
            drawMomHeader()
            val items = runCatching { JsonParser.parseString(row.cell(6)).asJsonArray }.getOrNull()
            items?.forEachIndexed { idx, el ->
                if (el.isJsonObject) {
                    val o = el.asJsonObject
                    val vals = listOf((idx + 1).toString(), o.get("item").str("-"), o.get("keterangan").str("-"), o.get("action").str("-"), o.get("pic").str("-"), o.get("dueDate").str("-"), o.get("status").str("-"))
                    val textP = Paint(bodyPaint).apply { textSize = 8f }
                    val wrapped = vals.indices.map { wrap(vals[it], textP, widths[it] - 8f) }
                    val rowH = maxOf(30f, (wrapped.maxOfOrNull { it.size } ?: 1) * 10f + 8f)
                    if (y + rowH > pageH - 28f) newMomPage()
                    var x = tableX
                    vals.forEachIndexed { i, value ->
                        val r = android.graphics.RectF(x, y, x + widths[i], y + rowH)
                        c.drawRect(r, borderPaint)
                        val p = Paint(textP).apply { if (i == 0 || i == 6) textAlign = Paint.Align.CENTER }
                        val lines = wrap(value, p, widths[i] - 8f)
                        lines.forEachIndexed { li, line ->
                            val tx = if (i == 0 || i == 6) r.centerX() else r.left + 4f
                            c.drawText(line, tx, r.top + 12f + li * 10f, p)
                        }
                        x += widths[i]
                    }
                    y += rowH
                }
            }
            if (items == null || items.size() == 0) {
                val r = android.graphics.RectF(tableX, y, right, y + 32f)
                c.drawRect(r, borderPaint)
                drawCellText(c, "Tidak ada item review", r, bodyPaint)
            }
        }
        isSafety || isFiveR -> {
            val c = page!!.canvas
            drawLogo(c, servvoLogo, 24f, y, 125f, 42f)
            drawLogo(c, safetyLogo, pageW - 82f, y - 2f, 54f, 50f)
            val docCode = if (isSafety) "FOSMT.HSE.08" else "FOSMT.HSE.09"
            val reportTitle = if (isSafety) "HENKATEN TEMUAN SAFETY FACTORY" else "HENKATEN TEMUAN 5S / 5R FACTORY"
            c.drawText(reportTitle, pageW / 2f, y + 18f, titlePaint)
            c.drawText("PT SERVVO FIRE INDONESIA", pageW / 2f, y + 34f, Paint(boldPaint).apply { textAlign = Paint.Align.CENTER; textSize = 10f })
            c.drawText(docCode, pageW - 100f, y + 58f, smallPaint)
            y += 68f
            c.drawLine(24f, y, pageW - 24f, y, borderPaint); y += 8f
            val loc = if (isSafety) "${row.cell(3)} (${row.cell(4)})" else row.cell(3)
            c.drawText("Periode / Tanggal: ${row.cell(1)}", 26f, y + 10f, boldPaint)
            c.drawText("Lokasi / Area: $loc", 430f, y + 10f, boldPaint); y += 22f
            val headers = listOf("Temuan (Negatif)", "Evidence / Foto Temuan", "Saran / Rekomendasi", "Peraturan / Perundangan", "Temuan Henkaten", "Improvement Activity", "Tgl Open", "Tgl Close", "Status")
            val values = if (isSafety) listOf(row.cell(5), "", row.cell(6), row.cell(9), "", row.cell(11), row.cell(1), row.cell(2), row.cell(8))
                         else listOf(row.cell(4), "", row.cell(5), row.cell(8), "", row.cell(11), row.cell(1), row.cell(2), row.cell(7))
            val before = fetchReportBitmap(row.cell(if (isSafety) 7 else 6))
            val after = fetchReportBitmap(row.cell(10))
            val widths = floatArrayOf(112f, 88f, 112f, 105f, 88f, 105f, 55f, 55f, 74f)
            val x0 = 24f
            val headH = 38f
            var x = x0
            headers.forEachIndexed { i, h ->
                val r = android.graphics.RectF(x, y, x + widths[i], y + headH)
                c.drawRect(r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = gray; style = Paint.Style.FILL })
                c.drawRect(r, borderPaint)
                drawCellText(c, h, r, boldPaint, 3f, 10f)
                x += widths[i]
            }
            y += headH
            val textPaint = Paint(bodyPaint).apply { textSize = 8f }
            val textLines = values.mapIndexed { i, v -> if (i == 1 || i == 4) emptyList() else wrap(v, textPaint, widths[i] - 8f) }
            val dynamicHeight = maxOf(104f, (textLines.maxOfOrNull { it.size } ?: 1) * 10f + 12f)
            var tableCanvas = page!!.canvas
            if (y + dynamicHeight > pageH - 25f) {
                finishPage(); startPage(); tableCanvas = page!!.canvas
                drawLogo(tableCanvas, servvoLogo, 24f, y, 125f, 42f)
                drawLogo(tableCanvas, safetyLogo, pageW - 82f, y - 2f, 54f, 50f)
                tableCanvas.drawText(reportTitle, pageW / 2f, y + 18f, titlePaint)
                tableCanvas.drawText("PT SERVVO FIRE INDONESIA", pageW / 2f, y + 34f, Paint(boldPaint).apply { textAlign = Paint.Align.CENTER; textSize = 10f })
                tableCanvas.drawText(docCode, pageW - 100f, y + 58f, smallPaint)
                y += 68f
                var hx = x0
                headers.forEachIndexed { hi, head ->
                    val hr = android.graphics.RectF(hx, y, hx + widths[hi], y + headH)
                    tableCanvas.drawRect(hr, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = gray; style = Paint.Style.FILL })
                    tableCanvas.drawRect(hr, borderPaint)
                    drawCellText(tableCanvas, head, hr, boldPaint, 3f, 10f)
                    hx += widths[hi]
                }
                y += headH
            }
            x = x0
            headers.forEachIndexed { i, _ ->
                val r = android.graphics.RectF(x, y, x + widths[i], y + dynamicHeight)
                if (i == 1) drawImageCell(tableCanvas, before, r, "Foto Evidence")
                else if (i == 4) drawImageCell(tableCanvas, after, r, "Foto Sesudah")
                else { tableCanvas.drawRect(r, borderPaint); drawCellText(tableCanvas, values[i], r, textPaint, 4f, 10f) }
                x += widths[i]
            }
            before?.recycle(); after?.recycle()
        }
    }
    finishPage()
    servvoLogo.recycle(); safetyLogo.recycle()
    val out = ByteArrayOutputStream()
    doc.writeTo(out); doc.close()
    return out.toByteArray()
}

private fun renderPdfPages(context: Context, bytes: ByteArray): List<Bitmap> {
    val file=File.createTempFile("henkaten_preview_",".pdf",context.cacheDir);file.writeBytes(bytes)
    var rendered: List<Bitmap> = emptyList()
    try {
        ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val pages=mutableListOf<Bitmap>()
                for(i in 0 until renderer.pageCount) renderer.openPage(i).use { page ->
                    val factor=minOf(2f,1200f/page.width.toFloat()); val bmp=Bitmap.createBitmap((page.width*factor).toInt().coerceAtLeast(1),(page.height*factor).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(android.graphics.Color.WHITE);page.render(bmp,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);pages.add(bmp)
                }
                rendered=pages
            }
        }
    } finally { file.delete() }
    return rendered
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateField(label: String, value: String, onChange: (String) -> Unit, optional: Boolean = false) {
    var show by remember { mutableStateOf(false) }
    OutlinedTextField(value, {}, readOnly = true, label = { Text(label) }, modifier = Modifier.fillMaxWidth(), trailingIcon = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (optional && value.isNotBlank()) IconButton(onClick = { onChange("") }) { Icon(Icons.Default.Close, "Kosongkan tanggal") }
            IconButton(onClick = { show = true }) { Icon(Icons.Default.CalendarMonth, "Pilih tanggal") }
        }
    }, placeholder = { if (optional) Text("Boleh dikosongkan") else Text("Pilih tanggal") })
    if (show) {
        val initial = runCatching { java.time.LocalDate.parse(value).atStartOfDay(java.time.ZoneId.of("UTC")).toInstant().toEpochMilli() }.getOrNull()
        val state = rememberDatePickerState(initialSelectedDateMillis = initial)
        DatePickerDialog(onDismissRequest = { show = false }, confirmButton = { TextButton(onClick = {
            state.selectedDateMillis?.let { millis -> onChange(java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.of("UTC")).toLocalDate().toString()) }
            show = false
        }) { Text("Pilih") } }, dismissButton = { TextButton(onClick = { show = false }) { Text("Batal") } }) { DatePicker(state) }
    }
}

@Composable
private fun ReferenceScreen(rows: List<JsonArray>, onOpen: (String) -> Unit) {
    LazyColumn(Modifier.fillMaxSize().padding(14.dp), contentPadding = PaddingValues(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("Referensi & Prosedur", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = inkColor()); Text("Dokumen standar dan instruksi kerja Henkaten", color = mutedColor(), fontSize = 12.sp) }
        items(rows) { row -> Card(colors = CardDefaults.cardColors(containerColor = cardColor()), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().clickable { onOpen(row.cell(2)) }) {
            Row(Modifier.padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Description, null, tint = ServvoRed, modifier = Modifier.size(28.dp)); Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) { Text(row.cell(0), color = inkColor(), fontWeight = FontWeight.Bold); Text(row.cell(1), color = mutedColor(), fontSize = 11.sp, maxLines = 3) }
                Icon(Icons.Default.OpenInNew, null, tint = mutedColor())
            }
        } }
        if (rows.isEmpty()) item { EmptyState("Referensi belum tersedia") }
    }
}

@Composable
private fun BackupScreen(user: UserSession, onBackup: () -> Unit, onRestore: () -> Unit, onExport: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Backup & Restore", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = inkColor())
        Text("Fitur administrasi untuk menjaga salinan data Henkaten.", color = mutedColor(), fontSize = 12.sp)
        Card(colors = CardDefaults.cardColors(containerColor = cardColor()), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Default.Backup, null, tint = ServvoRed, modifier = Modifier.size(30.dp))
                Text("Backup database", fontWeight = FontWeight.Bold, color = inkColor())
                Text("Membuat arsip ZIP dari database Henkaten yang tersimpan di Google Sheets.", color = mutedColor(), fontSize = 12.sp)
                Button(onClick = onBackup, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = ServvoRed)) { Icon(Icons.Default.Download, null); Spacer(Modifier.width(8.dp)); Text("Buat & Simpan Backup ZIP") }
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = cardColor()), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Default.Restore, null, tint = ServvoRed, modifier = Modifier.size(30.dp))
                Text("Restore database", fontWeight = FontWeight.Bold, color = inkColor())
                Text("Pulihkan database.json dari arsip ZIP Henkaten. Restore menimpa data pada sheet terkait; pastikan backup terbaru sudah tersedia.", color = mutedColor(), fontSize = 12.sp)
                OutlinedButton(onClick = onRestore, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.FolderOpen, null); Spacer(Modifier.width(8.dp)); Text("Pilih ZIP untuk Restore") }
            }
        }
        OutlinedButton(onClick = onExport, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.TableView, null); Spacer(Modifier.width(8.dp)); Text("Ekspor daftar Henkaten ke CSV") }
        Text("Login: ${user.username} · Role: ${user.role}", color = mutedColor(), fontSize = 11.sp)
    }
}

@Composable
private fun RecordCard(id: String, category: String, description: String, location: String, date: String, status: String, placeIconOnDescription: Boolean = false, onClick: (() -> Unit)? = null) {
    Card(colors = CardDefaults.cardColors(containerColor = cardColor()), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(id, color = ServvoRed, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                Surface(color = when (status.uppercase()) { "CLOSE", "CLOSED", "DONE", "COMPLETED" -> Color(0xFFE3F5EB); "OPEN" -> Color(0xFFFFF1D6); else -> Color(0xFFF0F2F5) }, shape = RoundedCornerShape(30.dp)) { Text(status.ifBlank { "-" }, modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp), fontSize = 9.sp, color = inkColor(), fontWeight = FontWeight.Bold) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (placeIconOnDescription) { Icon(Icons.Default.Place, null, tint = mutedColor(), modifier = Modifier.size(14.dp)); Spacer(Modifier.width(4.dp)) }
                Text(description.ifBlank { category }, color = inkColor(), fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 3)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!placeIconOnDescription) { Icon(Icons.Default.Place, null, tint = mutedColor(), modifier = Modifier.size(14.dp)); Spacer(Modifier.width(4.dp)) }
                Text(location.ifBlank { category }, color = mutedColor(), fontSize = 11.sp); Spacer(Modifier.weight(1f)); Text(date, color = mutedColor(), fontSize = 10.sp)
            }
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { Text(label, color = mutedColor(), fontSize = 10.sp, fontWeight = FontWeight.Bold); Text(value.ifBlank { "-" }, color = inkColor(), fontSize = 13.sp) }
}

@Composable
private fun SectionTitle(text: String) { Text(text, color = inkColor(), fontSize = 15.sp, fontWeight = FontWeight.Bold) }

@Composable
private fun EmptyState(text: String) {
    Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Default.Inbox, null, tint = mutedColor(), modifier = Modifier.size(36.dp)); Text(text, color = mutedColor(), fontSize = 12.sp)
    }
}

@Composable
private fun MessageStrip(text: String, isError: Boolean, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(if (isError) Color(0xFFFFE8E8) else Color(0xFFE5F6EC)).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, modifier = Modifier.weight(1f), color = if (isError) Color(0xFF9D1C22) else Color(0xFF17643A), fontSize = 11.sp)
        IconButton(onClick = onClose, modifier = Modifier.size(24.dp)) { Icon(Icons.Default.Close, null, tint = mutedColor(), modifier = Modifier.size(16.dp)) }
    }
}

private fun exportRows(name: String, rows: List<JsonArray>, launcher: androidx.activity.result.ActivityResultLauncher<String>, setBytes: (ByteArray) -> Unit, setName: (String) -> Unit) {
    val csv = buildString {
        rows.forEach { row -> append(row.joinToString(",") { csvEscape(it.str("")) }).append("\r\n") }
    }
    setBytes(csv.toByteArray(Charsets.UTF_8)); setName(name); launcher.launch("Henkaten_${name}.csv")
}
