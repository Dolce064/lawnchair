package app.lawnchair.allapps

import kotlin.math.*
import kotlin.random.Random

/** Perceptual palette extraction and deterministic, grid-aware placement. No network or AI service. */
internal object DrawerColorLayout {
    data class Palette(val light: Double, val a: Double, val b: Double, val tone: Double) {
        val chroma: Double get() = hypot(a, b)
        val hue: Double get() = (atan2(b, a) * 180 / PI + 360) % 360
    }

    private fun linear(v: Int): Double {
        val s = v / 255.0
        return if (s <= 0.04045) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
    }

    // The conversion table avoids repeated gamma operations during icon sampling.
    private val linearRgb = DoubleArray(256, ::linear)

    fun sample(pixels: IntArray): Palette {
        val bins = 24
        val weight = DoubleArray(bins)
        val aa = DoubleArray(bins)
        val bb = DoubleArray(bins)
        val ll = DoubleArray(bins)
        var total = 0.0
        var light = 0.0
        var chromatic = 0.0
        for (p in pixels) {
            val alpha = (p ushr 24) / 255.0
            if (alpha < 0.35) continue
            val r = linearRgb[(p ushr 16) and 255]
            val g = linearRgb[(p ushr 8) and 255]
            val b = linearRgb[p and 255]
            val l = Math.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
            val m = Math.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
            val s = Math.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
            val L = 0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s
            val A = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s
            val B = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s
            total += alpha
            light += L * alpha
            val c = hypot(A, B)
            if (c < 0.035) continue
            chromatic += alpha
            val h = (atan2(B, A) * 180 / PI + 360) % 360
            val i = (h * bins / 360).toInt().coerceIn(0, bins - 1)
            // A saturated accent can define a white or black icon, but isolated pixels cannot.
            val w = alpha * c
            weight[i] += w
            aa[i] += A * w
            bb[i] += B * w
            ll[i] += L * w
        }
        if (total == 0.0) return Palette(0.5, 0.0, 0.0, 0.5)
        val tone = light / total
        val coverage = chromatic / total
        if (coverage < 0.045) return Palette(tone, 0.0, 0.0, tone)
        fun neighbors(i: Int) = intArrayOf((i + bins - 1) % bins, i, (i + 1) % bins)
        val dominant = (0 until bins).maxBy { i -> neighbors(i).sumOf { weight[it] } }
        val group = neighbors(dominant)
        val w = group.sumOf { weight[it] }
        if (w <= 0.0) return Palette(tone, 0.0, 0.0, tone)
        val confidence = (coverage / 0.32).coerceIn(0.55, 1.0)
        return Palette(
            light = group.sumOf { ll[it] } / w,
            a = group.sumOf { aa[it] } / w * confidence,
            b = group.sumOf { bb[it] } / w * confidence,
            tone = tone,
        )
    }

    private fun distance(x: Palette, y: Palette): Double {
        val dl = x.light - y.light
        val da = x.a - y.a
        val db = x.b - y.b
        val dt = x.tone - y.tone
        return sqrt(0.45 * dl * dl + 2.4 * (da * da + db * db) + 0.35 * dt * dt)
    }

    /** Multiple gradient seeds, then locally optimize horizontal and vertical harmony. */
    fun <T> arrange(items: List<T>, columns: Int, palette: (T) -> Palette): List<T> {
        val n = items.size
        if (n < 2) return items
        val width = columns.coerceAtLeast(1)
        val colors = items.map(palette)
        // Preserve the source ordering when all icons are effectively identical.
        if (colors.all { distance(colors.first(), it) < 0.008 }) return items
        val neighbors = Array(n) { i ->
            intArrayOf(
                if (i % width > 0) i - 1 else -1,
                if (i % width < width - 1 && i + 1 < n) i + 1 else -1,
                if (i >= width) i - width else -1,
                if (i + width < n) i + width else -1,
            ).filter { it >= 0 }.toIntArray()
        }
        fun total(order: IntArray): Double = order.indices.sumOf { i ->
            neighbors[i].filter { it > i }.sumOf { j -> distance(colors[order[i]], colors[order[j]]) }
        }
        val snake = (0 until n).chunked(width).flatMapIndexed { row, cells ->
            if (row % 2 == 0) cells else cells.reversed()
        }
        val vertical = (0 until width).flatMap { col ->
            (col until n step width).toList().let { if (col % 2 == 0) it else it.reversed() }
        }
        var best = IntArray(n) { it }
        var bestCost = Double.POSITIVE_INFINITY
        for (seam in listOf(0, 60, 120, 180, 240, 300)) {
            val ranked = items.indices.sortedWith(compareBy<Int> {
                val p = colors[it]
                if (p.chroma < 0.035) 360.0 + p.tone * 30 else (p.hue - seam + 360) % 360
            }.thenBy { colors[it].light }.thenBy { it })
            for (route in listOf(items.indices.toList(), snake, vertical)) {
                val candidate = IntArray(n)
                route.forEachIndexed { index, slot -> candidate[slot] = ranked[index] }
                val cost = total(candidate)
                if (cost < bestCost) {
                    bestCost = cost
                    best = candidate
                }
            }
        }

        val order = best.copyOf()
        val anchor = IntArray(n)
        order.forEachIndexed { position, item -> anchor[item] = position }
        val random = Random(731)
        fun local(i: Int, j: Int): Double {
            // The common edge is counted twice, but its length is invariant under swapping.
            val edge = neighbors[i].sumOf { distance(colors[order[i]], colors[order[it]]) } +
                neighbors[j].sumOf { distance(colors[order[j]], colors[order[it]]) }
            // Keep the global gradient coherent rather than scattering isolated color clusters.
            val drift = (abs(anchor[order[i]] - i) + abs(anchor[order[j]] - j)) * 0.12 / n
            return edge + drift
        }
        val rounds = (n * 64).coerceIn(128, 16000)
        for (step in 0 until rounds) {
            val i = random.nextInt(n)
            val j = if (step % 4 == 0) random.nextInt(n) else
                (i + random.nextInt(-2 * width, 2 * width + 1)).coerceIn(0, n - 1)
            if (i == j) continue
            val before = local(i, j)
            val t = order[i]
            order[i] = order[j]
            order[j] = t
            if (local(i, j) > before + 1e-9) {
                order[j] = order[i]
                order[i] = t
            }
        }
        return order.map { items[it] }
    }
}
