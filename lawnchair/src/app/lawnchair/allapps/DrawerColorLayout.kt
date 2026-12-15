package app.lawnchair.allapps

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.random.Random

/** Perceptual, horizontal-first layout. All analysis stays on the device. */
internal object DrawerColorLayout {
    data class Color(val l: Double, val a: Double, val b: Double) {
        val chroma get() = hypot(a, b)
        val hue get() = (atan2(b, a) * 180 / PI + 360) % 360
    }

    data class Swatch(val color: Color, val share: Double)

    data class Palette(
        val light: Double,
        val a: Double,
        val b: Double,
        val tone: Double,
        val background: Color = Color(tone, 0.0, 0.0),
        val backgroundShare: Double = 0.0,
        val foreground: Color = Color(light, a, b),
        val swatches: List<Swatch> = emptyList(),
        val contrast: Double = 0.0,
        val opacity: Double = 1.0,
    ) {
        val chroma get() = hypot(a, b)
        val hue get() = (atan2(b, a) * 180 / PI + 360) % 360
    }

    private fun linear(v: Int): Double {
        val s = v / 255.0
        return if (s <= 0.04045) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
    }

    private val linearRgb = DoubleArray(256, ::linear)

    private fun lab(p: Int): Color {
        val r = linearRgb[(p ushr 16) and 255]
        val g = linearRgb[(p ushr 8) and 255]
        val b = linearRgb[p and 255]
        val l = Math.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        val m = Math.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        val s = Math.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        return Color(
            0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
            1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
            0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s,
        )
    }

    private fun delta(x: Color, y: Color): Double =
        sqrt(0.85 * (x.l - y.l).pow(2) + 2.2 * ((x.a - y.a).pow(2) + (x.b - y.b).pow(2)))

    private data class Pixel(val color: Color, val weight: Double, val edge: Boolean)
    private class Bin {
        var w = 0.0
        var l = 0.0
        var a = 0.0
        var b = 0.0
        fun add(c: Color, weight: Double) {
            w += weight
            l += c.l * weight
            a += c.a * weight
            b += c.b * weight
        }
        fun color() = Color(l / w, a / w, b / w)
    }

    private fun bins(pixels: List<Pixel>): List<Bin> {
        val result = linkedMapOf<Int, Bin>()
        for (p in pixels) {
            val c = p.color
            val hue = if (c.chroma < 0.035) 24 else (c.hue / 15).toInt().coerceIn(0, 23)
            val light = (c.l * 8).toInt().coerceIn(0, 7)
            val chroma = if (c.chroma < 0.035) 0 else if (c.chroma < 0.12) 1 else 2
            val key = (hue * 8 + light) * 3 + chroma
            result.getOrPut(key) { Bin() }.add(c, p.weight)
        }
        return result.values.sortedByDescending { it.w }
    }

    fun sample(pixels: IntArray): Palette {
        val side = sqrt(pixels.size.toDouble()).toInt()
        val square = side > 1 && side * side == pixels.size
        val samples = buildList<Pixel> {
            for (index in pixels.indices) {
                val p = pixels[index]
                val alpha = (p ushr 24) / 255.0
                if (alpha < 0.35) continue
                val edge = if (square) {
                    val x = (index % side + 0.5) / side - 0.5
                    val y = (index / side + 0.5) / side - 0.5
                    // A radial band avoids treating transparent rounded corners as a background.
                    hypot(x, y) >= 0.32
                } else true
                add(Pixel(lab(p), alpha, edge))
            }
        }
        val total = samples.sumOf { it.weight }
        if (total == 0.0) return Palette(0.5, 0.0, 0.0, 0.5, opacity = 0.0)
        val tone = samples.sumOf { it.color.l * it.weight } / total
        val contrast = sqrt(samples.sumOf { (it.color.l - tone).pow(2) * it.weight } / total)
        val outer = samples.filter { it.edge }
        val outerWeight = outer.sumOf { it.weight }
        val edgeColor = bins(outer).firstOrNull()?.color()
        val edgeMatch = if (edgeColor == null || outerWeight == 0.0) 0.0 else
            outer.filter { delta(it.color, edgeColor) < 0.13 }.sumOf { it.weight } / outerWeight
        // A background must occupy both a coherent outer region and a significant area.
        val bgPixels = if (edgeColor != null && edgeMatch >= 0.48) {
            samples.filter { delta(it.color, edgeColor) < 0.13 }
        } else emptyList()
        val bgWeight = bgPixels.sumOf { it.weight }
        val share = if (bgWeight / total >= 0.20) bgWeight / total else 0.0
        val bg = if (share > 0.0) {
            val bin = Bin()
            bgPixels.forEach { bin.add(it.color, it.weight) }
            bin.color()
        } else Color(tone, 0.0, 0.0)
        val foregroundPixels = if (share > 0.0 && share < 0.97) {
            samples.filter { delta(it.color, edgeColor!!) >= 0.13 }
        } else samples
        val colorful = foregroundPixels.filter { it.color.chroma >= 0.035 }
        val chromatic = samples.filter { it.color.chroma >= 0.035 }
        val coverage = chromatic.sumOf { it.weight } / total
        val fg = bins(colorful).firstOrNull()?.color()
            ?: bins(foregroundPixels).firstOrNull()?.color() ?: bg
        val accent = if (coverage < 0.045) Color(tone, 0.0, 0.0) else
            bins(chromatic).maxByOrNull { it.w * it.color().chroma }?.color() ?: fg
        val confidence = (coverage / 0.32).coerceIn(0.55, 1.0)
        val histogram = bins(samples).take(6).map { Swatch(it.color(), it.w / total) }
        return Palette(
            accent.l, accent.a * confidence, accent.b * confidence, tone,
            bg, share, fg, histogram, contrast, total / pixels.size,
        )
    }

