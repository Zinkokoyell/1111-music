package com.zerowaste.music.domain.tier3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GeminiTier3ClientRoutingTest {
    private val client = GeminiTier3Client(proxyUrl = "https://worker.example/route", proxyToken = "token")

    @Test
    fun personalKeyOverridesConfiguredProxy() {
        val target = client.selectRequestTarget(" personal-key ", "https://worker.example/route", "token")

        assertEquals(GeminiTier3Client.ENDPOINT_URL, target?.url)
        assertEquals("x-goog-api-key", target?.headerName)
        assertEquals("personal-key", target?.headerValue)
    }

    @Test
    fun blankPersonalKeyUsesProxy() {
        val target = client.selectRequestTarget("  ", "https://worker.example/route", "token")

        assertEquals("https://worker.example/route", target?.url)
        assertEquals("x-app-token", target?.headerName)
        assertEquals("token", target?.headerValue)
    }

    @Test
    fun blankKeyAndProxyHasNoRoute() {
        assertNull(client.selectRequestTarget("", "", ""))
    }
}
