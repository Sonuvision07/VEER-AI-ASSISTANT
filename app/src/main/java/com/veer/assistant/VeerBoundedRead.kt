package com.veer.assistant

import java.io.ByteArrayOutputStream
import java.io.InputStream

/** Reads a user-selected file without ever buffering more than the allowed size. */
internal fun readAtMost(input: InputStream, limit: Int): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        require(output.size() + count <= limit) { "File is too large" }
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}
