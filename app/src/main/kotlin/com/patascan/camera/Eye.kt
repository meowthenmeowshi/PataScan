package com.patascan.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.util.Size
import android.view.Surface
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.patascan.core.imaging.Holding
import com.patascan.data.FlashMode
import com.patascan.engine.UserError
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** The phone's camera: a live picture, small frames to look at, and full photos. */
class Eye(private val context: Context) {

    // A TextureView: it moves and fades with the rest of the screen.
    val view = PreviewView(context).apply {
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        scaleType = PreviewView.ScaleType.FIT_CENTER
        keepScreenOn = true
    }

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "camera-frames") }
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var capture: ImageCapture? = null

    /** Why there is no picture, in plain words; null while all is well. */
    val trouble = MutableStateFlow<String?>(null)
    val hasFlash = MutableStateFlow(false)
    val hasFront = MutableStateFlow(false)
    val isOpen = MutableStateFlow(false)

    // The app itself stays upright, so a phone held sideways has to be noticed here.
    private val holding = Holding()
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val tilt = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            val turned = when (holding.feel(e.values[0], e.values[1], e.values[2], e.timestamp / 1_000_000)) {
                Holding.Way.UPRIGHT -> Surface.ROTATION_0
                Holding.Way.RIGHT_SIDE_UP -> Surface.ROTATION_90
                Holding.Way.LEFT_SIDE_UP -> Surface.ROTATION_270
            }
            capture?.let { if (it.targetRotation != turned) it.targetRotation = turned }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private fun feelTilt(on: Boolean) {
        val s = sensors ?: return
        s.unregisterListener(tilt)
        if (!on) return
        // The plain sensor will do, as Holding takes out the shaking; the gravity one keeps the gyroscope running.
        val sensor = s.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        s.registerListener(tilt, sensor, SensorManager.SENSOR_DELAY_UI)
    }

    /**
     * Starts the camera. It follows [owner] and pauses while the app is in the background.
     * @param frameSize long side of the frames handed to [look]
     */
    suspend fun open(owner: LifecycleOwner, front: Boolean, photos: Boolean, frameSize: Int, look: (ImageProxy) -> Unit) {
        val p = try {
            ProcessCameraProvider.awaitInstance(context)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            trouble.value = "The camera could not be started."
            return
        }
        provider = p
        hasFront.value = runCatching { p.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) }.getOrDefault(false)
        val wanted = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        val other = if (front) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
        val lens = listOf(wanted, other).firstOrNull { runCatching { p.hasCamera(it) }.getOrDefault(false) }
        if (lens == null) {
            trouble.value = "This phone has no camera that PataScan can use."
            return
        }

        // Everything in the same 4:3 shape, so an outline found in a frame fits the live picture.
        fun shape() = ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy(AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO))
        val preview = Preview.Builder().setResolutionSelector(shape().build()).build()
        preview.surfaceProvider = view.surfaceProvider
        val frames = ImageAnalysis.Builder()
            .setResolutionSelector(shape().setResolutionStrategy(ResolutionStrategy(Size(frameSize, frameSize * 3 / 4), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build())
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        frames.setAnalyzer(worker) { image ->
            val from = SystemClock.elapsedRealtime()
            image.use { runCatching { look(it) } }
            // Looking more often would only warm up the phone.
            val rest = PAUSE_MS - (SystemClock.elapsedRealtime() - from)
            if (rest > 0) runCatching { Thread.sleep(rest) }
        }
        val still = if (!photos) null else ImageCapture.Builder().setResolutionSelector(shape().build())
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).setJpegQuality(95).build()
        try {
            // After switching cameras, the one before may still report that it closed.
            camera?.cameraInfo?.cameraState?.removeObservers(owner)
            p.unbindAll()
            val c = p.bindToLifecycle(owner, lens, *listOfNotNull(preview, frames, still).toTypedArray())
            camera = c
            capture = still
            hasFlash.value = c.cameraInfo.hasFlashUnit()
            c.cameraInfo.cameraState.observe(owner) { state ->
                val open = state.type == CameraState.Type.OPEN
                // The sensor rests whenever the camera does, such as in the background.
                if (open != isOpen.value) feelTilt(open)
                isOpen.value = open
                trouble.value = state.error?.let { explain(it.code) }
            }
        } catch (e: Exception) {
            android.util.Log.e("Eye", "Camera did not start", e)
            trouble.value = "The camera could not be started."
        }
    }

    private fun explain(code: Int): String? = when (code) {
        CameraState.ERROR_CAMERA_IN_USE, CameraState.ERROR_MAX_CAMERAS_IN_USE -> "Another app is using the camera. Close it and come back."
        CameraState.ERROR_CAMERA_DISABLED -> "The camera is switched off for all apps on this phone."
        CameraState.ERROR_DO_NOT_DISTURB_MODE_ENABLED -> "The camera does not work while Do Not Disturb is on. Switch it off and come back."
        CameraState.ERROR_CAMERA_FATAL_ERROR -> "The camera stopped working. Restarting the phone usually helps."
        // The rest sort themselves out.
        else -> null
    }

    fun light(mode: FlashMode) {
        camera?.cameraControl?.enableTorch(mode == FlashMode.TORCH)
        capture?.flashMode = when (mode) {
            FlashMode.ON -> ImageCapture.FLASH_MODE_ON
            FlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
            else -> ImageCapture.FLASH_MODE_OFF
        }
    }

    fun focus(x: Float, y: Float) {
        val action = FocusMeteringAction.Builder(view.meteringPointFactory.createPoint(x, y)).setAutoCancelDuration(4, TimeUnit.SECONDS).build()
        camera?.cameraControl?.startFocusAndMetering(action)
    }

    /** Changes the zoom by a factor and returns the new value. */
    fun zoom(factor: Float): Float {
        val now = camera?.cameraInfo?.zoomState?.value ?: return 1f
        val next = (now.zoomRatio * factor).coerceIn(now.minZoomRatio, minOf(now.maxZoomRatio, 8f))
        camera?.cameraControl?.setZoomRatio(next)
        return next
    }

    suspend fun shoot(file: File): Unit = suspendCancellableCoroutine { c ->
        val still = capture ?: return@suspendCancellableCoroutine c.resumeWithException(UserError("The camera is not ready yet."))
        file.parentFile?.mkdirs()
        still.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(), ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(result: ImageCapture.OutputFileResults) = c.resume(Unit)
                override fun onError(e: ImageCaptureException) =
                    c.resumeWithException(if (e.imageCaptureError == ImageCapture.ERROR_FILE_IO) e else UserError("The photo could not be taken. Try again.", e))
            },
        )
    }

    fun close() {
        feelTilt(false)
        provider?.unbindAll()
        worker.shutdown()
    }

    private companion object {
        const val PAUSE_MS = 70L
    }
}
