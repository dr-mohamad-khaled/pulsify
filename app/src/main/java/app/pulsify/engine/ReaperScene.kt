package app.pulsify.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.opengl.GLES20
import android.opengl.GLUtils
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Reaper: a tiny hooded skeleton standing alone in the dark, on a black mirror floor, staring at you.
 *
 *  - He stays in the middle of the screen and keeps looking at you (his head follows you through every move).
 *  - Waking the phone: sometimes he skips in out of the darkness to the middle.
 *  - Drag him: you lift him up and he dangles from your finger, swinging. Throw him: he flies, lands on his
 *    back, gets up furious — and then either kicks a fireball at the glass or runs at the screen and kicks it
 *    (the glass cracks).
 *  - Now and then he conjures a fireball. Take it from him with your finger: he jumps for it, and if he can't
 *    reach it he runs to the screen and kicks it angrily. Fling the fireball at him and he's knocked down.
 *  - Charging: he holds a fireball with the battery level burning in it.
 *  - Music: he dances, and his eyes, the light under him and his nods follow the beat.
 *
 * World: x right, y up, z towards the viewer; he lives at the origin. A level camera looks at him from
 * [D] away, so near things get big — the kicks and fireballs come right at the glass.
 */
class ReaperScene(private val context: Context) : Creature {
    override var listener: SceneListener? = null
    override var bottomInset = 0f
    override val busy: Boolean
        get() = st != St.IDLE || ball != Ball.NONE || fingerOn || music || decals.isNotEmpty() || sparks.isNotEmpty() || shake > 0f
    override val swipeCooldownMs: Long get() = 0L

    private val pet = Pet3D(context)
    private var meta: JSONObject? = null
    private var w = 1; private var h = 1; private var halfW = .5f; private var halfH = 1f

    // ---------------------------------------------------------------- camera (fixed, level)
    private val D = 3.6f; private val camH = .5f; private var camX = 0f
    private var S = 1f; private var shiftV = 0f
    private var shake = 0f; private var shU = 0f; private var shV = 0f
    private val zKick = 1.55f

    // ---------------------------------------------------------------- him
    private enum class St { ENTER, IDLE, HOME, KICK, CAST, KICKBALL, SLASH, DANCE, HELD, FLY, DOWN, GETUP, ANGRY, CHASE, JUMP, HIT }
    private var st = St.ENTER; private var stT = 0f
    private var px = 0f; private var py = 0f; private var pz = 0f; private var hdg = 0f
    private var vx = 0f; private var vy = 0f
    private var goX = 0f; private var goZ = 0f; private var goRun = false; private var goBack = false; private var goSpeed = 0f
    private var afterGo: St = St.IDLE
    private var anger = 0f; private var furious = false
    private var nextLife = 7f; private var lastTouch = 0f
    private var castHold = 3f; private var castFast = false
    private var kicks = 0; private var cracked = false
    private var jumps = 0; private var jumpPhase = 0; private var jumpApex = 0f; private var gotBall = false
    private var downClip = "Fall"; private var lieT = 0f
    private var peak = 0f
    private var swing = 0f; private var swingV = 0f
    // where you grabbed him: 0 the middle (both hands up), 1 his head/hood, 2/3 a hand, 4/5 a foot (upside down)
    private var grabPart = 0; private var hangEq = 0f; private var edgeHit = 0f
    private var wallHit = 0f; private var hitU = 0f; private var hitV = 0f
    private val partU = FloatArray(6); private val partV = FloatArray(6); private var hipsU = 0f; private var hipsV = 0f
    private val grabM = FloatArray(3); private val hipsM = FloatArray(3); private val hoodTop = FloatArray(3); private val headMid = FloatArray(3)
    // throws: which airborne pose, a bounce, sticking to the glass
    private var flyClip = "Fall"; private var flyT0 = 0f; private var flyT1 = .05f; private var bounced = false; private var stickT = 0f
    // get-ups: which clip, when he is up, the turn that lines the clip up with how he is lying
    private var upClip = ""; private var upStand = 0f; private var upComp0 = 0f; private var upComp1 = 0f
    // taps knock him off balance: a wobble about his feet, sideways and back/forth; enough taps and he goes down
    private var wob = 0f; private var wobV = 0f; private var tip = 0f; private var tipV = 0f; private var balance = 0f
    private var squash = 0f
    private var dim = 0f

    // clips
    private var cur: PetClip? = null; private var curT = 0f; private var rate = 1f
    private var from: PetClip? = null; private var fromT = 0f; private var fromRate = 1f; private var fade = 1f; private var fadeLen = .3f
    private val matA = FloatArray(Pet3D.MAX_BONES * 12); private val matB = FloatArray(Pet3D.MAX_BONES * 12)
    private val ctl = FloatArray(12); private val ctlB = FloatArray(12)
    private val faceStart = HashMap<String, Float>(); private val faceMean = HashMap<String, Float>(); private val faceEnd = HashMap<String, Float>()
    private val lieStart = HashMap<String, Float>(); private val lieEnd = HashMap<String, Float>(); private val standAt = HashMap<String, Float>()
    private val hipsStart = HashMap<String, FloatArray>(); private val hipsEnd = HashMap<String, FloatArray>()
    private var comp = 0f; private var danceFacing = 0f; private var liftOut = false; private var lift = 0f
    private val dances = listOf("DanceHipHop", "DanceCardio")
    private var danceIdx = 0; private var danceAt = 0f

    // head
    private var headYaw = 0f; private var headYawV = 0f; private var headPitch = 0f; private var headPitchV = 0f
    private var lookW = 1f; private var shakeHead = 0f

    // input
    private var fingerOn = false; private var fnx = .5f; private var fny = .5f; private var fingerAt = -9f
    private var downNx = 0f; private var downNy = 0f; private var downAt = 0f
    private var grabPending = false
    private var fwx = 0f; private var fwy = 0f; private var fvx = 0f; private var fvy = 0f      // the finger on his plane, and its speed

    // music, battery
    private var time = 0f
    private var music = false; private var musicOff = 0f; private var bass = 0f; private var treble = 0f; private var beatArmed = true; private var beatPulse = 0f
    private var bpmNow = 120f; private var beats = 0
    private var charging = false; private var battery = 1f
    private var demoDanceUntil = -9f; private var demoBallUntil = -9f
    private var tiltX = 0f

    // the fireball
    private enum class Ball { NONE, HAND, FLOAT, DROP, STOLEN, LOOSE, RETURN, KICKED }
    private var ball = Ball.NONE; private var ballK = 0f; private var ballT = 0f
    private val bw = FloatArray(3); private val bv = FloatArray(3)            // world position / velocity (free states)
    private val bm = FloatArray(3)                                           // model position (attached states)
    private val retFrom = FloatArray(3)
    private val trail = Array(10) { FloatArray(3) }; private var trailN = 0
    private var pctTex = 0; private var pctShown = -1

    // screen decals: cracks in the glass, scorch marks; sparks
    private class Decal(val kind: Int, val u: Float, val v: Float, val size: Float, val rot: Float, val life: Float) { var t = 0f }
    private val decals = ArrayList<Decal>()
    private class Spark(var u: Float, var v: Float, var vu: Float, var vv: Float, var life: Float, val max: Float, val s: Float, val hot: Boolean)
    private val sparks = ArrayList<Spark>()
    private var flashU = 0f; private var flashV = 0f; private var flash = 0f; private var flashR = 0f; private var flashHot = false
    private var crackTex = 0; private var scorchTex = 0

    override fun onSurfaceCreated() {
        pet.create(); cur = null; pctTex = 0; pctShown = -1; crackTex = 0; scorchTex = 0
        meta = try { JSONObject(context.assets.open("pets/reaper3.json").bufferedReader().use { it.readText() }) } catch (_: Exception) { null }
    }
    override fun onSurfaceChanged(width: Int, height: Int) {
        w = max(1, width); h = max(1, height); val m = min(w, h).toFloat(); halfW = .5f * w / m; halfH = .5f * h / m
    }
    override fun release() {
        pet.release(); cur = null
        val t = intArrayOf(pctTex, crackTex, scorchTex).filter { it != 0 }.toIntArray()
        if (t.isNotEmpty()) GLES20.glDeleteTextures(t.size, t, 0)
        pctTex = 0; pctShown = -1; crackTex = 0; scorchTex = 0; sprNeed = 0
    }

    private fun ensure() {
        if (pet.loaded == "reaper3" && cur != null) return
        pet.load("reaper3"); cur = null; from = null
        faceStart.clear(); faceMean.clear(); faceEnd.clear(); lieStart.clear(); lieEnd.clear(); standAt.clear(); hipsStart.clear(); hipsEnd.clear()
        val nb = pet.nBones
        val m = meta
        for ((n, c) in pet.clips) {
            var sx = 0f; var sy = 0f
            for (f in 0 until c.frames) { val o = f * nb * 12; val a = atan2(-c.mats[o + 1], c.mats[o + 5]); sx += sin(a); sy += cos(a); if (f == 0) faceStart[n] = a; if (f == c.frames - 1) faceEnd[n] = a }
            faceMean[n] = atan2(sx, sy)
            if (m == null) continue
            // which way he lies (hips -> head, in the model's floor plane) at the first and last frame, where the
            // hips are, and when a get-up clip has him standing
            for (f in intArrayOf(0, c.frames - 1)) {
                val o = f * nb * 12
                val hp = pivAt(c.mats, o, m.optInt("hipsBone"), vec(m, "hipsPivot")).copyOf()
                val hd = pivAt(c.mats, o, m.optInt("headBone"), vec(m, "headPivot"))
                val a = atan2(hd[0] - hp[0], hd[1] - hp[1])
                if (f == 0) { lieStart[n] = a; hipsStart[n] = hp } else { lieEnd[n] = a; hipsEnd[n] = hp }
            }
            if (n.startsWith("Up")) {
                var at = c.duration
                for (f in 0 until c.frames) { val o = f * nb * 12; val hp = pivAt(c.mats, o, m.optInt("hipsBone"), vec(m, "hipsPivot")); if (hp[2] > .27f && c.mats[o + 10] > .85f) { at = f / c.fps; break } }
                standAt[n] = at
            }
        }
        if (st == St.ENTER) enter() else play("Alert")
    }

