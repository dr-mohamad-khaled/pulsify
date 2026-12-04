package app.pulsify.engine

import android.content.Context
import android.opengl.GLES20
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Abyss: a deep-sea diver swimming on and on through water so dark it is nearly black — the deepest blue.
 *
 * He drifts along a slow figure-of-eight, near and far, turning and banking as he goes, his helmet lamp
 * throwing a pale beam ahead of him and a trail of bubbles rising from his helmet. A few dim shafts of
 * light from far above sway in the water; motes of marine snow sink past.
 *  - Touch: he turns and swims towards your finger. Let go: he goes back to his rounds.
 *  - Tap him: he stops, treads water and looks at you, then carries on.
 *  - Music: he swims to the beat; the lamp and the light from above pulse with it.
 * World: x right, y up, z towards you; a level camera at [D].
 */
class DiverScene(private val context: Context) : Creature {
    override var listener: SceneListener? = null
    override var bottomInset = 0f
    override val busy: Boolean get() = true
    override val swipeCooldownMs: Long get() = 0L

    private val pet = Pet3D(context)
    private var w = 1; private var h = 1; private var halfW = .5f; private var halfH = 1f
    private val D = 4.2f; private val camH = .55f
    private var S = 1f

    // him
    private var px = 0f; private var py = .6f; private var pz = 0f; private var hdg = PI.toFloat() / 2; private var bank = 0f; private var pitch = 0f
    private var vx = 0f; private var vy = 0f; private var vz = 0f
    private var tour = 0f; private var treadT = 0f
    private var fingerOn = false; private var fnx = .5f; private var fny = .5f
    private var time = 0f
    private var cur: PetClip? = null; private var curT = 0f; private var rate = 1f
    private var from: PetClip? = null; private var fromT = 0f; private var fade = 1f
    private val matA = FloatArray(Pet3D.MAX_BONES * 12); private val matB = FloatArray(Pet3D.MAX_BONES * 12)
    private val ctl = FloatArray(12); private val ctlB = FloatArray(12)
    private var comp = 0f; private var swimFace = 0f

    // music
    private var bass = 0f; private var beatPulse = 0f; private var beatArmed = true; private var music = false; private var bpm = 120f

    // water
    private class Mote(var x: Float, var y: Float, var z: Float, val s: Float, val ph: Float)
    private val snow = Array(70) { Mote(rnd(-2.6f, 2.6f), rnd(-.6f, 2f), rnd(-3f, 2f), rnd(.5f, 1.3f), rnd(0f, 6.28f)) }
    private class Bubble(var x: Float, var y: Float, var z: Float, var vy: Float, val s: Float, var life: Float)
    private val bubbles = ArrayList<Bubble>(); private var nextBubble = 0f

    // body box (for taps)
    private var bodyU = 0f; private var bodyV = 0f; private var bodyR = 0f

    override fun onSurfaceCreated() { pet.create(); cur = null }
    override fun onSurfaceChanged(width: Int, height: Int) {
        w = max(1, width); h = max(1, height); val m = min(w, h).toFloat(); halfW = .5f * w / m; halfH = .5f * h / m
    }
    override fun release() { pet.release(); cur = null }

    private fun ensure() {
        if (pet.loaded == "diver" && cur != null) return
        pet.load("diver"); cur = null; from = null
        // which way the swim stroke faces on average: turned out, so he swims where he's heading
        pet.clips["Swim"]?.let { c -> var sx = 0f; var sy = 0f; for (f in 0 until c.frames) { val o = f * pet.nBones * 12; val a = atan2(-c.mats[o + 1], c.mats[o + 5]); sx += sin(a); sy += cos(a) }; swimFace = atan2(sx, sy) }
        play("Swim")
    }
    private fun play(n: String, r: Float = 1f, blend: Float = .5f) {
        val c = pet.clips[n] ?: return
        if (cur === c) { rate = r; return }
        from = cur; fromT = curT; fade = if (cur != null) 0f else 1f; fadeLen = blend
        cur = c; curT = 0f; rate = r
    }
    private var fadeLen = .5f

