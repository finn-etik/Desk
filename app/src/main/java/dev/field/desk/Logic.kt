package dev.field.desk

import java.util.Locale

/*
 * Plain logic with no Android types, so it runs in JVM unit tests.
 */

// ---------------------------------------------------------------- theme

enum class ThemeMode { System, Light, Dark, Schedule }

object ThemeLogic {
    /**
     * Dark or light. [Schedule] is dark from [darkFromMin] until [darkToMin]
     * (minutes after midnight), wrapping past midnight when from > to.
     */
    fun isDark(mode: ThemeMode, systemDark: Boolean, nowMin: Int, darkFromMin: Int, darkToMin: Int): Boolean =
        when (mode) {
            ThemeMode.System -> systemDark
            ThemeMode.Light -> false
            ThemeMode.Dark -> true
            ThemeMode.Schedule -> inWindow(nowMin, darkFromMin, darkToMin)
        }

    fun inWindow(now: Int, from: Int, to: Int): Boolean = when {
        from == to -> false
        from < to -> now in from until to
        else -> now >= from || now < to
    }
}

// ---------------------------------------------------------------- search

/** Something the launcher can find: an app or a settings entry. */
interface Findable {
    val label: String
}

object Search {
    /**
     * Rank [items] for [query]. Label start beats word start beats substring beats
     * initials ("ds" finds DISPLAY SETTINGS). Ties keep A-Z order. Empty query: nothing.
     */
    fun <T : Findable> rank(query: String, items: List<T>): List<T> {
        val q = normalize(query)
        if (q.isEmpty()) return emptyList()
        return items
            .mapNotNull { item -> score(q, normalize(item.label))?.let { it to item } }
            .sortedWith(compareBy<Pair<Int, T>> { it.first }.thenBy { normalize(it.second.label) })
            .map { it.second }
    }

    /** Lower is better; null = no match. */
    fun score(q: String, label: String): Int? {
        if (label.startsWith(q)) return 0
        val words = label.split(' ', '-', '.', '_').filter { it.isNotEmpty() }
        if (words.any { it.startsWith(q) }) return 1
        if (label.contains(q)) return 2
        val initials = words.joinToString("") { it.take(1) }
        if (q.length >= 2 && initials.startsWith(q)) return 3
        return null
    }

    fun normalize(s: String): String = s.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
}

/** A-Z list with letter headers; anything not starting with A-Z goes under "#" at the end. */
object Alpha {
    data class Section<T>(val letter: String, val items: List<T>)

    fun <T : Findable> sections(items: List<T>): List<Section<T>> {
        val sorted = items.sortedBy { Search.normalize(it.label) }
        return sorted
            .groupBy { letterOf(it.label) }
            .toSortedMap(compareBy { if (it == "#") "~" else it })
            .map { (k, v) -> Section(k, v) }
    }

    fun letterOf(label: String): String {
        val c = label.trim().firstOrNull()?.uppercaseChar() ?: return "#"
        return if (c in 'A'..'Z') c.toString() else "#"
    }
}

// ---------------------------------------------------------------- windows

/** A rectangle in display pixels (left, top, right, bottom), Android-free. */
data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
}

/** How an app's window opens on the monitor. */
enum class WindowShape { Default, Tall, Small, Wide }

object WindowPlanner {
    /** Kit apps get the size they are designed for; everything else opens at [WindowShape.Default]. */
    val presets: Map<String, WindowShape> = mapOf(
        "dev.field.page" to WindowShape.Tall,   // writing column
        "dev.field.tally" to WindowShape.Small, // calculator panel
        "dev.field.gate" to WindowShape.Small,
        "dev.relay" to WindowShape.Small,
        "dev.field.cal" to WindowShape.Wide,
    )

    fun shapeFor(pkg: String): WindowShape = presets[pkg] ?: WindowShape.Default

