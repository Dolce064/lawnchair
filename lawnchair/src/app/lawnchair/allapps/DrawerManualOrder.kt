package app.lawnchair.allapps

/** Stable ordering of drawer entries, independent of grid size and display labels. */
internal object DrawerManualOrder {
    fun <T> sort(items: List<T>, saved: List<String>, key: (T) -> String?): List<T> {
        val ranks = saved.distinct().withIndex().associate { it.value to it.index }
        // Kotlin's stable sort leaves newly installed apps in their original alphabetical order.
        return items.sortedBy { ranks[key(it)] ?: Int.MAX_VALUE }
    }

    /** Keep keys for temporarily hidden apps/folders, and append newly visible entries. */
    fun merge(saved: List<String>, visible: List<String>): List<String> {
        val uniqueVisible = visible.distinct()
        val visibleSet = uniqueVisible.toHashSet()
        val queue = ArrayDeque(uniqueVisible)
        return buildList {
            saved.distinct().forEach { key ->
                if (key in visibleSet) {
                    if (queue.isNotEmpty()) add(queue.removeFirst())
                } else {
                    add(key)
                }
            }
            addAll(queue)
        }
    }
}
