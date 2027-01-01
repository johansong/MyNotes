package com.example.mynotes

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

// ---------- Schema for Wish List / Destinations / Assets ----------
enum class FT { Text, Multi, Num, Url, Choice, Month, Link }
data class F(val key: String, val label: String, val t: FT = FT.Text, val max: Int = 200, val lines: Int = 0, val opts: List<String> = emptyList())
data class Rec(val id: String = newId(), val kind: String, val f: Map<String, String> = emptyMap(), val files: List<String> = emptyList()) {
    fun v(k: String) = f[k] ?: ""
    fun show(fd: F) = if (fd.t == FT.Month) ym(v(fd.key)) else v(fd.key)
}
class Kind(val tab: String, val icon: String, val title: String, val fields: List<F>, val sub: (Rec) -> String)

fun ym(s: String) = s.trim('-')
fun num(s: String) = s.replace(",", "").toDoubleOrNull() ?: 0.0
fun dot(vararg p: String) = p.filter { it.isNotBlank() }.joinToString(" · ")
val ASSET_CATS = listOf("Item", "Stock", "Saving", "Property", "Pension", "Other")
val KINDS = mapOf(
    "Wish" to Kind("Wish List", "🛒", "name", listOf(
        F("name", "Product name"), F("url", "Product URL", FT.Url, 500), F("price", "Estimated price", FT.Num, 20),
        F("desc", "Description", FT.Multi, 100))) { dot(it.v("price"), it.v("desc")) },
    "Dest" to Kind("Destinations", "✈️", "country", listOf(
        F("country", "Destination country"), F("cities", "Cities (one per line, max 30)", FT.Multi, 1500, 30),
        F("urls", "Detail URLs (one per line, max 30)", FT.Multi, 6000, 30), F("month", "Planned year / month", FT.Month),
        F("status", "Status", FT.Choice, opts = listOf("Idea", "Planned", "Booked", "Done")),
        F("packing", "Packing list", FT.Link), F("desc", "Description", FT.Multi, 2000))) {
        dot(ym(it.v("month")), it.v("status"), it.v("cities").lines().filter { c -> c.isNotBlank() }.take(3).joinToString(", ")) },
    "Asset" to Kind("Assets", "💰", "name", listOf(
        F("name", "Name"), F("category", "Category", FT.Choice, opts = ASSET_CATS), F("desc", "Description", FT.Multi, 100),
        F("acquired", "Acquired year / month", FT.Month), F("cost", "Acquired cost", FT.Num, 20),
        F("value", "Estimated value", FT.Num, 20), F("location", "Asset location"), F("url", "URL", FT.Url, 500))) {
        dot(it.v("category"), if (it.v("value").isBlank()) "" else "Value ${it.v("value")}", ym(it.v("acquired"))) }
)
val TABS = TYPES + KINDS.values.map { it.tab }
fun kindOf(tab: String) = KINDS.entries.firstOrNull { it.value.tab == tab }?.key
fun isImg(p: String) = p.substringAfterLast('.').lowercase() in listOf("jpg", "jpeg", "png", "webp", "gif")
fun clamp(s: String, f: F): String {
    var x = s.take(f.max); if (f.lines > 0) x = x.lines().take(f.lines).joinToString("\n"); return x
}
fun openUrl(c: Context, u: String) = runCatching {
    c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(if (u.startsWith("http")) u else "https://$u")))
}

object RecStore {
    private fun file(c: Context) = File(c.filesDir, "recs.json")
    fun save(c: Context, l: List<Rec>) {
        val a = JSONArray()
        l.forEach { r ->
            val o = JSONObject(); r.f.forEach { (k, v) -> o.put(k, v) }
            a.put(JSONObject().put("id", r.id).put("kind", r.kind).put("f", o).put("files", JSONArray(r.files)))
        }
        file(c).writeText(a.toString())
    }
    fun load(c: Context): List<Rec> {
        val fl = file(c); if (!fl.exists()) return emptyList()
        val a = JSONArray(fl.readText())
        return (0 until a.length()).map { k ->
            val o = a.getJSONObject(k); val fo = o.getJSONObject("f"); val fa = o.getJSONArray("files")
            Rec(o.getString("id"), o.getString("kind"), fo.keys().asSequence().associateWith { fo.getString(it) },
                (0 until fa.length()).map { fa.getString(it) })
        }
    }
}

