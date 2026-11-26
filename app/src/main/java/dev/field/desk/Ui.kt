package dev.field.desk

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.field.ui.FieldText
import dev.field.ui.LocalAccent
import kotlinx.coroutines.delay
import java.util.Calendar

/*
 * DESK's surfaces, drawn to the Field spec (monospace bold copy, 3 dp keys,
 * 4 dp cards, 1.5 dp ink borders, 2 dp on press or active, no ripple) but
 * reading colours from the current DeskColors so they work dark and light.
 */

val KeyShape = RoundedCornerShape(3.dp)
val PanelShape = RoundedCornerShape(4.dp)

@Composable
fun T(
    text: String,
    size: TextUnit,
    modifier: Modifier = Modifier,
    color: Color = desk.ink,
    weight: FontWeight = FontWeight.Bold,
    tracking: TextUnit = 0.sp,
    align: TextAlign? = null,
    maxLines: Int = 1,
) = FieldText(
    text, size, modifier,
    weight = weight, color = color, tracking = tracking, align = align,
    maxLines = maxLines, overflow = TextOverflow.Ellipsis,
)

/** The kit's 26 dp dot grid, in the current palette. */
fun Modifier.dotGrid(color: Color): Modifier = drawWithCache {
    val pitch = 26.dp.toPx()
    val r = 1.dp.toPx()
    onDrawBehind {
        var x = 0f
        while (x <= size.width) {
            var y = 0f
            while (y <= size.height) {
                drawCircle(color, r, Offset(x, y)); y += pitch
            }
            x += pitch
        }
    }
}

@Composable
fun Rule(modifier: Modifier = Modifier, thickness: Dp = 1.5.dp, color: Color = desk.ink) {
    Box(modifier.fillMaxWidth().height(thickness).background(color))
}

/** Paper key. Hover or press: 2 dp border. Active: accent border and label. */
@Composable
fun DeskKey(
    label: String,
    onPress: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    enabled: Boolean = true,
    height: Dp = 36.dp,
    size: TextUnit = 11.sp,
) {
    val c = desk
    val accent = LocalAccent.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val border = when {
        !enabled -> c.dim
        active -> accent
        else -> c.ink
    }
    Box(
        modifier
            .height(height)
            .background(c.paper, KeyShape)
            .border(if (enabled && (pressed || hovered || active)) 2.dp else 1.5.dp, border, KeyShape)
            .hoverable(interaction, enabled)
            .deskClickable(interaction, enabled, onPress)
            .padding(horizontal = 12.dp),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) {
        T(label, size, color = if (!enabled) c.dim else if (active) accent else c.ink, tracking = 1.sp)
    }
}

/** Paper panel with an ink border. */
@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.background(desk.paper, PanelShape).border(1.5.dp, desk.ink, PanelShape)) { content() }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    T(text, 10.sp, modifier, color = desk.dim, tracking = 2.sp)
}

// ---------------------------------------------------------------- clicks and menus

@Immutable
data class MenuItem(val label: String, val enabled: Boolean = true, val action: () -> Unit)

/** Shows one context menu at a time, positioned in window coordinates. */
class MenuController {
    var open by mutableStateOf<Pair<IntOffset, List<MenuItem>>?>(null)
        private set

    fun show(at: Offset, items: List<MenuItem>) {
        if (items.isNotEmpty()) open = IntOffset(at.x.toInt(), at.y.toInt()) to items
    }

    fun dismiss(): Boolean {
        val was = open != null
        open = null
        return was
    }
}

val LocalMenu = staticCompositionLocalOf { MenuController() }

