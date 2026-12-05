package com.oneuiclone.home.icons

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Icon theme › Puffy ([IconFactory.LOOK_PUFFY]): each app's symbol blown up into a glossy sticker in vivid colour,
 * with a light piping rim and fine dots, on near-black frosted glass with a 45° micro-dot mesh. A port of Neon's N1
 * "Reference Match" mockup (mockups/dark-glass-icons-2-mockups.html, mockups/dark-mesh/neon/render_neon.py), which
 * the user picked on 2026-11-30 from their own picture of X, Threads, Facebook and Gmail icons. Plain pixel maths on
 * [size]² arrays, so it runs wherever icons are made; lengths are fractions of the icon, as in the mockup.
 */
internal object Puffy {
    // ---- the glass (an overlay over the blurred wallpaper Home draws under the icon, IconView.plateGlass)
    /** How much of the glass the dark smoke hides; the mockup kept 28 % of the wallpaper, a little darker in the lights. */
    private const val SMOKE = 0.76f
    private val SMOKE_RGB = floatArrayOf(0.022f, 0.024f, 0.033f)
    /** The plate colour the smoke amounts to on its own: the Zoom In card starts from it ([IconFactory.lookPlate]). */
    const val PLATE = 0xFF0C0D11.toInt()
    /** The folder's container, the icons' smoke as one colour at [SMOKE] (Launcher.applyFolderStyle). */
    val FOLDER_TINT: Int = (0x06070A) or ((SMOKE * 255).roundToInt() shl 24)
    private const val TOP_SHEEN = 0.036f
    private const val BEVEL = 0.23f
    private const val EDGE_RIM = 0.88f
    private const val DOT_PITCH = 0.033f
    private const val PLATE_DOTS = 0.62f
    private const val PLATE_DOT_R = 0.29f
    // ---- the symbol
    /** The symbol's longest side on the plate, as in the mockup (bold symbols ~2/3 of the icon). */
    const val SYMBOL_SPAN = 0.64f
    /** Thin symbols are thickened a little first, then the piping rim goes round them. */
    private const val BOLD = 0.010f
    private const val RIM = 0.022f
    private const val RIM_STRENGTH = 0.94f
    private const val RIM_TINT = 0.22f
    private const val PUFF = 1.22f
    private const val SPEC_SHARP = 0.68f
    private const val SPEC_SHEEN = 0.18f
    private const val SYMBOL_DOTS = 0.38f
    private const val SYMBOL_DOT_R = 0.24f
    private const val SHADOW = 0.66f
    /** A black, grey or white symbol (T3, X, Threads, GitHub) takes the reference X's sweep: blue, violet, magenta, red. */
    private val SWEEP_POS = floatArrayOf(0f, 0.36f, 0.56f, 1f)
    private val SWEEP = arrayOf(rgb(0x21B8FF), rgb(0x6F6BFF), rgb(0xFF3FD2), rgb(0xFF1F3D))

    private val L1 = norm(-0.46f, -0.70f, 0.55f)
    private val H1 = norm(L1[0], L1[1], L1[2] + 1f)
    private val L2 = norm(0.42f, 0.58f, 0.70f)

