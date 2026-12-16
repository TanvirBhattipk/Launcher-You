package com.oneuiclone.home.model

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import com.oneuiclone.home.icons.IconFactory
import java.text.Collator
import java.util.concurrent.Executors

/** Stable key for an app entry: component + user serial. */
data class AppKey(val component: ComponentName, val userSerial: Long) {
    fun flatten() = component.flattenToString() + "#" + userSerial

    companion object {
        fun parse(s: String): AppKey? {
            val i = s.lastIndexOf('#')
            if (i < 0) return null
            val cn = ComponentName.unflattenFromString(s.substring(0, i)) ?: return null
            return AppKey(cn, s.substring(i + 1).toLongOrNull() ?: return null)
        }
    }
}

class AppInfo(
    val key: AppKey,
    val user: UserHandle,
    val label: String,
    /** Home screen / folder icon (dark when Dark icons is on). */
    var icon: Bitmap,
    val activityInfo: LauncherActivityInfo,
    /** The app's own icon, in its own colours. */
    val drawerIcon: Bitmap = icon,
)

/**
 * Loads all launchable activities for every profile, renders One UI icons off the main thread, and
 * keeps them in memory (icons are pre-baked so drawing never re-applies mask/emboss).
 */
class AppRepository(private val context: Context, private val iconFactory: IconFactory, var iconSizePx: Int) {

    /** Dark icons for every app (IconFactory.createDark). */
    @Volatile var darkIcons = false
    /** The icon shape the icons were last cut to (IconFactory reads IconShape.current as it draws). */
    @Volatile var iconShape = com.oneuiclone.home.icons.IconShape.SQUIRCLE

    interface Listener { fun onAppsChanged(apps: List<AppInfo>) }

    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "app-loader").apply { priority = Thread.NORM_PRIORITY } }
    private val listeners = mutableListOf<Listener>()

    @Volatile var apps: List<AppInfo> = emptyList(); private set
    private val byKey = HashMap<AppKey, AppInfo>()

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String?, user: UserHandle?) = reload()
        override fun onPackageAdded(packageName: String?, user: UserHandle?) = reload()
        override fun onPackageChanged(packageName: String?, user: UserHandle?) = reload()
        override fun onPackagesAvailable(packageNames: Array<out String>?, user: UserHandle?, replacing: Boolean) = reload()
        override fun onPackagesUnavailable(packageNames: Array<out String>?, user: UserHandle?, replacing: Boolean) = reload()
    }

    init {
        launcherApps.registerCallback(callback, main)
    }

    fun addListener(l: Listener) { listeners += l; if (apps.isNotEmpty()) l.onAppsChanged(apps) }

    fun get(key: AppKey): AppInfo? = synchronized(byKey) { byKey[key] }

    fun serialOf(user: UserHandle) = userManager.getSerialNumberForUser(user)

    fun findByPackage(pkg: String, user: UserHandle = Process.myUserHandle()): AppInfo? =
        apps.firstOrNull { it.key.component.packageName == pkg && it.user == user }

    /** Where an app missing from [apps] is (see [whereIs]). */
    sealed class Missing
    /** Uninstalled, or its profile is gone. */
    object Gone : Missing()
    /** Still installed, under another activity (an update renamed it). */
    class Moved(val key: AppKey) : Missing()
    /** Still installed but not listed for now: being updated, disabled, or its profile paused or locked. */
    object Away : Missing()

    fun whereIs(key: AppKey): Missing {
        val user = userManager.getUserForSerialNumber(key.userSerial) ?: return Gone
        if (!userManager.isUserUnlocked(user) || userManager.isQuietModeEnabled(user)) return Away
        val pkg = key.component.packageName
        val installed = try { launcherApps.getApplicationInfo(pkg, 0, user) != null }
            catch (_: android.content.pm.PackageManager.NameNotFoundException) { false }
            catch (_: Exception) { return Away }
        if (!installed) return Gone
        return findByPackage(pkg, user)?.let { Moved(it.key) } ?: Away
    }

    /**
     * [force]: re-render every icon. It belongs to this reload, so one already running (some of its icons drawn with the
     * old settings) can't use up a re-render queued behind it, which would then keep those icons.
     */
    fun reload(night: Boolean = iconFactory.isNight(), force: Boolean = false) {
        val size = iconSizePx
        worker.execute {
            val collator = Collator.getInstance()
            val result = ArrayList<AppInfo>()
            val old = synchronized(byKey) { HashMap(byKey) }
            for (user in userManager.userProfiles) {
                val serial = userManager.getSerialNumberForUser(user)
                for (info in launcherApps.getActivityList(null, user)) {
                    if (info.componentName.packageName == context.packageName) continue
                    val key = AppKey(info.componentName, serial)
                    val prev = old[key]
                    val pkg = info.componentName.packageName
                    val kept = prev != null && prev.icon.width == size && prev.label == info.label.toString() && !force
                    val (icon, plain) = if (kept) prev!!.icon to prev.drawerIcon else {
                        val raw = info.getIcon(context.resources.displayMetrics.densityDpi)
                        val d = if (user == Process.myUserHandle()) raw else context.packageManager.getUserBadgedIcon(raw, user)
                        iconFactory.homeIcon(d, size, night, darkIcons, pkg)
                    }
                    result += AppInfo(key, user, info.label.toString(), icon, info, plain)
                }
            }
            result.sortWith { a, b -> collator.compare(a.label, b.label) }
            synchronized(byKey) {
                byKey.clear()
                result.forEach { byKey[it.key] = it }
            }
            main.post {
                apps = result
                listeners.forEach { it.onAppsChanged(result) }
            }
        }
    }

    /** Re-render all icons (size, dark mode change). */
    fun invalidateIcons(newSize: Int) {
        iconSizePx = newSize
        reload(force = true)
    }

    fun destroy() {
        launcherApps.unregisterCallback(callback)
        worker.shutdownNow()
    }
}
