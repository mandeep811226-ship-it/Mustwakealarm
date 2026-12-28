package com.mustwake.alarm.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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

        fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
        fun rounded(color: Int, radius: Int): GradientDrawable =
            GradientDrawable().apply {
                setColor(color)
                cornerRadius = dp(radius).toFloat()
            }

        val panel = FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(8, 11, 18))
            isClickable = true
            isFocusable = true
        }

        val card = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(28), dp(24), dp(24))
            background = rounded(Color.rgb(22, 28, 40), 28)
            elevation = dp(18).toFloat()
        }

        val iconTile = FrameLayout(this).apply {
            background = rounded(Color.rgb(38, 57, 83), 22)
        }
        val shield = TextView(this).apply {
            text = "◆"
            textSize = 38f
            setTextColor(Color.rgb(112, 190, 255))
            gravity = Gravity.CENTER
        }
        iconTile.addView(shield, FrameLayout.LayoutParams(dp(76), dp(76)))

        val status = TextView(this).apply {
            text = "  WAKE SESSION ACTIVE  "
            textSize = 11f
            letterSpacing = 0.08f
            setTextColor(Color.rgb(139, 220, 184))
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            background = rounded(Color.rgb(29, 65, 57), 50)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }

        val title = TextView(this).apply {
            text = "Stay awake.\nFinish your verification."
            textSize = 25f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            gravity = Gravity.CENTER
            setLineSpacing(dp(3).toFloat(), 1f)
        }

        val body = TextView(this).apply {
            text = "Your wake-up session is still running. Return to MustWake and press I'M AWAKE when you're fully up."
            textSize = 15f
            setTextColor(Color.rgb(190, 199, 213))
            gravity = Gravity.CENTER
            setLineSpacing(dp(4).toFloat(), 1f)
        }

        val note = TextView(this).apply {
            text = "UNINSTALL PROTECTION IS ACTIVE"
            textSize = 11f
            letterSpacing = 0.04f
            setTextColor(Color.rgb(255, 199, 120))
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            background = rounded(Color.rgb(62, 49, 34), 12)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }

        val returnButton = Button(this).apply {
            text = "RETURN TO WAKE VERIFICATION"
            textSize = 13f
            isAllCaps = true
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.rgb(12, 23, 38))
            background = rounded(Color.rgb(125, 195, 255), 16)
            setPadding(dp(12), dp(8), dp(12), dp(8))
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

        fun addSpaced(view: android.view.View, top: Int, bottom: Int = 0) {
            card.addView(view, android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(top)
                bottomMargin = dp(bottom)
            })
        }

        card.addView(iconTile, android.widget.LinearLayout.LayoutParams(dp(76), dp(76)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(20)
        })
        addSpaced(status, 0, 22)
        addSpaced(title, 0, 14)
        addSpaced(body, 0, 22)
        addSpaced(note, 0, 22)
        addSpaced(returnButton, 0)

        val cardHolder = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        ).apply {
            leftMargin = dp(22)
            rightMargin = dp(22)
        }
        panel.addView(card, cardHolder)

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
