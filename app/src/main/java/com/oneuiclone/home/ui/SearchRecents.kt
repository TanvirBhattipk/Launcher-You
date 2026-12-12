package com.oneuiclone.home.ui

import android.content.Context
import com.oneuiclone.home.model.AppInfo
import com.oneuiclone.home.model.AppKey

/**
 * App Search's own "Top Hits" memory. It follows the same one-by-one formula as the drawer's [RecentRow] but keeps its
 * own list (its own preferences file), so what is searched never changes the Apps screen's Recent row and the other
 * way round.
 *
 * Apps opened from search after typing something take the first place (newest first); the places not taken yet hold
 * suggested apps (the most used ones that aren't on Home page 1). Each new search pushes the oldest suggestion out,
 * one by one, until all [COUNT] are searched apps; after that the oldest searched app makes room.
 */
class SearchRecents(context: Context) {

    private val prefs = context.getSharedPreferences("app_search_recents", Context.MODE_PRIVATE)

    /** [key] was opened from search after typing: it moves to the front. */
    fun searched(key: AppKey) {
        val list = load().filter { it != key.flatten() }.toMutableList()
        list.add(0, key.flatten())
        prefs.edit().putString(KEY, list.take(COUNT).joinToString("\n")).apply()
    }

    /** What Top Hits shows now: searched apps first, topped up with suggestions. */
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
    }
}
