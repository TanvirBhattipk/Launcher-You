package com.oneuiclone.home.ui

import android.content.Context
import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView
import com.oneuiclone.home.device.DeviceProfile
import com.oneuiclone.home.model.AppInfo
import com.oneuiclone.home.model.AppKey

/**
 * The "Recent" row shared by the Apps screen and search: [COUNT] apps in one row. Apps opened from search after
 * typing something take the first place (newest first); the places not taken yet hold suggested apps (the most
 * used ones that aren't on Home page 1). Each new search pushes the oldest suggestion out, one by one, until all
 * four are searched apps; after that the oldest searched app makes room.
 */
class RecentRow(context: Context) {

    private val prefs = context.getSharedPreferences("recent_row", Context.MODE_PRIVATE)

    /** Called after an app was added from search, so the Apps screen can redraw its row. */
    var onChanged: (() -> Unit)? = null

    /** [key] was opened from search after typing: it moves to the front. */
    fun searched(key: AppKey) {
        val list = load().filter { it != key.flatten() }.toMutableList()
        list.add(0, key.flatten())
        prefs.edit().putString(KEY, list.take(COUNT).joinToString("\n")).apply()
        onChanged?.invoke()
    }

    /** What the row shows now: searched apps first, topped up with suggestions. */
    fun slots(apps: List<AppInfo>, scores: Map<AppKey, Double>, skip: Set<AppKey>): List<AppInfo> {
        val byKey = apps.associateBy { it.key }
        val recent = load().mapNotNull { AppKey.parse(it) }.mapNotNull { byKey[it] }
        val taken = recent.mapTo(HashSet()) { it.key }
        val suggested = apps.filter { it.key !in taken && it.key !in skip }
            .sortedByDescending { scores[it.key] ?: 0.0 }
        return (recent + suggested).take(COUNT)
    }

    private fun load(): List<String> = prefs.getString(KEY, null)?.split('\n')?.filter { it.isNotEmpty() } ?: emptyList()

    companion object {
        const val COUNT = 4
        private const val KEY = "keys"
        /** Height of the "Recent" title. */
        const val TITLE_DP = 26f
        /** Gap under the row, before All apps (the drawer adds the grid's own 6 dp, so 10 + 6 = the 16 dp above the row). */
        const val GAP_BELOW_DP = 10f

        /** The small "Recent" title, on the left above the row, lined up with the search bar's glyph. */
        fun title(context: Context, dp: DeviceProfile): TextView = TextView(context).apply {
            text = "Recent"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(Color.argb(204, 255, 255, 255))
            typeface = Fonts.ui(context, 500)
            gravity = Gravity.START or Gravity.BOTTOM
            setPadding(dp.appsBarSide + dp.dpi(16f), 0, 0, dp.dpi(2f))
        }
    }
}