    // ---------------------------------------------------------------- input
    private fun su(nx: Float) = (nx - .5f) * 2f * halfW
    private fun sv(ny: Float) = (.5f - ny) * 2f * halfH
    override fun touchDown(nx: Float, ny: Float): Boolean { fingerOn = true; fnx = nx; fny = ny; return true }
    override fun touchMove(nx: Float, ny: Float): Boolean { fnx = nx; fny = ny; return true }
    override fun touchUp(): Boolean { fingerOn = false; return true }
    override fun tapAt(nx: Float, ny: Float): Boolean {
        if (hypot(su(nx) - bodyU, sv(ny) - bodyV) < bodyR) { treadT = 3f; listener?.onBondXp(1); puff(8) }
        else { goalT = 6f; goalZ = (pz * .5f).coerceIn(-.8f, .4f); val zc = D - goalZ; goalX = su(nx) * zc / S; goalY = (sv(ny) - shiftV()) * zc / S + camH }
        return true
    }
    override fun longPressAt(nx: Float, ny: Float): Boolean = true
    override fun greet() { treadT = max(treadT, 2f) }
    override fun perform(trick: String): Boolean {
        when (trick) { "wave", "hello" -> treadT = 3f; "bubbles" -> puff(16); else -> return false }
        return true
    }

