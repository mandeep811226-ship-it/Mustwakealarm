package com.mustwake.alarm

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.mustwake.alarm.data.AlarmDatabase
import com.mustwake.alarm.data.AlarmEntity
import com.mustwake.alarm.service.AlarmRingingService
import com.mustwake.alarm.service.AlarmScheduler
import com.mustwake.alarm.ui.screens.EditAlarmScreen
import com.mustwake.alarm.ui.screens.HomeScreen
import com.mustwake.alarm.ui.screens.PermissionSetupScreen
import com.mustwake.alarm.ui.screens.checkAllAlarmPermissions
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

    val initialPerms = remember { checkAllAlarmPermissions(context) }
    var showPermissionScreen by remember { mutableStateOf(!initialPerms.allCriticalGranted) }
    var isFirstLaunchOnboarding by remember { mutableStateOf(!initialPerms.allCriticalGranted) }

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
                        val finalAlarm = savedAlarm.copy(id = insertedId)
                        AlarmScheduler.scheduleAlarm(context, finalAlarm)
                        isCreatingNew = false
                        editingAlarm = null
                    }
                },
                onPreview = { draftAlarm ->
                    scope.launch {
                        // Save draft first so preview uses your exact custom audio, volume & mission
                        val savedId = withContext(Dispatchers.IO) {
                            if (draftAlarm.id == 0) {
                                dao.insertAlarm(draftAlarm).toInt()
                            } else {
                                dao.updateAlarm(draftAlarm)
                                draftAlarm.id
                            }
                        }
                        val finalAlarm = draftAlarm.copy(id = savedId)
                        editingAlarm = finalAlarm
                        isCreatingNew = false
                        AlarmScheduler.scheduleAlarm(context, finalAlarm)
                        triggerRingingService(savedId)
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
        }
        else -> {
            HomeScreen(
                alarms = alarms,
                onOpenPermissionsClick = {
                    isFirstLaunchOnboarding = false
                    showPermissionScreen = true
                },
                onAddAlarmClick = {
                    isCreatingNew = true
                },
                onEditAlarmClick = { alarm ->
                    editingAlarm = alarm
                },
                onToggleAlarm = { alarm, enabled ->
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
                    triggerRingingService(alarm.id)
                }
            )
        }
    }
}
