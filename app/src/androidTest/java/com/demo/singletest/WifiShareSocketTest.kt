package com.demo.singletest

import androidx.test.ext.junit.runners.AndroidJUnit4
import okhttp3.OkHttpClient
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WifiShareSocketTest {
    @Test
    fun createsControlClientOnAndroid() {
        val client = OkHttpClient.Builder().build()
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }
}
