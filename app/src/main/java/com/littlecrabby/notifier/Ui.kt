package com.littlecrabby.notifier

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import kotlin.math.roundToInt

const val FILL = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/** The colours of one theme. */
class Skin(val dark: Boolean, val bg: Int, val card: Int, val text: Int, val sub: Int, val line: Int, val chip: Int, val fill: Int, val ink: Int) {
    /** The accent, adjusted so that words in it can be read on a card. */
    val accent = Tone.readable(fill, card)

    companion object {
        val grounds = listOf("Auto", "Light", "Dark", "Black")
        val accents = listOf("Wallpaper", "Orange", "Plain", "Custom")
        private fun hex(v: Long) = v.toInt()

        /** The colour that marks this app's notifications: the accent, or a quiet grey when the accent is black or white. */
        fun mark(c: Context): Int = if (Store.accent(c) == "Plain") hex(0xFF4A4A50) else of(c).fill

        fun of(c: Context): Skin {
            val night = c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            val ground = Store.ground(c)
            val dark = when (ground) { "Light" -> false; "Auto" -> night; else -> true }
            val accent = Store.accent(c)
            val wall = accent == "Wallpaper"
            fun sys(id: Int) = c.getColor(id)
            val fill = when (accent) {
                "Wallpaper" -> sys(if (dark) android.R.color.system_accent1_200 else android.R.color.system_accent1_600)
                "Plain" -> if (dark) hex(0xFFF7F7F8) else hex(0xFF1A1A1C)
                "Custom" -> Store.custom(c)
                else -> hex(0xFFFF9500)
            }
            val ink = if (accent == "Orange") hex(0xFF1F1200) else Tone.on(fill)
            return when {
                !dark && wall -> Skin(false, sys(android.R.color.system_accent2_50), sys(android.R.color.system_neutral1_10), sys(android.R.color.system_neutral1_900), sys(android.R.color.system_neutral2_700), sys(android.R.color.system_neutral2_100), sys(android.R.color.system_accent2_100), fill, ink)
                !dark -> Skin(false, hex(0xFFF0F1F4), Color.WHITE, hex(0xFF1A1A1C), hex(0xFF5A5A61), hex(0xFFE2E3E8), hex(0xFFE9EAEE), fill, ink)
                ground == "Black" -> Skin(true, Color.BLACK, hex(0xFF1A1A1C), hex(0xFFF7F7F8), hex(0xFFB4B4BB), hex(0xFF2F2F33), hex(0xFF2A2A2D), fill, ink)
                wall -> Skin(true, sys(android.R.color.system_neutral1_900), sys(android.R.color.system_neutral1_800), hex(0xFFF7F7F8), sys(android.R.color.system_neutral2_200), sys(android.R.color.system_neutral2_700), sys(android.R.color.system_neutral2_700), fill, ink)
                else -> Skin(true, hex(0xFF141416), hex(0xFF222225), hex(0xFFF7F7F8), hex(0xFFB8B8BF), hex(0xFF38383D), hex(0xFF34343A), fill, ink)
            }
        }
    }
}

/** Sets the size and margins of a view inside a row or column. */
fun <T : View> T.sized(w: Int = FILL, h: Int = WRAP, weight: Float = 0f, l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0): T {
    layoutParams = LinearLayout.LayoutParams(w, h, weight).apply { setMargins(l, t, r, b) }
    return this
}

/** A piece of text that screen readers announce as a button. */
class Press(c: Context) : TextView(c) {
    override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"
}

/** Round corners for a view of any size. */
class Round(private val radius: Float) : ViewOutlineProvider() {
    override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, radius)
}

/** Makes the parts that every screen is built from. */
class Ui(val c: Activity, val s: Skin) {
    private val density = c.resources.displayMetrics.density
    fun dp(v: Number) = (v.toFloat() * density).roundToInt()

