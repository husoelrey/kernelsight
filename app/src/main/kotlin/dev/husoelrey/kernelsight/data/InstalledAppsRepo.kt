package dev.husoelrey.kernelsight.data

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

data class InstalledApp(
    val uid: Int,
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
    val hasLauncher: Boolean
)

/**
 * Queries installed Android apps, caches their Compose ImageBitmaps, and launches target apps cleanly.
 */
class InstalledAppsRepo(private val context: Context) {

    private val pm: PackageManager = context.packageManager
    private val iconCache = ConcurrentHashMap<String, ImageBitmap>()

    suspend fun loadApps(): List<InstalledApp> = withContext(Dispatchers.IO) {
        val selfPkg = context.packageName
        val apps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
        apps.mapNotNull { info ->
            if (info.packageName == selfPkg) return@mapNotNull null
            val isSys = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                (info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
            val launchIntent = pm.getLaunchIntentForPackage(info.packageName)
            val label = try {
                pm.getApplicationLabel(info).toString()
            } catch (_: Exception) {
                info.packageName.substringAfterLast('.')
            }
            InstalledApp(
                uid = info.uid,
                packageName = info.packageName,
                label = label,
                isSystem = isSys,
                hasLauncher = launchIntent != null
            )
        }.sortedWith(
            compareByDescending<InstalledApp> { !it.isSystem && it.hasLauncher }
                .thenBy { it.label.lowercase() }
        )
    }

    fun getIcon(packageName: String): ImageBitmap? {
        iconCache[packageName]?.let { return it }
        return try {
            val drawable = pm.getApplicationIcon(packageName)
            val bmp = drawableToBitmap(drawable, ICON_SIZE_PX)
            val img = bmp.asImageBitmap()
            iconCache[packageName] = img
            img
        } catch (_: Exception) {
            null
        }
    }

    fun launchApp(packageName: String): Boolean {
        val intent = pm.getLaunchIntentForPackage(packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun drawableToBitmap(drawable: Drawable, sizePx: Int): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return Bitmap.createScaledBitmap(drawable.bitmap, sizePx, sizePx, true)
        }
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }

    private companion object {
        /** Large enough for the 44 dp app icon on xxhdpi screens without upscaling blur. */
        const val ICON_SIZE_PX = 144
    }
}
