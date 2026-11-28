package com.ippceo.floattimer

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (TimerStore.checkCompletion()) {
                playChime()
                Toast.makeText(this@MainActivity, TimerStore.completionMessage().title, Toast.LENGTH_SHORT).show()
            }
            refreshUi()
            handler.postDelayed(this, 250)
        }
    }

    private val countdownPresets = linkedMapOf(
        R.id.btnPreset1 to 1,
        R.id.btnPreset5 to 5,
        R.id.btnPreset10 to 10,
        R.id.btnPreset15 to 15,
        R.id.btnPreset25 to 25,
        R.id.btnPreset30 to 30,
        R.id.btnPreset60 to 60
    )

    private val repeatOptions = linkedMapOf(
        R.id.btnRepeatOnce to 1,
        R.id.btnRepeat3 to 3,
        R.id.btnRepeat5 to 5,
        R.id.btnRepeatLoop to 0
    )

    /** 浮窗边框跑马灯可选颜色（与 TimerStore 默认色 #3AD6FF 保持一致，索引 1）。 */
    private val marqueeColors = intArrayOf(
        Color.parseColor("#6C8CFF"),
        Color.parseColor("#3AD6FF"),
        Color.parseColor("#39D98A"),
        Color.parseColor("#FFD23F"),
        Color.parseColor("#FF7A90"),
        Color.parseColor("#B07CFF")
    )
    private val swatchIds = listOf(
        R.id.swatch1, R.id.swatch2, R.id.swatch3,
        R.id.swatch4, R.id.swatch5, R.id.swatch6
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        TimerStore.load(this)
        setTheme(if (TimerStore.darkTheme) R.style.Theme_FloatTimer_Dark else R.style.Theme_FloatTimer)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        applyEdgeToEdgeInsets()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }

        bindViews()
        refreshUi()
        findViewById<View>(R.id.rootScroll).requestFocus()
        handler.post(tick)
    }

    override fun onResume() {
        super.onResume()
        updatePermissionUi()
        // 回到应用时不要把焦点留在时长输入框上，避免自动弹出输入法
        findViewById<View>(R.id.rootScroll).requestFocus()
    }

    override fun onPause() {
        clearInputFocus()
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        super.onDestroy()
    }

    /** Android 15 起 targetSdk 35 默认强制全屏，手动处理系统栏与输入法 insets。 */
    private fun applyEdgeToEdgeInsets() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        window.setDecorFitsSystemWindows(false)
        val root = findViewById<View>(R.id.rootScroll)
        root.setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(
                WindowInsets.Type.systemBars() or WindowInsets.Type.ime()
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        root.requestApplyInsets()
    }

    private fun clearInputFocus() {
        currentFocus?.clearFocus()
        hideKeyboard()
    }

    private fun hideKeyboard() {
        val imm = getSystemService(InputMethodManager::class.java) ?: return
        imm.hideSoftInputFromWindow(window.decorView.windowToken, 0)
    }

    private fun bindViews() {
        findViewById<Button>(R.id.btnPermission).setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }

        findViewById<Button>(R.id.btnToggle).setOnClickListener { TimerStore.toggle(); refreshUi() }
        findViewById<Button>(R.id.btnReset).setOnClickListener { TimerStore.reset(); refreshUi() }
        findViewById<Button>(R.id.btnLap).setOnClickListener { TimerStore.addLap(); refreshUi() }
        findViewById<Button>(R.id.btnMinus).setOnClickListener { TimerStore.adjustMinutes(-1); refreshUi() }
        findViewById<Button>(R.id.btnPlus).setOnClickListener { TimerStore.adjustMinutes(1); refreshUi() }

        countdownPresets.forEach { (id, minutes) ->
            findViewById<Button>(id).setOnClickListener {
                TimerStore.applyCountdownMinutes(minutes)
                syncDurationInputs()
                clearInputFocus()
                refreshUi()
            }
        }

        repeatOptions.forEach { (id, total) ->
            findViewById<Button>(id).setOnClickListener {
                TimerStore.applyRepeat(total)
                refreshUi()
            }
        }

        alphaBarSetup()
        marqueeSwatchSetup()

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
        bindSwitch(R.id.swMarqueeGradient) { TimerStore.marqueeGradient = it }

        findViewById<Button>(R.id.btnApplyCountdown).setOnClickListener {
            val mins = parseInt(findViewById<EditText>(R.id.etCountdown).text.toString(), 25, 1, TimerStore.MAX_MINUTES)
            TimerStore.countdownMinutes = mins
            if (TimerStore.mode == TimerMode.COUNTDOWN) TimerStore.reset() else TimerStore.save()
            clearInputFocus()
            refreshUi()
            Toast.makeText(this, "倒计时已设为 $mins 分钟", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnApplyPomo).setOnClickListener {
            val work = parseInt(findViewById<EditText>(R.id.etPomoWork).text.toString(), 25, 1, TimerStore.MAX_MINUTES)
            val short = parseInt(findViewById<EditText>(R.id.etPomoShort).text.toString(), 5, 1, 60)
            val long = parseInt(findViewById<EditText>(R.id.etPomoLong).text.toString(), 15, 1, 60)
            TimerStore.phaseMinutes[PomodoroPhase.WORK] = work
            TimerStore.phaseMinutes[PomodoroPhase.SHORT] = short
            TimerStore.phaseMinutes[PomodoroPhase.LONG] = long
            if (TimerStore.mode == TimerMode.POMODORO) TimerStore.reset()
            TimerStore.save()
            clearInputFocus()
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
            R.id.swMarqueeGradient -> TimerStore.marqueeGradient
            else -> false
        }
        switch.setOnCheckedChangeListener { _, checked ->
            onChange(checked)
            TimerStore.save()
        }
    }

    private fun refreshUi() {
        val snapshot = TimerStore.snapshot()
        val stopwatch = TimerStore.mode == TimerMode.STOPWATCH
        val countdown = TimerStore.mode == TimerMode.COUNTDOWN
        val pomodoro = TimerStore.mode == TimerMode.POMODORO

        findViewById<View>(R.id.presetSection).visibility = if (countdown) View.VISIBLE else View.GONE
        findViewById<View>(R.id.repeatSection).visibility = if (countdown) View.VISIBLE else View.GONE
        findViewById<View>(R.id.countdownCustomSection).visibility = if (countdown) View.VISIBLE else View.GONE
        findViewById<View>(R.id.pomodoroSection).visibility = if (pomodoro) View.VISIBLE else View.GONE
        findViewById<View>(R.id.adjustSection).visibility = if (stopwatch) View.GONE else View.VISIBLE

        findViewById<TimerDialView>(R.id.dialMain).update(
            snapshot.text, snapshot.progress, snapshot.sub, snapshot.finished, TimerStore.darkTheme
        )
        findViewById<Button>(R.id.btnToggle).text = if (snapshot.running) "暂停" else "开始"
        findViewById<Button>(R.id.btnLap).isEnabled = stopwatch
        findViewById<Button>(R.id.btnMinus).isEnabled = !stopwatch
        findViewById<Button>(R.id.btnPlus).isEnabled = !stopwatch

        countdownPresets.forEach { (id, minutes) ->
            colorButton(id, TimerStore.countdownMinutes == minutes)
        }
        repeatOptions.forEach { (id, total) ->
            colorButton(id, TimerStore.repeatTotal == total)
        }
        findViewById<SeekBar>(R.id.sbAlpha).progress = TimerStore.overlayAlpha
        findViewById<TextView>(R.id.tvAlphaValue).text = "${TimerStore.overlayAlpha}%"
        refreshMarqueeSwatches()

        listOf(
            R.id.btnModeCountdown to TimerMode.COUNTDOWN,
            R.id.btnModeStopwatch to TimerMode.STOPWATCH,
            R.id.btnModePomodoro to TimerMode.POMODORO
        ).forEach { (id, mode) ->
            colorButton(id, TimerStore.mode == mode)
        }

        val lapView = findViewById<TextView>(R.id.tvLaps)
        lapView.visibility = if (stopwatch && TimerStore.laps.isNotEmpty()) View.VISIBLE else View.GONE
        lapView.text = lapSummary()

        val overlayGranted = Settings.canDrawOverlays(this)
        findViewById<TextView>(R.id.tvStatus).text =
            if (overlayGranted) "✓ 悬浮窗权限已授予" else "✗ 需要悬浮窗权限才能显示浮窗"
        findViewById<TextView>(R.id.tvStatus).setTextColor(
            if (overlayGranted) Color.parseColor("#4CAF7D") else Color.parseColor("#FF7A90")
        )
    }

    /** 不透明度用 0~100 的滑块调节，拖动时实时生效到悬浮窗。 */
    private fun alphaBarSetup() {
        val bar = findViewById<SeekBar>(R.id.sbAlpha)
        bar.progress = TimerStore.overlayAlpha
        findViewById<TextView>(R.id.tvAlphaValue).text = "${TimerStore.overlayAlpha}%"
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                TimerStore.applyOverlayAlpha(progress)
                findViewById<TextView>(R.id.tvAlphaValue).text = "$progress%"
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })
    }

    /** 跑马灯颜色色板：点击即保存，实时同步到悬浮窗（Service 每 250ms 读取一次）。 */
    private fun marqueeSwatchSetup() {
        swatchIds.forEachIndexed { index, id ->
            val swatch = findViewById<FrameLayout>(id)
            val color = marqueeColors[index]
            swatch.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color)
            }
            swatch.setOnClickListener {
                TimerStore.marqueeColor = color
                TimerStore.save()
                refreshMarqueeSwatches()
            }
        }
    }

    private fun refreshMarqueeSwatches() {
        swatchIds.forEachIndexed { index, id ->
            val swatch = findViewById<FrameLayout>(id)
            val color = marqueeColors[index]
            val selected = TimerStore.marqueeColor == color
            (swatch.getChildAt(0) as? TextView)?.apply {
                visibility = if (selected) View.VISIBLE else View.GONE
                // 浅色背景用深色对勾，保证可见性
                setTextColor(if (isLightColor(color)) Color.parseColor("#1C2233") else Color.WHITE)
            }
        }
    }

    private fun isLightColor(color: Int): Boolean {
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        return (0.299 * r + 0.587 * g + 0.114 * b) > 170.0
    }

    private fun colorButton(id: Int, selected: Boolean) {
        val button = findViewById<Button>(id)
        val dark = TimerStore.darkTheme
        val accent = if (dark) Color.parseColor("#6C8CFF") else Color.parseColor("#4F6EF0")
        val normalBackground = if (dark) Color.parseColor("#2A2F42") else Color.parseColor("#E4E7F2")
        val normalText = if (dark) Color.parseColor("#E4E7F2") else Color.parseColor("#2A3147")
        val background = if (selected) accent else normalBackground
        if (button.tag != background) {
            button.tag = background
            button.setBackgroundColor(background)
        }
        button.setTextColor(if (selected) Color.WHITE else normalText)
    }

    private fun lapSummary(): String {
        val laps = TimerStore.laps
        if (laps.isEmpty()) return ""
        val builder = StringBuilder("计次记录（最新在前）")
        laps.take(5).forEachIndexed { index, split ->
            builder.append("\n#").append(laps.size - index).append("   ")
                .append(TimerStore.formatStopwatch(split))
        }
        laps.minOrNull()?.let {
            builder.append("\n最快 ").append(TimerStore.formatStopwatch(it))
        }
        return builder.toString()
    }

    private fun updatePermissionUi() {
        findViewById<View>(R.id.btnPermission).visibility =
            if (Settings.canDrawOverlays(this)) View.GONE else View.VISIBLE
        syncDurationInputs()
    }

    private fun syncDurationInputs() {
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