// ---------- CSV export and print / PDF (Assets) ----------
fun csvCell(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
fun fileNames(r: Rec) = r.files.joinToString("; ") { it.substringAfterLast('/').substringAfter('_') }
fun exportCsv(c: Context, rs: List<Rec>) {
    val k = KINDS["Asset"]!!
    val sb = StringBuilder("\uFEFF" + (k.fields.map { csvCell(it.label) } + csvCell("Attachments")).joinToString(",") + "\n")
    rs.forEach { r -> sb.append((k.fields.map { csvCell(r.show(it)) } + csvCell(fileNames(r))).joinToString(",")).append("\n") }
    val f = File(c.cacheDir, "assets.csv"); f.writeText(sb.toString())
    c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
        type = "text/csv"; putExtra(Intent.EXTRA_STREAM, uriFor(c, f)); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }, null))
}
var printView: WebView? = null
fun printAssets(c: Context, rs: List<Rec>) {
    val k = KINDS["Asset"]!!
    val h = StringBuilder("<html><body style='font-family:sans-serif;font-size:10px'><h2>Assets Overview</h2><table border='1' cellspacing='0' cellpadding='4' style='width:100%;border-collapse:collapse'><tr>")
    k.fields.forEach { h.append("<th>${esc(it.label)}</th>") }; h.append("</tr>")
    rs.forEach { r -> h.append("<tr>"); k.fields.forEach { f -> h.append("<td>${esc(r.show(f))}</td>") }; h.append("</tr>") }
    val tot = "Total cost: ${Fmt.cur} %.2f &nbsp;&nbsp; Total value: ${Fmt.cur} %.2f".format(rs.sumOf { num(it.v("cost")) }, rs.sumOf { num(it.v("value")) })
    h.append("</table><p><b>$tot</b></p></body></html>")
    val wv = WebView(c); printView = wv
    wv.webViewClient = object : WebViewClient() {
        override fun onPageFinished(view: WebView?, url: String?) {
            val v = view ?: return
            (c.getSystemService(Context.PRINT_SERVICE) as PrintManager).print("Assets Overview",
                v.createPrintDocumentAdapter("Assets Overview"),
                PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4.asLandscape()).build())
        }
    }
    wv.loadDataWithBaseURL(null, h.toString(), "text/html", "utf-8", null)
}

// ---------- App shell ----------
@Composable fun App() {
    val ctx = LocalContext.current
    var lists by remember { mutableStateOf(Store.load(ctx)) }
    var recs by remember { mutableStateOf(RecStore.load(ctx)) }
    var tab by rememberSaveable { mutableStateOf(0) }
    var q by rememberSaveable { mutableStateOf("") }
    var open by remember { mutableStateOf<String?>(null) }
    var editId by remember { mutableStateOf<String?>(null) }
    var st by remember { mutableStateOf(SettingsStore.load(ctx)) }
    var showSettings by remember { mutableStateOf(false) }
    val sysDark = isSystemInDarkTheme()
    val eff = st.copy(dark = when (st.theme) { 1 -> false; 2 -> true; else -> sysDark })
    Fmt.apply(eff)
    val setS: (Settings) -> Unit = { st = it; SettingsStore.save(ctx, it) }
    val setL: (List<NoteList>) -> Unit = { lists = it; Store.save(ctx, it) }
    val setR: (List<Rec>) -> Unit = { recs = it; RecStore.save(ctx, it) }
    val curL = lists.find { it.id == open }
    val curR = recs.find { it.id == editId }
    val closeRec: () -> Unit = {
        curR?.let { r -> if (r.v(KINDS[r.kind]!!.title).isBlank() && r.files.isEmpty()) setR(recs - r) }
        editId = null
    }
    val dm = LocalDensity.current
    CompositionLocalProvider(LocalS provides eff, LocalDensity provides Density(dm.density, dm.fontScale * st.fontScale)) {
        BackHandler(showSettings || curL != null || curR != null) { if (showSettings) showSettings = false else if (curL != null) open = null else closeRec() }
        when {
            showSettings -> SettingsScreen(st, setS) { showSettings = false }
            curL != null -> ListScreen(curL, { open = null }) { u -> setL(lists.map { if (it.id == u.id) u else it }) }
            curR != null -> MaterialTheme(colorScheme = themeScheme(KINDS[curR.kind]!!.tab)) { RecForm(curR, lists, { u -> setR(recs.map { if (it.id == u.id) u else it }) }, closeRec,
                { setR(recs - curR); editId = null }, { open = it }) }
            else -> Home(lists, recs, tab, { tab = it }, q, { q = it }, { open = it }, { editId = it }, setL, setR, setS) { showSettings = true }
        }
    }
}

