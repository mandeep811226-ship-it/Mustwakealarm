package com.mustwake.alarm.ui.screens

import android.content.Intent
import android.provider.Settings

import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Offset
import kotlin.math.sqrt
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
    onOpenAnalyticsClick: () -> Unit,
    onSignOutClick: () -> Unit,
    onAddAlarmClick: () -> Unit,
    onEditAlarmClick: (AlarmEntity) -> Unit,
    onToggleAlarm: (AlarmEntity, Boolean) -> Unit,
    onTestAlarmClick: (AlarmEntity) -> Unit,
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
                    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                        Text("MustWake", fontWeight = FontWeight.Bold, color = TextPrimary, style = MaterialTheme.typography.titleLarge)
                        Text("Make your mornings count", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                },
                actions = {
                    IconButton(onClick = { showQuickMenu = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "More options", tint = TextPrimary)
                    }
                    DropdownMenu(expanded = showQuickMenu, onDismissRequest = { showQuickMenu = false }) {
                        DropdownMenuItem(text = { Text("Spiritual practices") }, leadingIcon = { Icon(Icons.Default.Spa, null) }, onClick = { showQuickMenu = false; onOpenSpiritualPracticesClick() })
                        DropdownMenuItem(text = { Text("Wake-up History") }, leadingIcon = { Icon(Icons.Default.ShowChart, null) }, onClick = { showQuickMenu = false; onOpenAnalyticsClick() })
                        DropdownMenuItem(text = { Text("Test Lab") }, leadingIcon = { Icon(Icons.Default.Science, null) }, onClick = { showQuickMenu = false; onOpenTestLabClick() })
                        DropdownMenuItem(text = { Text("Diagnostic log") }, leadingIcon = { Icon(Icons.Default.BugReport, null) }, onClick = { showQuickMenu = false; onOpenDiagnosticsClick() })
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text("Wake protection") }, leadingIcon = { Icon(Icons.Default.Settings, null) }, onClick = { showQuickMenu = false; showProtectionSettings = true })
                        DropdownMenuItem(text = { Text("Permissions") }, leadingIcon = { Icon(Icons.Default.Shield, null) }, onClick = { showQuickMenu = false; onOpenPermissionsClick() })
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text("Sign out of cloud account") }, leadingIcon = { Icon(Icons.Default.Logout, null) }, onClick = { showQuickMenu = false; onSignOutClick() })
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onAddAlarmClick,
                containerColor = ElectricCoral,
                contentColor = Color.White,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.size(62.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Alarm", modifier = Modifier.size(28.dp))
            }
        }
    ) { paddingValues ->
        val greeting = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            else -> "Good evening"
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(paddingValues),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(greeting, color = TextSecondary, style = MaterialTheme.typography.titleMedium)
                    Text("A calmer start begins with a little preparation.", color = TextPrimary, style = MaterialTheme.typography.headlineSmall)
                }
            }
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(28.dp),
                    colors = CardDefaults.cardColors(containerColor = MustWakePalette.DeepTerracotta)
                ) {
                    Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Canvas(modifier = Modifier.fillMaxWidth().height(104.dp)) {
                            val w = size.width
                            val h = size.height
                            drawCircle(MustWakePalette.SoftGold.copy(alpha = 0.95f), h * 0.22f, Offset(w * 0.72f, h * 0.34f))
                            val farRidge = Path().apply {
                                moveTo(0f, h * 0.82f); lineTo(w * 0.25f, h * 0.36f)
                                lineTo(w * 0.48f, h * 0.78f); lineTo(w * 0.67f, h * 0.48f)
                                lineTo(w, h * 0.88f); lineTo(w, h); lineTo(0f, h); close()
                            }
                            drawPath(farRidge, Color(0xFFB77C63).copy(alpha = 0.78f))
                            val nearRidge = Path().apply {
                                moveTo(0f, h * 0.94f); lineTo(w * 0.34f, h * 0.61f)
                                lineTo(w * 0.57f, h * 0.88f); lineTo(w * 0.82f, h * 0.58f)
                                lineTo(w, h * 0.82f); lineTo(w, h); lineTo(0f, h); close()
                            }
                            drawPath(nearRidge, MustWakePalette.Olive.copy(alpha = 0.88f))
                            val leaf = MustWakePalette.PaleOlive.copy(alpha = 0.98f)
                            val leafHalfWidth = 6.dp.toPx()
                            fun drawLeaf(from: Offset, tip: Offset) {
                                val dx = tip.x - from.x
                                val dy = tip.y - from.y
                                val length = sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
                                val normalX = -dy / length * leafHalfWidth
                                val normalY = dx / length * leafHalfWidth
                                val middleX = (from.x + tip.x) / 2f
                                val middleY = (from.y + tip.y) / 2f
                                val shape = Path().apply {
                                    moveTo(from.x, from.y)
                                    quadraticTo(middleX + normalX, middleY + normalY, tip.x, tip.y)
                                    quadraticTo(middleX - normalX, middleY - normalY, from.x, from.y)
                                    close()
                                }
                                drawPath(shape, leaf)
                            }
                            // Left sprig: a fine stem with a few tapered leaves.
                            drawLine(leaf, Offset(w * 0.08f, h * 0.96f), Offset(w * 0.14f, h * 0.52f), 2.2.dp.toPx())
                            drawLeaf(Offset(w * 0.105f, h * 0.80f), Offset(w * 0.045f, h * 0.69f))
                            drawLeaf(Offset(w * 0.12f, h * 0.70f), Offset(w * 0.205f, h * 0.59f))
                            drawLeaf(Offset(w * 0.13f, h * 0.61f), Offset(w * 0.075f, h * 0.51f))
                            // A smaller mirrored sprig keeps the illustration balanced.
                            drawLine(leaf, Offset(w * 0.94f, h * 0.97f), Offset(w * 0.89f, h * 0.59f), 2.2.dp.toPx())
                            drawLeaf(Offset(w * 0.915f, h * 0.78f), Offset(w * 0.975f, h * 0.68f))
                            drawLeaf(Offset(w * 0.90f, h * 0.68f), Offset(w * 0.82f, h * 0.58f))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Default.Alarm, null, tint = MustWakePalette.SoftGold, modifier = Modifier.size(18.dp))
                                Text("YOUR NEXT ALARM", color = MustWakePalette.SoftGold, style = MaterialTheme.typography.labelMedium)
                            }
                            Surface(color = Color.White.copy(alpha = 0.14f), shape = RoundedCornerShape(50)) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(Modifier.size(7.dp).clip(CircleShape).background(upcomingStatusColor))
                                    Text(upcomingStatus.lowercase().replaceFirstChar { it.uppercase() }, color = Color.White, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                        Text(countdownText, color = Color.White, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("${enabledAlarmCount} active · ${alarms.size} total", color = Color.White.copy(alpha = 0.78f), style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = onAddAlarmClick, colors = ButtonDefaults.textButtonColors(contentColor = MustWakePalette.SoftGold)) {
                                Text("Add alarm")
                                Icon(Icons.Default.ArrowForward, null, modifier = Modifier.padding(start = 4.dp).size(16.dp))
                            }
                        }
                    }
                }
            }
            if (!permStatus.allCriticalGranted) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenPermissionsClick),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MustWakePalette.SoftGold)
                    ) {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Shield, null, tint = MustWakePalette.DeepTerracotta)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Finish setting up MustWake", color = MustWakePalette.Cocoa, fontWeight = FontWeight.SemiBold)
                                Text("A few permissions need your attention.", color = MustWakePalette.MutedCocoa, style = MaterialTheme.typography.bodySmall)
                            }
                            Icon(Icons.Default.ChevronRight, null, tint = MustWakePalette.DeepTerracotta)
                        }
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Card(
                        modifier = Modifier.weight(1f).clickable(role = Role.Button, onClick = onOpenSpiritualPracticesClick),
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MustWakePalette.SoftRose)
                    ) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Default.Spa, null, tint = MustWakePalette.Terracotta, modifier = Modifier.size(28.dp))
                            Text("Spiritual", color = MustWakePalette.Cocoa, style = MaterialTheme.typography.titleMedium)
                            Text("Practices", color = MustWakePalette.Cocoa, style = MaterialTheme.typography.titleMedium)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Explore", color = MustWakePalette.DeepTerracotta, style = MaterialTheme.typography.labelLarge)
                                Spacer(Modifier.width(4.dp))
                                Icon(Icons.Default.ArrowForward, null, tint = MustWakePalette.DeepTerracotta, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                    Card(
                        modifier = Modifier.weight(1f).clickable(role = Role.Button, onClick = onOpenAnalyticsClick),
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MustWakePalette.PaleOlive)
                    ) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Default.ShowChart, null, tint = MustWakePalette.Olive, modifier = Modifier.size(28.dp))
                            Text("Wake-up", color = MustWakePalette.Cocoa, style = MaterialTheme.typography.titleMedium)
                            Text("Analytics", color = MustWakePalette.Cocoa, style = MaterialTheme.typography.titleMedium)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("View progress", color = MustWakePalette.Olive, style = MaterialTheme.typography.labelLarge)
                                Spacer(Modifier.width(4.dp))
                                Icon(Icons.Default.ArrowForward, null, tint = MustWakePalette.Olive, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Your alarms", color = TextPrimary, style = MaterialTheme.typography.titleLarge)
                        Text(if (alarms.isEmpty()) "Create a rhythm that works for you" else "${enabledAlarmCount} active of ${alarms.size}", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                    Surface(color = MustWakePalette.WarmCanvas, shape = RoundedCornerShape(50)) {
                        Text("${alarms.size}", modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp), color = MustWakePalette.DeepTerracotta, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            if (alarms.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = MustWakePalette.CardCream),
                        border = androidx.compose.foundation.BorderStroke(1.dp, MustWakePalette.Border)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(Modifier.size(76.dp).clip(CircleShape).background(MustWakePalette.SoftRose), contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.AlarmAdd, null, tint = MustWakePalette.Terracotta, modifier = Modifier.size(34.dp))
                            }
                            Text("Your first morning starts here", color = TextPrimary, style = MaterialTheme.typography.titleLarge)
                            Text(
                                "Set a wake-up time, choose a mission and let MustWake help you build consistency.",
                                color = TextSecondary,
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            Button(onClick = onAddAlarmClick, shape = RoundedCornerShape(16.dp), colors = ButtonDefaults.buttonColors(containerColor = ElectricCoral)) {
                                Icon(Icons.Default.Add, null)
                                Spacer(Modifier.width(8.dp))
                                Text("Create your first alarm")
                            }
                        }
                    }
                }
            } else {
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

}

