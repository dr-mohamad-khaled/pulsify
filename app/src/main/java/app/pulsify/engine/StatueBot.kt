package app.pulsify.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Nimbus Bot: an egg-shaped robot with a black glass visor. Its face is not in the texture: the eyes
 * and mouth are dots drawn by the statue shader from [face], so they can blink, look and talk.
 *
 * Bones (conv/glb2sta2.py --bot): 0 body (pivot at the bottom, so it rocks like a roly-poly toy),
 * 1-11 the arm on -x: shoulder, elbow, hand (pivot at the wrist), then four fingers of two joints each
 * (three fingers back to front, then the thumb); 12-22 the arm on +x. Every vertex rides exactly one
 * part (rigid weights), so nothing bends inside the shell, the face or the metal of the arms.
 *
 * Every joint eases towards a target (never a jump), so touches, robot acts and the dance blend.
 * The model has a second visor on its back: the body is never allowed more than [MAX_OFF] away from
 * the camera, so the back can never come into view.
 */
class StatueBot : StatueRig {
    override var bones = 0; private set
    private var parent = IntArray(0)
    private var head = FloatArray(0)
    override var mats = FloatArray(0); private set
    private var rot = FloatArray(0)
    private var world = arrayOf<FloatArray>()

    /** For the shader: eyes (look x, look y, open 0..1, happy 0..1), mouth (open, smile, glow, unused). */
    val face = FloatArray(8)

    private var t = 0f
    private var bass = 0f; private var mid = 0f; private var midT = 0f
    private val rnd = java.util.Random(11)
    private fun r(a: Float, b: Float) = a + rnd.nextFloat() * (b - a)

    // body: yaw follows the camera plus a turn to the finger; tilt is a damped spring (roly-poly)
    private var restAz = 0f
    private var yaw = Float.NaN; private var vYaw = 0f
    private var tiltX = 0f; private var tiltZ = 0f; private var vTiltX = 0f; private var vTiltZ = 0f
    private var hop = -1f
    private var dy = 0f; private var bodyRoll = 0f; private var bodyPitch = 0f

    // touch
    private var touching = false; private var touchX = 0f; private var touchY = 0f; private var heldFor = 0f
    private var lookX = 0f; private var lookY = 0f
    private var turn = 0f; private var lean = 0f
    private var reachSide = 1                // which arm points at the finger (switches with a margin)

    // face
    private var blinkT = -1f; private var nextBlink = 2f; private var doubleBlink = false
    private var glanceX = 0f; private var glanceY = 0f; private var nextGlance = 2.5f
    private var happy = 0f; private var happyHold = 0f
    private var mouthOpen = 0f

    // idle acts: robot things
    private enum class Act { NONE, HELLO, SCAN, WRIST, CHAT, CHECK, NOD }
    private var act = Act.NONE; private var actT = 0f; private var actLen = 0f; private var nextAct = 3f
    private var actSide = 1

    // the dance: beats found on the bass, a new move every 8 beats
    private var beatLevel = 0f; private var beatArmed = true
    private var beats = 0; private var beatT = 1f; private var beatGap = 0.55f; private var lastBeat = -9f
    private var groove = 0f
    private var move = 0

    // the arms, per side: 0 out, 1 fwd, 2 elbow, 3 wrist flex, 4 wrist twist, 5 wrist side, 6 grip, 7 point, 8 spread
    private val P = 9
    private val tgt = Array(2) { FloatArray(P) }
    private val cur = Array(2) { FloatArray(P) }
    private val rate = Array(2) { FloatArray(P) { 8f } }

    override fun setRig(par: IntArray, heads: FloatArray) {
        bones = par.size; parent = par; head = heads
        mats = FloatArray(bones * 12); rot = FloatArray(bones * 3)
        world = Array(bones) { FloatArray(12) }
        yaw = Float.NaN
        for (k in 0..1) { java.util.Arrays.fill(cur[k], 0f); cur[k][2] = 0.12f; cur[k][6] = 0.35f }
        act = Act.HELLO; actT = 0f; actLen = 2.4f; actSide = 1
    }

    override fun clear() { bones = 0 }

