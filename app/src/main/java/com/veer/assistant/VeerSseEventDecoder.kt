package com.veer.assistant

import java.io.BufferedReader
import java.io.Reader

/**
 * Small, bounded Server-Sent Events decoder shared by streaming model transports.
 *
 * It emits complete SSE data payloads as soon as an event boundary arrives. It does not
 * interpret provider JSON or tool calls; those remain the responsibility of each adapter.
 */
internal object VeerSseEventDecoder {
    const val MAX_EVENT_CHARS = 128 * 1024

    data class Event(
        val data: String,
        val event: String? = null,
        val id: String? = null
    )

    fun read(reader: Reader, onEvent: (Event) -> Unit) {
        val input = if (reader is BufferedReader) reader else reader.buffered()
        val data = StringBuilder()
        var eventName: String? = null
        var eventId: String? = null

        fun dispatch() {
            if (data.isNotEmpty()) {
                // SSE joins multiple data fields with a newline and removes the final newline.
                data.setLength(data.length - 1)
                onEvent(Event(data.toString(), eventName, eventId))
            }
            data.setLength(0)
            eventName = null
            eventId = null
        }

        while (true) {
            val line = input.readLine() ?: break
            if (line.isEmpty()) {
                dispatch()
                continue
            }
            if (line.startsWith(":")) continue // heartbeat/comment

            val separator = line.indexOf(':')
            val field = if (separator < 0) line else line.substring(0, separator)
            var value = if (separator < 0) "" else line.substring(separator + 1)
            if (value.startsWith(" ")) value = value.substring(1)

            when (field) {
                "data" -> {
                    if (data.length + value.length + 1 > MAX_EVENT_CHARS) {
                        throw IllegalArgumentException("SSE event exceeded VEER's size limit.")
                    }
                    data.append(value).append('\n')
                }
                "event" -> eventName = value.take(128)
                "id" -> if ('\u0000' !in value) eventId = value.take(256)
                // retry and unknown extension fields are intentionally ignored.
            }
        }
        // A final event is valid even when the server closes without a trailing blank line.
        dispatch()
    }
}
