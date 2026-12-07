package com.oneuiclone.home.icons

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RotateDrawable
import android.util.LruCache
import java.text.Collator
import java.util.concurrent.ConcurrentHashMap

/** Lightweight summary of an installed third-party Android icon pack. */
data class IconPackInfo(
    val packageName: String,
    val label: String,
)

/** Loaded third-party icon pack with cached `appfilter.xml` and resource ID lookups. */
class IconPack(
    val packageName: String,
    val label: String,
    val resources: Resources,
    val filter: AppFilter,
    private val themeResId: Int = 0,
) {
    /** Unthemed app fallback assets resolved from the pack's resources. */
    class MaskAssets(
        val back: Drawable?,
        val mask: Drawable?,
        val upon: Drawable?,
        val scale: Float,
    )

    private val idCache = ConcurrentHashMap<String, Int>()

    /**
     * Loads a themed drawable for `(component, pkg)` from this pack, checking dynamic calendar
     * icons first, then exact component, then package fallback, and applying dynamic clock hand
     * angles when configured in `<dynamic-clock>`. Returns `null` if the app is not themed.
     */
    fun loadDrawable(
        component: ComponentName?,
        pkg: String,
        densityDpi: Int,
        calendarDay: Int,
        hour24: Int,
        minute: Int,
        second: Int,
    ): Drawable? {
        val cls = component?.className
        for (calName in filter.calendarCandidates(pkg, cls, calendarDay)) {
            loadByName(calName, densityDpi)?.let { return it }
        }
        val drawableName = filter.drawableFor(pkg, cls) ?: return null
        val drawable = loadByName(drawableName, densityDpi) ?: return null
        filter.clockFor(drawableName)?.let { clock ->
            applyClockHands(drawable, clock, hour24, minute, second)
        }
        return drawable
    }

    /**
     * Loads deterministic fallback masking assets (`iconback`, `iconmask`, `iconupon`, `scale`) for
     * an unthemed app identified by [seed], or `null` if this pack defines no usable masking assets.
     */
    fun loadMaskAssets(seed: String, densityDpi: Int): MaskAssets? {
        if (!filter.hasMasking()) return null
        val back = filter.iconBackFor(seed)?.let { loadByName(it, densityDpi) }
        val mask = filter.iconMaskFor(seed)?.let { loadByName(it, densityDpi) }
        val upon = filter.iconUponFor(seed)?.let { loadByName(it, densityDpi) }
        if (back == null && mask == null && upon == null) return null
        return MaskAssets(back, mask, upon, filter.scale)
    }

    private fun makeTheme(): Resources.Theme = resources.newTheme().apply {
        applyStyle(if (themeResId != 0) themeResId else android.R.style.Theme_DeviceDefault_DayNight, true)
    }

    private fun loadByName(name: String, densityDpi: Int): Drawable? {
        val id = resolveDrawableId(name)
        if (id == 0) return null
        return try {
            val d = try {
                resources.getDrawableForDensity(id, densityDpi, null)
            } catch (_: Exception) {
                try {
                    resources.getDrawableForDensity(id, densityDpi, makeTheme())
                } catch (_: Exception) {
                    resources.getDrawable(id, null)
                }
            } ?: return null
            val out = d.constantState?.newDrawable(resources)?.mutate() ?: d.mutate()
            if (out.canApplyTheme()) {
                runCatching { out.applyTheme(makeTheme()) }
            }
            out
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveDrawableId(name: String): Int = idCache.computeIfAbsent(name) { key ->
        val clean = key.substringBeforeLast('.').trim()
        if (clean.isEmpty()) 0
        else {
            val dId = resources.getIdentifier(clean, "drawable", packageName)
            if (dId != 0) dId else resources.getIdentifier(clean, "mipmap", packageName)
        }
    }

    private fun applyClockHands(
        drawable: Drawable,
        clock: AppFilter.DynamicClock,
        hour24: Int,
        minute: Int,
        second: Int,
    ) {
        val layers: LayerDrawable = when (drawable) {
            is LayerDrawable -> drawable
            is AdaptiveIconDrawable -> drawable.foreground as? LayerDrawable ?: return
            else -> return
        }
        val (hourLevel, minuteLevel, secondLevel) = clock.levels(hour24, minute, second)
        setLayerLevel(layers, clock.hourLayerIndex, hourLevel)
        setLayerLevel(layers, clock.minuteLayerIndex, minuteLevel)
        setLayerLevel(layers, clock.secondLayerIndex, secondLevel)
    }

    private fun setLayerLevel(layers: LayerDrawable, index: Int, level: Int) {
        if (index !in 0 until layers.numberOfLayers) return
        val layer = layers.getDrawable(index)?.mutate() ?: return
        if (layer is RotateDrawable) {
            layer.level = level
        }
    }
}

/** Discovers, loads, and caches installed third-party Android icon packs. */
object IconPackManager {

    /** Standard action-based intents supported by Android icon packs. */
    val INTENT_ACTIONS = listOf(
        "org.adw.launcher.THEMES",
        "org.adw.launcher.icons.ACTION_PICK_ICON",
        "com.novalauncher.THEME",
        "com.anddoes.launcher.THEME",
        "com.gau.go.launcherex.theme",
        "com.fede.launcher.THEME_ICONPACK",
        "ch.deletescape.lawnchair.ICONPACK",
        "com.teslacoilsw.launcher.THEME",
        "ginlemon.smartlauncher.THEMES",
        "com.sonymobile.home.ICON_PACK",
        "net.oneplus.launcher.icons.ACTION_PICK_ICON",
        "com.sec.android.app.launcher.THEME",
        "com.samsung.android.themecenter.THEME",
        "com.dlto.atom.launcher.THEME",
        "com.lge.launcher2.THEME",
    )

    /** Standard `ACTION_MAIN` + category intents declared by many Nova/Apex/LauncherPro packs. */
    val INTENT_MAIN_CATEGORIES = listOf(
        "com.anddoes.launcher.THEME",
        "com.teslacoilsw.launcher.THEME",
        "com.fede.launcher.THEME_ICONPACK",
        "com.novalauncher.THEME",
        "com.gau.go.launcherex.theme",
        "com.sec.android.app.launcher.THEME",
    )

    private data class CacheKey(val packageName: String, val night: Boolean)
    private class CachedPack(val lastUpdateTime: Long, val pack: IconPack)

    private val lock = Any()
    private val cache = LruCache<CacheKey, CachedPack>(24)
    @Volatile private var lastDiscovered: List<IconPackInfo> = emptyList()

    /** Last discovered pack list (no I/O), for instant lookups such as Settings search. */
    fun cachedDiscovered(): List<IconPackInfo> = lastDiscovered

    /**
     * Discovers installed third-party icon packs across all standard launcher theme intents,
     * deduplicated by package name and sorted alphabetically by display label.
     */
    @Suppress("DEPRECATION")
    fun discover(context: Context): List<IconPackInfo> {
        val pm = context.packageManager
        val found = LinkedHashMap<String, String>()

        fun query(intent: Intent) {
            val matches = try {
                pm.queryIntentActivities(intent, PackageManager.GET_META_DATA)
            } catch (_: Exception) {
                emptyList()
            }
            for (ri in matches) {
                val pkg = ri.activityInfo?.packageName ?: continue
                if (pkg == context.packageName || pkg in found) continue
                if (!hasAppFilter(pm, pkg)) continue
                val label = resolveLabel(pm, pkg) ?: ri.loadLabel(pm)?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: pkg
                found[pkg] = label
            }
        }

        for (action in INTENT_ACTIONS) query(Intent(action))
        for (cat in INTENT_MAIN_CATEGORIES) query(Intent(Intent.ACTION_MAIN).addCategory(cat))

        val collator = Collator.getInstance()
        val list = found.entries.map { (pkg, label) -> IconPackInfo(pkg, label) }
            .sortedWith { a, b -> collator.compare(a.label, b.label) }
        lastDiscovered = list
        return list
    }

    /** Returns true if [packageName] is currently installed and accessible. */
    fun isInstalled(context: Context, packageName: String): Boolean {
        if (packageName.isBlank()) return false
        return try {
            context.packageManager.getPackageInfo(packageName, 0) != null
        } catch (_: Exception) {
            false
        }
    }

    /** Fast display label lookup for an installed icon pack without parsing `appfilter.xml`. */
    fun labelOf(context: Context, packageName: String): String? {
        if (packageName.isBlank()) return null
        return resolveLabel(context.packageManager, packageName)
    }

    /**
     * Loads and caches [IconPack] for [packageName] configured for [night] (`UI_MODE_NIGHT_YES` when
     * true, `UI_MODE_NIGHT_NO` when false), or returns `null` if uninstalled/unreadable.
     */
    fun load(context: Context, packageName: String, night: Boolean): IconPack? {
        if (packageName.isBlank()) return null
        val appCtx = context.applicationContext ?: context
        val pm = appCtx.packageManager
        val info = try {
            pm.getPackageInfo(packageName, 0)
        } catch (_: Exception) {
            invalidate(packageName)
            return null
        }
        val updatedAt = info.lastUpdateTime
        val key = CacheKey(packageName, night)
        synchronized(lock) {
            cache.get(key)?.takeIf { it.lastUpdateTime == updatedAt }?.let { return it.pack }
        }
        val appInfo = info.applicationInfo ?: try {
            pm.getApplicationInfo(packageName, 0)
        } catch (_: Exception) {
            return null
        }
        val res = loadResources(appCtx, pm, packageName, appInfo, night) ?: return null
        val label = resolveLabel(pm, packageName) ?: packageName
        val filter = loadAppFilter(res, packageName)
        val pack = IconPack(packageName, label, res, filter, appInfo.theme)
        synchronized(lock) {
            cache.put(key, CachedPack(updatedAt, pack))
        }
        return pack
    }

    /**
     * Loads [packageName]'s resources with only `UI_MODE_NIGHT_MASK` overridden to [night], keeping
     * density, locale, and system Material You dynamic colour overlays in sync with the device.
     */
    private fun loadResources(
        appCtx: Context,
        pm: PackageManager,
        packageName: String,
        appInfo: ApplicationInfo,
        night: Boolean,
    ): Resources? {
        val wantedNight = if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        val overrideConfig = Configuration().apply { uiMode = wantedNight }
        var res = try {
            pm.getResourcesForApplication(appInfo, overrideConfig)
        } catch (_: Exception) {
            null
        }
        if (res == null || (res.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) != wantedNight) {
            res = try {
                appCtx.createPackageContext(packageName, 0).createConfigurationContext(overrideConfig).resources
            } catch (_: Exception) {
                res ?: try { pm.getResourcesForApplication(packageName) } catch (_: Exception) { null }
            }
        }
        return res
    }

    /** Evicts one package (or all packages when null) from the parsed icon pack cache. */
    fun invalidate(packageName: String? = null) {
        synchronized(lock) {
            if (packageName == null) {
                cache.evictAll()
            } else {
                cache.remove(CacheKey(packageName, false))
                cache.remove(CacheKey(packageName, true))
            }
        }
    }

    private fun resolveLabel(pm: PackageManager, packageName: String): String? = try {
        val ai = pm.getApplicationInfo(packageName, 0)
        pm.getApplicationLabel(ai).toString().trim().takeIf { it.isNotEmpty() }
    } catch (_: Exception) {
        null
    }

    /** Fast existence check for `res/xml/appfilter`, `assets/appfilter.xml`, or `res/raw/appfilter`. */
    private fun hasAppFilter(pm: PackageManager, packageName: String): Boolean {
        val res = try {
            pm.getResourcesForApplication(packageName)
        } catch (_: Exception) {
            return false
        }
        if (res.getIdentifier("appfilter", "xml", packageName) != 0) return true
        if (res.getIdentifier("appfilter", "raw", packageName) != 0) return true
        return try {
            res.assets.open("appfilter.xml").use { true }
        } catch (_: Exception) {
            false
        }
    }

    /** Loads `appfilter.xml` from `res/xml/appfilter`, `assets/appfilter.xml`, or `res/raw/appfilter`. */
    private fun loadAppFilter(res: Resources, packageName: String): AppFilter {
        // 1. res/xml/appfilter.xml (compiled binary XML)
        val xmlId = res.getIdentifier("appfilter", "xml", packageName)
        if (xmlId != 0) {
            val parsed = try {
                res.getXml(xmlId).use { AppFilterParser.parsePullParser(it) }
            } catch (_: Exception) {
                AppFilter.EMPTY
            }
            if (!parsed.isEmpty) return parsed
        }
        // 2. assets/appfilter.xml (plain text XML)
        try {
            res.assets.open("appfilter.xml").use { stream ->
                val parsed = AppFilterParser.parseXml(stream)
                if (!parsed.isEmpty) return parsed
            }
        } catch (_: Exception) {
            // Fall through to res/raw
        }
        // 3. res/raw/appfilter.xml (plain text XML)
        val rawId = res.getIdentifier("appfilter", "raw", packageName)
        if (rawId != 0) {
            try {
                res.openRawResource(rawId).use { stream ->
                    val parsed = AppFilterParser.parseXml(stream)
                    if (!parsed.isEmpty) return parsed
                }
            } catch (_: Exception) {
                // Empty fallback
            }
        }
        return AppFilter.EMPTY
    }
}
