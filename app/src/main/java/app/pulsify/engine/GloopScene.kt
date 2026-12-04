package app.pulsify.engine

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** One of the gang: colours, how many eyes, what sits on its head. */
internal class GloopTrait(val name: String, val col: Int, val lite: Int, val dark: Int, val kind: String, val eyes: Int,
                          val mouth: String = "smile", val fangs: Boolean = false, val freck: Boolean = false, val bow: Boolean = false)

internal val GLOOP_TRAITS = listOf(
    GloopTrait("Minty", 0xFF2DFFB0.toInt(), 0xFFD4FFF0.toInt(), 0xFF067A55.toInt(), "antenna", 2, mouth = "grin"),
    GloopTrait("Rubi", 0xFFFF3D6E.toInt(), 0xFFFFD0DC.toInt(), 0xFF7A0F2C.toInt(), "horns", 2, fangs = true),
    GloopTrait("Sunny", 0xFFFFD23D.toInt(), 0xFFFFF8CC.toInt(), 0xFF9A6200.toInt(), "bunny", 2, freck = true),
    GloopTrait("Grape", 0xFFA35CFF.toInt(), 0xFFEADCFF.toInt(), 0xFF3D137A.toInt(), "cyclops", 1),
    GloopTrait("Blu", 0xFF38B8FF.toInt(), 0xFFDCF3FF.toInt(), 0xFF0B3D7A.toInt(), "spikes", 2),
    GloopTrait("Peach", 0xFFFF8A4D.toInt(), 0xFFFFE6D4.toInt(), 0xFF7A2F0A.toInt(), "crown", 2, freck = true),
    GloopTrait("Limo", 0xFFA6FF3D.toInt(), 0xFFF0FFD4.toInt(), 0xFF3E7A0A.toInt(), "sprout", 3),
    GloopTrait("Pinky", 0xFFFF6FD8.toInt(), 0xFFFFE0F7.toInt(), 0xFF7A0F5C.toInt(), "cat", 2, bow = true),
)

/** Gang sizes offered in the Studio (they use the "coat" slot): Solo, Trio, Squad, Party. */
val GLOOP_SIZES = listOf(1, 3, 5, 8)

/**
 * The Gloop Gang: squishy jelly beasts with real soft bodies — each one a ring of springy points, so it
 * stretches like goo where you grab it, wobbles after a fling and squashes against the others. Googly eyes
 * follow your finger. 8 characters, ~18 solo behaviours (hop, spin, gum bubble, sneeze, melt, peekaboo, chomp
 * a firefly, nap...), whole-gang games (stack, conga, tag, hug), candy you drop with a long press, and with
 * music the whole gang dances and sings along to the mids.
 */
class GloopScene(context: Context) : CanvasCreature(context) {

    private class Pt(var x: Float, var y: Float) { var vx = 0f; var vy = 0f }
    private class Act(val type: String, val dur: Float, val side: Float) {
        var t = 0f; var n = 0; var done = false; var ox = 0f; var oy = 0f; val flags = HashSet<String>()
    }
    private inner class Blob(val tr: GloopTrait, var R: Float, var hx: Float, var hy: Float) {
        val N = 20
        val pts = Array(N) { k -> val a = k.toFloat() / N * TAU; Pt(hx + cos(a) * R, hy + sin(a) * R) }
        var cx = hx; var cy = hy; var gx = hx; var gy = hy
        var act: Act? = null; var actT = 1f + Random.nextFloat() * 3f
        var sx = 1f; var sy = 1f; var rot = 0f; var spinV = 0f; var bumpA = -PI.toFloat() / 2; var bumpK = 0f
        var melt = 0f; var puff = 0f; var blink = 0f; var blinkT = 1f + Random.nextFloat() * 3f
        var eye = "n"; var mouth = "smile"; var mo = 0f; val look = floatArrayOf(0f, 0f); val seed = Random.nextFloat()
        var grabK = -1; var blush = .35f; var sad = 0f; var cur = 0f; var curX = 0f; var curY = 0f
        var shake = 0f; var gum = 0f; var gumSplat = 0f; var lean = 0f; var happyT = 0f; var dizzy = 0f; var eyeBig = 1f
        fun cen() { var x = 0f; var y = 0f; for (p in pts) { x += p.x; y += p.y }; cx = x / N; cy = y / N }
        fun kick(vx: Float, vy: Float) { for (q in pts) { q.vx += vx; q.vy += vy } }
    }
    private class Group(val type: String, val dur: Float) { var t = 0f; var a: Any? = null; var b: Any? = null; var fx = 0f; var fy = 0f; var fleeT = 0f; var cool = 0f }
    private class Fx(val k: String, var x: Float, var y: Float, var vx: Float, var vy: Float, var life: Float, val c: Int, val g: Float = 0f, val r: Float = 5f, val txt: String = "")
    private class Candy(var x: Float, var y: Float, val c: Int) { var vy = 0f; var t = 0f }
    private class Fly(var x: Float, var y: Float, val owner: Any, val ph: Float) { var t = 0f }

    /** The gang uses the whole screen, down to the bottom edge (above the Studio dock when it's open). */
    private val gFloor: Float get() = H * (1f - bottomInset) - unit * .015f
    private val blobs = ArrayList<Blob>()
    private var count = -1
    private val fx = ArrayList<Fx>()
    private var candy: Candy? = null
    private val flies = ArrayList<Fly>()
    private var grp: Group? = null; private var grpT = 10f + Random.nextFloat() * 8f
    private var beatN = 0; private var beatArmed = true; private var scare = 0f; private var bpm = 120f; private var lastBeatAt = 0f

    // finger
    private var fingerOn = false; private var fx0 = 0f; private var fy0 = 0f; private var fxNow = 0f; private var fyNow = 0f
    private var fvx = 0f; private var fvy = 0f; private var downT = 0f; private var grabbed: Blob? = null

    override val busy: Boolean get() = true

    private var lw = 0f; private var lh = 0f
    /** A new size (or a new dock height) keeps the gang where it is, scaled to fit, instead of starting over. */
    override fun layout() {
        if (count <= 0) return
        if (blobs.isEmpty() || lw < 2f) { spawn(count); return }
        if (abs(W - lw) < 1f && abs(H - lh) < 1f) return
        val kx = W / lw; val ky = H / lh; val kr = min(W, H * .6f) / min(lw, lh * .6f)
        for (b in blobs) {
            b.R *= kr; b.hx *= kx; b.hy *= ky
            for (p in b.pts) { p.x *= kx; p.y *= ky; p.vx = 0f; p.vy = 0f }
            b.cen()
        }
        candy?.let { it.x *= kx; it.y *= ky }
        lw = W; lh = H
    }

    private fun spawn(n: Int) {
        if (W < 2f) return
        count = n; lw = W; lh = H
        val m = min(W, H * .6f)
        val off = Random.nextInt(8)
        blobs.clear(); flies.clear(); grp = null
        for (i in 0 until n) {
            val d = GLOOP_TRAITS[(i + off) % 8]
            val R = m * (if (n == 1) .27f else if (n == 3) .18f else if (n == 5) .145f else .115f) * (.9f + Random.nextFloat() * .2f)
            var hx: Float; var hy: Float; var tries = 0
            do { hx = rnd(R * 1.2f, W - R * 1.2f); hy = rnd(H * .14f + R, gFloor - R); tries++ }
            while (tries < 40 && blobs.any { hypot(it.hx - hx, it.hy - hy) < (it.R + R) * 1.25f })
            if (n == 1) { hx = W / 2; hy = H * .48f }
            blobs += Blob(d, R, hx, hy)
        }
    }

