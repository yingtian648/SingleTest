package com.demo.singletest

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class SimulatedSettingsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(235, 239, 244))
            val padding = (24 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding)
            addView(TextView(context).apply {
                setText(R.string.sr_sim_settings_title)
                setTextColor(Color.BLACK)
                textSize = 28f
            })
            addView(TextView(context).apply {
                setText(R.string.sr_sim_settings_help)
                setTextColor(Color.BLACK)
                textSize = 18f
            })
            addView(Button(context).apply {
                setText(R.string.sr_sim_close_settings)
                setOnClickListener { finish() }
            })
        }
        setContentView(content)
        record("onCreate")
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        record("onNewIntent")
    }

    override fun onResume() {
        super.onResume()
        record("onResume")
    }

    override fun onPause() {
        record("onPause")
        super.onPause()
    }

    override fun onStop() {
        record("onStop")
        super.onStop()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        record("onConfigurationChanged config=$newConfig")
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean) {
        super.onMultiWindowModeChanged(isInMultiWindowMode)
        record("onMultiWindowModeChanged=$isInMultiWindowMode")
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        record("onWindowFocusChanged=$hasFocus")
    }

    override fun onDestroy() {
        record("onDestroy")
        super.onDestroy()
    }

    private fun record(event: String) {
        val decor = window.decorView
        val rect = Rect()
        val visible = decor.getGlobalVisibleRect(rect)
        Log.i(TAG, "Settings $event pid=${Process.myPid()} taskId=$taskId " +
            "multiWindow=$isInMultiWindowMode size=${decor.width}x${decor.height} " +
            "visible=$visible bounds=$rect uptimeMs=${SystemClock.uptimeMillis()}")
    }

    companion object {
        private const val TAG = "SrSettingsRepro"
    }
}
