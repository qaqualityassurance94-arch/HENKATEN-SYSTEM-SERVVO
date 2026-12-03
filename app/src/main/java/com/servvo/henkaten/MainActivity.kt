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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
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

    Scaffold(
        containerColor = Page,
        topBar = {
            TopAppBar(
                title = { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) { Image(painterResource(R.drawable.app_logo), null, Modifier.size(38.dp)); Column { Text("HENKATEN SERVVO", fontWeight = FontWeight.Black, fontSize = 17.sp, color = ServvoRed); Text("Quality Assurance Dept.", fontSize = 10.sp, color = Muted) } } },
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
                "Henkaten" -> HenkatenScreen(henkaten, activeSession, onRefresh = { scope.launch { refreshAll(activeSession) } }, onInfo = { info = it }, onError = { error = it }, onPdf = { row -> scope.launch { val bytes=withContext(Dispatchers.IO) { makeRecordPdf("Henkaten 4M", row) }; exportBytes=bytes; pdfPreviewName="Henkaten_${row.cell(3).ifBlank { row.cell(0) }}.pdf"; pdfPreviewPages=withContext(Dispatchers.IO) { renderPdfPages(context,bytes) }; pdfPreviewPage=0 } })
                "MoM" -> GenericModuleScreen("MoM Weekly Review", "MOM", mom, listOf("ID", "Tanggal", "Ruangan", "Peserta"), activeSession, onRefresh = { scope.launch { refreshAll(activeSession) } }, onExport = { exportRows("MoM", mom, createCsv, { exportBytes = it }, { exportName = it }) }, onInfo = { info = it }, onError = { error = it }, onPdf = { row -> scope.launch { val bytes=withContext(Dispatchers.IO) { makeRecordPdf("MoM Weekly Review", row) }; exportBytes=bytes; pdfPreviewName="MoM_${row.cell(0)}.pdf"; pdfPreviewPages=withContext(Dispatchers.IO) { renderPdfPages(context,bytes) }; pdfPreviewPage=0 } })
                "Safety" -> GenericModuleScreen("Safety Factory", "SAFETY", safety, listOf("ID", "Tanggal Open", "Tanggal Close", "Lokasi", "Area", "Temuan Bahaya", "Saran / Rekomendasi", "Foto Sebelum (Evidence)", "Status", "Peraturan Perundangan", "Foto Sesudah (Henkaten)", "Improvement Activity"), activeSession, onRefresh = { scope.launch { refreshAll(activeSession) } }, onExport = { exportRows("Safety", safety, createCsv, { exportBytes = it }, { exportName = it }) }, onInfo = { info = it }, onError = { error = it }, onPdf = { row -> scope.launch { val bytes=withContext(Dispatchers.IO) { makeRecordPdf("Safety Factory", row) }; exportBytes=bytes; pdfPreviewName="Safety_${row.cell(0)}.pdf"; pdfPreviewPages=withContext(Dispatchers.IO) { renderPdfPages(context,bytes) }; pdfPreviewPage=0 } })
                "5R" -> GenericModuleScreen("Temuan 5S / 5R Factory", "5R", fiveR, listOf("ID", "Tanggal Open", "Tanggal Close", "Area", "Temuan Negatif", "Rekomendasi / Standard", "Foto Sebelum (Evidence)", "Status", "Peraturan / Standard", "Kategori 5R", "Foto Sesudah (Henkaten)", "Improvement Activity"), activeSession, onRefresh = { scope.launch { refreshAll(activeSession) } }, onExport = { exportRows("5R", fiveR, createCsv, { exportBytes = it }, { exportName = it }) }, onInfo = { info = it }, onError = { error = it }, onPdf = { row -> scope.launch { val bytes=withContext(Dispatchers.IO) { makeRecordPdf("Temuan 5R", row) }; exportBytes=bytes; pdfPreviewName="5R_${row.cell(0)}.pdf"; pdfPreviewPages=withContext(Dispatchers.IO) { renderPdfPages(context,bytes) }; pdfPreviewPage=0 } })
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
    if (pdfPreviewPages.isNotEmpty() && exportBytes != null) {
        AlertDialog(onDismissRequest = { pdfPreviewPages = emptyList(); exportBytes = null }, title = { Text("Pratinjau PDF") },
            text = { Column(Modifier.fillMaxWidth().heightIn(max=560.dp), horizontalAlignment=Alignment.CenterHorizontally) {
                Text("Periksa dokumen sebelum menyimpan", color=Muted, fontSize=12.sp)
                Image(pdfPreviewPages[pdfPreviewPage].asImageBitmap(), contentDescription="Pratinjau PDF halaman ${pdfPreviewPage+1}", modifier=Modifier.fillMaxWidth().heightIn(max=420.dp), contentScale=ContentScale.Fit)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                    TextButton(enabled=pdfPreviewPage>0,onClick={pdfPreviewPage--}) { Text("Sebelumnya") }
                    Text("Halaman ${pdfPreviewPage+1} / ${pdfPreviewPages.size}",color=Muted,fontSize=11.sp)
                    TextButton(enabled=pdfPreviewPage<pdfPreviewPages.lastIndex,onClick={pdfPreviewPage++}) { Text("Berikutnya") }
                }
            } }, confirmButton={ Button(onClick={ createPdf.launch(pdfPreviewName); pdfPreviewPages=emptyList() },colors=ButtonDefaults.buttonColors(containerColor=ServvoRed)) { Text("Simpan PDF") } }, dismissButton={ TextButton(onClick={pdfPreviewPages=emptyList();exportBytes=null}) { Text("Tutup") } })
    }

}

