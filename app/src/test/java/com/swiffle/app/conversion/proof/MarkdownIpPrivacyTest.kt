package com.swiffle.app.conversion.proof

import com.swiffle.app.conversion.MarkdownIpPrivacy
import org.junit.Assert.assertEquals
import org.junit.Test

class MarkdownIpPrivacyTest {
    @Test fun addressesAreHiddenInBodyUrlsAndIpv6Footers() {
        for (ip in listOf("192.0.2.24","2001:db8::1","fe80::1%wlan0","::ffff:192.0.2.4","::1","2001:db8:1:2:3:4:5:6")) {
            assertEquals("FINAL .",MarkdownIpPrivacy.redact("FINAL " + ip + "."))
        }
        assertEquals("",MarkdownIpPrivacy.redact("http://192.0.2.1:8080/path"))
        assertEquals("Total 1,50,000.00 · 2025-10-31",MarkdownIpPrivacy.redact("Total 1,50,000.00 · 2025-10-31"))
    }
    @Test fun explicitLabelAndOldPlaceholderDisappear() {
        for (address in listOf("192.0.2.9", "[IP removed]")) {
            assertEquals("FINAL", MarkdownIpPrivacy.redact("FINAL  IP Address: " + address).trim())
            assertEquals("", MarkdownIpPrivacy.redact("IPv6 address: 2001:db8::1"))
        }
    }
    @Test fun fragmentedGlyphsAreHidden() {
        assertEquals(" FINAL",MarkdownIpPrivacy.redactPieces(listOf("IP 192.","0",".2.1 FINAL")).joinToString(""))
    }
}
