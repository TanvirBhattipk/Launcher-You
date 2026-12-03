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
) {
    fun dp(v: Float) = v * density
    fun dpi(v: Float) = (v * density).roundToInt()

    // ---- workspace (home) ----
    val pageTopPadding = (heightPx * 0.057f).roundToInt()          // page_top_padding_height_ratio
    private val iconRatio = 0.66f * iconScale
    /** Strict grid: the cell width at which the edge-to-icon distance equals the gap between icons. */
    private val strictCell = widthPx / (homeCols + 1f - iconRatio)
    private val strictIcon = strictCell * iconRatio
    /**
     * page_bottom_padding_height_ratio, plus the navigation bar inset: Samsung's ratios are of the area above
     * its own gesture hint, so on a Pixel the dock would otherwise sit right on the gesture handle.
     */
    val pageBottomPadding = (heightPx * 0.007f).roundToInt() + insets.bottom
    val pageSidePadding: Int = if (strictGrid) (strictCell * (1f - iconRatio) / 2f).roundToInt()
        else (widthPx * 0.018f).roundToInt()                       // page_left/right_padding_width_ratio

    // strict grid, measured from an iOS home screen (fractions of the icon size)
    private val strictPlateH = (strictIcon * 1.706f).roundToInt()           // icon + 0.353 padding on each side
    private val strictPlateBottom = heightPx - insets.bottom - pageSidePadding
    private val strictPlateTop = strictPlateBottom - strictPlateH
    /** Strict: from the top of the pill row to the pill: space under the last label's cell, then label → pill. */
    val pillTopOffset: Int = (strictIcon * 0.16f).roundToInt() + (strictIcon * 0.59f).roundToInt()

    val indicatorAreaHeight = if (strictGrid) pillTopOffset + (strictIcon * (0.40f + 0.44f)).roundToInt()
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
    /** The dock's icon row: strict = 0.957 of the grid's column pitch (iOS), otherwise One UI's side padding. */
    private val hotseatSide = if (strictGrid) ((widthPx - homeCols * strictCell * 0.957f) / 2f).roundToInt()
        else (widthPx * 0.036f).roundToInt()                         // hotseat_page_side_padding_width_ratio
    val hotseatRect = Rect(
        hotseatSide,
        indicatorRect.bottom,
        widthPx - hotseatSide,
        indicatorRect.bottom + hotseatHeight,
    )

    /** 66 % of the cell width (= 15.25 % of the screen at 4 columns, matching One UI screenshots). */
    val iconSizePx = (cellWidth * 0.66f * iconScale).roundToInt().coerceAtMost((cellHeight * 0.62f).roundToInt()).let { if (it % 2 == 1) it + 1 else it }
    val labelTextSizePx = dp(13f) * labelScale
    val iconLabelGapPx = dp(5.5f)

    // ---- page indicator (page_indicator_dot_size_sw_ratio = slot width) ----
    val indicatorSlotPx = (minOf(widthPx, heightPx) * 0.047f)
    val indicatorDotPx = dp(6f)

    // ---- apps screen ----
    val appsSidePadding = (widthPx * 0.024f).roundToInt()          // apps_page_side_padding_width_ratio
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
