package com.oneuiclone.home.settings

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.oneuiclone.home.ui.PrismalParam
import com.oneuiclone.home.ui.PrismalSpec
import com.oneuiclone.home.ui.PrismalSurface
import kotlin.math.roundToInt

/**
 * Customization › Liquid glass › one glass surface, in Jetpack Compose: every [PrismalParam] of a [PrismalSurface] as a
 * slider or switch, grouped in cards, with the colours of the wallpaper (Material You). Values are saved as the slider
 * is let go; the launcher picks them up when you return Home.
 */
class GlassSettingsActivity : ComponentActivity() {

    companion object {
        private const val EXTRA_SURFACE = "app.launchii.settings.GLASS_SURFACE"
        fun intent(context: Context, surface: PrismalSurface): Intent =
            Intent(context, GlassSettingsActivity::class.java).putExtra(EXTRA_SURFACE, surface.key)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val key = intent.getStringExtra(EXTRA_SURFACE)
        val surface = PrismalSurface.values().firstOrNull { it.key == key } ?: PrismalSurface.SEARCH
        val prefs = Prefs(this)
        setContent {
            val context = LocalContext.current
            val dark = isSystemInDarkTheme()
            MaterialTheme(colorScheme = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)) {
                GlassPage(surface, prefs, onBack = { finish() })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GlassPage(surface: PrismalSurface, prefs: Prefs, onBack: () -> Unit) {
    // bumped by Reset so every control reads its factory value again
    var generation by remember { mutableIntStateOf(0) }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(surface.title + " glass") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = padding.calculateTopPadding() + 4.dp, bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Text(
                    "Changes apply when you go back to the Home screen.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
            items(PrismalParam.groups) { group ->
                Column {
                    Text(group, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 12.dp, bottom = 8.dp))
                    Surface(shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.padding(vertical = 8.dp)) {
                            for (p in PrismalParam.values().filter { it.group == group && it.appliesTo(surface) }) {
                                androidx.compose.runtime.key(generation, p) { ParamRow(surface, p, prefs) }
                            }
                        }
                    }
                }
            }
            item {
                Surface(shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                    TextButton(
                        onClick = { prefs.resetGlass(surface); generation++ },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    ) { Text("Reset to the factory look") }
                }
            }
        }
    }
}

@Composable
private fun ParamRow(surface: PrismalSurface, p: PrismalParam, prefs: Prefs) {
    val key = PrismalSpec.key(surface, p)
    var value by remember { mutableIntStateOf(prefs.glassValue(key, PrismalSpec.default(surface, p))) }
    if (p.toggle) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(p.title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Switch(checked = value != 0, onCheckedChange = { value = if (it) 1 else 0; prefs.setGlassValue(key, value) })
        }
        return
    }
    var dragging by remember { mutableStateOf<Float?>(null) }
    val shown = dragging?.roundToInt() ?: value
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(p.title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text("$shown${p.unit}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = (dragging ?: value.toFloat()),
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                dragging?.let { value = it.roundToInt(); prefs.setGlassValue(key, value) }
                dragging = null
            },
            valueRange = p.min.toFloat()..p.max.toFloat(),
        )
    }
}