@Composable
private fun LoginScreen(loading: Boolean, error: String, onLogin: (String, String) -> Unit) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    Box(Modifier.fillMaxSize()) {
        Image(painterResource(R.drawable.login_background), null, Modifier.fillMaxSize(), alignment = Alignment.CenterEnd, contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.38f)))
        Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.97f)), elevation = CardDefaults.cardElevation(8.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).align(Alignment.Center)) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Image(painterResource(R.drawable.login_logo), "Logo SERVVO", Modifier.size(92.dp), contentScale = ContentScale.Fit)
                Text("HENKATEN SERVVO", fontSize = 22.sp, fontWeight = FontWeight.Black, color = ServvoRed)
                Text("Quality Assurance Dept.", color = Muted, fontSize = 12.sp)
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
    var showFilters by remember { mutableStateOf(true) }; var month by remember { mutableStateOf("Semua") }; var year by remember { mutableStateOf("") }; var location by remember { mutableStateOf("") }; var status by remember { mutableStateOf("Semua") }
    val fh=h.filter { filterNativeRow(it,1,4,10,month,year,location,status) }; val fs=s.filter { filterNativeRow(it,1,3,8,month,year,location,status) }; val fr=r.filter { filterNativeRow(it,1,3,7,month,year,location,status) }
    val fm=m.filter { row -> val date=row.cell(1); val parsed=runCatching { JsonParser.parseString(row.cell(6)).asJsonArray }.getOrNull(); (month=="Semua" || date.drop(5).take(2)==month) && (year.isBlank() || date.startsWith(year)) && (location.isBlank() || row.cell(2).contains(location,true)) && (status=="Semua" || parsed?.any { it.isJsonObject && it.asJsonObject.get("status").str("").equals(status,true) }==true) }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal=16.dp), contentPadding=PaddingValues(top=14.dp,bottom=20.dp), verticalArrangement=Arrangement.spacedBy(12.dp)) {
        item { Text("Selamat datang, ${user.nama}",color=Ink,fontSize=20.sp,fontWeight=FontWeight.Bold); Text("Ringkasan Henkaten Management System",color=Muted,fontSize=12.sp) }
        item { Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) { SectionTitle("Filter Beranda"); TextButton(onClick={showFilters=!showFilters}) { Text(if(showFilters) "Sembunyikan" else "Tampilkan") } }; if(showFilters) NativeFilters(month,{month=it},year,{year=it},location,{location=it},status,{status=it},listOf("Semua","OPEN","CLOSE","HOLD")) }
        item { Column(verticalArrangement=Arrangement.spacedBy(10.dp)) { Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) { MetricCard("Henkaten 4M",fh.size,Icons.Default.ChangeCircle,Modifier.weight(1f)); MetricCard("MoM Weekly",fm.size,Icons.Default.Groups,Modifier.weight(1f)) }; Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) { MetricCard("Safety",fs.size,Icons.Default.HealthAndSafety,Modifier.weight(1f)); MetricCard("5S / 5R",fr.size,Icons.Default.CleaningServices,Modifier.weight(1f)) } } }
        item { SectionTitle("Distribusi Kategori Henkaten") }
        item { val cats=listOf("Man","Method","Machine","Material"); Card(colors=CardDefaults.cardColors(containerColor=Color.White),shape=RoundedCornerShape(18.dp)) { Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) { cats.forEach { cat -> val count=fh.count { row -> row.cell(2).split(Regex("[,;/|]")).any { it.trim().equals(cat,true) } }; Column { Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) { Text(cat,fontWeight=FontWeight.SemiBold,color=Ink); Text("$count",color=Muted) }; LinearProgressIndicator(progress={if(fh.isEmpty()) 0f else count.toFloat()/fh.size},modifier=Modifier.fillMaxWidth().height(8.dp),color=ServvoRed,trackColor=Page) } } } } }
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
    Card(modifier, colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp), elevation = CardDefaults.cardElevation(1.dp)) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(icon, null, tint = ServvoRed, modifier = Modifier.size(22.dp))
            Text(value.toString(), color = Ink, fontSize = 26.sp, fontWeight = FontWeight.Black)
            Text(title, color = Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun HenkatenScreen(rows: List<JsonArray>, user: UserSession, onRefresh: () -> Unit, onInfo: (String) -> Unit, onError: (String) -> Unit, onPdf: (JsonArray) -> Unit) {
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Semua") }
    var formOpen by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<JsonArray?>(null) }
    var showFilters by remember { mutableStateOf(false) }
    var editMode by remember { mutableStateOf(false) }
    var month by remember { mutableStateOf("Semua") }; var year by remember { mutableStateOf("") }; var location by remember { mutableStateOf("") }; var status by remember { mutableStateOf("Semua") }
    val scope = rememberCoroutineScope()
    val filtered = rows.filter { row -> val cats=row.cell(2).split(Regex("[,;/|]")).map { it.trim() }; val date=row.cell(1)
        (category == "Semua" || cats.any { it.equals(category,true) }) && (month == "Semua" || date.drop(5).take(2)==month) && (year.isBlank() || date.startsWith(year)) &&
        (location.isBlank() || row.cell(4).contains(location,true)) && (status=="Semua" || row.cell(10).equals(status,true)) && (query.isBlank() || row.toString().contains(query,true)) }
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column { Text("Henkaten 4M", fontWeight = FontWeight.Bold, fontSize = 19.sp, color = Ink); Text("${filtered.size} data ditemukan", color = Muted, fontSize = 11.sp) }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, "Refresh") }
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
            items(filtered) { row ->
                RecordCard(row.cell(3).ifBlank { row.cell(0) }, row.cell(2), row.cell(5), row.cell(4), row.cell(1), row.cell(10), onClick = { selected = row; editMode = false })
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
        AlertDialog(onDismissRequest = { selected = null }, title = { Text(row.cell(3).ifBlank { row.cell(0) }, fontWeight = FontWeight.Bold) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                DetailLine("Tanggal", row.cell(1)); DetailLine("Kategori", row.cell(2)); DetailLine("No Dokumen", row.cell(3)); DetailLine("Lokasi", row.cell(4)); DetailLine("Deskripsi", row.cell(5)); DetailLine("Lot Tanggal", row.cell(6)); DetailLine("Alasan", row.cell(7)); DetailLine("Verifikasi", row.cell(9)); DetailLine("Status", row.cell(10)); DetailLine("Keterangan", row.cell(11))
            }
        }, confirmButton = {
            Row { TextButton(onClick = { onPdf(row) }) { Text("View PDF") }; if (user.role.equals("Admin", true)) TextButton(onClick = { editMode = true }) { Text("Edit") }; TextButton(onClick = { selected = null }) { Text("Tutup") } }
        })
        if (editMode) HenkatenFormDialog(row, onDismiss = { editMode = false }, onSave = { form -> scope.launch {
            try { val result = HenkatenApi.call("updateHenkaten", listOf(form), user.token).asJsonObject; onInfo(result.get("message").str("Data diperbarui")); editMode = false; selected = null; onRefresh() }
            catch (e: Exception) { onError(e.message ?: "Gagal memperbarui Henkaten") }
        } })
    }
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
                    Text(labels[i], color = Ink, fontWeight = FontWeight.SemiBold)
                    listOf("Man", "Method", "Machine", "Material").forEach { cat ->
                        val selectedCat = values[i].split(Regex("[,;/|]")).map { it.trim() }.contains(cat)
                        Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(checked = selectedCat, onCheckedChange = { checked -> val set = values[i].split(Regex("[,;/|]")).map { it.trim() }.filter { it.isNotBlank() }.toMutableSet(); if (checked) set.add(cat) else set.remove(cat); values[i] = listOf("Man","Method","Machine","Material").filter { it in set }.joinToString(", ") }); Text(cat) }
                    }
                } else if (fields[i] == "verifikasi" || fields[i] == "status") {
                    var expanded by remember { mutableStateOf(false) }; val options = if (fields[i] == "verifikasi") listOf("Verified","Unverified") else listOf("Open","Close","Hold")
                    ExposedDropdownMenuBox(expanded=expanded,onExpandedChange={expanded=it}) { OutlinedTextField(values[i],{},readOnly=true,label={Text(labels[i])},modifier=Modifier.menuAnchor().fillMaxWidth(),trailingIcon={ExposedDropdownMenuDefaults.TrailingIcon(expanded)}); ExposedDropdownMenu(expanded=expanded,onDismissRequest={expanded=false}) { options.forEach { v -> DropdownMenuItem(text={Text(v)},onClick={values[i]=v;expanded=false}) } } }
                } else OutlinedTextField(values[i], { values[i] = it }, label = { Text(labels[i]) }, modifier = Modifier.fillMaxWidth(), minLines = if (fields[i] in listOf("deskripsi", "alasan", "keterangan")) 2 else 1)
            }
            OutlinedButton(onClick = { photoPicker.launch("image/*") }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.AddPhotoAlternate, null); Spacer(Modifier.width(8.dp)); Text(if (photoFile == null) "Pilih / Upload Foto" else "Foto dipilih") }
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
private fun GenericModuleScreen(title: String, module: String, rows: List<JsonArray>, labels: List<String>, user: UserSession, onRefresh: () -> Unit, onExport: () -> Unit, onInfo: (String) -> Unit, onError: (String) -> Unit, onPdf: (JsonArray) -> Unit) {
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
        (month == "Semua" || date.drop(5).take(2)==month) && (year.isBlank() || date.startsWith(year)) && (location.isBlank() || row.cell(locationIndex).contains(location,true)) && (query.isBlank() || row.toString().contains(query,true)) }
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) { Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink); Text("${filtered.size} data", color = Muted, fontSize = 11.sp) }
            IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, null) }
            IconButton(onClick = onExport) { Icon(Icons.Default.FileDownload, null, tint = ServvoRed) }
            FilledTonalButton(onClick = { formOpen = true }) { Icon(Icons.Default.Add, null); Text("Input") }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(query, { query = it }, modifier = Modifier.weight(1f), singleLine = true, placeholder = { Text("Cari data...") }, leadingIcon = { Icon(Icons.Default.Search, null) })
            IconButton(onClick = { showFilters = !showFilters }) { Icon(if (showFilters) Icons.Default.FilterListOff else Icons.Default.FilterList, "Tampilkan/sembunyikan filter") }
        }
        if (showFilters) NativeFilters(month,{month=it},year,{year=it},location,{location=it},filterStatus,{filterStatus=it},if(module=="MOM") listOf("Semua","Open","Close") else listOf("Semua","OPEN","CLOSE"))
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
    if (formOpen) ModuleFormDialog(module, rows, onDismiss = { formOpen = false }, onSave = { form ->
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
    }, confirmButton = { Row {
        TextButton(onClick = { onPdf(row) }) { Text("View PDF") }
        if (module == "SAFETY" || module == "5R" || module == "MOM") TextButton(onClick = { editRow = row; selected = null }) { Text("Edit") }
        TextButton(onClick = { selected = null }) { Text("Tutup") }
    } }) }
    editRow?.let { row -> ModuleEditDialog(module, row, onDismiss = { editRow = null }, onSave = { form -> scope.launch {
        try { val action = when (module) { "MOM" -> "updateMomWeekly"; "SAFETY" -> "updateSafety"; else -> "update5R" }; val result = HenkatenApi.call(action, listOf(form), user.token).asJsonObject; onInfo(result.get("message").str("Data diperbarui")); editRow = null; onRefresh() }
        catch (e: Exception) { onError(e.message ?: "Gagal memperbarui data") }
    } }) }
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
    var photoBoard by remember { mutableStateOf<Map<String,String>?>(null) }
    var photoMeeting by remember { mutableStateOf<Map<String,String>?>(null) }
    fun readPhoto(uri: Uri?, label: String): Map<String,String>? = if (uri == null) null else runCatching { val bytes=context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }; mapOf("name" to "mom_${label}_${System.currentTimeMillis()}.jpg", "mimeType" to (context.contentResolver.getType(uri) ?: "image/jpeg"), "data" to Base64.getEncoder().encodeToString(bytes)) }.getOrNull()
    val boardPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { photoBoard = readPhoto(it,"board") }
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
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) { Text("Item Review",fontWeight=FontWeight.Bold,color=Ink); TextButton(onClick={items.add(momItemState())}) { Icon(Icons.Default.Add,null); Text("Tambah Baris") } }
            items.forEachIndexed { index, row ->
                Card(colors=CardDefaults.cardColors(containerColor=Color(0xFFF7F8FA))) { Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) { Text("Item ${index+1}",fontWeight=FontWeight.Bold); if(items.size>1) IconButton(onClick={items.removeAt(index)}) { Icon(Icons.Default.Delete,null,tint=ServvoRed) } }
                    val names=listOf("Item Review","Keterangan","Action Plan","PIC","Due Date","Status")
                    row.indices.forEach { i -> if(i==4) DateField(names[i],row[i],{row[i]=it},optional=true) else if(i==5) { var expanded by remember { mutableStateOf(false) }; ExposedDropdownMenuBox(expanded=expanded,onExpandedChange={expanded=it}) { OutlinedTextField(row[i],{},readOnly=true,label={Text(names[i])},modifier=Modifier.menuAnchor().fillMaxWidth(),trailingIcon={ExposedDropdownMenuDefaults.TrailingIcon(expanded)}); ExposedDropdownMenu(expanded=expanded,onDismissRequest={expanded=false}) { listOf("Open","Close").forEach { v -> DropdownMenuItem(text={Text(v)},onClick={row[i]=v;expanded=false}) } } } } else OutlinedTextField(row[i],{row[i]=it},label={Text(names[i])},modifier=Modifier.fillMaxWidth(),minLines=if(i<3) 2 else 1) }
                } }
            }
            OutlinedButton(onClick={boardPicker.launch("image/*")},modifier=Modifier.fillMaxWidth()) { Text(if(photoBoard==null) "Pilih Foto Board (opsional)" else "Foto Board dipilih") }
            OutlinedButton(onClick={meetingPicker.launch("image/*")},modifier=Modifier.fillMaxWidth()) { Text(if(photoMeeting==null) "Pilih Foto Meeting" else "Foto Meeting dipilih") }
        }
    },confirmButton={ Button(onClick={
        val payload=mutableMapOf<String,Any?>("tanggal" to date.value,"ruangan" to room.value,"peserta" to people.value,
            "items" to items.map { mapOf("item" to it[0],"keterangan" to it[1],"action" to it[2],"pic" to it[3],"dueDate" to it[4],"status" to it[5]) },
            "fotoBoard" to photoBoard,"fotoMeeting" to photoMeeting)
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
                else if (fields[i] == "status" && module != "MOM") { var expanded by remember { mutableStateOf(false) }; ExposedDropdownMenuBox(expanded=expanded,onExpandedChange={expanded=it}) { OutlinedTextField(values[i],{},readOnly=true,label={Text(labels[i])},modifier=Modifier.menuAnchor().fillMaxWidth(),trailingIcon={ExposedDropdownMenuDefaults.TrailingIcon(expanded)}); ExposedDropdownMenu(expanded=expanded,onDismissRequest={expanded=false}) { listOf("Open","Close").forEach { v -> DropdownMenuItem(text={Text(v)},onClick={values[i]=v;expanded=false}) } } } }
                else OutlinedTextField(values[i], { values[i] = it }, label = { Text(labels[i]) }, modifier = Modifier.fillMaxWidth(), minLines = if (fields[i] in listOf("peserta", "item", "keterangan", "action", "temuan", "saran", "standard", "improvement")) 2 else 1)
            }
            if (module != "MOM") {
                OutlinedButton(onClick = { pickerEvidence.launch("image/*") }, modifier = Modifier.fillMaxWidth()) { Text(if (photoEvidence == null) "Pilih Foto Evidence" else "Foto Evidence dipilih") }
                OutlinedButton(onClick = { pickerAfter.launch("image/*") }, modifier = Modifier.fillMaxWidth()) { Text(if (photoAfter == null) "Pilih Foto Sesudah / Henkaten" else "Foto Sesudah dipilih") }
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
                else if (fields[i] == "status") { var expanded by remember { mutableStateOf(false) }; ExposedDropdownMenuBox(expanded=expanded,onExpandedChange={expanded=it}) { OutlinedTextField(values[i],{},readOnly=true,label={Text(labels[i])},modifier=Modifier.menuAnchor().fillMaxWidth(),trailingIcon={ExposedDropdownMenuDefaults.TrailingIcon(expanded)}); ExposedDropdownMenu(expanded=expanded,onDismissRequest={expanded=false}) { listOf("Open","Close").forEach { v -> DropdownMenuItem(text={Text(v)},onClick={values[i]=v;expanded=false}) } } } }
                else OutlinedTextField(values[i], { values[i] = it }, label={Text(labels[i])}, modifier=Modifier.fillMaxWidth(), minLines=if (i in listOf(4,5,7)) 2 else 1)
            }
            OutlinedButton(onClick = { evidencePicker.launch("image/*") }, modifier=Modifier.fillMaxWidth()) { Text(if (photoEvidence == null) "Ganti Foto Evidence" else "Foto Evidence baru dipilih") }
            OutlinedButton(onClick = { afterPicker.launch("image/*") }, modifier=Modifier.fillMaxWidth()) { Text(if (photoAfter == null) "Ganti Foto Sesudah / Henkaten" else "Foto Sesudah baru dipilih") }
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

private fun makeRecordPdf(title: String, row: JsonArray): ByteArray {
    val doc=PdfDocument(); val paint=Paint(Paint.ANTI_ALIAS_FLAG); val landscape=title.contains("MoM",true) || title.contains("Safety",true) || title.contains("5R",true); val pageW=if(landscape) 842 else 595; val pageH=if(landscape) 595 else 842
    paint.color=android.graphics.Color.BLACK; paint.textSize=11f
    var pageNo=0; var page:PdfDocument.Page?=null; var y=0f
    fun startPage() { pageNo++; page=doc.startPage(PdfDocument.PageInfo.Builder(pageW,pageH,pageNo).create()); y=42f; val p=Paint(paint).apply{color=android.graphics.Color.rgb(180,20,28);textSize=17f;typeface=android.graphics.Typeface.create("sans-serif",android.graphics.Typeface.BOLD)}; page!!.canvas.drawText(title,36f,y,p); y+=30f }
    fun nextPageIfNeeded(height:Float) { if(y+height>pageH-38) { doc.finishPage(page!!); startPage() } }
    fun line(label:String,value:String) { val words=value.ifBlank{"-"}.split(Regex("\\s+")); val lines=mutableListOf<String>(); var cur=""; for(w in words){val t=if(cur.isEmpty()) w else "$cur $w"; if(paint.measureText(t)>350f && cur.isNotEmpty()){lines.add(cur);cur=w}else cur=t}; if(cur.isNotEmpty())lines.add(cur); nextPageIfNeeded((lines.size+1)*16f+5f); val lp=Paint(paint).apply{typeface=android.graphics.Typeface.create("sans-serif",android.graphics.Typeface.BOLD)}; page!!.canvas.drawText(label,38f,y,lp); lines.forEachIndexed{idx,str->page!!.canvas.drawText(str.take(95),190f,y+idx*15f,paint)}; y+=lines.size*15f+8f }
    fun photo(label:String,index:Int) { val url=row.cell(index); val bmp=fetchReportBitmap(url); nextPageIfNeeded(165f); val lp=Paint(paint).apply{typeface=android.graphics.Typeface.create("sans-serif",android.graphics.Typeface.BOLD)}; page!!.canvas.drawText(label,38f,y,lp); y+=8f; if(bmp!=null){val maxW=500f;val maxH=135f;val scale=minOf(maxW/bmp.width,maxH/bmp.height);val w=bmp.width*scale;val h=bmp.height*scale;page!!.canvas.drawBitmap(bmp,null,android.graphics.RectF(45f,y,45f+w,y+h),Paint(Paint.ANTI_ALIAS_FLAG));y+=h+12f;bmp.recycle()}else{page!!.canvas.drawText("Foto tidak dapat dimuat dari Google Drive",45f,y+18f,paint);y+=35f} }
    startPage()
    if(title.contains("MoM",true)) {
        line("ID MoM",row.cell(0));line("Tanggal",row.cell(1));line("Ruangan",row.cell(2));line("Peserta",row.cell(3));photo("Foto Board",4);photo("Foto Meeting",5)
        nextPageIfNeeded(32f); val header=Paint(paint).apply{typeface=android.graphics.Typeface.DEFAULT_BOLD}; page!!.canvas.drawText("NO   ITEM REVIEW / KETERANGAN / ACTION PLAN / PIC / DUE DATE / STATUS",38f,y,header);y+=20f
        val items=runCatching{JsonParser.parseString(row.cell(6)).asJsonArray}.getOrNull(); items?.forEachIndexed{idx,el-> if(el.isJsonObject){val o=el.asJsonObject;line("Item ${idx+1}",o.get("item").str("-"));line("Keterangan",o.get("keterangan").str("-"));line("Action Plan",o.get("action").str("-"));line("PIC",o.get("pic").str("-"));line("Due Date",o.get("dueDate").str("-"));line("Status",o.get("status").str("-"))} }
    } else if(title.contains("Safety",true) || title.contains("5R",true)) {
        val isSafety=title.contains("Safety",true)
        val docCode=if(isSafety) "FOSMT.HSE.08" else "FOSMT.HSE.09"
        val reportTitle=if(isSafety) "HENKATEN TEMUAN SAFETY FACTORY" else "HENKATEN TEMUAN 5S / 5R FACTORY"
        val meta=Paint(paint).apply{typeface=android.graphics.Typeface.DEFAULT_BOLD;textSize=11f}
        page!!.canvas.drawText("PT SERVVO FIRE INDONESIA",38f,y,meta);page!!.canvas.drawText(docCode,(pageW-115).toFloat(),y,meta);y+=19f
        page!!.canvas.drawText(reportTitle,38f,y,Paint(meta).apply{textSize=15f});y+=24f
        page!!.canvas.drawText("Periode / Tanggal: ${row.cell(1)}",38f,y,meta)
        page!!.canvas.drawText("Lokasi / Area: ${if(isSafety) row.cell(3)+" ("+row.cell(4)+")" else row.cell(3)}",430f,y,meta);y+=24f
        val headers=listOf("Temuan (Negatif)","Evidence / Foto Temuan","Saran / Rekomendasi","Peraturan / Perundangan","Temuan Henkaten","Improvement Activity","Tanggal Open","Tanggal Close","Status")
        val values=if(isSafety) listOf(row.cell(5),"",row.cell(6),row.cell(9),"",row.cell(11),row.cell(1),row.cell(2),row.cell(8)) else listOf(row.cell(4),"",row.cell(5),row.cell(8),"",row.cell(11),row.cell(1),row.cell(2),row.cell(7))
        val photo1=fetchReportBitmap(row.cell(if(isSafety) 7 else 6));val photo2=fetchReportBitmap(row.cell(10))
        val widths=floatArrayOf(105f,88f,105f,100f,88f,100f,55f,55f,65f);val x0=38f;val headY=y;val headH=48f;val rowH=170f
        var xx=x0
        headers.forEachIndexed{i,hdr->val rect=android.graphics.RectF(xx,headY,xx+widths[i],headY+headH);page!!.canvas.drawRect(rect,Paint(paint).apply{style=Paint.Style.STROKE;strokeWidth=1f});val words=hdr.split(" ");var cy=headY+16f;var ln="";for(w in words){val t=if(ln.isEmpty())w else "$ln $w";if(paint.measureText(t)>widths[i]-6){page!!.canvas.drawText(ln,xx+3,cy,meta);cy+=12;ln=w}else ln=t};if(ln.isNotEmpty())page!!.canvas.drawText(ln,xx+3,cy,meta);xx+=widths[i]}
        xx=x0
        headers.forEachIndexed{i,_->val rect=android.graphics.RectF(xx,headY+headH,xx+widths[i],headY+headH+rowH);page!!.canvas.drawRect(rect,Paint(paint).apply{style=Paint.Style.STROKE;strokeWidth=1f});if(i==1 && photo1!=null){val scale=minOf((widths[i]-8)/photo1.width,(rowH-8)/photo1.height);val w=photo1.width*scale;val h=photo1.height*scale;page!!.canvas.drawBitmap(photo1,null,android.graphics.RectF(xx+4,headY+headH+4,xx+4+w,headY+headH+4+h),Paint(Paint.ANTI_ALIAS_FLAG))}else if(i==4 && photo2!=null){val scale=minOf((widths[i]-8)/photo2.width,(rowH-8)/photo2.height);val w=photo2.width*scale;val h=photo2.height*scale;page!!.canvas.drawBitmap(photo2,null,android.graphics.RectF(xx+4,headY+headH+4,xx+4+w,headY+headH+4+h),Paint(Paint.ANTI_ALIAS_FLAG))}else{val txt=values[i].ifBlank{"-"};val maxW=widths[i]-8;val words=txt.split(Regex("\\s+"));var cy=headY+headH+16f;var ln="";for(w in words){val t=if(ln.isEmpty())w else "$ln $w";if(paint.measureText(t)>maxW){page!!.canvas.drawText(ln.take(35),xx+4,cy,paint);cy+=13;ln=w}else ln=t};if(ln.isNotEmpty())page!!.canvas.drawText(ln.take(35),xx+4,cy,paint)};xx+=widths[i]}
        photo1?.recycle();photo2?.recycle();y=headY+headH+rowH+22f
    } else {
        val labs=listOf("ID Henkaten","Tanggal","Kategori","No Dokumen","Lokasi","Deskripsi","Lot Tanggal","Alasan")
        labs.forEachIndexed{i,l->line(l,row.cell(i))};line("Verifikasi",row.cell(9));line("Status",row.cell(10));line("Keterangan",row.cell(11));photo("Foto Lampiran",8)
    }
    doc.finishPage(page!!);val out=ByteArrayOutputStream();doc.writeTo(out);doc.close();return out.toByteArray()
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
