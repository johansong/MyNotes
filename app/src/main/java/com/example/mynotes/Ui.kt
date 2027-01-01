package com.example.mynotes

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ---------- Colour palettes per category (light and dark mode) ----------
class Pal(val header: Long, val bg: Long, val card: Long, val accent: Long, val dot: Long, val dark: Boolean)
val PALS = mapOf(
    "Grocery" to Pal(0xFF2E7D32, 0xFFF1F8E9, 0xFFC8E6C9, 0xFF2E7D32, 0xFF66BB6A, false),
    "To-do" to Pal(0xFFEF6C00, 0xFFFFF3E0, 0xFFFFE0B2, 0xFFEF6C00, 0xFFFFA726, false),
    "Packing" to Pal(0xFF1565C0, 0xFFE3F2FD, 0xFFBBDEFB, 0xFF1565C0, 0xFF42A5F5, false),
    "Itinerary" to Pal(0xFF6A1B9A, 0xFFF3E5F5, 0xFFE1BEE7, 0xFF6A1B9A, 0xFFAB47BC, false),
    "Wish List" to Pal(0xFF303030, 0xFF424242, 0xFF595959, 0xFFBDBDBD, 0xFF9E9E9E, true),
    "Destinations" to Pal(0xFF0A1A44, 0xFF10295F, 0xFF1C3D85, 0xFF90CAF9, 0xFF1A3A8F, true),
    "Assets" to Pal(0xFF000000, 0xFF121212, 0xFF262626, 0xFFFFD54F, 0xFF000000, true)
)
fun scheme(n: String, dark: Boolean = false): ColorScheme {
    val p = PALS[n]!!; val night = p.dark || dark; val h = Color(p.header); val base0 = Color(0xFF101010)
    val bg = if (!p.dark && dark) lerp(base0, h, .18f) else Color(p.bg)
    val card = if (!p.dark && dark) lerp(base0, h, .34f) else Color(p.card)
    val acc = if (!p.dark && dark) lerp(h, Color.White, .55f) else Color(p.accent)
    val on = if (night) Color.White else Color(0xFF1B1B1B)
    val base = if (night) darkColorScheme() else lightColorScheme()
    return base.copy(primary = acc, onPrimary = if (night) Color.Black else Color.White, background = bg, onBackground = on,
        surface = bg, onSurface = on, surfaceVariant = card, onSurfaceVariant = on, primaryContainer = card, onPrimaryContainer = on,
        secondaryContainer = card, onSecondaryContainer = on, outline = on.copy(alpha = .5f), outlineVariant = on.copy(alpha = .3f))
}
@Composable fun themeScheme(n: String) = scheme(n, LocalS.current.dark)
@Composable fun headerColor(n: String): Color {
    val p = PALS[n]!!; val h = Color(p.header)
    return if (LocalS.current.dark && !p.dark) lerp(Color(0xFF101010), h, .6f) else h
}
@Composable fun cardCol() = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurfaceVariant)