@Composable
private fun AlarmCard(
    alarm: AlarmEntity,
    onClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onTestClick: () -> Unit
) {
    val contentAlpha = if (alarm.isEnabled) 1f else 0.68f
    Card(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .clickable(role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MustWakePalette.CardCream),
        border = androidx.compose.foundation.BorderStroke(1.dp, MustWakePalette.Border.copy(alpha = 0.85f))
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        alarm.label.ifBlank { "Morning alarm" },
                        color = TextSecondary.copy(alpha = contentAlpha),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        alarm.getFormattedTime(),
                        color = TextPrimary.copy(alpha = contentAlpha),
                        style = MaterialTheme.typography.headlineLarge,
                        maxLines = 1
                    )
                    Surface(
                        color = (if (alarm.isEnabled) MustWakePalette.PaleOlive else MustWakePalette.WarmCanvas).copy(alpha = contentAlpha),
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(
                            if (alarm.isEnabled) "ACTIVE" else "PAUSED",
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            color = if (alarm.isEnabled) MustWakePalette.Olive else TextSecondary,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
                Switch(
                    checked = alarm.isEnabled,
                    onCheckedChange = onToggle,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = ElectricCoral,
                        uncheckedThumbColor = TextSecondary,
                        uncheckedTrackColor = MustWakePalette.Nude
                    )
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.CalendarMonth, contentDescription = null, tint = MustWakePalette.Gold, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(7.dp))
                Text(
                    formatRepeatDays(alarm.getRepeatDaysList()),
                    color = TextSecondary.copy(alpha = contentAlpha),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                TextButton(
                    onClick = onTestClick,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.heightIn(min = 44.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, tint = MintSuccess, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Preview", color = MintSuccess, style = MaterialTheme.typography.labelLarge)
                }
            }
            HorizontalDivider(color = MustWakePalette.Border.copy(alpha = 0.75f))
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                val missionLabel = when (alarm.missionType) {
                    MissionType.NONE -> "No mission"
                    MissionType.MATH -> "Math · ${alarm.difficulty.name.lowercase().replaceFirstChar { it.uppercase() }} ×${alarm.missionCount}"
                    MissionType.QUIZ -> "Quiz · ×${alarm.missionCount}"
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
