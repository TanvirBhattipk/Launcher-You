package com.oneuiclone.home.icons

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Icon theme › Liquid Silk ([IconFactory.LOOK_FLUID]): each app on its own colour, filled with soft liquid waves
 * (round lava-lamp lobes in lighter and darker shades, stacked like cut paper, each casting a soft shadow and catching
 * a silky highlight on its edge), with the symbol in pearl white or, when it has colours of its own, as the app draws
 * it. Colourful logos sit on white with pastel waves in their own colours; dark icons get charcoal waves. A port of
 * Neon's N1 "Liquid Silk" mockup (mockups/fluid-icons-mockups.html, mockups/fluid/neon/neon_fluid.py), which the user
 * picked on 2026-11-30 from their picture of a fluid icon pack. Lengths are in plate units (the icon = 100), as there.
 */
internal object Fluid {
    enum class Kind { MONO, DARK, LIGHT }

    /** The symbol's longest side on the plate: a white symbol, and art kept in its own colours. */
    const val SPAN_WHITE = 0.60f
    const val SPAN_ART = 0.64f
    /** Folders: light frosted glass, as in the mockup (Launcher.applyFolderStyle, homeTint). */
    const val FOLDER_TINT = 0x8CFFFFFF.toInt()

    // ---- N1's numbers
    private const val WAVE_SH_OP = 0.30f
    private const val WAVE_SH_BLUR = 2.8f
    private const val WAVE_SH_DY = 2.2f
    private const val RIM_OP = 0.26f
    private const val RIM_BLUR = 2.4f
    private const val RIM_OFF = 1.8f
    private const val CONTRAST = 1.08f
    private const val PLATE_GLOSS = 0.18f
    private const val SYM_MONO_TINT = 0.18f
    private const val SYM_SHADE_OP = 0.38f
    private const val SYM_SHADE_BLUR = 3.6f
    private const val SYM_SHADE_OFF = 2.8f
    private const val SYM_HI_OP = 0.62f
    private const val SYM_SH_OP = 0.40f
    private const val SYM_SH_BLUR = 3.0f
    private const val SYM_SH_DY = 2.7f

    private class Blob(val x: Float, val y: Float, val sig: Float, val w: Float)

    /** A wave layer: its coverage and its tone's two gradient ends (per pixel, as the plate under it may vary). */
    private class Layer(val mask: FloatArray, val key: String)

