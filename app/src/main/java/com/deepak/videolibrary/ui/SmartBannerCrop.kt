package com.deepak.videolibrary.ui

import kotlin.math.abs

/** Normalized bounds in the visible banner. Use 1 for solid controls, less for a fade. */
internal data class BannerObstruction(
    val left: Float, val top: Float, val right: Float, val bottom: Float, val weight: Float = 1f,
)

private val visibleBanner = BannerObstruction(0f, 0f, 1f, 1f)

private fun BannerObstruction.fractionOf(left: Double, top: Double, right: Double, bottom: Double): Double {
    val width = minOf(right, this.right.toDouble()) - maxOf(left, this.left.toDouble())
    val height = minOf(bottom, this.bottom.toDouble()) - maxOf(top, this.top.toDouble())
    if (width <= 0 || height <= 0) return 0.0
    return width * height / ((right - left) * (bottom - top))
}

/**
 * Score the editor's 201 legal positions on the single axis with spare pixels. This keeps
 * ContentScale.Crop in control of zoom and guarantees the exact same range as a manual edit.
 */
internal fun smartBannerPosition(
    imageWidth: Int, imageHeight: Int, width: Int, height: Int,
    faces: List<BannerFace>, obstructions: List<BannerObstruction>,
): BannerPosition {
    val horizontal = when (bannerAxis(imageWidth, imageHeight, width, height)) {
        BannerAxis.HORIZONTAL -> true
        BannerAxis.VERTICAL -> false
        else -> return BannerPosition()
    }
    val valid = faces.filter {
        it.left.isFinite() && it.top.isFinite() && it.right.isFinite() && it.bottom.isFinite()
    }.map {
        it.copy(left = maxOf(0f, it.left), top = maxOf(0f, it.top), right = minOf(1f, it.right), bottom = minOf(1f, it.bottom))
    }.filter { it.right > it.left && it.bottom > it.top }
    if (valid.isEmpty()) return BannerPosition()
    // Faces much smaller than the largest are people in the background: they don't pull the picture their way.
    val tallest = valid.maxOf { it.bottom - it.top }
    val focus = valid.filter { it.bottom - it.top >= tallest * 0.35f }
    val controls = obstructions.filter {
        it.weight.isFinite() && it.weight > 0f && it.left.isFinite() && it.top.isFinite() && it.right.isFinite() && it.bottom.isFinite()
    }.map {
        it.copy(left = maxOf(0f, it.left), top = maxOf(0f, it.top), right = minOf(1f, it.right), bottom = minOf(1f, it.bottom))
    }.filter { it.right > it.left && it.bottom > it.top }

    // Scaled image dimensions in units of one banner. Only the longer side can exceed 1.
    val ratio = imageWidth.toDouble() * height / (imageHeight.toDouble() * width)
    val sx = maxOf(1.0, ratio)
    val sy = maxOf(1.0, 1.0 / ratio)
    fun cost(position: Int): Double {
        val start = (100 - position) / 200.0
        val dx = (sx - 1) * start
        val dy = (sy - 1) * start
        var penalty = 0.0
        var total = 0.0
        for (face in focus) {
            val l = face.left * sx - dx
            val t = face.top * sy - dy
            val r = face.right * sx - dx
            val b = face.bottom * sy - dy
            if (l >= r || t >= b) continue
            // By its size: the person in front counts for more than those behind, and faces of one size count alike.
            val weight = (r - l) * (b - t)
            val mx = (r - l) * 0.06
            val my = (b - t) * 0.06
            val head = my * 2
            // A face cut in half looks worse than one left out: in between it costs more than either.
            val seen = visibleBanner.fractionOf(l, t, r, b)
            var loss = 12 * (1 - seen) + 24 * seen * (1 - seen)
            loss += 2 * (1 - visibleBanner.fractionOf(l - mx, t - head, r + mx, b + my))
            for (ui in controls) {
                // From the eyes to the mouth: the tabs over someone's forehead matter less than a title over the eyes.
                val overlap = ui.fractionOf(l, t + (b - t) * 0.2, r, b - (b - t) * 0.1)
                val margin = ui.fractionOf(l - mx, t - head, r + mx, b + my)
                loss += ui.weight * (5 * overlap + 2 * margin)
            }
            // Leave a good composition alone. Prefer eyes above centre and room for the captions.
            val distance = if (horizontal) abs((l + r) / 2 - 0.5)
                else abs((t + b) / 2 - 0.42)
            val drift = (distance - 0.10).coerceIn(0.0, 1.0)
            penalty += weight * (loss + 2 * drift * drift)
            total += weight
        }
        val move = position / 100.0
        return (if (total > 0) penalty / total else 0.0) + 0.04 * move * move
    }

    var best = 0
    var minimum = cost(0)
    for (position in -100..100) {
        val score = cost(position)
        if (score < minimum - 1e-9) {
            minimum = score
            best = position
        }
    }
    return if (horizontal) BannerPosition(x = best) else BannerPosition(y = best)
}