    // ---------------------------------------------------------------- update
    override fun update(dt: Float, input: SceneInput) {
        ensure(); val c = cur ?: return
        time += dt
        S = 2.64f * halfH
        val a = input.audio
        music = a.source != app.pulsify.core.AudioFrame.Source.NONE
        bass += ((if (music) a.bass else 0f) - bass) * min(1f, dt * 12f)
        if (music && beatArmed && a.beat > .6f) { beatArmed = false; beatPulse = 1f }
        if (a.beat < .3f) beatArmed = true
        beatPulse = max(0f, beatPulse - dt * 3f)
        if (a.bpm in 60f..200f) bpm = a.bpm

        // where to: his rounds (a slow figure-of-eight, near and far, kept well inside the screen), or where
        // you touched (he swims there, then circles it for a while)
        tour += dt * .09f * (if (music) (bpm / 120f).coerceIn(.8f, 1.4f) else 1f)
        var tz = -.7f + .7f * sin(2f * tour)
        var tx = .6f * xLim(tz) * sin(tour); var ty = camH + .5f * yLim(tz) * sin(tour * 1.7f + 1f)
        if (fingerOn) { goalT = 6f; goalZ = (pz * .5f).coerceIn(-.8f, .4f); val zc = D - goalZ; goalX = su(fnx) * zc / S; goalY = (sv(fny) - shiftV()) * zc / S + camH }
        goalT = max(0f, goalT - dt)
        if (goalT > 0f) {
            val near = hypot(goalX - px, goalY - py) < .25f
            // arrived: a slow loop round the spot instead of hovering on it
            val r = if (near) .22f else 0f
            tx = goalX + r * sin(time * .9f); ty = goalY + r * .5f * cos(time * .9f); tz = goalZ
        }
        // never into the corners: targets stay inside what the screen shows at that depth, and the walls push back
        tx = tx.coerceIn(-xLim(tz) * .85f, xLim(tz) * .85f); ty = ty.coerceIn(camH - yLim(tz) * .8f, camH + yLim(tz) * .75f)
        treadT = max(0f, treadT - dt)
        val treading = treadT > 0f
        val dx = tx - px; val dy = ty - py; val dz = tz - pz
        val dist = hypot(hypot(dx, dz), dy)
        val speed = if (treading) 0f else (if (fingerOn) .55f else .32f) * (if (music) .85f + .5f * bass else 1f) * min(1f, dist / .35f + .2f)
        val k = min(1f, dt * 1.5f)
        if (dist > 1e-3f) { vx += (dx / dist * speed - vx) * k; vy += (dy / dist * speed - vy) * k; vz += (dz / dist * speed - vz) * k }
        if (treading) { vx *= exp(-dt * 2f); vy *= exp(-dt * 2f); vz *= exp(-dt * 2f) }
        px += vx * dt; py += vy * dt; pz += vz * dt
        // soft walls: near a side, top or bottom of the screen he is turned back before he gets there
        val lx = xLim(pz); val ly = yLim(pz)
        val ex = px / max(.1f, lx); val ey = (py - camH) / max(.1f, ly)
        if (abs(ex) > .75f) vx -= kotlin.math.sign(ex) * (abs(ex) - .75f) * 4f * dt * 3f
        if (abs(ey) > .7f) vy -= kotlin.math.sign(ey) * (abs(ey) - .7f) * 4f * dt * 3f
        px = px.coerceIn(-lx * .95f, lx * .95f); py = py.coerceIn(camH - ly * .92f, camH + ly * .9f); pz = pz.coerceIn(-2.2f, .9f)
        // heading follows the way he moves (or turns to you while treading); banks into turns, pitches up and down
        val hv = hypot(vx, vz)
        val want = if (treading || hv < .05f) atan2(-px, D - pz) else atan2(vx, vz)
        val turn = wrap(want - hdg)
        hdg += turn * min(1f, dt * 1.6f)
        bank += ((-turn * .5f).coerceIn(-.45f, .45f) - bank) * min(1f, dt * 2f)
        pitch += (((if (treading) 0f else -vy * 1.2f)).coerceIn(-.5f, .5f) - pitch) * min(1f, dt * 2f)
        play(if (treading) "Tread" else "Swim", if (treading) 1f else (.75f + speed * .9f + (if (music) .25f * beatPulse else 0f)), .7f)

        // the pose
        curT += dt * rate; curT %= max(.01f, c.duration)
        val P = pet; val n = P.nBones * 12
        P.sample(cur!!, curT, matA, ctl)
        val f = from
        if (f != null && fade < 1f) {
            fade = min(1f, fade + dt / fadeLen); fromT += dt
            P.sample(f, fromT % f.duration, matB, ctlB)
            val kk = fade * fade * (3 - 2 * fade); for (i in 0 until n) P.pose[i] = matB[i] + (matA[i] - matB[i]) * kk
        } else System.arraycopy(matA, 0, P.pose, 0, n)
        val raw = atan2(-P.pose[1], P.pose[5])
        val wantComp = if (cur?.name == "Swim") -swimFace else -raw
        comp += wrap(wantComp - comp) * min(1f, dt * 2f)

        // bubbles from his helmet, motes of snow sinking
        nextBubble -= dt
        if (nextBubble <= 0f) { nextBubble = .35f + Random.nextFloat() * (if (treading) .25f else .9f); puff(if (Random.nextFloat() < .2f) 4 else 1) }
        val it = bubbles.iterator()
        while (it.hasNext()) { val b = it.next(); b.vy = min(.5f, b.vy + dt * .4f); b.y += b.vy * dt; b.x += sin(time * 3f + b.s * 9f) * dt * .05f; b.life -= dt; if (b.life <= 0f || b.y > 2.6f) it.remove() }
        for (m in snow) {
            m.y -= dt * .025f * m.s; m.x += sin(time * .3f + m.ph) * dt * .02f
            if (m.y < -.7f) { m.y = 2.1f; m.x = rnd(-2.6f, 2.6f); m.z = rnd(-3f, 2f) }
        }
    }
    private fun puff(n: Int) {
        // from the helmet: roughly where his head is
        val hx = px + sin(hdg) * .1f; val hz = pz + cos(hdg) * .1f
        repeat(n) { bubbles += Bubble(hx + rnd(-.03f, .03f), py + .25f + rnd(0f, .05f), hz + rnd(-.03f, .03f), rnd(.05f, .15f), rnd(.5f, 1.2f), rnd(4f, 7f)) }
        if (bubbles.size > 60) bubbles.subList(0, bubbles.size - 60).clear()
    }
    private fun shiftV() = bottomInset * halfH * .9f
    private var goalX = 0f; private var goalY = 0f; private var goalZ = 0f; private var goalT = 0f
    /** How far from the middle he can be, sideways and up/down, at depth z and still be on screen (with his size). */
    private fun xLim(z: Float) = max(.2f, halfW * (D - z) / S - .45f)
    private fun yLim(z: Float) = max(.2f, halfH * (D - z) / S - .4f)

