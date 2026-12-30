package com.demo.singletest

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

internal class QrFrameDecoder {
    private val reader = MultiFormatReader().apply {
        setHints(mapOf(
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            DecodeHintType.CHARACTER_SET to "UTF-8"
        ))
    }

    fun decode(buffer: ByteBuffer, width: Int, height: Int, rowStride: Int, pixelStride: Int): String {
        val base = buffer.position()
        val luminance = ByteArray(width * height)
        for (y in 0 until height) {
            if (pixelStride == 1) {
                buffer.position(base + y * rowStride)
                buffer.get(luminance, y * width, width)
            } else {
                for (x in 0 until width) {
                    luminance[y * width + x] = buffer.get(base + y * rowStride + x * pixelStride)
                }
            }
        }
        val source = PlanarYUVLuminanceSource(luminance, width, height, 0, 0, width, height, false)
        return try {
            reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text
        } finally {
            reader.reset()
        }
    }
}

class WifiShareActivity : AppCompatActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private val wifi by lazy { applicationContext.getSystemService(WIFI_SERVICE) as WifiManager }
    private val connectivity by lazy { getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager }
    private lateinit var qrInfo: TextView
    private lateinit var qrPreview: PreviewView
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private var network: Network? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var control: WebSocket? = null
    private var client: OkHttpClient? = null
    private var selectedSsid: String? = null
    private var pending: Offer? = null
    @Volatile private var transfer: Transfer? = null
    private var offerDialog: AlertDialog? = null
    @Volatile private var connectionVersion = 0
    @Volatile private var networkVersion = 0
    private var destroyed = false
    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private val scanning = AtomicBoolean(false)
    private var scanVersion = 0
    private var cameraProvider: ProcessCameraProvider? = null
    private var cameraPreview: Preview? = null
    private var cameraAnalysis: ImageAnalysis? = null
    private var qrData: QrData? = null
    private var autoConnectStarted = false

    private data class QrData(val raw: String, val ssid: String, val password: String,
                              val host: String, val port: Int, val account: String)
    private data class Item(val name: String, val size: Long, val md5: String)
    private data class Offer(val host: String, val port: Int, val files: List<Item>)
    private class Transfer(val offer: Offer) {
        val cancelled = AtomicBoolean(false)
        val statuses = LinkedBlockingQueue<JSONObject>()
        @Volatile var socket: Socket? = null
        @Volatile var bytes = 0L
        @Volatile var completed = 0
        @Volatile var failed = 0
    }

    private val heartbeat = object : Runnable {
        override fun run() {
            control?.send("{\"cmd\":\"ping\"}")
            if (control != null) handler.postDelayed(this, 2000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_wifi_share)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        qrInfo = findViewById(R.id.qrInfo)
        qrPreview = findViewById(R.id.qrPreview)
        status = findViewById(R.id.shareStatus)
        progress = findViewById(R.id.receiveProgress)
        findViewById<Button>(R.id.scanQr).setOnClickListener { scanQr() }
        findViewById<Button>(R.id.connectWifi).setOnClickListener { connectWifi() }
        findViewById<Button>(R.id.connectSocket).setOnClickListener { connectControl() }
        findViewById<Button>(R.id.cancelReceive).setOnClickListener { cancelReceive() }
    }

    private fun report(message: String) {
        runOnUiThread { if (!destroyed) status.text = message }
    }

    private fun permissionsGranted(): Boolean {
        val permissions = if (Build.VERSION.SDK_INT >= 33) {
            listOf(Manifest.permission.NEARBY_WIFI_DEVICES)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), 100)
            return false
        }
        return true
    }

    private fun scanQr() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), 101)
            return
        }
        stopScanner()
        val version = scanVersion
        scanning.set(true)
        qrPreview.visibility = View.VISIBLE
        report("请将摄像头对准车机二维码")
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            if (destroyed || version != scanVersion || !scanning.get()) return@addListener
            try {
                val provider = future.get()
                cameraProvider = provider
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(qrPreview.surfaceProvider)
                }
                val decoder = QrFrameDecoder()
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(cameraExecutor) { image ->
                    try {
                        if (scanning.get()) {
                            val plane = image.planes[0]
                            val raw = try {
                                decoder.decode(plane.buffer, image.width, image.height, plane.rowStride, plane.pixelStride)
                            } catch (_: NotFoundException) {
                                null
                            }
                            if (raw != null && scanning.compareAndSet(true, false)) {
                                runOnUiThread { onQrScanned(raw, version) }
                            }
                        }
                    } catch (e: RuntimeException) {
                        Log.e("WifiShare", "QR frame processing failed", e)
                        if (scanning.compareAndSet(true, false)) {
                            runOnUiThread {
                                if (version == scanVersion) {
                                    stopScanner()
                                    report("二维码扫描失败：${e.message}")
                                }
                            }
                        }
                    } finally {
                        image.close()
                    }
                }
                val selector = when {
                    provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                    provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
                    else -> throw IOException("没有可用摄像头")
                }
                cameraPreview = preview
                cameraAnalysis = analysis
                provider.bindToLifecycle(this, selector, preview, analysis)
            } catch (e: Exception) {
                Log.e("WifiShare", "Camera start failed", e)
                stopScanner()
                report("打开摄像头失败：${e.message}")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun onQrScanned(raw: String, version: Int) {
        if (destroyed || version != scanVersion) return
        val data = try {
            val json = JSONObject(raw)
            val ssid = json.getString("ssid")
            val host = json.getString("ipAddress")
            val port = json.getInt("port")
            require(ssid.isNotBlank() && host.isNotBlank() && port in 1..65535) { "热点或服务地址无效" }
            QrData(raw, ssid, json.getString("password"), host, port, json.optString("account", ""))
        } catch (e: Exception) {
            scanning.set(true)
            report("不是有效的车机分享二维码，请重新对准二维码：${e.message}")
            return
        }
        stopScanner()
        qrData = data
        qrInfo.text = "热点：${data.ssid}\nSocket：${data.host}:${data.port}"
        connectWifi()
    }

    private fun stopScanner() {
        scanVersion++
        scanning.set(false)
        cameraAnalysis?.clearAnalyzer()
        val useCases = listOfNotNull(cameraPreview, cameraAnalysis)
        if (useCases.isNotEmpty()) cameraProvider?.unbind(*useCases.toTypedArray())
        cameraPreview = null
        cameraAnalysis = null
        qrPreview.visibility = View.GONE
    }

    @Deprecated("Deprecated in Android")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.isEmpty() || grantResults.any { it != PackageManager.PERMISSION_GRANTED }) {
            if (requestCode == 100 || requestCode == 101) report("所需权限未授予，请在系统设置中允许后重试")
            return
        }
        when (requestCode) {
            100 -> connectWifi()
            101 -> scanQr()
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectWifi() {
        val info = qrData
        if (info == null) {
            report("请先扫描车机二维码")
            return
        }
        if (!permissionsGranted()) return
        if (!wifi.isWifiEnabled) {
            report("请先在系统设置中开启 Wi-Fi，再点击重新连接热点")
            return
        }
        val ssid = info.ssid
        val password = info.password
        closeControl()
        releaseNetwork()
        autoConnectStarted = false
        selectedSsid = ssid
        val version = networkVersion
        report("正在连接 $ssid…")
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val spec = WifiNetworkSpecifier.Builder().setSsid(ssid).apply {
                    if (password.isNotEmpty()) setWpa2Passphrase(password)
                }.build()
                val request = NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .setNetworkSpecifier(spec).build()
                val callback = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(found: Network) {
                        runOnUiThread {
                            if (version == networkVersion && !destroyed) {
                                network = found
                                report("热点已连接，等待分配地址…")
                                maybeConnectControl(found, version)
                            }
                        }
                    }
                    override fun onLinkPropertiesChanged(found: Network, properties: android.net.LinkProperties) {
                        runOnUiThread {
                            if (version == networkVersion && !destroyed && network == found) {
                                maybeConnectControl(found, version)
                            }
                        }
                    }
                    override fun onUnavailable() {
                        if (version == networkVersion) report("热点连接失败或被取消")
                    }
                    override fun onLost(lost: Network) {
                        runOnUiThread {
                            if (version == networkVersion && network == lost) {
                                network = null
                                closeControl()
                                report("热点连接已断开")
                            }
                        }
                    }
                }
                networkCallback = callback
                connectivity.requestNetwork(request, callback, 30000)
            } else {
                @Suppress("DEPRECATION")
                val config = WifiConfiguration().apply {
                    SSID = "\"${ssid.replace("\"", "\\\"")}\""
                    if (password.isEmpty()) allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE)
                    else preSharedKey = "\"${password.replace("\"", "\\\"")}\""
                }
                @Suppress("DEPRECATION")
                val id = wifi.addNetwork(config)
                @Suppress("DEPRECATION")
                if (id < 0 || !wifi.enableNetwork(id, true) || !wifi.reconnect()) {
                    throw IOException("系统拒绝连接热点")
                }
                Thread {
                    val deadline = SystemClock.elapsedRealtime() + 30000
                    while (SystemClock.elapsedRealtime() < deadline && version == networkVersion) {
                        @Suppress("DEPRECATION")
                        val current = wifi.connectionInfo.ssid?.removeSurrounding("\"")
                        val found = connectivity.allNetworks.firstOrNull {
                            connectivity.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
                        }
                        val hasAddress = found != null && connectivity.getLinkProperties(found)?.linkAddresses
                            ?.any { it.address is Inet4Address && !it.address.isLoopbackAddress } == true
                        if (current == ssid && found != null && hasAddress) {
                            runOnUiThread {
                                if (version == networkVersion) {
                                    network = found
                                    report("热点已连接，正在连接 Socket…")
                                    maybeConnectControl(found, version)
                                }
                            }
                            return@Thread
                        }
                        Thread.sleep(500)
                    }
                    if (version == networkVersion) report("热点连接超时")
                }.start()
            }
        } catch (e: Exception) {
            releaseNetwork()
            report("热点连接失败：${e.message}")
        }
    }

    private fun maybeConnectControl(found: Network, version: Int) {
        if (version != networkVersion || autoConnectStarted) return
        val hasAddress = connectivity.getLinkProperties(found)?.linkAddresses
            ?.any { it.address is Inet4Address && !it.address.isLoopbackAddress } == true
        if (hasAddress) {
            autoConnectStarted = true
            connectControl()
        }
    }

    private fun connectControl() {
        val selectedNetwork = network
        if (selectedNetwork == null) {
            report("请先选择并连接热点")
            return
        }
        val info = qrData
        if (info == null || info.ssid != selectedSsid) {
            report("二维码热点与当前连接不一致，请重新扫码")
            return
        }
        closeControl()
        val version = connectionVersion
        val address = connectivity.getLinkProperties(selectedNetwork)?.linkAddresses
            ?.map { it.address }?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
        if (address == null) {
            report("热点尚未分配 IPv4 地址，请稍后重试")
            return
        }
        val request = try {
            Request.Builder().url("http://${info.host}:${info.port}/").build()
        } catch (e: Exception) {
            report("控制服务地址无效：${e.message}")
            return
        }
        val http = OkHttpClient.Builder().socketFactory(selectedNetwork.socketFactory)
            .proxy(java.net.Proxy.NO_PROXY).build()
        client = http
        report("正在连接控制服务…")
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (version != connectionVersion) {
                    webSocket.cancel()
                    return
                }
                val data = JSONObject().put("qr_code_str_md5", digest(info.raw.toByteArray(Charsets.UTF_8)))
                    .put("account_id", info.account)
                    .put("ip_address", address.hostAddress).put("model", Build.MODEL)
                webSocket.send(message("connect_status", data).toString())
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                if (version != connectionVersion) return
                try {
                    handleMessage(webSocket, JSONObject(text), selectedNetwork, version)
                } catch (e: Exception) {
                    Log.e("WifiShare", "Invalid control message", e)
                    runOnUiThread {
                        if (version == connectionVersion) {
                            closeControl()
                            report("协议处理失败：${e.message}")
                        }
                    }
                }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                runOnUiThread {
                    if (version == connectionVersion) {
                        closeControl()
                        report("控制连接失败：${t.message}")
                    }
                }
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                runOnUiThread {
                    if (version == connectionVersion) {
                        closeControl()
                        report("控制连接已关闭：$reason")
                    }
                }
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code, reason)
            }
        }
        control = http.newWebSocket(request, listener)
        handler.postDelayed(heartbeat, 2000)
    }

    private fun handleMessage(ws: WebSocket, msg: JSONObject, selectedNetwork: Network, version: Int) {
        when (msg.getString("cmd")) {
            "connect_status" -> {
                val result = msg.getJSONObject("data").getString("identity_verified")
                if (result == "OK") report("Socket 已连接，等待文件")
                else runOnUiThread {
                    if (version == connectionVersion) {
                        closeControl()
                        report("身份验证失败：$result；请使用当前二维码完整原文")
                    }
                }
            }
            "transfer_connect" -> {
                val data = msg.getJSONObject("data")
                require(data.getString("transport_type") == "tcp") { "不支持的传输类型" }
                val count = data.getInt("file_count")
                val names = data.getJSONArray("file_names")
                val sizes = data.getJSONArray("file_sizes")
                val hashes = data.getJSONArray("file_md5s")
                require(count > 0 && count <= 10000 && names.length() == count &&
                    sizes.length() == count && hashes.length() == count) { "文件列表无效" }
                val files = (0 until count).map {
                    val name = names.getString(it)
                    val size = sizes.getLong(it)
                    val hash = hashes.getString(it)
                    require(name.isNotBlank() && name != "." && name != ".." &&
                        !name.contains('/') && !name.contains('\\') && size >= 0 &&
                        hash.matches(Regex("[0-9a-fA-F]{32}"))) { "文件信息无效" }
                    Item(name, size, hash)
                }
                val host = data.getString("ip_address")
                val port = data.getInt("port")
                require(port in 1..65535) { "文件服务端口无效" }
                val offer = Offer(host, port, files)
                runOnUiThread {
                    if (version != connectionVersion) return@runOnUiThread
                    if (pending != null || transfer != null) {
                        ws.send(message("transfer_connect", JSONObject().put("transfer_verified", "NO")).toString())
                        report("已有接收任务，已拒绝新的请求")
                    } else {
                        pending = offer
                        offerDialog = AlertDialog.Builder(this).setTitle("接收文件")
                            .setMessage("收到 ${files.size} 个文件，是否接收？")
                            .setPositiveButton("接收") { _, _ ->
                                if (pending === offer) {
                                    pending = null
                                    startTransfer(ws, selectedNetwork, offer, version)
                                }
                            }
                            .setNegativeButton("拒绝") { _, _ -> rejectOffer() }
                            .setOnCancelListener { rejectOffer() }.show()
                    }
                }
            }
            "transfer_info" -> {
                val current = transfer
                val data = JSONObject().put("trans_file_count", current?.completed ?: 0)
                    .put("trans_file_size", current?.bytes ?: 0)
                ws.send(message("transfer_info", data).toString())
            }
            "transfer_status" -> transfer?.statuses?.offer(msg.getJSONObject("data"))
            "transfer_disconnect" -> {
                ws.send(message("transfer_disconnect").toString())
                runOnUiThread {
                    if (version == connectionVersion) {
                        val current = transfer
                        try { current?.socket?.close() } catch (e: IOException) {
                            Log.w("WifiShare", "Failed to close file socket", e)
                        }
                        transfer = null
                        report("接收结束：成功 ${current?.completed ?: 0} 个，失败 ${current?.failed ?: 0} 个；文件保存在应用专属 Downloads 目录")
                    }
                }
            }
            "pong" -> Unit
        }
    }

    private fun startTransfer(ws: WebSocket, selectedNetwork: Network, offer: Offer, version: Int) {
        val current = Transfer(offer)
        transfer = current
        progress.progress = 0
        if (!ws.send(message("transfer_connect", JSONObject().put("transfer_verified", "OK")).toString())) {
            transfer = null
            report("发送接收确认失败")
            return
        }
        Thread {
            try {
                val socket = selectedNetwork.socketFactory.createSocket()
                current.socket = socket
                if (current.cancelled.get()) {
                    socket.close()
                    return@Thread
                }
                socket.connect(InetSocketAddress(offer.host, offer.port), 15000)
                socket.soTimeout = 30000
                receiveFiles(ws, current)
            } catch (e: Exception) {
                if (!current.cancelled.get()) {
                    Log.e("WifiShare", "File transfer failed", e)
                    runOnUiThread {
                        if (version == connectionVersion && transfer === current) {
                            cancelReceive()
                            report("文件接收失败：${e.message}")
                        }
                    }
                }
            } finally {
                try { current.socket?.close() } catch (e: IOException) {
                    Log.w("WifiShare", "Failed to close file socket", e)
                }
            }
        }.start()
    }

    private fun receiveFiles(ws: WebSocket, current: Transfer) {
        val dir = getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS)
            ?: throw IOException("无法访问接收目录")
        val total = current.offer.files.fold(0L) { sum, item -> Math.addExact(sum, item.size) }
        val input = current.socket!!.getInputStream()
        var lastPercent = -1
        for ((index, item) in current.offer.files.withIndex()) {
            var attempts = 0
            while (true) {
                if (current.cancelled.get()) return
                val temp = File.createTempFile("share_", ".part", dir)
                try {
                    val md = MessageDigest.getInstance("MD5")
                    var remaining = item.size
                    val base = current.bytes
                    FileOutputStream(temp).use { output ->
                        val buffer = ByteArray(32768)
                        while (remaining > 0) {
                            if (current.cancelled.get()) return
                            val n = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                            if (n < 0) throw EOFException("文件接收不完整")
                            output.write(buffer, 0, n)
                            md.update(buffer, 0, n)
                            remaining -= n
                            current.bytes = base + item.size - remaining
                            val percent = if (total == 0L) 100 else (current.bytes.toDouble() * 100 / total).toInt()
                            if (percent != lastPercent) {
                                lastPercent = percent
                                handler.post { if (transfer === current) progress.progress = percent.coerceIn(0, 100) }
                            }
                        }
                    }
                    val confirmation = current.statuses.poll(30, TimeUnit.SECONDS)
                        ?: throw IOException("等待文件状态超时")
                    if (current.cancelled.get()) return
                    require(confirmation.getInt("trans_file_seq") == index &&
                        confirmation.getString("trans_file_name") == item.name &&
                        confirmation.getLong("trans_file_size") == item.size &&
                        confirmation.getString("trans_file_md5").equals(item.md5, true)) { "文件状态与清单不一致" }
                    val valid = hex(md.digest()).equals(item.md5, true)
                    if (valid) {
                        var destination = File(dir, item.name)
                        var suffix = 1
                        while (destination.exists()) destination = File(dir, "${suffix++}_${item.name}")
                        if (!temp.renameTo(destination)) throw IOException("保存文件失败：${item.name}")
                        current.completed++
                    } else {
                        current.bytes = base
                    }
                    if (!valid) {
                        attempts++
                        if (attempts >= 2) current.failed++
                    }
                    val data = JSONObject().put("trans_file_seq", index).put("trans_error", if (valid) 0 else 3)
                    if (!ws.send(message("transfer_status", data).toString())) throw IOException("发送文件状态失败")
                    if (valid) break
                    if (attempts >= 2) break
                } finally {
                    if (temp.exists() && !temp.delete()) Log.w("WifiShare", "Failed to delete partial file")
                }
            }
        }
    }

    private fun rejectOffer() {
        if (pending != null) {
            pending = null
            if (control?.send(message("transfer_connect", JSONObject().put("transfer_verified", "NO")).toString()) != true) {
                report("发送拒绝接收失败")
            } else report("已拒绝接收")
        }
    }

    private fun cancelReceive() {
        if (pending != null) {
            rejectOffer()
            offerDialog?.dismiss()
            return
        }
        val current = transfer
        if (current == null) {
            report("当前没有接收任务")
            return
        }
        current.cancelled.set(true)
        current.statuses.offer(JSONObject())
        val sent = control?.send(message("transfer_cancel").toString()) == true
        try { current.socket?.close() } catch (e: IOException) {
            Log.w("WifiShare", "Failed to close file socket", e)
        }
        transfer = null
        report(if (sent) "已取消接收；非 GTMC 服务端可能会断开连接" else "已停止接收，但发送取消命令失败")
    }

    private fun closeControl() {
        connectionVersion++
        handler.removeCallbacks(heartbeat)
        offerDialog?.dismiss()
        pending = null
        transfer?.cancelled?.set(true)
        transfer?.statuses?.offer(JSONObject())
        try { transfer?.socket?.close() } catch (e: IOException) {
            Log.w("WifiShare", "Failed to close file socket", e)
        }
        transfer = null
        control?.cancel()
        control = null
        client?.dispatcher?.executorService?.shutdown()
        client?.connectionPool?.evictAll()
        client = null
    }

    private fun releaseNetwork() {
        networkVersion++
        networkCallback?.let { connectivity.unregisterNetworkCallback(it) }
        networkCallback = null
        network = null
        selectedSsid = null
    }

    override fun onDestroy() {
        destroyed = true
        stopScanner()
        cameraExecutor.shutdown()
        closeControl()
        releaseNetwork()
        super.onDestroy()
    }

    private fun message(cmd: String, data: JSONObject? = null): JSONObject =
        JSONObject().put("cmd", cmd).apply { if (data != null) put("data", data) }

    private fun digest(bytes: ByteArray): String = hex(MessageDigest.getInstance("MD5").digest(bytes))
    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
