package dev.field.desk

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Display

/**
 * Android sends the all-apps key (Meta on most keyboards) to the home app as
 * ACTION_ALL_APPS. If it lands on a monitor running DESK, toggle that launcher;
 * otherwise open the phone's home screen with search focused. No UI of its own.
 */
class AllAppsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = display?.displayId ?: Display.DEFAULT_DISPLAY
        if (id != Display.DEFAULT_DISPLAY && DeskBus.desktops.containsKey(id)) {
            DeskBus.toggle(id)
        } else {
            startActivity(
                Intent(this, HomeActivity::class.java)
                    .putExtra(HomeActivity.EXTRA_SEARCH, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        finish()
    }
}
