package app.lawnchair.allapps

import kotlin.math.sqrt
import kotlin.random.Random

fun main() {
    fun swatch(rgb: Int) = DrawerColorLayout.sample(IntArray(576) { rgb or 0xff000000.toInt() })
    val red = swatch(0xff0000)
    val pink = swatch(0xff5577)
    val blue = swatch(0x0055ff)
    val gray = swatch(0x808080)
    val white = swatch(0xffffff)
    check(red.chroma > 0.1 && blue.chroma > 0.1)
    check(gray.chroma < 0.001 && white.chroma < 0.001 && white.light > gray.light)
    check(DrawerColorLayout.sample(IntArray(576)).chroma == 0.0)
    val accent = DrawerColorLayout.sample(IntArray(576) { if (it < 144) 0xff0000 or 0xff000000.toInt() else -1 })
    check(accent.chroma > 0.05)
    val data = List(80) { it to listOf(red, pink, blue, gray, white, swatch(0x00aa44), swatch(0xffbb00), swatch(0x000000))[it % 8] }
        .shuffled(Random(5))
    val identical = List(8) { it }
    check(DrawerColorLayout.arrange(identical, 4) { gray } == identical)
    for (cols in listOf(1, 3, 4, 5, 10, 100)) {
        val sorted = DrawerColorLayout.arrange(data, cols) { it.second }
        check(sorted.size == data.size && sorted.toSet() == data.toSet())
        check(sorted == DrawerColorLayout.arrange(data, cols) { it.second })
        fun distance(a: DrawerColorLayout.Palette, b: DrawerColorLayout.Palette): Double =
            sqrt(0.45 * (a.light-b.light)*(a.light-b.light) +
                2.4 * ((a.a-b.a)*(a.a-b.a)+(a.b-b.b)*(a.b-b.b)) +
                0.35 * (a.tone-b.tone)*(a.tone-b.tone))
        fun energy(items: List<Pair<Int, DrawerColorLayout.Palette>>): Double =
            items.indices.sumOf { i ->
                (if (i % cols < cols - 1 && i + 1 < items.size) distance(items[i].second, items[i+1].second) else 0.0) +
                (if (i + cols < items.size) distance(items[i].second, items[i+cols].second) else 0.0)
            }
        check(energy(sorted) <= energy(data)) { "Grid harmony did not improve for width $cols" }
    }
    check(DrawerColorLayout.arrange(emptyList<Int>(), 4) { gray }.isEmpty())
    println("Color extraction, neutral handling, deterministic order, no lost entries, and grid harmony checks passed.")
}