    override fun update(dt: Float, input: SceneInput) {
        val n = GLOOP_SIZES[input.coat.coerceIn(0, GLOOP_SIZES.size - 1)]
        if (n != count && W > 2f) spawn(n)
        super.update(dt, input)
    }

    // ---------------------------------------------------------------- input
    private fun hit(x: Float, y: Float): Blob? = blobs.filter { hypot(x - it.cx, y - it.cy) < it.R * 1.25f }.minByOrNull { hypot(x - it.cx, y - it.cy) }

    override fun touchDown(nx: Float, ny: Float): Boolean {
        val x = xp(nx); val y = yp(ny); sinceTouch = 0f
        fingerOn = true; fx0 = x; fy0 = y; fxNow = x; fyNow = y; fvx = 0f; fvy = 0f; downT = time
        val b = hit(x, y)
        if (b != null) {
            var ki = 0; var kd = 1e9f
            b.pts.forEachIndexed { k, q -> val d = hypot(q.x - x, q.y - y); if (d < kd) { kd = d; ki = k } }
            b.grabK = ki; b.act = null; b.eye = "pop"; grabbed = b
        } else for (o in blobs) if (hypot(o.cx - x, o.cy - y) < W * .45f && o.grabK < 0) { o.cur = 1.6f; o.curX = x; o.curY = y }
        return true
    }
    override fun touchMove(nx: Float, ny: Float): Boolean {
        val x = xp(nx); val y = yp(ny); sinceTouch = 0f
        val dt = max(1f / 120f, lastDt)
        fvx = fvx * .5f + (x - fxNow) / dt * .5f; fvy = fvy * .5f + (y - fyNow) / dt * .5f
        fxNow = x; fyNow = y
        return grabbed != null
    }
    override fun touchUp(): Boolean {
        fingerOn = false
        val b = grabbed; grabbed = null
        val dist = hypot(fxNow - fx0, fyNow - fy0); val quick = time - downT < .25f && dist < W * .02f
        val v = hypot(fvx, fvy); val s = W / 400f
        if (b != null) {
            b.grabK = -1
            if (quick) poke(b, fxNow, fyNow)
            else {
                val vx = clampF(fvx, -2600f * s, 2600f * s); val vy = clampF(fvy, -2600f * s, 2600f * s)
                b.kick(vx * .7f, vy * .7f)
                if (v > 1400f * s) { b.spinV = clampF(vx / (600f * s), -6f, 6f); b.dizzy = 1.6f }
                listener?.onBondXp(1)
            }
            return true
        }
        if (v > 2200f * s && dist > W * .15f) {
            // a fast swipe through the gang scares them all
            scare = 1.3f
            for (o in blobs) { val dx = o.cx - fxNow; val dy = o.cy - fyNow; val d = hypot(dx, dy) + 1f; o.kick(dx / d * o.R * 7f, dy / d * o.R * 7f); o.act = null }
        }
        return false
    }
    private var lastDt = 1f / 60f
    private fun poke(b: Blob, x: Float, y: Float) {
        for (q in b.pts) { val dx = q.x - x; val dy = q.y - y; val d = hypot(dx, dy) + 1f; if (d < b.R * 1.1f) { q.vx += dx / d * b.R * 6f; q.vy += dy / d * b.R * 6f } }
        startAct(b, listOf("laugh", "eyepop", "shy", "hop", "poked").random())
        burst(x, y, 8, intArrayOf(b.tr.col, Color.WHITE))
        listener?.onBondXp(1)
    }
    override fun tapAt(nx: Float, ny: Float): Boolean {
        val x = xp(nx); val y = yp(ny)
        if (hit(x, y) != null) return true
        burst(x, y, 10, intArrayOf(0xFF80FFDB.toInt(), 0xFFFF4D6D.toInt(), 0xFFFEE440.toInt(), 0xFFCDB4FF.toInt()))
        for (o in blobs) { o.cur = 1.6f; o.curX = x; o.curY = y }
        return true
    }
    override fun longPressAt(nx: Float, ny: Float): Boolean {
        val x = xp(nx); val y = yp(ny); if (hit(x, y) != null) return true
        dropCandy(x, y); return true
    }
    override fun swiped(dir: Float, fast: Boolean) { if (fast) { scare = 1f; for (o in blobs) { o.kick(-dir * o.R * 6f, -o.R * 3f); o.act = null } } else surprise() }
    override fun greet() { for (b in blobs) startAct(b, "hop") }
    override fun perform(trick: String): Boolean {
        when (trick) {
            "surprise" -> surprise()
            "candy" -> dropCandy(rnd(W * .25f, W * .75f), H * .25f)
            "stack", "conga", "tag", "hug" -> startGroup(trick)
            "tower" -> startGroup("stack")
            "squish" -> { for (b in blobs) { b.kick(0f, -b.R * 5f); startAct(b, "poked") } }
            "bounce", "wave", "peekaboo" -> for (b in blobs) startAct(b, if (trick == "bounce") "hop" else if (trick == "wave") "wave" else "peek")
            else -> return false
        }
        return true
    }

    private fun startAct(b: Blob, type: String) {
        val a = Act(type, DUR[type] ?: 2.5f, if (Random.nextBoolean()) -1f else 1f); b.act = a
        val R = b.R
        if (type == "roam") { b.hx = rnd(R * 1.2f, W - R * 1.2f); b.hy = rnd(H * .14f + R, gFloor - R) }
        if (type == "peek") { a.ox = b.hx; a.oy = b.hy }
        if (type == "chomp") flies += Fly(if (Random.nextBoolean()) -20f else W + 20f, rnd(H * .2f, H * .6f), b, rnd(0f, TAU))
    }
    private fun surprise() {
        if (blobs.isEmpty()) return
        if (blobs.size > 1 && Random.nextFloat() < .45f) startGroup(listOf("stack", "conga", "tag", "hug").random())
        else startAct(blobs.random(), SOLO.random())
    }
    private fun startGroup(type: String) {
        if (blobs.size < 2) { surprise(); return }
        val g = Group(type, when (type) { "stack" -> 8f; "conga" -> 10f; "tag" -> 9f; else -> 5f })
        if (type == "tag" || type == "hug") { val a = blobs.random(); var c: Blob; do { c = blobs.random() } while (c === a); g.a = a; g.b = c; g.fx = rnd(0f, W); g.fy = rnd(0f, H) }
        for (b in blobs) if (!(type == "tag" || type == "hug") || b === g.a || b === g.b) b.act = null
        grp = g
    }
    private fun dropCandy(x: Float, y: Float) {
        candy = Candy(x, y, intArrayOf(0xFFFF4FD8.toInt(), 0xFF38E8FF.toInt(), 0xFFFFE066.toInt(), 0xFF7DFF6B.toInt()).random())
        for (b in blobs) { b.act = null; b.cur = 0f }
    }

