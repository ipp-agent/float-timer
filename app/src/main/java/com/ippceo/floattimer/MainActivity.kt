package com.ippceo.floattimer

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (TimerStore.checkCompletion()) {
                playChime()
                Toast.makeText(this@MainActivity, "计时结束", Toast.LENGTH_SHORT).show()
            }
            refreshUi()
            handler.postDelayed(this, 250)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        TimerStore.load(this)
        setTheme(if (TimerStore.darkTheme) R.style.Theme_FloatTimer_Dark else R.style.Theme_FloatTimer)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }

        bindViews()
        refreshUi()
        handler.post(tick)
    }

    override fun onResume() {
        super.onResume()
        updatePermissionUi()
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        super.onDestroy()
    }

    private fun bindViews() {
        findViewById<Button>(R.id.btnPermission).setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }

        findViewById<Button>(R.id.btnToggle).setOnClickListener { TimerStore.toggle(); refreshUi() }
        findViewById<Button>(R.id.btnReset).setOnClickListener { TimerStore.reset(); refreshUi() }
        findViewById<Button>(R.id.btnLap).setOnClickListener { TimerStore.addLap(); refreshUi() }

        findViewById<Button>(R.id.btnModeCountdown).setOnClickListener { TimerStore.switchMode(TimerMode.COUNTDOWN); refreshUi() }
        findViewById<Button>(R.id.btnModeStopwatch).setOnClickListener { TimerStore.switchMode(TimerMode.STOPWATCH); refreshUi() }
        findViewById<Button>(R.id.btnModePomodoro).setOnClickListener { TimerStore.switchMode(TimerMode.POMODORO); refreshUi() }

        bindSwitch(R.id.swSound) { TimerStore.sound = it }
        bindSwitch(R.id.swVibration) { TimerStore.vibration = it }
        bindSwitch(R.id.swNotifications) { TimerStore.notifications = it }
        bindSwitch(R.id.swAutoStart) { TimerStore.autoStart = it }
        bindSwitch(R.id.swDark) {
            TimerStore.darkTheme = it
            TimerStore.save()
            recreate()
        }

        findViewById<Button>(R.id.btnApplyCountdown).setOnClickListener {
            val mins = parseInt(findViewById<EditText>(R.id.etCountdown).text.toString(), 25, 1, 180)
            TimerStore.countdownMinutes = mins
            if (TimerStore.mode == TimerMode.COUNTDOWN) TimerStore.reset()
            TimerStore.save()
            refreshUi()
            Toast.makeText(this, "倒计时已设为 $mins 分钟", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnApplyPomo).setOnClickListener {
            val work = parseInt(findViewById<EditText>(R.id.etPomoWork).text.toString(), 25, 1, 180)
            val short = parseInt(findViewById<EditText>(R.id.etPomoShort).text.toString(), 5, 1, 60)
            val long = parseInt(findViewById<EditText>(R.id.etPomoLong).text.toString(), 15, 1, 60)
            TimerStore.phaseMinutes[PomodoroPhase.WORK] = work
            TimerStore.phaseMinutes[PomodoroPhase.SHORT] = short
            TimerStore.phaseMinutes[PomodoroPhase.LONG] = long
            if (TimerStore.mode == TimerMode.POMODORO) TimerStore.reset()
            TimerStore.save()
            refreshUi()
            Toast.makeText(this, "番茄钟：$work / $short / $long", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnStartOverlay).setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "请先授予悬浮窗权限", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val intent = Intent(this, FloatingTimerService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent)
            else startService(intent)
            Toast.makeText(this, "悬浮窗已启动", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnStopOverlay).setOnClickListener {
            stopService(Intent(this, FloatingTimerService::class.java))
            Toast.makeText(this, "悬浮窗已关闭", Toast.LENGTH_SHORT).show()
        }
    }

    private fun bindSwitch(id: Int, onChange: (Boolean) -> Unit) {
        val switch = findViewById<Switch>(id)
        switch.isChecked = when (id) {
            R.id.swSound -> TimerStore.sound
            R.id.swVibration -> TimerStore.vibration
            R.id.swNotifications -> TimerStore.notifications
            R.id.swAutoStart -> TimerStore.autoStart
            R.id.swDark -> TimerStore.darkTheme
            else -> false
        }
        switch.setOnCheckedChangeListener { _, checked ->
            onChange(checked)
            TimerStore.save()
        }
    }

    private fun refreshUi() {
        val snapshot = TimerStore.snapshot()
        findViewById<TimerDialView>(R.id.dialMain).update(
            snapshot.text, snapshot.progress, snapshot.sub, snapshot.finished, TimerStore.darkTheme
        )
        findViewById<Button>(R.id.btnToggle).text = if (snapshot.running) "暂停" else "开始"
        findViewById<Button>(R.id.btnLap).isEnabled = TimerStore.mode == TimerMode.STOPWATCH

        val selected = Color.parseColor("#6C8CFF")
        val normal = Color.parseColor("#33384C")
        listOf(R.id.btnModeCountdown to TimerMode.COUNTDOWN,
               R.id.btnModeStopwatch to TimerMode.STOPWATCH,
               R.id.btnModePomodoro to TimerMode.POMODORO).forEach { (id, mode) ->
            findViewById<Button>(id).setBackgroundColor(if (TimerStore.mode == mode) selected else normal)
        }

        findViewById<TextView>(R.id.tvStatus).text =
            if (Settings.canDrawOverlays(this)) "✓ 悬浮窗权限已授予" else "✗ 需要悬浮窗权限才能显示浮窗"
        findViewById<TextView>(R.id.tvStatus).setTextColor(
            Color.parseColor(if (Settings.canDrawOverlays(this)) "#4CAF7D" else "#FF7A90")
        )
    }

    private fun updatePermissionUi() {
        findViewById<View>(R.id.btnPermission).visibility =
            if (Settings.canDrawOverlays(this)) View.GONE else View.VISIBLE
        findViewById<EditText>(R.id.etCountdown).setText(TimerStore.countdownMinutes.toString())
        findViewById<EditText>(R.id.etPomoWork).setText((TimerStore.phaseMinutes[PomodoroPhase.WORK] ?: 25).toString())
        findViewById<EditText>(R.id.etPomoShort).setText((TimerStore.phaseMinutes[PomodoroPhase.SHORT] ?: 5).toString())
        findViewById<EditText>(R.id.etPomoLong).setText((TimerStore.phaseMinutes[PomodoroPhase.LONG] ?: 15).toString())
    }

    private fun parseInt(value: String, fallback: Int, min: Int, max: Int): Int =
        (value.toIntOrNull() ?: fallback).coerceIn(min, max)

    private fun playChime() {
        if (!TimerStore.sound) return
        runCatching {
            val generator = ToneGenerator(AudioManager.STREAM_ALARM, 80)
            Thread {
                repeat(2) {
                    runCatching {
                        generator.startTone(ToneGenerator.TONE_PROP_BEEP, 150)
                        Thread.sleep(220)
                    }
                }
                runCatching { generator.release() }
            }.start()
        }
    }
}
