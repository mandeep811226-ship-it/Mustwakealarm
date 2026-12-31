package com.mustwake.alarm.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.mustwake.alarm.service.WakeVerificationStore
import com.mustwake.alarm.BuildConfig
import com.mustwake.alarm.ui.theme.MustWakePalette
import com.mustwake.alarm.ui.theme.MustWakeThemeMode

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    themeMode: MustWakeThemeMode,
    onThemeModeChange: (MustWakeThemeMode) -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenTestLab: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val preferences = remember {
        context.getSharedPreferences("mustwake_preferences", android.content.Context.MODE_PRIVATE)
    }
    var alarmProtection by remember {
        mutableStateOf(preferences.getBoolean("alarm_protection_enabled", true))
    }
    var uninstallReminders by remember {
        mutableStateOf(preferences.getBoolean("uninstall_reminders", true))
    }

    Scaffold(
        containerColor = MustWakePalette.Ivory,
        topBar = {
            TopAppBar(
                title = {
                    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                        Text("Settings", fontWeight = FontWeight.Bold, color = MustWakePalette.Cocoa)
                        Text("Make MustWake work your way", style = MaterialTheme.typography.bodySmall, color = MustWakePalette.MutedCocoa)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MustWakePalette.Ivory)
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(26.dp),
                    colors = CardDefaults.cardColors(containerColor = MustWakePalette.HeroSurface)
                ) {
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("YOUR MUSTWAKE SPACE", color = MustWakePalette.HeroAccent, style = MaterialTheme.typography.labelMedium)
                        Text("A reliable alarm. A more intentional morning.", color = MustWakePalette.HeroOnSurface, style = MaterialTheme.typography.headlineSmall)
                        Text("Review permissions, test your setup and manage your account.", color = MustWakePalette.HeroOnSurface.copy(alpha = 0.78f), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            item {
                Text("APPEARANCE", color = MustWakePalette.MutedCocoa, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
            item {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MustWakePalette.CardCream),
                    border = BorderStroke(1.dp, MustWakePalette.Border)
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Text("Theme", color = MustWakePalette.Cocoa, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Choose the look that feels right. System follows your phone setting.",
                            color = MustWakePalette.MutedCocoa,
                            style = MaterialTheme.typography.bodySmall
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            listOf(
                                MustWakeThemeMode.LIGHT to "Light",
                                MustWakeThemeMode.DARK to "Dark",
                                MustWakeThemeMode.SYSTEM to "System"
                            ).forEach { (mode, label) ->
                                FilterChip(
                                    selected = themeMode == mode,
                                    onClick = { onThemeModeChange(mode) },
                                    label = { Text(label) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        Text(
                            when (themeMode) {
                                MustWakeThemeMode.LIGHT -> "Warm Ritual · Ivory, terracotta and sage."
                                MustWakeThemeMode.DARK -> "Evening Ritual · Deep cocoa, warm cream and muted gold."
                                MustWakeThemeMode.SYSTEM -> "Appearance changes automatically with your device."
                            },
                            color = MustWakePalette.MutedCocoa,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
            item {
                Text("DEVICE & RELIABILITY", color = MustWakePalette.MutedCocoa, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
            item {
                SettingsActionCard(
                    title = "Alarm permissions",
                    description = "Notifications, exact alarms and microphone access",
                    icon = Icons.Default.Shield,
                    onClick = onOpenPermissions
                )
            }
            item {
                SettingsActionCard(
                    title = "Voice recognition test",
                    description = "Check your offline practice recognition setup",
                    icon = Icons.Default.Mic,
                    onClick = onOpenTestLab
                )
            }
            item {
                SettingsActionCard(
                    title = "Diagnostics",
                    description = "Review and export on-device engineering events",
                    icon = Icons.Default.BugReport,
                    onClick = onOpenDiagnostics
                )
            }
            item {
                Text("WAKE PROTECTION", color = MustWakePalette.MutedCocoa, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
            item {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MustWakePalette.CardCream),
                    border = BorderStroke(1.dp, MustWakePalette.Border)
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(13.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("Active alarm protection", color = MustWakePalette.Cocoa, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Prevent disabling or deleting an alarm while its wake verification is active.",
                                    color = MustWakePalette.MutedCocoa,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Switch(
                                checked = alarmProtection,
                                onCheckedChange = { enabled ->
                                    alarmProtection = enabled
                                    preferences.edit().putBoolean("alarm_protection_enabled", enabled).apply()
                                }
                            )
                        }
                        androidx.compose.material3.HorizontalDivider(color = MustWakePalette.Border)
                        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text("Uninstall protection", color = MustWakePalette.Cocoa, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Use Android Accessibility access to detect common uninstall screens during an active wake-verification session. Android may still allow bypasses.",
                                color = MustWakePalette.MutedCocoa,
                                style = MaterialTheme.typography.bodySmall
                            )
                            OutlinedButton(
                                onClick = {
                                    runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(15.dp)
                            ) {
                                Icon(Icons.Default.Shield, contentDescription = null)
                                Spacer(Modifier.size(8.dp))
                                Text("Configure Accessibility protection")
                            }
                        }
                        androidx.compose.material3.HorizontalDivider(color = MustWakePalette.Border)
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("Uninstall reminders", color = MustWakePalette.Cocoa, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Add a reminder to the active verification notification. Android still controls app uninstall.",
                                    color = MustWakePalette.MutedCocoa,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Switch(
                                checked = uninstallReminders,
                                onCheckedChange = { enabled ->
                                    uninstallReminders = enabled
                                    preferences.edit().putBoolean("uninstall_reminders", enabled).apply()
                                    WakeVerificationStore.refreshNotifications(context)
                                }
                            )
                        }
                    }
                }
            }
            item {
                Text("PRIVACY", color = MustWakePalette.MutedCocoa, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
            item {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MustWakePalette.PaleOlive)
                ) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("Your alarms stay on this device", color = MustWakePalette.OnOliveContainer, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Alarm schedules, voice recognition and practice progress remain local. Cloud sign-in is used separately for account-linked wake-up history.",
                            color = MustWakePalette.OnOliveContainer.copy(alpha = 0.78f),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
            item {
                Text("ACCOUNT", color = MustWakePalette.MutedCocoa, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
            item {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MustWakePalette.CardCream),
                    border = BorderStroke(1.dp, MustWakePalette.Border)
                ) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Cloud history account", color = MustWakePalette.Cocoa, style = MaterialTheme.typography.titleMedium)
                        Text("Sign out of the account connected to wake-up history. Your local alarms and recognition remain available.", color = MustWakePalette.MutedCocoa, style = MaterialTheme.typography.bodySmall)
                        Button(
                            onClick = onSignOut,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MustWakePalette.Terracotta),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            Icon(Icons.Default.Logout, contentDescription = null)
                            Spacer(Modifier.size(8.dp))
                            Text("Sign out")
                        }
                    }
                }
            }
            item {
                Text(
                    "MustWake · Version ${BuildConfig.VERSION_NAME}",
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    color = MustWakePalette.MutedCocoa,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
private fun SettingsActionCard(
    title: String,
    description: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MustWakePalette.CardCream),
        border = BorderStroke(1.dp, MustWakePalette.Border)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            Box(
                modifier = Modifier.size(46.dp).clip(CircleShape).background(MustWakePalette.SoftRose),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = MustWakePalette.Terracotta)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, color = MustWakePalette.Cocoa, style = MaterialTheme.typography.titleMedium)
                Text(description, color = MustWakePalette.MutedCocoa, style = MaterialTheme.typography.bodySmall)
            }
            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MustWakePalette.MutedCocoa)
        }
    }
}
