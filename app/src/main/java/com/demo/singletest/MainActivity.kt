package com.demo.singletest


import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.method.ScrollingMovementMethod
import android.widget.Button
import android.widget.TextView
import androidx.core.app.ActivityCompat
import androidx.core.content.PermissionChecker
import com.demo.singletest.util.L
import com.demo.singletest.util.StatsUtils
import kotlin.system.exitProcess


class MainActivity : Activity() {
    private lateinit var tv: TextView
    private lateinit var btn: Button

    @SuppressLint("RestrictedApi")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        tv = findViewById(R.id.tv)
        btn = findViewById(R.id.btn)
        btn.setOnClickListener {
            test()
        }
        tv.movementMethod = ScrollingMovementMethod.getInstance()
    }

    override fun onResume() {
        super.onResume()
        test()
    }

    private fun test() {
        L.dd()
        Thread(Runnable {
            val builder = StatsUtils.printMobileTraffic(applicationContext, null)
            runOnUiThread {
                builder?.let { tv.text = it.toString() }
            }
        }).start()
    }


    private fun otaDownloadTest() {
        L.dd()

    }
}
