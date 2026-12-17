package com.oneuiclone.home.settings

import android.content.Context
import android.content.Intent
import com.oneuiclone.home.settings.SettingsSectionActivity.Companion as S

/**
 * Settings search (0.263): every option and way in, with where it lives. A result opens its page with
 * [OneUiPage.EXTRA_HIGHLIGHT] set to the row's title there, so the page scrolls to it and flashes it.
 */
object SettingsIndex {



    /**
     * One searchable option: [title] and [summary] as listed, [path] (Section › group), the page it's on ([page], with
     * [section] for a [SettingsSectionActivity]) and the row there to flash ([highlight]; null for none). [words] are
     * extra terms it's found by.
     */
    class Entry(val title: String, val path: String, val summary: String, val glyph: String, private val page: Class<*>,
                private val section: String? = null, val highlight: String? = title, private val words: String = "") {
        val haystack = "$title $path $summary $words".lowercase()

        fun intent(context: Context): Intent = Intent(context, page).apply {
            section?.let { putExtra(S.EXTRA_SECTION, it) }
            highlight?.let { putExtra(OneUiPage.EXTRA_HIGHLIGHT, it) }
        }
    }

    private val WALL = WallpaperStyleActivity::class.java
    private val ICONS = IconThemeActivity::class.java
    private val SECTION = SettingsSectionActivity::class.java

