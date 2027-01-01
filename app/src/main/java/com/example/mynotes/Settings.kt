package com.example.mynotes

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Currency
import java.util.Locale
import java.util.TimeZone
import kotlin.math.min
import kotlin.math.roundToInt

data class Settings(val compact: Boolean = true, val fontScale: Float = 1f, val lang: String = "", val dateFmt: String = "",
                    val tz: String = "", val cur: String = "", val theme: Int = 0, val sort: Int = 0, val favTop: Boolean = true,
                    val icon: Int = 0, val dark: Boolean = false)
val LocalS = compositionLocalOf { Settings() }

object Fmt {
    var cur = "USD"; var dateFmt = ""; var tz: TimeZone = TimeZone.getDefault(); var loc: Locale = Locale.getDefault()
    fun apply(s: Settings) {
        cur = s.cur.ifBlank { runCatching { Currency.getInstance(Locale.getDefault()).currencyCode }.getOrDefault("USD") }
        dateFmt = s.dateFmt
        tz = if (s.tz.isBlank()) TimeZone.getDefault() else TimeZone.getTimeZone(s.tz)
        loc = if (s.lang.isBlank()) Locale.getDefault() else Locale.forLanguageTag(s.lang)
    }
}
fun money(v: Double) = "${Fmt.cur} " + "%.2f".format(Fmt.loc, v)
fun fmtDate(iso: String, short: Boolean = false): String = runCatching {
    val d = LocalDate.parse(iso)
    if (Fmt.dateFmt.isBlank()) d.format(DateTimeFormatter.ofLocalizedDate(if (short) FormatStyle.SHORT else FormatStyle.MEDIUM).withLocale(Fmt.loc))
    else d.format(DateTimeFormatter.ofPattern(Fmt.dateFmt))
}.getOrDefault(iso)

object SettingsStore {
    fun load(c: Context): Settings {
        val p = c.getSharedPreferences("settings", 0)
        return Settings(p.getBoolean("compact", true), p.getFloat("font", 1f), p.getString("lang", "")!!, p.getString("date", "")!!,
            p.getString("tz", "")!!, p.getString("cur", "")!!, p.getInt("theme", 0), p.getInt("sort", 0), p.getBoolean("favTop", true), p.getInt("icon", 0))
    }
    fun save(c: Context, s: Settings) {
        c.getSharedPreferences("settings", 0).edit().putBoolean("compact", s.compact).putFloat("font", s.fontScale).putString("lang", s.lang)
            .putString("date", s.dateFmt).putString("tz", s.tz).putString("cur", s.cur).putInt("theme", s.theme).putInt("sort", s.sort)
            .putBoolean("favTop", s.favTop).putInt("icon", s.icon).apply()
    }
}

val LANGS = listOf("" to "System default", "en" to "English", "zh" to "中文", "hi" to "हिन्दी", "es" to "Español", "fr" to "Français",
    "ar" to "العربية", "bn" to "বাংলা", "pt" to "Português", "ru" to "Русский", "ur" to "اردو", "id" to "Bahasa Indonesia",
    "de" to "Deutsch", "ja" to "日本語", "sw" to "Kiswahili", "mr" to "मराठी", "te" to "తెలుగు", "tr" to "Türkçe",
    "ta" to "தமிழ்", "vi" to "Tiếng Việt", "ko" to "한국어")
val DATEFMTS = listOf("" to "System default", "yyyy-MM-dd" to "2026-12-30", "dd/MM/yyyy" to "30/12/2026",
    "MM/dd/yyyy" to "12/30/2026", "dd.MM.yyyy" to "30.12.2026")
val TZS = listOf("" to "System default (${TimeZone.getDefault().id})") + listOf("UTC", "America/New_York", "America/Chicago", "America/Denver",
    "America/Los_Angeles", "America/Sao_Paulo", "Europe/London", "Europe/Paris", "Europe/Berlin", "Europe/Moscow", "Africa/Cairo",
    "Africa/Johannesburg", "Asia/Dubai", "Asia/Kolkata", "Asia/Bangkok", "Asia/Shanghai", "Asia/Singapore", "Asia/Tokyo",
    "Asia/Seoul", "Australia/Sydney", "Pacific/Auckland").map { it to it }
