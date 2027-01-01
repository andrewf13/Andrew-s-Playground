package com.drift.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

fun Context.dp(v: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()
fun Context.dp(v: Int): Int = dp(v.toFloat())

/**
 * An app on the shelf: a solid 16:9 card with its TV banner, or its icon on its own colour. The
 * white ring and the name underneath belong to the tile you're on, and appear at once; only the
 * card's size and brightness move. [round] is the small button style for Drift's own actions.
 */
@SuppressLint("ViewConstructor")
class Tile(
    ctx: Context,
    val key: String,
    name: String,
    banner: Drawable?,
    icon: Drawable?,
    w: Int,
    h: Int,
    private val round: Boolean = false,
    tint: Int = CARD,
    /** How dark it is when you're not on it. Higher for hidden apps and unplugged inputs. */
    private val rest: Float = 0.28f,
) : FrameLayout(ctx) {

    /** The card itself shows the name (an app without a TV banner), so it isn't repeated underneath. */
    private val named = if (banner == null && !round && h >= ctx.dp(80)) name else null
    private val radius = if (round) h / 2f else ctx.dp(if (h > ctx.dp(70)) 12 else 9).toFloat()
    private val box = FrameLayout(ctx).apply { clipChildren = false }
    private val shade = View(ctx).apply { setBackgroundColor(0xFF041017.toInt()); alpha = if (round) 0f else rest }
    private val ring = View(ctx).apply {
        background = GradientDrawable().apply { cornerRadius = radius + ctx.dp(5); setStroke(ctx.dp(2.5f), Color.WHITE) }
        visibility = View.INVISIBLE
    }
    private val nameView = ctx.label(15f, medium = true).apply {
        text = name; visibility = View.INVISIBLE
        isSingleLine = true; ellipsize = TextUtils.TruncateAt.END
    }

    /** The line under the tile: normally the app's name. */
    var name: CharSequence
        get() = nameView.text
        set(v) { nameView.text = v; showName() }

    /** Extra shade while the other row is the one in use. */
    var receded = false
        set(v) { if (field != v) { field = v; animateTo(hasFocus()) } }

    var lifted = false
        set(v) { field = v; animateTo(hasFocus() || v) }

    init {
        layoutParams = MarginLayoutParams(w, h)
        isFocusable = true
        isClickable = true
        isLongClickable = true
        clipChildren = false
        clipToPadding = false

        val m = LayoutParams.MATCH_PARENT
        val card = FrameLayout(ctx).apply {
            background = GradientDrawable().apply { cornerRadius = radius; setColor(if (round) 0xFF22333B.toInt() else tint) }
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
        }
        if (banner != null) {
            card.addView(ImageView(ctx).apply { setImageDrawable(banner); scaleType = ImageView.ScaleType.CENTER_CROP }, LayoutParams(m, m))
        } else {
            // Names under 14 sp can't be read from the couch, so small cards show the icon alone.
            val size = (h * if (round) 0.42f else if (named != null) 0.42f else 0.56f).toInt()
            card.addView(ImageView(ctx).apply { setImageDrawable(icon); scaleType = ImageView.ScaleType.FIT_CENTER },
                LayoutParams(size, size, Gravity.CENTER).apply { if (named != null) bottomMargin = ctx.dp(12) })
            if (named != null) card.addView(ctx.label(14f, medium = true, shadow = false).apply {
                text = name; maxLines = 1; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER
            }, LayoutParams(m, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
                bottomMargin = ctx.dp(10); leftMargin = ctx.dp(8); rightMargin = ctx.dp(8)
            })
        }
        card.addView(shade, LayoutParams(m, m))
        box.addView(card, LayoutParams(m, m))
        val out = ctx.dp(5)
        box.addView(ring, LayoutParams(w + out * 2, h + out * 2, Gravity.CENTER))
        addView(box, LayoutParams(w, h))
        addView(nameView, LayoutParams(maxOf(w, ctx.dp(200)), ctx.dp(22)).apply {   // fixed: below the tile there's no height left to wrap to
            topMargin = h + ctx.dp(13) })
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        if (gainFocus) {
            // Centred under the tile, except in the first column, where it lines up with the clock.
            val first = (parent as? ViewGroup)?.indexOfChild(this) == 0
            nameView.gravity = if (first) Gravity.START else Gravity.CENTER_HORIZONTAL
            (nameView.layoutParams as LayoutParams).gravity = Gravity.TOP or if (first) Gravity.START else Gravity.CENTER_HORIZONTAL
            nameView.requestLayout()
        }
        animateTo(gainFocus || lifted)
    }

    private fun animateTo(on: Boolean) {
        ring.visibility = if (on) View.VISIBLE else View.INVISIBLE
        showName()
        val s = if (lifted) 1.14f else if (on) 1.08f else 1f
        box.animate().scaleX(s).scaleY(s).translationX(0f).translationY(if (lifted) -context.dp(8).toFloat() else 0f)
            .setDuration(Motion.FOCUS).setInterpolator(Motion.out).start()
        val dark = if (on) 0f else if (receded) maxOf(rest, 0.6f) else if (round) 0f else rest
        shade.animate().alpha(dark).setDuration(Motion.FOCUS).start()
    }

    private fun showName() {
        nameView.visibility = if (ring.visibility == View.VISIBLE && nameView.text.toString() != named) View.VISIBLE else View.INVISIBLE
    }

    /** The end of the row: a small push that way, so the press is felt. */
    fun nudge(toRight: Boolean) {
        box.animate().cancel()
        box.scaleX = 1.08f; box.scaleY = 1.08f
        box.animate().translationX(context.dp(if (toRight) 7 else -7).toFloat()).setDuration(70).setInterpolator(Motion.out).withEndAction {
            box.animate().translationX(0f).setDuration(110).start()
        }.start()
    }
}

private fun Context.rowBackground() = StateListDrawable().apply {
    val r = dp(10).toFloat()
    addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply { cornerRadius = r; setColor(Color.WHITE) })
    addState(intArrayOf(), GradientDrawable().apply { cornerRadius = r; setColor(Color.TRANSPARENT) })
}