    /**
     * Launch bounds inside [work] (the display minus the bar). [density] is px per dp.
     * [cascade] shifts each new window a little so stacked windows stay visible,
     * cycling every six windows. The result always fits inside [work].
     */
    fun boundsFor(shape: WindowShape, work: Bounds, density: Float, cascade: Int = 0): Bounds {
        fun dp(v: Int) = (v * density).toInt()
        val margin = dp(24)
        val maxW = work.width - 2 * margin
        val maxH = work.height - 2 * margin
        val (w, h) = when (shape) {
            WindowShape.Tall -> dp(640) to (maxH)
            WindowShape.Small -> dp(380) to dp(600)
            WindowShape.Wide -> (maxW * 0.85f).toInt() to (maxH * 0.85f).toInt()
            WindowShape.Default -> minOf(dp(1120), (maxW * 0.7f).toInt()) to minOf(dp(800), (maxH * 0.85f).toInt())
        }.let { (w, h) -> w.coerceIn(1, maxOf(1, maxW)) to h.coerceIn(1, maxOf(1, maxH)) }

        val step = dp(32) * (cascade.mod(6))
        val left0 = work.left + (work.width - w) / 2 + step
        val top0 = work.top + (work.height - h) / 2 + step
        val left = left0.coerceIn(work.left + margin, maxOf(work.left + margin, work.right - margin - w))
        val top = top0.coerceIn(work.top + margin, maxOf(work.top + margin, work.bottom - margin - h))
        return Bounds(left, top, left + w, top + h)
    }
}

// ---------------------------------------------------------------- running apps

/**
 * Running apps from the usage-event stream. Android gives no list of other apps'
 * windows, so this is an approximation: an app counts as open from its first
 * activity event until all its activities report destroyed (event 24, which some
 * builds hide from apps) or the user dismisses it from the bar.
 */
class RunningApps {
    /** Public UsageEvents.Event codes, plus the hidden ACTIVITY_DESTROYED. */
    object Kind {
        const val RESUMED = 1
        const val PAUSED = 2
        const val STOPPED = 23
        const val DESTROYED = 24
    }

    data class Event(val pkg: String, val cls: String, val kind: Int, val time: Long)

    private val activityState = HashMap<Pair<String, String>, Int>()
    private val firstSeen = LinkedHashMap<String, Long>()
    private var lastResumed: Pair<String, String>? = null

    /** Number of DESTROYED events seen; tells the probe whether this build reports them. */
    var destroyedSeen = 0
        private set

    fun apply(events: List<Event>, ignore: Set<String>) {
        for (e in events) {
            if (e.pkg in ignore) continue
            val key = e.pkg to e.cls
            when (e.kind) {
                Kind.RESUMED -> {
                    activityState[key] = e.kind
                    lastResumed = key
                    firstSeen.getOrPut(e.pkg) { e.time }
                }
                Kind.PAUSED, Kind.STOPPED -> {
                    activityState[key] = e.kind
                    firstSeen.getOrPut(e.pkg) { e.time }
                }
                Kind.DESTROYED -> {
                    destroyedSeen++
                    activityState.remove(key)
                    if (activityState.keys.none { it.first == e.pkg }) firstSeen.remove(e.pkg)
                    if (lastResumed == key) lastResumed = null
                }
            }
        }
    }

    /** DESK itself came to the front (its own resume isn't in [apply]'s stream). */
    fun deskFocused() {
        lastResumed = null
    }

    fun dismiss(pkg: String) {
        activityState.keys.removeAll { it.first == pkg }
        firstSeen.remove(pkg)
        if (lastResumed?.first == pkg) lastResumed = null
    }

    /** Open apps in the order they first appeared, so the bar never reshuffles. */
    fun open(): List<String> = firstSeen.keys.toList()

    /** The app whose activity resumed last and has not paused since. */
    fun active(): String? = lastResumed?.takeIf { activityState[it] == Kind.RESUMED }?.first
}

// ---------------------------------------------------------------- displays

object DisplayKey {
    /**
     * A stable key per monitor for saved layouts. Android doesn't expose a public
     * serial for a display, so the key is its name plus its native resolution.
     */
    fun of(name: String, widthPx: Int, heightPx: Int): String {
        val clean = name.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "display" }
        val (w, h) = if (widthPx >= heightPx) widthPx to heightPx else heightPx to widthPx
        return "$clean-${w}x$h"
    }
}

// ---------------------------------------------------------------- pins

object Pins {
    fun decode(raw: String?): List<String> = raw.orEmpty().split('\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    fun encode(keys: List<String>): String = keys.distinct().joinToString("\n")

    fun toggle(keys: List<String>, key: String): List<String> = if (key in keys) keys - key else keys + key

    /** Move [key] one place left (-1) or right (+1). */
    fun move(keys: List<String>, key: String, by: Int): List<String> {
        val i = keys.indexOf(key)
        val j = i + by
        if (i < 0 || j !in keys.indices) return keys
        return keys.toMutableList().apply { add(j, removeAt(i)) }
    }
}
