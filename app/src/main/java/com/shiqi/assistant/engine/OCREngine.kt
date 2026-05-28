package com.shiqi.assistant.engine

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.shiqi.assistant.model.OCRResult
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlinx.coroutines.suspendCancellableCoroutine
import org.opencv.android.OpenCVLoader
import kotlin.coroutines.resume

class OCREngine {

    private val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    private var opencvInitialized = false

    private fun ensureOpenCV() {
        if (!opencvInitialized) {
            try {
                System.loadLibrary("opencv_java4")
                opencvInitialized = true
                com.shiqi.assistant.util.AppLog.d("OCREngine", "OpenCV 加载成功")
            } catch (e: UnsatisfiedLinkError) {
                com.shiqi.assistant.util.AppLog.e("OCREngine", "OpenCV 加载失败: ${e.message}")
                try {
                    opencvInitialized = OpenCVLoader.initDebug()
                    com.shiqi.assistant.util.AppLog.d("OCREngine", "OpenCV initDebug: $opencvInitialized")
                } catch (e2: Exception) {
                    com.shiqi.assistant.util.AppLog.e("OCREngine", "OpenCV initDebug失败: ${e2.message}")
                }
            }
        }
    }

    suspend fun recognize(
        bitmap: Bitmap,
        regionOffset: IntArray? = null
    ): List<OCRResult> {
        ensureOpenCV()
        val allResults = mutableListOf<OCRResult>()
        val offsetX = regionOffset?.get(0) ?: 0
        val offsetY = regionOffset?.get(1) ?: 0

        // Round 1: Normal + Inverted
        val normalResults = recognizeBitmap(bitmap, offsetX, offsetY)
        allResults.addAll(normalResults)

        if (opencvInitialized) {
            val invertedResults = recognizeInverted(bitmap, offsetX, offsetY)
            allResults.addAll(invertedResults)

            // Round 2: Color isolation
            val colorResults = recognizeColorIsolated(bitmap, offsetX, offsetY)
            allResults.addAll(colorResults)
        }

        // Round 3: Adaptive threshold (for small images)
        val w = bitmap.width
        val h = bitmap.height
        if (w < 600 || h < 400 || allResults.isEmpty()) {
            if (opencvInitialized) {
                val adaptiveResults = recognizeAdaptiveThreshold(bitmap, offsetX, offsetY)
                allResults.addAll(adaptiveResults)
            }
        }

        // Round 4: Enlarge (for small images)
        if (w < 600 || h < 400 && opencvInitialized) {
            val enlargedResults = recognizeEnlarged(bitmap, offsetX, offsetY)
            allResults.addAll(enlargedResults)
        }

        return mergeAndDedup(allResults)
    }

    private suspend fun recognizeBitmap(
        bitmap: Bitmap, offsetX: Int, offsetY: Int
    ): List<OCRResult> {
        val results = doMLKitOCR(bitmap) ?: return emptyList()
        return results.map { it.adjustOffset(offsetX, offsetY) }
    }

    private suspend fun recognizeInverted(
        bitmap: Bitmap, offsetX: Int, offsetY: Int
    ): List<OCRResult> {
        val mat = bitmapToMat(bitmap)
        val inverted = Mat()
        Core.bitwise_not(mat, inverted)
        val invertedBitmap = matToBitmap(inverted)
        inverted.release()
        mat.release()
        return recognizeBitmap(invertedBitmap, offsetX, offsetY).also {
            invertedBitmap.recycle()
        }
    }

    private suspend fun recognizeColorIsolated(
        bitmap: Bitmap, offsetX: Int, offsetY: Int
    ): List<OCRResult> {
        val mat = bitmapToMat(bitmap)
        val hsv = Mat()
        Imgproc.cvtColor(mat, hsv, Imgproc.COLOR_RGB2HSV)

        // White/bright text mask
        val whiteMask = Mat()
        Core.inRange(hsv, Scalar(0.0, 0.0, 160.0), Scalar(180.0, 80.0, 255.0), whiteMask)

        // Yellow/gold text mask
        val yellowMask = Mat()
        Core.inRange(hsv, Scalar(15.0, 30.0, 150.0), Scalar(50.0, 255.0, 255.0), yellowMask)

        val combined = Mat()
        Core.add(whiteMask, yellowMask, combined)

        // Morphological closing then dilation
        val closeKernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(2.0, 2.0))
        Imgproc.morphologyEx(combined, combined, Imgproc.MORPH_CLOSE, closeKernel)

