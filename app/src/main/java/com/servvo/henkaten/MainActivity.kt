package com.servvo.henkaten

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.ZipInputStream

private val ServvoRed = Color(0xFFE31E24)
private val Ink = Color(0xFF172033)
private val Muted = Color(0xFF687386)
private val Page = Color(0xFFF5F7FA)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HenkatenNativeApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var session by remember { mutableStateOf(SessionStore.load(context)) }
    var page by remember { mutableStateOf("Beranda") }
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

    Scaffold(
        containerColor = Page,
        topBar = {
            TopAppBar(
                title = { Column { Text("HENKATEN SERVVO", fontWeight = FontWeight.Black, fontSize = 17.sp, color = ServvoRed); Text("Quality Assurance Dept.", fontSize = 10.sp, color = Muted) } },
                actions = {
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
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White)
            )
        },
        bottomBar = {
            NavigationBar(containerColor = Color.White) {
                val nav = listOf("Beranda" to Icons.Default.Dashboard, "Henkaten" to Icons.Default.ChangeCircle, "MoM" to Icons.Default.Groups, "Safety" to Icons.Default.HealthAndSafety, "5R" to Icons.Default.CleaningServices)
                nav.forEach { (name, icon) ->
                    NavigationBarItem(selected = page == name, onClick = { page = name }, icon = { Icon(icon, null) }, label = { Text(name, fontSize = 10.sp) })
                }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = ServvoRed)
            if (error.isNotBlank()) MessageStrip(error, true) { error = "" }
            if (info.isNotBlank()) MessageStrip(info, false) { info = "" }
            when (page) {
                "Beranda" -> DashboardScreen(henkaten, mom, safety, fiveR, activeSession)
                "Henkaten" -> HenkatenScreen(henkaten, activeSession, onRefresh = { scope.launch { refreshAll(activeSession) } }, onInfo = { info = it }, onError = { error = it })
                "MoM" -> GenericModuleScreen("MoM Weekly Review", "MOM", mom, listOf("ID", "Tanggal", "Ruangan", "Peserta"), activeSession, onRefresh = { scope.launch { refreshAll(activeSession) } }, onExport = { exportRows("MoM", mom, createCsv, { exportBytes = it }, { exportName = it }) }, onInfo = { info = it }, onError = { error = it })
                "Safety" -> GenericModuleScreen("Safety Factory", "SAFETY", safety, listOf("ID", "Tanggal Open", "Tanggal Close", "Lokasi", "Area", "Temuan", "Rekomendasi", "Foto Evidence", "Status"), activeSession, onRefresh = { scope.launch { refreshAll(activeSession) } }, onExport = { exportRows("Safety", safety, createCsv, { exportBytes = it }, { exportName = it }) }, onInfo = { info = it }, onError = { error = it })
                "5R" -> GenericModuleScreen("Temuan 5S / 5R Factory", "5R", fiveR, listOf("ID", "Tanggal Open", "Tanggal Close", "Area", "Temuan", "Standard", "Status"), activeSession, onRefresh = { scope.launch { refreshAll(activeSession) } }, onExport = { exportRows("5R", fiveR, createCsv, { exportBytes = it }, { exportName = it }) }, onInfo = { info = it }, onError = { error = it })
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

@Composable
private fun LoginScreen(loading: Boolean, error: String, onLogin: (String, String) -> Unit) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    Box(Modifier.fillMaxSize().background(Page).padding(24.dp), contentAlignment = Alignment.Center) {
        Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = Color.White), elevation = CardDefaults.cardElevation(5.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(58.dp).background(ServvoRed, CircleShape), contentAlignment = Alignment.Center) { Icon(Icons.Default.ChangeCircle, null, tint = Color.White, modifier = Modifier.size(34.dp)) }
                Text("HENKATEN SERVVO", fontSize = 22.sp, fontWeight = FontWeight.Black, color = ServvoRed)
                Text("Quality Assurance Dept. · Aplikasi Android", color = Muted, fontSize = 12.sp)
                OutlinedTextField(username, { username = it }, label = { Text("Username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                if (error.isNotBlank()) Text(error, color = ServvoRed, fontSize = 12.sp)
                Button(onClick = { onLogin(username.trim(), password) }, enabled = !loading && username.isNotBlank() && password.isNotBlank(), modifier = Modifier.fillMaxWidth().height(52.dp), colors = ButtonDefaults.buttonColors(containerColor = ServvoRed), shape = RoundedCornerShape(14.dp)) {
                    if (loading) CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp) else Text("Masuk", fontWeight = FontWeight.Bold)
                }
                Text("Data tetap tersimpan di Google Sheets Henkaten yang sama.", color = Muted, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun DashboardScreen(h: List<JsonArray>, m: List<JsonArray>, s: List<JsonArray>, r: List<JsonArray>, user: UserSession) {
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentPadding = PaddingValues(top = 14.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Selamat datang, ${user.nama}", color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold); Text("Ringkasan Henkaten Management System", color = Muted, fontSize = 12.sp) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetricCard("Henkaten 4M", h.size, Icons.Default.ChangeCircle, Modifier.weight(1f))
                    MetricCard("MoM Weekly", m.size, Icons.Default.Groups, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetricCard("Safety", s.size, Icons.Default.HealthAndSafety, Modifier.weight(1f))
                    MetricCard("5S / 5R", r.size, Icons.Default.CleaningServices, Modifier.weight(1f))
                }
            }
        }
        item { SectionTitle("Distribusi Kategori Henkaten") }
        item {
            val cats = listOf("Man", "Method", "Machine", "Material")
            Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    cats.forEach { cat ->
                        val count = h.count { it.cell(2).equals(cat, true) }
                        Column {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(cat, fontWeight = FontWeight.SemiBold, color = Ink); Text("$count", color = Muted) }
                            LinearProgressIndicator(progress = { if (h.isEmpty()) 0f else count.toFloat() / h.size }, modifier = Modifier.fillMaxWidth().height(8.dp), color = ServvoRed, trackColor = Page)
                        }
                    }
                }
            }
        }
        item { SectionTitle("Data Henkaten Terbaru") }
        items(h.take(5)) { row -> RecordCard(row.cell(0), row.cell(2), row.cell(5), row.cell(4), row.cell(1), row.cell(10)) }
        if (h.isEmpty()) item { EmptyState("Belum ada data Henkaten") }
    }
}

@Composable
private fun MetricCard(title: String, value: Int, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp), elevation = CardDefaults.cardElevation(1.dp)) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(icon, null, tint = ServvoRed, modifier = Modifier.size(22.dp))
            Text(value.toString(), color = Ink, fontSize = 26.sp, fontWeight = FontWeight.Black)
            Text(title, color = Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun HenkatenScreen(rows: List<JsonArray>, user: UserSession, onRefresh: () -> Unit, onInfo: (String) -> Unit, onError: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Semua") }
    var formOpen by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<JsonArray?>(null) }
    val scope = rememberCoroutineScope()
    val filtered = rows.filter { (category == "Semua" || it.cell(2).equals(category, true)) && (query.isBlank() || it.toString().contains(query, true)) }
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column { Text("Henkaten 4M", fontWeight = FontWeight.Bold, fontSize = 19.sp, color = Ink); Text("${filtered.size} data ditemukan", color = Muted, fontSize = 11.sp) }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, "Refresh") }
                if (user.role.equals("Admin", true)) FilledTonalButton(onClick = { formOpen = true }) { Icon(Icons.Default.Add, null); Text("Input") }
            }
        }
        OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Cari ID, lokasi, deskripsi...") }, leadingIcon = { Icon(Icons.Default.Search, null) })
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Semua", "Man", "Method", "Machine", "Material").forEach { c -> FilterChip(selected = category == c, onClick = { category = c }, label = { Text(c) }) }
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            items(filtered) { row ->
                RecordCard(row.cell(0), row.cell(2), row.cell(5), row.cell(4), row.cell(1), row.cell(10), onClick = { selected = row })
            }
            if (filtered.isEmpty()) item { EmptyState("Data Henkaten tidak ditemukan") }
        }
    }
    if (formOpen) HenkatenFormDialog(null, onDismiss = { formOpen = false }, onSave = { form ->
        scope.launch {
            try { val res = HenkatenApi.call("tambahHenkaten", listOf(form), user.token).asJsonObject; onInfo(res.get("message").str("Selesai")); formOpen = false; onRefresh() }
            catch (e: Exception) { onError(e.message ?: "Gagal menyimpan") }
        }
    })
    selected?.let { row ->
        AlertDialog(onDismissRequest = { selected = null }, title = { Text(row.cell(0), fontWeight = FontWeight.Bold) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                DetailLine("Tanggal", row.cell(1)); DetailLine("Kategori", row.cell(2)); DetailLine("No Dokumen", row.cell(3)); DetailLine("Lokasi", row.cell(4)); DetailLine("Deskripsi", row.cell(5)); DetailLine("Lot Tanggal", row.cell(6)); DetailLine("Alasan", row.cell(7)); DetailLine("Verifikasi", row.cell(9)); DetailLine("Status", row.cell(10)); DetailLine("Keterangan", row.cell(11))
            }
        }, confirmButton = { TextButton(onClick = { selected = null }) { Text("Tutup") } })
    }
}

