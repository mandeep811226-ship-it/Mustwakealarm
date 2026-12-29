package com.mustwake.alarm.spiritual.session

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.mustwake.alarm.data.AlarmDatabase
import com.mustwake.alarm.service.AlarmRingingService
import com.mustwake.alarm.service.AlarmScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class PracticeNoDetectionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != PracticeSessionManager.ACTION_NO_DETECTION_DEADLINE) return
        val sessionId = intent.getStringExtra(PracticeSessionManager.EXTRA_SESSION_ID) ?: return
        val alarmId = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, -1)
        if (alarmId <= 0) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val dao = AlarmDatabase.getDatabase(context).spiritualPracticeDao()
                val session = dao.getSession(sessionId) ?: return@launch
                if (session.alarmId != alarmId || session.state !in setOf("LISTENING", "PAUSED")) return@launch
                if (session.noDetectionDeadlineAtMillis == null ||
                    session.noDetectionDeadlineAtMillis > System.currentTimeMillis()
                ) return@launch
                val claimed = dao.claimNoDetectionRering(sessionId, System.currentTimeMillis())
                if (claimed != 1) return@launch
                val serviceIntent = Intent(context, AlarmRingingService::class.java).apply {
                    action = AlarmRingingService.ACTION_SPIRITUAL_NO_DETECTION_RERING
                    putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
                    putExtra(PracticeSessionManager.EXTRA_SESSION_ID, sessionId)
                }
                context.startForegroundService(serviceIntent)
            } finally {
                pending.finish()
            }
        }
    }
}
