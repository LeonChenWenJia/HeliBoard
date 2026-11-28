// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import helium314.keyboard.latin.utils.Log
import java.io.File
import kotlin.concurrent.thread

/** Finds text in images: QR codes (zxing) and printed text (bundled ML Kit model, works offline). */
object ClipboardOcr {
    private const val TAG = "ClipboardOcr"
    private const val MAX_SIZE = 2000 // pixels, larger images are scaled down while decoding
    private const val MAX_TEXT = 5000

    /** calls [onResult] (on the main thread) with the QR code content (first lines) and the recognized text, "" if there is none */
    fun recognize(file: File, onResult: (String) -> Unit) {
        thread {
            try {
                val bitmap = decode(file)
                if (bitmap == null) {
                    runOnMain { onResult("") }
                    return@thread
                }
                val qr = decodeQr(bitmap)
                val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                recognizer.process(InputImage.fromBitmap(bitmap, 0))
                    .addOnSuccessListener {
                        onResult(listOfNotNull(qr, it.text.trim().takeIf { t -> t.isNotEmpty() }).joinToString("\n").take(MAX_TEXT))
                    }
                    .addOnFailureListener {
                        Log.w(TAG, "text recognition failed", it)
                        onResult(qr ?: "")
                    }
                    .addOnCompleteListener { recognizer.close() }
            } catch (e: Throwable) { // never crash the keyboard because of OCR
                Log.w(TAG, "ocr failed", e)
                runOnMain { onResult("") }
            }
        }
    }

    private fun runOnMain(r: () -> Unit) = android.os.Handler(android.os.Looper.getMainLooper()).post(r)

    private fun decode(file: File): Bitmap? = try {
        val opt = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opt)
        opt.inSampleSize = (maxOf(opt.outWidth, opt.outHeight) / MAX_SIZE).coerceAtLeast(1)
        opt.inJustDecodeBounds = false
        BitmapFactory.decodeFile(file.absolutePath, opt)
    } catch (e: Throwable) {
        Log.w(TAG, "can't decode image", e)
        null
    }

    private fun decodeQr(bitmap: Bitmap): String? = try {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val source = RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
        MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source)), mapOf(DecodeHintType.TRY_HARDER to true)).text
    } catch (e: Exception) {
        null // NotFoundException when there is no code
    }
}
