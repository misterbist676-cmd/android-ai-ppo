package com.example.android_aippo

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import java.nio.ByteBuffer

/**
 * Захват кадров экрана через MediaProjection API + VirtualDisplay + ImageReader.
 * Конвертирует кадры в массив оттенков серого 64x64 и формирует стек из 4 последних кадров (4x64x64).
 */
class ScreenCaptureManager private constructor(
    private val context: Context,
    private val width: Int = 64,
    private val height: Int = 64
) {

    private var mediaProjection: MediaProjection? = null
    private var imageReader: ImageReader? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var displayManager: DisplayManager? = null
    private var handlerThread: HandlerThread? = null
    private var handler: Handler? = null

    // Стек из 4 последних кадров (4 x 64 x 64), значения 0..255
    private val frameStack = FloatArray(4 * 64 * 64)
    private var frameIndex = 0
    private var framesFilled = 0

    private var captureCallback: ((FloatArray) -> Unit)? = null
    private var isCapturing = false

    companion object {
        @Volatile private var instance: ScreenCaptureManager? = null

        fun getInstance(context: Context): ScreenCaptureManager {
            return instance ?: synchronized(this) {
                instance ?: ScreenCaptureManager(context.applicationContext).also { instance = it }
            }
        }
    }

    init {
        handlerThread = HandlerThread("ScreenCaptureThread").apply { start() }
        handler = Handler(handlerThread!!.looper)
    }

    /**
     * Инициализация MediaProjection. Вызывается из Activity/Service с результатом onActivityResult.
     */
    fun initMediaProjection(
        mediaProjectionManager: MediaProjectionManager,
        resultCode: Int,
        data: android.content.Intent?,
        callback: (FloatArray) -> Unit
    ) {
        captureCallback = callback
        mediaProjection = mediaProjectionManager.getMediaProjection(resultCode, data)
        mediaProjection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                stopCapture()
                captureCallback = null
            }
        }, handler)
    }

    fun startCapture() {
        if (isCapturing || mediaProjection == null) return
        isCapturing = true

        imageReader = ImageReader.newInstance(width, height, ImageFormat.RGBA_8888, 2)

        val display = context.getSystemService(Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager
        val displayInfo = display.displayList?.firstOrNull()?.display
        val density = displayInfo?.realMetrics?.densityDpi ?: DisplayManager.DENSITY_DEFAULT

        virtualDisplay = mediaProjection!!.createVirtualDisplay(
            "AI-PPO-Capture",
            width,
            height,
            density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader!!.surface,
            null,
            handler
        )

        handler?.post(captureRunnable)
    }

    fun stopCapture() {
        isCapturing = false
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
    }

    private val captureRunnable = Runnable {
        while (isCapturing) {
            try {
                val image = imageReader?.acquireLatestImage() ?: continue
                val frame = processImage(image)
                image.close()

                // Добавляем кадр в стек
                addFrameToStack(frame)

                // Вызываем callback с полным стеком (4x64x64)
                captureCallback?.invoke(frameStack.copyOf())

                Thread.sleep(33) // ~30 FPS
            } catch (e: Exception) {
                // Игнорируем ошибки захвата
                Thread.sleep(100)
            }
        }
    }

    private fun processImage(image: Image): FloatArray {
        val buffer = image.planes[0].buffer
        val pixelStride = image.planes[0].pixelStride
        val rowStride = image.planes[0].rowStride
        val rowPadding = rowStride - pixelStride * width

        val gray = FloatArray(width * height)
        var idx = 0
        for (y in 0 until height) {
            for (x in 0 until width) {
                val pos = y * rowStride + x * pixelStride
                val r = buffer.get(pos) and 0xFF
                val g = buffer.get(pos + 1) and 0xFF
                val b = buffer.get(pos + 2) and 0xFF
                // Grayscale: 0.299*R + 0.587*G + 0.114*B
                gray[idx] = (0.299f * r + 0.587f * g + 0.114f * b).toFloat()
                idx++
            }
            buffer.position(buffer.position() + rowPadding)
        }
        return gray
    }

    private fun addFrameToStack(frame: FloatArray) {
        // Сдвигаем стек: старые кадры смещаются на 64*64 positions
        val frameSize = 64 * 64
        if (framesFilled < 4) {
            // Первые кадры — просто заполняем
            System.arraycopy(frame, 0, frameStack, framesFilled * frameSize, frameSize)
            framesFilled++
        } else {
            // Сдвигаем влево на один кадр
            System.arraycopy(frameStack, frameSize, frameStack, 0, (4 - 1) * frameSize)
            System.arraycopy(frame, 0, frameStack, (4 - 1) * frameSize, frameSize)
        }
        frameIndex = (frameIndex + 1) % 4
    }

    /**
     * Вернуть текущий стек наблюдений (4 x 64 x 64), значения 0..1.
     */
    fun getObservation(): FloatArray {
        val result = FloatArray(4 * 64 * 64)
        val frameSize = 64 * 64
        for (i in 0 until 4) {
            System.arraycopy(frameStack, i * frameSize, result, i * frameSize, frameSize)
        }
        // Нормализуем 0..255 -> 0..1
        for (i in result.indices) {
            result[i] /= 255.0f
        }
        return result
    }

    fun resetStack() {
        for (i in frameStack.indices) frameStack[i] = 0f
        frameIndex = 0
        framesFilled = 0
    }

    fun release() {
        stopCapture()
        handlerThread?.quitSafely()
    }
}
