package com.example.mynotes

import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.UUID

// ---------- Data ----------
fun newId() = UUID.randomUUID().toString()
data class Item(val id: String = newId(), val title: String = "", val done: Boolean = false,
                val qty: String = "", val price: String = "", val due: String = "",
                val files: List<String> = emptyList())
data class NoteList(val id: String = newId(), val name: String, val type: String, val items: List<Item> = emptyList())
val TYPES = listOf("Grocery", "To-do", "Packing", "Itinerary")

object Store {
    private fun f(c: Context) = File(c.filesDir, "lists.json")
    fun save(c: Context, l: List<NoteList>) {
        val a = JSONArray()
        l.forEach { n ->
            val ia = JSONArray()
            n.items.forEach { i ->
                ia.put(JSONObject().put("id", i.id).put("title", i.title).put("done", i.done)
                    .put("qty", i.qty).put("price", i.price).put("due", i.due).put("files", JSONArray(i.files)))
            }
            a.put(JSONObject().put("id", n.id).put("name", n.name).put("type", n.type).put("items", ia))
        }
        f(c).writeText(a.toString())
    }
    fun load(c: Context): List<NoteList> {
        val file = f(c); if (!file.exists()) return emptyList()
        val a = JSONArray(file.readText())
        return (0 until a.length()).map { k ->
            val o = a.getJSONObject(k); val ia = o.getJSONArray("items")
            NoteList(o.getString("id"), o.getString("name"), o.getString("type"),
                (0 until ia.length()).map { j ->
                    val x = ia.getJSONObject(j); val fa = x.getJSONArray("files")
                    Item(x.getString("id"), x.getString("title"), x.getBoolean("done"), x.getString("qty"),
                        x.getString("price"), x.getString("due"), (0 until fa.length()).map { fa.getString(it) })
                })
        }
    }
}

fun NoteList.asText(): String = buildString {
    appendLine("$name ($type)")
    items.forEach { i ->
        append(if (i.done) "☑ " else "☐ "); append(i.title)
        if (i.qty.isNotBlank()) append(if (type == "Itinerary") " – ${i.qty}" else " x${i.qty}")
        if (i.price.isNotBlank()) append(" – ${i.price}")
        if (i.due.isNotBlank()) append(" (${i.due})")
        appendLine()
    }
    if (type == "Grocery") append("Estimated total: %.2f".format(total()))
}
fun NoteList.total() = items.sumOf { (it.qty.toDoubleOrNull() ?: 1.0) * (it.price.toDoubleOrNull() ?: 0.0) }

// ---------- Files ----------
fun attDir(c: Context) = File(c.filesDir, "att").apply { mkdirs() }
fun uriFor(c: Context, f: File): Uri = FileProvider.getUriForFile(c, "${c.packageName}.fileprovider", f)
fun importFile(c: Context, u: Uri): String {
    val name = c.contentResolver.query(u, null, null, null, null)?.use {
        if (it.moveToFirst()) { val i = it.getColumnIndex(OpenableColumns.DISPLAY_NAME); if (i >= 0) it.getString(i) else null } else null
    } ?: "file"
    val f = File(attDir(c), "${System.currentTimeMillis()}_$name")
    c.contentResolver.openInputStream(u)?.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
    return f.absolutePath
}
fun openFile(c: Context, p: String) = runCatching {
    val u = uriFor(c, File(p))
    c.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u, c.contentResolver.getType(u) ?: "*/*")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
}
fun pickDate(c: Context, onPick: (String) -> Unit) {
    val k = Calendar.getInstance()
    DatePickerDialog(c, { _, y, m, d -> onPick("%04d-%02d-%02d".format(y, m + 1, d)) },
        k[Calendar.YEAR], k[Calendar.MONTH], k[Calendar.DAY_OF_MONTH]).show()
}

// ---------- UI ----------
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { App() } }
    }
}

