package com.demo.singletest

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.Toast

class AVMActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val closeRunnable = Runnable { closeOverlay("timeout") }
    private lateinit var preview: PreviewSurface

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(
            WindowManager.LayoutParams.FLAG_FULLSCREEN or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        )
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            )
        val content = FrameLayout(this)
        preview = PreviewSurface()
        content.addView(preview, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        val closeButton = Button(this).apply {
            setText(R.string.avm_repro_close)
            setOnClickListener { closeOverlay("button") }
        }
        content.addView(closeButton, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END
        ))
        setContentView(content)
        record("onCreate component=$componentName")
        scheduleClose(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        record("onNewIntent")
        scheduleClose(intent)
    }

    private fun scheduleClose(intent: Intent) {
        handler.removeCallbacks(closeRunnable)
        val timeout = intent.getIntExtra(EXTRA_AUTO_CLOSE_MS, DEFAULT_AUTO_CLOSE_MS)
        if (timeout !in 0..MAX_AUTO_CLOSE_MS) {
            Log.e(TAG, "Invalid $EXTRA_AUTO_CLOSE_MS=$timeout")
            Toast.makeText(this, R.string.avm_repro_invalid_timeout, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        if (timeout > 0 && !handler.postDelayed(closeRunnable, timeout.toLong())) {
            Log.e(TAG, "Failed to schedule automatic close")
            finish()
            return
        }
        record("autoCloseMs=$timeout")
    }

    private fun closeOverlay(reason: String) {
        if (isFinishing || isDestroyed) return
        handler.removeCallbacks(closeRunnable)
        record("close reason=$reason; hide preview surface")
        preview.visibility = View.INVISIBLE
        finish()
        overridePendingTransition(0, 0)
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
        record("onConfigurationChanged")
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        record("onWindowFocusChanged=$hasFocus")
    }

    override fun onDestroy() {
        handler.removeCallbacks(closeRunnable)
        record("onDestroy")
        super.onDestroy()
    }

    private fun record(event: String) {
        Log.i(TAG, "$event pid=${Process.myPid()} taskId=$taskId " +
            "multiWindow=$isInMultiWindowMode windowFocus=${window.decorView.hasWindowFocus()} " +
            "uptimeMs=${SystemClock.uptimeMillis()}")
    }

    private inner class PreviewSurface : SurfaceView(this@AVMActivity), SurfaceHolder.Callback {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        init {
            holder.addCallback(this)
        }

        override fun surfaceCreated(holder: SurfaceHolder) {
            record("surfaceCreated")
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            record("surfaceChanged size=${width}x$height format=$format")
            drawPreview(holder)
        }

        override fun surfaceDestroyed(holder: SurfaceHolder) {
            record("surfaceDestroyed")
        }

        private fun drawPreview(holder: SurfaceHolder) {
            var canvas: Canvas? = null
            try {
                canvas = holder.lockCanvas() ?: run {
                    Log.e(TAG, "Cannot lock preview canvas")
                    return
                }
                canvas.drawColor(Color.rgb(25, 45, 55))
                paint.color = Color.WHITE
                paint.textSize = 32f * resources.displayMetrics.scaledDensity
                canvas.drawText("SIMULATED AVM", 24f, 60f, paint)
            } catch (e: IllegalArgumentException) {
                Log.e(TAG, "Cannot draw preview", e)
            } catch (e: IllegalStateException) {
                Log.e(TAG, "Cannot draw preview", e)
            } finally {
                if (canvas != null) holder.unlockCanvasAndPost(canvas)
            }
        }
    }

    companion object {
        private const val TAG = "AvmRepro"
        private const val EXTRA_AUTO_CLOSE_MS = "auto_close_ms"
        private const val DEFAULT_AUTO_CLOSE_MS = 20000
        private const val MAX_AUTO_CLOSE_MS = 60000
    }
}