val CURS = listOf("" to "System default (${runCatching { Currency.getInstance(Locale.getDefault()).currencyCode }.getOrDefault("USD")})") +
    listOf("USD", "EUR", "JPY", "GBP", "CNY", "AUD", "CAD", "CHF", "HKD", "SGD", "SEK", "KRW", "NOK", "NZD", "INR", "MXN", "TWD", "ZAR", "BRL", "DKK").map { it to it }

val ICONS = listOf("Default", "Blue", "Dark", "Gold")
fun setIcon(c: Context, idx: Int) {
    ICONS.forEachIndexed { i, n ->
        c.packageManager.setComponentEnabledSetting(ComponentName(c.packageName, "com.example.mynotes.Icon$n"),
            if (i == idx) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP)
    }
}
fun pinPictureShortcut(c: Context, u: Uri) {
    runCatching {
        val sm = c.getSystemService(ShortcutManager::class.java)
        if (!sm.isRequestPinShortcutSupported) { toast(c, "Your launcher doesn't support pinned shortcuts"); return }
        val raw = c.contentResolver.openInputStream(u)!!.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 4 }) }!!
        val s = min(raw.width, raw.height)
        val bmp = Bitmap.createScaledBitmap(Bitmap.createBitmap(raw, (raw.width - s) / 2, (raw.height - s) / 2, s, s), 192, 192, true)
        val intent = Intent(Intent.ACTION_MAIN).setClassName(c.packageName, "com.example.mynotes.MainActivity")
        val info = ShortcutInfo.Builder(c, "mynotes-pic-" + System.currentTimeMillis()).setShortLabel("My Notes")
            .setIcon(android.graphics.drawable.Icon.createWithBitmap(bmp)).setIntent(intent).build()
        sm.requestPinShortcut(info, null)
    }.onFailure { toast(c, "Could not create the shortcut") }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun SettingsScreen(s: Settings, onChange: (Settings) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u -> if (u != null) pinPictureShortcut(ctx, u) }
    MaterialTheme(colorScheme = themeScheme("Packing")) {
        Scaffold(topBar = {
            Row(Modifier.fillMaxWidth().background(headerColor("Packing")).height(44.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onBack, Modifier.size(40.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
                Text("Settings", color = Color.White, style = MaterialTheme.typography.titleMedium)
            }
        }) { pad ->
            Column(Modifier.padding(pad).padding(14.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { Text("Compact view", Modifier.weight(1f)); Switch(s.compact, { onChange(s.copy(compact = it)) }) }
                Text("Font size: ${(s.fontScale * 100).roundToInt()}%")
                Slider(s.fontScale, { onChange(s.copy(fontScale = (it * 20).roundToInt() / 20f)) }, valueRange = 0.8f..1.4f)
                Text("Theme")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("System", "Light", "Dark").forEachIndexed { i, t -> FilterChip(s.theme == i, { onChange(s.copy(theme = i)) }, { Text(t) }) }
                }
                Choice("Language", s.lang, LANGS) { onChange(s.copy(lang = it)) }
                Text("Language currently changes date, month-name and number formats. Translated app text is not included yet.", fontSize = 12.sp)
                Choice("Date format", s.dateFmt, DATEFMTS) { onChange(s.copy(dateFmt = it)) }
                Choice("Time zone", s.tz, TZS) { onChange(s.copy(tz = it)) }
                Choice("Currency", s.cur, CURS) { onChange(s.copy(cur = it)) }
                Text("App icon (the launcher may take a few seconds to refresh)")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ICONS.forEachIndexed { i, n -> FilterChip(s.icon == i, { onChange(s.copy(icon = i)); setIcon(ctx, i) }, { Text(n) }) }
                }
                OutlinedButton({ pick.launch("image/*") }) { Text("Use my own picture…") }
                Text("This pins a home-screen shortcut that uses your picture. Android does not allow an app to replace its own launcher icon with an arbitrary image.", fontSize = 12.sp)
            }
        }
    }
}
