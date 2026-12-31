package com.mustwake.alarm.ui.screens

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.mustwake.alarm.diagnostics.MustWakeDiagnostics
import com.mustwake.alarm.ui.theme.*
import com.mustwake.alarm.ui.theme.MustWakePalette

data class PermissionStatusSnapshot(
    val notificationsGranted: Boolean,
    val exactAlarmGranted: Boolean,
    val fullScreenIntentGranted: Boolean,
    val microphoneGranted: Boolean
) {
    val allCriticalGranted: Boolean
        get() = notificationsGranted && exactAlarmGranted
}

fun checkAllAlarmPermissions(context: Context): PermissionStatusSnapshot {
    val notificationsGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }

    val exactAlarmGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.canScheduleExactAlarms()
    } else {
        true
    }

    val microphoneGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    val fullScreenIntentGranted = if (Build.VERSION.SDK_INT >= 34) {
        val notificationManager = context.getSystemService(android.app.NotificationManager::class.java)
        notificationManager.canUseFullScreenIntent()
    } else {
        true
    }

    return PermissionStatusSnapshot(
        notificationsGranted = notificationsGranted,
        exactAlarmGranted = exactAlarmGranted,
        fullScreenIntentGranted = fullScreenIntentGranted,
        microphoneGranted = microphoneGranted
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PermissionSetupScreen(
    isFirstTimeOnboarding: Boolean,
    onContinue: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var status by remember { mutableStateOf(checkAllAlarmPermissions(context)) }

    // Re-check permissions automatically whenever you return from Android Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                status = checkAllAlarmPermissions(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val microphoneLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        status = checkAllAlarmPermissions(context)
        MustWakeDiagnostics.record(
            context = context,
            level = if (granted) "INFO" else "WARN",
            category = "PERMISSIONS",
            event = "startup_microphone_permission_result",
            details = "granted=$granted"
        )
    }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        status = checkAllAlarmPermissions(context)
    }

    Scaffold(
        containerColor = MustWakePalette.Ivory,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Permissions",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    if (!isFirstTimeOnboarding) {
                        IconButton(onClick = onContinue) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MustWakePalette.Ivory)
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Microphone access enables Simran voice recognition; it does not block ordinary alarm setup.
            PermissionItemCard(
                icon = Icons.Default.Mic,
                title = "Microphone Access for Simran",
                isGranted = status.microphoneGranted,
                buttonText = "Allow Microphone",
                onActionClick = {
                    MustWakeDiagnostics.record(
                        context = context,
                        category = "PERMISSIONS",
                        event = "startup_microphone_permission_requested",
                        details = "source=permission_setup_screen"
                    )
                    microphoneLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            )

            // 1. Notifications
            PermissionItemCard(
                icon = Icons.Default.NotificationsActive,
                title = "1. Alarm Notifications",
                isGranted = status.notificationsGranted,
                buttonText = "Allow",
                onActionClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        }
                        runCatching { context.startActivity(intent) }
                    }
                }
            )

            // 4. Exact Alarms
            PermissionItemCard(
                icon = Icons.Default.AlarmOn,
                title = "2. Exact Alarms & Reminders",
                isGranted = status.exactAlarmGranted,
                buttonText = "Configure",
                onActionClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val intent = Intent(
                            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            Uri.parse("package:${context.packageName}")
                        )
                        context.startActivity(intent)
                    }
                }
            )

            // Android 14+ treats full-screen alarm access as a separate special app access.
            if (Build.VERSION.SDK_INT >= 34) {
                PermissionItemCard(
                    icon = Icons.Default.NotificationsActive,
                    title = "Full-Screen Alarm Display",
                    isGranted = status.fullScreenIntentGranted,
                    buttonText = "Allow Display",
                    onActionClick = {
                        val intent = Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                        runCatching { context.startActivity(intent) }
                    }
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Button(
                onClick = onContinue,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (status.allCriticalGranted) MustWakePalette.Olive else MustWakePalette.Terracotta
                )
            ) {
                Text(
                    text = if (status.allCriticalGranted) "DONE • GO TO ALARMS" else "CONTINUE TO ALARMS",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}

@Composable
private fun PermissionItemCard(
    icon: ImageVector,
    title: String,
    isGranted: Boolean,
    buttonText: String,
    onActionClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MustWakePalette.CardCream),
        border = androidx.compose.foundation.BorderStroke(1.dp, MustWakePalette.Border)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier.size(40.dp).clip(CircleShape)
                    .background((if (isGranted) MustWakePalette.PaleOlive else MustWakePalette.SoftRose)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (isGranted) MustWakePalette.Olive else MustWakePalette.Terracotta,
                    modifier = Modifier.size(21.dp)
                )
            }
            Text(
                text = title,
                color = MustWakePalette.Cocoa,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                modifier = Modifier.weight(1f)
            )
            if (isGranted) {
                Surface(
                    color = MustWakePalette.PaleOlive,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MustWakePalette.OnOliveContainer, modifier = Modifier.size(16.dp))
                        Text("Ready", color = MustWakePalette.OnOliveContainer, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                Button(
                    onClick = onActionClick,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MustWakePalette.Terracotta)
                ) {
                    Text(buttonText, color = MustWakePalette.OnTerracotta, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
