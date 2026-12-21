package com.oneuiclone.home.ui

import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.view.View

/**
 * The Home screen, blurred, drawn into the Apps screen's glass: Home stays on screen behind the sheet, so its icons
 * and widgets show through it. Home is recorded into a [RenderNode] each time the sheet draws and drawn back through
 * the sheet's own transform, with Home's current scale (it sinks as the sheet rises).
 */
class HomeBackdrop(private val home: View) {
    private val node = RenderNode("home-behind")
    private val sheetToWindow = Matrix()
    private val homeToWindow = Matrix()
    private val windowToSheet = Matrix()
    private val homeToSheet = Matrix()
    private var blur = -1f

    /** Draws Home blurred by [blurPx] at [opacity] (0..1) into [path] of [sheet], onto [canvas]. */
    fun draw(canvas: Canvas, sheet: View, path: Path, opacity: Float, blurPx: Float, fixedScale: Float? = null) {
        val w = home.width; val h = home.height
        if (!canvas.isHardwareAccelerated || w <= 0 || h <= 0 || opacity <= 0f) return
        node.setPosition(0, 0, w, h)
        if (blurPx != blur) {
            node.setRenderEffect(if (blurPx < 0.5f) null else RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.DECAL))
            blur = blurPx
        }
        val rc = node.beginRecording(w, h)
        try { home.draw(rc) } finally { node.endRecording() }
        node.setAlpha(opacity.coerceIn(0f, 1f))
        sheetToWindow.reset(); sheet.transformMatrixToGlobal(sheetToWindow)
        homeToWindow.reset()
        // a fixed scale keeps the picture still while the real Home view is reset underneath
        if (fixedScale != null) homeToWindow.setScale(fixedScale, fixedScale, w / 2f, h / 2f) else home.transformMatrixToGlobal(homeToWindow)
        if (!sheetToWindow.invert(windowToSheet)) return
        homeToSheet.set(homeToWindow)
        homeToSheet.postConcat(windowToSheet)
        canvas.save()
        canvas.clipPath(path)
        canvas.concat(homeToSheet)
        canvas.drawRenderNode(node)
        canvas.restore()
    }
}
