package com.kitsch.gx85sync.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.drawable.BitmapDrawable
import androidx.exifinterface.media.ExifInterface
import coil.ImageLoader
import coil.decode.DecodeResult
import coil.decode.Decoder
import coil.fetch.SourceResult
import coil.request.Options
import coil.size.Size
import coil.size.pxOrElse
import coil.transform.Transformation
import com.kitsch.gx85sync.net.CameraOrientationStore
import java.net.URI
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class Rw2PreviewData(
    val jpegBytes: ByteArray,
    val exifOrientation: Int,
)

/**
 * Pure-Kotlin Panasonic .RW2 embedded JPEG preview extractor.
 * Parses TIFF-based RW2 header ("II", 0x0055) -> IFD0 -> Tag 0x002E (JpgFromRaw) & Tag 0x0112 (Orientation).
 */
object Rw2PreviewExtractor {
    private const val MAX_HEADER_SCAN_BYTES = 1024 * 1024 // 1MB header cap
    private const val MAX_PREVIEW_BYTES = 8 * 1024 * 1024 // 8MB safety cap
    private const val TAG_JPG_FROM_RAW = 0x002E
    private const val TAG_ORIENTATION = 0x0112

    fun isRw2Header(bytes: ByteArray): Boolean {
        return bytes.size >= 4 &&
            bytes[0] == 0x49.toByte() &&
            bytes[1] == 0x49.toByte() &&
            bytes[2] == 0x55.toByte() &&
            bytes[3] == 0x00.toByte()
    }

    fun extractEmbeddedJpeg(input: InputStream): ByteArray? = extractPreview(input)?.jpegBytes

    fun extractPreview(input: InputStream): Rw2PreviewData? {
        val buffered = BufferedInputStream(input, 64 * 1024)
        val header = ByteArray(8)
        if (!readFully(buffered, header, 0, 8)) return null
        if (!isRw2Header(header)) return null

        val ifdOffset = ByteBuffer.wrap(header, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong()
        if (ifdOffset < 8L || ifdOffset > MAX_HEADER_SCAN_BYTES) return null

        var position = 8L
        if (!skipExact(buffered, ifdOffset - position)) return null
        position = ifdOffset

        val countBytes = ByteArray(2)
        if (!readFully(buffered, countBytes, 0, 2)) return null
        position += 2
        val entryCount = ByteBuffer.wrap(countBytes).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
        if (entryCount <= 0 || entryCount > 512) return null

        val entriesBytes = ByteArray(entryCount * 12)
        if (!readFully(buffered, entriesBytes, 0, entriesBytes.size)) return null
        position += entriesBytes.size

        val bb = ByteBuffer.wrap(entriesBytes).order(ByteOrder.LITTLE_ENDIAN)
        var jpgOffset = -1L
        var jpgLength = -1
        var orientation = ExifInterface.ORIENTATION_UNDEFINED
        for (i in 0 until entryCount) {
            val tag = bb.short.toInt() and 0xFFFF
            val type = bb.short.toInt() and 0xFFFF
            val count = bb.int
            val valueOffset = bb.int
            when (tag) {
                TAG_JPG_FROM_RAW -> {
                    if (count > 0 && count <= MAX_PREVIEW_BYTES && valueOffset >= position) {
                        jpgOffset = valueOffset.toLong()
                        jpgLength = count
                    }
                }
                TAG_ORIENTATION -> {
                    // SHORT (type=3) stored in the lower 16 bits of valueOffset (little-endian)
                    if (type == 3 && count == 1) {
                        orientation = valueOffset and 0xFFFF
                    }
                }
            }
        }
        if (jpgOffset < position || jpgLength <= 0) return null

        if (!skipExact(buffered, jpgOffset - position)) return null
        val jpeg = ByteArray(jpgLength)
        if (!readFully(buffered, jpeg, 0, jpgLength)) return null

        // Verify JPEG SOI
        if (jpeg.size < 4 || jpeg[0] != 0xFF.toByte() || jpeg[1] != 0xD8.toByte()) return null
        return Rw2PreviewData(jpegBytes = jpeg, exifOrientation = orientation)
    }

    private fun readFully(input: InputStream, buffer: ByteArray, offset: Int, length: Int): Boolean {
        var read = 0
        while (read < length) {
            val n = input.read(buffer, offset + read, length - read)
            if (n <= 0) return false
            read += n
        }
        return true
    }

    private fun skipExact(input: InputStream, bytesToSkip: Long): Boolean {
        var remaining = bytesToSkip
        val scratch = ByteArray(8192)
        while (remaining > 0) {
            val toRead = minOf(remaining, scratch.size.toLong()).toInt()
            val n = input.read(scratch, 0, toRead)
            if (n <= 0) return false
            remaining -= n
        }
        return true
    }
}

/**
 * Coil Decoder that intercepts Panasonic .RW2 streams, decodes their embedded JPEG preview,
 * and auto-rotates the Bitmap using EXIF Orientation (IFD0 Tag 0x0112 or embedded JPEG EXIF).
 */
class Rw2CoilDecoder(
    private val source: SourceResult,
    private val options: Options,
) : Decoder {
    override suspend fun decode(): DecodeResult? {
        val preview = source.source.source().inputStream().use { stream ->
            Rw2PreviewExtractor.extractPreview(stream)
        } ?: return null
        val jpegBytes = preview.jpegBytes

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val targetW = options.size.width.pxOrElse { bounds.outWidth }
        val targetH = options.size.height.pxOrElse { bounds.outHeight }
        var sampleSize = 1
        while (bounds.outWidth / (sampleSize * 2) >= targetW && bounds.outHeight / (sampleSize * 2) >= targetH) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = options.config
        }
        val rawBitmap = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, decodeOpts) ?: return null

