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
import android.animation.ObjectAnimator
import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.text.TextUtils
import android.content.pm.LauncherApps
import com.oneuiclone.home.ui.SearchSources.Contact
import android.content.pm.ShortcutInfo
import android.graphics.Matrix
import android.graphics.Bitmap
import android.graphics.Insets
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.CancellationSignal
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
import android.view.WindowInsetsAnimationControlListener
import android.view.WindowInsetsAnimationController
import android.view.animation.AnimationUtils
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
import android.graphics.Color

/**
 * App Search: its own full-screen page, designed after iOS Spotlight. It has its own frosted background (the
 * "Search blur" setting, [com.oneuiclone.home.ui.BackgroundController]), its own search bar at the top under the status
 * bar (not the Apps screen's bar or the Home pill: nothing morphs out of them), and its own Top Hits memory
 * ([SearchRecents]). Under the bar a scrolling column of rounded cards:
 *
 *  - Top Hits: four apps in one row. Idle it holds the apps searched before, topped up with suggestions one by one;
 *    typing replaces them with the matches, in the same card, and the app that Enter opens gets a plate behind its
 *    icon (cut to the icon shape, never behind the label).
 *  - Suggestions: the four most used apps as rows; the chevron opens the app's quick shortcuts.
 *  - Contacts: five favourites (the matches while typing). Answers, Play Store and Google suggestions show up in
 *    their own cards while typing.
 *
 * It opens and closes like Spotlight: the page behind it blurs and pulls back (the launcher's lift), the bar drops in
 * from above while the cards follow one after another, fading in from slightly smaller and out of a blur, and the
 * column lands with a small stretch. The finger drives all of it through [setLift]; at the top and the bottom the column
 * has an overscroll stretch, and pulling it far enough dismisses the page.
 */
