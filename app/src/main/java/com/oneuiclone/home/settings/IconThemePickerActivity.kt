package com.oneuiclone.home.settings

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.oneuiclone.home.icons.IconPackInfo
import com.oneuiclone.home.icons.IconPackManager
import com.oneuiclone.home.motion.Easing
import com.oneuiclone.home.ui.Fonts
import com.oneuiclone.home.ui.PagedView
import java.util.concurrent.Executors

/**
 * Icons › Icon theme (the user's mockup A, mockups/icon-theme-picker.html):
 * - A pinned First-party / Third-party selector at the top under the live dock strip.
 * - First-party shows Launchii's built-in themes (Simple, Stylish, Playful) in a 2-column card grid.
 * - Third-party shows installed third-party Android icon packs, followed (when a third-party pack is
 *   selected) by an "Auto-complete icons" Yes/No dropdown with Launchii's visual theme cards underneath
 *   when set to Yes.
 */
class IconThemePickerActivity : OneUiPage() {

    private lateinit var preview: StylePreview
    private lateinit var dockStrip: PreviewCard
    private lateinit var pager: PagedView
    private lateinit var firstPartyScroll: ScrollView
    private lateinit var thirdPartyScroll: ScrollView
    private lateinit var firstPartyContainer: LinearLayout
    private lateinit var thirdPartyContainer: LinearLayout
    private lateinit var packsGridContainer: LinearLayout
    private lateinit var fallbackSection: LinearLayout
    private lateinit var fallbackThemesContainer: LinearLayout
    private lateinit var packModeRow: View
    private lateinit var maskUnthemedSwitch: android.widget.Switch
    private lateinit var fallbackModeRow: View
    private lateinit var tabIndicator: View
    private lateinit var tabFirst: TextView
    private lateinit var tabThird: TextView
    private val packDiscovery = Executors.newSingleThreadExecutor()
    private var built = false
    private var showingThirdParty = false
    private var tabProgress = 0f
    private var boldThird: Boolean? = null
    private val cards = HashMap<Int, View>()
    private val tiles = HashMap<Int, PreviewCard>()
    private val packCards = LinkedHashMap<String, View>()
    private val packTiles = LinkedHashMap<String, PreviewCard>()
    private val fallbackCards = HashMap<Int, View>()
    private val fallbackTiles = HashMap<Int, PreviewCard>()
    private var discoveredPacks: List<IconPackInfo>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preview = StylePreview(this)
        val hi = intent?.getStringExtra(EXTRA_HIGHLIGHT)
        showingThirdParty = when {
            hi == "Icon packs" || hi == "Auto-complete icons" || hi == "Mask unthemed icons" -> true
            hi != null && hi in IconThemeActivity.STYLES -> false
            hi != null -> true
            else -> prefs.iconPack.isNotEmpty()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        packDiscovery.shutdownNow()
        preview.destroy()
    }

