package com.oneuiclone.home.settings

import android.app.WallpaperManager
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.oneuiclone.home.BadgeService
import com.oneuiclone.home.icons.IconShape

/**
 * The settings hub, in Jetpack Compose: title, Search settings, a Your Home summary, Wallpaper and Icons as two big
 * tiles, the Home screen tiles (Layout, Gestures, Search) and a card of the other sections; typing in Search settings
 * lists matching options from all of them ([SettingsIndex]).
 */
class SettingsActivity : ComposePage() {

    private lateinit var preview: StylePreview

    /** What's typed in Search settings. */
    private var query by mutableStateOf("")

    /** The previews last drawn, shown straight away when the hub is rebuilt (resume), until fresh ones come. */
    private var wallBitmap by mutableStateOf<Bitmap?>(null)
    private var iconsBitmap by mutableStateOf<Bitmap?>(null)
    private var homeBitmap by mutableStateOf<Bitmap?>(null)

    override val pageHeader: (@Composable () -> Unit)? = { Header() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preview = StylePreview(this)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
        toSetupIfNotHome()
    }

    override fun onDestroy() {
        super.onDestroy()
        preview.destroy()
    }

    override fun onResume() {
        super.onResume()
        toSetupIfNotHome()   // the drawer can bring this task back without a new onCreate
    }

    /**
     * Opened from another launcher's app list while Launchii isn't Home: setup instead, which asks for Home along with
     * everything else, every time (not just the first).
     */
    private fun toSetupIfNotHome() {
        if (isFinishing || !intent.hasCategory(Intent.CATEGORY_LAUNCHER) || SetupActivity.isHome(this)) return
        startActivity(Intent(this, SetupActivity::class.java))
        finish()
    }

    override fun build() {
        refresh()
        preview.load { drawPreviews() }
    }

    /** The hub, or the results for what's typed. */
    private fun refresh() {
        reset()
        val q = query.trim()
        if (q.isEmpty()) hub() else results(q)
    }

