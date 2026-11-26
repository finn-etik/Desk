package dev.field.desk

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.field.ui.Fmt
import dev.field.ui.LocalAccent

/*
 * The monitor desktop's surfaces as plain composables: DeskActivity wires them to
 * the system, the screenshot tests feed them sample data.
 */

val BAR_HEIGHT = 40.dp

enum class Indicator { None, Running, Active }

@Immutable
data class BarSlot(val app: AppItem, val pinned: Boolean, val indicator: Indicator)

/** What the bar can do. DeskActivity implements it; previews use [BarActions.None]. */
interface BarActions {
    fun launcher() {}
    fun launcherMenu(): List<MenuItem> = emptyList()
    fun open(slot: BarSlot) {}
    fun slotMenu(slot: BarSlot): List<MenuItem> = emptyList()
    fun wifi() {}
    fun wifiMenu(): List<MenuItem> = emptyList()
    fun volume() {}
    fun volumeMenu(): List<MenuItem> = emptyList()
    fun battery() {}
    fun clockMenu(): List<MenuItem> = emptyList()

    object None : BarActions
}

@Immutable
data class HintSpec(val title: String, val body: String, val key: String, val onKey: () -> Unit, val onHide: (() -> Unit)? = null)

/**
 * The whole monitor screen: body, bar (bottom or top), desktop, and the launcher
 * as an overlay anchored to the bar's DESK key. The launcher never pushes or
 * resizes anything underneath it.
 */
@Composable
fun DeskLayout(
    look: Look,
    bar: @Composable () -> Unit,
    desktop: @Composable (Modifier) -> Unit,
    launcher: (@Composable () -> Unit)?,
    menus: MenuController,
    modifier: Modifier = Modifier,
) {
    val c = desk
    Box(
        modifier
            .fillMaxSize()
            .background(c.body)
            .then(if (look.grid) Modifier.dotGrid(c.grid) else Modifier),
    ) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars)) {
            if (look.barTop) bar()
            desktop(Modifier.weight(1f).fillMaxWidth())
            if (!look.barTop) bar()
        }
        if (launcher != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.systemBars)
                    .padding(
                        top = if (look.barTop) BAR_HEIGHT + 8.dp else 8.dp,
                        bottom = if (look.barTop) 8.dp else BAR_HEIGHT + 8.dp,
                        start = 8.dp,
                    ),
                contentAlignment = if (look.barTop) Alignment.TopStart else Alignment.BottomStart,
            ) {
                Panel(Modifier.width(480.dp).heightIn(max = 640.dp)) {
                    Box(Modifier.padding(12.dp)) { launcher() }
                }
            }
        }
        MenuHost(menus)
    }
}

/** Empty by default. Optional quiet clock top left; setup hints bottom right while needed. */
@Composable
fun DesktopSurface(modifier: Modifier, look: Look, now: Long, hints: List<HintSpec>) {
    val c = desk
    Box(modifier) {
        if (look.deskClock) {
            Column(Modifier.padding(40.dp)) {
                T(Clock.time(now), 64.sp, weight = FontWeight.Black, tracking = 2.sp)
                T(Clock.date(now), 14.sp, color = c.dim, tracking = 2.sp)
            }
        }
        if (hints.isNotEmpty()) {
            Column(
                Modifier.align(Alignment.BottomEnd).padding(16.dp).widthIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (h in hints) Hint(h)
            }
        }
    }
}

@Composable
private fun Hint(h: HintSpec) {
    Panel {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            T(h.title, 11.sp, tracking = 1.sp)
            T(h.body, 11.sp, color = desk.dim, weight = FontWeight.Normal, maxLines = 3)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DeskKey(h.key, h.onKey, height = 30.dp)
                h.onHide?.let { DeskKey("HIDE", it, height = 30.dp) }
            }
        }
    }
}

/**
 * The thin strip: DESK key, pinned and open apps, tray, clock. Fixed-width slots
 * for the readouts, so changing numbers never nudge the rest of the bar.
 */
@Composable
fun DeskBar(
    top: Boolean,
    icons: Boolean,
    launcherOpen: Boolean,
    slots: List<BarSlot>,
    tray: TrayState,
    now: Long,
    actions: BarActions,
) {
    val c = desk
    Column(Modifier.fillMaxWidth().background(c.paper)) {
        if (!top) Rule()
        Row(Modifier.fillMaxWidth().height(BAR_HEIGHT - 1.5.dp), verticalAlignment = Alignment.CenterVertically) {
            BarButton(
                onClick = actions::launcher,
                minWidth = 76.dp,
                indicator = if (launcherOpen) Indicator.Active else Indicator.None,
                menu = actions::launcherMenu,
            ) { T("DESK", 12.sp, weight = FontWeight.Black, tracking = 2.sp) }
            VRule()

            Row(
                Modifier.weight(1f).fillMaxHeight().horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (slot in slots) {
                    BarButton(
                        onClick = { actions.open(slot) },
                        minWidth = if (icons) 48.dp else 64.dp,
                        indicator = slot.indicator,
                        menu = { actions.slotMenu(slot) },
                    ) {
                        if (icons) AppIcon(slot.app, 22) else T(slot.app.title, 11.sp, tracking = 1.sp)
                    }
                }
            }

            VRule()
            BarButton(onClick = actions::wifi, minWidth = 76.dp, menu = actions::wifiMenu) {
                T(if (tray.wifi) "WIFI" else "NO WIFI", 11.sp, color = if (tray.wifi) c.ink else c.dim, tracking = 1.sp)
            }
            BarButton(onClick = actions::volume, minWidth = 56.dp, menu = actions::volumeMenu) {
                T("VOL", 11.sp, tracking = 1.sp)
            }
            BarButton(onClick = actions::battery, minWidth = 72.dp) {
                val pct = if (tray.battery < 0) "---" else Fmt.pad3(tray.battery)
                T((if (tray.charging) "+" else " ") + pct + "%", 11.sp, tracking = 1.sp)
            }
            VRule()
            BarButton(onClick = {}, minWidth = 168.dp, menu = actions::clockMenu) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    T(Clock.date(now), 11.sp, color = c.dim, tracking = 1.sp)
                    T(Clock.time(now), 13.sp, weight = FontWeight.Black, tracking = 1.sp)
                }
            }
        }
        if (top) Rule()
    }
}

@Composable
private fun VRule() {
    Box(Modifier.width(1.5.dp).fillMaxHeight().padding(vertical = 8.dp).background(desk.ink))
}

/**
 * One bar slot. The underline is always reserved, so becoming active or running
 * never moves anything: accent = active window, short ink line = open.
 */
@Composable
private fun BarButton(
    onClick: () -> Unit,
    minWidth: Dp,
    indicator: Indicator = Indicator.None,
    menu: (() -> List<MenuItem>)? = null,
    content: @Composable () -> Unit,
) {
    val c = desk
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val line = when (indicator) {
        Indicator.Active -> LocalAccent.current
        Indicator.Running -> c.ink
        Indicator.None -> Color.Transparent
    }
    Box(
        Modifier
            .fillMaxHeight()
            .widthIn(min = minWidth)
            .background(if (hovered) c.body else Color.Transparent)
            // Drawn, not laid out: the underline can never change the slot's size.
            .drawBehind {
                val h = (if (indicator == Indicator.Active) 3.dp else 2.dp).toPx()
                val w = if (indicator == Indicator.Running) 12.dp.toPx() else size.width
                drawRect(line, Offset((size.width - w) / 2, size.height - h), Size(w, h))
            }
            .hoverable(interaction)
            .deskClickable(interaction, true, onClick, menu)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}
