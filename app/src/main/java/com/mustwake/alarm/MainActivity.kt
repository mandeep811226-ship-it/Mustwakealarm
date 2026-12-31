package com.mustwake.alarm

import com.mustwake.alarm.cloud.MustWakeAuthScreen
import com.mustwake.alarm.cloud.MustWakeCloudSyncScheduler
import com.mustwake.alarm.cloud.SupabaseAuthRepository
import com.mustwake.alarm.cloud.WakeAnalyticsScreen
import com.mustwake.alarm.ui.screens.SettingsScreen
import com.mustwake.alarm.ui.screens.GamesScreen
import androidx.lifecycle.lifecycleScope
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Alignment
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.mustwake.alarm.data.AlarmDatabase
import com.mustwake.alarm.data.AlarmEntity
import com.mustwake.alarm.spiritual.data.AlarmPracticeSettingsEntity
import com.mustwake.alarm.spiritual.catalog.BuiltInPracticeCatalog
import com.mustwake.alarm.spiritual.data.SpiritualPracticeEntity
import com.mustwake.alarm.service.AlarmRingingService
import com.mustwake.alarm.service.AlarmPreviewStore
import com.mustwake.alarm.service.AlarmScheduler
import com.mustwake.alarm.service.WakeVerificationStore
import com.mustwake.alarm.service.WakeProtectionPolicy
import com.mustwake.alarm.ui.screens.DiagnosticsScreen
import com.mustwake.alarm.ui.screens.TestLabScreen
import com.mustwake.alarm.ui.screens.EditAlarmScreen
import com.mustwake.alarm.ui.screens.HomeScreen
import com.mustwake.alarm.ui.screens.PermissionSetupScreen
import com.mustwake.alarm.ui.screens.SpiritualPracticesScreen
import com.mustwake.alarm.ui.screens.checkAllAlarmPermissions
import com.mustwake.alarm.ui.theme.MustWakeAlarmTheme
import com.mustwake.alarm.ui.theme.MustWakePalette
import com.mustwake.alarm.ui.theme.MustWakeThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.work.WorkManager
import java.io.File
import java.security.KeyStore

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SupabaseAuthRepository.restoreCachedSession(this)
        intent?.data?.let { callbackUri ->
            lifecycleScope.launch {
                val result = SupabaseAuthRepository.handleOAuthRedirect(this@MainActivity, callbackUri)
                if (!result.signedIn) {
                    Toast.makeText(this@MainActivity, result.message, Toast.LENGTH_LONG).show()
                }
            }
        }
        runCatching { WorkManager.getInstance(this).cancelAllWorkByTag("com.mustwake.alarm.research.AIResearchWorker") }
        getSharedPreferences("mustwake_research_secrets", MODE_PRIVATE).edit().clear().apply()
        getSharedPreferences("mustwake_groq", MODE_PRIVATE).edit().clear().apply()
        getSharedPreferences("mustwake_research_ui", MODE_PRIVATE).edit().clear().apply()
        runCatching { File(filesDir, "ai-research").deleteRecursively() }
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null); if (containsAlias("mustwake_research_secrets_v2")) deleteEntry("mustwake_research_secrets_v2") } }
        setContent {
            val appearancePreferences = remember {
                getSharedPreferences("mustwake_appearance", MODE_PRIVATE)
            }
            var themeModeName by remember {
                mutableStateOf(
                    appearancePreferences.getString("theme_mode", MustWakeThemeMode.SYSTEM.name)
                        ?: MustWakeThemeMode.SYSTEM.name
                )
            }
            val themeMode = runCatching { MustWakeThemeMode.valueOf(themeModeName) }
                .getOrDefault(MustWakeThemeMode.SYSTEM)

            MustWakeAlarmTheme(themeMode = themeMode) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MustWakeAppContent(
                        themeMode = themeMode,
                        onThemeModeChange = { selected ->
                            themeModeName = selected.name
                            appearancePreferences.edit().putString("theme_mode", selected.name).apply()
                        }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.data?.let { callbackUri ->
            lifecycleScope.launch {
                val result = SupabaseAuthRepository.handleOAuthRedirect(this@MainActivity, callbackUri)
                if (!result.signedIn) {
                    Toast.makeText(this@MainActivity, result.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}

private enum class MainTab { HOME, PRACTICE, GAMES, HISTORY, SETTINGS }

@Composable
fun MustWakeAppContent(
    themeMode: MustWakeThemeMode,
    onThemeModeChange: (MustWakeThemeMode) -> Unit
) {
    val context = LocalContext.current
    val authSession by SupabaseAuthRepository.session.collectAsState()
    var authReady by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        SupabaseAuthRepository.restoreCachedSession(context)
        authReady = true
    }

    if (SupabaseAuthRepository.isConfigured && (!authReady || authSession == null)) {
        if (authReady) {
            MustWakeAuthScreen()
        } else {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        return
    }

    LaunchedEffect(authSession?.userId) {
        if (authSession != null) MustWakeCloudSyncScheduler.schedule(context)
    }

    val scope = rememberCoroutineScope()
    val database = remember { AlarmDatabase.getDatabase(context) }
    val dao = remember { database.alarmDao() }
    val practiceDao = remember { database.spiritualPracticeDao() }
    val availablePractices by practiceDao.observePractices().collectAsState(initial = emptyList())
    val alarms by dao.getAllAlarmsFlow().collectAsState(initial = emptyList())

    val lifecycleOwner = LocalLifecycleOwner.current
    var permissionSnapshot by remember { mutableStateOf(checkAllAlarmPermissions(context)) }
    var showPermissionScreen by remember { mutableStateOf(!permissionSnapshot.allCriticalGranted) }
    var isFirstLaunchOnboarding by remember { mutableStateOf(!permissionSnapshot.allCriticalGranted) }

    // Re-check permission state when returning from Android Settings. A pending
    // backup session must not remain stranded behind a stale first-launch snapshot.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissionSnapshot = checkAllAlarmPermissions(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // A due backup stage is already persisted. Recover it on a user-visible
    // app launch even if POST_NOTIFICATIONS was denied: Android permits a
    // foreground service to run without that runtime permission (its FGS
    // notification may be hidden from the notification drawer). Gating audio
    // recovery on notification permission could strand a due backup mission.
    LaunchedEffect(Unit) {
        val seedTime = System.currentTimeMillis()
        BuiltInPracticeCatalog.practices.forEach { practice ->
            val seeded = SpiritualPracticeEntity(
                id = practice.id.value,
                name = practice.name,
                displayText = practice.displayText,
                languageTag = practice.languageTag,
                origin = "BUILT_IN",
                countingMode = "VOICE",
                targetMode = "COUNT",
                repetitionTarget = 108,
                recognitionProfileId = "builtin:" + practice.id.value.removePrefix("builtin."),
                voiceRecognitionValidated = false,
                noDetectionTimeoutSeconds = 15,
                createdAtMillis = seedTime,
                updatedAtMillis = seedTime
            )
            practiceDao.insertBuiltInIfMissing(seeded)

            // Keep older installs aligned with the built-in voice-only catalog.
            val existing = practiceDao.getPractice(practice.id.value)
            if (existing != null && (
                existing.countingMode != "VOICE" ||
                    existing.recognitionProfileId.isNullOrBlank() ||
                    existing.voiceRecognitionValidated
            )) {
                practiceDao.updatePractice(
                    existing.copy(
                        countingMode = "VOICE",
                        recognitionProfileId = seeded.recognitionProfileId,
                        voiceRecognitionValidated = false,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
            }
        }
        // Reconcile persisted enabled alarms whenever the app becomes usable.
        // This repairs schedules that were lost while the process was stopped or
        // after an OEM restriction was lifted; scheduleAlarm is idempotent by alarm ID.
        withContext(Dispatchers.IO) {
            dao.getEnabledAlarms().forEach { alarm ->
                val scheduled = AlarmScheduler.scheduleAlarm(context, alarm)
                if (!scheduled) {
                    com.mustwake.alarm.diagnostics.MustWakeDiagnostics.record(
                        context,
                        level = "WARN",
                        category = "RECOVERY",
                        event = "startup_alarm_reconcile_not_scheduled",
                        details = "Exact-alarm access is unavailable; user action is required.",
                        alarmId = alarm.id
                    )
                }
            }
        }
        WakeVerificationStore.pendingBackupAlarmId(context)?.let { alarmId ->
            val backupIntent = Intent(context, AlarmRingingService::class.java).apply {
                action = AlarmRingingService.ACTION_START_BACKUP_ALARM
                putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            }
            runCatching { context.startForegroundService(backupIntent) }
                .onFailure { error ->
                    com.mustwake.alarm.diagnostics.MustWakeDiagnostics.record(
                        context,
                        level = "ERROR",
                        category = "WAKE_CHECK",
                        event = "backup_recovery_service_start_failed",
                        details = error.toString(),
                        alarmId = alarmId
                    )
                }
        }
    }

    var showDiagnostics by remember { mutableStateOf(false) }
    var showTestLab by remember { mutableStateOf(false) }
    var activeTab by remember { mutableStateOf(MainTab.HOME) }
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
        showTestLab -> {
            TestLabScreen(onBack = { showTestLab = false })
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
                    val protectionEnabled = context.getSharedPreferences(
                        "mustwake_preferences",
                        android.content.Context.MODE_PRIVATE
                    ).getBoolean("alarm_protection_enabled", true)
                    val activeVerification = savedAlarm.id != 0 &&
                        WakeVerificationStore.hasActiveSession(context, savedAlarm.id)
                    if (WakeProtectionPolicy.shouldBlockAlarmMutation(protectionEnabled, activeVerification)) {
                        Toast.makeText(
                            context,
                            "This alarm is protected until post-wake verification is complete.",
                            Toast.LENGTH_LONG
                        ).show()
                    } else scope.launch {
                        val insertedId = withContext(Dispatchers.IO) {
                            if (savedAlarm.id == 0) {
                                dao.insertAlarm(savedAlarm).toInt()
                            } else {
                                dao.updateAlarm(savedAlarm)
                                savedAlarm.id
                            }
                        }
                        withContext(Dispatchers.IO) {
                            if (savedAlarm.wakeMethod == "SPIRITUAL" && !savedAlarm.spiritualPracticeId.isNullOrBlank()) {
                                val practice = availablePractices.firstOrNull { it.id == savedAlarm.spiritualPracticeId }
                                practiceDao.saveAlarmSettings(
                                    AlarmPracticeSettingsEntity(
                                        alarmId = insertedId,
                                        practiceId = savedAlarm.spiritualPracticeId,
                                        targetMode = practice?.targetMode ?: "COUNT",
                                        repetitionTarget = practice?.repetitionTarget ?: 108,
                                        durationMillis = practice?.durationMillis,
                                        countVisible = practice?.countVisible ?: true,
                                        noDetectionTimeoutSeconds = savedAlarm.spiritualNoDetectionTimeoutSeconds,
                                        updatedAtMillis = System.currentTimeMillis()
                                    )
                                )
                            } else {
                                practiceDao.clearAlarmSettings(insertedId)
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
                availablePractices = availablePractices,
                onDelete = { alarmToDelete ->
                    val protectionEnabled = context.getSharedPreferences("mustwake_preferences", android.content.Context.MODE_PRIVATE)
                        .getBoolean("alarm_protection_enabled", true)
                    if (WakeProtectionPolicy.shouldBlockAlarmMutation(protectionEnabled, WakeVerificationStore.hasActiveSession(context, alarmToDelete.id))) {
                        Toast.makeText(
                            context,
                            "This alarm is protected until post-wake verification is complete.",
                            Toast.LENGTH_LONG
                        ).show()
                    } else {
                        scope.launch {
                            AlarmScheduler.cancelAlarm(context, alarmToDelete.id)
                            withContext(Dispatchers.IO) {
                                dao.deleteAlarm(alarmToDelete)
                                practiceDao.clearAlarmSettings(alarmToDelete.id)
                            }
                            isCreatingNew = false
                            editingAlarm = null
                        }
                    }
                }
            )
        }
        else -> {
            Scaffold(
                containerColor = MustWakePalette.Ivory,
                bottomBar = {
                    NavigationBar(
                        containerColor = MustWakePalette.CardCream,
                        tonalElevation = 0.dp
                    ) {
                        NavigationBarItem(
                            selected = activeTab == MainTab.HOME,
                            onClick = { activeTab = MainTab.HOME },
                            icon = { Icon(Icons.Default.Home, contentDescription = null) },
                            label = { Text("Home") },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MustWakePalette.Terracotta,
                                selectedTextColor = MustWakePalette.DeepTerracotta,
                                indicatorColor = MustWakePalette.SoftRose,
                                unselectedIconColor = MustWakePalette.MutedCocoa,
                                unselectedTextColor = MustWakePalette.MutedCocoa
                            )
                        )
                        NavigationBarItem(
                            selected = activeTab == MainTab.PRACTICE,
                            onClick = { activeTab = MainTab.PRACTICE },
                            icon = { Icon(Icons.Default.Spa, contentDescription = null) },
                            label = { Text("Practice") },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MustWakePalette.Terracotta,
                                selectedTextColor = MustWakePalette.DeepTerracotta,
                                indicatorColor = MustWakePalette.SoftRose,
                                unselectedIconColor = MustWakePalette.MutedCocoa,
                                unselectedTextColor = MustWakePalette.MutedCocoa
                            )
                        )
                        NavigationBarItem(
                            selected = activeTab == MainTab.GAMES,
                            onClick = { activeTab = MainTab.GAMES },
                            icon = { Icon(Icons.Default.SportsEsports, contentDescription = null) },
                            label = { Text("Games") },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MustWakePalette.Terracotta,
                                selectedTextColor = MustWakePalette.DeepTerracotta,
                                indicatorColor = MustWakePalette.SoftRose,
                                unselectedIconColor = MustWakePalette.MutedCocoa,
                                unselectedTextColor = MustWakePalette.MutedCocoa
                            )
                        )
                        NavigationBarItem(
                            selected = activeTab == MainTab.HISTORY,
                            onClick = { activeTab = MainTab.HISTORY },
                            icon = { Icon(Icons.Default.ShowChart, contentDescription = null) },
                            label = { Text("History") },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MustWakePalette.Terracotta,
                                selectedTextColor = MustWakePalette.DeepTerracotta,
                                indicatorColor = MustWakePalette.SoftRose,
                                unselectedIconColor = MustWakePalette.MutedCocoa,
                                unselectedTextColor = MustWakePalette.MutedCocoa
                            )
                        )
                        NavigationBarItem(
                            selected = activeTab == MainTab.SETTINGS,
                            onClick = { activeTab = MainTab.SETTINGS },
                            icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                            label = { Text("Settings") },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MustWakePalette.Terracotta,
                                selectedTextColor = MustWakePalette.DeepTerracotta,
                                indicatorColor = MustWakePalette.SoftRose,
                                unselectedIconColor = MustWakePalette.MutedCocoa,
                                unselectedTextColor = MustWakePalette.MutedCocoa
                            )
                        )
                    }
                }
            ) { navigationPadding ->
                Box(Modifier.fillMaxSize().padding(navigationPadding)) {
                    when (activeTab) {
                        MainTab.HOME -> HomeScreen(
                            alarms = alarms,
                            onOpenPermissionsClick = {
                                isFirstLaunchOnboarding = false
                                showPermissionScreen = true
                            },
                            onAddAlarmClick = { isCreatingNew = true },
                            onEditAlarmClick = { alarm -> editingAlarm = alarm },
                            onToggleAlarm = { alarm, enabled ->
                                val protectionEnabled = context.getSharedPreferences("mustwake_preferences", android.content.Context.MODE_PRIVATE)
                                    .getBoolean("alarm_protection_enabled", true)
                                if (!enabled && WakeProtectionPolicy.shouldBlockAlarmMutation(protectionEnabled, WakeVerificationStore.hasActiveSession(context, alarm.id))) {
                                    Toast.makeText(
                                        context,
                                        "It will only disable after all post-wake verification processes are completed.",
                                        Toast.LENGTH_LONG
                                    ).show()
                                } else scope.launch {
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
                                        AlarmScheduler.cancelAlarm(context, updated.id)
                                    }
                                }
                            },
                            onTestAlarmClick = { alarm -> triggerRingingService(alarm.id) }
                        )
                        MainTab.PRACTICE -> SpiritualPracticesScreen(
                            dao = practiceDao,
                            onBack = { activeTab = MainTab.HOME }
                        )
                        MainTab.GAMES -> GamesScreen()
                        MainTab.HISTORY -> WakeAnalyticsScreen(
                            onBack = { activeTab = MainTab.HOME }
                        )
                        MainTab.SETTINGS -> SettingsScreen(
                            themeMode = themeMode,
                            onThemeModeChange = onThemeModeChange,
                            onOpenPermissions = {
                                isFirstLaunchOnboarding = false
                                showPermissionScreen = true
                            },
                            onOpenTestLab = { showTestLab = true },
                            onOpenDiagnostics = { showDiagnostics = true },
                            onSignOut = { scope.launch { SupabaseAuthRepository.signOut(context) } }
                        )
                    }
                }
            }
        }
    }
}
