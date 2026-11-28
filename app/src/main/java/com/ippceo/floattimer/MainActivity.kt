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

    /** 浮窗背景可选颜色（与 TimerStore 默认 #151824 保持一致，索引 0）。 */
    private val bgColors = intArrayOf(
        Color.parseColor("#151824"),
        Color.parseColor("#000000"),
        Color.parseColor("#1B2A4A"),
        Color.parseColor("#1F3A2E"),
        Color.parseColor("#2A1B33"),
        Color.parseColor("#FFFFFF"),
        Color.parseColor("#E4E7F2"),
        Color.parseColor("#FFF1DC")
    )
    private val bgSwatchIds = listOf(
        R.id.bgSwatch1, R.id.bgSwatch2, R.id.bgSwatch3, R.id.bgSwatch4,
        R.id.bgSwatch5, R.id.bgSwatch6, R.id.bgSwatch7, R.id.bgSwatch8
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
        // 回到应用时不要把焦点留在输入框上，避免自动弹出输入法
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

        alphaBarSetup()
        marqueeSwatchSetup()
        bgSwatchSetup()

        bindSwitch(R.id.swSound) { TimerStore.sound = it }
        bindSwitch(R.id.swVibration) { TimerStore.vibration = it }
        bindSwitch(R.id.swNotifications) { TimerStore.notifications = it }
        bindSwitch(R.id.swDark) {
            TimerStore.darkTheme = it
            TimerStore.save()
            recreate()
        }
        bindSwitch(R.id.swMarqueeGradient) { TimerStore.marqueeGradient = it }

        findViewById<Button>(R.id.btnApplyCountdown).setOnClickListener {
            val mins = parseInt(findViewById<EditText>(R.id.etCountdown).text.toString(), 25, 1, TimerStore.MAX_MINUTES)
            TimerStore.countdownMinutes = mins
            TimerStore.reset()
            clearInputFocus()
            refreshUi()
            Toast.makeText(this, "倒计时已设为 $mins 分钟", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnApplyRepeat).setOnClickListener {
            val count = parseInt(findViewById<EditText>(R.id.etRepeat).text.toString(), 1, 0, 999)
            TimerStore.applyRepeat(count)
            clearInputFocus()
            refreshUi()
            val desc = if (count <= 0) "无限循环" else if (count == 1) "单次" else "$count 次"
            Toast.makeText(this, "重复已设为 $desc", Toast.LENGTH_SHORT).show()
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

        findViewById<TimerDialView>(R.id.dialMain).update(
            snapshot.text, snapshot.progress, snapshot.sub, snapshot.finished, TimerStore.darkTheme
        )
        findViewById<Button>(R.id.btnToggle).text = if (snapshot.running) "暂停" else "开始"

        // 输入框未聚焦时才回填，避免打断正在输入的内容
        val etRepeat = findViewById<EditText>(R.id.etRepeat)
        if (!etRepeat.hasFocus()) etRepeat.setText(TimerStore.repeatTotal.toString())
        val etCountdown = findViewById<EditText>(R.id.etCountdown)
        if (!etCountdown.hasFocus()) etCountdown.setText(TimerStore.countdownMinutes.toString())

        findViewById<SeekBar>(R.id.sbAlpha).progress = TimerStore.overlayAlpha
        findViewById<TextView>(R.id.tvAlphaValue).text = "${TimerStore.overlayAlpha}%"
        refreshMarqueeSwatches()
        refreshBgSwatches()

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
                setTextColor(if (isLightColor(color)) Color.parseColor("#1C2233") else Color.WHITE)
            }
        }
    }

    /** 悬浮窗背景色色板：自定义，不随应用主题变化。 */
    private fun bgSwatchSetup() {
        bgSwatchIds.forEachIndexed { index, id ->
            val swatch = findViewById<FrameLayout>(id)
            val color = bgColors[index]
            swatch.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color)
            }
            swatch.setOnClickListener {
                TimerStore.overlayBgColor = color
                TimerStore.save()
                refreshBgSwatches()
            }
        }
    }

    private fun refreshBgSwatches() {
        bgSwatchIds.forEachIndexed { index, id ->
            val swatch = findViewById<FrameLayout>(id)
            val color = bgColors[index]
            val selected = TimerStore.overlayBgColor == color
            (swatch.getChildAt(0) as? TextView)?.apply {
                visibility = if (selected) View.VISIBLE else View.GONE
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

    private fun updatePermissionUi() {
        findViewById<View>(R.id.btnPermission).visibility =
            if (Settings.canDrawOverlays(this)) View.GONE else View.VISIBLE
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
