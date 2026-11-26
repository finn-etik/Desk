package dev.field.desk

import android.content.ComponentName
import android.os.UserHandle
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalInspectionMode
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import org.junit.Rule
import org.junit.Test
import java.util.Calendar

/**
 * Screenshots of the monitor desktop with sample data, rendered by layoutlib.
 * Record with ./gradlew recordPaparazziDebug (images land in app/src/test/snapshots).
 */
class DeskShots {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig(
            screenWidth = 1920,
            screenHeight = 1080,
            xdpi = 160,
            ydpi = 160,
            density = Density.MEDIUM,
            orientation = ScreenOrientation.LANDSCAPE,
            softButtons = false,
        ),
        theme = "android:Theme.Material.Light.NoActionBar",
        showSystemUi = false,
    )

    private val user: UserHandle = UserHandle.getUserHandleForUid(0)

    private fun app(label: String, pkg: String) =
        AppItem("0/$pkg/.Main", label, ComponentName(pkg, "$pkg.Main"), user, work = false)

    private val page = app("Page", "dev.field.page")
    private val cal = app("Cal", "dev.field.cal")
    private val tally = app("Tally", "dev.field.tally")
    private val tape = app("Tape", "dev.field.tape")
    private val firefox = app("Firefox", "org.mozilla.firefox")
    private val apps = listOf(
        page, cal, tally, tape, firefox,
        app("Calendar", "com.google.android.calendar"),
        app("Camera", "com.google.android.GoogleCamera"),
        app("Clock", "com.google.android.deskclock"),
        app("Files", "com.google.android.documentsui"),
        app("Gate", "dev.field.gate"),
        app("Gmail", "com.google.android.gm"),
        app("Maps", "com.google.android.apps.maps"),
        app("Reel", "dev.field.reel"),
        app("Relay", "dev.relay"),
        app("Signal", "org.thoughtcrime.securesms"),
        app("Spotify", "com.spotify.music"),
    ).sortedBy { it.label }

    private val pins = listOf(page.key, cal.key, tally.key, tape.key)

    private val slots = listOf(
        BarSlot(page, true, Indicator.Active),
        BarSlot(cal, true, Indicator.Running),
        BarSlot(tally, true, Indicator.None),
        BarSlot(tape, true, Indicator.None),
        BarSlot(firefox, false, Indicator.Running),
    )

    /** Thursday 26 November 2026, 14:32. */
    private val now = Calendar.getInstance().apply { set(2026, Calendar.NOVEMBER, 26, 14, 32, 0) }.timeInMillis
    private val tray = TrayState(battery = 87, charging = true, wifi = true)

    @Composable
    private fun Desk(
        dark: Boolean,
        look: Look = Look(),
        launcherQuery: String? = null,
        menu: Pair<Offset, List<MenuItem>>? = null,
        hints: List<HintSpec> = emptyList(),
    ) {
        val menus = remember { MenuController() }
        menu?.let { (at, items) -> menus.show(at, items) }
        DeskColorsTheme(dark) {
            CompositionLocalProvider(LocalMenu provides menus, LocalInspectionMode provides true) {
                DeskLayout(
                    look = look,
                    menus = menus,
                    bar = { DeskBar(look.barTop, look.barIcons, launcherQuery != null, slots, tray, now, BarActions.None) },
                    desktop = { m -> DesktopSurface(m, look, now, hints) },
                    launcher = launcherQuery?.let { q ->
                        {
                            LauncherPanel(
                                apps = apps, query = q, onQuery = {}, pins = pins, onOpen = {},
                                menuFor = { emptyList() }, onClose = {}, autoFocus = false,
                            )
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    @Test fun light_empty() = paparazzi.snapshot { Desk(dark = false) }

    @Test fun light_launcher() = paparazzi.snapshot { Desk(dark = false, launcherQuery = "") }

    @Test fun light_search() = paparazzi.snapshot { Desk(dark = false, launcherQuery = "ca") }

    @Test fun dark_clock_search() = paparazzi.snapshot {
        Desk(dark = true, look = Look(deskClock = true), launcherQuery = "set")
    }

    @Test fun dark_bar_top_icons() = paparazzi.snapshot { Desk(dark = true, look = Look(barTop = true, barIcons = true, grid = false)) }

    @Test fun light_bar_menu_and_hints() = paparazzi.snapshot {
        Desk(
            dark = false,
            menu = Offset(250f, 1040f) to listOf(
                MenuItem("SHOW") {}, MenuItem("NEW WINDOW") {}, MenuItem("UNPIN") {},
                MenuItem("MOVE LEFT") {}, MenuItem("MOVE RIGHT") {}, MenuItem("APP INFO") {},
            ),
            hints = listOf(
                HintSpec("RUNNING APPS ARE HIDDEN", "Give DESK usage access so the bar can show open apps.", "GRANT", {}),
                HintSpec("APPS OPEN FULL SCREEN", "Turn on desktop windows in Developer options, then reconnect the monitor.", "OPEN", {}, {}),
            ),
        )
    }
}
