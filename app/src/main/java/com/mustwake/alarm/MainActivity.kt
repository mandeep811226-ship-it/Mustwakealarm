package com.mustwake.alarm

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.mustwake.alarm.data.AlarmDatabase
import com.mustwake.alarm.data.AlarmEntity
import com.mustwake.alarm.service.AlarmRingingService
import com.mustwake.alarm.service.AlarmScheduler
import com.mustwake.alarm.ui.screens.EditAlarmScreen
import com.mustwake.alarm.ui.screens.HomeScreen
import com.mustwake.alarm.ui.theme.MustWakeAlarmTheme
import com.mustwake.alarm.ui.theme.OledBlack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MustWakeAlarmTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = OledBlack
                ) {
                    MustWakeAppContent()
                }
            }
        }
    }
}

@Composable
fun MustWakeAppContent() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = remember { AlarmDatabase.getDatabase(context).alarmDao() }
    val alarms by dao.getAllAlarmsFlow().collectAsState(initial = emptyList())

    var editingAlarm by remember { mutableStateOf<AlarmEntity?>(null) }
    var isCreatingNew by remember { mutableStateOf(false) }

    // Request notification permission on Android 13+
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { }
    )

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    fun ensureExactAlarmPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            if (!alarmManager.canScheduleExactAlarms()) {
                val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
                context.startActivity(intent)
            }
        }
    }

    if (isCreatingNew || editingAlarm != null) {
        EditAlarmScreen(
            existingAlarm = editingAlarm,
            onDismiss = {
                isCreatingNew = false
                editingAlarm = null
            },
            onSave = { savedAlarm ->
                ensureExactAlarmPermission()
                scope.launch {
                    val insertedId = withContext(Dispatchers.IO) {
                        if (savedAlarm.id == 0) {
                            dao.insertAlarm(savedAlarm).toInt()
                        } else {
                            dao.updateAlarm(savedAlarm)
                            savedAlarm.id
                        }
                    }
                    val finalAlarm = savedAlarm.copy(id = insertedId)
                    AlarmScheduler.scheduleAlarm(context, finalAlarm)
                    isCreatingNew = false
                    editingAlarm = null
                }
            },
            onDelete = { alarmToDelete ->
                scope.launch {
                    AlarmScheduler.cancelAlarm(context, alarmToDelete.id)
                    withContext(Dispatchers.IO) {
                        dao.deleteAlarm(alarmToDelete)
                    }
                    isCreatingNew = false
                    editingAlarm = null
                }
            }
        )
    } else {
        HomeScreen(
            alarms = alarms,
            onAddAlarmClick = {
                ensureExactAlarmPermission()
                isCreatingNew = true
            },
            onEditAlarmClick = { alarm ->
                editingAlarm = alarm
            },
            onToggleAlarm = { alarm, enabled ->
                ensureExactAlarmPermission()
                scope.launch {
                    val updated = alarm.copy(isEnabled = enabled)
                    withContext(Dispatchers.IO) {
                        dao.updateAlarm(updated)
                    }
                    if (enabled) {
                        AlarmScheduler.scheduleAlarm(context, updated)
                    } else {
                        AlarmScheduler.cancelAlarm(context, updated.id)
                    }
                }
            },
            onTestAlarmClick = { alarm ->
                val testIntent = Intent(context, AlarmRingingService::class.java).apply {
                    action = AlarmRingingService.ACTION_START_ALARM
                    putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarm.id)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(testIntent)
                } else {
                    context.startService(testIntent)
                }
            }
        )
    }
}
