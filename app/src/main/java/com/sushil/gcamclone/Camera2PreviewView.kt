package com.sushil.gcamclone

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.Image
import android.graphics.ImageFormat
import android.media.ImageReader
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.provider.MediaStore
import android.util.Size
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import android.widget.Toast
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

/**
 * Native Camera2 viewfinder and JPEG capture path.
 * Computational GCam processing is kept in a separate optional layer.
 */
class Camera2PreviewView(context: Context) : TextureView(context), TextureView.SurfaceTextureListener {
    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val cameraThread = HandlerThread("GCamCamera2").apply { start() }
    private val cameraHandler = Handler(cameraThread.looper)

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewRequestBuilder: CaptureRequest.Builder? = null
    private var previewSurface: Surface? = null
    private var imageReader: ImageReader? = null
    private var activeArray: Rect? = null
    private var sensorOrientation = 90
    private var maxDigitalZoom = 1f
    private var flashAvailable = false
    private var requestedFacing = CameraCharacteristics.LENS_FACING_BACK
    private var zoomRatio = 1f
    private var flashEnabled = false
    private var captureResultCallback: ((Boolean) -> Unit)? = null
    private var released = false

    init {
        surfaceTextureListener = this
        isOpaque = true
    }

    fun configure(frontFacing: Boolean, zoomRatio: Float, flashEnabled: Boolean) {
        val newFacing = if (frontFacing) CameraCharacteristics.LENS_FACING_FRONT
        else CameraCharacteristics.LENS_FACING_BACK
        val facingChanged = requestedFacing != newFacing
        requestedFacing = newFacing
        this.zoomRatio = zoomRatio.coerceAtLeast(1f)
        this.flashEnabled = flashEnabled

        if (facingChanged && isAvailable) {
            closeCamera()
            openCamera(width, height)
        } else {
            applyPreviewParameters()
        }
    }

