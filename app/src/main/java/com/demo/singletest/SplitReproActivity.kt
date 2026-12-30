package com.demo.singletest

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.os.SystemProperties
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import com.demo.singletest.util.L
import gxa.car.appfocus.CarAppFocus
import gxa.car.appfocus.CarAppFocusManager
import gxa.car.utils.VehicleHelper

class SplitReproActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var delayInput: EditText
    private lateinit var status: TextView
    private var pendingAction: Runnable? = null
    private var speedLimitDialog: AlertDialog? = null
    private var appFocus: CarAppFocus? = null
    private var appFocusManager: CarAppFocusManager? = null
    private var aaNavigationFocusRequested = false
    private var aaNavigationFocusOwned = false
    private lateinit var requestFocusButton: Button
    private lateinit var releaseFocusButton: Button
    private val appFocusCallback = object : CarAppFocusManager.OnAppFocusOwnershipCallback {
        override fun onAppFocusOwnershipLost(appType: Int) {
            if (appType == NAVIGATION_FOCUS_TYPE) {
                aaNavigationFocusRequested = false
                aaNavigationFocusOwned = false
            }
            record("AppFocus ownership lost appType=$appType")
            updateFocusButtons()
        }

        override fun onAppFocusOwnershipGranted(appType: Int) {
            if (appType == NAVIGATION_FOCUS_TYPE) {
                aaNavigationFocusRequested = true
                aaNavigationFocusOwned = true
            }
            record("AppFocus ownership granted appType=$appType")
            updateFocusButtons()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_split_repro)
        delayInput = findViewById(R.id.split_repro_delay)
        status = findViewById(R.id.split_repro_status)
        requestFocusButton = findViewById(R.id.split_repro_aa_focus)
        releaseFocusButton = findViewById(R.id.split_repro_release_aa_focus)
        mapOf(
            R.id.split_repro_back to ACTION_BACK,
            R.id.split_repro_finish to ACTION_FINISH,
            R.id.split_repro_remove to ACTION_REMOVE,
            R.id.split_repro_crash to ACTION_CRASH,
            R.id.split_repro_kill to ACTION_KILL
        ).forEach { (id, action) ->
            findViewById<Button>(id).setOnClickListener {
                val delay = readDelay(delayInput.text.toString()) ?: return@setOnClickListener
                if (action == ACTION_CRASH || action == ACTION_KILL) {
                    AlertDialog.Builder(this)
                        .setTitle(R.string.split_repro_confirm_title)
                        .setMessage(R.string.split_repro_confirm_message)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(android.R.string.ok) { _, _ -> schedule(action, delay) }
                        .show()
                } else {
                    schedule(action, delay)
                }
            }
        }
        findViewById<Button>(R.id.split_repro_cancel).setOnClickListener { cancelPending() }
        requestFocusButton.setOnClickListener { requestAaNavigationFocus() }
        releaseFocusButton.setOnClickListener { releaseAaNavigationFocus() }
        connectAppFocus()
        record("onCreate")
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        cancelPending()
        setIntent(intent)
        record("onNewIntent")
    }

    override fun onResume() {
        super.onResume()
        L.dd(VehicleHelper.getInstance().vehiclePlatform)
        record("onResume")
        val action = intent.getStringExtra(EXTRA_ACTION) ?: return
        val delayText = intent.getStringExtra(EXTRA_DELAY) ?: "1500"
        // Consume automation once; returning from the background must not trigger it again.
        intent.removeExtra(EXTRA_ACTION)
        intent.removeExtra(EXTRA_DELAY)
        val delay = readDelay(delayText) ?: return
        delayInput.setText(delay.toString())
        schedule(action, delay)
    }

    override fun onPause() {
        cancelPending()
        record("onPause")
        super.onPause()
    }

    override fun onStop() {
        record("onStop")
        super.onStop()
    }

    override fun onDestroy() {
        cancelPending()
        releaseAaNavigationFocus()
        appFocus?.disconnect()
        appFocus = null
        appFocusManager = null
        speedLimitDialog?.window?.decorView?.animate()?.cancel()
        speedLimitDialog?.dismiss()
        speedLimitDialog = null
        record("onDestroy")
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        record("onConfigurationChanged")
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        record("onWindowFocusChanged=$hasFocus")
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean) {
        super.onMultiWindowModeChanged(isInMultiWindowMode)
        record("onMultiWindowModeChanged=$isInMultiWindowMode")
    }

    private fun showSpeedLimitDialog() {
        if (speedLimitDialog?.isShowing == true) return
        val activityToken = window.decorView.windowToken
        if (activityToken == null) {
            reportError(getString(R.string.split_repro_dialog_no_token))
            return
        }
        cancelPending()
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
            .setTitle(R.string.split_repro_speed_title)
            .setMessage(R.string.split_repro_speed_message)
            .setPositiveButton(R.string.split_repro_speed_close, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        val dialogWindow = dialog.window
        if (dialogWindow == null) {
            reportError(getString(R.string.split_repro_dialog_no_window))
            return
        }
        dialogWindow.setType(WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG)
        dialogWindow.attributes = dialogWindow.attributes.apply { token = activityToken }
        dialog.setOnDismissListener {
            if (speedLimitDialog === dialog) speedLimitDialog = null
            record("speed dialog onDismiss")
        }
        dialog.setOnShowListener {
            record("speed dialog shown windowType=${dialogWindow.attributes.type}")
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = false
                record("speed dialog exit animation start durationMs=$DIALOG_EXIT_DURATION_MS")
                dialogWindow.decorView.animate()
                    .alpha(0f)
                    .setDuration(DIALOG_EXIT_DURATION_MS)
                    .withEndAction {
                        record("speed dialog exit animation end")
                        dialog.dismiss()
                    }
                    .start()
                record("speed dialog close activity finish")
                finish()
            }
        }
        speedLimitDialog = dialog
        dialog.show()
    }

    private fun connectAppFocus() {
        appFocus = CarAppFocus.createAppFocus(
            this,
            object : CarAppFocus.SdkServiceConnection {
                override fun onSdkAppFocusChange(
                    manager: CarAppFocusManager?,
                    connected: Boolean
                ) {
                    appFocusManager = if (connected) manager else null
                    if (!connected) {
                        aaNavigationFocusRequested = false
                        aaNavigationFocusOwned = false
                    }
                    record("AppFocus service connected=$connected")
                    updateFocusButtons()
                }

                override fun onServiceConnected(name: ComponentName?, service: IBinder?) = Unit

                override fun onServiceDisconnected(name: ComponentName?) {
                    appFocusManager = null
                    aaNavigationFocusRequested = false
                    aaNavigationFocusOwned = false
                    record("AppFocus service disconnected")
                    updateFocusButtons()
                }
            },
            handler
        )
    }

    private fun requestAaNavigationFocus() {
        val manager = appFocusManager
        if (manager == null) {
            reportError(getString(R.string.split_repro_app_focus_not_connected))
            return
        }
        val result = manager.requestAppFocus(
            NAVIGATION_FOCUS_TYPE,
            appFocusCallback
        )
        if (result == CarAppFocusManager.APP_FOCUS_REQUEST_SUCCEEDED) {
            aaNavigationFocusRequested = true
            record("Requested navigation focus as $AA_PROJECTION_PACKAGE result=$result")
            updateFocusButtons()
        } else {
            reportError(getString(R.string.split_repro_app_focus_request_failed, result))
        }
    }

    private fun releaseAaNavigationFocus() {
        val manager = appFocusManager
        if (manager != null && aaNavigationFocusRequested) {
            manager.abandonAppFocus(
                appFocusCallback,
                NAVIGATION_FOCUS_TYPE
            )
            aaNavigationFocusRequested = false
            aaNavigationFocusOwned = false
            record("Released navigation focus as $AA_PROJECTION_PACKAGE")
            updateFocusButtons()
        }
    }

    private fun updateFocusButtons() {
        if (!::requestFocusButton.isInitialized || !::releaseFocusButton.isInitialized) return
        requestFocusButton.isEnabled = appFocusManager != null && !aaNavigationFocusOwned
        releaseFocusButton.isEnabled = appFocusManager != null && aaNavigationFocusRequested
    }

    private fun readDelay(text: String): Long? {
        val delay = text.toLongOrNull()
        if (delay == null || delay !in 0L..30000L) {
            reportError(getString(R.string.split_repro_invalid_delay))
            return null
        }
        return delay
    }

    private fun schedule(action: String, delay: Long) {
        if (action !in setOf(ACTION_BACK, ACTION_FINISH, ACTION_REMOVE, ACTION_CRASH, ACTION_KILL)) {
            reportError(getString(R.string.split_repro_invalid_action, action))
            return
        }
        cancelPending()
        if (!isInMultiWindowMode) {
            reportError(getString(R.string.split_repro_not_split))
            return
        }
        val runnable = Runnable {
            pendingAction = null
            if (!isInMultiWindowMode) {
                reportError(getString(R.string.split_repro_not_split))
                return@Runnable
            }
            record("execute action=$action")
            when (action) {
                ACTION_BACK -> {
                    val moved = moveTaskToBack(true)
                    if (moved) {
                        record("moveTaskToBack result=true")
                    } else {
                        reportError(getString(R.string.split_repro_back_failed))
                    }
                }
                ACTION_FINISH -> finish()
                ACTION_REMOVE -> finishAndRemoveTask()
                ACTION_CRASH -> throw IllegalStateException(
                    "SplitRepro intentional crash: pid=${Process.myPid()} taskId=$taskId"
                )
                ACTION_KILL -> Process.killProcess(Process.myPid())
            }
        }
        if (!handler.postDelayed(runnable, delay)) {
            reportError(getString(R.string.split_repro_schedule_failed))
            return
        }
        pendingAction = runnable
        record("scheduled action=$action delayMs=$delay")
        Toast.makeText(
            this, getString(R.string.split_repro_scheduled, action, delay), Toast.LENGTH_SHORT
        ).show()
    }

    private fun cancelPending() {
        val runnable = pendingAction ?: return
        handler.removeCallbacks(runnable)
        pendingAction = null
        record("cancelled")
    }

    private fun record(event: String) {
        val decor = window.decorView
        val message = "$event pid=${Process.myPid()} taskId=$taskId " +
            "multiWindow=$isInMultiWindowMode size=${decor.width}x${decor.height} " +
            "uptimeMs=${SystemClock.uptimeMillis()}"
        L.i(TAG, message)
        status.text = message
    }

    private fun reportError(message: String) {
        L.e(TAG, "$message pid=${Process.myPid()} taskId=$taskId")
        status.text = message
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    companion object {
        private const val TAG = "SplitRepro"
        private const val AA_PROJECTION_PACKAGE = "com.desaysv.auto.projection"
        private const val NAVIGATION_FOCUS_TYPE =
            CarAppFocusManager.APP_FOCUS_TYPE_NAVIGATION_ENTER_OR_EXIT
        private const val EXTRA_ACTION = "repro_action"
        private const val EXTRA_DELAY = "repro_delay_ms"
        private const val ACTION_BACK = "back"
        private const val ACTION_FINISH = "finish"
        private const val ACTION_REMOVE = "remove"
        private const val ACTION_CRASH = "crash"
        private const val ACTION_KILL = "kill"
        private const val DIALOG_EXIT_DURATION_MS = 180L
    }
}
