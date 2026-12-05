package app.pulsify.engine

import android.content.Context
import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

const val GHOST_ID = 17

/** Body colours (the coat) and eye colours (the style) to pick from. */
val GHOST_BODIES = listOf(
    CoatInfo("Sheet", 0xFFEFF3FF.toInt(), 0xFFB8C8FF.toInt()), CoatInfo("Ectoplasm", 0xFF9BFFB8.toInt(), 0xFF2DFF8A.toInt()),
    CoatInfo("Spectral", 0xFF8FD3FF.toInt(), 0xFF3FA8FF.toInt()), CoatInfo("Wraith", 0xFFC9A8FF.toInt(), 0xFF8A4DFF.toInt()),
    CoatInfo("Ash", 0xFFB4B4BE.toInt(), 0xFF6E6E80.toInt()), CoatInfo("Blood", 0xFFFF9A9A.toInt(), 0xFFFF3344.toInt()),
)
val GHOST_EYES = listOf("Blood" to 0xFFFF2233.toInt(), "Ember" to 0xFFFF7A1A.toInt(), "Toxic" to 0xFF7CFF2E.toInt(), "Ice" to 0xFF4FD8FF.toInt(), "Void" to 0xFFB05CFF.toInt(), "Gold" to 0xFFFFC94A.toInt())

/**
 * Boo: a ghost on a black mirror floor whose one aim in life is to make you jump.
 *  - Now and then he turns his back on you, hums… and spins round with a BOO, right up against the glass.
 *  - Or he slips off to a side, peeks in from the edge, creeping… then rushes you.
 *  - Or he falls asleep, floating low — touch him and he wakes up screaming in your face.
 *  - Swipe: he's blown off the screen that way, then floats back in from the other side (sometimes he doesn't
 *    come back the way you expect — he pops up right in front of you instead).
 *  - Charging: arms up, he summons spirits; lightning strikes the floor around him.
 *  - Music: he bobs, waves and sings along. Tap him: a little boo of his own.
 * Body colour = coat, eye colour = style. He is not a mesh: he's a signed-distance sculpture (assets/shaders/ghost.frag)
 * ray-marched into the Pet3D sprite buffer, so his face is carved into him (sockets, brows, a grin that really opens)
 * and every pose dial below bends the shape itself. The sprite then gets the usual aura, mirror floor and glows.
 */
class GhostScene(private val context: Context) : Creature {
    override var listener: SceneListener? = null
    override var bottomInset = 0f
    override val busy: Boolean get() = true
    override val swipeCooldownMs: Long get() = 0L