    private fun play(n: String, r: Float = 1f, blend: Float = .3f, at: Float = 0f, force: Boolean = false, align: Int = 0) {
        val c = pet.clips[n] ?: return
        if (cur === c && !force) { rate = r; return }
        // where his hips are and which way he lies right now, in the clip's own (un-offset) space
        val m = meta
        var hx = 0f; var hy = 0f; var aNow = 0f
        if (align > 0 && m != null && cur != null) {
            val hp = piv3(pet.pose, m.optInt("hipsBone"), vec(m, "hipsPivot")); val h0 = hp[0]; val h1 = hp[1]
            val hd = piv3(pet.pose, m.optInt("headBone"), vec(m, "headPivot"))
            aNow = atan2(hd[0] - h0, hd[1] - h1); hx = h0; hy = h1
        }
        bake()
        from = cur; fromT = curT; fromRate = rate; fade = if (cur != null) 0f else 1f; fadeLen = blend
        cur = c; curT = at; rate = r
        if (align > 0 && m != null && from != null) {
            // move (and for a get-up, turn) the new clip so his body carries on from exactly where it is:
            // no jump of the hips at the switch; the scene takes the offset over when the next clip starts
            pet.sample(c, at.coerceIn(0f, c.duration), matC, ctlB)
            val np = pivAt(matC, 0, m.optInt("hipsBone"), vec(m, "hipsPivot")); val n0 = np[0]; val n1 = np[1]
            val nd = pivAt(matC, 0, m.optInt("headBone"), vec(m, "headPivot"))
            val aNew = atan2(nd[0] - n0, nd[1] - n1)
            // the offset is applied on top of the un-offset pose; the old offset was just baked, so un-apply it
            val bx = (hx - bakedX) ; val by = (hy - bakedY)
            val cb = cos(-bakedA); val sb = sin(-bakedA)
            val ux = bx * cb - by * sb; val uy = bx * sb + by * cb
            val ua = aNow + bakedA
            offA = if (align == 2) wrap(aNew - ua) else 0f
            val co = cos(offA); val so = sin(offA)
            offX = ux - (n0 * co - n1 * so); offY = uy - (n0 * so + n1 * co)
        }
    }
    // a model-space turn + shift laid over the current clip (see [play]); [bake] hands it to the scene (comp, px, pz)
    private var offA = 0f; private var offX = 0f; private var offY = 0f
    private var bakedA = 0f; private var bakedX = 0f; private var bakedY = 0f
    private val matC = FloatArray(Pet3D.MAX_BONES * 12)
    private fun bake() {
        bakedA = offA; bakedX = offX; bakedY = offY
        if (offA == 0f && offX == 0f && offY == 0f) return
        val f = facing(); val c = cos(f); val s = sin(f)
        px += offX * c - offY * s; pz += -offX * s - offY * c
        comp += offA
        offA = 0f; offX = 0f; offY = 0f
    }
    private fun applyOff(M: FloatArray) {
        if (offA == 0f && offX == 0f && offY == 0f) return
        val c = cos(offA); val s = sin(offA)
        for (b in 0 until pet.nBones) {
            val o = b * 12
            for (col in 0 until 4) { val r0 = M[o + col]; val r1 = M[o + 4 + col]; M[o + col] = c * r0 - s * r1; M[o + 4 + col] = s * r0 + c * r1 }
            M[o + 3] += offX; M[o + 7] += offY
        }
    }
    private fun restart(at: Float = 0f, blend: Float = .2f) { val c = cur ?: return; play(c.name, rate, blend, at, force = true) }
    private val clipName get() = cur?.name ?: ""
    private fun clipDone() = cur?.let { if (rate < 0f) curT <= 0f else !it.loop && curT >= it.duration - .02f } ?: true
    private fun go(s: St) { st = s; stT = 0f }

    // ---------------------------------------------------------------- projection
    private val pr = FloatArray(3)
    /** World point -> screen (u, v in [Pet3D] quad units, shake included) and depth; false behind the camera. */
    private fun proj(x: Float, y: Float, z: Float): Boolean {
        val zc = D - z; if (zc < .05f) return false
        pr[0] = (x - camX) * S / zc + shU; pr[1] = (y - camH) * S / zc + shiftV + shV; pr[2] = zc
        return true
    }
    private val un = FloatArray(2)
    /** Normalised screen point -> the world point on the plane at depth z. */
    private fun unproj(nx: Float, ny: Float, z: Float): FloatArray {
        val zc = D - z; val u = (nx - .5f) * 2f * halfW; val v = (.5f - ny) * 2f * halfH
        un[0] = u * zc / S + camX; un[1] = (v - shiftV) * zc / S + camH; return un
    }
    private fun xLimit(z: Float) = halfW * (D - z) / S - .2f
    private fun view() = atan2(camX - px, D - pz)
    private fun facing() = hdg + comp
    /** Model point (Blender, as posed) -> world, for where he stands and faces. */
    private fun m2w(b: FloatArray, out: FloatArray) {
        val f = facing(); val c = cos(f); val s = sin(f)
        out[0] = px + b[0] * c - b[1] * s; out[1] = py + b[2]; out[2] = pz - b[0] * s - b[1] * c
    }
    private fun w2m(wp: FloatArray, out: FloatArray) {
        val f = facing(); val c = cos(f); val s = sin(f)
        val dx = wp[0] - px; val dz = wp[2] - pz
        out[0] = dx * c - dz * s; out[1] = -dx * s - dz * c; out[2] = wp[1] - py
    }

    // ---------------------------------------------------------------- input
    private var bodyU = 0f; private var bodyV0 = 0f; private var bodyV1 = 0f; private var bodyHW = 0f
    private var ballU = 0f; private var ballV = 0f; private var ballR = 0f; private var ballOn = false
    private fun su(nx: Float) = (nx - .5f) * 2f * halfW
    private fun sv(ny: Float) = (.5f - ny) * 2f * halfH
    private fun onBody(nx: Float, ny: Float): Boolean {
        val u = su(nx); val v = sv(ny)
        return abs(u - bodyU) < bodyHW && v > bodyV0 && v < bodyV1
    }
    private fun onBall(nx: Float, ny: Float) = ballOn && ballK > .4f && (ball == Ball.HAND || ball == Ball.FLOAT || ball == Ball.RETURN) &&
        hypot(su(nx) - ballU, sv(ny) - ballV) < max(ballR * 2.2f, .12f)

    override fun touchDown(nx: Float, ny: Float): Boolean {
        fingerOn = true; fnx = nx; fny = ny; fingerAt = time; downNx = nx; downNy = ny; downAt = time; lastTouch = time
        val f = unproj(nx, ny, pz); fwx = f[0]; fwy = f[1]; fvx = 0f; fvy = 0f
        if (onBall(nx, ny)) { steal(); return true }
        grabPending = onBody(nx, ny) && st != St.FLY && st != St.HIT
        return true
    }
    override fun touchMove(nx: Float, ny: Float): Boolean {
        fnx = nx; fny = ny; fingerAt = time
        if (grabPending && (hypot((nx - downNx) * halfW, ny - downNy) > .025f || time - downAt > .32f)) { grabPending = false; grab() }
        return true
    }
    override fun touchUp(): Boolean {
        fingerOn = false; fingerAt = time
        grabPending = false
        if (st == St.HELD) { letGo(); return true }
        if (ball == Ball.STOLEN) { fling(); return true }
        return true
    }
    override fun tapAt(nx: Float, ny: Float): Boolean {
        if (st == St.HELD || ball == Ball.STOLEN) return true
        if (onBody(nx, ny)) {
            listener?.onBondXp(1)
            when (st) {
                St.IDLE, St.HOME, St.DANCE, St.CAST, St.SLASH, St.ANGRY, St.KICKBALL -> poke(nx, ny)
                else -> {}
            }
        }
        return true
    }
    /** A tap shoves him: he wobbles away from your finger; tap him again before he finds his feet and he falls. */
    private fun poke(nx: Float, ny: Float) {
        val side = sign(su(nx) - bodyU).let { if (it == 0f) (if (Random.nextBoolean()) 1f else -1f) else it }
        val high = sv(ny) > (bodyV0 + bodyV1) * .5f
        balance += .45f + Random.nextFloat() * .15f
        wobV += side * (2.6f + 1.6f * balance) * (if (high) 1.2f else .8f)     // hit on the right, he tips left
        tipV += (if (Random.nextBoolean()) 1f else -1f) * (1.6f + 1.2f * balance)
        vx = -side * (.25f + .2f * balance)                                       // a stumble step
        squash = .06f; anger = max(anger, .35f + .2f * balance); shakeHead = max(shakeHead, .4f)
        if (balance > 1.05f) {
            balance = 0f
            if (ball == Ball.HAND || ball == Ball.FLOAT || ball == Ball.DROP) ball = Ball.NONE
            // which way he goes depends on where you hit him
            val clip = when { tip > .05f -> "ShotFall"; Random.nextFloat() < .5f -> "FallDown"; else -> "Fall" }
            vx = -side * .5f; anger = 1f; furious = true
            knockDown(clip, fromStand = true)
        }
    }
    override fun longPressAt(nx: Float, ny: Float): Boolean {
        if (onBody(nx, ny) || st == St.HELD) return true
        if (st == St.IDLE || st == St.HOME || st == St.DANCE) { conjure(fast = false); castHold = 7f }
        return true
    }
    override fun greet() { if (st == St.IDLE) shakeHead = .5f }
    override fun screenOn(locked: Boolean) {
        if ((st == St.IDLE || st == St.HOME) && ball == Ball.NONE && (Random.nextFloat() < .65f || time < 1f)) enter()
    }
    override fun swiped(dir: Float, fast: Boolean) {
        lastTouch = time
        if (fast && st == St.IDLE && !music && Random.nextFloat() < .3f) runAtGlass()
    }
    override fun perform(trick: String): Boolean {
        when (trick) {
            "fireball" -> { demoBallUntil = time + 10f; if (st == St.IDLE || st == St.HOME) conjure(false) }
            "throw", "SpellCast" -> { reset(); conjure(fast = true) }
            "kick", "Kick", "come" -> { reset(); runAtGlass() }
            "Slash" -> { reset(); go(St.SLASH); play("Slash", 1.1f, .2f) }
            "dance" -> demoDanceUntil = time + 16f
            "enter" -> enter()
            "fall" -> { reset(); py = 1.3f; vx = (Random.nextFloat() - .5f) * 1.5f; vy = 0f; peak = py; bounced = false; stickT = 0f; launch(2f) }
            else -> return false
        }
        return true
    }
    private fun reset() { if (ball != Ball.NONE && ball != Ball.KICKED) ball = Ball.NONE; py = 0f; swing = 0f; swingV = 0f }