@Composable fun SearchBox(q: String, setQ: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.padding(horizontal = 10.dp, vertical = 2.dp).fillMaxWidth().height(34.dp).clip(RoundedCornerShape(17.dp)).background(cs.background).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text("🔍", fontSize = 13.sp); Spacer(Modifier.width(6.dp))
        Box(Modifier.weight(1f)) {
            if (q.isEmpty()) Text("Search everything…", fontSize = 14.sp, color = cs.onBackground.copy(alpha = .5f))
            BasicTextField(q, setQ, Modifier.fillMaxWidth(), singleLine = true, textStyle = TextStyle(color = cs.onBackground, fontSize = 14.sp), cursorBrush = SolidColor(cs.onBackground))
        }
        if (q.isNotEmpty()) Text("✕", Modifier.clickable { setQ("") }.padding(4.dp), fontSize = 14.sp, color = cs.onBackground)
    }
}

@Composable fun TabChip(t: String, sel: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.clip(RoundedCornerShape(14.dp)).background(if (sel) cs.background else Color.Transparent).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(Color(PALS[t]!!.dot)).border(1.dp, Color.White.copy(alpha = .7f), CircleShape))
        Spacer(Modifier.width(5.dp))
        Text(t, fontSize = 13.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal, color = if (sel) cs.onBackground else Color.White)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Home(lists: List<NoteList>, recs: List<Rec>, tab: Int, setTab: (Int) -> Unit, q: String, setQ: (String) -> Unit, onOpen: (String) -> Unit,
                     onEdit: (String) -> Unit, setL: (List<NoteList>) -> Unit, setR: (List<Rec>) -> Unit, onSet: (Settings) -> Unit, onSettings: () -> Unit) {
    val ctx = LocalContext.current; val S = LocalS.current
    val name = TABS[tab]; val kind = kindOf(name)
    var showNew by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf<NoteList?>(null) }
    var mode by remember { mutableStateOf(0) }
    var sortMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    val imp = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) {
            val nl = importList(ctx, u)
            if (nl != null) { setL(lists + nl); setTab(TABS.indexOf(nl.type).coerceAtLeast(0)); toast(ctx, "Imported \"${nl.name}\"") }
            else toast(ctx, "Could not import this file")
        }
    }
    val onAdd: () -> Unit = { if (kind == null) showNew = true else { val r = Rec(kind = kind); setR(recs + r); onEdit(r.id) } }
    MaterialTheme(colorScheme = themeScheme(name)) {
        Scaffold(
            topBar = {
                Column(Modifier.background(headerColor(name)).padding(bottom = 2.dp)) {
                    Row(Modifier.fillMaxWidth().height(40.dp).padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (q.isBlank()) name else "Search results", Modifier.weight(1f), color = Color.White, style = MaterialTheme.typography.titleMedium)
                        Box {
                            Text("⇅", Modifier.clickable { sortMenu = true }.padding(horizontal = 10.dp, vertical = 8.dp), color = Color.White, fontSize = 18.sp)
                            DropdownMenu(sortMenu, { sortMenu = false }) {
                                listOf("Name A → Z", "Name Z → A", "Newest first", "Oldest first").forEachIndexed { i, t ->
                                    DropdownMenuItem({ Text((if (S.sort == i) "✓ " else "    ") + t) }, { sortMenu = false; onSet(S.copy(sort = i)) })
                                }
                                DropdownMenuItem({ Text((if (S.favTop) "✓ " else "    ") + "Favourites on top") }, { sortMenu = false; onSet(S.copy(favTop = !S.favTop)) })
                            }
                        }
                        IconButton(onSettings, Modifier.size(40.dp)) { Icon(Icons.Default.Settings, "Settings", tint = Color.White) }
                        Box {
                            IconButton({ moreMenu = true }, Modifier.size(40.dp)) { Icon(Icons.Default.MoreVert, "More", tint = Color.White) }
                            DropdownMenu(moreMenu, { moreMenu = false }) {
                                DropdownMenuItem({ Text("Import list from file") }, { moreMenu = false; imp.launch(arrayOf("*/*")) })
                            }
                        }
                        IconButton(onAdd, Modifier.size(40.dp)) { Icon(Icons.Default.Add, "New", tint = Color.White) }
                    }
                    SearchBox(q, setQ)
                    if (q.isBlank()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TABS.forEachIndexed { i, t -> TabChip(t, i == tab) { setTab(i) } }
                    }
                }
            },
            floatingActionButton = {
                FloatingActionButton(onAdd, containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) { Icon(Icons.Default.Add, "New") }
            }
        ) { pad ->
            if (q.isNotBlank()) SearchResults(pad, q, lists, recs, onOpen, onEdit)
            else if (kind == null) {
                val cmp: Comparator<NoteList> = when (S.sort) {
                    1 -> compareByDescending<NoteList> { it.name.lowercase() }
                    2 -> compareByDescending<NoteList> { it.created }
                    3 -> compareBy<NoteList> { it.created }
                    else -> compareBy<NoteList> { it.name.lowercase() }
                }
                val shown = lists.filter { it.type == name }.sortedWith(if (S.favTop) compareByDescending<NoteList> { it.fav }.then(cmp) else cmp)
                LazyColumn(Modifier.padding(pad).padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(if (S.compact) 4.dp else 8.dp)) {
                    if (shown.isEmpty()) item { Text("No $name lists yet. Tap + to add one.") }
                    items(shown, key = { it.id }) { l ->
                        var menu by remember { mutableStateOf(false) }
                        Card(Modifier.fillMaxWidth().clickable { onOpen(l.id) }, colors = cardCol()) {
                            Row(Modifier.padding(end = 2.dp).heightIn(min = if (S.compact) 40.dp else 58.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(if (l.fav) "★" else "☆", Modifier.clickable { setL(lists.map { x -> if (x.id == l.id) x.copy(fav = !x.fav) else x }) }.padding(horizontal = 10.dp, vertical = 8.dp),
                                    fontSize = 20.sp, color = if (l.fav) Color(0xFFFFC107) else MaterialTheme.colorScheme.onSurface.copy(alpha = .5f))
                                Text(l.name, Modifier.weight(1f), maxLines = 1, style = MaterialTheme.typography.bodyLarge)
                                Text("${l.items.count { it.done }}/${l.items.size}", style = MaterialTheme.typography.bodySmall)
                                Box {
                                    IconButton({ menu = true }, Modifier.size(36.dp)) { Icon(Icons.Default.MoreVert, "Menu") }
                                    DropdownMenu(menu, { menu = false }) {
                                        DropdownMenuItem({ Text("Rename") }, { menu = false; rename = l })
                                        DropdownMenuItem({ Text("Clone") }, {
                                            menu = false
                                            setL(lists + l.copy(id = newId(), name = l.name + " (copy)", fav = false, created = System.currentTimeMillis(), items = l.items.map { it.copy(id = newId(), done = false) }))
                                        })
                                        DropdownMenuItem({ Text("Export list file") }, { menu = false; exportList(ctx, l) })
                                        DropdownMenuItem({ Text("Delete") }, { menu = false; setL(lists - l) })
                                    }
                                }
                            }
                        }
                    }
                    item { Spacer(Modifier.height(72.dp)) }
                }
            } else {
                val k = KINDS[kind]!!
                val mine0 = recs.filter { it.kind == kind }
                val mine = if (kind == "Dest") mine0 else when (S.sort) {
                    0 -> mine0.sortedBy { it.v(k.title).lowercase() }
                    1 -> mine0.sortedByDescending { it.v(k.title).lowercase() }
                    else -> mine0
                }
                val groups: List<Pair<String, List<Rec>>> = if (kind == "Dest") when (mode) {
                    0 -> mine.sortedBy { it.v("month").ifBlank { "9999" } }.groupBy { ym(it.v("month")).ifBlank { "Unscheduled" } }.toList()
                    1 -> mine.sortedBy { it.v("country").lowercase() }.groupBy { it.v("country").ifBlank { "No country" } }.toList()
                    else -> listOf("" to mine)
                } else listOf("" to mine)
                LazyColumn(Modifier.padding(pad).padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(if (S.compact) 4.dp else 8.dp)) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (kind == "Dest") Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("Timeline", "By country", "Cards").forEachIndexed { i, t -> FilterChip(mode == i, { mode = i }, { Text(t, fontSize = 12.sp) }) }
                            }
                            if (kind == "Wish") Text("Total estimated: " + money(mine.sumOf { num(it.v("price")) }), style = MaterialTheme.typography.titleSmall)
                            if (kind == "Asset") {
                                Text("Total cost " + money(mine.sumOf { num(it.v("cost")) }) + " · Total value " + money(mine.sumOf { num(it.v("value")) }), style = MaterialTheme.typography.titleSmall)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton({ exportCsv(ctx, mine) }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)) { Text("Export CSV") }
                                    OutlinedButton({ printAssets(ctx, mine) }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)) { Text("Print / PDF") }
                                }
                            }
                        }
                    }
                    if (mine.isEmpty()) item { Text("Nothing here yet. Tap + to add.") }
                    groups.forEach { (g, rs) ->
                        if (g.isNotEmpty()) item { Text(g, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary) }
                        items(rs, key = { it.id }) { r -> RecCard(r, k) { onEdit(r.id) } }
                    }
                    item { Spacer(Modifier.height(72.dp)) }
                }
            }
        }
        if (showNew) {
            var n by remember { mutableStateOf("") }
            AlertDialog(onDismissRequest = { showNew = false }, title = { Text("New $name list") },
                text = { OutlinedTextField(n, { n = it }, label = { Text("Name") }, singleLine = true) },
                confirmButton = { TextButton({ if (n.isNotBlank()) { val nl = NoteList(name = n.trim(), type = name); setL(lists + nl); showNew = false; onOpen(nl.id) } }) { Text("Create") } },
                dismissButton = { TextButton({ showNew = false }) { Text("Cancel") } })
        }
        rename?.let { target ->
            var n by remember { mutableStateOf(target.name) }
            AlertDialog(onDismissRequest = { rename = null }, title = { Text("Rename list") },
                text = { OutlinedTextField(n, { n = it }, singleLine = true) },
                confirmButton = { TextButton({ if (n.isNotBlank()) { setL(lists.map { if (it.id == target.id) it.copy(name = n.trim()) else it }); rename = null } }) { Text("Save") } },
                dismissButton = { TextButton({ rename = null }) { Text("Cancel") } })
        }
    }
}

