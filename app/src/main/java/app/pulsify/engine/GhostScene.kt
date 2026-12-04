package app.pulsify.engine

import android.content.Context
import android.opengl.GLES20
import org.json.JSONObject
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
val GHOST_EYES = listOf("Ember" to 0xFFFF7A1A.toInt(), "Toxic" to 0xFF7CFF2E.toInt(), "Ice" to 0xFF4FD8FF.toInt(),
    "Blood" to 0xFFFF2233.toInt(), "Void" to 0xFFB05CFF.toInt(), "Gold" to 0xFFFFC94A.toInt())

/**
 * Boo: a ghost on a black mirror floor whose one aim in life is to make you jump.
 *  - Now and then he turns his back on you, hums… and spins round with a BOO, right up against the glass.
 *  - Or he slips off to a side, peeks in from the edge, creeping… then rushes you.
 *  - Or he falls asleep, floating low — touch him and he wakes up screaming in your face.
 *  - Swipe: he's blown off the screen that way, then floats back in from the other side (sometimes he doesn't
 *    come back the way you expect — he pops up right in front of you instead).
 *  - Charging: arms up, he summons spirits; lightning strikes the floor around him.
 *  - Music: he bobs, waves and sings along. Tap him: a little boo of his own.
 * Body colour = coat, eye colour = style. The model is a sculpt with a 7-bone rig built by tools/ghost/export.py
 * (root, body, head, armL, armR, hem, jaw); every motion is made here.
 */
class GhostScene(private val context: Context) : Creature {
    override var listener: SceneListener? = null
    override var bottomInset = 0f
    override val busy: Boolean get() = true
    override val swipeCooldownMs: Long get() = 0L

    private val pet = Pet3D(context)
    private var meta: JSONObject? = null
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