    /**
     * The icon. [base]: the plate's colour at each pixel (opaque RGB; the app's own background, softened). [glyph]: the
     * symbol fitted to the plate (unpremultiplied ARGB). [pearl]: the symbol drawn in pearl white from its shape alone,
     * otherwise in its own colours. [pastels]: the light plate's four wave colours. [shape]: the icon shape's coverage.
     * Returns unpremultiplied ARGB.
     */
    fun render(base: IntArray, kind: Kind, pastels: IntArray, glyph: IntArray, pearl: Boolean, shape: FloatArray,
               size: Int, contour: Boolean, seed: Int): IntArray {
        val n = size * size
        val s = size / 100f
        val rng = java.util.Random(seed.toLong())
        val R = FloatArray(n); val G = FloatArray(n); val B = FloatArray(n)
        fun over(i: Int, c: FloatArray, a: Float) {
            if (a <= 0f) return
            val k = 1f - a
            R[i] = c[0] * a + R[i] * k; G[i] = c[1] * a + G[i] * k; B[i] = c[2] * a + B[i] * k
        }
        fun uv(i: Int) = floatArrayOf((i % size + 0.5f) / size, (i / size + 0.5f) / size)
        // diagonal gradient position for (x1,y1)->(x2,y2) in plate fractions
        fun grad(i: Int, x1: Float, y1: Float, x2: Float, y2: Float): Float {
            val p = uv(i); val dx = x2 - x1; val dy = y2 - y1
            return (((p[0] - x1) * dx + (p[1] - y1) * dy) / (dx * dx + dy * dy)).coerceIn(0f, 1f)
        }
        val baseRgb = Array(n) { rgb(base[it]) }
        val avg = average(baseRgb)

        // ---------------- the plate and its waves
        when (kind) {
            Kind.LIGHT -> {
                val w0 = rgb(0xFFFFFF); val w1 = rgb(0xFDFEFF); val w2 = rgb(0xF4F7FC)
                for (i in 0 until n) {
                    val t = grad(i, 0f, 0f, 0.6f, 1f)
                    val c = if (t < 0.8f) mix(w0, w1, t / 0.8f) else mix(w1, w2, (t - 0.8f) / 0.2f)
                    R[i] = c[0]; G[i] = c[1]; B[i] = c[2]
                }
                val shade = rgb(0x5B6982)
                for (idx in 0..3) {
                    val col = rgb(pastels[idx % pastels.size])
                    val field = field(cornerRibbon(rng, idx, 0.96f), size)
                    val outer = level(field, 0.46f, size)
                    val inner = level(field, 0.96f, size)
                    val oa = mix(col, WHITE, 0.42f); val ob = mix(col, WHITE, 0.16f)
                    val ia = mix(col, WHITE, 0.06f); val ib = satVal(col, 1.12f, 0.96f)
                    for ((m, ends) in listOf(outer to (oa to ob), inner to (ia to ib))) {
                        wave(m, size, s, shade, WAVE_SH_OP * 0.34f, WAVE_SH_BLUR * 0.9f, 0.6f, WAVE_SH_DY * 0.65f,
                            0.38f, 2.0f, 1.4f, 1.6f, ::over) { i -> mix(ends.first, ends.second, grad(i, 0f, 0f, 1f, 1f)) }
                    }
                }
            }
            else -> {
                val dark = kind == Kind.DARK
                // the plate: lighter at the top left, deeper at the foot, from each pixel's own colour
                val tones = Array(n) { tonesOf(baseRgb[it], dark) }
                for (i in 0 until n) {
                    val t = tones[i]
                    val top = if (dark) mix(t.base, t.mid, 0.24f) else mix(t.base, t.light, 0.36f)
                    val bot = if (dark) t.deep else mix(t.base, t.deep, 0.42f)
                    val c = mix(top, bot, grad(i, 0.1f, 0f, 0.9f, 1f))
                    R[i] = c[0]; G[i] = c[1]; B[i] = c[2]
                }
                val shade = if (dark) floatArrayOf(0f, 0f, 0f) else mix(tonesOf(avg, false).deep, floatArrayOf(0f, 0f, 0f), 0.36f)
                val shOp = min(0.78f, WAVE_SH_OP * (if (dark) 1.75f else 1.05f))
                val rimOp = RIM_OP * (if (dark) 0.34f else 1f)
                for (layer in waveLayers(rng, dark, size)) {
                    wave(layer.mask, size, s, shade, shOp, WAVE_SH_BLUR, 0.9f, WAVE_SH_DY, rimOp, RIM_BLUR, RIM_OFF, RIM_OFF * 1.2f, ::over) { i ->
                        val e = layerEnds(tones[i], layer.key, dark)
                        mix(e.first, e.second, grad(i, 0.1f, 0.05f, 0.88f, 0.95f))
                    }
                }
            }
        }
        // studio gloss, top left
        val glossOp = PLATE_GLOSS * when (kind) { Kind.LIGHT -> 0.40f; Kind.DARK -> 0.70f; else -> 1f }
        for (i in 0 until n) {
            val p = uv(i)
            val dx = p[0] - 0.24f; val dy = p[1] - 0.10f
            val r = sqrt(dx * dx + dy * dy) / 0.78f
            val a = if (r < 0.48f) 1f + (0.16f - 1f) * (r / 0.48f) else if (r < 1f) 0.16f * (1f - (r - 0.48f) / 0.52f) else 0f
            over(i, WHITE, glossOp * a)
        }

        // ---------------- the symbol
        val ga = FloatArray(n) { (glyph[it] ushr 24) / 255f }
        if (ga.any { it > 0.02f }) {
            val shadeCol = when (kind) {
                Kind.LIGHT -> rgb(0x5C677D)
                Kind.DARK -> floatArrayOf(0f, 0f, 0f)
                else -> mix(tonesOf(avg, false).deep, floatArrayOf(0f, 0f, 0f), 0.36f)
            }
            val shOp = min(0.74f, SYM_SH_OP * when (kind) { Kind.DARK -> 1.45f; Kind.LIGHT -> 0.65f; else -> 1f })
            val k = if (pearl) 1f else 0.92f
            val sh = shiftBlur(ga, size, (if (pearl) 1.0f else 0.8f) * s, SYM_SH_DY * k * s, SYM_SH_BLUR * k * s)
            for (i in 0 until n) over(i, shadeCol, shOp * sh[i] * (1f - ga[i]))
            // the body
            var x0 = size; var y0 = size; var x1 = -1; var y1 = -1
            for (i in 0 until n) if (ga[i] > 0.1f) { val x = i % size; val y = i / size; x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y) }
            val tint = if (kind == Kind.DARK) rgb(0xBCC6D2) else mix(tonesOf(avg, false).deep, rgb(0xB2C2D4), 0.72f)
            val top = mix(WHITE, tint, SYM_MONO_TINT * 0.08f)
            val mid = mix(WHITE, tint, SYM_MONO_TINT * 0.38f)
            val bot = mix(WHITE, tint, SYM_MONO_TINT)
            for (i in 0 until n) {
                if (ga[i] <= 0f) continue
                val c = if (pearl) {
                    val bw = max(1, x1 - x0).toFloat(); val bh = max(1, y1 - y0).toFloat()
                    val u = ((i % size) - x0) / bw; val v = ((i / size) - y0) / bh
                    val t = (((u - 0.16f) * 0.68f + (v - 0.08f) * 0.86f) / (0.68f * 0.68f + 0.86f * 0.86f)).coerceIn(0f, 1f)
                    if (t < 0.48f) mix(top, mid, t / 0.48f) else mix(mid, bot, (t - 0.48f) / 0.52f)
                } else rgb(glyph[i])
                over(i, c, ga[i])
            }
            if (pearl) {
                // a soft shade inside the lower right edges, in the pearl's own grey
                val io = shiftBlur(ga, size, -SYM_SHADE_OFF * 0.72f * s, -SYM_SHADE_OFF * s, SYM_SHADE_BLUR * s)
                val inner = mix(tint, WHITE, 0.16f)
                for (i in 0 until n) over(i, inner, SYM_SHADE_OP * 0.85f * ga[i] * (1f - io[i]))
            }
            // the light along the top left edges
            val ho = shiftBlur(ga, size, 1.3f * s, 1.6f * s, (if (pearl) 1.4f else 1.5f) * s)
            val hiOp = if (pearl) SYM_HI_OP else 0.30f
            for (i in 0 until n) over(i, WHITE, hiOp * ga[i] * (1f - ho[i]))
        }