    /**
     * The icon: [glyph] (the symbol in its colours, unpremultiplied ARGB, fitted to the plate) as a sticker, on the
     * smoked glass when [plate] (no plate: a folder preview, the symbol alone). [shape] is the icon shape's coverage
     * (0..1). [contour] = Icons › Icon contour (the glass's bevel and edge rim). Returns unpremultiplied ARGB.
     */
    fun render(glyph: IntArray, shape: FloatArray, size: Int, plate: Boolean, contour: Boolean): IntArray {
        val n = size * size
        val nf = size.toFloat()
        val s = nf / 150f
        // premultiplied layer stack over the glass
        val R = FloatArray(n); val G = FloatArray(n); val B = FloatArray(n); val A = FloatArray(n)
        fun over(i: Int, r: Float, g: Float, b: Float, a: Float) {
            if (a <= 0f) return
            val k = 1f - a
            R[i] = r * a + R[i] * k; G[i] = g * a + G[i] * k; B[i] = b * a + B[i] * k; A[i] = a + A[i] * k
        }
        val mid = (size - 1) / 2f
        if (plate) {
            val dEdge = edt(BooleanArray(n) { shape[it] < 0.5f }, size, size)
            for (y in 0 until size) for (x in 0 until size) {
                val i = y * size + x
                if (shape[i] <= 0f) continue
                val u = (x - mid) / (nf / 2f)
                val v = (y - mid) / (nf / 2f)
                val d = dEdge[i]
                over(i, SMOKE_RGB[0] / SMOKE, SMOKE_RGB[1] / SMOKE, SMOKE_RGB[2] / SMOKE, SMOKE)
                over(i, 0.92f, 0.95f, 1f, TOP_SHEEN * smooth(0.55f, -0.95f, v).pow(1.7f))
                val fall = exp(-d / (0.032f * nf))
                val top = (0.14f + 0.86f * smooth(0.18f, -0.92f, v)).coerceIn(0f, 1f)
                if (contour) {
                    val corner = smooth(0.55f, 0.98f, abs(u)) * smooth(0.30f, -0.45f, v) * 0.24f
                    over(i, 0.95f, 0.97f, 1f, (fall * (top + corner) * BEVEL).coerceAtMost(1f))
                    val rimOuter = exp(-d / (0.0085f * nf))
                    val rim = smooth(0.15f, -0.85f, v) * 0.30f + 0.06f + smooth(0.45f, 0.96f, v) * 0.15f
                    over(i, 0.96f, 0.98f, 1f, (rimOuter * rim * EDGE_RIM).coerceAtMost(1f))
                }
                val pitch = DOT_PITCH * nf
                val hole = diagDot(x - mid, y - mid, pitch, PLATE_DOT_R, 0f)
                val lip = diagDot(x - mid, y - mid, pitch, PLATE_DOT_R * 0.9f, -0.16f * pitch) * (1f - hole)
                val mesh = smooth(0.010f * nf, 0.028f * nf, d)
                val vis = (0.28f + 0.62f * smooth(0.95f, -0.65f, v) + 0.70f * fall * top) * mesh
                over(i, 0f, 0f, 0f, PLATE_DOTS * 0.46f * hole * mesh)
                over(i, 0.94f, 0.96f, 1f, (PLATE_DOTS * 0.045f * lip * vis).coerceAtMost(1f))
                over(i, 0f, 0f, 0f, exp(-d / (0.045f * nf)) * smooth(0.25f, 0.95f, v) * 0.20f)
            }
        }
        val st = sticker(glyph, size) ?: return toArgb(R, G, B, A)
        // the sticker's shadow on the glass: a tight one and a broad one, down and a little right
        val sa = st.alpha
        val tight = boxBlur(shift(sa, size, (0.6f * s).roundToInt(), max(1, (1.6f * s).roundToInt())), size, max(1f, 1.8f * s))
        val broad = boxBlur(shift(sa, size, max(1, (1.4f * s).roundToInt()), max(2, (4.2f * s).roundToInt())), size, max(1.5f, 4.6f * s))
        for (i in 0 until n) {
            val sh = ((tight[i] * 0.65f + broad[i] * 0.45f).coerceIn(0f, 1f)) * SHADOW * (1f - sa[i])
            if (plate) over(i, 0f, 0f, 0f, sh * shape[i]) else over(i, 0f, 0f, 0f, sh * 0.6f)
            over(i, st.r[i], st.g[i], st.b[i], sa[i])
        }
        return toArgb(R, G, B, A)
    }

    private class Sticker(val r: FloatArray, val g: FloatArray, val b: FloatArray, val alpha: FloatArray)