    // ---------------------------------------------------------------- behaviour + physics
    override fun step(dt: Float) {
        lastDt = dt
        val a = audio
        val music = musicOn && a.level > .04f
        if (a.beat > .6f && beatArmed && music) { beatArmed = false; beatN++; if (lastBeatAt > 0f) { val iv = time - lastBeatAt; if (iv in .3f..1.2f) bpm = bpm * .8f + 60f / iv * .2f }; lastBeatAt = time }
        if (a.beat < .3f) beatArmed = true
        val beatPhase = ((time - lastBeatAt) * bpm / 60f).let { it - floor(it) }
        val beatNow = !beatArmed && a.beat > .95f
        scare = max(0f, scare - dt)
        val g = grp
        if (g != null) {
            g.t += dt
            if (g.t > g.dur) { if (g.type == "stack") for (b in blobs) b.kick(rnd(-1f, 1f) * b.R * 5f, -b.R * 6f); grp = null }
        } else if (blobs.size > 1 && !music && !fingerOn) {
            grpT -= dt; if (grpT < 0) { grpT = rnd(16f, 30f); startGroup(listOf("stack", "conga", "tag", "hug", "tag", "hug").random()) }
        }
        // candy falls and whoever reaches it first eats it
        candy?.let { c ->
            c.t += dt; c.vy = min(c.vy + H * .4f * dt, H * .25f); c.y = min(c.y + c.vy * dt, gFloor - H * .02f)
            for (b in blobs) if (hypot(b.cx - c.x, b.cy - c.y) < b.R * .9f && b.grabK < 0) {
                candy = null; b.puff = .35f; b.happyT = 2f; burst(c.x, c.y, 14, intArrayOf(c.c, Color.WHITE))
                repeat(4) { fx += Fx("heart", b.cx + rnd(-b.R, b.R) * .5f, b.cy - b.R, rnd(-20f, 20f), -rnd(50f, 90f), 1.4f, 0xFFFF6FAE.toInt()) }
                for (o in blobs) if (o !== b) o.sad = 1.8f
                break
            }
        }
        for (f in flies) f.t += dt
        // charging: they bring a glowing battery around (a hot potato) — handled in paint
        for (b in blobs) think(b, dt, music, beatNow, beatPhase)
        // soft bodies: every point springs towards its place on the shape, smooths with its neighbours,
        // the whole body is pulled home, and a grabbed point drags the goo after the finger
        val steps = 2; val h = dt / steps
        val bass = if (music) a.bass else 0f
        for (s in 0 until steps) {
            for (b in blobs) {
                b.cen(); val N = b.N; val R = b.R * (1f + bass * .22f + b.puff)
                var mvx = 0f; var mvy = 0f; for (q in b.pts) { mvx += q.vx; mvy += q.vy }; mvx /= N; mvy /= N
                val hk = if (b.grabK >= 0) 0f else if (music) 4f else 2.4f
                val hfx = (b.gx - b.cx) * hk; val hfy = (b.gy - b.cy) * hk
                val rd = .02f.pow(h); val gd = .5f.pow(h)
                for (k in 0 until N) {
                    val q = b.pts[k]; val ang = k.toFloat() / N * TAU + b.rot
                    var rr = R
                    if (b.bumpK != 0f) { val da = atan2(sin(ang - b.bumpA), cos(ang - b.bumpA)); rr *= 1f + b.bumpK * exp(-da * da * 6f) }
                    val ox = cos(ang) * rr * b.sx; var oy = sin(ang) * rr * b.sy
                    if (b.melt > 0f && oy > 0f) oy *= 1f - b.melt * .55f
                    val tx = b.cx + ox; val ty = b.cy + oy + (if (b.melt > 0f) b.melt * R * .35f else 0f)
                    val pa = b.pts[(k + N - 1) % N]; val pb = b.pts[(k + 1) % N]
                    q.vx += ((tx - q.x) * 95f + ((pa.x + pb.x) / 2f - q.x) * 40f + hfx) * h
                    q.vy += ((ty - q.y) * 95f + ((pa.y + pb.y) / 2f - q.y) * 40f + hfy) * h
                    if (b.grabK >= 0 && fingerOn) {
                        val gk = b.grabK; val cd = min(abs(k - gk), N - abs(k - gk)).toFloat(); val sig = N * .12f
                        val wg = exp(-cd * cd / (2f * sig * sig)); val ra = gk.toFloat() / N * TAU + b.rot
                        q.vx += (fxNow + (cos(ang) - cos(ra)) * R * .45f - q.x) * wg * 160f * h
                        q.vy += (fyNow + (sin(ang) - sin(ra)) * R * .45f - q.y) * wg * 160f * h
                    }
                    q.vx = (mvx + (q.vx - mvx) * rd) * gd; q.vy = (mvy + (q.vy - mvy) * rd) * gd
                }
                val peek = b.act?.type == "peek"
                val mx = if (peek) -b.R * 2 else 4f; val Mx = if (peek) W + b.R * 2 else W - 4f
                val top = 4f; val bot = gFloor
                for (q in b.pts) {
                    q.x += q.vx * h; q.y += q.vy * h
                    if (q.x < mx) { q.x = mx; q.vx = abs(q.vx) * .6f }
                    if (q.x > Mx) { q.x = Mx; q.vx = -abs(q.vx) * .6f }
                    if (q.y < top) { q.y = top; q.vy = abs(q.vy) * .6f }
                    if (q.y > bot) { q.y = bot; q.vy = -abs(q.vy) * .6f }
                    if (q.x.isNaN() || q.y.isNaN()) { q.x = b.hx; q.y = b.hy; q.vx = 0f; q.vy = 0f }
                }
            }
            // jelly pushes jelly
            for (i in 0 until blobs.size) for (j in i + 1 until blobs.size) {
                val p = blobs[i]; val q = blobs[j]
                val dx = q.cx - p.cx; val dy = q.cy - p.cy; val d = hypot(dx, dy) + .01f
                val mn = (p.R * p.sx + q.R * q.sx) * .5f * .95f + (p.R + q.R) * .45f * .95f
                if (d < mn) {
                    val o = (mn - d) / 2f; val nx = dx / d; val ny = dy / d
                    for (z in p.pts) { z.x -= nx * o; z.y -= ny * o; z.vx -= nx * o * 5f; z.vy -= ny * o * 5f }
                    for (z in q.pts) { z.x += nx * o; z.y += ny * o; z.vx += nx * o * 5f; z.vy += ny * o * 5f }
                }
            }
        }
        val it = fx.iterator()
        while (it.hasNext()) { val q = it.next(); q.life -= dt; q.vy += q.g * dt; q.x += q.vx * dt; q.y += q.vy * dt; if (q.life <= 0f) it.remove() }
        if (fx.size > 160) fx.subList(0, fx.size - 160).clear()
    }

