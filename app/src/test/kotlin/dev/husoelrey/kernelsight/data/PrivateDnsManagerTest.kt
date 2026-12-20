package dev.husoelrey.kernelsight.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateDnsManagerTest {

    @Test
    fun hostnameValidationAllowsValidDomainsAndBlocksInjection() {
        assertTrue(PrivateDnsManager.isValidHostname("dns.adguard-dns.com"))
        assertTrue(PrivateDnsManager.isValidHostname("one.one.one.one"))
        assertTrue(PrivateDnsManager.isValidHostname("dns.quad9.net"))
        assertTrue(PrivateDnsManager.isValidHostname("abc123.nextdns.io"))

        assertFalse(PrivateDnsManager.isValidHostname(""))
        assertFalse(PrivateDnsManager.isValidHostname("localhost"))
        assertFalse(PrivateDnsManager.isValidHostname("-bad.example.com"))
        assertFalse(PrivateDnsManager.isValidHostname("bad-.example.com"))
        assertFalse(PrivateDnsManager.isValidHostname("dns.google; rm -rf /"))
        assertFalse(PrivateDnsManager.isValidHostname("dns.google' && id"))
        assertFalse(PrivateDnsManager.isValidHostname("$(whoami).example.com"))
        assertFalse(PrivateDnsManager.isValidHostname("`id`.example.com"))
        assertFalse(PrivateDnsManager.isValidHostname("dns.google\nid"))
    }

    @Test
    fun buildApplyCommandGeneratesSafeSettingsCommands() {
        assertEquals(
            "settings put global private_dns_mode off",
            PrivateDnsManager.buildApplyCommand(PrivateDnsManager.builtInEntries[0])
        )
        assertEquals(
            "settings put global private_dns_mode opportunistic",
            PrivateDnsManager.buildApplyCommand(PrivateDnsManager.builtInEntries[1])
        )
        assertEquals(
            "settings put global private_dns_specifier 'dns.adguard-dns.com' && settings put global private_dns_mode hostname",
            PrivateDnsManager.buildApplyCommand(PrivateDnsManager.builtInEntries[2])
        )
        val malicious = PrivateDnsEntry("bad", "Bad", PrivateDnsMode.HOSTNAME, "a.b;reboot")
        assertNull(PrivateDnsManager.buildApplyCommand(malicious))
    }

    @Test
    fun nextEntryCyclesThroughBuiltInsAndWrapsAround() {
        val entries = PrivateDnsManager.builtInEntries
        val off = PrivateDnsSystemStatus(PrivateDnsMode.OFF, "")
        val auto = PrivateDnsSystemStatus(PrivateDnsMode.AUTO, "")
        val quad9 = PrivateDnsSystemStatus(PrivateDnsMode.HOSTNAME, "dns.quad9.net")
        val unknownHost = PrivateDnsSystemStatus(PrivateDnsMode.HOSTNAME, "unlisted.example.com")

        assertEquals("auto", PrivateDnsManager.nextEntry(entries, off).id)
        assertEquals("adguard", PrivateDnsManager.nextEntry(entries, auto).id)
        assertEquals("off", PrivateDnsManager.nextEntry(entries, quad9).id)
        assertEquals("off", PrivateDnsManager.nextEntry(entries, unknownHost).id)
    }

    @Test
    fun customEntriesJsonRoundTripFiltersInvalidHostnames() {
        val custom = listOf(
            PrivateDnsEntry("c1", "NextDNS", PrivateDnsMode.HOSTNAME, "dns.nextdns.io", isBuiltIn = false)
        )
        val json = PrivateDnsManager.customEntriesToJson(custom)
        val parsed = PrivateDnsManager.customEntriesFromJson(json)
        assertEquals(1, parsed.size)
        assertEquals("c1", parsed[0].id)
        assertEquals("NextDNS", parsed[0].label)
        assertEquals("dns.nextdns.io", parsed[0].hostname)

        val poisoned = """[{"id":"bad","label":"Bad","hostname":"evil.com;id"}]"""
        assertEquals(0, PrivateDnsManager.customEntriesFromJson(poisoned).size)
    }
}
