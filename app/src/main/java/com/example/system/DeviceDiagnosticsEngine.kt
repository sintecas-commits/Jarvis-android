package com.example.system

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket

data class DeviceTelemetry(
    val deviceModel: String = "${Build.MANUFACTURER} ${Build.MODEL}",
    val androidVersion: String = "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
    val batteryPercent: Int = 0,
    val batteryCharging: Boolean = false,
    val batteryTempC: Float = 0f,
    val ramUsedMb: Long = 0L,
    val ramTotalMb: Long = 0L,
    val storageFreeGb: Float = 0f,
    val storageTotalGb: Float = 0f,
    val networkTransport: String = "Offline",
    val localIp: String = "Unavailable",
    val gatewayIp: String = "Unavailable",
    val dnsServers: List<String> = emptyList(),
    val linkDownstreamMbps: Int = 0,
    val mediaPlaying: Boolean = false
) {
    fun summaryLine(): String =
        "Battery $batteryPercent% (${if (batteryCharging) "Charging" else "Discharging"}), " +
            "RAM ${ramUsedMb}/${ramTotalMb}MB, Net $networkTransport ($localIp)"
}

data class PortProbeResult(
    val host: String,
    val port: Int,
    val serviceName: String,
    val open: Boolean,
    val latencyMs: Long
)

data class NetworkSweepResult(
    val targetHost: String,
    val reachable: Boolean,
    val probes: List<PortProbeResult>,
    val scannedAtMillis: Long = System.currentTimeMillis()
)

class DeviceDiagnosticsEngine(private val context: Context) {

    fun collectTelemetry(): DeviceTelemetry {
        val appCtx = context.applicationContext

        // Battery
        val batteryIntent = appCtx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPct = if (level >= 0 && scale > 0) (level * 100) / scale else 0
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val tempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0

        // RAM
        val activityManager = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(memInfo)
        val totalRamMb = memInfo.totalMem / (1024L * 1024L)
        val availRamMb = memInfo.availMem / (1024L * 1024L)
        val usedRamMb = (totalRamMb - availRamMb).coerceAtLeast(0L)

        // Storage
        val stat = StatFs(Environment.getDataDirectory().path)
        val totalStorageGb = (stat.totalBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)).toFloat()
        val freeStorageGb = (stat.availableBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)).toFloat()

        // Audio Focus / Media Playback
        val audioManager = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val mediaActive = audioManager?.isMusicActive == true

        // Connectivity
        val cm = appCtx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val activeNetwork = cm?.activeNetwork
        val caps = cm?.getNetworkCapabilities(activeNetwork)
        val linkProps = cm?.getLinkProperties(activeNetwork)

        val transport = when {
            caps == null -> "Disconnected"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi + VPN"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
            else -> "Online"
        }

        val linkLocalIp = linkProps?.linkAddresses
            ?.mapNotNull { it.address as? Inet4Address }
            ?.firstOrNull { !it.isLoopbackAddress }
            ?.hostAddress
            ?: findFallbackIpv4()
            ?: "Unavailable"

        val gateway = linkProps?.routes
            ?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }
            ?.gateway?.hostAddress
            ?: deriveGatewayGuess(linkLocalIp)

        val dns = linkProps?.dnsServers
            ?.mapNotNull { it.hostAddress }
            ?.take(3)
            ?: emptyList()

        val downMbps = (caps?.linkDownstreamBandwidthKbps ?: 0) / 1000

        return DeviceTelemetry(
            batteryPercent = batteryPct,
            batteryCharging = charging,
            batteryTempC = tempTenths / 10f,
            ramUsedMb = usedRamMb,
            ramTotalMb = totalRamMb,
            storageFreeGb = freeStorageGb,
            storageTotalGb = totalStorageGb,
            networkTransport = transport,
            localIp = linkLocalIp,
            gatewayIp = gateway,
            dnsServers = dns,
            linkDownstreamMbps = downMbps,
            mediaPlaying = mediaActive
        )
    }

    private fun findFallbackIpv4(): String? {
        return try {
            NetworkInterface.getNetworkInterfaces()?.toList()?.flatMap { iface ->
                iface.inetAddresses.toList()
            }?.firstOrNull { addr ->
                !addr.isLoopbackAddress && addr is Inet4Address
            }?.hostAddress
        } catch (_: Exception) {
            null
        }
    }

    private fun deriveGatewayGuess(localIp: String): String {
        val parts = localIp.split(".")
        return if (parts.size == 4) "${parts[0]}.${parts[1]}.${parts[2]}.1" else "Unavailable"
    }

    suspend fun runNetworkSweep(targetHost: String): NetworkSweepResult = withContext(Dispatchers.IO) {
        val cleanHost = targetHost.trim().ifEmpty { "127.0.0.1" }
        val reachable = try {
            InetAddress.getByName(cleanHost).isReachable(700)
        } catch (_: Exception) {
            false
        }

        val commonPorts = listOf(
            22 to "SSH",
            53 to "DNS",
            80 to "HTTP",
            443 to "HTTPS",
            554 to "RTSP",
            8080 to "HTTP-Alt",
            11434 to "Ollama AI"
        )

        val probes = coroutineScope {
            commonPorts.map { (port, label) ->
                async {
                    val start = System.currentTimeMillis()
                    val isOpen = try {
                        Socket().use { socket ->
                            socket.connect(InetSocketAddress(cleanHost, port), 350)
                            true
                        }
                    } catch (_: Exception) {
                        false
                    }
                    val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                    PortProbeResult(
                        host = cleanHost,
                        port = port,
                        serviceName = label,
                        open = isOpen,
                        latencyMs = elapsed
                    )
                }
            }.awaitAll()
        }

        NetworkSweepResult(
            targetHost = cleanHost,
            reachable = reachable || probes.any { it.open },
            probes = probes
        )
    }
}