        val orientation = if (preview.exifOrientation != ExifInterface.ORIENTATION_UNDEFINED &&
            preview.exifOrientation != ExifInterface.ORIENTATION_NORMAL
        ) {
            preview.exifOrientation
        } else {
            runCatching {
                ExifInterface(ByteArrayInputStream(jpegBytes))
                    .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        }

        val rotated = applyExifOrientation(rawBitmap, orientation)
        return DecodeResult(
            drawable = BitmapDrawable(options.context.resources, rotated),
            isSampled = sampleSize > 1,
        )
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap =
        rotateBitmapByExifOrientation(bitmap, orientation)

    class Factory : Decoder.Factory {
        override fun create(result: SourceResult, options: Options, imageLoader: ImageLoader): Decoder? {
            val peek = result.source.source().peek()
            val header = ByteArray(4)
            var read = 0
            while (read < 4) {
                val n = peek.read(header, read, 4 - read)
                if (n <= 0) break
                read += n
            }
            return if (read == 4 && Rw2PreviewExtractor.isRw2Header(header)) {
                Rw2CoilDecoder(result, options)
            } else {
                null
            }
        }
    }
}

fun rotateBitmapByExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.postRotate(90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.postRotate(270f)
            matrix.postScale(-1f, 1f)
        }
        else -> return bitmap
    }
    val transformed = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    if (transformed != bitmap) {
        bitmap.recycle()
    }
    return transformed
}

/**
 * Applies Panasonic camera's HTTP X-ROTATE_INFO header orientation to CAM_TN / CAM_LRGTN images.
 */
class CameraRotateTransformation(
    private val imageUrl: String,
) : Transformation {
    private val encodedPath: String = runCatching { URI(imageUrl).rawPath ?: imageUrl }.getOrDefault(imageUrl)

    override val cacheKey: String = "cam_rot_$encodedPath"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val orientation = CameraOrientationStore.get(encodedPath)
        return rotateBitmapByExifOrientation(input, orientation)
    }
}