    // ---------------------------------------------------------------- actions
    private fun enter() {
        ball = Ball.NONE; px = 0f; pz = -1.8f; py = 0f; hdg = 0f; comp = 0f; swing = 0f
        go(St.ENTER); cur = null; play("Skip", 1.25f, 0f)
    }
    private fun moveTo(x: Float, z: Float, run: Boolean, then: St) {
        goX = x; goZ = z; goRun = run; afterGo = then
        // stepping back (away from you) he walks backwards, still facing you
        goBack = !run && z < pz - .2f && abs(x - px) < abs(z - pz)
        go(St.HOME)
    }
    private fun goHome() { if (hypot(px, pz) > .04f) moveTo(0f, 0f, false, St.IDLE) else { go(St.IDLE); play("Alert", 1f, .4f) } }
    private fun runAtGlass() {
        kicks = 0; furious = anger > .5f
        moveTo(px.coerceIn(-.25f, .25f), zKick, true, St.KICK)
    }
    private fun conjure(fast: Boolean) {
        castFast = fast; castHold = if (fast) .7f else 2.5f + Random.nextFloat() * 2f
        go(St.CAST); play("Cast", if (fast) 1.5f else 1f, .3f, if (fast) .5f else 0f, force = clipName != "Cast")
        if (ball == Ball.NONE) { ball = Ball.HAND; ballK = 0f; ballT = 0f }
    }
    private fun steal() {
        ball = Ball.STOLEN; ballT = 0f; listener?.onBondXp(1)
        bw[0] = fwx; bw[1] = fwy; bw[2] = pz + .15f
        anger = max(anger, .7f); jumps = 0
        if (st != St.HELD && st != St.FLY && st != St.DOWN && st != St.GETUP && st != St.HIT) { go(St.CHASE); play("Alert", 1f, .2f) }
    }
    private fun fling() {
        ball = Ball.LOOSE; ballT = 0f
        val s = hypot(fvx, fvy).coerceAtMost(7f).let { if (it < 1e-3f) 1f else it / max(1e-3f, hypot(fvx, fvy)) }
        bv[0] = fvx * s; bv[1] = fvy * s; bv[2] = 0f
    }
    private fun grab() {
        if (ball == Ball.HAND || ball == Ball.FLOAT || ball == Ball.DROP) { ball = Ball.NONE }
        // which part of him is under your finger (as he was drawn last frame)
        val u = su(downNx); val v = sv(downNy)
        var best = hypot(u - hipsU, v - hipsV) * 1.15f; grabPart = 0
        for (i in 1..5) { val d = hypot(u - partU[i], v - partV[i]); if (d < best) { best = d; grabPart = i } }
        go(St.HELD); listener?.onBondXp(1)
        if (grabPart == 0) play("Jump5", 0f, .18f, .02f, force = true) else play("Alert", .5f, .2f, force = true)
        swingV = 0f
    }
    private fun letGo() {
        vx = fvx.coerceIn(-9f, 9f); vy = fvy.coerceIn(-7f, 9f); peak = py; bounced = false; stickT = 0f; wallHit = 0f
        launch(hypot(vx, vy))
    }
    /** Airborne: one of a few flailing poses, and a spin that grows with how hard he was thrown. */
    private fun launch(speed: Float) {
        val r = Random.nextFloat()
        when {
            r < .34f -> { flyClip = "Fall"; flyT0 = 0f; flyT1 = .07f }            // arms out, tipping back
            r < .67f -> { flyClip = "Jump1"; flyT0 = .03f; flyT1 = .3f }          // flailing, arms up
            else -> { flyClip = "Jump5"; flyT0 = 0f; flyT1 = .12f }               // still reaching for your finger
        }
        go(St.FLY); play(flyClip, 0f, .2f, flyT0, force = true)
        swingV += -vx * (1f + Random.nextFloat() * .6f)
        if (speed > 4f) swingV += (if (Random.nextBoolean()) 1f else -1f) * (1.5f + Random.nextFloat() * 2.5f)   // a hard throw tumbles
    }
    /** Down he goes. [fromStand] plays the whole fall; otherwise it starts near the floor (he lands into it). */
    private fun knockDown(clip: String, fromStand: Boolean = false) {
        downClip = clip; go(St.DOWN); lieT = 0f
        val at = if (fromStand) (if (clip == "Fall") .3f else 0f) else when (clip) { "Fall" -> .32f; "ShotFall" -> .85f; "Jump1" -> .62f; "Jump5" -> .2f; "FallDown" -> .6f; "Jump2" -> 0f; else -> 0f }
        val r = when (clip) { "FallDown" -> 1.15f; "ShotFall" -> if (fromStand) 1.2f else 1.1f; else -> 1f }
        play(clip, r, if (fromStand) .25f else .22f, at, force = true, align = 1)
    }
    /** How far his head would be from where it is now, after lining [clip]'s first frame up with his hips and body. */
    private fun fitErr(clip: String): Float {
        val c = pet.clips[clip] ?: return 9f; val m = meta ?: return 9f
        val hp = piv3(pet.pose, m.optInt("hipsBone"), vec(m, "hipsPivot")); val h0 = hp[0]; val h1 = hp[1]
        val hd = piv3(pet.pose, m.optInt("headBone"), vec(m, "headPivot")); val d0 = hd[0]; val d1 = hd[1]
        pet.sample(c, 0f, matC, ctlB)
        val np = pivAt(matC, 0, m.optInt("hipsBone"), vec(m, "hipsPivot")); val n0 = np[0]; val n1 = np[1]
        val nd = pivAt(matC, 0, m.optInt("headBone"), vec(m, "headPivot")); val e0 = nd[0]; val e1 = nd[1]
        val a = wrap(atan2(e0 - n0, e1 - n1) - atan2(d0 - h0, d1 - h1)); val co = cos(a); val so = sin(a)
        val tx = h0 - (n0 * co - n1 * so); val ty = h1 - (n0 * so + n1 * co)
        return hypot(e0 * co - e1 * so + tx - d0, e0 * so + e1 * co + ty - d1)
    }
    /** Gets up the way the fall left him: off his back, off his face, or out of a crouch — a different way each time. */
    private fun startGetUp() {
        val kind = when (downClip) { "ShotFall" -> 1; "Jump5" -> 2; else -> 0 }
        val r = Random.nextFloat()
        // of the get-ups that fit how he's lying, take one whose first frame matches his body well
        // (head and hips close once lined up); the reversed fall always fits
        val cands = when (kind) { 0 -> listOf("Up7", "Up1", "Up9"); 1 -> listOf("Up5", "Up7"); else -> listOf("Up4", "Up9", "Up7") }
        val errs = cands.map { it to fitErr(it) }
        val best = errs.minOf { it.second }
        val good = errs.filter { it.second <= best + .07f }.map { it.first }
        val pick = if (kind != 2 && r < .25f) "REV" else good.random()
        go(St.GETUP)
        if (pick == "REV" || pet.clips[pick] == null) { upClip = ""; val c = cur!!; curT = c.duration; rate = -2.1f; return }
        // the get-up clip is turned and shifted so it starts from exactly how and where he lies
        upClip = pick; upStand = standAt[pick] ?: 2f
        val rate = when (pick) { "Up1" -> 2.6f; "Up5" -> 3f; else -> 1.7f }
        play(pick, rate, .45f, 0f, force = true, align = 2)
    }

    // ---------------------------------------------------------------- update
    override fun update(dt: Float, input: SceneInput) {
        ensure(); if (cur == null) return
        time += dt; stT += dt
        val a = input.audio
        val heard = a.source != app.pulsify.core.AudioFrame.Source.NONE || time < demoDanceUntil
        if (heard) { music = true; musicOff = 0f } else { musicOff += dt; if (musicOff > 1.5f) music = false }
        val demo = time < demoDanceUntil
        val beatIn = if (demo) (if (((time * 2f) % 1f) < .12f) 1f else 0f) else a.beat
        bass += ((if (music) max(a.bass, if (demo) .5f + .5f * sin(time * 12.6f) else 0f) else 0f) - bass) * min(1f, dt * 14f)
        treble += ((if (music) a.treble else 0f) - treble) * min(1f, dt * 10f)
        if (music && beatArmed && beatIn > .6f) { beatArmed = false; beatPulse = 1f; beats++ }
        if (beatIn < .3f) beatArmed = true
        beatPulse = max(0f, beatPulse - dt * 3.2f)
        bpmNow = if (a.bpm in 60f..200f) a.bpm else 120f
        charging = input.charging || time < demoBallUntil
        battery = input.battery
        tiltX += (input.tiltX.coerceIn(-1f, 1f) * .22f - tiltX) * min(1f, dt * 3f)
        camX = tiltX
        S = 2.64f * halfH
        shiftV = bottomInset * halfH * .9f + .02f

        // the finger on his plane, and how fast it moves
        if (fingerOn) {
            val f = unproj(fnx, fny, pz)
            val k = min(1f, dt * 18f)
            fvx += ((f[0] - fwx) / max(dt, 1e-3f) - fvx) * k; fvy += ((f[1] - fwy) / max(dt, 1e-3f) - fvy) * k
            fwx = f[0]; fwy = f[1]
        } else { fvx *= .8f; fvy *= .8f }

        anger = max(0f, anger - dt * (if (st == St.CHASE || st == St.ANGRY) 0f else .12f))
        shakeHead = max(0f, shakeHead - dt * 1.3f)
        squash *= exp(-dt * 9f)
        shake = max(0f, shake - dt * 2.2f)
        shU = shake * .07f * sin(time * 61f); shV = shake * .06f * cos(time * 53f)

        behave(dt)
        ballStep(dt)
        pose(dt)
        fx(dt)
    }

