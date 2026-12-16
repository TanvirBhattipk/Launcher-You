package com.oneuiclone.home.settings

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView

/**
 * Icons (Home screen edit mode, Settings): the Dark icons switch, the icon shape, then icon size, label size and which
 * screens show app labels. The dock strip stays fixed at the top and follows every change.
 */
class IconThemeActivity : OneUiPage() {

    private lateinit var preview: StylePreview
    private lateinit var dockStrip: PreviewCard
    private var built = false
    /** Slider positions while dragged, previewed before they're saved. */
    private var liveScale: Int? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preview = StylePreview(this)
    }

    override fun onDestroy() {
        super.onDestroy()
        preview.destroy()
    }

    override fun build() {
        // the icon shape changed while this page was away: show the new one in the shape row too
        if (built && prefs.iconShape != shapeShown) { recreate(); return }
        if (!built) { built = true; shapeShown = prefs.iconShape; layout() } else shapeLinkShown()
        preview.load { refreshAll() }
    }

    /** The icon shape the page was laid out with. */
    private var shapeShown = ""

    private fun stripWidth() = resources.displayMetrics.widthPixels - dp(12f) * 2 - dp(14f) * 2

    private fun refreshAll() = refreshDock()

    /** Shows the folder and widget shapes (set in Folders & widgets) in the Icon shape card's link. */
    private var shapeLinkShown: () -> Unit = {}

    private fun refreshDock() = preview.render(StylePreview.Look.of(prefs, iconScale = liveScale ?: prefs.iconScale),
        stripWidth() / 3, stripWidth()) { _, dock -> dockStrip.bitmap = dock }

    /**
     * Icon shape: every shape as a tile, always open (tap one to use it); under them, for any shape but the squircle,
     * a link to Folders & widgets saying how folders and widgets are shaped (Keep folders and widgets squircle and
     * Folder icons moved there in 0.263).
     */
    private fun shapeCard() {
        var chosen = prefs.iconShape
        val head = groupHeader("Icon shape", com.oneuiclone.home.icons.IconShape.name(chosen))
        val shapeName = head.getChildAt(1) as android.widget.TextView
        card {
            val c = current ?: return@card
            c.setPadding(0, dp(10f), 0, dp(6f))
            register("Icon shape", c)
            val tiles = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(12f), dp(2f), dp(12f), dp(10f))
            }
            lateinit var link: LinearLayout
            fun folderShapes(): String {
                val names = mapOf(com.oneuiclone.home.ui.FolderIconView.INSIDE to "Inside", com.oneuiclone.home.ui.FolderIconView.OUTSIDE to "Outside",
                    com.oneuiclone.home.ui.FolderIconView.PIXEL to "Pixel")
                return "Keep folders and widgets squircle: ${if (prefs.keepSquircle) "on" else "off"}" +
                    if (prefs.iconShape == com.oneuiclone.home.icons.IconShape.CIRCLE && !prefs.keepSquircle) " · Folder icons: ${names[prefs.folderIcons] ?: "Inside"}" else ""
            }
            fun showRows() {
                link.visibility = if (chosen != com.oneuiclone.home.icons.IconShape.SQUIRCLE) View.VISIBLE else View.GONE
                ((link.getChildAt(0) as LinearLayout).getChildAt(1) as android.widget.TextView).text = folderShapes()
            }
            val inactive = if (night) 0xFF4A4A4C.toInt() else 0xFFC4C4C8.toInt()
            fun mark(tile: View, on: Boolean) {
                val box = tile.findViewWithTag<View>("box")
                box.background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = 16f * d
                    setColor(if (on) primarySoft else android.graphics.Color.TRANSPARENT)
                    setStroke(dp(2f), if (on) primary else android.graphics.Color.TRANSPARENT)
                }
                tile.findViewWithTag<ShapeGlyph>("glyph").color = if (on) primary else inactive
                tile.findViewWithTag<android.widget.TextView>("name").setTextColor(if (on) text else sub)
                tile.isSelected = on
            }
            for (id in com.oneuiclone.home.icons.IconShape.ALL) {
                val tile = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = android.view.Gravity.CENTER_HORIZONTAL
                    contentDescription = com.oneuiclone.home.icons.IconShape.name(id)
                    addView(FrameLayout(this@IconThemeActivity).apply {
                        tag = "box"
                        addView(ShapeGlyph(this@IconThemeActivity, inactive).apply { tag = "glyph"; shape = id },
                            FrameLayout.LayoutParams(dp(34f), dp(34f), android.view.Gravity.CENTER))
                    }, LinearLayout.LayoutParams(dp(56f), dp(56f)))
                    addView(android.widget.TextView(this@IconThemeActivity).apply {
                        tag = "name"
                        text = com.oneuiclone.home.icons.IconShape.name(id)
                        // it spans the column (a vertical LinearLayout's default), so the text is centred in it
                        gravity = android.view.Gravity.CENTER_HORIZONTAL
                        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
                        typeface = com.oneuiclone.home.ui.Fonts.ui(this@IconThemeActivity, 500)
                        setPadding(0, dp(6f), 0, 0)
                    })
                    setOnClickListener {
                        if (id == chosen) return@setOnClickListener
                        chosen = id
                        prefs.iconShape = id
                        shapeShown = id
                        shapeName.text = com.oneuiclone.home.icons.IconShape.name(id)
                        for (i in 0 until tiles.childCount) tiles.getChildAt(i).let { t -> mark(t, t.contentDescription == contentDescription) }
                        showRows()
                        refreshAll()
                    }
                }
                mark(tile, id == chosen)
                tiles.addView(tile, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            c.addView(tiles)
            link = linkRow("Folder and widget shapes", folderShapes()) {
                startActivity(SettingsSectionActivity.intent(this, SettingsSectionActivity.FOLDERS)
                    .putExtra(EXTRA_HIGHLIGHT, "Keep folders and widgets squircle"))
            }
            showRows()
            shapeLinkShown = { showRows() }
            c.layoutTransition = android.animation.LayoutTransition().apply { enableTransitionType(android.animation.LayoutTransition.CHANGING) }
        }
    }

    /** An icon shape (IconShape) filled in [color], as big as the view. */
    private class ShapeGlyph(context: android.content.Context, color: Int) : View(context) {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        private val path = android.graphics.Path()
        var shape = com.oneuiclone.home.icons.IconShape.SQUIRCLE
            set(v) { field = v; invalidate() }
        var color: Int
            get() = paint.color
            set(v) { paint.color = v; invalidate() }

        override fun onDraw(canvas: android.graphics.Canvas) {
            val s = minOf(width, height).toFloat()
            com.oneuiclone.home.icons.IconShape.path(path, width / 2f, height / 2f, s, shape)
            canvas.drawPath(path, paint)
        }
    }

    /** App labels: a button each for Home and the Apps screen, lit while that screen shows them. */
    private fun labelButtons() {
        val c = current ?: return
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18f), dp(10f), dp(18f), dp(16f)) }
        column.addView(android.widget.TextView(this).apply {
            text = "App labels"; setTextColor(this@IconThemeActivity.text)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = com.oneuiclone.home.ui.Fonts.ui(this@IconThemeActivity, 400)
        })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun button(name: String, on: Boolean, set: (Boolean) -> Unit) = android.widget.TextView(this).apply {
            text = name
            gravity = android.view.Gravity.CENTER
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = com.oneuiclone.home.ui.Fonts.ui(this@IconThemeActivity, 600)
            fun show(v: Boolean) {
                isSelected = v
                stateDescription = if (v) "On" else "Off"
                setTextColor(if (v) onPrimary else this@IconThemeActivity.text)
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = 100f * d
                    setColor(if (v) primary else android.graphics.Color.TRANSPARENT)
                    setStroke(dp(1f), if (v) primary else sub)
                }
            }
            show(on)
            setOnClickListener { val v = !isSelected; show(v); set(v) }
        }
        row.addView(button("Homescreen", prefs.homeLabels) { prefs.homeLabels = it; refreshAll() },
            LinearLayout.LayoutParams(0, dp(44f), 1f).apply { marginEnd = dp(6f) })
        row.addView(button("AppsScreen", prefs.appsLabels) { prefs.appsLabels = it },
            LinearLayout.LayoutParams(0, dp(44f), 1f).apply { marginStart = dp(6f) })
        column.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10f) })
        register("App labels", column)
        c.addView(column)
    }

    private fun layout() {
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg) }

        // fixed: the app bar and the dock
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12f), 0, dp(12f), 0) }
        appBar("Icons")
        card {
            dockStrip = PreviewCard(this@IconThemeActivity, dp(20f).toFloat(), bg).apply { contentDescription = "Your dock with these icons" }
            current?.addView(FrameLayout(this@IconThemeActivity).apply {
                setPadding(dp(14f), dp(4f), dp(14f), dp(4f))
                addView(dockStrip, FrameLayout.LayoutParams(stripWidth(), preview.dockHeight(stripWidth())))
            })
        }
        page.addView(list)

        // the controls, scrolling only if larger text makes them taller than the screen
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(12f), 0, dp(12f), dp(24f))
            // the cards below slide along as the shape tiles open and close
            layoutTransition = android.animation.LayoutTransition().apply { enableTransitionType(android.animation.LayoutTransition.CHANGING) }
        }
        groupHeader("Icon theme")
        card {
            toggle("Dark icons", "Every app on a dark plate, on Home, the Apps screen and search.", prefs.darkIcons) {
                prefs.darkIcons = it; refreshAll()
            }
        }
        shapeCard()
        groupHeader("Size and labels")
        card {
            slider("Icon size", prefs.iconScale, 85, 115, onLive = { liveScale = it; refreshDock() }) {
                prefs.iconScale = it; liveScale = null; refreshAll()
            }
            slider("Label size", prefs.labelScale, 80, 130) { prefs.labelScale = it }
            labelButtons()
        }
        // Icon check (temporary, 0.168) is in Settings › Backup & advanced since 0.263
        val scroll = ScrollView(this).apply { addView(list); isVerticalScrollBarEnabled = false; clipToPadding = false }
        page.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        page.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(bars.left, bars.top, bars.right, 0)
            scroll.setPadding(0, 0, 0, bars.bottom)
            insets
        }
        setContentView(page)
    }
}