@Composable fun RecCard(r: Rec, k: Kind, onClick: () -> Unit) {
    val S = LocalS.current
    Card(Modifier.fillMaxWidth().clickable { onClick() }, colors = cardCol()) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = if (S.compact) 5.dp else 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BmpThumb(r.files.firstOrNull { isImg(it) }, if (S.compact) 40.dp else 56.dp, k.icon)
            Column(Modifier.weight(1f)) {
                Text(r.v(k.title).ifBlank { "(untitled)" }, maxLines = 1, style = MaterialTheme.typography.bodyLarge)
                Text(k.sub(r), maxLines = 1, style = MaterialTheme.typography.bodySmall)
            }
            if (r.files.isNotEmpty()) Text("📎${r.files.size}", fontSize = 12.sp)
        }
    }
}

@Composable fun Choice(label: String, value: String, opts: List<Pair<String, String>>, onPick: (String) -> Unit) {
    var m by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ m = true }, Modifier.fillMaxWidth()) { Text("$label: ${opts.find { it.first == value }?.second ?: "—"}") }
        DropdownMenu(m, { m = false }) { opts.forEach { (k, n) -> DropdownMenuItem({ Text(n) }, { m = false; onPick(k) }) } }
    }
}

@Composable fun MonthField(label: String, value: String, onPick: (String) -> Unit) {
    val y = value.substringBefore('-'); val m = value.substringAfter('-', "")
    val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec").mapIndexed { i, n -> String.format(Locale.US, "%02d", i + 1) to n }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(y, { ny -> val c = ny.filter { it.isDigit() }.take(4); onPick(if (c.isEmpty() && m.isEmpty()) "" else "$c-$m") },
            Modifier.weight(1f), label = { Text("$label – year") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        Box(Modifier.weight(1f)) { Choice("Month", m, months) { onPick("$y-$it") } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun RecForm(r: Rec, lists: List<NoteList>, onChange: (Rec) -> Unit, onBack: () -> Unit, onDelete: () -> Unit, onOpenList: (String) -> Unit) {
    val k = KINDS[r.kind]!!; val ctx = LocalContext.current
    val (takePhoto, _) = rememberAttach(r.files) { onChange(r.copy(files = it)) }
    fun set(key: String, v: String) = onChange(r.copy(f = r.f + (key to v)))
    Scaffold(topBar = {
        TopAppBar(colors = TopAppBarDefaults.topAppBarColors(containerColor = headerColor(k.tab), titleContentColor = Color.White, navigationIconContentColor = Color.White, actionIconContentColor = Color.White),
            title = { Text(k.tab) },
            navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            actions = { IconButton(onDelete) { Icon(Icons.Default.Delete, "Delete") } })
    }) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            k.fields.forEach { fd ->
                val v = r.v(fd.key)
                when (fd.t) {
                    FT.Choice -> Choice(fd.label, v, fd.opts.map { it to it }) { set(fd.key, it) }
                    FT.Month -> MonthField(fd.label, v) { set(fd.key, it) }
                    FT.Link -> {
                        Choice(fd.label, v, listOf("" to "None") + lists.filter { it.type == "Packing" }.map { it.id to it.name }) { set(fd.key, it) }
                        if (lists.any { it.id == v }) TextButton({ onOpenList(v) }) { Text("Open packing list →") }
                    }
                    else -> {
                        OutlinedTextField(v, { nv -> set(fd.key, clamp(nv, fd)) }, Modifier.fillMaxWidth(), label = { Text(fd.label) },
                            singleLine = fd.t != FT.Multi, minLines = if (fd.t == FT.Multi) 3 else 1,
                            keyboardOptions = KeyboardOptions(keyboardType = when (fd.t) { FT.Num -> KeyboardType.Decimal; FT.Url -> KeyboardType.Uri; else -> KeyboardType.Text }),
                            supportingText = { Text(if (fd.lines > 0) "${v.lines().count { x -> x.isNotBlank() }}/${fd.lines}" else if (fd.t == FT.Multi) "${v.length}/${fd.max}" else "") })
                        if (fd.t == FT.Url && v.isNotBlank()) TextButton({ openUrl(ctx, v.trim()) }) { Text("Open link") }
                        if (fd.key == "urls") Row(Modifier.horizontalScroll(rememberScrollState())) {
                            v.lines().filter { x -> x.isNotBlank() }.forEach { u ->
                                AssistChip({ openUrl(ctx, u.trim()) }, { Text(u.trim().removePrefix("https://").removePrefix("http://").take(24), maxLines = 1) }, modifier = Modifier.padding(end = 4.dp))
                            }
                        }
                    }
                }
            }
            if (r.kind == "Dest") WeatherSection(r, onChange)
            var dlg by remember { mutableStateOf(false) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ takePhoto() }) { Text("📷 Photo") }
                OutlinedButton({ dlg = true }) { Text("📎 Files" + if (r.files.isEmpty()) "" else " (${r.files.size})") }
            }
            if (dlg) AttachDialog(r.v(k.title), r.files, { onChange(r.copy(files = it)) }, null, null) { dlg = false }
            Spacer(Modifier.height(24.dp))
        }
    }
}

