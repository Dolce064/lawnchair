package app.lawnchair.allapps

import kotlin.math.abs
import kotlin.random.Random

fun main() {
    fun swatch(rgb: Int) = DrawerColorLayout.sample(IntArray(1024) { rgb or 0xff000000.toInt() })
    fun logo(background: Int, foreground: Int) = DrawerColorLayout.sample(IntArray(1024) { i ->
        val x = i % 32
        val y = i / 32
        (if (x in 9..22 && y in 9..22) foreground else background) or 0xff000000.toInt()
    })
    val red = swatch(0xff0000)
    val pink = swatch(0xff5577)
    val blue = swatch(0x0055ff)
    val gray = swatch(0x808080)
    val white = swatch(0xffffff)
    check(red.chroma > 0.1 && blue.chroma > 0.1)
    check(gray.chroma < 0.001 && white.chroma < 0.001 && white.light > gray.light)
    check(DrawerColorLayout.sample(IntArray(1024)).opacity == 0.0)
    val whiteBlue = logo(0xffffff, 0x0055ff)
    val grayBlue = logo(0xcccccc, 0x0055ff)
    val blackBlue = logo(0x101010, 0x0055ff)
    check(whiteBlue.backgroundShare > 0.70)
    check(whiteBlue.background.l > grayBlue.background.l && grayBlue.background.l > blackBlue.background.l)
    check(whiteBlue.foreground.chroma > 0.1)
    check(DrawerColorLayout.visualDistance(whiteBlue, grayBlue) < DrawerColorLayout.visualDistance(whiteBlue, blackBlue))
    val palette = listOf(red, pink, blue, gray, white, swatch(0x00aa44), swatch(0xffbb00), swatch(0x000000), whiteBlue, grayBlue, blackBlue)
    val data = List(88) { it to palette[it % palette.size] }.shuffled(Random(5))
    val identical = List(8) { it }
    check(DrawerColorLayout.arrange(identical, 4) { gray } == identical)
    fun horizontal(items: List<Pair<Int, DrawerColorLayout.Palette>>, cols: Int) = items.indices.sumOf { i ->
        if (i % cols < cols - 1 && i + 1 < items.size) DrawerColorLayout.visualDistance(items[i].second, items[i + 1].second) else 0.0
    }
    for (cols in listOf(1, 3, 4, 5, 10, 100)) {
        val sorted = DrawerColorLayout.arrange(data, cols) { it.second }
        check(sorted.size == data.size && sorted.toSet() == data.toSet())
        check(sorted == DrawerColorLayout.arrange(data, cols) { it.second })
        check(horizontal(sorted, cols) <= horizontal(data, cols) + 1e-6)
        val functional = DrawerColorLayout.arrange(data, cols, categories = { setOf((it.first % 7).toString()) }, categoryWeight = 0.2) { it.second }
        check(functional.size == data.size && functional.toSet() == data.toSet())
        check(horizontal(functional, cols) <= horizontal(data, cols) + 1e-6)
    }
    val solid = listOf(red, blue, gray, white, pink)
    val stripeInput = List(25) { it to solid[it % 5] }
    val stripeResult = DrawerColorLayout.arrange(stripeInput, 5) { it.second }
    check(horizontal(stripeResult, 5) < 0.01) { "Similar colors should form horizontal rows, not vertical stripes" }
    val related = setOf(0, 4)
    val functional = DrawerColorLayout.arrange(identical, 4, categories = { if (it in related) setOf("pair") else emptySet() }, categoryWeight = 1.0) { gray }
    val a = functional.indexOf(0)
    val b = functional.indexOf(4)
    check(a / 4 == b / 4 && abs(a % 4 - b % 4) == 1) { "Equal-color category members should become horizontal neighbors" }
    // Different brand hues should not break up coherent white and dark icon rows.
    val backgrounds = listOf(0xffffff, 0x101010)
    val foregrounds = listOf(0xff0000, 0x0055ff, 0x00aa44, 0xffbb00)
    val mixed = backgrounds.flatMap { bg -> foregrounds.map { fg -> logo(bg, fg) } }
        .withIndex().map { it.index to it.value }.shuffled(Random(9))
    val coherent = DrawerColorLayout.arrange(mixed, 4) { it.second }
    check(coherent.chunked(4).all { row ->
        row.all { it.second.background.l > 0.75 } || row.all { it.second.background.l < 0.40 }
    }) { "White and dark backgrounds should occupy separate coherent rows" }
    val plain = logo(0xffffff, 0x0055ff)
    val detailed = DrawerColorLayout.sample(IntArray(1024) { i ->
        (if ((i + i / 32) % 2 == 0) 0xffffff else 0x0055ff) or 0xff000000.toInt()
    })
    check(detailed.complexity > plain.complexity) { "Fine detail must be distinguished from a simple logo" }
    val circle = DrawerColorLayout.sample(IntArray(1024) { i ->
        val x = i % 32 - 15.5
        val y = i / 32 - 15.5
        if (x * x + y * y <= 15.5 * 15.5) 0xff0055ff.toInt() else 0
    })
    check(circle.cornerFill < blue.cornerFill && circle.mass < blue.mass)
    check(DrawerColorLayout.arrange(emptyList<Int>(), 4) { gray }.isEmpty())
    println("V2 horizontal rows, background consistency, detail/shape, deterministic permutation, and functional category checks passed.")
}