    private fun think(b: Blob, dt: Float, music: Boolean, beatNow: Boolean, ph: Float) {
        val R = b.R; val t = time; val g = grp
        var eye = "n"; var mouth = "smile"; var mo = .05f + .05f * sin(t * 2 + b.seed * 5); var sx = 1f; var sy = 1f; var bumpK = 0f; var blush = .35f
        b.gx = b.hx + sin(t * .5f + b.seed * 9) * R * .25f; b.gy = b.hy + sin(t * 1.1f + b.seed * 6) * R * .15f
        b.blinkT -= dt; if (b.blinkT < 0) { b.blink = .15f; b.blinkT = rnd(2f, 5f) }; b.blink = max(0f, b.blink - dt)
        b.sad = max(0f, b.sad - dt); b.happyT = max(0f, b.happyT - dt); b.cur = max(0f, b.cur - dt); b.dizzy = max(0f, b.dizzy - dt)
        var ltx = Float.NaN; var lty = 0f
        if (fingerOn) { ltx = fxNow; lty = fyNow } else candy?.let { ltx = it.x; lty = it.y } ?: run { if (b.cur > 0f) { ltx = b.curX; lty = b.curY } }
        if (b.spinV != 0f) { b.rot += b.spinV * dt; b.spinV *= .25f.pow(dt); if (abs(b.spinV) < .05f) b.spinV = 0f }
        val ac = b.act
        if (music && g == null && b.grabK < 0) {
            // the whole gang dances together and sings along to the mids
            val mv = (beatN / 8) % 4; val bell = sin(ph * PI.toFloat()); val i = blobs.indexOf(b)
            mouth = "open"; mo = clampF(audio.mid * 1.3f, .15f, 1f); eye = if (beatN % 8 < 2) "happy" else "n"; blush = .7f
            if (beatNow) { b.kick(0f, -R * (1.2f + audio.bass * 1.6f)); if (Random.nextFloat() < .35f) fx += Fx("note", b.cx + rnd(-R, R) * .6f, b.cy - R * 1.1f, rnd(-20f, 20f), -70f, 1.4f, b.tr.col) }
            when (mv) {
                0 -> { sy = 1 - .12f * bell; sx = 1 + .1f * bell }
                1 -> { val sw = sin((beatN + ph) * PI.toFloat()); b.gx = b.hx + sw * R * .9f * (if (i % 2 == 1) 1 else -1); b.lean = sw * .2f }
                2 -> b.rot += dt * TAU * .9f * (if (i % 2 == 1) 1 else -1)
                else -> { bumpK = .4f; b.bumpA = -PI.toFloat() / 2 + sin((beatN + ph) * PI.toFloat()) * 1.2f; eye = "happy" }
            }
        } else if (g != null && (g.type == "stack" || g.type == "conga" || g.a === b || g.b === b)) {
            val r = groupThink(b, g, dt); eye = r.eye; mouth = r.mouth; mo = r.mo; sx = r.sx; sy = r.sy; blush = r.blush
        } else if (candy != null && b.grabK < 0) {
            b.gx = candy!!.x; b.gy = candy!!.y; eye = "pop"; mouth = "open"; mo = .5f
        } else if (charging && b.grabK < 0 && ac == null) {
            // charging: they line up along the floor and pass the glowing battery around
            val i = blobs.indexOf(b); b.gx = W * (.12f + .76f * (i + .5f) / blobs.size); b.gy = gFloor - R * 1.05f; eye = "happy"; mouth = "open"; mo = .3f; blush = .8f
        } else if (b.grabK < 0) {
            if (ac == null) { b.actT -= dt; if (b.actT < 0) { b.actT = rnd(2.5f, 6f); startAct(b, SOLO.random()) } }
            if (b.cur > 0f) { val dx = b.cx - b.curX; val dy = b.cy - b.curY; val d = hypot(dx, dy) + 1f; b.gx = b.curX + dx / d * R * 2.4f; b.gy = b.curY + dy / d * R * 2.4f; eye = "pop" }
            val a = b.act
            if (a != null) {
                a.t += dt; val k = a.t / a.dur; val bell = sin(clampF(k, 0f, 1f) * PI.toFloat())
                when (a.type) {
                    "hop" -> { val n = floor(k * 3).toInt(); if (n < 3 && "h$n" !in a.flags) { a.flags += "h$n"; b.kick(a.side * R * 1.2f, -R * 7f) }; sy = 1 - .15f * max(0f, sin(k * 3 * PI.toFloat())); eye = "happy"; mouth = "open"; mo = .35f }
                    "spin" -> { b.rot += dt * TAU * 1.4f * a.side; eye = if (k > .75f) "swirl" else "happy"; mouth = "open"; mo = .4f }
                    "stretch" -> { sy = 1 + .45f * bell; sx = 1 - .2f * bell; eye = if (bell > .4f) "closed" else "n"; mouth = "o"; mo = bell }
                    "gum" -> { b.gum = if (k < .8f) easeF(k / .8f) else 0f; eye = if (k < .8f) "n" else if (k < .9f) "x" else "happy"; mouth = if (k < .8f) "o" else "open"; mo = .2f
                        if (k > .8f && !a.done) { a.done = true; burst(b.cx, b.cy + R * .35f, 12, intArrayOf(0xFFFF8FD0.toInt(), 0xFFFFD0EC.toInt())); b.gumSplat = 1.2f } }
                    "blep" -> { eye = "wink"; mouth = "tongue"; blush = .8f }
                    "wave" -> { bumpK = .5f; b.bumpA = -PI.toFloat() / 2 + a.side * (1.05f + sin(a.t * 12) * .35f); eye = "happy"; mouth = "open"; mo = .4f
                        if (!a.done) { a.done = true; fx += Fx("txt", b.cx + a.side * R * 1.2f, b.cy - R * 1.2f, 0f, -30f, 1.4f, Color.WHITE, txt = "hi!") } }
                    "sneeze" -> { if (k < .5f) { sy = 1 - .12f * k * 2; eye = "squeeze"; mouth = "o"; mo = k }
                        else if (!a.done) { a.done = true; val an = rnd(0f, TAU); b.kick(cos(an) * R * 14f, sin(an) * R * 10f); b.spinV = a.side * 6f
                            fx += Fx("txt", b.cx, b.cy - R * 1.2f, 0f, -40f, 1.2f, 0xFF9FF3FF.toInt(), txt = "achoo!"); burst(b.cx, b.cy + R * .3f, 10, intArrayOf(0xFF9FF3FF.toInt(), Color.WHITE)) }
                        else { eye = "swirl"; mouth = "open"; mo = .3f } }
                    "melt" -> { val mk = if (k < .3f) k / .3f else if (k < .72f) 1f else 1 - (k - .72f) / .28f; b.melt = mk; eye = if (mk > .5f) "closed" else "n"; mouth = if (mk > .5f) "wavy" else "o"
                        if (k > .72f && "b" !in a.flags) { a.flags += "b"; b.kick(0f, -R * 6f) } }
                    "shy" -> { eye = "happy"; blush = 1.3f; sx = .92f; sy = .92f; b.lean = sin(a.t * 5) * .15f; if (Random.nextFloat() < dt * 3) fx += Fx("heart", b.cx + rnd(-R, R) * .6f, b.cy - R, 0f, -50f, 1.2f, 0xFFFF8FC0.toInt()) }
                    "sing" -> { eye = "closed"; mouth = "open"; mo = .4f + .4f * abs(sin(a.t * 6)); if (Random.nextFloat() < dt * 4) fx += Fx("note", b.cx + rnd(-R, R) * .5f, b.cy - R, rnd(-20f, 20f), -60f, 1.4f, b.tr.lite) }
                    "peek" -> { val sd = if (a.ox < W / 2) -1f else 1f
                        if (k < .35f) { b.gx = if (sd < 0) -R * .35f else W + R * .35f; b.gy = a.oy }
                        else if (k < .7f) { b.gx = if (sd < 0) -R * .35f else W + R * .35f; b.lean = -sd * .3f }
                        else { b.gx = a.ox; b.gy = a.oy; eye = "pop"; mouth = "open"; mo = .8f
                            if (!a.done) { a.done = true; fx += Fx("txt", if (sd < 0) R * 1.2f else W - R * 1.2f, b.cy - R * 1.1f, 0f, -30f, 1.3f, 0xFFFFE066.toInt(), txt = "boo!") } } }
                    "eyepop" -> { eye = "pop"; mouth = "o"; mo = .7f; b.eyeBig = 1.6f }
                    "poked" -> { eye = "squeeze"; mouth = "open"; mo = .5f; blush = .9f }
                    "laugh" -> { eye = "happy"; mouth = "open"; mo = .6f + .3f * sin(a.t * 30); b.shake = 1f
                        if (Random.nextFloat() < dt * 5) fx += Fx("txt", b.cx + rnd(-R, R), b.cy - R, rnd(-30f, 30f), -60f, 1f, b.tr.lite, txt = if (Random.nextBoolean()) "ha" else "he") }
                    "nap" -> { eye = "closed"; sy = .92f; sx = 1.05f; if (Random.nextFloat() < dt * 1.2f) fx += Fx("txt", b.cx + R * .6f, b.cy - R * .8f, 15f, -35f, 2f, 0xFFCDB4FF.toInt(), txt = "z") }
                    "chomp" -> { val f = flies.firstOrNull { it.owner === b }
                        if (f != null) {
                            f.x = lerpF(f.x, b.cx + cos(f.t * 1.7f + f.ph) * R * 2.2f, min(1f, dt * 1.2f)); f.y = b.cy - R * 1.6f + sin(f.t * 2.3f) * R * .8f
                            b.gx = f.x; b.gy = f.y + R * 1.1f; ltx = f.x; lty = f.y; eye = "pop"; mouth = "o"; mo = .3f
                            if (k > .75f) { b.gy = f.y; mouth = "open"; mo = 1f
                                if (hypot(f.x - b.cx, f.y - b.cy) < R * 1.1f || k > .95f) { flies.remove(f); b.puff = .25f; b.happyT = 1.5f; burst(f.x, f.y, 8, intArrayOf(0xFFFFF3A0.toInt(), 0xFFB8FF6B.toInt())) } }
                        } else { eye = "happy" } }
                }
                if (a.t >= a.dur) { b.act = null; b.melt = 0f; b.gum = 0f; b.eyeBig = 1f }
            }
        }
        if (b.grabK >= 0) { eye = "pop"; mouth = "open"; mo = .6f; blush = .9f }
        if (b.sad > 0f && b.grabK < 0) { eye = "sad"; mouth = "frown" }
        if (b.happyT > 0f) { eye = "heart"; mouth = "open"; mo = .4f; blush = 1f }
        if (b.dizzy > 0f) eye = "swirl"
        if (scare > 0f) { eye = "pop"; mouth = "wavy"; b.shake = 1f }
        if (night && sinceTouch > 20f && !music && b.act == null && b.grabK < 0) { eye = "closed"; mouth = "smile"; sy = .92f; sx = 1.05f }
        val lx: Float; val ly: Float
        if (!ltx.isNaN()) { val dx = ltx - b.cx; val dy = lty - b.cy; val d = hypot(dx, dy) + 1f; lx = dx / d * min(1f, d / R); ly = dy / d * min(1f, d / R) }
        else { lx = cos(t * .5f + b.seed * 9) * .6f; ly = sin(t * .6f + b.seed * 7) * .4f }
        b.look[0] = lerpF(b.look[0], lx, .2f); b.look[1] = lerpF(b.look[1], ly, .2f)
        b.eye = eye; b.mouth = mouth; b.mo = lerpF(b.mo, mo, .3f); b.blush = lerpF(b.blush, blush, .1f)
        b.sx = lerpF(b.sx, sx, .15f); b.sy = lerpF(b.sy, sy, .15f); b.bumpK = lerpF(b.bumpK, bumpK, .15f)
        b.puff *= .05f.pow(dt); b.lean *= .2f.pow(dt); b.shake = max(0f, b.shake - dt * 3); b.gumSplat = max(0f, b.gumSplat - dt); b.eyeBig = lerpF(b.eyeBig, 1f, .06f)
        if (b.act?.type != "spin" && b.spinV == 0f && !(music && (beatN / 8) % 4 == 2)) {
            val r = ((b.rot % TAU) + TAU) % TAU; b.rot = if (r > PI) lerpF(r, TAU, .1f) else lerpF(r, 0f, .1f)
        }
    }