    fun round(color: Int, radius: Number) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun ring(color: Int, edge: Int, width: Int) = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color); if (width > 0) setStroke(width, edge) }

    /** Adds the ripple that shows a touch. */
    fun touch(look: Drawable?, radius: Number, ink: Int = s.text): Drawable = RippleDrawable(ColorStateList.valueOf(Tone.alpha(ink, .18f)), look, round(Color.WHITE, radius))

    fun face(weight: Int): Typeface = Typeface.create(Typeface.DEFAULT, weight, false)

    fun text(t: CharSequence, size: Number = 17, color: Int = s.text, weight: Int = 400) = TextView(c).apply { style(size, color, weight); text = t }

    private fun TextView.style(size: Number, color: Int, weight: Int) {
        textSize = size.toFloat(); setTextColor(color); typeface = face(weight); includeFontPadding = false
        setLineSpacing(dp(3).toFloat(), 1f)
    }

    fun column(vararg v: View, gap: Int = 0) = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        v.forEachIndexed { i, x -> if (x.layoutParams == null) x.sized(); if (i > 0 && gap > 0) (x.layoutParams as LinearLayout.LayoutParams).topMargin += dp(gap); addView(x) }
    }

    fun line(vararg v: View, gap: Int = 0) = LinearLayout(c).apply {
        gravity = Gravity.CENTER_VERTICAL
        v.forEachIndexed { i, x -> if (x.layoutParams == null) x.sized(WRAP); if (i > 0 && gap > 0) (x.layoutParams as LinearLayout.LayoutParams).marginStart += dp(gap); addView(x) }
    }

    fun title(t: String) = text(t, 32, weight = 700).sized(l = dp(12), t = dp(36), b = dp(14)).apply { isAccessibilityHeading = true }
    fun section(t: String) = text(t, 15, s.sub, 600).sized(l = dp(12), t = dp(20), b = dp(10)).apply { isAccessibilityHeading = true }
    fun head(t: String) = text(t, 19, weight = 700).apply { isAccessibilityHeading = true }

    /** A rounded card. */
    fun card(vararg v: View, pad: Int = 18, gap: Int = 12) = column(*v, gap = gap).apply {
        background = round(s.card, 26); clipToOutline = true
        setPadding(dp(20), dp(pad), dp(20), dp(pad)); sized(b = dp(12))
    }

    /** A card with a thin line between its rows. */
    fun rows(vararg v: View) = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        background = round(s.card, 26); clipToOutline = true
        sized(b = dp(12))
        v.forEachIndexed { i, x ->
            if (i > 0) addView(View(c).apply { setBackgroundColor(s.line) }.sized(h = maxOf(1, dp(1)), l = dp(20), r = dp(20)))
            addView(x.sized())
        }
    }

    fun row(name: CharSequence, below: CharSequence? = null, end: View? = null, start: View? = null, weight: Int = 500, press: (() -> Unit)? = null) = LinearLayout(c).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(if (below == null) 58 else 74)
        setPadding(dp(20), dp(10), dp(if (end is Switch) 16 else 20), dp(10))
        if (start != null) addView(start, LinearLayout.LayoutParams(start.layoutParams?.width ?: WRAP, start.layoutParams?.height ?: WRAP).apply { marginEnd = dp(14) })
        val words = column(text(name, 17, weight = weight).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
        if (!below.isNullOrEmpty()) words.addView(text(below, 14, s.sub).apply { maxLines = 3; ellipsize = TextUtils.TruncateAt.END }.sized(t = dp(3)))
        addView(words.sized(0, WRAP, 1f))
        if (end != null) addView(end, LinearLayout.LayoutParams(end.layoutParams?.width ?: WRAP, end.layoutParams?.height ?: WRAP).apply { marginStart = dp(12) })
        if (press != null) { background = touch(null, 0); setOnClickListener { press() } }
    }

    fun value(name: String, now: String, press: () -> Unit) = row(name, end = text(now, 16, s.accent, 600).apply { maxWidth = dp(190); maxLines = 2; gravity = Gravity.END; ellipsize = TextUtils.TruncateAt.END }, weight = 400, press = press)

    fun next(name: String, below: String?, press: () -> Unit) = row(name, below, icon(R.drawable.ui_next, s.sub, 20), press = press)

    fun toggle(name: String, below: String? = null, on: Boolean, change: (Boolean) -> Unit): View {
        val sw = switch(on, change)
        return row(name, below, sw, weight = 400) { sw.toggle() }.apply { sw.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES; sw.contentDescription = name }
    }

    fun switch(on: Boolean, change: (Boolean) -> Unit) = Switch(c).apply {
        val lit = if (s.fill == 0xFFFF9500.toInt()) 0xFFC97400.toInt() else s.fill
        fun track(color: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(14).toFloat(); setSize(dp(50), dp(28)) }
        trackDrawable = StateListDrawable().apply { addState(intArrayOf(android.R.attr.state_checked), track(lit)); addState(intArrayOf(), track(if (s.dark) 0xFF55555C.toInt() else 0xFFA9A9B2.toInt())) }
        fun knob(color: Int) = InsetDrawable(GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color); setSize(dp(22), dp(22)) }, dp(3))
        thumbDrawable = StateListDrawable().apply { addState(intArrayOf(android.R.attr.state_checked), knob(if (Tone.light(lit) > .72) 0xFF141416.toInt() else Color.WHITE)); addState(intArrayOf(), knob(Color.WHITE)) }
        thumbTintList = null; trackTintList = null
        switchMinWidth = dp(50); showText = false; background = null; minimumHeight = dp(44); setPadding(0, 0, 0, 0)
        isChecked = on
        setOnCheckedChangeListener { _, v -> change(v) }
    }

    fun icon(id: Int, color: Int = s.text, size: Int = 24) = ImageView(c).apply { setImageResource(id); setColorFilter(color, PorterDuff.Mode.SRC_IN); sized(dp(size), dp(size)) }

    /** A tappable icon with a name for screen readers. */
    fun tap(id: Int, name: String, color: Int = s.text, press: () -> Unit) = ImageView(c).apply {
        setImageResource(id); setColorFilter(color, PorterDuff.Mode.SRC_IN); scaleType = ImageView.ScaleType.CENTER_INSIDE
        contentDescription = name; setPadding(dp(11), dp(11), dp(11), dp(11)); background = touch(null, 24); setOnClickListener { press() }
        sized(dp(48), dp(48))
    }

    /** The round icon in front of a notification. */
    fun badge(item: Item, size: Int = 42): View = ImageView(c).apply {
        setImageDrawable(android.graphics.drawable.Icon.createWithAdaptiveBitmap(Images.face(c, item)).loadDrawable(c)); sized(dp(size), dp(size))
    }

    /** The app's own logo, as notifications show it. */
    fun logo(size: Int): View = ImageView(c).apply { setImageDrawable(c.packageManager.getApplicationIcon(c.packageName)); sized(dp(size), dp(size)) }

    fun button(t: String, strong: Boolean = false, height: Int = 54, onCard: Boolean = false, press: () -> Unit) = Press(c).apply {
        style(16, if (strong) s.ink else s.text, if (strong) 700 else 600)
        text = t; gravity = Gravity.CENTER; maxLines = 2; setPadding(dp(14), 0, dp(14), 0)
        background = touch(round(if (strong) s.fill else if (onCard) s.chip else s.card, height / 2f), height / 2f, if (strong) s.ink else s.text)
        setOnClickListener { press() }
        sized(FILL, dp(height))
    }

    fun small(t: String, strong: Boolean = false, color: Int = s.accent, press: () -> Unit) = button(t, strong, 44, true, press).apply {
        textSize = 15f; if (!strong) setTextColor(color); setPadding(dp(16), 0, dp(16), 0); minWidth = dp(70); sized(WRAP, dp(44))
    }

    /** A row of choices where one is picked. */
    fun choose(names: List<String>, now: Int, faces: List<Typeface>? = null, pick: (Int) -> Unit): View {
        val box = LinearLayout(c).apply { background = round(s.chip, 22); setPadding(dp(4), dp(4), dp(4), dp(4)) }
        var picked = now
        fun paint() = names.indices.forEach { i ->
            (box.getChildAt(i) as Press).apply {
                val on = i == picked
                setTextColor(if (on) s.ink else s.text); background = touch(round(if (on) s.fill else Color.TRANSPARENT, 18), 18, if (on) s.ink else s.text); isSelected = on
            }
        }
        names.forEachIndexed { i, n ->
            box.addView(Press(c).apply {
                style(15, s.text, 600); if (faces != null) typeface = faces[i]
                text = n; gravity = Gravity.CENTER; maxLines = 1
                setOnClickListener { picked = i; paint(); pick(i) }
            }.sized(0, dp(44), 1f))
        }
        paint()
        return box
    }

    /** Buttons in a grid that can each be on or off. [lit] is asked again after every press. */
    fun chips(names: List<String>, columns: Int = 3, lit: (Int) -> Boolean, press: (Int) -> Unit): View {
        val all = ArrayList<Press>()
        fun paint() = all.forEachIndexed { i, v -> val on = lit(i); v.setTextColor(if (on) s.ink else s.text); v.background = touch(round(if (on) s.fill else s.chip, 24), 24, if (on) s.ink else s.text); v.isSelected = on }
        val lines = names.chunked(columns).map { part ->
            LinearLayout(c).apply {
                part.forEachIndexed { k, n ->
                    val i = all.size
                    val v = Press(c).apply { style(15, s.text, 600); text = n; gravity = Gravity.CENTER; maxLines = 1; setPadding(dp(4), 0, dp(4), 0); setOnClickListener { press(i); paint() } }
                    all += v
                    addView(v.sized(0, dp(46), 1f, l = if (k > 0) dp(8) else 0))
                }
                repeat(columns - part.size) { addView(View(c).sized(0, dp(46), 1f, l = dp(8))) }
            }
        }
        paint()
        return column(*lines.toTypedArray(), gap = 8)
    }

    val colours = listOf("White" to 0xFFFFFFFF, "Sand" to 0xFFFFC178, "Orange" to 0xFFFF9500, "Sky" to 0xFF9BD1FF, "Mint" to 0xFFA8E0B4, "Navy" to 0xFF1B2F45, "Black" to 0xFF000000).map { it.first to it.second.toInt() }

    /** Round colour buttons, ending with one that opens every colour. [none] adds a ✕ in front, and says what it stands for. */
    fun swatches(name: String, now: Int, none: String? = null, pick: (Int) -> Unit): View {
        val list = if (none == null) colours else listOf(none to 0) + colours.filter { it.first != "Sand" }
        val box = LinearLayout(c)
        var picked = now
        fun paint() {
            box.removeAllViews()
            fun dot(title: String, color: Int, on: Boolean, mark: Int?, press: () -> Unit) = box.addView(FrameLayout(c).apply {
                addView(ImageView(c).apply {
                    background = if (on) InsetDrawable(ring(color, 0, 0), dp(3)).let { inner -> android.graphics.drawable.LayerDrawable(arrayOf(ring(Color.TRANSPARENT, s.accent, dp(2)), inner)) } else InsetDrawable(ring(color, if (s.dark) 0xFF6A6A72.toInt() else 0xFFB9B9C2.toInt(), dp(1)), dp(3))
                    if (mark != null) { setImageResource(mark); setColorFilter(if (color == s.chip) s.text else Tone.on(color), PorterDuff.Mode.SRC_IN); setPadding(dp(10), dp(10), dp(10), dp(10)) }
                }, FrameLayout.LayoutParams(dp(38), dp(38), Gravity.CENTER))
                contentDescription = "$name: $title" + if (on) ", picked" else ""
                isClickable = true; isFocusable = true; background = touch(null, 24); setOnClickListener { press() }
            }.sized(0, dp(48), 1f))
            list.forEach { (n, color) -> dot(n, if (color == 0) s.chip else color, picked == color, if (color == 0) R.drawable.ui_close else null) { picked = color; paint(); pick(color) } }
            val own = list.none { it.second == picked }
            dot("any colour", if (own) picked else s.chip, own, R.drawable.ui_plus) { colour(name, if (picked == 0) colours[2].second else picked) { picked = it; paint(); pick(it) } }
        }
        paint()
        return box
    }

    /**
     * A box for typing a number. One outside [limits] becomes the nearest one inside.
     * A number with decimals is kept as a whole one: with [whole] 100, 135 stands for 1.35.
     */
    inner class NumberBox(private val limits: IntRange, now: Int, private val whole: Int = 1, change: (Int) -> Unit) {
        private var value = now.coerceIn(limits)
        private var writing = false   // the box is being filled in here, not by the person
        val view = EditText(c)

        init {
            view.apply {
                id = View.generateViewId(); style(16, s.accent, 600); setText(words(value)); gravity = Gravity.CENTER
                background = round(s.chip, 14); setPadding(dp(10), 0, dp(10), 0); minWidth = dp(64); minHeight = dp(40); maxLines = 1
                inputType = InputType.TYPE_CLASS_NUMBER or if (whole > 1) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0
                imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
                filters = arrayOf(InputFilter.LengthFilter(5)); setSelectAllOnFocus(true)
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, n: Int) {}
                    override fun onTextChanged(t: CharSequence?, a: Int, b: Int, n: Int) {}
                    override fun afterTextChanged(t: Editable) {
                        if (writing) return
                        val typed = t.toString().replace(',', '.').toDoubleOrNull() ?: return
                        val v = (typed * whole).coerceIn(limits.first.toDouble(), limits.last.toDouble()).roundToInt()
                        if (v != value) { value = v; change(v) }
                    }
                })
                setOnFocusChangeListener { _, has -> if (!has) show(value) }   // a number that was too big or too small shows what it became
                setOnEditorActionListener { v, _, _ -> v.clearFocus(); c.window.insetsController?.hide(WindowInsets.Type.ime()); true }
            }
        }

        fun words(v: Int): String = java.math.BigDecimal(v).divide(java.math.BigDecimal(whole)).stripTrailingZeros().toPlainString()

        fun show(v: Int) { value = v; if (view.text.toString() != words(v)) { writing = true; view.setText(words(v)); writing = false } }
    }

    /** A slider with a box for the exact number. The slider itself moves by [step]. */
    fun slider(name: String, limits: IntRange, now: Int, unit: String = "", whole: Int = 1, step: Int = 1, change: (Int) -> Unit): View {
        val bar = SeekBar(c)
        lateinit var box: NumberBox
        fun told(v: Int) { bar.stateDescription = box.words(v) + unit }
        box = NumberBox(limits, now, whole) { v -> bar.progress = v / step; told(v); change(v) }
        bar.apply {
            min = (limits.first + step - 1) / step; max = limits.last / step; progress = now.coerceIn(limits) / step
            progressTintList = ColorStateList.valueOf(s.fill); thumbTintList = ColorStateList.valueOf(s.fill); progressBackgroundTintList = ColorStateList.valueOf(if (s.dark) 0xFF77777F.toInt() else 0xFFA9A9B2.toInt())
            contentDescription = name; minimumHeight = dp(44)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(b: SeekBar, v: Int, user: Boolean) { if (user) (v * step).coerceIn(limits).let { box.show(it); told(it); change(it) } }
                override fun onStartTrackingTouch(b: SeekBar) { b.parent?.requestDisallowInterceptTouchEvent(true); box.view.clearFocus() }
                override fun onStopTrackingTouch(b: SeekBar) {}
            })
        }
        told(now.coerceIn(limits))
        val label = text(name).apply { labelFor = box.view.id }
        return column(line(label.sized(0, WRAP, 1f), box.view.sized(WRAP, dp(40)), text(unit, 16, s.sub).apply { if (unit.isEmpty()) visibility = View.GONE }.sized(WRAP, l = dp(6))), bar.sized(l = -dp(8), r = -dp(8)))
    }

    /** A round mark that shows whether something is picked. */
    fun check(on: Boolean, size: Int = 26): View = ImageView(c).apply {
        background = if (on) ring(s.fill, 0, 0) else ring(Color.TRANSPARENT, s.sub, dp(2))
        if (on) { setImageResource(R.drawable.ic_tick); setColorFilter(s.ink, PorterDuff.Mode.SRC_IN); setPadding(dp(5), dp(5), dp(5), dp(5)) }
        sized(dp(size), dp(size))
    }

    fun field(name: String, now: String, lines: Int = 1, type: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, change: (String) -> Unit) = EditText(c).apply {
        style(17, s.text, if (lines == 1) 600 else 400)
        hint = name; setHintTextColor(Tone.mix(s.sub, s.chip, .25f)); contentDescription = null
        background = round(s.chip, 16); setPadding(dp(16), dp(13), dp(16), dp(13))
        inputType = if (lines > 1) type or InputType.TYPE_TEXT_FLAG_MULTI_LINE else type
        minLines = lines; if (lines > 1) maxLines = 8 else maxLines = 1
        gravity = if (lines > 1) Gravity.TOP or Gravity.START else Gravity.CENTER_VERTICAL or Gravity.START
        setText(now)
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, n: Int) {}
            override fun onTextChanged(t: CharSequence?, a: Int, b: Int, n: Int) {}
            override fun afterTextChanged(t: Editable) = change(t.toString())
        })
    }

    fun wheel(name: String, from: Int, to: Int, now: Int, show: (Int) -> String, change: (Int) -> Unit) = NumberPicker(c).apply {
        minValue = from; maxValue = to; wrapSelectorWheel = true
        displayedValues = (from..to).map(show).toTypedArray(); value = now
        textColor = s.text; textSize = dp(34).toFloat(); selectionDividerHeight = 0; contentDescription = name
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        setOnValueChangedListener { _, _, v -> change(v) }
    }

    // Sheets that slide over the bottom of the screen

    fun sheet(title: String, fill: (Dialog) -> List<View>): Dialog {
        val d = Dialog(c, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)
        val body = column(text(title, 22, weight = 700).apply { isAccessibilityHeading = true }, *fill(d).toTypedArray(), gap = 14).apply { setPadding(dp(20), dp(24), dp(20), dp(20)) }
        val scroll = ScrollView(c).apply { background = round(if (s.dark) Tone.mix(s.card, Color.WHITE, .03f) else s.card, 30); clipToOutline = true; addView(body); isVerticalScrollBarEnabled = false }
        d.setContentView(FrameLayout(c).apply { setPadding(dp(10), dp(10), dp(10), dp(10)); addView(scroll, FrameLayout.LayoutParams(FILL, WRAP)) })
        d.window!!.apply { setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT)); setLayout(FILL, WRAP); setGravity(Gravity.BOTTOM); setDimAmount(.6f) }
        d.show()
        return d
    }

    fun pick(title: String, names: List<String>, now: Int, done: (Int) -> Unit) = sheet(title) { d ->
        listOf(column(*names.mapIndexed { i, n ->
            row(n, end = if (i == now) icon(R.drawable.ic_tick, s.accent, 22) else null, weight = if (i == now) 700 else 400) { d.dismiss(); done(i) }.apply { setPadding(dp(4), dp(8), dp(4), dp(8)); minimumHeight = dp(52) }
        }.toTypedArray()))
    }

    fun ask(title: String, words: String, yes: String, done: () -> Unit) = sheet(title) { d ->
        listOf(text(words, 16, s.sub), line(button("Cancel", onCard = true) { d.dismiss() }.sized(0, dp(52), 1f), button(yes, true) { d.dismiss(); done() }.sized(0, dp(52), 1f), gap = 10))
    }

    /** Minutes, from a list or typed in. */
    fun minutes(title: String, list: List<Int>, now: Int, done: (Int) -> Unit): Dialog {
        val own = now !in list
        return pick(title, list.map(Poster::span) + if (own) "Other: ${Poster.span(now)}" else "Other", if (own) list.size else list.indexOf(now)) { i ->
            if (i < list.size) done(list[i]) else sheet(title) { d ->
                var n = maxOf(1, now)
                listOf(field("Minutes", n.toString(), type = InputType.TYPE_CLASS_NUMBER) { n = it.toIntOrNull() ?: 0 }, button("Set", true) { if (n in 1..525_600) { d.dismiss(); done(n) } })
            }
        }
    }

    fun colour(title: String, now: Int, done: (Int) -> Unit) = sheet(title) { d ->
        var color = now
        lateinit var code: EditText
        var typing = false
        val board = ColourBoard(c, now) { color = it; if (!typing) code.setText(String.format("%06X", it and 0xFFFFFF)) }
        code = field("Colour code", String.format("%06X", now and 0xFFFFFF), type = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) { t ->
            t.trim().removePrefix("#").takeIf { it.length == 6 }?.toIntOrNull(16)?.let { v -> val x = v or 0xFF000000.toInt(); if (x != color) { typing = true; color = x; board.set(x); typing = false } }
        }
        listOf(board.sized(FILL, dp(260)), code, line(button("Cancel", onCard = true) { d.dismiss() }.sized(0, dp(52), 1f), button("Use colour", true) { d.dismiss(); done(color) }.sized(0, dp(52), 1f), gap = 10))
    }
}

