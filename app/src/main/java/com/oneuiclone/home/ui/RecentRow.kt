package com.oneuiclone.home.ui

import android.content.Context
import android.graphics.Color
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
        /** Space above the row (under the search bar), added to the list's own 10 dp gap. */
        const val GAP_ABOVE_DP = 14f
        /** Nothing extra under the row: the divider carries the gap itself. */
        const val GAP_BELOW_DP = 0f
        /** Gap from the row's labels to the divider line, and from it to the list: both equal the 24 dp from the search bar to the row. */
        private const val TITLE_ABOVE_DP = 24f
        private const val TITLE_BELOW_DP = 18f      // + the list's own 6 dp

        /** The thin line under the row that sets the list of all apps apart (it replaces an "All apps" title). */
        fun divider(context: Context): android.view.View {
            val d = context.resources.displayMetrics.density
            return android.widget.FrameLayout(context).apply {
                setPadding((24 * d).toInt(), (TITLE_ABOVE_DP * d).toInt(), (24 * d).toInt(), (TITLE_BELOW_DP * d).toInt())
                addView(android.view.View(context).apply { setBackgroundColor(Color.argb(56, 255, 255, 255)) },
                    android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, d.toInt())))
            }
        }
    }
}
