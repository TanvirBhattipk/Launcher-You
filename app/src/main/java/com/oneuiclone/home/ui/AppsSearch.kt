package com.oneuiclone.home.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ArgbEvaluator
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.SearchManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Build
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsAnimation
import android.view.animation.AnimationUtils
import android.view.animation.OvershootInterpolator
import android.view.animation.LinearInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.oneuiclone.home.device.DeviceProfile
import com.oneuiclone.home.model.AppInfo
import com.oneuiclone.home.model.AppKey
import com.oneuiclone.home.motion.Easing
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.math.roundToInt

/**
 * Apps-screen search (One UI 8.5 floating search bar → Finder-style results).
 *
 * The bar grows out of whatever was tapped ([Origin]: the apps-screen pill or the Home screen Search button):
 * size, colour, corners, glyph and hint all morph into the full-width bar, which settles on top of the
 * keyboard on the keyboard's own curve. The keyboard height is remembered between sessions, so the bar heads
 * straight for where the keyboard will end; once the keyboard animates, its exact height and its per-frame
 * position take over, and the bar never sits behind it.
 *
 * Results stack upwards from the bar, best match nearest the thumb: up to 8 apps right above it, Google
 * suggestions above those (as many as fit, at least one), contacts on top (2-column chips that open the contact
 * page). Before anything is typed it shows the 8 most used apps that aren't on Home page 1 under three rows of
 * suggested contacts stretched to fill the space; both come from [SearchSources.snapshot], taken as the search
 * opens, so nothing reshuffles on screen. Everything is sized to fit above the bar and nothing ever scrolls, so a
 * swipe down anywhere goes back Home. The results fade and slide up together as the bar opens; while typing,
 * whatever changed just fades in. The result IME "go" opens is highlighted (Pixel launcher): the first app, else a
 * sum or Settings answer, else contact, else the Play Store answer, else the typed query on Google.
 *
 * From Home it is Spotlight ([beginLift]): the launcher moves and blurs the live Home screen and feeds the progress
 * here ([setLift]) to fade the suggestions in; on commit [raiseKeyboard] brings up the keyboard, whose own frames
 * carry the bar in and the suggestions up.
 */