    private fun paletteDistance(x: Palette, y: Palette): Double {
        val accent = delta(Color(x.light, x.a, x.b), Color(y.light, y.a, y.b))
        val commonBg = minOf(x.backgroundShare, y.backgroundShare)
        val bg = commonBg * delta(x.background, y.background)
        // Compare both directions so a multicolor icon can bridge nearby palettes without
        // treating tiny accent pixels as the entire icon.
        fun histogram(a: List<Swatch>, b: List<Swatch>): Double =
            if (a.isEmpty() || b.isEmpty()) 0.0 else
                a.sumOf { s -> s.share * b.minOf { delta(s.color, it.color) } }
        val distribution = (histogram(x.swatches, y.swatches) + histogram(y.swatches, x.swatches)) / 2
        return 0.18 * accent + 0.32 * bg + 0.20 * distribution + 0.10 * delta(x.foreground, y.foreground) +
            0.12 * abs(x.tone - y.tone) + 0.05 * abs(x.contrast - y.contrast) +
            0.05 * abs(x.backgroundShare - y.backgroundShare) + 0.04 * abs(x.opacity - y.opacity)
    }

    /** Exposed for regression tests; lower is more visually coherent. */
    fun visualDistance(x: Palette, y: Palette) = paletteDistance(x, y)

