package com.mustwake.alarm

import com.mustwake.alarm.cloud.MustWakeCloudSyncScheduler

import android.app.KeyguardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.UserManager
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.mustwake.alarm.data.AlarmDatabase
import com.mustwake.alarm.data.AlarmEntity
import com.mustwake.alarm.data.AlarmOccurrenceEntity
import com.mustwake.alarm.diagnostics.MustWakeDiagnostics
import com.mustwake.alarm.data.MissionProgress
import com.mustwake.alarm.service.AlarmRingingService
import com.mustwake.alarm.service.AlarmPreviewStore
import com.mustwake.alarm.service.AlarmScheduler
import com.mustwake.alarm.ui.screens.RingingScreen
import com.mustwake.alarm.ui.screens.SpiritualPracticeFocusScreen
import com.mustwake.alarm.service.WakeVerificationStore
import com.mustwake.alarm.ui.theme.MustWakeAlarmTheme
import com.mustwake.alarm.ui.theme.MustWakeThemeMode
import com.mustwake.alarm.ui.theme.OledBlack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class AlarmRingingActivity : ComponentActivity() {
    private var awaitingDirectBootUnlock = false

    override fun onResume() {
        super.onResume()
        if (awaitingDirectBootUnlock &&
            getSystemService(UserManager::class.java).isUserUnlocked
        ) {
            awaitingDirectBootUnlock = false
            recreate()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // The activity uses singleInstance launch mode. Notification taps can therefore
        // arrive here instead of creating a new Activity; refresh the Intent and rebuild
        // Compose state so the correct alarm/backup stage is loaded from durable storage.
        setIntent(intent)
        recreate()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val isDirectBootHandoff = intent.getBooleanExtra(
            com.mustwake.alarm.service.DirectBootAlarmService.EXTRA_DIRECT_BOOT_HANDOFF,
            false
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    (if (isDirectBootHandoff) 0 else WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD)
        )

        val savedThemeMode = getSharedPreferences("mustwake_appearance", MODE_PRIVATE)
            .getString("theme_mode", MustWakeThemeMode.SYSTEM.name)
            ?: MustWakeThemeMode.SYSTEM.name
        val themeMode = runCatching { MustWakeThemeMode.valueOf(savedThemeMode) }
            .getOrDefault(MustWakeThemeMode.SYSTEM)

        if (isDirectBootHandoff && !getSystemService(UserManager::class.java).isUserUnlocked) {
            awaitingDirectBootUnlock = true
            setContent {
                MustWakeAlarmTheme(themeMode = themeMode) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = OledBlack
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(24.dp),
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text("Unlock your phone to continue the alarm mission.")
                            Button(
                                onClick = {
                                    val keyguard = getSystemService(KeyguardManager::class.java)
                                    keyguard.requestDismissKeyguard(
                                        this@AlarmRingingActivity,
                                        object : KeyguardManager.KeyguardDismissCallback() {
                                            override fun onDismissSucceeded() {
                                                awaitingDirectBootUnlock = false
                                                recreate()
                                            }
                                        }
                                    )
                                }
                            ) { Text("Unlock to continue") }
                        }
                    }
                }
            }
            return
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Blocked until mission is solved
            }
        })

        val alarmId = intent.getIntExtra(
            AlarmScheduler.EXTRA_ALARM_ID,
            AlarmRingingService.currentRingingAlarmId
        )
        val isBackupMission = intent.getBooleanExtra(
            AlarmRingingService.EXTRA_IS_BACKUP_MISSION,
            AlarmRingingService.isBackupMissionActive
        )
        // The ringing Activity is a separate Android Activity; it must load the
        // same persisted appearance mode as MainActivity instead of always
        // falling back to SYSTEM.
        // A notification is the fallback path when Android blocks the
        // background backup-service launch. Once the user opens this visible
        // Activity, retry playback if the matching backup is not already active.
        if (isBackupMission &&
            (AlarmRingingService.currentRingingAlarmId != alarmId || !AlarmRingingService.isBackupMissionActive)
        ) {
            val backupIntent = Intent(this, AlarmRingingService::class.java).apply {
                action = AlarmRingingService.ACTION_START_BACKUP_ALARM
                putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(backupIntent)
                else startService(backupIntent)
            }.onFailure { error ->
                MustWakeDiagnostics.record(
                    applicationContext,
                    level = "ERROR",
                    category = "WAKE_CHECK",
                    event = "visible_backup_activity_service_retry_failed",
                    details = "type=${error.javaClass.simpleName}",
                    alarmId = alarmId
                )
            }
        }

        setContent {
            MustWakeAlarmTheme(themeMode = themeMode) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = OledBlack
                ) {
                    var alarm by remember { mutableStateOf<AlarmEntity?>(null) }
                    var isLoaded by remember { mutableStateOf(false) }
                    var occurrenceId by remember { mutableStateOf<String?>(null) }
                    var missionProgress by remember { mutableStateOf<MissionProgress?>(null) }
                    var spiritualPractice by remember { mutableStateOf<com.mustwake.alarm.spiritual.data.SpiritualPracticeEntity?>(null) }
                    var showPostWakeVerification by remember { mutableStateOf(false) }
                    var spiritualSessionId by remember { mutableStateOf<String?>(null) }

                    LaunchedEffect(alarmId) {
                        MustWakeDiagnostics.record(applicationContext, category = "ALARM", event = "ringing_activity_load_started", details = "backup=$isBackupMission", alarmId = alarmId.takeIf { it >= 0 })
                        alarm = if (alarmId == AlarmPreviewStore.PREVIEW_ALARM_ID) {
                            AlarmPreviewStore.load(applicationContext)
                        } else {
                            withContext(Dispatchers.IO) {
                                AlarmDatabase.getDatabase(applicationContext)
                                    .alarmDao()
                                    .getAlarmById(alarmId)
                            }
                        }
                        MustWakeDiagnostics.record(applicationContext, category = "ALARM", event = "ringing_alarm_configuration_loaded", details = "alarm_found=${alarm != null};wake_method=${alarm?.wakeMethod ?: "missing"};spiritual_practice_id_present=${!alarm?.spiritualPracticeId.isNullOrBlank()}", alarmId = alarmId.takeIf { it >= 0 })
                        if (alarm?.wakeMethod == "SPIRITUAL" && !isBackupMission) {
                            val practiceId = alarm?.spiritualPracticeId
                            if (!practiceId.isNullOrBlank()) {
                                spiritualPractice = withContext(Dispatchers.IO) {
                                    AlarmDatabase.getDatabase(applicationContext).spiritualPracticeDao().getPractice(practiceId)
                                }
                                MustWakeDiagnostics.record(applicationContext, level = if (spiritualPractice == null) "ERROR" else "INFO", category = "SPIRITUAL", event = "ringing_spiritual_practice_lookup_completed", details = "practice_found=${spiritualPractice != null}", alarmId = alarmId)
                                val awaitingSession = withContext(Dispatchers.IO) {
                                    AlarmDatabase.getDatabase(applicationContext).spiritualPracticeDao().getAwaitingAwakeSession(alarmId)
                                }
                                if (awaitingSession != null && WakeVerificationStore.load(applicationContext, alarmId) != null) {
                                    spiritualSessionId = awaitingSession.sessionId
                                    showPostWakeVerification = true
                                }
                            }
                        }
                        if (isDirectBootHandoff && alarm != null && alarmId > 0 && !isBackupMission) {
                            // Direct-Boot delivery rings a minimal, credential-free alarm.
                            // After the user unlocks and taps its notification, create the
                            // normal durable occurrence and hand playback to the full service.
                            val scheduledAt = intent.getLongExtra(
                                AlarmScheduler.EXTRA_SCHEDULED_AT,
                                System.currentTimeMillis()
                            ).takeIf { it > 0L } ?: System.currentTimeMillis()
                            val now = System.currentTimeMillis()
                            val directBootOccurrenceId = AlarmOccurrenceEntity.stableId(alarmId, scheduledAt)
                            val handedOff = withContext(Dispatchers.IO) {
                                val occurrenceDao = AlarmDatabase.getDatabase(applicationContext).occurrenceDao()
                                val existing = occurrenceDao.getOccurrence(directBootOccurrenceId)
                                if (existing == null) {
                                    occurrenceDao.claimOccurrence(
                                        AlarmOccurrenceEntity(
                                            occurrenceId = directBootOccurrenceId,
                                            alarmId = alarmId,
                                            scheduledAtMillis = scheduledAt,
                                            state = AlarmOccurrenceEntity.STATE_STARTING,
                                            createdAtMillis = now,
                                            updatedAtMillis = now
                                        )
                                    )
                                } else {
                                    existing.state == AlarmOccurrenceEntity.STATE_STARTING ||
                                        existing.state == AlarmOccurrenceEntity.STATE_RINGING
                                }
                            }
                            if (handedOff) {
                                occurrenceId = directBootOccurrenceId
                                withContext(Dispatchers.IO) {
                                    AlarmDatabase.getDatabase(applicationContext).occurrenceDao().setState(
                                        directBootOccurrenceId,
                                        AlarmOccurrenceEntity.STATE_RINGING,
                                        System.currentTimeMillis()
                                    )
                                }
                                val mainAlarmIntent = Intent(
                                    this@AlarmRingingActivity,
                                    AlarmRingingService::class.java
                                ).apply {
                                    action = AlarmRingingService.ACTION_START_ALARM
                                    putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
                                    putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, scheduledAt)
                                }
                                try {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                        startForegroundService(mainAlarmIntent)
                                    } else {
                                        startService(mainAlarmIntent)
                                    }
                                    stopService(
                                        Intent(this@AlarmRingingActivity, com.mustwake.alarm.service.DirectBootAlarmService::class.java)
                                    )
                                    MustWakeDiagnostics.record(
                                        applicationContext,
                                        category = "RECOVERY",
                                        event = "direct_boot_alarm_handed_off_to_full_mission",
                                        details = "occurrence_created=true",
                                        alarmId = alarmId,
                                        occurrenceId = directBootOccurrenceId
                                    )
                                } catch (error: RuntimeException) {
                                    MustWakeDiagnostics.record(
                                        applicationContext,
                                        level = "ERROR",
                                        category = "RECOVERY",
                                        event = "direct_boot_alarm_handoff_failed",
                                        details = "type=${error.javaClass.simpleName}",
                                        alarmId = alarmId,
                                        occurrenceId = directBootOccurrenceId
                                    )
                                }
                            }
                        }
                        if (alarmId >= 0 && occurrenceId == null) {
                            val occurrence = withContext(Dispatchers.IO) {
                                AlarmDatabase.getDatabase(applicationContext).occurrenceDao().getActiveOccurrence(alarmId)
                            }
                            occurrenceId = occurrence?.occurrenceId
                            missionProgress = MissionProgress.decode(if (isBackupMission) occurrence?.backupMissionProgress else occurrence?.missionProgress)
                        }
                        isLoaded = true
                    }

                    if (isLoaded && alarmId != AlarmPreviewStore.PREVIEW_ALARM_ID && alarm?.wakeMethod == "SPIRITUAL" && !isBackupMission && !showPostWakeVerification && spiritualPractice != null) {
                        SpiritualPracticeFocusScreen(
                            alarm = alarm!!,
                            practice = spiritualPractice!!,
                            occurrenceId = occurrenceId,
                            onConfirmAwake = { sessionId ->
                                spiritualSessionId = sessionId
                                lifecycleScope.launch {
                                    val currentAlarm = alarm!!
                                    val now = System.currentTimeMillis()
                                    withContext(Dispatchers.IO) {
                                        AlarmDatabase.getDatabase(applicationContext).spiritualPracticeDao()
                                            .setSessionState(sessionId, "AWAITING_AWAKE_CONFIRMATION", now)
                                    }
                                    MustWakeCloudSyncScheduler.schedule(applicationContext)
                                    if (currentAlarm.backupCheckMinutes > 0) {
                                        WakeVerificationStore.save(
                                            applicationContext,
                                            currentAlarm.id,
                                            WakeVerificationStore.STAGE_WAITING,
                                            now + currentAlarm.backupCheckMinutes * 60_000L,
                                            mode = currentAlarm.verificationMode,
                                            maxRounds = currentAlarm.verificationMaxRounds,
                                            intervalMinutes = currentAlarm.verificationIntervalMinutes,
                                            confirmationWindowSeconds = currentAlarm.confirmationWindowSeconds,
                                            missionCompletedAtMillis = now
                                        )
                                        // The spiritual practice is complete. Stop the original
                                        // alarm now; the scheduled wake-verification check is a
                                        // separate reminder and must never leave the alarm audio running.
                                        startService(Intent(this@AlarmRingingActivity, AlarmRingingService::class.java).apply {
                                            action = AlarmRingingService.ACTION_STOP_ALARM
                                            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
                                        })
                                        stopService(Intent(this@AlarmRingingActivity, com.mustwake.alarm.service.DirectBootAlarmService::class.java))
                                        showPostWakeVerification = true
                                    } else {
                                        withContext(Dispatchers.IO) {
                                            val database = AlarmDatabase.getDatabase(applicationContext)
                                            database.spiritualPracticeDao().setSessionState(sessionId, "COMPLETED", now)
                                            occurrenceId?.let { occurrence ->
                                                database.occurrenceDao().setState(
                                                    occurrence,
                                                    AlarmOccurrenceEntity.STATE_DISMISSED,
                                                    now
                                                )
                                            }
                                        }
                                        MustWakeCloudSyncScheduler.schedule(applicationContext)
                                        startService(Intent(this@AlarmRingingActivity, AlarmRingingService::class.java).apply {
                                            action = AlarmRingingService.ACTION_STOP_ALARM
                                            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
                                        })
                                        stopService(Intent(this@AlarmRingingActivity, com.mustwake.alarm.service.DirectBootAlarmService::class.java))
                                        finishAndRemoveTask()
                                    }
                                }
                            }
                        )
                    } else if (isLoaded && alarm?.wakeMethod == "SPIRITUAL" && !isBackupMission && !showPostWakeVerification && spiritualPractice == null) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(24.dp),
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text("Spiritual practice could not be loaded. The alarm is still active.")
                            Text("Tap Retry to reload the selected practice. Do not dismiss the alarm to bypass this error.")
                            Button(onClick = {
                                lifecycleScope.launch {
                                    val practiceId = alarm?.spiritualPracticeId
                                    spiritualPractice = if (practiceId.isNullOrBlank()) null else withContext(Dispatchers.IO) {
                                        AlarmDatabase.getDatabase(applicationContext).spiritualPracticeDao().getPractice(practiceId)
                                    }
                                    MustWakeDiagnostics.record(applicationContext, level = if (spiritualPractice == null) "ERROR" else "INFO", category = "SPIRITUAL", event = "ringing_spiritual_practice_retry_completed", details = "practice_found=${spiritualPractice != null}", alarmId = alarmId)
                                }
                            }) { Text("Retry practice load") }
                        }
                    } else if (isLoaded) {
                        RingingScreen(
                            alarm = alarm,
                            isBackupMission = isBackupMission,
                            occurrenceId = occurrenceId,
                            initialMissionProgress = missionProgress,
                            onLeaveVerification = { finish() },
                            onAlarmDismissed = {
                                lifecycleScope.launch {
                                    spiritualSessionId?.let { sessionId ->
                                        withContext(Dispatchers.IO) {
                                            AlarmDatabase.getDatabase(applicationContext).spiritualPracticeDao()
                                                .setSessionState(sessionId, "COMPLETED", System.currentTimeMillis())
                                        }
                                    }
                                    val completedOccurrenceId = occurrenceId
                                    MustWakeDiagnostics.record(
                                        applicationContext,
                                        category = "ALARM",
                                        event = "alarm_dismissed",
                                        details = "Mission completed and dismissal confirmed",
                                        alarmId = alarmId,
                                        occurrenceId = completedOccurrenceId
                                    )
                                    if (completedOccurrenceId != null) {
                                        withContext(Dispatchers.IO) {
                                            AlarmDatabase.getDatabase(applicationContext).occurrenceDao().setState(
                                                completedOccurrenceId,
                                                AlarmOccurrenceEntity.STATE_DISMISSED,
                                                System.currentTimeMillis()
                                            )
                                        }
                                    }
                                    MustWakeCloudSyncScheduler.schedule(applicationContext)
                                    val stopIntent = Intent(this@AlarmRingingActivity, AlarmRingingService::class.java).apply {
                                        action = AlarmRingingService.ACTION_STOP_ALARM
                                        putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
                                    }
                                    startService(stopIntent)
                                    stopService(Intent(this@AlarmRingingActivity, com.mustwake.alarm.service.DirectBootAlarmService::class.java))
                                    finishAndRemoveTask()
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (AlarmRingingService.isVolumeLocked && isVolumeKey(keyCode)) return true
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (AlarmRingingService.isVolumeLocked && isVolumeKey(keyCode)) return true
        return super.onKeyUp(keyCode, event)
    }

    private fun isVolumeKey(keyCode: Int): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_VOLUME_DOWN,
        KeyEvent.KEYCODE_VOLUME_UP,
        KeyEvent.KEYCODE_VOLUME_MUTE -> true
        else -> false
    }
}
