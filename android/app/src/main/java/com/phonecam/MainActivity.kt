package com.phonecam

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.net.wifi.WifiManager
import android.os.Bundle
import android.util.Size
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
    private val server = MjpegServer()
    private val exec = Executors.newSingleThreadExecutor()
    private lateinit var preview: PreviewView
    private lateinit var info: TextView
    private var front = false
    private val resolutions = listOf(Size(1280, 720), Size(1920, 1080), Size(640, 480))
    private var resIdx = 0
    private var quality = 80
    private var multicastLock: WifiManager.MulticastLock? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        preview = PreviewView(this)
        info = TextView(this).apply { setTextColor(Color.WHITE); setBackgroundColor(0x88000000.toInt()); setPadding(24, 16, 24, 16); textSize = 16f }
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
        fun btn(t: String, f: (Button) -> Unit) = Button(this).apply { text = t; setOnClickListener { f(this) } }.also { bar.addView(it) }
        btn("Girar cámara") { front = !front; bindCamera() }
        btn("Res: 720p") { resIdx = (resIdx + 1) % resolutions.size; it.text = "Res: ${resolutions[resIdx].height}p"; bindCamera() }
        btn("Calidad: 80") { quality = if (quality >= 95) 50 else quality + 15; it.text = "Calidad: $quality" }
        setContentView(FrameLayout(this).apply {
            addView(preview)
            addView(info, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START))
            addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        })
        multicastLock = (applicationContext.getSystemService(WIFI_SERVICE) as WifiManager).createMulticastLock("phonecam").apply { acquire() }
        server.start()
        refreshInfo()
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) bindCamera()
        else requestPermissions(arrayOf(Manifest.permission.CAMERA), 1)
    }

    override fun onRequestPermissionsResult(rc: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(rc, p, r)
        if (r.firstOrNull() == PackageManager.PERMISSION_GRANTED) bindCamera() else info.text = "Sin permiso de cámara"
    }

    private fun refreshInfo() {
        info.text = "PhoneCam  •  http://${ip()}:8080  •  conectados: ${server.clients}"
        info.postDelayed({ refreshInfo() }, 1000)
    }

    private fun ip(): String = NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }
        .firstOrNull { !it.isLoopbackAddress && it is Inet4Address }?.hostAddress ?: "sin WiFi"

    private fun bindCamera() {
        val fut = ProcessCameraProvider.getInstance(this)
        fut.addListener({
            val provider = fut.get()
            val rs = ResolutionSelector.Builder().setResolutionStrategy(
                ResolutionStrategy(resolutions[resIdx], ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()
            val pv = Preview.Builder().build().also { it.surfaceProvider = preview.surfaceProvider }
            val analysis = ImageAnalysis.Builder().setResolutionSelector(rs)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888).build()
            val bos = ByteArrayOutputStream(512 * 1024)
            analysis.setAnalyzer(exec) { img ->
                try {
                    if (server.clients > 0) {
                        var bmp = img.toBitmap()
                        val rot = img.imageInfo.rotationDegrees
                        if (rot != 0 || front) {
                            val m = Matrix().apply { postRotate(rot.toFloat()); if (front) postScale(-1f, 1f) }
                            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                        }
                        bos.reset(); bmp.compress(Bitmap.CompressFormat.JPEG, quality, bos)
                        server.publish(bos.toByteArray())
                    }
                } finally { img.close() }
            }
            provider.unbindAll()
            val sel = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            provider.bindToLifecycle(this, sel, pv, analysis)
        }, mainExecutor)
    }

    override fun onDestroy() { server.stop(); multicastLock?.release(); exec.shutdown(); super.onDestroy() }
}
