package com.example.mynotes

import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.CalendarContract
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.Month
import java.time.Year
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

fun toast(c: Context, s: String) = Toast.makeText(c, s, Toast.LENGTH_SHORT).show()
fun pickTime(c: Context, onPick: (String) -> Unit) {
    TimePickerDialog(c, { _, h, m -> onPick(String.format(Locale.US, "%02d:%02d", h, m)) }, 9, 0, android.text.format.DateFormat.is24HourFormat(c)).show()
}
fun shareFile(c: Context, f: File, mime: String) {
    c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
        type = mime; putExtra(Intent.EXTRA_STREAM, uriFor(c, f)); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }, null))
}

// ---------- Itinerary text ----------
fun itinText(i: Item): String =
    if (i.xv("type").ifBlank { "Flight" } == "Flight")
        "Flight: ${i.xv("dep")} ${fmtDate(i.xv("depD"))} ${i.xv("depT")} → ${i.xv("arr")} ${fmtDate(i.xv("arrD"))} ${i.xv("arrT")}${if (i.xv("dur").isNotBlank()) " (${i.xv("dur")})" else ""}".replace(Regex("\\s+"), " ")
    else "Hotel: ${i.xv("hotel")}, ${fmtDate(i.xv("cin"))} → ${fmtDate(i.xv("cout"))}${if (i.xv("transfer").isNotBlank()) ", transfer: ${i.xv("transfer")}" else ""}"

// ---------- Calendar (To-do) ----------
fun startMillis(i: Item): Pair<Long, Boolean>? = runCatching {
    if (i.due.isBlank()) return@runCatching null
    val d = LocalDate.parse(i.due); val z = Fmt.tz.toZoneId()
    if (i.time.isBlank()) d.atStartOfDay(z).toInstant().toEpochMilli() to true
    else d.atTime(LocalTime.parse(i.time)).atZone(z).toInstant().toEpochMilli() to false
}.getOrNull()
fun addToCalendar(c: Context, i: Item) {
    val (st, all) = startMillis(i) ?: run { toast(c, "Set a date first"); return }
    val end = if (all) st + 86400000L else st + (i.dur.toLongOrNull() ?: 60L) * 60000L
    runCatching {
        c.startActivity(Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, i.title).putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, st)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end).putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, all)
            .putExtra(CalendarContract.Events.EVENT_TIMEZONE, Fmt.tz.id))
    }.onFailure { toast(c, "No calendar app found") }
}
fun exportIcs(c: Context, l: NoteList) {
    val f = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
    val sb = StringBuilder("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//MyNotes//EN\r\n")
    var n = 0
    l.items.forEach { i ->
        val (st, all) = startMillis(i) ?: return@forEach
        n++
        sb.append("BEGIN:VEVENT\r\nUID:${i.id}@mynotes\r\nDTSTAMP:${f.format(Instant.now().atZone(ZoneOffset.UTC))}\r\n")
        if (all) sb.append("DTSTART;VALUE=DATE:${LocalDate.parse(i.due).format(DateTimeFormatter.BASIC_ISO_DATE)}\r\n")
        else {
            val e = st + (i.dur.toLongOrNull() ?: 60L) * 60000L
            sb.append("DTSTART:${f.format(Instant.ofEpochMilli(st).atZone(ZoneOffset.UTC))}\r\nDTEND:${f.format(Instant.ofEpochMilli(e).atZone(ZoneOffset.UTC))}\r\n")
        }
        sb.append("SUMMARY:${i.title.replace(",", "\\,")}\r\nEND:VEVENT\r\n")
    }
    if (n == 0) { toast(c, "No items with a date"); return }
    sb.append("END:VCALENDAR\r\n")
    val file = File(c.cacheDir, "todo.ics"); file.writeText(sb.toString())
    shareFile(c, file, "text/calendar")
}

