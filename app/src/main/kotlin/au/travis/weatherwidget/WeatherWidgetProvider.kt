package au.travis.weatherwidget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

class WeatherWidgetProvider : AppWidgetProvider() {

  companion object {
    private const val ACTION_PAGE = "au.travis.weatherwidget.PAGE"
    private const val ACTION_REFRESH = "au.travis.weatherwidget.REFRESH"
    private const val EXTRA_DIR = "dir"
    private const val HOURS_AHEAD = 48
    private const val STALE_MS = 45 * 60 * 1000L

    /** Re-render (and fetch if [forceFetch] or stale) every widget. Call off the main thread. */
    fun updateAll(context: Context, forceFetch: Boolean) {
      val mgr = AppWidgetManager.getInstance(context)
      val ids = mgr.getAppWidgetIds(ComponentName(context, WeatherWidgetProvider::class.java))
      if (ids.isEmpty()) return
      var error: String? = null
      if (forceFetch || WeatherRepo.ageMillis(context) > STALE_MS) {
        try {
          WeatherRepo.fetch(context)
        } catch (e: Exception) {
          error = "Couldn't update. Tap ⟳ to retry."
        }
      }
      ids.forEach { render(context, mgr, it, error) }
    }

    private fun offsetPrefs(context: Context) =
      context.getSharedPreferences("widget_offsets", Context.MODE_PRIVATE)

    private fun columnsFor(mgr: AppWidgetManager, id: Int): Int {
      val w = mgr.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250)
      return ((w - 52) / 46).coerceIn(3, 8)
    }

    private fun render(context: Context, mgr: AppWidgetManager, id: Int, error: String?) {
      val views = RemoteViews(context.packageName, R.layout.widget_weather)
      wireButtons(context, views, id)

      val forecast = WeatherRepo.cached(context)
      if (forecast == null || forecast.hours.isEmpty()) {
        views.setTextViewText(R.id.status, error ?: "Loading forecast…")
        views.setViewVisibility(R.id.status, View.VISIBLE)
        mgr.updateAppWidget(id, views)
        return
      }

      // Current hour at the forecast location.
      val nowLocal =
        LocalDateTime.ofInstant(Instant.now(), ZoneOffset.ofTotalSeconds(forecast.utcOffsetSeconds))
          .truncatedTo(ChronoUnit.HOURS)
      val nowKey = nowLocal.toString().take(16)
      val nowIndex = forecast.hours.indexOfFirst { it.time.take(16) >= nowKey }.coerceAtLeast(0)

      val cols = columnsFor(mgr, id)
      val maxOffset = (HOURS_AHEAD - cols).coerceAtLeast(0)
      val offset = offsetPrefs(context).getInt("o$id", 0).coerceIn(0, maxOffset)
      val start = (nowIndex + offset).coerceAtMost((forecast.hours.size - cols).coerceAtLeast(0))
      val visible = forecast.hours.drop(start).take(cols)

      // Header shows the day of the first visible hour.
      val firstDate = visible.firstOrNull()?.time?.take(10) ?: nowLocal.toLocalDate().toString()
      val day = forecast.days.firstOrNull { it.date == firstDate }
      val isToday = firstDate == nowLocal.toLocalDate().toString()
      views.setTextViewText(
        R.id.day_label,
        if (isToday) "TODAY"
        else LocalDate.parse(firstDate).dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()).uppercase(),
      )
      if (day != null) {
        views.setTextViewText(R.id.day_min, "${day.min.roundToInt()}°")
        views.setTextViewText(R.id.day_max, "${day.max.roundToInt()}°")
        views.setTextViewText(R.id.day_rain, "💧${day.pop ?: 0}% · ${formatMm(day.mm)}")
      }

      views.removeAllViews(R.id.hours)
      for (h in visible) {
        val col = RemoteViews(context.packageName, R.layout.hour_column)
        col.setTextViewText(R.id.h_time, timeLabel(h.time))
        col.setTextViewText(R.id.h_icon, icon(h.code, h.isDay))
        col.setTextViewText(R.id.h_temp, "${h.temp.roundToInt()}°")
        col.setTextColor(R.id.h_temp, tempColor(h.temp))
        col.setTextViewText(R.id.h_pop, "💧${h.pop ?: 0}%")
        col.setTextViewText(R.id.h_mm, formatMm(h.mm))
        views.addView(R.id.hours, col)
      }

      views.setTextColor(R.id.prev, if (offset > 0) Color.parseColor("#B8C7D9") else Color.parseColor("#44566B"))
      views.setTextColor(R.id.next, if (offset < maxOffset) Color.parseColor("#B8C7D9") else Color.parseColor("#44566B"))

