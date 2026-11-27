package au.travis.weatherwidget

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import java.util.concurrent.Executors

/** Pick the forecast location by searching for a town. No GPS needed. */
class SettingsActivity : Activity() {
  private val io = Executors.newSingleThreadExecutor()
  private val main = Handler(Looper.getMainLooper())
  private var results: List<Place> = emptyList()

  private lateinit var current: TextView
  private lateinit var status: TextView
  private lateinit var adapter: ArrayAdapter<String>

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val dp = resources.displayMetrics.density
    fun px(v: Int) = (v * dp).toInt()

    val root =
      LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(px(20), px(32), px(20), px(20))
        setBackgroundColor(Color.parseColor("#132238"))
      }

    root.addView(
      TextView(this).apply {
        text = "Weather Widget"
        textSize = 22f
        setTextColor(Color.WHITE)
      }
    )
    current =
      TextView(this).apply {
        textSize = 15f
        setTextColor(Color.parseColor("#B8C7D9"))
        setPadding(0, px(8), 0, px(16))
      }
    root.addView(current)

    val search =
      EditText(this).apply {
        hint = "Search town or suburb"
        setTextColor(Color.WHITE)
        setHintTextColor(Color.parseColor("#7F90A6"))
        isSingleLine = true
        imeOptions = EditorInfo.IME_ACTION_SEARCH
      }
    val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    row.addView(search, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    val go = Button(this).apply { text = "Search" }
    row.addView(go)
    root.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

    val home =
      Button(this).apply {
        text = "Use ${WeatherRepo.DEFAULT_PLACE.name}"
        setOnClickListener { choose(WeatherRepo.DEFAULT_PLACE) }
      }
    root.addView(home, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

    status =
      TextView(this).apply {
        setTextColor(Color.parseColor("#7CC8F2"))
        gravity = Gravity.CENTER
        setPadding(0, px(10), 0, px(6))
      }
    root.addView(status)

    adapter =
      object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, mutableListOf()) {
        override fun getView(position: Int, convertView: android.view.View?, parent: android.view.ViewGroup) =
          super.getView(position, convertView, parent).also { (it as TextView).setTextColor(Color.WHITE) }
      }
    val list = ListView(this).apply { this.adapter = this@SettingsActivity.adapter }
    list.setOnItemClickListener { _, _, pos, _ -> results.getOrNull(pos)?.let { choose(it) } }
    root.addView(list, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

    fun runSearch() {
      val q = search.text.toString()
      if (q.isBlank()) return
      status.text = "Searching…"
      io.execute {
        val found =
          try {
            WeatherRepo.searchPlaces(q)
          } catch (e: Exception) {
            null
          }
        main.post {
          if (found == null) {
            status.text = "Search failed. Check your connection."
          } else {
            results = found
            adapter.clear()
            adapter.addAll(found.map { it.name })
            status.text = if (found.isEmpty()) "No places found." else "Tap a place to use it."
          }
        }
      }
    }
    go.setOnClickListener { runSearch() }
    search.setOnEditorActionListener { _, actionId, event ->
      if (actionId == EditorInfo.IME_ACTION_SEARCH || event?.keyCode == KeyEvent.KEYCODE_ENTER) {
        runSearch()
        true
      } else false
    }

    setContentView(root)
    showCurrent()
  }

  private fun showCurrent() {
    current.text = "Forecast location: ${WeatherRepo.place(this).name}\n" +
      "Add the widget from your home screen's widget list."
  }

  private fun choose(place: Place) {
    WeatherRepo.setPlace(this, place)
    showCurrent()
    status.text = "Updating widget for ${place.name}…"
    io.execute {
      WeatherWidgetProvider.updateAll(applicationContext, forceFetch = true)
      main.post { status.text = "Done. Widget now shows ${place.name}." }
    }
  }

  override fun onDestroy() {
    io.shutdown()
    super.onDestroy()
  }
}