    private class E(var eye: String, var mouth: String, var mo: Float, var sx: Float, var sy: Float, var blush: Float)
    private fun groupThink(b: Blob, g: Group, dt: Float): E {
        val R = b.R; val e = E("n", "smile", .05f, 1f, 1f, .35f)
        when (g.type) {
            "stack" -> { val order = blobs.sortedByDescending { it.R }; var y = gFloor
                for (o in order) { y -= o.R * .95f; if (o === b) break; y -= o.R * .95f }
                val i = order.indexOf(b); b.gx = W / 2 + sin(time * 2 + i) * R * .08f; b.gy = y; e.sy = .9f; e.sx = 1.08f
                val topOne = i == order.size - 1; e.eye = if (topOne) "happy" else "squeeze"; e.mouth = if (topOne) "open" else "wavy"; e.mo = .4f }
            "conga" -> { val i = blobs.indexOf(b); val tt = g.t * .35f - i * .11f; b.gx = W * (.5f + .38f * sin(tt * 2.2f)); b.gy = H * (.5f + .22f * sin(tt * 3.1f)); e.eye = "happy"; e.mouth = "open"
                e.mo = .3f + .3f * abs(sin(g.t * 6 + i)); e.sy = 1 - .1f * abs(sin(g.t * 6 + i)); if (Random.nextFloat() < dt * .8f) fx += Fx("note", b.cx, b.cy - R, 0f, -60f, 1.2f, b.tr.col) }
            "tag" -> { g.cool = max(0f, g.cool - dt * .5f); val chaser = g.a as Blob; val run = g.b as Blob
                if (b === chaser) { b.gx = run.cx; b.gy = run.cy; e.mouth = "grin"; e.mo = .3f }
                else { g.fleeT -= dt; if (g.fleeT < 0) { g.fleeT = 1.4f; val dx = b.cx - chaser.cx; val dy = b.cy - chaser.cy; val d = hypot(dx, dy) + 1f
                        g.fx = clampF(b.cx + dx / d * W * .5f, R, W - R); g.fy = clampF(b.cy + dy / d * H * .4f + rnd(-H * .2f, H * .2f), H * .12f + R, gFloor - R) }
                    b.gx = g.fx; b.gy = g.fy; e.eye = "pop"; e.mouth = "open"; e.mo = .6f }
                if (b === chaser && g.cool <= 0f && hypot(chaser.cx - run.cx, chaser.cy - run.cy) < (chaser.R + run.R) * 1.02f) {
                    g.a = run; g.b = chaser; g.cool = 1.2f; g.fleeT = 0f
                    fx += Fx("txt", (chaser.cx + run.cx) / 2, min(chaser.cy, run.cy) - R, 0f, -40f, 1.2f, 0xFFFFE066.toInt(), txt = "tag!")
                    burst((chaser.cx + run.cx) / 2, (chaser.cy + run.cy) / 2, 10, intArrayOf(0xFFFFE066.toInt(), Color.WHITE)) } }
            "hug" -> { val ga = g.a as Blob; val gb = g.b as Blob; val o = if (b === ga) gb else ga
                val mx = (ga.hx + gb.hx) / 2; val my = (ga.hy + gb.hy) / 2; val sd = if (b === ga) -1f else 1f
                b.gx = mx + sd * R * .75f; b.gy = my; val close = hypot(b.cx - o.cx, b.cy - o.cy) < (R + o.R) * 1.1f
                e.eye = if (close) "happy" else "n"; e.blush = if (close) 1.3f else .5f
                if (close) { e.sx = .88f; e.sy = 1.08f; if (Random.nextFloat() < dt * 2) fx += Fx("heart", mx + rnd(-R, R) * .4f, min(b.cy, o.cy) - R, 0f, -55f, 1.4f, 0xFFFF6FAE.toInt()) } }
        }
        return e
    }