      if (error != null) {
        views.setTextViewText(R.id.status, error)
        views.setViewVisibility(R.id.status, View.VISIBLE)
      } else {
        views.setViewVisibility(R.id.status, View.GONE)
      }
      mgr.updateAppWidget(id, views)
    }

    private fun wireButtons(context: Context, views: RemoteViews, id: Int) {
      fun pi(action: String, dir: Int, req: Int): PendingIntent {
        val i =
          Intent(context, WeatherWidgetProvider::class.java).apply {
            this.action = action
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            putExtra(EXTRA_DIR, dir)
          }
        return PendingIntent.getBroadcast(
          context,
          id * 10 + req,
          i,
          PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
      }
      views.setOnClickPendingIntent(R.id.prev, pi(ACTION_PAGE, -1, 1))
      views.setOnClickPendingIntent(R.id.next, pi(ACTION_PAGE, 1, 2))
      views.setOnClickPendingIntent(R.id.refresh, pi(ACTION_REFRESH, 0, 3))
      // Tapping the day label jumps back to now.
      views.setOnClickPendingIntent(R.id.day_label, pi(ACTION_PAGE, 0, 4))

      val settings =
        PendingIntent.getActivity(
          context,
          0,
          Intent(context, SettingsActivity::class.java),
          PendingIntent.FLAG_IMMUTABLE,
        )
      views.setOnClickPendingIntent(R.id.day_rain, settings)
    }

    private fun timeLabel(time: String): String {
      val hour = time.substring(11, 13).toInt()
      if (hour == 0) {
        return LocalDate.parse(time.take(10)).dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
      }
      val h12 = if (hour % 12 == 0) 12 else hour % 12
      return "$h12${if (hour < 12) "am" else "pm"}"
    }

    private fun formatMm(mm: Double): String =
      when {
        mm <= 0.0 -> "0mm"
        mm < 0.1 -> "<0.1"
        mm < 10 -> "%.1fmm".format(mm)
        else -> "${mm.roundToInt()}mm"
      }

    private fun tempColor(t: Double): Int =
      Color.parseColor(
        when {
          t < 10 -> "#A9D8FF"
          t < 20 -> "#FFE58A"
          t < 26 -> "#FFC46B"
          t < 32 -> "#FF9A4C"
          else -> "#FF6A3D"
        }
      )

    /** WMO weather code to icon. */
    private fun icon(code: Int, day: Boolean): String =
      when (code) {
        0 -> if (day) "☀️" else "🌙"
        1 -> if (day) "🌤️" else "🌙"
        2 -> if (day) "⛅" else "☁️"
        3 -> "☁️"
        45, 48 -> "🌫️"
        in 51..57 -> "🌦️"
        in 61..67, in 80..82 -> "🌧️"
        in 71..77, 85, 86 -> "🌨️"
        in 95..99 -> "⛈️"
        else -> "☁️"
      }
  }

  override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
    val pending = goAsync()
    Thread {
        try {
          updateAll(context, forceFetch = false)
        } finally {
          pending.finish()
        }
      }
      .start()
  }

  override fun onAppWidgetOptionsChanged(context: Context, mgr: AppWidgetManager, id: Int, newOptions: Bundle) {
    render(context, mgr, id, null)
  }

  override fun onDeleted(context: Context, ids: IntArray) {
    val e = offsetPrefs(context).edit()
    ids.forEach { e.remove("o$it") }
    e.apply()
  }

  override fun onReceive(context: Context, intent: Intent) {
    when (intent.action) {
      ACTION_PAGE -> {
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
        if (id == -1) return
        val mgr = AppWidgetManager.getInstance(context)
        val dir = intent.getIntExtra(EXTRA_DIR, 0)
        val prefs = offsetPrefs(context)
        val step = columnsFor(mgr, id)
        val next =
          if (dir == 0) 0
          else (prefs.getInt("o$id", 0) + dir * step).coerceIn(0, (HOURS_AHEAD - step).coerceAtLeast(0))
        prefs.edit().putInt("o$id", next).apply()
        render(context, mgr, id, null)
      }
      ACTION_REFRESH -> {
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
        if (id != -1) offsetPrefs(context).edit().putInt("o$id", 0).apply()
        val pending = goAsync()
        Thread {
            try {
              updateAll(context, forceFetch = true)
            } finally {
              pending.finish()
            }
          }
          .start()
      }
      else -> super.onReceive(context, intent)
    }
  }
}
