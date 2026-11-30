package app.pulsify.engine

import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/** A full-screen world drawn by SkyScene instead of the sky shader (liquids, neon light, fireworks). */
interface FullScene {
    val kind: Int
    fun create()
    fun size(width: Int, height: Int)
    fun touchDown(nx: Float, ny: Float)
    fun touchMove(nx: Float, ny: Float)
    fun touchUp()
    fun update(dt: Float, input: SceneInput)
    fun draw(input: SceneInput)
    fun release()
    /** True while it needs the full frame rate (it was touched lately). */
    val busy: Boolean
}

/**
 * Full-screen worlds that live in a GPU texture between frames:
 *  - LIQUID: a wave simulation of a thick, viscous liquid. Its looks (Obsidian, Deep Water,
 *    Watercolors, Honey, Liquid Fire) each have their own physics and light. The simulated pool is
 *    a little bigger than the screen, so rings run off the edges and are gone (nothing bounces back),
 *    and the border soaks them up. A touch makes a few rings (the drop, its release and a small
 *    rebound drop) and nothing more; at rest the surface only swells very slowly and faintly.
 *    Watercolors also carries ink in a second texture: each touch drops a pigment that the waves push.
 *  - NEON (Neon Light Play, retired from the gallery): a field of light painted by the finger.
 */
