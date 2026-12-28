package id.ryu.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.concurrent.thread

// Ganti koordinat ini kalau mau lokasi lain
private const val LAT = -6.32
private const val LON = 107.30
private val ZONE = ZoneId.of("Asia/Jakarta")
private val NAMES = listOf("Subuh" to "Fajr", "Dzuhur" to "Dhuhr", "Ashar" to "Asr",
    "Maghrib" to "Maghrib", "Isya" to "Isha")

class AdzanWidget : AppWidgetProvider() {
    companion object { const val REFRESH = "id.ryu.widget.REFRESH" }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action != REFRESH && intent.action != AppWidgetManager.ACTION_APPWIDGET_UPDATE) return
        val pending = goAsync()
        thread {
            try { refresh(context) } finally { pending.finish() }
        }
    }

    private fun get(url: String): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 4000
        c.readTimeout = 4000
        return try { JSONObject(c.inputStream.bufferedReader().readText()) } finally { c.disconnect() }
    }

    private fun refresh(context: Context) {
        val now = LocalDateTime.now(ZONE)
        val store = context.getSharedPreferences("cache", Context.MODE_PRIVATE)
        val views = RemoteViews(context.packageName, R.layout.widget)

        // Jadwal hari ini dan besok, disimpan untuk dipakai saat offline
        fun timings(offset: Long): JSONObject? {
            val date = now.toLocalDate().plusDays(offset).format(DateTimeFormatter.ofPattern("dd-MM-yyyy"))
            store.getString(date, null)?.let { return JSONObject(it) }
            return runCatching {
                get("https://api.aladhan.com/v1/timings/$date?latitude=$LAT&longitude=$LON&method=20&timezonestring=Asia/Jakarta")
                    .getJSONObject("data").getJSONObject("timings")
                    .also { store.edit().putString(date, it.toString()).apply() }
            }.getOrNull()
        }
        fun time(t: JSONObject, key: String) = LocalTime.parse(t.getString(key).take(5))

        val today = timings(0)
        val tomorrow = timings(1)
        var nextAt: LocalDateTime? = null
        if (today == null) {
            views.setTextViewText(R.id.next, "Jadwal belum termuat")
            views.setTextViewText(R.id.all, "Cek internet, lalu ketuk widget")
        } else {
            val next = NAMES.firstOrNull { time(today, it.second) > now.toLocalTime() }
            if (next != null) {
                nextAt = now.toLocalDate().atTime(time(today, next.second))
                views.setTextViewText(R.id.next, "${next.first} ${time(today, next.second)}")
            } else if (tomorrow != null) {
                nextAt = now.toLocalDate().plusDays(1).atTime(time(tomorrow, "Fajr"))
                views.setTextViewText(R.id.next, "Subuh ${time(tomorrow, "Fajr")} (besok)")
            } else {
                views.setTextViewText(R.id.next, "Menunggu jadwal besok")
            }
            views.setTextViewText(R.id.all, NAMES.joinToString("  ") { "${it.first.take(3)} ${time(today, it.second)}" })
        }

        val rain = runCatching {
            val h = get("https://api.open-meteo.com/v1/forecast?latitude=$LAT&longitude=$LON&hourly=precipitation_probability&timezone=Asia%2FJakarta&forecast_days=2")
                .getJSONObject("hourly")
            val times = h.getJSONArray("time")
            val prob = h.getJSONArray("precipitation_probability")
            val start = now.withMinute(0).withSecond(0).withNano(0)
            val best = (0 until times.length())
                .map { LocalDateTime.parse(times.getString(it)) to prob.optInt(it) }
                .filter { it.first >= start && it.first < start.plusHours(6) }
                .maxByOrNull { it.second }!!
            val advice = if (best.second >= 50) "Bawa jas hujan" else "Relatif aman"
            "$advice: hujan ${best.second}% sekitar ${best.first.toLocalTime()} (cek ${now.toLocalTime().toString().take(5)})"
        }.getOrDefault("Prakiraan hujan gagal dimuat")
        views.setTextViewText(R.id.rain, rain)

        val tap = PendingIntent.getBroadcast(context, 0,
            Intent(context, AdzanWidget::class.java).setAction(REFRESH),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        views.setOnClickPendingIntent(R.id.root, tap)
        AppWidgetManager.getInstance(context)
            .updateAppWidget(ComponentName(context, AdzanWidget::class.java), views)

        // Perbarui lagi setelah waktu salat lewat (bisa telat beberapa menit)
        nextAt?.let {
            context.getSystemService(AlarmManager::class.java)
                .set(AlarmManager.RTC, it.plusMinutes(1).atZone(ZONE).toInstant().toEpochMilli(), tap)
        }
    }
}
