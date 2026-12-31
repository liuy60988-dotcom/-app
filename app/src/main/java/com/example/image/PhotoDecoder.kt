package com.example.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

data class PhotoMetadata(
    val fileName: String,
    val mimeType: String,
    val format: String,
    val fileSizeBytes: Long,
    val contentHash: String,
    val isRawOrDng: Boolean,
    val widthPx: Int,
    val heightPx: Int,
    val orientation: Int,
    val cameraMake: String?,
    val cameraModel: String?,
    val capturedAtMs: Long?,
    val capturedAtDisplay: String?,
    val shutterSpeed: String?,
    val aperture: String?,
    val iso: String?,
    val focalLength: String?,
    val hasEmbeddedPreview: Boolean
)

sealed class DecodeResult {
    data class Success(
        val bitmap: Bitmap,
        val usedEmbeddedPreview: Boolean = false
    ) : DecodeResult()

    data class Error(val message: String) : DecodeResult()
}

object PhotoDecoder {

    private val rawExtensions = setOf("dng", "cr2", "cr3", "nef", "arw", "raf", "rw2", "orf", "srw", "pef", "raw")

    private val exifDatePatterns = listOf(
        "yyyy:MM:dd HH:mm:ss",
        "yyyy-MM-dd HH:mm:ss",
        "yyyy:MM:dd HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mm:ss"
    )

    fun detectFormat(fileName: String, mimeType: String): Pair<String, Boolean> {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val mime = mimeType.lowercase(Locale.ROOT)
        return when {
            ext == "dng" || mime.contains("dng") -> "DNG" to true
            ext in rawExtensions || mime.contains("raw") || mime.contains("cr2") || mime.contains("nef") || mime.contains("arw") ->
                ext.uppercase(Locale.ROOT).ifBlank { "RAW" } to true
            ext == "webp" || mime == "image/webp" -> "WebP" to false
            ext == "png" || mime == "image/png" -> "PNG" to false
            ext == "jpeg" -> "JPEG" to false
            ext == "jpg" || mime == "image/jpeg" -> "JPG" to false
            else -> ext.uppercase(Locale.ROOT).ifBlank { "IMG" } to false
        }
    }