    private fun burst(x: Float, y: Float, n: Int, cols: IntArray) {
        repeat(n) { i -> val a = rnd(0f, TAU); val v = rnd(80f, 240f) * W / 400f
            fx += Fx("star", x, y, cos(a) * v, sin(a) * v, rnd(.5f, 1f), cols[i % cols.size], g = 300f * W / 400f, r = rnd(3f, 6f) * W / 400f) }
    }

    // ---------------------------------------------------------------- paint
    private val path = Path()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokeP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val bodyShaders = HashMap<GloopTrait, RadialGradient>()
    private val gm = android.graphics.Matrix()
    private val INK = 0xFF1A0610.toInt()

    override fun paint(c: Canvas) {
        val a = audio; val music = musicOn
        // disco beams while music plays, over pure black
        if (music) {
            val bx = W / 2; val by = H * .06f
            val cols = intArrayOf(0xFFFF3FD8.toInt(), 0xFF2FE6FF.toInt(), 0xFFFFE066.toInt(), 0xFFA35CFF.toInt())
            for (i in 0 until 4) {
                val an = PI.toFloat() / 2 + sin(time * .7f + i * 1.7f) * .75f; val L = H * .95f; val sp = .13f
                path.reset(); path.moveTo(bx, by); path.lineTo(bx + cos(an - sp) * L, by + sin(an - sp) * L); path.lineTo(bx + cos(an + sp) * L, by + sin(an + sp) * L); path.close()
                c.drawPath(path, ink.color(cols[(i + beatN) % 4], .1f + a.bass * .14f))
            }
        }
        for (f in flies) {
            ink.glow(c, f.x, f.y, W * .035f, W * .035f, 0xFFFFF3A0.toInt(), .9f)
            ink.ell(c, f.x, f.y, W * .006f, W * .006f, 0xFFFFFBE0.toInt())
        }
        candy?.let { cd ->
            val r = W * .02f
            ink.glow(c, cd.x, cd.y, r * 2.8f, r * 2.8f, cd.c, .8f)
            c.save(); c.translate(cd.x, cd.y); c.rotate(cd.t * 2 * 57.3f)
            ink.ell(c, 0f, 0f, r, r, cd.c)
            path.reset(); path.moveTo(-r, 0f); path.lineTo(-r * 1.9f, -r * .75f); path.lineTo(-r * 1.9f, r * .75f); path.close()
            path.moveTo(r, 0f); path.lineTo(r * 1.9f, -r * .75f); path.lineTo(r * 1.9f, r * .75f); path.close(); c.drawPath(path, ink.color(cd.c))
            ink.arc(c, 0f, 0f, r * .6f, 0f, PI.toFloat(), Color.WHITE, r * .25f, .8f)
            c.restore()
        }
        // soft floor shadows
        for (b in blobs) { val d = clampF((gFloor - (b.cy + b.R)) / H, 0f, 1f); ink.ell(c, b.cx, gFloor + 2f, b.R * (.9f - d * .5f), b.R * .12f * (1 - d * .5f), Color.BLACK, .35f * (1 - d)) }
        for (b in blobs.sortedBy { it.cy }) drawBlob(c, b, music)
        // charging: the battery hops from one to the next like a hot potato
        if (charging && blobs.isNotEmpty() && candy == null) {
            val n = blobs.size; val k = (time * .8f) % n; val i0 = k.toInt(); val f = k - i0
            val p0 = blobs[i0 % n]; val p1 = blobs[(i0 + 1) % n]
            val bx = lerpF(p0.cx, p1.cx, easeF(f)); val by = lerpF(p0.cy, p1.cy, easeF(f)) - p0.R * 1.3f - sin(f * PI.toFloat()) * p0.R * 1.2f
            val bw = p0.R * .9f
            ink.glow(c, bx, by, bw * 1.2f, bw * .9f, 0xFF7CFFB0.toInt(), .45f)
            ink.r.set(bx - bw / 2, by - bw / 4, bx + bw / 2, by + bw / 4)
            c.drawRoundRect(ink.r, bw * .1f, bw * .1f, ink.stroke(0xFF7CFFB0.toInt(), bw * .07f))
            c.drawRect(bx - bw / 2 + bw * .08f, by - bw / 4 + bw * .08f, bx - bw / 2 + bw * .08f + (bw - bw * .16f) * battery, by + bw / 4 - bw * .08f, ink.color(0xFF7CFFB0.toInt(), .9f))
        }
        for (q in fx) {
            val al = min(1f, q.life * 2)
            when (q.k) {
                "note" -> ink.note(c, q.x, q.y, W * .022f, q.c, al)
                "heart" -> heart(c, q.x, q.y, W * .018f, q.c, al)
                "star" -> star(c, q.x, q.y, q.r, q.life * 5, q.c, al)
                "txt" -> ink.text(c, q.txt, q.x, q.y, W * .042f, q.c, al)
            }
        }
    }

    private fun bodyShader(tr: GloopTrait) = bodyShaders.getOrPut(tr) {
        RadialGradient(0f, 0f, 1f, intArrayOf(tr.lite, tr.col, tr.dark), floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP)
    }

