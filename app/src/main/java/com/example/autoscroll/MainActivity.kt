package com.example.autoscroll

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var statusView: TextView

    private val refresh = object : Runnable {
        override fun run() {
            statusView.text = "Статус: " + AutoService.status
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("cfg", MODE_PRIVATE)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
        }

        statusView = TextView(this).apply { textSize = 16f }
        root.addView(statusView)

        fun field(label: String, key: String, def: Int): EditText {
            root.addView(TextView(this).apply { text = label })
            val et = EditText(this).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                setText(prefs.getInt(key, def).toString())
            }
            root.addView(et)
            return et
        }

        val interval = field("Интервал, секунд (мин. 4)", "interval", 5)
        val ignoreTop = field("Игнорировать верх экрана при поиске LIVE, % (вкладка LIVE в ленте)", "ignoreTop", 8)
        val shareX = field("Запасной тап «Поделиться»: X, % (0 = выкл.)", "shareX", 0)
        val shareY = field("Запасной тап «Поделиться»: Y, % (0 = выкл.)", "shareY", 0)

        fun save() {
            prefs.edit()
                .putInt("interval", interval.text.toString().toIntOrNull() ?: 5)
                .putInt("ignoreTop", ignoreTop.text.toString().toIntOrNull() ?: 8)
                .putInt("shareX", shareX.text.toString().toIntOrNull() ?: 0)
                .putInt("shareY", shareY.text.toString().toIntOrNull() ?: 0)
                .apply()
        }

        root.addView(Button(this).apply {
            text = "1. Включить службу (Спец. возможности)"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        })

        root.addView(Button(this).apply {
            text = "2. СТАРТ (потом открой TikTok / Reels / Shorts)"
            setOnClickListener {
                save()
                val s = AutoService.instance
                if (s == null) {
                    Toast.makeText(
                        this@MainActivity,
                        "Сначала включи службу AutoScroll в спец. возможностях",
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    s.start()
                }
            }
        })

        root.addView(Button(this).apply {
            text = "СТОП"
            setOnClickListener { AutoService.instance?.stop() }
        })

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        handler.post(refresh)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(refresh)
    }
}
