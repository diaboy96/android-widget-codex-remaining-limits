package app.codexusage.widget

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp

/** Layout variants chosen from the actual widget size reported by the launcher. */
enum class WidgetLayout {
    /** 4×1, 2×1 and other one-row heights: both percentages in a single line. */
    ROW,

    /** 2×2 and other narrow sizes: stacked short labels and bars, with countdowns when tall enough. */
    COMPACT,

    /** 4×2: the two limits side by side. */
    HORIZONTAL,

    /** 4×3: stacked limits with countdowns (default). */
    DETAILED,

    /** 4×4 and larger: detailed plus optional extra buckets. */
    LARGE;

    companion object {
        /**
         * @param fontScale the user's font scale; larger text needs more room, so the effective
         *   height shrinks and a less detailed layout is chosen instead of clipping text.
         */
        fun forSize(size: DpSize, fontScale: Float = 1f): WidgetLayout {
            val height = size.height / fontScale.coerceAtLeast(1f)
            return when {
                height < 90.dp -> ROW
                size.width < 180.dp -> COMPACT
                height < 150.dp -> HORIZONTAL
                height < 240.dp -> DETAILED
                else -> LARGE
            }
        }

        /**
         * Whether a separate title and footer fit next to two full limit blocks. Measured on a real
         * device: a 4×3 cell at its minimum 180 dp is too short, so the sync time and
         * plan move into the header instead of being clipped.
         */
        fun hasRoomForTitleAndFooter(size: DpSize, fontScale: Float = 1f): Boolean =
            size.height / fontScale.coerceAtLeast(1f) >= 205.dp

        /** How many extra rows fit below the two main limits in the large layout. */
        fun extraRowsThatFit(size: DpSize, fontScale: Float = 1f): Int {
            val height = size.height / fontScale.coerceAtLeast(1f)
            val free = height - 28.dp - 24.dp - 8.dp - 16.dp - 54.dp * 2
            return (free / 54.dp).toInt().coerceIn(0, 4)
        }
    }
}