// ---------- Export / import a list between phones ----------
fun exportList(c: Context, l: NoteList) {
    val f = File(c.cacheDir, l.name.replace(Regex("[^A-Za-z0-9 _-]"), "_") + ".mynotes")
    ZipOutputStream(f.outputStream()).use { z ->
        z.putNextEntry(ZipEntry("list.json")); z.write(Store.toJson(l, true).toString().toByteArray()); z.closeEntry()
        l.items.flatMap { it.files }.distinct().forEach { p ->
            val s = File(p)
            if (s.exists()) { z.putNextEntry(ZipEntry("att/" + s.name)); s.inputStream().use { it.copyTo(z) }; z.closeEntry() }
        }
    }
    shareFile(c, f, "application/octet-stream")
}
fun importList(c: Context, u: android.net.Uri): NoteList? = runCatching {
    var json: String? = null
    val att = mutableMapOf<String, File>()
    ZipInputStream(c.contentResolver.openInputStream(u)!!).use { z ->
        var e = z.nextEntry
        while (e != null) {
            if (e.name == "list.json") json = z.readBytes().toString(Charsets.UTF_8)
            else if (e.name.startsWith("att/")) {
                val n = e.name.removePrefix("att/"); var t = File(attDir(c), n)
                if (t.exists()) t = File(attDir(c), "${System.currentTimeMillis()}_$n")
                t.outputStream().use { o -> z.copyTo(o) }; att[n] = t
            }
            z.closeEntry(); e = z.nextEntry
        }
    }
    val l = Store.fromJson(JSONObject(json!!)) { att[it]?.absolutePath ?: it }
    l.copy(id = newId(), items = l.items.map { it.copy(id = newId()) }, created = System.currentTimeMillis())
}.getOrNull()

// ---------- Weather (Open-Meteo, no API key) ----------
fun online(c: Context): Boolean {
    val cm = c.getSystemService(ConnectivityManager::class.java) ?: return false
    val cap = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
    return cap.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && cap.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}
fun httpGet(u: String): JSONObject {
    val c = URL(u).openConnection() as HttpURLConnection
    c.connectTimeout = 10000; c.readTimeout = 15000
    return try { JSONObject(c.inputStream.bufferedReader().readText()) } finally { c.disconnect() }
}
fun avgOf(a: JSONArray): Double = (0 until a.length()).map { a.optDouble(it, Double.NaN) }.filter { !it.isNaN() }.let { if (it.isEmpty()) -999.0 else it.average() }
fun fetchWeather(country: String, cities: List<String>, month: String): String {
    val mm = month.substringAfter('-').toInt()
    val year = Year.now().value - 1
    val ymo = YearMonth.of(year, mm)
    val rows = JSONArray()
    (if (cities.isEmpty()) listOf(country) else cities.take(3)).forEach { name ->
        val g = httpGet("https://geocoding-api.open-meteo.com/v1/search?count=5&format=json&name=" + URLEncoder.encode(name, "UTF-8")).optJSONArray("results") ?: return@forEach
        var pick = g.getJSONObject(0)
        for (k in 0 until g.length()) { val o = g.getJSONObject(k); if (country.isNotBlank() && o.optString("country").contains(country, true)) { pick = o; break } }
        val d = httpGet("https://archive-api.open-meteo.com/v1/archive?latitude=${pick.getDouble("latitude")}&longitude=${pick.getDouble("longitude")}" +
            "&start_date=${ymo.atDay(1)}&end_date=${ymo.atEndOfMonth()}&daily=temperature_2m_max,temperature_2m_min,precipitation_sum&timezone=auto").getJSONObject("daily")
        val pr = d.getJSONArray("precipitation_sum")
        val p = (0 until pr.length()).map { pr.optDouble(it, 0.0) }
        rows.put(JSONObject().put("city", pick.optString("name", name)).put("hi", avgOf(d.getJSONArray("temperature_2m_max")))
            .put("lo", avgOf(d.getJSONArray("temperature_2m_min"))).put("rd", p.count { it >= 1.0 }).put("mm", p.sum()))
    }
    return JSONObject().put("key", "$country|${cities.take(3).joinToString(",")}|$month").put("ts", System.currentTimeMillis())
        .put("year", year).put("rows", rows).toString()
}

