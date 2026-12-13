package com.mhmdeve.fileserver

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

/**
 * Material 3 design system, programmatic (no layout XML): MaterialButton,
 * MaterialCardView, outlined TextInputLayout fields and MaterialSwitch,
 * on a dark slate + sky palette.
 */
object Ui {
    val BG = Color.parseColor("#0B1220")
    val CARD = Color.parseColor("#16233A")
    val CARD2 = Color.parseColor("#1E2E49")
    val TEXT = Color.parseColor("#F1F5F9")
    val MUTED = Color.parseColor("#A8B8CC")
    val ACCENT = Color.parseColor("#38BDF8")
    val ACCENT_DARK = Color.parseColor("#0284C7")
    val GREEN = Color.parseColor("#22C55E")
    val TEAL = Color.parseColor("#5EEAD4")
    val VIOLET = Color.parseColor("#C4B5FD")
    val AMBER = Color.parseColor("#FCD34D")
    val PRIMARY_CONTAINER = Color.parseColor("#075985")
    val TERTIARY_CONTAINER = Color.parseColor("#115E59")
    val RED = Color.parseColor("#EF4444")
    val OUTLINE = Color.parseColor("#273A5C")

    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    fun rounded(color: Int, radiusDp: Int, ctx: Context): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(ctx, radiusDp).toFloat()
        }

    /** Pads [view] by the system bars so content never sits under the status bar. */
    fun applyInsets(view: View) {
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            // Target SDK 35 forces edge-to-edge: adjustResize no longer
            // shrinks the window for the keyboard, so pad the bottom by
            // the IME inset ourselves. Without this the keyboard covers
            // the focused input and the user cannot see what they type.
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(
                v.paddingLeft, bars.top, v.paddingRight,
                maxOf(bars.bottom, ime.bottom)
            )
            // Keep the focused field visible above the keyboard.
            v.findFocus()?.let { focused ->
                focused.post {
                    focused.requestRectangleOnScreen(
                        android.graphics.Rect(0, 0, focused.width, focused.height),
                        false
                    )
                }
            }
            insets
        }
    }

    /** Material top app bar. Pass [onBack] to show the back arrow. */
    fun toolbar(
        ctx: Context,
        title: String,
        onBack: (() -> Unit)? = null
    ): MaterialToolbar = MaterialToolbar(ctx).apply {
        this.title = title
        setTitleTextColor(TEXT)
        setTitleTextAppearance(ctx, com.google.android.material.R.style.TextAppearance_Material3_HeadlineSmall)
        setBackgroundColor(BG)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        if (onBack != null) {
            setNavigationIcon(R.drawable.ic_arrow_back)
            navigationIcon?.setTint(TEXT)
            setNavigationContentDescription("Back")
            setNavigationOnClickListener { onBack() }
        }
    }

    /**
     * Screen scaffold: toolbar on top, scrolling content below, system-bar
     * insets applied. Returns (outer root to setContentView, content column).
     */
    fun scaffold(
        ctx: Context,
        title: String,
        onBack: (() -> Unit)? = null
    ): Pair<LinearLayout, LinearLayout> {
        val content = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 20), dp(ctx, 8), dp(ctx, 20), dp(ctx, 24))
        }
        val scroll = ScrollView(ctx).apply {
            isFillViewport = true
            addView(
                content,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        val outer = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
            addView(toolbar(ctx, title, onBack))
            addView(scroll)
        }
        applyInsets(outer)
        return outer to content
    }

    fun icon(ctx: Context, res: Int, tint: Int = ACCENT, sizeDp: Int = 24): ImageView =
        ImageView(ctx).apply {
            setImageResource(res)
            imageTintList = ColorStateList.valueOf(tint)
            layoutParams = LinearLayout.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp))
        }

    /** Icon inside a soft circular container, for list rows and cards. */
    fun iconBadge(
        ctx: Context,
        res: Int,
        tint: Int = ACCENT,
        container: Int = PRIMARY_CONTAINER
    ): LinearLayout =
        LinearLayout(ctx).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(container)
                cornerRadius = dp(ctx, 16).toFloat()
            }
            val pad = dp(ctx, 12)
            setPadding(pad, pad, pad, pad)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(ctx, 14) }
            addView(icon(ctx, res, tint, 24))
        }

    fun screen(ctx: Context): Pair<ScrollView, LinearLayout> {
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
            setPadding(dp(ctx, 20), dp(ctx, 24), dp(ctx, 20), dp(ctx, 24))
        }
        val scroll = ScrollView(ctx).apply {
            isFillViewport = true
            setBackgroundColor(BG)
            isFillViewport = true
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
        letterSpacing = -0.01f
    }

    fun subtitle(ctx: Context, text: String): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 15f
        setTextColor(MUTED)
        setLineSpacing(0f, 1.25f)
        setPadding(0, dp(ctx, 6), 0, dp(ctx, 18))
    }

    fun label(ctx: Context, text: String): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 13f
        setTextColor(MUTED)
        typeface = Typeface.DEFAULT_BOLD
        letterSpacing = 0.04f
        setPadding(0, dp(ctx, 16), 0, dp(ctx, 6))
    }

    /** Material card whose children stack vertically like a LinearLayout. */
    class CardLayout(ctx: Context) : MaterialCardView(ctx) {
        private val inner = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 22), dp(ctx, 22), dp(ctx, 22), dp(ctx, 22))
        }

        init {
            radius = dp(ctx, 28).toFloat()
            cardElevation = 0f
            strokeWidth = dp(ctx, 1)
            strokeColor = OUTLINE
            setCardBackgroundColor(CARD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(ctx, 14) }
            super.addView(
                inner,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }

        override fun addView(child: View?) {
            inner.addView(child)
        }

        override fun addView(child: View?, params: ViewGroup.LayoutParams?) {
            inner.addView(child, params)
        }
    }

    fun card(ctx: Context): CardLayout = CardLayout(ctx)

    fun button(ctx: Context, text: String, color: Int = ACCENT_DARK, iconRes: Int = 0): MaterialButton =
        MaterialButton(ctx).apply {
            this.text = text
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            cornerRadius = dp(ctx, 28)
            insetTop = 0
            insetBottom = 0
            backgroundTintList = ColorStateList.valueOf(color)
            setTextColor(Color.WHITE)
            rippleColor = ColorStateList.valueOf(Color.parseColor("#33FFFFFF"))
            if (iconRes != 0) {
                setIconResource(iconRes)
                iconTint = ColorStateList.valueOf(Color.WHITE)
                iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(ctx, 56)
            ).apply { topMargin = dp(ctx, 14) }
        }

    /** Tonal/outlined secondary button. */
    fun smallButton(ctx: Context, text: String, color: Int = CARD2, iconRes: Int = 0): MaterialButton =
        MaterialButton(ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
            .apply {
                this.text = text
                textSize = 14f
                isAllCaps = false
                cornerRadius = dp(ctx, 22)
                insetTop = 0
                insetBottom = 0
                backgroundTintList = ColorStateList.valueOf(color)
                strokeColor = ColorStateList.valueOf(OUTLINE)
                strokeWidth = dp(ctx, 1)
                setTextColor(TEXT)
                if (iconRes != 0) {
                    setIconResource(iconRes)
                    iconTint = ColorStateList.valueOf(TEXT)
                    iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    dp(ctx, 44)
                ).apply { rightMargin = dp(ctx, 8); topMargin = dp(ctx, 10) }
            }

    fun switch(ctx: Context): MaterialSwitch = MaterialSwitch(ctx).apply {
        thumbTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(Color.WHITE, MUTED)
        )
        trackTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(ACCENT_DARK, CARD2)
        )
    }

    /** Outlined Material text field with the same small API the screens use. */
    class InputField(ctx: Context) : TextInputLayout(ctx) {
        val edit: TextInputEditText = TextInputEditText(ctx)

        val text: Editable get() = edit.text ?: android.text.SpannableStringBuilder()

        fun setText(value: CharSequence?) {
            edit.setText(value)
        }

        fun addTextChangedListener(watcher: TextWatcher) {
            edit.addTextChangedListener(watcher)
        }

        override fun requestFocus(direction: Int, previouslyFocusedRect: android.graphics.Rect?): Boolean =
            edit.requestFocus(direction, previouslyFocusedRect)

        init {
            // When the keyboard opens, scroll this field into view so the
            // user can always see what they are typing.
            edit.setOnFocusChangeListener { view, hasFocus ->
                if (hasFocus) {
                    view.postDelayed({
                        view.requestRectangleOnScreen(
                            android.graphics.Rect(0, 0, view.width, view.height),
                            false
                        )
                    }, 300)
                }
            }
        }
    }

    fun input(
        ctx: Context,
        hint: String,
        password: Boolean = false,
        number: Boolean = false
    ): InputField = InputField(ctx).apply {
        boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
        setBoxCornerRadii(
            dp(ctx, 20).toFloat(), dp(ctx, 20).toFloat(),
            dp(ctx, 20).toFloat(), dp(ctx, 20).toFloat()
        )
        boxStrokeColor = OUTLINE
        hintTextColor = ColorStateList.valueOf(MUTED)
        defaultHintTextColor = ColorStateList.valueOf(MUTED)
        this.hint = hint
        if (password) {
            endIconMode = TextInputLayout.END_ICON_PASSWORD_TOGGLE
            setEndIconTintList(ColorStateList.valueOf(MUTED))
        }
        edit.apply {
            textSize = 16f
            setTextColor(TEXT)
            setHintTextColor(MUTED)
            inputType = when {
                password -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                number -> InputType.TYPE_CLASS_NUMBER
                else -> InputType.TYPE_CLASS_TEXT
            }
        }
        // TextInputLayout is a LinearLayout and casts child params to
        // LinearLayout.LayoutParams in addView — plain ViewGroup params crash.
        addView(
            edit,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(ctx, 4) }
    }

    fun status(ctx: Context, text: String = ""): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 15f
        setTextColor(MUTED)
        gravity = Gravity.START
        setLineSpacing(0f, 1.3f)
        setPadding(0, dp(ctx, 12), 0, 0)
    }

    /** Tonal pill chip, M3 Expressive style. */
    fun chip(ctx: Context, text: String): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 13f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.parseColor("#CFFAFE"))
        background = GradientDrawable().apply {
            setColor(Color.parseColor("#164E63"))
            cornerRadius = dp(ctx, 999).toFloat()
        }
        setPadding(dp(ctx, 14), dp(ctx, 7), dp(ctx, 14), dp(ctx, 7))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { rightMargin = dp(ctx, 8) }
    }

    fun spacer(ctx: Context, heightDp: Int): View = View(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(ctx, heightDp))
    }
}
