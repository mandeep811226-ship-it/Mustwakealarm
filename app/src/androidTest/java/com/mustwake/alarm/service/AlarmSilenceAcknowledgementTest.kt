package com.mustwake.alarm.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mustwake.alarm.service.AlarmScheduler
import com.mustwake.alarm.service.AlarmRingingService
import com.mustwake.alarm.spiritual.session.PracticeSessionManager
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AlarmSilenceAcknowledgementTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun listeningRequestForNonActiveAlarmReturnsNegativeAcknowledgement() {
        context.stopService(Intent(context, AlarmRingingService::class.java))
        val latch = CountDownLatch(1)
        val acknowledgedSilence = AtomicBoolean(true)
        val sessionId = "instrumentation-stale-session"
        val alarmId = 987_654
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.getStringExtra(PracticeSessionManager.EXTRA_SESSION_ID) == sessionId) {
                    acknowledgedSilence.set(intent.getBooleanExtra(AlarmRingingService.EXTRA_ACK_SUCCESS, false))
                    latch.countDown()
                }
            }
        }
        val action = AlarmRingingService.ACTION_SPIRITUAL_ALARM_SILENCED_ACK
        ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            context.startService(Intent(context, AlarmRingingService::class.java).apply {
                this.action = AlarmRingingService.ACTION_SPIRITUAL_LISTENING_STARTED
                putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
                putExtra(PracticeSessionManager.EXTRA_SESSION_ID, sessionId)
            })
            assertTrue("Service did not acknowledge the listening request", latch.await(5, TimeUnit.SECONDS))
            assertFalse("A stale alarm ID must never be reported as silenced", acknowledgedSilence.get())
        } finally {
            runCatching { context.unregisterReceiver(receiver) }
            context.stopService(Intent(context, AlarmRingingService::class.java))
        }
    }
}
