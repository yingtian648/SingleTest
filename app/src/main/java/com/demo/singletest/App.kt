package com.demo.singletest

import android.app.Application

/**
 * @Author lsh
 * @Date 2023/7/14 17:02
 * @Description
 */
class App : Application() {

    companion object {
        lateinit var context: App
            private set
    }

    override fun onCreate() {
        super.onCreate()
        context = this
    }

}