/** Every colour: a square for strength and brightness, and a bar for the hue. */
class ColourBoard(c: Context, now: Int, private val change: (Int) -> Unit) : View(c) {
    private val hsv = FloatArray(3).also { Color.colorToHSV(now, it) }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val u = c.resources.displayMetrics.density
    private var onBar = false
    private val barTop get() = height - 36 * u
    private val squareEnd get() = barTop - 18 * u

    init { contentDescription = "Colour square and hue bar. You can also type a colour code below." }

    fun set(color: Int) { Color.colorToHSV(color, hsv); invalidate(); change(color) }

    override fun onDraw(g: Canvas) {
        val w = width.toFloat(); val r = 18 * u
        val hue = Color.HSVToColor(floatArrayOf(hsv[0], 1f, 1f))
        paint.shader = ComposeShader(LinearGradient(0f, 0f, 0f, squareEnd, Color.WHITE, Color.BLACK, Shader.TileMode.CLAMP), LinearGradient(0f, 0f, w, 0f, Color.WHITE, hue, Shader.TileMode.CLAMP), PorterDuff.Mode.MULTIPLY)
        g.drawRoundRect(0f, 0f, w, squareEnd, r, r, paint)
        paint.shader = LinearGradient(0f, 0f, w, 0f, IntArray(7) { Color.HSVToColor(floatArrayOf(it * 60f % 360f, 1f, 1f)) }, null, Shader.TileMode.CLAMP)
        g.drawRoundRect(0f, barTop, w, height.toFloat(), r, r, paint)
        paint.shader = null
        knob(g, (hsv[1] * w).coerceIn(12 * u, w - 12 * u), ((1 - hsv[2]) * squareEnd).coerceIn(12 * u, squareEnd - 12 * u), Color.HSVToColor(hsv))
        knob(g, (hsv[0] / 360f * w).coerceIn(18 * u, w - 18 * u), barTop + 18 * u, hue)
    }

