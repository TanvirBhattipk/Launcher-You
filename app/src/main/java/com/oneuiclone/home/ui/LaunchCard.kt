package com.oneuiclone.home.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import com.oneuiclone.home.motion.Easing
import kotlin.math.PI
import kotlin.math.sin

/**
 * Zoom In open (iOS-style): the tapped icon grows into a card in the app's splash colour, its icon growing into
 * the splash's 160 dp circle, over a dim of Home. The card aims at [endScale] of the screen (past its edges) so it
 * covers the screen well before the spring settles. It ends on what Android's starting window shows, so the
 * system's crossfade to the app lands on a near-identical frame.
 */
class LaunchCard(context: Context) : View(context) {
    /** The icon on screen when tapped, in this view's coordinates. */
    val from = RectF()
    var color = Color.WHITE
    /**
     * The card's opacity at the start, below 1 for a see-through (glass) icon or a plateless (Minimal) one: the card
     * turns solid over the first part of the grow, so it reads as the icon itself opening rather than a card drawn
     * behind it.
     */
    var fromAlpha = 1f
    /**
     * A dark, Dot, Prism or Stencil icon's plate colour (Icon theme › Dark, Dot, Prism, Stencil): the card grows in it for the first [DARK_HOLD] of the way,
     * light or dark mode alike, then turns into [color]; the full icon waits until then too. Null: [color] throughout.
     */
    var fromColor: Int? = null
    /** As drawn on Home (themed when theme icons are on). */
    var icon: Bitmap? = null
    /** The app's own icon at full resolution; arrives a few frames in and fades in over [icon]. */
    var splashIcon: Drawable? = null
        set(v) { field = v; splashIconAt = android.os.SystemClock.uptimeMillis(); invalidate() }
    private var splashIconAt = 0L
    var startRadius = 0f
    /**
     * An icon shape (IconShape) other than the squircle the card's rounded rectangle approximates: the card is
     * clipped to it, growing out from the icon, until it holds the whole card ([SHAPE_GONE] of the way).
     */
    var fromShape: String? = null
    var endRadius = 0f
    var splashIconPx = 0f
    /** Fraction of the screen the card grows to, centred (above 1: past the edges). */
    var endScale = 1f
    /** The icon's size at the start; below 0, the size of [from] (an icon grows from itself). */
    var fromIconPx = -1f
    /**
     * Opening from a widget: the card and the icon fade in as the card grows out of the widget's shape, so the
     * widget (zooming with Home underneath) turns into the card.
     */
    var fadeIn = false

    /**
     * The open was interrupted (Home came back before the app covered it): the card is shrinking back into its icon,
     * the full icon fading back into Home's on the way, and taps go through to Home again.
     */
    var retracting = false

    /**
     * Glass Unfold (0.302, mockup 4): [progress] runs linearly 0 → 1 over [UNFOLD_MS]; the first [UNFOLD_DIP] is a
     * weighted keycap press, then the card unfolds with 3D perspective tilt, frosted rim and a diagonal specular glint.
     */
    var unfold = false

    /** Spring progress 0 → 1 (may overshoot a little), or linear 0 → 1 when [unfold] is true. */
    var progress = 0f
        set(v) { field = v; invalidate() }

    /** Whether the card is light enough to want dark status / navigation bar icons. */
    val isLight get() = Color.luminance(color) > 0.5f

    private val dimPaint = Paint().apply { color = Color.BLACK }
    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val iconPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shaped = com.oneuiclone.home.icons.ShapedIcon()
    private val camera = Camera()
    private val camMatrix = Matrix()
    private val unfoldSpring = Easing.spring(310f, 0.85f, 440L)
    private val rect = RectF()
    private val shadowRect = RectF()
    private val iconRect = RectF()
    private val iconBounds = Rect()
    private val clip = Path()
    private val cardClip = Path()
    private val shapeClip = Path()
    private var sheenWidth = 0f

    override fun onDraw(canvas: Canvas) {
        if (unfold) { drawUnfold(canvas); return }
        val p = progress
        val pc = p.coerceIn(0f, 1f)
        dimPaint.alpha = (DIM * pc * 255).toInt()
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)

