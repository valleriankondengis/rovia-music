package com.rovia.music.ui.components

/**
 * Observes the sizes of the items a lazy list has laid out and estimates the
 * distance from the start of the list to any index. A lazy list only reports
 * its visible window, so the total scrollable distance is estimated from a
 * representative item stride, corrected by the exact strides observed so far.
 * This keeps the scrollbar thumb accurate even when rows have different
 * heights, for example section headers mixed with regular rows.
 */
internal class ScrollAxisTracker {
    private var trackedItemCount = -1
    private var trackedSpacingPx = Int.MIN_VALUE
    private var representativeStridePx = 1f
    private var representativeItemSizePx = 1f
    private var strideSampleCount = 0
    private var itemSizeSampleCount = 0
    private val observedStridesPx = mutableMapOf<Int, Float>()
    private val observedItemSizesPx = mutableMapOf<Int, Float>()

    fun resetIfNeeded(totalItemsCount: Int, spacingPx: Int) {
        if (trackedItemCount == totalItemsCount && trackedSpacingPx == spacingPx) {
            return
        }
        trackedItemCount = totalItemsCount
        trackedSpacingPx = spacingPx
        representativeStridePx = 1f
        representativeItemSizePx = 1f
        strideSampleCount = 0
        itemSizeSampleCount = 0
        observedStridesPx.clear()
        observedItemSizesPx.clear()
    }

    fun observeRepresentativeSample(strideSamplePx: Float?, itemSizeSamplePx: Float?) {
        val strideSample = strideSamplePx?.coerceAtLeast(1f)
        val itemSizeSample = itemSizeSamplePx?.coerceAtLeast(1f)
        if (strideSample == null && itemSizeSample == null) return

        strideSample?.let { sample ->
            val count = strideSampleCount
            strideSampleCount = count + 1
            representativeStridePx = if (count == 0) {
                sample
            } else {
                (representativeStridePx * count + sample) / strideSampleCount
            }
        }
        itemSizeSample?.let { sample ->
            val count = itemSizeSampleCount
            itemSizeSampleCount = count + 1
            representativeItemSizePx = if (count == 0) {
                sample
            } else {
                (representativeItemSizePx * count + sample) / itemSizeSampleCount
            }
        }
    }

    fun observeItemSize(index: Int, sizePx: Float) {
        observedItemSizesPx[index] = sizePx.coerceAtLeast(1f)
    }

    fun observeStride(index: Int, stridePx: Float) {
        observedStridesPx[index] = stridePx.coerceAtLeast(1f)
    }

    fun representativeStridePx(fallbackStridePx: Float): Float {
        return if (strideSampleCount > 0) {
            representativeStridePx
        } else {
            fallbackStridePx.coerceAtLeast(1f)
        }
    }

    fun representativeItemSizePx(fallbackItemSizePx: Float): Float {
        return if (itemSizeSampleCount > 0) {
            representativeItemSizePx
        } else {
            fallbackItemSizePx.coerceAtLeast(1f)
        }
    }

    fun distanceBeforeIndex(index: Int, representativeStridePx: Float): Float {
        if (index <= 0) return 0f
        var correctionPx = 0f
        observedStridesPx.forEach { (observedIndex, observedStridePx) ->
            if (observedIndex < index) {
                correctionPx += observedStridePx - representativeStridePx
            }
        }
        return (index * representativeStridePx + correctionPx).coerceAtLeast(0f)
    }

    fun itemSizePx(index: Int, representativeItemSizePx: Float): Float {
        return observedItemSizesPx[index] ?: representativeItemSizePx.coerceAtLeast(1f)
    }
}

/**
 * Maps a scrollbar drag position (0 at the top, 1 at the bottom) to the list
 * index the list should jump to. The last index is only reached at the very
 * bottom so the thumb never overshoots the content.
 */
internal fun dragTargetIndex(
    progress: Float,
    maxScrollIndex: Int,
    totalItemsCount: Int,
): Int {
    if (totalItemsCount <= 1) return 0
    val clampedProgress = progress.coerceIn(0f, 1f)
    val lastIndex = totalItemsCount - 1
    if (clampedProgress >= 1f) return lastIndex
    return (clampedProgress * maxScrollIndex.coerceAtLeast(1))
        .toInt()
        .coerceIn(0, lastIndex)
}

/**
 * Returns the single glyph shown in the drag bubble for a value: its first
 * letter or digit, uppercased. Leading punctuation is skipped and numbers
 * collapse to "#", so the bubble reads as an alphabetical section marker.
 */
internal fun fastScrollGlyph(value: String?): String? {
    val firstChar = value.orEmpty().trim().firstOrNull { it.isLetterOrDigit() } ?: return null
    return if (firstChar.isDigit()) {
        "#"
    } else {
        firstChar.uppercaseChar().toString()
    }
}

/** Median of the finite positive values, or null when there are none. */
internal fun medianOrNull(values: Iterable<Float>): Float? {
    val sorted = values.filter { it.isFinite() && it > 0f }.sorted()
    if (sorted.isEmpty()) return null
    val middleIndex = sorted.size / 2
    return if (sorted.size % 2 == 0) {
        (sorted[middleIndex - 1] + sorted[middleIndex]) / 2f
    } else {
        sorted[middleIndex]
    }
}