    private fun all(context: Context): List<Entry> {
        val app = context.getString(com.oneuiclone.home.R.string.app_name)
        val e = ArrayList<Entry>()
        fun wall(t: String, p: String, s: String, w: String = "", h: String? = t) = e.add(Entry(t, p, s, Glyphs.IMAGE, WALL, null, h, w))
        fun icons(t: String, p: String, s: String, w: String = "", h: String? = t) = e.add(Entry(t, p, s, Glyphs.SHAPES, ICONS, null, h, w))
        fun sec(id: String, glyph: String, t: String, p: String, s: String, w: String = "", h: String? = t) = e.add(Entry(t, p, s, glyph, SECTION, id, h, w))

        // Wallpaper
        wall("Change wallpaper", "Wallpaper", "Pick a photo, move and zoom it, then set it on Home, Lock screen or both", "photo picture background set")
        wall("Lock screen preview", "Wallpaper", "Tap it to choose a photo", "preview", "Change wallpaper")
        wall("Home screen preview", "Wallpaper", "Tap it to choose a photo", "preview", "Change wallpaper")
        wall("Blur wallpaper", "Wallpaper › Effects", "Soften the wallpaper behind your Home screen", "background")
        wall("Blur strength", "Wallpaper › Effects", "How strongly the Home wallpaper is blurred, 10 to 100 %", "blur amount")
        wall("Colour palette", "Wallpaper › Colours", "Material You colours from your wallpaper. Settings takes its accent from it", "color colours theme accent material you")

        // Icons
        icons("Dark icons", "Icons", "Every app on a dark plate", "theme black night", "Icon theme")
        icons("Icon shape", "Icons › Icon shape", "Squircle, Circle or Square", "round")
        icons("Icon size", "Icons › Size and labels", "85 to 115 %", "bigger smaller scale")
        icons("Label size", "Icons › Size and labels", "80 to 130 %", "names text font")
        icons("App labels", "Icons › Size and labels", "Show app names on the Home screen, the Apps screen, or both", "names text hide homescreen appsscreen")

        // Customization
        for (t in listOf("Strict grid", "Apps screen icon spacing", "Glass refraction", "Glass reflection", "Glass shadow", "Apps screen search bar rim", "App search bar rim", "Home search button rim", "Dock plate rim"))
            sec(S.CUSTOMIZATION, Glyphs.WAND, t, "Customization", "Adjust with a slider", "glass blur dock grid spacing")

        // Layout
        sec(S.LAYOUT, Glyphs.APPS, "Home screen grid", "Layout", "4×5, 4×6, 5×5 or 5×6", "columns rows size 4x5 4x6 5x5 5x6")
        sec(S.LAYOUT, Glyphs.APPS, "Apps screen grid", "Layout", "4×5, 4×6, 5×5 or 5×6", "columns rows drawer 4x5 4x6 5x5 5x6")
        sec(S.LAYOUT, Glyphs.APPS, "Hide search bar on Home screen", "Layout › Home screen", "Remove the Search button from the Home screen", "pill")
        sec(S.LAYOUT, Glyphs.APPS, "Add new apps to Home screen", "Layout › Home screen", "New apps get an icon on Home", "install")
        sec(S.LAYOUT, Glyphs.APPS, "Lock Home screen layout", "Layout › Home screen", "Prevent items on the Home screen from being removed or repositioned", "move")
        sec(S.LAYOUT, Glyphs.APPS, "Background blur (Apps screen and search)", "Layout › Apps screen", "How strongly the background is blurred, 0 to 100 %", "drawer strength slider")

        // Gestures
        sec(S.GESTURES, Glyphs.TOUCH, "Swipe down", "Gestures", "Notification panel, Search or Nothing", "notifications gesture")
        sec(S.GESTURES, Glyphs.TOUCH, "Swipe up", "Gestures", "Apps screen or Search", "drawer gesture")

        // Search
        sec(S.SEARCH, Glyphs.SEARCH, "Web search", "Search › Results", "Google suggestions and web results in the app search", "google internet suggestions")
        sec(S.SEARCH, Glyphs.SEARCH, "Most used apps first", "Search › Results", "Usage access: the apps you open most come first", "usage ranking frequent")
        sec(S.SEARCH, Glyphs.SEARCH, "Contacts in search", "Search › Results", "Find people from search", "people permission")
        sec(S.SEARCH, Glyphs.SEARCH, "Search keyboard height", "Search › Keyboard", "Learned from your keyboard. Re-learn it", "ime")

        // Folders & widgets
        sec(S.FOLDERS, Glyphs.FOLDER, "Pop-up folders", "Folders & widgets › Folders", "Open folders in a small window over the Home screen", "popup")
        sec(S.FOLDERS, Glyphs.FOLDER, "Folder icons", "Folders & widgets › Folders", "Inside, Outside or Pixel, for round icons", "circle")
        sec(S.FOLDERS, Glyphs.FOLDER, "Keep folders and widgets squircle", "Folders & widgets › Folders", "Folders and Launchii's widgets keep One UI's shape", "shape")
        sec(S.FOLDERS, Glyphs.WIDGETS, "Add a widget", "Folders & widgets › Widgets", "From Home screen edit mode › Widgets", "widgets")
        sec(S.FOLDERS, Glyphs.TOUCH, "Touch and hold a folder", "Folders & widgets", "Rename, Add apps, Color, Style", "colour blur long press")
        sec(S.FOLDERS, Glyphs.TOUCH, "Touch and hold a widget", "Folders & widgets", "Style: blur and transparency, Align with icons or Centre in row, Settings", "long press transparent")

        // Badges
        sec(S.BADGES, Glyphs.BADGE, "App icon badges", "Badges", "Notification badges on app icons", "dot count")
        sec(S.BADGES, Glyphs.BADGE, "Badge style", "Badges", "One UI orange, Matched or Quiet dot", "badge colour color")
        sec(S.BADGES, Glyphs.BADGE, "Show number on badges", "Badges", "The notification count on each badge", "count")
        sec(S.BADGES, Glyphs.BADGE, "Notification access", "Badges", "Badges need it", "permission listener")

        // Permissions & setup
        sec(S.PERMISSIONS, Glyphs.SHIELD, "Home app", "Permissions & setup", "Default Home app: $app", "default launcher")
        sec(S.PERMISSIONS, Glyphs.SHIELD, "Your wallpaper", "Permissions & setup", "Set in $app, so blur works")
        sec(S.PERMISSIONS, Glyphs.SHIELD, "Usage access", "Permissions & setup", "Most used apps first in search, and split screen closes cleanly", "permission")
        sec(S.PERMISSIONS, Glyphs.SHIELD, "Contacts", "Permissions & setup", "Find people from search", "permission people")
        sec(S.PERMISSIONS, Glyphs.WAND, "Run setup again", "Permissions & setup", "Set up $app: permissions and your wallpaper, all in one place", "setup set up welcome")

        // Backup & advanced
        sec(S.BACKUP, Glyphs.RESTORE, "Restore Home screen layout", "Backup & advanced", "Go back to an earlier layout, saved automatically", "backup snapshot undo")

        // About
        sec(S.ABOUT, Glyphs.INFO, "Open source licences", "About", "Inter typeface", "license font")
        sec(S.ABOUT, Glyphs.INFO, "About $app", "About", "Name and version", "version", null)
        sec(S.ABOUT, Glyphs.INFO, "Developer", "About", "Developed by ${Developer.HANDLE}: Instagram, Threads, X, Email the developer", "contact feedback mail", null)
        return e
    }

    /** The entries with every word of [query] in them, the best title matches first. */
    fun search(context: Context, query: String): List<Entry> {
        val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        return all(context).filter { e -> words.all { it in e.haystack } }
            .sortedByDescending { e ->
                val t = e.title.lowercase()
                when {
                    t.startsWith(words[0]) -> 3
                    words.all { it in t } -> 2
                    words.any { it in t } -> 1
                    else -> 0
                }
            }
    }
}
