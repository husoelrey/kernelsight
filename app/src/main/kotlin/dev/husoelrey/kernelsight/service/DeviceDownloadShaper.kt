package dev.husoelrey.kernelsight.service

import dev.husoelrey.kernelsight.data.DeviceDownloadLimits
import dev.husoelrey.kernelsight.data.SpeedLimitScope

internal object DeviceDownloadShaper {
    private const val WIFI_QUEUE = "ksifbwifi"
    private const val MOBILE_QUEUE = "ksifbmobile"
    private const val FILTER_PRIORITY = 51
    private val interfaceName = Regex("[a-zA-Z0-9_][a-zA-Z0-9_.-]{0,14}")

    fun effectiveRates(limits: DeviceDownloadLimits, foregroundKbit: Int, scope: SpeedLimitScope): Pair<Int, Int> =
        combine(limits.wifiMbps * 1000, if (scope == SpeedLimitScope.MOBILE_ONLY) 0 else foregroundKbit) to
            combine(limits.mobileMbps * 1000, if (scope == SpeedLimitScope.WIFI_ONLY) 0 else foregroundKbit)

    private fun combine(deviceRate: Int, foregroundRate: Int): Int = when {
        deviceRate == 0 -> foregroundRate
        foregroundRate == 0 -> deviceRate
        else -> minOf(deviceRate, foregroundRate)
    }

    private val filterHelpers = """
        ks_target() {
          tc filter show dev "${'$'}1" ingress pref $FILTER_PRIORITY 2>/dev/null | grep -Fq "device ${'$'}2)"
        }
        ks_clear_stale() {
          queue=${'$'}1
          wanted=${'$'}2
          for dev in ${'$'}(ip -o link show | awk -F': ' '{print ${'$'}2}' | cut -d'@' -f1); do
            case " ${'$'}wanted " in *" ${'$'}dev "*) continue ;; esac
            if ks_target "${'$'}dev" "${'$'}queue"; then
              tc filter del dev "${'$'}dev" ingress pref $FILTER_PRIORITY || return 1
            fi
          done
        }
    """.trimIndent()

    val clearScript = """
        $filterHelpers
        for ks_queue in $WIFI_QUEUE $MOBILE_QUEUE; do
          if ip link show dev "${'$'}ks_queue" >/dev/null 2>&1; then
            ks_clear_stale "${'$'}ks_queue" '' && ip link del dev "${'$'}ks_queue"
          fi
        done
    """.trimIndent()

    fun applyScript(
        rates: Pair<Int, Int>,
        previousRates: Pair<Int, Int>,
        wifi: Set<String>,
        mobile: Set<String>
    ): String = """
        $filterHelpers
        ks_apply() {
          queue=${'$'}1
          rate=${'$'}2
          previous=${'$'}3
          wanted=${'$'}4
          if [ "${'$'}rate" -eq 0 ]; then wanted=''; fi
          ks_clear_stale "${'$'}queue" "${'$'}wanted" || return 1
          if [ -z "${'$'}wanted" ]; then
            if ip link show dev "${'$'}queue" >/dev/null 2>&1; then
              ip link del dev "${'$'}queue" || return 1
            fi
            return 0
          fi

          if ! ip link show dev "${'$'}queue" >/dev/null 2>&1; then
            ip link add dev "${'$'}queue" type ifb || return 1
          fi
          ip link set dev "${'$'}queue" up || return 1
          if [ "${'$'}rate" -ne "${'$'}previous" ] || ! tc qdisc show dev "${'$'}queue" | grep -q '^qdisc tbf 51: root'; then
            burst=${'$'}((rate / 32))
            if [ "${'$'}burst" -lt 64 ]; then burst=64; fi
            if [ "${'$'}burst" -gt 192 ]; then burst=192; fi
            tc qdisc replace dev "${'$'}queue" root handle 51: tbf rate "${'$'}{rate}kbit" burst "${'$'}{burst}kb" latency 100ms || return 1
          fi

          for dev in ${'$'}wanted; do
            if ! ip link show dev "${'$'}dev" >/dev/null 2>&1 || ks_target "${'$'}dev" "${'$'}queue"; then continue; fi
            tc qdisc add dev "${'$'}dev" clsact 2>/dev/null || true
            tc filter add dev "${'$'}dev" ingress pref $FILTER_PRIORITY protocol all u32 match u32 0 0 action mirred egress redirect dev "${'$'}queue" || return 1
          done
        }
        ks_result=0
        ks_apply $WIFI_QUEUE ${rates.first} ${previousRates.first} '${wifi.filter(interfaceName::matches).joinToString(" ")}' || {
          ks_clear_stale $WIFI_QUEUE '' && ip link del dev $WIFI_QUEUE 2>/dev/null
          ks_result=1
        }
        ks_apply $MOBILE_QUEUE ${rates.second} ${previousRates.second} '${mobile.filter(interfaceName::matches).joinToString(" ")}' || {
          ks_clear_stale $MOBILE_QUEUE '' && ip link del dev $MOBILE_QUEUE 2>/dev/null
          ks_result=1
        }
        exit "${'$'}ks_result"
    """.trimIndent()
}