        val dilateKernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(2.0, 1.0))
        Imgproc.dilate(combined, combined, dilateKernel)

        // Create white background, black text image
        val result = Mat(mat.size(), mat.type(), Scalar(255.0, 255.0, 255.0))
        mat.copyTo(result, combined)

        val resultBitmap = matToBitmap(result)
        hsv.release()
        whiteMask.release()
        yellowMask.release()
        combined.release()
        closeKernel.release()
        dilateKernel.release()
        result.release()
        mat.release()

        return recognizeBitmap(resultBitmap, offsetX, offsetY).also {
            resultBitmap.recycle()
        }
    }

    private suspend fun recognizeAdaptiveThreshold(
        bitmap: Bitmap, offsetX: Int, offsetY: Int
    ): List<OCRResult> {
        val mat = bitmapToMat(bitmap)
        val gray = Mat()
        Imgproc.cvtColor(mat, gray, Imgproc.COLOR_RGB2GRAY)

        val blurred = Mat()
        Imgproc.GaussianBlur(gray, blurred, Size(3.0, 3.0), 0.0)

        val binary = Mat()
        Imgproc.adaptiveThreshold(
            blurred, binary, 255.0,
            Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C,
            Imgproc.THRESH_BINARY, 15, 5.0
        )

        val rgb = Mat()
        Imgproc.cvtColor(binary, rgb, Imgproc.COLOR_GRAY2RGB)
        val resultBitmap = matToBitmap(rgb)

        gray.release()
        blurred.release()
        binary.release()
        rgb.release()
        mat.release()

        return recognizeBitmap(resultBitmap, offsetX, offsetY).also {
            resultBitmap.recycle()
        }
    }

    private suspend fun recognizeEnlarged(
        bitmap: Bitmap, offsetX: Int, offsetY: Int
    ): List<OCRResult> {
        val mat = bitmapToMat(bitmap)
        val enlarged = Mat()
        val scale = 2.0
        Imgproc.resize(mat, enlarged, Size(), scale, scale, Imgproc.INTER_CUBIC)
        mat.release()

        val enlargedBitmap = matToBitmap(enlarged)
        enlarged.release()

        // Normal OCR on enlarged (coordinates divided by scale)
        val results = recognizeBitmap(enlargedBitmap, 0, 0).map {
            OCRResult(
                text = it.text,
                confidence = it.confidence,
                boxLeft = (it.boxLeft / scale).toInt(),
                boxTop = (it.boxTop / scale).toInt(),
                boxRight = (it.boxRight / scale).toInt(),
                boxBottom = (it.boxBottom / scale).toInt(),
                centerX = (it.centerX / scale).toInt(),
                centerY = (it.centerY / scale).toInt(),
                width = (it.width / scale).toInt(),
                height = (it.height / scale).toInt()
            )
        }.map { it.adjustOffset(offsetX, offsetY) }.toMutableList()

        // Also do color isolation on enlarged
        val colorResults = recognizeColorIsolated(enlargedBitmap, 0, 0).map {
            OCRResult(
                text = it.text,
                confidence = it.confidence,
                boxLeft = (it.boxLeft / scale).toInt(),
                boxTop = (it.boxTop / scale).toInt(),
                boxRight = (it.boxRight / scale).toInt(),
                boxBottom = (it.boxBottom / scale).toInt(),
                centerX = (it.centerX / scale).toInt(),
                centerY = (it.centerY / scale).toInt(),
                width = (it.width / scale).toInt(),
                height = (it.height / scale).toInt()
            )
        }.map { it.adjustOffset(offsetX, offsetY) }

        results.addAll(colorResults)
        enlargedBitmap.recycle()
        return results
    }

    private suspend fun doMLKitOCR(bitmap: Bitmap): List<OCRResult>? {
        return suspendCancellableCoroutine { continuation ->
            val inputImage = InputImage.fromBitmap(bitmap, 0)
            recognizer.process(inputImage)
                .addOnSuccessListener { visionText ->
                    val results = mutableListOf<OCRResult>()
                    for (block in visionText.textBlocks) {
                        for (line in block.lines) {
                            for (element in line.elements) {
                                val bounds: Rect = element.boundingBox ?: continue
                                if (bounds.width() == 0 || bounds.height() == 0) continue
                                results.add(
                                    OCRResult(
                                        text = element.text,
                                        confidence = element.confidence ?: 0.5f,
                                        boxLeft = bounds.left,
                                        boxTop = bounds.top,
                                        boxRight = bounds.right,
                                        boxBottom = bounds.bottom,
                                        centerX = bounds.centerX(),
                                        centerY = bounds.centerY(),
                                        width = bounds.width(),
                                        height = bounds.height()
                                    )
                                )
                            }
                        }
                    }
                    continuation.resume(results)
                }
                .addOnFailureListener {
                    continuation.resume(null)
                }
        }
    }

    private fun mergeAndDedup(results: List<OCRResult>): List<OCRResult> {
        val merged = mutableListOf<OCRResult>()
        for (result in results) {
            val isDuplicate = merged.any { existing ->
                Math.abs(existing.centerX - result.centerX) < 20 &&
                        Math.abs(existing.centerY - result.centerY) < 20
            }
            if (!isDuplicate) {
                merged.add(result)
            } else {
                val idx = merged.indexOfFirst { existing ->
                    Math.abs(existing.centerX - result.centerX) < 20 &&
                            Math.abs(existing.centerY - result.centerY) < 20
                }
                if (idx >= 0 && result.confidence > merged[idx].confidence) {
                    merged[idx] = result
                }
            }
        }
        return merged
    }

    private fun bitmapToMat(bitmap: Bitmap): Mat {
        val mat = Mat(bitmap.height, bitmap.width, CvType.CV_8UC3)
        val bmp32 = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        Utils.bitmapToMat(bmp32, mat)
        bmp32.recycle()
        return mat
    }

    private fun matToBitmap(mat: Mat): Bitmap {
        val bitmap = Bitmap.createBitmap(mat.cols(), mat.rows(), Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(mat, bitmap)
        return bitmap
    }

    fun release() {
        recognizer.close()
    }
}

private fun OCRResult.adjustOffset(offsetX: Int, offsetY: Int): OCRResult {
    if (offsetX == 0 && offsetY == 0) return this
    return OCRResult(
        text = text,
        confidence = confidence,
        boxLeft = boxLeft + offsetX,
        boxTop = boxTop + offsetY,
        boxRight = boxRight + offsetX,
        boxBottom = boxBottom + offsetY,
        centerX = centerX + offsetX,
        centerY = centerY + offsetY,
        width = width,
        height = height
    )
}