    private fun knob(g: Canvas, x: Float, y: Float, color: Int) {
        paint.color = 0x55000000; g.drawCircle(x, y, 13.5f * u, paint)
        paint.color = Color.WHITE; g.drawCircle(x, y, 12.5f * u, paint)
        paint.color = color; g.drawCircle(x, y, 9.5f * u, paint)
    }

    @Suppress("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { onBar = e.y > squareEnd + 6 * u; parent.requestDisallowInterceptTouchEvent(true) }
        val x = (e.x / width).coerceIn(0f, 1f)
        if (onBar) hsv[0] = x * 359.9f else { hsv[1] = x; hsv[2] = 1 - (e.y / squareEnd).coerceIn(0f, 1f) }
        invalidate(); change(Color.HSVToColor(hsv))
        return true
    }
}

/** A scrolling page that fades out behind the clock at the top, and by [low] points at the bottom. */
class Fade(c: Context, private val ground: Int) : ScrollView(c) {
    var low = 0
    private val paint = Paint()

    override fun dispatchDraw(g: Canvas) {
        super.dispatchDraw(g)
        val top = scrollY.toFloat(); val end = top + height
        fun shade(from: Float, to: Float) {   // solid at [from], clear at [to]
            paint.shader = LinearGradient(0f, from, 0f, to, intArrayOf(ground, Tone.alpha(ground, .85f), Tone.alpha(ground, 0f)), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
            g.drawRect(0f, minOf(from, to), width.toFloat(), maxOf(from, to), paint)
        }
        if (scrollY > 0 && paddingTop > 0) shade(top, top + paddingTop)
        if (low > 0) shade(end, end - low)
    }
}

/** What every screen of the app has in common. */
abstract class Page : Activity() {
    protected lateinit var ui: Ui
    protected val s get() = ui.s

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        dress()
    }