    private fun behave(dt: Float) {
        val view = view()
        // only a held or flying reaper is turned as a whole; standing, he comes back upright
        if (st != St.HELD && st != St.FLY && !(st == St.JUMP && jumpStyle == J_FLIP && jumpPhase == 1)) { swing = wrap(swing); swing += (0f - swing) * min(1f, dt * 5f); swingV = 0f }
        // wobble after a shove (a damped spring about his feet) and the stumble step
        wobV += (-55f * wob - 6f * wobV) * dt; wob = (wob + wobV * dt).coerceIn(-.6f, .6f)
        tipV += (-50f * tip - 6f * tipV) * dt; tip = (tip + tipV * dt).coerceIn(-.4f, .4f)
        balance = max(0f, balance - dt * .45f)
        if (st == St.IDLE || st == St.DANCE || st == St.CAST || st == St.SLASH || st == St.ANGRY) {
            px = (px + vx * dt).coerceIn(-xLimit(pz), xLimit(pz)); vx *= exp(-dt * 7f)
        }
        when (st) {
            St.ENTER -> {
                // skips in out of the darkness, straight towards you, to the middle
                hdg = view
                val sp = .31f * rate
                pz = min(0f, pz + sp * dt)
                dim = ((-.5f - pz) / 1.3f).coerceIn(0f, 1f) * .92f
                if (clipDone()) restart(.05f, .15f)
                if (pz >= 0f) { dim = 0f; go(St.IDLE); play("Alert", 1f, .45f); shakeHead = .5f; nextLife = 6f + Random.nextFloat() * 4f }
            }
            St.IDLE -> {
                hdg += wrap(view - hdg) * min(1f, dt * 4f)
                if (clipName != "Alert") play("Alert", 1f, .4f)
                if (clipDone()) restart(0f, .5f)
                if (hypot(px, pz) > .06f) { goHome(); return }
                if (music) { startDance(); return }
                if (charging && (ball == Ball.NONE || ball == Ball.HAND)) { conjure(false); return }
                if (anger > .6f && ball == Ball.NONE) { anger = .9f; go(St.ANGRY); return }
                nextLife -= dt
                if (time - lastTouch > 45f && nextLife > 3f) nextLife = 3f        // bored: comes to get your attention
                if (nextLife <= 0f && !fingerOn) {
                    nextLife = 9f + Random.nextFloat() * 8f
                    val r = Random.nextFloat()
                    when {
                        r < .32f || time - lastTouch > 45f -> { lastTouch = time; runAtGlass() }
                        r < .66f -> conjure(fast = false)
                        r < .82f -> { go(St.SLASH); play("Slash", 1f, .25f) }
                        else -> shakeHead = .8f
                    }
                }
            }
            St.HOME -> {
                val dx = goX - px; val dz = goZ - pz; val dist = hypot(dx, dz)
                val clipSp = if (goRun) .97f else .43f
                if (goBack) {
                    hdg += wrap(view - hdg) * min(1f, dt * 6f)
                    goSpeed += (clipSp * .9f * min(1f, dist / .2f + .3f) - goSpeed) * min(1f, dt * 5f)
                    play("Walk", -(goSpeed / clipSp).coerceIn(.5f, 1.1f), .25f, .5f)
                } else {
                    val want = atan2(dx, dz); val diff = wrap(want - hdg)
                    hdg += diff * min(1f, dt * (if (goRun) 10f else 6f))
                    val align = max(0f, cos(diff)).let { it * it }
                    goSpeed += (clipSp * (if (goRun) 1.1f else 1f) * align * min(1f, dist / (if (goRun) .35f else .2f) + .35f) - goSpeed) * min(1f, dt * 6f)
                    play(if (goRun) "Run" else "Walk", (goSpeed / clipSp).coerceIn(.5f, 1.2f), .22f)
                }
                val step = min(dist, goSpeed * dt)
                if (dist > 1e-4f) { px += dx / dist * step; pz += dz / dist * step }
                if (music && !goRun && afterGo == St.IDLE && dist < .5f) { startDance(); return }
                if (dist < .03f) {
                    goSpeed = 0f
                    when (afterGo) {
                        St.KICK -> { go(St.KICK); cracked = false; play("KickScreen", if (furious) 1.15f else 1f, .15f) }
                        St.CHASE -> { go(St.CHASE); play("Alert", 1f, .2f) }
                        else -> { go(St.IDLE); play("Alert", 1f, .35f) }
                    }
                }
            }
            St.KICK -> {
                hdg += wrap(view - hdg) * min(1f, dt * 8f)
                if (!cracked && curT > .64f) { cracked = true; crackAtFoot() }
                if (clipDone()) {
                    kicks++
                    if (kicks < (if (furious) 3 else 2) && (furious || Random.nextFloat() < .5f)) { cracked = false; restart(.25f, .12f) }
                    else { anger *= .4f; if (ball == Ball.STOLEN) moveTo(0f, 0f, false, St.CHASE) else goHome() }
                }
            }
            St.CAST -> {
                faceCam(view, dt)
                if (ball == Ball.NONE || ball == Ball.STOLEN) { if (ball == Ball.NONE) goHome(); return }
                if (curT > 10.4f) restart(1.2f, .5f)
                if (charging) {
                    if (music && ballK > .9f) startDance()
                } else if (ballK > .95f && stT > castHold + (if (castFast) .4f else 1.6f)) {
                    go(St.KICKBALL); play("KickBall", if (anger > .5f) 1.2f else 1f, .25f); ball = Ball.DROP; ballT = 0f
                    for (i in 0 until 3) retFrom[i] = bm[i]
                }
            }
            St.KICKBALL -> {
                hdg += wrap(view - hdg) * min(1f, dt * 6f)
                if (ball == Ball.DROP && curT > .66f) kickBallAtGlass()
                if (clipDone()) { anger *= .3f; go(St.IDLE); play("Alert", 1f, .4f) }
            }
            St.SLASH -> { hdg += wrap(view - hdg) * min(1f, dt * 2f); if (clipDone()) { go(St.IDLE); play("Alert", 1f, .4f) } }
            St.DANCE -> {
                faceCam(view, dt)
                if (!music) { go(St.IDLE); play("Alert", 1f, .5f); return }
                val want = (bpmNow / 120f).coerceIn(.8f, 1.3f)
                val c = cur
                // never let a dance wrap around (that was the jump): before its end, cross-fade into the other
                // dance or into another part of this one
                if (c == null || !clipName.startsWith("Dance") || curT > c.duration - .55f) {
                    if (c == null || !clipName.startsWith("Dance") || Random.nextFloat() < .5f || time - danceAt > 14f) { danceIdx = (danceIdx + 1) % dances.size; danceAt = time }
                    val next = pet.clips[dances[danceIdx]]
                    val at = if (next != null) Random.nextFloat() * next.duration * .55f else 0f
                    play(dances[danceIdx], want, .55f, at, force = true)
                }
                rate += (want - rate) * min(1f, dt * 2f)
                if (charging && ball == Ball.NONE) { ball = Ball.FLOAT; ballK = 0f }
                if (ball == Ball.HAND) ball = Ball.FLOAT
            }
            St.HELD -> {
                // dangles from your finger: a pendulum driven by how your finger moves
                // a pendulum about the point you hold, resting where his weight hangs straight down
                // (by a foot that is upside down); your finger's jerks swing him
                val acc = fvx
                val off = wrap(swing - hangEq)
                if (abs(off) > 2.9f && abs(swingV) < .5f) swingV += sign(off + .01f) * 1.2f       // tip over, don't balance
                swingV += (-9f * sin(off) - 1.4f * swingV) * dt
                swingV -= (acc - prevFvx) * .9f; prevFvx = acc
                swing += swingV * dt
                // swung into the side of the screen: a knock, he bounces back off it
                if (edgeHit != 0f) {
                    // a body swinging out past the edge (edgeHit = which side) is pushed back the other way
                    if (abs(swingV) > .3f || abs(fvx) > 2.5f) { swingV = -swingV * .55f - edgeHit * 1.5f; shake = max(shake, min(.7f, .25f + abs(fvx) * .06f)); anger = min(1f, anger + .25f) }
                    edgeHit = 0f
                }
                hdg += wrap(view - hdg) * min(1f, dt * 5f)
                // a little struggle
                if (grabPart == 0) curT = .02f + .04f * (.5f + .5f * sin(time * 9f))
                anger = min(1f, anger + dt * .25f)
            }
            St.FLY -> {
                val lim = xLimit(pz)
                if (stickT > 0f) {
                    // splatted against the glass at the edge of the screen: a moment stuck, then he slides off
                    stickT -= dt; squash = -.1f
                    if (stickT <= 0f && vx == 0f) { vx = -sign(px) * .6f; vy = 0f }
                } else {
                    vy -= 7.5f * dt; px += vx * dt; py += vy * dt; peak = max(peak, py)
                    if (abs(px) > lim) {
                        // he hits the side of the screen: always a real knock, as hard as he was thrown
                        val side = sign(px); px = side * lim
                        val sp = abs(vx); val k = (sp / 3f).coerceIn(0f, 1f)
                        wallHit = max(wallHit, max(.15f, k))
                        anger = min(1f, anger + .3f + .4f * k); shakeHead = max(shakeHead, .6f)
                        if (sp > 3f) { stickT = .35f; vx = 0f; vy = 0f; swingV = 0f; shake = max(shake, .6f); listener?.onBondXp(1) }
                        else {
                            // squashed flat against the glass for a beat, then knocked back off it, spinning a little
                            stickT = .06f + .14f * k; squash = -.06f - .1f * k
                            vx = -side * (.4f + sp * .35f); vy = min(vy, 0f) * .5f
                            swingV = -side * (1.2f + 3.5f * k); shake = max(shake, .2f + .45f * k)
                        }
                        val zc = D - pz
                        hitU = side * halfW * .99f; hitV = (py + .5f - camH) * S / zc + shiftV
                        repeat((4 + 10 * k).toInt()) { val a = Random.nextFloat() * 3.1416f - 1.5708f; val v = .3f + Random.nextFloat() * (.6f + 1.4f * k)
                            sparks += Spark(hitU, hitV, -side * cos(a) * v, sin(a) * v, 0f, .25f + .3f * Random.nextFloat(), .01f + .012f * Random.nextFloat(), false) }
                    }
                    val top = (halfH - shiftV) * (D - pz) / S + camH - .95f
                    if (py > top && vy > 0f) { py = top; vy = -abs(vy) * .35f; shake = max(shake, min(.6f, vy * -.1f + .2f)); swingV += (Random.nextFloat() - .5f) * 4f }
                }
                swingV += -sin(swing) * 3f * dt; swingV *= exp(-dt * 1.1f); swing += swingV * dt
                // a flailing loop through the chosen airborne pose
                curT = flyT0 + (flyT1 - flyT0) * (.5f + .5f * sin(time * 11f))
                hdg += wrap(view - hdg) * min(1f, dt * 3f)
                if (py <= 0f && vy < 0f) land(-vy)
            }
            St.DOWN -> {
                px += vx * dt; vx *= exp(-dt * 5f)
                px = px.coerceIn(-xLimit(pz), xLimit(pz))
                if (clipDone() || (downClip == "FallDown" && curT > 1.8f)) { lieT += dt; if (lieT > .45f) startGetUp() }
            }
            St.GETUP -> {
                if (upClip.isEmpty()) {
                    // the fall played backwards
                    val endT = when (downClip) { "Fall" -> .36f; "FallDown" -> .05f; else -> .15f }
                    if (curT <= endT) { go(St.ANGRY); play("Alert", 1f, .45f, align = 1) }
                } else if (curT >= upStand + .12f || clipDone()) { go(St.ANGRY); play("Alert", 1f, .45f, align = 1) }
            }
            St.ANGRY -> {
                faceCam(view, dt); anger = 1f
                if (stT < .1f) shakeHead = 1f
                if (stT > 1.1f) {
                    furious = true
                    if (ball == Ball.STOLEN) { go(St.CHASE); return }
                    if (Random.nextFloat() < .55f) conjure(fast = true) else runAtGlass()
                }
            }
            St.CHASE -> {
                if (ball != Ball.STOLEN && ball != Ball.LOOSE) { if (ball == Ball.HAND && !charging) conjure(true) else goHome(); return }
                // goes under the fireball and jumps for it
                val dx = bw[0] - px; val want = if (abs(dx) > .05f) atan2(dx, .25f) else view
                hdg += wrap(want - hdg) * min(1f, dt * 8f)
                if (ball == Ball.LOOSE) { if (clipName != "Alert") play("Alert", 1f, .2f); return }
                val lim = xLimit(pz)
                if (abs(dx) > .2f) {
                    val sp = if (abs(dx) > .6f) 1.0f else .45f
                    play(if (sp > .6f) "Run" else "Walk", 1.05f, .2f)
                    px = (px + sign(dx) * min(abs(dx), sp * dt)).coerceIn(-lim, lim)
                } else {
                    if (clipName != "Alert") play("Alert", 1f, .2f)
                    if (stT > .35f) {
                        if (jumps >= 3) { jumps = 0; runAtGlass(); return }
                        startJump()
                    }
                }
            }
            St.JUMP -> {
                val dx = bw[0] - px
                hdg += wrap((if (abs(dx) > .05f) atan2(dx, .5f) else view) - hdg) * min(1f, dt * 6f)
                when (jumpPhase) {
                    0 -> { squash = .14f * min(1f, stT / .12f); if (stT > jumpCrouch) takeOff() }
                    1 -> {
                        vy -= 7.5f * dt; py += vy * dt
                        px += dx.coerceIn(-.6f, .6f) * dt * 1.5f
                        airT += dt
                        if (jumpStyle == J_FLIP) swing = flipDir * 6.2832f * (airT / max(.2f, airTotal)).coerceIn(0f, 1f)
                        if (gotBall.not() && ball == Ball.STOLEN && hypot(bw[0] - px, bw[1] - (py + JUMP_REACH[jumpStyle])) < .2f) {
                            if (jumpStyle == J_KICK) {
                                // a flying kick knocks it out of your fingers: it flies off and drifts back to him
                                ball = Ball.LOOSE; ballT = 0f; bv[0] = sign(bw[0] - px + .01f) * 3.5f; bv[1] = 2.5f; bv[2] = 0f
                                burstAt(bw[0], bw[1], bw[2], 12); shake = max(shake, .3f)
                            } else { gotBall = true; ball = Ball.HAND; ballK = 1f }      // caught it out of your hand
                        }
                        if (py <= 0f && vy < 0f) {
                            py = 0f; vy = 0f; squash = .16f; swing = 0f
                            if (hopsLeft > 0 && !gotBall) { hopsLeft--; jumpPhase = 0; stT = 0f; jumpCrouch = .06f; return }
                            jumpPhase = 2; stT = 0f; play("Alert", 1f, .15f)
                        }
                    }
                    else -> if (stT > .2f + Random.nextFloat() * .01f) {
                        jumps++
                        if (gotBall) { gotBall = false; anger = 1f; conjure(fast = true) }
                        else {
                            go(St.CHASE)
                            // missed: shakes his head, or stamps, or just glares
                            when (Random.nextInt(3)) { 0 -> shakeHead = 1f; 1 -> { squash = .2f; shake = max(shake, .15f) }; else -> {} }
                        }
                    }
                }
            }
            St.HIT -> {}
        }
    }
    private var prevFvx = 0f
    /** Touchdown after a throw: how he lands depends on how hard, from how high and how he was turned. */
    private fun land(impact: Float) {
        py = 0f
        val upright = cos(swing) > .55f
        val hard = impact > 3.4f || peak > .95f
        // the first hard landing bounces him once
        if (!bounced && impact > 3.4f) {
            bounced = true; vy = impact * (.25f + .1f * Random.nextFloat()); vx *= .65f; py = .001f
            shake = max(shake, min(.8f, impact * .14f)); squash = .25f
            swingV += (if (Random.nextBoolean()) 1f else -1f) * (1.5f + Random.nextFloat() * 2f)
            return
        }
        shake = max(shake, min(.7f, impact * .12f))
        val slide = abs(vx) > 1.6f
        val wall = wallHit; wallHit = 0f
        when {
            hard || slide || impact > 2.2f || peak > .45f || wall > .45f -> {
                anger = 1f; furious = true; vx *= .4f
                val r = Random.nextFloat()
                val clip = when {
                    !upright -> if (r < .5f) "ShotFall" else "Jump2"              // came down head first
                    slide -> if (r < .55f) "ShotFall" else "FallDown"            // swept off his feet
                    hard -> if (r < .5f) "Jump1" else if (r < .8f) "Fall" else "Jump2"
                    else -> if (r < .4f) "Fall" else if (r < .7f) "FallDown" else "ShotFall"
                }
                knockDown(clip)
            }
            wall > 0f -> {
                // a lighter knock against the side: he lands staggering, dazed, and a few more taps put him down
                val dir = -sign(px).let { if (it == 0f) 1f else it }
                vy = 0f; vx = dir * (.3f + .5f * wall); squash = .2f; go(St.IDLE); play("Alert", 1f, .3f, align = 1)
                wobV += dir * (3f + 5f * wall); tipV += (if (Random.nextBoolean()) 1f else -1f) * (2f + 3f * wall)
                balance = max(balance, .45f + .5f * wall); anger = 1f; shakeHead = 1f
            }
            peak > .18f && Random.nextFloat() < .7f -> { vx = 0f; anger = max(anger, .6f); knockDown("Jump5") }   // lands in a crouch
            else -> { vy = 0f; vx = 0f; squash = .18f; go(St.IDLE); play("Alert", 1f, .3f, align = 1); anger = max(anger, .4f); wobV += (Random.nextFloat() - .5f) * 3f }
        }
    }
    private fun startDance() { go(St.DANCE); danceAt = time; danceIdx = Random.nextInt(dances.size); play(dances[danceIdx], (bpmNow / 120f).coerceIn(.8f, 1.3f), .45f) }
    private fun faceCam(view: Float, dt: Float) { hdg += wrap(view - hdg) * min(1f, dt * 4f) }
    /** Lifts an arm from hanging at his side to over his head, about the shoulder, in the torso's own plane. */
    private fun armUp(M: FloatArray, m: JSONObject, arm: String, side: Float, a: Float) {
        val sb = m.optInt("spine2Bone") * 12
        var x = M[sb + 1]; var y = M[sb + 5]; var z = M[sb + 9]                 // the torso's forward/back axis
        val l = sqrt(x * x + y * y + z * z).let { if (it < 1e-6f) 1f else it }; x /= l; y /= l; z /= l
        val p = piv3(M, m.optInt(arm + "Bone"), vec(m, arm + "Pivot")); tmpP[0] = p[0]; tmpP[1] = p[1]; tmpP[2] = p[2]
        rot3(M, ints(m, arm), tmpP, x, y, z, -side * a)
    }
    // jump styles for grabbing at the fireball, never the same one twice in a row
    private val J_REACH = 0; private val J_ONEARM = 1; private val J_SLASH = 2; private val J_FLIP = 3; private val J_KICK = 4; private val J_HOPS = 5
    private val JUMP_REACH = floatArrayOf(.62f, .68f, .58f, .62f, .5f, .62f)       // how high above his feet he reaches
    private var jumpStyle = 0; private var lastStyle = -1; private var jumpCrouch = .16f; private var hopsLeft = 0
    private var airT = 0f; private var airTotal = 0f; private var flipDir = 1f; private var reachSide = 1f
    private fun startJump() {
        go(St.JUMP); jumpPhase = 0; gotBall = false
        var s: Int; do { s = Random.nextInt(6) } while (s == lastStyle); jumpStyle = s; lastStyle = s
        hopsLeft = if (s == J_HOPS) 1 + Random.nextInt(2) else 0
        jumpCrouch = .1f + Random.nextFloat() * .15f
        flipDir = if (bw[0] > px) -1f else 1f
        reachSide = if (bw[0] > px) -1f else 1f
    }
    private fun takeOff() {
        // a low fireball he can catch, a high one he misses (by a little: it has to look like he nearly had it)
        val reach = JUMP_REACH[jumpStyle]; val need = bw[1] - reach
        jumpApex = if (hopsLeft > 0) .08f + Random.nextFloat() * .05f
            else if (need < .5f) max(.12f, need + .05f) else min(.45f + (if (jumpStyle == J_FLIP) .1f else 0f), need - .12f - Random.nextFloat() * .12f)
        jumpPhase = 1; airT = 0f; vy = sqrt(2f * 7.5f * jumpApex); airTotal = 2f * vy / 7.5f; squash = -.08f
        when (if (hopsLeft > 0) J_REACH else jumpStyle) {
            J_ONEARM -> play("Alert", .4f, .1f, force = true)
            J_SLASH -> play("Slash", 1.7f, .1f, .55f, force = true)
            J_KICK -> play("KickScreen", 1.5f, .08f, .45f, force = true)
            else -> play("Jump5", 0f, .1f, .02f, force = true)
        }
    }

