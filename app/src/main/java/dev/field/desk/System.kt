package dev.field.desk

import android.app.AppOpsManager
import android.app.Application
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.view.Display
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Process-wide singletons. */
class DeskApp : Application() {
    lateinit var prefs: DeskPrefs
        private set
    lateinit var repo: AppRepository
        private set

    override fun onCreate() {
        super.onCreate()
        prefs = DeskPrefs(this)
        repo = AppRepository(this)
    }

    companion object {
        fun of(context: Context) = context.applicationContext as DeskApp
    }
}

/** In-process signals between DESK's activities. */
object DeskBus {
    private val _toggleLauncher = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    /** Display ids whose launcher should toggle (the all-apps key). */
    val toggleLauncher: SharedFlow<Int> = _toggleLauncher

    /** Desktops currently alive, by display id, with what the probe wants to know. */
    val desktops = HashMap<Int, DesktopInfo>()

    fun toggle(displayId: Int) = _toggleLauncher.tryEmit(displayId)

    data class DesktopInfo(val key: String, var insetTop: Int = 0, var insetBottom: Int = 0, var destroyedEvents: Int = 0)
}

// ---------------------------------------------------------------- permissions

object Access {
    fun usage(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        val mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        return if (mode == AppOpsManager.MODE_DEFAULT) {
            context.checkSelfPermission(android.Manifest.permission.PACKAGE_USAGE_STATS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        } else {
            mode == AppOpsManager.MODE_ALLOWED
        }
    }

    /** The package of the phone's current home app. */
    fun homePackage(context: Context): String? =
        context.packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            android.content.pm.PackageManager.MATCH_DEFAULT_ONLY,
        )?.activityInfo?.packageName

    fun isHome(context: Context): Boolean = homePackage(context) == context.packageName
}

// ---------------------------------------------------------------- running apps

/**
 * Feeds [RunningApps] from UsageStatsManager while a desktop is visible
 * (a 2 s poll: Android has no callback for other apps' activity changes).
 */
class RunningTracker(private val context: Context, private val since: Long) {
    data class Snapshot(val open: List<String> = emptyList(), val active: String? = null, val access: Boolean = true)

    private val usm = context.getSystemService(UsageStatsManager::class.java)
    private val model = RunningApps()
    private var last = since
    private val ignore = setOf(context.packageName) + listOfNotNull(Access.homePackage(context))

    private val _state = MutableStateFlow(Snapshot())
    val state: StateFlow<Snapshot> = _state.asStateFlow()

    val destroyedSeen @Synchronized get() = model.destroyedSeen

    @Synchronized
    fun poll() {
        if (!Access.usage(context)) {
            _state.value = Snapshot(access = false)
            return
        }
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(last, now)
        val batch = ArrayList<RunningApps.Event>()
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            val kind = e.eventType
            if (kind == RunningApps.Kind.RESUMED || kind == RunningApps.Kind.PAUSED ||
                kind == RunningApps.Kind.STOPPED || kind == RunningApps.Kind.DESTROYED
            ) {
                batch.add(RunningApps.Event(e.packageName, e.className ?: "", kind, e.timeStamp))
            }
            last = maxOf(last, e.timeStamp + 1)
        }
        model.apply(batch, ignore)
        publish()
    }

    @Synchronized
    fun deskFocused() {
        model.deskFocused(); publish()
    }

    @Synchronized
    fun dismiss(pkg: String) {
        model.dismiss(pkg); publish()
    }

    private fun publish() {
        _state.value = Snapshot(model.open(), model.active(), true)
    }
}

// ---------------------------------------------------------------- tray

@Immutable
data class TrayState(val battery: Int = -1, val charging: Boolean = false, val wifi: Boolean = false)

/** Battery and Wi-Fi, from broadcasts and network callbacks; nothing polls. */
@Composable
fun rememberTray(): TrayState {
    val context = LocalContext.current
    var state by remember { mutableStateOf(TrayState()) }
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                state = state.copy(
                    battery = if (level < 0) -1 else level * 100 / scale,
                    charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL,
                )
            }
        }
        context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let { receiver.onReceive(context, it) }

        val cm = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                state = state.copy(wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
            }

            override fun onLost(network: Network) {
                state = state.copy(wifi = false)
            }
        }
        cm.registerDefaultNetworkCallback(callback, Handler(Looper.getMainLooper()))
        onDispose {
            context.unregisterReceiver(receiver)
            cm.unregisterNetworkCallback(callback)
        }
    }
    return state
}

// ---------------------------------------------------------------- displays

object Displays {
    /** External monitors: every display except the phone's own that isn't private. */
    fun monitors(context: Context): List<Display> =
        context.getSystemService(DisplayManager::class.java).displays.filter {
            it.displayId != Display.DEFAULT_DISPLAY && (it.flags and Display.FLAG_PRIVATE) == 0
        }

    fun key(display: Display): String {
        val mode = display.mode
        return DisplayKey.of(display.name ?: "display", mode.physicalWidth, mode.physicalHeight)
    }
}

/** Live list of connected monitor names. */
@Composable
fun rememberMonitors(): List<String> {
    val context = LocalContext.current
    var names by remember { mutableStateOf(Displays.monitors(context).map { it.name ?: "MONITOR" }) }
    DisposableEffect(Unit) {
        val dm = context.getSystemService(DisplayManager::class.java)
        val listener = object : DisplayManager.DisplayListener {
            fun refresh() {
                names = Displays.monitors(context).map { it.name ?: "MONITOR" }
            }
            override fun onDisplayAdded(displayId: Int) = refresh()
            override fun onDisplayRemoved(displayId: Int) = refresh()
            override fun onDisplayChanged(displayId: Int) = refresh()
        }
        dm.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        onDispose { dm.unregisterDisplayListener(listener) }
    }
    return names
}
