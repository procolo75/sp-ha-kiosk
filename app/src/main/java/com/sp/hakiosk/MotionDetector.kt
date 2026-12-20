package com.sp.hakiosk

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.util.Range
import kotlin.math.abs
import kotlin.math.max

/**
 * Motion detection with the front camera: small YUV frames, about 2 per second,
 * average luminance on a 16x12 grid compared with the previous frame.
 */
class MotionDetector(
    private val ctx: Context,
    private val config: Config,
    private val onMotion: () -> Unit,
) {
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var camera: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var prev: IntArray? = null
    private var lastFrame = 0L

    @Volatile var running = false
        private set

    fun start() {
        if (running) return
        if (ctx.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            Log.w(Kiosk.TAG, "camera permission missing: motion detection off")
            return
        }
        running = true
        val t = HandlerThread("motion").also { it.start() }
        thread = t
        handler = Handler(t.looper).also { it.post { open() } }
    }

    fun stop() {
        if (!running) return
        running = false
        val h = handler
        val t = thread
        handler = null
        thread = null
        h?.post {
            closeCamera()
            t?.quitSafely()
        }
    }

    private fun open() {
        if (!running) return
        val h = handler ?: return
        try {
            val cm = ctx.getSystemService(CameraManager::class.java)
            val id = cm.cameraIdList.firstOrNull {
                cm.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) ==
                    CameraCharacteristics.LENS_FACING_FRONT
            } ?: cm.cameraIdList.firstOrNull()
            if (id == null) {
                Log.w(Kiosk.TAG, "no camera")
                return
            }
            val chars = cm.getCameraCharacteristics(id)
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return
            val sizes = map.getOutputSizes(ImageFormat.YUV_420_888)
            val size = sizes.filter { it.width >= 160 }.minByOrNull { it.width * it.height }
                ?: sizes.minBy { it.width * it.height }
            val fps: Range<Int>? = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
                ?.minByOrNull { it.upper }

            val r = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 2)
            r.setOnImageAvailableListener({ rd ->
                val img = rd.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                    process(img)
                } catch (e: Exception) {
                    Log.w(Kiosk.TAG, "frame error", e)
                } finally {
                    img.close()
                }
            }, h)
            reader = r

            cm.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(c: CameraDevice) {
                    if (!running) {
                        c.close()
                        return
                    }
                    camera = c
                    createSession(c, r, fps)
                }

                override fun onDisconnected(c: CameraDevice) {
                    Log.w(Kiosk.TAG, "camera disconnected")
                    retry()
                }

                override fun onError(c: CameraDevice, error: Int) {
                    Log.w(Kiosk.TAG, "camera error $error")
                    retry()
                }
            }, h)
        } catch (e: SecurityException) {
            Log.w(Kiosk.TAG, "camera permission denied", e)
        } catch (e: Exception) {
            Log.w(Kiosk.TAG, "camera open failed", e)
            retry()
        }
    }

    @Suppress("DEPRECATION")
    private fun createSession(c: CameraDevice, r: ImageReader, fps: Range<Int>?) {
        val h = handler ?: return
        try {
            c.createCaptureSession(listOf(r.surface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    session = s
                    try {
                        val req = c.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(r.surface)
                            if (fps != null) set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fps)
                        }.build()
                        s.setRepeatingRequest(req, null, handler)
                        Log.i(Kiosk.TAG, "motion detection running (${r.width}x${r.height})")
                    } catch (e: Exception) {
                        Log.w(Kiosk.TAG, "capture request failed", e)
                        retry()
                    }
                }

                override fun onConfigureFailed(s: CameraCaptureSession) {
                    retry()
                }
            }, h)
        } catch (e: Exception) {
            Log.w(Kiosk.TAG, "session failed", e)
            retry()
        }
    }

    private fun retry() {
        closeCamera()
        handler?.postDelayed({ open() }, 10_000)
    }

    private fun closeCamera() {
        try { session?.close() } catch (_: Exception) {}
        try { camera?.close() } catch (_: Exception) {}
        try { reader?.close() } catch (_: Exception) {}
        session = null
        camera = null
        reader = null
        prev = null
    }

    private fun process(img: Image) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastFrame < 500) return
        lastFrame = now

        val plane = img.planes[0]
        val buf = plane.buffer
        val rowStride = plane.rowStride
        val pixStride = plane.pixelStride
        val cw = img.width / GW
        val ch = img.height / GH
        if (cw == 0 || ch == 0) return

        val grid = IntArray(GW * GH)
        for (gy in 0 until GH) {
            for (gx in 0 until GW) {
                var sum = 0
                var n = 0
                var y = gy * ch
                while (y < (gy + 1) * ch) {
                    var x = gx * cw
                    while (x < (gx + 1) * cw) {
                        sum += buf.get(y * rowStride + x * pixStride).toInt() and 0xFF
                        n++
                        x += 2
                    }
                    y += 2
                }
                grid[gy * GW + gx] = if (n > 0) sum / n else 0
            }
        }

        val p = prev
        prev = grid
        if (p == null) return

        // Ignore global brightness changes (auto exposure, lights): compare against the mean shift.
        val meanShift = (grid.sum() - p.sum()) / grid.size
        val sens = config.motionSensitivity.coerceIn(0, 100)
        val cellThreshold = 40 - sens * 32 / 100                 // 40 .. 8
        val neededCells = max(1, grid.size * (20 - sens * 18 / 100) / 100) // 20% .. 2%
        var changed = 0
        for (i in grid.indices) if (abs(grid[i] - p[i] - meanShift) > cellThreshold) changed++
        if (BuildConfig.DEBUG) Log.d(Kiosk.TAG, "motion frame: changed=$changed needed=$neededCells shift=$meanShift thr=$cellThreshold")
        if (changed >= neededCells) onMotion()
    }

    private companion object {
        const val GW = 16
        const val GH = 12
    }
}