@SuppressLint("ViewConstructor")
class AppsSearch(
    context: Context,
    private val dp: DeviceProfile,
    private val apps: () -> List<AppInfo>,
    private val onLaunch: (IconView, AppInfo) -> Unit,
    /** Gives result icons the apps screen's icon (theme icons or not) and its long-press / quick options / drag handling. */
    private val configureIcon: (IconView, AppInfo) -> Unit,
    /** Suggestions (taken as the search opens) and contact matches; outlives the search. */
    private val sources: SearchSources,
    /** Apps already on Home page 1 (its icons, folders and the dock): left out of the most-used row. */
    private val firstPage: () -> Set<AppKey>,
        /** The Recent row (shared with the Apps screen). */
    private val recent: RecentRow,
    /** The blurred wallpaper behind the full-screen search, also refracted by the bar. */
    private val glass: WidgetGlass? = null,
    /** The blurred wallpaper the bar refracts (the Search bar's own blur). */
    private val barGlass: WidgetGlass? = null,
    /** App search's glass settings, and the Search bar's. */
    private val spec: PrismalSpec,
    private val barSpec: PrismalSpec,
    /** Home, blurred, behind the results (the blurred Home icons of iOS Spotlight). */
    private val homeBackdrop: HomeBackdrop? = null,
    /** Contacts: the launcher starts [Intent] with its open animation. */
    private val onOpenIntent: (View, Intent) -> Unit,
    private val onRequestContacts: () -> Unit,
    /** A swipe down may close (not while a result is long-pressed or dragged). */
    private val canSwipeHome: () -> Boolean,
    private val onSwipeHome: () -> Unit,
    /** A swipe up: on to the Apps screen. */
    private val onSwipeUp: () -> Unit,
    /** Tap outside / web search: the launcher decides where the bar goes back to ([close]). */
    private val onDismiss: () -> Unit,
    private val onClose: () -> Unit,
) : FrameLayout(context) {

    /** A pill the bar morphs out of and back into: [rect] in root coordinates, the rest relative to its left. */
    class Origin(
        val rect: RectF,
        val fill: Int,
        val glyphLeft: Float,
        val glyphBox: Float,
        val textStart: Float,
        val textSizePx: Float,
        /** The glass the pill shows (Home's folder-glass pill), carried into the bar as it grows; null for none. */
        val glass: WidgetGlass? = null,
        /** The pill's hint and glyph colour; null for the bar's own. */
        val ink: Int? = null,
        /** The pill isn't on screen: the bar stays where it rests and fades with the results instead of morphing. */
        val fade: Boolean = false,
        /** How much of the pill's glass shows (0..1): below 1 for a see-through Apps search bar. */
        val glassOpacity: Float = 1f,
        /** Which glass the pill is, for its rim strength (it blends into the open bar's as it grows). */
        val kind: GlassKind = GlassKind.DRAWER_BAR,
    )

    private val field = EditText(context)
    private val style = SheetStyle.of(context, spec.tintOpacity)
    /** The bar's colours are the Search bar's. */
    private val barStyle = SheetStyle.of(context, barSpec.tintOpacity)
    private val backdrop = DrawerSheet(context, dp, glass, spec, fullScreen = true, homeBackdrop = homeBackdrop, homeScale = 1f - StateController.LIFT_SINK)
    /** The bar's tint colour while it morphs from the tapped pill's to its own. */
    private var barFill = 0
    private val pill = object : FrameLayout(context) {
        private val painter = BarPainter()
        private val box = RectF()
        override fun dispatchDraw(canvas: android.graphics.Canvas) {
            box.set(0f, 0f, width.toFloat(), height.toFloat())
            painter.draw(canvas, this, barGlass, box, barSpec, barFill)
            super.dispatchDraw(canvas)
        }
    }
    /** The pill's action at its end (iOS 26): a mic while nothing is typed, a clear cross once there is a query. */
    private val actionBtn = object : View(context) {
        var clear = false
            set(v) { if (field != v) { field = v; invalidate() } }
        private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        private val box = RectF()
        override fun onDraw(canvas: android.graphics.Canvas) {
            ink.color = barStyle.hint
            ink.strokeWidth = dp.dp(1.9f)
            val cx = width / 2f; val cy = height / 2f
            if (clear) {
                val r = dp.dp(5.5f)
                canvas.drawLine(cx - r, cy - r, cx + r, cy + r, ink)
                canvas.drawLine(cx + r, cy - r, cx - r, cy + r, ink)
            } else {
                val w = dp.dp(4.2f); val h = dp.dp(7.5f)
                box.set(cx - w, cy - h, cx + w, cy + h * 0.55f)
                canvas.drawRoundRect(box, w, w, ink)                                   // the capsule
                box.set(cx - w * 1.9f, cy - h * 0.65f, cx + w * 1.9f, cy + h * 1.25f)
                canvas.drawArc(box, 20f, 140f, false, ink)                             // the cradle
                canvas.drawLine(cx, cy + h * 1.25f, cx, cy + h * 1.65f, ink)           // the stem
            }
        }
    }.apply {
        setOnClickListener {
            if (clear) field.setText("")
            else try { onOpenIntent(this, Intent(android.speech.RecognizerIntent.ACTION_WEB_SEARCH)) } catch (_: Exception) {}
        }
    }
    private val glyph = MagnifierView(context, barStyle.hint)
    private val results = CellLayout(context, dp.appsCols, 2)
    /** The drawer's own cell height, used only for the idle Recent row so its icons sit where they do in the Apps screen. */
    private val drawerCellH get() = dp.appsGrid.height() / dp.appsRows
    /** Thin separator under the Recent row (only while nothing is typed). */
    private val recentLine = View(context).apply { setBackgroundColor(style.divider) }
    private val contactsBox = LinearLayout(context)
    /** Play Store app card (0.286): sits above web results and never steals Enter/highlight from web search. */
    private val playBox = LinearLayout(context)
    private val web = LinearLayout(context)
    /** The answers row (0.230): a sum or settings page, right above the apps/bar. */
    private val answerBox = LinearLayout(context)
    /**
     * The contact "go" opens, as a row right above the bar (0.258): typing "erica" with no app match, Enter opened
     * Erica's chip at the very top while the Play Store row sat by the bar and looked like the target. Her chip stays
     * up top and is highlighted too ([enterTwin]).
     */
    private val contactRowBox = LinearLayout(context)
    /** The contextual quick action under the suggestions (Selfie). */
    private val actionBox = LinearLayout(context)
    private var showMoreSuggestions = false
    /** "Suggestions" with Show More / Show Less at the end, over the app grid. */
    private val suggestHeader = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private val suggestTitle = TextView(context)
    private val suggestToggle = TextView(context)
    private var shownContactRow: Long? = null
    /** The chip of the contact in [contactRowBox], highlighted along with it. */
    private var enterTwin: View? = null
    /**
     * Every contact found while typing in this search. Gboard's autocorrect on Enter replaces "erica" with "Erica" by
     * way of an empty field, which dropped the typed contacts back to the suggestions: the row went and "go" opened
     * the Play Store instead. The contacts are filtered from these as well until the new query answers.
     */
    private val seenContacts = LinkedHashMap<Long, SearchSources.Contact>()
    private val content = LinearLayout(context)
    /** The snapshot this search opened with. */
    private var scores: Map<AppKey, Double> = emptyMap()
    private var suggested: List<SearchSources.Contact> = emptyList()
    private val settings = com.oneuiclone.home.settings.Prefs(context)
    /** What earlier searches learned (taken as the search opens): picks per query, search use, just-used apps. */
    private var picks = SearchSources.Picks(emptyMap(), emptyMap(), emptySet())
    private var answer: Answer? = null
    private var shownAnswer: String? = null
    private var playAnswer: Answer? = null
    private var shownPlayAnswer: String? = null
    /** What there is to show; [render] fits it above the bar. */
    private var appsList: List<AppInfo> = emptyList()
    private var contactsList: List<SearchSources.Contact> = emptyList()
    private var webList: List<String> = emptyList()
    /** What's on screen, so only what changed is rebuilt (and fades in). */
    private var shownApps: List<AppKey> = emptyList()
    private var shownContacts: List<Long> = emptyList()
    private var shownChipHeight = 0
    private var shownWeb: List<String> = emptyList()
    /** The first render of this search: the whole results area rises in instead of each item fading. */
    private var opening = false
    private var pendingSources: Runnable? = null
    private val searchPrefs = context.getSharedPreferences("search", Context.MODE_PRIVATE)
    /** The result IME "go" opens. */
    private var enterTarget: View? = null
    private lateinit var origin: Origin
    /** The bar carries a blur ([layoutPill], a fading bar in Lift-Off). */
    private var pillBlurred = false

    var isOpen = false; private set

    /** Morph progress: 0 = [origin], 1 = full-width bar on the keyboard. */
    private var f = 0f
        set(v) { field = v; fx = v }
    /** [f] as the spring leaves it: past 1 while it overshoots. */
    private var fx = 0f
    private var anim: ValueAnimator? = null
    /** Keyboard height the bar heads for (remembered, then exact); eased when it changes. */
    private var kb = 0f
    private var kbTarget = 0f
    private var kbAnim: ValueAnimator? = null
    /** Lift-Off is driving it ([setLift]); [lift] is where it is (0 = the Home pill, 1 = open). */
    var isLifting = false; private set
    private var lift = 0f
    /** Results rise in (1) or drop in / rise away (−1). */
    private var liftSign = 1f
    /**
     * Spotlight over the live Home screen (opened from Home). [lift] places the suggestions while the gesture runs;
     * the keyboard's own frames then bring the bar up and carry the suggestions to the top.
     */
    private var spot = false
    /** The keyboard's full height (remembered, then exact); never 0, unlike [kbTarget] once it hides. */
    private var spotKb = 1f
    /** The layout has arrived: it stays put even if the keyboard is hidden. */
    private var spotUp = false
    private var keyboardAsked = false
    /** Keyboard height as a close began (0 = it was down, so the close follows [lift] instead). */
    private var closeKb = 0f
    /** Stands in for the keyboard when none comes (hardware keyboard, IME refused): 0..1. */
    private var floorK = 0f
    private var floorAnim: ValueAnimator? = null
    /**
     * The bar's landing bounce ([bounceBar]): the overshoot asked for (px), until the bar's own spring takes over
     * from the lift; then [bounceAnim] runs that spring (from [bounceD0] px below its rest at [bounceV0] px/s, at
     * [bounceT0] ms).
     */
    private var bounceWant = 0f
    private var bounceD0 = 0f
    private var bounceV0 = 0f
    private var bounceT0 = 0L
    private var bounceAnim: ValueAnimator? = null
    /** The bar's way in without the bounce: its top (px) at the first layout of the last frame ([baseAt], ms), and its speed (px/s, down). */
    private var baseTop = Float.NaN
    private var baseAt = 0L
    private var baseV = Float.NaN
    /** No blur on low-RAM (Go) phones. */
    private val liftBlurs = !context.getSystemService(android.app.ActivityManager::class.java).isLowRamDevice
    /** Keyboard inset on screen right now (every frame while it animates). */
    private var ime = 0
    private var imeAnimating = false

    private val argb = ArgbEvaluator()
    private val openGlyphLeft = dp.dp(16f)
    private val openGlyphBox = dp.dp(24f)
    private val openTextStart = dp.dp(16f + 24f + 6f)
    private val openTextSize = 15f * resources.displayMetrics.scaledDensity     // search_bar_text_size
    /** The keyboard's learned, locked height (0.230); [legacyKeyboardKey] is where 0.229 and earlier kept the last one seen. */
    private val keyboardSpot = KeyboardSpot(context)
    private val legacyKeyboardKey = "ime_height_${dp.widthPx}x${dp.heightPx}"
    /**
     * Opening by tap (not Lift-Off): the bar rises with the keyboard, on its timing and curve, rather than on its own
     * clock (0.230). [rise] is how far up it is; until the keyboard starts (or [RISE_WAIT_MS] passes without one) it
     * changes shape where it is, so it never floats over empty space while a late keyboard is still coming.
     */
    private var riseDriven = false
    private var riseStarted = false
    private var rise = 0f
    private var riseAnim: ValueAnimator? = null
    private val riseFallback = Runnable { if (isOpen) startRise(Easing.IME_DURATION, Easing.IME) }

    private val main = Handler(Looper.getMainLooper())
    private val net = Executors.newSingleThreadExecutor { r -> Thread(r, "web-suggest") }
    private val playNet = Executors.newSingleThreadExecutor { r -> Thread(r, "play-suggest") }
    private var pendingFetch: Runnable? = null
    private var pendingPlay: Runnable? = null
    private var pendingInputType: Runnable? = null
    /** Keyboard autocorrect is off for 1–2 word app/contact queries and turns on once per longer web query (0.285). */
    private var autoCorrectOn = false
    /** Confirmed Play Store hero lookups for this search session (normalised query → app, or null if none). */
    private val playCache = HashMap<String, SearchAnswers.PlayApp?>()
    /** Normalised queries whose Google autocomplete suggestions pointed to an app ("<query> app", "apk", …). */
    private val suggestApps = HashSet<String>()

    private val imeCallback = object : WindowInsetsAnimation.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
        private fun WindowInsetsAnimation.isIme() = (typeMask and WindowInsets.Type.ime()) != 0

        override fun onPrepare(animation: WindowInsetsAnimation) {
            if (animation.isIme()) imeAnimating = true
        }

        override fun onStart(animation: WindowInsetsAnimation, bounds: WindowInsetsAnimation.Bounds): WindowInsetsAnimation.Bounds {
            // a held keyboard (Lift-Off) goes where the finger puts it, not to an end state
            if (animation.isIme() && isOpen && (spot || !isLifting)) {
                // the hierarchy already holds the end state: the keyboard's exact final height
                val end = rootWindowInsets?.getInsets(WindowInsets.Type.ime())?.bottom ?: bounds.upperBound.bottom
                // showing: ease onto the exact height on the keyboard's own timing; hiding: ride it down
                if (end > 0) {
                    keyboardComing = true
                    val ms = animation.durationMillis.takeIf { it > 0 } ?: Easing.IME_DURATION
                    retargetKeyboard(end.toFloat(), ms)
                    startRise(ms, animation.interpolator)
                } else retargetKeyboard(0f, 0L)
            }
            return bounds
        }

        override fun onProgress(insets: WindowInsets, running: MutableList<WindowInsetsAnimation>): WindowInsets {
            if (running.any { it.isIme() }) {
                ime = insets.getInsets(WindowInsets.Type.ime()).bottom
                layoutPill()
            }
            return insets
        }

        override fun onEnd(animation: WindowInsetsAnimation) {
            if (!animation.isIme()) return
            imeAnimating = false
            ime = rootWindowInsets?.getInsets(WindowInsets.Type.ime())?.bottom ?: 0
            if (spot && isOpen && ime > 0) spotUp = true
            layoutPill()
            showCursor()
            checkSettled()
        }
    }

    init {
        isClickable = true
        barSpec.lift(pill) { o, v ->
            o.setRoundRect(0, 0, v.width, v.height, minOf(barSpec.radiusPx(v.resources.displayMetrics.density), v.height / 2f))
        }
        clipChildren = false
        addView(backdrop, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        pill.setWillNotDraw(false)
        field.apply {
            background = null
            hint = "Search"
            setHintTextColor(barStyle.hint)
            setTextColor(barStyle.ink)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, openTextSize)
            typeface = Fonts.ui(context, 400)
            inputType = INPUT_PLAIN
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setPadding(openTextStart.roundToInt(), 0, dp.dpi(16f), 0)
            gravity = Gravity.CENTER_VERTICAL
            pivotX = 0f
        }
        // always the open bar's width: sized to the shrinking pill, the hint would be cut ("Sear") near the end of
        // the morph; the pill clips it instead, and the scaled hint fits inside it at every step
        field.setPadding(field.paddingLeft, field.paddingTop, field.paddingRight + dp.dpi(48f), field.paddingBottom)
        pill.addView(field, LayoutParams(dp.appsBarWidth, LayoutParams.MATCH_PARENT))
        pill.addView(actionBtn, LayoutParams(dp.dpi(48f), LayoutParams.MATCH_PARENT, Gravity.END or Gravity.CENTER_VERTICAL))
        pill.addView(glyph, LayoutParams(dp.dpi(24f), dp.dpi(24f), Gravity.START or Gravity.CENTER_VERTICAL).apply {
            leftMargin = dp.dpi(16f)
        })
        glyph.pivotX = 0f
        glyph.pivotY = dp.dpi(24f) / 2f
        // iOS 26: the suggestions hang from the top (header, app grid, quick action, then the rest); the bar sits on the keyboard
        content.orientation = LinearLayout.VERTICAL
        content.gravity = Gravity.TOP
        content.clipChildren = false
        results.setPadding(dp.appsGrid.left, 0, dp.widthPx - dp.appsGrid.right, 0)
        for (t in listOf(suggestTitle, suggestToggle)) {
            t.setTextColor(style.hint)
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            t.typeface = Fonts.ui(context, 600)
        }
        suggestTitle.text = "Suggestions"
        suggestHeader.addView(suggestTitle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        suggestHeader.addView(suggestToggle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        suggestToggle.setPadding(dp.dpi(12f), dp.dpi(8f), 0, dp.dpi(8f))
        suggestToggle.setOnClickListener { showMoreSuggestions = !showMoreSuggestions; filter("") }
        content.addView(suggestHeader, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp.dpi(HEADER_DP)).apply {
            leftMargin = dp.appsBarSide; rightMargin = dp.appsBarSide
        })
        suggestHeader.visibility = GONE
        content.addView(results, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0))
        actionBox.orientation = LinearLayout.VERTICAL
        actionBox.clipChildren = false
        content.addView(actionBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = dp.dpi(14f); rightMargin = dp.dpi(14f); topMargin = dp.dpi(SECTION_GAP_DP)
        })
        actionBox.visibility = GONE
        content.addView(recentLine, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1.coerceAtLeast(dp.dpi(0.6f))).apply {
            leftMargin = dp.appsBarSide; rightMargin = dp.appsBarSide; topMargin = dp.dpi(SECTION_GAP_DP)
        })
        recentLine.visibility = GONE
        for (box in listOf(contactRowBox, answerBox, web, playBox, contactsBox)) {
            box.orientation = LinearLayout.VERTICAL
            box.clipChildren = false
            content.addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = dp.dpi(14f); rightMargin = dp.dpi(14f); topMargin = dp.dpi(SECTION_GAP_DP)
            })
            box.visibility = GONE
        }
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply {
            topMargin = contentTop
            bottomMargin = dp.insets.bottom + dp.searchBarHeight + dp.dpi(BAR_GAP_DP + 8f)
        })
        addView(pill, LayoutParams(dp.searchBarWidth, dp.searchBarHeight))

        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                actionBtn.clear = !s.isNullOrEmpty()
                filter(s?.toString().orEmpty())
            }
        })
        field.setOnEditorActionListener { _, action, ev ->
            if (action == EditorInfo.IME_ACTION_GO || ev?.keyCode == KeyEvent.KEYCODE_ENTER) {
                val target = enterTarget
                if (target != null) target.performClick() else if (settings.webSuggestions) field.text.toString().trim().takeIf { it.isNotEmpty() }?.let { webSearch(it) }
                true
            } else false
        }
        setOnApplyWindowInsetsListener { _, insets ->
            // while the keyboard animates these are already its end state; the callback below drives the bar
            if (!imeAnimating) {
                ime = insets.getInsets(WindowInsets.Type.ime()).bottom
                if (isOpen && ime > 0) { retargetKeyboard(ime.toFloat()); if (spot && !isLifting) spotUp = true }
                layoutPill()
                checkSettled()
            }
            insets
        }
        setWindowInsetsAnimationCallback(imeCallback)
        setOnClickListener { if (isOpen) onDismiss() }
    }

    private fun normalize(s: String) = SearchMatch.normalize(s)

    /**
     * Labels broken down once per search session (words, initials, other names), not per keystroke. An empty list
     * isn't kept: a search opened just after the launcher started, before the apps loaded, found no apps at all.
     */
    private var indexCache: List<SearchMatch.Entry<AppInfo>> = emptyList()
    private val index: List<SearchMatch.Entry<AppInfo>>
        get() {
            if (indexCache.isEmpty()) indexCache = apps().map { a -> SearchMatch.Entry(a, a.label, a.key.component.packageName) }
            return indexCache
        }

    /** More suggested apps than the one row shown (Show More is offered). */
    private var suggestAvailable = false

    private fun filter(q: String) {
        if (!isOpen) return                       // closing: the query is cleared into the hint, results stay put
        val query = normalize(q.trim())
        if (query.isEmpty()) {
            pendingFetch?.let { main.removeCallbacks(it) }
            pendingPlay?.let { main.removeCallbacks(it) }
            pendingSources?.let { main.removeCallbacks(it) }
            setAutoCorrect(false)
            // Settings › Search: the suggested apps and the recent contacts can each be turned off
            val suggestedApps = if (settings.suggestedApps) mostUsed() else emptyList()
            suggestAvailable = suggestedApps.size > dp.appsCols
            appsList = if (showMoreSuggestions) suggestedApps.take(MAX_APPS) else suggestedApps.take(dp.appsCols)
            contactsList = if (settings.contactsSearch) suggested else emptyList()
            webList = emptyList()
            answer = null
            playAnswer = null
            render()
            return
        }
        appsList = matches(query)
        // until the new answers land: the typed query, and whatever of the last ones still fits it
        val raw = q.trim()
        answer = findAnswer(raw, query)
        playAnswer = findPlayAnswer(raw, query, appsList, answer)
        webList = listOf(raw) + webList.drop(1).filter { it.startsWith(raw, ignoreCase = true) && !it.equals(raw, ignoreCase = true) }
        contactsList = (contactsList + seenContacts.values).distinctBy { it.id }.filter { c -> normalize(c.name).split(' ', '-', '.').any { it.startsWith(query) } }.take(SearchSources.MAX_MATCHES)
        if (!autoCorrectOn && appsList.isEmpty() && contactsList.isEmpty() && SearchAnswers.shouldEnableAutoCorrect(q)) {
            setAutoCorrect(true)
        }
        render()
        fetchSuggestions(raw, query)
        fetchPlayApp(raw, query)
        querySources(raw)
    }

    /**
     * Switches between plain text (app/contact names) and autocorrect (multi-word web queries).
     * Posted out of [TextWatcher.afterTextChanged] so [InputMethodManager.restartInput] never collides
     * with the IME's active batch edit, while preserving cursor selection and typeface.
     */
    private fun setAutoCorrect(enabled: Boolean) {
        if (enabled == autoCorrectOn) return
        autoCorrectOn = enabled
        pendingInputType?.let { main.removeCallbacks(it) }
        val r = Runnable {
            pendingInputType = null
            if (!isOpen && enabled) return@Runnable
            val want = if (autoCorrectOn) INPUT_AUTOCORRECT else INPUT_PLAIN
            if (field.inputType == want) return@Runnable
            val start = field.selectionStart
            val end = field.selectionEnd
            field.inputType = want
            field.typeface = Fonts.ui(context, 400)
            val len = field.length()
            if (start >= 0 && end >= 0) field.setSelection(start.coerceIn(0, len), end.coerceIn(0, len))
        }
        pendingInputType = r
        main.post(r)
    }

    /** Nothing typed: the Recent row (searched apps first, then suggestions). */
    private fun mostUsed(): List<AppInfo> = recent.slots(apps(), scores, firstPage())
    /**
     * Apps for [query] ([SearchMatch.tier]: name start, word or initials, other name, anywhere, one typo). The app
     * picked most after typing exactly this goes first (it gets the "go" highlight); then by how well it matches, how
     * often it's opened from search, whether it was just used, and how often it's opened at all (0.230; up to 0.229:
     * match, then overall use only).
     */
    private fun matches(query: String): List<AppInfo> {
        val top = picks.top(query)
        return index.mapNotNull { e -> SearchMatch.tier(e, query).takeIf { it >= 0 }?.let { e.item to it } }
            .sortedWith(compareBy<Pair<AppInfo, Int>> { if (it.first.key == top) 0 else 1 }
                .thenBy { it.second }
                .thenByDescending { picks.use(it.first.key) }
                .thenByDescending { picks.recent(it.first.key) }
                .thenByDescending { scores[it.first.key] ?: 0.0 })
            .take(MAX_APPS).map { it.first }
    }

    // ---------------------------------------------------------------------------------------------
    // fitting it all above the bar
    // ---------------------------------------------------------------------------------------------

    /** Height the results have: from under the status bar to just above the search bar. */
    private fun space(): Int {
        val lp = content.layoutParams as LayoutParams
        return dp.heightPx - lp.topMargin - lp.bottomMargin
    }

    /**
     * Lays out what there is so it fits without scrolling: apps first, then (typing) as many Google rows as fit,
     * at least one, with contact rows given up for it if need be; (nothing typed) three rows of suggested contacts
     * stretched over what's left.
     */
    private fun render() {
        showApps(appsList)
        val idle = field.text.isNullOrBlank()
        results.setPadding(dp.appsSidePadding, 0, dp.appsSidePadding, 0)
        val rowH = if (idle) drawerCellH else dp.cellHeight
        results.layoutParams = results.layoutParams.apply { height = if (appsList.isEmpty()) 0 else results.rows * rowH }
        val line = idle && appsList.isNotEmpty()
        recentLine.visibility = if (line) VISIBLE else GONE
        val head = line && settings.suggestedApps
        suggestHeader.visibility = if (head) VISIBLE else GONE
        suggestToggle.visibility = if (suggestAvailable) VISIBLE else GONE
        suggestToggle.text = if (showMoreSuggestions) "Show Less" else "Show More"
        showActions(idle && settings.suggestedApps)
        val headH = if (head) dp.dpi(HEADER_DP) else 0
        val actH = if (actionBox.visibility == VISIBLE) dp.dpi(ANSWER_DP) + 2 * dp.dpi(CARD_PAD_DP) + dp.dpi(SECTION_GAP_DP) else 0
        val left = space() - headH - actH - results.layoutParams.height - (if (line) dp.dpi(SECTION_GAP_DP) + recentLine.layoutParams.height else 0)
        val gap = dp.dpi(SECTION_GAP_DP)
        val chipGap = dp.dpi(CHIP_GAP_DP)
        val invite = settings.contactsSearch && !sources.contactsPermitted && !searchPrefs.getBoolean(KEY_CONTACTS_DECLINED, false)
        if (field.text.isNullOrBlank()) {
            val chip = ((left - gap - (SUGGESTED_ROWS - 1) * chipGap) / SUGGESTED_ROWS).coerceIn(dp.dpi(CHIP_DP), dp.dpi(CHIP_MAX_DP))
            val rows = ((left - gap + chipGap) / (chip + chipGap)).coerceIn(0, SUGGESTED_ROWS)
            showContacts(if (invite) emptyList() else contactsList.take(rows * 2), invite && rows > 0, chip)
            showWeb(emptyList())
            showAnswer(null)
            showPlayAnswer(null)
            showContactRow(null)
        } else {
            showAnswer(answer)
            showPlayAnswer(playAnswer)
            // "go" opens the first contact when no app matched and there's no sum or settings answer: it gets a row
            val pick = contactsList.firstOrNull()?.takeIf { !invite && appsList.isEmpty() && answer == null }
            showContactRow(pick)
            val card = dp.dpi(ANSWER_DP) + 2 * dp.dpi(CARD_PAD_DP) + gap
            val room = left - (if (answer != null) card else 0) - (if (playAnswer != null) card else 0) - (if (pick != null) card else 0)
            val chip = dp.dpi(CHIP_DP)
            fun height(rows: Int) = if (rows == 0) 0 else rows * chip + (rows - 1) * chipGap + gap
            fun webFits(h: Int) = ((h - gap - 2 * dp.dpi(CARD_PAD_DP)) / dp.dpi(ROW_DP)).coerceIn(0, MAX_WEB)
            var rows = if (invite) 1 else (contactsList.size + 1) / 2
            while (rows > 0 && webFits(room - height(rows)) < 1) rows--
            showContacts(if (invite) emptyList() else contactsList.take(rows * 2), invite && rows > 0, chip)
            showWeb(if (settings.webSuggestions) webList.take(webFits(room - height(rows)).coerceAtLeast(1)) else emptyList())
        }
        updateEnterTarget()
    }

    /** Typing: [v] is new, so it fades in (opening, the whole results area rises in instead). */
    private fun reveal(v: View) {
        if (opening || isLifting) return
        v.animate().cancel()
        v.alpha = 0f
        v.animate().alpha(1f).setDuration(FADE_MS).setInterpolator(Easing.BASIC).start()
    }

    private fun showApps(list: List<AppInfo>) {
        val keys = list.map { it.key }
        if (keys == shownApps && results.childCount == list.size) return
        val old = shownApps
        shownApps = keys
        results.removeAllViews()
        if (enterTarget is IconView) enterTarget = null      // went with the old grid
        results.rows = ((list.size + dp.appsCols - 1) / dp.appsCols).coerceAtLeast(1)
        list.forEachIndexed { i, a ->
            val v = IconView(context, dp).apply {
                label = a.label; contentDescription = a.label
                // what was typed when it was opened teaches the next search (before the launch clears the query)
                setOnClickListener {
                    val typed = normalize(field.text.toString())
                    sources.picked(typed, a.key)
                    if (typed.isNotEmpty()) recent.searched(a.key)
                    onLaunch(this, a)
                }
                configureIcon(this, a)
            }
            results.addCell(v, i % dp.appsCols, i / dp.appsCols)
            if (old.getOrNull(i) != a.key) reveal(v)
        }
        results.layoutParams = results.layoutParams.apply { height = if (list.isEmpty()) 0 else results.rows * drawerCellH }
    }

    // ---------------------------------------------------------------------------------------------
    // Google results
    // ---------------------------------------------------------------------------------------------

    private fun fetchSuggestions(q: String, query: String) {
        pendingFetch?.let { main.removeCallbacks(it) }
        if (q.isEmpty() || !settings.webSuggestions) return
        val r = Runnable {
            net.execute {
                if (!isOpen) return@execute
                val list = try { suggest(q) } catch (_: Exception) { emptyList() }
                main.post {
                    if (!isOpen || field.text.toString().trim() != q || list.isEmpty()) return@post
                    if (SearchAnswers.suggestsApp(query, list)) {
                        suggestApps += query
                        playAnswer = findPlayAnswer(q, query, appsList, answer)
                    }
                    setWeb(q, list)
                }
            }
        }
        pendingFetch = r
        main.postDelayed(r, 150)
    }

    /**
     * Checks Google Play for a featured hero app match for [raw] (only when no installed app, calc or setting
     * matched and the query passes [SearchAnswers.mayBeApp]). Runs in parallel with Google autocomplete.
     */
    private fun fetchPlayApp(raw: String, query: String) {
        pendingPlay?.let { main.removeCallbacks(it) }
        if (appsList.isNotEmpty() || answer != null) return
        if (!SearchAnswers.mayBeApp(raw, query) || query in playCache) return
        if (!settings.webSuggestions || playIcon() == null) return
        val r = Runnable {
            playNet.execute {
                if (!isOpen) return@execute
                val (ok, hero) = try { true to playHero(raw) } catch (_: Exception) { false to null }
                if (!ok) return@execute
                main.post {
                    playCache[query] = hero
                    if (!isOpen || field.text.toString().trim() != raw) return@post
                    val next = findPlayAnswer(raw, query, appsList, answer)
                    if (next?.id != playAnswer?.id) {
                        playAnswer = next
                        render()
                    }
                }
            }
        }
        pendingPlay = r
        main.postDelayed(r, 200)
    }

    /** Fetches the Play Store apps search page and extracts its featured hero app, if any. */
    private fun playHero(q: String): SearchAnswers.PlayApp? {
        val lang = Locale.getDefault().toLanguageTag()
        val url = URL("https://play.google.com/store/search?c=apps&hl=$lang&q=" + URLEncoder.encode(q, "UTF-8"))
        val c = url.openConnection() as HttpURLConnection
        c.connectTimeout = 2500; c.readTimeout = 2500
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Chrome/130.0.0.0 Mobile Safari/537.36")
        return try {
            if (c.responseCode != HttpURLConnection.HTTP_OK) throw java.io.IOException("HTTP ${c.responseCode}")
            val body = c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            SearchAnswers.parsePlayHero(body)
        } finally {
            c.disconnect()
        }
    }

    /** Google's public autocomplete endpoint: `["query", ["suggestion", …]]`. */
    private fun suggest(q: String): List<String> {
        val lang = Locale.getDefault().toLanguageTag()
        val url = URL("https://suggestqueries.google.com/complete/search?client=firefox&ie=UTF-8&oe=UTF-8&hl=$lang&q=" +
            URLEncoder.encode(q, "UTF-8"))
        val c = url.openConnection() as HttpURLConnection
        c.connectTimeout = 2500; c.readTimeout = 2500
        return try {
            val body = c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val arr = org.json.JSONArray(body).getJSONArray(1)
            (0 until arr.length()).map { arr.getString(it) }
        } finally {
            c.disconnect()
        }
    }

    /** The typed query, then Google's suggestions; [render] decides how many show. */
    private fun setWeb(q: String, suggestions: List<String>) {
        webList = listOf(q) + suggestions.filter { !it.equals(q, ignoreCase = true) }.take(MAX_WEB - 1)
        render()
    }

    private fun showWeb(list: List<String>) {
        if (list == shownWeb) return
        val old = shownWeb
        shownWeb = list
        web.removeAllViews()
        web.visibility = if (list.isEmpty()) GONE else VISIBLE
        if (list.isEmpty()) return
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp.dpi(CARD_PAD_DP), 0, dp.dpi(CARD_PAD_DP))
            background = SmoothDrawable(style.card, dp.dp(26f))
            clipToOutline = true
        }
        list.forEachIndexed { i, s ->
            val r = row(MagnifierView(context, style.hint), 20f, s, null, true) { webSearch(s) }
            card.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp.dpi(ROW_DP)))
            if (old.getOrNull(i) != s) reveal(r)
        }
        web.addView(card)
        if (old.isEmpty()) reveal(card)
    }

    // ---------------------------------------------------------------------------------------------
    // answers row (0.230): a sum, a settings page, or the Play Store
    // ---------------------------------------------------------------------------------------------

    /** One answer: [id] tells a changed one from the same one again (only a new one fades in). */
    private class Answer(val id: String, val title: String, val subtitle: String, val icon: Drawable?, val glyph: String?, val run: (View) -> Unit)

    /** Icons and resolved intents, looked up once per search (PackageManager calls on every keystroke add up). */
    private val answerIcons = HashMap<String, Drawable?>()
    private val settingIntents = HashMap<String, Intent?>()

    private fun playIcon(): Drawable? = answerIcons.getOrPut("play") {
        try { context.packageManager.getApplicationIcon(PLAY_STORE) } catch (_: Exception) { null }
    }

    /** Instant local answers: a sum or conversion first, then a settings page. */
    private fun findAnswer(raw: String, query: String): Answer? {
        SearchAnswers.calc(raw)?.let { c ->
            return Answer("calc|${c.value}|${c.shown}", c.value, "${c.shown} · Tap to copy", calculatorIcon(), "=") { copy(c.value) }
        }
        SearchAnswers.setting(query)?.let { st ->
            val intent = settingIntents.getOrPut(st.title) {
                st.actions.asSequence().map { Intent(it) }.firstOrNull { it.resolveActivity(context.packageManager) != null }
            }
            if (intent != null) return Answer("set|${st.title}", st.title, "Settings · ${st.place}", answerIcons.getOrPut("set|${intent.action}") {
                try { context.packageManager.resolveActivity(intent, 0)?.loadIcon(context.packageManager) } catch (_: Exception) { null }
            }, null) { v -> onOpenIntent(v, Intent(intent)) }
        }
        return null
    }

    /**
     * Play Store card (shown above web results, never taking over Enter): only when no installed app or local answer
     * matched and the query is confirmed as an app by Play Store's hero match or Google autocomplete ("<query> app").
     */
    private fun findPlayAnswer(raw: String, query: String, apps: List<AppInfo>, localAnswer: Answer?): Answer? {
        if (apps.isNotEmpty() || localAnswer != null || !SearchAnswers.mayBeApp(raw, query)) return null
        val play = playIcon() ?: return null
        playCache[query]?.let { hero ->
            return Answer("play|pkg|${hero.pkg}", hero.title, "Play Store", play, null) { v ->
                onOpenIntent(v, Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + Uri.encode(hero.pkg))).setPackage(PLAY_STORE))
            }
        }
        if (query in suggestApps) {
            return Answer("play|q|$raw", raw, "Look it up in the Play Store", play, null) { v ->
                onOpenIntent(v, Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=" + Uri.encode(raw) + "&c=apps")).setPackage(PLAY_STORE))
            }
        }
        return null
    }

    /** The phone's calculator app's icon, else null (an "=" is drawn instead). */
    private fun calculatorIcon(): Drawable? = answerIcons.getOrPut("calc") {
        try {
            val i = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR)
            context.packageManager.resolveActivity(i, 0)?.loadIcon(context.packageManager)
        } catch (_: Exception) { null }
    }

    private fun copy(value: String) {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Result", value))
        // Android 13 and later show their own confirmation
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) Toast.makeText(context, "Copied $value", Toast.LENGTH_SHORT).show()
    }

    /** One row in a card like Google's, only rebuilt (and faded in) when the answer changes. */
    private fun showAnswer(a: Answer?) {
        if (a?.id == shownAnswer) return
        shownAnswer = a?.id
        renderAnswerCard(answerBox, a, enterable = true, fade = true)
    }

    /** Play Store card above web results: rebuilt only when it changes; never takes over the Enter highlight. */
    private fun showPlayAnswer(a: Answer?) {
        val prev = shownPlayAnswer
        if (a?.id == prev) return
        shownPlayAnswer = a?.id
        // upgrading a generic Play Store row to the matched app updates in place without fading out and back in
        renderAnswerCard(playBox, a, enterable = false, fade = prev == null)
    }

    private fun renderAnswerCard(box: LinearLayout, a: Answer?, enterable: Boolean, fade: Boolean) {
        box.removeAllViews()
        box.visibility = if (a == null) GONE else VISIBLE
        if (a == null) return
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp.dpi(CARD_PAD_DP), 0, dp.dpi(CARD_PAD_DP))
            background = SmoothDrawable(style.card, dp.dp(26f))
            clipToOutline = true
        }
        val leading: View = if (a.icon != null) ImageView(context).apply { setImageDrawable(a.icon) } else TextView(context).apply {
            text = a.glyph ?: "="
            gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Fonts.ui(context, 600)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFEA8600.toInt()) }
        }
        card.addView(row(leading, 36f, a.title, a.subtitle, enterable) { a.run(it) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp.dpi(ANSWER_DP)))
        box.addView(card)
        if (fade) reveal(card)
    }

    /** [c]'s row above the bar, in the answer row's card, rebuilt (and faded in) only when the contact changes. */
    /** Nothing typed: the contextual quick action under the suggestions, a selfie when there is a camera. */
    private fun showActions(show: Boolean) {
        val intent = Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
            .putExtra("android.intent.extras.CAMERA_FACING", 1)
            .putExtra("android.intent.extras.LENS_FACING_FRONT", 1)
            .putExtra("android.intent.extra.USE_FRONT_CAMERA", true)
        val ok = show && intent.resolveActivity(context.packageManager) != null
        actionBox.visibility = if (ok) VISIBLE else GONE
        if (!ok || actionBox.childCount > 0) return
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp.dpi(CARD_PAD_DP), 0, dp.dpi(CARD_PAD_DP))
            background = SmoothDrawable(style.card, dp.dp(26f))
            clipToOutline = true
        }
        val lead = TextView(context).apply {
            text = "📷"; gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(style.divider) }
        }
        card.addView(row(lead, 36f, "Selfie", "Camera", false) { onOpenIntent(it, intent) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp.dpi(ANSWER_DP)))
        actionBox.addView(card)
    }

    private fun showContactRow(c: SearchSources.Contact?) {
        if (c?.id == shownContactRow) return
        shownContactRow = c?.id
        contactRowBox.removeAllViews()
        contactRowBox.visibility = if (c == null) GONE else VISIBLE
        if (c == null) return
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp.dpi(CARD_PAD_DP), 0, dp.dpi(CARD_PAD_DP))
            background = SmoothDrawable(style.card, dp.dp(26f))
            clipToOutline = true
        }
        val r = row(ContactAvatar(context, c.photo, c.name, avatarColor(c.name)), 36f, c.name, "Contact", true) {
            sources.contactOpened(c)
            onOpenIntent(it, Intent(Intent.ACTION_VIEW, c.uri))
        } as LinearLayout
        r.addView(GoBadge(context), LinearLayout.LayoutParams(dp.dpi(30f), dp.dpi(30f)).apply { leftMargin = dp.dpi(12f); rightMargin = dp.dpi(6f) })
        card.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp.dpi(ANSWER_DP)))
        contactRowBox.addView(card)
        reveal(card)
    }

    /** The small → at the end of the contact row: the keyboard's "go" key, so it reads as what Enter opens. */
    private class GoBadge(context: Context) : View(context) {
        private val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0x2E808080 }
        private val ink = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF8E8E93.toInt(); style = android.graphics.Paint.Style.STROKE
            strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND
        }
        private val path = android.graphics.Path()
        override fun onDraw(canvas: android.graphics.Canvas) {
            val s = width.coerceAtMost(height).toFloat()
            val cx = width / 2f; val cy = height / 2f
            canvas.drawCircle(cx, cy, s / 2f, fill)
            ink.strokeWidth = s * 0.075f
            val a = s * 0.23f; val head = s * 0.17f
            path.reset()
            path.moveTo(cx - a, cy); path.lineTo(cx + a, cy)
            path.moveTo(cx + a - head, cy - head); path.lineTo(cx + a, cy); path.lineTo(cx + a - head, cy + head)
            canvas.drawPath(path, ink)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // contacts
    // ---------------------------------------------------------------------------------------------

    /** Contacts come from a worker; the previous answers stay up until the new ones land. */
    private fun querySources(raw: String) {
        pendingSources?.let { main.removeCallbacks(it) }
        val r = Runnable {
            sources.query(raw) { ct ->
                if (!isOpen || field.text.toString().trim() != raw) return@query
                contactsList = ct
                ct.forEach { seenContacts[it.id] = it }
                render()
            }
        }
        pendingSources = r
        main.postDelayed(r, 60)
    }

    /** Two chips a row, [chip] px tall; [invite]: one wide chip asking for contacts access instead. */
    private fun showContacts(list: List<SearchSources.Contact>, invite: Boolean, chip: Int) {
        val keys = if (invite) listOf(INVITE_ID) else list.map { it.id }
        if (keys == shownContacts) {
            if (chip != shownChipHeight) { shownChipHeight = chip; forEachChip { sizeChip(it, chip) } }
            return
        }
        val old = shownContacts
        shownContacts = keys
        shownChipHeight = chip
        val chips = if (invite) {
            listOf(chip(ContactAvatar(context, null, "", 0xFF3E91FF.toInt()), "Allow access to show contacts", false) { onRequestContacts() })
        } else list.map { c ->
            chip(ContactAvatar(context, c.photo, c.name, avatarColor(c.name)), c.name, true) {
                sources.contactOpened(c)
                onOpenIntent(it, Intent(Intent.ACTION_VIEW, c.uri))     // the contact's own page
            }
        }
        contactsBox.removeAllViews()
        contactsBox.visibility = if (chips.isEmpty()) GONE else VISIBLE
        val lines = chips.chunked(if (invite) 1 else 2)
        lines.forEachIndexed { i, pair ->
            val line = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false }
            pair.forEachIndexed { j, c ->
                line.addView(c, LinearLayout.LayoutParams(0, chip, 1f).apply { if (j > 0) leftMargin = dp.dpi(CHIP_GAP_DP) })
                sizeChip(c, chip)
                if (old.getOrNull(i * 2 + j) != keys[i * 2 + j]) reveal(c)
            }
            if (pair.size == 1 && !invite) line.addView(View(context), LinearLayout.LayoutParams(0, 0, 1f).apply { leftMargin = dp.dpi(CHIP_GAP_DP) })
            contactsBox.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                if (i > 0) topMargin = dp.dpi(CHIP_GAP_DP)
            })
        }
    }

    private fun forEachChip(block: (View) -> Unit) {
        for (i in 0 until contactsBox.childCount) {
            val line = contactsBox.getChildAt(i) as? ViewGroup ?: continue
            for (j in 0 until line.childCount) line.getChildAt(j).takeIf { it.tag == CHIP }?.let(block)
        }
    }

    /** Height, corners and avatar for a chip [h] px tall (suggestions stretch to fill the space). */
    private fun sizeChip(c: View, h: Int) {
        (c.layoutParams as? LinearLayout.LayoutParams)?.let { if (it.height != h) { it.height = h; c.layoutParams = it } }
        if (c !== enterTarget && c !== enterTwin) c.background = chipBackground(h)
        val avatar = (c as ViewGroup).getChildAt(0)
        val size = (h - dp.dpi(12f)).coerceIn(dp.dpi(32f), dp.dpi(40f))
        avatar.layoutParams = avatar.layoutParams.apply { width = size; height = size }
        c.setPadding(((h - size) / 2).coerceAtLeast(dp.dpi(6f)), 0, dp.dpi(14f), 0)
    }

    private fun chip(avatar: View, name: String, enterable: Boolean, onClick: (View) -> Unit): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            tag = CHIP
            setTag(R_ENTERABLE, enterable)
            setOnClickListener { onClick(this) }
            addView(avatar, LinearLayout.LayoutParams(dp.dpi(32f), dp.dpi(32f)))
            addView(TextView(context).apply {
                text = name
                setTextColor(style.ink)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = Fonts.ui(context, 400)
                isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp.dpi(10f) })
        }

    private fun chipBackground(h: Int): android.graphics.drawable.Drawable {
        val glass = GradientDrawable().apply { cornerRadius = h / 2f; setColor(style.card) }
        return android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(style.press), glass, glass)
    }

    /** After the READ_CONTACTS prompt: search again with the answer, and bring the keyboard back. */
    fun onContactsPermission(granted: Boolean) {
        if (!isOpen) return
        if (!granted) searchPrefs.edit().putBoolean(KEY_CONTACTS_DECLINED, true).apply()
        val raw = field.text.toString().trim()
        render()                                       // the invitation goes either way
        // asked for from this search: its suggestions may come in now
        if (granted) sources.refresh(force = true) {
            suggested = sources.snapshot.contacts
            if (isOpen && field.text.isNullOrBlank()) { contactsList = if (settings.contactsSearch) suggested else emptyList(); render() }
        }
        if (raw.isNotEmpty()) querySources(raw)
        field.requestFocus()
        context.getSystemService(InputMethodManager::class.java)?.showSoftInput(field, 0)
    }

    private fun avatarColor(name: String) = AVATAR_COLORS[(name.hashCode() and 0x7FFFFFFF) % AVATAR_COLORS.size]

    /** [enterable]: IME "go" may open it. */
    private fun row(leading: View, leadingDp: Float, title: String, subtitle: String?, enterable: Boolean, onClick: (View) -> Unit): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp.dpi(18f), 0, dp.dpi(18f), 0)
            isClickable = true
            tag = if (leadingDp > 24f) ROW_TALL else null
            setTag(R_ENTERABLE, enterable)
            background = rowRipple()
            setOnClickListener { onClick(this) }
            addView(leading, LinearLayout.LayoutParams(dp.dpi(leadingDp), dp.dpi(leadingDp)))
            val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(TextView(context).apply {
                text = title
                setTextColor(style.ink)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Fonts.ui(context, 400)
                isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            if (subtitle != null) texts.addView(TextView(context).apply {
                text = subtitle
                setTextColor(style.hint)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Fonts.ui(context, 400)
                isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = dp.dpi(if (leadingDp > 24f) 14f else 16f)
            })
        }

    private fun rowRipple() = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(style.press), null, null)

    // ---------------------------------------------------------------------------------------------
    // enter target (Pixel launcher's highlighted first result)
    // ---------------------------------------------------------------------------------------------

    private fun firstEnterable(box: ViewGroup): View? {
        if (box.visibility != VISIBLE) return null
        for (i in 0 until box.childCount) {
            val c = box.getChildAt(i)
            if (c.getTag(R_ENTERABLE) == true) return c
            if (c is ViewGroup) firstEnterable(c)?.let { return it }
        }
        return null
    }

    /**
     * Nothing is highlighted before a query is typed: "go" has nothing to open then. Priority: first installed app,
     * else promoted contact row, else instant local answer (sum/settings), else contact chip, else Google web search.
     * Play Store ([playBox]) never steals focus or Enter.
     */
    private fun updateEnterTarget() {
        val target = if (field.text.isNullOrBlank()) null
            else (results.getChildAt(0) as? IconView)
                ?: firstEnterable(contactRowBox)
                ?: firstEnterable(answerBox)
                ?: firstEnterable(contactsBox)
                ?: firstEnterable(web)
        // the contact row's chip up top is highlighted with it (rebuilt chips need it again even when the row stays)
        val twin = if (target != null && contactRowBox.visibility == VISIBLE && target === firstEnterable(contactRowBox))
            firstEnterable(contactsBox) else null
        if (twin !== enterTwin) {
            enterTwin?.background = chipBackground(shownChipHeight)
            enterTwin = twin
            twin?.let { highlight(it) }
        }
        if (target === enterTarget) return
        enterTarget?.let { it.background = when { it is IconView -> null; it.tag == CHIP -> chipBackground(shownChipHeight); else -> rowRipple() } }
        enterTarget = target
        if (target == null) return
        highlight(target)
    }

    /** Pixel's "go" highlight: a light fill under an icon, a chip or a row. */
    private fun highlight(target: View) {
        val mark = GradientDrawable().apply {
            setColor(style.press)
            cornerRadius = if (target is IconView) dp.dp(22f) else if (target.tag == CHIP) shownChipHeight / 2f else dp.dp(18f)
        }
        val inset = dp.dpi(if (target is IconView) 2f else 6f)
        val bg = android.graphics.drawable.InsetDrawable(mark, inset, if (target is IconView) inset else dp.dpi(2f), inset, if (target is IconView) inset else dp.dpi(2f))
        target.background = when {
            target is IconView -> bg
            target.tag == CHIP -> android.graphics.drawable.LayerDrawable(arrayOf(chipBackground(shownChipHeight), mark))
            else -> android.graphics.drawable.LayerDrawable(arrayOf(bg, rowRipple()))
        }
        android.animation.ObjectAnimator.ofInt(mark, "alpha", 0, 255).setDuration(150).start()
    }

    // ---------------------------------------------------------------------------------------------
    // swipe down → Home
    // ---------------------------------------------------------------------------------------------

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var swipedHome = false
    /** The finger travelled past the slop: whatever it started on must not be tapped. */
    private var draggedOff = false
    private var downOnBar = false

    /**
     * A swipe down anywhere goes back Home, a swipe up on to the Apps screen (the results never scroll). Any drag
     * takes the touch from the result under it, so a swipe that isn't clearly vertical yet never opens an app or a
     * contact; sideways drags on the bar stay the field's (cursor, selection).
     */
    private fun checkSwipeHome(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.rawX; downY = ev.rawY; swipedHome = false; draggedOff = false
                val bar = android.graphics.Rect()
                downOnBar = pill.getGlobalVisibleRect(bar) && bar.contains(ev.rawX.toInt(), ev.rawY.toInt())
            }
            // UP too: a fast or late-delivered swipe can lift without any MOVE in between, and must not tap a row
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> if (!swipedHome && isOpen && canSwipeHome()) {
                val dx = abs(ev.rawX - downX)
                val dy = ev.rawY - downY
                if (kotlin.math.hypot(dx, dy) > slop) {
                    val vertical = abs(dy) > slop && abs(dy) > dx * SWIPE_SLANT
                    if (vertical || !downOnBar) draggedOff = true
                    if (vertical) {
                        swipedHome = true
                        if (dy > 0) onSwipeHome() else onSwipeUp()
                    }
                }
            }
        }
        return swipedHome || draggedOff
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = checkSwipeHome(ev) || super.onInterceptTouchEvent(ev)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val before = swipedHome || draggedOff
        if (checkSwipeHome(ev)) {
            // the touch began on empty space: it's a swipe now, not a tap-outside
            if (!before) MotionEvent.obtain(ev).also { it.action = MotionEvent.ACTION_CANCEL; super.onTouchEvent(it); it.recycle() }
            return true
        }
        return super.onTouchEvent(ev)
    }

    /** Hands the query to the Google app (or the browser when it isn't installed). */
    private fun webSearch(q: String) {
        val search = Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, q).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(search)
        } catch (_: Exception) {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(q)))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {}
        }
        onDismiss()
    }

    // ---------------------------------------------------------------------------------------------
    // morph + keyboard
    // ---------------------------------------------------------------------------------------------

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    /** Where the results start: under the status bar. */
    private val contentTop get() = dp.sheetTop + dp.dpi(16f)

    /** The bar sits just above a [keyboard] px tall (or the navigation bar). */
    private fun barTop(keyboard: Float, h: Float) =
        dp.heightPx - maxOf(keyboard, dp.insets.bottom.toFloat()) - dp.dp(BAR_GAP_DP) - h

    private fun layoutPill() {
        if (!::origin.isInitialized) return
        if (spot) { poseSpot(); return }
        val h = dp.searchBarHeight
        val barW = dp.appsBarWidth
        val lp = pill.layoutParams
        if (lp.width != barW || lp.height != h) {
            lp.width = barW; lp.height = h
            pill.layoutParams = lp
        }
        // iOS 26: the capsule rises from the lower edge on the spring (it fades in as it comes) and locks onto the keyboard
        val rest = barTop(kb, h.toFloat())
        val p = fx
        val st = 1f + STRETCH * sin(Math.PI * p.coerceIn(0f, 1f)).toFloat()
        val rise = dp.dp(SLIDE_DP) * (1f - p)
        pill.x = dp.appsBarSide.toFloat()
        pill.y = rest + rise
        pill.alpha = (f * 2.2f).coerceIn(0f, 1f)
        pill.pivotX = pill.width / 2f; pill.pivotY = pill.height.toFloat()
        pill.scaleY = st; pill.scaleX = 1f - (st - 1f) * 0.4f
        if (pillBlurred) { pill.setRenderEffect(null); pillBlurred = false }
        backdrop.alpha = (f * 1.8f).coerceIn(0f, 1f)       // the blur and dim land in the first half
        barFill = barSpec.tint(context)
        glyph.color = barStyle.hint
        field.setHintTextColor(barStyle.hint)
        glyph.scaleX = 1f; glyph.scaleY = 1f; glyph.translationX = 0f
        field.scaleX = 1f; field.scaleY = 1f; field.translationX = 0f
        if (posing) poseOpen(fx)
        pill.invalidate()
    }

    /** One frame of [spot]: everything comes from [lift] and the keyboard's live height, so nothing can jump. */
    private fun poseSpot() {
        val h = dp.searchBarHeight
        // the full screen width, less a small margin, not the app drawer's bar width
        val side = dp.dpi(SPOT_BAR_SIDE_DP)
        val barW = (if (width > 0) width else resources.displayMetrics.widthPixels) - 2 * side
        val lp = pill.layoutParams
        if (lp.width != barW || lp.height != h) { lp.width = barW; lp.height = h; pill.layoutParams = lp }
        val flp = field.layoutParams
        if (flp.width != barW) { flp.width = barW; field.layoutParams = flp }
        val closing = isLifting && !isOpen
        val p = lift.coerceIn(0f, 1.12f)
        val e = p.coerceAtMost(1f)
        val still = spotUp && isOpen && !isLifting
        val gap = dp.dp(BAR_GAP_DP)
        // the bar sits on the keyboard's top edge; while the keyboard is barely in view the bar is partly below screen
        var y = dp.heightPx - ime - minOf(ime.toFloat(), h + gap)
        y = minOf(y, lerp(dp.heightPx.toFloat(), barTop(0f, h.toFloat()), floorK))
        var k = maxOf(ime / spotKb, floorK).coerceIn(0f, 1f)
        if (still) { y = barTop(ime.toFloat(), h.toFloat()); k = 1f }
        if (closing) {
            if (closeKb > 0f) k = (ime / closeKb).coerceIn(0f, 1f)
            else { k = e; y = lerp(dp.heightPx.toFloat(), barTop(0f, h.toFloat()), e) }
        }
        pill.x = side.toFloat()
        pill.y = y
        pill.scaleX = 1f; pill.scaleY = 1f
        pill.alpha = if (y >= dp.heightPx) 0f else 1f
        backdrop.alpha = e * e * (3f - 2f * e)
        // the suggestions are one block: they fade in low, follow the pull, then ride up with the keyboard
        content.alpha = ((p - 0.2f) / 0.65f).coerceIn(0f, 1f)
        content.translationY = dp.dp(SPOT_HOLD_DP + SPOT_PULL_DP * p) * (1f - k)
        barFill = barSpec.tint(context)
        glyph.color = barStyle.hint
        field.setHintTextColor(barStyle.hint)
        pill.invalidate()
    }

    /** The gesture committed: bring up the keyboard, and with it the bar. */
    fun raiseKeyboard() {
        if (!isOpen || !spot || keyboardAsked) return
        keyboardAsked = true
        keyboardComing = false
        field.requestFocus()
        askForKeyboard()
        main.postDelayed(noKeyboard, NO_KEYBOARD_MS)
    }

    /** The finger reversed after [raiseKeyboard]. */
    fun lowerKeyboard() {
        if (!spot || !keyboardAsked) return
        keyboardAsked = false
        spotUp = false
        main.removeCallbacks(keyboardRetry)
        main.removeCallbacks(noKeyboard)
        floorAnim?.cancel(); floorK = 0f
        context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(field.windowToken, 0)
    }

    private fun raiseWithoutKeyboard() {
        floorAnim?.cancel()
        floorAnim = ValueAnimator.ofFloat(floorK, 1f).apply {
            duration = Easing.IME_DURATION
            interpolator = Easing.IME
            addUpdateListener { floorK = it.animatedValue as Float; layoutPill() }
            start()
        }
    }

    /** Results run from under the bar to just above the keyboard (or the navigation bar). */
    private fun updateContentInset() {
        val lp = content.layoutParams as LayoutParams
        val top = contentTop
        val bottom = (maxOf(kbTarget, dp.insets.bottom.toFloat()) + dp.searchBarHeight + dp.dp(BAR_GAP_DP + 8f)).roundToInt()
        if (lp.topMargin != top || lp.bottomMargin != bottom) { lp.topMargin = top; lp.bottomMargin = bottom; content.layoutParams = lp }
    }

    private fun rememberedKeyboard(): Float =
        keyboardSpot.height(legacyKeyboardKey)?.toFloat() ?: (dp.heightPx * 0.38f)   // first time: a typical phone keyboard

    /**
     * The bar heads for a keyboard [h] px tall, eased over [duration] ms (0 = at once). Nothing is remembered here:
     * up to 0.229 every height seen was, so one odd one (caught partway, or still the last app's) misaimed the next
     * open. [checkSettled] feeds [keyboardSpot] only keyboards that have settled under the search field.
     */
    private fun retargetKeyboard(h: Float, duration: Long = Easing.IME_DURATION) {
        if (h == kbTarget) return
        kbTarget = h
        if (h > 0f) spotKb = h
        kbAnim?.cancel()
        updateContentInset()
        if (isOpen) render()                           // more or less room: refit
        if (duration <= 0L) { kb = h; layoutPill(); return }
        kbAnim = ValueAnimator.ofFloat(kb, h).apply {
            this.duration = duration
            interpolator = Easing.IME
            addUpdateListener { kb = it.animatedValue as Float; layoutPill() }
            start()
        }
    }

    /** The keyboard's height is learned once it has sat still under the search field for [SETTLE_MS]. */
    private fun checkSettled() {
        main.removeCallbacks(settled)
        if (isOpen && ime > 0) main.postDelayed(settled, SETTLE_MS)
    }

    private val settled = Runnable {
        val now = rootWindowInsets?.getInsets(WindowInsets.Type.ime())?.bottom ?: 0
        // not while the finger holds it (Lift-Off) or it moves, and only for our own field
        if (isOpen && !isLifting && !imeAnimating && field.hasFocus() && now > 0 && now == ime) keyboardSpot.sample(now)
    }

    /** The bar starts rising: with the keyboard ([duration] and [interpolator] are its own), or without one after a wait. */
    private fun startRise(duration: Long, interpolator: TimeInterpolator?) {
        main.removeCallbacks(riseFallback)
        if (!riseDriven || riseStarted) return
        riseStarted = true
        riseAnim = ValueAnimator.ofFloat(rise, 1f).apply {
            this.duration = duration
            this.interpolator = interpolator ?: Easing.IME
            addUpdateListener { rise = it.animatedValue as Float; layoutPill() }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) { if (riseAnim === animation) { riseAnim = null; showCursor() } }
            })
            start()
        }
    }

    /** No keyboard came up (hardware keyboard, IME refused): settle at the bottom rather than float. */
    private val noKeyboard = Runnable {
        if (isOpen && ime == 0 && !imeAnimating) { if (spot) raiseWithoutKeyboard() else retargetKeyboard(0f) }
    }

    /** The opening choreography is running ([poseOpen]). */
    private var posing = false

    /** Each view of the results lags the bar a little more the lower it is (its row), so the rows stretch apart. */
    private fun rowDelay(v: View) = (0.04f + v.top.toFloat() / dp.heightPx.coerceAtLeast(1) * 0.3f).coerceAtMost(0.34f)

    /**
     * The opening at [p] (0..1): the suggestions, icon by icon, fade and slide down from above, overshoot, stretch
     * along their way (tallest mid-flight) and settle. The bar does the same in [layoutPill].
     */
    private fun poseOpen(p: Float) {
        val dist = dp.dp(CONTENT_SLIDE_DP)
        // the guide's timeline: the suggestions fade in from 0.14 s to 0.48 s of a ~0.5 s opening
        val fade = ((p - 0.28f) / 0.68f).coerceIn(0f, 1f)
        fun pose(v: View, delay: Float) {
            // past 1 the spring is overshooting: that part is not slowed down by the stagger
            val q = if (p >= 1f) p else ((p - delay) / (1f - delay)).coerceIn(0f, 1f)
            val st = 1f + STRETCH * sin(Math.PI * q.coerceIn(0f, 1f)).toFloat()
            v.pivotX = v.width / 2f; v.pivotY = 0f
            v.translationY = -dist * (1f - q)
            v.scaleY = st; v.scaleX = 1f - (st - 1f) * 0.4f
            v.alpha = fade
        }
        for (i in 0 until results.childCount) results.getChildAt(i).let { pose(it, rowDelay(it)) }
        for (i in 0 until content.childCount) content.getChildAt(i).let { if (it !== results) pose(it, 0.05f + 0.04f * i) }
    }

    /** Everything back to rest after [poseOpen]. */
    private fun resetPose() {
        fun rest(v: View) { v.translationY = 0f; v.scaleX = 1f; v.scaleY = 1f; v.alpha = 1f }
        for (i in 0 until results.childCount) rest(results.getChildAt(i))
        for (i in 0 until content.childCount) if (content.getChildAt(i) !== results) rest(content.getChildAt(i))
    }

    /** [fromAbove]: a swipe down opened it, so the results drop into place instead of rising (same fade, length and curve). */
    fun open(from: Origin, fromAbove: Boolean = false) {
        sources.snapshot.let { scores = it.scores; suggested = it.contacts }
        picks = sources.picks()
        origin = from
        isOpen = true
        spot = false
        backdrop.liveHome = false
        visibility = VISIBLE
        kb = rememberedKeyboard(); kbTarget = kb
        // the bar no longer rides the keyboard up: it comes in from the top with the suggestions
        riseDriven = false
        riseStarted = false; rise = 0f; riseAnim?.cancel(); riseAnim = null
        f = 0f
        posing = true
        layoutPill()
        updateContentInset()
        opening = true
        filter("")
        opening = false
        // the suggestions come with the bar: each icon row a little behind the one above, stretching, then landing
        content.animate().cancel()
        content.alpha = 1f; content.scaleX = 1f; content.scaleY = 1f; content.translationY = 0f
        poseOpen(0f)
        animateTo(1f, OPEN_MS) { posing = false; resetPose(); showCursor() }
        field.isCursorVisible = false
        field.requestFocus()
        keyboardComing = false
        askForKeyboard()
        main.postDelayed(noKeyboard, 2500)
    }

    /**
     * Keeps asking until the keyboard is on its way. Just back from an app that had it up, the IME is still
     * handing over and turns the field down (not its target yet) for a few hundred ms, then attaches without
     * showing: one retry on the next frame was too soon.
     */
    private fun askForKeyboard(until: Long = SystemClock.uptimeMillis() + KEYBOARD_RETRY_MS) {
        main.removeCallbacks(keyboardRetry)
        keyboardDeadline = until
        keyboardRetry.run()
    }

    private var keyboardDeadline = 0L
    /** Our keyboard has started coming up this session: stop asking (and don't undo the user hiding it). */
    private var keyboardComing = false
    private val keyboardRetry: Runnable = object : Runnable {
        override fun run() {
            // not the insets: mid hand-over they can still say "visible" for the app's keyboard going down
            if (!isOpen || keyboardComing) return
            context.getSystemService(InputMethodManager::class.java)?.showSoftInput(field, 0)
            if (SystemClock.uptimeMillis() < keyboardDeadline) main.postDelayed(this, 80)
        }
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        // the window only now became the IME's target: ask again
        if (hasWindowFocus && isOpen && !isLifting) askForKeyboard()
    }

    /**
     * Morphs back into [to] (by default where it came from) while the keyboard goes down. Results stay in
     * place: one of them may be mid-drag to the Home screen. [lift]: a swipe up closed it, so they rise away as
     * they fade (the drop-in after a swipe down, reversed).
     */
    fun close(to: Origin = origin, lift: Boolean = false) {
        if (!isOpen) return
        if (isLifting) dropLift()
        origin = to
        shutDown()
        content.animate().alpha(0f).translationY(if (lift) -dp.dp(OPEN_RISE_DP) else content.translationY).setDuration(150).start()
        dissolveQuery()
        if (riseDriven) {
            riseStarted = true
            riseAnim?.cancel()
            riseAnim = ValueAnimator.ofFloat(rise, 0f).apply {
                duration = (MORPH_MS * abs(f)).toLong().coerceAtLeast(120L)
                interpolator = Easing.IME
                addUpdateListener { rise = it.animatedValue as Float; layoutPill() }
                start()
            }
        }
        animateTo(0f) { posing = false; resetPose(); onClose() }
    }

    /** No longer open: pending work stops and the keyboard goes down. */
    private fun shutDown() {
        isOpen = false
        bounceWant = 0f; bounceAnim?.cancel()
        main.removeCallbacks(noKeyboard)
        main.removeCallbacks(keyboardRetry)
        main.removeCallbacks(settled)
        main.removeCallbacks(riseFallback)
        pendingFetch?.let { main.removeCallbacks(it) }
        pendingPlay?.let { main.removeCallbacks(it) }
        pendingInputType?.let { main.removeCallbacks(it) }
        pendingSources?.let { main.removeCallbacks(it) }
        autoCorrectOn = false
        net.shutdownNow()
        playNet.shutdownNow()
        context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(field.windowToken, 0)
        field.isCursorVisible = false
    }

    /** The query dissolves into the hint, so the pill lands showing "Search" like the one it becomes. */
    private fun dissolveQuery() {
        if (field.length() > 0) field.animate().alpha(0f).setDuration(110).withEndAction {
            field.text = null
            field.animate().alpha(1f).setDuration(150).start()
        }.start()
    }

    // ---------------------------------------------------------------------------------------------
    // Lift-Off
    // ---------------------------------------------------------------------------------------------

    /** How far the bar rises in Lift-Off: from its pill to where it rests on the keyboard. */
    val liftTravel get() = dp.dp(260f)

    /**
     * Opens over the live Home screen: [setLift] follows the gesture, [raiseKeyboard] starts the second stage and
     * [endLift] settles it. [fromAbove] is kept for the launcher's swipe-up variant; both look the same.
     */
    fun beginLift(from: Origin, fromAbove: Boolean = false) {
        sources.snapshot.let { scores = it.scores; suggested = it.contacts }
        picks = sources.picks()
        riseDriven = false
        anim?.cancel()
        origin = from
        isOpen = true
        isLifting = true
        spot = true
        spotUp = false
        keyboardAsked = false
        floorK = 0f
        lift = 0f
        f = 0f
        backdrop.liveHome = true
        visibility = VISIBLE
        kb = rememberedKeyboard(); kbTarget = kb; spotKb = kb.coerceAtLeast(1f)
        updateContentInset()
        opening = true
        filter("")
        opening = false
        content.animate().cancel()
        content.scaleX = 1f; content.scaleY = 1f
        posing = false
        resetPose()
        field.isCursorVisible = false
        setLift(0f)
    }

    /** Lift-Off back to Home: [setLift] runs down to 0, then [endLift]. [away]: a swipe up closed it, so the results rise away. */
    fun beginLiftClose(to: Origin, away: Boolean = false) {
        if (!isOpen) return
        anim?.cancel()
        origin = to
        closeKb = ime.toFloat()
        spotUp = false
        floorAnim?.cancel(); floorK = 0f
        isLifting = true
        shutDown()
        // opened by tap and still rising: the finger takes over from wherever the bar is
        if (riseDriven) { riseAnim?.cancel(); riseAnim = null; riseDriven = false; f = minOf(f, rise) }
        lift = f
        if (away) liftSign = -1f
        content.animate().cancel()
        dissolveQuery()
    }

    /** Lift-Off at [p] (0 = Home's pill, 1 = open; a little over 1 while the finger pulls past the end). */
    fun setLift(p: Float) {
        if (!isLifting) return
        lift = p
        f = p.coerceIn(0f, 1f)
        layoutPill()
    }

    private fun liftFocus(p: Float) = 1f - (1f - p.coerceIn(0f, 1f)).pow(2.2f)
    private fun liftFade(p: Float) = liftFocus(p)

    /** Lift-Off settled: [open] leaves search up (keyboard and all), otherwise it is gone and [onClose] runs. */
    fun endLift(open: Boolean) {
        if (!isLifting) return
        if (open && isOpen) {
            isLifting = false
            f = 1f
            bounceWant = 0f
            raiseKeyboard()                                          // already on its way after a released drag
            if (ime > 0 && !imeAnimating) spotUp = true
            layoutPill()
            showCursor()
            return
        }
        dropLift()
        f = 0f; layoutPill()
        if (isOpen) shutDown()
        onClose()
    }

    /**
     * The bar will overshoot its resting place by about [amount] px as it lands (0: no bounce). It isn't added
     * after the landing (that read as a second push once everything had stopped): while the lift carries it in,
     * the bar hands itself over to its own looser spring, keeping its speed, at the moment that spring would
     * overshoot by [amount]. So it sails past the keyboard's stop and settles back as everything else arrives.
     */
    fun bounceBar(amount: Float) {
        bounceAnim?.cancel()
        baseTop = Float.NaN; baseV = Float.NaN
        // a fading bar never travelled, so it has nothing to land from
        bounceWant = if (amount < 0.5f || !isOpen || (::origin.isInitialized && origin.fade)) 0f else amount
        if (bounceWant > 0f) field.isCursorVisible = false
    }

    /** The bar at [top] (where the lift and keyboard put it), or where its own landing spring has it. */
    private fun landed(top: Float): Float {
        val rest = barTop(kb, dp.searchBarHeight.toFloat())
        val now = AnimationUtils.currentAnimationTimeMillis()
        if (bounceWant > 0f && bounceAnim == null) {
            // speed: from the first layout of one frame to the next (the lift and the keyboard each lay it out)
            if (baseTop.isNaN()) { baseTop = top; baseAt = now }
            else if (now > baseAt) {
                val v = (top - baseTop) * 1000f / (now - baseAt)
                baseV = if (baseV.isNaN()) v else baseV + (v - baseV) * 0.5f
                baseTop = top; baseAt = now
                if (overshoot(top - rest, baseV) <= bounceWant) startLanding(top - rest, baseV, now)
            }
        }
        if (bounceAnim == null) return top
        val y = rest + landing(bounceD0, bounceV0, (now - bounceT0) / 1000f)
        // never lower than the lift and keyboard put it (a taller keyboard than remembered still pushes it up),
        // except for the spring's small dip below its rest after the overshoot
        return minOf(top + maxOf(0f, y - rest), y)
    }

    private fun startLanding(d0: Float, v0: Float, now: Long) {
        bounceWant = 0f
        bounceD0 = d0; bounceV0 = v0; bounceT0 = now
        val wd = BAR_LAND_OMEGA * sqrt(1f - BAR_LAND_ZETA * BAR_LAND_ZETA)
        val reach = maxOf(abs(d0), abs((v0 + BAR_LAND_ZETA * BAR_LAND_OMEGA * d0) / wd), 0.3f)
        // still until it's within 0.3 px
        val settle = (ln(reach / 0.3f) / (BAR_LAND_ZETA * BAR_LAND_OMEGA)).coerceIn(0.2f, 0.9f)
        bounceAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2000L
            interpolator = LinearInterpolator()
            addUpdateListener {
                layoutPill()
                // the lift may still be easing out (the bar is held at it): end only once it is done
                if ((AnimationUtils.currentAnimationTimeMillis() - bounceT0) / 1000f >= settle && !isLifting) it.cancel()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (bounceAnim !== animation) return
                    bounceAnim = null; layoutPill(); showCursor()
                }
            })
            start()
        }
    }

    /** The bar's landing spring, [t] s after it took over from [d0] px below its rest moving at [v0] px/s (down): px below its rest. */
    private fun landing(d0: Float, v0: Float, t: Float): Float {
        val zw = BAR_LAND_ZETA * BAR_LAND_OMEGA
        val wd = BAR_LAND_OMEGA * sqrt(1f - BAR_LAND_ZETA * BAR_LAND_ZETA)
        return exp(-zw * t) * (d0 * cos(wd * t) + (v0 + zw * d0) / wd * sin(wd * t))
    }

    /** How far past its rest the landing spring would carry a bar [d0] px below it moving at [v0] px/s (down). */
    private fun overshoot(d0: Float, v0: Float): Float {
        var low = 0f
        var t = 0f
        while (t < 0.6f) { low = minOf(low, landing(d0, v0, t)); t += 0.004f }
        return -low
    }

    /** The typing cursor, once the bar has stopped moving (morph, results, lift and landing bounce all done). */
    private fun showCursor() {
        if (!isOpen || isLifting || anim?.isRunning == true || bounceAnim?.isRunning == true) return
        if (riseDriven && rise < 1f) return                          // still rising with the keyboard
        if (content.alpha < 1f) return                               // the results are still coming in
        field.isCursorVisible = true
    }

    /** Lets go of a lift part-way. */
    private fun dropLift() {
        isLifting = false
        floorAnim?.cancel()
        clearLiftLook()
    }

    private fun clearLiftLook() {
        posing = false; resetPose()
        content.setRenderEffect(null)
        content.scaleX = 1f; content.scaleY = 1f; content.translationY = 0f; content.alpha = 1f
    }

    private fun animateTo(to: Float, durationMs: Long? = null, end: (() -> Unit)? = null) {
        anim?.cancel()
        anim = ValueAnimator.ofFloat(f, to).apply {
            duration = durationMs ?: (MORPH_MS * abs(to - f)).toLong().coerceAtLeast(120L)
            interpolator = if (durationMs != null) SPRING else Easing.IME
            addUpdateListener { val v = it.animatedValue as Float; f = v.coerceIn(0f, 1f); fx = v; layoutPill() }
            if (end != null) addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) { cancelled = true }
                override fun onAnimationEnd(animation: Animator) { if (!cancelled) end() }
            })
            start()
        }
    }

    companion object {
        /**
         * iOS 26 Spotlight's spring (damping ratio 0.84, stiffness 380) as a step response over [SPRING_S] seconds: it
         * overshoots a little and settles.
         */
        private const val SPRING_S = 0.5f
        private val SPRING = android.animation.TimeInterpolator { x ->
            val zeta = 0.84f; val w0 = sqrt(380f)
            val wd = w0 * sqrt(1f - zeta * zeta)
            val t = x * SPRING_S
            (1f - exp(-zeta * w0 * t) * (cos(wd * t) + zeta * w0 / wd * sin(wd * t))).let { if (x >= 1f) 1f else it }
        }
        /** Bar morph (open / close); the Home ⇄ Apps transition that goes with it uses the same length. */
        const val MORPH_MS = 300L
        private const val KEY_CONTACTS_DECLINED = "contacts_declined"
        private const val ROW_TALL = "tall"
        private const val CHIP = "chip"
        private const val INVITE_ID = -1L
        private const val CHIP_DP = 44f
        private const val CHIP_MAX_DP = 72f
        private const val CHIP_GAP_DP = 8f
        private const val SECTION_GAP_DP = 10f
        private const val ROW_DP = 48f
        private const val CARD_PAD_DP = 6f
        private const val MAX_APPS = 8
        private const val MAX_WEB = 5
        /** The answers row's height. */
        private const val ANSWER_DP = 60f
        private const val HEADER_DP = 34f
        private const val PLAY_STORE = "com.android.vending"
        private const val INPUT_PLAIN = InputType.TYPE_CLASS_TEXT
        private const val INPUT_AUTOCORRECT = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        /** A keyboard this still (ms) under the search field is a settled one, whose height can be learned. */
        private const val SETTLE_MS = 350L
        /** Opening by tap: how long the bar waits for the keyboard before it rises without it (an app's hands over in ~400 ms). */
        private const val RISE_WAIT_MS = 600L
        private const val SUGGESTED_ROWS = SearchSources.MAX_SUGGESTED / 2
        /** Results rising in with the bar (MORPH_MS); the Apps screen's grid comes in the same way after a swipe up. */
        const val OPEN_MS = 500L
        /** How far the bar and the suggestions travel in, and how much they stretch on the way. */
        private const val SLIDE_DP = 140f
        /** How far the suggestions travel down into place. */
        private const val CONTENT_SLIDE_DP = 28f
        private const val STRETCH = 0.14f
        const val OPEN_RISE_DP = 48f
        /** Lift-Off: how far the results rise into place, and how blurred they start. */
        private const val LIFT_RISE_DP = 38f
        private const val LIFT_BLUR_DP = 9f
        /** Gap between the search bar and the keyboard. */
        private const val BAR_GAP_DP = 10f
        /** [spot]: how long to wait for a keyboard before the bar comes up without one. */
        private const val NO_KEYBOARD_MS = 700L
        /** [spot]: the bar's margin from each screen edge. */
        private const val SPOT_BAR_SIDE_DP = 12f
        /** [spot]: how far below their final place the suggestions fade in, and how much further the pull takes them. */
        private const val SPOT_HOLD_DP = 48f
        private const val SPOT_PULL_DP = 80f
        /**
         * [bounceBar]'s landing spring (stiffness ~1000, ζ 0.7): firm enough that the bar takes itself over while
         * still moving fast (2–3 px/ms on a Pixel 10 Pro XL) and peaks before the keyboard stops; one overshoot, no
         * visible dip. 0.190's loose wobble (ζ 0.44) started only once the lift had all but stopped (user: the
         * bounce "happens after the animation is supposed to be over").
         */
        private const val BAR_LAND_OMEGA = 32f
        private const val BAR_LAND_ZETA = 0.7f
        private const val FADE_MS = 150L
        /** The frosted bar's ink: white (as the Home pill and the results), or dark over frost brighter than this. */
        private const val FROST_DARK_INK_ABOVE = 0.30f
        /** A drag counts as a swipe up / down when its height is over this much of its width (about 50° off vertical). */
        private const val SWIPE_SLANT = 0.8f
        private const val FROST_HINT = 0xD9FFFFFF.toInt()
        private const val FROST_TEXT = 0xFFFFFFFF.toInt()
        private const val FROST_HINT_DARK = 0xFF48484D.toInt()
        /** How long [askForKeyboard] keeps trying (the IME hand-over from an app has taken ~400 ms). */
        private const val KEYBOARD_RETRY_MS = 1500L
        private val R_ENTERABLE = com.oneuiclone.home.R.id.search_enterable
        private val AVATAR_COLORS = intArrayOf(0xFF5B8DEF.toInt(), 0xFF3FAE7A.toInt(), 0xFFE0794A.toInt(), 0xFFB065D6.toInt(), 0xFFD9A93A.toInt(), 0xFF4BA8B8.toInt())
    }

    /** Contact photo in a circle, or the initial on a colour. */
    private class ContactAvatar(context: Context, private val photo: Bitmap?, name: String, private val color: Int) : View(context) {
        private val initial = name.trim().take(1).uppercase()
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
        private val path = android.graphics.Path()
        override fun onDraw(canvas: android.graphics.Canvas) {
            val r = width / 2f
            if (photo != null) {
                path.reset(); path.addCircle(r, r, r, android.graphics.Path.Direction.CW)
                canvas.save(); canvas.clipPath(path)
                canvas.drawBitmap(photo, null, android.graphics.RectF(0f, 0f, width.toFloat(), height.toFloat()), paint)
                canvas.restore()
                return
            }
            paint.color = color
            canvas.drawCircle(r, r, r, paint)
            paint.color = 0xFFFFFFFF.toInt()
            if (initial.isEmpty()) {
                // person glyph (permission row)
                canvas.drawCircle(r, r * 0.78f, r * 0.30f, paint)
                canvas.drawArc(r * 0.42f, r * 1.18f, r * 1.58f, r * 2.2f, 180f, 180f, true, paint)
                return
            }
            paint.textSize = r * 0.95f
            paint.textAlign = android.graphics.Paint.Align.CENTER
            paint.typeface = Fonts.ui(context, 600)
            val fm = paint.fontMetrics
            canvas.drawText(initial, r, r - (fm.ascent + fm.descent) / 2f, paint)
        }
    }
}
