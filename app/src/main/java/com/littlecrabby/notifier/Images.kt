package com.littlecrabby.notifier

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Icon
import android.net.Uri
import java.io.File
import java.util.UUID
import kotlin.math.pow
import kotlin.math.roundToInt

/** Built-in icons, and pictures that the person has added. */
object Images {
    val icons = linkedMapOf(
        "bell" to R.drawable.ic_bell, "drop" to R.drawable.ic_drop, "box" to R.drawable.ic_box, "cart" to R.drawable.ic_cart, "book" to R.drawable.ic_book, "pill" to R.drawable.ic_pill,
        "home" to R.drawable.ic_home, "star" to R.drawable.ic_star, "clock" to R.drawable.ic_clock, "heart" to R.drawable.ic_heart, "flag" to R.drawable.ic_flag, "gym" to R.drawable.ic_gym,
        "call" to R.drawable.ic_call, "mail" to R.drawable.ic_mail, "day" to R.drawable.ic_day, "key" to R.drawable.ic_key, "car" to R.drawable.ic_car, "plane" to R.drawable.ic_plane,
        "cup" to R.drawable.ic_cup, "food" to R.drawable.ic_food, "bed" to R.drawable.ic_bed, "bulb" to R.drawable.ic_bulb, "cash" to R.drawable.ic_cash, "paw" to R.drawable.ic_paw,
        "music" to R.drawable.ic_music, "laptop" to R.drawable.ic_laptop, "tick" to R.drawable.ic_tick, "bin" to R.drawable.ic_bin, "bag" to R.drawable.ic_bag, "warn" to R.drawable.ic_warn,
    )

    private fun folder(c: Context) = File(c.filesDir, "pictures").apply { mkdirs() }
    fun safe(name: String) = Regex("[A-Za-z0-9-]{1,60}\\.png").matches(name)
    fun file(c: Context, name: String) = File(folder(c), name)

    fun load(c: Context, name: String): Bitmap? {
        if (!safe(name)) return null
        return runCatching { ImageDecoder.decodeBitmap(ImageDecoder.createSource(file(c, name))) { d, _, _ -> d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE } }.getOrNull()
    }