@Composable fun WeatherSection(r: Rec, onChange: (Rec) -> Unit) {
    val ctx = LocalContext.current
    val latest by rememberUpdatedState(r)
    val cities = r.v("cities").lines().map { it.trim() }.filter { it.isNotEmpty() }
    val key = "${r.v("country").trim()}|${cities.take(3).joinToString(",")}|${r.v("month")}"
    val ready = Regex("\\d{4}-\\d{2}").matches(r.v("month")) && (r.v("country").isNotBlank() || cities.isNotEmpty())
    val cached = remember(r.v("wx")) { runCatching { JSONObject(r.v("wx")) }.getOrNull() }
    // The connection is checked ONCE when the page opens (and only if nothing is cached yet),
    // after that only when the user taps the button.
    var st by remember { mutableStateOf(if (cached != null) "ok" else if (!ready) "need" else if (online(ctx)) "load" else "offline") }
    LaunchedEffect(st) {
        if (st == "load") {
            val rr = latest
            val res = withContext(Dispatchers.IO) { runCatching { fetchWeather(rr.v("country").trim(), cities, rr.v("month")) } }
            res.onSuccess { json -> onChange(latest.copy(f = latest.f + ("wx" to json))); st = "ok" }.onFailure { st = "error" }
        }
    }
    val monthName = runCatching { Month.of(r.v("month").substringAfter('-').toInt()).getDisplayName(java.time.format.TextStyle.FULL, Fmt.loc) }.getOrDefault("")
    Card(Modifier.fillMaxWidth(), colors = cardCol()) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("🌤 Typical weather in $monthName", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                OutlinedButton({ st = if (online(ctx)) "load" else "offline" }, enabled = ready && st != "load",
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)) { Text(if (cached == null) "Get weather" else "Refresh") }
            }
            when (st) {
                "load" -> Text("Loading…")
                "offline" -> Text("No internet connection – weather is switched off. Connect and tap Refresh.", fontSize = 13.sp)
                "need" -> Text("Enter a country or city and the planned year + month to see the weather.", fontSize = 13.sp)
                "error" -> Text("Could not load the weather. Tap Refresh to try again.", fontSize = 13.sp)
            }
            if (cached != null && st != "load") {
                if (cached.optString("key") != key) Text("Destination or month changed – tap Refresh to update.", fontSize = 13.sp)
                val f = Fmt.loc.country == "US"
                fun t(v: Double) = if (v <= -900) "–" else "%.0f°".format(if (f) v * 9 / 5 + 32 else v)
                Row { listOf("City", "High", "Low", "Rain days", "Rain mm").forEachIndexed { i, h -> Text(h, Modifier.weight(if (i == 0) 2f else 1f), fontSize = 12.sp, style = MaterialTheme.typography.labelSmall) } }
                val rows = cached.getJSONArray("rows")
                for (k in 0 until rows.length()) {
                    val o = rows.getJSONObject(k)
                    Row {
                        Text(o.getString("city"), Modifier.weight(2f), fontSize = 13.sp, maxLines = 1)
                        Text(t(o.getDouble("hi")), Modifier.weight(1f), fontSize = 13.sp)
                        Text(t(o.getDouble("lo")), Modifier.weight(1f), fontSize = 13.sp)
                        Text("${o.getInt("rd")}", Modifier.weight(1f), fontSize = 13.sp)
                        Text("%.0f".format(o.getDouble("mm")), Modifier.weight(1f), fontSize = 13.sp)
                    }
                }
                Text("Averages for ${monthName} ${cached.optInt("year")} (Open-Meteo), first 3 cities. Not a day-by-day forecast.", fontSize = 11.sp)
            }
        }
    }
}