@SuppressLint("ViewConstructor")
class AppsSearch(
    context: Context,
    private val dp: DeviceProfile,
    private val apps: () -> List<AppInfo>,
    private val onLaunch: (IconView, AppInfo) -> Unit,
    private val configureIcon: (IconView, AppInfo) -> Unit,
    private val sources: SearchSources,
    private val firstPage: () -> Set<AppKey>,
    private val recents: SearchRecents,
    private val shortcuts: ShortcutLoader,
    /** The blurred wallpaper the bar is frosted with. */
    private val glass: WidgetGlass? = null,
    /** The bar's own transparency setting (0..100), -1 for the default. */
    private val barTransparency: Int = -1,
    private val onOpenIntent: (View, Intent) -> Unit,
    private val onRequestContacts: () -> Unit,
    private val canSwipeHome: () -> Boolean = { true },
    private val onSwipeHome: () -> Unit = {},
    private val onSwipeUp: () -> Unit = {},
    private val onDismiss: () -> Unit,
    private val onClose: () -> Unit,
) : FrameLayout(context) {

    private val main = Handler(Looper.getMainLooper())
    private val imm = context.getSystemService(InputMethodManager::class.java)
    private val colors = SearchColors.of(context)
    private val argb = ArgbEvaluator()

    var isOpen = false; private set
    var isLifting = false; private set

    // ---- the bar ------------------------------------------------------------------------------------------------
    private val pillBg = GradientDrawable()
    private var pillGlass: WidgetGlass? = null
    private var glassAlpha = 1f
    private var frostDim = 1f
    private var sheen = 1f
    private val pillAt = Matrix()
    private val pillNow = Matrix()
    private var frostHint = FROST_HINT
    private var frostText = FROST_TEXT
    private val pill = FrameLayout(context)
    private val field = EditText(context)
    private val glyph = MagnifierView(context, FROST_HINT)
    private val clear = ClearView(context)

    /** Top of the bar: under the status bar, where the concept has it. */
    private val barY get() = (dp.insets.top + dp.dpi(BAR_TOP_DP)).toFloat()
    private val barBottom get() = barY + dp.searchBarHeight

    // ---- the page -----------------------------------------------------------------------------------------------
    private val scroller = SearchScrollView(context)
    private val content = LinearLayout(context)
    private val hitsRow = LinearLayout(context)

    /** A titled card: the label sits above the card, like Spotlight's section headers. */
    private inner class Section(title: String?) {
        val box = LinearLayout(context)
        val card = LinearLayout(context)
        init {
            box.orientation = LinearLayout.VERTICAL
            box.clipChildren = false
            box.visibility = View.GONE
            box.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> v.pivotX = v.width / 2f; v.pivotY = 0f }
            if (title != null) {
                box.addView(TextView(context).apply {
                    text = title
                    setTextColor(0xD9FFFFFF.toInt())
                    typeface = Fonts.ui(context, 600)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    leftMargin = dp.dpi(20f); bottomMargin = dp.dpi(8f)
                })
            }
            card.orientation = LinearLayout.VERTICAL
            card.isClickable = true                      // taps on a card never fall through to "tap outside"
            card.clipToOutline = true
            card.background = GradientDrawable().apply {
                cornerRadius = dp.dp(CARD_RADIUS_DP)
                setColor(CARD_FILL)
                setStroke(dp.dpi(1f), CARD_STROKE)
            }
            box.addView(card, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
    }

    private val topHits = Section("Top Hits")
    private val answerS = Section(null)
    private val playS = Section(null)
    private val suggestions = Section("Suggestions")
    private val contactsS = Section("Contacts")
    private val webS = Section("Search Web")
    private val sections = listOf(topHits, answerS, playS, suggestions, contactsS, webS)

    // ---- state of the results -----------------------------------------------------------------------------------
    private var scores: Map<AppKey, Double> = emptyMap()
    private var suggested: List<Contact> = emptyList()
    private var picks = SearchSources.Picks(emptyMap(), emptyMap(), emptySet())
    private var appsList: List<AppInfo> = emptyList()
    private var contactsList: List<Contact> = emptyList()
    private var webList: List<String> = emptyList()
    private var answer: Answer? = null
    private var playAnswer: Answer? = null
    private var shownApps: List<AppKey> = emptyList()
    private var shownSuggest: List<AppKey> = emptyList()
    private var shownContacts: List<Long> = emptyList()
    private var shownContactsInvite = false
    private var shownWeb: List<String> = emptyList()
    private var shownAnswer: Answer? = null
    private var shownPlayAnswer: Answer? = null
    private var enterTarget: View? = null
    private var opening = false
    private var pendingSources: Runnable? = null
    private var pendingFetch: Runnable? = null
    private var pendingPlay: Runnable? = null
    private var pendingInputType: Runnable? = null
    private var autoCorrectOn = false
    private val searchPrefs = context.getSharedPreferences("app_search", Context.MODE_PRIVATE)
    private val seenContacts = LinkedHashMap<Long, Contact>()
    private val net = Executors.newSingleThreadExecutor { r -> Thread(r, "web-suggest") }
    private val playNet = Executors.newSingleThreadExecutor { r -> Thread(r, "play-suggest") }
    /** Normalised queries whose Google autocomplete suggestions pointed to an app ("<query> app", "apk", …). */
    private val suggestApps = HashSet<String>()
    private val playCache = HashMap<String, SearchAnswers.PlayApp?>()

    // ---- progress -----------------------------------------------------------------------------------------------
    /** 0 closed .. 1 open; a little over 1 while the finger over-pulls. */
    private var p = 0f
    private var lift = 0f
    private var contentHeld = false
    private var heldP = 0f
    private var heldAt = 0L
    private var heldV = 0f
    private var stretch = 0f
    private var stretchAnim: SpringAnimation? = null
    private var pullShift = 0f
    private var pillBlurred = false
    private var contentBlurred = false
    private var anim: ValueAnimator? = null
    private val liftBlurs = !(context.getSystemService(android.app.ActivityManager::class.java)?.isLowRamDevice ?: false)

    // ---- keyboard -----------------------------------------------------------------------------------------------
    private var ime = 0
    private var imeAnimating = false
    private var kbTarget = 0f
    private var imeControl: WindowInsetsAnimationController? = null
    private var imeCancel: CancellationSignal? = null
    private var imeTries = 0
    private var imeBlend = 1f
    private var imeBlendAnim: ValueAnimator? = null
    private val keyboardSpot = KeyboardSpot(context)
    private val legacyKeyboardKey = "ime_height_${dp.widthPx}x${dp.heightPx}"

    /** How far the finger travels to bring the page up: the keyboard's height, as before. */
    val liftTravel get() = kbTarget

    private val drawerCellH get() = dp.appsGrid.height() / dp.appsRows
    private val hitsH get() = drawerCellH.coerceIn(dp.dpi(92f), dp.dpi(116f)) + dp.dpi(8f)

    private val imeCallback = object : WindowInsetsAnimation.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
        private fun WindowInsetsAnimation.isIme() = (typeMask and WindowInsets.Type.ime()) != 0
        override fun onPrepare(animation: WindowInsetsAnimation) { if (animation.isIme()) imeAnimating = true }
        override fun onStart(animation: WindowInsetsAnimation, bounds: WindowInsetsAnimation.Bounds): WindowInsetsAnimation.Bounds {
            if (animation.isIme() && isOpen && !isLifting) {
                val end = rootWindowInsets?.getInsets(WindowInsets.Type.ime())?.bottom ?: 0
                if (end > 0) { keyboardComing = true; kbTarget = end.toFloat() }
            }
            return bounds
        }
        override fun onProgress(insets: WindowInsets, running: MutableList<WindowInsetsAnimation>): WindowInsets {
            if (running.any { it.isIme() }) { ime = insets.getInsets(WindowInsets.Type.ime()).bottom; updatePadding() }
            return insets
        }
        override fun onEnd(animation: WindowInsetsAnimation) {
            if (!animation.isIme()) return
            imeAnimating = false
            ime = rootWindowInsets?.getInsets(WindowInsets.Type.ime())?.bottom ?: 0
            updatePadding()
            checkSettled()
        }
    }

    private val settled = Runnable {
        val now = rootWindowInsets?.getInsets(WindowInsets.Type.ime())?.bottom ?: 0
        if (isOpen && !isLifting && imeControl == null && !imeAnimating && field.hasFocus() && now > 0 && now == ime) keyboardSpot.sample(now)
    }
    private fun checkSettled() {
        main.removeCallbacks(settled)
        if (isOpen && ime > 0) main.postDelayed(settled, SETTLE_MS)
    }

    init {
        isClickable = true
        setOnClickListener { if (isOpen) onDismiss() }
        setWindowInsetsAnimationCallback(imeCallback)
        setOnApplyWindowInsetsListener { _, insets ->
            if (!imeAnimating) { ime = insets.getInsets(WindowInsets.Type.ime()).bottom; updatePadding(); checkSettled() }
            insets
        }

        // the column of cards
        content.orientation = LinearLayout.VERTICAL
        content.clipChildren = false
        val side = dp.dpi(BAR_SIDE_DP)
        for (s in sections) content.addView(s.box, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            leftMargin = side; rightMargin = side; bottomMargin = dp.dpi(18f)
        })
        scroller.addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        scroller.setOnClickListener { if (isOpen) onDismiss() }
        scroller.onPull = { t -> pullShift = if (t > 0f) t * 0.4f else 0f; applyBar() }
        scroller.onDragStart = { if (isOpen && ime > 0) hideKeyboard() }
        scroller.onPullRelease = { raw, v -> pullRelease(raw, v) }
        addView(scroller, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        // Top Hits: one row of four
        hitsRow.orientation = LinearLayout.HORIZONTAL
        hitsRow.clipChildren = false
        hitsRow.gravity = Gravity.CENTER_VERTICAL
        hitsRow.setPadding(dp.dpi(6f), 0, dp.dpi(6f), 0)
        topHits.card.clipChildren = false
        topHits.card.addView(hitsRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, hitsH))

        // the bar: its own, rounded all the way
        pill.background = GlassPill()
        pill.clipToOutline = false
        field.apply {
            background = null
            hint = "Search"
            setTextColor(FROST_TEXT)
            setHintTextColor(FROST_HINT)
            typeface = Fonts.ui(context, 400)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            isSingleLine = true
            maxLines = 1
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
            inputType = INPUT_PLAIN
            setPadding(dp.dpi(48f), 0, dp.dpi(46f), 0)
            gravity = Gravity.CENTER_VERTICAL
            isCursorVisible = false
        }
        pill.addView(field, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        pill.addView(glyph, LayoutParams(dp.dpi(22f), dp.dpi(22f), Gravity.START or Gravity.CENTER_VERTICAL).apply { leftMargin = dp.dpi(16f) })
        clear.visibility = View.INVISIBLE
        clear.setOnClickListener { field.setText("") }
        pill.addView(clear, LayoutParams(dp.dpi(30f), dp.dpi(30f), Gravity.END or Gravity.CENTER_VERTICAL).apply { rightMargin = dp.dpi(10f) })
        addView(pill, LayoutParams(dp.widthPx - 2 * side, dp.searchBarHeight).apply { leftMargin = side; topMargin = barY.toInt() })

        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                clear.visibility = if (s.isNullOrEmpty()) View.INVISIBLE else View.VISIBLE
                scroller.scrollTo(0, 0)
                filter(s?.toString() ?: "")
            }
        })
        field.setOnEditorActionListener { _, _, _ -> enterTarget?.performClick(); true }
        field.setOnClickListener { if (isOpen) { field.isCursorVisible = true; imm.showSoftInput(field, 0) } }

        styleBar()
        pickFrostInk()
        updatePadding()
    }

    /** The bar's own look: frosted glass in the pill shape, ink picked for what is behind it. */
    private fun styleBar() {
        pillBg.cornerRadius = dp.searchBarHeight / 2f
        pillBg.setColor(frostTint())
        pillBg.setStroke(dp.dpi(1f), colors.frostStroke)
        pillGlass = glass
        glyph.color = frostHint
        field.setHintTextColor(frostHint)
        clear.color = frostHint
        pill.invalidate()
    }

    /** Scroll area: starts under the bar, ends above the keyboard (or the nav bar). */
    private fun updatePadding() {
        val top = (barBottom + dp.dp(14f)).roundToInt()
        val bottom = maxOf(ime, dp.insets.bottom) + dp.dpi(24f)
        if (scroller.paddingTop != top || scroller.paddingBottom != bottom) scroller.setPadding(0, top, 0, bottom)
    }

    private fun hideKeyboard() {
        keyboardComing = true
        imm.hideSoftInputFromWindow(field.windowToken, 0)
    }

    // ---- the filtering -------------------------------------------------------------------------------------------
    /**
     * The pill's background: [pillGlass] (fixed to the window, like the Home pill it grows from) in the pill's shape,
     * then the fill and stroke, then a rim lit from above that makes the open bar read as a pane of frosted glass.
     */
    private inner class GlassPill : android.graphics.drawable.DrawableWrapper(pillBg) {
        private val glassPaint = GlassPaint()
        private val rect = RectF()
        private val rimMatrix = android.graphics.Matrix()
        private val dim = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt() }
        /** A unit-tall gradient, stretched to the pill each frame (its height changes all through the morph). */
        private val rim = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = dp.dp(1f)
            shader = android.graphics.LinearGradient(0f, 0f, 0f, 1f, intArrayOf(colors.frostStroke, 0x0DFFFFFF, 0x1AFFFFFF),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        }
        override fun draw(canvas: android.graphics.Canvas) {
            val r = pillBg.cornerRadius
            pillAt.reset(); pill.transformMatrixToGlobal(pillAt)
            val g = pillGlass
            if (g != null && glassAlpha > 0f && glassPaint.aim(g, pillAt)) {
                glassPaint.paint.alpha = (glassAlpha * 255).roundToInt()
                rect.set(bounds)
                canvas.drawRoundRect(rect, r, r, glassPaint.paint)
                // the Apps screen's dim, so the frost sits on the same scene as the blur around it
                dim.alpha = (frostDim * FROST_DIM * 255).roundToInt()
                canvas.drawRoundRect(rect, r, r, dim)
            }
            super.draw(canvas)
            if (sheen > 0f) {
                val half = rim.strokeWidth / 2f
                rect.set(bounds); rect.inset(half, half)
                rimMatrix.setScale(1f, rect.height()); rimMatrix.postTranslate(0f, rect.top)
                rim.shader.setLocalMatrix(rimMatrix)
                rim.alpha = (sheen * 255).roundToInt()
                canvas.drawRoundRect(rect, r - half, r - half, rim)
            }
        }
    }

    // the glass redraws the views it lists when it's rebuilt (a new wallpaper)
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        glass?.views?.add(pill)
    }


    /**
     * The frosted bar's ink for where it rests: white over most wallpapers, like the Home pill and the results; dark
     * when the frost there comes out bright enough that white would wash out.
     */
    private fun pickFrostInk(animate: Boolean = false) {
        val night = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val light = !night && frostLuminance() > FROST_DARK_INK_ABOVE
        val hint = if (light) FROST_HINT_DARK else FROST_HINT
        val text = if (light) colors.text else FROST_TEXT
        inkAnim?.cancel()
        if (!animate || (hint == frostHint && text == frostText)) {
            frostHint = hint; frostText = text
            field.setTextColor(text)
            return
        }
        // the bar settled somewhere else (no keyboard after all): its ink crossfades instead of flipping
        val fromHint = frostHint; val fromText = frostText
        inkAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = FADE_MS
            interpolator = Easing.BASIC
            addUpdateListener {
                val t = it.animatedFraction
                frostHint = argb.evaluate(t, fromHint, hint) as Int
                frostText = argb.evaluate(t, fromText, text) as Int
                field.setTextColor(frostText)
                styleBar()
            }
            start()
        }
    }
    private var inkAnim: ValueAnimator? = null

    /** The open bar runs the screen's full width, with just a small margin each side (not the apps grid's inset). */
    private val barSide get() = dp.dpi(BAR_SIDE_DP)
    private val barWidth get() = dp.widthPx - 2 * barSide

    /** Relative luminance (0..1) of the frost where the bar comes to rest ([kbTarget]): the glass there, dimmed, under [frostTint]. */
    private fun frostLuminance(): Float {
        val gl = glass ?: return 0f
        val b = gl.bitmap ?: return 0f                            // no glass: the frost is over the apps screen's dimmed blur
        val s = gl.scale
        val top = barY
        val x0 = (barSide / s).toInt().coerceIn(0, b.width - 1)
        val x1 = ((barSide + barWidth) / s).toInt().coerceIn(x0 + 1, b.width)
        val y0 = (top / s).toInt().coerceIn(0, b.height - 1)
        val y1 = ((top + dp.searchBarHeight) / s).toInt().coerceIn(y0 + 1, b.height)
        val tint = frostTint()
        val a = android.graphics.Color.alpha(tint) / 255f
        fun lin(c: Float) = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
        val tr = android.graphics.Color.red(tint) / 255f; val tg = android.graphics.Color.green(tint) / 255f; val tb = android.graphics.Color.blue(tint) / 255f
        var sum = 0f; var n = 0
        val stepX = maxOf(1, (x1 - x0) / 24); val stepY = maxOf(1, (y1 - y0) / 4)
        var y = y0
        while (y < y1) {
            var x = x0
            while (x < x1) {
                val p = b.getPixel(x, y)
                // the dim and the tint over the glass, then to linear light
                val k = (1 - FROST_DIM) * (1 - a)
                val r = lin(android.graphics.Color.red(p) / 255f * k + tr * a)
                val g = lin(android.graphics.Color.green(p) / 255f * k + tg * a)
                val bl = lin(android.graphics.Color.blue(p) / 255f * k + tb * a)
                sum += 0.2126f * r + 0.7152f * g + 0.0722f * bl; n++
                x += stepX
            }
            y += stepY
        }
        return if (n == 0) 0f else sum / n
    }

    /** The open bar's tint: lighter over the glass, milkier without it. */
    private fun frostTint() = seeThrough(if (glass?.bitmap != null) colors.frost else colors.frostBare, barTransparency)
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

    private fun filter(q: String) {
        if (!isOpen) return                       // closing: the query is cleared into the hint, results stay put
        val query = normalize(q.trim())
        if (query.isEmpty()) {
            pendingFetch?.let { main.removeCallbacks(it) }
            pendingPlay?.let { main.removeCallbacks(it) }
            pendingSources?.let { main.removeCallbacks(it) }
            setAutoCorrect(false)
            appsList = mostUsed()
            contactsList = suggested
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

    /** Nothing typed: Top Hits = apps searched before, then suggestions (one by one). */
    private fun mostUsed(): List<AppInfo> = recents.slots(apps(), scores, firstPage())

    /** The four most used apps that Top Hits doesn't already show. */
    private fun mostUsedApps(exclude: Set<AppKey>): List<AppInfo> =
        apps().filter { it.key !in exclude }.sortedByDescending { scores[it.key] ?: 0.0 }.take(SUGGEST_COUNT)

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


    // ---- rendering ------------------------------------------------------------------------------------------------
    private fun render() {
        val idle = field.text.isNullOrBlank()
        val invite = !sources.contactsAllowed && !searchPrefs.getBoolean(KEY_CONTACTS_DECLINED, false)
        showTopHits(appsList)
        if (idle) {
            showSuggestions(mostUsedApps(appsList.mapTo(HashSet()) { it.key }))
            showAnswer(null); showPlayAnswer(null)
            showContacts(contactsList.take(SearchSources.MAX_SUGGESTED), invite)
            showWeb(emptyList())
        } else {
            showSuggestions(emptyList())
            showAnswer(answer); showPlayAnswer(playAnswer)
            showContacts(contactsList.take(SearchSources.MAX_MATCHES), invite)
            showWeb(webList.take(MAX_WEB))
        }
        updateEnterTarget()
        applyProgress()                     // a card that just appeared takes its place in the open animation
    }

    /** A view that fades in (what changed in the results), unless the page is still opening. */
    private fun reveal(v: View) {
        if (opening) return
        v.alpha = 0f
        v.animate().alpha(1f).setDuration(FADE_MS).setInterpolator(Easing.BASIC).start()
    }

    private fun showTopHits(list: List<AppInfo>) {
        val keys = list.map { it.key }
        if (keys == shownApps) return
        val old = shownApps
        shownApps = keys
        if (enterTarget is IconView) enterTarget = null
        hitsRow.removeAllViews()
        topHits.box.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
        if (list.isEmpty()) return
        list.forEachIndexed { i, a ->
            val v = IconView(context, dp).apply {
                label = a.label
                contentDescription = a.label
                setOnClickListener { launchApp(this, a) }
                configureIcon(this, a)
            }
            hitsRow.addView(v, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            if (old.getOrNull(i) != a.key) reveal(v)
        }
        // fewer than four matches: the icons keep their column width
        repeat(SearchRecents.COUNT - list.size) { hitsRow.addView(View(context), LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)) }
    }

    /** An app opened from Top Hits: after typing it is remembered, so Top Hits changes one by one. */
    private fun launchApp(v: IconView, a: AppInfo) {
        val typed = field.text?.toString()?.trim().orEmpty()
        if (typed.isNotEmpty()) recents.searched(a.key)
        sources.picked(typed, a.key)
        onLaunch(v, a)
    }

    private fun showSuggestions(list: List<AppInfo>) {
        val keys = list.map { it.key }
        if (keys == shownSuggest) return
        val old = shownSuggest
        shownSuggest = keys
        suggestions.card.removeAllViews()
        suggestions.box.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
        list.forEachIndexed { i, a ->
            shortcuts.prefetch(a)
            val r = suggestionRow(a)
            addRow(suggestions.card, r, LayoutParams.WRAP_CONTENT, SUGGEST_INDENT_DP)
            if (old.getOrNull(i) != a.key) reveal(r)
        }
    }

    /** One most-used app: icon, name, and a chevron that opens its quick shortcuts under it. */
    private fun suggestionRow(a: AppInfo): View {
        val wrap = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val icon = SmallIcon(dp.dpi(SUGGEST_ICON_DP)).apply {
            contentDescription = a.label
            setOnClickListener { launchSuggestion(this, a) }
            configureIcon(this, a)
            showLabel = false
        }
        val sub = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        val head = row(icon, SUGGEST_ICON_DP, a.label, null, false, true) { launchSuggestion(icon, a) } as LinearLayout
        val chev = head.getChildAt(head.childCount - 1) as ChevronView
        chev.isClickable = true
        chev.setOnClickListener {
            if (sub.visibility == View.VISIBLE) {
                sub.visibility = View.GONE
                chev.animate().rotation(0f).setDuration(FADE_MS).start()
            } else {
                val list = shortcuts.get(a).take(MAX_SHORTCUTS)
                if (list.isEmpty()) { launchSuggestion(icon, a); return@setOnClickListener }
                sub.removeAllViews()
                list.forEach { (sc, bmp) -> sub.addView(shortcutRow(sc, bmp), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp.dpi(SHORTCUT_ROW_DP))) }
                sub.visibility = View.VISIBLE
                reveal(sub)
                chev.animate().rotation(90f).setDuration(FADE_MS).start()
            }
        }
        wrap.addView(head, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp.dpi(ROW_DP)))
        wrap.addView(sub, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        return wrap
    }

    private fun shortcutRow(sc: ShortcutInfo, bmp: Bitmap): View {
        val img = ImageView(context).apply { setImageBitmap(bmp) }
        val r = row(img, SHORTCUT_ICON_DP, (sc.shortLabel ?: sc.longLabel ?: "").toString(), null, false) { startShortcut(sc) } as LinearLayout
        r.setPadding(dp.dpi(16f + (SUGGEST_ICON_DP - SHORTCUT_ICON_DP) / 2f + 2f), 0, dp.dpi(14f), 0)
        return r
    }

    private fun startShortcut(sc: ShortcutInfo) {
        try {
            context.getSystemService(LauncherApps::class.java)?.startShortcut(sc.`package`, sc.id, null, null, sc.userHandle)
        } catch (_: Exception) {}
        onDismiss()
    }

    private fun launchSuggestion(v: IconView, a: AppInfo) {
        sources.picked("", a.key)
        onLaunch(v, a)
    }

    private fun showContacts(list: List<Contact>, invite: Boolean) {
        val ids = list.map { it.id }
        val showInvite = invite && !sources.contactsAllowed
        if (ids == shownContacts && showInvite == shownContactsInvite) return
        val old = shownContacts
        shownContacts = ids
        shownContactsInvite = showInvite
        contactsS.card.removeAllViews()
        if (enterTarget?.parent?.parent === contactsS.card) enterTarget = null
        if (showInvite) {
            contactsS.box.visibility = View.VISIBLE
            val r = row(ContactAvatar(context, null, "", AVATAR_COLORS[0]), CONTACT_ICON_DP, "Allow access to show contacts", null, false, true) { onRequestContacts() }
            addRow(contactsS.card, r, dp.dpi(ROW_DP), CONTACT_INDENT_DP)
            return
        }
        contactsS.box.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
        list.forEachIndexed { i, c ->
            val avatar = ContactAvatar(context, c.photo, c.name, avatarColor(c.name))
            val r = row(avatar, CONTACT_ICON_DP, c.name, null, true, true) { v ->
                sources.contactOpened(c)
                onOpenIntent(v, Intent(Intent.ACTION_VIEW, c.uri))
            }
            addRow(contactsS.card, r, dp.dpi(ROW_DP), CONTACT_INDENT_DP)
            if (old.getOrNull(i) != c.id) reveal(r)
        }
    }

    private fun showWeb(list: List<String>) {
        if (list == shownWeb) return
        val old = shownWeb
        shownWeb = list
        webS.card.removeAllViews()
        if (enterTarget?.parent?.parent === webS.card) enterTarget = null
        webS.box.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
        list.forEachIndexed { i, s ->
            val r = row(MagnifierView(context, 0xCCFAFAFA.toInt()), WEB_ICON_DP, s, null, true) { webSearch(s) }
            addRow(webS.card, r, dp.dpi(WEB_ROW_DP), WEB_INDENT_DP)
            if (old.getOrNull(i) != s) reveal(r)
        }
    }

    private fun showAnswer(a: Answer?) {
        if (a === shownAnswer) return
        val had = shownAnswer != null
        shownAnswer = a
        renderAnswerCard(answerS, a, !had)
    }

    private fun showPlayAnswer(a: Answer?) {
        if (a === shownPlayAnswer) return
        val had = shownPlayAnswer != null
        shownPlayAnswer = a
        renderAnswerCard(playS, a, !had)
    }

    private fun renderAnswerCard(s: Section, a: Answer?, fade: Boolean) {
        s.card.removeAllViews()
        if (enterTarget?.parent === s.card) enterTarget = null
        s.box.visibility = if (a == null) View.GONE else View.VISIBLE
        if (a == null) return
        val leading: View = if (a.icon != null) ImageView(context).apply { setImageDrawable(a.icon) } else TextView(context).apply {
            text = a.glyph ?: "="
            gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Fonts.ui(context, 600)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFEA8600.toInt()) }
        }
        val r = row(leading, ANSWER_ICON_DP, a.title, a.subtitle, true) { a.run(it) }
        s.card.addView(r, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp.dpi(ANSWER_DP)))
        if (fade) reveal(r)
    }

    /** One row of a card: [leading], a title (and a small subtitle), an optional chevron. */
    private fun row(leading: View, leadingDp: Float, title: String, subtitle: String?, enterable: Boolean,
                    chevron: Boolean = false, onClick: (View) -> Unit): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp.dpi(16f), 0, dp.dpi(14f), 0)
        isClickable = true
        setTag(R_ENTERABLE, enterable)
        background = rowRipple()
        setOnClickListener { onClick(this) }
        addView(leading, LinearLayout.LayoutParams(dp.dpi(leadingDp), dp.dpi(leadingDp)))
        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL }
        texts.addView(TextView(context).apply {
            text = title
            setTextColor(0xFFFFFFFF.toInt())
            typeface = Fonts.ui(context, 500)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        if (subtitle != null) texts.addView(TextView(context).apply {
            text = subtitle
            setTextColor(0xA6FFFFFF.toInt())
            typeface = Fonts.ui(context, 400)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        addView(texts, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp.dpi(14f) })
        if (chevron) addView(ChevronView(context), LinearLayout.LayoutParams(dp.dpi(22f), dp.dpi(22f)).apply { leftMargin = dp.dpi(6f) })
    }

    /** Adds [v] to [card] under a hairline that starts [indentDp] in (past the icon), like Spotlight's lists. */
    private fun addRow(card: LinearLayout, v: View, heightPx: Int, indentDp: Float) {
        if (card.childCount > 0) card.addView(View(context).apply { setBackgroundColor(SEPARATOR) },
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, maxOf(1, dp.dpi(0.6f))).apply { leftMargin = dp.dpi(indentDp) })
        card.addView(v, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, heightPx))
    }

    private fun rowRipple(): android.graphics.drawable.Drawable =
        android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null, ColorDrawable(0xFFFFFFFF.toInt()))

    // ---- the one Enter opens ----------------------------------------------------------------------------------------
    private fun updateEnterTarget() {
        val target: View? = if (field.text.isNullOrBlank()) null
            else (hitsRow.getChildAt(0) as? IconView)
                ?: firstEnterable(answerS.box) ?: firstEnterable(playS.box)
                ?: firstEnterable(contactsS.box) ?: firstEnterable(webS.box)
        if (target === enterTarget) return
        unmark(enterTarget)
        enterTarget = target
        target?.let { mark(it) }
    }

    private fun firstEnterable(box: ViewGroup): View? {
        if (box.visibility != View.VISIBLE) return null
        for (i in 0 until box.childCount) {
            val c = box.getChildAt(i)
            if (c.getTag(R_ENTERABLE) == true) return c
            if (c is ViewGroup) firstEnterable(c)?.let { return it }
        }
        return null
    }

    private fun mark(target: View) {
        if (target is IconView) {
            ValueAnimator.ofFloat(target.highlight, 1f).apply {
                duration = FADE_MS
                addUpdateListener { target.highlight = it.animatedValue as Float }
                start()
            }
            return
        }
        val fill = GradientDrawable().apply { setColor(0x2EFFFFFF); cornerRadius = dp.dp(14f) }
        val inset = android.graphics.drawable.InsetDrawable(fill, dp.dpi(6f), dp.dpi(3f), dp.dpi(6f), dp.dpi(3f))
        target.background = android.graphics.drawable.LayerDrawable(arrayOf(inset, rowRipple()))
        ObjectAnimator.ofInt(fill, "alpha", 0, 255).setDuration(FADE_MS).start()
    }

    private fun unmark(target: View?) {
        when (target) {
            null -> {}
            is IconView -> ValueAnimator.ofFloat(target.highlight, 0f).apply {
                duration = FADE_MS
                addUpdateListener { target.highlight = it.animatedValue as Float }
                start()
            }
            else -> target.background = rowRipple()
        }
    }


    // ---- touch -----------------------------------------------------------------------------------------------------
    private var downX = 0f
    private var downY = 0f
    private var inBar = false
    private var swipedHome = false

    /** A swipe that starts on the bar or the status bar area sends the page away; the column handles its own pulls. */
    private fun checkSwipe(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = ev.x; downY = ev.y; swipedHome = false; inBar = ev.y < barBottom + dp.dp(8f) }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> if (inBar && !swipedHome && isOpen && !isLifting && canSwipeHome()) {
                val dy = ev.y - downY
                val dx = ev.x - downX
                if (abs(dy) > dp.dp(SWIPE_DP) && abs(dy) > abs(dx) * 1.5f) {
                    swipedHome = true
                    if (dy > 0) onSwipeHome() else onSwipeUp()
                }
            }
        }
        return swipedHome
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = checkSwipe(ev) || super.onInterceptTouchEvent(ev)

    override fun onTouchEvent(ev: MotionEvent): Boolean = checkSwipe(ev) || super.onTouchEvent(ev)

    /** The column was pulled past an end and let go: far enough (or flicked) closes the page or goes on to the Apps screen. */
    private fun pullRelease(raw: Float, v: Float): Boolean {
        if (!isOpen || isLifting || !canSwipeHome()) return false
        val far = dp.dp(PULL_CLOSE_DP)
        return when {
            raw > 0f && (raw > far || v > FLICK_V) || raw == 0f && v > FLICK_V -> { onSwipeHome(); true }
            raw < 0f && (-raw > far || v < -FLICK_V) || raw == 0f && v < -FLICK_V -> { onSwipeUp(); true }
            else -> false
        }
    }

    // ---- the open / close animation -----------------------------------------------------------------------------------
    private fun smooth(x: Float) = x * x * (3f - 2f * x)

    /** Front-loaded 0..1, like the blur behind: most of the change happens early. */
    private fun focus(x: Float) = 1f - (1f - x.coerceIn(0f, 1f)).let { it * it }

    private fun stretchTotal() = stretch + (p - 1f).coerceAtLeast(0f) * OVERPULL_STRETCH

    /** The bar drops in from above, scaling up out of a light blur. */
    private fun applyBar() {
        val pp = p.coerceAtLeast(0f)
        val barIn = smooth(((pp - 0.02f) / 0.45f).coerceIn(0f, 1f))
        pill.alpha = barIn
        val sc = 0.94f + 0.06f * barIn
        pill.scaleX = sc; pill.scaleY = sc
        pill.translationY = -dp.dp(BAR_DROP_DP) * (1f - barIn) + pullShift + stretchTotal() * dp.dp(90f)
        val blur = if (liftBlurs) dp.dp(BAR_BLUR_DP) * (1f - focus(pp)) else 0f
        if (blur >= 0.5f) {
            pill.setRenderEffect(RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.DECAL)); pillBlurred = true
        } else if (pillBlurred) { pill.setRenderEffect(null); pillBlurred = false }
        pillNow.reset(); pill.transformMatrixToGlobal(pillNow)
        if (pillNow != pillAt) pill.invalidate()               // the glass is fixed to the window: redraw it where the bar is now
    }

    /** The cards follow the bar one after another, each fading in from slightly smaller and out of a blur. */
    private fun applyProgress() {
        applyBar()
        val pp = p.coerceAtLeast(0f)
        var i = 0
        for (s in sections) {
            if (s.box.visibility != View.VISIBLE) continue
            val t = smooth(((pp - CARD_START - CARD_STAGGER * i) / CARD_SPAN).coerceIn(0f, 1f))
            s.box.alpha = t
            val sc = 0.95f + 0.05f * t
            s.box.scaleX = sc; s.box.scaleY = sc
            s.box.translationY = -dp.dp(CARD_DROP_DP) * (1f - t)
            i++
        }
        val blur = if (liftBlurs) dp.dp(CARD_BLUR_DP) * (1f - focus(pp)) else 0f
        if (blur >= 0.5f) {
            content.setRenderEffect(RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.DECAL)); contentBlurred = true
        } else if (contentBlurred) { content.setRenderEffect(null); contentBlurred = false }
        scroller.extraStretch = stretchTotal()
    }

    /** The column lands with a small stretch that rebounds once. */
    private fun kickStretch(speed: Float) {
        stretchAnim?.cancel()
        val holder = FloatValueHolder(0f)
        stretchAnim = SpringAnimation(holder).apply {
            spring = SpringForce(0f).setStiffness(STRETCH_STIFFNESS).setDampingRatio(STRETCH_DAMPING)
            setStartVelocity((STRETCH_KICK + speed.coerceIn(0f, 3f) * 0.25f).coerceAtMost(STRETCH_KICK_MAX))
            setMinimumVisibleChange(0.001f)
            addUpdateListener { _, v, _ -> stretch = v; scroller.extraStretch = stretchTotal(); applyBar() }
            addEndListener { _, canceled, _, _ -> if (!canceled) { stretch = 0f; scroller.extraStretch = stretchTotal() } }
            start()
        }
    }

    private fun cancelStretch() {
        stretchAnim?.cancel()
        stretch = 0f
    }

    // ---- driven by the launcher's lift ----------------------------------------------------------------------------------
    /** Starts a lift that brings the page up (the finger or a spring then drives [setLift] 0 → 1). */
    fun beginLift(fromAbove: Boolean = false) {
        anim?.cancel()
        val snap = sources.snapshot
        scores = snap.scores
        suggested = snap.contacts
        picks = sources.picks()
        isOpen = true
        isLifting = true
        visibility = View.VISIBLE
        kbTarget = keyboardSpot.height(legacyKeyboardKey)?.toFloat() ?: (dp.heightPx * 0.38f)
        pickFrostInk()
        styleBar()
        updatePadding()
        opening = true
        field.setText("")
        filter("")
        opening = false
        scroller.scrollTo(0, 0)
        scroller.resetPull()
        cancelStretch()
        contentHeld = false
        heldV = 0f; heldAt = 0L
        keyboardComing = false
        imeTries = 0
        lift = 0f; p = 0f
        applyProgress()
        field.isCursorVisible = false
        field.requestFocus()
        main.post { requestImeControl() }
    }

    /** Starts a lift that takes the open page away ([setLift] 1 → 0). [away]: the cards rise out, as they came. */
    fun beginLiftClose(away: Boolean = false) {
        if (!isOpen) return
        anim?.cancel()
        shutDown()
        isLifting = true
        cancelStretch()
        contentHeld = false
        lift = p.coerceAtMost(1f)
        dissolveQuery()
    }

    fun setLift(v: Float) {
        if (!isLifting) return
        lift = v
        if (contentHeld) {
            val now = SystemClock.uptimeMillis()
            if (heldAt != 0L && now > heldAt) heldV = 0.5f * heldV + 0.5f * (v - heldP) * 1000f / (now - heldAt)
            heldAt = now; heldP = v
        }
        p = v.coerceAtLeast(0f)
        applyProgress()
        steerKeyboard(v)
    }

    /** The finger holds the lift (true) or let go (false). */
    fun holdContent(held: Boolean) {
        contentHeld = held
        if (held) { cancelStretch(); heldV = 0f; heldAt = 0L }
    }

    /** The finger let go and a spring now carries the lift to [target]: opening lands with a stretch. */
    fun setLiftTarget(target: Float) {
        contentHeld = false
        if (target >= 0.5f) kickStretch(heldV) else cancelStretch()
    }

    /** The lift is over: [open] keeps the page (and the keyboard), otherwise it is gone. */
    fun endLift(open: Boolean) {
        if (!isLifting) return
        dropLift()
        if (open) {
            p = 1f; lift = 1f
            applyProgress()
            if (imeControlWasHeld) imeControlWasHeld = false else askForKeyboard()
            field.isCursorVisible = true
            checkSettled()
        } else {
            p = 0f
            applyProgress()
            if (isOpen) shutDown()
            onClose()
        }
    }

    private var imeControlWasHeld = false

    private fun dropLift() {
        isLifting = false
        imeBlendAnim?.cancel()
        val c = imeControl
        if (c != null) { imeControlWasHeld = true; c.finish(isOpen) } else imeCancel?.cancel()
        imeControl = null; imeCancel = null
    }

    /** A page that closes without a finger: it eases away as the launcher goes Home (or on to the Apps screen). */
    fun close(away: Boolean = false) {
        if (!isOpen) return
        if (isLifting) dropLift()
        shutDown()
        dissolveQuery()
        anim?.cancel()
        anim = ValueAnimator.ofFloat(p, 0f).apply {
            duration = (MORPH_MS * p.coerceIn(0f, 1f)).toLong().coerceAtLeast(180L)
            interpolator = Easing.IME
            var cancelled = false
            addUpdateListener { p = it.animatedValue as Float; applyProgress() }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationCancel(animation: Animator) { cancelled = true }
                override fun onAnimationEnd(animation: Animator) { if (!cancelled) { p = 0f; applyProgress(); onClose() } }
            })
            start()
        }
    }

    /** Kept for the launcher's landing hook: the bar no longer bounces on its own. */
    @Suppress("UNUSED_PARAMETER")
    fun bounceBar(amount: Float) {}

    /** Stops what a closing page was still doing (network, pending lookups) and puts the keyboard away. */
    private fun shutDown() {
        isOpen = false
        main.removeCallbacks(keyboardRetry)
        main.removeCallbacks(settled)
        pendingSources?.let { main.removeCallbacks(it) }
        pendingFetch?.let { main.removeCallbacks(it) }
        pendingPlay?.let { main.removeCallbacks(it) }
        net.shutdownNow(); playNet.shutdownNow()
        imm.hideSoftInputFromWindow(field.windowToken, 0)
        field.isCursorVisible = false
    }

    private fun dissolveQuery() {
        field.setTextColor(frostText)
    }

    override fun onDetachedFromWindow() {
        stretchAnim?.cancel()
        anim?.cancel()
        glass?.views?.remove(pill)
        super.onDetachedFromWindow()
    }

    // ---- keyboard (steered by the lift) ---------------------------------------------------------------------------------
    private fun fetchSuggestions(q: String, query: String) {
        pendingFetch?.let { main.removeCallbacks(it) }
        if (q.isEmpty() || !com.oneuiclone.home.settings.Prefs(context).webSuggestions) return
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
        if (!com.oneuiclone.home.settings.Prefs(context).webSuggestions || playIcon() == null) return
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


    /** After the READ_CONTACTS prompt: search again with the answer, and bring the keyboard back. */
    fun onContactsPermission(granted: Boolean) {
        if (!isOpen) return
        if (!granted) searchPrefs.edit().putBoolean(KEY_CONTACTS_DECLINED, true).apply()
        val raw = field.text.toString().trim()
        render()                                       // the invitation goes either way
        // asked for from this search: its suggestions may come in now
        if (granted) sources.refresh(force = true) {
            suggested = sources.snapshot.contacts
            if (isOpen && field.text.isNullOrBlank()) { contactsList = suggested; render() }
        }
        if (raw.isNotEmpty()) querySources(raw)
        field.requestFocus()
        context.getSystemService(InputMethodManager::class.java)?.showSoftInput(field, 0)
    }

    private fun avatarColor(name: String) = AVATAR_COLORS[(name.hashCode() and 0x7FFFFFFF) % AVATAR_COLORS.size]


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
     * Takes hold of the keyboard so it follows the finger. The IME refuses until it serves the field (a frame or two
     * after focus), so a refusal is retried for a while; without it the keyboard comes up by itself at [endLift].
     */
    private fun requestImeControl() {
        if (!isLifting || !isOpen || imeControl != null || imeCancel != null) return
        val wic = windowInsetsController ?: return
        val cancel = CancellationSignal()
        imeCancel = cancel
        wic.controlWindowInsetsAnimation(WindowInsets.Type.ime(), -1L, LinearInterpolator(), cancel,
            object : WindowInsetsAnimationControlListener {
                override fun onReady(controller: WindowInsetsAnimationController, types: Int) {
                    if (!isLifting) { controller.finish(isOpen); return }
                    // no height to give it (not laid out yet, or a floating keyboard): let it come up by itself
                    if (controller.shownStateInsets.bottom <= 0) { controller.finish(true); return }
                    imeControl = controller
                    keyboardComing = true
                    kbTarget = controller.shownStateInsets.bottom.toFloat(); updatePadding()
                    imeBlendAnim?.cancel()
                    imeBlend = 0f
                    imeBlendAnim = ValueAnimator.ofFloat(0f, 1f).apply {
                        duration = if (lift < 0.1f) 0L else IME_BLEND_MS
                        interpolator = Easing.IME
                        addUpdateListener { imeBlend = it.animatedValue as Float; if (isLifting) steerKeyboard(lift) }
                        start()
                    }
                }

                override fun onFinished(controller: WindowInsetsAnimationController) {
                    imeControl = null; imeCancel = null
                }

                override fun onCancelled(controller: WindowInsetsAnimationController?) {
                    imeControl = null; imeCancel = null
                    if (isLifting && isOpen && ++imeTries < IME_CONTROL_TRIES) main.postDelayed({ requestImeControl() }, 50)
                }
            })
    }

    /** The held keyboard rises over 5–60% of the lift, never over the bar (which rests 12 dp above it). */
    private fun steerKeyboard(p: Float) {
        val c = imeControl ?: return
        val full = c.shownStateInsets.bottom.toFloat()
        val t = ((p - KEYBOARD_FROM) / (1f - KEYBOARD_FROM)).coerceIn(0f, 1f)
        val room = dp.heightPx.toFloat()                           // the bar rides the keyboard, so nothing caps it
        val inset = minOf(full * t * t * (3 - 2 * t) * imeBlend, room).coerceIn(0f, full)
        c.setInsetsAndAlpha(Insets.of(0, 0, 0, inset.roundToInt()), 1f, if (full > 0f) inset / full else 1f)
        ime = inset.roundToInt(); updatePadding()
    }



    /** Shaped like the drawer's icons at a smaller size, for the Suggestions rows. */
    private inner class SmallIcon(private val px: Int) : IconView(context, dp) {
        override val iconSize: Int get() = px
    }

    /** The ">" at the end of a row. */
    private class ChevronView(context: Context) : View(context) {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeCap = android.graphics.Paint.Cap.ROUND
            strokeJoin = android.graphics.Paint.Join.ROUND
            color = 0x80FFFFFF.toInt()
        }
        private val path = android.graphics.Path()
        override fun onDraw(canvas: android.graphics.Canvas) {
            paint.strokeWidth = width * 0.09f
            path.reset()
            path.moveTo(width * 0.38f, height * 0.26f)
            path.lineTo(width * 0.64f, height * 0.5f)
            path.lineTo(width * 0.38f, height * 0.74f)
            canvas.drawPath(path, paint)
        }
    }

    /** The round "clear" button inside the bar. */
    private class ClearView(context: Context) : View(context) {
        var color = 0xD9FFFFFF.toInt()
            set(v) { field = v; invalidate() }
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas: android.graphics.Canvas) {
            val c = width / 2f
            val r = width * 0.3f
            paint.style = android.graphics.Paint.Style.FILL
            paint.color = color; paint.alpha = 90
            canvas.drawCircle(c, c, r, paint)
            paint.style = android.graphics.Paint.Style.STROKE
            paint.strokeCap = android.graphics.Paint.Cap.ROUND
            paint.strokeWidth = width * 0.065f
            paint.color = color; paint.alpha = 255
            val k = r * 0.42f
            canvas.drawLine(c - k, c - k, c + k, c + k, paint)
            canvas.drawLine(c - k, c + k, c + k, c - k, paint)
        }
    }

    companion object {
        /** Home ⇄ Apps transition that goes with the page opening / closing uses this length. */
        const val MORPH_MS = 500L
        /** The Apps screen's grid comes in this long after a swipe up. */
        const val OPEN_MS = 425L
        const val OPEN_RISE_DP = 48f
        /** The Apps screen's dim (#A6000000 at 25 %) laid over the frost's glass. */
        const val FROST_DIM = 0.16f

        private const val KEY_CONTACTS_DECLINED = "contacts_declined"
        private const val MAX_APPS = SearchRecents.COUNT
        private const val MAX_WEB = 5
        private const val SUGGEST_COUNT = 4
        private const val MAX_SHORTCUTS = 3
        private const val PLAY_STORE = "com.android.vending"
        private const val INPUT_PLAIN = InputType.TYPE_CLASS_TEXT
        private const val INPUT_AUTOCORRECT = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        /** A keyboard this still (ms) under the search field is a settled one, whose height can be learned. */
        private const val SETTLE_MS = 350L
        private const val FADE_MS = 150L

        // layout (dp)
        private const val BAR_SIDE_DP = 16f
        /** The bar's top below the status bar: where the concept has it. */
        private const val BAR_TOP_DP = 20f
        private const val CARD_RADIUS_DP = 26f
        private const val ROW_DP = 54f
        private const val WEB_ROW_DP = 50f
        private const val ANSWER_DP = 62f
        private const val SUGGEST_ICON_DP = 38f
        private const val CONTACT_ICON_DP = 36f
        private const val WEB_ICON_DP = 22f
        private const val ANSWER_ICON_DP = 36f
        private const val SHORTCUT_ICON_DP = 26f
        private const val SHORTCUT_ROW_DP = 46f
        private const val SUGGEST_INDENT_DP = 68f
        private const val CONTACT_INDENT_DP = 66f
        private const val WEB_INDENT_DP = 52f
        private const val CARD_FILL = 0x29FFFFFF
        private const val CARD_STROKE = 0x14FFFFFF
        private const val SEPARATOR = 0x1FFFFFFF

        // open / close, the way Spotlight does it
        private const val BAR_DROP_DP = 26f
        private const val BAR_BLUR_DP = 6f
        private const val CARD_DROP_DP = 18f
        private const val CARD_BLUR_DP = 10f
        /** Each card starts this much later than the one above it, over [CARD_SPAN] of the lift. */
        private const val CARD_START = 0.10f
        private const val CARD_STAGGER = 0.06f
        private const val CARD_SPAN = 0.55f
        /** The column's landing stretch: a spring with one small rebound (peak ~3.6 % of the column's height). */
        private const val STRETCH_STIFFNESS = 300f
        private const val STRETCH_DAMPING = 0.55f
        private const val STRETCH_KICK = 0.9f
        private const val STRETCH_KICK_MAX = 1.6f
        /** Pulling the lift past 1 stretches the column by this much per unit. */
        private const val OVERPULL_STRETCH = 0.25f

        // gestures
        private const val SWIPE_DP = 36f
        private const val PULL_CLOSE_DP = 96f
        private const val FLICK_V = 1800f

        // keyboard
        private const val KEYBOARD_FROM = 0.5f
        private const val IME_CONTROL_TRIES = 12
        private const val IME_BLEND_MS = 180L
        private const val KEYBOARD_RETRY_MS = 1500L

        // the bar's ink
        private const val FROST_DARK_INK_ABOVE = 0.30f
        private const val FROST_HINT = 0xD9FFFFFF.toInt()
        private const val FROST_TEXT = 0xFFFFFFFF.toInt()
        private const val FROST_HINT_DARK = 0xFF48484D.toInt()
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
