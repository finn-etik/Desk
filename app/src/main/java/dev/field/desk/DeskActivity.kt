package dev.field.desk

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.WindowInsets
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The desktop on an external monitor (Android's SECONDARY_HOME). One instance per
 * monitor. It never finishes: Back and Home just close the launcher and menus.
 */
class DeskActivity : ComponentActivity() {

    private val app get() = DeskApp.of(this)
    private lateinit var tracker: RunningTracker
    private lateinit var displayKey: String
    private var displayId = 0
    private var pollJob: Job? = null
    private var cascade = 0

    private val launcherOpen = mutableStateOf(false)
    private val query = mutableStateOf("")
    private val menus = MenuController()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        val d = display
        displayId = d?.displayId ?: 0
        displayKey = d?.let { Displays.key(it) } ?: "display-$displayId"
        app.prefs.seedPinsFrom(DeskPrefs.PHONE, displayKey)
        tracker = RunningTracker(this, System.currentTimeMillis() - 60_000)
        DeskBus.desktops[displayId] = DeskBus.DesktopInfo(displayKey)

        lifecycleScope.launch {
            DeskBus.toggleLauncher.collect { if (it == displayId) toggleLauncher() }
        }
        onBackPressedDispatcher.addCallback(this) { closeAll() }

        setContent {
            DeskTheme(app.prefs) {
                CompositionLocalProvider(LocalMenu provides menus) { DeskScreen() }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        pollJob = lifecycleScope.launch {
            while (isActive) {
                withContext(Dispatchers.IO) { tracker.poll() }
                DeskBus.desktops[displayId]?.destroyedEvents = tracker.destroyedSeen
                delay(2_000)
            }
        }
    }

    override fun onStop() {
        pollJob?.cancel()
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) tracker.deskFocused()
    }

    /** Home pressed while this display is focused. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        closeAll()
    }

    override fun onDestroy() {
        DeskBus.desktops.remove(displayId)
        super.onDestroy()
    }

    // ------------------------------------------------------------ actions

    private fun closeAll() {
        menus.dismiss()
        launcherOpen.value = false
        query.value = ""
    }

    private fun toggleLauncher(initial: String = "") {
        menus.dismiss()
        if (launcherOpen.value && initial.isEmpty()) {
            closeAll()
        } else {
            query.value = initial
            launcherOpen.value = true
        }
    }

    /** The display minus system bars and DESK's bar, in display pixels. */
    private fun workArea(): Bounds {
        val metrics = windowManager.currentWindowMetrics
        val b = metrics.bounds
        val ins = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        DeskBus.desktops[displayId]?.apply { insetTop = ins.top; insetBottom = ins.bottom }
        val bar = (BAR_HEIGHT.value * resources.displayMetrics.density).toInt()
        val top = app.prefs.look.value.barTop
        return Bounds(
            b.left + ins.left,
            b.top + ins.top + if (top) bar else 0,
            b.right - ins.right,
            b.bottom - ins.bottom - if (top) 0 else bar,
        )
    }

    private fun boundsFor(shape: WindowShape) =
        WindowPlanner.boundsFor(shape, workArea(), resources.displayMetrics.density, cascade++)

    private fun boundsFor(item: Item): Bounds = boundsFor(
        when (item) {
            is AppItem -> WindowPlanner.shapeFor(item.pkg)
            is SettingItem -> WindowShape.Tall
        },
    )

    private fun open(item: Item) {
        closeAll()
        Launch.item(this, item, displayId, ::boundsFor)
    }

    private fun openIntent(intent: Intent, what: String, shape: WindowShape? = null) {
        closeAll()
        Launch.start(this, intent, displayId, shape?.let { boundsFor(it) }, what)
    }

    private fun deskSettings() = open(SettingItem.all.first { it.action == SettingItem.DESK })

    private fun appMenu(item: AppItem, pinned: Boolean, running: Boolean, inBar: Boolean): List<MenuItem> = buildList {
        add(MenuItem(if (running) "SHOW" else "OPEN") { open(item) })
        add(MenuItem("NEW WINDOW") { closeAll(); Launch.newWindow(this@DeskActivity, item, displayId, boundsFor(item)) })
        add(MenuItem(if (pinned) "UNPIN" else "PIN TO BAR") { app.prefs.updatePins(displayKey) { Pins.toggle(it, item.key) } })
        if (inBar && pinned) {
            add(MenuItem("MOVE LEFT") { app.prefs.updatePins(displayKey) { Pins.move(it, item.key, -1) } })
            add(MenuItem("MOVE RIGHT") { app.prefs.updatePins(displayKey) { Pins.move(it, item.key, +1) } })
        }
        if (inBar && !pinned && running) add(MenuItem("REMOVE FROM BAR") { tracker.dismiss(item.pkg) })
        add(MenuItem("APP INFO") { closeAll(); Launch.appInfo(this@DeskActivity, item, displayId, boundsFor(WindowShape.Tall)) })
        if (!inBar) add(MenuItem("UNINSTALL") { closeAll(); Launch.uninstall(this@DeskActivity, item, displayId) })
    }

    private val barActions = object : BarActions {
        override fun launcher() = toggleLauncher()
        override fun launcherMenu() = listOf(
            MenuItem("DESK SETTINGS") { deskSettings() },
            MenuItem(if (app.prefs.look.value.barTop) "BAR TO BOTTOM" else "BAR TO TOP") { app.prefs.updateLook { it.copy(barTop = !it.barTop) } },
            MenuItem(if (app.prefs.look.value.barIcons) "SHOW NAMES" else "SHOW ICONS") { app.prefs.updateLook { it.copy(barIcons = !it.barIcons) } },
        )
        override fun open(slot: BarSlot) = open(slot.app)
        override fun slotMenu(slot: BarSlot) = appMenu(slot.app, slot.pinned, slot.indicator != Indicator.None, inBar = true)
        override fun wifi() = openIntent(Intent(Settings.Panel.ACTION_WIFI), "WI-FI")
        override fun wifiMenu() = listOf(MenuItem("WI-FI SETTINGS") { openIntent(Intent(Settings.ACTION_WIFI_SETTINGS), "WI-FI SETTINGS", WindowShape.Tall) })
        override fun volume() = openIntent(Intent(Settings.Panel.ACTION_VOLUME), "VOLUME")
        override fun volumeMenu() = listOf(MenuItem("SOUND SETTINGS") { openIntent(Intent(Settings.ACTION_SOUND_SETTINGS), "SOUND SETTINGS", WindowShape.Tall) })
        override fun battery() = openIntent(Intent("android.intent.action.POWER_USAGE_SUMMARY"), "BATTERY", WindowShape.Tall)
        override fun clockMenu() = listOf(MenuItem("DATE AND TIME SETTINGS") { openIntent(Intent(Settings.ACTION_DATE_SETTINGS), "DATE SETTINGS", WindowShape.Tall) })
    }

    private fun onKey(e: KeyEvent, pinned: List<AppItem>): Boolean {
        if (e.type != KeyEventType.KeyDown) return false
        val plain = !e.isCtrlPressed && !e.isAltPressed && !e.isMetaPressed
        return when {
            e.key == Key.Escape -> { closeAll(); true }
            (e.isCtrlPressed || e.isAltPressed) && e.key == Key.Spacebar -> { toggleLauncher(); true }
            e.isCtrlPressed && e.key == Key.Comma -> { deskSettings(); true }
            e.isAltPressed && e.utf16CodePoint in '1'.code..'9'.code -> {
                pinned.getOrNull(e.utf16CodePoint - '1'.code)?.let { open(it) }; true
            }
            plain && !launcherOpen.value && Character.isLetterOrDigit(e.utf16CodePoint) -> {
                toggleLauncher(String(Character.toChars(e.utf16CodePoint))); true
            }
            else -> false
        }
    }

    // ------------------------------------------------------------ UI

    @Composable
    private fun DeskScreen() {
        val look by app.prefs.look.collectAsState()
        val pins by app.prefs.pins(displayKey).collectAsState()
        val apps by app.repo.apps.collectAsState()
        val running by tracker.state.collectAsState()
        val open by launcherOpen
        val tray = rememberTray()
        val now = rememberMinuteClock()
        val rootFocus = remember { FocusRequester() }
        var freeformOff by remember { mutableStateOf(Probe.freeformOff(this)) }

        // Pinned first in pin order, then other open apps in the order they opened.
        val pinnedApps = remember(pins, apps) { pins.mapNotNull { k -> apps.firstOrNull { it.key == k } } }
        val slots = remember(pinnedApps, running, apps) {
            fun indicator(pkg: String) = when {
                pkg == running.active -> Indicator.Active
                pkg in running.open -> Indicator.Running
                else -> Indicator.None
            }
            val pinnedPkgs = pinnedApps.map { it.pkg }.toSet()
            pinnedApps.map { BarSlot(it, true, indicator(it.pkg)) } +
                running.open.filter { it !in pinnedPkgs }
                    .mapNotNull { app.repo.firstForPackage(it) }
                    .map { BarSlot(it, false, indicator(it.pkg)) }
        }
        val hints = buildList {
            if (!running.access) add(
                HintSpec(
                    "RUNNING APPS ARE HIDDEN", "Give DESK usage access so the bar can show open apps.", "GRANT",
                    onKey = { openIntent(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS), "USAGE ACCESS", WindowShape.Tall) },
                ),
            )
            if (freeformOff) add(
                HintSpec(
                    "APPS OPEN FULL SCREEN", "Turn on desktop windows in Developer options, then reconnect the monitor.", "OPEN",
                    onKey = { openIntent(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS), "DEVELOPER OPTIONS", WindowShape.Tall) },
                    onHide = { app.prefs.setFlag("hideFreeformHint", true); freeformOff = false },
                ),
            )
        }

        LaunchedEffect(open) { if (!open) runCatching { rootFocus.requestFocus() } }

        DeskLayout(
            look = look,
            menus = menus,
            modifier = Modifier
                .focusRequester(rootFocus)
                .focusable()
                .onKeyEvent { onKey(it, pinnedApps) },
            bar = { DeskBar(look.barTop, look.barIcons, open, slots, tray, now, barActions) },
            desktop = { m ->
                DesktopSurface(
                    m
                        // A press on the empty desktop closes the launcher, like clicking away.
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val e = awaitPointerEvent()
                                if (e.type == PointerEventType.Press && launcherOpen.value) closeAll()
                            }
                        }
                        .deskClickable(onClick = {}, menu = {
                            listOf(
                                MenuItem(if (look.grid) "PLAIN WALLPAPER" else "DOT GRID WALLPAPER") { app.prefs.updateLook { it.copy(grid = !it.grid) } },
                                MenuItem(if (look.deskClock) "HIDE CLOCK" else "SHOW CLOCK") { app.prefs.updateLook { it.copy(deskClock = !it.deskClock) } },
                                MenuItem("DISPLAY SETTINGS") { openIntent(Intent(Settings.ACTION_DISPLAY_SETTINGS), "DISPLAY SETTINGS", WindowShape.Tall) },
                                MenuItem("DESK SETTINGS") { deskSettings() },
                            )
                        }),
                    look, now, hints,
                )
            },
            launcher = if (!open) null else {
                {
                    LauncherPanel(
                        apps = apps,
                        query = query.value,
                        onQuery = { query.value = it },
                        pins = pins,
                        onOpen = ::open,
                        menuFor = { item ->
                            when (item) {
                                is AppItem -> appMenu(item, item.key in pins, item.pkg in running.open, inBar = false)
                                is SettingItem -> listOf(MenuItem("OPEN") { open(item) })
                            }
                        },
                        onClose = ::closeAll,
                    )
                }
            },
        )
    }
}
