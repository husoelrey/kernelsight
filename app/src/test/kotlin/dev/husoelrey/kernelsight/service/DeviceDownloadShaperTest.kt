package dev.husoelrey.kernelsight.service

import dev.husoelrey.kernelsight.data.DeviceDownloadLimits
import dev.husoelrey.kernelsight.data.SpeedLimitScope
import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceDownloadShaperTest {
    @Test
    fun keepsIndependentDeviceCapsWithoutAForegroundRule() {
        val rates = DeviceDownloadShaper.effectiveRates(DeviceDownloadLimits(20, 5), 0, SpeedLimitScope.BOTH)

        assertEquals(20_000 to 5_000, rates)
    }

    @Test
    fun foregroundRuleOnlyLowersTheCapOnItsOwnNetwork() {
        val limits = DeviceDownloadLimits(20, 5)

        assertEquals(20_000 to 2_000, DeviceDownloadShaper.effectiveRates(limits, 2_000, SpeedLimitScope.MOBILE_ONLY))
        assertEquals(8_000 to 5_000, DeviceDownloadShaper.effectiveRates(limits, 8_000, SpeedLimitScope.BOTH))
    }

    @Test
    fun disabledDeviceCapAllowsTheExistingForegroundRule() {
        val limits = DeviceDownloadLimits(wifiMbps = 20)

        assertEquals(20_000 to 0, DeviceDownloadShaper.effectiveRates(limits, 0, SpeedLimitScope.BOTH))
        assertEquals(20_000 to 2_000, DeviceDownloadShaper.effectiveRates(limits, 2_000, SpeedLimitScope.MOBILE_ONLY))
    }
}
