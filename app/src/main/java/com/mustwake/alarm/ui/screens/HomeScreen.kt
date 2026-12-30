package com.mustwake.alarm.ui.screens

import android.content.Intent
import android.provider.Settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mustwake.alarm.data.AlarmEntity
import com.mustwake.alarm.data.MissionType
import com.mustwake.alarm.service.AlarmScheduler
import com.mustwake.alarm.service.WakeVerificationStore
import com.mustwake.alarm.ui.theme.*
import kotlinx.coroutines.delay
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    alarms: List<AlarmEntity>,
    onOpenPermissionsClick: () -> Unit,
    onOpenDiagnosticsClick: () -> Unit,
    onOpenTestLabClick: () -> Unit,
    onOpenSpiritualPracticesClick: () -> Unit,
    onOpenAIResearchClick: () -> Unit,
    onOpenGroqSettingsClick: () -> Unit,
    onAddAlarmClick: () -> Unit,
    onEditAlarmClick: (AlarmEntity) -> Unit,
    onToggleAlarm: (AlarmEntity, Boolean) -> Unit,
    onTestAlarmClick: (AlarmEntity) -> Unit,
    themeMode: MustWakeThemeMode,
    onThemeModeChange: (MustWakeThemeMode) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var permStatus by remember { mutableStateOf(checkAllAlarmPermissions(context)) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) permStatus = checkAllAlarmPermissions(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var showThemePicker by remember { mutableStateOf(false) }
    var showProtectionSettings by remember { mutableStateOf(false) }
    var alarmProtection by remember {
        mutableStateOf(context.getSharedPreferences("mustwake_preferences", android.content.Context.MODE_PRIVATE)
            .getBoolean("alarm_protection_enabled", true))
    }
    var uninstallReminders by remember {
        mutableStateOf(context.getSharedPreferences("mustwake_preferences", android.content.Context.MODE_PRIVATE)
            .getBoolean("uninstall_reminders", true))
    }
    val hasEnabledAlarm = alarms.any { it.isEnabled }
    val enabledAlarmCount = alarms.count { it.isEnabled }
    val upcomingStatus = when {
        !permStatus.allCriticalGranted -> "CHECK ACCESS"
        !hasEnabledAlarm -> "NO ACTIVE ALARM"
        else -> "READY"
    }
    val upcomingStatusColor = when {
        !permStatus.allCriticalGranted -> WarmAmber
        !hasEnabledAlarm -> TextSecondary
        else -> MintSuccess
    }

    var countdownText by remember(alarms) {
        mutableStateOf(AlarmScheduler.getTimeUntilNextAlarmText(alarms))
    }

    LaunchedEffect(alarms) {
        while (true) {
            countdownText = AlarmScheduler.getTimeUntilNextAlarmText(alarms)
            delay(15_000L)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            var showQuickMenu by remember { mutableStateOf(false) }
            TopAppBar(
                title = {
                    Text(
                        text = "Alarms",
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                },
                actions = {
                    IconButton(onClick = { showQuickMenu = true }) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "More options",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    DropdownMenu(
                        expanded = showQuickMenu,
                        onDismissRequest = { showQuickMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Spiritual practices") },
                            leadingIcon = { Icon(Icons.Default.Spa, contentDescription = null) },
                            onClick = { showQuickMenu = false; onOpenSpiritualPracticesClick() }
                        )
                        DropdownMenuItem(
                            text = { Text("Groq API settings") },
                            leadingIcon = { Icon(Icons.Default.RecordVoiceOver, contentDescription = null) },
                            onClick = { showQuickMenu = false; onOpenGroqSettingsClick() }
                        )
                        DropdownMenuItem(
                            text = { Text("AI Research") },
                            leadingIcon = { Icon(Icons.Default.Psychology, contentDescription = null) },
                            onClick = { showQuickMenu = false; onOpenAIResearchClick() }
                        )
                        DropdownMenuItem(
                            text = { Text("Test Lab") },
                            leadingIcon = { Icon(Icons.Default.Science, contentDescription = null) },
                            onClick = { showQuickMenu = false; onOpenTestLabClick() }
                        )
                        DropdownMenuItem(
                            text = { Text("Diagnostic log") },
                            leadingIcon = { Icon(Icons.Default.BugReport, contentDescription = null) },
                            onClick = { showQuickMenu = false; onOpenDiagnosticsClick() }
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Wake protection") },
                            leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null) },
                            onClick = { showQuickMenu = false; showProtectionSettings = true }
                        )
                        DropdownMenuItem(
                            text = { Text("Appearance") },
                            leadingIcon = { Icon(Icons.Default.Contrast, contentDescription = null) },
                            onClick = { showQuickMenu = false; showThemePicker = true }
                        )
                        DropdownMenuItem(
                            text = { Text("Permissions") },
                            leadingIcon = { Icon(Icons.Default.Shield, contentDescription = null) },
                            onClick = {
                                showQuickMenu = false
                                onOpenPermissionsClick()
                            }
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onAddAlarmClick,
                containerColor = ElectricCoral,
                contentColor = Color.White,
                shape = CircleShape,
                modifier = Modifier.size(64.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "Add Alarm",
                    modifier = Modifier.size(30.dp)
                )
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp)
        ) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceDark)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "NEXT ALARM",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        Box(
                            modifier = Modifier.clip(RoundedCornerShape(12.dp))
                                .background(upcomingStatusColor.copy(alpha = 0.15f))
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Alarm, contentDescription = null, tint = upcomingStatusColor, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(upcomingStatus, color = upcomingStatusColor, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    Text(
                        countdownText,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "$enabledAlarmCount enabled • ${alarms.size} total",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (!permStatus.allCriticalGranted) {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                        .clickable(onClick = onOpenPermissionsClick),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = WarmAmber.copy(alpha = 0.12f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Shield, contentDescription = null, tint = WarmAmber)
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Complete alarm permissions", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                            Text("Notifications or exact-alarm access need attention.", color = TextSecondary, fontSize = 12.sp)
                        }
                        Icon(Icons.Default.ChevronRight, contentDescription = "Open permission setup", tint = WarmAmber)
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "YOUR ALARMS",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (alarms.size == 1) "1 alarm" else "${alarms.size} alarms",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (alarms.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(bottom = 64.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier.size(88.dp).clip(CircleShape)
                                .background(ElectricCoral.copy(alpha = 0.10f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.AlarmAdd,
                                contentDescription = null,
                                tint = ElectricCoral,
                                modifier = Modifier.size(42.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(18.dp))
                        Text(
                            "Build your first wake-up",
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            "Choose a time, sound and mission. MustWake will handle the rest.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 14.sp,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(18.dp))
                        Button(
                            onClick = onAddAlarmClick,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricCoral)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Create first alarm", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 88.dp)
                ) {
                    items(alarms, key = { it.id }) { alarm ->
                        AlarmCard(
                            alarm = alarm,
                            onClick = { onEditAlarmClick(alarm) },
                            onToggle = { enabled -> onToggleAlarm(alarm, enabled) },
                            onTestClick = { onTestAlarmClick(alarm) }
                        )
                    }
                }
            }
        }
    }

    if (showProtectionSettings) {
        AlertDialog(
            onDismissRequest = { showProtectionSettings = false },
            title = { Text("Wake Protection") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Keep a visible reminder while a post-wake verification session is active.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Active alarm protection", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Prevent disabling or deleting an alarm while its wake verification is active.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = alarmProtection,
                            onCheckedChange = { enabled ->
                                alarmProtection = enabled
                                context.getSharedPreferences("mustwake_preferences", android.content.Context.MODE_PRIVATE)
                                    .edit().putBoolean("alarm_protection_enabled", enabled).apply()
                            }
                        )
                    }
                    HorizontalDivider()
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Active-session uninstall protection", fontWeight = FontWeight.SemiBold)
                        Text(
                            "When enabled in Android Accessibility settings, MustWake detects common uninstall screens during an active wake-verification session and covers them with a protection screen. Android may still allow bypasses.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = {
                                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Shield, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Configure Accessibility Protection")
                        }
                    }
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Uninstall reminders", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Adds a reminder to the active verification notification. Android still controls app uninstall.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = uninstallReminders,
                            onCheckedChange = { enabled ->
                                uninstallReminders = enabled
                                context.getSharedPreferences("mustwake_preferences", android.content.Context.MODE_PRIVATE)
                                    .edit().putBoolean("uninstall_reminders", enabled).apply()
                                WakeVerificationStore.refreshNotifications(context)
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showProtectionSettings = false }) { Text("Done") }
            }
        )
    }

    if (showThemePicker) {
        AlertDialog(
            onDismissRequest = { showThemePicker = false },
            title = { Text("Appearance") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MustWakeThemeMode.entries.forEach { option ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .clickable { onThemeModeChange(option); showThemePicker = false }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = themeMode == option,
                                onClick = { onThemeModeChange(option); showThemePicker = false }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                when (option) {
                                    MustWakeThemeMode.SYSTEM -> "System default"
                                    MustWakeThemeMode.LIGHT -> "Light mode"
                                    MustWakeThemeMode.DARK -> "Dark mode"
                                }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showThemePicker = false }) { Text("Done") }
            }
        )
    }
}

@Composable
private fun AlarmCard(
    alarm: AlarmEntity,
    onClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onTestClick: () -> Unit
) {
    val contentAlpha = if (alarm.isEnabled) 1f else 0.72f
    Card(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).clickable(role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceCard)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(alarm.label.ifBlank { "Alarm" }, color = TextSecondary.copy(alpha = contentAlpha),
                        fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(alarm.getFormattedTime(), fontSize = 36.sp, fontWeight = FontWeight.Bold,
                        color = TextPrimary.copy(alpha = contentAlpha), maxLines = 1)
                    Text(
                        text = if (alarm.isEnabled) "ACTIVE" else "PAUSED",
                        color = if (alarm.isEnabled) MintSuccess else TextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                }
                Switch(
                    checked = alarm.isEnabled,
                    onCheckedChange = onToggle,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = ElectricCoral,
                        uncheckedThumbColor = TextSecondary,
                        uncheckedTrackColor = SurfaceDark
                    )
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    formatRepeatDays(alarm.getRepeatDaysList()),
                    color = WarmAmber.copy(alpha = contentAlpha),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                TextButton(
                    onClick = onTestClick,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, tint = MintSuccess, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Preview", color = MintSuccess, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val missionLabel = when (alarm.missionType) {
                    MissionType.NONE -> "No Mission"
                    MissionType.MATH -> "Math (${alarm.difficulty.name}) ×${alarm.missionCount}"
                    MissionType.QUIZ -> "Quiz ×${alarm.missionCount}"
                }
                BadgeChip(Icons.Default.Calculate, missionLabel, ElectricCoral)
                BadgeChip(Icons.Default.MusicNote, alarm.customAudioName, WarmAmber, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun BadgeChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.clip(RoundedCornerShape(10.dp)).background(tint.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
        Spacer(modifier = Modifier.width(5.dp))
        Text(text, color = tint, fontSize = 12.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun formatRepeatDays(days: List<Int>): String {
    if (days.isEmpty()) return "One-time alarm"
    if (days.size == 7) return "Every day"
    val weekdays = listOf(Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY)
    if (days.containsAll(weekdays) && days.size == 5) return "Mon – Fri"
    val map = mapOf(
        Calendar.SUNDAY to "Sun", Calendar.MONDAY to "Mon", Calendar.TUESDAY to "Tue",
        Calendar.WEDNESDAY to "Wed", Calendar.THURSDAY to "Thu", Calendar.FRIDAY to "Fri",
        Calendar.SATURDAY to "Sat"
    )
    return days.sorted().mapNotNull { map[it] }.joinToString(", ")
}
