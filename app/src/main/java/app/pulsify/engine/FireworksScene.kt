package app.pulsify.engine

import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Fireworks on pure black.
 *  - On its own it stays calm: one small firework every 3 seconds (a rocket climbs, bursts, fades).
 *  - Your finger makes the show: touching bursts a firework right under it, dragging blooms one
 *    after another along the path with a trail of glitter, and letting go sends a last rocket up.
 *  - With music it launches a little more often, on its own rhythm.
 * Sparks are simulated on the CPU (gravity, air drag) and drawn as soft points twice: into a
 * half-size texture that fades a little each frame (the trails and the glow), and sharp on top.
 * Shells: peony (a filled ball), ring, willow (long golden droop), crackle (it pops at the end),
 * palm (thick arms) and a heart now and then.
 */
class FireworksScene : FullScene {
    override val kind = KIND

    /** Palette: 0 Golden Night, 1 Festival (every colour), 2 Silver Rain. */
    @Volatile var palette = 0

    private var w = 1; private var h = 1
    private var aspect = 1f
    private var time = 0f
    private var sinceTouch = 99f
    override val busy: Boolean get() = sinceTouch < 4f || n > 0

    // ---- sparks: x, y (height units, y up), vx, vy, age, life, r, g, b, size, kind ----
    private val MAX = 3200
    private val px = FloatArray(MAX); private val py = FloatArray(MAX); private val vx = FloatArray(MAX); private val vy = FloatArray(MAX)
    private val age = FloatArray(MAX); private val life = FloatArray(MAX)
    private val cr = FloatArray(MAX); private val cg = FloatArray(MAX); private val cb = FloatArray(MAX)
    private val sz = FloatArray(MAX); private val kd = IntArray(MAX); private val drag = FloatArray(MAX)
    private var n = 0

    // ---- rockets on their way up ----
    private class Rocket(var x: Float, var y: Float, val vx: Float, var vy: Float, val ty: Float, val shell: Int, val scale: Float, val hue: Float)
    private val rockets = ArrayList<Rocket>()

    private var nextCalm = 1.2f
    private var nextMusic = 1f
    private var down = false; private var lx = 0f; private var ly = 0f; private var travelled = 0f; private var downT = 0f
    private var trailAcc = 0f