    private fun drawBlob(c: Canvas, b: Blob, music: Boolean) {
        val pts = b.pts; val N = b.N; val R = b.R; val tr = b.tr
        val cx = b.cx + (if (b.shake > 0f) sin(time * 60) * R * .04f * b.shake else 0f); val cy = b.cy; val t = time
        ink.glow(c, cx, cy, R * 2f, R * 2f, tr.col, .28f + (if (music) audio.bass * .25f else 0f))
        // the point of the body that faces "up" carries the accessories
        val up = -PI.toFloat() / 2 + b.rot; val ux = cos(up); val uy = sin(up)
        var topX = cx; var topY = cy; var bd = -1e9f
        for (q in pts) { val d = (q.x - cx) * ux + (q.y - cy) * uy; if (d > bd) { bd = d; topX = q.x; topY = q.y } }
        c.save(); c.translate(topX, topY); c.rotate((b.rot + b.lean * .5f) * 57.29578f)
        val trb = if (music) audio.treble else 0f
        when (tr.kind) {
            "horns" -> for (sd in intArrayOf(-1, 1)) { path.reset(); path.moveTo(sd * R * .3f, R * .25f); path.quadTo(sd * R * .68f, -R * .05f, sd * R * .6f, -R * .45f); path.lineTo(sd * R * .5f, R * .2f); path.close(); c.drawPath(path, ink.color(tr.lite)) }
            "bunny" -> for (sd in intArrayOf(-1, 1)) { val fl = sin(t * 3 + sd + b.seed * 5) * .15f; c.save(); c.translate(sd * R * .32f, R * .2f); c.rotate((sd * .25f + fl) * 57.3f)
                ink.ell(c, 0f, -R * .5f, R * .16f, R * .5f, tr.col); ink.ell(c, 0f, -R * .5f, R * .08f, R * .36f, tr.lite); c.restore() }
            "cat" -> for (sd in intArrayOf(-1, 1)) { path.reset(); path.moveTo(sd * R * .15f, R * .25f); path.lineTo(sd * R * .5f, -R * .32f); path.lineTo(sd * R * .68f, R * .3f); path.close(); c.drawPath(path, ink.color(tr.col))
                path.reset(); path.moveTo(sd * R * .3f, R * .22f); path.lineTo(sd * R * .5f, -R * .15f); path.lineTo(sd * R * .58f, R * .25f); path.close(); c.drawPath(path, ink.color(tr.lite)) }
            "spikes" -> for (i in -2..2) { path.reset(); path.moveTo(i * R * .22f - R * .12f, R * .12f); path.lineTo(i * R * .22f, -R * (.28f - .05f * abs(i)) - trb * R * .12f); path.lineTo(i * R * .22f + R * .12f, R * .12f); path.close(); c.drawPath(path, ink.color(if (i % 2 != 0) tr.lite else tr.col)) }
            "antenna" -> { val sw = sin(t * 3 + b.seed * 5) * R * .15f + (if (music) audio.mid * R * .2f else 0f); val ex = R * .2f + sw; val ey = -R * .55f
                path.reset(); path.moveTo(R * .05f, R * .1f); path.quadTo(R * .1f, -R * .25f, ex, ey); c.drawPath(path, ink.stroke(tr.col, max(1.5f, R * .05f)))
                ink.glow(c, ex, ey, R * .3f, R * .3f, tr.col, .9f + trb * .4f); ink.ell(c, ex, ey, R * .09f, R * .09f, tr.lite) }
            "crown" -> { path.reset(); path.moveTo(-R * .32f, R * .12f); path.lineTo(-R * .36f, -R * .25f); path.lineTo(-R * .16f, -R * .06f); path.lineTo(0f, -R * .34f); path.lineTo(R * .16f, -R * .06f); path.lineTo(R * .36f, -R * .25f); path.lineTo(R * .32f, R * .12f); path.close(); c.drawPath(path, ink.color(0xFFFFD23D.toInt()))
                ink.ell(c, -R * .2f, R * .02f, R * .045f, R * .045f, 0xFFFF3D6E.toInt()); ink.ell(c, 0f, R * .02f, R * .045f, R * .045f, 0xFF38E8FF.toInt()); ink.ell(c, R * .2f, R * .02f, R * .045f, R * .045f, 0xFF7DFF6B.toInt()) }
            "sprout" -> { c.rotate(sin(t * 2 + b.seed * 4) * .2f * 57.3f); ink.line(c, 0f, R * .15f, 0f, -R * .25f, 0xFF3E7A0A.toInt(), R * .05f)
                ink.ell(c, -R * .16f, -R * .3f, R * .17f, R * .08f, 0xFF7DFF6B.toInt(), 1f, .5f); ink.ell(c, R * .16f, -R * .3f, R * .17f, R * .08f, 0xFF7DFF6B.toInt(), 1f, -.5f); ink.ell(c, 0f, -R * .3f, R * .06f, R * .06f, 0xFFFF6FD8.toInt()) }
        }
        if (tr.bow) { c.save(); c.translate(R * .38f, R * .2f); for (sd in intArrayOf(-1, 1)) { path.reset(); path.moveTo(0f, 0f); path.lineTo(sd * R * .2f, -R * .12f); path.lineTo(sd * R * .2f, R * .12f); path.close(); c.drawPath(path, ink.color(0xFFFF3D9A.toInt())) }
            ink.ell(c, 0f, 0f, R * .05f, R * .05f, 0xFFFF3D9A.toInt()); c.restore() }
        c.restore()
        // the soft body through its points
        path.reset()
        val l = pts[N - 1]; val f = pts[0]; path.moveTo((l.x + f.x) / 2, (l.y + f.y) / 2)
        for (i in 0 until N) { val p = pts[i]; val q = pts[(i + 1) % N]; path.quadTo(p.x, p.y, (p.x + q.x) / 2, (p.y + q.y) / 2) }
        path.close()
        val sh = bodyShader(tr); gm.reset(); gm.setScale(R * 1.25f, R * 1.25f); gm.postTranslate(cx - R * .35f, cy - R * .45f); sh.setLocalMatrix(gm)
        fill.shader = sh; fill.alpha = 255; c.drawPath(path, fill); fill.shader = null
        c.drawPath(path, ink.stroke(tr.col, max(2f, R * .03f), .75f))
        c.save(); c.clipPath(path)
        ink.ell(c, cx - R * .38f, cy - R * .5f, R * .28f, R * .14f, Color.WHITE, .28f, -.6f)
        ink.ell(c, cx - R * .12f, cy - R * .66f, R * .05f, R * .05f, Color.WHITE, .5f)
        c.restore()
        // face
        c.save(); c.translate(cx + b.look[0] * R * .14f, cy + b.look[1] * R * .1f); c.rotate((b.rot + b.lean) * 57.29578f)
        c.scale(b.sx, b.sy * (1 - b.melt * .35f)); if (b.melt > 0f) c.translate(0f, R * .25f * b.melt)
        face(c, b, R)
        c.restore()
    }