    override fun build() {
        if (!built) { built = true; layout() }
        if (packDiscovery.isShutdown) return
        packDiscovery.execute {
            val packs = IconPackManager.discover(this)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                // Ensure an uninstalled active pack falls back cleanly to Default before updating selection/previews.
                IconThemeActivity.activePack(this, prefs)
                if (packs != discoveredPacks) {
                    discoveredPacks = packs
                    populatePacks(packs)
                }
                syncSelection()
                updateFallbackSection()
                preview.load {
                    refreshDock()
                    renderTiles(packs)
                }
            }
        }
    }

    private fun stripWidth() = resources.displayMetrics.widthPixels - dp(12f) * 2 - dp(14f) * 2
    private fun cardWidth() = (resources.displayMetrics.widthPixels - dp(12f) * 2 - dp(GAP)) / 2
    private fun tileWidth() = cardWidth() - dp(PAD) * 2
    private fun tileHeight() = (tileWidth() * 0.8f).toInt()

    private fun refreshDock() = preview.render(StylePreview.Look.of(prefs), stripWidth() / 3, stripWidth()) { _, dock -> dockStrip.bitmap = dock }

    private fun renderTiles(packs: List<IconPackInfo> = discoveredPacks.orEmpty()) {
        val base = StylePreview.Look.of(prefs)
        val builtInCount = IconThemeActivity.STYLES.size
        val builtInLooks = IconThemeActivity.STYLES.indices.map { IconThemeActivity.look(it, base, prefs) }
        val fb = IconThemeActivity.packFallback(prefs)
        val packLooks = packs.map { IconThemeActivity.packLook(it.packageName, base, fb) }
        // Render the visible tab's tiles first so cards appear immediately without waiting for the hidden tab.
        if (showingThirdParty && packLooks.isNotEmpty()) {
            preview.themeTiles(packLooks + builtInLooks, tileWidth(), tileHeight()) { i, b ->
                if (i < packLooks.size) {
                    packs.getOrNull(i)?.let { pack -> packTiles[pack.packageName]?.bitmap = b }
                } else {
                    val styleIdx = i - packLooks.size
                    tiles[styleIdx]?.bitmap = b
                    fallbackTiles[styleIdx]?.bitmap = b
                }
            }
        } else {
            preview.themeTiles(builtInLooks + packLooks, tileWidth(), tileHeight()) { i, b ->
                if (i < builtInCount) {
                    tiles[i]?.bitmap = b
                    fallbackTiles[i]?.bitmap = b
                } else {
                    packs.getOrNull(i - builtInCount)?.let { pack -> packTiles[pack.packageName]?.bitmap = b }
                }
            }
        }
    }

    private fun syncSelection() {
        val activePack = prefs.iconPack
        if (activePack.isNotEmpty() && activePack in packCards) {
            selectPack(activePack)
        } else {
            select(IconThemeActivity.style(prefs))
        }
        val fbStyle = prefs.iconPackFallbackStyle.coerceIn(1, IconThemeActivity.STYLES.lastIndex)
        selectFallback(fbStyle)
    }

    private fun setCardSelected(v: View, selected: Boolean) {
        (v.background as GradientDrawable).setStroke(dp(2f), if (selected) primary else Color.TRANSPARENT)
        v.findViewWithTag<View>("check").visibility = if (selected) View.VISIBLE else View.GONE
        v.isSelected = selected
    }

    private fun select(s: Int) {
        for ((i, v) in cards) setCardSelected(v, i == s)
        for ((_, v) in packCards) setCardSelected(v, false)
    }

    private fun selectPack(packageName: String) {
        for ((_, v) in cards) setCardSelected(v, false)
        for ((pkg, v) in packCards) setCardSelected(v, pkg == packageName)
    }

    private fun selectFallback(s: Int) {
        for ((i, v) in fallbackCards) setCardSelected(v, i == s)
    }

    private fun setTab(thirdParty: Boolean, animate: Boolean = true) {
        showingThirdParty = thirdParty
        tabFirst.isSelected = !thirdParty
        tabThird.isSelected = thirdParty
        updateFallbackSection()
        val target = if (thirdParty) 1 else 0
        if (animate) {
            pager.snapToPage(target, TAB_SNAP_MS)
        } else {
            pager.setCurrentPageImmediately(target)
            applyTabProgress(target.toFloat())
        }
    }

    private fun applyTabProgress(progress: Float) {
        val p = progress.coerceIn(0f, 1f)
        tabProgress = p
        tabIndicator.translationX = Easing.lerp(tabFirst.left.toFloat(), tabThird.left.toFloat(), p)
        tabFirst.setTextColor(ColorUtils.blendARGB(onPrimary, text, p))
        tabThird.setTextColor(ColorUtils.blendARGB(text, onPrimary, p))
        val thirdActive = p >= 0.5f
        if (boldThird != thirdActive) {
            boldThird = thirdActive
            tabFirst.typeface = Fonts.ui(this, if (thirdActive) 400 else 600)
            tabThird.typeface = Fonts.ui(this, if (thirdActive) 600 else 400)
        }
    }

    private fun updateFallbackSection() {
        val activePack = prefs.iconPack
        val hasSelectedPack = activePack.isNotEmpty() && activePack in packCards
        fallbackSection.visibility = if (hasSelectedPack) View.VISIBLE else View.GONE
        if (!hasSelectedPack) return
        setDropdownSelection(packModeRow, IconThemeActivity.modeIndex(prefs.iconMode))
        if (maskUnthemedSwitch.isChecked != prefs.iconPackMaskUnthemed) {
            maskUnthemedSwitch.isChecked = prefs.iconPackMaskUnthemed
        }
        val enabled = prefs.iconPackFallbackEnabled
        setDropdownSelection(fallbackModeRow, if (enabled) 1 else 0)
        fallbackThemesContainer.visibility = if (enabled) View.VISIBLE else View.GONE
        if (enabled) {
            val styleId = prefs.iconPackFallbackStyle.coerceIn(1, IconThemeActivity.STYLES.lastIndex)
            selectFallback(styleId)
        }
    }

    private fun layout() {
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg) }

        // Fixed header: app bar, live dock preview, and First-party / Third-party segmented selector
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12f), 0, dp(12f), 0) }
        appBar("Icon theme")
        card {
            dockStrip = PreviewCard(this@IconThemePickerActivity, dp(20f).toFloat(), bg).apply { contentDescription = "Your dock with this theme" }
            current?.addView(FrameLayout(this@IconThemePickerActivity).apply {
                setPadding(dp(14f), dp(4f), dp(14f), dp(4f))
                addView(dockStrip, FrameLayout.LayoutParams(stripWidth(), preview.dockHeight(stripWidth())))
            })
        }
        tabIndicator = View(this).apply {
            background = GradientDrawable().apply { cornerRadius = 100f * d; setColor(primary) }
        }
        fun tabRipple() = RippleDrawable(
            ColorStateList.valueOf(if (night) 0x26FFFFFF else 0x14000000),
            null,
            GradientDrawable().apply { cornerRadius = 100f * d; setColor(Color.WHITE) },
        )
        tabFirst = TextView(this).apply {
            text = "First-party"; gravity = Gravity.CENTER; isSingleLine = true
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            background = tabRipple()
            setOnClickListener { if (showingThirdParty) setTab(false) }
        }
        tabThird = TextView(this).apply {
            text = "Third-party"; gravity = Gravity.CENTER; isSingleLine = true
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            background = tabRipple()
            setOnClickListener { if (!showingThirdParty) setTab(true) }
        }
        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(tabFirst, LinearLayout.LayoutParams(0, dp(38f), 1f))
            addView(tabThird, LinearLayout.LayoutParams(0, dp(38f), 1f))
        }
        val selector = object : FrameLayout(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
                val innerW = (measuredWidth - paddingLeft - paddingRight).coerceAtLeast(0)
                val pillW = tabFirst.measuredWidth.takeIf { it > 0 } ?: (innerW / 2)
                tabIndicator.measure(
                    MeasureSpec.makeMeasureSpec(pillW, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(dp(38f), MeasureSpec.EXACTLY),
                )
            }
            override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
                super.onLayout(changed, left, top, right, bottom)
                applyTabProgress(tabProgress)
            }
        }.apply {
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
            background = GradientDrawable().apply { cornerRadius = 100f * d; setColor(if (night) 0xFF2A2A2C.toInt() else 0xFFEDEDF0.toInt()) }
            addView(tabIndicator, FrameLayout.LayoutParams(0, dp(38f), Gravity.TOP or Gravity.LEFT))
            addView(tabRow, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38f)))
        }
        list.addView(selector, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(2f); bottomMargin = dp(12f)
        })
        page.addView(list)

        // Paged scrollable content holding First-party built-in themes and Third-party icon packs + auto-complete
        firstPartyContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), 0, dp(12f), dp(24f))
        }
        for ((group, styles) in IconThemeActivity.GROUPS) {
            firstPartyContainer.addView(groupTitleView(group))
            for (pair in styles.chunked(2)) {
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                pair.forEachIndexed { k, s ->
                    row.addView(themeCard(s).also { register(IconThemeActivity.STYLES[s], it) }, LinearLayout.LayoutParams(cardWidth(), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                        if (k == 1) marginStart = dp(GAP)
                    })
                }
                firstPartyContainer.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(GAP)
                })
            }
            firstPartyContainer.addView(View(this), LinearLayout.LayoutParams(1, dp(10f)))
        }

        thirdPartyContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), 0, dp(12f), dp(24f))
        }
        packsGridContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        register("Icon packs", packsGridContainer)
        thirdPartyContainer.addView(packsGridContainer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Auto-complete unthemed icons section (shown underneath third-party packs when a pack is selected)
        fallbackSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        fallbackSection.addView(View(this), LinearLayout.LayoutParams(1, dp(8f)))
        list = fallbackSection
        card {
            packModeRow = dropdown(
                title = "Light or dark",
                options = IconThemeActivity.MODES.map { it.second },
                selected = IconThemeActivity.modeIndex(prefs.iconMode),
                summaries = IconThemeActivity.MODE_SUMMARIES,
            ) { m ->
                prefs.iconMode = IconThemeActivity.MODES[m].first
                refreshDock()
                renderTiles()
            }
            val maskRow = toggle(
                "Mask unthemed icons",
                "Apply this icon pack's background and mask to apps it doesn't theme.",
                prefs.iconPackMaskUnthemed,
            ) { on ->
                if (prefs.iconPackMaskUnthemed == on) return@toggle
                prefs.iconPackMaskUnthemed = on
                refreshDock()
                renderTiles()
            }
            maskUnthemedSwitch = maskRow.getChildAt(1) as android.widget.Switch
            fallbackModeRow = dropdown(
                title = "Auto-complete icons",
                options = listOf("No", "Yes"),
                selected = if (prefs.iconPackFallbackEnabled) 1 else 0,
                summaries = listOf(
                    "Leave unsupported icons as the pack draws them",
                    "Style unsupported icons with a Launchii theme below",
                ),
            ) { idx ->
                val enable = idx == 1
                prefs.iconPackFallbackEnabled = enable
                if (enable && prefs.iconPackFallbackStyle !in 1..IconThemeActivity.STYLES.lastIndex) {
                    prefs.iconPackFallbackStyle = 1
                }
                updateFallbackSection()
                refreshDock()
                renderTiles()
            }
        }

        // Launchii's full visual theme grid directly underneath when "Yes" is selected
        fallbackThemesContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        for ((group, styles) in IconThemeActivity.GROUPS) {
            val nonDefault = styles.filter { it > 0 }
            if (nonDefault.isEmpty()) continue
            fallbackThemesContainer.addView(groupTitleView(group))
            for (pair in nonDefault.chunked(2)) {
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                pair.forEachIndexed { k, s ->
                    row.addView(fallbackThemeCard(s), LinearLayout.LayoutParams(cardWidth(), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                        if (k == 1) marginStart = dp(GAP)
                    })
                }
                fallbackThemesContainer.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(GAP)
                })
            }
            fallbackThemesContainer.addView(View(this), LinearLayout.LayoutParams(1, dp(10f)))
        }
        fallbackSection.addView(fallbackThemesContainer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        thirdPartyContainer.addView(fallbackSection, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        firstPartyScroll = ScrollView(this).apply { addView(firstPartyContainer); isVerticalScrollBarEnabled = false; clipToPadding = false }
        thirdPartyScroll = ScrollView(this).apply { addView(thirdPartyContainer); isVerticalScrollBarEnabled = false; clipToPadding = false }
        pager = PagedView(this, Easing.BASIC).apply {
            clipChildren = true
            clipToPadding = true
            pageSnapDuration = TAB_SNAP_MS
            maxSnapDuration = TAB_MAX_SNAP_MS
            addView(firstPartyScroll)
            addView(thirdPartyScroll)
            listener = object : PagedView.Listener {
                override fun onScrollProgress(position: Float) = applyTabProgress(position)
                override fun onPageChanged(page: Int) {
                    val third = page == 1
                    if (showingThirdParty != third) {
                        showingThirdParty = third
                        tabFirst.isSelected = !third
                        tabThird.isSelected = third
                        updateFallbackSection()
                    }
                }
            }
        }
        list = firstPartyContainer
        page.addView(pager, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        syncSelection()
        setTab(showingThirdParty, animate = false)

        page.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(bars.left, bars.top, bars.right, 0)
            firstPartyScroll.setPadding(0, 0, 0, bars.bottom)
            thirdPartyScroll.setPadding(0, 0, 0, bars.bottom)
            insets
        }
        setContentView(page)
    }

    private fun groupTitleView(title: String): TextView = TextView(this).apply {
        text = title; setTextColor(primary); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = Fonts.ui(this@IconThemePickerActivity, 600)
        setPadding(dp(12f), dp(4f), dp(12f), dp(10f))
    }

    private fun populatePacks(packs: List<IconPackInfo>) {
        packsGridContainer.removeAllViews()
        packCards.clear()
        packTiles.clear()

        if (packs.isEmpty()) {
            packsGridContainer.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(18f), dp(20f), dp(18f), dp(20f))
                background = GradientDrawable().apply { cornerRadius = 22f * d; setColor(cardColor) }
                addView(TextView(this@IconThemePickerActivity).apply {
                    text = "No third-party icon packs installed"
                    setTextColor(this@IconThemePickerActivity.text)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    typeface = Fonts.ui(this@IconThemePickerActivity, 600)
                })
                addView(TextView(this@IconThemePickerActivity).apply {
                    text = "Download an Android icon pack from Google Play and it will show up here automatically."
                    setTextColor(sub)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    typeface = Fonts.ui(this@IconThemePickerActivity, 400)
                    setPadding(0, dp(6f), 0, 0)
                })
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(4f)
            })
            return
        }

        packsGridContainer.addView(groupTitleView(if (packs.size == 1) "1 installed icon pack" else "${packs.size} installed icon packs"))
        for (pair in packs.chunked(2)) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEachIndexed { k, pack ->
                row.addView(packCard(pack).also { register(pack.label, it) }, LinearLayout.LayoutParams(cardWidth(), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                    if (k == 1) marginStart = dp(GAP)
                })
            }
            packsGridContainer.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(GAP)
            })
        }
    }

    /** Shared card chrome for built-in themes, installed third-party packs, and fallback theme cards. */
    private fun buildCard(
        title: String,
        summary: String,
        singleLineTitle: Boolean,
        onTile: (PreviewCard) -> Unit,
        onClick: () -> Unit,
    ): View {
        val tile = PreviewCard(this, dp(16f).toFloat(), if (night) 0xFF242426.toInt() else 0xFFEDEDF0.toInt())
        onTile(tile)
        val check = TextView(this).apply {
            tag = "check"
            text = "✓"; gravity = Gravity.CENTER
            setTextColor(onPrimary); setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Fonts.ui(this@IconThemePickerActivity, 700)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(primary) }
            visibility = View.GONE
        }
        val top = FrameLayout(this).apply {
            addView(tile, FrameLayout.LayoutParams(tileWidth(), tileHeight()))
            addView(check, FrameLayout.LayoutParams(dp(22f), dp(22f), Gravity.TOP or Gravity.END).apply { topMargin = dp(8f); marginEnd = dp(8f) })
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(PAD), dp(PAD), dp(PAD), dp(12f))
            background = GradientDrawable().apply { cornerRadius = 22f * d; setColor(cardColor) }
            foreground = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(if (night) 0x33FFFFFF else 0x1A000000), null,
                GradientDrawable().apply { cornerRadius = 22f * d; setColor(Color.WHITE) })
            contentDescription = title
            addView(top)
            addView(TextView(this@IconThemePickerActivity).apply {
                text = title; setTextColor(this@IconThemePickerActivity.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f); typeface = Fonts.ui(this@IconThemePickerActivity, 600)
                setPadding(dp(4f), dp(8f), dp(4f), 0)
                if (singleLineTitle) {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
            })
            addView(TextView(this@IconThemePickerActivity).apply {
                text = summary; setTextColor(sub)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); typeface = Fonts.ui(this@IconThemePickerActivity, 400)
                setPadding(dp(4f), dp(2f), dp(4f), 0)
            })
            setOnClickListener {
                if (isSelected) return@setOnClickListener
                onClick()
            }
        }
    }

    /** First-party theme card for style [s]. */
    private fun themeCard(s: Int): View = buildCard(
        title = IconThemeActivity.STYLES[s],
        summary = IconThemeActivity.SUMMARIES[s],
        singleLineTitle = false,
        onTile = { tiles[s] = it },
        onClick = {
            IconThemeActivity.apply(s, prefs)
            select(s)
            updateFallbackSection()
            refreshDock()
        },
    ).also { cards[s] = it }

    /** Installed third-party icon pack card matching the built-in theme cards. */
    private fun packCard(pack: IconPackInfo): View = buildCard(
        title = pack.label,
        summary = "Third-party icon pack",
        singleLineTitle = true,
        onTile = { packTiles[pack.packageName] = it },
        onClick = {
            val prevMode = prefs.iconMode
            val prevMask = prefs.iconPackMaskUnthemed
            val prevFb = IconThemeActivity.packFallback(prefs)
            IconThemeActivity.applyPack(pack.packageName, prefs)
            selectPack(pack.packageName)
            updateFallbackSection()
            refreshDock()
            if (prefs.iconMode != prevMode || prefs.iconPackMaskUnthemed != prevMask || IconThemeActivity.packFallback(prefs) != prevFb) renderTiles()
        },
    ).also { packCards[pack.packageName] = it }

    /** Launchii theme card shown underneath the Auto-complete icons Yes/No dropdown to complete unsupported icons. */
    private fun fallbackThemeCard(s: Int): View = buildCard(
        title = IconThemeActivity.STYLES[s],
        summary = IconThemeActivity.SUMMARIES[s],
        singleLineTitle = false,
        onTile = { fallbackTiles[s] = it },
        onClick = {
            prefs.iconPackFallbackStyle = s
            prefs.iconPackFallbackEnabled = true
            selectFallback(s)
            refreshDock()
            renderTiles()
        },
    ).also { fallbackCards[s] = it }

    private companion object {
        /** Space between cards, and inside a card around its tile (dp). */
        const val GAP = 10f
        const val PAD = 8f
        const val TAB_SNAP_MS = 320
        const val TAB_MAX_SNAP_MS = 380
    }
}