    // ---- GL ----
    private var pointProg = 0; private var fadeProg = 0; private var compProg = 0
    private var vbo = 0; private var quad = 0
    private val trail = IntArray(1); private val trailFbo = IntArray(1); private var tw = 0; private var th = 0
    private val pu = HashMap<String, Int>(); private val cu = HashMap<String, Int>(); private var fadeA = -1
    private val data: FloatBuffer = ByteBuffer.allocateDirect(MAX * 7 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    override fun create() {
        pointProg = Gl.program(POINT_VS, POINT_FS, "aCol", "aSize")
        fadeProg = Gl.program(QUAD_VS, FADE_FS)
        compProg = Gl.program(QUAD_VS, COMP_FS)
        for (k in listOf("uAspect", "uScale")) pu[k] = GLES20.glGetUniformLocation(pointProg, k)
        for (k in listOf("uTex", "uTexel", "uBright")) cu[k] = GLES20.glGetUniformLocation(compProg, k)
        fadeA = GLES20.glGetUniformLocation(fadeProg, "uA")
        val ids = IntArray(2); GLES20.glGenBuffers(2, ids, 0); vbo = ids[0]; quad = ids[1]
        val tri = floatArrayOf(-1f, -1f, 3f, -1f, -1f, 3f)
        val fb = ByteBuffer.allocateDirect(tri.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(tri); fb.position(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quad)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, tri.size * 4, fb, GLES20.GL_STATIC_DRAW)
    }

    override fun size(width: Int, height: Int) {
        w = max(1, width); h = max(1, height); aspect = w.toFloat() / h
        val nw = max(1, w / 2); val nh = max(1, h / 2)
        if (nw == tw && nh == th) return
        freeTrail()
        tw = nw; th = nh
        GLES20.glGenTextures(1, trail, 0); GLES20.glGenFramebuffers(1, trailFbo, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, trail[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, tw, th, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, trailFbo[0])
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, trail[0], 0)
        GLES20.glClearColor(0f, 0f, 0f, 1f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, Gl.target)
    }

    // ---- touch (normalised screen, y down) ----
    private fun sx(nx: Float) = nx * aspect
    private fun sy(ny: Float) = 1f - ny

    override fun touchDown(nx: Float, ny: Float) {
        down = true; sinceTouch = 0f; lx = nx; ly = ny; travelled = 0f; downT = time
        burst(sx(nx), sy(ny), pickShell(), 1.0f, Random.nextFloat())
    }

    override fun touchMove(nx: Float, ny: Float) {
        sinceTouch = 0f
        val d = hypot((nx - lx) * aspect, ny - ly)
        if (d < 0.002f) return
        // glitter along the finger
        trailAcc += d
        while (trailAcc > 0.012f) {
            trailAcc -= 0.012f
            val t = Random.nextFloat()
            glitter(sx(lx + (nx - lx) * t), sy(ly + (ny - ly) * t))
        }
        travelled += d
        if (travelled > 0.13f) {
            travelled = 0f
            burst(sx(nx), sy(ny), pickShell(), 0.62f + Random.nextFloat() * 0.3f, Random.nextFloat())
        }
        lx = nx; ly = ny
    }

    override fun touchUp() {
        if (!down) return
        down = false
        // a long drag ends with a big rocket going up
        if (time - downT > 0.6f) launch(0.2f + Random.nextFloat() * 0.6f, 0.62f + Random.nextFloat() * 0.18f, pickShell(), 1.15f)
    }

    fun tap(nx: Float, ny: Float) { touchDown(nx, ny); touchUp() }

    // ---- shows ----

    private fun pickShell(): Int {
        val r = Random.nextFloat()
        return when {
            palette == 2 -> if (r < 0.55f) WILLOW else if (r < 0.8f) PEONY else CRACKLE
            r < 0.30f -> PEONY
            r < 0.46f -> RING
            r < 0.62f -> WILLOW
            r < 0.78f -> CRACKLE
            r < 0.94f -> PALM
            else -> HEART
        }
    }

    /** A rocket from the bottom of the screen to (x, y) in screen fractions (y up). */
    private fun launch(fx: Float, fy: Float, shell: Int, scale: Float) {
        val x0 = (fx + (Random.nextFloat() - 0.5f) * 0.15f).coerceIn(0.08f, 0.92f) * aspect
        val tx = fx * aspect; val ty = fy
        val dur = 0.95f + Random.nextFloat() * 0.25f
        // aim so it slows to its apex right at the target (gravity G on the way up)
        val vy0 = (ty + 0.5f * G * dur * dur) / dur
        rockets += Rocket(x0, -0.02f, (tx - x0) / dur, vy0, ty, shell, scale, Random.nextFloat())
    }

    private fun color(hue: Float, k: Int, out: FloatArray) {
        when (palette) {
            0 -> { // gold, amber, a touch of white
                val pick = (hue * 3f + k * 0.37f) % 3f
                if (pick < 1.4f) { out[0] = 1f; out[1] = 0.72f; out[2] = 0.28f } else if (pick < 2.4f) { out[0] = 1f; out[1] = 0.48f; out[2] = 0.14f } else { out[0] = 1f; out[1] = 0.93f; out[2] = 0.78f }
            }
            2 -> { if ((k and 3) == 0) { out[0] = 0.62f; out[1] = 0.78f; out[2] = 1f } else { out[0] = 0.92f; out[1] = 0.95f; out[2] = 1f } }
            else -> { // festival: the shell's hue, a second hue for some sparks
                val hh = if ((k and 7) == 0) (hue + 0.5f) % 1f else hue
                hsv(hh, 0.75f, 1f, out)
            }
        }
    }

    private val tmp = FloatArray(3)

    private fun spark(x: Float, y: Float, vxx: Float, vyy: Float, lf: Float, size: Float, kind: Int, r: Float, g: Float, b: Float, dr: Float = 1.3f) {
        if (n >= MAX) return
        val i = n++
        px[i] = x; py[i] = y; vx[i] = vxx; vy[i] = vyy; age[i] = 0f; life[i] = lf; sz[i] = size; kd[i] = kind
        cr[i] = r; cg[i] = g; cb[i] = b; drag[i] = dr
    }

    private fun glitter(x: Float, y: Float) {
        color(Random.nextFloat(), Random.nextInt(8), tmp)
        val a = Random.nextFloat() * 2f * PI.toFloat(); val v = 0.02f + Random.nextFloat() * 0.06f
        spark(x, y, cos(a) * v, sin(a) * v + 0.03f, 0.5f + Random.nextFloat() * 0.6f, 0.55f, GLITTER, tmp[0], tmp[1], tmp[2], 2.5f)
    }

    /** A shell bursting at (x, y) in height units. */
    private fun burst(x: Float, y: Float, shell: Int, scale: Float, hue: Float) {
        val room = MAX - n
        if (room < 40) return
        val v0 = 0.4f * scale
        when (shell) {
            PEONY, CRACKLE -> {
                val cnt = min(room, (130 * scale).toInt() + 30)
                for (k in 0 until cnt) {
                    // even directions on a sphere, seen from the front: a filled ball
                    val z = Random.nextFloat() * 2f - 1f; val a = Random.nextFloat() * 2f * PI.toFloat(); val rr = sqrt(1f - z * z)
                    val sp = v0 * (0.92f + Random.nextFloat() * 0.12f)
                    color(hue, k, tmp)
                    spark(x, y, cos(a) * rr * sp, sin(a) * rr * sp, 1.5f + Random.nextFloat() * 0.6f, 1f, if (shell == CRACKLE) CRACK else NORMAL, tmp[0], tmp[1], tmp[2])
                }
            }
            RING -> {
                val cnt = min(room, (90 * scale).toInt() + 20)
                val tilt = 0.35f + Random.nextFloat() * 0.6f; val rot = Random.nextFloat() * PI.toFloat()
                for (k in 0 until cnt) {
                    val a = k * 2f * PI.toFloat() / cnt
                    val ex = cos(a); val ey = sin(a) * tilt
                    val rx = ex * cos(rot) - ey * sin(rot); val ry = ex * sin(rot) + ey * cos(rot)
                    color(hue, k, tmp)
                    spark(x, y, rx * v0, ry * v0, 1.6f + Random.nextFloat() * 0.4f, 1.05f, NORMAL, tmp[0], tmp[1], tmp[2])
                }
                // a small core
                for (k in 0 until min(room - cnt, 24)) { val a = Random.nextFloat() * 6.283f; val sp = v0 * 0.3f * Random.nextFloat()
                    spark(x, y, cos(a) * sp, sin(a) * sp, 1.0f, 0.8f, NORMAL, 1f, 0.95f, 0.85f) }
            }
            WILLOW -> {
                val cnt = min(room, (110 * scale).toInt() + 20)
                for (k in 0 until cnt) {
                    val z = Random.nextFloat() * 2f - 1f; val a = Random.nextFloat() * 2f * PI.toFloat(); val rr = sqrt(1f - z * z)
                    val sp = v0 * 0.8f * (0.9f + Random.nextFloat() * 0.15f)
                    if (palette == 2) color(hue, k, tmp) else { tmp[0] = 1f; tmp[1] = 0.66f; tmp[2] = 0.24f }
                    spark(x, y, cos(a) * rr * sp, sin(a) * rr * sp, 3.0f + Random.nextFloat() * 1.0f, 0.85f, WILLOW_K, tmp[0], tmp[1], tmp[2], 2.2f)
                }
            }
            PALM -> {
                val arms = 7 + Random.nextInt(3)
                val per = min(room / arms, (16 * scale).toInt() + 6)
                for (k in 0 until arms) {
                    val a = k * 2f * PI.toFloat() / arms + Random.nextFloat() * 0.2f + PI.toFloat() * 0.5f
                    color(hue, k, tmp)
                    for (j in 0 until per) {
                        val sp = v0 * (0.45f + 0.65f * j / per)
                        spark(x, y, cos(a) * sp, sin(a) * sp + 0.05f, 1.8f + Random.nextFloat() * 0.4f, 1.25f, NORMAL, tmp[0], tmp[1], tmp[2], 1.1f)
                    }
                }
            }
            else -> { // heart
                val cnt = min(room, (110 * scale).toInt() + 20)
                for (k in 0 until cnt) {
                    val t = k * 2f * PI.toFloat() / cnt
                    val hx = 16f * sin(t) * sin(t) * sin(t); val hy = 13f * cos(t) - 5f * cos(2 * t) - 2f * cos(3 * t) - cos(4 * t)
                    val sp = v0 / 17f
                    if (palette == 1) { tmp[0] = 1f; tmp[1] = 0.35f; tmp[2] = 0.6f } else color(hue, k, tmp)
                    spark(x, y, hx * sp, hy * sp, 1.7f, 1.05f, NORMAL, tmp[0], tmp[1], tmp[2], 1.6f)
                }
            }
        }
        // the flash
        if (n < MAX) spark(x, y, 0f, 0f, 0.22f, 9f * scale, FLASH, 1f, 0.95f, 0.85f)
    }

    override fun update(dt: Float, input: SceneInput) {
        time += dt; sinceTouch += dt
        // calm on its own: one firework every 3 seconds (a bit more often while music plays)
        nextCalm -= dt
        if (nextCalm <= 0f) {
            nextCalm = 3f
            if (rockets.size < 3) launch(0.22f + Random.nextFloat() * 0.56f, 0.55f + Random.nextFloat() * 0.25f, pickShell(), 0.72f)
        }
        if (input.audio.active) {
            nextMusic -= dt
            if (nextMusic <= 0f) { nextMusic = 1.1f + Random.nextFloat() * 0.6f; launch(0.15f + Random.nextFloat() * 0.7f, 0.5f + Random.nextFloat() * 0.3f, pickShell(), 0.8f) }
        }
        // rockets climb with a sputtering trail and burst at the top
        val it = rockets.iterator()
        while (it.hasNext()) {
            val r = it.next()
            r.vy -= G * dt; r.x += r.vx * dt; r.y += r.vy * dt
            if (n < MAX) spark(r.x, r.y, (Random.nextFloat() - 0.5f) * 0.02f, -0.03f - Random.nextFloat() * 0.03f, 0.35f + Random.nextFloat() * 0.25f, 0.6f, TRAIL, 1f, 0.75f, 0.4f, 2f)
            if (r.vy <= 0.02f || r.y >= r.ty) { burst(r.x, r.y, r.shell, r.scale, r.hue); it.remove() }
        }
        // sparks
        var i = 0
        while (i < n) {
            age[i] += dt
            if (age[i] >= life[i]) {
                if (kd[i] == CRACK && n < MAX - 3) { // pop into a few white flecks
                    for (k in 0 until 3) { val a = Random.nextFloat() * 6.283f; val v = 0.03f + Random.nextFloat() * 0.03f
                        spark(px[i], py[i], cos(a) * v, sin(a) * v, 0.18f + Random.nextFloat() * 0.12f, 0.75f, GLITTER, 1f, 1f, 0.95f, 3f) }
                }
                kill(i); continue
            }
            val k = exp(-drag[i] * dt)
            vx[i] *= k; vy[i] = vy[i] * k - G * dt * (if (kd[i] == WILLOW_K) 0.55f else 0.42f)
            px[i] += vx[i] * dt; py[i] += vy[i] * dt
            i++
        }
    }

    private fun kill(i: Int) {
        val j = --n
        if (i == j) return
        px[i] = px[j]; py[i] = py[j]; vx[i] = vx[j]; vy[i] = vy[j]; age[i] = age[j]; life[i] = life[j]
        cr[i] = cr[j]; cg[i] = cg[j]; cb[i] = cb[j]; sz[i] = sz[j]; kd[i] = kd[j]; drag[i] = drag[j]
    }

    /** Fills the vertex buffer: x, y (height units), r, g, b, a, size (px). Returns the count. */
    private fun fill(scalePx: Float, dim: Float): Int {
        data.position(0)
        var c = 0
        for (i in 0 until n) {
            val f = age[i] / life[i]
            var a: Float; var r = cr[i]; var g = cg[i]; var b = cb[i]
            when (kd[i]) {
                FLASH -> { a = (1f - f) * (1f - f) * 0.9f }
                TRAIL -> { a = (1f - f) * 0.7f }
                GLITTER -> { a = (1f - f) * (0.4f + 0.6f * ((i * 7919 + (time * 30f).toInt()) % 3 / 2f)) }
                else -> {
                    // white-hot at first, then the colour, then an ember that fades
                    val hot = max(0f, 1f - f * 6f)
                    r += (1f - r) * hot; g += (1f - g) * hot; b += (1f - b) * hot
                    a = (1f - f).let { it * sqrt(it) }
                    if (kd[i] == WILLOW_K) { a = (1f - f) * 0.95f; val e = f * 0.6f; g *= 1f - e * 0.5f; b *= 1f - e }
                    if (kd[i] == CRACK && f > 0.6f) a *= 0.5f + 0.5f * abs(sin(time * 40f + i))
                }
            }
            a *= dim
            if (a < 0.01f) continue
            val size = sz[i] * scalePx * (if (kd[i] == FLASH) 1f else 0.75f + 0.25f * (1f - f))
            data.put(px[i]); data.put(py[i]); data.put(r); data.put(g); data.put(b); data.put(a); data.put(size)
            c++
        }
        data.position(0)
        return c
    }

    private fun drawPoints(count: Int) {
        GLES20.glUseProgram(pointProg)
        GLES20.glUniform1f(pu["uAspect"]!!, aspect)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glEnableVertexAttribArray(0); GLES20.glEnableVertexAttribArray(1); GLES20.glEnableVertexAttribArray(2)
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 28, 0)
        GLES20.glVertexAttribPointer(1, 4, GLES20.GL_FLOAT, false, 28, 8)
        GLES20.glVertexAttribPointer(2, 1, GLES20.GL_FLOAT, false, 28, 24)
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, count)
        GLES20.glDisableVertexAttribArray(1); GLES20.glDisableVertexAttribArray(2)
    }

    override fun draw(input: SceneInput) {
        if (tw == 0) size(w, h)
        val dim = (when { input.lowBattery -> 0.65f; input.mood == app.pulsify.core.Mood.NIGHT -> 0.8f; else -> 1f }) * input.brightness
        val base = h * 0.005f
        // 1. trails: fade what is there, then add the sparks (soft, half size)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, trailFbo[0])
        GLES20.glViewport(0, 0, tw, th)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glUseProgram(fadeProg)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quad)
        GLES20.glEnableVertexAttribArray(0)
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, 0)
        GLES20.glBlendEquation(GLES20.GL_FUNC_ADD)
        GLES20.glBlendFunc(GLES20.GL_ZERO, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glUniform4f(fadeA, 0f, 0f, 0f, 0.12f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3)
        // ...and take away a hair, so 8-bit leftovers never get stuck as grey ghosts
        GLES20.glBlendEquation(GLES20.GL_FUNC_REVERSE_SUBTRACT)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
        GLES20.glUniform4f(fadeA, 1.5f / 255f, 1.5f / 255f, 1.5f / 255f, 0f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3)
        GLES20.glBlendEquation(GLES20.GL_FUNC_ADD)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
        var count = fill(base * 0.5f * 1.6f, dim * 0.8f)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)   // the sparks' own buffer (the quad stays the quad)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, max(1, count) * 28, data, GLES20.GL_STREAM_DRAW)
        if (count > 0) drawPoints(count)
        // 2. the screen: trails with a soft glow, then the sparks sharp on top
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, Gl.target)
        GLES20.glViewport(0, 0, w, h)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glUseProgram(compProg)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, trail[0])
        GLES20.glUniform1i(cu["uTex"]!!, 0)
        GLES20.glUniform2f(cu["uTexel"]!!, 1f / tw, 1f / th)
        GLES20.glUniform1f(cu["uBright"]!!, 1f)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quad)
        GLES20.glEnableVertexAttribArray(0)
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
        count = fill(base, dim)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, max(1, count) * 28, data, GLES20.GL_STREAM_DRAW)
        if (count > 0) drawPoints(count)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
    }

    private fun freeTrail() {
        if (tw != 0) { GLES20.glDeleteFramebuffers(1, trailFbo, 0); GLES20.glDeleteTextures(1, trail, 0) }
        tw = 0; th = 0
    }

    override fun release() {
        freeTrail()
        for (p in intArrayOf(pointProg, fadeProg, compProg)) if (p != 0) GLES20.glDeleteProgram(p)
        pointProg = 0; fadeProg = 0; compProg = 0
        if (vbo != 0) GLES20.glDeleteBuffers(2, intArrayOf(vbo, quad), 0)
        vbo = 0; quad = 0
    }

    companion object {
        const val KIND = 5
        private const val G = 0.2f
        private const val PEONY = 0; private const val RING = 1; private const val WILLOW = 2; private const val CRACKLE = 3; private const val PALM = 4; private const val HEART = 5
        private const val NORMAL = 0; private const val TRAIL = 1; private const val GLITTER = 2; private const val FLASH = 3; private const val CRACK = 4; private const val WILLOW_K = 5

        fun hsv(hh: Float, s: Float, v: Float, out: FloatArray) {
            val c = android.graphics.Color.HSVToColor(floatArrayOf((hh % 1f) * 360f, s, v))
            out[0] = ((c shr 16) and 255) / 255f; out[1] = ((c shr 8) and 255) / 255f; out[2] = (c and 255) / 255f
        }

        private const val POINT_VS = """
attribute vec2 aPos; attribute vec4 aCol; attribute float aSize;
uniform float uAspect;
varying vec4 vCol;
void main(){ gl_Position = vec4(aPos.x / uAspect * 2.0 - 1.0, aPos.y * 2.0 - 1.0, 0.0, 1.0); gl_PointSize = max(aSize, 1.0); vCol = aCol; }
"""
        private const val POINT_FS = """
precision mediump float;
varying vec4 vCol;
void main(){
  vec2 d = gl_PointCoord - 0.5;
  float r2 = dot(d, d) * 4.0;
  float k = exp(-r2 * 4.0) + exp(-r2 * 18.0) * 0.8;
  gl_FragColor = vec4(vCol.rgb * vCol.a * k, 1.0);
}
"""
        private const val QUAD_VS = "attribute vec2 aPos;\nvarying vec2 vUv;\nvoid main(){ vUv = aPos * 0.5 + 0.5; gl_Position = vec4(aPos, 0.0, 1.0); }\n"
        private const val FADE_FS = "precision mediump float;\nuniform vec4 uA;\nvoid main(){ gl_FragColor = uA; }\n"
        private const val COMP_FS = """
precision mediump float;
varying vec2 vUv;
uniform sampler2D uTex; uniform vec2 uTexel; uniform float uBright;
void main(){
  vec3 c = texture2D(uTex, vUv).rgb;
  vec3 g = vec3(0.0);
  for (int i = 0; i < 8; i++) {
    float a = float(i) * 0.785;
    vec2 o = vec2(cos(a), sin(a)) * uTexel;
    g += texture2D(uTex, vUv + o * 3.0).rgb + texture2D(uTex, vUv + o * 7.0).rgb * 0.6;
  }
  vec3 col = c * 1.1 + g / 12.8 * 0.55;
  col = 1.0 - exp(-col * 1.25 * uBright);
  gl_FragColor = vec4(max(col - 0.003, 0.0), 1.0);
}
"""
    }
}