@Composable
private fun HenkatenFormDialog(existing: JsonArray?, onDismiss: () -> Unit, onSave: (Map<String, Any?>) -> Unit) {
    val fields = listOf("tanggal", "kategori", "noDokumen", "lokasi", "deskripsi", "lotTgl", "alasan", "verifikasi", "status", "keterangan")
    val labels = listOf("Tanggal", "Kategori (Man/Method/Machine/Material)", "No Dokumen", "Lokasi", "Deskripsi", "Lot Tanggal", "Alasan", "Verifikasi", "Status", "Keterangan")
    val indexes = listOf(1,2,3,4,5,6,7,9,10,11)
    val values = remember(existing) { mutableStateListOf<String>().also { list -> fields.indices.forEach { i -> list.add(existing?.cell(indexes[i]) ?: if (fields[i] == "status") "OPEN" else "") } } }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (existing == null) "Input Henkaten" else "Edit Henkaten") }, text = {
        Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            fields.indices.forEach { i -> OutlinedTextField(values[i], { values[i] = it }, label = { Text(labels[i]) }, modifier = Modifier.fillMaxWidth(), minLines = if (fields[i] in listOf("deskripsi", "alasan", "keterangan")) 2 else 1) }
        }
    }, confirmButton = { Button(onClick = {
        val map = mutableMapOf<String, Any?>()
        fields.indices.forEach { map[fields[it]] = values[it] }
        map["fotoFile"] = null
        if (existing != null) map["id"] = existing.cell(0)
        onSave(map)
    }, colors = ButtonDefaults.buttonColors(containerColor = ServvoRed)) { Text("Simpan") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } })
}