/**
 * A setting with choices: ‹ value › while you're on it. Left and Right step both ways and stop at
 * the ends (an arrow shows only where there's more that way); OK steps forward and wraps.
 */
fun Context.choiceRow(title: String, names: List<String>, start: Int, onPick: (Int) -> Unit): LinearLayout {
    var at = start.coerceIn(0, names.size - 1)
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = rowBackground()
        isFocusable = true; isClickable = true
        minimumHeight = dp(50)
        setPadding(dp(16), dp(8), dp(8), dp(8))
    }
    val t = label(17f, shadow = false).apply { text = title }
    val less = label(17f, shadow = false).apply { text = "‹"; setPadding(dp(8), 0, dp(6), 0) }
    val value = label(15f, shadow = false)
    val more = label(17f, shadow = false).apply { text = "›"; setPadding(dp(6), 0, dp(8), 0) }
    row.addView(t, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    row.addView(less); row.addView(value); row.addView(more)
    fun paint() {
        val f = row.hasFocus()
        value.text = names[at]
        t.setTextColor(if (f) INK else Color.WHITE)
        value.setTextColor(if (f) 0xC00B181E.toInt() else 0xB3FFFFFF.toInt())
        listOf(less, more).forEach { it.setTextColor(INK) }
        less.visibility = if (f && at > 0) View.VISIBLE else View.INVISIBLE
        more.visibility = if (f && at < names.size - 1) View.VISIBLE else View.INVISIBLE
    }
    fun pick(i: Int) { at = i; paint(); onPick(i) }
    fun step(by: Int) {
        if (at + by in names.indices) { pick(at + by); return }
        value.animate().translationX(dp(4 * by).toFloat()).setDuration(70).withEndAction { value.animate().translationX(0f).setDuration(110).start() }.start()
    }
    row.setOnFocusChangeListener { _, _ -> paint() }
    row.setOnClickListener { pick((at + 1) % names.size) }
    row.setOnKeyListener { _, code, e ->
        if (code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT) return@setOnKeyListener false
        if (e.action == KeyEvent.ACTION_DOWN) step(if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1)
        true
    }
    paint()
    return row
}

const val ACCENT = 0xFF80DACB.toInt()
private const val INK = 0xFF0B181E.toInt()

/**
 * The tick box (checklist) or round button (presets) at the edge of a row, as in the 2.8 mock-ups:
 * off is a grey outline; on is filled in the accent colour; both turn dark when the row is focused.
 */
class Mark(ctx: Context, private val round: Boolean) : View(ctx) {
    var on = false
        set(v) { field = v; invalidate() }
    var inverted = false
        set(v) { field = v; invalidate() }
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val path = android.graphics.Path()

