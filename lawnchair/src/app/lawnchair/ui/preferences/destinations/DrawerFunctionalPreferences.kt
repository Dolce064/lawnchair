package app.lawnchair.ui.preferences.destinations

import android.content.Context
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.os.Process
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import app.lawnchair.LawnchairLauncher
import app.lawnchair.allapps.DrawerCategories
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences.preferenceManager
import app.lawnchair.ui.preferences.components.controls.ClickablePreference
import app.lawnchair.ui.preferences.components.controls.SliderPreference
import com.android.launcher3.R
import com.android.launcher3.util.ComponentKey
import java.util.UUID

private data class CategoryApp(val key: String, val label: String, val info: LauncherActivityInfo?)

private fun loadCategoryApps(context: Context): List<CategoryApp>? = runCatching {
    val launcherApps = context.getSystemService(LauncherApps::class.java) ?: error("LauncherApps unavailable")
    launcherApps.getActivityList(null, Process.myUserHandle()).map { app ->
        CategoryApp("app:${ComponentKey(app.componentName, app.user)}", app.label.toString(), app)
    }.distinctBy { it.key }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
}.getOrNull()

@Composable
internal fun DrawerFunctionalPreferences() {
    val prefs = preferenceManager()
    val context = LocalContext.current
    val manual = prefs.drawerManualOrder.getAdapter().state.value
    val color = prefs.drawerColorOrder.getAdapter().state.value
    val enabled = manual && color
    val functional = prefs.drawerFunctionalOrder.getAdapter().state.value
    var manager by remember { mutableStateOf(false) }
    var categories by remember { mutableStateOf(DrawerCategories.decode(prefs.drawerCategories.get())) }
    var editor by remember { mutableStateOf<DrawerCategories.Category?>(null) }
    val strength = prefs.drawerCategoryWeight.getAdapter()

    ClickablePreference(
        label = stringResource(R.string.drawer_functional_order),
        subtitle = stringResource(if (enabled && functional) R.string.drawer_category_active else R.string.drawer_functional_order_description),
        onClick = {
            prefs.batchEdit {
                prefs.drawerFunctionalOrder.set(true)
                prefs.drawerColorOrder.set(true)
                prefs.drawerManualOrder.set(true)
            }
            LawnchairLauncher.instance?.recreateIfNotScheduled()
        },
    )
    ClickablePreference(
        label = stringResource(R.string.drawer_category_manage),
        subtitle = stringResource(R.string.drawer_category_manage_description),
        onClick = {
            categories = DrawerCategories.decode(prefs.drawerCategories.get())
            manager = true
        },
    )
    SliderPreference(
        label = stringResource(R.string.drawer_category_strength),
        adapter = strength,
        step = 5,
        valueRange = 0..100,
    )

    fun save(value: List<DrawerCategories.Category>) {
        categories = value
        prefs.drawerCategories.set(DrawerCategories.encode(value))
    }

    if (manager && editor == null) {
        AlertDialog(
            onDismissRequest = {
                manager = false
                if (enabled && functional) LawnchairLauncher.instance?.recreateIfNotScheduled()
            },
            title = { Text(stringResource(R.string.drawer_category_manage)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (categories.isEmpty()) Text(stringResource(R.string.drawer_category_empty))
                    LazyColumn(modifier = Modifier.heightIn(max = 350.dp)) {
                        items(categories, key = { it.id }) { category ->
                            Column(
                                modifier = Modifier.fillMaxWidth().clickable { editor = category }.padding(vertical = 10.dp),
                            ) {
                                Text(category.name, style = MaterialTheme.typography.titleMedium)
                                Text(stringResource(R.string.drawer_category_count, category.apps.size), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    TextButton(onClick = { editor = DrawerCategories.Category(UUID.randomUUID().toString(), "", emptySet()) }) {
                        Text(stringResource(R.string.drawer_category_add))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    manager = false
                    if (enabled && functional) LawnchairLauncher.instance?.recreateIfNotScheduled()
                }) { Text(stringResource(R.string.drawer_category_done)) }
            },
        )
    }

    editor?.let { category ->
        val installed = remember(category.id) { loadCategoryApps(context) }
        val unavailable = stringResource(R.string.drawer_category_unavailable)
        val apps = remember(installed, category.id, unavailable) {
            val visible = installed.orEmpty()
            val keys = visible.map { it.key }.toHashSet()
            visible + category.apps.filterNot { it in keys }.map { CategoryApp(it, "$unavailable: ${it.removePrefix("app:").substringBefore('#')}", null) }
        }
        var name by remember(category.id) { mutableStateOf(category.name) }
        var selected by remember(category.id) { mutableStateOf(category.apps) }
        var query by remember(category.id) { mutableStateOf("") }
        val isExisting = categories.any { it.id == category.id }
        AlertDialog(
            onDismissRequest = { editor = null },
            title = { Text(stringResource(if (isExisting) R.string.drawer_category_edit else R.string.drawer_category_add)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = name, onValueChange = { name = it },
                        label = { Text(stringResource(R.string.drawer_category_name)) },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = query, onValueChange = { query = it },
                        label = { Text(stringResource(R.string.drawer_category_search)) },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    Text(stringResource(R.string.drawer_category_count, selected.size))
                    if (installed == null) Text(stringResource(R.string.drawer_category_load_error))
                    LazyColumn(modifier = Modifier.heightIn(max = 290.dp)) {
                        items(apps.filter { it.label.contains(query, ignoreCase = true) }, key = { it.key }) { app ->
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable {
                                    selected = if (app.key in selected) selected - app.key else selected + app.key
                                },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val image = remember(app.key) {
                                    runCatching { app.info?.getIcon(0)?.toBitmap(64, 64)?.asImageBitmap() }.getOrNull()
                                }
                                if (image != null) Image(image, contentDescription = null, modifier = Modifier.size(32.dp))
                                Text(app.label, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
                                Checkbox(checked = app.key in selected, onCheckedChange = null)
                            }
                        }
                    }
                    if (isExisting) TextButton(onClick = {
                        save(categories.filterNot { it.id == category.id })
                        editor = null
                    }) { Text(stringResource(R.string.drawer_category_delete)) }
                }
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank() && selected.size >= 2, onClick = {
                    val updated = category.copy(name = name.trim(), apps = selected)
                    save(if (isExisting) categories.map { if (it.id == category.id) updated else it } else categories + updated)
                    editor = null
                }) { Text(stringResource(R.string.drawer_category_save)) }
            },
            dismissButton = {
                TextButton(onClick = { editor = null }) { Text(stringResource(R.string.drawer_category_cancel)) }
            },
        )
    }
}
