package app.lawnchair.allapps

import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import app.lawnchair.data.folder.FolderEntry
import app.lawnchair.data.folder.model.FolderViewModel
import app.lawnchair.preferences.PreferenceManager
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.util.categorizeAppsWithSystemAndGoogle
import app.lawnchair.util.observeOnce
import com.android.launcher3.InvariantDeviceProfile.OnIDPChangeListener
import com.android.launcher3.allapps.AllAppsStore
import com.android.launcher3.allapps.AlphabeticalAppsList
import com.android.launcher3.allapps.BaseAllAppsAdapter
import com.android.launcher3.allapps.BaseAllAppsAdapter.AdapterItem
import com.android.launcher3.allapps.PrivateProfileManager
import com.android.launcher3.allapps.WorkProfileManager
import com.android.launcher3.model.data.AppInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.util.ComponentKey
import com.android.launcher3.views.ActivityContext
import com.patrykmichalik.opto.core.onEach
import java.util.function.Predicate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

@Suppress("SYNTHETIC_PROPERTY_WITHOUT_JAVA_ORIGIN")
class LawnchairAlphabeticalAppsList<T>(
    private val context: T,
    private val appsStore: AllAppsStore<T>,
    workProfileManager: WorkProfileManager?,
    privateProfileManager: PrivateProfileManager?,
    private val personalDrawer: Boolean,
) : AlphabeticalAppsList<T>(context, appsStore, workProfileManager, privateProfileManager),
    OnIDPChangeListener,
    DefaultLifecycleObserver
    where T : Context, T : ActivityContext {

    private var hiddenApps: Set<String> = setOf()
    private val prefs2 = PreferenceManager2.getInstance(context)
    private val prefs = PreferenceManager.getInstance(context)

    private val viewModel = FolderViewModel(context.applicationContext as Application)
    private val folderList = mutableListOf<FolderEntry>()
    private val filteredList = mutableListOf<AppInfo>()
    private val manualKeys = mutableSetOf<String>()
    private var manualDragInProgress = false
    private var manualDragChanged = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private val iconPalette by lazy { DrawerIconPalette(context) }
    private var lastPaletteSignature: List<Pair<String?, DrawerColorLayout.Palette>>? = null
    private var lastPaletteColumns = 0
    private var lastCategorySignature = ""
    private var lastColorKeys: List<String> = emptyList()
    private data class LayoutRequest(
        val signature: List<Pair<String?, DrawerColorLayout.Palette>>,
        val columns: Int,
        val categorySignature: String,
    )
    private var pendingColorRequest: LayoutRequest? = null
    private var colorJob: Job? = null

    private fun cancelColorWork() {
        pendingColorRequest = null
        colorJob?.cancel()
        colorJob = null
    }

    fun isManualOrderEnabled() = personalDrawer && prefs.drawerList.get() && prefs.drawerManualOrder.get()

    private fun entryKey(item: AdapterItem): String? = when (item.viewType) {
        BaseAllAppsAdapter.VIEW_TYPE_ICON -> item.itemInfo?.toComponentKey()?.let { "app:$it" }
        BaseAllAppsAdapter.VIEW_TYPE_FOLDER -> item.folderInfo.id.takeIf { it != ItemInfo.NO_ID }?.let { "folder:$it" }
        else -> null
    }

    private fun readManualOrder(): List<String> = runCatching {
        val array = JSONArray(prefs.drawerManualOrderKeys.get())
        List(array.length()) { array.getString(it) }.distinct()
    }.getOrDefault(emptyList())

    fun canMovePosition(position: Int): Boolean = isManualOrderEnabled() && !hasSearchResults() &&
        mAdapterItems.getOrNull(position)?.let(::entryKey)?.let { it in manualKeys } == true

    fun beginManualDrag() {
        manualDragInProgress = true
        manualDragChanged = false
    }

    fun moveManualEntry(from: Int, to: Int): Boolean {
        if (!manualDragInProgress || from == to || !canMovePosition(from) || !canMovePosition(to)) return false
        val range = minOf(from, to)..maxOf(from, to)
        if (range.any { !canMovePosition(it) }) return false
        val rowPositions = range.map { mAdapterItems[it].rowIndex to mAdapterItems[it].rowAppIndex }
        mAdapterItems.add(to, mAdapterItems.removeAt(from))
        range.forEachIndexed { index, position ->
            mAdapterItems[position].rowIndex = rowPositions[index].first
            mAdapterItems[position].rowAppIndex = rowPositions[index].second
        }
        manualDragChanged = true
        return true
    }

    fun finishManualDrag() {
        if (!manualDragInProgress) return
        if (manualDragChanged) {
            val visible = mAdapterItems.mapNotNull(::entryKey).filter { it in manualKeys }
            prefs.batchEdit {
                prefs.drawerManualOrderKeys.set(JSONArray(DrawerManualOrder.merge(readManualOrder(), visible)).toString())
                prefs.drawerColorOrder.set(false)
            }
        }
        manualDragInProgress = false
        manualDragChanged = false
        // Apply any app/folder updates deferred during the gesture after RecyclerView settles.
        mainHandler.post { updateAdapterItems() }
    }

    override fun updateAdapterItems() {
        if (manualDragInProgress) return
        if (!isManualOrderEnabled() || !prefs.drawerColorOrder.get()) cancelColorWork()
        manualKeys.clear()
        super.updateAdapterItems()
    }

    private fun addManualEntries(items: List<AdapterItem>, startPosition: Int): Int {
        val ordered = if (prefs.drawerColorOrder.get()) {
            val columns = context.deviceProfile.numShownAllAppsColumns.coerceAtLeast(1)
            val themed = prefs.drawerThemedIcons.get()
            val palettes = items.associateWith { iconPalette.palette(it, themed) }
            val signature = items.map { entryKey(it) to palettes.getValue(it) }
            val functional = prefs.drawerFunctionalOrder.get()
            val categoryJson = if (functional) prefs.drawerCategories.get() else "[]"
            val weight = if (functional) prefs.drawerCategoryWeight.get().coerceIn(0, 100) else 0
            val categorySignature = "$functional:$weight:$categoryJson"
            val request = LayoutRequest(signature, columns, categorySignature)
            val cached = signature == lastPaletteSignature && columns == lastPaletteColumns &&
                categorySignature == lastCategorySignature
            if (cached) {
                cancelColorWork()
                DrawerManualOrder.sort(items, lastColorKeys, ::entryKey)
            } else if (items.size <= 40 || signature.any { it.first == null }) {
                // Small drawers are cheap and can render correctly on the first frame.
                cancelColorWork()
                val memberships = DrawerCategories.memberships(DrawerCategories.decode(categoryJson))
                val currentEntries = items.mapNotNull { item -> entryKey(item)?.let { it to item } }.toMap()
                val previous = lastColorKeys.mapNotNull(currentEntries::get)
                val arranged = DrawerColorLayout.arrange(
                    items,
                    columns,
                    categories = { memberships[entryKey(it)].orEmpty() },
                    categoryWeight = weight / 100.0,
                    previous = previous,
                ) { palettes.getValue(it) }
                lastCategorySignature = categorySignature
                lastColorKeys = arranged.mapNotNull(::entryKey)
                lastPaletteSignature = signature
                lastPaletteColumns = columns
                arranged
            } else {
                // Only immutable palette/key snapshots cross threads, never Android drawables or
                // adapter entries. Until the result is ready, preserve the previous visible order.
                if (pendingColorRequest != request) {
                    cancelColorWork()
                    pendingColorRequest = request
                    val keys = signature.map { requireNotNull(it.first) }
                    val snapshots = signature.map { it.second }
                    val memberships = DrawerCategories.memberships(DrawerCategories.decode(categoryJson))
                    val indices = keys.withIndex().associate { it.value to it.index }
                    val previous = lastColorKeys.mapNotNull(indices::get)
                    colorJob = context.lifecycleScope.launch {
                        try {
                            val arranged = withContext(Dispatchers.Default) {
                                DrawerColorLayout.arrange(
                                    snapshots.indices.toList(),
                                    columns,
                                    categories = { memberships[keys[it]].orEmpty() },
                                    categoryWeight = weight / 100.0,
                                    previous = previous,
                                ) { snapshots[it] }.map { keys[it] }
                            }
                            if (pendingColorRequest == request) {
                                pendingColorRequest = null
                                colorJob = null
                                lastColorKeys = arranged
                                lastCategorySignature = categorySignature
                                lastPaletteSignature = signature
                                lastPaletteColumns = columns
                                if (isManualOrderEnabled() && prefs.drawerColorOrder.get()) updateAdapterItems()
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            if (pendingColorRequest == request) {
                                pendingColorRequest = null
                                colorJob = null
                            }
                            Log.w(TAG, "Unable to optimize drawer color layout", error)
                        }
                    }
                }
                DrawerManualOrder.sort(items, lastColorKeys, ::entryKey)
            }
        } else {
            DrawerManualOrder.sort(items, readManualOrder(), ::entryKey)
        }
        manualKeys.addAll(ordered.mapNotNull(::entryKey))
        mAdapterItems.addAll(ordered)
        // Alphabetical shortcuts would be misleading. Use at most ten position-based sections.
        val sectionSize = maxOf(1, (ordered.size + 9) / 10)
        ordered.indices.filter { it % sectionSize == 0 }.forEach { index ->
            fastScrollerSections.add(AlphabeticalAppsList.FastScrollSectionInfo((index / sectionSize + 1).toString(), startPosition + index))
        }
        return startPosition + ordered.size
    }

    init {
        context.deviceProfile.inv.addOnChangeListener(this)
        context.lifecycle.addObserver(this)
        try {
            prefs2.hiddenApps.onEach(launchIn = context.lifecycleScope) {
                hiddenApps = it
                onAppsUpdated()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to initialize hidden apps", t)
        }
        observeFolders()
    }

    override fun onDestroy(owner: LifecycleOwner) {
        context.deviceProfile.inv.removeOnChangeListener(this)
        cancelColorWork()
        mainHandler.removeCallbacksAndMessages(null)
    }

    private fun observeFolders() {
        viewModel.folders.observeOnce(context) { folders ->
            if (folders != null) {
                folderList.clear()
                folderList.addAll(folders)
                updateAdapterItems()
            }
        }
    }

    override fun updateItemFilter(itemFilter: Predicate<ItemInfo>?) {
        mItemFilter = Predicate { info ->
            require(info is AppInfo) { "`info` must be an instance of `AppInfo`." }
            val componentKey = info.toComponentKey().toString()
            (itemFilter?.test(info) != false) && !hiddenApps.contains(componentKey)
        }
        onAppsUpdated()
    }

    override fun addAppsWithSections(appList: List<AppInfo?>?, startPosition: Int): Int {
        if (appList.isNullOrEmpty()) return startPosition
        val drawerListDefault = prefs.drawerList.get()
        filteredList.clear()
        var position = startPosition

        // Show app drawer folders only on main profile, to prevent state complexity
        if (isWorkOrPrivateSpace(appList)) return super.addAppsWithSections(appList, position)

        if (!drawerListDefault) {
            val validApps = appList.mapNotNull { it }
            val finalCategorizedApps = categorizeAppsWithSystemAndGoogle(validApps, context)

            finalCategorizedApps.forEach { (category, apps) ->
                if (apps.size == 1) {
                    mAdapterItems.add(AdapterItem.asApp(apps.first()))
                } else {
                    val folderInfo = FolderInfo().apply {
                        title = category
                        apps.forEach { add(it) }
                    }
                    mAdapterItems.add(AdapterItem.asFolder(folderInfo))
                }
                position++
            }
        } else {
            val manualEntries = if (isManualOrderEnabled()) mutableListOf<AdapterItem>() else null
            folderList.forEach { folderEntry ->
                val resolvedApps = folderEntry.itemComponentKeys.mapNotNull { keyString ->
                    val componentKey = ComponentKey.fromString(keyString) ?: return@mapNotNull null
                    appsStore.getApp(componentKey) as? AppInfo
                }

                val minFolderSize = if (prefs.hideSingleAppFolders.get()) 2 else 1
                if (resolvedApps.size >= minFolderSize) {
                    val folderInfo = FolderInfo().apply {
                        id = folderEntry.id
                        title = folderEntry.title
                        resolvedApps.forEach { add(it) }
                    }
                    val item = AdapterItem.asFolder(folderInfo)
                    if (manualEntries != null) {
                        manualEntries.add(item)
                    } else {
                        mAdapterItems.add(item)
                        position++
                    }

                    if (prefs.folderApps.get()) {
                        filteredList.addAll(resolvedApps)
                    }
                }
            }
            val remainingApps = appList.filterNot { app -> filteredList.contains(app) && prefs.folderApps.get() }
            position = if (manualEntries != null) {
                remainingApps.filterNotNull().forEach { manualEntries.add(AdapterItem.asApp(it)) }
                addManualEntries(manualEntries, position)
            } else {
                super.addAppsWithSections(remainingApps, position)
            }
        }

        return position
    }

    override fun onIdpChanged(modelPropertiesChanged: Boolean) {
        onAppsUpdated()
    }
}
