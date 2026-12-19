package com.oneuiclone.home.settings

import android.content.Context
import android.content.SharedPreferences

/** Launcher settings (One UI "Home screen settings"). */
class Prefs(context: Context) {
    val sp: SharedPreferences = context.getSharedPreferences("home_settings", Context.MODE_PRIVATE)

    // whatever reads the settings first (Home, a widget, a settings page) sets the icon shape for this process
    init {
        com.oneuiclone.home.icons.IconShape.current = iconShape
        com.oneuiclone.home.ui.FolderIconView.style = folderIcons
        com.oneuiclone.home.ui.FolderIconView.popupFolders = popupFolders
        com.oneuiclone.home.icons.IconShape.keepSquircle = keepSquircle
    }

        /** Layout › Strict grid: equal margins and gaps between Home icons. */
    /** The strict grid is the only Home layout now. */
    val iosGrid: Boolean get() = true
    var homeCols: Int get() = sp.getInt("home_cols", 4); set(v) = sp.edit().putInt("home_cols", v).apply()
    var homeRows: Int get() = sp.getInt("home_rows", 6); set(v) = sp.edit().putInt("home_rows", v).apply()
    var appsCols: Int get() = sp.getInt("apps_cols", 4); set(v) = sp.edit().putInt("apps_cols", v).apply()
    var appsRows: Int get() = sp.getInt("apps_rows", 6); set(v) = sp.edit().putInt("apps_rows", v).apply()
/** 85..115 % (Home Up range); stock small/medium/large = 90/100/110. */
var iconScale: Int get() = sp.getInt("icon_scale", 100); set(v) = sp.edit().putInt("icon_scale", v).apply()
/** 80..130 %: size of the app names under icons (Home, Apps screen, search). */
var labelScale: Int get() = sp.getInt("label_scale", 100); set(v) = sp.edit().putInt("label_scale", v).apply()
    var homeLabels: Boolean get() = sp.getBoolean("home_labels", true); set(v) = sp.edit().putBoolean("home_labels", v).apply()
    /** Home › Dock background: an iOS-style smooth-cornered frosted plate behind the dock icons. */
    var dockPlate: Boolean get() = sp.getBoolean("dock_plate", false); set(v) = sp.edit().putBoolean("dock_plate", v).apply()
    /** Layout › extra space (dp) above / below the Home icon grid. */
    var homePadTop: Int get() = sp.getInt("home_pad_top", 0); set(v) = sp.edit().putInt("home_pad_top", v).apply()
    var homePadBottom: Int get() = sp.getInt("home_pad_bottom", 0); set(v) = sp.edit().putInt("home_pad_bottom", v).apply()
    // Strict grid fine-tuning (dp, relative to the iOS reference: 0 = as measured)
    var stSide: Int get() = sp.getInt("st_side", 0); set(v) = sp.edit().putInt("st_side", v).apply()
    var stLabelPill: Int get() = sp.getInt("st_label_pill", 0); set(v) = sp.edit().putInt("st_label_pill", v).apply()
    var stPillPlate: Int get() = sp.getInt("st_pill_plate", 0); set(v) = sp.edit().putInt("st_pill_plate", v).apply()
    var stPlateH: Int get() = sp.getInt("st_plate_h", 0); set(v) = sp.edit().putInt("st_plate_h", v).apply()
    var stPlateInset: Int get() = sp.getInt("st_plate_inset", 0); set(v) = sp.edit().putInt("st_plate_inset", v).apply()
    var stDockSpacing: Int get() = sp.getInt("st_dock_spacing", 0); set(v) = sp.edit().putInt("st_dock_spacing", v).apply()
    var stPlateBottom: Int get() = sp.getInt("st_plate_bottom", 0); set(v) = sp.edit().putInt("st_plate_bottom", v).apply()
    var appsLabels: Boolean get() = sp.getBoolean("apps_labels", true); set(v) = sp.edit().putBoolean("apps_labels", v).apply()
    var swipeDownNotifications: Boolean get() = sp.getBoolean("swipe_down_notif", true); set(v) = sp.edit().putBoolean("swipe_down_notif", v).apply()
    /** Swiping up on Home opens search instead of the Apps screen. */
    /** Web search in the app search (suggestions and "search the web" rows); off keeps search on the device. */
    var webSuggestions: Boolean get() = sp.getBoolean("web_suggestions", true); set(v) = sp.edit().putBoolean("web_suggestions", v).apply()
    /** Suggested apps (the Recent row) in the app search while nothing is typed. */
    var suggestedApps: Boolean get() = sp.getBoolean("suggested_apps", true); set(v) = sp.edit().putBoolean("suggested_apps", v).apply()
    /** Recent contacts in the app search while nothing is typed. */
    var contactsSearch: Boolean get() = sp.getBoolean("contacts_search", true); set(v) = sp.edit().putBoolean("contacts_search", v).apply()
    var swipeUpSearch: Boolean get() = sp.getBoolean("swipe_up_search", false); set(v) = sp.edit().putBoolean("swipe_up_search", v).apply()
    /**
     * Swiping down on Home opens search instead of the notification panel, and swiping up always opens the Apps
     * screen (overrides [swipeDownNotifications] and [swipeUpSearch]); off by default.
     */
    var swipeDownSearch: Boolean get() = sp.getBoolean("swipe_down_search", false); set(v) = sp.edit().putBoolean("swipe_down_search", v).apply()
    /** Home shows no Search button (its row stays empty); search then fades in rather than grow out of the button. */
    var hideSearchRow: Boolean get() = sp.getBoolean("hide_search_row", false); set(v) = sp.edit().putBoolean("hide_search_row", v).apply()
    var lockLayout: Boolean get() = sp.getBoolean("lock_layout", false); set(v) = sp.edit().putBoolean("lock_layout", v).apply()
    var addNewApps: Boolean get() = sp.getBoolean("add_new_apps", false); set(v) = sp.edit().putBoolean("add_new_apps", v).apply()
    /** Dark icons (Icon theme › Dark): every app's icon on a dark plate (IconFactory.createDark); the one icon theme. */
    var darkIcons: Boolean get() = sp.getBoolean("dark_icons", false); set(v) = sp.edit().putBoolean("dark_icons", v).apply()
    /** Icons › Icon shape (IconShape.SQUIRCLE, CIRCLE, …). Setting it moves IconShape.current along with it. */
    var iconShape: String get() = sp.getString("icon_shape", null)?.takeIf { it in com.oneuiclone.home.icons.IconShape.ALL } ?: com.oneuiclone.home.icons.IconShape.SQUIRCLE
        set(v) { sp.edit().putString("icon_shape", v).apply(); com.oneuiclone.home.icons.IconShape.current = v }
    /**
     * Icons › Folder icons (round folders only): FolderIconView.INSIDE, OUTSIDE (the apps poke out past the edge) or
     * PIXEL (four apps, as Pixel Launcher). 0.199 saved Outside as folder_pop_out. Setting it moves FolderIconView.style
     * along with it.
     */
    var folderIcons: String
        get() = sp.getString("folder_icons", null)
            ?: if (sp.getBoolean("folder_pop_out", false)) com.oneuiclone.home.ui.FolderIconView.OUTSIDE else com.oneuiclone.home.ui.FolderIconView.INSIDE
        set(v) { sp.edit().putString("folder_icons", v).remove("folder_pop_out").apply(); com.oneuiclone.home.ui.FolderIconView.style = v }
    /** Icons › Keep folders and widgets squircle: they stay One UI's squircle whatever the icon shape. Setting it moves IconShape.keepSquircle along with it. */
    var keepSquircle: Boolean get() = sp.getBoolean("keep_squircle", false)
        set(v) { sp.edit().putBoolean("keep_squircle", v).apply(); com.oneuiclone.home.icons.IconShape.keepSquircle = v }
    /** Good Lock Home Up "pop-up folder" style. */
    var popupFolders: Boolean get() = sp.getBoolean("popup_folders", false)
        set(v) { sp.edit().putBoolean("popup_folders", v).apply(); com.oneuiclone.home.ui.FolderIconView.popupFolders = v }
    /** First-run setup (SetupActivity) has been shown; it opens by itself only once. */
    var setupShown: Boolean get() = sp.getBoolean("setup_shown", false); set(v) = sp.edit().putBoolean("setup_shown", v).apply()
    /** Badge look (0.263, design opinion 5): [BADGE_ORANGE] (One UI), [BADGE_MATCHED] (cream pill, number in a deep shade of the Icon colour) or [BADGE_QUIET] (a cream dot). */
    var badgeStyle: String get() = sp.getString("badge_style", BADGE_MATCHED) ?: BADGE_MATCHED; set(v) = sp.edit().putString("badge_style", v).apply()
    var badges: Boolean get() = sp.getBoolean("badges", true); set(v) = sp.edit().putBoolean("badges", v).apply()
    var badgeNumbers: Boolean get() = sp.getBoolean("badge_numbers", true); set(v) = sp.edit().putBoolean("badge_numbers", v).apply()
    /** Blur the wallpaper behind the Home screen; [homeBlurAmount] is % of the Apps screen blur. */
    var homeBlur: Boolean get() = sp.getBoolean("home_blur", false); set(v) = sp.edit().putBoolean("home_blur", v).apply()
    var homeBlurAmount: Int get() = sp.getInt("home_blur_amount", 40); set(v) = sp.edit().putInt("home_blur_amount", v).apply()
    /** Blur behind the Apps screen and search, 0..100 % of the full blur. */
    var appsBlurAmount: Int get() = sp.getInt("apps_blur_amount", 60); set(v) = sp.edit().putInt("apps_blur_amount", v).apply()
    var searchBlurAmount: Int get() = sp.getInt("search_blur_amount", 60); set(v) = sp.edit().putInt("search_blur_amount", v).apply()
    /** Extra space (dp) between the rows of icons on the Apps screen. */
    var appsIconSpacing: Int get() = sp.getInt("apps_icon_spacing", 0); set(v) = sp.edit().putInt("apps_icon_spacing", v).apply()
    // Liquid glass on the search bars, the Home search button and the dock plate, 0..100 % (ui/LiquidGlass.kt)
    var glassRefraction: Int get() = sp.getInt("glass_refraction", 50); set(v) = sp.edit().putInt("glass_refraction", v).apply()
    var glassReflection: Int get() = sp.getInt("glass_reflection", 50); set(v) = sp.edit().putInt("glass_reflection", v).apply()
    // each surface has its own rim strength
    var glassRimDrawer: Int get() = sp.getInt("glass_rim_drawer", 60); set(v) = sp.edit().putInt("glass_rim_drawer", v).apply()
    var glassRimSearch: Int get() = sp.getInt("glass_rim_search", 60); set(v) = sp.edit().putInt("glass_rim_search", v).apply()
    var glassRimHome: Int get() = sp.getInt("glass_rim_home", 60); set(v) = sp.edit().putInt("glass_rim_home", v).apply()
    var glassRimDock: Int get() = sp.getInt("glass_rim_dock", 60); set(v) = sp.edit().putInt("glass_rim_dock", v).apply()
    var glassShadow: Int get() = sp.getInt("glass_shadow", 40); set(v) = sp.edit().putInt("glass_shadow", v).apply()
    var appsIconPad: Int get() = sp.getInt("apps_icon_pad", 0); set(v) = sp.edit().putInt("apps_icon_pad", v).apply()
    var appsBarTransparency: Int get() = sp.getInt("apps_bar_transparency", -1); set(v) = sp.edit().putInt("apps_bar_transparency", v).apply()
    var appsBarBlur: Int get() = sp.getInt("apps_bar_blur", 60); set(v) = sp.edit().putInt("apps_bar_blur", v).apply()
    var searchBarTransparency: Int get() = sp.getInt("search_bar_transparency", -1); set(v) = sp.edit().putInt("search_bar_transparency", v).apply()
    var searchBarBlur: Int get() = sp.getInt("search_bar_blur", 60); set(v) = sp.edit().putInt("search_bar_blur", v).apply()
    // Apps screen and App search looks (Customization), 0..100 %
    var drawerTint: Int get() = sp.getInt("drawer_tint", 65); set(v) = sp.edit().putInt("drawer_tint", v).apply()
    var drawerRim: Int get() = sp.getInt("drawer_rim", 60); set(v) = sp.edit().putInt("drawer_rim", v).apply()
    var drawerRefraction: Int get() = sp.getInt("drawer_refraction", 50); set(v) = sp.edit().putInt("drawer_refraction", v).apply()
    var drawerBarOpacity: Int get() = sp.getInt("drawer_bar_opacity", 75); set(v) = sp.edit().putInt("drawer_bar_opacity", v).apply()
    var drawerBarShadow: Int get() = sp.getInt("drawer_bar_shadow", 40); set(v) = sp.edit().putInt("drawer_bar_shadow", v).apply()
    var drawerBarRefraction: Int get() = sp.getInt("drawer_bar_refraction", 50); set(v) = sp.edit().putInt("drawer_bar_refraction", v).apply()
    var drawerBarRim: Int get() = sp.getInt("drawer_bar_rim", 80); set(v) = sp.edit().putInt("drawer_bar_rim", v).apply()
    var searchTint: Int get() = sp.getInt("search_tint", 55); set(v) = sp.edit().putInt("search_tint", v).apply()
    var searchRefraction: Int get() = sp.getInt("search_refraction", 30); set(v) = sp.edit().putInt("search_refraction", v).apply()
    var searchBarShadow: Int get() = sp.getInt("search_bar_shadow", 40); set(v) = sp.edit().putInt("search_bar_shadow", v).apply()
    var searchBarRefraction: Int get() = sp.getInt("search_bar_refraction", 50); set(v) = sp.edit().putInt("search_bar_refraction", v).apply()
    var pillBlur: Int get() = sp.getInt("pill_blur", 100); set(v) = sp.edit().putInt("pill_blur", v).apply()
    var pillRefraction: Int get() = sp.getInt("pill_refraction", 50); set(v) = sp.edit().putInt("pill_refraction", v).apply()
    var dockTint: Int get() = sp.getInt("dock_tint", 25); set(v) = sp.edit().putInt("dock_tint", v).apply()
    var dockRefraction: Int get() = sp.getInt("dock_refraction", 50); set(v) = sp.edit().putInt("dock_refraction", v).apply()
    var drawerShadow: Int get() = sp.getInt("drawer_shadow", 50); set(v) = sp.edit().putInt("drawer_shadow", v).apply()
    var pillShadow: Int get() = sp.getInt("pill_shadow", 25); set(v) = sp.edit().putInt("pill_shadow", v).apply()
    var dockShadow: Int get() = sp.getInt("dock_shadow", 20); set(v) = sp.edit().putInt("dock_shadow", v).apply()
    var drawerReflection: Int get() = sp.getInt("drawer_reflection", 0); set(v) = sp.edit().putInt("drawer_reflection", v).apply()
    var drawerBarReflection: Int get() = sp.getInt("drawer_bar_reflection", 0); set(v) = sp.edit().putInt("drawer_bar_reflection", v).apply()
    var searchReflection: Int get() = sp.getInt("search_reflection", 0); set(v) = sp.edit().putInt("search_reflection", v).apply()
    var searchBarReflection: Int get() = sp.getInt("search_bar_reflection", 0); set(v) = sp.edit().putInt("search_bar_reflection", v).apply()
    var pillReflection: Int get() = sp.getInt("pill_reflection", 50); set(v) = sp.edit().putInt("pill_reflection", v).apply()
    var dockReflection: Int get() = sp.getInt("dock_reflection", 50); set(v) = sp.edit().putInt("dock_reflection", v).apply()
    var pillLift: Int get() = sp.getInt("pill_lift", 0); set(v) = sp.edit().putInt("pill_lift", v).apply()
    var dockIconLift: Int get() = sp.getInt("dock_icon_lift", 0); set(v) = sp.edit().putInt("dock_icon_lift", v).apply()
    var dockTransparency: Int get() = sp.getInt("dock_transparency", -1); set(v) = sp.edit().putInt("dock_transparency", v).apply()
    var dockBlur: Int get() = sp.getInt("dock_blur", 60); set(v) = sp.edit().putInt("dock_blur", v).apply()
    var homePillTransparency: Int get() = sp.getInt("home_pill_transparency", com.oneuiclone.home.widgets.WidgetStyles.FOLDER_DEFAULT_TRANSPARENCY); set(v) = sp.edit().putInt("home_pill_transparency", v).apply()
    /** 0..1 of the full blur, 0 when off. */
    val homeBlurLevel: Float get() = if (homeBlur) homeBlurAmount / 100f else 0f

    companion object {
        const val BADGE_ORANGE = "orange"
        const val BADGE_MATCHED = "matched"
        const val BADGE_QUIET = "quiet"
        /** Keys applied live by the launcher (no view rebuild when only these change). */
        fun isLive(key: String) = key.startsWith("home_blur")
    }
}
