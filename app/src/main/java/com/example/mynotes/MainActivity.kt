package com.example.mynotes

import android.app.DatePickerDialog
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.Locale
import java.util.UUID

// ---------- Data ----------
fun newId() = UUID.randomUUID().toString()
data class Item(val id: String = newId(), val title: String = "", val done: Boolean = false,
                val qty: String = "", val price: String = "", val due: String = "",
                val files: List<String> = emptyList(), val store: String = "", val time: String = "", val dur: String = "",
                val x: Map<String, String> = emptyMap()) { fun xv(k: String) = x[k] ?: "" }
data class NoteList(val id: String = newId(), val name: String, val type: String, val items: List<Item> = emptyList(),
                    val fav: Boolean = false, val created: Long = System.currentTimeMillis())
val TYPES = listOf("Grocery", "To-do", "Packing", "Itinerary")

object Store {
    private fun f(c: Context) = File(c.filesDir, "lists.json")
    fun toJson(n: NoteList, export: Boolean = false): JSONObject {
        val ia = JSONArray()
        n.items.forEach { i ->
            val x = JSONObject(); i.x.forEach { (k, v) -> x.put(k, v) }
            ia.put(JSONObject().put("id", i.id).put("title", i.title).put("done", i.done).put("qty", i.qty).put("price", i.price)
                .put("due", i.due).put("store", i.store).put("time", i.time).put("dur", i.dur).put("x", x)
                .put("files", JSONArray(if (export) i.files.map { File(it).name } else i.files)))
        }
        return JSONObject().put("id", n.id).put("name", n.name).put("type", n.type).put("fav", n.fav).put("created", n.created).put("items", ia)
    }
    fun fromJson(o: JSONObject, map: (String) -> String = { it }): NoteList {
        val ia = o.getJSONArray("items")
        val items = (0 until ia.length()).map { j ->
            val x = ia.getJSONObject(j); val fa = x.getJSONArray("files"); val xo = x.optJSONObject("x")
            val xm = if (xo == null) emptyMap<String, String>() else xo.keys().asSequence().associateWith { xo.getString(it) }
            Item(x.getString("id"), x.getString("title"), x.getBoolean("done"), x.getString("qty"), x.getString("price"), x.getString("due"),
                (0 until fa.length()).map { map(fa.getString(it)) }, x.optString("store"), x.optString("time"), x.optString("dur"), xm)
        }
        return NoteList(o.getString("id"), o.getString("name"), o.getString("type"), items, o.optBoolean("fav"), o.optLong("created", System.currentTimeMillis()))
    }
    fun save(c: Context, l: List<NoteList>) { val a = JSONArray(); l.forEach { a.put(toJson(it)) }; f(c).writeText(a.toString()) }
    fun load(c: Context): List<NoteList> {
        val file = f(c); if (!file.exists()) return emptyList()
        val a = JSONArray(file.readText())
        return (0 until a.length()).map { fromJson(a.getJSONObject(it)) }
    }
}

fun NoteList.total() = items.sumOf { (it.qty.toDoubleOrNull() ?: 1.0) * (it.price.toDoubleOrNull() ?: 0.0) }
fun NoteList.asText(): String = buildString {
    appendLine("${if (fav) "★ " else ""}$name ($type)")
    items.forEach { i ->
        append(if (i.done) "☑ " else "☐ "); append(i.title)
        when (type) {
            "Grocery" -> {
                if (i.store.isNotBlank()) append(" @${i.store}")
                if (i.qty.isNotBlank()) append(" x${i.qty}")
                if (i.price.isNotBlank()) append(" – ${Fmt.cur} ${i.price}")
            }
            "To-do" -> if (i.due.isNotBlank()) append(" (${fmtDate(i.due)}${if (i.time.isNotBlank()) " " + i.time else ""}${if (i.dur.isNotBlank()) ", ${i.dur} min" else ""})")
            "Itinerary" -> append(" – " + itinText(i))
            else -> if (i.qty.isNotBlank()) append(" x${i.qty}")
        }
        appendLine()
    }
    if (type == "Grocery") append("Estimated total: ${money(total())}")
}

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
    c.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(u, c.contentResolver.getType(u) ?: "*/*")
        .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION))
}
fun pickDate(c: Context, onPick: (String) -> Unit) {
    val k = Calendar.getInstance()
    DatePickerDialog(c, { _, y, m, d -> onPick(String.format(Locale.US, "%04d-%02d-%02d", y, m + 1, d)) },
        k[Calendar.YEAR], k[Calendar.MONTH], k[Calendar.DAY_OF_MONTH]).show()
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { App() } }
    }
}