    /** The shaded sticker (unpremultiplied colour + coverage), or null when [glyph] is empty. */
    private fun sticker(glyph: IntArray, size: Int): Sticker? {
        val n = size * size
        val nf = size.toFloat()
        val a = FloatArray(n) { (glyph[it] ushr 24) / 255f }
        val solid = BooleanArray(n) { a[it] > 0.5f }
        if (solid.none { it }) return null
        // ---- colour: the symbol's own, livelier; a neutral symbol takes the sweep
        val cr = FloatArray(n); val cg = FloatArray(n); val cb = FloatArray(n)
        var neutralW = 0f; var allW = 0f; var lumSum = 0f
        for (i in 0 until n) {
            val p = glyph[i]
            cr[i] = ((p shr 16) and 255) / 255f; cg[i] = ((p shr 8) and 255) / 255f; cb[i] = (p and 255) / 255f
            val w = a[i]
            if (w > 0.5f) {
                allW += w
                if (chroma(cr[i], cg[i], cb[i]) < 0.12f) neutralW += w
                lumSum += w * lum(cr[i], cg[i], cb[i])
            }
        }
        val neutralSymbol = allW > 0f && neutralW / allW > 0.6f
        val lightSymbol = allW > 0f && lumSum / allW > 0.6f
        val mid = (size - 1) / 2f
        for (y in 0 until size) for (x in 0 until size) {
            val i = y * size + x
            if (a[i] <= 0f) continue
            val t = ((x + y) / (2f * nf)).coerceIn(0f, 1f)
            var r = cr[i]; var g = cg[i]; var b = cb[i]
            val ch = chroma(r, g, b)
            val l = lum(r, g, b)
            if (neutralSymbol && ch < 0.2f) {
                // the reference X: the sweep, white toward the lower left; white details stay light
                val sw = sweep(t)
                val dx = x / nf - 0.12f; val dy = y / nf - 0.88f
                val wl = ((1f - sqrt(dx * dx + dy * dy) / 0.5f).coerceIn(0f, 1f)).pow(1.5f) * 0.75f
                val keepWhite = if (lightSymbol) 0f else (l * l * 0.85f)
                val k = max(wl, keepWhite)
                r = sw[0] + (1f - sw[0]) * k; g = sw[1] + (1f - sw[1]) * k; b = sw[2] + (1f - sw[2]) * k
            } else {
                // livelier: a little more colour, lighter toward the top left, as a gradient across it
                val gr = l + (r - l) * 1.15f; val gg = l + (g - l) * 1.15f; val gb = l + (b - l) * 1.15f
                val lift = 0.10f * (1f - t) * (1f - t) - 0.04f * t
                r = gr + lift; g = gg + lift; b = gb + lift
            }
            cr[i] = r.coerceIn(0f, 1f); cg[i] = g.coerceIn(0f, 1f); cb[i] = b.coerceIn(0f, 1f)
        }
        // ---- shape: thickened, then the rim round it
        val bold = BOLD * nf
        val rimW = RIM * nf
        val near = IntArray(n)
        val dOut = edt(solid, size, size, near)
        val body = FloatArray(n) { max(a[it], smooth(bold + 0.7f, bold - 0.7f, dOut[it])) }
        val st = FloatArray(n) { max(body[it], smooth(bold + rimW + 0.7f, bold + rimW - 0.7f, dOut[it])) }
        // colour carried out from the nearest solid pixel into the new edge
        for (i in 0 until n) if (!solid[i] && st[i] > 0f) { val j = near[i]; cr[i] = cr[j]; cg[i] = cg[j]; cb[i] = cb[j] }
        // ---- height: a full rounded dome across each stroke, swelling where strokes are wide
        val dIn = edt(BooleanArray(n) { st[it] < 0.5f }, size, size)
        val rMin = 0.036f * nf; val rMax = 0.145f * nf
        val dsub = FloatArray(n) { if (st[it] >= 0.5f) max(0f, dIn[it] - 0.5f + st[it]) else 0.5f * st[it] }
        var rl = maxFilter(dIn, size, max(3, (0.065f * nf).roundToInt()))
        rl = boxBlur(rl, size, 0.040f * nf)
        val h = FloatArray(n)
        for (i in 0 until n) {
            if (st[i] <= 0f) continue
            val r = rl[i].coerceIn(rMin, rMax)
            val u = (dsub[i] / r).coerceIn(0f, 1f)
            val tube = r * (2f * u - u * u).coerceIn(0f, 1f).pow(0.56f)
            val glob = min(dsub[i], rMax * 1.5f).pow(0.68f) * rMax.pow(0.32f)
            h[i] = 0.68f * tube + 0.32f * glob
        }
        val hb = boxBlur(h, size, max(0.8f, 0.016f * nf))
        for (i in 0 until n) hb[i] *= smooth(0f, 0.45f, st[i])
        // ---- shading
        val outR = FloatArray(n); val outG = FloatArray(n); val outB = FloatArray(n)
        val pitch = DOT_PITCH * nf
        for (y in 0 until size) for (x in 0 until size) {
            val i = y * size + x
            if (st[i] <= 0f) continue
            val gx = (hb[y * size + min(size - 1, x + 1)] - hb[y * size + max(0, x - 1)]) / 2f
            val gy = (hb[min(size - 1, y + 1) * size + x] - hb[max(0, y - 1) * size + x]) / 2f
            var nx = -gx * PUFF; var ny = -gy * PUFF; var nz = 1f
            val il = 1f / sqrt(nx * nx + ny * ny + nz * nz)
            nx *= il; ny *= il; nz *= il
            val ndl1 = (nx * L1[0] + ny * L1[1] + nz * L1[2]).coerceIn(0f, 1f)
            val ndh1 = (nx * H1[0] + ny * H1[1] + nz * H1[2]).coerceIn(0f, 1f)
            val ndl2 = (nx * L2[0] + ny * L2[1] + nz * L2[2]).coerceIn(0f, 1f)
            val c = floatArrayOf(cr[i], cg[i], cb[i])
            val surf = FloatArray(3)
            for (k in 0..2) {
                val deep = max(c[k], 1e-4f).pow(1.38f) * 0.78f
                val lit = (c[k] * 1.06f + 0.03f).coerceAtMost(1f)
                surf[k] = deep * (1f - ndl1) + lit * ndl1 + c[k] * 0.14f * ndl2.pow(2.2f) * (1f - ndl1)
            }
            val sheen = SPEC_SHEEN * ndh1.pow(9f)
            val sharp = SPEC_SHARP * (0.34f * smooth(0.90f, 0.985f, ndh1) + 0.48f * ndh1.pow(34f))
            val fres = (1f - nz.coerceIn(0f, 1f)).pow(2.2f)
            val glaze = fres * smooth(0.05f, 0.88f, -ny * 0.72f - nx * 0.50f) * 0.28f
            val spec = (sheen + sharp + glaze).coerceIn(0f, 1.05f)
            val d = dsub[i]
            // the dots, in the colour's midtones (not on the rim or under the shine)
            val inBody = smooth(rimW * 0.90f, rimW * 1.95f, d)
            val dm = diagDot(x - mid, y - mid, pitch, SYMBOL_DOT_R, 0f) * inBody * (1f - (spec * 1.25f).coerceIn(0f, 1f)) * SYMBOL_DOTS
            for (k in 0..2) {
                val dotC = max(surf[k], 1e-4f).pow(1.65f) * 0.48f
                surf[k] = surf[k] * (1f - dm) + dotC * dm + spec
            }
            // a faint groove just inside the rim, then the rim itself
            val groove = smooth(rimW * 0.85f, rimW * 1.35f, d) * smooth(rimW * 2.4f, rimW * 1.35f, d)
            val rimM = smooth(rimW * 1.28f, rimW * 0.58f, d) * smooth(0f, 0.35f, st[i]) * RIM_STRENGTH
            val rimLit = 0.88f + 0.12f * (-ny * 0.6f - nx * 0.4f).coerceIn(-0.3f, 1f)
            for (k in 0..2) {
                var v = surf[k] * (1f - 0.14f * groove * (1f - spec.coerceIn(0f, 1f)))
                val rc = (((1f - RIM_TINT) + RIM_TINT * c[k]) * rimLit).coerceIn(0f, 1f)
                v = v * (1f - rimM) + rc * rimM
                surf[k] = v.coerceIn(0f, 1f)
            }
            outR[i] = surf[0]; outG[i] = surf[1]; outB[i] = surf[2]
        }
        return Sticker(outR, outG, outB, st)
    }