@Composable
private fun GenericModuleScreen(title: String, module: String, rows: List<JsonArray>, labels: List<String>, user: UserSession, onRefresh: () -> Unit, onExport: () -> Unit, onInfo: (String) -> Unit, onError: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<JsonArray?>(null) }
    var formOpen by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val filtered = rows.filter { it.toString().contains(query, true) }
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) { Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink); Text("${filtered.size} data", color = Muted, fontSize = 11.sp) }
            IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, null) }
            IconButton(onClick = onExport) { Icon(Icons.Default.FileDownload, null, tint = ServvoRed) }
            FilledTonalButton(onClick = { formOpen = true }) { Icon(Icons.Default.Add, null); Text("Input") }
        }
        OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Cari data...") }, leadingIcon = { Icon(Icons.Default.Search, null) })
        LazyColumn(Modifier.fillMaxSize().padding(top = 10.dp), contentPadding = PaddingValues(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            items(filtered) { row ->
                val id = row.cell(0)
                val main = when (module) { "MOM" -> row.cell(2); "SAFETY" -> row.cell(5); else -> row.cell(4) }
                val subtitle = when (module) { "MOM" -> row.cell(3); "SAFETY" -> row.cell(4); else -> row.cell(3) }
                val status = when (module) { "SAFETY" -> row.cell(8); "5R" -> row.cell(7); else -> "SESI" }
                RecordCard(id, title, main, subtitle, row.cell(1), status, onClick = { selected = row })
            }
            if (filtered.isEmpty()) item { EmptyState("Belum ada data") }
        }
    }
    if (formOpen) ModuleFormDialog(module, onDismiss = { formOpen = false }, onSave = { form ->
        scope.launch {
            try {
                val action = when (module) { "MOM" -> "tambahMomWeekly"; "SAFETY" -> "simpanDataSafety"; else -> "simpanData5R" }
                val result = HenkatenApi.call(action, listOf(form), user.token).asJsonObject
                onInfo(result.get("message").str("Data berhasil disimpan.")); formOpen = false; onRefresh()
            } catch (e: Exception) { onError(e.message ?: "Gagal menyimpan data.") }
        }
    })
    selected?.let { row -> AlertDialog(onDismissRequest = { selected = null }, title = { Text(row.cell(0), fontWeight = FontWeight.Bold) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(7.dp)) { labels.forEachIndexed { i, label -> DetailLine(label, row.cell(i)) } }
    }, confirmButton = { TextButton(onClick = { selected = null }) { Text("Tutup") } }) }
}