class FieldScene(override val kind: Int) : FullScene {
    private var simProg = 0; private var drawProg = 0; private var vbo = 0
    private val tex = IntArray(2); private val fbo = IntArray(2)
    // Liquid: slope and height at grid resolution in a filterable texture, so the screen reads smooth
    // normals with hardware bilinear filtering (no blocky facets). Half float where the GPU can, else 8 bit.
    private val nTex = IntArray(1); private val nFbo = IntArray(1)
    private var nProg = 0; private var nHalf = false
    private val nu = HashMap<String, Int>()
    // Watercolors: ink, advected by the water.
    private val dTex = IntArray(2); private val dFbo = IntArray(2)
    private var dProg = 0; private var dCur = 0; private var dw = 0; private var dh = 0
    private val dyu = HashMap<String, Int>()
    private val dyeQueue = ArrayDeque<FloatArray>()
    private var cur = 0
    private var sw = 0; private var sh = 0
    private var w = 1; private var h = 1
    private var time = 0f
    private val su = HashMap<String, Int>(); private val du = HashMap<String, Int>()
    // Pending splashes / strokes: x0, y0, x1, y1 (uv 0..1, y up), radius, strength, hue, unused.
    private val queue = ArrayDeque<FloatArray>()
    /** Splashes that land a little later (the rebound drop after a tap): time, x, y, radius, strength. */
    private val later = ArrayList<FloatArray>()
    private val buf: FloatBuffer = ByteBuffer.allocateDirect(MAXQ * 8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private var down = false; private var lx = 0f; private var ly = 0f; private var downT = 0f; private var sx = 0f; private var sy = 0f
    private var hue = Random.nextFloat()
    private var rain = 0.5f
    private var lastPar = Float.NaN
    private var sinceTouch = 99f
    private var musicDrop = 1f

    /** Which liquid (0 Obsidian, 1 Deep Water, 2 Watercolors, 3 Honey, 4 Liquid Fire). */
    @Volatile var look = 0
    private val phys: Liquid get() = LIQUIDS_FX[look.coerceIn(0, LIQUIDS_FX.size - 1)]

    override val busy: Boolean get() = sinceTouch < 4f || later.isNotEmpty()
    private var stepAcc = 0f

    override fun create() {
        val sim = if (kind == LIQUID) LIQUID_SIM else NEON_SIM
        val drw = if (kind == LIQUID) LIQUID_DRAW else NEON_DRAW
        simProg = Gl.program(VERT, sim)
        drawProg = Gl.program(VERT, drw)
        for (n in listOf("uState", "uTexel", "uQ", "uN", "uAspect", "uDamp", "uDecay", "uTime", "uPhys", "uM")) su[n] = GLES20.glGetUniformLocation(simProg, n)
        for (n in listOf("uState", "uTexel", "uAspect", "uA1", "uA2", "uA3", "uTime", "uBass", "uTreble", "uBright", "uRes", "uEnc", "uLook", "uM", "uDye", "uDyeOn", "uCharge")) du[n] = GLES20.glGetUniformLocation(drawProg, n)
        if (kind == LIQUID) {
            nProg = Gl.program(VERT, LIQUID_NORMAL)
            for (n in listOf("uState", "uTexel", "uEnc")) nu[n] = GLES20.glGetUniformLocation(nProg, n)
        }
        val ids = IntArray(1); GLES20.glGenBuffers(1, ids, 0); vbo = ids[0]
        val tri = floatArrayOf(-1f, -1f, 3f, -1f, -1f, 3f)
        val fb = ByteBuffer.allocateDirect(tri.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(tri); fb.position(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, tri.size * 4, fb, GLES20.GL_STATIC_DRAW)
    }

    override fun size(width: Int, height: Int) {
        w = max(1, width); h = max(1, height)
        // liquid: a fine grid over the screen plus a margin on every side, so rings leave the screen
        val nw = if (kind == LIQUID) 512 else 220
        val nh = (nw * h.toFloat() / w).toInt().coerceIn(nw, nw * 3)
        if (nw == sw && nh == sh) return
        freeTargets()
        sw = nw; sh = nh
        GLES20.glGenTextures(2, tex, 0); GLES20.glGenFramebuffers(2, fbo, 0)
        for (i in 0..1) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[i])
            val filter = if (kind == LIQUID) GLES20.GL_NEAREST else GLES20.GL_LINEAR
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, filter)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, filter)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, sw, sh, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo[i])
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, tex[i], 0)
            // Liquid starts flat: the exact 8.8 code of 0 (127 + 0.5/255), so nothing creeps; neon starts dark.
            if (kind == LIQUID) GLES20.glClearColor(127f / 255f, 0.5f, 127f / 255f, 0.5f) else GLES20.glClearColor(0f, 0f, 0f, 0f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        }
        if (kind == LIQUID) makeNormalTarget()
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, Gl.target)
    }

    private fun makeNormalTarget() {
        val ext = GLES20.glGetString(GLES20.GL_EXTENSIONS) ?: ""
        val canHalf = "OES_texture_half_float" in ext && ("EXT_color_buffer_half_float" in ext || "OES_texture_half_float_linear" in ext)
        GLES20.glGenTextures(1, nTex, 0); GLES20.glGenFramebuffers(1, nFbo, 0)
        fun alloc(half: Boolean): Boolean {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, nTex[0])
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, sw, sh, 0, GLES20.GL_RGBA, if (half) HALF_FLOAT_OES else GLES20.GL_UNSIGNED_BYTE, null)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, nFbo[0])
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, nTex[0], 0)
            return GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE && GLES20.glGetError() == GLES20.GL_NO_ERROR
        }
        while (GLES20.glGetError() != GLES20.GL_NO_ERROR) { }
        nHalf = canHalf && alloc(true)
        if (!nHalf) alloc(false)
    }

    /** Watercolors: the ink textures, made the first time that liquid shows. */
    private fun ensureDye(): Boolean {
        if (dw != 0) return true
        if (dProg == 0) {
            dProg = try { Gl.program(VERT, DYE_SIM) } catch (t: Throwable) { app.pulsify.core.CrashLog.note("dye: ${t.message}"); -1 }
            if (dProg > 0) for (n in listOf("uDye", "uFlow", "uTexel", "uEnc", "uTime", "uQ", "uN", "uAspect", "uM", "uMode")) dyu[n] = GLES20.glGetUniformLocation(dProg, n)
        }
        if (dProg <= 0) return false
        dw = sw / 2; dh = sh / 2
        GLES20.glGenTextures(2, dTex, 0); GLES20.glGenFramebuffers(2, dFbo, 0)
        for (i in 0..1) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, dTex[i])
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, dw, dh, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, dFbo[i])
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, dTex[i], 0)
            GLES20.glClearColor(0f, 0f, 0f, 0f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        }
        dyeFor = look
        val cache = inkCache
        if (look == 2 && cache != null && inkW == dw && inkH == dh) {
            // the ink you left is still there after the screen was off or the scene reloaded
            cache.position(0)
            for (i in 0..1) { GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, dTex[i]); GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, dw, dh, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, cache); cache.position(0) }
        } else if (look == 2 && cache == null) {
            // the very first time only: two soft washes so the card never opens on an empty pool
            for (k in 0 until 2) { hue = (hue + 0.41f) % 1f; dyeQueue.addLast(floatArrayOf(0.32f + 0.36f * k, 0.38f + 0.22f * k, 0f, 0f, 0.13f, 1f, hue, 0f)) }
        }
        dCur = 0
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, Gl.target)
        return true
    }

    private fun freeDye() {
        if (dw != 0) {
            if (dyeFor == 2) try {
                // keep the watercolour so it carries on where it was, not from the start
                val b = inkCache?.takeIf { it.capacity() == dw * dh * 4 } ?: ByteBuffer.allocateDirect(dw * dh * 4).order(ByteOrder.nativeOrder())
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, dFbo[dCur])
                b.position(0); GLES20.glReadPixels(0, 0, dw, dh, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, b); b.position(0)
                inkCache = b; inkW = dw; inkH = dh
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, Gl.target)
            } catch (_: Throwable) { }
            GLES20.glDeleteFramebuffers(2, dFbo, 0); GLES20.glDeleteTextures(2, dTex, 0)
        }
        dw = 0; dh = 0; dyeFor = -1
    }
    private var dyeFor = -1

    // ---- input (normalised screen 0..1, y down) ----

    private fun add(x0: Float, y0: Float, x1: Float, y1: Float, r: Float, s: Float) {
        queue.addLast(floatArrayOf(x0, 1f - y0, x1, 1f - y1, r, s, hue, 0f))
        while (queue.size > 64) queue.removeFirst()
    }

    private fun ink(x: Float, y: Float, r: Float, s: Float) {
        if (kind != LIQUID || (look != 2 && look != 4)) return
        dyeQueue.addLast(floatArrayOf(x, 1f - y, 0f, 0f, r, s, hue, 0f))
        while (dyeQueue.size > 32) dyeQueue.removeFirst()
    }

    override fun touchDown(nx: Float, ny: Float) {
        down = true; lx = nx; ly = ny; sx = nx; sy = ny; downT = time; sinceTouch = 0f
        if (kind == LIQUID) {
            val p = phys
            hue = (hue + 0.17f + Random.nextFloat() * 0.2f) % 1f   // a new pigment for every touch
            add(nx, ny, nx, ny, 0.045f, 0.5f * p.push)
            ink(nx, ny, 0.06f, 1f)
        } else add(nx, ny, nx, ny, 0.02f, 1.8f)
    }

    override fun touchMove(nx: Float, ny: Float) {
        sinceTouch = 0f
        val d = hypot(nx - lx, ny - ly)
        if (d < 0.004f) return
        if (kind == LIQUID) {
            // a wake only while the finger actually moves
            val n = min(4, (d / 0.02f).toInt() + 1)
            for (i in 1..n) { val t = i / n.toFloat(); val x = lx + (nx - lx) * t; val y = ly + (ny - ly) * t; add(x, y, x, y, 0.03f, 0.13f * phys.push) }
            hue = (hue + d * 0.15f) % 1f
            ink(nx, ny, 0.035f, 0.45f)
        } else {
            hue = (hue + d * 0.6f) % 1f
            add(lx, ly, nx, ny, 0.0065f + min(0.008f, d * 0.05f), 1.7f)
        }
        lx = nx; ly = ny
    }

    override fun touchUp() {
        down = false
        if (kind != LIQUID) {
            if (time - downT < 0.3f && hypot(lx - sx, ly - sy) < 0.02f) ring(lx, ly)
            return
        }
        // the liquid closes over the spot (a second ring), then a small rebound drop lands (a third)
        val p = phys
        add(lx, ly, lx, ly, 0.06f, -0.55f * p.push)
        if (time - downT < 0.45f) later += floatArrayOf(time + p.rebound, lx, ly, 0.025f, 0.32f * p.push)
    }

    /** A tap from the app (home card): down and up at once. */
    fun tap(nx: Float, ny: Float) { touchDown(nx, ny); touchUp() }

    private fun ring(x: Float, y: Float) {
        // A halo of light: a closed ring drawn as short arcs, each a slightly different hue.
        val r = 0.06f + Random.nextFloat() * 0.05f
        val n = 14
        for (i in 0 until n) {
            val a0 = i * 6.2832f / n; val a1 = (i + 1) * 6.2832f / n
            hue = (hue + 0.035f) % 1f
            add(x + kotlin.math.cos(a0) * r, y + kotlin.math.sin(a0) * r * w / h, x + kotlin.math.cos(a1) * r, y + kotlin.math.sin(a1) * r * w / h, 0.006f, 1.6f)
        }
    }

    private var lastDt = 1f / 60f
    override fun update(dt: Float, input: SceneInput) {
        time += dt; sinceTouch += dt; lastDt = dt
        val a = input.audio
        // Home-screen swipes: one soft wave rolls in from the side (liquid) or a sweep of light (neon).
        val par = input.parallax
        if (lastPar.isNaN()) lastPar = par
        val dv = par - lastPar
        lastPar = par
        if (abs(dv) > 0.002f) {
            val y = 0.15f + Random.nextFloat() * 0.7f
            val dir = if (dv > 0f) -1f else 1f
            if (kind == LIQUID) {
                // just outside the screen edge, so only the ring rolls in
                val x = if (dir > 0f) -0.04f else 1.04f
                add(x, y, x, y, 0.07f, min(0.45f, abs(dv) * 14f) * phys.push)
            } else {
                hue = (hue + 0.03f) % 1f
                val x0 = 0.5f - dv * 18f; val x1 = 0.5f + dv * 18f
                add(x0, y, x1, y, 0.01f, min(1.6f, abs(dv) * 40f))
            }
        }
        if (kind == LIQUID) {
            // delayed rebound drops
            val it = later.iterator()
            while (it.hasNext()) { val e = it.next(); if (time >= e[0]) { add(e[1], e[2], e[1], e[2], e[3], e[4]); it.remove() } }
            // music: a soft drop now and then on the liquid's own slow rhythm (no audio-level reactions)
            if (a.active) {
                musicDrop -= dt
                if (musicDrop <= 0f) {
                    musicDrop = 0.9f + Random.nextFloat() * 0.8f
                    val bx = 0.2f + Random.nextFloat() * 0.6f; val by = 0.25f + Random.nextFloat() * 0.5f
                    hue = (hue + 0.23f) % 1f
                    add(bx, by, bx, by, 0.04f, 0.28f * phys.push); ink(bx, by, 0.04f, 0.6f)
                }
            }
            return
        }
        // Neon: slow drifting sparks.
        rain -= dt
        if (rain <= 0f) {
            rain = if (sinceTouch < 3f) 0.6f else 1.6f + Random.nextFloat() * 1.5f
            val x = 0.1f + Random.nextFloat() * 0.8f; val y = 0.15f + Random.nextFloat() * 0.7f
            hue = (hue + 0.21f) % 1f
            add(x, y, x + (Random.nextFloat() - 0.5f) * 0.25f, y + (Random.nextFloat() - 0.5f) * 0.25f, 0.006f, 0.9f)
        }
    }

    private fun fillQueue(q: ArrayDeque<FloatArray>): Int {
        val nq = min(MAXQ, q.size)
        buf.position(0)
        for (i in 0 until MAXQ) {
            val e = if (i < nq) q.removeFirst() else null
            if (e != null) buf.put(e) else for (k in 0 until 8) buf.put(0f)
        }
        buf.position(0)
        return nq
    }

    override fun draw(input: SceneInput) {
        if (sw == 0) size(w, h)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glEnableVertexAttribArray(0)
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, 0)
        val p = phys
        // the same number of simulation steps per second at 60, 40 or 30 fps, so waves keep their speed
        stepAcc += lastDt * 60f * (if (kind == LIQUID) p.steps else 1)
        val steps = stepAcc.toInt().coerceIn(1, 8); stepAcc = (stepAcc - steps).coerceIn(-2f, 2f)
        GLES20.glViewport(0, 0, sw, sh)
        GLES20.glUseProgram(simProg)
        for (s in 0 until steps) {
            val nq = fillQueue(queue)
            GLES20.glUniform4fv(su["uQ"]!!, MAXQ * 2, buf)
            GLES20.glUniform1f(su["uN"]!!, nq.toFloat())
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo[1 - cur])
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[cur])
            GLES20.glUniform1i(su["uState"]!!, 0)
            GLES20.glUniform2f(su["uTexel"]!!, 1f / sw, 1f / sh)
            GLES20.glUniform1f(su["uAspect"]!!, w.toFloat() / h)
            if (kind == LIQUID) {
                GLES20.glUniform3f(su["uPhys"]!!, p.stiff, p.damp, p.visc)
                GLES20.glUniform1f(su["uM"]!!, MARGIN)
            } else {
                GLES20.glUniform1f(su["uDamp"]!!, 0.992f)
                GLES20.glUniform1f(su["uDecay"]!!, if (input.audio.active) 0.965f else 0.978f)
                GLES20.glUniform1f(su["uTime"]!!, time)
            }
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3)
            cur = 1 - cur
        }
        // Liquid: slopes at grid resolution into the filterable texture.
        if (kind == LIQUID && nProg != 0) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, nFbo[0])
            GLES20.glUseProgram(nProg)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[cur])
            GLES20.glUniform1i(nu["uState"]!!, 0)
            GLES20.glUniform2f(nu["uTexel"]!!, 1f / sw, 1f / sh)
            GLES20.glUniform1f(nu["uEnc"]!!, if (nHalf) 0f else 1f)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3)
        }
        // Watercolors: move the ink with the water and drop in new pigment.
        // (Liquid Fire keeps its heat in the same kind of texture: touches melt the crust, it cools back)
        val wantDye = kind == LIQUID && (look == 2 || look == 4)
        if (dw != 0 && dyeFor != look) freeDye()
        val dyeOn = wantDye && nProg != 0 && ensureDye()
        if (dyeOn) {
            GLES20.glViewport(0, 0, dw, dh)
            GLES20.glUseProgram(dProg)
            val nq = fillQueue(dyeQueue)
            GLES20.glUniform4fv(dyu["uQ"]!!, MAXQ * 2, buf)
            GLES20.glUniform1f(dyu["uN"]!!, nq.toFloat())
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, dFbo[1 - dCur])
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, dTex[dCur])
            GLES20.glUniform1i(dyu["uDye"]!!, 0)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, nTex[0])
            GLES20.glUniform1i(dyu["uFlow"]!!, 1)
            GLES20.glUniform2f(dyu["uTexel"]!!, 1f / dw, 1f / dh)
            GLES20.glUniform1f(dyu["uEnc"]!!, if (nHalf) 0f else 1f)
            GLES20.glUniform1f(dyu["uTime"]!!, time % 3600f)
            GLES20.glUniform1f(dyu["uAspect"]!!, w.toFloat() / h)
            GLES20.glUniform1f(dyu["uM"]!!, MARGIN)
            dyu["uMode"]?.let { if (it >= 0) GLES20.glUniform1f(it, if (look == 4) 1f else 0f) }
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3)
            dCur = 1 - dCur
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        }
        // Show it.
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, Gl.target)
        GLES20.glViewport(0, 0, w, h)
        GLES20.glUseProgram(drawProg)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, if (kind == LIQUID && nProg != 0) nTex[0] else tex[cur])
        GLES20.glUniform1i(du["uState"]!!, 0)
        if (dyeOn) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, dTex[dCur])
            du["uDye"]?.let { if (it >= 0) GLES20.glUniform1i(it, 1) }
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        }
        du["uDyeOn"]?.let { if (it >= 0) GLES20.glUniform1f(it, if (dyeOn) 1f else 0f) }
        GLES20.glUniform2f(du["uTexel"]!!, 1f / sw, 1f / sh)
        du["uEnc"]?.let { if (it >= 0) GLES20.glUniform1f(it, if (nHalf) 0f else 1f) }
        du["uLook"]?.let { if (it >= 0) GLES20.glUniform1f(it, look.toFloat()) }
        du["uM"]?.let { if (it >= 0) GLES20.glUniform1f(it, MARGIN) }
        du["uCharge"]?.let { if (it >= 0) GLES20.glUniform2f(it, input.battery, if (input.charging) 1f else 0f) }
        GLES20.glUniform2f(du["uRes"]!!, w.toFloat(), h.toFloat())
        GLES20.glUniform1f(du["uAspect"]!!, w.toFloat() / h)
        val pal = if (kind == LIQUID && look == 0 && input.accent != 0) intArrayOf(input.accent, SkyScene.shiftHue(input.accent, 40f), SkyScene.shiftHue(input.accent, -60f))
            else if (kind == LIQUID) p.palette
            else intArrayOf(0xFFFF2BD6.toInt(), 0xFF00E5FF.toInt(), 0xFF7CFF4F.toInt())
        for ((i, n) in listOf("uA1", "uA2", "uA3").withIndex()) {
            val c = pal[i]
            GLES20.glUniform3f(du[n]!!, ((c shr 16) and 255) / 255f, ((c shr 8) and 255) / 255f, (c and 255) / 255f)
        }
        GLES20.glUniform1f(du["uTime"]!!, time % 3600f)
        du["uBass"]?.let { if (it >= 0) GLES20.glUniform1f(it, if (input.audio.active) input.audio.bass else 0f) }
        du["uTreble"]?.let { if (it >= 0) GLES20.glUniform1f(it, if (input.audio.active) input.audio.treble else 0f) }
        val dim = when { input.lowBattery -> 0.6f; input.mood == app.pulsify.core.Mood.NIGHT -> 0.75f; else -> 1f }
        GLES20.glUniform1f(du["uBright"]!!, input.brightness * dim)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3)
    }

    private fun freeTargets() {
        if (sw != 0) {
            GLES20.glDeleteFramebuffers(2, fbo, 0); GLES20.glDeleteTextures(2, tex, 0)
            if (nTex[0] != 0) { GLES20.glDeleteFramebuffers(1, nFbo, 0); GLES20.glDeleteTextures(1, nTex, 0); nTex[0] = 0; nFbo[0] = 0 }
        }
        freeDye()
        sw = 0; sh = 0
    }

    override fun release() {
        freeTargets()
        if (simProg != 0) GLES20.glDeleteProgram(simProg)
        if (drawProg != 0) GLES20.glDeleteProgram(drawProg)
        if (nProg != 0) GLES20.glDeleteProgram(nProg); nProg = 0
        if (dProg > 0) GLES20.glDeleteProgram(dProg); dProg = 0
        if (vbo != 0) GLES20.glDeleteBuffers(1, intArrayOf(vbo), 0)
        simProg = 0; drawProg = 0; vbo = 0
    }

    /**
     * One liquid's physics and colours. stiff: how fast waves run (max 2); damp: how fast they die;
     * visc: how much neighbouring liquid drags along (thick liquids smooth the rings out);
     * push: how strongly a touch moves it; rebound: delay of the little drop after a tap.
     */
    class Liquid(val stiff: Float, val damp: Float, val visc: Float, val steps: Int, val push: Float, val rebound: Float, val palette: IntArray)

    companion object {
        const val LIQUID = 3
        const val NEON = 4
        private const val MAXQ = 8
        private const val HALF_FLOAT_OES = 0x8D61
        /** Watercolors' ink, kept across scene reloads (screen off, page change) for this process. */
        private var inkCache: ByteBuffer? = null
        private var inkW = 0
        private var inkH = 0
        /** The simulated pool reaches this far past each screen edge (fraction of the pool). */
        const val MARGIN = 0.07f
        /** 8-bit fallback: slope per grid texel is stored as slope * SLOPE_K + 0.5. */
        private const val SLOPE_K = 12.0f
        private const val VERT = "attribute vec2 aPos;\nvarying vec2 vUv;\nvoid main(){ vUv = aPos * 0.5 + 0.5; gl_Position = vec4(aPos, 0.0, 1.0); }\n"

        private fun c(v: Long) = v.toInt()
        val LIQUIDS_FX = listOf(
            Liquid(1.8f, 0.9965f, 0.10f, 3, 1f, 0.14f, intArrayOf(c(0xFFCDB4FF), c(0xFFFFB36B), c(0xFF9D4EDD))),   // Obsidian
            Liquid(1.95f, 0.998f, 0.04f, 3, 0.9f, 0.12f, intArrayOf(c(0xFF7FD8FF), c(0xFF2D6BFF), c(0xFFE8F8FF))),  // Deep Water
            Liquid(1.7f, 0.997f, 0.08f, 3, 0.9f, 0.13f, intArrayOf(c(0xFFFF6FB5), c(0xFF5FD4FF), c(0xFFFFE08A))),   // Watercolors
            Liquid(0.85f, 0.992f, 0.34f, 2, 1.3f, 0.26f, intArrayOf(c(0xFFFFB13B), c(0xFFFFE08A), c(0xFF8A3A00))),  // Honey
            Liquid(1.0f, 0.99f, 0.32f, 2, 0.6f, 0.22f, intArrayOf(c(0xFFFF5A1F), c(0xFFFFC24D), c(0xFF7A0A00))),    // Liquid Fire (lava: heavy, slow)
        )

        // Height and velocity packed as 8.8 fixed point in RG / BA (works on every GPU).
        private val PACK = """
float dec(vec2 v){ return (v.x * 255.0 + v.y) / 255.0 * 2.0 - 1.0; }
vec2 enc(float f){ float x = clamp(f * 0.5 + 0.5, 0.0, 0.99998) * 255.0; return vec2(floor(x) / 255.0, fract(x)); }
"""

        val LIQUID_SIM = """
precision highp float;
varying vec2 vUv;
uniform sampler2D uState; uniform vec2 uTexel; uniform vec4 uQ[16]; uniform float uN; uniform float uAspect;
uniform vec3 uPhys; uniform float uM;
$PACK
void main(){
  vec4 c = texture2D(uState, vUv);
  float hgt = dec(c.rg), vel = dec(c.ba);
  vec4 e = texture2D(uState, vUv + vec2(uTexel.x, 0.0)), w = texture2D(uState, vUv - vec2(uTexel.x, 0.0));
  vec4 n = texture2D(uState, vUv + vec2(0.0, uTexel.y)), s = texture2D(uState, vUv - vec2(0.0, uTexel.y));
  // 9-point neighbourhood: round rings (the 4-point one grows faint diamonds)
  vec4 ne = texture2D(uState, vUv + uTexel), nw = texture2D(uState, vUv + vec2(-uTexel.x, uTexel.y));
  vec4 se = texture2D(uState, vUv + vec2(uTexel.x, -uTexel.y)), sw = texture2D(uState, vUv - uTexel);
  float avg = (4.0 * (dec(e.rg) + dec(w.rg) + dec(n.rg) + dec(s.rg)) + dec(ne.rg) + dec(nw.rg) + dec(se.rg) + dec(sw.rg)) / 20.0;
  float avgV = (4.0 * (dec(e.ba) + dec(w.ba) + dec(n.ba) + dec(s.ba)) + dec(ne.ba) + dec(nw.ba) + dec(se.ba) + dec(sw.ba)) / 20.0;
  vel += (avg - hgt) * uPhys.x;
  vel = mix(vel, avgV, uPhys.z);          // viscosity: the liquid around drags along, rings stay smooth
  vel *= uPhys.y;
  hgt += vel;
  hgt *= 0.9992;
  // the pool's border soaks up what reaches it (the border is off screen): nothing bounces back
  vec2 bd = min(vUv, 1.0 - vUv) / uTexel;
  float sp = smoothstep(0.0, 22.0, min(bd.x, bd.y));
  float absorb = mix(0.82, 1.0, sp * sp);
  vel *= absorb; hgt *= absorb;
  // splashes, given in screen uv; the screen sits inside the pool with a margin uM on each side
  vec2 su = (vUv - uM) / (1.0 - 2.0 * uM);
  for (int i = 0; i < 8; i++) {
    if (float(i) < uN) {
      vec4 a = uQ[i * 2]; vec4 b = uQ[i * 2 + 1];
      vec2 q = su - a.xy; q.x *= uAspect;
      // a real drop is never a perfect circle
      float an = atan(q.y, q.x), sd = b.z * 37.0;
      float rr = b.x * (1.0 + 0.07 * sin(3.0 * an + sd) + 0.045 * sin(5.0 * an + sd * 1.7) + 0.025 * sin(9.0 * an - sd));
      float k = max(0.0, 1.0 - length(q) / rr);
      k = 0.5 - cos(k * 3.14159) * 0.5;
      hgt += k * b.y * 0.5;
    }
  }
  gl_FragColor = vec4(enc(clamp(hgt, -0.99, 0.99)), enc(clamp(vel, -0.99, 0.99)));
}
"""

        // Smoothed slope (Sobel over a 3x3, then softened) and height of the water, one texel per grid cell.
        val LIQUID_NORMAL = """
precision highp float;
varying vec2 vUv;
uniform sampler2D uState; uniform vec2 uTexel; uniform float uEnc;
$PACK
float h(vec2 o){ return dec(texture2D(uState, vUv + o * uTexel).rg); }
void main(){
  float a = h(vec2(-1.0, 1.0)), b = h(vec2(0.0, 1.0)), c = h(vec2(1.0, 1.0));
  float d = h(vec2(-1.0, 0.0)), e = h(vec2(0.0)), f = h(vec2(1.0, 0.0));
  float g = h(vec2(-1.0, -1.0)), i = h(vec2(0.0, -1.0)), j = h(vec2(1.0, -1.0));
  float gx = ((c + 2.0 * f + j) - (a + 2.0 * d + g)) / 8.0;
  float gy = ((a + 2.0 * b + c) - (g + 2.0 * i + j)) / 8.0;
  float hs = (a + c + g + j + 2.0 * (b + d + f + i) + 4.0 * e) / 16.0;
  vec4 o = vec4(gx, gy, hs, 1.0);
  if (uEnc > 0.5) o = vec4(clamp(vec2(gx, gy) * ${SLOPE_K} + 0.5, 0.0, 1.0), clamp(hs * 0.5 + 0.5, 0.0, 1.0), 1.0);
  gl_FragColor = o;
}
"""

        // Watercolors: ink carried by the water (it slides off the crests), a slow swirl, a little bleeding.
        val DYE_SIM = """
precision highp float;
varying vec2 vUv;
uniform sampler2D uDye; uniform sampler2D uFlow; uniform vec2 uTexel; uniform float uEnc; uniform float uTime;
uniform vec4 uQ[16]; uniform float uN; uniform float uAspect; uniform float uM; uniform float uMode;
vec2 sl(vec2 uv){ vec4 t = texture2D(uFlow, uv); if (uEnc < 0.5) return t.xy; vec2 v = (t.xy - 0.5) / ${SLOPE_K}; return sign(v) * max(abs(v) - 0.6 / (255.0 * ${SLOPE_K}), 0.0); }
float hs(vec2 p){ p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }
float vn(vec2 p){ vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f);
  return mix(mix(hs(i), hs(i + vec2(1.0, 0.0)), f.x), mix(hs(i + vec2(0.0, 1.0)), hs(i + vec2(1.0, 1.0)), f.x), f.y); }
vec3 pigment(float h){
  float k = floor(fract(h) * 6.0);
  if (k < 1.0) return vec3(1.0, 0.30, 0.62);   // rose
  if (k < 2.0) return vec3(0.25, 0.55, 1.0);   // ultramarine
  if (k < 3.0) return vec3(0.15, 0.95, 0.80);  // viridian
  if (k < 4.0) return vec3(1.0, 0.78, 0.25);   // gamboge
  if (k < 5.0) return vec3(1.0, 0.42, 0.30);   // coral
  return vec3(0.62, 0.38, 1.0);                // violet
}
void main(){
  vec2 f = sl(vUv);
  // a slow curl of the water: ink feathers out into tendrils
  vec2 g = vUv * vec2(uAspect, 1.0) * 6.0;
  float e = 0.15;
  float n0 = vn(g + vec2(uTime * 0.05, 0.0)), nx = vn(g + vec2(e + uTime * 0.05, 0.0)), ny = vn(g + vec2(uTime * 0.05, e));
  vec2 curl = vec2(ny - n0, -(nx - n0)) / e;
  vec2 sw = curl * 0.35 + vec2(sin(vUv.y * 9.0 + uTime * 0.21), cos(vUv.x * 7.0 - uTime * 0.17)) * 0.08;
  if (uMode > 0.5) sw = curl * 0.22 + vec2(0.0, 0.06);       // lava: slow churn, heat rising
  vec2 src = vUv - (f * (uMode > 0.5 ? 150.0 : 300.0) + sw) * uTexel;
  vec3 c = texture2D(uDye, src).rgb;
  vec3 b = (texture2D(uDye, src + vec2(uTexel.x, 0.0)).rgb + texture2D(uDye, src - vec2(uTexel.x, 0.0)).rgb
          + texture2D(uDye, src + vec2(0.0, uTexel.y)).rgb + texture2D(uDye, src - vec2(0.0, uTexel.y)).rgb) * 0.25;
  // watercolour: the wash keeps bleeding outward and lasts about a minute; lava heat spreads and cools in seconds
  c = uMode > 0.5 ? mix(c, b, 0.07) * 0.9935 : mix(c, b, 0.1) * 0.99955;
  vec2 su = (vUv - uM) / (1.0 - 2.0 * uM);
  for (int i = 0; i < 8; i++) {
    if (float(i) < uN) {
      vec4 a = uQ[i * 2]; vec4 bq = uQ[i * 2 + 1];
      vec2 q = su - a.xy; q.x *= uAspect;
      // a soft, feathered drop: no hard rim, uneven density like real pigment in water
      float k = exp(-dot(q, q) / (bq.x * bq.x) * 1.6) * bq.y * (0.7 + 0.6 * vn(su * 28.0 + bq.z * 31.0));
      if (uMode > 0.5) c = min(c + vec3(k * 0.95), vec3(1.0));
      else c = mix(c, pigment(bq.z), clamp(k * 0.42, 0.0, 1.0));
    }
  }
  gl_FragColor = vec4(c, 1.0);
}
"""

        // The five liquids' light. At rest each one only swells very slowly and faintly, so the screen
        // is never dead black yet nothing stands out; touches bring the light up.
        val LIQUID_DRAW = """
precision highp float;
varying vec2 vUv;
uniform sampler2D uState; uniform sampler2D uDye; uniform float uDyeOn; uniform vec2 uTexel; uniform vec2 uRes; uniform float uAspect; uniform float uEnc;
uniform vec3 uA1, uA2, uA3; uniform float uTime, uBass, uTreble, uBright, uLook, uM; uniform vec2 uCharge;
float hash(vec2 p){ return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
vec3 slope(vec2 uv){
  vec4 t = texture2D(uState, uv);
  // 8-bit: a dead zone of one step, so rounding noise never reads as a stirred surface
  if (uEnc > 0.5) { vec2 v = (t.xy - 0.5) / ${SLOPE_K}; return vec3(sign(v) * max(abs(v) - 0.6 / (255.0 * ${SLOPE_K}), 0.0), t.z * 2.0 - 1.0); }
  return t.xyz;
}
float hs(vec2 p){ p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }
float vn(vec2 p){ vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f);
  return mix(mix(hs(i), hs(i + vec2(1.0, 0.0)), f.x), mix(hs(i + vec2(0.0, 1.0)), hs(i + vec2(1.0, 1.0)), f.x), f.y); }
// glowing-metal colours: black, deep red, orange, yellow, near white
vec3 fireRamp(float x){
  x = clamp(x, 0.0, 1.0);
  vec3 c = mix(vec3(0.0), vec3(0.28, 0.012, 0.0), smoothstep(0.0, 0.18, x));
  c = mix(c, vec3(0.78, 0.11, 0.01), smoothstep(0.15, 0.38, x));
  c = mix(c, vec3(1.0, 0.42, 0.04), smoothstep(0.35, 0.62, x));
  c = mix(c, vec3(1.0, 0.74, 0.22), smoothstep(0.6, 0.82, x));
  return mix(c, vec3(1.0, 0.95, 0.78), smoothstep(0.82, 1.0, x));
}
vec2 h22(vec2 p){ p = vec2(dot(p, vec2(127.1, 311.7)), dot(p, vec2(269.5, 183.3))); return fract(sin(p) * 43758.5453); }
// distance to the nearest seam between crust plates (cells that wander slowly)
float cracks(vec2 x, float t){
  vec2 n = floor(x), f = fract(x);
  float F1 = 8.0, F2 = 8.0;
  for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) {
    vec2 g = vec2(float(i), float(j));
    vec2 o = h22(n + g);
    o = 0.5 + 0.38 * sin(t * 0.25 + 6.2831 * o);
    vec2 r = g + o - f;
    float d = dot(r, r);
    if (d < F1) { F2 = F1; F1 = d; } else if (d < F2) { F2 = d; }
  }
  return sqrt(F2) - sqrt(F1);
}
void main(){
  vec2 uv = uM + vUv * (1.0 - 2.0 * uM);
  vec3 s = slope(uv);
  float h0 = s.z;
  // a very slow, faint swell over the whole screen (thick liquid at rest)
  vec2 p = vUv * vec2(uAspect, 1.0);
  float t = uTime * (uLook > 2.5 && uLook < 3.5 ? 0.06 : 0.11);
  vec2 idle = vec2(cos(p.x * 3.1 + t * 1.3 + sin(p.y * 2.3 - t) * 1.2), cos(p.y * 2.7 - t * 1.1 + sin(p.x * 1.9 + t * 0.8) * 1.3))
            + 0.5 * vec2(cos(p.x * 5.3 - p.y * 2.1 + t * 1.7), cos(p.y * 4.6 + p.x * 1.7 - t * 1.5));
  vec2 sl = s.xy + idle * 0.0016;
  vec3 n = normalize(vec3(-sl * 36.0, 1.0));
  float act = smoothstep(0.003, 0.045, length(s.xy * 36.0));     // how stirred this spot is (touch only)
  // the sky reflected in a tilted surface: brighter where a ripple leans toward the light, darker where it
  // leans away, so a ring is lit on one side only and broken up, like real water (no coloured outline)
  vec2 tilt = -sl * 36.0;
  float lit = dot(tilt, normalize(vec2(-0.55, 0.83)));
  float sky = smoothstep(0.0, 0.45, lit) * (0.75 + 0.25 * sin(p.x * 13.0 + p.y * 9.0 + h0 * 30.0));
  float shade = smoothstep(0.0, 0.45, -lit);
  vec3 r = reflect(vec3(0.0, 0.0, -1.0), n);
  vec3 L1 = normalize(vec3(-0.55, 0.62, 0.55)), L2 = normalize(vec3(0.6, -0.4, 0.68)), L3 = normalize(vec3(0.15, 0.85, 0.5));
  float d1 = max(dot(r, L1), 0.0), d2 = max(dot(r, L2), 0.0), d3 = max(dot(r, L3), 0.0);
  // two big soft lights reflected in the surface: at rest they only sway with the slow swell (faint),
  // the rings bend them as they pass
  vec2 rp = p + r.xy * 0.9;
  float band1 = exp(-pow((dot(rp, vec2(0.62, 0.78)) - 0.95) * 3.2, 2.0));
  float band2 = exp(-pow((dot(rp, vec2(0.85, -0.53)) - 0.12) * 3.6, 2.0));
  vec3 col;
  if (uLook < 0.5) {
    // Obsidian: black glass, coloured light glinting off the rings
    col = uA1 * pow(d1, 40.0) * 0.55 + uA2 * pow(d2, 34.0) * 0.4 + mix(uA3, vec3(1.0), 0.6) * pow(d3, 90.0) * 0.35;
    col += mix(uA1, vec3(0.9), 0.35) * sky * 0.3;
    col += uA1 * band1 * 0.05 + uA2 * band2 * 0.032;                    // the faint sheen at rest
  } else if (uLook < 1.5) {
    // Deep Water: night-blue body, faint wobbling light lines on the bottom, cool highlights
    vec3 deep = vec3(0.004, 0.016, 0.04) + vec3(0.0, 0.01, 0.03) * (1.0 - vUv.y);
    float cl = 1.0 - abs(sin(p.x * 6.5 + sin(p.y * 4.7 + t * 2.0) * 1.6 + sl.x * 90.0) * sin(p.y * 5.9 + sin(p.x * 3.9 - t * 1.8) * 1.7 + sl.y * 90.0));
    float caust = pow(cl, 10.0) * (0.015 + 0.06 * act);
    col = deep + uA1 * caust;
    col += uA3 * pow(d1, 60.0) * 0.5 + uA1 * pow(d2, 40.0) * 0.3 + vec3(1.0) * pow(d3, 120.0) * 0.35;
    col = col * (1.0 - 0.5 * shade) + mix(vec3(0.55, 0.75, 0.95), uA1, 0.3) * sky * 0.22 + uA1 * band1 * 0.045 + uA2 * band2 * 0.04;
  } else if (uLook < 2.5) {
    // Watercolors: pigment blooming in black water, brighter at its edges like real washes
    vec2 du = uv + n.xy * 0.006;
    vec3 dye = uDyeOn > 0.5 ? texture2D(uDye, du).rgb : vec3(0.0);
    vec3 wide = vec3(0.0);
    if (uDyeOn > 0.5) wide = (texture2D(uDye, du + vec2(uTexel.x * 5.0, 0.0)).rgb + texture2D(uDye, du - vec2(uTexel.x * 5.0, 0.0)).rgb
                            + texture2D(uDye, du + vec2(0.0, uTexel.y * 5.0)).rgb + texture2D(uDye, du - vec2(0.0, uTexel.y * 5.0)).rgb) * 0.25;
    dye = mix(dye, wide, 0.45);                                     // feathered, never a hard edge
    float tide = smoothstep(0.0, 0.3, max(max(dye.r - wide.r, dye.g - wide.g), dye.b - wide.b));
    float grain = 0.9 + 0.1 * hash(floor(gl_FragCoord.xy * 0.5));
    col = dye * (0.68 + 0.12 * grain) + dye * tide * 0.3;
    col += vec3(1.0) * pow(d1, 60.0) * 0.4 + vec3(0.9, 0.95, 1.0) * pow(d3, 110.0) * 0.3 + vec3(0.6, 0.7, 1.0) * (band1 * 0.035 + band2 * 0.025) + vec3(0.8) * sky * 0.18;
  } else if (uLook < 3.5) {
    // Honey: deep amber body lit from inside where the surface leans to the light, warm sharp glints
    float lean = max(dot(n, normalize(vec3(-0.4, 0.5, 0.75))), 0.0);
    vec3 body = vec3(0.032, 0.013, 0.001) * (0.75 + 0.5 * smoothstep(-0.03, 0.03, h0)) + uA1 * pow(lean, 8.0) * 0.03;
    col = body * (1.0 - 0.6 * shade) + uA1 * sky * 0.34 + uA2 * pow(d1, 44.0) * 0.6 + vec3(1.0, 0.92, 0.75) * pow(d3, 100.0) * 0.4 + uA1 * pow(d2, 30.0) * 0.2;
    col += uA1 * band1 * 0.07 + uA2 * band2 * 0.04;
  } else {
    // Liquid Fire, a lava lake: plates of black crust drift slowly; the seams between them glow and
    // breathe; a touch melts the crust (white-yellow), the heat spreads and cools back through orange
    // and red until the crust closes over it again. The waves only bend the plates.
    // plates about an eighth of the screen high, their outlines warped so no seam is straight
    vec2 wp = p * 8.5 + sl * 22.0 + vec2(0.0, t * 0.12);
    vec2 warp = vec2(vn(p * 3.1 + vec2(t * 0.04, 0.0)), vn(p * 3.1 + vec2(5.2, -t * 0.035))) - 0.5;
    wp += warp * 1.6 + (vec2(vn(p * 9.0), vn(p * 9.0 + 3.3)) - 0.5) * 0.35;
    float e = cracks(wp, t);
    float e2 = cracks(wp * 2.3 + 11.0, t * 1.3);                   // finer cracks inside the plates
    float hot = 0.35 + 0.65 * vn(p * 2.2 + vec2(t * 0.09, -t * 0.07));   // some seams run hot, some nearly closed
    float seam = exp(-e * (16.0 - 8.0 * hot)) * hot + exp(-e2 * 26.0) * 0.25 * hot;
    float pulse = 0.6 + 0.4 * vn(wp * 0.4 + vec2(t * 0.3, -t * 0.2));
    float heat = uDyeOn > 0.5 ? texture2D(uDye, uv + n.xy * 0.01).r : 0.0;
    float T = seam * (0.2 + 0.16 * pulse) + heat * (0.75 + 0.5 * seam) + heat * heat * 0.45;
    col = fireRamp(clamp(T, 0.0, 1.0));
    // the crust itself: dark stone catching a little light where the surface tilts
    float crust = (1.0 - smoothstep(0.05, 0.5, heat)) * (1.0 - seam);
    col += vec3(0.06, 0.042, 0.035) * crust * (pow(d1, 8.0) * 0.8 + band1 * 0.35);
  }
  // charging: the liquid's own light rises from the bottom with the battery
  if (uCharge.y > 0.5) {
    float top = 0.03 + uCharge.x * 0.12;
    col += mix(uA1, uA2, 0.5) * exp(-vUv.y / top) * 0.12 * (0.8 + 0.2 * sin(vUv.x * 9.0 - uTime * 1.5));
  }
  col *= uBright;
  // tiny dither so the soft glow never bands on 8-bit screens
  col += (hash(gl_FragCoord.xy + fract(uTime)) - 0.5) / 255.0;
  gl_FragColor = vec4(max(col - 0.002, 0.0), 1.0);
}
"""

        val NEON_SIM = """
precision highp float;
varying vec2 vUv;
uniform sampler2D uState; uniform vec2 uTexel; uniform vec4 uQ[16]; uniform float uN; uniform float uAspect; uniform float uDecay; uniform float uTime;
vec3 hue(float h){ return clamp(abs(mod(h * 6.0 + vec3(0.0, 4.0, 2.0), 6.0) - 3.0) - 1.0, 0.0, 1.0); }
float sdSeg(vec2 p, vec2 a, vec2 b){ vec2 pa = p - a, ba = b - a; float h = clamp(dot(pa, ba) / max(dot(ba, ba), 1e-6), 0.0, 1.0); return length(pa - ba * h); }
void main(){
  // light drifts upward and swirls a little as it fades, like smoke made of neon
  vec2 drift = vec2(sin(vUv.y * 9.0 + uTime * 0.7) * 0.6, 1.0) * uTexel * 0.6;
  vec2 uv = vUv - drift;
  vec3 c = texture2D(uState, uv).rgb * 0.5
         + (texture2D(uState, uv + vec2(uTexel.x, 0.0)).rgb + texture2D(uState, uv - vec2(uTexel.x, 0.0)).rgb
         +  texture2D(uState, uv + vec2(0.0, uTexel.y)).rgb + texture2D(uState, uv - vec2(0.0, uTexel.y)).rgb) * 0.125;
  c *= uDecay;
  vec2 p = vUv * vec2(uAspect, 1.0);
  for (int i = 0; i < 8; i++) {
    if (float(i) < uN) {
      vec4 a = uQ[i * 2]; vec4 b = uQ[i * 2 + 1];
      float d = sdSeg(p, a.xy * vec2(uAspect, 1.0), a.zw * vec2(uAspect, 1.0));
      float k = exp(-d * d / (b.x * b.x)) * b.y;
      vec3 col = mix(hue(b.z), vec3(1.0), 0.25);
      c += col * k * 0.55;
    }
  }
  gl_FragColor = vec4(min(c, vec3(1.0)), 1.0);
}
"""

        val NEON_DRAW = """
precision highp float;
varying vec2 vUv;
uniform sampler2D uState; uniform vec2 uTexel; uniform vec2 uRes; uniform float uAspect;
uniform vec3 uA1, uA2, uA3; uniform float uTime, uBass, uTreble, uBright;
void main(){
  vec3 c = texture2D(uState, vUv).rgb;
  // bloom: wide soft samples of the light field
  vec3 b = vec3(0.0);
  for (int i = 0; i < 8; i++) {
    float a = float(i) * 0.785;
    vec2 o = vec2(cos(a), sin(a)) * uTexel * 3.5;
    b += texture2D(uState, vUv + o).rgb + texture2D(uState, vUv + o * 2.4).rgb * 0.6;
  }
  b /= 12.8;
  vec3 col = c * 1.9 + b * 0.9 + pow(c, vec3(2.0)) * 2.6;
  // a faint reflective floor line so the light has somewhere to live
  float floorY = 0.12;
  float fl = exp(-abs(vUv.y - floorY) * 120.0) * 0.05;
  col += mix(uA1, uA2, vUv.x) * fl * (1.0 + uBass * 2.0);
  vec2 rv = vec2(vUv.x, 2.0 * floorY - vUv.y);
  if (vUv.y < floorY) col += texture2D(uState, rv).rgb * 0.35 * (vUv.y / floorY);
  col *= uBright * (1.0 + uBass * 0.3);
  col = 1.0 - exp(-col * 1.4);
  gl_FragColor = vec4(max(col - 0.003, 0.0), 1.0);
}
"""
    }
}