    // ---------------------------------------------------------------- the fireball
    private fun ballStep(dt: Float) {
        ballT += dt
        when (ball) {
            Ball.NONE -> ballK = 0f
            Ball.HAND, Ball.FLOAT -> {
                ballK = min(1f, ballK + dt / (if (castFast) .7f else 1.6f))
                if (!charging && st != St.CAST && st != St.DANCE && st != St.KICKBALL && st != St.JUMP && st != St.CHASE && st != St.ANGRY) { ball = Ball.NONE }
                if (ball == Ball.FLOAT && !music && st != St.DANCE) ball = Ball.HAND
                if (ball == Ball.FLOAT && !charging && st == St.DANCE) ball = Ball.NONE
            }
            Ball.DROP -> {}
            Ball.STOLEN -> {
                // follows your finger, a little behind
                val k = min(1f, dt * 16f)
                bw[0] += (fwx - bw[0]) * k; bw[1] += (fwy - bw[1]) * k; bw[2] = pz + .15f
            }
            Ball.LOOSE -> {
                for (i in 0 until 3) bw[i] += bv[i] * dt
                val damp = exp(-dt * 1.6f); bv[0] *= damp; bv[1] *= damp
                val lim = xLimit(pz) + .25f
                if (abs(bw[0]) > lim) { bw[0] = sign(bw[0]) * lim; bv[0] = -bv[0] * .6f }
                if (bw[1] < .1f) { bw[1] = .1f; bv[1] = abs(bv[1]) * .5f }
                if (bw[1] > 2.4f) { bw[1] = 2.4f; bv[1] = -abs(bv[1]) * .5f }
                // flung at him: down he goes
                val sp = hypot(bv[0], bv[1])
                if (sp > 1.2f && st != St.DOWN && st != St.GETUP && st != St.HIT && hypot(bw[0] - px, bw[1] - (py + .45f)) < .3f) {
                    burstAt(bw[0], bw[1], bw[2], 22); shake = max(shake, .35f)
                    ball = Ball.NONE; vx = sign(bv[0]) * .6f
                    knockDown("ShotFall"); anger = 1f
                    listener?.onBondXp(2)
                } else if (ballT > .8f || sp < .35f) {
                    ball = Ball.RETURN; ballT = 0f; for (i in 0 until 3) retFrom[i] = bw[i]
                }
            }
            Ball.RETURN -> {
                // floats back into his hands
                if (st == St.HELD || st == St.FLY || st == St.DOWN || st == St.GETUP) { ball = Ball.NONE; return }
                if (ballT > .55f) { ball = Ball.HAND; ballK = 1f; if (!charging) { anger = 1f; conjure(fast = true) } else conjure(false) }
            }
            Ball.KICKED -> {
                for (i in 0 until 3) bw[i] += bv[i] * dt
                for (i in trail.size - 1 downTo 1) { trail[i][0] = trail[i - 1][0]; trail[i][1] = trail[i - 1][1]; trail[i][2] = trail[i - 1][2] }
                trail[0][0] = bw[0]; trail[0][1] = bw[1]; trail[0][2] = bw[2]; trailN = min(trail.size, trailN + 1)
                if (D - bw[2] < .42f) splat()
            }
        }
    }
    private fun kickBallAtGlass() {
        // the ball sits on the floor at his right foot; it is kicked straight at the glass
        val tmp = FloatArray(3); m2w(bm, tmp)
        for (i in 0 until 3) bw[i] = tmp[i]
        val tx = camX + (Random.nextFloat() - .5f) * .5f; val ty = camH + (Random.nextFloat() - .3f) * .35f; val tz = D - .3f
        val tt = .55f
        bv[0] = (tx - bw[0]) / tt; bv[1] = (ty - bw[1]) / tt; bv[2] = (tz - bw[2]) / tt
        ball = Ball.KICKED; ballT = 0f; trailN = 0; ballK = 1f
        burstAt(bw[0], bw[1], bw[2], 10)
        listener?.onBondXp(1)
    }
    private fun splat() {
        proj(bw[0], bw[1], bw[2])
        val u = pr[0] - shU; val v = pr[1] - shV
        decals += Decal(1, u, v, .55f + Random.nextFloat() * .15f, Random.nextFloat() * 6.28f, 7f)
        flashU = u; flashV = v; flash = 1f; flashR = 1.1f; flashHot = true
        repeat(28) { val a = Random.nextFloat() * 6.283f; val s = .8f + Random.nextFloat() * 2.2f
            sparks += Spark(u, v, cos(a) * s, sin(a) * s, 0f, .5f + Random.nextFloat() * .7f, .02f + Random.nextFloat() * .03f, true) }
        shake = max(shake, .9f)
        ball = Ball.NONE; trailN = 0
        trimDecals()
    }
    private fun crackAtFoot() {
        val m = meta ?: return
        val foot = piv3(pet.pose, m.optInt("footRBone"), vec(m, "footRPivot"))
        val wp = FloatArray(3); m2w(foot, wp)
        proj(wp[0], wp[1] + .04f, wp[2] + .2f)
        val u = pr[0] - shU; val v = pr[1] - shV
        decals += Decal(0, u, v, .5f + Random.nextFloat() * .25f, Random.nextFloat() * 6.28f, 8f)
        flashU = u; flashV = v; flash = 1f; flashR = .7f; flashHot = false
        repeat(14) { val a = Random.nextFloat() * 6.283f; val s = .6f + Random.nextFloat() * 1.6f
            sparks += Spark(u, v, cos(a) * s, sin(a) * s, 0f, .3f + Random.nextFloat() * .4f, .012f + Random.nextFloat() * .015f, false) }
        shake = max(shake, if (furious) 1f else .75f)
        trimDecals()
    }
    private fun trimDecals() { while (decals.size > 5) decals.removeAt(0) }
    private fun burstAt(x: Float, y: Float, z: Float, n: Int) {
        if (!proj(x, y, z)) return
        val u = pr[0] - shU; val v = pr[1] - shV; val k = S / pr[2]
        repeat(n) { val a = Random.nextFloat() * 6.283f; val s = (.4f + Random.nextFloat() * 1.2f) * k * .5f
            sparks += Spark(u, v, cos(a) * s, sin(a) * s + .3f * k, 0f, .35f + Random.nextFloat() * .4f, (.012f + Random.nextFloat() * .012f) * k, true) }
    }
    private fun fx(dt: Float) {
        val it = sparks.iterator()
        while (it.hasNext()) { val s = it.next(); s.life += dt; s.u += s.vu * dt; s.v += s.vv * dt; s.vv -= 2.2f * dt; s.vu *= exp(-dt * 2f); if (s.life > s.max) it.remove() }
        if (sparks.size > 120) sparks.subList(0, sparks.size - 120).clear()
        val di = decals.iterator()
        while (di.hasNext()) { val d = di.next(); d.t += dt; if (d.t > d.life) di.remove() }
        flash = max(0f, flash - dt * 3f)
    }

    // ---------------------------------------------------------------- pose
    private val eyeRest = arrayOf(floatArrayOf(-.095f, -.15f, .785f), floatArrayOf(.095f, -.15f, .785f))
    private val eyeM = Array(2) { FloatArray(3) }; private var eyeVis = 0f
    private val handMid = FloatArray(3)

