package app.lawnchair.allapps

fun main() {
    fun expect(actual: List<String>, expected: List<String>) = check(actual == expected) { "Expected $expected but got $actual" }
    val original = listOf("folder:1", "app:A", "app:B", "app:C")
    expect(DrawerManualOrder.sort(original, emptyList()) { it }, original)
    expect(DrawerManualOrder.sort(original, listOf("app:C", "folder:1", "app:A", "app:B")) { it }, listOf("app:C", "folder:1", "app:A", "app:B"))
    expect(DrawerManualOrder.sort(original + "app:D", listOf("app:B", "app:A")) { it }, listOf("app:B", "app:A", "folder:1", "app:C", "app:D"))
    expect(DrawerManualOrder.merge(emptyList(), original), original)
    expect(DrawerManualOrder.merge(listOf("app:A", "app:HIDDEN", "app:B"), listOf("app:B", "app:A", "app:C")), listOf("app:B", "app:HIDDEN", "app:A", "app:C"))
    expect(DrawerManualOrder.merge(listOf("app:A", "app:A", "app:B"), listOf("app:B", "app:B", "app:A")), listOf("app:B", "app:A"))
    expect(DrawerManualOrder.merge(listOf("app:A", "app:B"), emptyList()), listOf("app:A", "app:B"))
    expect(DrawerManualOrder.sort(listOf("app:A#0", "app:A#10"), listOf("app:A#10", "app:A#0")) { it }, listOf("app:A#10", "app:A#0"))
    println("8 manual drawer ordering tests passed.")
}
