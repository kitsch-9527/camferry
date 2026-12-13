// Protocol adapted from LumaLink (Apache-2.0, Copyright 2026 LumaLink contributors).
// CamFerry changes: camera-scoped approval, legacy negotiation and independent byte encoding.
package com.kitsch.gx85sync.protocol

import java.util.Locale

private val syncModel = Regex("""(?:^|[^A-Z0-9])(?:DC-)?(?:G100D|G110D|S1R?M2|S1R|S1H|S1|S5M2X?|S52|S5|GH5M2|GH6|GH7|G9M2|S9)(?:$|[^A-Z0-9])""")

val CameraInfo.prefersSync: Boolean
    get() = listOfNotNull(modelNumber, modelName, friendlyName).any { syncModel.containsMatchIn(it.uppercase(Locale.ROOT)) }

// The camera expects four-character groups in reverse byte order, padded with FF.
internal fun encodeApproval(text: String, nonce: Int): String {
    val mask = if (nonce == 0) -1875740628 else nonce
    val digits = "0123456789abcdef"
    return buildString {
        for (base in text.indices step 4) {
            for (offset in 0..3) {
                val value = text.getOrNull(base + 3 - offset)?.code ?: 255
                val byte = value xor (mask ushr (offset * 8))
                append(digits[(byte ushr 4) and 15])
                append(digits[byte and 15])
            }
        }
    }
}