    fun takePicture(onSaved: (Boolean) -> Unit) {
        val device = cameraDevice
        val session = captureSession
        val reader = imageReader
        if (device == null || session == null || reader == null) {
            onSaved(false)
            return
        }

        captureResultCallback = onSaved
        try {
            val request = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(reader.surface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                set(
                    CaptureRequest.CONTROL_AE_MODE,
                    if (flashEnabled && flashAvailable) CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH
                    else CaptureRequest.CONTROL_AE_MODE_ON
                )
                set(CaptureRequest.JPEG_ORIENTATION, jpegOrientation())
                activeArray?.let { set(CaptureRequest.SCALER_CROP_REGION, cropForZoom(it, zoomRatio)) }
            }
            session.capture(request.build(), object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(
                    session: CameraCaptureSession,
                    request: CaptureRequest,
                    result: android.hardware.camera2.TotalCaptureResult
                ) {
                    applyPreviewParameters()
                }
            }, cameraHandler)
        } catch (error: Exception) {
            captureResultCallback = null
            onSaved(false)
            postToast("Capture failed: ${error.message}")
        }
    }

    private fun jpegOrientation(): Int {
        val rotation = (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation
        val degrees = when (rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        val orientation = if (requestedFacing == CameraCharacteristics.LENS_FACING_FRONT) {
            sensorOrientation + degrees
        } else {
            sensorOrientation - degrees
        }
        return (orientation + 360) % 360
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        openCamera(width, height)
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        closeCamera()
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    private fun openCamera(viewWidth: Int, viewHeight: Int) {
        if (released || ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return

        try {
            val selectedId = cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == requestedFacing
            } ?: cameraManager.cameraIdList.firstOrNull() ?: return

            val characteristics = cameraManager.getCameraCharacteristics(selectedId)
            activeArray = characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
            maxDigitalZoom = characteristics.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f
            flashAvailable = characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            sensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90

            val jpegSize = chooseJpegSize(characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP))
            imageReader?.close()
            imageReader = ImageReader.newInstance(jpegSize.width, jpegSize.height, ImageFormat.JPEG, 2).also { reader ->
                reader.setOnImageAvailableListener({ source ->
                    val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
                    image.use { saveImage(it) }
                }, cameraHandler)
            }

            cameraManager.openCamera(selectedId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (released) {
                        camera.close()
                        return
                    }
                    cameraDevice = camera
                    createPreviewSession(viewWidth, viewHeight)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    if (cameraDevice === camera) cameraDevice = null
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    if (cameraDevice === camera) cameraDevice = null
                    postToast("Camera error ($error)")
                }
            }, cameraHandler)
        } catch (error: Exception) {
            postToast("Unable to open camera: ${error.message}")
        }
    }

    private fun chooseJpegSize(map: android.hardware.camera2.params.StreamConfigurationMap?): Size {
        val sizes = map?.getOutputSizes(ImageFormat.JPEG)?.toList().orEmpty()
        return sizes
            .filter { it.width.toLong() * it.height.toLong() <= 12_000_000L }
            .maxByOrNull { it.width.toLong() * it.height.toLong() }
            ?: sizes.maxByOrNull { it.width.toLong() * it.height.toLong() }
            ?: Size(4000, 3000)
    }

    private fun createPreviewSession(viewWidth: Int, viewHeight: Int) {
        val texture = surfaceTexture ?: return
        val device = cameraDevice ?: return
        val reader = imageReader ?: return
        texture.setDefaultBufferSize(viewWidth.coerceAtLeast(640), viewHeight.coerceAtLeast(480))
        previewSurface?.release()
        previewSurface = Surface(texture)
        val surface = previewSurface ?: return

        try {
            val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(surface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            }
            device.createCaptureSession(
                listOf(surface, reader.surface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (cameraDevice !== device) {
                            session.close()
                            return
                        }
                        captureSession = session
                        previewRequestBuilder = builder
                        applyPreviewParameters()
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        session.close()
                        postToast("Camera preview configuration failed")
                    }
                },
                cameraHandler
            )
        } catch (error: Exception) {
            postToast("Preview setup failed: ${error.message}")
        }
    }

    private fun applyPreviewParameters() {
        val session = captureSession ?: return
        val builder = previewRequestBuilder ?: return
        try {
            builder.set(
                CaptureRequest.CONTROL_AE_MODE,
                if (flashEnabled && flashAvailable) CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH
                else CaptureRequest.CONTROL_AE_MODE_ON
            )
            activeArray?.let { builder.set(CaptureRequest.SCALER_CROP_REGION, cropForZoom(it, zoomRatio)) }
            session.setRepeatingRequest(builder.build(), null, cameraHandler)
        } catch (_: Exception) {
            // The camera might be closing while Compose updates the controls.
        }
    }

    private fun cropForZoom(sensor: Rect, requested: Float): Rect {
        val safeZoom = requested.coerceIn(1f, max(1f, maxDigitalZoom))
        val cropWidth = (sensor.width() / safeZoom).toInt().coerceAtLeast(1)
        val cropHeight = (sensor.height() / safeZoom).toInt().coerceAtLeast(1)
        val left = sensor.centerX() - cropWidth / 2
        val top = sensor.centerY() - cropHeight / 2
        return Rect(left, top, left + cropWidth, top + cropHeight)
    }

    private fun saveImage(image: Image) {
        val buffer = image.planes.firstOrNull()?.buffer ?: return
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val name = "GCAM_${timestamp}.jpg"
        var saved = false

        try {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_DCIM + "/GCam Kotlin")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                } else {
                    val directory = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
                        "GCam Kotlin"
                    )
                    directory.mkdirs()
                    put(MediaStore.Images.Media.DATA, File(directory, name).absolutePath)
                }
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                context.contentResolver.openOutputStream(uri)?.use { output -> output.write(bytes) }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val complete = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                    context.contentResolver.update(uri, complete, null, null)
                }
                saved = true
            }
        } catch (_: Exception) {
            saved = false
        }

        val callback = captureResultCallback
        captureResultCallback = null
        if (callback != null) Handler(context.mainLooper).post { callback(saved) }
    }

    private fun postToast(message: String) {
        Handler(context.mainLooper).post {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    private fun closeCamera() {
        try {
            captureSession?.close()
            captureSession = null
            previewRequestBuilder = null
            cameraDevice?.close()
            cameraDevice = null
            imageReader?.close()
            imageReader = null
            previewSurface?.release()
            previewSurface = null
        } catch (_: Exception) {
            // Ignore shutdown races.
        }
    }

    fun release() {
        if (released) return
        released = true
        closeCamera()
        cameraThread.quitSafely()
    }

    override fun onDetachedFromWindow() {
        closeCamera()
        super.onDetachedFromWindow()
    }
}