    override fun onSurfaceCreated() {
        pet.create(); loaded = false
        meta = try { JSONObject(context.assets.open("pets/ghost.json").bufferedReader().use { it.readText() }) } catch (_: Exception) { null }
    }
    override fun onSurfaceChanged(width: Int, height: Int) { w = max(1, width); h = max(1, height); val m = min(w, h).toFloat(); halfW = .5f * w / m; halfH = .5f * h / m }
    override fun release() { pet.release(); loaded = false }
    private var loaded = false
    private fun ensure() { if (!loaded || pet.loaded != "ghost") { pet.load("ghost"); loaded = true } }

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
        if (st == St.SLEEP || (st == St.LURK && stT > .8f)) { scare(); return true }
        return true
    }
    override fun touchMove(nx: Float, ny: Float): Boolean = true
    override fun touchUp(): Boolean = true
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
        flash = max(0f, flash - dt * 2.5f); tinyBoo = max(0f, tinyBoo - dt * 1.6f)

        val bob = .05f * sin(time * 1.9f)
        var wantArmL = .25f + .12f * sin(time * 1.3f); var wantArmR = .25f + .12f * sin(time * 1.3f + 1.2f)
        var wantJaw = .05f + .04f * sin(time * .9f); var wantEye = 1f; var wantBig = 1f; var wantYaw = 0f; var wantLean = 0f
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
                tx = 0f; tz = 2.45f; ty = .2f; k = 9f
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
        pose()
    }

    // ---------------------------------------------------------------- pose (procedural, on the 7-bone rig)
    private val eyeM = Array(2) { FloatArray(3) }; private val mouthM = FloatArray(3)
    private fun pose() {
        val P = pet; val c = P.clips["Rest"] ?: return; val m = meta ?: return
        P.sample(c, 0f, P.pose, ctl)
        val M = P.pose; val pv = m.optJSONObject("pivots") ?: return
        fun pv(n: String) = pv.optJSONArray(n)!!.let { floatArrayOf(it.getDouble(0).toFloat(), it.getDouble(1).toFloat(), it.getDouble(2).toFloat()) }
        val t = time
        // the hem ripples; the jaw opens; the arms rise; the head tilts; the whole sheet leans and sways
        rot3(M, intArrayOf(5), pv("hem"), 1f, 0f, 0f, .12f * sin(t * 3.1f)); rot3(M, intArrayOf(5), pv("hem"), 0f, 1f, 0f, .1f * sin(t * 2.3f + 1f))
        rot3(M, intArrayOf(6), pv("jaw"), 1f, 0f, 0f, jaw * .55f)
        rot3(M, intArrayOf(3), pv("armL"), 0f, 1f, 0f, -armL); rot3(M, intArrayOf(4), pv("armR"), 0f, 1f, 0f, armR)
        rot3(M, intArrayOf(2, 6), pv("head"), 0f, 1f, 0f, tilt); rot3(M, intArrayOf(2, 6), pv("head"), 1f, 0f, 0f, -.12f * jaw)
        rot3(M, intArrayOf(1, 2, 3, 4, 5, 6), pv("body"), 1f, 0f, 0f, lean); rot3(M, intArrayOf(1, 2, 3, 4, 5, 6), pv("body"), 0f, 1f, 0f, .06f * sin(t * 1.1f))
        // where the eyes and the mouth are now (the head carries them)
        for ((i, k) in listOf("eyeL", "eyeR").withIndex()) { val e = m.optJSONArray(k)!!; xf(M, 2, e.getDouble(0).toFloat(), e.getDouble(1).toFloat() - .02f, e.getDouble(2).toFloat(), eyeM[i]) }
        m.optJSONArray("mouth")!!.let { xf(M, 6, it.getDouble(0).toFloat(), it.getDouble(1).toFloat() - .02f, it.getDouble(2).toFloat() - .015f, mouthM) }
    }
    private val ctl = FloatArray(12)
    private fun xf(M: FloatArray, b: Int, x: Float, y: Float, z: Float, out: FloatArray) {
        val o = b * 12; for (i in 0 until 3) out[i] = M[o + i * 4] * x + M[o + i * 4 + 1] * y + M[o + i * 4 + 2] * z + M[o + i * 4 + 3]
    }
    private val rotM = FloatArray(9)
    private fun rot3(M: FloatArray, list: IntArray, p: FloatArray, x: Float, y: Float, z: Float, a: Float) {
        if (abs(a) < 1e-4f) return
        val c = cos(a); val s = sin(a); val t = 1 - c; val R = rotM
        R[0] = t * x * x + c; R[1] = t * x * y - s * z; R[2] = t * x * z + s * y; R[3] = t * x * y + s * z; R[4] = t * y * y + c; R[5] = t * y * z - s * x; R[6] = t * x * z - s * y; R[7] = t * y * z + s * x; R[8] = t * z * z + c
        for (b in list) {
            val o = b * 12
            for (col in 0 until 3) { val v0 = M[o + col]; val v1 = M[o + 4 + col]; val v2 = M[o + 8 + col]
                M[o + col] = R[0] * v0 + R[1] * v1 + R[2] * v2; M[o + 4 + col] = R[3] * v0 + R[4] * v1 + R[5] * v2; M[o + 8 + col] = R[6] * v0 + R[7] * v1 + R[8] * v2 }
            val v0 = M[o + 3] - p[0]; val v1 = M[o + 7] - p[1]; val v2 = M[o + 11] - p[2]
            M[o + 3] = R[0] * v0 + R[1] * v1 + R[2] * v2 + p[0]; M[o + 7] = R[3] * v0 + R[4] * v1 + R[5] * v2 + p[1]; M[o + 11] = R[6] * v0 + R[7] * v1 + R[8] * v2 + p[2]
        }
    }

    // ---------------------------------------------------------------- draw
    private val vp = IntArray(4); private val pr = FloatArray(3); private val sprOut = FloatArray(2); private val origin = floatArrayOf(0f, 0f, 0f)
    private var sprNeed = 0
    private fun proj(x: Float, y: Float, z: Float): Boolean {
        val zc = D - z; if (zc < .08f) return false
        pr[0] = x * S / zc + shU; pr[1] = (y - camH) * S / zc + shiftV() + shV; pr[2] = zc; return true
    }
    private fun r(c: Int) = ((c shr 16) and 255) / 255f
    private fun g(c: Int) = ((c shr 8) and 255) / 255f
    private fun b(c: Int) = (c and 255) / 255f

    override fun draw(input: SceneInput) {
        if (!loaded) return
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, vp, 0)
        val P = pet; val mm = min(vp[2], vp[3])
        val bc = body.base; val rc = body.rim
        val glowK = .9f + .4f * (if (music) beatPulse else 0f) + .5f * (eyeBig - 1f) + .5f * flash
        // lit in his own colour: he's a glowing sheet, not a lit object
        P.lightDir[0] = -.3f; P.lightDir[1] = .8f; P.lightDir[2] = .6f
        P.keyCol[0] = r(bc) * .95f * glowK; P.keyCol[1] = g(bc) * .95f * glowK; P.keyCol[2] = b(bc) * .95f * glowK
        P.rimCol[0] = r(rc) * 1.2f; P.rimCol[1] = g(rc) * 1.2f; P.rimCol[2] = b(rc) * 1.2f
        P.ambCol[0] = r(bc) * .38f; P.ambCol[1] = g(bc) * .38f; P.ambCol[2] = b(bc) * .38f
        P.ptCol[0] = 0f; P.ptCol[1] = 0f; P.ptCol[2] = 0f
        P.yaw = yaw; P.lean = 0f; P.pivot = 0f; P.squash = -.05f * (eyeBig - 1f); P.dim = 0f; P.glow = 0f; P.camSlope = .03f
        if (!proj(px, py, pz)) return
        val fu = pr[0]; val fv = pr[1]; val zc = pr[2]; val kB = S / zc
        val boxHalf = P.boxR * kB
        val need = (boxHalf * 2f * mm * 1.1f).toInt(); if (need > sprNeed || need < sprNeed * .45f) sprNeed = need
        P.ensureSprite(min(2048, sprNeed)); P.render()
        P.projectBox(origin, sprOut)
        val cu = fu - sprOut[0] * boxHalf; val cv = fv - sprOut[1] * boxHalf
        bodyU = cu; bodyV = fv + .5f * kB; bodyR = .45f * kB
        val vFloor = run { proj(px, 0f, pz); pr[1] }
        val facing = cos(yaw)

        P.beginFx(); P.param(0f)
        // lightning on the floor (behind him), with its flash on the black glass
        for (bl in bolts) bolt(P, bl)
        // the black mirror: a pool of his own light under him, his reflection
        P.quad(13f, fu, vFloor, kB * .55f, kB * .07f, 0f, r(bc), g(bc), b(bc), (.18f + .25f * flash) * exp(-py * 1.5f))
        P.reflect(cu, 2f * vFloor - cv, boxHalf, .22f * exp(-py * 1.2f), (sprOut[1] + 1f) * .5f)
        // his aura, him (a little see-through), his eyes and the light in his mouth
        P.quad(13f, cu, fv + .5f * kB, kB * .8f, kB * .85f, 0f, r(rc), g(rc), b(rc), .16f * glowK)
        P.sprite(cu, cv, boxHalf, 0f, .93f)
        if (facing > .15f) {
            val vis = ((facing - .15f) / .4f).coerceIn(0f, 1f)
            val er = kB * .045f * eyeBig
            for (i in 0..1) {
                P.projectBox(eyeM[i], sprOut); val u = cu + sprOut[0] * boxHalf; val v = cv + sprOut[1] * boxHalf
                if (eyeOpen > .1f) {
                    P.quad(13f, u, v, er * 2.8f, er * 2.8f * eyeOpen, 0f, r(eye), g(eye), b(eye), .75f * vis * eyeOpen)
                    P.quad(13f, u, v, er * .9f, er * .9f * eyeOpen, 0f, 1f, 1f, 1f, .85f * vis * eyeOpen)
                } else P.quad(13f, u, v - er * .2f, er * 1.6f, er * .25f, 0f, r(eye), g(eye), b(eye), .35f * vis)   // shut: a thin line
                // mirrored in the floor
                P.quad(13f, u, 2f * vFloor - v, er * 2.4f, er * 2.4f, 0f, r(eye), g(eye), b(eye), .18f * vis * eyeOpen * exp(-py))
            }
            if (jaw > .2f) {
                P.projectBox(mouthM, sprOut); val u = cu + sprOut[0] * boxHalf; val v = cv + sprOut[1] * boxHalf
                P.quad(13f, u, v, kB * .1f * jaw, kB * .05f * jaw, 0f, r(eye), g(eye), b(eye), .5f * (jaw - .2f) * vis)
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
    @Suppress("unused") private fun unused() = sqrt(1f)
}
