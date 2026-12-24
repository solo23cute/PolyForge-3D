package com.example.mesh

/**
 * Character cutout: lift the character OFF a picture.
 *
 * The old import fell back to a rounded-rectangle "sticker", so the 3D model
 * wore the shape of the paper/photo. This finds the background instead:
 * transparent pictures use their alpha; opaque pictures flood-fill inward
 * from every border pixel, stopping at the character's outline (gradient
 * backdrops still work). Speckles are dropped, detached parts kept, edges
 * feathered. There is no rectangle fallback: [Result.ok] is false when no
 * character can be found, so the UI can ask for a plainer background.
 * Pure ARGB-in/mask-out so it is unit-testable without Android.
 */
object CharacterCutout {

    class Result(
        val ok: Boolean,
        val mask: BooleanArray,
        val alpha: IntArray,
        val coverage: Float,
        val minX: Int, val minY: Int, val maxX: Int, val maxY: Int,
    )

    fun extract(pixels: IntArray, width: Int, height: Int): Result {
        val n = width * height
        require(pixels.size >= n) { "pixels smaller than width*height" }
        var transparent = 0
        for (p in 0 until n) if (((pixels[p] ushr 24) and 0xFF) < 40) transparent++

        val background = BooleanArray(n)
        if (transparent > n * 0.04f) {
            for (p in 0 until n) background[p] = ((pixels[p] ushr 24) and 0xFF) < 128
        } else {
            val border = ArrayList<Int>()
            for (x in 0 until width) { border.add(x); border.add((height - 1) * width + x) }
            for (y in 0 until height) { border.add(y * width); border.add(y * width + width - 1) }
            val step = maxOf(1, border.size / 64)
            val samples = border.filterIndexed { i, _ -> i % step == 0 }
            fun dist2(a: Int, b: Int): Int {
                val dr = ((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)
                val dg = ((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)
                val db = (a and 0xFF) - (b and 0xFF)
                return dr * dr + dg * dg + db * db
            }
            val localStep2 = 34 * 34
            val borderReach2 = 120 * 120
            val queue = ArrayDeque<Int>()
            for (p in border) if (!background[p]) { background[p] = true; queue.add(p) }
            while (queue.isNotEmpty()) {
                val p = queue.removeLast()
                val x = p % width; val y = p / width
                val neighbours = intArrayOf(
                    if (x > 0) p - 1 else -1, if (x < width - 1) p + 1 else -1,
                    if (y > 0) p - width else -1, if (y < height - 1) p + width else -1,
                )
                for (q in neighbours) {
                    if (q < 0 || background[q]) continue
                    if (dist2(pixels[q], pixels[p]) <= localStep2 &&
                        samples.any { dist2(pixels[q], pixels[it]) <= borderReach2 }
                    ) { background[q] = true; queue.add(q) }
                }
            }
        }

        // Keep the largest blob plus real detached parts (hat, tail, item).
        val seen = BooleanArray(n)
        val components = ArrayList<List<Int>>()
        for (p in 0 until n) {
            if (background[p] || seen[p]) continue
            val stack = ArrayDeque<Int>(); stack.add(p); seen[p] = true
            val cells = ArrayList<Int>()
            while (stack.isNotEmpty()) {
                val c = stack.removeLast(); cells.add(c)
                val x = c % width; val y = c / width
                val neighbours = intArrayOf(
                    if (x > 0) c - 1 else -1, if (x < width - 1) c + 1 else -1,
                    if (y > 0) c - width else -1, if (y < height - 1) c + width else -1,
                )
                for (q in neighbours) {
                    if (q >= 0 && !background[q] && !seen[q]) { seen[q] = true; stack.add(q) }
                }
            }
            components.add(cells)
        }
        components.sortByDescending { it.size }
        val mask = BooleanArray(n)
        val keepAtLeast = maxOf(12, ((components.firstOrNull()?.size ?: 0) * 0.004f).toInt())
        for ((index, cells) in components.withIndex()) {
            if (index > 0 && cells.size < keepAtLeast) continue
            for (c in cells) mask[c] = true
        }

        val alpha = IntArray(n)
        var count = 0
        var minX = width; var minY = height; var maxX = -1; var maxY = -1
        for (y in 0 until height) for (x in 0 until width) {
            val p = y * width + x
            if (!mask[p]) continue
            count++
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
            var bg = 0
            if (x == 0 || !mask[p - 1]) bg++
            if (x == width - 1 || !mask[p + 1]) bg++
            if (y == 0 || !mask[p - width]) bg++
            if (y == height - 1 || !mask[p + width]) bg++
            alpha[p] = minOf((pixels[p] ushr 24) and 0xFF, 255 - bg * 36)
        }
        val coverage = if (n == 0) 0f else count.toFloat() / n
        return Result(count > 0 && coverage > 0.015f && coverage < 0.94f,
            mask, alpha, coverage, minX, minY, maxX, maxY)
    }
}
