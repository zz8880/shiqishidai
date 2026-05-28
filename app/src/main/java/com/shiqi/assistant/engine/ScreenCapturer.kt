package com.shiqi.assistant.engine

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.util.DisplayMetrics
import android.view.WindowManager
import com.shiqi.assistant.util.AppLog

class ScreenCapturer {

    private var screenWidth = 0
    private var screenHeight = 0
    private var screenDensity = 0
    private var mediaProjection: MediaProjection? = null

    fun init(projection: MediaProjection, windowManager: WindowManager) {
        this.mediaProjection = projection
        val metrics = DisplayMetrics()
        windowManager.defaultDisplay.getMetrics(metrics)
        screenWidth = metrics.widthPixels
        screenHeight = metrics.heightPixels
        screenDensity = metrics.densityDpi
        AppLog.d("ScreenCapturer", "初始化: ${screenWidth}x${screenHeight} density=$screenDensity")
    }

    /**
     * 每次截图临时创建 VirtualDisplay，截完立刻释放
     * 避免长期占用 GPU 导致游戏卡顿
     */
    fun capture(): Bitmap? {
        val projection = mediaProjection
        if (projection == null) {
            AppLog.e("ScreenCapturer", "MediaProjection 未初始化")
            return null
        }

        var imageReader: ImageReader? = null
        var virtualDisplay: VirtualDisplay? = null

        try {
            imageReader = ImageReader.newInstance(screenWidth, screenHeight, PixelFormat.RGBA_8888, 1)

            virtualDisplay = projection.createVirtualDisplay(
                "ShiqiCapture",
                screenWidth, screenHeight, screenDensity,
                0, // 不用 VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR，避免干扰游戏
                imageReader.surface,
                null, null
            )

            // 等待画面渲染
            Thread.sleep(100)

            val image: Image? = imageReader.acquireLatestImage()
            if (image == null) {
                AppLog.e("ScreenCapturer", "acquireLatestImage 返回 null")
                return null
            }

            val bitmap = imageToBitmap(image)
            image.close()
            return bitmap

        } catch (e: Exception) {
            AppLog.e("ScreenCapturer", "截图异常: ${e.message}")
            return null
        } finally {
            virtualDisplay?.release()
            imageReader?.close()
        }
    }

    private fun imageToBitmap(image: Image): Bitmap {
        val planes = image.planes
        val buffer = planes[0].buffer
        val pixelStride = planes[0].pixelStride
        val rowStride = planes[0].rowStride
        val rowPadding = rowStride - pixelStride * screenWidth

        val bitmapWidth = screenWidth + rowPadding / pixelStride
        val bitmap = Bitmap.createBitmap(bitmapWidth, screenHeight, Bitmap.Config.ARGB_8888)
        bitmap.copyPixelsFromBuffer(buffer)

        return if (rowPadding == 0) {
            bitmap
        } else {
            Bitmap.createBitmap(bitmap, 0, 0, screenWidth, screenHeight)
        }
    }

    fun getScreenWidth(): Int = screenWidth
    fun getScreenHeight(): Int = screenHeight

    fun release() {
        mediaProjection?.stop()
        mediaProjection = null
    }
}