    private val pet = Pet3D(context)
    private var prog = 0
    private val quadBuf = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }
    private var w = 1; private var h = 1; private var halfW = .5f; private var halfH = 1f
    private val D = 3.6f; private val camH = .55f
    private var S = 1f; private var shake = 0f; private var shU = 0f; private var shV = 0f

    private enum class St { FLOAT, SLEEP, BACK, LURK, RUSH, SCARE, RETREAT, SUMMON, EXIT, AWAY, ENTER }
    private var st = St.FLOAT; private var stT = 0f
    private var px = 0f; private var py = .3f; private var pz = 0f; private var yaw = 0f
    private var vx = 0f
    private var nextAct = 9f; private var time = 0f
    private var side = 1f; private var exitDir = 1f; private var popScare = false; private var tinyBoo = 0f
    // the pose dials
    private var armL = .2f; private var armR = .2f; private var jaw = 0f; private var lean = 0f; private var tilt = 0f; private var eyeOpen = 1f; private var eyeBig = 1f
    // music
    private var music = false; private var bass = 0f; private var mid = 0f; private var beatPulse = 0f; private var beatArmed = true; private var beats = 0
    private var charging = false
    private var body = GHOST_BODIES[0]; private var eye = GHOST_EYES[0].second

    // summoning: wisps that circle him, lightning that strikes the floor
    private class Bolt(val x: Float, val z: Float, val seed: Int) { var t = 0f }
    private val bolts = ArrayList<Bolt>(); private var nextBolt = 0f
    private var flash = 0f

    override fun onSurfaceCreated() { pet.create(); loaded = false; prog = 0 }
    override fun onSurfaceChanged(width: Int, height: Int) { w = max(1, width); h = max(1, height); val m = min(w, h).toFloat(); halfW = .5f * w / m; halfH = .5f * h / m }
    override fun release() { pet.release(); loaded = false; if (prog != 0) GLES20.glDeleteProgram(prog); prog = 0 }
    private var loaded = false
    private fun ensure() {
        if (loaded) return
        uni.clear()
        prog = Gl.program(SDF_VS, context.assets.open("shaders/ghost.frag").bufferedReader().use { it.readText() }, "aPos")
        loaded = true
    }

    private fun go(s: St) { st = s; stT = 0f }
    private fun xLim(z: Float) = max(.3f, halfW * (D - z) / S - .35f)
    private fun shiftV() = bottomInset * halfH * .9f + .02f

    // ---------------------------------------------------------------- input
    private var bodyU = 0f; private var bodyV = 0f; private var bodyR = 0f
    private fun su(nx: Float) = (nx - .5f) * 2f * halfW
    private fun sv(ny: Float) = (.5f - ny) * 2f * halfH
    private fun onHim(nx: Float, ny: Float) = hypot(su(nx) - bodyU, sv(ny) - bodyV) < bodyR
    override fun touchDown(nx: Float, ny: Float): Boolean {
        // asleep (or creeping at the edge): any touch and he's in your face
        lookU = su(nx); lookV = sv(ny); lookT = 1.5f
        if (st == St.SLEEP || (st == St.LURK && stT > .8f)) { scare(); return true }
        return true
    }
    override fun touchMove(nx: Float, ny: Float): Boolean { lookU = su(nx); lookV = sv(ny); lookT = 1.5f; return true }
    override fun touchUp(): Boolean = true
    private var lookU = 0f; private var lookV = 0f; private var lookT = 0f
    override fun tapAt(nx: Float, ny: Float): Boolean {
        if (onHim(nx, ny) && (st == St.FLOAT || st == St.SUMMON)) { tinyBoo = 1f; listener?.onBondXp(1) }
        return true
    }
    override fun longPressAt(nx: Float, ny: Float): Boolean = true
    override fun greet() { if (st == St.FLOAT) tinyBoo = .7f }
    override fun swiped(dir: Float, fast: Boolean) {
        if (st == St.SCARE || st == St.EXIT || st == St.AWAY) return
        exitDir = if (dir == 0f) 1f else sign(dir); vx = exitDir * (2.5f + (if (fast) 2f else 0f)); go(St.EXIT)
    }
    override fun screenOn(locked: Boolean) { if (st == St.FLOAT && Random.nextFloat() < .3f) { popScare = true; go(St.AWAY) } }
    override fun perform(trick: String): Boolean {
        when (trick) {
            "boo" -> scare(); "back" -> go(St.BACK); "lurk" -> startLurk(); "sleep" -> go(St.SLEEP)
            "summon" -> { summonUntil = time + 10f; go(St.SUMMON) }
            else -> return false
        }
        return true
    }
    private var summonUntil = -9f
    private fun scare() { go(St.SCARE); shake = 1f; flash = 1f; listener?.onBondXp(1) }
    private fun startLurk() { side = if (Random.nextBoolean()) 1f else -1f; go(St.LURK) }

    // ---------------------------------------------------------------- update
    override fun update(dt: Float, input: SceneInput) {
        ensure(); time += dt; stT += dt
        S = 2.64f * halfH
        body = GHOST_BODIES[input.coat.coerceIn(0, GHOST_BODIES.size - 1)]
        eye = GHOST_EYES[input.style.coerceIn(0, GHOST_EYES.size - 1)].second
        charging = input.charging || time < summonUntil
        val a = input.audio
        music = a.source != app.pulsify.core.AudioFrame.Source.NONE
        bass += ((if (music) a.bass else 0f) - bass) * min(1f, dt * 12f); mid += ((if (music) a.mid else 0f) - mid) * min(1f, dt * 10f)
        if (music && beatArmed && a.beat > .6f) { beatArmed = false; beatPulse = 1f; beats++ }
        if (a.beat < .3f) beatArmed = true
        beatPulse = max(0f, beatPulse - dt * 3f)
        shake = max(0f, shake - dt * 1.8f); shU = shake * .06f * sin(time * 57f); shV = shake * .05f * cos(time * 49f)
        flash = max(0f, flash - dt * 2.5f); tinyBoo = max(0f, tinyBoo - dt * 1.6f); lookT = max(0f, lookT - dt)

        val bob = .05f * sin(time * 1.9f)
        var wantArmL = .25f + .12f * sin(time * 1.3f); var wantArmR = .25f + .12f * sin(time * 1.3f + 1.2f)
        // now and then he mutters or giggles to himself
        val chat = if (sin(time * .37f) > .82f) .25f + .25f * abs(sin(time * 11f)) else 0f
        var wantJaw = .03f + chat; var wantEye = 1f; var wantBig = 1f; var wantYaw = 0f; var wantLean = 0f
        var tx = 0f; var ty = .32f + bob; var tz = 0f; var k = 1.5f
        when (st) {
            St.FLOAT -> {
                tx = .35f * sin(time * .21f); tz = -.3f + .25f * sin(time * .13f)
                if (music) {
                    // dancing: bobs on the beat, waves, sings along
                    ty += .08f * beatPulse; wantArmL = .6f + .9f * (if (beats % 2 == 0) beatPulse else 0f); wantArmR = .6f + .9f * (if (beats % 2 == 1) beatPulse else 0f)
                    wantJaw = .1f + mid * .9f; wantLean = .15f * sin(time * 3f)
                }
                if (charging) { go(St.SUMMON); return }
                nextAct -= dt
                if (nextAct <= 0f && !music) {
                    nextAct = 10f + Random.nextFloat() * 9f
                    when (Random.nextInt(3)) { 0 -> go(St.BACK); 1 -> startLurk(); else -> go(St.SLEEP) }
                }
            }
            St.SLEEP -> {
                // floating low, eyes shut, breathing; he wakes on his own after a while — with a scare
                ty = .14f + .03f * sin(time * 1.2f); tx = px; tz = pz; k = .8f
                wantEye = 0f; wantArmL = .05f; wantArmR = .05f; wantJaw = .02f + .02f * sin(time * 1.2f); wantLean = .12f
                if (stT > 20f || music || charging) scare()
            }
            St.BACK -> {
                // turned away, humming to himself… then the spin
                wantYaw = if (stT < 3f) PI.toFloat() else 0f; tx = px * .98f; tz = -.2f
                wantArmL = .3f + .1f * sin(time * 4f); wantArmR = .3f + .1f * sin(time * 4f + 1f)
                if (stT > 3.25f) scare()
            }
            St.LURK -> {
                // off to one side, half his body past the edge, eyes on you, creeping
                val edge = xLim(-.4f) + .25f
                tx = side * (edge - min(.3f, stT * .05f)); tz = -.4f; ty = .3f + .04f * sin(time * 2f)
                wantArmL = if (side > 0) .9f else .15f; wantArmR = if (side < 0) .9f else .15f; wantLean = -.1f
                if (stT > 5f + Random.nextFloat() * .03f) go(St.RUSH)
            }
            St.RUSH -> { tx = 0f; tz = .6f; k = 4.5f; wantArmL = 1.2f; wantArmR = 1.2f; wantJaw = .6f; if (stT > .45f) scare() }
            St.SCARE -> {
                // BOO: right up to the glass, mouth wide, eyes blazing, arms up
                // close, but framed: his face sits just above the middle of the screen
                tz = 1.5f; tx = 0f; val zc = D - tz; ty = camH - .7f + .12f * zc / S; k = 9f
                wantArmL = 1.9f; wantArmR = 1.9f; wantJaw = 1f; wantBig = 1.8f; wantLean = -.15f
                if (stT > .9f) go(St.RETREAT)
            }
            St.RETREAT -> { tx = 0f; tz = 0f; k = 1.2f; wantJaw = .35f + .25f * abs(sin(time * 14f)); if (stT > 1.6f) { go(St.FLOAT); nextAct = 9f + Random.nextFloat() * 8f } }
            St.SUMMON -> {
                // arms raised, calling up spirits; lightning strikes around him
                ty = .45f + .05f * sin(time * 2f); wantArmL = 2.3f + .15f * sin(time * 5f); wantArmR = 2.3f + .15f * sin(time * 5f + 2f)
                wantJaw = .25f + .2f * abs(sin(time * 3f)); wantBig = 1.25f
                nextBolt -= dt
                if (nextBolt <= 0f) { nextBolt = .35f + Random.nextFloat() * .9f; bolts += Bolt((Random.nextFloat() - .5f) * 2.4f, -1.2f + Random.nextFloat() * 1.6f, Random.nextInt()); flash = max(flash, .5f); shake = max(shake, .15f) }
                if (!charging) go(St.FLOAT)
            }
            St.EXIT -> {
                // blown off the screen the way you swiped
                tx = exitDir * (xLim(pz) + 1.2f); tz = pz; k = 5f; wantLean = exitDir * .3f
                if (abs(px) > xLim(pz) + .9f) { popScare = Random.nextFloat() < .35f; go(St.AWAY) }
            }
            St.AWAY -> { tx = px; tz = pz; if (stT > .9f) { if (popScare) { popScare = false; px = 0f; pz = 1.6f; scare() } else { px = -exitDir * (xLim(0f) + 1.1f); go(St.ENTER) } } }
            St.ENTER -> { tx = 0f; tz = 0f; k = 1.4f; wantArmL = .7f; wantArmR = .7f; wantLean = exitDir * .2f; if (abs(px) < .1f) go(St.FLOAT) }
        }
        if (tinyBoo > 0f) { wantJaw = max(wantJaw, tinyBoo * .8f); wantArmL = max(wantArmL, 1f * tinyBoo); wantArmR = max(wantArmR, 1f * tinyBoo); wantBig = max(wantBig, 1f + .4f * tinyBoo) }
        val kk = min(1f, dt * k)
        px += (tx - px) * kk; py += (ty - py) * min(1f, dt * 3f); pz += (tz - pz) * kk
        val yk = if (st == St.SCARE || (st == St.BACK && stT > 3f)) 16f else 2.2f
        yaw += wrap(wantYaw - yaw) * min(1f, dt * yk)
        val pk = min(1f, dt * (if (st == St.SCARE || st == St.RUSH) 12f else 4f))
        armL += (wantArmL - armL) * pk; armR += (wantArmR - armR) * pk; jaw += (wantJaw - jaw) * pk
        eyeOpen += (wantEye - eyeOpen) * min(1f, dt * 5f); eyeBig += (wantBig - eyeBig) * pk; lean += (wantLean - lean) * min(1f, dt * 3f)
        tilt = .08f * sin(time * .8f)

        for (b in bolts) b.t += dt
        bolts.removeAll { it.t > .45f }
        pose(dt)
    }

    // ---------------------------------------------------------------- pose: the sheet trails behind when he moves
    private var lastPx = 0f; private var lag = 0f
    private fun pose(dt: Float) {
        val v = if (dt > 0f) (px - lastPx) / dt else 0f; lastPx = px
        lag += ((-v * .12f).coerceIn(-.35f, .35f) - lag) * min(1f, dt * 6f)
    }

    // ---------------------------------------------------------------- draw
    private val vp = IntArray(4); private val pr = FloatArray(3); 
    private var sprNeed = 0
    private fun proj(x: Float, y: Float, z: Float): Boolean {
        val zc = D - z; if (zc < .08f) return false
        pr[0] = x * S / zc + shU; pr[1] = (y - camH) * S / zc + shiftV() + shV; pr[2] = zc; return true
    }
    private fun r(c: Int) = ((c shr 16) and 255) / 255f
    private fun g(c: Int) = ((c shr 8) and 255) / 255f
    private fun b(c: Int) = (c and 255) / 255f

    // local -> world turn (row-major): yaw about y, the lean forward/back, a little sideways tilt
    private val M = FloatArray(9)
    private fun turn() {
        val cy = cos(yaw); val sy = sin(yaw); val cx = cos(lean); val sx = sin(lean); val cz = cos(tilt * .6f); val sz = sin(tilt * .6f)
        // Ry * Rx * Rz
        val a00 = cz; val a01 = -sz; val a10 = cx * sz; val a11 = cx * cz; val a12 = -sx; val a20 = sx * sz; val a21 = sx * cz; val a22 = cx
        M[0] = cy * a00 + sy * a20; M[1] = cy * a01 + sy * a21; M[2] = sy * a22
        M[3] = a10; M[4] = a11; M[5] = a12
        M[6] = -sy * a00 + cy * a20; M[7] = -sy * a01 + cy * a21; M[8] = cy * a22
    }
    private fun lw(x: Float, y: Float, z: Float, out: FloatArray) {
        out[0] = px + M[0] * x + M[1] * y + M[2] * z; out[1] = py + M[3] * x + M[4] * y + M[5] * z; out[2] = pz + M[6] * x + M[7] * y + M[8] * z
    }
    private val wv = FloatArray(3); private val look = floatArrayOf(0f, 0f, 1f)
    private val uni = HashMap<String, Int>()
    private fun u(n: String) = uni.getOrPut(n) { GLES20.glGetUniformLocation(prog, n) }

    override fun draw(input: SceneInput) {
        if (!loaded) return
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, vp, 0)
        val P = pet; val mm = min(vp[2], vp[3])
        val bc = body.base; val rc = body.rim
        val glowK = .9f + .4f * (if (music) beatPulse else 0f) + .5f * (eyeBig - 1f) + .5f * flash
        turn()
        // the sprite box: around his middle, .9 units each way
        lw(0f, .62f, 0f, wv)
        if (!proj(wv[0], wv[1], wv[2])) return
        val cu = pr[0]; val cv = pr[1]; val zc = pr[2]; val kB = S / zc
        val boxHalf = .95f * kB
        // ray-marched at about screen resolution (no more: every pixel is a march)
        val need = (boxHalf * 2f * mm * .8f).toInt(); if (need > sprNeed || need < sprNeed * .45f) sprNeed = need
        P.ensureSprite(min(1024, sprNeed))
        // where the eyes look: your finger, or you, wandering a little
        val tx: Float; val ty: Float; val tz: Float
        if (lookT > 0f) { tx = (lookU - shU) * zc / S; ty = (lookV - shiftV() - shV) * zc / S + camH; tz = pz + .8f }
        else { tx = .5f * sin(time * .5f); ty = camH + .3f * sin(time * .37f); tz = D }
        lw(0f, 1.06f, .2f, wv)
        val dx = tx - wv[0]; val dy = ty - wv[1]; val dz = tz - wv[2]
        // world -> local is the transpose
        var lx = M[0] * dx + M[3] * dy + M[6] * dz; var ly = M[1] * dx + M[4] * dy + M[7] * dz; var lz = M[2] * dx + M[5] * dy + M[8] * dz
        lz = max(lz, .35f * hypot(lx, ly))
        val ll = sqrt(lx * lx + ly * ly + lz * lz) + 1e-6f; lx /= ll; ly /= ll; lz /= ll
        look[0] += (lx - look[0]) * .12f; look[1] += (ly - look[1]) * .12f; look[2] += (lz - look[2]) * .12f
        val open = ((jaw - .08f) / .5f).coerceIn(0f, 1f)
        val scare = ((eyeBig - 1f) / .8f).coerceIn(0f, 1f)
        P.renderCustom {
            GLES20.glUseProgram(prog)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
            GLES20.glEnableVertexAttribArray(0); GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, quadBuf)
            GLES20.glUniform4f(u("uRect"), cu - boxHalf, cv - boxHalf, cu + boxHalf, cv + boxHalf)
            GLES20.glUniform3f(u("uCam"), 0f, camH, D)
            GLES20.glUniform3f(u("uView"), S, shU, shiftV() + shV)
            GLES20.glUniform3f(u("uG"), px, py, pz)
            GLES20.glUniformMatrix3fv(u("uR"), 1, false, M, 0)
            GLES20.glUniform1f(u("uT"), time % 600f)
            GLES20.glUniform4f(u("uPose"), armL, armR, open, eyeOpen)
            GLES20.glUniform4f(u("uPose2"), 1f + .35f * (eyeBig - 1f), lag, .02f * sin(time * 1.9f) + .07f * scare, scare)
            GLES20.glUniform3f(u("uLook"), look[0], look[1], look[2])
            GLES20.glUniform3f(u("uBody"), r(bc) * glowK, g(bc) * glowK, b(bc) * glowK)
            GLES20.glUniform3f(u("uRim"), r(rc) * 1.1f, g(rc) * 1.1f, b(rc) * 1.1f)
            GLES20.glUniform3f(u("uEye"), r(eye), g(eye), b(eye))
            GLES20.glUniform1f(u("uAlpha"), .95f)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(0)
        }
        val fu = run { proj(px, py, pz); pr[0] }
        bodyU = cu; bodyV = cv; bodyR = .5f * kB
        val vFloor = run { proj(px, 0f, pz); pr[1] }
        val facing = cos(yaw)
        // where his base sits in the sprite (0 bottom .. 1 top), for the mirror
        val feetV = run { proj(px, py - .2f, pz); ((pr[1] - (cv - boxHalf)) / (2f * boxHalf)).coerceIn(0f, 1f) }

        P.beginFx(); P.param(0f)
        // lightning on the floor (behind him), with its flash on the black glass
        for (bl in bolts) bolt(P, bl)
        // the black mirror: a pool of his own light under him, his reflection
        P.quad(13f, fu, vFloor, kB * .55f, kB * .07f, 0f, r(bc), g(bc), b(bc), (.18f + .25f * flash) * exp(-py * 1.5f))
        P.reflect(cu, 2f * vFloor - cv, boxHalf, .22f * exp(-py * 1.2f), feetV)
        // his aura, him, the glow of his eyes (and their gleam in the floor)
        P.quad(13f, cu, cv + .05f * kB, kB * .8f, kB * .85f, 0f, r(rc), g(rc), b(rc), .14f * glowK)
        P.sprite(cu, cv, boxHalf, 0f, 1f)
        if (facing > .2f && eyeOpen > .1f) {
            val vis = ((facing - .2f) / .4f).coerceIn(0f, 1f) * eyeOpen
            for (s in floatArrayOf(.112f, -.112f)) {
                lw(s * 1.07f, 1.05f, .25f, wv); if (!proj(wv[0], wv[1], wv[2])) continue
                val er = kB * .06f * (1f + .4f * (eyeBig - 1f))
                P.quad(13f, pr[0], pr[1], er * 2.2f, er * 1.6f, 0f, r(eye), g(eye), b(eye), .22f * vis * (.8f + .5f * scare))
                P.quad(13f, pr[0], 2f * vFloor - pr[1], er * 1.8f, er * 1.8f, 0f, r(eye), g(eye), b(eye), .12f * vis * exp(-py))
            }
        }
        // the scare: a flash of his eye colour over everything
        if (flash > 0f) P.quad(13f, 0f, 0f, halfW * 2.4f, halfH * 2.4f, 0f, r(eye), g(eye), b(eye), .18f * flash)
        P.endFx()
    }

    /** A jagged bolt from the top of the screen to a point on the floor, and the flash where it lands. */
    private fun bolt(P: Pet3D, bl: Bolt) {
        if (!proj(bl.x, 0f, bl.z)) return
        val gu = pr[0]; val gv = pr[1]; val k = 1f - bl.t / .45f
        if (((bl.t * 30f).toInt() % 3) == 2) return              // flicker
        val rnd = Random(bl.seed)
        var u = gu + (rnd.nextFloat() - .5f) * .6f; var v = halfH * 1.1f
        val segs = 9
        for (i in 1..segs) {
            val nv = v + (gv - v) / (segs - i + 1)
            val nu = if (i == segs) gu else u + (rnd.nextFloat() - .5f) * .22f + (gu - u) * .25f
            val mu = (u + nu) / 2; val mv = (v + nv) / 2; val len = hypot(nu - u, nv - v); val ang = kotlin.math.atan2(nv - v, nu - u)
            P.quad(13f, mu, mv, len * .6f, .035f, ang, r(eye), g(eye), b(eye), .55f * k)
            P.quad(13f, mu, mv, len * .55f, .009f, ang, 1f, 1f, 1f, .9f * k)
            u = nu; v = nv
        }
        P.quad(13f, gu, gv, .35f * k + .1f, .06f, 0f, r(eye), g(eye), b(eye), .6f * k)
        P.quad(13f, gu, gv, .12f, .12f, 0f, 1f, 1f, 1f, .7f * k)
    }

    private fun wrap(a: Float): Float { var x = a; val tau = (2 * PI).toFloat(); while (x > PI) x -= tau; while (x < -PI) x += tau; return x }

    private companion object {
        const val SDF_VS = "attribute vec2 aPos; uniform vec4 uRect; varying vec2 vS; void main(){ vS = mix(uRect.xy, uRect.zw, aPos * .5 + .5); gl_Position = vec4(aPos, 0., 1.); }"
    }
}
