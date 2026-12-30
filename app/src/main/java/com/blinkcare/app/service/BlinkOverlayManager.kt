package com.blinkcare.app.service

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Displays compact, non-blocking floating prompts over other apps when the user
 * grants "Display over other apps":
 * 1. The 15-minute "Time to blink 👀" prompt with Start, Snooze 5 min, and Skip.
 * 2. The live "< 20 in" viewing-distance warning pill that auto-hides once you move back.
 */
class BlinkOverlayManager(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var blinkPromptView: View? = null
    private var distanceBannerView: View? = null
    private var distanceBannerText: TextView? = null

    fun canShowOverlay(): Boolean = Settings.canDrawOverlays(context)

    fun showBlinkPrompt(
        intervalMinutes: Int,
        onStart: () -> Unit,
        onSnooze: () -> Unit,
        onSkip: () -> Unit
    ): Boolean {
        if (!canShowOverlay()) return false
        mainHandler.post {
            dismissBlinkPromptInternal()
            val card = buildBlinkPromptView(
                intervalMinutes = intervalMinutes,
                onStart = {
                    dismissBlinkPromptInternal()
                    onStart()
                },
                onSnooze = {
                    dismissBlinkPromptInternal()
                    onSnooze()
                },
                onSkip = {
                    dismissBlinkPromptInternal()
                    onSkip()
                }
            )
            val params = createOverlayLayoutParams(yOffsetDp = 42)
            runCatching {
                windowManager.addView(card, params)
                blinkPromptView = card
            }
        }
        return true
    }

    fun dismissBlinkPrompt() {
        mainHandler.post { dismissBlinkPromptInternal() }
    }

    fun showOrUpdateDistanceWarning(
        currentInches: Float,
        minTargetInches: Int,
        onSnooze10Min: () -> Unit
    ) {
        if (!canShowOverlay()) return
        val rounded = currentInches.toInt().coerceAtLeast(1)
        val message = "\u26A0\uFE0F Too close (${rounded}\") · Move back to ${minTargetInches}\"+ away"

        mainHandler.post {
            val existingText = distanceBannerText
            if (distanceBannerView != null && existingText != null) {
                existingText.text = message
                return@post
            }

            val banner = buildDistanceBannerView(
                message = message,
                onSnooze = {
                    dismissDistanceWarningInternal()
                    onSnooze10Min()
                }
            )
            val yOffset = if (blinkPromptView != null) 184 else 68
            val params = createOverlayLayoutParams(yOffsetDp = yOffset)
            runCatching {
                windowManager.addView(banner, params)
                distanceBannerView = banner
            }
        }
    }

    fun dismissDistanceWarning() {
        mainHandler.post { dismissDistanceWarningInternal() }
    }

    fun dismissAll() {
        mainHandler.post {
            dismissBlinkPromptInternal()
            dismissDistanceWarningInternal()
        }
    }

    private fun dismissBlinkPromptInternal() {
        blinkPromptView?.let { view ->
            runCatching { windowManager.removeView(view) }
            blinkPromptView = null
        }
    }

    private fun dismissDistanceWarningInternal() {
        distanceBannerView?.let { view ->
            runCatching { windowManager.removeView(view) }
            distanceBannerView = null
            distanceBannerText = null
        }
    }

    private fun createOverlayLayoutParams(yOffsetDp: Int): WindowManager.LayoutParams {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(yOffsetDp)
        }
    }

    private fun buildBlinkPromptView(
        intervalMinutes: Int,
        onStart: () -> Unit,
        onSnooze: () -> Unit,
        onSkip: () -> Unit
    ): View {
        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), 0)
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(14))
            elevation = dp(10).toFloat()
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#112121"))
                cornerRadius = dp(22).toFloat()
                setStroke(dp(1), Color.parseColor("#2B4D4B"))
            }
        }

        val title = TextView(context).apply {
            text = "Time to blink \uD83D\uDC40"
            setTextColor(Color.parseColor("#ECFDFB"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }

        val subtitle = TextView(context).apply {
            text = "$intervalMinutes min active screen use · 60-second BlinkCare break"
            setTextColor(Color.parseColor("#99B8B5"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, dp(3), 0, dp(12))
        }

        val buttonRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val startBtn = makePillButton(
            label = "Start",
            bgColor = Color.parseColor("#14B8A6"),
            textColor = Color.parseColor("#042F2E"),
            bold = true,
            onClick = onStart
        )

        val snoozeBtn = makePillButton(
            label = "Snooze 5 min",
            bgColor = Color.parseColor("#1D3333"),
            textColor = Color.parseColor("#CCFBF1"),
            bold = false,
            onClick = onSnooze
        )

        val skipBtn = makePillButton(
            label = "Skip",
            bgColor = Color.TRANSPARENT,
            textColor = Color.parseColor("#94A3B8"),
            bold = false,
            onClick = onSkip
        )

        buttonRow.addView(
            startBtn,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.1f).apply {
                marginEnd = dp(8)
            }
        )
        buttonRow.addView(
            snoozeBtn,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.4f).apply {
                marginEnd = dp(6)
            }
        )
        buttonRow.addView(
            skipBtn,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        card.addView(title)
        card.addView(subtitle)
        card.addView(buttonRow)
        wrapper.addView(card)
        return wrapper
    }

    private fun buildDistanceBannerView(
        message: String,
        onSnooze: () -> Unit
    ): View {
        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), 0)
        }

        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(11), dp(12), dp(11))
            elevation = dp(8).toFloat()
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#3B1D14"))
                cornerRadius = dp(999).toFloat()
                setStroke(dp(1), Color.parseColor("#F59E0B"))
            }
        }

        val textView = TextView(context).apply {
            text = message
            setTextColor(Color.parseColor("#FEF3C7"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        distanceBannerText = textView

        val snoozeChip = makePillButton(
            label = "10m",
            bgColor = Color.parseColor("#5C2D1E"),
            textColor = Color.parseColor("#FDE68A"),
            bold = false,
            onClick = onSnooze
        )

        pill.addView(
            textView,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
        )
        pill.addView(snoozeChip)
        wrapper.addView(pill)
        return wrapper
    }

    private fun makePillButton(
        label: String,
        bgColor: Int,
        textColor: Int,
        bold: Boolean,
        onClick: () -> Unit
    ): TextView {
        return TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = dp(14).toFloat()
            }
            setOnClickListener { onClick() }
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
    }
}
