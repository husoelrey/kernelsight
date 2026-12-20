package dev.husoelrey.kernelsight.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GuardProfileStoreTest {

    @Test
    fun profilesJsonRoundTripPreservesRulesLimitsAndDns() {
        val input = listOf(
            GuardProfile(
                id = "default",
                name = "Default",
                deviceLimits = DeviceDownloadLimits(wifiMbps = 25, mobileMbps = 8),
                rules = listOf(
                    AppGuardRule(
                        uid = 10123,
                        packageName = "com.example.video",
                        label = "Video \"HD\"",
                        blockBackground = true,
                        blockAlways = false,
                        limitForeground = true,
                        fgLimitKbps = 1024,
                        limitScope = SpeedLimitScope.MOBILE_ONLY
                    )
                ),
                privateDnsId = "adguard"
            ),
            GuardProfile(
                id = "gaming",
                name = "Gaming",
                deviceLimits = DeviceDownloadLimits(0, 0),
                rules = emptyList(),
                privateDnsId = null
            )
        )

        val json = GuardProfileStore.profilesToJson(input)
        val parsed = GuardProfileStore.profilesFromJson(json)

        assertEquals(2, parsed.size)
        assertEquals("default", parsed[0].id)
        assertEquals("Default", parsed[0].name)
        assertEquals(DeviceDownloadLimits(25, 8), parsed[0].deviceLimits)
        assertEquals("adguard", parsed[0].privateDnsId)
        assertEquals(1, parsed[0].rules.size)
        assertEquals("Video \"HD\"", parsed[0].rules[0].label)
        assertEquals(SpeedLimitScope.MOBILE_ONLY, parsed[0].rules[0].limitScope)
        assertEquals(1024, parsed[0].rules[0].fgLimitKbps)

        assertEquals("gaming", parsed[1].id)
        assertNull(parsed[1].privateDnsId)
        assertEquals(0, parsed[1].rules.size)
    }

    @Test
    fun migrateLegacyStateMovesRulesAndLimitsToDefaultAndAddsStarters() {
        val legacyJson = """
            [
              {
                "uid": 10200,
                "pkg": "com.instagram.android",
                "label": "Instagram",
                "block_bg": true,
                "block_always": false,
                "limit_fg": true,
                "fg_kbps": 512,
                "limit_scope": "MOBILE"
              }
            ]
        """.trimIndent()

        val migrated = GuardProfileStore.migrateLegacyState(
            legacyRulesJson = legacyJson,
            legacyWifiMbps = 40,
            legacyMobileMbps = 10
        )

        assertEquals(3, migrated.size)

        val def = migrated[0]
        assertEquals(GuardProfileStore.DEFAULT_PROFILE_ID, def.id)
        assertEquals("Default", def.name)
        assertEquals(DeviceDownloadLimits(40, 10), def.deviceLimits)
        assertEquals(1, def.rules.size)
        assertEquals("com.instagram.android", def.rules[0].packageName)
        assertEquals(512, def.rules[0].fgLimitKbps)
        assertNull(def.privateDnsId)

        val saver = migrated[1]
        assertEquals(GuardProfileStore.MOBILE_SAVER_PROFILE_ID, saver.id)
        assertEquals("Mobile Saver", saver.name)
        assertEquals(DeviceDownloadLimits(0, 5), saver.deviceLimits)
        assertEquals(0, saver.rules.size)

        val gaming = migrated[2]
        assertEquals(GuardProfileStore.GAMING_PROFILE_ID, gaming.id)
        assertEquals("Gaming", gaming.name)
        assertEquals(DeviceDownloadLimits(0, 0), gaming.deviceLimits)
        assertEquals(0, gaming.rules.size)
    }

    @Test
    fun nextProfileIdCyclesAndWrapsAround() {
        val profiles = GuardProfileStore.starterProfiles(emptyList(), DeviceDownloadLimits())
        assertEquals("mobile_saver", GuardProfileStore.nextProfileId(profiles, "default"))
        assertEquals("gaming", GuardProfileStore.nextProfileId(profiles, "mobile_saver"))
        assertEquals("default", GuardProfileStore.nextProfileId(profiles, "gaming"))
        assertEquals("default", GuardProfileStore.nextProfileId(profiles, "nonexistent"))
    }
}