    fun <T> arrange(
        items: List<T>,
        columns: Int,
        categories: (T) -> Set<String> = { emptySet() },
        categoryWeight: Double = 0.0,
        previous: List<T> = emptyList(),
        palette: (T) -> Palette,
    ): List<T> {
        val n = items.size
        if (n < 2) return items
        val width = columns.coerceIn(1, n)
        val colors = items.map(palette)
        val groups = items.map(categories)
        val strength = categoryWeight.coerceIn(0.0, 1.0)
        val indistinguishable = colors.all { paletteDistance(colors.first(), it) < 0.008 }
        if (strength == 0.0 && indistinguishable) return items

        // Stable, left-to-right hue sweep. Within hue bands, respect the background and tone.
        fun rankColor(p: Palette): Double {
            val base = if (p.backgroundShare >= 0.48 && p.background.chroma >= 0.055) {
                p.background
            } else Color(p.light, p.a, p.b)
            if (base.chroma < 0.035) return 360 + (1 - p.tone) * 90
            return (base.hue - 20 + 360) % 360
        }
        val ranked = items.indices.sortedWith(
            compareBy<Int> { (rankColor(colors[it]) / 24).toInt() }
                .thenByDescending { colors[it].backgroundShare * colors[it].background.l + (1 - colors[it].backgroundShare) * colors[it].tone }
                .thenBy { rankColor(colors[it]) }
                .thenBy { it },
        )
        val anchor = IntArray(n)
        ranked.forEachIndexed { pos, id -> anchor[id] = pos }
        val previousRanks = previous.withIndex().associate { it.value to it.index }
        val prior = IntArray(n) { previousRanks[items[it]] ?: -1 }

        // Bound memory on unusually large drawers; typical drawers use precomputed distances.
        val distances = if (n <= 1200) Array(n) { FloatArray(n) { -1f } } else null
        fun distance(a: Int, b: Int): Double {
            if (a == b) return 0.0
            val cached = distances?.get(a)?.get(b) ?: -1f
            if (cached >= 0f) return cached.toDouble()
            val value = paletteDistance(colors[a], colors[b]).toFloat()
            if (distances != null) {
                distances[a][b] = value
                distances[b][a] = value
            }
            return value.toDouble()
        }

        val neighbors = Array(n) { p ->
            buildList<Pair<Int, Double>> {
                if (p % width > 0) add(p - 1 to 4.0)
                if (p % width < width - 1 && p + 1 < n) add(p + 1 to 4.0)
                if (p >= width) add(p - width to 0.35)
                if (p + width < n) add(p + width to 0.35)
                // Preserve the color flow at the wrap between rows, not a vertical stripe.
                if (p % width == 0 && p > 0) add(p - 1 to 1.4)
                if (p % width == width - 1 && p + 1 < n) add(p + 1 to 1.4)
            }
        }
        val related = Array(n) { i ->
            if (strength == 0.0 || groups[i].isEmpty()) intArrayOf() else
                items.indices.filter { j -> i != j && groups[j].any { it in groups[i] } }.toIntArray()
        }
        val order = ranked.toIntArray()
        val positions = anchor.copyOf()
        fun positionCost(pos: Int): Double {
            val id = order[pos]
            val displacement = abs(anchor[id] - pos).toDouble() / width
            val stability = if (prior[id] < 0) 0.0 else {
                val scaled = prior[id] * (n - 1.0) / (previous.size - 1).coerceAtLeast(1)
                0.025 * abs(scaled - pos) / width
            }
            return (if (indistinguishable) 0.002 else 0.055) * displacement + stability
        }
        fun rhythm(center: Int): Double {
            if (center <= 0 || center >= n - 1 || center % width == 0 || center % width == width - 1) return 0.0
            val a = colors[order[center - 1]].tone
            val b = colors[order[center]].tone
            val c = colors[order[center + 1]].tone
            return 0.55 * (abs(a - b) + abs(b - c) - abs(a - c))
        }
        fun localVisual(i: Int, j: Int): Double {
            var score = positionCost(i) + positionCost(j)
            for ((p, w) in neighbors[i]) score += w * distance(order[i], order[p])
            for ((p, w) in neighbors[j]) if (p != i) score += w * distance(order[j], order[p])
            for (p in (listOf(i - 1, i, i + 1, j - 1, j, j + 1)).distinct()) score += rhythm(p)
            return score
        }
        fun groupDistance(p: Int, q: Int): Double {
            val row = abs(p / width - q / width)
            val col = abs(p % width - q % width)
            return (row * 1.5 + col * 0.55).coerceAtMost(6.0) / 6
        }
        fun localCategory(i: Int, j: Int): Double {
            val a = order[i]
            val b = order[j]
            fun cost(id: Int): Double {
                val members = related[id]
                if (members.isEmpty()) return 0.0
                return members.sumOf { other ->
                    if (id == b && other == a) 0.0 else
                        groupDistance(positions[id], positions[other]) *
                            (1.0 / members.size + 1.0 / related[other].size.coerceAtLeast(1))
                }
            }
            // The shared a-b distance is invariant under their swap.
            return cost(a) + cost(b)
        }
        fun swap(i: Int, j: Int) {
            val a = order[i]
            val b = order[j]
            order[i] = b
            order[j] = a
            positions[a] = j
            positions[b] = i
        }
        fun optimize(category: Boolean, rounds: Int, budget: Double) {
            val random = Random(if (category) 733 else 731)
            var visualDrift = 0.0
            for (step in 0 until rounds) {
                val i = random.nextInt(n)
                val j = if (step % 8 == 0) random.nextInt(n) else
                    (i + random.nextInt(-2 * width, 2 * width + 1)).coerceIn(0, n - 1)
                if (i == j) continue
                val before = localVisual(i, j)
                val groupBefore = if (category) localCategory(i, j) else 0.0
                swap(i, j)
                val change = localVisual(i, j) - before
                val groupChange = if (category) localCategory(i, j) - groupBefore else 0.0
                if (change + strength * 1.4 * groupChange > 1e-9 ||
                    (category && visualDrift + change > budget)) {
                    swap(i, j)
                } else if (category) visualDrift += change
            }
        }
        val rounds = (n * 48).coerceIn(192, 12000)
        optimize(false, rounds, 0.0)
        if (strength > 0.0 && related.any { it.isNotEmpty() }) {
            val visual = order.indices.sumOf { p ->
                positionCost(p) + rhythm(p) +
                    neighbors[p].sumOf { (q, w) -> if (q > p) w * distance(order[p], order[q]) else 0.0 }
            }
            // Category preference is soft: aesthetic cost cannot grow without bound.
            optimize(true, rounds, maxOf(if (indistinguishable) n * 0.003 * strength else 0.0, visual * (0.02 + 0.18 * strength)))
        }
        return order.map { items[it] }
    }
}
