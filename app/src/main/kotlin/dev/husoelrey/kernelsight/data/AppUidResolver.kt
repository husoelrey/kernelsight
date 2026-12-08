package dev.husoelrey.kernelsight.data

import android.content.Context
import android.content.pm.PackageManager
import java.util.concurrent.ConcurrentHashMap

data class ResolvedUid(
    val label: String,
    val packageName: String
)

/**
 * Resolves Linux/Android UIDs into human-readable App Name + Package Name.
 */
class AppUidResolver(context: Context) {
    private val pm: PackageManager = context.packageManager
    private val cache = ConcurrentHashMap<Int, ResolvedUid>()

    fun resolve(uid: Int): ResolvedUid {
        cache[uid]?.let { return it }

        val resolved = when (uid) {
            0 -> ResolvedUid("root / kernel", "uid=0")
            1000 -> ResolvedUid("Android System", "android.uid.system")
            1001 -> ResolvedUid("Radio / Phone", "android.uid.phone")
            1002 -> ResolvedUid("Bluetooth", "android.uid.bluetooth")
            1010 -> ResolvedUid("Wi-Fi", "android.uid.wifi")
            1013 -> ResolvedUid("MediaServer", "android.uid.media")
            1027 -> ResolvedUid("NFC", "android.uid.nfc")
            1051 -> ResolvedUid("Netd", "android.uid.netd")
            1068 -> ResolvedUid("Statsd", "android.uid.statsd")
            2000 -> ResolvedUid("ADB Shell", "com.android.shell")
            9999 -> ResolvedUid("nobody", "uid=9999")
            else -> lookupViaPackageManager(uid)
        }

        cache[uid] = resolved
        return resolved
    }

    private fun lookupViaPackageManager(uid: Int): ResolvedUid {
        val appUid = uid % 100000
        return try {
            val pkgs = pm.getPackagesForUid(uid) ?: pm.getPackagesForUid(appUid)
            if (!pkgs.isNullOrEmpty()) {
                val pkg = pkgs[0]
                val label = try {
                    val info = pm.getApplicationInfo(pkg, 0)
                    pm.getApplicationLabel(info).toString()
                } catch (_: Exception) {
                    pkg.substringAfterLast('.')
                }
                ResolvedUid(label, if (pkgs.size > 1) "$pkg (+${pkgs.size - 1})" else pkg)
            } else {
                val name = pm.getNameForUid(uid) ?: "uid=$uid"
                ResolvedUid(name, "uid=$uid")
            }
        } catch (_: Exception) {
            ResolvedUid("UID $uid", "uid=$uid")
        }
    }
}
