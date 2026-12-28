package com.mustwake.alarm

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.mustwake.alarm.data.AlarmDatabase
import com.mustwake.alarm.data.AlarmEntity
import com.mustwake.alarm.service.AlarmRingingService
import com.mustwake.alarm.service.AlarmPreviewStore
import com.mustwake.alarm.service.AlarmScheduler
import com.mustwake.alarm.service.WakeVerificationStore
import com.mustwake.alarm.ui.screens.DiagnosticsScreen
import com.mustwake.alarm.ui.screens.EditAlarmScreen
import com.mustwake.alarm.ui.screens.HomeScreen
import com.mustwake.alarm.ui.screens.PermissionSetupScreen
import com.mustwake.alarm.ui.screens.checkAllAlarmPermissions
import com.mustwake.alarm.ui.theme.MustWakeAlarmTheme
import com.mustwake.alarm.ui.theme.MustWakeThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val preferences = getSharedPreferences("mustwake_preferences", MODE_PRIVATE)
        setContent {
            var themeMode by remember {
                mutableStateOf(
                    runCatching {
                        MustWakeThemeMode.valueOf(
                            preferences.getString("theme_mode", MustWakeThemeMode.SYSTEM.name)
                                ?: MustWakeThemeMode.SYSTEM.name
                        )
                    }.getOrDefault(MustWakeThemeMode.SYSTEM)
                )
            }
            MustWakeAlarmTheme(themeMode = themeMode) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MustWakeAppContent(
                        themeMode = themeMode,
                        onThemeModeChange = { selected ->
                            themeMode = selected
                            preferences.edit().putString("theme_mode", selected.name).apply()
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun MustWakeAppContent(
    themeMode: MustWakeThemeMode,
    onThemeModeChange: (MustWakeThemeMode) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = remember { AlarmDatabase.getDatabase(context).alarmDao() }
    val alarms by dao.getAllAlarmsFlow().collectAsState(initial = emptyList())

    val initialPerms = remember { checkAllAlarmPermissions(context) }
    var showPermissionScreen by remember { mutableStateOf(!initialPerms.allCriticalGranted) }
    var isFirstLaunchOnboarding by remember { mutableStateOf(!initialPerms.allCriticalGranted) }

    // A backup stage can survive a process crash/reboot even if its receiver could
    // not start the foreground service. Recover it only after a user-visible app launch.
    LaunchedEffect(initialPerms.allCriticalGranted) {
        if (initialPerms.allCriticalGranted) {
            WakeVerificationStore.pendingBackupAlarmId(context)?.let { alarmId ->
                val backupIntent = Intent(context, AlarmRingingService::class.java).apply {
                    action = AlarmRingingService.ACTION_START_BACKUP_ALARM
                    putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
                }
                context.startForegroundService(backupIntent)
            }
        }
    }

    var showDiagnostics by remember { mutableStateOf(false) }
    var editingAlarm by remember { mutableStateOf<AlarmEntity?>(null) }
    var isCreatingNew by remember { mutableStateOf(false) }

    fun triggerRingingService(alarmId: Int) {
        val intent = Intent(context, AlarmRingingService::class.java).apply {
            action = AlarmRingingService.ACTION_START_ALARM
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }

    when {
        showPermissionScreen -> {
            PermissionSetupScreen(
                isFirstTimeOnboarding = isFirstLaunchOnboarding,
                onContinue = {
                    showPermissionScreen = false
                    isFirstLaunchOnboarding = false
                }
            )
        }
        showDiagnostics -> {
            DiagnosticsScreen(onBack = { showDiagnostics = false })
        }
        isCreatingNew || editingAlarm != null -> {
            EditAlarmScreen(
                existingAlarm = editingAlarm,
                onDismiss = {
                    isCreatingNew = false
                    editingAlarm = null
                },
                onSave = { savedAlarm ->
                    scope.launch {
                        val insertedId = withContext(Dispatchers.IO) {
                            if (savedAlarm.id == 0) {
                                dao.insertAlarm(savedAlarm).toInt()
                            } else {
                                dao.updateAlarm(savedAlarm)
                                savedAlarm.id
                            }
                        }
                        val schedulingSucceeded = AlarmScheduler.scheduleAlarm(
                            context,
                            savedAlarm.copy(id = insertedId)
                        )
                        if (savedAlarm.isEnabled && !schedulingSucceeded) {
                            Toast.makeText(
                                context,
                                "Alarm saved, but exact-alarm access is disabled. Enable it in permissions.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                        isCreatingNew = false
                        editingAlarm = null
                    }
                },
                onPreview = { draftAlarm ->
                    // Preview uses transient storage and a reserved negative ID. It never
                    // writes to Room and never registers an AlarmManager trigger.
                    AlarmPreviewStore.save(context, draftAlarm)
                    triggerRingingService(AlarmPreviewStore.PREVIEW_ALARM_ID)
                },
                onDelete = { alarmToDelete ->
                    scope.launch {
                        // Removing an alarm must also cancel any active post-wake loop.
                        WakeVerificationStore.clear(context, alarmToDelete.id)
                        AlarmScheduler.cancelAlarm(context, alarmToDelete.id)
                        withContext(Dispatchers.IO) { dao.deleteAlarm(alarmToDelete) }
                        isCreatingNew = false
                        editingAlarm = null
                    }
                }
            )
        }
        else -> {
            HomeScreen(
                alarms = alarms,
                themeMode = themeMode,
                onThemeModeChange = onThemeModeChange,
                onOpenDiagnosticsClick = { showDiagnostics = true },
                onOpenPermissionsClick = {
                    isFirstLaunchOnboarding = false
                    showPermissionScreen = true
                },
                onAddAlarmClick = { isCreatingNew = true },
                onEditAlarmClick = { alarm -> editingAlarm = alarm },
                onToggleAlarm = { alarm, enabled ->
                    scope.launch {
                        val updated = alarm.copy(isEnabled = enabled)
                        withContext(Dispatchers.IO) { dao.updateAlarm(updated) }
                        if (enabled) {
                            if (!AlarmScheduler.scheduleAlarm(context, updated)) {
                                Toast.makeText(
                                    context,
                                    "Alarm enabled but not scheduled. Enable exact-alarm access in permissions.",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        } else {
                            // Disabling an alarm is an explicit cancellation of its
                            // scheduled wake-verification session as well.
                            WakeVerificationStore.clear(context, updated.id)
                            AlarmScheduler.cancelAlarm(context, updated.id)
                        }
                    }
                },
                onTestAlarmClick = { alarm -> triggerRingingService(alarm.id) }
            )
        }
    }
}