    // ---------------------------------------------------------------- draw
    private val vp = IntArray(4); private val sprOut = FloatArray(2); private val origin = floatArrayOf(0f, 0f, 0f)
    private val pr = FloatArray(3); private val lamp = FloatArray(3); private var sprNeed = 0
    private fun proj(x: Float, y: Float, z: Float): Boolean {
        val zc = D - z; if (zc < .1f) return false
        pr[0] = x * S / zc; pr[1] = (y - camH) * S / zc + shiftV(); pr[2] = zc; return true
    }

    override fun draw(input: SceneInput) {
        if (cur == null) return
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, vp, 0)
        val P = pet; val mm = min(vp[2], vp[3])
        // the deep: almost black, a breath of the darkest blue, brighter far above
        GLES20.glClearColor(0f, .006f, .02f, 1f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        val pulse = (if (music) .35f * bass + .5f * beatPulse else 0f)
        // lit by what little comes down from above (cold), a cyan rim, deep-blue water all round
        P.lightDir[0] = -.2f; P.lightDir[1] = 1f; P.lightDir[2] = .35f
        P.keyCol[0] = .2f; P.keyCol[1] = .34f + .1f * pulse; P.keyCol[2] = .6f + .15f * pulse
        P.rimCol[0] = .1f; P.rimCol[1] = .55f; P.rimCol[2] = .8f
        P.ambCol[0] = .02f; P.ambCol[1] = .045f; P.ambCol[2] = .09f
        P.ptCol[0] = 0f; P.ptCol[1] = 0f; P.ptCol[2] = 0f
        if (!proj(px, py, pz)) return
        val cu0 = pr[0]; val cv0 = pr[1]; val zc = pr[2]; val kBody = S / zc
        val view = atan2(-px, D - pz)
        P.yaw = wrap(hdg + comp - view); P.lean = pitch; P.pivot = .5f
        P.camSlope = ((camH - py) / zc).coerceIn(-.3f, .3f)
        P.dim = ((-pz - .3f) / 2.2f).coerceIn(0f, .75f)          // further off, swallowed by the dark
        P.squash = 0f; P.glow = 0f
        val boxHalf = P.boxR * kBody
        val need = (boxHalf * 2f * mm * 1.1f).toInt()
        if (need > sprNeed || need < sprNeed * .45f) sprNeed = need
        P.ensureSprite(min(2048, sprNeed))
        P.render()
        P.projectBox(origin, sprOut)
        val cu = cu0 - sprOut[0] * boxHalf; val cv = cv0 - sprOut[1] * boxHalf
        bodyU = cu; bodyV = cv; bodyR = .55f * kBody

        P.beginFx()
        // shafts of light from far above, swaying, very faint
        for (i in 0 until 3) {
            val x = (-1.1f + i * 1.1f + .25f * sin(time * .07f + i * 2.1f)) * halfW
            val a = (.05f + .02f * sin(time * .21f + i)) * (1f + 1.2f * pulse)
            P.param(0f); P.quad(13f, x, halfH * .85f, halfW * .22f, halfH * 1.3f, .12f * sin(time * .05f + i), .25f, .5f, .9f, a)
        }
        // marine snow, far motes first
        for (m in snow) if (m.z < pz && proj(m.x, m.y, m.z)) { val r = .008f * m.s * S / pr[2]; P.quad(13f, pr[0], pr[1], r * 2.2f, r * 2.2f, 0f, .55f, .75f, 1f, .2f * (1f - min(1f, (D - m.z) / 8f) * .6f)) }
        // his lamp's beam goes out ahead of him
        lampBeam(P, cu, cv, boxHalf, kBody, pulse)
        // him
        P.sprite(cu, cv, boxHalf, -bank, 1f)
        // the lamp itself
        if (lampOn) { P.quad(13f, lamp[0], lamp[1], kBody * .12f, kBody * .12f, 0f, 1f, .95f, .8f, .7f + .3f * pulse); P.quad(13f, lamp[0], lamp[1], kBody * .03f, kBody * .03f, 0f, 1f, 1f, 1f, .9f) }
        // bubbles and the near snow
        for (b in bubbles) if (proj(b.x, b.y, b.z)) { val r = .012f * b.s * S / pr[2]; val a = min(1f, b.life / 1.5f) * .55f
            P.quad(13f, pr[0], pr[1], r * 2.4f, r * 2.4f, 0f, .55f, .85f, 1f, a * .5f); P.quad(13f, pr[0] - r * .3f, pr[1] + r * .3f, r * .5f, r * .5f, 0f, 1f, 1f, 1f, a) }
        for (m in snow) if (m.z >= pz && proj(m.x, m.y, m.z)) { val r = .008f * m.s * S / pr[2]; P.quad(13f, pr[0], pr[1], r * 2.2f, r * 2.2f, 0f, .55f, .75f, 1f, .28f) }
        P.endFx()
    }

