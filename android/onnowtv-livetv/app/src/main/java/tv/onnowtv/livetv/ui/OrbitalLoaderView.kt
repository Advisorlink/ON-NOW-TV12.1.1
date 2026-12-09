package tv.onnowtv.livetv.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.max
import kotlin.math.min

/**
 * OrbitalLoaderView — minimal spinning blue ring buffering indicator.
 *
 * Per v2.9.1 user feedback: the previous pulsating/orbital designs
 * felt too "hectic".  Replaced with a quiet single-colour blue 3⁄4
 * arc that completes one revolution every 2.4s — slow enough to
 * feel patient, fast enough to convey "we're still working".
 *
 * Drawn as a single stroked arc on a single Paint; no shaders, no
 * shadow layers, no per-frame allocations.  Smaller default size
 * (the previous loaders defaulted to ~120dp; this one is fine at
 * 28-36dp because there's no glow halo eating visual weight).
 */
class OrbitalLoaderView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private val accentBlue = Color.parseColor("#5DC8FF")

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = accentBlue
    }
    private val arcRect = RectF()

    private var rotation = 0f
    private var label = ""
    private val vignette = Paint(Paint.ANTI_ALIAS_FLAG)
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.argb(34, 255, 255, 255) }
    private val comet = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val head = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(225, 255, 255, 255); textAlign = Paint.Align.CENTER; letterSpacing = 0.34f; typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL) }

    /** Premium look: soft dark glow (no box), hairline ring with a light "comet" running round it, and a spaced caption. [widthDp] is the overall size. */
    fun labelled(text: String, widthDp: Int) {
        label = text.uppercase()
        val d = resources.displayMetrics.density
        layoutParams = layoutParams?.also { it.width = (widthDp * d).toInt(); it.height = (widthDp * d).toInt() }
        buildShaders(); invalidate()
    }

    private fun buildShaders() {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        vignette.shader = android.graphics.RadialGradient(w / 2f, h / 2f, w / 2f, intArrayOf(Color.argb(190, 4, 8, 18), Color.argb(120, 4, 8, 18), Color.TRANSPARENT), floatArrayOf(0f, 0.55f, 1f), android.graphics.Shader.TileMode.CLAMP)
        comet.shader = android.graphics.SweepGradient(0f, 0f, intArrayOf(Color.TRANSPARENT, Color.argb(40, 93, 200, 255), Color.argb(255, 235, 248, 255)), floatArrayOf(0f, 0.45f, 0.86f))
        val r = w * 0.045f
        halo.shader = android.graphics.RadialGradient(0f, 0f, r * 3.2f, intArrayOf(Color.argb(150, 93, 200, 255), Color.TRANSPARENT), null, android.graphics.Shader.TileMode.CLAMP)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { super.onSizeChanged(w, h, oldw, oldh); buildShaders() }

    /** Fades in after a short beat so a quick re-buffer never flashes on screen. */
    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (label.isEmpty() || changedView !== this) return
        animate().cancel()
        if (visibility == VISIBLE) { alpha = 0f; animate().alpha(1f).setStartDelay(220).setDuration(320).start() }
    }

    private val animator: ValueAnimator = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 1300L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            rotation = it.animatedValue as Float
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!animator.isStarted) animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (label.isNotEmpty()) {
            canvas.drawRect(0f, 0f, w, h, vignette)
            val rad = w * 0.19f; val cx = w / 2f; val cy = h * 0.43f
            val st = max(2f, w * 0.014f)
            track.strokeWidth = st; comet.strokeWidth = st * 1.5f
            canvas.drawCircle(cx, cy, rad, track)
            canvas.save(); canvas.translate(cx, cy); canvas.rotate(rotation)
            arcRect.set(-rad, -rad, rad, rad)
            canvas.drawArc(arcRect, 6f, 304f, false, comet)
            canvas.rotate(310f); canvas.translate(rad, 0f)
            canvas.drawCircle(0f, 0f, st * 5f, halo); canvas.drawCircle(0f, 0f, st * 1.15f, head)
            canvas.restore()
            textPaint.textSize = w * 0.066f; canvas.drawText(label, cx + textPaint.textSize * 0.17f, h * 0.80f, textPaint)
            return
        }
        val size = min(w, h)
        val stroke = max(2f, size * 0.07f)
        ringPaint.strokeWidth = stroke

        val pad = stroke / 2f + 1f
        arcRect.set(
            (w - size) / 2f + pad,
            (h - size) / 2f + pad,
            (w + size) / 2f - pad,
            (h + size) / 2f - pad,
        )
        // 3⁄4 of the ring drawn (270°), starting from the current
        // rotation angle so the gap "chases" around the circle.
        canvas.drawArc(arcRect, rotation, 270f, false, ringPaint)
    }
}