    override fun kick(dir: Float) {
        if (bones == 0) return
        // pushed by the swipe: it rocks and its eyes chase the new view. No wave: it waves only when you wake it.
        vTiltZ += dir * 1.4f; vTiltX -= 0.4f
        glanceX = dir; glanceY = 0f; nextGlance = 0.7f
    }

    /** The screen woke up: a little hop and a hello. */
    fun wake() {
        if (bones == 0) return
        hop = 0f; act = Act.HELLO; actT = 0f; actLen = 2.4f; happyHold = 1.2f; actSide = 1
    }

    override fun rest(az: Float) { restAz = az }

    override fun touch(x: Float, y: Float, down: Boolean) {
        if (down && !touching) { heldFor = 0f; blinkT = 0f; vTiltX -= 0.2f; if (act != Act.HELLO) act = Act.NONE }
        touching = down; if (down) { touchX = x; touchY = y }
    }

    /** The music's mids (0..1, 0 in silence): the mouth sings with them. */
    fun music(m: Float, beat: Float, bpm: Float, on: Boolean) { midT = m; beatIn = beat; bpmIn = bpm; playing = on }
    private var lastReal = -9f; private var beatIn = 0f; private var bpmIn = 0f; private var playing = false

    override fun update(dt: Float, time: Float, musicBass: Float) {
        t = time
        bass += (musicBass - bass) * min(1f, dt * 14f)
        mid += (midT - mid) * min(1f, dt * 14f)
        if (bones == 0) return
        if (yaw.isNaN()) yaw = restAz
        if (touching) heldFor += dt

        // ---- beats ----
        // beats: the engine's beat pulse (the bass alone often never gets loud enough on real songs)
        beatLevel = max(beatIn, musicBass * 0.8f)
        val musicOn = playing || bass + mid > 0.08f
        if (musicOn && beatArmed && beatLevel > 0.55f && t - lastBeat > 0.25f) {
            beatArmed = false
            if (t - lastBeat < 1.2f) beatGap += ((t - lastBeat) - beatGap) * 0.3f
            lastBeat = t; lastReal = t; beatT = 0f; beats++
            if (beats % 8 == 0) move = (move + 1 + rnd.nextInt(2)) % 3
        }
        if (beatLevel < 0.3f) beatArmed = true
        beatT += dt / beatGap.coerceIn(0.3f, 0.9f)
        // keeps grooving between beats; with music on but no beat found yet, it still dances at the song's tempo
        run { val gap = if (bpmIn in 60f..200f) 60f / bpmIn else 0.5f
            if (musicOn && t - lastReal > 3f && t - lastBeat > gap) { lastBeat = t; beatT = 0f; beats++; if (beats % 8 == 0) move = (move + 1) % 3 } }
        groove += ((if (musicOn && t - lastBeat < 1.5f) 1f else 0f) - groove) * min(1f, dt * 2.5f)

        // ---- gaze ----
        nextGlance -= dt
        if (nextGlance <= 0f) {
            val away = rnd.nextFloat() < 0.4f
            glanceX = if (away) r(-0.9f, 0.9f) else r(-0.12f, 0.12f); glanceY = if (away) r(-0.5f, 0.6f) else r(-0.1f, 0.1f)
            nextGlance = if (away) r(0.6f, 1.4f) else r(1.5f, 3.5f)
        }
        var wantX = if (touching) (touchX * 3f).coerceIn(-1f, 1f) else glanceX
        var wantY = if (touching) (-touchY * 2.8f).coerceIn(-1f, 1f) else glanceY
        val u = if (act != Act.NONE) (actT / actLen).coerceIn(0f, 1f) else 0f
        if (!touching) when (act) {
            Act.SCAN -> { wantX = sin(u * 2f * PI.toFloat()) * 0.95f; wantY = 0.1f }
            Act.WRIST, Act.CHECK -> { wantX = if (actSide > 0) 0.9f else -0.9f; wantY = -0.75f }   // looks at its own hand
            else -> {}
        }
        val ke = 1f - exp(-(if (touching) 16f else 12f) * dt)
        lookX += (wantX - lookX) * ke; lookY += (wantY - lookY) * ke

        // the body turns after the eyes, towards the finger, and leans with it
        val turnTo = if (touching) (touchX * 1.2f).coerceIn(-0.5f, 0.5f) else if (act == Act.SCAN) sin(u * 2f * PI.toFloat()) * 0.25f else glanceX * 0.08f
        val leanTo = if (touching) (touchY * 0.3f).coerceIn(-0.12f, 0.12f) else 0f
        val kb = 1f - exp(-4f * dt)
        turn += (turnTo - turn) * kb; lean += (leanTo - lean) * kb
        run {
            val w = 7f; val d = StatueCrow.wrap(restAz + turn - yaw)
            vYaw += (w * w * d - 2f * w * vYaw) * dt; yaw += vYaw * dt
        }
        run {
            val w = 9f; val z = 0.28f
            vTiltX += (-w * w * (tiltX - lean) - 2f * z * w * vTiltX) * dt; tiltX += vTiltX * dt
            vTiltZ += (-w * w * tiltZ - 2f * z * w * vTiltZ) * dt; tiltZ += vTiltZ * dt
            tiltX = tiltX.coerceIn(-0.3f, 0.3f); tiltZ = tiltZ.coerceIn(-0.3f, 0.3f)
        }
        if (hop >= 0f) { hop += dt / 0.55f; if (hop >= 1f) { hop = -1f; vTiltX += 0.5f } }

        // ---- blinks ----
        if (blinkT >= 0f) {
            blinkT += dt / 0.16f
            if (blinkT >= 1f) { blinkT = -1f; if (doubleBlink) { doubleBlink = false; nextBlink = 0.12f } }
        } else {
            nextBlink -= dt
            if (nextBlink <= 0f) { blinkT = 0f; doubleBlink = rnd.nextFloat() < 0.25f; nextBlink = r(2.2f, 5f) }
        }

        // ---- idle acts (none while dancing or touched) ----
        if (act != Act.NONE) {
            actT += dt
            if (actT >= actLen) { act = Act.NONE; nextAct = r(4f, 8f) }
        } else if (!touching && groove < 0.2f) {
            nextAct -= dt
            if (nextAct <= 0f) {
                act = when (rnd.nextInt(10)) { 0, 1, 2 -> Act.SCAN; 3, 4 -> Act.WRIST; 5, 6 -> Act.CHAT; 7, 8 -> Act.CHECK; else -> Act.NOD }
                actT = 0f; actSide = if (rnd.nextBoolean()) 1 else -1
                actLen = when (act) { Act.SCAN -> 2.6f; Act.WRIST -> 2.4f; Act.CHAT -> 1.9f; Act.CHECK -> 2.2f; Act.NOD -> 1.2f; else -> 2f }
            }
        }

        arms(dt, u)

        // ---- the face ----
        happyHold = max(0f, happyHold - dt)
        val wantHappy = if (happyHold > 0f || act == Act.HELLO || (groove > 0.6f && (beats / 4) % 2 == 1)) 1f else 0f
        happy += (wantHappy - happy) * min(1f, dt * 9f)
        val chat = if (act == Act.CHAT) env(u) * (0.5f + 0.5f * sin(u * 31f)).let { it * it } else 0f
        val sing = if (musicOn) (mid * 1.6f).coerceIn(0f, 1f) else 0f
        val wantMouth = max(chat * 0.8f, max(sing, if (touching && heldFor < 0.35f) 0.5f else 0f))
        mouthOpen += (wantMouth - mouthOpen) * min(1f, dt * 20f)
        val blink = if (blinkT >= 0f) sin(PI.toFloat() * blinkT) else 0f
        val scanSquint = if (act == Act.SCAN) 0.35f * env(u) else 0f
        face[0] = lookX; face[1] = lookY
        face[2] = (1f - blink) * (1f - 0.25f * happy) * (1f - scanSquint)
        face[3] = happy
        face[4] = mouthOpen
        face[5] = 1f - 0.4f * mouthOpen
        face[6] = 1f + 0.6f * bass
        face[7] = 0f
    }