        // ---------------- the edge: light at the top, a faint dark line at the foot (Icons › Icon contour)
        if (contour) {
            val dEdge = Puffy.edt(BooleanArray(n) { shape[it] < 0.5f }, size, size)
            val band = max(1.2f, 0.95f * s)
            val topOp = if (kind == Kind.DARK) 0.22f else 0.42f
            val botOp = if (kind == Kind.LIGHT) 0.08f else 0.16f
            for (i in 0 until n) {
                if (shape[i] <= 0f) continue
                val m = Puffy.smooth(band, band * 0.35f, dEdge[i])
                if (m <= 0f) continue
                val t = grad(i, 0f, 0f, 0.2f, 1f)
                if (t < 0.45f) over(i, WHITE, m * topOp * (1f - t / 0.45f))
                else over(i, floatArrayOf(0f, 0f, 0f), m * botOp * (t - 0.45f) / 0.55f)
            }
        }
        return IntArray(n) { i ->
            val a = shape[i]
            if (a <= 0.002f) 0 else ((a * 255f).roundToInt().coerceIn(0, 255) shl 24) or
                (c255(R[i]) shl 16) or (c255(G[i]) shl 8) or c255(B[i])
        }
    }

    /**
     * One wave layer, as N1's SVG filter draws it: its soft shadow (offset blur of its shape) under it, its fill
     * ([fill] per pixel), then a silky highlight just inside its top left edge (its shape minus an offset blur of it).
     */
    private inline fun wave(m: FloatArray, size: Int, s: Float, shade: FloatArray, shOp: Float, shBlur: Float, shDx: Float, shDy: Float,
                            rimOp: Float, rimBlur: Float, rimDx: Float, rimDy: Float,
                            over: (Int, FloatArray, Float) -> Unit, fill: (Int) -> FloatArray) {
        val n = size * size
        if (m.none { it > 0f }) return
        val sb = shiftBlur(m, size, shDx * s, shDy * s, shBlur * s)
        for (i in 0 until n) over(i, shade, shOp * sb[i])
        for (i in 0 until n) if (m[i] > 0f) over(i, fill(i), m[i])
        val rb = shiftBlur(m, size, rimDx * s, rimDy * s, rimBlur * s)
        for (i in 0 until n) { val r = m[i] * (1f - rb[i]); if (r > 0f) over(i, WHITE, rimOp * r) }
    }

    // ------------------------------------------------------------------ waves (N1's metaball layouts)

    private fun place(rng: java.util.Random, rot: Float, raw: Array<FloatArray>): List<Blob> = raw.map { (cx, cy, sig, w) ->
        val x = cx + uni(rng, -3.2f, 3.2f); val y = cy + uni(rng, -3.2f, 3.2f)
        val r = Math.toRadians(rot.toDouble())
        val dx = x - 50f; val dy = y - 50f
        Blob(50f + (dx * cos(r) - dy * sin(r)).toFloat(), 50f + (dx * sin(r) + dy * cos(r)).toFloat(), sig * uni(rng, 0.93f, 1.07f), w)
    }

    private fun waveLayers(rng: java.util.Random, dark: Boolean, size: Int): List<Layer> {
        val rot = uni(rng, -16f, 16f)
        fun f(vararg b: FloatArray) = field(place(rng, rot, arrayOf(*b)), size)
        if (dark) {
            val tl = f(fa(-8, -6, 21, 1.12f), fa(16, 10, 14, 0.90f), fa(4, 34, 13, 0.80f), fa(32, -2, 13, 0.78f))
            val br = f(fa(108, 106, 21, 1.12f), fa(84, 88, 14, 0.90f), fa(96, 62, 13, 0.80f), fa(64, 98, 13, 0.78f))
            val tr = f(fa(106, -4, 19, 1.08f), fa(78, 14, 14, 0.88f), fa(94, 36, 12, 0.76f))
            val bl = f(fa(-6, 104, 19, 1.08f), fa(22, 86, 14, 0.88f), fa(6, 64, 12, 0.76f))
            return listOf(Layer(level(tl, 0.46f, size), "l1"), Layer(level(br, 0.46f, size), "l1b"), Layer(level(tr, 0.50f, size), "l2"),
                Layer(level(bl, 0.50f, size), "l1"), Layer(level(tl, 0.90f, size), "l2"), Layer(level(br, 0.90f, size), "d1"))
        }
        return when (rng.nextInt(3)) {
            0 -> {
                val light = f(fa(-6, -4, 28, 1.15f), fa(26, 8, 20, 0.92f), fa(58, -4, 19, 0.88f), fa(12, 34, 17, 0.82f), fa(76, 14, 14, 0.72f))
                val deep = f(fa(106, 104, 28, 1.15f), fa(76, 84, 20, 0.94f), fa(96, 52, 18, 0.86f), fa(48, 96, 17, 0.82f), fa(82, 34, 13, 0.65f))
                val acc = f(fa(-6, 98, 22, 1.05f), fa(18, 84, 16, 0.88f), fa(4, 62, 14, 0.78f), fa(38, 96, 13, 0.70f))
                listOf(Layer(level(light, 0.48f, size), "l1"), Layer(level(deep, 0.46f, size), "d1"), Layer(level(acc, 0.50f, size), "l2"),
                    Layer(level(light, 0.90f, size), "l3"), Layer(level(deep, 0.88f, size), "d2"), Layer(level(acc, 0.92f, size), "l3"))
            }
            1 -> {
                val light = f(fa(-4, 0, 27, 1.15f), fa(30, 14, 19, 0.92f), fa(6, 38, 17, 0.84f), fa(62, 4, 16, 0.82f))
                val deep = f(fa(102, 102, 27, 1.15f), fa(68, 86, 20, 0.92f), fa(34, 96, 18, 0.86f), fa(92, 62, 17, 0.84f))
                val tr = f(fa(104, 4, 22, 1.08f), fa(82, 22, 16, 0.90f), fa(96, 44, 14, 0.75f))
                listOf(Layer(level(light, 0.46f, size), "l1"), Layer(level(deep, 0.45f, size), "d1"), Layer(level(tr, 0.50f, size), "l2"),
                    Layer(level(light, 0.88f, size), "l3"), Layer(level(deep, 0.86f, size), "d2"), Layer(level(tr, 0.92f, size), "l3"))
            }
            else -> {
                val light = f(fa(-6, 8, 26, 1.12f), fa(22, 20, 18, 0.90f), fa(48, 0, 18, 0.85f), fa(-2, 44, 16, 0.80f))
                val deep = f(fa(104, 6, 24, 1.08f), fa(84, 26, 17, 0.88f), fa(98, 56, 18, 0.86f), fa(78, 80, 16, 0.84f), fa(104, 102, 22, 1.05f))
                val bl = f(fa(2, 104, 23, 1.10f), fa(26, 86, 16, 0.90f), fa(50, 98, 15, 0.80f), fa(4, 72, 14, 0.75f))
                listOf(Layer(level(deep, 0.48f, size), "d1"), Layer(level(light, 0.48f, size), "l1"), Layer(level(bl, 0.50f, size), "l2"),
                    Layer(level(deep, 0.90f, size), "d2"), Layer(level(light, 0.90f, size), "l3"), Layer(level(bl, 0.92f, size), "l3"))
            }
        }
    }

    /** A light plate's corner: a sinuous two-humped ribbon reaching further along one edge (N1's Galeri waves). */
    private fun cornerRibbon(rng: java.util.Random, corner: Int, reach: Float): List<Blob> {
        fun j(a: Float, b: Float) = uni(rng, a, b)
        val raw = listOf(
            floatArrayOf(-8 + j(-2f, 2f), -8 + j(-2f, 2f), 19.0f * reach, 1.12f),
            floatArrayOf(28 + j(-4f, 4f), -2 + j(-2f, 3f), 14.5f * reach, 0.92f),
            floatArrayOf(44 + j(-4f, 4f), -8 + j(-2f, 2f), 12.0f * reach, 0.74f),
            floatArrayOf(-1 + j(-2f, 3f), 24 + j(-3f, 4f), 13.5f * reach, 0.88f),
            floatArrayOf(10 + j(-3f, 3f), 12 + j(-3f, 3f), 10.5f * reach, 0.58f),
        )
        val swap = corner == 1 || corner == 2
        return raw.map { (x0, y0, sig, w) ->
            var x = x0; var y = y0
            if (swap) { val t = x; x = y; y = t }
            when (corner) { 1 -> x = 100f - x; 2 -> y = 100f - y; 3 -> { x = 100f - x; y = 100f - y } }
            Blob(x, y, sig, w)
        }
    }

    /** The metaball field (sum of Gaussians, plate units) at each pixel centre. */
    private fun field(blobs: List<Blob>, size: Int): FloatArray {
        val out = FloatArray(size * size)
        val k = 100f / size
        for (b in blobs) {
            val inv = 1f / (2f * b.sig * b.sig)
            val reach = b.sig * 3.6f
            val xa = max(0, ((b.x - reach) / k).toInt()); val xb = min(size - 1, ((b.x + reach) / k).toInt() + 1)
            val ya = max(0, ((b.y - reach) / k).toInt()); val yb = min(size - 1, ((b.y + reach) / k).toInt() + 1)
            for (y in ya..yb) {
                val dy = (y + 0.5f) * k - b.y
                for (x in xa..xb) {
                    val dx = (x + 0.5f) * k - b.x
                    out[y * size + x] += b.w * exp(-(dx * dx + dy * dy) * inv)
                }
            }
        }
        return out
    }

    /** The anti-aliased region where [f] is above [lv]: signed distance in px from the field's slope. */
    private fun level(f: FloatArray, lv: Float, size: Int): FloatArray {
        val out = FloatArray(f.size)
        for (y in 0 until size) for (x in 0 until size) {
            val i = y * size + x
            val gx = (f[y * size + min(size - 1, x + 1)] - f[y * size + max(0, x - 1)]) / 2f
            val gy = (f[min(size - 1, y + 1) * size + x] - f[max(0, y - 1) * size + x]) / 2f
            val g = sqrt(gx * gx + gy * gy)
            val d = if (g > 1e-6f) (f[i] - lv) / g else if (f[i] > lv) 9f else -9f
            out[i] = (d + 0.5f).coerceIn(0f, 1f)
        }
        return out
    }

    // ------------------------------------------------------------------ tones (N1's build_tones, from any colour)

    private class Tones(val base: FloatArray, val light: FloatArray, val lighter: FloatArray, val deep: FloatArray, val mid: FloatArray)

    /** A colour's wave family: lighter and deeper shades of the same hue (dark plates: charcoal steps). */
    private fun tonesOf(c: FloatArray, dark: Boolean): Tones {
        val hsl = FloatArray(3)
        androidx.core.graphics.ColorUtils.colorToHSL(argb(c), hsl)
        fun at(dl: Float, ds: Float): FloatArray {
            val h = hsl.copyOf()
            h[2] = (if (dl >= 0) h[2] + (1f - h[2]) * dl else h[2] * (1f + dl)).coerceIn(0f, 1f)
            h[1] = (h[1] * ds).coerceIn(0f, 1f)
            return rgb(androidx.core.graphics.ColorUtils.HSLToColor(h))
        }
        return if (dark) Tones(c, at(0.24f, 1f), at(0.36f, 1f), at(-0.55f, 1f), at(0.12f, 1f))
        else Tones(c, at(0.30f, 1.02f), at(0.55f, 0.95f), at(-0.30f, 1.08f), at(0.15f, 1f))
    }

    private fun layerEnds(t: Tones, key: String, dark: Boolean): Pair<FloatArray, FloatArray> {
        val c = CONTRAST
        val black = floatArrayOf(0f, 0f, 0f)
        return if (dark) when (key) {
            "l1" -> mix(t.base, t.mid, min(1f, 0.95f * c)) to mix(t.base, t.deep, 0.25f)
            "l1b" -> mix(t.base, t.light, min(1f, 0.72f * c)) to mix(t.base, t.mid, 0.35f)
            "l2" -> mix(t.base, t.light, min(1f, 0.98f * c)) to mix(t.base, t.mid, 0.50f)
            "l3" -> mix(t.light, WHITE, 0.14f * c) to mix(t.base, t.light, 0.70f)
            "d1" -> mix(t.base, t.deep, 0.45f) to mix(t.deep, black, 0.6f)
            else -> mix(t.base, t.deep, 0.75f) to black
        } else when (key) {
            "l1" -> mix(t.base, t.light, min(1f, 0.64f * c)) to mix(t.base, t.light, 0.16f)
            "l1b" -> mix(t.base, t.light, min(1f, 0.48f * c)) to mix(t.base, t.deep, 0.14f)
            "l2" -> mix(t.base, t.lighter, min(1f, 0.56f * c)) to mix(t.base, t.light, 0.28f)
            "l3" -> mix(t.light, t.lighter, min(1f, 0.72f * c)) to mix(t.base, t.light, 0.46f)
            "d1" -> mix(t.base, t.deep, min(1f, 0.50f * c)) to mix(t.base, t.deep, min(1f, 0.90f * c))
            else -> mix(t.base, t.deep, min(1f, 0.74f * c)) to mix(t.deep, black, 0.18f)
        }
    }

    // ------------------------------------------------------------------ helpers

    private val WHITE = floatArrayOf(1f, 1f, 1f)
    private fun fa(x: Int, y: Int, sig: Int, w: Float) = floatArrayOf(x.toFloat(), y.toFloat(), sig.toFloat(), w)
    private fun uni(rng: java.util.Random, a: Float, b: Float) = a + (b - a) * rng.nextFloat()
    private fun rgb(c: Int) = floatArrayOf(((c shr 16) and 255) / 255f, ((c shr 8) and 255) / 255f, (c and 255) / 255f)
    private fun argb(c: FloatArray) = (0xFF shl 24) or (c255(c[0]) shl 16) or (c255(c[1]) shl 8) or c255(c[2])
    private fun c255(v: Float) = (v * 255f).roundToInt().coerceIn(0, 255)
    private fun mix(a: FloatArray, b: FloatArray, t: Float) = floatArrayOf(a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t)
    private fun average(cs: Array<FloatArray>): FloatArray {
        val o = FloatArray(3)
        for (c in cs) { o[0] += c[0]; o[1] += c[1]; o[2] += c[2] }
        return floatArrayOf(o[0] / cs.size, o[1] / cs.size, o[2] / cs.size)
    }

    /** HSV saturation and value scaled (N1's adjust_sat_val). */
    private fun satVal(c: FloatArray, sm: Float, vm: Float): FloatArray {
        val mx = max(c[0], max(c[1], c[2])); val mn = min(c[0], min(c[1], c[2]))
        if (mx < 1e-6f) return c
        val sat = (mx - mn) / mx
        val ns = (sat * sm).coerceIn(0f, 1f); val nv = (mx * vm).coerceIn(0f, 1f)
        val out = c.copyOf()
        if (sat > 1e-6f) { val f = ns / sat; for (k in 0..2) out[k] = mx - (mx - out[k]) * f }
        val sc = nv / mx
        for (k in 0..2) out[k] *= sc
        return out
    }

    /** [a] blurred by [sigma] px and moved by ([dx], [dy]) px (fractions spread over the two nearest pixels). */
    private fun shiftBlur(a: FloatArray, size: Int, dx: Float, dy: Float, sigma: Float): FloatArray {
        val b = Puffy.boxBlur(a, size, max(0.6f, sigma))
        val out = FloatArray(a.size)
        val ix = kotlin.math.floor(dx).toInt(); val fx = dx - ix
        val iy = kotlin.math.floor(dy).toInt(); val fy = dy - iy
        fun at(x: Int, y: Int) = if (x in 0 until size && y in 0 until size) b[y * size + x] else 0f
        for (y in 0 until size) for (x in 0 until size) {
            val sx = x - ix; val sy = y - iy
            out[y * size + x] = at(sx, sy) * (1 - fx) * (1 - fy) + at(sx - 1, sy) * fx * (1 - fy) +
                at(sx, sy - 1) * (1 - fx) * fy + at(sx - 1, sy - 1) * fx * fy
        }
        return out
    }

    /**
     * The light plate's four wave colours from the symbol's own (Chrome's red, yellow, green, blue), as pastels; a
     * one-colour symbol gets its hue and two neighbours, a colourless one soft blues and violets.
     */
    fun pastels(glyph: IntArray): IntArray {
        val weight = FloatArray(24); val r = FloatArray(24); val g = FloatArray(24); val b = FloatArray(24)
        val hsl = FloatArray(3)
        for (p in glyph) {
            val a = (p ushr 24) / 255f
            if (a < 0.5f) continue
            val c = rgb(p)
            val ch = max(c[0], max(c[1], c[2])) - min(c[0], min(c[1], c[2]))
            if (ch < 0.25f) continue
            androidx.core.graphics.ColorUtils.colorToHSL(p or 0xFF000000.toInt(), hsl)
            val k = (hsl[0] / 15f).toInt().coerceIn(0, 23)
            weight[k] += ch; r[k] += c[0] * ch; g[k] += c[1] * ch; b[k] += c[2] * ch
        }
        val total = weight.sum()
        val picks = ArrayList<Int>()
        for (k in weight.indices.sortedByDescending { weight[it] }) {
            if (weight[k] < total * 0.06f || picks.size == 4) break
            if (picks.any { val d = abs(it - k); min(d, 24 - d) < 2 }) continue
            picks += k
        }
        val cols = picks.map { k -> pastel(floatArrayOf(r[k] / weight[k], g[k] / weight[k], b[k] / weight[k]), 0f) }.toMutableList()
        if (cols.isEmpty()) return intArrayOf(0xFFA9C8FF.toInt(), 0xFFC6B8FF.toInt(), 0xFF9EE0F0.toInt(), 0xFFB8D4FF.toInt())
        val first = floatArrayOf(r[picks[0]] / weight[picks[0]], g[picks[0]] / weight[picks[0]], b[picks[0]] / weight[picks[0]])
        var step = 0
        while (cols.size < 4) { step++; cols += pastel(first, if (step % 2 == 1) 28f * ((step + 1) / 2) else -28f * (step / 2)) }
        return cols.toIntArray()
    }

    private fun pastel(c: FloatArray, hueShift: Float): Int {
        val hsl = FloatArray(3)
        androidx.core.graphics.ColorUtils.colorToHSL(argb(c), hsl)
        hsl[0] = (hsl[0] + hueShift + 360f) % 360f
        hsl[1] = hsl[1].coerceIn(0.6f, 0.95f)
        hsl[2] = 0.75f
        return androidx.core.graphics.ColorUtils.HSLToColor(hsl)
    }
}
