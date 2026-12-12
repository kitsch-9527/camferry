package com.kitsch.gx85sync.data

import androidx.exifinterface.media.ExifInterface
import coil.ImageLoader
import coil.decode.Decoder
import coil.fetch.SourceResult
import coil.request.Options
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Inspect the JPEG header on Coil's decoding thread without consuming the stream. */
class PhotoMetadata : Decoder.Factory {
    private val dates = MutableStateFlow<Map<String, Long>>(emptyMap())
    val capturedAt = dates.asStateFlow()

    override fun create(
        result: SourceResult,
        options: Options,
        imageLoader: ImageLoader,
    ): Decoder? {
        val id = options.parameters.value<String>("missingCaptureDate") ?: return null
        if (id in dates.value) return null
        val time =
            runCatching {
                    val peek = result.source.source().peek()
                    if (
                        !peek.request(2) ||
                            peek.buffer[0] != (-1).toByte() ||
                            peek.buffer[1] != (-40).toByte()
                    )
                        return null
                    val header = ByteArray(128 * 1024)
                    var count = 0
                    while (count < header.size) {
                        val n = peek.read(header, count, header.size - count)
                        if (n <= 0) break
                        count += n
                    }
                    val exif = ExifInterface(header.inputStream(0, count))
                    exif.captureTime()
                }
                .getOrNull()
        if (time != null)
            dates.update { current ->
                (if (current.size >= 4096) current.minus(current.keys.first()) else current) +
                    (id to time)
            }
        return null
    }
}
