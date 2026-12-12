package com.oneuiclone.home.device

import android.graphics.Rect
import kotlin.math.roundToInt

/**
 * Phone layout derived from One UI Home fractions (spec §1.1 / §15). All fractions are of the full
 * window size, exactly as PhoneCellLayoutInfo uses them.
 */
class DeviceProfile(
    val widthPx: Int,
    val heightPx: Int,
    val density: Float,
    val insets: Rect,
    val homeCols: Int = 4,
    val homeRows: Int = 6,
    val appsCols: Int = 4,
    val appsRows: Int = 6,
    val iconScale: Float = 1f,
    val labelScale: Float = 1f,
    /** Extra space (dp) above the Apps screen's first icon row. */
    val appsTopPadDp: Float = 0f,
        /** Extra space (dp) above / below the Home icon grid (Settings › Layout); the page dots and dock stay where they are. */
    val homePadTopDp: Float = 0f,
    val homePadBottomDp: Float = 0f,
    val strictGrid: Boolean = false,
    val stSideDp: Float = 0f, val stLabelPillDp: Float = 0f, val stPillPlateDp: Float = 0f,
    val stPlateHDp: Float = 0f, val stPlateInsetDp: Float = 0f, val stDockSpacingDp: Float = 0f,
    val stPlateBottomDp: Float = 0f,
    val appsIconPadDp: Float = 0f,
    val dockIconLiftDp: Float = 0f,
) {
    fun dp(v: Float) = v * density
    fun dpi(v: Float) = (v * density).roundToInt()

    // ---- workspace (home) ----
    val pageTopPadding = (heightPx * 0.062f).roundToInt()          // page_top_padding_height_ratio
    private val iconRatio = 0.66f * iconScale
    /** The icon size comes from the preference alone (a 4-column reference): changing the grid (4×6, 4×5 …) never resizes icons. */
    private val refIcon: Float = if (strictGrid) widthPx / (5f - iconRatio) * iconRatio
        else widthPx * (1f - 2f * 0.018f) / 4f * iconRatio
    /** Strict: the cell width at which the edge-to-icon distance equals the gap between icons, for this many columns. */
    private val strictCell = (widthPx + refIcon) / (homeCols + 1f)
    /** Strict: the 4-column edge distance, kept for the dock plate's margins whatever the grid. */
    private val refEdge = ((widthPx / (5f - iconRatio) - refIcon) / 2f).roundToInt().coerceAtLeast(0)
    /**
     * page_bottom_padding_height_ratio, plus the navigation bar inset: Samsung's ratios are of the area above
     * its own gesture hint, so on a Pixel the dock would otherwise sit right on the gesture handle.
     */
    val pageBottomPadding = (heightPx * 0.002f).roundToInt() + insets.bottom
    val pageSidePadding: Int = if (strictGrid) (((strictCell - refIcon) / 2f) + dp(stSideDp)).roundToInt().coerceAtLeast(0)
        else (widthPx * 0.018f + dp(stSideDp)).roundToInt().coerceAtLeast(0) // page_left/right_padding_width_ratio

    // strict grid, measured from an iOS home screen (fractions of the icon size) plus the preferences' offsets
    private val strictPlateH = (refIcon * 1.706f + dp(stPlateHDp)).roundToInt().coerceAtLeast(dpi(40f))
    private val strictPlateBottom = heightPx - insets.bottom - refEdge - dpi(stPlateBottomDp)
    private val strictPlateTop = strictPlateBottom - strictPlateH
    /** Strict: from the top of the pill row to the pill: space under the last label's cell, then label → pill. */
    val pillTopOffset: Int = (refIcon * 0.75f + dp(stLabelPillDp)).roundToInt().coerceAtLeast(0)
    /** The dock plate's side margin (strict). */
    val plateSide: Int = (refEdge + dp(stPlateInsetDp)).roundToInt().coerceAtLeast(0)

    val indicatorAreaHeight = if (strictGrid) (pillTopOffset + refIcon * 0.84f + dp(stPillPlateDp)).roundToInt().coerceAtLeast(dpi(24f))
        else (heightPx * 0.041f).roundToInt()                      // indicator_area_height_ratio
    val hotseatHeight = if (strictGrid) strictPlateH else (heightPx * 0.124f).roundToInt()   // hotseat_bar_height_ratio
    private val gridBottom = if (strictGrid) strictPlateTop - indicatorAreaHeight
        else heightPx - pageBottomPadding - hotseatHeight - indicatorAreaHeight

    val workspaceGrid: Rect = Rect(
        pageSidePadding,
        pageTopPadding + dpi(homePadTopDp),
        widthPx - pageSidePadding,
        gridBottom - dpi(homePadBottomDp),
    )
    val cellWidth = workspaceGrid.width() / homeCols
    val cellHeight = workspaceGrid.height() / homeRows

    val indicatorRect = Rect(0, gridBottom, widthPx, gridBottom + indicatorAreaHeight)
    /** The dock's icon row: strict = 4 icons at 0.957 of the 4-column pitch (iOS), moved by the spacing offset. */
    private val hotseatSide = if (strictGrid)
        (((widthPx - 4f * 0.957f * widthPx / (5f - iconRatio)) / 2f) + dp(stDockSpacingDp)).roundToInt().coerceAtLeast(0)
        else (widthPx * 0.036f).roundToInt()                         // hotseat_page_side_padding_width_ratio
    val hotseatRect = Rect(
        hotseatSide,
        indicatorRect.bottom - dpi(dockIconLiftDp),
        widthPx - hotseatSide,
        indicatorRect.bottom + hotseatHeight - dpi(dockIconLiftDp),
    )

    /** 66 % of the cell width (= 15.25 % of the screen at 4 columns, matching One UI screenshots). */
    val iconSizePx = refIcon.roundToInt().coerceAtMost((cellWidth * 0.92f).roundToInt()).let { if (it % 2 == 1) it + 1 else it }
    val labelTextSizePx = dp(13f) * labelScale
    val iconLabelGapPx = dp(5.5f)

    // ---- page indicator (page_indicator_dot_size_sw_ratio = slot width) ----
    val indicatorSlotPx = (minOf(widthPx, heightPx) * 0.047f)
    val indicatorDotPx = dp(6f)

    // ---- apps screen ----
    val appsSidePadding = (widthPx * 0.024f + dp(appsIconPadDp)).roundToInt().coerceAtLeast(0)          // apps_page_side_padding_width_ratio
    val searchBarWidth = dpi(244f)                                  // search_bar_width_entry_point_0_to_599
    val searchBarHeight = dpi(52f)                                  // search_bar_wrapper_height
    val searchBarRadius = dp(32f)                                   // search_bar_bg_radius
    val searchBarBottomMargin = (heightPx * 0.022f).roundToInt() + insets.bottom
    /** The Apps search bar sits at the top, a little way under the status bar. */
    val searchBarTop: Int get() = appsBarTop
    // The App drawer is a bottom sheet (Pixel style): rounded top corners, a drag handle, the suggested row, an
    // "All apps" header and the grid. A search bar sits under the handle (appsBarTop); the same bar values are used by the search page.
    /** Top edge of the sheet: flush under the status bar (raise the 0f, e.g. 4f, for a small gap). */
    val sheetTop = insets.top + dpi(0f)
    /** Radius of the sheet's two top corners. */
    val sheetRadius = dp(36f)
    val sheetHandleWidth = dp(32f)
    val sheetHandleHeight = dp(4f)
    /** Distance from the sheet's top edge to the middle of the drag handle. */
    val sheetHandleCenterY = dp(17f)
    /** Space (dp) above and below the drawer's search bar: handle → bar and bar → first row are the same. */
    private val barGapDp = 16f
    /** Top of the drawer's search bar: the gap under the drag handle. */
    val appsBarTop = sheetTop + (sheetHandleCenterY + sheetHandleHeight / 2f + dp(barGapDp)).roundToInt()
    /** The drawer's search bar spans from the outer edge of the first icon to the outer edge of the last one in a row. */
    val appsBarSide = appsSidePadding + (((widthPx - 2 * appsSidePadding) / appsCols - iconSizePx) / 2f).roundToInt()
    val appsBarWidth = widthPx - 2 * appsBarSide
    /** Where the apps list starts (and clips): the same gap under the search bar (the grid adds its own 6dp below this). */
    val appsListTop = appsBarTop + searchBarHeight + dpi(barGapDp - 6f)
    val appsIndicatorHeight = (heightPx * 0.044f).roundToInt()     // apps_page_indicator_height_ratio
    private val appsGridTop = appsListTop + dpi(6f) + dpi(appsTopPadDp)
    // rows apps rows fill the sheet and part of one more peeks in at the bottom, so it is clear the list scrolls
    private val appsGridHeight = ((heightPx - appsGridTop - insets.bottom - dpi(8f)) * appsRows / (appsRows + 1f)).roundToInt()
    val appsGrid = Rect(
        appsSidePadding,
        appsGridTop,
        widthPx - appsSidePadding,
        appsGridTop + appsGridHeight,
    )
    val appsIndicatorRect = Rect(0, appsGrid.bottom, widthPx, appsGrid.bottom + appsIndicatorHeight)

    // ---- transitions ----
    /** swipe_vertical_transition_y */
    val swipeTransitionY = dp(86f)

    /** Home→Apps progress = drag / 800 px on S26 (FHD+, density 2.8125) ⇒ 284.4 dp. */
    val swipeProgressDistance = dp(284.4f)

    /** One UI Home works in raw px/ms on a 2.8125 density panel; scale its thresholds to this screen. */
    val samsungPxScale = density / 2.8125f

    val cornerRadius = dp(26f)

    /** Inset of a widget inside its cells on every side (WidgetContainer's padding). */
    val widgetPaddingPx = (cellWidth * 0.04f).toInt()
}
