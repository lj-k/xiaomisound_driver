package com.radio.xiaomiapp.discovery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * DLNA SOAP 工具单元测试
 * 版本：0.1.0
 */
class DlnaClientTest {

    @Test
    fun escapeXml_handlesSpecialChars() {
        assertEquals("a&amp;b&lt;c&gt;d&quot;e&apos;f", DlnaClient.escapeXml("a&b<c>d\"e'f"))
    }

    @Test
    fun extractTag_readsValue() {
        val xml = "<Envelope><CurrentTransportState>PLAYING</CurrentTransportState></Envelope>"
        assertEquals("PLAYING", DlnaClient.extractTag(xml, "CurrentTransportState"))
        assertEquals(null, DlnaClient.extractTag(xml, "Missing"))
    }

    @Test
    fun formatTime_pads() {
        assertEquals("01:02:03", DlnaClient.formatTime(3723))
    }

    @Test
    fun buildMetadata_containsClassAndEscapedUrl() {
        val metadata = DlnaClient.buildMetadata("http://192.168.1.2:8000/live?a=1&b=2")
        assertTrue(metadata.contains("object.item.audioItem.audioBroadcast"))
        assertTrue(metadata.contains("a=1&amp;b=2"))
    }
}
