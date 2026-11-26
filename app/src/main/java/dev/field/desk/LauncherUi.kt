package dev.field.desk

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.field.ui.LocalAccent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private sealed interface Line {
    data class Header(val text: String) : Line
    data class Entry(val item: Item, val index: Int) : Line
}

/**
 * Search first: type to find apps and settings. With no query: pinned apps, then
 * a plain A-Z list. Arrow keys move, Enter opens, Esc clears and then closes.
 */
@Composable
fun LauncherPanel(
    apps: List<AppItem>,
    query: String,
    onQuery: (String) -> Unit,
    pins: List<String>,
    onOpen: (Item) -> Unit,
    menuFor: (Item) -> List<MenuItem>,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    autoFocus: Boolean = true,
    focus: FocusRequester = remember { FocusRequester() },
) {
    val c = desk

    val lines = remember(query, apps, pins) {
        val out = ArrayList<Line>()
        var i = 0
        if (query.isBlank()) {
            val pinned = pins.mapNotNull { k -> apps.firstOrNull { it.key == k } }
            if (pinned.isNotEmpty()) {
                out += Line.Header("PINNED")
                pinned.forEach { out += Line.Entry(it, i++) }
            }
            for (s in Alpha.sections(apps)) {
                out += Line.Header(s.letter)
                s.items.forEach { out += Line.Entry(it, i++) }
            }
        } else {
            Search.rank(query, apps + SettingItem.all).forEach { out += Line.Entry(it, i++) }
        }
        out
    }
    val count = remember(lines) { lines.count { it is Line.Entry } }
    var selected by remember(query) { mutableIntStateOf(if (query.isBlank()) -1 else 0) }
    val listState = rememberLazyListState()

    LaunchedEffect(selected, lines) {
        if (selected < 0) return@LaunchedEffect
        val row = lines.indexOfFirst { it is Line.Entry && it.index == selected }
        val visible = listState.layoutInfo.visibleItemsInfo
        if (row >= 0 && visible.none { it.index == row && it.offset >= 0 && it.offset + it.size <= listState.layoutInfo.viewportEndOffset }) {
            listState.scrollToItem(maxOf(0, row - 2))
        }
    }
    LaunchedEffect(Unit) { if (autoFocus) runCatching { focus.requestFocus() } }

    fun entryAt(index: Int): Item? = (lines.firstOrNull { it is Line.Entry && it.index == index } as Line.Entry?)?.item

    Column(modifier) {
        // Search field
        Box(
            Modifier
                .fillMaxWidth()
                .height(44.dp)
                .background(c.paper, KeyShape)
                .border(2.dp, LocalAccent.current, KeyShape)
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (query.isEmpty()) T("SEARCH APPS AND SETTINGS", 12.sp, color = c.dim, tracking = 1.sp)
            BasicTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                textStyle = TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    letterSpacing = 1.sp,
                    color = c.ink,
                ),
                cursorBrush = SolidColor(LocalAccent.current),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { entryAt(maxOf(0, selected))?.let(onOpen) }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus)
                    .onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (e.key) {
                            Key.DirectionDown -> { if (count > 0) selected = (selected + 1).coerceAtMost(count - 1); true }
                            Key.DirectionUp -> { selected = (selected - 1).coerceAtLeast(if (query.isBlank()) -1 else 0); true }
                            Key.PageDown -> { if (count > 0) selected = (selected + 10).coerceAtMost(count - 1); true }
                            Key.PageUp -> { selected = (selected - 10).coerceAtLeast(0); true }
                            Key.Enter, Key.NumPadEnter -> {
                                entryAt(maxOf(0, selected))?.let(onOpen); true
                            }
                            Key.Escape -> {
                                if (query.isNotEmpty()) onQuery("") else onClose(); true
                            }
                            else -> false
                        }
                    },
            )
        }

        if (query.isNotBlank() && count == 0) {
            T("NOTHING FOUND", 11.sp, Modifier.padding(top = 14.dp, start = 4.dp), color = c.dim, tracking = 1.sp)
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth().weight(1f, fill = false).padding(top = 8.dp),
        ) {
            items(lines, key = { l -> if (l is Line.Header) "h:${l.text}" else "e:${(l as Line.Entry).item.key}:${l.index}" }) { line ->
                when (line) {
                    is Line.Header -> SectionLabel(line.text, Modifier.padding(start = 4.dp, top = 12.dp, bottom = 4.dp))
                    is Line.Entry -> LauncherRow(
                        item = line.item,
                        selected = line.index == selected,
                        pinned = line.item.key in pins,
                        onClick = { onOpen(line.item) },
                        menu = { menuFor(line.item) },
                    )
                }
            }
        }
    }
}

@Composable
private fun LauncherRow(item: Item, selected: Boolean, pinned: Boolean, onClick: () -> Unit, menu: () -> List<MenuItem>) {
    val c = desk
    val accent = LocalAccent.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .height(38.dp)
            .border(
                if (selected) 2.dp else 1.5.dp,
                when {
                    selected -> accent
                    hovered -> c.ink
                    else -> Color.Transparent
                },
                KeyShape,
            )
            .hoverable(interaction)
            .deskClickable(interaction, true, onClick, menu)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        when (item) {
            is AppItem -> AppIcon(item, 22)
            is SettingItem -> Box(Modifier.size(22.dp).border(1.5.dp, c.ink, KeyShape), contentAlignment = Alignment.Center) {
                T("S", 10.sp)
            }
        }
        T(item.label, 12.sp, Modifier.weight(1f), tracking = 0.5.sp)
        val tag = when {
            item is SettingItem -> "SETTINGS"
            item is AppItem && item.work -> "WORK"
            pinned -> "PINNED"
            else -> ""
        }
        if (tag.isNotEmpty()) T(tag, 9.sp, color = c.dim, tracking = 1.sp)
    }
}

/** The app's own icon, loaded off the main thread; an ink square until then. */
@Composable
fun AppIcon(app: AppItem, sizeDp: Int) {
    if (LocalInspectionMode.current) return IconStandIn(app, sizeDp)
    val context = LocalContext.current
    val px = with(LocalDensity.current) { sizeDp.dp.roundToPx() }
    var bmp by remember(app.key, px) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(app.key, px) {
        bmp = withContext(Dispatchers.IO) { DeskApp.of(context).repo.icon(app, px) }
    }
    val b = bmp
    if (b != null) {
        Image(b, contentDescription = null, modifier = Modifier.size(sizeDp.dp))
    } else {
        Box(Modifier.size(sizeDp.dp).border(1.5.dp, desk.dim, KeyShape))
    }
}

/** Previews and screenshots: an ink tile with the app's initial instead of its icon. */
@Composable
private fun IconStandIn(app: AppItem, sizeDp: Int) {
    Box(Modifier.size(sizeDp.dp).background(desk.ink, KeyShape), contentAlignment = Alignment.Center) {
        T(app.label.take(1).uppercase(), (sizeDp / 2).sp, color = desk.paper)
    }
}
