package dev.field.desk

import android.app.role.RoleManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color.TRANSPARENT
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.field.ui.Fmt

/** Setup, look, saved layouts, shortcuts and the PROBE readout. */
class SettingsActivity : ComponentActivity() {

    private val app get() = DeskApp.of(this)
    private val resumes = mutableIntStateOf(0)
    private val menus = MenuController()

    private val requestHome = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { resumes.intValue++ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            DeskTheme(app.prefs) {
                val dark = desk.isDark
                DisposableEffect(dark) {
                    val style = if (dark) SystemBarStyle.dark(TRANSPARENT) else SystemBarStyle.light(TRANSPARENT, TRANSPARENT)
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                    onDispose {}
                }
                CompositionLocalProvider(LocalMenu provides menus) { Screen() }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumes.intValue++
    }

    private fun setHome() {
        val rm = getSystemService(RoleManager::class.java)
        if (rm.isRoleAvailable(RoleManager.ROLE_HOME) && !rm.isRoleHeld(RoleManager.ROLE_HOME)) {
            requestHome.launch(rm.createRequestRoleIntent(RoleManager.ROLE_HOME))
        } else {
            open(Intent(Settings.ACTION_HOME_SETTINGS))
        }
    }

    private fun open(intent: Intent) = Launch.start(this, intent, display?.displayId, null, "SETTINGS")

    @Composable
    private fun Screen() {
        val look by app.prefs.look.collectAsState()
        val tick = resumes.intValue
        val isHome = remember(tick) { Access.isHome(this) }
        val usage = remember(tick) { Access.usage(this) }
        val freeform = remember(tick) { !Probe.freeformOff(this) }
        val report = remember(tick) { Probe.report(this) }
        val layouts = remember(tick) { app.prefs.knownDisplays() }
        val c = desk

        Box(Modifier.fillMaxSize().background(c.body)) {
            Column(
                Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp)
                    .widthIn(max = 560.dp)
                    .align(Alignment.TopCenter),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column {
                    T("DESK", 22.sp, weight = FontWeight.Black, tracking = 2.sp)
                    Rule(thickness = 2.dp)
                    T("SETTINGS / v0.1 PROTOTYPE", 10.sp, Modifier.padding(top = 6.dp), color = c.dim, tracking = 1.sp)
                }

                SectionLabel("SETUP", Modifier.padding(top = 12.dp))
                SetupRow(
                    "HOME APP",
                    if (isHome) "DESK is the home app. The monitor gets the desktop."
                    else "Android only shows DESK on the monitor when DESK is the phone's home app.",
                    ok = isHome, key = if (isHome) "CHANGE" else "SET", onKey = ::setHome,
                )
                SetupRow(
                    "USAGE ACCESS",
                    "Lets the bar show which apps are open. Approximate: Android has no list of other apps' windows.",
                    ok = usage, key = if (usage) "CHANGE" else "GRANT",
                ) { open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
                SetupRow(
                    "DESKTOP WINDOWS",
                    "Apps open in windows only when desktop or freeform windows are on (Developer options).",
                    ok = freeform, key = "OPEN",
                ) { open(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }

                SectionLabel("LOOK", Modifier.padding(top = 12.dp))
                Choice("THEME", ThemeMode.entries.map { it.name.uppercase() }, look.theme.ordinal) { i ->
                    app.prefs.updateLook { it.copy(theme = ThemeMode.entries[i]) }
                }
                if (look.theme == ThemeMode.Schedule) {
                    Stepper("DARK FROM", Fmt.hhmm(look.darkFrom)) { d -> app.prefs.updateLook { it.copy(darkFrom = (it.darkFrom + d + 1440) % 1440) } }
                    Stepper("DARK UNTIL", Fmt.hhmm(look.darkTo)) { d -> app.prefs.updateLook { it.copy(darkTo = (it.darkTo + d + 1440) % 1440) } }
                }
                Choice("BAR", listOf("BOTTOM", "TOP"), if (look.barTop) 1 else 0) { i -> app.prefs.updateLook { it.copy(barTop = i == 1) } }
                Choice("BAR ITEMS", listOf("NAMES", "ICONS"), if (look.barIcons) 1 else 0) { i -> app.prefs.updateLook { it.copy(barIcons = i == 1) } }
                Choice("DESKTOP", listOf("EMPTY", "CLOCK"), if (look.deskClock) 1 else 0) { i -> app.prefs.updateLook { it.copy(deskClock = i == 1) } }
                Choice("WALLPAPER", listOf("DOT GRID", "PLAIN"), if (look.grid) 0 else 1) { i -> app.prefs.updateLook { it.copy(grid = i == 0) } }

                SectionLabel("LAYOUTS PER MONITOR", Modifier.padding(top = 12.dp))
                if (layouts.isEmpty()) {
                    Card { T("No layouts yet. Pins are saved per monitor once DESK runs on one.", 11.sp, color = c.dim, weight = FontWeight.Normal, maxLines = 3) }
                }
                for (key in layouts) {
                    val count = app.prefs.pins(key).collectAsState().value.size
                    Card {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                T(if (key == DeskPrefs.PHONE) "PHONE" else key.uppercase(), 11.sp, tracking = 1.sp)
                                T("${Fmt.pad2(count)} PINNED", 10.sp, color = c.dim, tracking = 1.sp)
                            }
                            DeskKey("CLEAR", { app.prefs.clearPins(key); resumes.intValue++ }, height = 30.dp)
                        }
                    }
                }

                SectionLabel("SHORTCUTS ON THE MONITOR", Modifier.padding(top = 12.dp))
                Card {
                    for ((k, what) in listOf(
                        "TYPE" to "Search: any letter opens the launcher",
                        "CTRL SPACE" to "Open or close the launcher",
                        "META" to "Launcher, if Android routes it to DESK",
                        "ALT 1-9" to "Open pinned app 1 to 9",
                        "UP DOWN ENTER" to "Move and open in the launcher",
                        "ESC" to "Clear search, then close",
                        "CTRL ," to "DESK settings",
                        "RIGHT-CLICK" to "Menu, everywhere",
                    )) {
                        Row(Modifier.padding(vertical = 3.dp)) {
                            T(k, 10.sp, Modifier.widthIn(min = 120.dp), tracking = 1.sp)
                            T(what, 10.sp, color = c.dim, weight = FontWeight.Normal)
                        }
                    }
                }

                SectionLabel("PROBE", Modifier.padding(top = 12.dp))
                Card {
                    T(report, 10.sp, weight = FontWeight.Normal, maxLines = 200)
                    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DeskKey("REFRESH", { resumes.intValue++ }, height = 30.dp)
                        DeskKey("COPY REPORT", {
                            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("DESK probe", report))
                            Toast.makeText(this@SettingsActivity, "REPORT COPIED", Toast.LENGTH_SHORT).show()
                        }, height = 30.dp)
                    }
                }
                Box(Modifier.padding(bottom = 24.dp))
            }
            MenuHost(menus)
        }
    }

    @Composable
    private fun Card(content: @Composable () -> Unit) {
        Panel(Modifier.fillMaxWidth()) { Column(Modifier.padding(14.dp)) { content() } }
    }

    @Composable
    private fun SetupRow(title: String, caption: String, ok: Boolean, key: String, onKey: () -> Unit) {
        Card {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        T(title, 12.sp, tracking = 1.sp)
                        T(if (ok) "ON" else "OFF", 10.sp, color = if (ok) desk.ink else desk.dim, tracking = 1.sp)
                    }
                    T(caption, 10.sp, Modifier.padding(top = 2.dp), color = desk.dim, weight = FontWeight.Normal, maxLines = 3)
                }
                DeskKey(key, onKey, active = !ok, height = 32.dp)
            }
        }
    }

    @Composable
    private fun Choice(title: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
        Card {
            T(title, 11.sp, Modifier.padding(bottom = 8.dp), tracking = 1.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                options.forEachIndexed { i, label ->
                    DeskKey(label, { onSelect(i) }, Modifier.weight(1f), active = i == selected, height = 32.dp, size = 10.sp)
                }
            }
        }
    }

    @Composable
    private fun Stepper(title: String, value: String, onStep: (Int) -> Unit) {
        Card {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                T(title, 11.sp, Modifier.weight(1f), tracking = 1.sp)
                DeskKey("-", { onStep(-30) }, height = 32.dp)
                T(value, 14.sp, weight = FontWeight.Black, tracking = 1.sp)
                DeskKey("+", { onStep(30) }, height = 32.dp)
            }
        }
    }
}
