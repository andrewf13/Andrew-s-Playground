package com.drift.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

fun Context.dp(v: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()
fun Context.dp(v: Int): Int = dp(v.toFloat())

private val ease = DecelerateInterpolator(2.2f)

/**
 * A rounded 16:9 card. Shows the app's TV banner when it has one; otherwise the icon on a frosted
 * card with the name, so phone-style apps still look deliberate.
 */
@SuppressLint("ViewConstructor")
class Tile(
    ctx: Context,
    val key: String,
    val label: String,
    banner: Drawable?,
    icon: Drawable?,
    w: Int,
    h: Int,
    private val focusScale: Float,
    glyph: Boolean = false,
    /** Brightness when not focused; hidden apps in All apps use a much dimmer value. */
    private val restAlpha: Float = 0.78f,
) : FrameLayout(ctx) {

    private val radius = ctx.dp(if (h > ctx.dp(90)) 14 else 10).toFloat()
    private val ring = GradientDrawable().apply {
        cornerRadius = radius
        setStroke(ctx.dp(2.5f), Color.WHITE)
        setColor(Color.TRANSPARENT)
        alpha = 0
    }
    var lifted = false
        set(v) { field = v; animateTo(hasFocus() || v) }

    init {
        layoutParams = MarginLayoutParams(w, h)
        isFocusable = true
        isClickable = true
        isLongClickable = true
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, radius)
        }
        foreground = ring
        alpha = restAlpha

        if (banner != null) {
            addView(ImageView(ctx).apply { setImageDrawable(banner); scaleType = ImageView.ScaleType.CENTER_CROP },
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        } else {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0x4DFFFFFF, 0x1AFFFFFF)).apply { cornerRadius = radius }
            val iconSize = (h * if (glyph) 0.30f else 0.42f).toInt()
            addView(ImageView(ctx).apply { setImageDrawable(icon); scaleType = ImageView.ScaleType.FIT_CENTER },
                LayoutParams(iconSize, iconSize, Gravity.CENTER).apply { bottomMargin = if (glyph) 0 else h / 9 })
            if (!glyph) addView(TextView(ctx).apply {
                text = label
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, h * 0.12f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
            }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = h / 10; leftMargin = h / 10; rightMargin = h / 10
            })
        }
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        animateTo(gainFocus || lifted)
    }

    private fun animateTo(on: Boolean) {
        val s = if (lifted) focusScale + 0.06f else if (on) focusScale else 1f
        animate().scaleX(s).scaleY(s).alpha(if (on) 1f else restAlpha)
            .translationZ(if (on) context.dp(14).toFloat() else 0f)
            .translationY(if (lifted) -context.dp(8).toFloat() else 0f)
            .setDuration(170).setInterpolator(ease).start()
        ring.alpha = if (on) 255 else 0
    }
}

/** Focusable text row used in the sheets (settings, app options), with an optional small line under the title. */
fun Context.sheetRow(title: String, value: String? = null, sub: String? = null): FrameLayout {
    val r = dp(12).toFloat()
    val bg = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply { cornerRadius = r; setColor(Color.WHITE) })
        addState(intArrayOf(), GradientDrawable().apply { cornerRadius = r; setColor(Color.TRANSPARENT) })
    }
    val row = FrameLayout(this).apply {
        background = bg
        isFocusable = true; isClickable = true
        setPadding(dp(18), dp(12), dp(18), dp(12))
    }
    val t = TextView(this).apply {
        text = title; tag = "title"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    val s = sub?.let { TextView(this).apply {
        text = it; tag = "sub"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setPadding(0, dp(2), 0, 0)
    } }
    val left: View = if (s == null) t else LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; addView(t); addView(s)
    }
    row.addView(left, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.START or Gravity.CENTER_VERTICAL))
    val v = TextView(this).apply {
        text = value ?: ""; tag = "value"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        visibility = if (value == null) View.GONE else View.VISIBLE
    }
    row.addView(v, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL))
    val paint = { focused: Boolean ->
        t.setTextColor(if (focused) 0xFF0B0F17.toInt() else Color.WHITE)
        v.setTextColor(if (focused) 0xB30B0F17.toInt() else 0x99FFFFFF.toInt())
        s?.setTextColor(if (focused) 0x990B0F17.toInt() else 0x80FFFFFF.toInt())
    }
    paint(false)
    row.setOnFocusChangeListener { _, f -> paint(f) }
    return row
}

fun android.view.ViewGroup.setRowValue(v: String) { (findViewWithTag<TextView>("value"))?.text = v }
fun android.view.ViewGroup.setRowSub(v: String) { (findViewWithTag<TextView>("sub"))?.text = v }

const val ACCENT = 0xFF80DACB.toInt()
private const val INK = 0xFF0B0F17.toInt()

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
        val outline = if (inverted) 0x800B0F17.toInt() else 0x80FFFFFF.toInt()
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
 * A richer sheet row: optional lead view (a colour swatch or a tick box), title with an optional
 * line under it, then an optional value and an optional mark (round button) on the right.
 * Focused rows turn white with dark text, like sheetRow. [onFocus] is called on every focus change.
 */
fun Context.richRow(
    title: String,
    sub: String? = null,
    value: String? = null,
    lead: View? = null,
    mark: Mark? = null,
    titleColor: Int = Color.WHITE,
    onFocus: ((Boolean) -> Unit)? = null,
): LinearLayout {
    val r = dp(12).toFloat()
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply { cornerRadius = r; setColor(Color.WHITE) })
            addState(intArrayOf(), GradientDrawable().apply { cornerRadius = r; setColor(Color.TRANSPARENT) })
        }
        isFocusable = true; isClickable = true
        setPadding(dp(14), dp(9), dp(16), dp(9))
    }
    if (lead != null) row.addView(lead, (lead.layoutParams as? LinearLayout.LayoutParams ?: LinearLayout.LayoutParams(dp(18), dp(18))).apply { rightMargin = dp(14) })
    val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val t = TextView(this).apply {
        text = title; tag = "title"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    col.addView(t)
    val s = sub?.let { TextView(this).apply {
        text = it; tag = "sub"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setPadding(0, dp(2), 0, 0)
    } }
    s?.let { col.addView(it) }
    row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    val v = value?.let { TextView(this).apply {
        text = it; tag = "value"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setPadding(dp(12), 0, 0, 0)
    } }
    v?.let { row.addView(it) }
    if (mark != null) row.addView(mark, LinearLayout.LayoutParams(dp(18), dp(18)).apply { leftMargin = dp(14) })
    val leadMark = lead as? Mark
    val paint = { focused: Boolean ->
        t.setTextColor(if (focused) INK else titleColor)
        s?.setTextColor(if (focused) 0x990B0F17.toInt() else 0x80FFFFFF.toInt())
        v?.setTextColor(if (focused) 0xB30B0F17.toInt() else 0x99FFFFFF.toInt())
        mark?.inverted = focused
        leadMark?.inverted = focused
    }
    paint(false)
    row.setOnFocusChangeListener { _, f -> paint(f); onFocus?.invoke(f) }
    return row
}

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
