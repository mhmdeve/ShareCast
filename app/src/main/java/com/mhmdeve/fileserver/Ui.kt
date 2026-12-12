package com.mhmdeve.fileserver

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Small programmatic-UI helpers so screens stay in Kotlin, no layout XML. */
object Ui {
    val BG = Color.parseColor("#0F172A")
    val CARD = Color.parseColor("#1E293B")
    val CARD2 = Color.parseColor("#273449")
    val TEXT = Color.parseColor("#F1F5F9")
    val MUTED = Color.parseColor("#94A3B8")
    val ACCENT = Color.parseColor("#38BDF8")
    val ACCENT_DARK = Color.parseColor("#0284C7")
    val GREEN = Color.parseColor("#22C55E")
    val RED = Color.parseColor("#EF4444")

    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    fun rounded(color: Int, radiusDp: Int, ctx: Context): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(ctx, radiusDp).toFloat()
        }

    fun screen(ctx: Context): Pair<ScrollView, LinearLayout> {
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
            setPadding(dp(ctx, 20), dp(ctx, 24), dp(ctx, 20), dp(ctx, 24))
        }
        val scroll = ScrollView(ctx).apply {
            setBackgroundColor(BG)
            addView(
                root,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
        return scroll to root
    }

    fun title(ctx: Context, text: String, size: Float = 28f): TextView = TextView(ctx).apply {
        this.text = text
        textSize = size
        setTextColor(TEXT)
        typeface = Typeface.DEFAULT_BOLD
    }

    fun subtitle(ctx: Context, text: String): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 15f
        setTextColor(MUTED)
        setPadding(0, dp(ctx, 6), 0, dp(ctx, 18))
    }

    fun label(ctx: Context, text: String): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 13f
        setTextColor(MUTED)
        typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(ctx, 16), 0, dp(ctx, 6))
    }

    fun card(ctx: Context): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(CARD, 16, ctx)
        setPadding(dp(ctx, 18), dp(ctx, 18), dp(ctx, 18), dp(ctx, 18))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(ctx, 14) }
    }

    fun button(ctx: Context, text: String, color: Int = ACCENT_DARK): Button = Button(ctx).apply {
        this.text = text
        textSize = 16f
        setTextColor(Color.WHITE)
        typeface = Typeface.DEFAULT_BOLD
        background = rounded(color, 12, ctx)
        isAllCaps = false
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(ctx, 54)
        ).apply { topMargin = dp(ctx, 14) }
    }

    fun smallButton(ctx: Context, text: String, color: Int = CARD2): Button = Button(ctx).apply {
        this.text = text
        textSize = 14f
        setTextColor(TEXT)
        background = rounded(color, 10, ctx)
        isAllCaps = false
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            dp(ctx, 44)
        ).apply { rightMargin = dp(ctx, 8); topMargin = dp(ctx, 10) }
    }

    fun input(
        ctx: Context,
        hint: String,
        password: Boolean = false,
        number: Boolean = false
    ): EditText = EditText(ctx).apply {
        this.hint = hint
        textSize = 16f
        setTextColor(TEXT)
        setHintTextColor(MUTED)
        background = rounded(CARD2, 12, ctx)
        setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12))
        inputType = when {
            password -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            number -> InputType.TYPE_CLASS_NUMBER
            else -> InputType.TYPE_CLASS_TEXT
        }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    fun status(ctx: Context, text: String = ""): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 15f
        setTextColor(MUTED)
        gravity = Gravity.START
        setPadding(0, dp(ctx, 12), 0, 0)
    }

    fun spacer(ctx: Context, heightDp: Int): View = View(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(ctx, heightDp))
    }
}