    /** Keeps a copy that is small enough for a notification. Returns its name. */
    fun add(c: Context, uri: Uri, most: Int, asIcon: Boolean): String {
        var image = ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = most.toFloat() / maxOf(info.size.width, info.size.height)
            if (scale < 1) d.setTargetSize((info.size.width * scale).roundToInt().coerceAtLeast(1), (info.size.height * scale).roundToInt().coerceAtLeast(1))
        }
        val name = "${UUID.randomUUID()}.png"
        fun keep(name: String) = file(c, name).outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        if (asIcon) { keep(full(name)); image = mask(image) }
        keep(name)
        return name
    }

    /** An own icon is kept twice: its shape, and this copy in full colour. */
    private fun full(name: String) = name.removeSuffix(".png") + "-full.png"

    /** Every file that a notification needs. */
    fun files(item: Item): List<String> {
        val own = item.icon.takeIf { it.startsWith("file:") }?.removePrefix("file:")
        return listOfNotNull(item.picture.ifEmpty { null }, own, own?.let(::full)).filter(::safe)
    }

    /** Deletes pictures that no notification uses any more. */
    fun tidy(c: Context) {
        val used = Store.items(c).flatMap(::files).toSet()
        val old = System.currentTimeMillis() - 3_600_000
        folder(c).listFiles()?.forEach { if (it.name !in used && it.lastModified() < old) it.delete() }
    }

    fun fit(image: Bitmap, most: Int): Bitmap {
        val scale = most.toFloat() / maxOf(image.width, image.height)
        return if (scale >= 1) image else Bitmap.createScaledBitmap(image, (image.width * scale).roundToInt().coerceAtLeast(1), (image.height * scale).roundToInt().coerceAtLeast(1), true)
    }

    /** The middle of a picture, [ratio] times as wide as it is high. A notification shows no more of it, and it may not be heavy, so this keeps it sharp. */
    fun middle(image: Bitmap, ratio: Int, most: Int): Bitmap {
        val w = minOf(image.width, image.height * ratio)
        val h = minOf(image.height, (w / ratio).coerceAtLeast(1))
        return fit(Bitmap.createBitmap(image, (image.width - w) / 2, (image.height - h) / 2, w, h), most)
    }

    fun icon(c: Context, name: String): Icon {
        if (name.startsWith("file:")) load(c, name.removePrefix("file:"))?.let { return Icon.createWithBitmap(it) }
        return Icon.createWithResource(c, icons[name] ?: R.drawable.ic_bell)
    }

    /** The colour behind an icon: its own, or the app's accent, unless that could not be told apart from the card. */
    fun tone(c: Context, item: Item) = if (item.tint != 0) item.tint else Skin.mark(c).let { if (item.ground != 0 && Tone.contrast(it, item.ground) < 1.25) Tone.on(item.ground) else it }

    /**
     * The icon on its colour. With [spare] it has extra colour around it, because Android cuts the
     * outer sixth of each side away to make a circle or a rounded square.
     */
    fun face(c: Context, item: Item, spare: Boolean = true): Bitmap {
        val side = 216f
        val image = Bitmap.createBitmap(side.toInt(), side.toInt(), Bitmap.Config.ARGB_8888)
        val g = Canvas(image)
        val own = if (item.icon.startsWith("file:")) load(c, full(item.icon.removePrefix("file:"))) else null
        val clear = own != null && listOf(0 to 0, own.width - 1 to 0, 0 to own.height - 1, own.width - 1 to own.height - 1).any { (x, y) -> Color.alpha(own.getPixel(x, y)) < 40 }
        val color = if (own == null) tone(c, item) else if (clear) 0xFFF4F4F6.toInt() else own.getPixel(0, 0)
        val edge = if (spare) side / 6 else 0f
        if (spare) g.drawColor(color) else {
            val r = side / 4
            g.drawRoundRect(0f, 0f, side, side, r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
            g.clipPath(Path().apply { addRoundRect(0f, 0f, side, side, r, r, Path.Direction.CW) })
        }
        if (own == null) {
            val gap = (edge + (side - 2 * edge) * .23f).roundToInt()
            icon(c, item.icon).loadDrawable(c)?.mutate()?.apply { setTint(Tone.on(color)); setBounds(gap, gap, side.toInt() - gap, side.toInt() - gap); draw(g) }
        } else {
            // A photo fills the shape. A logo with a see-through background gets some air, so that its corners are not cut off.
            val gap = edge + if (clear) (side - 2 * edge) * .16f else 0f
            val part = minOf(own.width, own.height)
            val from = if (clear) Rect(0, 0, own.width, own.height) else Rect((own.width - part) / 2, (own.height - part) / 2, (own.width + part) / 2, (own.height + part) / 2)
            val room = side - 2 * gap
            val scale = room / maxOf(from.width(), from.height())
            val w = from.width() * scale; val h = from.height() * scale
            g.drawBitmap(own, from, RectF((side - w) / 2, (side - h) / 2, (side + w) / 2, (side + h) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        return image
    }

    /**
     * Android draws the small icon in one colour and only looks at how see-through each point is.
     * A photo has no see-through points, so its dark or light parts become the shape instead.
     */
    fun mask(image: Bitmap): Bitmap {
        val w = image.width; val h = image.height
        val px = IntArray(w * h).also { image.getPixels(it, 0, w, 0, 0, w, h) }
        val corners = listOf(px[0], px[w - 1], px[(h - 1) * w], px[w * h - 1])
        if (corners.all { Color.alpha(it) < 40 }) {
            for (i in px.indices) px[i] = Color.argb(Color.alpha(px[i]), 255, 255, 255)
        } else {
            val light = corners.map { Tone.light(it) }.average() > .5
            for (i in px.indices) { val l = Tone.light(px[i]); px[i] = Color.argb((255 * (if (light) 1 - l else l)).roundToInt().coerceIn(0, 255), 255, 255, 255) }
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }
}

/** Sums about colours. */
object Tone {
    fun alpha(color: Int, share: Float) = Color.argb((255 * share.coerceIn(0f, 1f)).roundToInt(), Color.red(color), Color.green(color), Color.blue(color))

    fun mix(a: Int, b: Int, share: Float): Int {
        fun m(x: Int, y: Int) = (x + (y - x) * share).roundToInt().coerceIn(0, 255)
        return Color.rgb(m(Color.red(a), Color.red(b)), m(Color.green(a), Color.green(b)), m(Color.blue(a), Color.blue(b)))
    }

    /** Simple brightness, from 0 to 1. */
    fun light(c: Int) = (Color.red(c) * .299 + Color.green(c) * .587 + Color.blue(c) * .114) / 255

    private fun shine(c: Int): Double {
        fun f(v: Int): Double { val x = v / 255.0; return if (x <= .03928) x / 12.92 else ((x + .055) / 1.055).pow(2.4) }
        return .2126 * f(Color.red(c)) + .7152 * f(Color.green(c)) + .0722 * f(Color.blue(c))
    }

    fun contrast(a: Int, b: Int): Double { val x = shine(a); val y = shine(b); return (maxOf(x, y) + .05) / (minOf(x, y) + .05) }

    /** Black or white, whichever is easier to read on [ground]. */
    fun on(ground: Int) = if (contrast(ground, 0xFF141416.toInt()) >= contrast(ground, Color.WHITE)) 0xFF141416.toInt() else Color.WHITE

    /** [color], made lighter or darker until it can be read on [ground]. */
    fun readable(color: Int, ground: Int): Int {
        val goal = if (light(ground) < .5) Color.WHITE else Color.BLACK
        var share = 0f
        while (share < 1f) { val c = mix(color, goal, share); if (contrast(c, ground) >= 4.6) return c; share += .06f }
        return goal
    }
}