    private var lampOn = false
    /** The helmet lamp: a glow at the front of his helmet and a long soft beam in the direction he faces. */
    private fun lampBeam(P: Pet3D, cu: Float, cv: Float, boxHalf: Float, kBody: Float, pulse: Float) {
        lampOn = false
        val hb = 5   // mixamorig:Head among the kept bones (Hips, Spine, Spine1, Spine2, Neck, Head, ...)
        if (P.nBones <= hb) return
        val M = P.pose; val o = hb * 12
        // a point on the front of the helmet, as posed (rest head is about .85 up in a 1-unit body)
        val rx = 0f; val ry = -.11f; val rz = .93f
        lamp[0] = M[o] * rx + M[o + 1] * ry + M[o + 2] * rz + M[o + 3]
        lamp[1] = M[o + 4] * rx + M[o + 5] * ry + M[o + 6] * rz + M[o + 7]
        lamp[2] = M[o + 8] * rx + M[o + 9] * ry + M[o + 10] * rz + M[o + 11]
        // the head's forward (-y) direction in the model, before the sprite turns it
        val fx = -M[o + 1]; val fy = -M[o + 5]; val fz = -M[o + 9]
        // positions on the sprite, turned with it (the sprite is drawn rolled by -bank about its centre)
        val rc = cos(-bank); val rs = sin(-bank)
        P.projectBox(lamp, sprOut)
        var dx = sprOut[0] * boxHalf; var dy = sprOut[1] * boxHalf
        val lu = cu + rc * dx - rs * dy; val lv = cv + rs * dx + rc * dy
        lamp[0] += fx * .5f; lamp[1] += fy * .5f; lamp[2] += fz * .5f
        P.projectBox(lamp, sprOut)
        dx = sprOut[0] * boxHalf; dy = sprOut[1] * boxHalf
        val au = cu + rc * dx - rs * dy; val av = cv + rs * dx + rc * dy
        val du = au - lu; val dv = av - lv; val len = hypot(du, dv)
        lamp[0] = lu; lamp[1] = lv
        // pointing at you or away: no beam to draw, just the lamp (or nothing, from behind)
        val facingYou = cos(P.yaw)
        lampOn = facingYou > -.2f
        if (len < kBody * .08f) return
        val ang = atan2(dv, du); val L = kBody * 1.6f * (.6f + .4f * min(1f, len / (kBody * .4f)))
        val a = (.11f + .06f * pulse) * min(1f, len / (kBody * .25f))
        P.param(0f)
        P.quad(13f, lu + cos(ang) * L * .5f, lv + sin(ang) * L * .5f, L * .55f, kBody * .16f, ang, .7f, .85f, 1f, a)
        P.quad(13f, lu + cos(ang) * L * .25f, lv + sin(ang) * L * .25f, L * .3f, kBody * .07f, ang, .85f, .95f, 1f, a * 1.3f)
    }

    private fun wrap(a: Float): Float { var x = a; val tau = (2 * PI).toFloat(); while (x > PI) x -= tau; while (x < -PI) x += tau; return x }
    private fun rnd(a: Float, b: Float) = a + Random.nextFloat() * (b - a)
}
