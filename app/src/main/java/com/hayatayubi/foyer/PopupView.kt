package com.hayatayubi.foyer

import android.annotation.SuppressLint
import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** The pop-up itself: a square card that can grow to fill the screen. It only draws; [Popup] decides. */
@SuppressLint("ViewConstructor")
class PopupView(context: Context, private val video: View, private val onKey: (KeyEvent) -> Boolean) : FrameLayout(context) {
    val title: TextView = context.label("", 28, weight = 600)
    val hint: TextView = context.label("", 19, 0xDBFFFFFF.toInt())
    val detail: TextView = context.label("", 18, weight = 500)
    val livePill: View = live()
    val spinner: View = Spinner(context)

    /** Hides the picture until there is one. It can't be made invisible itself: Android wouldn't give it a surface. */
    val cover = View(context).apply { setBackgroundColor(Look.CARD) }

    /** Everything written over the picture. It fades away together. */
    val words = FrameLayout(context)

    var isFull = false
        private set
    private var aspect = 1f
    private val card = FrameLayout(context)
    private val topShade = View(context).apply { background = fade(0x80000000.toInt(), 0) }
    private val bottomShade = View(context).apply { background = fade(0, 0xD9000000.toInt()) }
    private val close = context.label("Press Back to close", 20, Look.FAINT).apply { visibility = GONE }
    private val foot = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val picture = object : FrameLayout(context) {
        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            if (isFull) place(MeasureSpec.getSize(widthSpec), MeasureSpec.getSize(heightSpec))
            super.onMeasure(widthSpec, heightSpec)
        }
    }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        // The system's focus highlight would tint the whole pop-up.
        defaultFocusHighlightEnabled = false
        with(context) {
            // The card crops the picture to a square. Full screen shows all of it.
            picture.addView(video, LayoutParams(MATCH_PARENT, MATCH_PARENT))
            title.maxLines = 1
            title.ellipsize = TextUtils.TruncateAt.END
            foot.addView(title)
            foot.addView(hint, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = px(8) })
            foot.addView(close, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = px(26) })

            words.addView(topShade, LayoutParams(MATCH_PARENT, px(96), Gravity.TOP))
            words.addView(bottomShade, LayoutParams(MATCH_PARENT, px(176), Gravity.BOTTOM))
            words.addView(livePill, LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { setMargins(px(24), px(23), 0, 0) })
            words.addView(detail, LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.RIGHT).apply { setMargins(0, px(23), px(24), 0) })
            words.addView(foot, LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM).apply { setMargins(px(24), 0, px(24), px(24)) })

            card.setBackgroundColor(Look.CARD)
            card.addView(picture, LayoutParams(MATCH_PARENT, MATCH_PARENT))
            card.addView(cover, LayoutParams(MATCH_PARENT, MATCH_PARENT))
            card.addView(spinner, LayoutParams(px(52), px(52), Gravity.CENTER_HORIZONTAL).apply { topMargin = px(112) })
            card.addView(words, LayoutParams(MATCH_PARENT, MATCH_PARENT))
            card.clipRound(px(32))
            card.elevation = px(14).toFloat()
            // Room for the shadow, which the window would otherwise cut off.
            setPadding(px(56), px(48), px(56), px(48))
            clipToPadding = false
            this@PopupView.addView(card, LayoutParams(px(SIDE), px(SIDE)))
        }
    }

    fun setVideoAspect(aspect: Float) {
        if (aspect <= 0f || aspect == this.aspect) return
        this.aspect = aspect
        if (isFull) picture.requestLayout()
    }

    /** Grows in place. Taking the video out and putting it back would show black for a moment. */
    fun fillScreen(caption: String) = with(context) {
        isFull = true
        setPadding(0, 0, 0, 0)
        card.setBackgroundColor(Look.BLACK)
        cover.setBackgroundColor(Look.BLACK)
        card.clipRound(0)
        card.elevation = 0f
        card.layoutParams = LayoutParams(MATCH_PARENT, MATCH_PARENT)
        spinner.layoutParams = LayoutParams(px(52), px(52), Gravity.CENTER_VERTICAL or Gravity.RIGHT).apply { rightMargin = px(390) }
        livePill.layoutParams = LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { setMargins(px(72), px(64), 0, 0) }
        foot.layoutParams = LayoutParams(px(LEFT_SIDE - 72), WRAP_CONTENT, Gravity.BOTTOM).apply { setMargins(px(72), 0, 0, px(60)) }
        bottomShade.layoutParams = LayoutParams(MATCH_PARENT, px(320), Gravity.BOTTOM)
        detail.visibility = GONE
        close.visibility = VISIBLE
        title.size(54)
        title.maxLines = 2
        hint.size(23)
        if (spinner.visibility != VISIBLE) hint.text = caption
        showWords()
    }

    /** A squarish picture sits at the right with the words beside it. A wide one fills the screen, under them. */
    private fun place(width: Int, height: Int) {
        val beside = height * aspect <= width - context.px(LEFT_SIDE + 56)
        val across = height * aspect > width
        video.layoutParams = LayoutParams(
            if (across) width else (height * aspect).toInt(),
            if (across) (width / aspect).toInt() else height,
            Gravity.RIGHT or Gravity.CENTER_VERTICAL,
        ).apply { rightMargin = if (beside) context.px(56) else 0 }
        val shade = if (beside || spinner.visibility == VISIBLE) INVISIBLE else VISIBLE
        topShade.visibility = shade
        bottomShade.visibility = shade
    }

    fun showWaking(text: String, busy: Boolean = true) {
        hint.text = text
        cover.visibility = VISIBLE
        topShade.visibility = INVISIBLE
        bottomShade.visibility = INVISIBLE
        spinner.visibility = if (busy) VISIBLE else GONE
        livePill.visibility = GONE
    }

    fun showVideo(caption: String) {
        hint.text = caption
        cover.visibility = GONE
        topShade.visibility = VISIBLE
        bottomShade.visibility = VISIBLE
        spinner.visibility = GONE
        livePill.visibility = VISIBLE
        if (isFull) picture.requestLayout()
    }

    fun showWords() {
        words.animate().cancel()
        words.alpha = 1f
    }

    fun fadeWords() {
        words.animate().alpha(0f).setDuration(500).start()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean = onKey(event) || super.dispatchKeyEvent(event)

    private fun live() = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(View(context).apply { background = context.round(Look.LIVE, 9) }, LinearLayout.LayoutParams(context.px(9), context.px(9)))
        addView(context.label("Live", 18, weight = 600), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = context.px(8) })
        visibility = GONE
    }

    companion object {
        const val SIDE = 344
        private const val LEFT_SIDE = 490
    }
}
