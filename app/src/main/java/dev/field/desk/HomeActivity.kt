package dev.field.desk

import android.content.Intent
import android.graphics.Color.TRANSPARENT
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The phone's home screen. Android only uses DESK's monitor desktop when DESK is
 * also the phone's home app, so the phone gets the same calm launcher: search
 * first, pinned apps, A-Z. Nothing else.
 */
class HomeActivity : ComponentActivity() {

    private val app get() = DeskApp.of(this)
    private val query = mutableStateOf("")
    private val focusTick = mutableIntStateOf(0)
    private val menus = MenuController()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(this) { reset() }
        handle(intent)
        setContent {
            DeskTheme(app.prefs) {
                val dark = desk.isDark
                DisposableEffect(dark) {
                    val style = if (dark) SystemBarStyle.dark(TRANSPARENT) else SystemBarStyle.light(TRANSPARENT, TRANSPARENT)
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                    onDispose {}
                }
                CompositionLocalProvider(LocalMenu provides menus) { HomeScreen() }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        reset()
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_SEARCH, false) == true) focusTick.intValue++
    }

    private fun reset() {
        menus.dismiss()
        query.value = ""
    }

    private fun open(item: Item) {
        reset()
        Launch.item(this, item, null) { null }
    }

    private fun menuFor(item: Item, pins: List<String>): List<MenuItem> = when (item) {
        is SettingItem -> listOf(MenuItem("OPEN") { open(item) })
        is AppItem -> listOf(
            MenuItem("OPEN") { open(item) },
            MenuItem(if (item.key in pins) "UNPIN" else "PIN") {
                app.prefs.updatePins(DeskPrefs.PHONE) { Pins.toggle(it, item.key) }
            },
            MenuItem("APP INFO") { Launch.appInfo(this, item, null, null) },
            MenuItem("UNINSTALL") { Launch.uninstall(this, item, null) },
        )
    }

    @Composable
    private fun HomeScreen() {
        val look by app.prefs.look.collectAsState()
        val pins by app.prefs.pins(DeskPrefs.PHONE).collectAsState()
        val apps by app.repo.apps.collectAsState()
        val monitors = rememberMonitors()
        val now = rememberMinuteClock()
        val focus = remember { FocusRequester() }
        val c = desk

        LaunchedEffect(focusTick.intValue) { if (focusTick.intValue > 0) runCatching { focus.requestFocus() } }

        Box(
            Modifier
                .fillMaxSize()
                .background(c.body)
                .then(if (look.grid) Modifier.dotGrid(c.grid) else Modifier),
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
                    .imePadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp)
                    .widthIn(max = 560.dp)
                    .align(Alignment.TopCenter),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    T("DESK", 22.sp, Modifier.weight(1f), weight = FontWeight.Black, tracking = 2.sp)
                    T(Clock.time(now), 22.sp, weight = FontWeight.Black, tracking = 1.sp)
                }
                Rule(thickness = 2.dp)
                Row(
                    Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val status = when {
                        monitors.isNotEmpty() -> "ON " + monitors.joinToString(", ") { it.uppercase() }
                        else -> Clock.date(now) + " / NO MONITOR"
                    }
                    T(status, 10.sp, Modifier.weight(1f), color = c.dim, tracking = 1.sp)
                    DeskKey("SETTINGS", { startActivity(Intent(this@HomeActivity, SettingsActivity::class.java)) }, height = 30.dp, size = 10.sp)
                }
                LauncherPanel(
                    apps = apps,
                    query = query.value,
                    onQuery = { query.value = it },
                    pins = pins,
                    onOpen = ::open,
                    menuFor = { menuFor(it, pins) },
                    onClose = ::reset,
                    autoFocus = false,
                    focus = focus,
                    modifier = Modifier.weight(1f),
                )
            }
            MenuHost(menus)
        }
    }

    companion object {
        const val EXTRA_SEARCH = "dev.field.desk.SEARCH"
    }
}
