package com.ippceo.floattimer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import kotlin.math.abs

/** Foreground service that owns the draggable overlay window and drives the timer. */
class FloatingTimerService : Service() {

    companion object {
        const val ACTION_TOGGLE = "com.ippceo.floattimer.TOGGLE"
        const val ACTION_RESET = "com.ippceo.floattimer.RESET"
        const val ACTION_CLOSE = "com.ippceo.floattimer.CLOSE"
        private const val CHANNEL_ID = "floattimer_channel"
        private const val NOTIFY_ID = 1001
        private const val ALERT_ID = 1002
    }

    private val handler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var expanded = false
    private var lastSecond = -1L

    private var downRawX = 0f
    private var downRawY = 0f
    private var startX = 0
    private var startY = 0
    private var moved = false

    private val tick = object : Runnable {
        override fun run() {
            if (TimerStore.checkCompletion()) onTimerFinished()
            updateOverlay()
            updateNotificationIfNeeded()
            handler.postDelayed(this, 250)
        }
    }

    override fun onCreate() {
        super.onCreate()
        TimerStore.load(this)
        createNotificationChannel()
        startForeground(NOTIFY_ID, buildNotification())
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        addOverlay()
        handler.post(tick)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> TimerStore.toggle()
            ACTION_RESET -> TimerStore.reset()
            ACTION_CLOSE -> stopSelf()
        }
        updateOverlay()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /* ---------------- notification ---------------- */

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "FloatTimer 计时通知",
            NotificationManager.IMPORTANCE_LOW
        ).apply { description = "悬浮计时器运行状态与结束提醒" }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val toggleIntent = Intent(this, FloatingTimerService::class.java).setAction(ACTION_TOGGLE)
        val togglePending = PendingIntent.getService(
            this, 1, toggleIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        return builder
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("FloatTimer 悬浮计时器")
            .setContentText(TimerStore.snapshot().text)
            .setContentIntent(openApp)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "开始/暂停", togglePending)
            .build()
    }

    private fun updateNotificationIfNeeded() {
        val second = System.currentTimeMillis() / 1000
        if (second == lastSecond) return
        lastSecond = second
        getSystemService(NotificationManager::class.java).notify(NOTIFY_ID, buildNotification())
    }

    private fun showCompletionNotification() {
        if (!TimerStore.notifications) return
        val openApp = PendingIntent.getActivity(
            this, 2,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notification = builder
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("计时结束")
            .setContentText(if (TimerStore.mode == TimerMode.POMODORO) "进入下一阶段：${TimerStore.phase.label}" else "时间到，休息一下吧")
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(ALERT_ID, notification)
    }

    /* ---------------- overlay ---------------- */

    private fun addOverlay() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val view = LayoutInflater.from(this).inflate(R.layout.overlay, null)
        overlayView = view

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = TimerStore.overlayX
            y = TimerStore.overlayY
        }

        windowManager!!.addView(view, layoutParams)
        view.findViewById<View>(R.id.collapsedContainer).setOnClickListener { setExpanded(true) }
        attachTouch(view)
        bindOverlayButtons(view)
        updateOverlay()
    }

    private fun setExpanded(value: Boolean) {
        expanded = value
        overlayView?.findViewById<View>(R.id.collapsedContainer)?.visibility = if (value) View.GONE else View.VISIBLE
        overlayView?.findViewById<View>(R.id.expandedContainer)?.visibility = if (value) View.VISIBLE else View.GONE
    }

    private fun attachTouch(view: View) {
        view.setOnTouchListener { v, event ->
            val params = layoutParams ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    moved = false
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (!moved && abs(dx) + abs(dy) > 10) moved = true
                    if (moved) {
                        params.x = startX + dx
                        params.y = startY + dy
                        runCatching { windowManager?.updateViewLayout(v, params) }
                    }
                    moved
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) {
                        TimerStore.overlayX = params.x
                        TimerStore.overlayY = params.y
                        TimerStore.save()
                    }
                    moved
                }
                else -> false
            }
        }
    }

    private fun bindOverlayButtons(view: View) {
        view.findViewById<Button>(R.id.btnOToggle).setOnClickListener {
            TimerStore.toggle()
            updateOverlay()
        }
        view.findViewById<Button>(R.id.btnOReset).setOnClickListener {
            TimerStore.reset()
            updateOverlay()
        }
        view.findViewById<Button>(R.id.btnOLap).setOnClickListener {
            TimerStore.addLap()
            updateOverlay()
        }
        view.findViewById<Button>(R.id.btnOModeCountdown).setOnClickListener {
            TimerStore.switchMode(TimerMode.COUNTDOWN); updateOverlay()
        }
        view.findViewById<Button>(R.id.btnOModeStopwatch).setOnClickListener {
            TimerStore.switchMode(TimerMode.STOPWATCH); updateOverlay()
        }
        view.findViewById<Button>(R.id.btnOModePomodoro).setOnClickListener {
            TimerStore.switchMode(TimerMode.POMODORO); updateOverlay()
        }
        view.findViewById<Button>(R.id.btnOMinimize).setOnClickListener { setExpanded(false) }
        view.findViewById<Button>(R.id.btnOClose).setOnClickListener { stopSelf() }
    }

    private fun updateOverlay() {
        val view = overlayView ?: return
        val snapshot = TimerStore.snapshot()
        view.findViewById<TimerDialView>(R.id.dialCollapsed).update(
            snapshot.text, snapshot.progress, "", snapshot.finished, TimerStore.darkTheme
        )
        view.findViewById<TimerDialView>(R.id.dialExpanded).update(
            snapshot.text, snapshot.progress, snapshot.sub, snapshot.finished, TimerStore.darkTheme
        )
        view.findViewById<Button>(R.id.btnOToggle).text = if (snapshot.running) "暂停" else "开始"
        view.findViewById<Button>(R.id.btnOLap).visibility =
            if (TimerStore.mode == TimerMode.STOPWATCH) View.VISIBLE else View.GONE
    }

    /* ---------------- alerts ---------------- */

    private fun onTimerFinished() {
        playChime()
        vibrate()
        showCompletionNotification()
    }

    private fun playChime() {
        if (!TimerStore.sound) return
        runCatching {
            val generator = ToneGenerator(AudioManager.STREAM_ALARM, 80)
            Thread {
                repeat(3) {
                    runCatching {
                        generator.startTone(ToneGenerator.TONE_PROP_BEEP, 180)
                        Thread.sleep(260)
                    }
                }
                runCatching { generator.release() }
            }.start()
        }
    }

    private fun vibrate() {
        if (!TimerStore.vibration) return
        val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        val pattern = longArrayOf(0, 300, 150, 300)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(pattern, -1)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        overlayView?.let { view ->
            runCatching { windowManager?.removeView(view) }
        }
        overlayView = null
        windowManager = null
        super.onDestroy()
    }
}
