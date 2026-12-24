package com.littlecrabby.notifier

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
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

    fun icon(c: Context, name: String): Icon {
        if (name.startsWith("file:")) load(c, name.removePrefix("file:"))?.let { return Icon.createWithBitmap(it) }
        return Icon.createWithResource(c, icons[name] ?: R.drawable.ic_bell)
    }

    /** What goes on the right of a notification: its picture, or else its icon on a coloured square. */
    fun right(c: Context, item: Item): Bitmap? {
        load(c, item.picture)?.let { return it }
        if (!item.iconRight) return null
        if (item.icon.startsWith("file:")) load(c, full(item.icon.removePrefix("file:")))?.let { return it }
        val side = 192
        val color = if (item.ground != 0) Tone.on(item.ground) else Skin.mark(c)
        val image = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val g = Canvas(image)
        g.drawRoundRect(0f, 0f, side.toFloat(), side.toFloat(), 48f, 48f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
        icon(c, item.icon).loadDrawable(c)?.apply { setTint(Tone.on(color)); setBounds(44, 44, side - 44, side - 44); draw(g) }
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
