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
    private data class Cached(val bitmapInfo: BitmapInfo, val flags: Int, val configuration: Int, val pixels: IntArray, val palette: DrawerColorLayout.Palette)
    private val size = 32

    private fun pixels(item: ItemInfoWithIcon, themed: Boolean, folder: Boolean): IntArray {
        val flags = if (themed) BitmapInfo.FLAG_THEMED else 0
        val keyFlags = flags or (if (folder) 0x10000 else 0)
        val configuration = context.resources.configuration.hashCode()
        cache[item]?.let {
            if (it.bitmapInfo === item.bitmap && it.flags == keyFlags && it.configuration == configuration) return it.pixels
        }
        cache.remove(item)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        return try {
            // Match BubbleTextView's drawer and folder icon creation paths.
            val drawable = if (folder) item.newIcon(context, flags, themed) else item.newIcon(context, flags)
            drawable.setBounds(0, 0, size, size)
            val result = try {
                drawable.draw(Canvas(bitmap))
                IntArray(size * size).also { bitmap.getPixels(it, 0, size, 0, 0, size, size) }
            } catch (_: RuntimeException) {
                // Some hardware-backed drawables cannot be drawn onto a software canvas.
                intArrayOf(drawable.getIconColor() or 0xff000000.toInt())
            }
            cache[item] = Cached(item.bitmap, keyFlags, configuration, result, DrawerColorLayout.sample(result))
            result
        } catch (_: RuntimeException) {
            IntArray(0)
        } finally {
            bitmap.recycle()
        }
    }

    fun palette(item: AdapterItem, themed: Boolean): DrawerColorLayout.Palette {
        val samples = when (item.viewType) {
            BaseAllAppsAdapter.VIEW_TYPE_ICON -> {
                val app = item.itemInfo ?: return DrawerColorLayout.sample(IntArray(0))
                val sampled = pixels(app, themed, false)
                return cache[app]?.palette ?: DrawerColorLayout.sample(sampled)
            }
            BaseAllAppsAdapter.VIEW_TYPE_FOLDER -> {
                val children = item.folderInfo.getContents().filterIsInstance<ItemInfoWithIcon>().take(4)
                // Preserve spatial information: model the visible folder as a 2 by 2 preview.
                val side = size * 2
                IntArray(side * side).also { preview ->
                    children.forEachIndexed { index, child ->
                        val source = pixels(child, themed, true)
                        for (y in 0 until size) {
                            for (x in 0 until size) {
                                preview[(index / 2 * size + y) * side + index % 2 * size + x] =
                                    if (source.size == 1) source[0] else source.getOrElse(y * size + x) { 0 }
                            }
                        }
                    }
                }
            }
            else -> IntArray(0)
        }
        return DrawerColorLayout.sample(samples)
    }

    fun clear() = cache.clear()
}