    private fun face(c: Canvas, b: Blob, R: Float) {
        val t = time; val eye = b.eye; val E = b.eyeBig; val tr = b.tr
        val eyes = when (tr.eyes) { 1 -> arrayOf(floatArrayOf(0f, -.14f, .36f)); 3 -> arrayOf(floatArrayOf(-.36f, -.08f, .17f), floatArrayOf(0f, -.3f, .17f), floatArrayOf(.36f, -.08f, .17f)); else -> arrayOf(floatArrayOf(-.32f, -.15f, .22f), floatArrayOf(.32f, -.15f, .22f)) }
        val bl = if (b.blink > 0f && (eye == "n" || eye == "pop")) .12f else 1f
        eyes.forEachIndexed { i, e ->
            val ex = e[0] * R; val ey = e[1] * R; val er = e[2] * R * (if (eye == "pop") 1.25f else 1f) * E
            when {
                eye == "happy" || (eye == "wink" && i == eyes.size - 1) -> ink.arc(c, ex, ey + er * .4f, er * .75f, PI.toFloat() * 1.15f, PI.toFloat() * 1.85f, INK, R * .07f)
                eye == "closed" -> ink.arc(c, ex, ey - er * .25f, er * .7f, PI.toFloat() * .15f, PI.toFloat() * .85f, INK, R * .06f)
                eye == "squeeze" -> { val s = if (ex < 0 || eyes.size == 1) 1f else -1f; path.reset(); path.moveTo(ex - er * .6f * s, ey - er * .55f); path.lineTo(ex + er * .45f * s, ey); path.lineTo(ex - er * .6f * s, ey + er * .55f); c.drawPath(path, ink.stroke(INK, R * .07f)) }
                eye == "x" -> { ink.line(c, ex - er * .5f, ey - er * .5f, ex + er * .5f, ey + er * .5f, INK, R * .06f); ink.line(c, ex + er * .5f, ey - er * .5f, ex - er * .5f, ey + er * .5f, INK, R * .06f) }
                eye == "heart" -> { val s = er * 1.1f * (1 + .1f * sin(t * 10)); heart(c, ex, ey, s, 0xFFFF2F7A.toInt(), 1f); ink.ell(c, ex - s * .35f, ey - s * .3f, s * .15f, s * .15f, Color.WHITE) }
                else -> {
                    c.save(); c.translate(ex, ey); c.scale(1f, bl)
                    ink.ell(c, 0f, 0f, er, er, Color.WHITE)
                    c.drawCircle(0f, 0f, er, ink.stroke(tr.dark, max(1f, R * .025f)))
                    if (eye == "swirl") {
                        path.reset(); var aa = 0f; var first = true
                        while (aa < TAU * 2.4f) { val r = aa * er * .12f; val a2 = aa + t * 10; if (first) { path.moveTo(cos(a2) * r, sin(a2) * r); first = false } else path.lineTo(cos(a2) * r, sin(a2) * r); aa += .25f }
                        c.drawPath(path, ink.stroke(INK, R * .035f))
                    } else {
                        val po = er * .42f; val pr = er * (if (eye == "pop") .32f else .5f); val px = b.look[0] * po; val py = b.look[1] * po
                        ink.ell(c, px, py, pr, pr, 0xFF0A0A12.toInt())
                        ink.ell(c, px - pr * .35f, py - pr * .35f, pr * .3f, pr * .3f, Color.WHITE)
                        ink.ell(c, px + pr * .3f, py + pr * .35f, pr * .12f, pr * .12f, Color.WHITE)
                        if (eye == "sad") { path.reset(); path.moveTo(-er * 1.1f, -er * 1.1f); path.lineTo(er * 1.1f, -er * 1.1f); path.lineTo(if (ex < 0) er * 1.1f else -er * 1.1f, -er * .15f); path.close(); c.drawPath(path, ink.color(tr.col)) }
                    }
                    c.restore()
                }
            }
        }
        // blush, freckles
        for (sd in intArrayOf(-1, 1)) ink.ell(c, sd * R * .55f, R * .18f, R * .11f, R * .065f, 0xFFFF5082.toInt(), .35f * b.blush + .1f)
        if (tr.freck) for (sd in intArrayOf(-1, 1)) for (p in arrayOf(floatArrayOf(.48f, .1f), floatArrayOf(.58f, .14f), floatArrayOf(.52f, .22f))) ink.ell(c, sd * R * p[0], R * p[1], R * .018f, R * .018f, tr.dark, .55f)
        // mouth
        val my = R * .36f; val mw = R * (if (tr.eyes == 1) .3f else .24f); val mo = b.mo; val m = b.mouth
        if (b.gum > 0f) { val gr = R * (.08f + .55f * b.gum); ink.ell(c, 0f, my + gr * .5f, gr, gr, 0xFFFF8CCD.toInt(), .85f); ink.ell(c, -gr * .35f, my + gr * .15f, gr * .2f, gr * .12f, Color.WHITE, .6f, -.6f); return }
        if (b.gumSplat > 0f) for (p in arrayOf(floatArrayOf(-.4f, -.1f, .18f), floatArrayOf(.3f, .05f, .2f), floatArrayOf(0f, .3f, .22f), floatArrayOf(.45f, -.25f, .12f))) ink.ell(c, p[0] * R, p[1] * R, p[2] * R, p[2] * R, 0xFFFF8CCD.toInt(), b.gumSplat * .7f)
        when {
            m == "open" || (m == "smile" && mo > .14f) || m == "o" -> {
                val ow = if (m == "o") mw * .5f else mw; val oh = R * .3f * mo + R * .04f
                ink.r.set(-ow, my - oh, ow, my + oh); path.reset(); path.addOval(ink.r, Path.Direction.CW)
                c.drawPath(path, ink.color(INK))
                c.save(); c.clipPath(path); ink.ell(c, 0f, my + oh * .9f, ow * .7f, R * .14f, 0xFFFF6B8B.toInt()); c.restore()
                if (tr.fangs) for (sd in intArrayOf(-1, 1)) { path.reset(); path.moveTo(sd * ow * .55f, my - oh * .85f); path.lineTo(sd * ow * .35f, my - oh * .85f); path.lineTo(sd * ow * .45f, my - oh * .85f + R * .08f); path.close(); c.drawPath(path, ink.color(Color.WHITE)) }
            }
            m == "grin" -> { path.reset(); path.moveTo(-mw, my - R * .04f); path.quadTo(0f, my + R * .3f, mw, my - R * .04f); path.close(); c.drawPath(path, ink.color(INK)); c.drawRect(-mw * .7f, my - R * .03f, mw * .7f, my + R * .03f, ink.color(Color.WHITE)) }
            m == "tongue" -> { ink.arc(c, 0f, my - R * .08f, mw * .8f, .35f, PI.toFloat() - .35f, INK, max(1.5f, R * .05f)); ink.ell(c, mw * .2f, my + R * .08f, R * .09f, R * .12f, 0xFFFF6B8B.toInt()) }
            m == "frown" -> ink.arc(c, 0f, my + R * .12f, mw * .6f, PI.toFloat() * 1.2f, PI.toFloat() * 1.8f, INK, max(1.5f, R * .05f))
            m == "wavy" -> { path.reset(); for (i in 0..8) { val x = -mw + i * mw / 4; val y = my + sin(i * 1.6f + t * 14) * R * .03f; if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }; c.drawPath(path, ink.stroke(INK, max(1.5f, R * .05f))) }
            else -> { ink.arc(c, 0f, my - R * .08f, mw * .8f, .35f, PI.toFloat() - .35f, INK, max(1.5f, R * .05f))
                if (tr.fangs) { path.reset(); path.moveTo(mw * .3f, my + R * .02f); path.lineTo(mw * .5f, my + R * .01f); path.lineTo(mw * .4f, my + R * .1f); path.close(); c.drawPath(path, ink.color(Color.WHITE)) } }
        }
    }

    private fun heart(c: Canvas, x: Float, y: Float, s: Float, col: Int, a: Float) {
        path.reset(); path.moveTo(x, y + s * .35f)
        path.cubicTo(x - s * 1.1f, y - s * .35f, x - s * .45f, y - s * 1.05f, x, y - s * .42f)
        path.cubicTo(x + s * .45f, y - s * 1.05f, x + s * 1.1f, y - s * .35f, x, y + s * .35f); path.close()
        c.drawPath(path, ink.color(col, a))
    }
    private fun star(c: Canvas, x: Float, y: Float, r: Float, rot: Float, col: Int, a: Float) {
        ink.glow(c, x, y, r * 2.2f, r * 2.2f, col, a * .6f)
        path.reset()
        for (k in 0 until 10) { val rr = if (k % 2 == 1) r * .42f else r; val an = k * PI.toFloat() / 5 - PI.toFloat() / 2 + rot; if (k == 0) path.moveTo(x + cos(an) * rr, y + sin(an) * rr) else path.lineTo(x + cos(an) * rr, y + sin(an) * rr) }
        path.close(); c.drawPath(path, ink.color(col, a))
    }

    private fun rnd(a: Float, b: Float) = a + Random.nextFloat() * (b - a)

    private companion object {
        const val TAU = (PI * 2).toFloat()
        val SOLO = listOf("roam", "roam", "hop", "spin", "stretch", "gum", "blep", "wave", "sneeze", "melt", "shy", "sing", "peek", "eyepop", "chomp", "laugh", "nap", "roam")
        val DUR = mapOf("roam" to 3f, "hop" to 2.4f, "spin" to 1.8f, "stretch" to 2.6f, "gum" to 3.4f, "blep" to 2.2f, "wave" to 2.6f, "sneeze" to 2.4f, "melt" to 3.4f,
            "shy" to 2.6f, "sing" to 3.2f, "peek" to 4.2f, "eyepop" to 1.5f, "chomp" to 5f, "laugh" to 2.2f, "nap" to 5f, "poked" to 1.2f)
    }
}
