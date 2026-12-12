package com.kitsch.gx85sync.data

import android.graphics.Bitmap
import com.kitsch.gx85sync.protocol.DownloadFileType
import camferry.EmbeddedPreview
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.core.graphics.drawable.toDrawable
import androidx.exifinterface.media.ExifInterface
import coil.ImageLoader
import coil.decode.DecodeResult
import coil.decode.Decoder
import coil.fetch.SourceResult
import coil.request.Options
import coil.size.Size
import coil.size.pxOrElse
import coil.transform.Transformation
import java.net.URI
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class RawPreviewData(
    val jpegBytes: ByteArray,
    val exifOrientation: Int,
)

/** Uses the same bounded TIFF directory parser as remote range previews. */
object RawPreviewExtractor {
    fun supported(header: ByteArray) = DownloadFileType.entries.any { it.isRaw && it.matches(header) }

    fun extractEmbeddedJpeg(input: InputStream): ByteArray? = extractPreview(input)?.jpegBytes

    fun extractPreview(input: InputStream): RawPreviewData? {
        val buffered = BufferedInputStream(input, 64 * 1024)
        val header = ByteArray(8)
        if (!readFully(buffered, header, 0, 8) || !supported(header)) return null
        val start = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).getInt(4)
        if (start !in 8..1024 * 1024 || !skipExact(buffered, start - 8L)) return null
        val count = ByteArray(2)
        if (!readFully(buffered, count, 0, 2)) return null
        val entries = ByteBuffer.wrap(count).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 65535
        if (entries !in 1..512) return null
        val directory = ByteArray(start + 2 + entries * 12 + 4)
        header.copyInto(directory)
        count.copyInto(directory, start)
        if (!readFully(buffered, directory, start + 2, entries * 12 + 4)) return null
        val preview = EmbeddedPreview.first(directory) ?: return null
        if (!skipExact(buffered, preview.offset.toLong() - directory.size)) return null
        val jpeg = ByteArray(preview.length)
        if (!readFully(buffered, jpeg, 0, jpeg.size) || jpeg[0] != (-1).toByte() || jpeg[1] != (-40).toByte()) return null
        return RawPreviewData(jpeg, preview.orientation)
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
 * Coil Decoder that intercepts registered RAW streams, decodes their embedded JPEG preview,
 * and auto-rotates the Bitmap using EXIF Orientation (IFD0 Tag 0x0112 or embedded JPEG EXIF).
 */
class RawCoilDecoder(
    private val source: SourceResult,
    private val options: Options,
) : Decoder {
    override suspend fun decode(): DecodeResult? {
        val preview = source.source.source().inputStream().use { stream ->
            RawPreviewExtractor.extractPreview(stream)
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
            drawable = rotated.toDrawable(options.context.resources),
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
            return if (read == 4 && RawPreviewExtractor.supported(header)) {
                RawCoilDecoder(result, options)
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
