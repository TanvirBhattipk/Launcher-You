package com.oneuiclone.home.widgets

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.Bundle
import android.os.Process
import android.view.ViewGroup
import android.widget.RemoteViews
import com.oneuiclone.home.R
import com.oneuiclone.home.icons.IconFactory
import com.oneuiclone.home.model.AppInfo
import com.oneuiclone.home.model.AppUsage
import com.oneuiclone.home.model.QuickOpenRecents
import com.oneuiclone.home.settings.Prefs
import com.oneuiclone.home.ui.QuickOpenPanel
import com.oneuiclone.home.ui.SplitGlyph
import kotlin.math.roundToInt

/**
 * The Split widget (1×1): a tap opens [QuickOpenPanel], where you type two apps and they open in split screen, the
 * first on top. On Launchii's Home it is an icon among icons ([tile] with its label); other launchers get the same
 * tile, and a tap opens the panel in [QuickOpenActivity].
 */
object QuickOpenWidget {
    fun provider(context: Context) = ComponentName(context, SplitWidgetProvider::class.java)

    fun isSplit(context: Context, provider: ComponentName) = provider == provider(context)

    fun label(context: Context): String = context.getString(R.string.split_widget)

    /** The widget's glyph in [color]. */
    fun glyph(color: Int): android.graphics.drawable.Drawable = SplitGlyph(color)

    /** What the panel offers: apps of our own profile (bubbles and the split's adjacent launch can't reach a work profile). */
    fun candidates(apps: List<AppInfo>) = apps.filter { it.user == Process.myUserHandle() }

    /**
     * The widget's icon in the icon shape with the widget's glyph (no ring, no name). On Launchii's
     * Home it's frosted like Frosted icons: the plate is [frost] (see-through), with the blurred wallpaper drawn under
     * it by the IconView (plateGlass). Without [frost] (other launchers, where there's no glass) the plate is dark.
     * Other launchers give their own icon shape: [mask], covering [scale] of the tile.
     */
    fun tile(size: Int, frost: Int? = null, mask: Path = IconFactory.maskPath(size.toFloat()), scale: Float = 1f): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val s = size.toFloat()
        c.drawPath(mask, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            if (frost != null) color = frost
            else shader = android.graphics.LinearGradient(0f, 0f, s, s, 0xF2262633.toInt(), 0xF2141419.toInt(), android.graphics.Shader.TileMode.CLAMP)
        })
        val glyph = glyph(0xFFFFFFFF.toInt())
        val g = (s * scale * 0.27f).roundToInt()
        glyph.setBounds(size / 2 - g, size / 2 - g, size / 2 + g, size / 2 + g)
        glyph.draw(c)
        return out
    }

    /** The panel's frosted tint: dark and see-through, so the glass shows. */
    const val FROST = 0x73202024

    /** Whether the widget [appWidgetId] shows its name under it (default: no, the tile sits centred). */
    fun named(context: Context, appWidgetId: Int) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("named_$appWidgetId", false)

    fun setNamed(context: Context, appWidgetId: Int, named: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("named_$appWidgetId", named).apply()

    /** Redraws the widget [appWidgetId] if it is this one. */
    fun updateAnyRemote(context: Context, appWidgetId: Int) {
        val provider = AppWidgetManager.getInstance(context).getAppWidgetInfo(appWidgetId)?.provider ?: return
        if (isSplit(context, provider)) updateRemote(context, appWidgetId)
    }

    private const val PREFS = "split_widget"

    /**
     * The widget as other launchers show it: the tile alone, centred, sized and shaped like the icons around it
     * ([HostLook]); a tap opens the panel in [QuickOpenActivity].
     */
    fun updateRemote(context: Context, appWidgetId: Int, options: Bundle? = null) {
        val tap = PendingIntent.getActivity(context, 0,
            Intent(context, QuickOpenActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val views = HostLook.responsive(HostLook.sizes(context, appWidgetId, options = options)) { size ->
            val look = HostLook.of(context, size)
            RemoteViews(context.packageName, R.layout.quick_open_widget).apply {
                setImageViewBitmap(R.id.quick_open_tile, tile(look.iconPx, mask = look.mask(look.iconPx), scale = look.shapeScale))
                setContentDescription(R.id.quick_open_root, label(context))
                look.applyIcon(this, R.id.quick_open_tile)
                setOnClickPendingIntent(R.id.quick_open_root, tap)
            }
        }
        AppWidgetManager.getInstance(context).updateAppWidget(appWidgetId, views)
    }
}

/** Redrawn whenever the host says how big the widget is (it's placed, the grid changes, the screen turns). */
class SplitWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { QuickOpenWidget.updateRemote(context, it) }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) =
        QuickOpenWidget.updateRemote(context, appWidgetId, newOptions)
}

/**
 * A tap on the Split widget in another launcher (on Launchii's Home the panel opens over Home): the panel in
 * a see-through window that blurs what's behind it, the blur coming and going with the panel ([applyBlur]).
 *
 * Launchii's apps aren't loaded here, so it lists them itself, fast: labels first, then only the icons on show
 * ([Apps]: the most used before the panel opens, the rest in the background or as a search first shows them). The
 * list is kept for the next tap while the process lives.
 */