@Composable fun App() {
    val ctx = LocalContext.current
    var lists by remember { mutableStateOf(Store.load(ctx)) }
    var open by remember { mutableStateOf<String?>(null) }
    val commit: (List<NoteList>) -> Unit = { lists = it; Store.save(ctx, it) }
    val cur = lists.find { it.id == open }
    BackHandler(cur != null) { open = null }
    if (cur == null) Home(lists, { open = it }, commit)
    else ListScreen(cur, { open = null }) { u -> commit(lists.map { if (it.id == u.id) u else it }) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Home(lists: List<NoteList>, onOpen: (String) -> Unit, onChange: (List<NoteList>) -> Unit) {
    var showNew by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf<NoteList?>(null) }
    Scaffold(topBar = { TopAppBar(title = { Text("My Lists") }) },
        floatingActionButton = { FloatingActionButton({ showNew = true }) { Icon(Icons.Default.Add, "New list") } }) { pad ->
        LazyColumn(Modifier.padding(pad).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(lists, key = { it.id }) { l ->
                var menu by remember { mutableStateOf(false) }
                Card(Modifier.fillMaxWidth().clickable { onOpen(l.id) }) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(l.name, style = MaterialTheme.typography.titleMedium)
                            Text("${l.type} · ${l.items.count { it.done }}/${l.items.size} done")
                        }
                        Box {
                            IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "Menu") }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem({ Text("Rename") }, { menu = false; rename = l })
                                DropdownMenuItem({ Text("Clone") }, {
                                    menu = false
                                    onChange(lists + l.copy(id = newId(), name = l.name + " (copy)",
                                        items = l.items.map { it.copy(id = newId(), done = false) }))
                                })
                                DropdownMenuItem({ Text("Delete") }, { menu = false; onChange(lists - l) })
                            }
                        }
                    }
                }
            }
        }
    }
    if (showNew) {
        var name by remember { mutableStateOf("") }
        var type by remember { mutableStateOf(TYPES[0]) }
        AlertDialog(onDismissRequest = { showNew = false }, title = { Text("New list") },
            text = {
                Column {
                    OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                    TYPES.forEach { t ->
                        Row(Modifier.fillMaxWidth().clickable { type = t }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(type == t, { type = t }); Text(t)
                        }
                    }
                }
            },
            confirmButton = { TextButton({ if (name.isNotBlank()) { onChange(lists + NoteList(name = name.trim(), type = type)); showNew = false } }) { Text("Create") } },
            dismissButton = { TextButton({ showNew = false }) { Text("Cancel") } })
    }
    rename?.let { target ->
        var name by remember { mutableStateOf(target.name) }
        AlertDialog(onDismissRequest = { rename = null }, title = { Text("Rename list") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = { TextButton({ if (name.isNotBlank()) { onChange(lists.map { if (it.id == target.id) it.copy(name = name.trim()) else it }); rename = null } }) { Text("Save") } },
            dismissButton = { TextButton({ rename = null }) { Text("Cancel") } })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun ListScreen(l: NoteList, onBack: () -> Unit, onChange: (NoteList) -> Unit) {
    val ctx = LocalContext.current
    Scaffold(
        topBar = {
            TopAppBar(title = { Text(l.name) },
                navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton({
                        val send = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, l.asText()) }
                        ctx.startActivity(Intent.createChooser(send, null))
                    }) { Icon(Icons.Default.Share, "Share") }
                })
        },
        floatingActionButton = { FloatingActionButton({ onChange(l.copy(items = l.items + Item())) }) { Icon(Icons.Default.Add, "Add item") } }
    ) { pad ->
        LazyColumn(Modifier.padding(pad).padding(horizontal = 8.dp)) {
            items(l.items, key = { it.id }) { item ->
                ItemRow(item, l.type, { n -> onChange(l.copy(items = l.items.map { x -> if (x.id == n.id) n else x })) },
                    { onChange(l.copy(items = l.items - item)) })
            }
            if (l.type == "Grocery") item { Text("Estimated total: %.2f".format(l.total()), Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium) }
            item { Spacer(Modifier.height(80.dp)) }
        }
    }
}

@Composable fun small(label: String, v: String, m: Modifier, on: (String) -> Unit) =
    OutlinedTextField(v, on, m, label = { Text(label) }, singleLine = true)

@Composable fun ItemRow(i: Item, type: String, onChange: (Item) -> Unit, onDelete: () -> Unit) {
    val ctx = LocalContext.current
    var camFile by remember { mutableStateOf<File?>(null) }
    val cam = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) camFile?.let { onChange(i.copy(files = i.files + it.absolutePath)) }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null) onChange(i.copy(files = i.files + importFile(ctx, u)))
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(i.done, { onChange(i.copy(done = it)) })
            OutlinedTextField(i.title, { onChange(i.copy(title = it)) }, Modifier.weight(1f), singleLine = true,
                placeholder = { Text("Item") },
                textStyle = LocalTextStyle.current.copy(textDecoration = if (i.done) TextDecoration.LineThrough else null))
            IconButton(onDelete) { Icon(Icons.Default.Delete, "Delete") }
        }
        Row(Modifier.padding(start = 48.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            val dueBtn = @Composable { TextButton({ pickDate(ctx) { onChange(i.copy(due = it)) } }) { Text(if (i.due.isBlank()) "Date" else i.due) } }
            when (type) {
                "Grocery" -> { small("Qty", i.qty, Modifier.weight(1f)) { onChange(i.copy(qty = it)) }
                               small("Price", i.price, Modifier.weight(1f)) { onChange(i.copy(price = it)) } }
                "To-do" -> dueBtn()
                "Itinerary" -> { small("Details", i.qty, Modifier.weight(1f)) { onChange(i.copy(qty = it)) }; dueBtn() }
                else -> small("Qty", i.qty, Modifier.weight(1f)) { onChange(i.copy(qty = it)) }
            }
        }
        Row(Modifier.padding(start = 48.dp).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ val f = File(attDir(ctx), "${System.currentTimeMillis()}_photo.jpg"); camFile = f; cam.launch(uriFor(ctx, f)) }) { Text("📷 Photo") }
            TextButton({ pick.launch("*/*") }) { Text("📎 File") }
            i.files.forEach { p ->
                AssistChip({ openFile(ctx, p) }, { Text(p.substringAfterLast('/').substringAfter('_'), maxLines = 1) },
                    modifier = Modifier.padding(end = 4.dp))
            }
        }
    }
}