@Composable
private fun ModuleFormDialog(module: String, onDismiss: () -> Unit, onSave: (Map<String, Any?>) -> Unit) {
    val fields = when (module) {
        "MOM" -> listOf("tanggal", "ruangan", "peserta", "item", "keterangan", "action", "pic", "dueDate", "status")
        "SAFETY" -> listOf("tanggal", "tglClose", "lokasi", "area", "temuan", "saran", "peraturan", "improvement", "status")
        else -> listOf("tanggal", "tglClose", "area", "kategori", "temuan", "standard", "peraturan", "improvement", "status")
    }
    val labels = when (module) {
        "MOM" -> listOf("Tanggal", "Ruangan", "Peserta", "Item Review", "Keterangan", "Action Plan", "PIC", "Due Date", "Status")
        "SAFETY" -> listOf("Tanggal Open", "Tanggal Close", "Lokasi", "Area", "Temuan Bahaya", "Saran / Rekomendasi", "Peraturan", "Improvement Activity", "Status")
        else -> listOf("Tanggal Open", "Tanggal Close", "Area", "Kategori", "Temuan Negatif", "Standard", "Peraturan", "Improvement", "Status")
    }
    val values = remember(module) { mutableStateListOf<String>().also { list -> fields.forEach { f -> list.add(when (f) { "tanggal" -> java.time.LocalDate.now().toString(); "status" -> "OPEN"; else -> "" }) } } }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(when (module) { "MOM" -> "Input MoM Weekly Review"; "SAFETY" -> "Input Temuan Safety"; else -> "Input Temuan 5S / 5R" }) }, text = {
        Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            fields.indices.forEach { i -> OutlinedTextField(values[i], { values[i] = it }, label = { Text(labels[i]) }, modifier = Modifier.fillMaxWidth(), minLines = if (fields[i] in listOf("peserta", "item", "keterangan", "action", "temuan", "saran", "standard", "improvement")) 2 else 1) }
        }
    }, confirmButton = { Button(onClick = {
        val map = mutableMapOf<String, Any?>()
        fields.indices.forEach { map[fields[it]] = values[it] }
        when (module) {
            "MOM" -> { map["items"] = listOf(mapOf("item" to values[3], "keterangan" to values[4], "action" to values[5], "pic" to values[6], "dueDate" to values[7], "status" to values[8])); map["fotoBoard"] = null; map["fotoMeeting"] = null }
            "SAFETY" -> { map["fotoFile"] = null; map["fotoHenkatenFile"] = null }
            else -> { map["fotoFile"] = null; map["fotoHenkatenFile"] = null }
        }
        onSave(map)
    }, colors = ButtonDefaults.buttonColors(containerColor = ServvoRed)) { Text("Simpan") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } })
}

@Composable
private fun ReferenceScreen(rows: List<JsonArray>, onOpen: (String) -> Unit) {
    LazyColumn(Modifier.fillMaxSize().padding(14.dp), contentPadding = PaddingValues(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("Referensi & Prosedur", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Ink); Text("Dokumen standar dan instruksi kerja Henkaten", color = Muted, fontSize = 12.sp) }
        items(rows) { row -> Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().clickable { onOpen(row.cell(2)) }) {
            Row(Modifier.padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Description, null, tint = ServvoRed, modifier = Modifier.size(28.dp)); Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) { Text(row.cell(0), color = Ink, fontWeight = FontWeight.Bold); Text(row.cell(1), color = Muted, fontSize = 11.sp, maxLines = 3) }
                Icon(Icons.Default.OpenInNew, null, tint = Muted)
            }
        } }
        if (rows.isEmpty()) item { EmptyState("Referensi belum tersedia") }
    }
}

