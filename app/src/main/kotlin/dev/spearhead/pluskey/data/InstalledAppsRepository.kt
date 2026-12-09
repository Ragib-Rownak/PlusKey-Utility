package dev.spearhead.pluskey.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class InstalledApp(
    val packageName: String,
    val activityName: String,
    val label: String,
    val icon: ImageBitmap?,
)

/**
 * Loads launchable apps via MAIN/LAUNCHER <queries> (never QUERY_ALL_PACKAGES, AGENTS.md §11).
 */
class InstalledAppsRepository(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val packageManager = appContext.packageManager
    private val iconCache = ConcurrentHashMap<String, ImageBitmap>()

    suspend fun loadLaunchableApps(): List<InstalledApp> = withContext(Dispatchers.IO) {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = packageManager.queryIntentActivities(
            launcherIntent,
            PackageManager.ResolveInfoFlags.of(0L),
        )
        val seen = HashSet<String>(resolved.size)
        val apps = ArrayList<InstalledApp>(resolved.size)
        for (info in resolved) {
            val activityInfo = info.activityInfo ?: continue
            val pkg = activityInfo.packageName ?: continue
            val cls = activityInfo.name ?: continue
            if (pkg == appContext.packageName) continue
            val key = "$pkg/$cls"
            if (!seen.add(key)) continue

            val label = info.loadLabel(packageManager)?.toString()?.trim().orEmpty()
                .ifBlank { pkg }
            val icon = iconCache[key] ?: runCatching {
                info.loadIcon(packageManager)?.toSquareImageBitmap(ICON_SIZE_PX)
            }.getOrNull()?.also { iconCache[key] = it }

            apps.add(
                InstalledApp(
                    packageName = pkg,
                    activityName = cls,
                    label = label,
                    icon = icon,
                ),
            )
        }
        apps.sortWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
        apps
    }

    fun isActivityInstalled(packageName: String, activityName: String): Boolean {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            component = ComponentName(packageName, activityName)
        }
        val matches = packageManager.queryIntentActivities(
            intent,
            PackageManager.ResolveInfoFlags.of(0L),
        )
        return matches.isNotEmpty()
    }

    private fun Drawable.toSquareImageBitmap(sizePx: Int): ImageBitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        setBounds(0, 0, sizePx, sizePx)
        draw(canvas)
        return bitmap.asImageBitmap()
    }

    private companion object {
        const val ICON_SIZE_PX = 96
    }
}