/**
 * Click without ripple, plus a context menu: right-click with a mouse, long-press
 * with a finger. [menu] is built when the menu opens, so it is always current.
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.deskClickable(
    interaction: MutableInteractionSource? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
    menu: (() -> List<MenuItem>)? = null,
): Modifier = composed {
    val menus = LocalMenu.current
    val latestMenu by rememberUpdatedState(menu)
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val source = interaction ?: remember { MutableInteractionSource() }
    var m = this.onGloballyPositioned { coords = it }
    if (menu != null) {
        m = m.pointerInput(Unit) {
            awaitEachGesture {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) {
                    val change = e.changes.first()
                    e.changes.forEach { it.consume() }
                    val at = coords?.takeIf { it.isAttached }?.localToWindow(change.position) ?: change.position
                    latestMenu?.let { menus.show(at, it()) }
                }
            }
        }
    }
    m.combinedClickable(
        interactionSource = source,
        indication = null,
        enabled = enabled,
        role = Role.Button,
        onLongClick = if (menu == null) null else {
            {
                val c = coords?.takeIf { it.isAttached }
                val at = c?.localToWindow(Offset(c.size.width / 2f, c.size.height / 2f)) ?: Offset.Zero
                latestMenu?.let { menus.show(at, it()) }
            }
        },
        onClick = onClick,
    )
}

/**
 * Draws the open context menu over everything. Place it last inside a root Box
 * that starts at the window origin. The menu flips up or left at the edges, and
 * a click anywhere outside closes it.
 */
@Composable
fun MenuHost(menus: MenuController) {
    val (at, items) = menus.open ?: return
    val c = desk
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitEachGesture {
                    val e = awaitPointerEvent(PointerEventPass.Main)
                    if (e.type == PointerEventType.Press) {
                        e.changes.forEach { it.consume() }
                        menus.dismiss()
                    }
                }
            },
    )
    Layout(
        content = {
            Column(
                Modifier
                    .widthIn(min = 180.dp, max = 280.dp)
                    .background(c.paper, PanelShape)
                    .border(1.5.dp, c.ink, PanelShape)
                    .padding(vertical = 4.dp),
            ) {
                for (item in items) MenuRow(item) { menus.dismiss(); item.action() }
            }
        },
    ) { measurables, constraints ->
        val p = measurables.first().measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(constraints.maxWidth, constraints.maxHeight) {
            val x = if (at.x + p.width > constraints.maxWidth) at.x - p.width else at.x
            val y = if (at.y + p.height > constraints.maxHeight) at.y - p.height else at.y
            p.place(x.coerceAtLeast(0), y.coerceAtLeast(0))
        }
    }
}

@Composable
private fun MenuRow(item: MenuItem, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val c = desk
    Box(
        Modifier
            .fillMaxWidth()
            .background(if (hovered && item.enabled) c.ink else c.paper)
            .hoverable(interaction, item.enabled)
            .deskClickable(interaction, item.enabled, onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
    ) {
        T(
            item.label, 11.sp,
            color = when {
                !item.enabled -> c.dim
                hovered -> c.paper
                else -> c.ink
            },
            tracking = 1.sp,
        )
    }
}

// ---------------------------------------------------------------- time

/** Wall-clock millis, updated on each minute boundary. */
@Composable
fun rememberMinuteClock(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000 - now % 60_000 + 50)
        }
    }
    return now
}

@Composable
fun rememberMinuteOfDay(): Int {
    val now = rememberMinuteClock()
    return remember(now) {
        Calendar.getInstance().apply { timeInMillis = now }.let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
    }
}

object Clock {
    private val days = arrayOf("SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT")
    private val months = arrayOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")

    fun time(ms: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = ms }
        return dev.field.ui.Fmt.hhmm(c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE))
    }

    /** THU 26 NOV */
    fun date(ms: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = ms }
        return "${days[c.get(Calendar.DAY_OF_WEEK) - 1]} ${dev.field.ui.Fmt.pad2(c.get(Calendar.DAY_OF_MONTH))} ${months[c.get(Calendar.MONTH)]}"
    }
}

/** Fixed-width spacer so text slots don't change the layout as values change. */
@Composable
fun Slot(width: Dp, content: @Composable () -> Unit) {
    Box(Modifier.width(width), contentAlignment = androidx.compose.ui.Alignment.Center) { content() }
}
