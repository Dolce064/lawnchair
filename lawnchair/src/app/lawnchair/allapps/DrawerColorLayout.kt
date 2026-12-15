package app.lawnchair.allapps

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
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
        val complexity: Double = 0.0,
        val cornerFill: Double = 0.0,
        val mass: Double = 1.0,
        val colorEntropy: Double = 0.0,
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
        val raster = arrayOfNulls<Color>(pixels.size)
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
                val color = lab(p)
                raster[index] = color
                add(Pixel(color, alpha, edge))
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
        val allBins = bins(samples)
        val histogram = allBins.take(8).map { Swatch(it.color(), it.w / total) }
        // Color entropy plus local gradients distinguishes illustrated/photo icons from logos.
        val entropy = allBins.sumOf {
            val p = it.w / total
            -p * kotlin.math.ln(p)
        }.div(kotlin.math.ln(32.0)).coerceIn(0.0, 1.0)
        var edgeSum = 0.0
        var edgeCount = 0
        var cornerCount = 0
        var cornersFilled = 0
        var radialMass = 0.0
        if (square) {
            for (i in raster.indices) {
                val x = (i % side + 0.5) / side - 0.5
                val y = (i / side + 0.5) / side - 0.5
                val corner = abs(x) >= 0.30 && abs(y) >= 0.30
                if (corner) cornerCount++
                val current = raster[i] ?: continue
                if (corner) cornersFilled++
                radialMass += 1.0 - hypot(x, y).coerceAtMost(1.0) * 0.35
                // Do not count the outer transparent silhouette as internal detail.
                if (i % side + 1 < side) raster[i + 1]?.let {
                    edgeSum += delta(current, it).coerceAtMost(0.5)
                    edgeCount++
                }
                if (i + side < raster.size) raster[i + side]?.let {
                    edgeSum += delta(current, it).coerceAtMost(0.5)
                    edgeCount++
                }
            }
        }
        val texture = if (edgeCount == 0) 0.0 else (edgeSum / edgeCount * 5).coerceIn(0.0, 1.0)
        val opacity = total / pixels.size
        val complexity = 0.65 * texture + 0.35 * entropy
        val cornerFill = if (cornerCount == 0) opacity else cornersFilled.toDouble() / cornerCount
        val mass = if (square) radialMass / pixels.size else opacity
        return Palette(
            accent.l, accent.a * confidence, accent.b * confidence, tone,
            bg, share, fg, histogram, contrast, opacity, complexity, cornerFill, mass, entropy,
        )
    }

    private fun surface(p: Palette): Color {
        // Large coherent backgrounds define the visual surface, not a small saturated logo.
        val w = p.backgroundShare.coerceIn(0.0, 1.0)
        return Color(
            p.background.l * w + p.tone * (1 - w),
            p.background.a * w + p.a * (1 - w),
            p.background.b * w + p.b * (1 - w),
        )
    }

    private fun paletteDistance(x: Palette, y: Palette): Double {
        val surface = delta(surface(x), surface(y))
        val accent = delta(Color(x.light, x.a, x.b), Color(y.light, y.a, y.b))
        val commonBg = minOf(x.backgroundShare, y.backgroundShare)
        val bg = commonBg * delta(x.background, y.background)
        fun histogram(a: List<Swatch>, b: List<Swatch>): Double =
            if (a.isEmpty() || b.isEmpty()) 0.0 else
                a.sumOf { s -> s.share * b.minOf { delta(s.color, it.color) } }
        val distribution = (histogram(x.swatches, y.swatches) + histogram(y.swatches, x.swatches)) / 2
        return 0.32 * surface + 0.21 * bg + 0.14 * distribution +
            0.12 * accent + 0.07 * delta(x.foreground, y.foreground) +
            0.08 * abs(x.tone - y.tone) + 0.04 * abs(x.contrast - y.contrast) +
            0.06 * abs(x.complexity - y.complexity) + 0.025 * abs(x.colorEntropy - y.colorEntropy) +
            0.09 * abs(x.opacity - y.opacity) + 0.05 * abs(x.cornerFill - y.cornerFill) +
            0.05 * abs(x.mass - y.mass) + 0.05 * abs(x.backgroundShare - y.backgroundShare)
    }

    fun visualDistance(x: Palette, y: Palette) = paletteDistance(x, y)

    /** A visual region is inferred from the visible surface, not the app name or category. */
    private fun region(p: Palette): Int {
        val s = surface(p)
        if (p.opacity < 0.38) return 1
        if (p.backgroundShare >= 0.44 && p.background.chroma < 0.075) {
            if (p.background.l >= 0.79) return 2
            if (p.background.l <= 0.40) return 4
        }
        if (s.l <= 0.30) return 4
        if (s.chroma < 0.035 && p.chroma < 0.06) return if (s.l >= 0.79) 2 else 3
        return 0
    }

    private fun hueRank(c: Color): Double = (c.hue - 20 + 360) % 360

    private data class RowProfile(val color: Color, val tone: Double, val region: Double, val complexity: Double)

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
        val rows = (n + width - 1) / width
        val colors = items.map(palette)
        val surfaces = colors.map(::surface)
        val regions = colors.map(::region)
        val strength = categoryWeight.coerceIn(0.0, 1.0)
        val identical = colors.all { paletteDistance(colors.first(), it) < 0.008 }
        if (strength == 0.0 && identical) return items
        val oldRanks = previous.withIndex().associate { it.value to it.index }
        val prior = IntArray(n) { oldRanks[items[it]] ?: -1 }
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

        val byRegion = items.indices.sortedWith(
            compareBy<Int> { regions[it] }
                .thenBy { if (regions[it] == 0 || regions[it] == 1) (hueRank(surfaces[it]) / 30).toInt() else 0 }
                .thenByDescending { surfaces[it].l }
                .thenBy { hueRank(colors[it].foreground) }
                .thenBy { it },
        )
        val anchor = IntArray(n)
        byRegion.forEachIndexed { pos, id -> anchor[id] = pos / width }
        val order = IntArray(n) { it }
        val positions = IntArray(n) { it }
        fun load(seed: IntArray) {
            seed.copyInto(order)
            order.forEachIndexed { pos, id -> positions[id] = pos }
        }
        fun swap(i: Int, j: Int) {
            val a = order[i]
            val b = order[j]
            order[i] = b
            order[j] = a
            positions[a] = j
            positions[b] = i
        }
        fun bounds(row: Int): IntRange = row * width until minOf(n, (row + 1) * width)

        fun profile(row: Int): RowProfile {
            val cells = bounds(row)
            val count = cells.count().toDouble()
            var l = 0.0
            var a = 0.0
            var b = 0.0
            var tone = 0.0
            var region = 0.0
            var complexity = 0.0
            for (pos in cells) {
                val id = order[pos]
                l += surfaces[id].l
                a += surfaces[id].a
                b += surfaces[id].b
                tone += colors[id].tone
                region += regions[id]
                complexity += colors[id].complexity
            }
            return RowProfile(Color(l / count, a / count, b / count), tone / count, region / count, complexity / count)
        }

        fun rowCost(row: Int): Double {
            val cells = bounds(row)
            val size = cells.count()
            if (size == 0) return 0.0
            var pairs = 0.0
            var adjacent = 0.0
            var rhythm = 0.0
            var position = 0.0
            for (p in cells) {
                val id = order[p]
                // All pairs, not just neighboring cells, discourage rows with unrelated ends.
                for (q in p + 1..cells.last) {
                    val other = order[q]
                    val d = distance(id, other)
                    val mixedRegion = if (regions[id] != regions[other]) {
                        val gap = abs(regions[id] - regions[other])
                        0.09 + 0.025 * gap
                    } else 0.0
                    pairs += d + 0.45 * d * d + mixedRegion
                }
                if (p < cells.last) adjacent += distance(id, order[p + 1])
                if (p > cells.first && p < cells.last) {
                    val a = surfaces[order[p - 1]].l
                    val b = surfaces[id].l
                    val c = surfaces[order[p + 1]].l
                    rhythm += abs(a - b) + abs(b - c) - abs(a - c)
                }
                if (!identical) {
                    position += 0.012 * abs(anchor[id] - row) / rows.coerceAtLeast(1)
                    if (prior[id] >= 0) {
                        val scaled = prior[id] * (n - 1.0) / (previous.size - 1).coerceAtLeast(1)
                        position += 0.015 * abs(scaled - p) / n
                    }
                }
            }
            // Approximately 70:30 cohesion vs. continuity, normalized for row width.
            return size * (0.68 * pairs / (size * (size - 1) / 2).coerceAtLeast(1) +
                0.27 * adjacent / (size - 1).coerceAtLeast(1) +
                0.05 * rhythm / (size - 2).coerceAtLeast(1)) + position
        }

        fun transition(row: Int): Double {
            if (row < 0 || row >= rows - 1) return 0.0
            val a = profile(row)
            val b = profile(row + 1)
            val reverseRegion = (a.region - b.region).coerceAtLeast(0.0)
            // Evaluate row-to-row flow instead of optimizing vertical stripes.
            return width * (0.12 * delta(a.color, b.color) + 0.04 * abs(a.tone - b.tone) +
                0.025 * abs(a.complexity - b.complexity) + 0.06 * reverseRegion)
        }
        fun visual(): Double = (0 until rows).sumOf { rowCost(it) + transition(it) }
        fun localVisual(affected: IntArray): Double {
            val transitions = affected.flatMap { listOf(it - 1, it) }.distinct()
            return affected.sumOf(::rowCost) + transitions.sumOf(::transition)
        }

        val groups = if (strength > 0.0) items.map(categories) else List(n) { emptySet<String>() }
        val members = mutableMapOf<String, MutableList<Int>>()
        for (id in groups.indices) for (group in groups[id]) members.getOrPut(group) { mutableListOf() }.add(id)
        val related = Array(n) { id ->
            groups[id].flatMap { members[it].orEmpty() }.distinct().filter { it != id }.toIntArray()
        }
        fun groupDistance(a: Int, b: Int): Double {
            val p = positions[a]
            val q = positions[b]
            val r = abs(p / width - q / width)
            val col = abs(p % width - q % width)
            return (r * 1.6 + col * 0.48).coerceAtMost(6.0) / 6
        }
        fun groupCost(moved: IntArray): Double {
            var score = 0.0
            for (id in moved) for (other in related[id]) {
                if (other in moved && other < id) continue
                score += groupDistance(id, other) *
                    (1.0 / related[id].size + 1.0 / related[other].size) * 0.5
            }
            return score
        }

        // A move consists of disjoint swaps; whole-row and short-block swaps can escape
        // local minima that cannot be reached by a single icon swap.
        fun proposal(random: Random, step: Int): List<Pair<Int, Int>> {
            val i = random.nextInt(n)
            if (rows > 1 && step % 13 == 0) {
                val a = i / width
                val b = random.nextInt(rows)
                if (a != b && bounds(a).count() == bounds(b).count()) {
                    return bounds(a).zip(bounds(b))
                }
            }
            if (width >= 3 && step % 11 == 0) {
                val row = bounds(i / width)
                return row.zip(row.reversed()).take(row.count() / 2)
            }
            if (rows > 1 && width >= 2 && step % 7 == 0) {
                val a = i / width
                val b = random.nextInt(rows)
                if (a != b) {
                    val size = minOf(bounds(a).count(), bounds(b).count())
                    if (size >= 2) {
                        val k = random.nextInt(size - 1)
                        return listOf(a * width + k to b * width + k, a * width + k + 1 to b * width + k + 1)
                    }
                }
            }
            val j = when {
                step % 5 == 0 -> random.nextInt(n)
                step % 3 == 0 -> bounds(i / width).let { random.nextInt(it.first, it.last + 1) }
                else -> (i + random.nextInt(-2 * width, 2 * width + 1)).coerceIn(0, n - 1)
            }
            return if (i == j) emptyList() else listOf(i to j)
        }

        val maxRounds = (n * 65).coerceIn(350, 9000) / maxOf(1, width / 12)
        fun improve(seed: IntArray, randomSeed: Int, rounds: Int, category: Boolean, limit: Double): IntArray {
            load(seed)
            val random = Random(randomSeed)
            var currentVisual = visual()
            val all = IntArray(n) { it }
            var currentGroup = if (category) groupCost(all) else 0.0
            val importance = if (category) strength * 1.8 else 0.0
            var bestScore = currentVisual + importance * currentGroup
            var best = order.copyOf()
            for (step in 0 until rounds) {
                val moves = proposal(random, step)
                if (moves.isEmpty()) continue
                val cells = moves.flatMap { listOf(it.first, it.second) }.distinct()
                val affected = cells.map { it / width }.distinct().toIntArray()
                val moved = cells.map { order[it] }.toIntArray()
                val before = localVisual(affected)
                val beforeGroup = if (category) groupCost(moved) else 0.0
                moves.forEach { (i, j) -> swap(i, j) }
                val nextVisual = currentVisual + localVisual(affected) - before
                val nextGroup = currentGroup + if (category) groupCost(moved) - beforeGroup else 0.0
                val change = nextVisual - currentVisual + importance * (nextGroup - currentGroup)
                val progress = step.toDouble() / rounds.coerceAtLeast(1)
                val temperature = if (progress < 0.80) 0.10 * (1 - progress / 0.80).pow(2) else 0.0
                val accepted = nextVisual <= limit + 1e-8 &&
                    (change <= 1e-10 || (temperature > 0 && random.nextDouble() < exp(-change / temperature)))
                if (accepted) {
                    currentVisual = nextVisual
                    currentGroup = nextGroup
                    val score = currentVisual + importance * currentGroup
                    if (score < bestScore - 1e-9) {
                        bestScore = score
                        best = order.copyOf()
                    }
                } else moves.asReversed().forEach { (i, j) -> swap(i, j) }
            }
            return best
        }

        // Initial candidates all fill the drawer left-to-right; never use column-major seeds.
        val seeds = mutableListOf(byRegion.toIntArray())
        seeds.add(items.indices.sortedWith(compareBy<Int> { regions[it] }.thenBy { hueRank(surfaces[it]) }.thenByDescending { surfaces[it].l }).toIntArray())
        seeds.add(items.indices.sortedWith(compareBy<Int> { regions[it] }.thenByDescending { surfaces[it].l }.thenBy { hueRank(colors[it].foreground) }).toIntArray())
        seeds.add(items.indices.sortedWith(compareBy<Int> { if (colors[it].chroma < 0.035) 360.0 + (1 - colors[it].tone) * 90 else hueRank(Color(colors[it].light, colors[it].a, colors[it].b)) }.thenByDescending { colors[it].tone }).toIntArray())
        // Greedy row formation from the strongest visual match to the entire current row.
        if (n <= 350 && width > 1) {
            val remaining = byRegion.toMutableList()
            val greedy = mutableListOf<Int>()
            while (remaining.isNotEmpty()) {
                val row = mutableListOf(remaining.removeAt(0))
                while (row.size < width && remaining.isNotEmpty()) {
                    val best = remaining.indices.minByOrNull { index ->
                        val id = remaining[index]
                        row.sumOf { distance(it, id) + if (regions[it] == regions[id]) 0.0 else 0.12 } / row.size +
                            0.025 * abs(anchor[id] - greedy.size / width) / rows
                    } ?: 0
                    row.add(remaining.removeAt(best))
                }
                greedy.addAll(row)
            }
            seeds.add(greedy.toIntArray())
        }
        if (previous.isNotEmpty()) {
            seeds.add(items.indices.sortedBy { if (prior[it] >= 0) prior[it] else previous.size + anchor[it] }.toIntArray())
        }
        var best = seeds.first()
        var bestCost = Double.POSITIVE_INFINITY
        val distinctSeeds = seeds.distinctBy { it.toList() }
        for ((index, seed) in distinctSeeds.withIndex()) {
            load(seed)
            val initial = visual()
            if (initial < bestCost) {
                bestCost = initial
                best = seed
            }
            val candidate = improve(seed, 731 + index, maxOf(100, maxRounds / distinctSeeds.size), false, Double.POSITIVE_INFINITY)
            load(candidate)
            val score = visual()
            if (score < bestCost - 1e-9) {
                bestCost = score
                best = candidate
            }
        }
        best = improve(best, 821, maxRounds / 2, false, Double.POSITIVE_INFINITY)
        load(best)
        if (strength > 0 && related.any { it.isNotEmpty() }) {
            val baseline = visual()
            // Keep an explicit ceiling on total visual degradation, regardless of category count.
            val budget = baseline * (0.01 + 0.12 * strength)
            best = improve(best, 911, maxRounds, true, baseline + budget)
        }
        return best.map { items[it] }
    }
}