    private fun pose(dt: Float) {
        val P = pet; val n = P.nBones * 12; val c = cur ?: return
        curT += dt * rate
        if (c.loop) { curT %= max(.01f, c.duration); if (curT < 0f) curT += c.duration } else curT = curT.coerceIn(0f, c.duration)
        P.sample(c, curT, matA, ctl)
        applyOff(matA)
        val f = from
        if (f != null && fade < 1f) {
            fade = min(1f, fade + dt / max(.01f, fadeLen)); fromT += dt * fromRate
            P.sample(f, fromT.coerceIn(0f, f.duration), matB, ctlB)
            val k = fade * fade * (3 - 2 * fade); for (i in 0 until n) P.pose[i] = matB[i] + (matA[i] - matB[i]) * k
        } else System.arraycopy(matA, 0, P.pose, 0, n)
        val M = P.pose
        val m = meta ?: return

        // keep him facing you: Mixamo turns the body in some clips (the spell is side-on); dances drift back slowly
        val raw = atan2(-M[1], M[5])
        val name = clipName
        danceFacing += wrap(raw - danceFacing) * min(1f, dt / 1.4f)
        val want = when (name) {
            "Alert", "Cast", "Sneak" -> -(faceMean[name] ?: 0f)
            "Jump5" -> if (st == St.DOWN) 0f else -(faceStart[name] ?: 0f)
            "DanceHipHop", "DanceCardio" -> -danceFacing
            else -> 0f
        }
        // falling and getting up keep whatever way he faces (a sudden turn there read as a glitch);
        // once up he turns back to you, unhurried
        if (st != St.DOWN && st != St.GETUP && st != St.FLY) {
            val d = wrap(want - comp)
            comp += d * min(1f, dt * (if (abs(d) > .6f) 3.5f else 8f))
        }

        // lifted clips (hanging, flying) keep their hips at standing height: the scene moves him instead
        liftOut = (name == "Jump5" && st != St.DOWN) || (st == St.FLY && (name == "Fall" || name == "Jump1")) || (st == St.JUMP && (name == "Slash" || name == "KickScreen"))
        val hips = piv3(M, m.optInt("hipsBone"), vec(m, "hipsPivot"))
        val l = if (liftOut) max(0f, hips[2] - .305f) else 0f
        lift += (l - lift) * min(1f, dt * 20f)
        if (lift > 1e-4f) for (b in 0 until P.nBones) M[b * 12 + 11] -= lift

        // the head: always on you (or on your finger / the stolen fireball)
        val hb = m.optInt("headBone"); val ho = hb * 12
        val hf = atan2(-M[ho + 1], M[ho + 5])
        var tx = camX; var ty = camH + .05f; var tz = D
        val lookFinger = fingerOn && st != St.HELD || time - fingerAt < 1.2f && st != St.HELD && st != St.FLY
        if (ball == Ball.STOLEN || ball == Ball.LOOSE || ball == Ball.RETURN || (ball == Ball.KICKED && ballT < .25f)) { tx = bw[0]; ty = bw[1]; tz = bw[2] }
        else if (lookFinger && st != St.DANCE) { val fp = unproj(fnx, fny, pz + 1.2f); tx = fp[0]; ty = fp[1]; tz = pz + 1.2f }
        val ly = wrap(atan2(tx - px, tz - pz) - (facing() + hf)).coerceIn(-1.25f, 1.25f)
        val headY = py + .58f
        val lp = (-atan2(ty - headY, max(.2f, hypot(tx - px, tz - pz)))).coerceIn(-.6f, .5f)
        val lw = when (st) { St.DOWN, St.GETUP, St.HIT, St.FLY -> 0f; St.SLASH -> .3f; St.DANCE -> .75f; else -> 1f }
        lookW += (lw - lookW) * min(1f, dt * 6f)
        run {
            val k = 70f; val d = 2f * sqrt(k)
            headYawV += (k * (ly - headYaw) - d * headYawV) * dt; headYaw += headYawV * dt
            headPitchV += (k * (lp - headPitch) - d * headPitchV) * dt; headPitch += headPitchV * dt
        }
        val nod = if (st == St.DANCE) .22f * beatPulse * beatPulse else 0f
        val no = if (shakeHead > 0f) .32f * sin(time * 24f) * shakeHead else 0f
        rotWorldZ(M, ints(m, "neck"), m.optInt("neckBone"), vec(m, "neckPivot"), headYaw * .4f * lookW)
        rotWorldZ(M, ints(m, "head"), hb, vec(m, "headPivot"), headYaw * .6f * lookW + no)
        rotLocal(M, ints(m, "neck"), m.optInt("neckBone"), vec(m, "neckPivot"), 1f, 0f, 0f, headPitch * .35f * lookW)
        rotLocal(M, ints(m, "head"), hb, vec(m, "headPivot"), 1f, 0f, 0f, headPitch * .65f * lookW + nod)

        // hanging by a hand or upside down by a foot: the arm(s) swing up over the head (down towards the floor)
        if (st == St.JUMP && jumpPhase == 1 && jumpStyle == J_ONEARM && hopsLeft == 0) {
            // stretches one arm up for it, the other flails
            armUp(M, m, if (reachSide > 0f) "armL" else "armR", reachSide, 2.75f)
            armUp(M, m, if (reachSide > 0f) "armR" else "armL", -reachSide, .9f + .5f * sin(time * 18f))
        }
        if (st == St.HELD && grabPart >= 2) {
            val sw = .18f * sin(time * 7f)
            val up = 2.55f
            if (grabPart != 3) armUp(M, m, "armL", 1f, (if (grabPart == 2) up else up * .85f) + sw)
            if (grabPart != 2) armUp(M, m, "armR", -1f, (if (grabPart == 3) up else up * .85f) - sw)
        }
        // where the eyes, the hands and the right foot are now
        for (i in 0..1) { val e = piv3(M, hb, eyeRest[i]); eyeM[i][0] = e[0]; eyeM[i][1] = e[1]; eyeM[i][2] = e[2] }
        val hfAfter = atan2(-M[ho + 1], M[ho + 5])
        eyeVis = (cos(facing() + hfAfter - view()) * 2.2f - .3f).coerceIn(0f, 1f) * (if (M[ho + 10] < .3f) 0f else 1f)
        val hl = piv3(M, m.optInt("handLBone"), vec(m, "handLPivot")); val a0 = hl[0]; val a1 = hl[1]; val a2 = hl[2]
        val hr = piv3(M, m.optInt("handRBone"), vec(m, "handRPivot"))
        handMid[0] = (a0 + hr[0]) * .5f; handMid[1] = (a1 + hr[1]) * .5f; handMid[2] = (a2 + hr[2]) * .5f
        when (ball) {
            Ball.HAND -> { bm[0] = handMid[0]; bm[1] = handMid[1] - .1f; bm[2] = handMid[2] + .04f }
            Ball.FLOAT -> { val hd = piv3(M, hb, vec(m, "headPivot")); bm[0] = hd[0]; bm[1] = hd[1]; bm[2] = hd[2] + .52f + .03f * sin(time * 2.4f) + .06f * beatPulse }
            Ball.DROP -> {
                // falls from his hands to the floor in front of his right foot, a small bounce, then the kick
                val k = (curT / .42f).coerceIn(0f, 1f)
                val gx = -.1f; val gy = -.26f; val gz = .09f
                val bounce = if (k >= 1f) .05f * abs(sin((curT - .42f) * 9f)) * exp(-(curT - .42f) * 5f) else 0f
                bm[0] = retFrom[0] + (gx - retFrom[0]) * k; bm[1] = retFrom[1] + (gy - retFrom[1]) * k
                bm[2] = retFrom[2] + (gz - retFrom[2]) * (k * k) + bounce
            }
            else -> {}
        }
    }

    // ---------------------------------------------------------------- draw
    private val vp = IntArray(4)
    private val origin = floatArrayOf(0f, 0f, 0f); private val sprOut = FloatArray(2); private val gl3 = FloatArray(3)
    private val tmpW = FloatArray(3); private val tmpM = FloatArray(3)
    private var sprNeed = 0

    override fun draw(input: SceneInput) {
        if (cur == null) return
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, vp, 0)
        val P = pet; val mm = min(vp[2], vp[3])
        val view = view()
        P.yaw = wrap(facing() - view)
        P.camSlope = .03f
        P.dim = dim
        P.squash = squash + (if (st == St.DANCE) .035f * beatPulse else 0f)
        P.lean = tip; P.pivot = 0f
        P.glow = 0f
        // light: a cold key from above the camera, a violet rim, the fireball's warm point light
        val pulse = .5f * bass + .5f * beatPulse
        P.lightDir[0] = -.35f; P.lightDir[1] = .8f; P.lightDir[2] = .55f
        val key = .78f + .45f * beatPulse * (if (music) 1f else 0f)
        P.keyCol[0] = .74f * key; P.keyCol[1] = .73f * key; P.keyCol[2] = .82f * key
        P.rimCol[0] = .5f + .4f * pulse + .4f * anger; P.rimCol[1] = .26f + .1f * pulse; P.rimCol[2] = .95f - .5f * anger
        P.ambCol[0] = .1f; P.ambCol[1] = .09f; P.ambCol[2] = .13f
        val ballAttached = ball == Ball.HAND || ball == Ball.FLOAT || ball == Ball.DROP
        val ballWorld = ball == Ball.STOLEN || ball == Ball.LOOSE || ball == Ball.RETURN || ball == Ball.KICKED
        if (ball != Ball.NONE && ballK > .02f) {
            if (ballAttached) P.toGl(bm[0], bm[1], bm[2], gl3) else { retPos(tmpW); w2m(tmpW, tmpM); P.toGl(tmpM[0], tmpM[1], tmpM[2], gl3) }
            P.ptPos[0] = gl3[0]; P.ptPos[1] = gl3[1]; P.ptPos[2] = gl3[2]
            val fl = ballK * (1.8f + .35f * sin(time * 17f) * sin(time * 7.3f)) * (if (ball == Ball.KICKED) 1f / (1f + ballT * 4f) else 1f)
            P.ptCol[0] = fl; P.ptCol[1] = .42f * fl; P.ptCol[2] = .1f * fl
        } else { P.ptCol[0] = 0f; P.ptCol[1] = 0f; P.ptCol[2] = 0f }