// ---------- Global search ----------
fun hits(q: String, hay: String): Boolean {
    val h = hay.lowercase()
    return q.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }.all { it in h }
}
fun itemHay(i: Item) = listOf(i.title, i.qty, i.price, i.due).joinToString(" ")
fun listHay(l: NoteList) = (listOf(l.name, l.type) + l.items.map { itemHay(it) }).joinToString(" ")
fun recHay(r: Rec) = (listOf(KINDS[r.kind]!!.tab) + r.f.filterKeys { it != "wx" }.values + fileNames(r)).joinToString(" ")

@Composable fun SearchResults(pad: PaddingValues, q: String, lists: List<NoteList>, recs: List<Rec>, onOpen: (String) -> Unit, onEdit: (String) -> Unit) {
    val ls = lists.filter { hits(q, listHay(it)) }
    val rs = recs.filter { hits(q, recHay(it)) }
    LazyColumn(Modifier.padding(pad).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (ls.isEmpty() && rs.isEmpty()) item { Text("No results for \"$q\"") }
        if (ls.isNotEmpty()) item { Text("Lists (${ls.size})", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary) }
        items(ls, key = { "l" + it.id }) { l ->
            val m = l.items.filter { hits(q, itemHay(it)) }.take(3).joinToString(", ") { it.title.ifBlank { "(blank)" } }
            Card(Modifier.fillMaxWidth().clickable { onOpen(l.id) }, colors = cardCol()) {
                Column(Modifier.padding(10.dp)) {
                    Text(l.name, style = MaterialTheme.typography.titleMedium)
                    Text(dot(l.type, m), maxLines = 2, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        KINDS.forEach { (key, k) ->
            val g = rs.filter { it.kind == key }
            if (g.isNotEmpty()) {
                item { Text("${k.tab} (${g.size})", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary) }
                items(g, key = { it.id }) { r -> RecCard(r, k) { onEdit(r.id) } }
            }
        }
    }
}
