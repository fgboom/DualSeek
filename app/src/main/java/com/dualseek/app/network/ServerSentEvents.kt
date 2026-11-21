package com.dualseek.app.network

import java.io.BufferedReader

internal data class ServerEvent(val name: String, val data: String)

internal fun readServerEvents(reader: BufferedReader): Sequence<ServerEvent> = sequence {
    var event = ""
    val data = mutableListOf<String>()
    var firstLine = true
    while (true) {
        val raw = reader.readLine() ?: break
        val line = if (firstLine) raw.removePrefix("\uFEFF") else raw
        firstLine = false
        when {
            line.isEmpty() -> {
                if (data.isNotEmpty()) yield(ServerEvent(event, data.joinToString("\n")))
                event = ""
                data.clear()
            }
            line.startsWith(":") -> Unit
            else -> {
                val name = line.substringBefore(':')
                val value = line.substringAfter(':', "").removePrefix(" ")
                when (name) {
                    "event" -> event = value
                    "data" -> data.add(value)
                }
            }
        }
    }
}