    /** Sets the arm targets for this frame and eases the arms towards them. */
    private fun arms(dt: Float, u: Float) {
        val e = env(u)
        val sw = sin(t * 1.7f + 0.6f)
        for (k in 0..1) {
            val a = tgt[k]
            a[0] = 0.06f + 0.025f * (if (k == 0) sw else -sw); a[1] = 0f; a[2] = 0.14f
            a[3] = 0.04f * sin(t * 0.9f + k * 1.3f); a[4] = 0f; a[5] = 0f
            a[6] = 0.38f + 0.05f * sin(t * 0.7f + k * 2f); a[7] = 0f; a[8] = 0f
            java.util.Arrays.fill(rate[k], 7f)
        }
        dy = 0.016f * sin(t * 1.7f); bodyRoll = 0.022f * sin(t * 0.83f); bodyPitch = 0.018f * sin(t * 1.1f)

        when (act) {
            Act.HELLO -> {
                // one arm up, an open hand, a wave from the wrist (only when the screen wakes)
                val k = if (actSide > 0) 1 else 0; val a = tgt[k]
                val wv = sin(u * 2f * PI.toFloat() * 3f) * e
                a[0] += 1.9f * e; a[2] += 0.7f * e; a[1] -= 0.25f * e
                a[4] += 1.1f * e; a[5] += 0.5f * wv; a[6] = a[6] * (1f - e) + 0.02f * e; a[8] = e
                rate[k][5] = 20f
                dy += 0.015f * e * sin(u * 12f)
            }
            Act.SCAN -> {
                // a scan: eyes narrow and sweep, the body turns with them, a hand comes up to the side of the visor
                val k = if (actSide > 0) 1 else 0; val a = tgt[k]
                a[0] += 0.35f * e; a[1] -= 0.45f * e; a[2] += 1.2f * e; a[3] -= 0.5f * e; a[6] = a[6] + (0.15f - a[6]) * e; a[8] = 0.5f * e
            }
            Act.WRIST -> {
                // a robot wrist: the forearm comes up in front, the hand spins all the way round, then the fingers flex
                val k = if (actSide > 0) 1 else 0; val a = tgt[k]
                a[1] -= 0.75f * e; a[2] += 1.35f * e; a[0] += 0.15f * e
                a[4] = smooth((u - 0.2f) / 0.45f) * 2f * PI.toFloat(); rate[k][4] = 30f
                val flex = if (u > 0.68f) abs(sin((u - 0.68f) / 0.25f * PI.toFloat() * 3f)) else 0f
                a[6] = a[6] + (flex * 0.9f - a[6]) * e; a[8] = (1f - flex) * 0.6f * e
            }
            Act.CHECK -> {
                // checks a hand: lifts it, palm up, palm down, a fist, open again
                val k = if (actSide > 0) 1 else 0; val a = tgt[k]
                a[1] -= 0.6f * e; a[2] += 1.1f * e; a[0] += 0.2f * e
                a[4] = (if (u < 0.5f) 1.4f else -0.4f) * e; a[3] = 0.4f * e * sin(u * 6f)
                val fist = u in 0.45f..0.7f
                a[6] = a[6] + ((if (fist) 1f else 0.1f) - a[6]) * e
                a[8] = if (fist) 0f else 0.7f * e
                rate[k][4] = 6f
            }
            Act.CHAT -> {
                for (k in 0..1) {
                    val a = tgt[k]; val ph = u * 13f + k * 1.7f
                    a[2] += (0.6f + 0.25f * sin(ph)) * e; a[1] -= 0.2f * e
                    a[4] += 0.7f * e * sin(ph * 0.5f); a[3] += 0.3f * e * sin(ph)
                    a[6] += (0.25f + 0.3f * sin(ph * 0.8f) - a[6]) * e
                }
            }
            Act.NOD -> { bodyPitch += 0.12f * e * sin(u * 2f * PI.toFloat() * 2f).coerceAtLeast(0f) }
            Act.NONE -> {}
        }

        // ---- the dance ----
        if (groove > 0.01f) {
            val g = groove
            val bt = beatT.coerceIn(0f, 2f)
            val hit = exp(-bt * 5f)                         // a punch on each beat
            val side = if (beats % 2 == 0) 1f else -1f
            dy += g * (0.05f * hit - 0.015f)
            bodyRoll += g * 0.07f * side * smooth(min(1f, bt * 3f))
            bodyPitch += g * 0.05f * hit
            when (move) {
                0 -> for (k in 0..1) {
                    // the robot: elbows bent, forearms pump up and down in turn, wrists snap
                    val a = tgt[k]; val mine = (k == 0) == (side > 0)
                    a[1] = -0.35f * g; a[0] = 0.15f * g
                    a[2] = a[2] + ((if (mine) 1.9f else 1.2f) - a[2]) * g
                    a[3] = (if (mine) -0.5f else 0.2f) * g; a[6] = a[6] + (0.85f - a[6]) * g
                    rate[k][2] = 18f; rate[k][3] = 22f
                }
                1 -> for (k in 0..1) {
                    // arms out a little, wrists rolling with the beat, open hands
                    val a = tgt[k]; val ph = (beats + bt) * PI.toFloat()
                    a[0] = a[0] + (0.75f + 0.2f * sin(ph + k * PI.toFloat()) - a[0]) * g
                    a[2] = a[2] + (0.5f - a[2]) * g; a[4] = 1.1f * g * sin(ph * 0.5f + k)
                    a[6] = a[6] * (1f - g) + 0.05f * g; a[8] = g
                    rate[k][0] = 12f; rate[k][4] = 14f
                }
                else -> for (k in 0..1) {
                    // a punch forward on the beat, one arm then the other
                    val a = tgt[k]; val mine = (k == 0) == (side > 0)
                    val p = if (mine) hit else 0f
                    a[1] = -(0.5f + 0.9f * p) * g; a[2] = a[2] + ((1.6f - 1.4f * p) - a[2]) * g
                    a[6] = a[6] + (1f - a[6]) * g; a[0] = 0.1f * g
                    rate[k][1] = 24f; rate[k][2] = 24f
                }
            }
        }

        // ---- touched: one arm points at the finger, easing in; the other hand curls, curious ----
        if (touching) {
            if (touchX > 0.08f) reachSide = 1 else if (touchX < -0.08f) reachSide = 0
            val k = reachSide; val a = tgt[k]; val o = tgt[1 - k]
            val reach = smooth(heldFor / 0.6f)
            val up = (-touchY).coerceIn(-0.45f, 0.45f)           // -0.45 bottom .. 0.45 top
            val side = abs(touchX).coerceIn(0f, 0.5f)
            a[0] += (0.35f + 0.9f * side + 0.6f * up) * reach
            a[1] -= (0.55f + 0.6f * up) * reach
            a[2] = a[2] * (1f - reach) + 0.25f * reach
            a[3] -= 0.2f * reach; a[7] = reach
            for (j in 0 until P) rate[k][j] = 5f              // the reach eases in, it never jumps
            o[2] += 0.3f; o[1] -= 0.12f; o[6] = max(o[6], 0.55f)
        }

        // a full wrist spin ends where it started: drop the extra turn so it never unwinds backwards
        if (act != Act.WRIST) for (k in 0..1) cur[k][4] = StatueCrow.wrap(cur[k][4])
        for (k in 0..1) for (j in 0 until P) {
            val kk = 1f - exp(-rate[k][j] * dt)
            cur[k][j] += (tgt[k][j] - cur[k][j]) * kk
        }
    }

