package dev.field.desk

import android.app.ActivityOptions
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.widget.Toast

/**
 * Starting things. On the monitor every start carries the display id and, for new
 * windows, launch bounds. Bounds only apply when the window is created and only on
 * a display in freeform (desktop) mode; an app that is already open just comes to
 * the front where it is.
 */
object Launch {
    fun options(displayId: Int?, bounds: Bounds?): Bundle? {
        if (displayId == null && bounds == null) return null
        val o = ActivityOptions.makeBasic()
        displayId?.let { o.launchDisplayId = it }
        bounds?.let { o.setLaunchBounds(Rect(it.left, it.top, it.right, it.bottom)) }
        return o.toBundle()
    }

    fun app(context: Context, app: AppItem, displayId: Int? = null, bounds: Bounds? = null) {
        val la = context.getSystemService(LauncherApps::class.java)
        runCatching { la.startMainActivity(app.component, app.user, null, options(displayId, bounds)) }
            .onFailure { fail(context, app.title) }
    }

    /**
     * A second window of the same app. Works for apps that allow several tasks
     * (browsers, editors); single-task apps just come to the front.
     */
    fun newWindow(context: Context, app: AppItem, displayId: Int?, bounds: Bounds?) {
        if (app.work) return app(context, app, displayId, bounds)
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(app.component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
        start(context, intent, displayId, bounds, app.title)
    }

    fun appInfo(context: Context, app: AppItem, displayId: Int?, bounds: Bounds?) {
        val la = context.getSystemService(LauncherApps::class.java)
        runCatching { la.startAppDetailsActivity(app.component, app.user, null, options(displayId, bounds)) }
            .onFailure { fail(context, "APP INFO") }
    }

    fun uninstall(context: Context, app: AppItem, displayId: Int?) {
        val intent = Intent(Intent.ACTION_DELETE, Uri.fromParts("package", app.pkg, null))
            .putExtra(Intent.EXTRA_USER, app.user)
        start(context, intent, displayId, null, "UNINSTALL")
    }

    fun setting(context: Context, item: SettingItem, displayId: Int?, bounds: Bounds?) {
        val intent = if (item.action == SettingItem.DESK) {
            Intent(context, SettingsActivity::class.java)
        } else {
            Intent(item.action)
        }
        start(context, intent, displayId, bounds, item.label.uppercase())
    }

    fun item(context: Context, item: Item, displayId: Int?, bounds: (Item) -> Bounds?) = when (item) {
        is AppItem -> app(context, item, displayId, bounds(item))
        is SettingItem -> setting(context, item, displayId, bounds(item))
    }

    fun start(context: Context, intent: Intent, displayId: Int?, bounds: Bounds?, what: String) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent, options(displayId, bounds))
        } catch (_: ActivityNotFoundException) {
            fail(context, what)
        } catch (_: SecurityException) {
            fail(context, what)
        }
    }

    private fun fail(context: Context, what: String) {
        Toast.makeText(context, "CAN'T OPEN $what", Toast.LENGTH_SHORT).show()
    }
}
