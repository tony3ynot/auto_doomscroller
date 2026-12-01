package com.autodoomscroller.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView

/**
 * A small label over the feed that says what the skip model makes of the reel on screen. It
 * is there to show the model at work, in a demo or to its curious user, and is off by default.
 *
 * Screenshots taken by the service include the label. The model only ever sees a reel's
 * first frame, so the label goes up after that frame is taken and comes down when the next
 * reel appears; the service then waits [CLEAR_MS] before the next first frame. Later frames
 * of a reel, kept in research mode, do show it.
 */
class PredictionLabel(private val service: AccessibilityService) {
    private val windows = service.getSystemService(WindowManager::class.java)
    private var view: TextView? = null
    private val position = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.START }

    /** On screen right now, so a screenshot would show it. */
    val showing: Boolean
        get() = view?.visibility == View.VISIBLE

    /** Shows [text] just inside the top left corner of the reel, whose top edge is at [top] on screen. */
    fun show(text: String, top: Int, strong: Boolean) {
        val label = view ?: create().also { view = it }
        label.text = text
        (label.background as GradientDrawable).setColor(if (strong) STRONG else QUIET)
        position.x = dp(12)
        position.y = top + dp(12)
        label.visibility = View.VISIBLE
        windows.updateViewLayout(label, position)
    }

    fun hide() {
        view?.visibility = View.GONE
    }

    fun remove() {
        view?.let { windows.removeView(it) }
        view = null
    }

    private fun create() = TextView(service).apply {
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setPadding(dp(10), dp(5), dp(10), dp(5))
        background = GradientDrawable().apply { cornerRadius = dp(14).toFloat() }
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        visibility = View.GONE
        windows.addView(this, position)
    }

    private fun dp(value: Int) = (value * service.resources.displayMetrics.density).toInt()

    companion object {
        /** Time for a hidden label to leave the screen before a frame is taken: a few display frames. */
        const val CLEAR_MS = 50L
        private const val QUIET = 0xB3202020.toInt() // dark, 70% opaque
        private const val STRONG = 0xE6C2410C.toInt() // the label of a reel Auto mode skips
    }
}