    private fun setRot(i: Int, x: Float, y: Float, z: Float) { if (i < bones) { rot[i * 3] += x; rot[i * 3 + 1] += y; rot[i * 3 + 2] += z } }

    override fun pose(camAz: Float) {
        if (bones == 0) return
        java.util.Arrays.fill(rot, 0f)
        // the back must never face the camera: clamp the body to within MAX_OFF of where the camera is now
        val off = StatueCrow.wrap(yaw - camAz)
        val by = camAz + off.coerceIn(-MAX_OFF, MAX_OFF)
        val hopY = if (hop >= 0f) 4f * hop * (1f - hop) else 0f
        val lift = dy + 0.16f * hopY + 0.03f * bass
        setRot(0, tiltX + bodyPitch, by, tiltZ + bodyRoll)

        // -x arm (bones 1..11): out is a negative roll, the hand curls towards +x; the +x arm (12..22) mirrors it
        for (k in 0..1) {
            val c = cur[k]
            val sgn = if (k == 0) -1f else 1f
            val b = if (k == 0) 1 else 12
            setRot(b, c[1], 0f, sgn * c[0])
            setRot(b + 1, -c[2], 0f, 0f)
            setRot(b + 2, c[5], sgn * -c[4], -sgn * c[3])
            for (f in 0..3) {
                var g = (c[6] + 0.05f * f * sin(t * 2.1f + f)).coerceIn(0f, 1.05f)
                if (c[7] > 0f) g = if (f == 2) g * (1f - c[7]) else g + (1f - g) * c[7]
                val fan = c[8] * (f - 1.2f) * 0.12f
                val base = b + 3 + f * 2
                if (f < 3) { setRot(base, fan, 0f, -sgn * 1.0f * g); setRot(base + 1, 0f, 0f, -sgn * 1.15f * g) }
                else { setRot(base, 0.35f * g - 0.2f * c[8], 0f, -sgn * 0.6f * g); setRot(base + 1, 0f, 0f, -sgn * 0.7f * g) }
            }
        }

        // compose: M_i = M_parent * T(h) R T(-h)
        val L = FloatArray(12)
        for (i in 0 until bones) {
            val rx = rot[i * 3]; val ry = rot[i * 3 + 1]; val rz = rot[i * 3 + 2]
            val cx = cos(rx); val sx = sin(rx); val cy = cos(ry); val sy = sin(ry); val cz = cos(rz); val sz = sin(rz)
            val r0: Float; val r1: Float; val r2: Float; val r3: Float; val r4: Float; val r5: Float; val r6: Float; val r7: Float; val r8: Float
            if (i == 0) {
                // Ry(yaw) * Rx(pitch) * Rz(roll): yaw about the world up, then tilt about the body's own axes
                val a0 = cz; val a1 = -sz; val a3 = cx * sz; val a4 = cx * cz; val a5 = -sx; val a6 = sx * sz; val a7 = sx * cz; val a8 = cx
                r0 = cy * a0 + sy * a6; r1 = cy * a1 + sy * a7; r2 = sy * a8
                r3 = a3; r4 = a4; r5 = a5
                r6 = -sy * a0 + cy * a6; r7 = -sy * a1 + cy * a7; r8 = cy * a8
            } else {
                // joints: Rz * Rx * Ry, so a twist (y, along the hanging arm) turns the part on its own axis first
                val m3 = sx * sy; val m4 = cx; val m5 = -sx * cy
                r0 = cz * cy - sz * m3; r1 = -sz * m4; r2 = cz * sy - sz * m5
                r3 = sz * cy + cz * m3; r4 = cz * m4; r5 = sz * sy + cz * m5
                r6 = -cx * sy; r7 = sx; r8 = cx * cy
            }
            val hx = head[i * 3]; val hy = head[i * 3 + 1]; val hz = head[i * 3 + 2]
            L[0] = r0; L[1] = r1; L[2] = r2; L[3] = hx - (r0 * hx + r1 * hy + r2 * hz)
            L[4] = r3; L[5] = r4; L[6] = r5; L[7] = hy - (r3 * hx + r4 * hy + r5 * hz) + (if (i == 0) lift else 0f)
            L[8] = r6; L[9] = r7; L[10] = r8; L[11] = hz - (r6 * hx + r7 * hy + r8 * hz)
            val p = parent[i]
            val W = world[i]
            if (p < 0) System.arraycopy(L, 0, W, 0, 12) else mul34(world[p], L, W)
            System.arraycopy(W, 0, mats, i * 12, 12)
        }
    }

    private fun mul34(a: FloatArray, b: FloatArray, o: FloatArray) {
        for (r in 0 until 3) {
            val a0 = a[r * 4]; val a1 = a[r * 4 + 1]; val a2 = a[r * 4 + 2]
            o[r * 4] = a0 * b[0] + a1 * b[4] + a2 * b[8]
            o[r * 4 + 1] = a0 * b[1] + a1 * b[5] + a2 * b[9]
            o[r * 4 + 2] = a0 * b[2] + a1 * b[6] + a2 * b[10]
            o[r * 4 + 3] = a0 * b[3] + a1 * b[7] + a2 * b[11] + a[r * 4 + 3]
        }
    }

    companion object {
        /** Furthest the body may turn away from the camera (radians, ~48°): the back visor stays hidden. */
        const val MAX_OFF = 0.84f
        private fun smooth(x: Float): Float { val c = x.coerceIn(0f, 1f); return c * c * (3f - 2f * c) }
        /** Ease in over the first 15%, out over the last 18%. */
        private fun env(u: Float) = smooth(u / 0.15f) * smooth((1f - u) / 0.18f)
    }
}
