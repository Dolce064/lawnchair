package app.lawnchair.allapps

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import com.android.launcher3.allapps.BaseAllAppsAdapter.AdapterItem
import com.android.launcher3.allapps.BaseAllAppsAdapter
import com.android.launcher3.icons.BitmapInfo
import com.android.launcher3.model.data.ItemInfoWithIcon
import java.util.WeakHashMap

/** Sample the launcher's rendered icon rather than the app's unmodified package icon. */
internal class DrawerIconPalette(private val context: Context) {
    private val cache = WeakHashMap<ItemInfoWithIcon, Cached>()
    private data class Cached(val bitmapInfo: BitmapInfo, val flags: Int, val pixels: IntArray)
    private val size = 24

    private fun pixels(item: ItemInfoWithIcon, themed: Boolean, folder: Boolean): IntArray {
        val flags = if (themed) BitmapInfo.FLAG_THEMED else 0
        val keyFlags = flags or (if (folder) 0x10000 else 0)
        cache[item]?.let { if (it.bitmapInfo === item.bitmap && it.flags == keyFlags) return it.pixels }
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        return try {
            // Match BubbleTextView's drawer and folder icon creation paths.
            val drawable = if (folder) item.newIcon(context, flags, themed) else item.newIcon(context, flags)
            drawable.setBounds(0, 0, size, size)
            drawable.draw(Canvas(bitmap))
            val result = IntArray(size * size)
            bitmap.getPixels(result, 0, size, 0, 0, size, size)
            cache[item] = Cached(item.bitmap, keyFlags, result)
            result
        } catch (_: RuntimeException) {
            IntArray(0)
        } finally {
            bitmap.recycle()
        }
    }

    fun palette(item: AdapterItem, themed: Boolean): DrawerColorLayout.Palette {
        val samples = when (item.viewType) {
            BaseAllAppsAdapter.VIEW_TYPE_ICON -> item.itemInfo?.let { pixels(it, themed, false) } ?: IntArray(0)
            BaseAllAppsAdapter.VIEW_TYPE_FOLDER -> item.folderInfo.contents.filterIsInstance<ItemInfoWithIcon>()
                .take(4).flatMap { pixels(it, themed, true).asIterable() }.toIntArray()
            else -> IntArray(0)
        }
        return DrawerColorLayout.sample(samples)
    }

    fun clear() = cache.clear()
}
