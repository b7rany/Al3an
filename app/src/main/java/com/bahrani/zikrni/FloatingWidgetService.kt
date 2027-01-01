package com.bahrani.zikrni

import android.app.Notification
import android.app.NotificationChannel
import android.app.PendingIntent
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView

class FloatingWidgetService : Service() {
    companion object {
        const val ACTION_START = "com.bahrani.zikrni.START"
        const val ACTION_STOP = "com.bahrani.zikrni.STOP"
        const val EXTRA_TEXT = "zikr_text"
        const val EXTRA_DURATION = "duration_seconds"
        const val EXTRA_INTERVAL = "interval_minutes"
        private const val CHANNEL_ID = "zikrni_running"
        private const val NOTIFICATION_ID = 1001
    }

    private val handler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var floatingView: View? = null
    private var params: WindowManager.LayoutParams? = null
    private var toneGenerator: ToneGenerator? = null
    private var zikrText = "أستغفر الله العظيم وأتوب إليه"
    private var durationMs = 5_000L
    private var intervalMs = 10 * 60_000L
    private var visible = false
    private var stopped = false

    private val showTask: Runnable = object : Runnable {
        override fun run() {
            if (stopped) return
            showFloatingView()
            handler.postDelayed(hideTask, durationMs)
        }
    }
    private val finishTask: Runnable = Runnable {
        hideFloatingView()
        if (!stopped) handler.postDelayed(showTask, intervalMs)
    }
    private val hideTask: Runnable = Runnable {
        floatingView?.findViewById<TextView>(R.id.tvZikr)?.text = getString(R.string.reminder_end)
        handler.postDelayed(finishTask, 900L)
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        toneGenerator = try {
            ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70)
        } catch (_: Exception) {
            null
        }
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopped = true
            handler.removeCallbacksAndMessages(null)
            hideFloatingView()
            stopForeground(true)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_START) {
            durationMs = intent.getIntExtra(EXTRA_DURATION, 5).coerceIn(1, 3600) * 1000L
            intervalMs = intent.getIntExtra(EXTRA_INTERVAL, 10).coerceIn(1, 1440) * 60_000L
            stopped = false
            startForeground(NOTIFICATION_ID, buildNotification())
            handler.removeCallbacks(showTask)
            handler.removeCallbacks(hideTask)
            handler.removeCallbacks(finishTask)
            showFloatingView()
            handler.postDelayed(hideTask, durationMs)
        }
        return START_NOT_STICKY
    }

    private fun showFloatingView() {
        if (visible || !android.provider.Settings.canDrawOverlays(this)) return
        zikrText = nextZikrFromFile()
        val view = LayoutInflater.from(this).inflate(R.layout.floating_widget, null)
        view.findViewById<TextView>(R.id.tvZikr).text = zikrText
        val windowType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE

        val layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            x = (20 * resources.displayMetrics.density).toInt()
            y = 0
        }

        enableDragging(view, layoutParams)
        try {
            windowManager?.addView(view, layoutParams)
            floatingView = view
            params = layoutParams
            visible = true
            playAppearanceTone()
        } catch (_: Exception) {
            visible = false
        }
    }


    private fun nextZikrFromFile(): String {
        val safeLines = try {
            assets.open("adhkar.txt").bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.map { it.trim() }
                    .filter { it.isNotEmpty() && !it.startsWith("#") }
                    .filter { isSuitableDhikrLine(it) }
                    .toList()
            }
        } catch (_: Exception) {
            emptyList()
        }
        if (safeLines.isEmpty()) return "أستغفر الله العظيم وأتوب إليه"
        val prefs = getSharedPreferences("zikrni_settings", MODE_PRIVATE)
        val index = prefs.getInt("adhkar_index", 0).mod(safeLines.size)
        prefs.edit().putInt("adhkar_index", (index + 1) % safeLines.size).apply()
        return safeLines[index]
    }

    private fun isSuitableDhikrLine(line: String): Boolean {
        val normalized = line.replace("ـ", "").lowercase()
        val disallowedTerms = listOf(
            "لعن", "الروافض", "الشيعه", "الشيعة", "الحوث", "المتحوث",
            "الزنابيل", "يسب الصحابه", "يسب الصحابة", "يطعن بعرض",
            "يقاتل اهل السنه", "يقاتل أهل السنة"
        )
        return disallowedTerms.none { normalized.contains(it) }
    }

    private fun playAppearanceTone() {
        try {
            toneGenerator?.startTone(ToneGenerator.TONE_PROP_ACK, 180)
        } catch (_: Exception) {
            // Audio is optional; the floating reminder remains available if tone playback fails.
        }
    }

    private fun enableDragging(view: View, layoutParams: WindowManager.LayoutParams) {
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = layoutParams.x
                    startY = layoutParams.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    layoutParams.x = startX - (event.rawX - touchX).toInt()
                    layoutParams.y = startY + (event.rawY - touchY).toInt()
                    try { windowManager?.updateViewLayout(view, layoutParams) } catch (_: Exception) {}
                    true
                }
                else -> false
            }
        }
    }

    private fun hideFloatingView() {
        val view = floatingView ?: return
        try { windowManager?.removeView(view) } catch (_: Exception) {}
        floatingView = null
        visible = false
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, getString(R.string.channel_name),
                NotificationManager.IMPORTANCE_LOW).apply {
                description = getString(R.string.channel_description)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, FloatingWidgetService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return builder.setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(openIntent)
            .addAction(R.drawable.ic_notification, "إيقاف", stopIntent)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        stopped = true
        handler.removeCallbacksAndMessages(null)
        hideFloatingView()
        toneGenerator?.release()
        toneGenerator = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
