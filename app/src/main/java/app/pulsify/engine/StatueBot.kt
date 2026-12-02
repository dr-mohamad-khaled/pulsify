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
 * The model has a second visor on its back. The body always turns to the camera and is never allowed
 * more than [MAX_OFF] away from it, so the back can never come into view.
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

    // body: yaw follows the camera, plus a turn towards the finger; tilt is a damped spring (roly-poly)
    private var restAz = 0f
    private var yaw = Float.NaN; private var vYaw = 0f
    private var tiltX = 0f; private var tiltZ = 0f; private var vTiltX = 0f; private var vTiltZ = 0f
    private var hop = -1f
    private var camAzNow = 0f

    // touch
    private var touching = false; private var touchX = 0f; private var touchY = 0f; private var heldFor = 0f
    private var lookX = 0f; private var lookY = 0f
    private var turnTo = 0f; private var leanTo = 0f; private var turn = 0f; private var lean = 0f

    // face state
    private var blinkT = -1f; private var nextBlink = 2f; private var doubleBlink = false
    private var glanceX = 0f; private var glanceY = 0f; private var nextGlance = 2.5f
    private var happy = 0f; private var happyHold = 0f
    private var mouthOpen = 0f

    // idle acts
    private enum class Act { NONE, WAVE, HELLO, STRETCH, CHAT, PEEK }
    private var act = Act.NONE; private var actT = 0f; private var actLen = 0f; private var nextAct = 3f
    private var waveSide = 1f

    override fun setRig(par: IntArray, heads: FloatArray) {
        bones = par.size; parent = par; head = heads
        mats = FloatArray(bones * 12); rot = FloatArray(bones * 3)
        world = Array(bones) { FloatArray(12) }
        yaw = Float.NaN
        // it says hello when it first appears
        act = Act.HELLO; actT = 0f; actLen = 2.6f; waveSide = 1f
    }

    override fun clear() { bones = 0 }

    override fun kick(dir: Float) {
        if (bones == 0) return
        // pushed by the swipe: it rocks the other way and its eyes chase the new camera
        vTiltZ += dir * 1.6f; vTiltX -= 0.5f
        glanceX = dir; glanceY = 0f; nextGlance = 0.7f
        if (act == Act.NONE && rnd.nextFloat() < 0.35f) { act = Act.HELLO; actT = 0f; actLen = 2.2f; waveSide = if (dir > 0f) 1f else -1f }
    }

    /** The screen woke up: a little hop and a hello. */
    fun wake() {
        if (bones == 0) return
        hop = 0f; act = Act.HELLO; actT = 0f; actLen = 2.4f; happyHold = 1.2f
    }

    override fun rest(az: Float) { restAz = az }

    override fun touch(x: Float, y: Float, down: Boolean) {
        if (down && !touching) { heldFor = 0f; blinkT = 0f; vTiltX -= 0.25f }   // a blink of surprise when you touch it
        touching = down; if (down) { touchX = x; touchY = y }
    }

    /** The music's mids (0..1, 0 in silence): the mouth sings with them. */
    fun music(m: Float) { midT = m }

    override fun update(dt: Float, time: Float, musicBass: Float) {
        t = time
        bass += (musicBass - bass) * min(1f, dt * 14f)
        mid += (midT - mid) * min(1f, dt * 14f)
        if (bones == 0) return
        if (yaw.isNaN()) yaw = restAz
        if (touching) heldFor += dt

        // ---- where it looks: the finger, else small glances, else you ----
        nextGlance -= dt
        if (nextGlance <= 0f) {
            val away = rnd.nextFloat() < 0.4f
            glanceX = if (away) r(-0.9f, 0.9f) else r(-0.12f, 0.12f); glanceY = if (away) r(-0.5f, 0.6f) else r(-0.1f, 0.1f)
            nextGlance = if (away) r(0.6f, 1.4f) else r(1.5f, 3.5f)
        }
        val wantX = if (touching) (touchX * 3f).coerceIn(-1f, 1f) else glanceX
        val wantY = if (touching) (-touchY * 2.8f).coerceIn(-1f, 1f) else glanceY
        val ke = 1f - exp(-(if (touching) 18f else 14f) * dt)    // eyes are quick
        lookX += (wantX - lookX) * ke; lookY += (wantY - lookY) * ke

        // the body turns after the eyes, a bit slower, towards the finger
        turnTo = if (touching) (touchX * 1.3f).coerceIn(-0.55f, 0.55f) else glanceX * 0.08f
        leanTo = if (touching) (touchY * 0.35f).coerceIn(-0.14f, 0.14f) else 0f
        val kb = 1f - exp(-5f * dt)
        turn += (turnTo - turn) * kb; lean += (leanTo - lean) * kb

        // yaw: a critically damped spring to face the camera (plus the turn)
        run {
            val w = 7f
            val target = restAz + turn
            val d = StatueCrow.wrap(target - yaw)
            vYaw += (w * w * d - 2f * w * vYaw) * dt; yaw += vYaw * dt
        }
        // tilt: an under-damped spring (it wobbles back up like a roly-poly toy)
        run {
            val w = 9f; val z = 0.28f
            vTiltX += (-w * w * (tiltX - lean) - 2f * z * w * vTiltX) * dt; tiltX += vTiltX * dt
            vTiltZ += (-w * w * tiltZ - 2f * z * w * vTiltZ) * dt; tiltZ += vTiltZ * dt
            tiltX = tiltX.coerceIn(-0.3f, 0.3f); tiltZ = tiltZ.coerceIn(-0.3f, 0.3f)
        }
        if (hop >= 0f) { hop += dt / 0.55f; if (hop >= 1f) { hop = -1f; vTiltX += 0.6f } }

        // ---- blinks ----
        if (blinkT >= 0f) {
            blinkT += dt / 0.16f
            if (blinkT >= 1f) { blinkT = -1f; if (doubleBlink) { doubleBlink = false; nextBlink = 0.12f } }
        } else {
            nextBlink -= dt
            if (nextBlink <= 0f) { blinkT = 0f; doubleBlink = rnd.nextFloat() < 0.25f; nextBlink = r(2.2f, 5f) }
        }

        // ---- idle acts ----
        if (act != Act.NONE) {
            actT += dt
            if (actT >= actLen) { act = Act.NONE; nextAct = r(4f, 8f) }
        } else if (!touching) {
            nextAct -= dt
            if (nextAct <= 0f) {
                act = when (rnd.nextInt(8)) { 0, 1 -> Act.WAVE; 2 -> Act.STRETCH; 3, 4, 5 -> Act.CHAT; else -> Act.PEEK }
                actT = 0f; waveSide = if (rnd.nextBoolean()) 1f else -1f
                actLen = when (act) { Act.WAVE -> 2.2f; Act.STRETCH -> 2.4f; Act.CHAT -> 1.8f; Act.PEEK -> 2f; else -> 2f }
            }
        }

        // ---- the face ----
        happyHold = max(0f, happyHold - dt)
        val music = bass + mid > 0.08f
        val wantHappy = if (happyHold > 0f || act == Act.WAVE || act == Act.HELLO || (music && bass > 0.45f)) 1f else 0f
        happy += (wantHappy - happy) * min(1f, dt * 9f)
        val u = if (act != Act.NONE) actT / actLen else 0f
        val chat = if (act == Act.CHAT) env(u) * (0.5f + 0.5f * sin(u * 31f)).let { it * it } else 0f
        val sing = if (music) (mid * 1.6f).coerceIn(0f, 1f) else 0f
        val wantMouth = max(chat * 0.8f, max(sing, if (touching && heldFor < 0.35f) 0.55f else 0f))
        mouthOpen += (wantMouth - mouthOpen) * min(1f, dt * 20f)
        val blink = if (blinkT >= 0f) sin(PI.toFloat() * blinkT) else 0f
        face[0] = lookX; face[1] = lookY
        face[2] = (1f - blink) * (1f - 0.25f * happy)
        face[3] = happy
        face[4] = mouthOpen
        face[5] = 1f - 0.4f * mouthOpen
        face[6] = 1f + 0.6f * bass
        face[7] = 0f
    }

    private fun setRot(i: Int, x: Float, y: Float, z: Float) { if (i < bones) { rot[i * 3] += x; rot[i * 3 + 1] += y; rot[i * 3 + 2] += z } }

    override fun pose(camAz: Float) {
        if (bones == 0) return
        camAzNow = camAz
        java.util.Arrays.fill(rot, 0f)
        // the back must never face the camera: clamp the body to within MAX_OFF of where the camera is now
        val off = StatueCrow.wrap(yaw - camAz)
        val by = camAz + off.coerceIn(-MAX_OFF, MAX_OFF)

        // hover: a slow bob and sway; the music adds a bounce
        var dy = 0.018f * sin(t * 1.7f) + 0.04f * bass
        val hopY = if (hop >= 0f) 4f * hop * (1f - hop) else 0f
        dy += 0.16f * hopY
        setRot(0, tiltX + 0.02f * sin(t * 1.1f) - 0.05f * bass, by, tiltZ + 0.025f * sin(t * 0.83f) + 0.05f * bass * sin(t * 6.4f))

        // ---- arms: per side, shoulder roll "out", shoulder pitch "fwd" (negative = forward), elbow bend,
        // wrist (flex towards the body, twist, side bend) and the grip of the fingers (0 open .. 1 fist) ----
        val sw = sin(t * 1.7f + 0.6f)
        val out = floatArrayOf(0.05f + 0.03f * sw, 0.05f - 0.03f * sw)
        val fwd = floatArrayOf(0f, 0f)
        val elb = floatArrayOf(0.12f, 0.12f)
        val wFlex = floatArrayOf(0.05f * sin(t * 0.9f), 0.05f * sin(t * 0.9f + 1.3f))
        val wTwist = floatArrayOf(0f, 0f); val wSide = floatArrayOf(0f, 0f)
        val grip = floatArrayOf(0.35f + 0.06f * sin(t * 0.7f), 0.35f + 0.06f * sin(t * 0.7f + 2f))
        val point = floatArrayOf(0f, 0f)       // 1: the first finger straight, the rest curled in
        val spread = floatArrayOf(0f, 0f)
        if (bass > 0.05f || mid > 0.05f) {
            val g = sin(t * 7.3f) * (bass * 0.6f + mid * 0.4f)
            out[0] += 0.25f * max(0f, g) + 0.1f * bass; out[1] += 0.25f * max(0f, -g) + 0.1f * bass
            elb[0] += 0.45f * bass; elb[1] += 0.45f * bass
            wFlex[0] += 0.35f * bass; wFlex[1] += 0.35f * bass
            grip[0] = grip[0] + (0.85f - grip[0]) * bass; grip[1] = grip[1] + (0.85f - grip[1]) * bass   // little fists on the beat
        }
        val u = if (act != Act.NONE) (actT / actLen).coerceIn(0f, 1f) else 0f
        val e = env(u)
        when (act) {
            Act.WAVE, Act.HELLO -> {
                // one arm goes up, the hand opens and waves from the wrist
                val k = if (waveSide > 0f) 1 else 0
                val wv = sin(u * 2f * PI.toFloat() * (if (act == Act.HELLO) 3.5f else 2.5f)) * e
                out[k] += 2.25f * e + 0.12f * wv; elb[k] += 0.45f * e
                wTwist[k] += 1.2f * e                    // palm turns to face you
                wSide[k] += 0.55f * wv                   // the wave itself
                grip[k] += (0.02f - grip[k]) * e; spread[k] = e
                if (act == Act.HELLO) dy += 0.02f * e * sin(u * 12f)
            }
            Act.STRETCH -> { for (k in 0..1) { out[k] += 2.55f * e; elb[k] += 0.12f * e; grip[k] += (0f - grip[k]) * e; spread[k] = e; wFlex[k] -= 0.4f * e } ; dy += 0.03f * e }
            Act.PEEK -> { for (k in 0..1) { fwd[k] -= 0.55f * e; elb[k] += 1.25f * e; wFlex[k] -= 0.5f * e; grip[k] += (0.1f - grip[k]) * e; spread[k] = 0.6f * e } }
            Act.CHAT -> {
                // talks with its hands: wrists turn up and over, fingers open and close
                for (k in 0..1) {
                    val ph = u * 13f + k * 1.7f
                    elb[k] += (0.55f + 0.25f * sin(ph)) * e; fwd[k] -= 0.2f * e
                    wTwist[k] += 0.7f * e * sin(ph * 0.5f); wFlex[k] += 0.3f * e * sin(ph)
                    grip[k] += (0.25f + 0.3f * sin(ph * 0.8f) - grip[k]) * e
                }
            }
            Act.NONE -> {}
        }
        // touched: the arm on the finger's side reaches up and points at it; the other hand curls, curious
        if (touching) {
            val k = if (touchX > 0f) 1 else 0     // +x arm is on the screen's right when it faces you
            val reach = min(1f, heldFor * 4f)
            out[k] += (0.6f + 1.2f * (-touchY).coerceIn(-0.3f, 0.5f)) * reach; fwd[k] -= 0.7f * reach; elb[k] += 0.25f * reach
            wFlex[k] -= 0.3f * reach; point[k] = reach
            elb[1 - k] += 0.35f; fwd[1 - k] -= 0.15f; grip[1 - k] = max(grip[1 - k], 0.55f)
        }
        // -x arm (bones 1..11): out is a negative roll, the hand curls towards +x; the +x arm (12..22) mirrors it
        for (k in 0..1) {
            val sgn = if (k == 0) -1f else 1f
            val b = if (k == 0) 1 else 12
            setRot(b, fwd[k], 0f, sgn * out[k])
            setRot(b + 1, -elb[k], 0f, 0f)
            setRot(b + 2, wSide[k], sgn * -wTwist[k], -sgn * wFlex[k])
            // fingers: 0..2 back to front, 3 the thumb; a fist bends the base and the tip
            for (f in 0..3) {
                val stagger = 0.06f * f * sin(t * 2.1f + f)
                var g = (grip[k] + stagger).coerceIn(0f, 1.05f)
                if (point[k] > 0f) g = if (f == 2) g * (1f - point[k]) else g + (1f - g) * point[k]
                val fan = spread[k] * (f - 1.2f) * 0.12f
                val base = b + 3 + f * 2
                if (f < 3) { setRot(base, fan, 0f, -sgn * 1.0f * g); setRot(base + 1, 0f, 0f, -sgn * 1.15f * g) }
                else { setRot(base, 0.35f * g - 0.2f * spread[k], 0f, -sgn * 0.6f * g); setRot(base + 1, 0f, 0f, -sgn * 0.7f * g) }
            }
        }

        // compose: M_i = M_parent * T(h) R T(-h)
        val L = FloatArray(12)
        for (i in 0 until bones) {
            val rx = rot[i * 3]; val ry = rot[i * 3 + 1]; val rz = rot[i * 3 + 2]
            val cx = cos(rx); val sx = sin(rx); val cy = cos(ry); val sy = sin(ry); val cz = cos(rz); val sz = sin(rz)
            // the body turns (yaw) first, then rocks on its own axes; joints: Rz Ry Rx
            val r0: Float; val r1: Float; val r2: Float; val r3: Float; val r4: Float; val r5: Float; val r6: Float; val r7: Float; val r8: Float
            if (i == 0) {
                // Ry(yaw) * Rx(pitch) * Rz(roll): yaw about the world up, then tilt about the body's own axes
                val a0 = cz; val a1 = -sz; val a3 = cx * sz; val a4 = cx * cz; val a5 = -sx; val a6 = sx * sz; val a7 = sx * cz; val a8 = cx
                // Rx*Rz = [[cz,-sz,0],[cx sz, cx cz, -sx],[sx sz, sx cz, cx]]
                r0 = cy * a0 + sy * a6; r1 = cy * a1 + sy * a7; r2 = sy * a8
                r3 = a3; r4 = a4; r5 = a5
                r6 = -sy * a0 + cy * a6; r7 = -sy * a1 + cy * a7; r8 = cy * a8
            } else {
                r0 = cz * cy; r1 = cz * sy * sx - sz * cx; r2 = cz * sy * cx + sz * sx
                r3 = sz * cy; r4 = sz * sy * sx + cz * cx; r5 = sz * sy * cx - cz * sx
                r6 = -sy; r7 = cy * sx; r8 = cy * cx
            }
            val hx = head[i * 3]; val hy = head[i * 3 + 1]; val hz = head[i * 3 + 2]
            L[0] = r0; L[1] = r1; L[2] = r2; L[3] = hx - (r0 * hx + r1 * hy + r2 * hz)
            L[4] = r3; L[5] = r4; L[6] = r5; L[7] = hy - (r3 * hx + r4 * hy + r5 * hz) + (if (i == 0) dy else 0f)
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
