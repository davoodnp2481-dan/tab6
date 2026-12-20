package com.industrial.simulator.cabinet

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.util.concurrent.Executors

/**
 * The user's own face on the indoor panel's screen. Frames come from the front camera, are shrunk to 4:3 and kept
 * only in memory: nothing is saved or sent anywhere, and the camera is released as soon as the screen turns off.
 */
class SelfieCamera {
    var frame by mutableStateOf<ImageBitmap?>(null)
        private set
    /** True while the lens is covered (the picture is almost completely black). */
    var dark by mutableStateOf(false)
        private set
    private var provider: ProcessCameraProvider? = null
    private val executor = Executors.newSingleThreadExecutor()
    @Volatile private var running = false
    @Volatile private var lastMs = 0L

    fun start(context: Context, owner: LifecycleOwner) {
        stop()
        running = true
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val p = future.get()
                provider = p
                if (!running) return@addListener
                val front = p.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
                val selector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()
                analysis.setAnalyzer(executor) { image ->
                    try {
                        val now = System.currentTimeMillis()
                        if (running && now - lastMs >= 66) { lastMs = now; frame = convert(image, front) }
                    } catch (_: Throwable) {
                    } finally {
                        image.close()
                    }
                }
                p.unbindAll()
                p.bindToLifecycle(owner, selector, analysis)
            } catch (_: Throwable) {
                // no camera or no permission: the panel keeps showing its drawn picture
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun stop() {
        running = false
        try { provider?.unbindAll() } catch (_: Throwable) {}
        frame = null
        dark = false
    }

    private fun convert(image: ImageProxy, mirror: Boolean): ImageBitmap {
        val src = image.toBitmap()
        val m = Matrix()
        m.postRotate(image.imageInfo.rotationDegrees.toFloat())
        if (mirror) m.postScale(-1f, 1f)
        val turned = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        // centre-crop to 4:3 like the little screen
        var cw = turned.width
        var ch = (cw * 3f / 4f).toInt()
        if (ch > turned.height) { ch = turned.height; cw = (ch * 4f / 3f).toInt() }
        val cropped = Bitmap.createBitmap(turned, (turned.width - cw) / 2, (turned.height - ch) / 2, cw, ch)
        val small = Bitmap.createScaledBitmap(cropped, 320, 240, true)
        // average brightness of a grid of pixels; with hysteresis so a dim room does not flicker
        var sum = 0L
        var n = 0
        for (yy in 6 until small.height step 24) for (xx in 8 until small.width step 32) {
            val c = small.getPixel(xx, yy)
            sum += (((c shr 16) and 255) * 3 + ((c shr 8) and 255) * 6 + (c and 255)) / 10
            n++
        }
        val mean = if (n == 0) 255 else (sum / n).toInt()
        dark = if (dark) mean < 34 else mean < 20
        return small.asImageBitmap()
    }
}