    /** The title and the search field, outside what is rebuilt. */
    @Composable
    private fun Header() {
        val focus = LocalFocusManager.current
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            Column(Modifier.padding(start = 12.dp, top = 36.dp, end = 4.dp)) {
                Text(getString(com.oneuiclone.home.R.string.app_name), style = style(34f, 700, text).copy(letterSpacing = (-0.02).em))
                Text("Home screen settings", style = style(14f, 400, sub))
            }
            Row(
                Modifier.padding(start = 4.dp, end = 4.dp, top = 20.dp, bottom = 20.dp).fillMaxWidth().height(52.dp)
                    .clip(RoundedCornerShape(100.dp)).background(Color(if (night) 0xFF1E1E20.toInt() else 0xFFE9E9EC.toInt()))
                    .padding(start = 18.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(Glyphs.SEARCH, sub, 22f)
                Box(Modifier.weight(1f).padding(start = 12.dp), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text("Search settings", style = style(16f, 400, sub))
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it; refresh() },
                        singleLine = true,
                        textStyle = style(16f, 400, text),
                        cursorBrush = SolidColor(Color(primary)),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (query.isNotEmpty()) {
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).clickable { query = ""; refresh(); focus.clearFocus() },
                        contentAlignment = Alignment.Center,
                    ) { Glyph(Glyphs.CLOSE, sub, 20f) }
                }
            }
        }
    }

    // ---------------------------------------------------------------- the hub

    private fun openSection(s: String) = startActivity(SettingsSectionActivity.intent(this, s))

    private fun hub() {
        yourHome()
        heroes()
        groupHeader("Home screen")
        val down = when { prefs.swipeDownSearch -> "search"; prefs.swipeDownNotifications -> "notifications"; else -> "nothing" }
        val gestures = "Down: $down" + if (!prefs.swipeDownSearch && prefs.swipeUpSearch) " · Up: search" else ""
        tilePair(
            tile(Glyphs.APPS, "Layout", "${prefs.homeCols}×${prefs.homeRows} · Apps ${prefs.appsCols}×${prefs.appsRows}") { openSection(SettingsSectionActivity.LAYOUT) },
            tile(Glyphs.TOUCH, "Gestures", gestures) { openSection(SettingsSectionActivity.GESTURES) })
        card {
            linkRow("Search", "Contacts ${if (prefs.contactsSearch) "on" else "off"} · Web search ${if (prefs.webSuggestions) "on" else "off"}", RowIcon(Glyphs.SEARCH)) { openSection(SettingsSectionActivity.SEARCH) }
        }
        spacer(4f)

        val app = getString(com.oneuiclone.home.R.string.app_name)
        card {
            linkRow("Customization", "Liquid glass, dock and Home layout", RowIcon(Glyphs.WAND)) { openSection(SettingsSectionActivity.CUSTOMIZATION) }
            linkRow("Folders & widgets", "Pop-up folders ${if (prefs.popupFolders) "on" else "off"}", RowIcon(Glyphs.FOLDER)) { openSection(SettingsSectionActivity.FOLDERS) }
            val granted = BadgeService.isEnabled(this)
            val badges = when {
                !prefs.badges || !granted -> "Badges off"
                prefs.badgeStyle == Prefs.BADGE_QUIET -> "Badge dots"
                prefs.badgeNumbers -> "Badges with number"
                else -> "Badges without number"
            }
            linkRow("Badges", badges, RowIcon(Glyphs.BADGE)) { openSection(SettingsSectionActivity.BADGES) }
            val perms = SettingsSectionActivity.permissions(this)
            linkRow("Permissions & setup", "${perms.count { it }} of ${perms.size} allowed · Home app: ${if (perms[0]) app else "not set"}", RowIcon(Glyphs.SHIELD)) {
                openSection(SettingsSectionActivity.PERMISSIONS)
            }
            linkRow("Backup & advanced", "Restore an earlier layout", RowIcon(Glyphs.RESTORE)) { openSection(SettingsSectionActivity.BACKUP) }
            val version = packageManager.getPackageInfo(packageName, 0).versionName
            linkRow("About $app", "$version", RowIcon(Glyphs.INFO)) { openSection(SettingsSectionActivity.ABOUT) }
        }
        add {
            Text(
                "Developed by ${Developer.HANDLE}",
                style = style(13f, 400, sub).copy(textAlign = TextAlign.Center),
                modifier = Modifier.fillMaxWidth().clickable { openSection(SettingsSectionActivity.ABOUT) }.padding(top = 4.dp, bottom = 8.dp),
            )
        }
    }

    /** Your Home: Home's first page, small, with what defines it and the palette the accent comes from. */
    private fun yourHome() = paddedCard(0f) {
        val labels = if (prefs.homeLabels) "labels on" else "labels off"
        val bullets = listOf(
            "${if (prefs.darkIcons) "Dark" else "Default"} icons · ${IconShape.name(prefs.iconShape)}",
            "${prefs.homeCols}×${prefs.homeRows} · $labels",
        )
        // the accent and the wallpaper's own colours
        val wc = try { WallpaperManager.getInstance(this).getWallpaperColors(WallpaperManager.FLAG_SYSTEM) } catch (_: Exception) { null }
        val swatches = (listOf(primary) + listOfNotNull(wc?.primaryColor, wc?.secondaryColor, wc?.tertiaryColor).map { it.toArgb() } +
            listOf(getColor(android.R.color.system_accent2_200), getColor(android.R.color.system_accent3_200))).take(4)
        val shape = RoundedCornerShape(12.dp)
        Row(
            Modifier.fillMaxWidth().clickable { startActivity(Intent(this, WallpaperStyleActivity::class.java)) }
                .padding(start = 14.dp, top = 14.dp, end = 16.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.width(76.dp).height((76f * preview.height / preview.width.toFloat()).dp).clip(shape)
                    .background(Color(bg)).border(1.dp, Color(0x1F808080), shape),
            ) {
                homeBitmap?.let { Image(it.asImageBitmap(), "Your Home screen", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
            }
            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                Text("Your Home", style = style(18f, 650, text))
                for (b in bullets) {
                    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.padding(end = 8.dp).size(6.dp).clip(CircleShape).background(Color(primary)))
                        Text(b, style = style(13f, 400, text), modifier = Modifier.alpha(0.85f))
                    }
                }
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    for (colour in swatches) {
                        Box(Modifier.padding(end = 6.dp).size(20.dp).clip(CircleShape).background(Color(colour)).border(1.dp, Color(0x2E808080), CircleShape))
                    }
                    Text("from your wallpaper", style = style(12f, 400, sub), modifier = Modifier.padding(start = 2.dp))
                }
            }
        }
    }

    private fun heroWidthPx() = (resources.displayMetrics.widthPixels - dp(12f) * 2 - dp(10f)) / 2

    /** Wallpaper and Icons, side by side and a third of the screen tall. */
    private fun heroes() = add {
        val h = minOf(resources.displayMetrics.heightPixels * 0.33f, heroWidthPx() * 1.9f) / d
        val wallSummary = "Blur ${if (prefs.homeBlur) "on" else "off"} · Colour palette"
        val iconStyle = if (prefs.darkIcons) "Dark" else "Default"
        Row(Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
            Hero("Wallpaper", wallSummary, Modifier.weight(1f).height(h.dp).padding(end = 5.dp),
                { startActivity(Intent(this@SettingsActivity, WallpaperStyleActivity::class.java)) }) {
                wallBitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            }
            Hero("Icons", "$iconStyle · ${IconShape.name(prefs.iconShape)} · size ${prefs.iconScale}%", Modifier.weight(1f).height(h.dp).padding(start = 5.dp),
                { startActivity(Intent(this@SettingsActivity, IconThemeActivity::class.java)) }) {
                wallBitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize().blur(10.dp), contentScale = ContentScale.Crop) }
                Box(Modifier.fillMaxSize().background(Color(0x26000000)))
                iconsBitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, alignment = Alignment.TopStart) }
            }
        }
    }

    /** A big tile: [layers] filling it, a dark fade at the foot with [title] and [summary] on it, and a round chevron. */
    @Composable
    private fun Hero(title: String, summary: String, modifier: Modifier, onClick: () -> Unit, layers: @Composable () -> Unit) {
        Box(modifier.clip(RoundedCornerShape(28.dp)).background(Color(cardColor)).clickable { onClick() }) {
            layers()
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(150.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x9E000000)))),
            )
            Column(Modifier.align(Alignment.BottomStart).padding(start = 16.dp, end = 52.dp, bottom = 16.dp)) {
                Text(title, style = style(22f, 700, 0xFFFFFFFF.toInt()).copy(letterSpacing = (-0.02).em))
                Text(summary, style = style(12f, 400, 0xD9FFFFFF.toInt()), modifier = Modifier.padding(top = 2.dp))
            }
            Box(
                Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 16.dp).size(34.dp).clip(CircleShape).background(Color(0x52000000)),
                contentAlignment = Alignment.Center,
            ) { ChevronRight(0xFFFFFFFF.toInt(), 12f) }
        }
    }

    /** A Home screen tile: a round glyph, its name and its current values in the accent. */
    private fun tile(glyph: String, title: String, summary: String, onClick: () -> Unit): @Composable () -> Unit = {
        Column(
            Modifier.fillMaxSize().clip(RoundedCornerShape(24.dp)).background(Color(cardColor)).clickable { onClick() }
                .padding(start = 16.dp, top = 16.dp, end = 14.dp, bottom = 16.dp),
        ) {
            Box(Modifier.size(38.dp).clip(CircleShape).background(Color(primarySoft)), contentAlignment = Alignment.Center) { Glyph(glyph, primary, 20f) }
            Text(title, style = style(17f, 600, text), modifier = Modifier.padding(top = 12.dp))
            Text(summary, style = style(13f, 400, primary), modifier = Modifier.padding(top = 2.dp))
        }
    }

    private fun tilePair(a: @Composable () -> Unit, b: @Composable () -> Unit) = add {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max).padding(bottom = 10.dp)) {
            Box(Modifier.weight(1f).fillMaxHeight().padding(end = 5.dp)) { a() }
            Box(Modifier.weight(1f).fillMaxHeight().padding(start = 5.dp)) { b() }
        }
    }

    /** The wallpaper, four of your icons and the small Home. */
    private fun drawPreviews() {
        if (isDestroyed) return
        preview.wallpaper()?.let { b -> wallBitmap = b }
        val w = heroWidthPx()
        preview.iconTile(StylePreview.Look.of(prefs), w, w) { b -> iconsBitmap = b }
        val mini = dp(76f)
        preview.render(StylePreview.Look.of(prefs), mini * 2, mini) { home, _ -> homeBitmap = home }
    }

    // ---------------------------------------------------------------- search results

    private fun results(q: String) {
        val hits = SettingsIndex.search(this, q)
        groupHeader(if (hits.size == 1) "1 result" else "${hits.size} results")
        if (hits.isEmpty()) {
            caption("No settings match “$q”.")
            return
        }
        val words = q.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        card {
            for (h in hits) add {
                val focus = LocalFocusManager.current
                Row(
                    Modifier.fillMaxWidth().clickable { focus.clearFocus(); startActivity(h.intent(this@SettingsActivity)) }
                        .heightIn(min = 64.dp).padding(start = 18.dp, end = 20.dp, top = 14.dp, bottom = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Plate(RowIcon(h.glyph))
                    Column(Modifier.weight(1f)) {
                        Text(marked(h.title, words), style = style(17f, 400, text))
                        Text(h.path, style = style(14f, 400, primary), modifier = Modifier.padding(top = 2.dp))
                        Text(marked(h.summary, words), style = style(14f, 400, sub))
                    }
                }
            }
        }
    }

    /** [s] with each of [words] in it in the accent and bold. */
    private fun marked(s: String, words: List<String>): AnnotatedString = buildAnnotatedString {
        append(s)
        val low = s.lowercase()
        for (w in words) {
            var i = low.indexOf(w)
            while (i >= 0) {
                addStyle(SpanStyle(color = Color(primary), fontWeight = FontWeight.Bold), i, i + w.length)
                i = low.indexOf(w, i + w.length)
            }
        }
    }
}
