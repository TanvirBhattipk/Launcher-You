package com.oneuiclone.home.widgets

import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle

/**
 * The Bubble, Split, Multi Bubble and 2×1 widgets' settings in other launchers (Pixel Launcher: long-press the
 * widget, then its "Change widget settings" button): whether it shows its name under it so it lines up with the
 * icons, or sits centred in its cell ([QuickOpenWidget.named]). It's optional (configuration_optional), so adding the
 * widget doesn't open it; and as a host drops a new widget whose configuration is cancelled, it always answers OK.
 */
class HostWidgetSettingsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        val info = AppWidgetManager.getInstance(this).getAppWidgetInfo(id)
        val title = info?.loadLabel(packageManager) ?: getString(com.oneuiclone.home.R.string.app_name)
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val theme = if (night) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
        val choices = arrayOf("Align with icons (name under it)", "Centre in the cell (no name)")
        AlertDialog.Builder(this, theme)
            .setTitle(title)
            .setSingleChoiceItems(choices, if (QuickOpenWidget.named(this, id)) 0 else 1) { d, which ->
                QuickOpenWidget.setNamed(this, id, which == 0)
                QuickOpenWidget.updateAnyRemote(this, id)
                d.dismiss()
            }
            .setOnDismissListener { finish() }
            .show()
    }
}