        if (!proj(px, py, pz)) return
        val feetU = pr[0]; val feetV = pr[1]; val zc = pr[2]
        val kBody = S / zc
        val boxHalf = P.boxR * kBody
        val need = (boxHalf * 2f * mm * 1.15f).toInt()
        if (need > sprNeed || need < sprNeed * .4f) sprNeed = need
        P.ensureSprite(min(2048, sprNeed))
        P.render()
        // place the sprite: his feet on his spot — or, while you hold him, his hands on your finger
        P.projectBox(origin, sprOut)
        val feetT = (sprOut[1] + 1f) * .5f
        var cu = feetU - sprOut[0] * boxHalf; var cv = feetV - sprOut[1] * boxHalf
        // his hips on screen (before any turning): the pivot he tumbles and settles about
        val mt = meta
        if (mt != null) { val hp = piv3(P.pose, mt.optInt("hipsBone"), vec(mt, "hipsPivot")); hipsM[0] = hp[0]; hipsM[1] = hp[1]; hipsM[2] = hp[2] }
        P.projectBox(hipsM, sprOut)
        var pivU = cu + sprOut[0] * boxHalf; var pivV = cv + sprOut[1] * boxHalf
        if (st == St.HELD && mt != null) {
            proj(fwx, fwy, pz)
            val gu = pr[0]; val gv = pr[1]
            // the part you hold sits under your finger
            val g = when (grabPart) {
                1 -> { val hp = vec(mt, "headPivot"); hoodTop[0] = hp[0]; hoodTop[1] = hp[1] - .02f; hoodTop[2] = hp[2] + .3f; piv3(P.pose, mt.optInt("headBone"), hoodTop) }
                2 -> piv3(P.pose, mt.optInt("handLBone"), vec(mt, "handLPivot"))
                3 -> piv3(P.pose, mt.optInt("handRBone"), vec(mt, "handRPivot"))
                4 -> piv3(P.pose, mt.optInt("footLBone"), vec(mt, "footLPivot"))
                5 -> piv3(P.pose, mt.optInt("footRBone"), vec(mt, "footRPivot"))
                else -> handMid
            }
            grabM[0] = g[0]; grabM[1] = g[1]; grabM[2] = g[2]
            P.projectBox(grabM, sprOut); val gsu = sprOut[0]; val gsv = sprOut[1]
            cu = gu - gsu * boxHalf; cv = gv - gsv * boxHalf
            // the angle at which his hips hang straight below your finger
            P.projectBox(hipsM, sprOut)
            val hx = (sprOut[0] - gsu); val hy = (sprOut[1] - gsv)
            if (hx * hx + hy * hy > 1e-5f) hangEq = (-PI.toFloat() / 2f - atan2(hy, hx)).let { wrap(it) }
            pivU = gu; pivV = gv
        }
        // the wobble turns him about his feet, the swing/tumble about his hips (or your finger): the same pivots
        // in every state, so nothing jumps when he lands or is let go
        if (abs(wob) > 1e-4f) {
            val c = cos(wob); val s = sin(wob)
            var dx = cu - feetU; var dy = cv - feetV; cu = feetU + c * dx - s * dy; cv = feetV + s * dx + c * dy
            if (st != St.HELD) { dx = pivU - feetU; dy = pivV - feetV; pivU = feetU + c * dx - s * dy; pivV = feetV + s * dx + c * dy }
        }
        if (abs(swing) > 1e-4f) { val dx = cu - pivU; val dy = cv - pivV; val c = cos(swing); val s = sin(swing); cu = pivU + c * dx - s * dy; cv = pivV + s * dx + c * dy }
        val rot = swing + wob
        // where his parts are on screen now (for picking what you grab) and where his hips are
        run {
            val c = cos(rot); val s = sin(rot)
            fun put(i: Int, mp: FloatArray) { P.projectBox(mp, sprOut); val dx = sprOut[0] * boxHalf; val dy = sprOut[1] * boxHalf; partU[i] = cu + c * dx - s * dy; partV[i] = cv + s * dx + c * dy }
            if (mt != null) {
                val hp = vec(mt, "headPivot"); headMid[0] = hp[0]; headMid[1] = hp[1]; headMid[2] = hp[2] + .15f
                put(1, piv3(P.pose, mt.optInt("headBone"), headMid).copyOf())
                put(2, piv3(P.pose, mt.optInt("handLBone"), vec(mt, "handLPivot")).copyOf())
                put(3, piv3(P.pose, mt.optInt("handRBone"), vec(mt, "handRPivot")).copyOf())
                put(4, piv3(P.pose, mt.optInt("footLBone"), vec(mt, "footLPivot")).copyOf())
                put(5, piv3(P.pose, mt.optInt("footRBone"), vec(mt, "footRPivot")).copyOf())
                put(0, hipsM); hipsU = partU[0]; hipsV = partV[0]
            }
        }
        if (st == St.HELD) {
            // where that leaves him in the world: his hips where they are drawn (so letting go doesn't jump)
            val zc2 = D - pz
            val hxw = (hipsU - shU) * zc2 / S + camX; val hyw = (hipsV - shiftV - shV) * zc2 / S + camH
            px = hxw - hipsM[0] * cos(facing()); py = max(0f, hyw - hipsM[2])
            // swung into a side of the screen
            val far = max(abs(partU[1]), max(abs(partU[4]), abs(partU[5])))
            edgeHit = if (far > halfW * .98f) sign(if (abs(partU[1]) >= far - 1e-4f) partU[1] else if (abs(partU[4]) >= far - 1e-4f) partU[4] else partU[5]) else 0f
        }
        // body box for touches
        bodyU = feetU; bodyHW = .26f * kBody; bodyV0 = feetV - .05f * kBody; bodyV1 = feetV + 1.05f * kBody
        if (st == St.HELD) { bodyU = cu; bodyV0 = cv - .5f * kBody; bodyV1 = cv + .6f * kBody }

        // where the fireball is on screen
        ballOn = false
        if (ball != Ball.NONE && ballK > .02f) {
            if (ballAttached) { P.projectBox(bm, sprOut); var bu = cu + sprOut[0] * boxHalf; var bv2 = cv + sprOut[1] * boxHalf
                if (abs(rot) > 1e-3f) { val dx = bu - cu; val dy = bv2 - cv; bu = cu + cos(rot) * dx - sin(rot) * dy; bv2 = cv + sin(rot) * dx + cos(rot) * dy }
                ballU = bu; ballV = bv2; ballR = (.1f + .03f * (if (charging) battery else .6f)) * ballK * kBody * (1f + .08f * beatPulse); ballOn = true }
            else if (ballWorld) { retPos(tmpW); if (proj(tmpW[0], tmpW[1], tmpW[2])) { ballU = pr[0]; ballV = pr[1]; ballR = (.11f + .03f * battery) * ballK * S / pr[2]; ballOn = true } }
        }

