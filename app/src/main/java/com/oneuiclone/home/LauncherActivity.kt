package com.oneuiclone.home

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.WindowManager
import android.window.OnBackInvokedDispatcher
import com.oneuiclone.home.debug.AnimLog

class LauncherActivity : Activity() {

    companion object {
        const val REQUEST_CONTACTS = 4202
        private const val STATE_PAGE = "workspace_page"
    }

    lateinit var launcher: Launcher
        private set
    private var resumedOnce = false
    /** Between onResume and onPause (resumedOnce stays true for good; Home-press detection relies on that). */
    private var resumedNow = false
    private var setupChecked = false
    private var lastUiMode = 0
    private var lastDynamicPalette = IntArray(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AnimLog.init(this)
        AppUpdate.init(this)
        AnimLog.log("activity created")
        window.setDecorFitsSystemWindows(false)
        window.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        lastUiMode = resources.configuration.uiMode
        lastDynamicPalette = readDynamicPalette()
        val savedPage = savedInstanceState?.getInt(STATE_PAGE, 0) ?: 0
        launcher = Launcher(this, savedPage)
        setContentView(launcher.root)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
            launcher.onBack()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::launcher.isInitialized) outState.putInt(STATE_PAGE, launcher.currentPage())
    }

    override fun onStart() {
        super.onStart()
        AnimLog.log("onStart")
        launcher.background.attach()
        launcher.widgets.start()
        launcher.onStart()
    }

    override fun onResume() {
        super.onResume()
        AnimLog.log("onResume")
        resumedOnce = true
        resumedNow = true
        launcher.onResume()
        window.decorView.post { showSetupIfDue() }
    }

    override fun onPause() {
        super.onPause()
        resumedNow = false
        AnimLog.log("onPause")
        launcher.onPause()
    }

    override fun onStop() {
        super.onStop()
        AnimLog.log("onStop")
        launcher.background.detach()
        launcher.onStop()
    }

    override fun onEnterAnimationComplete() {
        super.onEnterAnimationComplete()
        AnimLog.log("onEnterAnimationComplete")
        launcher.closeFinished()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Home pressed while already showing home → collapse states (One UI behaviour).
        val alreadyOnHome = hasWindowFocus() && isResumedCompat()
        AnimLog.log("home intent alreadyOnHome=$alreadyOnHome contract=${intent.hasExtra(GestureNavContract.EXTRA_GESTURE_CONTRACT)}")
        launcher.onNewIntent(intent, alreadyOnHome)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        AnimLog.log("window focus=$hasFocus")
    }

    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        AnimLog.log("top resumed=$isTopResumedActivity")
        launcher.onTopResumedChanged(isTopResumedActivity)
    }

    /**
     * First Home ever (or the first since setup was added): permissions and the wallpaper, once; or setup back in
     * front after it made us Home. Waits for Home's own first-run widget dialog, which would otherwise cover it.
     */
    fun showSetupIfDue() {
        if (isFinishing || !resumedNow || !window.decorView.isAttachedToWindow || !launcher.readyForSetup) return
        com.oneuiclone.home.settings.SetupActivity.resumeAfterHome(this)
        if (!setupChecked) {
            setupChecked = true
            com.oneuiclone.home.settings.SetupActivity.openOnce(this)
        }
    }

    private fun isResumedCompat(): Boolean = window.decorView.isAttachedToWindow && resumedOnce

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val nightChanged = (newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK) != (lastUiMode and Configuration.UI_MODE_NIGHT_MASK)
        lastUiMode = newConfig.uiMode
        val palette = readDynamicPalette()
        val paletteChanged = !palette.contentEquals(lastDynamicPalette)
        lastDynamicPalette = palette
        if (nightChanged) {
            launcher.onUiModeChanged()
        } else if (paletteChanged) {
            launcher.onDynamicColorsChanged()
        }
        launcher.onConfigurationChanged()
    }

    private fun readDynamicPalette(): IntArray = try {
        intArrayOf(
            getColor(android.R.color.system_accent1_400),
            getColor(android.R.color.system_accent1_100),
            getColor(android.R.color.system_accent1_700),
            getColor(android.R.color.system_neutral1_800),
            getColor(android.R.color.system_neutral1_50),
            getColor(android.R.color.system_neutral1_10),
        )
    } catch (_: Exception) { IntArray(0) }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        launcher.widgets.onActivityResult(requestCode, resultCode)
        showSetupIfDue()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_CONTACTS) {
            launcher.onContactsPermission(grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED)
        }
        if (requestCode == AppBubbles.REQUEST_NOTIFICATIONS) {
            AppBubbles.onPermissionResult(this, grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED)
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::launcher.isInitialized) launcher.onTrimMemory(level)
    }

    override fun onDestroy() {
        launcher.widgets.stop()
        launcher.destroy()
        super.onDestroy()
    }
}
