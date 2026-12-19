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
        /** Extra space (dp) above / below the Home icon grid (Settings › Layout); the search button and dock stay where they are. */
    val homePadTopDp: Float = 0f,
    val homePadBottomDp: Float = 0f,
    val strictGrid: Boolean = false,
    val stSideDp: Float = 0f, val stLabelPillDp: Float = 0f, val stPillPlateDp: Float = 0f,
    val stPlateHDp: Float = 0f, val stPlateInsetDp: Float = 0f, val stDockSpacingDp: Float = 0f,
    val stPlateBottomDp: Float = 0f,
    /** Extra space (dp) between the Apps screen's rows of icons. */
    val appsSpacingDp: Float = 0f,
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

    /** The row above the dock that holds the Search button. */
    val pillRowHeight = if (strictGrid) (pillTopOffset + refIcon * 0.84f + dp(stPillPlateDp)).roundToInt().coerceAtLeast(dpi(24f))
        else (heightPx * 0.041f).roundToInt()
    val hotseatHeight = if (strictGrid) strictPlateH else (heightPx * 0.124f).roundToInt()   // hotseat_bar_height_ratio
    private val gridBottom = if (strictGrid) strictPlateTop - pillRowHeight
        else heightPx - pageBottomPadding - hotseatHeight - pillRowHeight

    val workspaceGrid: Rect = Rect(
        pageSidePadding,
        pageTopPadding + dpi(homePadTopDp),
        widthPx - pageSidePadding,
        gridBottom - dpi(homePadBottomDp),
    )
    val cellWidth = workspaceGrid.width() / homeCols
    val cellHeight = workspaceGrid.height() / homeRows

    val pillRowRect = Rect(0, gridBottom, widthPx, gridBottom + pillRowHeight)
    /** The dock's icon row: strict = 4 icons at 0.957 of the 4-column pitch (iOS), moved by the spacing offset. */
    private val hotseatSide = if (strictGrid)
        (((widthPx - 4f * 0.957f * widthPx / (5f - iconRatio)) / 2f) + dp(stDockSpacingDp + stSideDp)).roundToInt().coerceAtLeast(0)
        else (widthPx * 0.036f).roundToInt()                         // hotseat_page_side_padding_width_ratio
    val hotseatRect = Rect(
        hotseatSide,
        pillRowRect.bottom - dpi(dockIconLiftDp),
        widthPx - hotseatSide,
        pillRowRect.bottom + hotseatHeight - dpi(dockIconLiftDp),
    )

    /** 66 % of the cell width (= 15.25 % of the screen at 4 columns, matching One UI screenshots). */
    val iconSizePx = refIcon.roundToInt().coerceAtMost((cellWidth * 0.92f).roundToInt()).let { if (it % 2 == 1) it + 1 else it }
    val labelTextSizePx = dp(13f) * labelScale
    val iconLabelGapPx = dp(5.5f)

    // ---- apps screen ----
    /**
     * Chosen so the first icon of an Apps row starts where the first icon of a Home row does (the same edge whatever
     * the two column counts are), which the one side-margin slider moves for both.
     */
    val appsSidePadding: Int = run {
        val homeIconEdge = pageSidePadding + (cellWidth - iconSizePx) / 2f
        if (appsCols > 1) ((homeIconEdge - widthPx / (2f * appsCols) + iconSizePx / 2f) / (1f - 1f / appsCols)).roundToInt().coerceAtLeast(0)
        else pageSidePadding
    }
    val searchBarWidth = dpi(244f)                                  // search_bar_width_entry_point_0_to_599
    val searchBarHeight = dpi(52f)                                  // search_bar_wrapper_height
    // The Apps screen is full screen: the search bar sits at the top, a little way under the status bar, with the
    // list scrolling under it. App search uses the same bar values, so the bar doesn't move when search opens.
    /** Space (dp) between the drawer's search bar and the first row. */
    private val barGapDp = 28f
    /** Top of the drawer's search bar. */
    val appsBarTop = insets.top + dpi(48f)        // 8 dp to the sheet's top edge, 40 dp inside it: room under the grabber
    /** The drawer's search bar spans from the outer edge of the first icon to the outer edge of the last one in a row. */
    /** Top edge of the drawer's modal sheet. */
    val sheetTop = insets.top + dpi(8f)
    val appsBarSide = appsSidePadding + (((widthPx - 2 * appsSidePadding) / appsCols - iconSizePx) / 2f).roundToInt()
    val appsBarWidth = widthPx - 2 * appsBarSide
    /** Where the apps list starts (and clips): the same gap under the search bar (the grid adds its own 6dp below this). */
    val appsListTop = appsBarTop + searchBarHeight + dpi(barGapDp - 6f)
    private val appsGridTop = appsListTop + dpi(6f) + dpi(appsTopPadDp)
    // rows apps rows fill the sheet and part of one more peeks in at the bottom, so it is clear the list scrolls
    private val appsGridHeight = ((heightPx - appsGridTop - insets.bottom - dpi(8f)) * appsRows / (appsRows + 1f)).roundToInt()
    val appsGrid = Rect(
        appsSidePadding,
        appsGridTop,
        widthPx - appsSidePadding,
        appsGridTop + appsGridHeight,
    )
    /** One row's height in the Apps grid, with the spacing slider's extra. */
    val appsCellH: Int = appsGrid.height() / appsRows + dpi(appsSpacingDp)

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
