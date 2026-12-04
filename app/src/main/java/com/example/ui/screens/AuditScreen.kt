package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.system.DeviceTelemetry
import com.example.system.NetworkSweepResult
import com.example.ui.theme.ArcCyan
import com.example.ui.theme.ArcCyanContainer
import com.example.ui.theme.DeepSlate
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.HudOutline
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.PanelSurface
import com.example.ui.theme.StarkAmber
import com.example.ui.theme.StarkAmberContainer

@Composable
fun AuditScreen(
    telemetry: DeviceTelemetry,
    networkSweep: NetworkSweepResult?,
    isScanningNetwork: Boolean,
    onRefreshTelemetry: () -> Unit,
    onRunSweep: (String) -> Unit,
    onToggleTorch: (Boolean) -> Unit,
    onAnalyzeAudit: () -> Unit
) {
    val defaultHost = remember(telemetry.gatewayIp) {
        telemetry.gatewayIp.takeIf { it != "Unavailable" } ?: "127.0.0.1"
    }
    var targetHost by remember { mutableStateOf(defaultHost) }

    LaunchedEffect(defaultHost) {
        if (targetHost == "127.0.0.1" && defaultHost != "127.0.0.1") {
            targetHost = defaultHost
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 10.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "hardware_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "DEVICE TELEMETRY",
                        style = MaterialTheme.typography.labelMedium,
                        color = ArcCyan
                    )
                    Text(
                        text = "${telemetry.deviceModel} • ${telemetry.androidVersion}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onRefreshTelemetry,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("refresh_telemetry_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = "Refresh telemetry",
                        tint = ArcCyan
                    )
                }
            }
        }

        item(key = "telemetry_grid") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TelemetryTile(
                        icon = Icons.Filled.BatteryChargingFull,
                        label = "POWER",
                        value = "${telemetry.batteryPercent}%",
                        detail = "${if (telemetry.batteryCharging) "Charging" else "Discharging"} • ${telemetry.batteryTempC}°C",
                        progress = (telemetry.batteryPercent / 100f).coerceIn(0f, 1f),
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryTile(
                        icon = Icons.Filled.Memory,
                        label = "MEMORY",
                        value = "${telemetry.ramUsedMb} MB",
                        detail = "of ${telemetry.ramTotalMb} MB total",
                        progress = if (telemetry.ramTotalMb > 0) {
                            (telemetry.ramUsedMb.toFloat() / telemetry.ramTotalMb.toFloat()).coerceIn(0f, 1f)
                        } else 0f,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val usedGb = (telemetry.storageTotalGb - telemetry.storageFreeGb).coerceAtLeast(0f)
                    TelemetryTile(
                        icon = Icons.Filled.Storage,
                        label = "STORAGE",
                        value = String.format("%.1f GB free", telemetry.storageFreeGb),
                        detail = String.format("%.1f GB total", telemetry.storageTotalGb),
                        progress = if (telemetry.storageTotalGb > 0f) {
                            (usedGb / telemetry.storageTotalGb).coerceIn(0f, 1f)
                        } else 0f,
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryTile(
                        icon = Icons.Filled.NetworkCheck,
                        label = "LINK",
                        value = telemetry.networkTransport,
                        detail = if (telemetry.linkDownstreamMbps > 0) {
                            "${telemetry.linkDownstreamMbps} Mbps • ${if (telemetry.mediaPlaying) "Audio Busy" else "Audio Clear"}"
                        } else {
                            if (telemetry.mediaPlaying) "Audio Busy" else "Audio Clear"
                        },
                        progress = null,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        item(key = "hardware_controls") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(DeepSlate)
                    .border(1.dp, HudOutline, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { onToggleTorch(true) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Icon(Icons.Filled.FlashlightOn, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Torch On")
                }
                OutlinedButton(
                    onClick = { onToggleTorch(false) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Icon(Icons.Filled.FlashlightOff, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Torch Off")
                }
            }
        }

        item(key = "network_recon") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(DeepSlate)
                    .border(1.dp, HudOutline, RoundedCornerShape(16.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.Security,
                        contentDescription = null,
                        tint = StarkAmber,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "STARK NETWORK AUDIT",
                        style = MaterialTheme.typography.labelMedium,
                        color = StarkAmber
                    )
                }

                InfoLine("Local IPv4", telemetry.localIp)
                InfoLine("Gateway", telemetry.gatewayIp)
                InfoLine(
                    "DNS",
                    telemetry.dnsServers.joinToString(", ").ifEmpty { "None detected" }
                )

                OutlinedTextField(
                    value = targetHost,
                    onValueChange = { targetHost = it },
                    label = { Text("Target Host / Gateway IP") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("audit_host_input")
                )

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { onRunSweep(targetHost) },
                        enabled = !isScanningNetwork && targetHost.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ArcCyan,
                            contentColor = ObsidianVoid
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("run_sweep_button")
                    ) {
                        if (isScanningNetwork) {
                            CircularProgressIndicator(
                                color = ObsidianVoid,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Sweeping…")
                        } else {
                            Text("Run Port Sweep")
                        }
                    }

                    Button(
                        onClick = onAnalyzeAudit,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = PanelSurface,
                            contentColor = ArcCyan
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .border(1.dp, ArcCyan.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                            .testTag("analyze_audit_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Psychology,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Jarvis Review")
                    }
                }

                networkSweep?.let { sweep ->
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Target: ${sweep.targetHost}",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Surface(
                            color = if (sweep.reachable) ArcCyanContainer else StarkAmberContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = if (sweep.reachable) "HOST REACHABLE" else "NO ICMP/PORT REPLY",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (sweep.reachable) EmeraldOnline else StarkAmber,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        sweep.probes.forEach { probe ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(PanelSurface)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = ":${probe.port}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ArcCyan,
                                    modifier = Modifier.width(64.dp)
                                )
                                Text(
                                    text = probe.serviceName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "${probe.latencyMs}ms",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(end = 10.dp)
                                )
                                Text(
                                    text = if (probe.open) "OPEN" else "CLOSED",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (probe.open) EmeraldOnline else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryTile(
    icon: ImageVector,
    label: String,
    value: String,
    detail: String,
    progress: Float?,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(DeepSlate)
            .border(1.dp, HudOutline, RoundedCornerShape(14.dp))
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = ArcCyan,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (progress != null) {
            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { progress },
                color = ArcCyan,
                trackColor = PanelSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp))
            )
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
