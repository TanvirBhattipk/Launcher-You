package com.oneuiclone.home.icons

import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.os.Bundle
import java.util.Calendar

/**
 * Resolves native dynamic calendar app icons so calendar apps (Google Calendar, AOSP/Etar-style
 * `.dynamic_icons` calendars, and Samsung Calendar on One UI devices) show today's date instead of
 * their static manifest icon ("31").
 *
 * Follows AOSP Launcher3's `IconProvider` protocol:
 *  1. Inspects `<meta-data>` on the launcher activity (and its `targetActivity` when the launcher
 *     entry is an `<activity-alias>`, e.g. Google Calendar's `LaunchActivity` -> `AllInOneActivity`)
 *     and `<application>` for `<pkg>.dynamic_icons` (adaptive icon array of 31 drawables) and
 *     `<pkg>.dynamic_icons_nexus_round`.
 *  2. Loads the drawable at index `DAY_OF_MONTH - 1` from the target package's resources.
 *  3. On Samsung One UI devices, falls back to `PackageManager.semGetApplicationIconForIconTray(pkg, 0)`
 *     for `com.samsung.android.calendar` so Samsung Calendar's `LiveIconLoader` supplies today's live
 *     icon without One UI's baked tray/emboss.
 */
object DynamicCalendarIcon {

    const val GOOGLE_CALENDAR_PKG = "com.google.android.calendar"
    const val GOOGLE_CALENDAR_ACTIVITY = "com.android.calendar.AllInOneActivity"
    const val SAMSUNG_CALENDAR_PKG = "com.samsung.android.calendar"

    private const val META_SUFFIX_DYNAMIC_ICONS = ".dynamic_icons"
    private const val META_SUFFIX_NEXUS_ROUND = ".dynamic_icons_nexus_round"

    private val META_FLAGS = PackageManager.GET_META_DATA or PackageManager.MATCH_UNINSTALLED_PACKAGES