class QuickOpenActivity : Activity() {
    private var panel: QuickOpenPanel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Back closes the panel with its animation (from Android 16, onBackPressed isn't called)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
            panel?.takeIf { it.isOpen }?.close() ?: finish()
        }
        // the theme's blur and dim are applied as the decor is made: make it first, then start them at nothing
        window.decorView
        applyBlur(0f)
        val look = Apps.look(this)
        val kept = Apps.kept?.takeIf { it.look == look }
        if (kept != null) {
            show(kept)
            Thread { Apps.load(applicationContext, look, kept) }.start()
        } else Thread {
            val apps = Apps.load(applicationContext, look, null)
            runOnUiThread { if (!isFinishing && panel == null) show(apps) }
            apps.drawRest()
        }.start()
    }

    /** The window's blur and dim behind it at [v] (0..1) of the theme's, following the panel's backdrop. */
    private fun applyBlur(v: Float) {
        val radius = (BLUR_DP * resources.displayMetrics.density * v).roundToInt()
        val attrs = window.attributes
        if (attrs.blurBehindRadius == radius && blurLevel >= 0f && kotlin.math.abs(blurLevel - v) < 0.02f) return
        blurLevel = v
        attrs.blurBehindRadius = radius
        attrs.dimAmount = DIM * v
        window.attributes = attrs
    }
    private var blurLevel = -1f

    private fun show(apps: Apps) {
        val usage = AppUsage(this)
        val recents = QuickOpenRecents(this)
        Thread { recents.scan(usage) }.start()                         // for next time
        lateinit var p: QuickOpenPanel
        p = QuickOpenPanel(this, apps.list, apps.scores, null, null, null,
            QuickOpenWidget.FROST,
            onSplit = { top, bottom ->
                usage.launched(top.key); usage.launched(bottom.key)
                recents.split(top, bottom)
                startSplit(top, bottom)
            },
            onClosed = { _ -> finish(); @Suppress("DEPRECATION") overridePendingTransition(0, 0) },
            iconOf = apps::icon,
            onBackdrop = ::applyBlur,
            recent = recents.splits())
        panel = p
        setContentView(p, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        p.requestApplyInsets()
        p.post { p.open() }
    }

    /**
     * The panel's apps (our own profile's, A–Z), their [scores], and their icons in Launchii's style ([look]), each
     * drawn the first time it's asked for ([icon]) unless [drawRest] got to it first.
     */
    class Apps(val look: List<Any>, val list: List<AppInfo>, val scores: Map<com.oneuiclone.home.model.AppKey, Double>,
               private val context: Context, private val drawn: java.util.concurrent.ConcurrentHashMap<com.oneuiclone.home.model.AppKey, Bitmap>) {
        private val size = (context.resources.displayMetrics.density * ICON_DP).roundToInt()
        private val prefs = Prefs(context)
        private val night = look[0] as Boolean
        /** One per thread: an IconFactory's paints aren't shared across threads. */
        private val factories = ThreadLocal.withInitial { IconFactory(context) }

        fun icon(app: AppInfo): Bitmap = drawn[app.key] ?: draw(app).let { drawn.putIfAbsent(app.key, it) ?: it }

        private fun draw(app: AppInfo): Bitmap {
            val f = factories.get()!!
            val d = app.activityInfo.getIcon(context.resources.displayMetrics.densityDpi)
            return runCatching { f.homeIcon(d, size, night, prefs.darkIcons, app.key.component.packageName).first }
                .getOrElse { f.homeIcon(d, size, night, false, app.key.component.packageName).first }
        }

        /** The most used first (what the panel opens on), then everything else, for searches to find drawn. */
        fun drawRest() = list.sortedByDescending { scores[it.key] ?: 0.0 }.forEach { icon(it) }

        companion object {
            /** What the last tap loaded, for the next one. */
            @Volatile var kept: Apps? = null
            private const val ICON_DP = 56
            /** Icons drawn before the panel opens: its most-used grid, and one more for Split's second pick. */
            private const val FIRST = 9

            /** Everything the icons depend on: when it changes, the kept list's icons are redrawn. */
            fun look(context: Context): List<Any> {
                val prefs = Prefs(context)
                val night = (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
                return listOf(night, prefs.darkIcons, prefs.iconShape, context.resources.displayMetrics.density)
            }

            /** Lists the apps and scores them (reusing [old]'s icons), draws the most used, and keeps the result. */
            fun load(context: Context, look: List<Any>, old: Apps?): Apps {
                val me = Process.myUserHandle()
                val serial = context.getSystemService(android.os.UserManager::class.java).getSerialNumberForUser(me)
                val blank = Bitmap.createBitmap(1, 1, Bitmap.Config.ALPHA_8)
                val collator = java.text.Collator.getInstance()
                val list = context.getSystemService(LauncherApps::class.java).getActivityList(null, me)
                    .filter { it.componentName.packageName != context.packageName }
                    .map { AppInfo(com.oneuiclone.home.model.AppKey(it.componentName, serial), me, it.label.toString(), blank, it) }
                    .sortedWith { a, b -> collator.compare(a.label, b.label) }
                val drawn = java.util.concurrent.ConcurrentHashMap<com.oneuiclone.home.model.AppKey, Bitmap>()
                if (old != null) list.forEach { a -> old.drawn[a.key]?.let { drawn[a.key] = it } }
                val apps = Apps(look, list, AppUsage(context).scores(list), context, drawn)
                // drawn side by side: they're what holds up the panel
                val first = list.sortedByDescending { apps.scores[it.key] ?: 0.0 }.take(FIRST).filter { !drawn.containsKey(it.key) }
                val pool = java.util.concurrent.Executors.newFixedThreadPool(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
                pool.invokeAll(first.map { a -> java.util.concurrent.Callable { apps.icon(a) } })
                pool.shutdown()
                kept = apps
                return apps
            }
        }
    }


    /**
     * Split from another launcher (0.143). From Android 17 nothing hidden may start an activity (only Home is let off),
     * and this window is hidden as soon as an app opens over it, so it can't open one app and then the other beside
     * it, as Home does. Instead one app goes adjacent first, into the side stage beside this window, which System UI
     * puts in the main stage. Once that transition has finished (the split has formed) this activity opens the other
     * app into its own half ([fillMain]) and finishes once that covers it ([onStop]). Which app goes to the side stage
     * depends on its half, as this activity saw it last time ([SplitLaunch.learnSide]), so the top app ends up on top.
     * Two fix-ups cover apps whose tasks are still in an old split pair ([onMultiWindowModeChanged], [fillMain]).
     *
     * 0.139–0.142 opened the second app as soon as this activity was in the split (onMultiWindowModeChanged), which
     * comes while System UI is still building it. The app then joined that transition or queued behind it depending
     * on timing, so the result was different every time. Starting both at once fails too: an app whose task is still
     * in an old split pair is moved out of it while the new split forms, and doesn't land in the half.
     */
    private fun startSplit(top: AppInfo, bottom: AppInfo) {
        window.insetsController?.hide(android.view.WindowInsets.Type.ime())
        panel?.visibility = android.view.View.GONE
        applyBlur(0f)
        splitting = true
        val sideTop = SplitLaunch.sideOnTop(this)
        val side = if (sideTop) top else bottom
        splitSide = side
        splitMain = if (sideTop) bottom else top
        if (!SplitLaunch.openAdjacent(this, side, whenDone = ::fillMain)) { finish(); return }
        window.decorView.postDelayed(::fillMain, SPLIT_MAIN_MS)
        window.decorView.postDelayed({ if (!isFinishing) finish() }, SPLIT_HOLD_MS)
    }

    private var splitting = false
    /** The app for the split's main stage, until this activity (by then in that stage) opens it; the side one, until it's checked. */
    private var splitMain: AppInfo? = null
    private var splitSide: AppInfo? = null

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        if (!isInMultiWindowMode || splitMain == null) return
        // System UI clears the old main stage as a split forms, decided when the split is asked for. If the side app's
        // task was still there (it was the main app of an earlier split), it may have been put back out just after
        // landing in the side stage, depending on which of System UI's messages came first. That's done by the time
        // this activity is in the main stage, so this puts it back; if it's in place, this changes nothing. It has to
        // be now: once the split's animation starts, System UI turns adjacent starts from inside off for a second.
        splitSide?.let { SplitLaunch.openAdjacent(this, it) }
        splitSide = null
    }

    private fun fillMain() {
        val main = splitMain ?: return
        splitMain = null
        if (isFinishing) return
        // If its task was left hidden in the side stage (it was the side app of an earlier split), System UI only
        // moves it out of there, behind the split. Then nothing has opened over this activity, which is still resumed
        // (in a split both halves are) once that's done, and started again the app comes into this half.
        SplitLaunch.openInHalf(this, main) { if (!isFinishing && resumed) SplitLaunch.openInHalf(this, main) }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (splitting) SplitLaunch.learnSide(this)                         // put in its half
    }

    override fun onResume() { super.onResume(); resumed = true }
    override fun onPause() { super.onPause(); resumed = false }
    private var resumed = false

    override fun onStop() {
        super.onStop()
        // in a split, stay until the main stage's app has been opened over this activity
        if (!isFinishing && splitMain == null) finish()
    }

    companion object {
        /** The theme's blur and dim behind the window (Theme.OneUiHome.QuickOpen), which the panel fades in and out. */
        private const val BLUR_DP = 40f
        private const val DIM = 0.35f
        /** Opens the main stage's app anyway if the split's transition hasn't reported its end by then. */
        private const val SPLIT_MAIN_MS = 1500L
        /** The longest this activity stays after starting a split: past the second app's launch. */
        private const val SPLIT_HOLD_MS = 3000L
    }
}