        val vFloor = run { proj(px, 0f, pz); pr[1] }
        P.beginFx()
        // the black mirror: light pooled under him (his eyes, the fire, the beat), then his reflection
        val warm = (if (ballOn && ball != Ball.KICKED) .55f * ballK else 0f) + .3f * anger
        val beatGlow = if (music) .25f * bass + .55f * beatPulse else 0f
        P.param(0f)
        P.quad(13f, feetU, vFloor, kBody * (.5f + .25f * beatGlow), kBody * .07f, 0f, .9f, .25f + .2f * warm, .5f - .3f * warm, (.12f + beatGlow * .9f + warm * .6f) * exp(-py * 1.5f))
        val reflA = .3f * exp(-py * 1.6f) * (1f - dim)
        if (reflA > .01f) P.reflect(cu, 2f * vFloor - cv, boxHalf, reflA, feetT, -rot)
        if (eyeVis > .01f) eyeGlows(P, cu, cv, boxHalf, rot, vFloor, reflA, true)
        if (ballOn && ball != Ball.KICKED) { val rv = 2f * vFloor - ballV; P.param(0f); P.quad(13f, ballU, rv, ballR * 3f, ballR * 3f, 0f, 1f, .42f, .1f, .3f * ballK * exp(-max(0f, ballV - vFloor) / kBody)) }
        // contact shadow, him, his eyes
        P.quad(1f, feetU, vFloor, kBody * .2f, kBody * .035f, 0f, 0f, 0f, 0f, .85f * exp(-py * 4f))
        P.sprite(cu, cv, boxHalf, rot, 1f)
        if (eyeVis > .01f) eyeGlows(P, cu, cv, boxHalf, rot, vFloor, 0f, false)
        // the fireball (and the trail of one flying at you)
        if (ball == Ball.KICKED) for (i in trailN - 1 downTo 1 step 2) { val tp = trail[i]; if (!proj(tp[0], tp[1], tp[2])) continue
            val r = .1f * S / pr[2] * (1f - i / 12f); P.param(0f); P.quad(13f, pr[0], pr[1], r * 2.4f, r * 2.4f, 0f, 1f, .35f, .06f, .5f * (1f - i / 11f)) }
        if (ballOn) drawBall(P)
        // sparks
        for (s in sparks) {
            val k = 1f - s.life / s.max
            if (s.hot) P.quad(13f, s.u, s.v, s.s * 2f, s.s * 2f, 0f, 1f, .45f + .4f * k, .12f + .3f * k * k, k)
            else P.quad(13f, s.u, s.v, s.s * 2f, s.s * 2f, 0f, .75f, .88f, 1f, k)
        }
        // the glass: cracks, scorch marks, flashes — on top of everything
        for (d in decals) {
            val fade = (1f - ((d.t - (d.life - 2f)) / 2f).coerceIn(0f, 1f))
            if (d.kind == 0) {
                ensureCrack(); if (crackTex == 0) continue
                val grow = min(1f, d.t / .08f)
                P.texQuad(crackTex, d.u + shU, d.v + shV, d.size * grow, d.size * grow, fade * .95f, d.rot)
            } else {
                ensureScorch(); if (scorchTex == 0) continue
                val cool = exp(-d.t * .45f)
                P.param(0f)
                P.quad(13f, d.u + shU, d.v + shV, d.size * 1.2f, d.size * 1.2f, 0f, 1f, .3f + .3f * cool, .05f, .55f * cool * fade)
                P.texQuad(scorchTex, d.u + shU, d.v + shV, d.size, d.size, fade * (.35f + .65f * cool), d.rot)
            }
        }
        if (flash > 0f) {
            val r = flashR * (1.3f - .6f * flash)
            P.param(0f)
            if (flashHot) { P.param(time % 60f, 1f, 0f, 0f); P.quad(14f, flashU + shU, flashV + shV, r, r, 0f, 1f, .95f, .8f, flash) }
            P.param(0f); P.quad(13f, flashU + shU, flashV + shV, r * 1.4f, r * 1.4f, 0f, if (flashHot) 1f else .8f, if (flashHot) .55f else .9f, if (flashHot) .2f else 1f, flash * .8f)
        }
        P.endFx()
    }

    /** His eye sockets glow: embers, hotter when he's angry, flaring on the beat. Mirrored in the floor too. */
    private fun eyeGlows(P: Pet3D, cu: Float, cv: Float, boxHalf: Float, rot: Float, vFloor: Float, reflA: Float, mirror: Boolean) {
        val heat = .55f + .6f * anger + (if (music) .5f * bass + .7f * beatPulse + .3f * treble else 0f) + (if (ball != Ball.NONE) .25f * ballK else 0f)
        val r = boxHalf * .05f * (1f + .25f * anger + .2f * beatPulse)
        val flick = .9f + .1f * sin(time * 23f) * sin(time * 7.7f)
        for (i in 0..1) {
            P.projectBox(eyeM[i], sprOut)
            var u = cu + sprOut[0] * boxHalf; var v = cv + sprOut[1] * boxHalf
            if (abs(rot) > 1e-3f) { val dx = u - cu; val dy = v - cv; u = cu + cos(rot) * dx - sin(rot) * dy; v = cv + sin(rot) * dx + cos(rot) * dy }
            val a = eyeVis * flick * (1f - dim)
            if (mirror) { P.quad(13f, u, 2f * vFloor - v, r * 2.2f, r * 2.2f, 0f, 1f, .3f, .05f, a * heat * reflA * 1.6f); continue }
            P.quad(13f, u, v, r * 2.6f, r * 2.6f, 0f, 1f, .28f + .1f * (1f - anger), .04f, a * heat * .7f)
            P.quad(13f, u, v, r * .8f, r * .8f, 0f, 1f, .75f, .4f, a * min(1f, heat) * .9f)
        }
    }

    private fun drawBall(P: Pet3D) {
        val t = time % 60f
        P.param(0f)
        P.quad(13f, ballU, ballV, ballR * 3.4f, ballR * 3.4f, 0f, 1f, .42f, .1f, .55f * ballK)
        P.param(t, (.3f * bass + .5f * beatPulse + .5f * anger + (if (charging && battery >= .995f) .4f else 0f)).coerceAtMost(1f), 0f, 0f)
        P.quad(14f, ballU, ballV, ballR * 1.3f, ballR * 1.3f, 0f, 1f, .96f, .86f, min(1f, ballK * 1.4f))
        if (charging && ballK > .35f && ball != Ball.KICKED) {
            val pct = (battery * 100f + .5f).toInt().coerceIn(0, 100)
            ensurePct(pct)
            if (pctTex != 0) P.texQuad(pctTex, ballU, ballV - ballR * .02f, ballR * .95f, ballR * .475f, ((ballK - .35f) / .4f).coerceIn(0f, 1f))
        }
    }
    /** World position of a free fireball (the return trip eases from where it was to his hands). */
    private fun retPos(out: FloatArray) {
        if (ball == Ball.RETURN) {
            m2w(handMidFwd(), tmpR)
            val k = (ballT / .55f).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
            for (i in 0 until 3) out[i] = retFrom[i] + (tmpR[i] - retFrom[i]) * k
            out[1] += sin(k * PI.toFloat()) * .25f
        } else for (i in 0 until 3) out[i] = bw[i]
    }
    private val tmpR = FloatArray(3); private val hmF = FloatArray(3)
    private fun handMidFwd(): FloatArray { hmF[0] = handMid[0]; hmF[1] = handMid[1] - .1f; hmF[2] = handMid[2] + .04f; return hmF }

    // ---------------------------------------------------------------- textures
    /** The battery level as a texture (only redrawn when it changes): white-hot digits with an amber glow. */
    private fun ensurePct(pct: Int) {
        if (pct == pctShown && pctTex != 0) return
        val bw = 256; val bh = 128
        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val base = try { context.resources.getFont(app.pulsify.R.font.jakarta) } catch (_: Exception) { Typeface.DEFAULT_BOLD }
        val tf = if (android.os.Build.VERSION.SDK_INT >= 28) Typeface.create(base, 800, false) else Typeface.create(base, Typeface.BOLD)
        val txt = "$pct%"
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = tf; textAlign = Paint.Align.CENTER; textSize = if (txt.length > 3) 76f else 88f }
        val y = bh / 2f - (p.descent() + p.ascent()) / 2f
        p.color = 0xFFFF7A1A.toInt(); p.setShadowLayer(16f, 0f, 0f, 0xFFFF5A00.toInt()); cv.drawText(txt, bw / 2f, y, p)
        p.clearShadowLayer(); p.style = Paint.Style.STROKE; p.strokeWidth = 7f; p.color = 0xCC5A1200.toInt(); cv.drawText(txt, bw / 2f, y, p)
        p.style = Paint.Style.FILL; p.color = 0xFFFFF6E0.toInt(); cv.drawText(txt, bw / 2f, y, p)
        pctTex = upload(bmp, pctTex)
        pctShown = pct
    }
    private fun ensureCrack() { if (crackTex == 0) crackTex = upload(makeCrack(768), 0) }
    private fun ensureScorch() { if (scorchTex == 0) scorchTex = upload(makeScorch(512), 0) }
    private fun upload(bmp: Bitmap, reuse: Int): Int {
        var t = reuse
        if (t == 0) { val ids = IntArray(1); GLES20.glGenTextures(1, ids, 0); t = ids[0] }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        // Android bitmaps are premultiplied, which is what the compositing blend wants; upside down for GL
        val flip = android.graphics.Matrix().apply { preScale(1f, -1f) }
        val up = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, flip, false)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, up, 0)
        up.recycle(); bmp.recycle()
        return t
    }

    // ---------------------------------------------------------------- bone helpers
    private val intCache = HashMap<String, IntArray>(); private val vecCache = HashMap<String, FloatArray>()
    private fun ints(m: JSONObject, k: String): IntArray = intCache.getOrPut(k) { val a = m.optJSONArray(k); if (a == null) IntArray(0) else IntArray(a.length()) { a.getInt(it) } }
    private fun vec(m: JSONObject, k: String): FloatArray = vecCache.getOrPut(k) { val a = m.optJSONArray(k); if (a == null) FloatArray(3) else FloatArray(3) { a.getDouble(it).toFloat() } }
    private val pivRing = Array(6) { FloatArray(3) }; private var pivI = 0
    /** A rest-pose point carried by bone [b] in pose [M]. */
    private fun piv3(M: FloatArray, b: Int, r: FloatArray): FloatArray {
        val o = b * 12; val out = pivRing[pivI]; pivI = (pivI + 1) % pivRing.size
        for (i in 0 until 3) out[i] = M[o + i * 4] * r[0] + M[o + i * 4 + 1] * r[1] + M[o + i * 4 + 2] * r[2] + M[o + i * 4 + 3]
        return out
    }
    private val pivTmp = FloatArray(3)
    /** A rest-pose point carried by bone [b] in a clip frame starting at [o]. */
    private fun pivAt(M: FloatArray, o: Int, b: Int, r: FloatArray): FloatArray {
        val q = o + b * 12
        for (i in 0 until 3) pivTmp[i] = M[q + i * 4] * r[0] + M[q + i * 4 + 1] * r[1] + M[q + i * 4 + 2] * r[2] + M[q + i * 4 + 3]
        return pivTmp
    }
    /** Turns bones about the model's vertical axis through bone [b]'s posed pivot. */
    private fun rotWorldZ(M: FloatArray, list: IntArray, b: Int, pivRest: FloatArray, a: Float) {
        val p = piv3(M, b, pivRest); tmpP[0] = p[0]; tmpP[1] = p[1]; tmpP[2] = p[2]; rot3(M, list, tmpP, 0f, 0f, 1f, a)
    }
    /** Turns bones about one of bone [b]'s own axes (as posed) through its pivot: a hinge that moves with it. */
    private fun rotLocal(M: FloatArray, list: IntArray, b: Int, pivRest: FloatArray, ax: Float, ay: Float, az: Float, a: Float) {
        if (abs(a) < 1e-4f) return
        val p = piv3(M, b, pivRest); val o = b * 12
        var x = M[o] * ax + M[o + 1] * ay + M[o + 2] * az
        var y = M[o + 4] * ax + M[o + 5] * ay + M[o + 6] * az
        var z = M[o + 8] * ax + M[o + 9] * ay + M[o + 10] * az
        val l = sqrt(x * x + y * y + z * z).let { if (it < 1e-6f) 1f else it }; x /= l; y /= l; z /= l
        tmpP[0] = p[0]; tmpP[1] = p[1]; tmpP[2] = p[2]
        rot3(M, list, tmpP, x, y, z, a)
    }
    private val tmpP = FloatArray(3)
    private val rotM = FloatArray(9)
    private fun rot3(M: FloatArray, list: IntArray, p: FloatArray, x: Float, y: Float, z: Float, a: Float) {
        if (abs(a) < 1e-4f) return
        val c = cos(a); val s = sin(a); val t = 1 - c
        val R = rotM; R[0] = t * x * x + c; R[1] = t * x * y - s * z; R[2] = t * x * z + s * y; R[3] = t * x * y + s * z; R[4] = t * y * y + c; R[5] = t * y * z - s * x; R[6] = t * x * z - s * y; R[7] = t * y * z + s * x; R[8] = t * z * z + c
        val p0 = p[0]; val p1 = p[1]; val p2 = p[2]
        for (b in list) {
            val o = b * 12
            for (col in 0 until 3) {
                val v0 = M[o + col]; val v1 = M[o + 4 + col]; val v2 = M[o + 8 + col]
                M[o + col] = R[0] * v0 + R[1] * v1 + R[2] * v2; M[o + 4 + col] = R[3] * v0 + R[4] * v1 + R[5] * v2; M[o + 8 + col] = R[6] * v0 + R[7] * v1 + R[8] * v2
            }
            val v0 = M[o + 3] - p0; val v1 = M[o + 7] - p1; val v2 = M[o + 11] - p2
            M[o + 3] = R[0] * v0 + R[1] * v1 + R[2] * v2 + p0; M[o + 7] = R[3] * v0 + R[4] * v1 + R[5] * v2 + p1; M[o + 11] = R[6] * v0 + R[7] * v1 + R[8] * v2 + p2
        }
    }

    private fun wrap(a: Float): Float { var x = a; val tau = (2 * PI).toFloat(); while (x > PI) x -= tau; while (x < -PI) x += tau; return x }

    companion object {
        /** Cracked glass: a shattered impact point, jagged radial cracks with branches, and rings between them. */
        internal fun makeCrack(n: Int, seed: Int = Random.nextInt()): Bitmap {
            val rnd = Random(seed)
            val bmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp); val cx = n / 2f; val cy = n / 2f; val R = n * .48f
            val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = 0x55A8C8FF; maskFilter = BlurMaskFilter(n * .006f, BlurMaskFilter.Blur.NORMAL) }
            val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = 0xF0F4F8FF.toInt() }
            val rings = floatArrayOf(.16f, .33f, .55f)
            val arms = 9 + rnd.nextInt(5)
            val ringPts = Array(rings.size) { arrayOfNulls<FloatArray>(arms) }
            val paths = ArrayList<Pair<Path, Float>>()
            for (i in 0 until arms) {
                var a = i * 6.2832f / arms + (rnd.nextFloat() - .5f) * .45f
                val len = R * (.55f + .45f * rnd.nextFloat())
                var x = cx; var y = cy; var r = 0f
                val p = Path(); p.moveTo(x, y)
                var ri = 0
                while (r < len) {
                    val step = n * (.03f + .05f * rnd.nextFloat())
                    a += (rnd.nextFloat() - .5f) * .22f
                    x += cos(a) * step; y += sin(a) * step; r = hypot(x - cx, y - cy)
                    p.lineTo(x, y)
                    while (ri < rings.size && r > rings[ri] * R * 1.6f) { ringPts[ri][i] = floatArrayOf(x, y); ri++ }
                    if (rnd.nextFloat() < .18f && r > R * .12f) {
                        // a branch
                        val b = Path(); b.moveTo(x, y); var bx = x; var by = y; var ba = a + (if (rnd.nextBoolean()) 1 else -1) * (.4f + .5f * rnd.nextFloat())
                        repeat(2 + rnd.nextInt(4)) { ba += (rnd.nextFloat() - .5f) * .6f; val s = n * (.015f + .025f * rnd.nextFloat()); bx += cos(ba) * s; by += sin(ba) * s; b.lineTo(bx, by) }
                        paths += b to (1f - r / R) * .6f + .3f
                    }
                }
                paths += p to 1f
            }
            for (ri in rings.indices) for (i in 0 until arms) {
                val a = ringPts[ri][i] ?: continue; val b = ringPts[ri][(i + 1) % arms] ?: continue
                if (rnd.nextFloat() > .85f - ri * .2f) continue
                val p = Path(); p.moveTo(a[0], a[1])
                val mx = (a[0] + b[0]) / 2f + (rnd.nextFloat() - .5f) * n * .03f; val my = (a[1] + b[1]) / 2f + (rnd.nextFloat() - .5f) * n * .03f
                p.lineTo(mx, my); p.lineTo(b[0], b[1])
                paths += p to .55f
            }
            for ((p, k) in paths) { glow.strokeWidth = n * .012f * k; c.drawPath(p, glow) }
            for ((p, k) in paths) { line.strokeWidth = max(1.2f, n * .0032f * k); line.alpha = (240 * (.55f + .45f * k)).toInt(); c.drawPath(p, line) }
            // the shattered centre
            val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCEAF2FF.toInt(); maskFilter = BlurMaskFilter(n * .01f, BlurMaskFilter.Blur.NORMAL) }
            c.drawCircle(cx, cy, n * .018f, dot)
            val shard = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xDDF4F8FF.toInt(); strokeWidth = max(1f, n * .0025f) }
            repeat(10) { val a = rnd.nextFloat() * 6.28f; val r0 = n * .01f; val r1 = n * (.03f + .04f * rnd.nextFloat()); c.drawLine(cx + cos(a) * r0, cy + sin(a) * r0, cx + cos(a) * r1, cy + sin(a) * r1, shard) }
            return bmp
        }

        /** A burn left on the glass by a fireball: glowing splatter and streaks around a dark core. */
        internal fun makeScorch(n: Int, seed: Int = Random.nextInt()): Bitmap {
            val rnd = Random(seed)
            val bmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp); val cx = n / 2f; val cy = n / 2f
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            // streaks flung outwards
            repeat(46) {
                val a = rnd.nextFloat() * 6.2832f; val len = n * (.18f + .3f * rnd.nextFloat()); val w0 = n * (.012f + .02f * rnd.nextFloat())
                val steps = 48
                for (k in 0 until steps) {
                    val f = k / (steps - 1f); val r = n * .07f + len * f
                    p.color = android.graphics.Color.argb((60 * (1f - f)).toInt(), 255, (110 + 90 * (1f - f)).toInt(), (30 + 40 * (1f - f)).toInt())
                    c.drawCircle(cx + cos(a) * r, cy + sin(a) * r, w0 * (1f - f * .85f) * .7f, p)
                }
            }
            // droplets
            repeat(30) {
                val a = rnd.nextFloat() * 6.2832f; val r = n * (.12f + .34f * rnd.nextFloat() * rnd.nextFloat() * 1.6f).coerceAtMost(n * .46f)
                p.color = android.graphics.Color.argb(120 + rnd.nextInt(120), 255, 120 + rnd.nextInt(100), 40)
                c.drawCircle(cx + cos(a) * r, cy + sin(a) * r, n * (.004f + .01f * rnd.nextFloat()), p)
            }
            // the hot ring and the charred core
            p.shader = android.graphics.RadialGradient(cx, cy, n * .2f, intArrayOf(0xFF2A0800.toInt(), 0xE0FF7A1A.toInt(), 0x00FF5000), floatArrayOf(.35f, .62f, 1f), android.graphics.Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, n * .2f, p); p.shader = null
            return bmp
        }
    }
}