    override fun onDraw(c: android.graphics.Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val size = minOf(w, h)
        val cx = w / 2; val cy = h / 2
        val outline = if (inverted) 0x800B181E.toInt() else 0x80FFFFFF.toInt()
        val fill = if (inverted) INK else ACCENT
        paint.style = android.graphics.Paint.Style.STROKE
        if (round) {
            paint.strokeWidth = if (on) size * 0.32f else size * 0.1f
            paint.color = if (on) fill else outline
            c.drawCircle(cx, cy, (size - paint.strokeWidth) / 2, paint)
            return
        }
        val stroke = size * 0.1f
        val r = android.graphics.RectF(cx - size / 2 + stroke / 2, cy - size / 2 + stroke / 2, cx + size / 2 - stroke / 2, cy + size / 2 - stroke / 2)
        if (on) {
            paint.style = android.graphics.Paint.Style.FILL; paint.color = fill
            c.drawRoundRect(r, size * 0.22f, size * 0.22f, paint)
            paint.style = android.graphics.Paint.Style.STROKE; paint.strokeWidth = size * 0.12f
            paint.strokeCap = android.graphics.Paint.Cap.ROUND; paint.strokeJoin = android.graphics.Paint.Join.ROUND
            paint.color = if (inverted) ACCENT else INK
            path.reset()
            path.moveTo(cx - size * 0.24f, cy + size * 0.02f); path.lineTo(cx - size * 0.06f, cy + size * 0.2f); path.lineTo(cx + size * 0.26f, cy - size * 0.18f)
            c.drawPath(path, paint)
        } else {
            paint.strokeWidth = stroke; paint.color = outline
            c.drawRoundRect(r, size * 0.22f, size * 0.22f, paint)
        }
    }
}

/**
 * Every other row in the side panel: an optional lead (a colour swatch or tick box), the title with
 * an optional line under it, then an optional value and mark. White with dark text when focused.
 */
fun Context.richRow(
    title: String,
    sub: String? = null,
    value: String? = null,
    lead: View? = null,
    mark: Mark? = null,
    titleColor: Int = Color.WHITE,
): LinearLayout {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = rowBackground()
        isFocusable = true; isClickable = true
        minimumHeight = dp(50)
        setPadding(dp(16), dp(8), dp(16), dp(8))
    }
    if (lead != null) row.addView(lead, (lead.layoutParams as? LinearLayout.LayoutParams ?: LinearLayout.LayoutParams(dp(18), dp(18))).apply { rightMargin = dp(14) })
    val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val t = label(17f, shadow = false).apply { text = title }
    col.addView(t)
    val s = sub?.let { label(14f, shadow = false).apply { text = it; setPadding(0, dp(3), 0, 0) } }
    s?.let { col.addView(it) }
    row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    val v = value?.let { label(15f, shadow = false).apply { text = it; tag = "value"; setPadding(dp(12), 0, 0, 0) } }
    v?.let { row.addView(it) }
    if (mark != null) row.addView(mark, LinearLayout.LayoutParams(dp(18), dp(18)).apply { leftMargin = dp(14) })
    val leadMark = lead as? Mark
    val paint = { focused: Boolean ->
        t.setTextColor(if (focused) INK else titleColor)
        s?.setTextColor(if (focused) 0xB30B181E.toInt() else 0xA8FFFFFF.toInt())
        v?.setTextColor(if (focused) 0xC00B181E.toInt() else 0xB3FFFFFF.toInt())
        mark?.inverted = focused
        leadMark?.inverted = focused
    }
    paint(false)
    row.setOnFocusChangeListener { _, f -> paint(f) }
    return row
}

fun ViewGroup.setRowValue(v: String) { (findViewWithTag<TextView>("value"))?.text = v }

/** A rounded colour swatch for a preset row (stands in for a thumbnail, as in the mock-up). */
fun Context.swatch(colors: IntArray, orientation: GradientDrawable.Orientation = GradientDrawable.Orientation.TL_BR, glyph: String? = null): View {
    val bg = GradientDrawable(orientation, colors).apply { cornerRadius = dp(7).toFloat() }
    val v: View = if (glyph == null) View(this) else TextView(this).apply {
        text = glyph; gravity = Gravity.CENTER; setTextColor(0x99FFFFFF.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
    }
    v.background = bg
    v.layoutParams = LinearLayout.LayoutParams(dp(58), dp(34))
    return v
}
