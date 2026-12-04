package app.pulsify.engine

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader

/**
 * Boo's face, painted once per eye colour: an eye (dark socket, glowing iris, angry lid), the pupil (a slit that
 * moves on its own), a shut eye, and the open mouth (dark, lit from inside in the eye colour, with fangs).
 * Drawn for the left eye on screen; the right one is the same texture mirrored.
 */
internal object GhostFace {
    private fun mix(a: Int, b: Int, t: Float) = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(), (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt())

    fun eye(col: Int): Bitmap {
        val n = 256; val bmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888); val c = Canvas(bmp); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cx = n / 2f; val cy = n / 2f
        // the socket: deep shadow with a soft rim
        p.shader = RadialGradient(cx, cy, n * .48f, intArrayOf(0xF2050308.toInt(), 0xE0050308.toInt(), 0x00050308), floatArrayOf(0f, .72f, 1f), Shader.TileMode.CLAMP)
        c.drawOval(n * .03f, n * .1f, n * .97f, n * .9f, p); p.shader = null
        // the iris: hot in the middle, the colour, then dark at the rim; and its glow
        val ir = n * .3f
        p.shader = RadialGradient(cx, cy, ir * 1.35f, intArrayOf(Color.argb(150, Color.red(col), Color.green(col), Color.blue(col)), 0), null, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, ir * 1.35f, p)
        p.shader = RadialGradient(cx - ir * .15f, cy - ir * .15f, ir, intArrayOf(mix(col, Color.WHITE, .65f), col, mix(col, Color.BLACK, .55f)), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, ir, p); p.shader = null
        // fine streaks in the iris
        p.style = Paint.Style.STROKE; p.strokeWidth = n * .006f; p.color = Color.argb(70, 0, 0, 0)
        for (k in 0 until 28) { val a = k * Math.PI * 2 / 28; c.drawLine(cx + (ir * .45f * Math.cos(a)).toFloat(), cy + (ir * .45f * Math.sin(a)).toFloat(), cx + (ir * .95f * Math.cos(a)).toFloat(), cy + (ir * .95f * Math.sin(a)).toFloat(), p) }
        p.style = Paint.Style.FILL
        p.color = Color.argb(160, 0, 0, 0); p.style = Paint.Style.STROKE; p.strokeWidth = n * .02f; c.drawCircle(cx, cy, ir, p); p.style = Paint.Style.FILL
        // the angry lid: a dark brow line slanting down towards the nose (the right of this texture)
        val lid = Path().apply { moveTo(0f, 0f); lineTo(n.toFloat(), 0f); lineTo(n.toFloat(), n * .5f); lineTo(n * .62f, n * .38f); lineTo(0f, n * .2f); close() }
        c.save(); c.clipPath(Path().apply { addOval(n * .06f, n * .12f, n * .94f, n * .88f, Path.Direction.CW) })
        p.color = 0xFF050308.toInt(); p.maskFilter = BlurMaskFilter(n * .02f, BlurMaskFilter.Blur.NORMAL); c.drawPath(lid, p); p.maskFilter = null
        // a wet glint on the lower rim of the lid
        p.style = Paint.Style.STROKE; p.strokeWidth = n * .012f; p.color = Color.argb(90, Color.red(col), Color.green(col), Color.blue(col))
        c.drawLine(n * .12f, n * .23f, n * .62f, n * .4f, p); c.drawLine(n * .62f, n * .4f, n * .9f, n * .5f, p); p.style = Paint.Style.FILL
        c.restore()
        return bmp
    }

    fun pupil(): Bitmap {
        val n = 128; val bmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888); val c = Canvas(bmp); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // a cat-like slit and the light caught in the eye
        p.color = 0xF0000000.toInt(); p.maskFilter = BlurMaskFilter(n * .02f, BlurMaskFilter.Blur.NORMAL)
        c.drawOval(n * .42f, n * .08f, n * .58f, n * .92f, p); p.maskFilter = null
        p.color = Color.WHITE; c.drawCircle(n * .33f, n * .3f, n * .07f, p)
        p.color = Color.argb(200, 255, 255, 255); c.drawCircle(n * .62f, n * .66f, n * .035f, p)
        return bmp
    }

    fun shut(col: Int): Bitmap {
        val n = 256; val bmp = Bitmap.createBitmap(n, n / 2, Bitmap.Config.ARGB_8888); val c = Canvas(bmp); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // a dark lid seam with a thread of light under it
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
        val arc = Path().apply { moveTo(n * .1f, n * .2f); quadTo(n * .5f, n * .38f, n * .9f, n * .26f) }
        p.strokeWidth = n * .06f; p.color = 0xE0050308.toInt(); c.drawPath(arc, p)
        p.strokeWidth = n * .015f; p.color = Color.argb(150, Color.red(col), Color.green(col), Color.blue(col)); c.drawPath(arc, p)
        return bmp
    }

    fun mouth(col: Int): Bitmap {
        val w = 512; val h = 256; val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(bmp); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // a wide grin of a mouth: flat-ish top lip, deep round bottom
        val m = Path().apply {
            moveTo(w * .03f, h * .3f); quadTo(w * .5f, h * .12f, w * .97f, h * .3f)
            cubicTo(w * .9f, h * .82f, w * .66f, h * .98f, w * .5f, h * .98f); cubicTo(w * .34f, h * .98f, w * .1f, h * .82f, w * .03f, h * .3f); close()
        }
        p.color = 0xFF07020A.toInt(); c.drawPath(m, p)
        // lit from deep inside in his eye colour
        c.save(); c.clipPath(m)
        p.shader = RadialGradient(w * .5f, h * .9f, w * .42f, intArrayOf(Color.argb(210, Color.red(col), Color.green(col), Color.blue(col)), Color.argb(60, Color.red(col), Color.green(col), Color.blue(col)), 0), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p); p.shader = null
        // a tongue in shadow
        p.shader = LinearGradient(0f, h * .6f, 0f, h.toFloat(), 0x00000000, 0xC0300818.toInt(), Shader.TileMode.CLAMP)
        c.drawOval(w * .3f, h * .62f, w * .7f, h * 1.15f, p); p.shader = null
        // teeth: two long fangs and small ones along the top, two from below
        p.color = 0xFFF2EEE6.toInt()
        fun tooth(x: Float, top: Boolean, len: Float, wd: Float) {
            val y0 = if (top) h * (.17f + .25f * kotlin.math.abs(x - .5f) * kotlin.math.abs(x - .5f) * 4f) else h * .97f
            val t = Path().apply { if (top) { moveTo(w * (x - wd), y0 - 4f); lineTo(w * x, y0 + h * len); lineTo(w * (x + wd), y0 - 4f) } else { moveTo(w * (x - wd), y0 + 4f); lineTo(w * x, y0 - h * len); lineTo(w * (x + wd), y0 + 4f) }; close() }
            c.drawPath(t, p)
        }
        for (x in floatArrayOf(.38f, .44f, .5f, .56f, .62f)) tooth(x, true, .1f, .025f)
        tooth(.28f, true, .34f, .045f); tooth(.72f, true, .34f, .045f)
        tooth(.36f, false, .18f, .035f); tooth(.64f, false, .18f, .035f)
        c.restore()
        // the lip edge
        p.style = Paint.Style.STROKE; p.strokeWidth = h * .035f; p.color = 0xA0100810.toInt(); c.drawPath(m, p)
        return bmp
    }
}
