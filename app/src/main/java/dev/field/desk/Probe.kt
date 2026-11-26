package dev.field.desk

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.os.Build
import android.provider.Settings
import android.view.Display

/**
 * What v0.1 is for: a plain-text readout of the limits we need to confirm on a
 * real phone and monitor (who is home, which secondary home Android picks, whether
 * freeform is on, whether a system taskbar sits on the monitor, whether destroyed
 * events reach us). SETTINGS shows it and can copy it.
 */
object Probe {
    private val globals = listOf(
        "enable_freeform_support",
        "force_desktop_mode_on_external_displays",
        "force_resizable_activities",
        "development_settings_enabled",
    )

    private fun global(context: Context, key: String): String? =
        runCatching { Settings.Global.getString(context.contentResolver, key) }.getOrNull()

    fun freeformFeature(context: Context): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT)

    /**
     * True when windows will most likely open full screen on the monitor: no
     * freeform feature and no desktop-window developer setting that reads "1".
     * Unknown counts as fine, so DESK never nags on a guess.
     */
    fun freeformOff(context: Context): Boolean {
        if (DeskApp.of(context).prefs.flag("hideFreeformHint")) return false
        if (freeformFeature(context)) return false
        val values = globals.take(2).map { global(context, it) }
        if (values.all { it == null }) return false
        return values.none { it == "1" }
    }

    fun report(context: Context): String {
        val pm = context.packageManager
        val home = Access.homePackage(context)
        val secondary = home?.let {
            runCatching {
                pm.queryIntentActivities(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_SECONDARY_HOME).setPackage(it), 0,
                ).firstOrNull()?.activityInfo?.let { a -> "${a.packageName}/${a.name.removePrefix(a.packageName)}" }
            }.getOrNull()
        }
        val lines = ArrayList<String>()
        lines += "DESK ${versionName(context)} / ANDROID ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}) / ${Build.MANUFACTURER} ${Build.MODEL}"
        lines += "HOME APP: ${home ?: "NONE"}${if (home == context.packageName) " (DESK)" else ""}"
        lines += "SECONDARY HOME OF HOME APP: ${secondary ?: "NONE (system default)"}"
        lines += "USAGE ACCESS: ${yes(Access.usage(context))}"
        lines += "FREEFORM FEATURE: ${yes(freeformFeature(context))}"
        for (g in globals) lines += "$g: ${global(context, g) ?: "unset or unreadable"}"
        lines += "DISPLAYS:"
        val dm = context.getSystemService(DisplayManager::class.java)
        for (d in dm.displays) {
            val mode = d.mode
            val flags = buildList {
                if (d.displayId == Display.DEFAULT_DISPLAY) add("DEFAULT")
                if (d.flags and Display.FLAG_PRESENTATION != 0) add("PRESENTATION")
                if (d.flags and Display.FLAG_PRIVATE != 0) add("PRIVATE")
                if (d.flags and Display.FLAG_SECURE != 0) add("SECURE")
            }.joinToString(" ")
            val dpi = context.createDisplayContext(d).resources.displayMetrics.densityDpi
            lines += "  #${d.displayId} \"${d.name}\" ${mode.physicalWidth}x${mode.physicalHeight} ${dpi}dpi ${mode.refreshRate.toInt()}Hz $flags"
            DeskBus.desktops[d.displayId]?.let {
                lines += "     DESK RUNNING, layout ${it.key}, system insets top ${it.insetTop}px bottom ${it.insetBottom}px, destroyed events seen ${it.destroyedEvents}"
            }
        }
        lines += "SAVED LAYOUTS: ${DeskApp.of(context).prefs.knownDisplays().joinToString(", ")}"
        return lines.joinToString("\n")
    }

    private fun yes(b: Boolean) = if (b) "YES" else "NO"

    private fun versionName(context: Context): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
}