    // ------------------------------------------------------------------ helpers

    private fun toArgb(R: FloatArray, G: FloatArray, B: FloatArray, A: FloatArray): IntArray = IntArray(R.size) { i ->
        val a = A[i]
        if (a <= 0.002f) 0 else {
            val ai = (a * 255f).roundToInt().coerceIn(0, 255)
            fun c(v: Float) = (v / a * 255f).roundToInt().coerceIn(0, 255)
            (ai shl 24) or (c(R[i]) shl 16) or (c(G[i]) shl 8) or c(B[i])
        }
    }

    /** A dot of a 45° lattice (pitch [p], radius [rf]·p) at the point (x, y) from the centre, anti-aliased. */
    private fun diagDot(x: Float, y: Float, p: Float, rf: Float, shift: Float): Float {
        val q = max(2f, p)
        val u = (x + y) * 0.70710677f + shift
        val v = (x - y) * 0.70710677f + shift
        val du = pmod(u + 0.5f * q, q) - 0.5f * q
        val dv = pmod(v + 0.5f * q, q) - 0.5f * q
        val r = sqrt(du * du + dv * dv)
        val rad = rf * q
        return smooth(rad + 0.65f, rad - 0.65f, r)
    }

    private fun pmod(a: Float, m: Float) = a - m * floor(a / m)

