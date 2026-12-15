package app.lawnchair.allapps

import org.json.JSONArray
import org.json.JSONObject

/** User-defined, independent of icon labels or folder membership. */
internal object DrawerCategories {
    data class Category(val id: String, val name: String, val apps: Set<String>)

    fun decode(raw: String): List<Category> = runCatching {
        val array = JSONArray(raw)
        buildList {
            for (i in 0 until array.length()) {
                val entry = array.optJSONObject(i) ?: continue
                val id = entry.optString("id")
                val name = entry.optString("name")
                val apps = entry.optJSONArray("apps") ?: continue
                val keys = buildSet {
                    for (j in 0 until apps.length()) {
                        val key = apps.optString(j)
                        if (key.startsWith("app:")) add(key)
                    }
                }
                if (id.isNotBlank() && name.isNotBlank() && keys.isNotEmpty()) add(Category(id, name, keys))
            }
        }.distinctBy { it.id }
    }.getOrDefault(emptyList())

    fun encode(categories: List<Category>): String = JSONArray().apply {
        categories.forEach { category ->
            put(JSONObject().apply {
                put("id", category.id)
                put("name", category.name)
                put("apps", JSONArray(category.apps.sorted()))
            })
        }
    }.toString()

    fun memberships(categories: List<Category>): Map<String, Set<String>> = buildMap<String, MutableSet<String>> {
        categories.forEach { category ->
            category.apps.forEach { key -> getOrPut(key) { mutableSetOf() }.add(category.id) }
        }
    }
}
