package com.mustwake.alarm.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout
import android.widget.TextView
import android.content.Intent
import android.widget.Button
import com.mustwake.alarm.AlarmRingingActivity
import com.mustwake.alarm.service.AlarmScheduler
import android.os.Handler
import android.os.Looper

/**
 * Best-effort, opt-in friction against ordinary uninstall flows while wake verification
 * is active. It never reads or stores screen content; event text is inspected in-memory
 * only for uninstall-related labels.
 *
 * Android can disable Accessibility, enter Safe Mode, or use other system paths, so this
 * is not equivalent to Device Owner uninstall blocking.
 */
class ActiveSessionProtectionService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var protectionView: FrameLayout? = null
    private var windowManager: WindowManager? = null

    private val sessionWatcher = object : Runnable {
        override fun run() {
            if (!WakeVerificationStore.hasAnyActiveSession(this@ActiveSessionProtectionService)) {
                removeProtectionView()
            }
            if (protectionView != null) handler.postDelayed(this, SESSION_POLL_MS)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) return

        // Ignore System UI (notification shade / Quick Settings) and all unrelated apps.
        // Only inspect Android package-installer and Settings screens for uninstall labels.
        val sourcePackage = event.packageName?.toString() ?: return
        if (sourcePackage !in UNINSTALL_SOURCE_PACKAGES) return

        if (!WakeVerificationStore.hasAnyActiveSession(this)) {
            removeProtectionView()
            return
        }

        val text = buildString {
            event.text.forEach { append(it).append(' ') }
            event.contentDescription?.let { append(it) }
        }.lowercase()

        val uninstallFlow = text.contains("uninstall") ||
            text.contains("remove app") ||
            text.contains("remove application") ||
            text.contains("uninstall updates")

        if (uninstallFlow) {
            performGlobalAction(GLOBAL_ACTION_BACK)
            showProtectionView()
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        removeProtectionView()
        super.onDestroy()
    }

    private fun showProtectionView() {
        if (protectionView != null || !WakeVerificationStore.hasAnyActiveSession(this)) return
        val manager = windowManager ?: return
        val panel = FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(12, 14, 18))
            isClickable = true
            isFocusable = true
            val content = android.widget.LinearLayout(this@ActiveSessionProtectionService).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(40, 48, 40, 48)
                val message = TextView(this@ActiveSessionProtectionService).apply {
                    text = "MUSTWAKE SESSION ACTIVE\n\nComplete your wake verification and press I'M AWAKE to release protection.\n\nUninstall attempts are being blocked while this session remains active."
                    setTextColor(Color.WHITE)
                    textSize = 20f
                    gravity = Gravity.CENTER
                }
                addView(message, android.widget.LinearLayout.LayoutParams(
                    android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
                ))
                val returnButton = Button(this@ActiveSessionProtectionService).apply {
                    text = "RETURN TO WAKE VERIFICATION"
                    setOnClickListener {
                        val alarmId = WakeVerificationStore.firstActiveSessionAlarmId(this@ActiveSessionProtectionService)
                        if (alarmId != null) {
                            startActivity(Intent(this@ActiveSessionProtectionService, AlarmRingingActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                                putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
                            })
                        }
                        removeProtectionView()
                    }
                }
                addView(returnButton, android.widget.LinearLayout.LayoutParams(
                    android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = 32 })
            }
            addView(
                content,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }
        runCatching {
            manager.addView(panel, params)
            protectionView = panel
            handler.postDelayed(sessionWatcher, SESSION_POLL_MS)
        }
    }

    private fun removeProtectionView() {
        val view = protectionView ?: return
        protectionView = null
        runCatching { windowManager?.removeView(view) }
        handler.removeCallbacks(sessionWatcher)
    }

    private companion object {
        const val SESSION_POLL_MS = 1_000L

        val UNINSTALL_SOURCE_PACKAGES = setOf(
            "com.android.settings",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.google.android.permissioncontroller"
        )
    }
}