    /** Applies the theme again, after it was changed or the phone went dark. */
    protected fun dress() {
        ui = Ui(this, Skin.of(this))
        window.setDecorFitsSystemWindows(false)
        if (this !is WidgetPage) window.setBackgroundDrawable(ColorDrawable(s.bg))
        @Suppress("DEPRECATION") run { window.statusBarColor = Color.TRANSPARENT; window.navigationBarColor = Color.TRANSPARENT; window.isNavigationBarContrastEnforced = false }
        val bars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.decorView.windowInsetsController?.setSystemBarsAppearance(if (s.dark) 0 else bars, bars)
    }

    /** A scrolling page that stays clear of the status bar, the navigation bar and the keyboard. */
    protected fun scroll(content: View, below: Int = 24, fade: Int = 0): ScrollView = Fade(this, s.bg).apply {
        isVerticalScrollBarEnabled = false; clipToPadding = false; isFillViewport = true
        addView(content, FrameLayout.LayoutParams(FILL, WRAP))
        content.setPadding(ui.dp(16), 0, ui.dp(16), 0)
        setOnApplyWindowInsetsListener { v, all ->
            val i = all.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout())
            v.setPadding(i.left, i.top, i.right, i.bottom + ui.dp(below)); low = if (fade > 0) i.bottom + ui.dp(fade) else 0; all
        }
    }

    /** Starts a page at the place where the one before it stood. That happens before it is drawn, so nothing jumps. */
    protected fun ScrollView.startAt(y: Int) {
        if (y > 0) addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
            override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, l0: Int, t0: Int, r0: Int, b0: Int) { v.removeOnLayoutChangeListener(this); v.scrollTo(0, y) }
        })
    }

    /** What the Back arrow and the Back gesture do. */
    protected open fun leave() = finish()

    /** The bar at the top of a screen that was opened from another. */
    protected fun top(title: String, vararg end: View) = ui.line(ui.tap(R.drawable.ui_back, "Back") { leave() }, ui.text(title, 24, weight = 700).apply { isAccessibilityHeading = true; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }.sized(0, WRAP, 1f, l = ui.dp(4)), *end)
        .apply { sized(t = ui.dp(12), b = ui.dp(12)) }

    protected fun say(words: String) = android.widget.Toast.makeText(this, words, android.widget.Toast.LENGTH_SHORT).show()

    /** Opens a page of the phone's settings, or the closest one that exists. */
    protected fun go(vararg pages: android.content.Intent) {
        for (p in pages) try { startActivity(p); return } catch (e: Exception) { continue }
        say("Your phone doesn't have that page")
    }
}
