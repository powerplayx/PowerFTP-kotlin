package com.powerftp.kotlin.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiverLinkTest {
    @Test
    fun roundTripsReceiverInviteAndBuildsSiteProfile() {
        val invite = ReceiverInvite(
            host = "192.168.1.104",
            port = 2121,
            useTls = true,
            username = "receiver+user",
            password = "p@ss word&=?/%+#你好",
            remotePath = "/inbox/",
            passiveMode = false,
            trustInvalidCertificate = true
        )
        val encoded = ReceiverLink.encode(invite)
        assertTrue(encoded.startsWith("powerftp://receiver?"))
        assertEquals(invite, ReceiverLink.parse(encoded))

        val profile = invite.toSiteProfile("Receiver #2026-12-17 01:02:03")
        assertEquals("Receiver #2026-12-17 01:02:03", profile.name)
        assertEquals("192.168.1.104", profile.host)
        assertEquals(2121, profile.port)
        assertEquals("ftps", profile.protocol)
        assertEquals("receiver+user", profile.username)
        assertEquals(invite.password, profile.password)
        assertEquals("/inbox/", profile.remotePath)
        assertEquals(false, profile.passiveMode)
        assertTrue(profile.trustInvalidCertificate)
    }

    @Test
    fun parseRejectsOtherOrIncompleteQrCodes() {
        val invalid = listOf(
            "",
            "https://example.com/receiver",
            "powerftp://receiver?",
            "powerftp://receiver?v=2&host=192.168.1.2&port=2121&tls=0&user=u&pass=p",
            "powerftp://receiver?v=1&host=&port=2121&tls=0&user=u&pass=p",
            "powerftp://receiver?v=1&host=192.168.1.2&port=0&tls=0&user=u&pass=p",
            "powerftp://receiver?v=1&host=192.168.1.2&port=70000&tls=0&user=u&pass=p",
            "powerftp://receiver?v=1&host=192.168.1.2&port=2121&tls=2&user=u&pass=p",
            "powerftp://receiver?v=1&host=192.168.1.2&port=2121&tls=0&user=&pass=p",
            "powerftp://receiver?v=1&host=192.168.1.2&port=2121&tls=0&user=u&pass=",
            "powerftp://receiver?v=1&host=192.168.1.2&port=2121&tls=0&user=u&pass=p&passive=2",
            "powerftp://receiver?v=1&host=192.168.1.2&port=2121&tls=0&user=u&pass=p&trust=2",
            "powerftp://receiver?v=1&host=192.168.1.2&port=2121&tls=0&user=u&pass"
        )
        invalid.forEach { assertNull(it, ReceiverLink.parse(it)) }
    }

    @Test
    fun receiverSiteNameUsesReadableDateTime() {
        assertTrue(
            Regex("Receiver #\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}")
                .matches(receiverSiteName(0L))
        )
    }
}
