package com.example.miragedemo.ui.util

/**
 * Window-size-class aware layout modes for adapting Mirage across phones (portrait & landscape),
 * split-screen windows, foldables, and tablets.
 */
enum class AdaptiveLayoutMode {
    /** Full-bleed camera viewport with floating top HUD and bottom control/summary deck. */
    COMPACT_PORTRAIT,

    /** Landscape compact phones/small windows: live viewport on left, compact side rail on right. */
    COMPACT_LANDSCAPE,

    /** Tablets, unfolded foldables, and large desktop windows: two-pane workspace with tabbed Inspector/Tweaks rail. */
    EXPANDED_TWO_PANE
}

fun resolveAdaptiveLayoutMode(widthDp: Float, heightDp: Float): AdaptiveLayoutMode {
    return when {
        widthDp >= 840f && heightDp >= 480f -> AdaptiveLayoutMode.EXPANDED_TWO_PANE
        widthDp > heightDp && widthDp >= 560f -> AdaptiveLayoutMode.COMPACT_LANDSCAPE
        else -> AdaptiveLayoutMode.COMPACT_PORTRAIT
    }
}

fun computeSidePanelWidthDp(totalWidthDp: Float, mode: AdaptiveLayoutMode): Float {
    return when (mode) {
        AdaptiveLayoutMode.COMPACT_LANDSCAPE -> (totalWidthDp * 0.38f).coerceIn(296f, 348f)
        AdaptiveLayoutMode.EXPANDED_TWO_PANE -> (totalWidthDp * 0.34f).coerceIn(360f, 420f)
        AdaptiveLayoutMode.COMPACT_PORTRAIT -> totalWidthDp
    }
}