    fun queryFileNameAndSize(context: Context, uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "photo_${System.currentTimeMillis()}"
        var size = 0L
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { name = it }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                }
            }
        }
        return name to size
    }

    /**
     * Streaming SHA-256 content hash for reliable duplicate import detection
     * without loading huge RAW/JPEG files into memory at once.
     */
    fun computeContentHash(context: Context, uri: Uri): String? {
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            context.contentResolver.openInputStream(uri)?.use { input ->
                val buffer = ByteArray(64 * 1024)
                var read = input.read(buffer)
                var totalRead = 0L
                // Hash first 8MB + trailing indicator size so multi-GB batches remain fast
                while (read != -1 && totalRead < 8L * 1024L * 1024L) {
                    digest.update(buffer, 0, read)
                    totalRead += read
                    read = input.read(buffer)
                }
                digest.update(totalRead.toString().toByteArray())
            } ?: return null
            digest.digest().joinToString("") { "%02x".format(it) }
        }.getOrNull()
    }

    fun readMetadata(context: Context, uri: Uri): PhotoMetadata? {
        val (fileName, queriedSize) = queryFileNameAndSize(context, uri)
        val mimeType = context.contentResolver.getType(uri) ?: ""
        val (format, isRawOrDng) = detectFormat(fileName, mimeType)
        val contentHash = computeContentHash(context, uri) ?: return null

        var cameraMake: String? = null
        var cameraModel: String? = null
        var capturedAtMs: Long? = null
        var capturedAtDisplay: String? = null
        var shutterSpeed: String? = null
        var aperture: String? = null
        var iso: String? = null
        var focalLength: String? = null
        var orientation = ExifInterface.ORIENTATION_NORMAL
        var widthPx = 0
        var heightPx = 0
        var hasEmbeddedPreview = false

        runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val exif = ExifInterface(input)
                cameraMake = exif.getAttribute(ExifInterface.TAG_MAKE)?.trim()?.takeIf { it.isNotEmpty() }
                cameraModel = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim()?.takeIf { it.isNotEmpty() }
                val rawDate = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                    ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
                if (!rawDate.isNullOrBlank()) {
                    capturedAtMs = parseExifDate(rawDate)
                    capturedAtDisplay = formatDisplayDate(capturedAtMs, rawDate)
                }
                shutterSpeed = formatShutterSpeed(exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME))
                aperture = formatAperture(exif.getAttribute(ExifInterface.TAG_F_NUMBER))
                iso = exif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)
                    ?.trim()?.takeIf { it.isNotEmpty() }
                    ?: exif.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS)?.trim()?.takeIf { it.isNotEmpty() }
                focalLength = formatFocalLength(exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH))
                orientation = exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
                widthPx = exif.getAttributeInt(ExifInterface.TAG_PIXEL_X_DIMENSION, 0)
                    .takeIf { it > 0 } ?: exif.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0)
                heightPx = exif.getAttributeInt(ExifInterface.TAG_PIXEL_Y_DIMENSION, 0)
                    .takeIf { it > 0 } ?: exif.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0)
                hasEmbeddedPreview = exif.hasThumbnail()
            }
        }

        if (widthPx <= 0 || heightPx <= 0) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { input ->
                    BitmapFactory.decodeStream(input, null, bounds)
                }
                if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                    widthPx = bounds.outWidth
                    heightPx = bounds.outHeight
                }
            }
        }

        if (isRawOrDng && !hasEmbeddedPreview) {
            hasEmbeddedPreview = runCatching {
                context.contentResolver.openInputStream(uri)?.use { findEmbeddedJpeg(it) != null } ?: false
            }.getOrDefault(false)
        }

        return PhotoMetadata(
            fileName = fileName,
            mimeType = mimeType,
            format = format,
            fileSizeBytes = queriedSize,
            contentHash = contentHash,
            isRawOrDng = isRawOrDng,
            widthPx = widthPx,
            heightPx = heightPx,
            orientation = orientation,
            cameraMake = cameraMake,
            cameraModel = cameraModel,
            capturedAtMs = capturedAtMs,
            capturedAtDisplay = capturedAtDisplay,
            shutterSpeed = shutterSpeed,
            aperture = aperture,
            iso = iso,
            focalLength = focalLength,
            hasEmbeddedPreview = hasEmbeddedPreview
        )
    }

    /**
     * Decodes a memory-safe bitmap up to [maxDimensionPx].
     * For RAW/DNG, prioritizes embedded JPEG preview first, then Android ImageDecoder/BitmapFactory.
     */
    fun decodeSampledBitmap(
        context: Context,
        uri: Uri,
        maxDimensionPx: Int,
        orientation: Int = ExifInterface.ORIENTATION_NORMAL,
        isRawOrDng: Boolean = false
    ): DecodeResult {
        if (isRawOrDng) {
            // 1. Try ExifInterface embedded preview
            val exifPreview = runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    ExifInterface(input).thumbnailBytes
                }
            }.getOrNull()
            if (exifPreview != null && exifPreview.isNotEmpty()) {
                val bmp = decodeByteArraySampled(exifPreview, maxDimensionPx)
                if (bmp != null) {
                    return DecodeResult.Success(applyOrientation(bmp, orientation), usedEmbeddedPreview = true)
                }
            }

            // 2. Try scanning raw stream for largest embedded JPEG preview (works for many DNG/CR2/NEF/ARW)
            val embeddedBytes = runCatching {
                context.contentResolver.openInputStream(uri)?.use { input -> findEmbeddedJpeg(input) }
            }.getOrNull()
            if (embeddedBytes != null) {
                val bmp = decodeByteArraySampled(embeddedBytes, maxDimensionPx)
                if (bmp != null) {
                    return DecodeResult.Success(applyOrientation(bmp, orientation), usedEmbeddedPreview = true)
                }
            }

            // 3. Try native Android ImageDecoder (API 28+ supports DNG on many devices)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val decoded = runCatching {
                    val source = ImageDecoder.createSource(context.contentResolver, uri)
                    ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        val maxSide = max(info.size.width, info.size.height).coerceAtLeast(1)
                        if (maxSide > maxDimensionPx) {
                            val ratio = maxDimensionPx.toFloat() / maxSide
                            decoder.setTargetSize(
                                (info.size.width * ratio).roundToInt().coerceAtLeast(1),
                                (info.size.height * ratio).roundToInt().coerceAtLeast(1)
                            )
                        }
                    }
                }.getOrNull()
                if (decoded != null) {
                    return DecodeResult.Success(decoded, usedEmbeddedPreview = false)
                }
            }
        }

        // Standard decode with inJustDecodeBounds + inSampleSize
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, bounds)
            } ?: return DecodeResult.Error("無法開啟照片串流（可能已失去存取權限）")

            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return if (isRawOrDng) {
                    DecodeResult.Error("此裝置不支援解碼此 RAW 格式，且檔案中未找到可用的內嵌預覽圖")
                } else {
                    DecodeResult.Error("無法辨識的圖片格式或檔案已損毀")
                }
            }

            val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDimensionPx)
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bitmap = context.contentResolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, opts)
            } ?: return DecodeResult.Error("圖片解碼失敗")

            val scaled = scaleDownIfNeeded(bitmap, maxDimensionPx)
            val rotated = applyOrientation(scaled, orientation)
            DecodeResult.Success(rotated, usedEmbeddedPreview = false)
        } catch (oom: OutOfMemoryError) {
            System.gc()
            DecodeResult.Error("記憶體不足，請降低 AI 分析模式或暫停其他工作")
        } catch (e: SecurityException) {
            DecodeResult.Error("沒有權限讀取此照片，請重新匯入")
        } catch (e: Exception) {
            DecodeResult.Error("解碼失敗：${e.localizedMessage ?: e.javaClass.simpleName}")
        }
    }

    fun generateAndSaveThumbnail(
        context: Context,
        uri: Uri,
        contentHash: String,
        orientation: Int,
        isRawOrDng: Boolean,
        maxSizePx: Int = 512
    ): Pair<String?, String?> {
        val dir = File(context.filesDir, "thumbnails").apply { mkdirs() }
        val file = File(dir, "${contentHash.take(24)}.jpg")
        if (file.exists() && file.length() > 0L) {
            return file.absolutePath to null
        }
        return when (val result = decodeSampledBitmap(context, uri, maxSizePx, orientation, isRawOrDng)) {
            is DecodeResult.Success -> {
                try {
                    FileOutputStream(file).use { out ->
                        result.bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out)
                    }
                    file.absolutePath to null
                } catch (e: Exception) {
                    null to "縮圖儲存失敗：${e.localizedMessage}"
                } finally {
                    result.bitmap.recycle()
                }
            }
            is DecodeResult.Error -> null to result.message
        }
    }

    private fun decodeByteArraySampled(bytes: ByteArray, maxDimensionPx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDimensionPx)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        return scaleDownIfNeeded(bmp, maxDimensionPx)
    }

    /**
     * Scans up to the first 12MB of a RAW/DNG stream for embedded JPEG previews
     * (SOI 0xFFD8FF .. EOI 0xFFD9) and returns the largest valid preview >= 16KB.
     */
    private fun findEmbeddedJpeg(input: InputStream): ByteArray? {
        val maxScan = 12 * 1024 * 1024
        val data = readUpTo(input, maxScan)
        if (data.size < 32) return null
        var bestPreview: ByteArray? = null
        var i = 0
        while (i < data.size - 4) {
            if (data[i] == 0xFF.toByte() && data[i + 1] == 0xD8.toByte() && data[i + 2] == 0xFF.toByte()) {
                val start = i
                var j = start + 3
                while (j < data.size - 1) {
                    if (data[j] == 0xFF.toByte() && data[j + 1] == 0xD9.toByte()) {
                        val len = j + 2 - start
                        if (len >= 16 * 1024 && (bestPreview == null || len > bestPreview.size)) {
                            val candidate = data.copyOfRange(start, j + 2)
                            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeByteArray(candidate, 0, candidate.size, opts)
                            if (opts.outWidth >= 160 && opts.outHeight >= 120) {
                                bestPreview = candidate
                            }
                        }
                        i = j + 1
                        break
                    }
                    j++
                }
            }
            i++
        }
        return bestPreview
    }

    private fun readUpTo(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(32 * 1024)
        var total = 0
        while (total < maxBytes) {
            val toRead = minOf(buf.size, maxBytes - total)
            val n = input.read(buf, 0, toRead)
            if (n <= 0) break
            out.write(buf, 0, n)
            total += n
        }
        return out.toByteArray()
    }

    private fun calculateInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var inSampleSize = 1
        val maxSide = max(width, height)
        while ((maxSide / inSampleSize) > maxDim * 2) {
            inSampleSize *= 2
        }
        return inSampleSize.coerceAtLeast(1)
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val maxSide = max(bitmap.width, bitmap.height)
        if (maxSide <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / maxSide
        val newW = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val newH = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(bitmap, newW, newH, true)
        if (scaled !== bitmap) bitmap.recycle()
        return scaled
    }

    private fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return bitmap
        }
        return runCatching {
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated !== bitmap) bitmap.recycle()
            rotated
        }.getOrDefault(bitmap)
    }

    private fun parseExifDate(raw: String): Long? {
        for (pattern in exifDatePatterns) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).parse(raw.trim())?.time
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    private fun formatDisplayDate(timestampMs: Long?, fallback: String): String {
        if (timestampMs == null) return fallback
        return SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.TAIWAN).format(timestampMs)
    }

    private fun formatShutterSpeed(raw: String?): String? {
        val sec = raw?.toDoubleOrNull() ?: return null
        if (sec <= 0.0) return null
        return if (sec >= 1.0) {
            String.format(Locale.US, "%.1fs", sec)
        } else {
            val denom = (1.0 / sec).roundToInt().coerceAtLeast(1)
            "1/${denom}s"
        }
    }

    private fun formatAperture(raw: String?): String? {
        val f = raw?.toDoubleOrNull() ?: return null
        if (f <= 0.0) return null
        return String.format(Locale.US, "f/%.1f", f)
    }

    private fun formatFocalLength(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val value = if (raw.contains("/")) {
            val parts = raw.split("/")
            val num = parts.getOrNull(0)?.toDoubleOrNull() ?: return null
            val den = parts.getOrNull(1)?.toDoubleOrNull()?.takeIf { it != 0.0 } ?: return null
            num / den
        } else {
            raw.toDoubleOrNull() ?: return null
        }
        return if (value % 1.0 == 0.0) "${value.roundToInt()}mm" else String.format(Locale.US, "%.1fmm", value)
    }
}
