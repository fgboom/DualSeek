package com.dualseek.app

import com.dualseek.app.network.ServerEvent
import com.dualseek.app.network.readServerEvents
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerSentEventsTest {
    @Test
    fun combinesDataLinesAndHandlesKeepalivesAndUnnamedErrors() {
        val body = "\uFEFF: start\r\nevent: content_block_delta\r\ndata: first\r\ndata: second\r\n\r\n" +
            ": ping\n\ndata: {\"error\":{}}\n\nevent: ignored\n\nevent: incomplete\ndata: trailing"
        val events = readServerEvents(body.reader().buffered()).toList()
        assertEquals(listOf(ServerEvent("content_block_delta", "first\nsecond"), ServerEvent("", "{\"error\":{}}")), events)
    }
}
