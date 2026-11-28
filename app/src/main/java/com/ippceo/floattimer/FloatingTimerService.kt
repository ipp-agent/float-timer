package com.ippceo.floattimer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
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
import android.widget.ProgressBar
import android.widget.TextView
import kotlin.math.abs

/** Foreground service that owns the draggable overlay window and drives the timer. */
class FloatingTimerService : Service() {

    companion object {
        const val ACTION_TOGGLE = "com.ippceo.floattimer.TOGGLE"
        const val ACTION_RESET = "com.ippceo.floattimer.RESET"
        const val ACTION_ADD_MINUTE = "com.ippceo.floattimer.ADD_MINUTE"
        const val ACTION_CLOSE = "com.ippceo.floattimer.CLOSE"
        private const val CHANNEL_ID = "floattimer_channel"
        private const val ALERT_CHANNEL_ID = "floattimer_alert"
        private const val NOTIFY_ID = 1001
        private const val ALERT_ID = 1002
    }

    private val handler = Handler(Looper.getMainLooper())
    private val accentColor = Color.parseColor("#6C8CFF")
    private val warnColor = Color.parseColor("#FF7A90")
    private val textColor = Color.parseColor("#F4F5FA")
    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var expanded = false
    private var lastSecond = -1L
    private var themedDark: Boolean? = null