// ---------- Attachments ----------
fun dispName(p: String) = p.substringAfterLast('/').substringAfter('_')
fun newPhotoFile(c: Context): File {
    val base = SimpleDateFormat("yy-MM-dd-HH-mm-ss", Locale.US).format(Date())
    var f = File(attDir(c), "$base.jpg"); var n = 1
    while (f.exists()) { f = File(attDir(c), "$base-$n.jpg"); n++ }
    return f
}
@Composable fun rememberAttach(files: List<String>, onFiles: (List<String>) -> Unit): Pair<() -> Unit, () -> Unit> {
    val ctx = LocalContext.current
    var cf by remember { mutableStateOf<File?>(null) }
    val cam = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) cf?.let { onFiles(files + it.absolutePath) } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u -> if (u != null) onFiles(files + importFile(ctx, u)) }
    return Pair({ val f = newPhotoFile(ctx); cf = f; cam.launch(uriFor(ctx, f)) }, { pick.launch("*/*") })
}
@Composable fun BmpThumb(p: String?, size: Dp, icon: String) {
    val bmp = remember(p) { p?.let { BitmapFactory.decodeFile(it, BitmapFactory.Options().apply { inSampleSize = 8 })?.asImageBitmap() } }
    Box(Modifier.size(size).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.background.copy(alpha = .6f)), contentAlignment = Alignment.Center) {
        if (bmp != null) Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Text(icon)
    }
}
@Composable fun AttachDialog(title: String, files: List<String>, onFiles: (List<String>) -> Unit, onDelete: (() -> Unit)?, onCalendar: (() -> Unit)?, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val (takePhoto, pickFile) = rememberAttach(files, onFiles)
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title.ifBlank { "Attachments" }, maxLines = 1) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(takePhoto) { Text("📷 Photo") }
                    OutlinedButton(pickFile) { Text("📎 File") }
                }
                if (files.isEmpty()) Text("No attachments yet")
                files.forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BmpThumb(p.takeIf { isImg(it) }, 40.dp, "📄")
                        TextButton({ openFile(ctx, p) }, Modifier.weight(1f)) { Text(dispName(p), maxLines = 1) }
                        IconButton({ onFiles(files - p) }) { Icon(Icons.Default.Close, "Remove") }
                    }
                }
                if (onCalendar != null) OutlinedButton({ onCalendar() }) { Text("📆 Add to calendar") }
                if (onDelete != null) TextButton({ onDelete(); onDismiss() }) { Text("Delete this item", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Close") } })
}

// ---------- Compact inputs ----------
@Composable fun CField(v: String, on: (String) -> Unit, hint: String, m: Modifier, style: TextStyle, kb: KeyboardType = KeyboardType.Text, max: Int = 200) {
    val line = MaterialTheme.colorScheme.outline
    BasicTextField(v, { on(it.take(max)) }, m, singleLine = true, textStyle = style,
        keyboardOptions = KeyboardOptions(keyboardType = kb), cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
        decorationBox = { inner ->
            Column(Modifier.padding(top = 4.dp)) {
                Box(Modifier.padding(bottom = 3.dp)) { if (v.isEmpty()) Text(hint, style = style.copy(color = line)); inner() }
                Box(Modifier.fillMaxWidth().height(1.dp).background(line.copy(alpha = .4f)))
            }
        })
}
@Composable fun DateBtn(iso: String, hint: String, st: TextStyle, m: Modifier = Modifier, onPick: (String) -> Unit) {
    val ctx = LocalContext.current
    Text(if (iso.isBlank()) hint else fmtDate(iso, true), m.clickable { pickDate(ctx, onPick) }.padding(horizontal = 6.dp, vertical = 6.dp), style = st.copy(fontSize = 13.sp))
}
@Composable fun TimeBtn(t: String, hint: String, st: TextStyle, onPick: (String) -> Unit) {
    val ctx = LocalContext.current
    Text(t.ifBlank { hint }, Modifier.clickable { pickTime(ctx, onPick) }.padding(horizontal = 4.dp, vertical = 6.dp), style = st.copy(fontSize = 13.sp))
}

// ---------- List screen ----------
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun ListScreen(l: NoteList, onBack: () -> Unit, onChange: (NoteList) -> Unit) {
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val add: () -> Unit = { onChange(l.copy(items = l.items + Item())) }
    MaterialTheme(colorScheme = themeScheme(l.type)) {
        Scaffold(
            topBar = {
                Row(Modifier.fillMaxWidth().background(headerColor(l.type)).height(44.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onBack, Modifier.size(40.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
                    Text(l.name, Modifier.weight(1f), color = Color.White, maxLines = 1, style = MaterialTheme.typography.titleMedium)
                    IconButton({
                        val send = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, l.asText()) }
                        ctx.startActivity(Intent.createChooser(send, null))
                    }, Modifier.size(40.dp)) { Icon(Icons.Default.Share, "Share as text", tint = Color.White) }
                    Box {
                        IconButton({ menu = true }, Modifier.size(40.dp)) { Icon(Icons.Default.MoreVert, "More", tint = Color.White) }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text("Export list file (for another phone)") }, { menu = false; exportList(ctx, l) })
                            if (l.type == "To-do") DropdownMenuItem({ Text("Calendar file (.ics)") }, { menu = false; exportIcs(ctx, l) })
                            DropdownMenuItem({ Text("Sort items A → Z") }, { menu = false; onChange(l.copy(items = l.items.sortedBy { it.title.lowercase() })) })
                            DropdownMenuItem({ Text("Uncheck all") }, { menu = false; onChange(l.copy(items = l.items.map { it.copy(done = false) })) })
                        }
                    }
                    IconButton(add, Modifier.size(40.dp)) { Icon(Icons.Default.Add, "Add item", tint = Color.White) }
                }
            },
            floatingActionButton = {
                FloatingActionButton(add, containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) { Icon(Icons.Default.Add, "Add item") }
            }
        ) { pad ->
            LazyColumn(Modifier.padding(pad).padding(horizontal = 8.dp)) {
                items(l.items, key = { it.id }) { item ->
                    ItemRow(item, l.type, { n -> onChange(l.copy(items = l.items.map { x -> if (x.id == n.id) n else x })) },
                        { onChange(l.copy(items = l.items - item)) })
                }
                if (l.type == "Grocery") item { Text("Estimated total: ${money(l.total())}", Modifier.padding(12.dp), style = MaterialTheme.typography.titleMedium) }
                item { Spacer(Modifier.height(80.dp)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun ItemRow(i: Item, type: String, onChange: (Item) -> Unit, onDelete: () -> Unit) {
    val ctx = LocalContext.current; val cs = MaterialTheme.colorScheme; val S = LocalS.current
    var dlg by remember { mutableStateOf(false) }
    val (takePhoto, _) = rememberAttach(i.files) { onChange(i.copy(files = it)) }
    val st = TextStyle(fontSize = 15.sp, color = if (i.done) cs.onSurface.copy(alpha = .5f) else cs.onSurface,
        textDecoration = if (i.done) TextDecoration.LineThrough else null)
    val small = st.copy(fontSize = 13.sp)
    val gap = Modifier.width(6.dp)
    val minH = if (S.compact) 38.dp else 54.dp
    fun setX(k: String, v: String) = onChange(i.copy(x = i.x + (k to v)))
    val kind = i.xv("type").ifBlank { "Flight" }
    val indent = Modifier.padding(start = 34.dp)
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = minH), verticalAlignment = Alignment.CenterVertically) {
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                Checkbox(i.done, { onChange(i.copy(done = it)) }, Modifier.padding(end = 4.dp).size(30.dp))
            }
            CField(i.title, { onChange(i.copy(title = it)) }, "Item", Modifier.weight(1f), st)
            when (type) {
                "Grocery" -> {
                    Spacer(gap); CField(i.store, { onChange(i.copy(store = it)) }, "Store", Modifier.width(62.dp), st, max = 30)
                    Spacer(gap); CField(i.qty, { onChange(i.copy(qty = it.filter { c -> c.isDigit() })) }, "Qty", Modifier.width(30.dp), st, KeyboardType.Number, 2)
                    Spacer(gap); CField(i.price, { onChange(i.copy(price = it.filter { c -> c.isDigit() || c == '.' })) }, "Price", Modifier.width(52.dp), st, KeyboardType.Decimal, 8)
                }
                "To-do" -> {
                    DateBtn(i.due, "📅", st) { onChange(i.copy(due = it)) }
                    TimeBtn(i.time, "🕒", st) { onChange(i.copy(time = it)) }
                    CField(i.dur, { onChange(i.copy(dur = it.filter { c -> c.isDigit() })) }, "min", Modifier.width(28.dp), st, KeyboardType.Number, 3)
                }
                "Itinerary" -> Text(if (kind == "Flight") "✈️ Flight" else "🏨 Hotel",
                    Modifier.padding(start = 6.dp).clip(RoundedCornerShape(10.dp)).background(cs.surfaceVariant)
                        .clickable { setX("type", if (kind == "Flight") "Hotel" else "Flight") }.padding(horizontal = 8.dp, vertical = 3.dp), fontSize = 12.sp, color = cs.onSurface)
                else -> { Spacer(gap); CField(i.qty, { onChange(i.copy(qty = it.filter { c -> c.isDigit() })) }, "Qty", Modifier.width(32.dp), st, KeyboardType.Number, 2) }
            }
            Text("📷", Modifier.clickable { takePhoto() }.padding(horizontal = 5.dp, vertical = 6.dp), fontSize = 16.sp)
            Text(if (i.files.isEmpty()) "📎" else "📎${i.files.size}", Modifier.clickable { dlg = true }.padding(horizontal = 5.dp, vertical = 6.dp), fontSize = 16.sp)
        }
        if (type == "Itinerary") {
            if (kind == "Flight") {
                Row(indent.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    CField(i.xv("dep"), { setX("dep", it) }, "From (airport / city)", Modifier.weight(1f), small)
                    DateBtn(i.xv("depD"), "📅 dep.", st) { setX("depD", it) }
                    TimeBtn(i.xv("depT"), "🕒", st) { setX("depT", it) }
                }
                Row(indent.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    CField(i.xv("arr"), { setX("arr", it) }, "To (airport / city)", Modifier.weight(1f), small)
                    DateBtn(i.xv("arrD"), "📅 arr.", st) { setX("arrD", it) }
                    TimeBtn(i.xv("arrT"), "🕒", st) { setX("arrT", it) }
                }
                CField(i.xv("dur"), { setX("dur", it) }, "Flight duration (e.g. 2h 30m)", indent.fillMaxWidth().padding(bottom = 4.dp), small, max = 20)
            } else {
                CField(i.xv("hotel"), { setX("hotel", it) }, "Hotel", indent.fillMaxWidth(), small)
                Row(indent.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("In:", style = small); DateBtn(i.xv("cin"), "Check-in", st) { setX("cin", it) }
                    Spacer(Modifier.width(12.dp))
                    Text("Out:", style = small); DateBtn(i.xv("cout"), "Check-out", st) { setX("cout", it) }
                }
                CField(i.xv("transfer"), { setX("transfer", it) }, "Transfer details (max 100)", indent.fillMaxWidth().padding(bottom = 4.dp), small, max = 100)
            }
        }
    }
    if (dlg) AttachDialog(i.title, i.files, { onChange(i.copy(files = it)) }, onDelete, if (type == "To-do") ({ addToCalendar(ctx, i) }) else null) { dlg = false }
}
