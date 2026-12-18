package com.example.autotap

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

/**
 * Runs independently of the activity, so swipes, scheduled taps, screenshots and the
 * floating preview keep working while the app UI is closed.
 */
class AutomationService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: AutomationService? = null
        private const val TAG = "AutoTap"
    }

    private val handler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var wm: WindowManager

    private var overlay: ImageView? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private var picker: View? = null
    private var screenshotLoop: Runnable? = null
    private var tapLoop: Runnable? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        cancelAll()
        hideOverlay()
        instance = null
        return super.onUnbind(intent)
    }

    // ---------------------------------------------------------------- gestures

    /** Swipe after [delaySec] seconds so you can leave the app first. direction: left/right/up/down */
    fun swipe(direction: String, delaySec: Int) {
        toast("Swipe $direction in $delaySec s - leave the app now")
        handler.postDelayed({ performSwipe(direction) }, delaySec * 1000L)
    }

    private fun performSwipe(direction: String) {
        val w = resources.displayMetrics.widthPixels.toFloat()
        val h = resources.displayMetrics.heightPixels.toFloat()
        val p = Path()
        when (direction) {
            "left" -> { p.moveTo(w * 0.8f, h * 0.5f); p.lineTo(w * 0.2f, h * 0.5f) }
            "right" -> { p.moveTo(w * 0.2f, h * 0.5f); p.lineTo(w * 0.8f, h * 0.5f) }
            "up" -> { p.moveTo(w * 0.5f, h * 0.75f); p.lineTo(w * 0.5f, h * 0.25f) }
            else -> { p.moveTo(w * 0.5f, h * 0.25f); p.lineTo(w * 0.5f, h * 0.75f) }
        }
        dispatch(p, 300)
    }

    fun tap(x: Float, y: Float) {
        val p = Path().apply { moveTo(x, y) }
        dispatch(p, 50)
    }

    /** Taps at (x,y) after [delaySec]; if [repeatSec] > 0 keeps tapping every [repeatSec] until cancelled. */
    fun scheduleTap(x: Float, y: Float, delaySec: Int, repeatSec: Int) {
        cancelTap()
        val r = object : Runnable {
            override fun run() {
                tap(x, y)
                if (repeatSec > 0) handler.postDelayed(this, repeatSec * 1000L)
            }
        }
        tapLoop = r
        handler.postDelayed(r, delaySec * 1000L)
        toast("Tap at (${x.toInt()}, ${y.toInt()}) in $delaySec s")
    }

    fun cancelTap() {
        tapLoop?.let { handler.removeCallbacks(it) }
        tapLoop = null
    }

    private fun dispatch(path: Path, durationMs: Long) {
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
            .build()
        val ok = dispatchGesture(g, null, null)
        Log.d(TAG, "dispatchGesture -> $ok")
    }

    fun cancelAll() {
        cancelTap()
        stopScreenshots()
    }

    // -------------------------------------------------------- location picker

    /** After [delaySec], shows a dim full-screen layer; your next touch is saved as the tap location. */
    fun pickLocation(delaySec: Int) {
        toast("Switch to the target screen. Picker appears in $delaySec s")
        handler.postDelayed({ showPicker() }, delaySec * 1000L)
    }

    private fun showPicker() {
        if (picker != null) return
        val layer = FrameLayout(this).apply { setBackgroundColor(0x55000000) }
        val hint = TextView(this).apply {
            text = "Tap where the tap should happen"
            setTextColor(Color.WHITE)
            textSize = 18f
            gravity = Gravity.CENTER
        }
        layer.addView(hint, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        layer.setOnTouchListener { _, e ->
            if (e.action == MotionEvent.ACTION_DOWN) {
                getSharedPreferences("autotap", MODE_PRIVATE).edit()
                    .putFloat("pickX", e.rawX).putFloat("pickY", e.rawY).apply()
                toast("Saved location (${e.rawX.toInt()}, ${e.rawY.toInt()})")
                picker?.let { wm.removeView(it) }
                picker = null
            }
            true
        }
        val lp = WindowManager.LayoutParams(
            -1, -1,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        wm.addView(layer, lp)
        picker = layer
    }

    // ------------------------------------------------------------ screenshots

    fun startScreenshots(intervalSec: Int) {
        stopScreenshots()
        showOverlay()
        val every = maxOf(intervalSec, 2) * 1000L
        val r = object : Runnable {
            override fun run() {
                captureOnce()
                handler.postDelayed(this, every)
            }
        }
        screenshotLoop = r
        handler.post(r)
    }

    fun stopScreenshots() {
        screenshotLoop?.let { handler.removeCallbacks(it) }
        screenshotLoop = null
    }

    private fun captureOnce() {
        takeScreenshot(Display.DEFAULT_DISPLAY, executor, object : TakeScreenshotCallback {
            override fun onSuccess(result: ScreenshotResult) {
                try {
                    val hw = result.hardwareBuffer
                    val hwBmp = Bitmap.wrapHardwareBuffer(hw, result.colorSpace)
                    val soft = hwBmp?.copy(Bitmap.Config.ARGB_8888, false)
                    hw.close()
                    if (soft != null) {
                        val small = Bitmap.createScaledBitmap(
                            soft, soft.width / 3, soft.height / 3, true
                        )
                        handler.post { overlay?.setImageBitmap(small) }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "screenshot decode failed", e)
                }
            }

            override fun onFailure(errorCode: Int) {
                Log.w(TAG, "screenshot failed: $errorCode")
            }
        })
    }

    // ---------------------------------------------------------------- overlay

    fun showOverlay() {
        if (overlay != null) return
        val dm = resources.displayMetrics
        val widthPx = (120 * dm.density).toInt()
        val heightPx = (widthPx * dm.heightPixels.toFloat() / dm.widthPixels).toInt()

        val iv = ImageView(this).apply {
            setBackgroundColor(0xCC000000.toInt())
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(3, 3, 3, 3)
        }
        val lp = WindowManager.LayoutParams(
            widthPx, heightPx,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (16 * dm.density).toInt()
            y = (100 * dm.density).toInt()
        }

        // drag to move
        var startX = 0; var startY = 0; var touchX = 0f; var touchY = 0f
        iv.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = lp.x; startY = lp.y; touchX = e.rawX; touchY = e.rawY
                }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = startX + (e.rawX - touchX).toInt()
                    lp.y = startY + (e.rawY - touchY).toInt()
                    wm.updateViewLayout(iv, lp)
                }
            }
            true
        }
        // long press to dismiss
        iv.setOnLongClickListener { stopScreenshots(); hideOverlay(); true }

        wm.addView(iv, lp)
        overlay = iv
        overlayParams = lp
    }

    fun hideOverlay() {
        overlay?.let { runCatching { wm.removeView(it) } }
        overlay = null
        picker?.let { runCatching { wm.removeView(it) } }
        picker = null
    }

    private fun toast(msg: String) =
        handler.post { Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show() }
}
