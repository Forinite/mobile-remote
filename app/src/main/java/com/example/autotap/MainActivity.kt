package com.example.autotap

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var swipeDelay: EditText
    private lateinit var tapX: EditText
    private lateinit var tapY: EditText
    private lateinit var tapDelay: EditText
    private lateinit var tapRepeat: EditText
    private lateinit var shotInterval: EditText

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun label(t: String) = TextView(this).apply {
        text = t; textSize = 15f; setTypeface(null, Typeface.BOLD)
        setPadding(0, dp(20), 0, dp(4))
    }

    private fun field(hint: String, def: String) = EditText(this).apply {
        this.hint = hint; setText(def); inputType = InputType.TYPE_CLASS_NUMBER
    }

    private fun button(t: String, onClick: () -> Unit) = Button(this).apply {
        text = t; setOnClickListener { onClick() }
    }

    private fun num(e: EditText, def: Int) = e.text.toString().toIntOrNull() ?: def

    private fun svc(): AutomationService? {
        val s = AutomationService.instance
        if (s == null) Toast.makeText(this, "Enable the AutoTap accessibility service first", Toast.LENGTH_LONG).show()
        return s
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(32))
        }

        status = TextView(this).apply { textSize = 16f }
        root.addView(status)
        root.addView(button("Open Accessibility settings") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })

        // ---- swipe
        root.addView(label("Swipe (runs after a delay so you can leave the app)"))
        swipeDelay = field("Delay in seconds", "3")
        root.addView(swipeDelay)
        val swipeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (dir in listOf("left", "right", "up", "down")) {
            swipeRow.addView(
                button(dir.replaceFirstChar { it.uppercase() }) { svc()?.swipe(dir, num(swipeDelay, 3)) },
                LinearLayout.LayoutParams(0, -2, 1f)
            )
        }
        root.addView(swipeRow)

        // ---- tap
        root.addView(label("Scheduled tap"))
        val xy = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tapX = field("X (px)", "540"); tapY = field("Y (px)", "1200")
        xy.addView(tapX, LinearLayout.LayoutParams(0, -2, 1f))
        xy.addView(tapY, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(xy)
        root.addView(button("Pick location on screen (3 s to switch apps)") { svc()?.pickLocation(3) })
        tapDelay = field("Delay before tap (seconds)", "5")
        tapRepeat = field("Repeat every N seconds (0 = once)", "0")
        root.addView(tapDelay); root.addView(tapRepeat)
        root.addView(button("Schedule tap") {
            svc()?.scheduleTap(
                num(tapX, 540).toFloat(), num(tapY, 1200).toFloat(),
                num(tapDelay, 5), num(tapRepeat, 0)
            )
        })
        root.addView(button("Cancel scheduled tap") { svc()?.cancelTap() })

        // ---- screenshots
        root.addView(label("Screenshot preview (floating overlay)"))
        shotInterval = field("Interval in seconds (min 2)", "5")
        root.addView(shotInterval)
        root.addView(button("Start screenshots + overlay") { svc()?.startScreenshots(num(shotInterval, 5)) })
        root.addView(button("Stop and hide overlay") { svc()?.apply { stopScreenshots(); hideOverlay() } })
        root.addView(TextView(this).apply {
            text = "Tip: drag the overlay to move it, long-press it to dismiss."
            setPadding(0, dp(8), 0, 0)
        })

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        status.text = if (AutomationService.instance != null) "Service: ENABLED" else
            "Service: NOT enabled - open Accessibility settings, find AutoTap, turn it on."

        // fill in a location picked with the on-screen picker
        val prefs = getSharedPreferences("autotap", MODE_PRIVATE)
        if (prefs.contains("pickX")) {
            tapX.setText(prefs.getFloat("pickX", 0f).toInt().toString())
            tapY.setText(prefs.getFloat("pickY", 0f).toInt().toString())
            prefs.edit().remove("pickX").remove("pickY").apply()
        }
    }
}