    /**
     * Integer stamp identifying the local calendar date (`year * 1000 + dayOfYear`). Changes on
     * midnight rollover, manual date/time change, timezone crossing midnight, and month jumps
     * (where the weekday changes on Samsung Calendar even if day-of-month matches).
     */
    fun dateStamp(cal: Calendar = Calendar.getInstance()): Int =
        cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)

    /** Zero-based index (`0..30`) into a 31-entry dynamic calendar icon array for [dayOfMonth] (`1..31`). */
    fun dayIndex(dayOfMonth: Int): Int = (dayOfMonth - 1).coerceIn(0, 30)

    /** Fast pre-filter so non-calendar apps skip `PackageManager` metadata IPCs on icon load. */
    fun isCandidatePackage(pkg: String): Boolean =
        pkg.contains("calendar", ignoreCase = true) || pkg.contains("etar", ignoreCase = true)

    /** Ordered `<meta-data>` keys to inspect for a dynamic calendar icon array. */
    fun metadataKeysFor(pkg: String): List<String> = buildList(3) {
        add("$pkg$META_SUFFIX_DYNAMIC_ICONS")
        add("$pkg$META_SUFFIX_NEXUS_ROUND")
        if (pkg != GOOGLE_CALENDAR_PKG) {
            add("$GOOGLE_CALENDAR_PKG$META_SUFFIX_DYNAMIC_ICONS")
        }
    }

    /** Resolves an `<activity-alias>` `targetActivity` string relative to [pkg] into a full class name. */
    fun resolveTargetClassName(pkg: String, targetActivity: String?): String? {
        val raw = targetActivity?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return when {
            raw.startsWith(".") -> "$pkg$raw"
            '.' !in raw -> "$pkg.$raw"
            else -> raw
        }
    }

    /** Resolves an `<activity-alias>` `targetActivity` string relative to [pkg]. */
    fun resolveTargetComponent(pkg: String, targetActivity: String?): ComponentName? =
        resolveTargetClassName(pkg, targetActivity)?.let { ComponentName(pkg, it) }

    /**
     * Loads today's dynamic calendar drawable for [info] at [densityDpi], or `null` if the app does
     * not expose a dynamic calendar icon. The returned drawable is unbadged (matching
     * [LauncherActivityInfo.getIcon]).
     */
    fun load(
        context: Context,
        info: LauncherActivityInfo,
        densityDpi: Int,
        cal: Calendar = Calendar.getInstance(),
    ): Drawable? {
        val pkg = info.componentName.packageName
        if (!isCandidatePackage(pkg)) return null
        val day = cal.get(Calendar.DAY_OF_MONTH)
        loadFromMetadata(context.packageManager, info.componentName, info.applicationInfo, densityDpi, day)
            ?.let { return it }
        if (pkg == SAMSUNG_CALENDAR_PKG) {
            loadSamsungLiveIcon(context.packageManager, pkg)?.let { return it }
        }
        return null
    }

    /** Loads today's dynamic calendar drawable if supported, otherwise [LauncherActivityInfo.getIcon]. */
    fun loadOrDefault(
        context: Context,
        info: LauncherActivityInfo,
        densityDpi: Int,
        cal: Calendar = Calendar.getInstance(),
    ): Drawable = load(context, info, densityDpi, cal) ?: info.getIcon(densityDpi)

    private fun loadFromMetadata(
        pm: PackageManager,
        component: ComponentName,
        appInfo: ApplicationInfo,
        densityDpi: Int,
        dayOfMonth: Int,
    ): Drawable? {
        val pkg = component.packageName
        val keys = metadataKeysFor(pkg)
        val arrayResId = findDynamicIconsArrayId(pm, component, pkg, keys)
        if (arrayResId == Resources.ID_NULL) return null

        val resources = try {
            pm.getResourcesForApplication(appInfo)
        } catch (_: Exception) {
            try {
                pm.getResourcesForApplication(pkg)
            } catch (_: Exception) {
                return null
            }
        }

        val iconResId = try {
            val ta = resources.obtainTypedArray(arrayResId)
            try {
                val idx = dayIndex(dayOfMonth)
                if (idx < ta.length()) ta.getResourceId(idx, Resources.ID_NULL) else Resources.ID_NULL
            } finally {
                ta.recycle()
            }
        } catch (_: Exception) {
            Resources.ID_NULL
        }
        if (iconResId == Resources.ID_NULL) return null

        val drawable = try {
            resources.getDrawableForDensity(iconResId, densityDpi, null)
        } catch (_: Exception) {
            try {
                resources.getDrawable(iconResId, null)
            } catch (_: Exception) {
                null
            }
        } ?: return null

        return drawable.constantState?.newDrawable(resources)?.mutate() ?: drawable.mutate()
    }

    private fun findDynamicIconsArrayId(
        pm: PackageManager,
        component: ComponentName,
        pkg: String,
        keys: List<String>,
    ): Int {
        val checkedComponents = HashSet<ComponentName>(3)

        fun extract(meta: Bundle?): Int {
            if (meta == null) return Resources.ID_NULL
            for (key in keys) {
                val id = meta.getInt(key, Resources.ID_NULL)
                if (id != Resources.ID_NULL) return id
            }
            return Resources.ID_NULL
        }

        fun checkActivity(cn: ComponentName): Pair<Int, String?> {
            if (!checkedComponents.add(cn)) return Resources.ID_NULL to null
            val ai = try {
                pm.getActivityInfo(cn, PackageManager.ComponentInfoFlags.of(META_FLAGS.toLong()))
            } catch (_: Exception) {
                return Resources.ID_NULL to null
            }
            return extract(ai.metaData) to ai.targetActivity
        }

        // 1. Launcher activity (or activity-alias) itself, plus its targetActivity if aliased
        val (primaryId, targetActivity) = checkActivity(component)
        if (primaryId != Resources.ID_NULL) return primaryId

        resolveTargetComponent(pkg, targetActivity)?.let { targetCn ->
            val (targetId, _) = checkActivity(targetCn)
            if (targetId != Resources.ID_NULL) return targetId
        }

        // 2. Google Calendar's AllInOneActivity (AOSP IconProvider's canonical metadata host)
        if (pkg == GOOGLE_CALENDAR_PKG) {
            val (gcalId, _) = checkActivity(ComponentName(pkg, GOOGLE_CALENDAR_ACTIVITY))
            if (gcalId != Resources.ID_NULL) return gcalId
        }

        // 3. Application-level <meta-data> fallback for calendar apps that declare it on <application>
        val appMeta = try {
            pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(META_FLAGS.toLong())).metaData
        } catch (_: Exception) {
            null
        }
        return extract(appMeta)
    }

    /**
     * On Samsung One UI devices, `semGetApplicationIconForIconTray(pkg, 0)` runs Samsung Calendar's
     * `LiveIconLoader` without adding One UI's pre-baked tray/emboss (mode `0`). Returns `null` on
     * non-Samsung devices or if hidden-API access is blocked.
     */
    private fun loadSamsungLiveIcon(pm: PackageManager, pkg: String): Drawable? = runCatching {
        val method = PackageManager::class.java.getMethod(
            "semGetApplicationIconForIconTray",
            String::class.java,
            Int::class.javaPrimitiveType,
        )
        method.invoke(pm, pkg, 0) as? Drawable
    }.getOrNull()
}
