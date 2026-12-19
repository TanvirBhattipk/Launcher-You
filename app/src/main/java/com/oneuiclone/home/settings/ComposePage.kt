package com.oneuiclone.home.settings

import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oneuiclone.home.ui.Fonts
import kotlin.math.roundToInt

/** A round glyph plate before a row's texts: [tint] on its soft shade, or white on [tint] when [solid]. */
class RowIcon(val glyph: String, val tint: Int? = null, val solid: Boolean = false)

/**
 * The One UI settings page in Jetpack Compose. Pages describe themselves the way [OneUiPage] pages did: [groupHeader],
 * [card] with [row], [toggle], [linkRow], [pictureTiles] and the rest are called from [build], which runs on create and
 * on each resume (and when a page calls it again after a change). Each call adds a composable; [reset] starts a page
 * over. The page's colours, fonts, 26dp cards and row metrics are [OneUiPage]'s.
 */
abstract class ComposePage : ComponentActivity() {

    companion object {
        /** A row's title: the page scrolls to that row and flashes it once (Settings search). */
        const val EXTRA_HIGHLIGHT = OneUiPage.EXTRA_HIGHLIGHT
    }

    protected lateinit var prefs: Prefs
    protected val night get() = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    protected val bg get() = if (night) 0xFF000000.toInt() else 0xFFF6F6F6.toInt()
    protected val cardColor get() = if (night) 0xFF171717.toInt() else 0xFFFCFCFC.toInt()
    protected val text get() = if (night) 0xFFFAFAFA.toInt() else 0xFF000000.toInt()
    protected val sub get() = if (night) 0xFF9A9A9A.toInt() else 0xFF737373.toInt()
    /** The accent: the colour palette's, light in dark mode and deep in light mode. */
    protected val primary: Int get() = getColor(if (night) android.R.color.system_accent1_200 else android.R.color.system_accent1_600)
    /** Text and glyphs on an accent fill. */
    protected val onPrimary: Int get() = if (night) getColor(android.R.color.system_accent1_800) else 0xFFFFFFFF.toInt()
    /** A tonal accent fill (selected tiles, ghost pills, round glyph plates). */
    protected val primarySoft: Int get() = (primary and 0x00FFFFFF) or (if (night) 0x33000000 else 0x24000000)
    protected val d get() = resources.displayMetrics.density
    protected fun dp(v: Float) = (v * d).toInt()

    // ---- the page: composables added by build(), shown in order; [generation] makes every control read afresh
    private val items = mutableStateListOf<@Composable () -> Unit>()
    private var generation by mutableIntStateOf(0)
    private var cardRows: MutableList<@Composable () -> Unit>? = null
    private var pendingHighlight by mutableStateOf<String?>(null)
    private var flashing by mutableStateOf<String?>(null)
    private val requesters = HashMap<String, BringIntoViewRequester>()
    private val fonts = HashMap<Int, FontFamily>()

    protected abstract fun build()