    private val mutedDark = Color.parseColor("#969DB4")
    private val mutedLight = Color.parseColor("#6C748C")
    private val lightText = Color.parseColor("#1C2233")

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
        createNotificationChannels()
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
            ACTION_ADD_MINUTE -> TimerStore.adjustMinutes(1)
            ACTION_CLOSE -> stopSelf()
        }
        updateOverlay()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /* ---------------- notification ---------------- */

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "FloatTimer 运行状态", NotificationManager.IMPORTANCE_LOW)
                .apply {
                    description = "悬浮计时器的常驻运行状态"
                    setShowBadge(false)
                }
        )
        manager.createNotificationChannel(
            NotificationChannel(ALERT_CHANNEL_ID, "计时结束提醒", NotificationManager.IMPORTANCE_HIGH)
                .apply {
                    description = "倒计时或番茄钟结束时的桌面提醒"
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(true)
                }
        )
    }

    private fun servicePending(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getService(
            this, requestCode,
            Intent(this, FloatingTimerService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val snapshot = TimerStore.snapshot()
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        builder
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("FloatTimer · ${TimerStore.mode.label}")
            .setContentText("${snapshot.text} · ${snapshot.sub}")
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(android.R.drawable.ic_media_pause, "开始/暂停", servicePending(ACTION_TOGGLE, 1))
            .addAction(android.R.drawable.ic_menu_revert, "重置", servicePending(ACTION_RESET, 2))

        if (TimerStore.mode != TimerMode.STOPWATCH) {
            builder.setProgress(100, (snapshot.progress * 100).toInt().coerceIn(0, 100), false)
            builder.addAction(android.R.drawable.ic_input_add, "+1 分钟", servicePending(ACTION_ADD_MINUTE, 3))
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            @Suppress("DEPRECATION")
            builder.setPriority(Notification.PRIORITY_LOW)
        }
        return builder.build()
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
            this, 4,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, ALERT_CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val message = TimerStore.completionMessage()
        builder
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(message.title)
            .setContentText(message.text)
            .setContentIntent(openApp)
            .setCategory(Notification.CATEGORY_ALARM)
            .setAutoCancel(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setTimeoutAfter(60_000L)
        } else {
            @Suppress("DEPRECATION")
            builder.setPriority(Notification.PRIORITY_HIGH)
        }
        getSystemService(NotificationManager::class.java).notify(ALERT_ID, builder.build())
    }

    /* ---------------- overlay ---------------- */

    private fun addOverlay() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val view = LayoutInflater.from(this).inflate(R.layout.overlay, null)
        overlayView = view
        view.alpha = TimerStore.overlayAlpha.coerceIn(0, 100) / 100f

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
        view.post { clampIntoBounds(view) }
    }

    private fun setExpanded(value: Boolean) {
        expanded = value
        val view = overlayView ?: return
        view.findViewById<View>(R.id.collapsedContainer).visibility = if (value) View.GONE else View.VISIBLE
        view.findViewById<View>(R.id.expandedContainer).visibility = if (value) View.VISIBLE else View.GONE
        view.post {
            if (value) clampIntoBounds(view) else snapToEdge(view)
        }
    }

    private fun attachTouch(view: View) {
        val listener = View.OnTouchListener { _, event ->
            val root = overlayView ?: return@OnTouchListener false
            val params = layoutParams ?: return@OnTouchListener false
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
                        runCatching { windowManager?.updateViewLayout(root, params) }
                    }
                    moved
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) snapToEdge(root)
                    moved
                }
                else -> false
            }
        }
        view.setOnTouchListener(listener)
        // collapsedContainer 是可点击的，必须单独挂触摸监听，否则拖动事件会被点击消费
        view.findViewById<View>(R.id.collapsedContainer).setOnTouchListener(listener)
        view.findViewById<View>(R.id.expandedContainer).setOnTouchListener(listener)
    }

    /** Stick the window to the nearest horizontal edge and keep it fully on screen. */
    private fun snapToEdge(view: View) {
        val params = layoutParams ?: return
        val metrics = resources.displayMetrics
        val width = view.width.takeIf { it > 0 } ?: return
        val height = view.height.takeIf { it > 0 } ?: return
        val maxX = (metrics.widthPixels - width).coerceAtLeast(0)
        val maxY = (metrics.heightPixels - height).coerceAtLeast(0)
        params.x = if (params.x + width / 2 < metrics.widthPixels / 2) 0 else maxX
        params.y = params.y.coerceIn(0, maxY)
        runCatching { windowManager?.updateViewLayout(view, params) }
        savePosition(params.x, params.y)
    }

    private fun clampIntoBounds(view: View) {
        val params = layoutParams ?: return
        val metrics = resources.displayMetrics
        val width = view.width.takeIf { it > 0 } ?: return
        val height = view.height.takeIf { it > 0 } ?: return
        val newX = params.x.coerceIn(0, (metrics.widthPixels - width).coerceAtLeast(0))
        val newY = params.y.coerceIn(0, (metrics.heightPixels - height).coerceAtLeast(0))
        if (newX != params.x || newY != params.y) {
            params.x = newX
            params.y = newY
            runCatching { windowManager?.updateViewLayout(view, params) }
            savePosition(newX, newY)
        }
    }

    private fun savePosition(x: Int, y: Int) {
        TimerStore.overlayX = x
        TimerStore.overlayY = y
        TimerStore.save()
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
        view.findViewById<Button>(R.id.btnOMinus).setOnClickListener {
            TimerStore.adjustMinutes(-1)
            updateOverlay()
        }
        view.findViewById<Button>(R.id.btnOPlus).setOnClickListener {
            TimerStore.adjustMinutes(1)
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
        val dark = TimerStore.darkTheme
        view.alpha = TimerStore.overlayAlpha.coerceIn(0, 100) / 100f
        applyOverlayTheme(view, dark)
        val snapshot = TimerStore.snapshot()
        val timeColor = when {
            snapshot.finished -> warnColor
            snapshot.running -> accentColor
            else -> if (dark) textColor else lightText
        }
        view.findViewById<TextView>(R.id.tvCollapsedTime).apply {
            text = snapshot.text
            setTextColor(timeColor)
        }
        view.findViewById<TextView>(R.id.tvExpandedTime).apply {
            text = snapshot.text
            setTextColor(timeColor)
        }
        view.findViewById<TextView>(R.id.tvExpandedSub).text = snapshot.sub
        view.findViewById<ProgressBar>(R.id.pbExpanded).apply {
            progress = (snapshot.progress * 100).toInt().coerceIn(0, 100)
            visibility = if (TimerStore.mode == TimerMode.STOPWATCH) View.GONE else View.VISIBLE
        }
        view.findViewById<Button>(R.id.btnOToggle).text = if (snapshot.running) "暂停" else "开始"
        view.findViewById<Button>(R.id.btnOLap).visibility =
            if (TimerStore.mode == TimerMode.STOPWATCH) View.VISIBLE else View.GONE
        val canAdjust = TimerStore.mode != TimerMode.STOPWATCH
        view.findViewById<Button>(R.id.btnOMinus).visibility = if (canAdjust) View.VISIBLE else View.GONE
        view.findViewById<Button>(R.id.btnOPlus).visibility = if (canAdjust) View.VISIBLE else View.GONE
        styleOverlayModeButtons(view, dark)
    }

    /** 悬浮窗跟随深色 / 浅色主题，切换主题后无需重启浮窗即可生效。 */
    private fun applyOverlayTheme(view: View, dark: Boolean) {
        if (themedDark == dark) return
        themedDark = dark
        val background = if (dark) R.drawable.overlay_bg else R.drawable.overlay_bg_light
        view.findViewById<View>(R.id.collapsedContainer).setBackgroundResource(background)
        view.findViewById<View>(R.id.expandedContainer).setBackgroundResource(background)
        view.findViewById<TextView>(R.id.dragHandle)
            .setTextColor(if (dark) accentColor else Color.parseColor("#4F6EF0"))
        view.findViewById<TextView>(R.id.tvExpandedSub)
            .setTextColor(if (dark) mutedDark else mutedLight)
        val normalBackground = normalButtonColor(dark)
        val normalText = normalButtonTextColor(dark)
        listOf(
            R.id.btnOToggle, R.id.btnOReset, R.id.btnOLap, R.id.btnOMinus,
            R.id.btnOPlus, R.id.btnOMinimize, R.id.btnOClose
        ).forEach { id ->
            view.findViewById<Button>(id).apply {
                setBackgroundColor(normalBackground)
                setTextColor(normalText)
            }
        }
        view.findViewById<ProgressBar>(R.id.pbExpanded).progressBackgroundTintList =
            ColorStateList.valueOf(if (dark) 0x33FFFFFF else 0x22000000)
        // 主题变化后强制重新计算模式按钮高亮色
        listOf(R.id.btnOModeCountdown, R.id.btnOModeStopwatch, R.id.btnOModePomodoro)
            .forEach { view.findViewById<Button>(it).tag = null }
    }

    /** 当前模式的标签按钮用强调色高亮，其余使用主题底色。 */
    private fun styleOverlayModeButtons(view: View, dark: Boolean) {
        val accent = if (dark) accentColor else Color.parseColor("#4F6EF0")
        val normalBackground = normalButtonColor(dark)
        val normalText = normalButtonTextColor(dark)
        listOf(
            R.id.btnOModeCountdown to TimerMode.COUNTDOWN,
            R.id.btnOModeStopwatch to TimerMode.STOPWATCH,
            R.id.btnOModePomodoro to TimerMode.POMODORO
        ).forEach { (id, mode) ->
            val active = TimerStore.mode == mode
            view.findViewById<Button>(id).apply {
                if (tag != active) {
                    tag = active
                    setBackgroundColor(if (active) accent else normalBackground)
                    setTextColor(if (active) Color.WHITE else normalText)
                }
            }
        }
    }

    private fun normalButtonColor(dark: Boolean): Int =
        if (dark) Color.parseColor("#2A2F42") else Color.parseColor("#E4E7F2")

    private fun normalButtonTextColor(dark: Boolean): Int =
        if (dark) Color.parseColor("#E4E7F2") else Color.parseColor("#2A3147")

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
