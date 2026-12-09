package com.example.myassistant.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import android.view.TextureView
import com.example.myassistant.ir.IrOpticalSample
import kotlin.math.abs

/** The center of the visible preview is sampled in memory while the IR tab is foregrounded. */
internal class IrCameraPreview(
    context: Context,
    private val onReady: () -> Unit,
    private val onError: () -> Unit,
) : TextureView(context), TextureView.SurfaceTextureListener {
    private val handler = Handler(Looper.getMainLooper())
    private val frame = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
    private val pixels = IntArray(32 * 32)
    private var device: CameraDevice? = null
    private var capture: CameraCaptureSession? = null
    private var output: Surface? = null
    private var generation = 0
    private var enabled = true
    private var frameAtMs = 0L

    init {
        surfaceTextureListener = this
    }

    @SuppressLint("MissingPermission") // The screen checks CAMERA before constructing the preview.
    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        if (!enabled) return
        val opening = ++generation
        try {
            val manager = context.getSystemService(CameraManager::class.java) ?: return fail(opening)
            val cameraId = manager.cameraIdList.firstOrNull {
                manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) ==
                    CameraCharacteristics.LENS_FACING_BACK
            } ?: return fail(opening)
            val sizes = manager.getCameraCharacteristics(cameraId)
                .get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                ?.getOutputSizes(SurfaceTexture::class.java).orEmpty()
            val size = sizes.minByOrNull { abs(it.width * it.height - 640 * 480) } ?: return fail(opening)
            texture.setDefaultBufferSize(size.width, size.height)
            output = Surface(texture)
            manager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (generation != opening) {
                        camera.close()
                        return
                    }
                    device = camera
                    configure(camera, opening)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    fail(opening)
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    fail(opening)
                }
            }, handler)
        } catch (_: Exception) {
            fail(opening)
        }
    }

    @Suppress("DEPRECATION") // This Camera2 overload directly accepts the preview Surface.
    private fun configure(camera: CameraDevice, opening: Int) {
        val surface = output ?: return fail(opening)
        try {
            camera.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    if (generation != opening) {
                        session.close()
                        return
                    }
                    capture = session
                    try {
                        val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(surface)
                            set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                        }
                        session.setRepeatingRequest(request.build(), null, handler)
                    } catch (_: Exception) {
                        fail(opening)
                    }
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    session.close()
                    fail(opening)
                }
            }, handler)
        } catch (_: Exception) {
            fail(opening)
        }
    }

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        closeCamera()
        return true
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
        if (capture == null) return
        val first = frameAtMs == 0L
        frameAtMs = SystemClock.elapsedRealtime()
        if (first) onReady()
    }

    fun sample(): IrOpticalSample? {
        if (frameAtMs == 0L || SystemClock.elapsedRealtime() - frameAtMs > 450L || !isAvailable) return null
        try {
            getBitmap(frame)
        } catch (_: IllegalStateException) {
            return null
        }
        frame.getPixels(pixels, 0, 32, 0, 0, 32, 32)
        var target = 0
        var surroundings = 0
        for (y in 0 until 32) {
            for (x in 0 until 32) {
                val pixel = pixels[y * 32 + x]
                val luma = (54 * Color.red(pixel) + 183 * Color.green(pixel) + 19 * Color.blue(pixel)) / 256
                if (x in 12..19 && y in 12..19) target += luma
                else surroundings += luma
            }
        }
        return IrOpticalSample(target / 64, surroundings / 960)
    }

    fun release() {
        enabled = false
        closeCamera()
    }

    private fun fail(opening: Int) {
        if (generation != opening) return
        closeCamera()
        onError()
    }

    private fun closeCamera() {
        generation++
        frameAtMs = 0
        capture?.close()
        capture = null
        device?.close()
        device = null
        output?.release()
        output = null
    }
}