    /** Shown above the page's rows, outside what [build] rebuilds (the hub's title and search field). */
    protected open val pageHeader: (@Composable () -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = if (night) darkColorScheme() else lightColorScheme()) { Page() }
        }
    }

    override fun onResume() {
        super.onResume()
        build()
        intent?.getStringExtra(EXTRA_HIGHLIGHT)?.let { t ->
            intent.removeExtra(EXTRA_HIGHLIGHT)
            pendingHighlight = t
        }
    }

    /** Starts the page over; [build] calls this first. */
    protected fun reset() {
        items.clear()
        cardRows = null
        generation++
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun Page() {
        val scroll = rememberScrollState()
        Box(Modifier.fillMaxSize().background(Color(bg)).safeDrawingPadding()) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                pageHeader?.invoke()
                key(generation) {
                    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 24.dp)) {
                        for (item in items) item()
                    }
                }
            }
        }
        val target = pendingHighlight
        LaunchedEffect(target) {
            if (target == null) return@LaunchedEffect
            kotlinx.coroutines.delay(350)
            requesters[target]?.bringIntoView()
            flashing = target
            kotlinx.coroutines.delay(1500)
            flashing = null
            pendingHighlight = null
        }
    }

    // ---------------------------------------------------------------- building blocks

    protected fun font(weight: Int): FontFamily = fonts.getOrPut(weight) { FontFamily(Fonts.ui(this, weight)) }

    protected fun style(sizeSp: Float, weight: Int, color: Int, lineHeightSp: Float? = null) = TextStyle(
        color = Color(color), fontSize = sizeSp.sp, fontFamily = font(weight),
        fontWeight = FontWeight.Normal, lineHeight = lineHeightSp?.sp ?: androidx.compose.ui.unit.TextUnit.Unspecified,
    )

    /** Adds [c] to the card being built, else to the page. */
    protected fun add(c: @Composable () -> Unit) {
        val rows = cardRows
        if (rows != null) rows += c else items += c
    }

    protected fun spacer(heightDp: Float) = add { Spacer(Modifier.height(heightDp.dp)) }

    /** Lets the Settings search scroll to and flash this element as [title]. */
    @OptIn(ExperimentalFoundationApi::class)
    protected fun Modifier.highlightAs(title: String): Modifier = bringIntoViewRequester(requester(title))

    private fun requester(title: String) = requesters.getOrPut(title) { BringIntoViewRequester() }

    /** The tonal flash a search result leaves on its row. */
    @Composable
    private fun flashColor(title: String?): Color {
        val a by animateFloatAsState(if (title != null && flashing == title) 0.28f else 0f, tween(400), label = "flash")
        return Color(primary).copy(alpha = a)
    }

    /** A group's name over its card, in the accent, with [small] (the current value) at the end. */
    @OptIn(ExperimentalFoundationApi::class)
    protected fun groupHeader(t: String, small: String? = null) = add {
        Row(
            Modifier.fillMaxWidth().bringIntoViewRequester(requester(t)).padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(t, style = style(14f, 600, primary), modifier = Modifier.weight(1f))
            if (small != null) Text(small, style = style(13f, 400, sub))
        }
    }

    /** A small explanation under a card (or, at the top of a page, over it). */
    protected fun caption(t: CharSequence) = add {
        Text(t.toString(), style = style(13f, 400, sub, 17f), modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 16.dp))
    }

    /** A line of explanation at the top of a page. */
    protected fun intro(t: String) = add {
        Text(t, style = style(14f, 400, sub), modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 14.dp))
    }

    /** A line of explanation inside a card. */
    protected fun note(t: String) = add {
        Text(t, style = style(13f, 400, sub), modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 14.dp))
    }

    /** A non-extended page's app bar: back and [title]. */
    protected fun appBar(title: String) = add {
        Row(Modifier.fillMaxWidth().height(72.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(48.dp).clip(CircleShape).clickable { finish() },
                contentAlignment = Alignment.Center,
            ) {
                val ink = Color(text)
                ComposeCanvas(Modifier.size(24.dp)) {
                    val s = density
                    val cx = size.width / 2f + 2f * s; val cy = size.height / 2f
                    val w = 2f * s
                    drawLine(ink, Offset(cx + 5f * s, cy - 10f * s), Offset(cx - 5f * s, cy), w, StrokeCap.Round)
                    drawLine(ink, Offset(cx - 5f * s, cy), Offset(cx + 5f * s, cy + 10f * s), w, StrokeCap.Round)
                }
            }
            Text(title, style = style(24f, 700, text), modifier = Modifier.padding(start = 8.dp))
        }
    }

    /** A card: 26dp, [cardColor], its rows inside. */
    protected fun card(block: () -> Unit) {
        val outer = cardRows
        val rows = ArrayList<@Composable () -> Unit>()
        cardRows = rows
        block()
        cardRows = outer
        add {
            Column(
                Modifier.fillMaxWidth().padding(bottom = 16.dp).clip(RoundedCornerShape(26.dp)).background(Color(cardColor)).padding(vertical = 6.dp),
            ) { for (r in rows) r() }
        }
    }

    /** A card with its own padding (the developer card, a hub tile). */
    protected fun paddedCard(paddingDp: Float, content: @Composable () -> Unit) = add {
        Column(
            Modifier.fillMaxWidth().padding(bottom = 16.dp).clip(RoundedCornerShape(26.dp)).background(Color(cardColor)).padding(paddingDp.dp),
        ) { content() }
    }

    /** A 24×24 [glyph] in [color], [sizeDp] square. */
    @Composable
    protected fun Glyph(glyph: String, color: Int, sizeDp: Float) {
        val sizePx = (sizeDp * d).toInt().coerceAtLeast(1)
        val drawable = remember(glyph, color, sizePx) { GlyphDrawable(glyph, color, sizePx) }
        Drawn(drawable, sizeDp, sizeDp)
    }

    /** [drawable] at [wDp]×[hDp]. */
    @Composable
    protected fun Drawn(drawable: Drawable, wDp: Float, hDp: Float) {
        ComposeCanvas(Modifier.size(wDp.dp, hDp.dp)) {
            drawIntoCanvas { c ->
                drawable.setBounds(0, 0, size.width.roundToInt(), size.height.roundToInt())
                drawable.draw(c.nativeCanvas)
            }
        }
    }

    /** A drawing made by [paint] (canvas, width, height in px) at [wDp]×[hDp]; the old Sketch view. */
    @Composable
    protected fun Sketch(wDp: Float, hDp: Float, modifier: Modifier = Modifier, paint: (Canvas, Float, Float) -> Unit) {
        ComposeCanvas(modifier.size(wDp.dp, hDp.dp)) {
            drawIntoCanvas { c -> paint(c.nativeCanvas, size.width, size.height) }
        }
    }

    /** A chevron pointing right in [color], [sizeDp] wide. */
    @Composable
    protected fun ChevronRight(color: Int = sub, sizeDp: Float = 10f) {
        val ink = Color(color)
        ComposeCanvas(Modifier.size(sizeDp.dp)) {
            val s = density
            val w = 1.8f * s
            val h = size.width * 0.55f
            val left = size.height / 2f - h / 2f
            drawLine(ink, Offset(left, 0f), Offset(left + h, size.height / 2f), w, StrokeCap.Round)
            drawLine(ink, Offset(left + h, size.height / 2f), Offset(left, size.height), w, StrokeCap.Round)
        }
    }

    /** The round glyph plate before a row's texts. */
    @Composable
    protected fun Plate(icon: RowIcon) {
        val tint = icon.tint ?: primary
        val plate = if (icon.solid) tint else (tint and 0x00FFFFFF) or (if (night) 0x33000000 else 0x24000000)
        Box(Modifier.padding(end = 16.dp).size(40.dp).clip(CircleShape).background(Color(plate)), contentAlignment = Alignment.Center) {
            Glyph(icon.glyph, if (icon.solid) 0xFFFFFFFF.toInt() else tint, 22f)
        }
    }

    /** A tick in the accent, for a status row that's done. */
    protected fun tick(): @Composable () -> Unit = { Box(Modifier.padding(start = 12.dp).size(28.dp)) { Glyph(Glyphs.CHECK, primary, 24f) } }

    /** A small pill: tonal when [ghost], else filled in the accent; [onClick] makes it a button. */
    protected fun pill(label: String, ghost: Boolean = false, glyph: String? = null, onClick: (() -> Unit)? = null): @Composable () -> Unit = {
        val ink = if (ghost) primary else onPrimary
        var m = Modifier.padding(start = 12.dp).height(36.dp).widthIn(min = 72.dp).clip(RoundedCornerShape(100.dp))
            .background(Color(if (ghost) primarySoft else primary))
        if (onClick != null) m = m.clickable { onClick() }
        Row(m.padding(start = if (glyph != null) 12.dp else 16.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            if (glyph != null) { Glyph(glyph, ink, 18f); Spacer(Modifier.width(6.dp)) }
            Text(label, style = style(14f, 600, ink), maxLines = 1)
        }
    }

    /**
     * A row: [title] (17sp), [summary] (14sp, [summaryColor]), [trailing] at the end, [icon] before it. [onClick] makes
     * it a button; [enabled] false dims it and ignores taps. Its title finds it for the Settings search.
     */
    @OptIn(ExperimentalFoundationApi::class)
    protected fun row(
        title: String, summary: CharSequence?, summaryColor: Int, trailing: (@Composable () -> Unit)? = null,
        onClick: (() -> Unit)? = null, titleWeight: Int = 400, icon: RowIcon? = null, enabled: Boolean = true,
        bottomPaddingDp: Float = 14f,
    ) = add {
        val flash = flashColor(title)
        var m = Modifier.fillMaxWidth().bringIntoViewRequester(requester(title)).background(flash).alpha(if (enabled) 1f else 0.4f)
        if (onClick != null && enabled) m = m.clickable { onClick() }
        Row(
            m.heightIn(min = 64.dp).padding(start = if (icon != null) 18.dp else 24.dp, end = 20.dp, top = 14.dp, bottom = bottomPaddingDp.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) Plate(icon)
            Column(Modifier.weight(1f)) {
                Text(title, style = style(17f, titleWeight, text))
                if (summary != null) Text(summary.toString(), style = style(14f, 400, summaryColor), modifier = Modifier.padding(top = 2.dp))
            }
            trailing?.invoke()
        }
    }

    /** A row that opens another page: its summary in the accent and a chevron at the end. */
    protected fun linkRow(title: String, summary: String?, icon: RowIcon? = null, onClick: () -> Unit) =
        row(title, summary, primary, { Box(Modifier.padding(start = 12.dp)) { ChevronRight() } }, onClick, icon = icon)

    /** A switch row; [enabled] false dims it. */
    @OptIn(ExperimentalFoundationApi::class)
    protected fun toggle(title: String, summary: String?, value: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) = add {
        var on by remember { mutableStateOf(value) }
        val colors = SwitchDefaults.colors(
            checkedThumbColor = Color(if (night) onPrimary else 0xFFFFFFFF.toInt()), checkedTrackColor = Color(primary),
            uncheckedThumbColor = Color(0xFFFAFAFA), uncheckedTrackColor = Color(0xFFB0B0B0),
            checkedBorderColor = Color.Transparent, uncheckedBorderColor = Color.Transparent,
        )
        val flash = flashColor(title)
        val bring = requester(title)
        Row(
            Modifier.fillMaxWidth().bringIntoViewRequester(bring).background(flash).alpha(if (enabled) 1f else 0.4f)
                .then(if (enabled) Modifier.clickable { on = !on; onChange(on) } else Modifier)
                .heightIn(min = 64.dp).padding(start = 24.dp, end = 20.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = style(17f, 400, text))
                if (summary != null) Text(summary, style = style(14f, 400, sub), modifier = Modifier.padding(top = 2.dp))
            }
            Switch(checked = on, onCheckedChange = null, enabled = enabled, colors = colors)
        }
    }

    /** A slider row showing "value unit"; saves when let go (the launcher picks it up when you return Home). */
    protected fun valueSlider(title: String, value: Int, min: Int, max: Int, unit: String, set: (Int) -> Unit) = add {
        var v by remember { mutableIntStateOf(value.coerceIn(min, max)) }
        var dragging by remember { mutableStateOf<Float?>(null) }
        val shown = dragging?.roundToInt() ?: v
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = style(17f, 400, text), modifier = Modifier.weight(1f))
                Text("$shown$unit", style = style(14f, 400, primary))
            }
            Slider(
                value = dragging ?: v.toFloat(),
                onValueChange = { dragging = it },
                onValueChangeFinished = { dragging?.let { v = it.roundToInt(); set(v) }; dragging = null },
                valueRange = min.toFloat()..max.toFloat(),
                colors = SliderDefaults.colors(thumbColor = Color(primary), activeTrackColor = Color(primary), inactiveTrackColor = Color(primarySoft)),
            )
        }
    }

    /**
     * Picture tiles in the current card, one per label, the chosen one ringed and tinted in the accent. Each picture
     * is [picW]×[picH] dp, drawn by [draw] (index, canvas, width, height, chosen); [onPick] gets a newly chosen index.
     * A strip that doesn't apply right now is greyed out ([enabled]); [disabled] greys single tiles.
     */
    @OptIn(ExperimentalFoundationApi::class)
    protected fun pictureTiles(
        labels: List<String>, selected: Int, picW: Float, picH: Float, enabled: Boolean = true, disabled: Set<Int> = emptySet(),
        highlightKey: String? = null, draw: (Int, Canvas, Float, Float, Boolean) -> Unit, onPick: (Int) -> Unit,
    ) = add {
        Row(
            Modifier.fillMaxWidth().let { if (highlightKey != null) it.bringIntoViewRequester(requester(highlightKey)) else it }
                .alpha(if (enabled) 1f else 0.4f).padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp),
        ) {
            labels.forEachIndexed { i, label ->
                val on = i == selected
                val ok = enabled && i !in disabled
                val shape = RoundedCornerShape(20.dp)
                Column(
                    Modifier.weight(1f).padding(horizontal = 3.dp).alpha(if (i in disabled) 0.4f else 1f).clip(shape)
                        .background(Color(if (on) primarySoft else 0x00000000))
                        .then(if (on) Modifier.border(2.dp, Color(primary), shape) else Modifier)
                        .then(if (ok) Modifier.clickable { if (i != selected) onPick(i) } else Modifier)
                        .padding(horizontal = 4.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Sketch(picW, picH) { c, w, h -> draw(i, c, w, h, on) }
                    Text(label, style = style(13f, if (on) 600 else 400, if (on) text else sub).copy(textAlign = TextAlign.Center),
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                }
            }
        }
    }

    /** The developer card: who made it, the profile buttons, and Email the developer. */
    protected fun developerCard() = paddedCard(16f) {
        val chip = if (night) 0xFF2A2A2C.toInt() else 0xFFEDEDF0.toInt()
        Column(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Developed by ${Developer.HANDLE}", style = style(15f, 700, text).copy(textAlign = TextAlign.Center))
            Text("Come say hi", style = style(13f, 400, sub).copy(textAlign = TextAlign.Center), modifier = Modifier.padding(top = 2.dp))
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.Center) {
                for ((label, url, mark) in Developer.profiles) {
                    Box(
                        Modifier.padding(horizontal = 6.dp).size(44.dp).clip(CircleShape).background(Color(chip)).clickable { Developer.open(this@ComposePage, url) },
                        contentAlignment = Alignment.Center,
                    ) { Drawn(MarkDrawable(mark, text, dp(19f)), 19f, 19f) }
                }
            }
            Row(
                Modifier.padding(top = 14.dp).fillMaxWidth().height(48.dp).clip(RoundedCornerShape(100.dp)).background(Color(primarySoft))
                    .clickable { Developer.email(this@ComposePage) },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
            ) {
                Drawn(MarkDrawable(Developer.Marks.EMAIL, primary, dp(18f)), 18f, 18f)
                Spacer(Modifier.width(8.dp))
                Text("Email the developer", style = style(15f, 600, primary))
            }
        }
    }

    /** A button filling the page's width: [label] with a [glyph], tonal. */
    @OptIn(ExperimentalFoundationApi::class)
    protected fun wideButton(label: String, glyph: String, highlightKey: String? = null, onClick: () -> Unit) = add {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 16.dp).height(54.dp)
                .let { if (highlightKey != null) it.bringIntoViewRequester(requester(highlightKey)) else it }
                .clip(RoundedCornerShape(100.dp)).background(Color(primarySoft)).clickable { onClick() },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
        ) {
            Glyph(glyph, primary, 20f)
            Spacer(Modifier.width(10.dp))
            Text(label, style = style(16f, 600, primary))
        }
    }
}