@Composable
private fun BackupScreen(user: UserSession, onBackup: () -> Unit, onRestore: () -> Unit, onExport: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Backup & Restore", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Ink)
        Text("Fitur administrasi untuk menjaga salinan data Henkaten.", color = Muted, fontSize = 12.sp)
        Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Default.Backup, null, tint = ServvoRed, modifier = Modifier.size(30.dp))
                Text("Backup database", fontWeight = FontWeight.Bold, color = Ink)
                Text("Membuat arsip ZIP dari database Henkaten yang tersimpan di Google Sheets.", color = Muted, fontSize = 12.sp)
                Button(onClick = onBackup, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = ServvoRed)) { Icon(Icons.Default.Download, null); Spacer(Modifier.width(8.dp)); Text("Buat & Simpan Backup ZIP") }
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Default.Restore, null, tint = ServvoRed, modifier = Modifier.size(30.dp))
                Text("Restore database", fontWeight = FontWeight.Bold, color = Ink)
                Text("Pulihkan database.json dari arsip ZIP Henkaten. Restore menimpa data pada sheet terkait; pastikan backup terbaru sudah tersedia.", color = Muted, fontSize = 12.sp)
                OutlinedButton(onClick = onRestore, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.FolderOpen, null); Spacer(Modifier.width(8.dp)); Text("Pilih ZIP untuk Restore") }
            }
        }
        OutlinedButton(onClick = onExport, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.TableView, null); Spacer(Modifier.width(8.dp)); Text("Ekspor daftar Henkaten ke CSV") }
        Text("Login: ${user.username} · Role: ${user.role}", color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun RecordCard(id: String, category: String, description: String, location: String, date: String, status: String, onClick: (() -> Unit)? = null) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(id, color = ServvoRed, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                Surface(color = when (status.uppercase()) { "CLOSE", "CLOSED", "DONE", "COMPLETED" -> Color(0xFFE3F5EB); "OPEN" -> Color(0xFFFFF1D6); else -> Color(0xFFF0F2F5) }, shape = RoundedCornerShape(30.dp)) { Text(status.ifBlank { "-" }, modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp), fontSize = 9.sp, color = Ink, fontWeight = FontWeight.Bold) }
            }
            Text(description.ifBlank { category }, color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 3)
            Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.Place, null, tint = Muted, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(4.dp)); Text(location.ifBlank { category }, color = Muted, fontSize = 11.sp); Spacer(Modifier.weight(1f)); Text(date, color = Muted, fontSize = 10.sp) }
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { Text(label, color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold); Text(value.ifBlank { "-" }, color = Ink, fontSize = 13.sp) }
}

@Composable
private fun SectionTitle(text: String) { Text(text, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold) }

@Composable
private fun EmptyState(text: String) {
    Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Default.Inbox, null, tint = Muted, modifier = Modifier.size(36.dp)); Text(text, color = Muted, fontSize = 12.sp)
    }
}

@Composable
private fun MessageStrip(text: String, isError: Boolean, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(if (isError) Color(0xFFFFE8E8) else Color(0xFFE5F6EC)).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, modifier = Modifier.weight(1f), color = if (isError) Color(0xFF9D1C22) else Color(0xFF17643A), fontSize = 11.sp)
        IconButton(onClick = onClose, modifier = Modifier.size(24.dp)) { Icon(Icons.Default.Close, null, tint = Muted, modifier = Modifier.size(16.dp)) }
    }
}

private fun exportRows(name: String, rows: List<JsonArray>, launcher: androidx.activity.result.ActivityResultLauncher<String>, setBytes: (ByteArray) -> Unit, setName: (String) -> Unit) {
    val csv = buildString {
        rows.forEach { row -> append(row.joinToString(",") { csvEscape(it.str("")) }).append("\r\n") }
    }
    setBytes(csv.toByteArray(Charsets.UTF_8)); setName(name); launcher.launch("Henkaten_${name}.csv")
}