    private fun sweep(t: Float): FloatArray {
        var k = 0
        while (k < SWEEP_POS.size - 2 && t > SWEEP_POS[k + 1]) k++
        val f = ((t - SWEEP_POS[k]) / (SWEEP_POS[k + 1] - SWEEP_POS[k])).coerceIn(0f, 1f)
        val a = SWEEP[k]; val b = SWEEP[k + 1]
        return floatArrayOf(a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f, a[2] + (b[2] - a[2]) * f)
    }

    private fun rgb(c: Int) = floatArrayOf(((c shr 16) and 255) / 255f, ((c shr 8) and 255) / 255f, (c and 255) / 255f)
    private fun norm(x: Float, y: Float, z: Float): FloatArray { val l = sqrt(x * x + y * y + z * z); return floatArrayOf(x / l, y / l, z / l) }
    private fun chroma(r: Float, g: Float, b: Float) = max(r, max(g, b)) - min(r, min(g, b))
    private fun lum(r: Float, g: Float, b: Float) = 0.2126f * r + 0.7152f * g + 0.0722f * b

    fun smooth(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** [a] moved by (dx, dy) px, zeros coming in. */
    private fun shift(a: FloatArray, size: Int, dx: Int, dy: Int): FloatArray {
        val out = FloatArray(a.size)
        for (y in 0 until size) {
            val sy = y - dy
            if (sy < 0 || sy >= size) continue
            for (x in 0 until size) {
                val sx = x - dx
                if (sx in 0 until size) out[y * size + x] = a[sy * size + sx]
            }
        }
        return out
    }

    /** ~Gaussian blur of [sigma] px: three box passes each way. */
    internal fun boxBlur(src: FloatArray, size: Int, sigma: Float): FloatArray {
        val r = max(1, (sigma * 0.85f).roundToInt())
        var a = src.copyOf()
        val tmp = FloatArray(a.size)
        repeat(3) {
            boxPass(a, tmp, size, r, horizontal = true)
            boxPass(tmp, a, size, r, horizontal = false)
        }
        return a
    }

    private fun boxPass(src: FloatArray, dst: FloatArray, size: Int, r: Int, horizontal: Boolean) {
        val w = 2 * r + 1
        for (line in 0 until size) {
            fun at(k: Int): Float { val kk = k.coerceIn(0, size - 1); return if (horizontal) src[line * size + kk] else src[kk * size + line] }
            var sum = 0f
            for (k in -r..r) sum += at(k)
            for (k in 0 until size) {
                if (horizontal) dst[line * size + k] = sum / w else dst[k * size + line] = sum / w
                sum += at(k + r + 1) - at(k - r)
            }
        }
    }

    /** Max over a (2r+1)² square, separable. */
    private fun maxFilter(src: FloatArray, size: Int, r: Int): FloatArray {
        val tmp = FloatArray(src.size)
        val out = FloatArray(src.size)
        for (y in 0 until size) for (x in 0 until size) {
            var m = 0f
            for (k in max(0, x - r)..min(size - 1, x + r)) m = max(m, src[y * size + k])
            tmp[y * size + x] = m
        }
        for (x in 0 until size) for (y in 0 until size) {
            var m = 0f
            for (k in max(0, y - r)..min(size - 1, y + r)) m = max(m, tmp[k * size + x])
            out[y * size + x] = m
        }
        return out
    }

    /**
     * Exact Euclidean distance from each pixel to the nearest [feature] pixel (Felzenszwalb & Huttenlocher), 0 on
     * features. [nearest], when given, gets that feature pixel's index.
     */
    fun edt(feature: BooleanArray, w: Int, h: Int, nearest: IntArray? = null): FloatArray {
        // doubles: an "infinite" site must not swamp the small squared distances beside it
        val inf = 1e10
        val n = max(w, h)
        val f = DoubleArray(n); val d = DoubleArray(n); val v = IntArray(n); val z = DoubleArray(n + 1); val arg = IntArray(n)
        // rows: squared distance along x, and the column it came from
        val rowD = DoubleArray(w * h)
        val rowX = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) f[x] = if (feature[y * w + x]) 0.0 else inf
            dt1(f, w, d, v, z, arg)
            for (x in 0 until w) { rowD[y * w + x] = d[x]; rowX[y * w + x] = arg[x] }
        }
        val out = FloatArray(w * h)
        for (x in 0 until w) {
            for (y in 0 until h) f[y] = rowD[y * w + x]
            dt1(f, h, d, v, z, arg)
            for (y in 0 until h) {
                out[y * w + x] = kotlin.math.sqrt(min(d[y], inf)).toFloat()
                if (nearest != null) { val yy = arg[y]; nearest[y * w + x] = yy * w + rowX[yy * w + x] }
            }
        }
        return out
    }

    /** 1-D squared distance transform of [f] (lower envelope of parabolas); [arg] = the site each point took. */
    private fun dt1(f: DoubleArray, n: Int, d: DoubleArray, v: IntArray, z: DoubleArray, arg: IntArray) {
        var k = 0
        v[0] = 0; z[0] = Double.NEGATIVE_INFINITY; z[1] = Double.POSITIVE_INFINITY
        for (q in 1 until n) {
            var s = ((f[q] + q.toDouble() * q) - (f[v[k]] + v[k].toDouble() * v[k])) / (2.0 * q - 2.0 * v[k])
            while (s <= z[k]) {
                k--
                s = ((f[q] + q.toDouble() * q) - (f[v[k]] + v[k].toDouble() * v[k])) / (2.0 * q - 2.0 * v[k])
            }
            k++
            v[k] = q; z[k] = s; z[k + 1] = Double.POSITIVE_INFINITY
        }
        k = 0
        for (q in 0 until n) {
            while (z[k + 1] < q) k++
            val p = v[k]
            d[q] = (q - p).toDouble() * (q - p) + f[p]
            arg[q] = p
        }
    }
}
