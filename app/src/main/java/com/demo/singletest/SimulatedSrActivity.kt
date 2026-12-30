package com.demo.singletest

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

class SimulatedSrActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = FrameLayout(this)
        content.addView(SrSurface(), FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xDDFFFFFF.toInt())
            val padding = (12 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding)
            addView(TextView(context).apply {
                setText(R.string.sr_sim_help)
                setTextColor(Color.BLACK)
            })
            addView(Button(context).apply {
                setText(R.string.sr_sim_open_settings)
                setOnClickListener {
                    Log.i(TAG, "open settings taskId=$taskId")
                    startActivity(Intent(this@SimulatedSrActivity, SimulatedSettingsActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            })
        }
        content.addView(controls, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP
        ))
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
        Log.i(TAG, "SR $event pid=${Process.myPid()} taskId=$taskId " +
            "multiWindow=$isInMultiWindowMode size=${decor.width}x${decor.height} " +
            "visible=$visible bounds=$rect uptimeMs=${SystemClock.uptimeMillis()}")
    }

    private inner class SrSurface : SurfaceView(this@SimulatedSrActivity), SurfaceHolder.Callback {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        init {
            holder.addCallback(this)
        }

        override fun surfaceCreated(holder: SurfaceHolder) {
            record("surfaceCreated")
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            record("surfaceChanged width=$width height=$height format=$format")
            var canvas: Canvas? = null
            try {
                canvas = holder.lockCanvas()
                if (canvas == null) {
                    Log.e(TAG, "SR unable to lock surface")
                    return
                }
                drawScene(canvas)
            } catch (e: IllegalArgumentException) {
                Log.e(TAG, "SR unable to draw surface", e)
            } catch (e: IllegalStateException) {
                Log.e(TAG, "SR unable to draw surface", e)
            } finally {
                if (canvas != null) holder.unlockCanvasAndPost(canvas)
            }
        }

        override fun surfaceDestroyed(holder: SurfaceHolder) {
            record("surfaceDestroyed")
        }

        private fun drawScene(canvas: Canvas) {
            val width = canvas.width.toFloat()
            val height = canvas.height.toFloat()
            canvas.drawColor(Color.rgb(28, 48, 65))
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 6f
            paint.color = Color.CYAN
            canvas.drawRect(4f, 4f, width - 4f, height - 4f, paint)
            paint.color = Color.YELLOW
            canvas.drawLine(width / 2, 0f, width / 2, height, paint)
            canvas.drawLine(0f, height / 2, width, height / 2, paint)
            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            paint.textSize = 24 * resources.displayMetrics.scaledDensity
            canvas.drawText("SIMULATED SR", 20f, height - 48f, paint)
            canvas.drawText("${canvas.width} x ${canvas.height}", 20f, height - 16f, paint)
        }
    }

    companion object {
        private const val TAG = "SrSettingsRepro"
    }
}