        val ex = width * (1f - endScale) / 2f
        val ey = height * (1f - endScale) / 2f
        rect.set(lerp(from.left, ex, p), lerp(from.top, ey, p), lerp(from.right, width - ex, p), lerp(from.bottom, height - ey, p))
        val r = lerp(startRadius, endRadius, pc)
        val dark = fromColor
        val c = if (dark == null) color else androidx.core.graphics.ColorUtils.blendARGB(dark, color,
            ((pc - DARK_HOLD) / DARK_TURN).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) })
        cardPaint.color = c
        val shown = if (fadeIn) (pc / FADE_IN).coerceAtMost(1f) else 1f
        val solid = lerp(fromAlpha, 1f, (pc / FROM_ALPHA_GONE).coerceAtMost(1f))
        cardPaint.alpha = (Color.alpha(c) * shown * solid).toInt()
        val shape = fromShape?.takeIf { pc < SHAPE_GONE }
        if (shape != null) {
            val size = lerp(from.width(), com.oneuiclone.home.icons.IconShape.cover(rect.width(), rect.height()), pc / SHAPE_GONE)
            com.oneuiclone.home.icons.IconShape.path(shapeClip, rect.centerX(), rect.centerY(), size, shape)
            canvas.save()
            canvas.clipPath(shapeClip)
        }
        canvas.drawRoundRect(rect, r, r, cardPaint)
        if (shape != null) canvas.restore()

        // the icon stays centred in the card, growing from its Home size into the splash circle
        val size = lerp(if (fromIconPx < 0f) from.width() else fromIconPx, splashIconPx, pc)
        iconRect.set(rect.centerX() - size / 2f, rect.centerY() - size / 2f, rect.centerX() + size / 2f, rect.centerY() + size / 2f)
        val ir = lerp(ICON_RADIUS, 0.5f, (pc * 1.6f).coerceAtMost(1f)) * size
        clip.rewind()
        clip.addRoundRect(iconRect, ir, ir, Path.Direction.CW)
        if (shown < 1f) canvas.saveLayerAlpha(iconRect, (shown * 255).toInt()) else canvas.save()
        val big = splashIcon
        // a dark icon stays itself while the card is still dark; the full icon fades in from then
        if (dark != null && pc < DARK_HOLD && big != null) splashIconAt = android.os.SystemClock.uptimeMillis()
        var bigAlpha = if (big == null) 0f else ((android.os.SystemClock.uptimeMillis() - splashIconAt) / SWAP_MS.toFloat()).coerceIn(0f, 1f)
        if (retracting) bigAlpha = minOf(bigAlpha, ((pc - RETRACT_ICON_GONE) / RETRACT_ICON_TURN).coerceIn(0f, 1f))
        // the Home icon keeps its own squircle: the clip would cut through its light rim (stark on a dark themed
        // plate), leaving a stray arc along the top. It changes shape by fading into the full icon instead.
        icon?.let {
            iconPaint.alpha = ((1f - bigAlpha) * 255).toInt()
            if (iconPaint.alpha > 0) shaped.draw(canvas, it, iconRect, iconPaint)
        }
        canvas.clipPath(clip)
        if (big != null && bigAlpha > 0f) {
            if (bigAlpha < 1f) canvas.saveLayerAlpha(iconRect, (bigAlpha * 255).toInt())
            if (big is AdaptiveIconDrawable) {
                // the layers without the system mask (a circle on Pixel): the card's own clip shapes the icon. The
                // mask covers the middle 72 of 108 units, so the layers reach a quarter of the size past each side.
                val out = iconRect.width() / 4f
                iconBounds.set((iconRect.left - out).toInt(), (iconRect.top - out).toInt(), (iconRect.right + out).toInt(), (iconRect.bottom + out).toInt())
                big.background?.let { it.bounds = iconBounds; it.draw(canvas) }
                big.foreground?.let { it.bounds = iconBounds; it.draw(canvas) }
            } else {
                iconRect.roundOut(iconBounds)
                big.bounds = iconBounds
                big.draw(canvas)
            }
            if (bigAlpha < 1f) { canvas.restore(); postInvalidateOnAnimation() }
        }
        canvas.restore()
    }

    /**
     * Glass Unfold (0.302, mockup 4): weighted keycap dip → 3D perspective card rise with dynamic elevation shadow,
     * frosted edge rim, and a diagonal specular glint sweeping across the tilting face as it levels flat.
     */
    private fun drawUnfold(canvas: Canvas) {
        val t = progress.coerceIn(0f, 1f)
        val density = resources.displayMetrics.density
        val side = ((from.centerX() - width / 2f) / (width / 2f).coerceAtLeast(1f)).coerceIn(-1f, 1f)

        // Phase 1: weighted keycap dip (first 60 ms on open, skipped when retracting)
        if (!retracting && t < UNFOLD_DIP) {
            val d = smoothstep(t / UNFOLD_DIP)
            rect.set(from)
            val sc = lerp(1f, 0.89f, d)
            applyCamera(canvas, rect.centerX(), rect.centerY(), -10f * d, 6f * side * d, sc)
            drawIconOnly(canvas, rect, 0f, 1f)
            canvas.restore()
            return
        }

        // Phase 2: 3D perspective rise & unfold
        val u = if (retracting) t else ((t - UNFOLD_DIP) / (1f - UNFOLD_DIP)).coerceIn(0f, 1f)
        val p = if (retracting) u else unfoldSpring.getInterpolation(u)
        val pc = p.coerceIn(0f, 1f)

        // Dim scrim over receding Home plane
        dimPaint.alpha = (UNFOLD_DIM * smoothstep((u / 0.78f).coerceIn(0f, 1f)) * 255).toInt()
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)

        val ex = width * (1f - endScale) / 2f
        val ey = height * (1f - endScale) / 2f
        rect.set(lerp(from.left, ex, p), lerp(from.top, ey, p), lerp(from.right, width - ex, p), lerp(from.bottom, height - ey, p))
        val r = lerp(startRadius, endRadius, smoothstep(pc))

        // 3D perspective tilt peaking mid-flight and leveling flat at full screen
        val tiltU = (u / 0.82f).coerceIn(0f, 1f)
        val tiltEnv = (sin(tiltU * PI) * (1.0 - 0.35 * tiltU)).toFloat().coerceAtLeast(0f)
        val rx = (if (retracting) -9f else 14f) * tiltEnv
        val ry = (if (retracting) 10f else -14f) * side * tiltEnv
        applyCamera(canvas, rect.centerX(), rect.centerY(), rx, ry, 1f)

        // Dynamic soft elevation shadow widening with 3D lift
        if (tiltEnv > 0.01f) {
            val lift = (8f + 26f * tiltEnv) * density
            val spread = (4f + 16f * tiltEnv) * density
            shadowRect.set(rect.left - spread * 0.45f, rect.top + lift * 0.35f, rect.right + spread * 0.45f, rect.bottom + lift)
            shadowPaint.alpha = (54f * tiltEnv).toInt()
            canvas.drawRoundRect(shadowRect, r + spread * 0.3f, r + spread * 0.3f, shadowPaint)
            shadowRect.set(rect.left - spread * 0.18f, rect.top + lift * 0.18f, rect.right + spread * 0.18f, rect.bottom + lift * 0.55f)
            shadowPaint.alpha = (66f * tiltEnv).toInt()
            canvas.drawRoundRect(shadowRect, r + spread * 0.15f, r + spread * 0.15f, shadowPaint)
        }

        // Card fill (honours dark/themed/glass plates and custom icon shapes)
        val dark = fromColor
        val c = if (dark == null) color else androidx.core.graphics.ColorUtils.blendARGB(dark, color,
            ((pc - DARK_HOLD) / DARK_TURN).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) })
        cardPaint.color = c
        val shown = if (fadeIn) (pc / FADE_IN).coerceAtMost(1f) else 1f
        val surfaceIn = smoothstep((u / 0.36f).coerceIn(0f, 1f))
        val solid = lerp(fromAlpha, 1f, (pc / FROM_ALPHA_GONE).coerceAtMost(1f))
        cardPaint.alpha = (Color.alpha(c) * shown * solid * (if (fadeIn) 1f else lerp(0.15f, 1f, surfaceIn))).toInt()
        val shape = fromShape?.takeIf { pc < SHAPE_GONE }
        if (shape != null) {
            val size = lerp(from.width(), com.oneuiclone.home.icons.IconShape.cover(rect.width(), rect.height()), pc / SHAPE_GONE)
            com.oneuiclone.home.icons.IconShape.path(shapeClip, rect.centerX(), rect.centerY(), size, shape)
            canvas.save()
            canvas.clipPath(shapeClip)
        }
        canvas.drawRoundRect(rect, r, r, cardPaint)
        if (shape != null) canvas.restore()

        // Diagonal specular sheen sweeping across the tilting glass face
        if (!retracting && u > 0.04f && u < 0.88f) {
            val su = Easing.STANDARD.getInterpolation(((u - 0.04f) / 0.84f).coerceIn(0f, 1f))
            val sheenAlpha = (sin(su * PI).toFloat() * (if (isLight) 0.78f else 0.30f)).coerceIn(0f, 1f)
            if (sheenAlpha > 0.01f) {
                val bandW = rect.width().coerceAtLeast(from.width()) * 0.65f
                if (kotlin.math.abs(bandW - sheenWidth) > 8f) {
                    sheenWidth = bandW
                    sheenPaint.shader = LinearGradient(-bandW / 2f, 0f, bandW / 2f, 0f,
                        intArrayOf(0x00FFFFFF, 0xFFFFFFFF.toInt(), 0x00FFFFFF), null, Shader.TileMode.CLAMP)
                }
                cardClip.rewind()
                cardClip.addRoundRect(rect, r, r, Path.Direction.CW)
                canvas.save()
                canvas.clipPath(cardClip)
                val travel = lerp(-rect.width() * 0.75f, rect.width() * 0.75f, su)
                canvas.translate(rect.centerX() + travel, rect.centerY() + travel * 0.35f)
                canvas.rotate(28f)
                sheenPaint.alpha = (sheenAlpha * 255).toInt()
                val bandH = kotlin.math.hypot(rect.width(), rect.height()) * 1.2f
                canvas.drawRect(-bandW / 2f, -bandH / 2f, bandW / 2f, bandH / 2f, sheenPaint)
                canvas.restore()
            }
        }

        // Crisp frosted glass border rim while card is elevated
        val borderVis = smoothstep((u / 0.14f).coerceIn(0f, 1f)) * (1f - smoothstep(((u - 0.72f) / 0.24f).coerceIn(0f, 1f)))
        if (borderVis > 0.01f) {
            borderPaint.strokeWidth = 1.5f * density
            borderPaint.color = Color.argb((148f * borderVis).toInt(), 255, 255, 255)
            canvas.drawRoundRect(rect, r, r, borderPaint)
        }

        // Centered icon morphing from Home size into splash circle
        val size = lerp(if (fromIconPx < 0f) from.width() else fromIconPx, splashIconPx, pc)
        iconRect.set(rect.centerX() - size / 2f, rect.centerY() - size / 2f, rect.centerX() + size / 2f, rect.centerY() + size / 2f)
        drawIconOnly(canvas, iconRect, pc, shown)
        canvas.restore()
    }

    private fun applyCamera(canvas: Canvas, cx: Float, cy: Float, rx: Float, ry: Float, scale: Float) {
        canvas.save()
        camera.save()
        camera.setLocation(0f, 0f, -12f * (width / 450f).coerceAtLeast(1f))
        camera.rotateX(rx)
        camera.rotateY(ry)
        camera.getMatrix(camMatrix)
        camera.restore()
        camMatrix.preTranslate(-cx, -cy)
        camMatrix.postScale(scale, scale)
        camMatrix.postTranslate(cx, cy)
        canvas.concat(camMatrix)
    }

    private fun drawIconOnly(canvas: Canvas, bounds: RectF, pc: Float, shown: Float) {
        val ir = lerp(ICON_RADIUS, 0.5f, (pc * 1.6f).coerceAtMost(1f)) * bounds.width()
        clip.rewind()
        clip.addRoundRect(bounds, ir, ir, Path.Direction.CW)
        if (shown < 1f) canvas.saveLayerAlpha(bounds, (shown * 255).toInt()) else canvas.save()
        val big = splashIcon
        if (fromColor != null && pc < DARK_HOLD && big != null) splashIconAt = android.os.SystemClock.uptimeMillis()
        var bigAlpha = if (big == null) 0f else ((android.os.SystemClock.uptimeMillis() - splashIconAt) / SWAP_MS.toFloat()).coerceIn(0f, 1f)
        if (retracting) bigAlpha = minOf(bigAlpha, ((pc - RETRACT_ICON_GONE) / RETRACT_ICON_TURN).coerceIn(0f, 1f))
        icon?.let {
            iconPaint.alpha = ((1f - bigAlpha) * 255).toInt()
            if (iconPaint.alpha > 0) shaped.draw(canvas, it, bounds, iconPaint)
        }
        canvas.clipPath(clip)
        if (big != null && bigAlpha > 0f) {
            if (bigAlpha < 1f) canvas.saveLayerAlpha(bounds, (bigAlpha * 255).toInt())
            if (big is AdaptiveIconDrawable) {
                val out = bounds.width() / 4f
                iconBounds.set((bounds.left - out).toInt(), (bounds.top - out).toInt(), (bounds.right + out).toInt(), (bounds.bottom + out).toInt())
                big.background?.let { it.bounds = iconBounds; it.draw(canvas) }
                big.foreground?.let { it.bounds = iconBounds; it.draw(canvas) }
            } else {
                bounds.roundOut(iconBounds)
                big.bounds = iconBounds
                big.draw(canvas)
            }
            if (bigAlpha < 1f) { canvas.restore(); postInvalidateOnAnimation() }
        }
        canvas.restore()
    }

    private fun smoothstep(v: Float): Float {
        val c = v.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    /** Covers Home until it's gone: taps mustn't reach the icons underneath (they may again once it's shrinking back). */
    override fun onTouchEvent(event: MotionEvent) = !retracting

    private fun lerp(a: Float, b: Float, f: Float) = a + (b - a) * f

    companion object {
        /** How much Home darkens behind the card. */
        const val DIM = 0.25f
        /** Glass Unfold: how much Home darkens behind the 3D tilting card, and fraction of [progress] spent in the dip. */
        const val UNFOLD_DIM = 0.36f
        const val UNFOLD_DIP = 0.12f
        /** Corner radius of a Home icon as a fraction of its size; the card's clip morphs from it to a circle. */
        const val ICON_RADIUS = 0.3f
        private const val SWAP_MS = 120L
        /** Shrinking back, the full icon has turned back into Home's by this much of the way... */
        private const val RETRACT_ICON_GONE = 0.1f
        /** ...over this much before it. */
        private const val RETRACT_ICON_TURN = 0.4f
        /** With [fromShape], how far the card is along when the shape has grown past all of it. */
        private const val SHAPE_GONE = 0.4f
        /** With [fadeIn], the card is opaque from this much of the way. */
        private const val FADE_IN = 0.3f
        /** The card is solid from this much of the way (about 125 ms in), whatever [fromAlpha]. */
        private const val FROM_ALPHA_GONE = 0.7f
        /** With [fromColor], the card is that colour for this much of the way... */
        const val DARK_HOLD = 0.25f
        /** ...then turns into its own colour over this much more. */
        const val DARK_TURN = 0.3f
        /** [fromAlpha] for a glass icon. */
        const val GLASS_FROM_ALPHA = 0.5f
        /** [fromAlpha] for a Minimal icon: just the glyph at first, the card filling in around it. */
        const val MINIMAL_FROM_ALPHA = 0f
        /** [fromAlpha] for a Stencil icon: its cut-out keeps showing the wallpaper at first, the card filling in. */
        const val STENCIL_FROM_ALPHA = 0f
        /**
         * [fromAlpha] for a Doodle, Sprinkles, Comic or Groovy icon: their plates differ from app to app (and Doodle's
         * wobbles), so one solid plate colour under the icon at the tap shows as a square behind it; the card fills in.
         */
        const val PLAYFUL_FROM_ALPHA = 0f
        /**
         * [fromAlpha] for a Themed icon (0.220): like the playful ones, the card starts see-through in the icon's theme
         * colour ([fromColor]) and fills in, turning into the app's colour, instead of a solid app-colour square at the tap.
         */
        const val THEMED_FROM_ALPHA = 0f
    }
}
