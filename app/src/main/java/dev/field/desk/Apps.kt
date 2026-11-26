package dev.field.desk

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.os.UserManager
import android.provider.Settings
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale

/** Anything the launcher lists: an app, or a settings page. */
sealed interface Item : Findable {
    val key: String
}

data class AppItem(
    override val key: String,
    override val label: String,
    val component: ComponentName,
    val user: UserHandle,
    val work: Boolean,
) : Item {
    val pkg: String get() = component.packageName
    /** Uppercase name for the bar, like every kit app's title. */
    val title: String get() = label.uppercase(Locale.getDefault())
}

/** A settings page. [action] is a Settings intent action, or [DESK] for DESK's own settings. */
data class SettingItem(override val key: String, override val label: String, val action: String) : Item {
    companion object {
        const val DESK = "desk"

        /** Searchable from the launcher. Short plain labels. */
        val all = listOf(
            SettingItem("s:desk", "DESK settings", DESK),
            SettingItem("s:display", "Display settings", Settings.ACTION_DISPLAY_SETTINGS),
            SettingItem("s:wifi", "Wi-Fi settings", Settings.ACTION_WIFI_SETTINGS),
            SettingItem("s:bt", "Bluetooth settings", Settings.ACTION_BLUETOOTH_SETTINGS),
            SettingItem("s:sound", "Sound settings", Settings.ACTION_SOUND_SETTINGS),
            SettingItem("s:battery", "Battery settings", "android.intent.action.POWER_USAGE_SUMMARY"),
            SettingItem("s:apps", "App settings", Settings.ACTION_APPLICATION_SETTINGS),
            SettingItem("s:notif", "Notification settings", "android.settings.ALL_APPS_NOTIFICATION_SETTINGS"),
            SettingItem("s:date", "Date and time settings", Settings.ACTION_DATE_SETTINGS),
            SettingItem("s:keyboard", "Keyboard settings", Settings.ACTION_HARD_KEYBOARD_SETTINGS),
            SettingItem("s:dev", "Developer options", Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
            SettingItem("s:all", "All settings", Settings.ACTION_SETTINGS),
        )
    }
}

/**
 * Every launchable activity across the phone's profiles (personal and work),
 * kept current through LauncherApps callbacks. DESK's own entry is left out:
 * its settings are reachable as a settings item instead.
 */
class AppRepository(private val context: Context) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _apps = MutableStateFlow<List<AppItem>>(emptyList())
    val apps: StateFlow<List<AppItem>> = _apps.asStateFlow()

    private val icons = object : LruCache<String, ImageBitmap>(160) {}

    init {
        launcherApps.registerCallback(object : LauncherApps.Callback() {
            override fun onPackageRemoved(packageName: String, user: UserHandle) = reload()
            override fun onPackageAdded(packageName: String, user: UserHandle) = reload()
            override fun onPackageChanged(packageName: String, user: UserHandle) = reload()
            override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
            override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
        }, Handler(Looper.getMainLooper()))
        reload()
    }

    fun reload() {
        scope.launch {
            val own = context.packageName
            val me = android.os.Process.myUserHandle()
            val list = launcherApps.profiles.flatMap { user ->
                val serial = userManager.getSerialNumberForUser(user)
                runCatching { launcherApps.getActivityList(null, user) }.getOrDefault(emptyList()).mapNotNull { info ->
                    val cn = info.componentName
                    if (cn.packageName == own) return@mapNotNull null
                    AppItem(
                        key = "$serial/${cn.flattenToShortString()}",
                        label = info.label?.toString()?.trim().orEmpty().ifEmpty { cn.packageName },
                        component = cn,
                        user = user,
                        work = user != me,
                    )
                }
            }
            synchronized(icons) { icons.evictAll() }
            _apps.value = list.sortedBy { it.label.lowercase(Locale.ROOT) }
        }
    }

    fun find(key: String): AppItem? = _apps.value.firstOrNull { it.key == key }

    fun firstForPackage(pkg: String): AppItem? = _apps.value.firstOrNull { it.pkg == pkg && !it.work }
        ?: _apps.value.firstOrNull { it.pkg == pkg }

    /** Badged icon (work profile badge included). Call off the main thread. */
    fun icon(app: AppItem, sizePx: Int): ImageBitmap? {
        val cacheKey = "${app.key}@$sizePx"
        synchronized(icons) { icons.get(cacheKey) }?.let { return it }
        val info = runCatching { launcherApps.resolveActivity(android.content.Intent(android.content.Intent.ACTION_MAIN).setComponent(app.component), app.user) }.getOrNull()
            ?: return null
        val drawable = runCatching { info.getBadgedIcon(0) }.getOrNull() ?: return null
        val bmp = drawable.toBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).asImageBitmap()
        synchronized(icons) { icons.put(cacheKey, bmp) }
        return bmp
    }
}
