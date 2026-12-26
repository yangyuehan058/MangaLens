package com.mangalens.app.engine

import android.graphics.RectF
import com.mangalens.app.core.BubbleItem
import com.mangalens.app.core.ComicMode
import com.mangalens.app.core.DetectedRegion
import com.mangalens.app.core.RegionKind
import kotlin.math.max
import kotlin.math.min

/**
 * Pairs detected text_bubble / text_free boxes with their enclosing bubble boxes,
 * runs class-wise NMS, and orders items into authentic manga/webtoon/comic reading order.
 */
object ReadingOrderSorter {

    fun buildOrderedBubbles(
        raw: List<DetectedRegion>,
        mode: ComicMode,
        includeFreeText: Boolean
    ): List<BubbleItem> {
        val bubbles = nms(raw.filter { it.kind == RegionKind.BUBBLE }, iouThreshold = 0.55f)
        val textBubbles = nms(raw.filter { it.kind == RegionKind.TEXT_BUBBLE }, iouThreshold = 0.45f)
        val freeTexts = if (includeFreeText) {
            nms(raw.filter { it.kind == RegionKind.TEXT_FREE }, iouThreshold = 0.45f)
        } else {
            emptyList()
        }

        val items = mutableListOf<BubbleItem>()

        // 1. Pair each text_bubble with the best enclosing bubble box
        for (tb in textBubbles) {
            val host = bubbles
                .map { b -> b to containmentRatio(tb.box, b.box) }
                .filter { it.second >= 0.45f }
                .maxByOrNull { it.second }
                ?.first?.box

            items.add(
                BubbleItem(
                    id = 0,
                    textBox = RectF(tb.box),
                    bubbleBox = host?.let { RectF(it) },
                    isFreeText = false,
                    detectionScore = tb.score
                )
            )
        }

        // 2. Fallback: if a clean bubble had no paired text_bubble box, still inspect inner core
        for (b in bubbles) {
            val alreadyCovered = items.any { it.bubbleBox != null && iou(it.bubbleBox, b.box) > 0.65f } ||
                items.any { containmentRatio(it.textBox, b.box) >= 0.4f }
            if (!alreadyCovered && b.score >= 0.55f) {
                val insetX = b.box.width() * 0.10f
                val insetY = b.box.height() * 0.10f
                val inner = RectF(
                    b.box.left + insetX,
                    b.box.top + insetY,
                    b.box.right - insetX,
                    b.box.bottom - insetY
                )
                if (inner.width() > 20f && inner.height() > 20f) {
                    items.add(
                        BubbleItem(
                            id = 0,
                            textBox = inner,
                            bubbleBox = RectF(b.box),
                            isFreeText = false,
                            detectionScore = b.score
                        )
                    )
                }
            }
        }

        // 3. Free text outside bubbles (drop duplicates that heavily overlap existing text bubbles)
        for (ft in freeTexts) {
            val overlapsExisting = items.any {
                iou(it.textBox, ft.box) > 0.45f || containmentRatio(ft.box, it.textBox) > 0.65f
            }
            if (!overlapsExisting) {
                val host = bubbles
                    .map { b -> b to containmentRatio(ft.box, b.box) }
                    .filter { it.second >= 0.70f }
                    .maxByOrNull { it.second }
                    ?.first?.box
                items.add(
                    BubbleItem(
                        id = 0,
                        textBox = RectF(ft.box),
                        bubbleBox = host?.let { RectF(it) },
                        isFreeText = host == null,
                        detectionScore = ft.score
                    )
                )
            }
        }

        val sorted = sortByMode(items, mode)
        return sorted.mapIndexed { idx, item -> item.copy(id = idx + 1) }
    }

    private fun sortByMode(items: List<BubbleItem>, mode: ComicMode): List<BubbleItem> {
        if (items.size <= 1) return items
        return when (mode) {
            ComicMode.WEBTOON_KR -> {
                items.sortedWith(compareBy({ it.textBox.top }, { it.textBox.left }))
            }
            ComicMode.MANGA_JP -> {
                bandSort(items, rightToLeft = true)
            }
            ComicMode.COMIC_EN -> {
                bandSort(items, rightToLeft = false)
            }
        }
    }

    private fun bandSort(items: List<BubbleItem>, rightToLeft: Boolean): List<BubbleItem> {
        val sortedByTop = items.sortedBy { it.textBox.top }
        val bands = mutableListOf<MutableList<BubbleItem>>()
        for (item in sortedByTop) {
            val matching = bands.lastOrNull { band ->
                val bandTop = band.minOf { it.textBox.top }
                val bandBottom = band.maxOf { it.textBox.bottom }
                val overlap = min(bandBottom, item.textBox.bottom) - max(bandTop, item.textBox.top)
                val minH = min(bandBottom - bandTop, item.textBox.height()).coerceAtLeast(1f)
                overlap / minH >= 0.35f || (item.textBox.centerY() in bandTop..bandBottom)
            }
            if (matching != null) {
                matching.add(item)
            } else {
                bands.add(mutableListOf(item))
            }
        }
        return bands.flatMap { band ->
            if (rightToLeft) {
                band.sortedByDescending { it.textBox.centerX() }
            } else {
                band.sortedBy { it.textBox.centerX() }
            }
        }
    }

    private fun nms(regions: List<DetectedRegion>, iouThreshold: Float): List<DetectedRegion> {
        val sorted = regions.sortedByDescending { it.score }
        val kept = mutableListOf<DetectedRegion>()
        for (cand in sorted) {
            if (kept.none { iou(it.box, cand.box) >= iouThreshold }) {
                kept.add(cand)
            }
        }
        return kept
    }

    fun iou(a: RectF, b: RectF): Float {
        val ix1 = max(a.left, b.left)
        val iy1 = max(a.top, b.top)
        val ix2 = min(a.right, b.right)
        val iy2 = min(a.bottom, b.bottom)
        val iw = (ix2 - ix1).coerceAtLeast(0f)
        val ih = (iy2 - iy1).coerceAtLeast(0f)
        val inter = iw * ih
        if (inter <= 0f) return 0f
        val union = a.width() * a.height() + b.width() * b.height() - inter
        return if (union > 0f) inter / union else 0f
    }

    private fun containmentRatio(inner: RectF, outer: RectF): Float {
        val ix1 = max(inner.left, outer.left)
        val iy1 = max(inner.top, outer.top)
        val ix2 = min(inner.right, outer.right)
        val iy2 = min(inner.bottom, outer.bottom)
        val iw = (ix2 - ix1).coerceAtLeast(0f)
        val ih = (iy2 - iy1).coerceAtLeast(0f)
        val inter = iw * ih
        val area = (inner.width() * inner.height()).coerceAtLeast(1f)
        return inter / area
    }
}
