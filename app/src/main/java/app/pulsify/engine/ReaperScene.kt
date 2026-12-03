package app.pulsify.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.opengl.GLES20
import android.opengl.GLUtils
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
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
 * Reaper: a little skeleton reaper alone on a black mirror stage, ringed by candle flames, filmed by a camera
 * that orbits him in real 3D.
 *
 *  - He looks at you: his body turns to face the camera wherever it goes, his head and eyes follow it.
 *  - Touch the screen: his head turns to your finger.
 *  - Swipe: the camera swings round the stage, and he goes to where your finger left the screen — a few
 *    steps for a short swipe, a run for a long one. Page swipes on the home screen swing the camera too.
 *  - Tap him: a slash, a kick or a laugh. Tap the floor: he walks there. Hold: he runs up to you.
 *  - Charging: he conjures a fireball between his hands with the battery level burning inside it.
 *  - Music: he dances at the song's tempo (the fireball floats over his head if he is charging).
 *
 * World space is GL-like: x right, y up, z towards the camera's starting place; the stage centre is the origin.
 * The model (Blender units, z up) is drawn by [Pet3D] into its own sprite and stamped where the perspective
 * camera sees his feet, at the size it sees him.
 */
class ReaperScene(private val context: Context) : Creature {
    override var listener: SceneListener? = null
    override var bottomInset = 0f
    override val busy: Boolean
        get() = act != Act.IDLE || fingerOn || abs(camV) > .02f || abs(dollyV) > .02f || (ball > .01f && ball < .99f) || turning

    override val swipeCooldownMs: Long get() = 0L

    private val pet = Pet3D(context)
    private var meta: JSONObject? = null
    private var w = 1; private var h = 1; private var halfW = .5f; private var halfH = 1f

    // ---------------------------------------------------------------- camera
    private var camYaw = 0f; private var camV = 0f; private var camGoal = 0f
    private var dolly = 1f; private var dollyV = 0f
    private val camPos = FloatArray(3); private val fwd = FloatArray(3); private val right = FloatArray(3); private val up = FloatArray(3)
    private var focal = 2.64f
    private var S = 1f                 // u-units per world unit at depth 1
    private var shiftV = 0f            // the view is lifted while the Studio dock covers the bottom

    // ---------------------------------------------------------------- the reaper
    private enum class Act { IDLE, MOVE, ACTION, CONJURE, DANCE }
    private var act = Act.IDLE
    private var px = 0f; private var pz = 0.15f; private var hdg = 0f
    private var goalX = 0f; private var goalZ = 0f; private var running = false; private var moveSpeed = 0f
    private var turning = false
    private var comp = 0f; private var danceFacing = 0f
    private var actionEnds = 0f
    private var nextLife = 6f
    private var stroll = false

    // clips
    private var cur: PetClip? = null; private var curT = 0f; private var rate = 1f
    private var from: PetClip? = null; private var fromT = 0f; private var fromRate = 1f; private var fade = 1f; private var fadeLen = .3f
    private val matA = FloatArray(Pet3D.MAX_BONES * 12); private val matB = FloatArray(Pet3D.MAX_BONES * 12)
    private val ctl = FloatArray(12); private val ctlB = FloatArray(12)
    private var walkSpeed = .4377f; private var runSpeed = 1.4954f
    private val dances = listOf("DanceNight", "DanceHipHop", "DanceCardio", "DancePop", "DanceHipHop2")
    private var danceIdx = 0; private var danceAt = 0f

    // head / eyes / jaw
    private var headYaw = 0f; private var headYawV = 0f; private var headPitch = 0f; private var headPitchV = 0f
    private var jaw = 0f; private var laughT = -9f
    private var blinkT = 0f; private var nextBlink = 2f
    private var lookAround = -9f; private var lookAroundX = 0f; private var lookAroundY = 0f

    // input
    private var fingerOn = false; private var fx = .5f; private var fy = .5f; private var fingerAt = -9f
    private var downX = 0f; private var downY = 0f; private var downAt = 0f; private var lastFingerSwipe = -9f

    // music, battery
    private var time = 0f
    private var music = false; private var bass = 0f; private var treble = 0f; private var beatArmed = true; private var beatPulse = 0f
    private var charging = false; private var battery = 1f
    private var demoDanceUntil = -9f; private var demoBallUntil = -9f

    // the fireball
    private var ball = 0f; private var ballFloat = 0f
    private val ballM = FloatArray(3)                       // in model space (Blender)
    private var ballU = 0f; private var ballV = 0f; private var ballR = 0f; private var ballVisible = false
    private var pctTex = 0; private var pctShown = -1

    // world-space embers and the candle ring
    private class Ember(var x: Float, var y: Float, var z: Float, var vy: Float, var life: Float, val s: Float, val ph: Float, val hot: Boolean)
    private val embers = ArrayList<Ember>()
    private val CANDLES = 7; private val RING = 1.25f
    private val candleSeed = FloatArray(CANDLES) { Random.nextFloat() * 10f }

    override fun onSurfaceCreated() {
        pet.create(); cur = null; pctTex = 0; pctShown = -1
        meta = try { JSONObject(context.assets.open("pets/reaper2.json").bufferedReader().use { it.readText() }) } catch (_: Exception) { null }
        meta?.optJSONObject("speed")?.let { sp -> walkSpeed = sp.optDouble("Walk", .4377).toFloat(); runSpeed = sp.optDouble("Run", 1.4954).toFloat() }
    }
    override fun onSurfaceChanged(width: Int, height: Int) {
        w = max(1, width); h = max(1, height); val m = min(w, h).toFloat(); halfW = .5f * w / m; halfH = .5f * h / m
    }
    override fun release() {
        pet.release(); cur = null
        if (pctTex != 0) GLES20.glDeleteTextures(1, intArrayOf(pctTex), 0)
        pctTex = 0; pctShown = -1
    }

    private fun ensure() {
        if (pet.loaded == "reaper2" && cur != null) return
        pet.load("reaper2"); cur = null; from = null; play("Idle")
    }

    private fun play(n: String, r: Float = 1f, blend: Float = .3f, at: Float = 0f) {
        val c = pet.clips[n] ?: return
        if (cur === c) { rate = r; return }
        from = cur; fromT = curT; fromRate = rate; fade = if (cur != null) 0f else 1f; fadeLen = blend
        cur = c; curT = at; rate = r
    }
    private val clipName get() = cur?.name ?: ""
    private fun clipDone() = cur?.let { !it.loop && curT >= it.duration - .03f } ?: true

    // ---------------------------------------------------------------- camera maths
    private fun setupCamera() {
        val d = 4.3f * dolly
        val camH = 1.75f + .25f * min(1f, abs(camV) * .5f)
        camPos[0] = d * sin(camYaw); camPos[1] = camH; camPos[2] = d * cos(camYaw)
        val tx = 0f; val ty = .48f; val tz = 0f
        fwd[0] = tx - camPos[0]; fwd[1] = ty - camPos[1]; fwd[2] = tz - camPos[2]
        norm(fwd)
        // right = fwd x up(0,1,0)
        right[0] = -fwd[2]; right[1] = 0f; right[2] = fwd[0]; norm(right)
        // up = right x fwd
        up[0] = right[1] * fwd[2] - right[2] * fwd[1]; up[1] = right[2] * fwd[0] - right[0] * fwd[2]; up[2] = right[0] * fwd[1] - right[1] * fwd[0]
        // the reaper (1 unit tall) fills about 30 % of the screen height when he stands in the middle
        focal = 2.64f
        S = focal * halfH
        shiftV = bottomInset * halfH * .9f
    }
    private fun norm(v: FloatArray) { val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).let { if (it < 1e-6f) 1f else it }; v[0] /= l; v[1] /= l; v[2] /= l }
    private val pr = FloatArray(3)
    /** World point -> screen (u, v in the quad units of [Pet3D]) and depth. Returns false behind the camera. */
    private fun project(x: Float, y: Float, z: Float): Boolean {
        val dx = x - camPos[0]; val dy = y - camPos[1]; val dz = z - camPos[2]
        val zc = dx * fwd[0] + dy * fwd[1] + dz * fwd[2]
        if (zc < .05f) return false
        val xc = dx * right[0] + dy * right[1] + dz * right[2]
        val yc = dx * up[0] + dy * up[1] + dz * up[2]
        pr[0] = xc * S / zc; pr[1] = yc * S / zc + shiftV; pr[2] = zc
        return true
    }
    private val hit = FloatArray(2)
    /** Screen (normalised, y down) -> where that ray meets the floor; far rays end on the far side of the stage. */
    private fun floorAt(nx: Float, ny: Float): FloatArray {
        val u = (nx - .5f) * 2f * halfW; val v = (.5f - ny) * 2f * halfH - shiftV
        val rx = fwd[0] + right[0] * u / S + up[0] * v / S
        val ry = fwd[1] + right[1] * u / S + up[1] * v / S
        val rz = fwd[2] + right[2] * u / S + up[2] * v / S
        if (ry > -.02f) {
            // above the horizon: the far edge of the stage in that direction
            val l = hypot(rx, rz).coerceAtLeast(1e-4f)
            hit[0] = camPos[0] + rx / l * 5.5f; hit[1] = camPos[2] + rz / l * 5.5f
        } else {
            val t = -camPos[1] / ry
            hit[0] = camPos[0] + rx * t; hit[1] = camPos[2] + rz * t
        }
        return hit
    }
    /** Keeps a spot on the stage and inside the picture the camera will settle on ([yaw]). */
    private fun clampGoal(x: Float, z: Float, yaw: Float): FloatArray {
        // the stage in the camera's terms: sideways (lat) and towards it (near)
        val sx = sin(yaw); val cz = cos(yaw)
        var near = x * sx + z * cz
        var lat = x * cz - z * sx
        near = near.coerceIn(-1.15f, 1.0f)
        val depth = 4.3f - near
        val maxLat = (halfW * .72f) * depth / (focal * halfH) * .95f
        lat = lat.coerceIn(-maxLat, maxLat)
        val r = hypot(near, lat); if (r > 1.15f) { near *= 1.15f / r; lat *= 1.15f / r }
        hit[0] = near * sx + lat * cz; hit[1] = near * cz - lat * sx
        return hit
    }
    /** Direction (heading angle) from a floor spot to the camera. */
    private fun toCamera(x: Float, z: Float) = atan2(camPos[0] - x, camPos[2] - z)

    // ---------------------------------------------------------------- input
    private fun onBody(nx: Float, ny: Float): Boolean {
        if (!project(px, 0f, pz)) return false
        val fu = pr[0]; val fv = pr[1]; val k = S / pr[2]
        val u = (nx - .5f) * 2f * halfW; val v = (.5f - ny) * 2f * halfH
        return abs(u - fu) < .3f * k && v > fv - .05f * k && v < fv + 1.05f * k
    }
    override fun touchDown(nx: Float, ny: Float): Boolean {
        fingerOn = true; fx = nx; fy = ny; fingerAt = time
        downX = nx; downY = ny; downAt = time
        return true
    }
    override fun touchMove(nx: Float, ny: Float): Boolean { fx = nx; fy = ny; fingerAt = time; return true }
    override fun touchUp(): Boolean {
        fingerOn = false; fingerAt = time
        val dx = fx - downX; val dy = fy - downY; val d = hypot(dx * halfW / max(halfW, halfH) * 2f, dy)
        if (d > .07f && time - downAt < 1.2f) swipeTo(dx, fx, fy, d)
        return true
    }
    /** A finger swipe: the camera swings with it, and he heads for the spot where the finger left the screen. */
    private fun swipeTo(dx: Float, ux: Float, uy: Float, dist: Float) {
        lastFingerSwipe = time
        val turn = -dx * 2.3f
        camGoal += if (abs(turn) < .25f) .25f * sign(turn) else turn.coerceIn(-1.4f, 1.4f)
        if (abs(dx) < .02f) camGoal += .35f
        // where the finger ended, on the floor as the settled camera will see it
        val saved = camYaw; camYaw = camGoal; setupCamera()
        val f = floorAt(ux, uy); val g = clampGoal(f[0], f[1], camGoal)
        camYaw = saved; setupCamera()
        moveTo(g[0], g[1], run = dist > .32f)
    }
    override fun tapAt(nx: Float, ny: Float): Boolean {
        if (act == Act.CONJURE || act == Act.DANCE) { laughT = time; return true }
        if (onBody(nx, ny)) { strike(); return true }
        val f = floorAt(nx, ny); val g = clampGoal(f[0], f[1], camYaw)
        if (hypot(g[0] - px, g[1] - pz) > .12f) moveTo(g[0], g[1], run = false) else laughT = time
        return true
    }
    override fun longPressAt(nx: Float, ny: Float): Boolean { comeHere(); return true }
    override fun greet() { if (act == Act.IDLE) laughT = time }
    override fun screenOn(locked: Boolean) {
        dolly = 1.3f; dollyV = 0f
        if (act == Act.MOVE) { act = Act.IDLE; play("Idle") }
        hdg = toCamera(px, pz)
    }
    override fun swiped(dir: Float, fast: Boolean) {
        // page swipes (and launchers' finger swipes) also swing the camera, unless this finger swipe was just handled
        if (time - lastFingerSwipe < 1.5f) return
        camGoal += -dir * (if (fast) 1.05f else .7f)
        val a = camGoal + (Random.nextFloat() - .5f) * 1.2f
        val r = .35f + Random.nextFloat() * .5f
        val g = clampGoal(sin(a) * r, cos(a) * r, camGoal)
        if (act != Act.CONJURE && act != Act.DANCE) moveTo(g[0], g[1], run = fast)
    }
    override fun perform(trick: String): Boolean {
        when (trick) {
            "fireball" -> demoBallUntil = time + 8f
            "dance" -> demoDanceUntil = time + 14f
            "come" -> comeHere()
            "Slash", "Kick", "SpellCast" -> { if (act == Act.MOVE) stop(); startAction(trick) }
            else -> return false
        }
        return true
    }

    private fun comeHere() {
        // runs up to you: the front of the stage, in the middle
        val g = clampGoal(sin(camYaw) * .95f, cos(camYaw) * .95f, camYaw)
        moveTo(g[0], g[1], run = true)
    }
    private fun moveTo(x: Float, z: Float, run: Boolean) {
        if (act == Act.CONJURE || act == Act.DANCE) return
        goalX = x; goalZ = z; running = run && hypot(x - px, z - pz) > .45f
        act = Act.MOVE; stroll = false
    }
    private fun stop() { act = Act.IDLE; play("Idle", 1f, .25f) }
    private fun strike() {
        listener?.onBondXp(1)
        val r = Random.nextFloat()
        if (r < .35f) startAction("Slash") else if (r < .65f) startAction("Kick") else { laughT = time; burst(10, hot = false) }
    }
    private fun startAction(n: String) {
        val c = pet.clips[n] ?: return
        act = Act.ACTION; play(n, 1f, .2f)
        // the cast is long: only its start (the wind-up and the throw)
        actionEnds = time + if (n == "SpellCast") 4.6f else c.duration - .05f
        burst(8, hot = n == "SpellCast")
    }

    // ---------------------------------------------------------------- update
    override fun update(dt: Float, input: SceneInput) {
        ensure(); if (cur == null) return
        time += dt
        val a = input.audio
        music = (a.source != app.pulsify.core.AudioFrame.Source.NONE && a.level > .02f) || time < demoDanceUntil
        bass += ((if (music) max(a.bass, if (time < demoDanceUntil) .5f + .5f * sin(time * 12.6f) else 0f) else 0f) - bass) * min(1f, dt * 14f)
        treble += ((if (music) a.treble else 0f) - treble) * min(1f, dt * 10f)
        if (music && beatArmed && a.beat > .6f) { beatArmed = false; beatPulse = 1f }
        if (a.beat < .3f) beatArmed = true
        beatPulse = max(0f, beatPulse - dt * 3f)
        charging = input.charging || time < demoBallUntil
        battery = input.battery
        bpmNow = if (a.bpm in 60f..200f) a.bpm else 120f

        // the camera: a soft spring to its goal, a drone lift while it moves, the dolly back after a wake-up
        run {
            val k = 14f; val d = 2f * sqrt(k)
            camV += (k * (camGoal - camYaw) - d * camV) * dt; camYaw += camV * dt
            val k2 = 18f; val d2 = 2f * sqrt(k2) * .9f
            dollyV += (k2 * (1f - dolly) - d2 * dollyV) * dt; dolly += dollyV * dt
        }
        setupCamera()

        behave(dt)
        pose(dt)
        particles(dt)
    }

    private fun behave(dt: Float) {
        val view = toCamera(px, pz)
        turning = false
        when (act) {
            Act.MOVE -> {
                val dx = goalX - px; val dz = goalZ - pz; val dist = hypot(dx, dz)
                val runNow = running && dist > .3f
                val clipSpeed = if (runNow) runSpeed else walkSpeed
                val want = atan2(dx, dz); val diff = wrap(want - hdg)
                hdg += diff * min(1f, dt * (if (runNow) 9f else 6f))
                // feet don't slide: he only moves as fast as the steps carry him, and slows into the stop
                val align = max(0f, cos(diff)).let { it * it }
                val ease = min(1f, dist / (if (runNow) .5f else .22f)).coerceAtLeast(.35f)
                moveSpeed += (clipSpeed * align * ease - moveSpeed) * min(1f, dt * 6f)
                val step = min(dist, moveSpeed * dt)
                if (dist > 1e-4f) { px += dx / dist * step; pz += dz / dist * step }
                play(if (runNow) "Run" else "Walk", (moveSpeed / clipSpeed).coerceIn(.45f, 1.15f), .22f)
                if (dist < .04f) { moveSpeed = 0f; act = Act.IDLE; play("Idle", 1f, .3f); nextLife = 5f + Random.nextFloat() * 5f }
            }
            Act.ACTION -> {
                faceView(view, dt, 2f)
                if (time > actionEnds || clipDone()) { act = Act.IDLE; play("Idle", 1f, .35f) }
            }
            Act.CONJURE -> {
                faceView(view, dt, 3f)
                if (!charging) { act = Act.IDLE; play("Idle", 1f, .5f) }
                else if (music) startDance()
                else {
                    // the conjuring pose (from the spell, hands round the fire), breathing a little
                    if (clipName != "SpellCast") play("SpellCast", 0f, .6f, at = 5.5f)
                    rate = 0f; curT = 5.45f + .12f * sin(time * 1.3f)
                }
            }
            Act.DANCE -> {
                faceView(view, dt, 1.5f)
                if (!music) { act = if (charging) Act.CONJURE else Act.IDLE; if (act == Act.IDLE) play("Idle", 1f, .5f) }
                else {
                    val want = (bpmNow / 120f).coerceIn(.8f, 1.3f)
                    if (!clipName.startsWith("Dance") || clipDone() || time - danceAt > 20f) {
                        danceIdx = (danceIdx + 1 + Random.nextInt(dances.size - 1)) % dances.size; danceAt = time
                        play(dances[danceIdx], want, .45f)
                    }
                    rate += (want - rate) * min(1f, dt * 2f)
                }
            }
            Act.IDLE -> {
                if (music) { startDance(); return }
                if (charging) { act = Act.CONJURE; burst(16, hot = true); return }
                // stay in the picture after the camera moved
                val g = clampGoal(px, pz, camYaw)
                if (abs(camV) < .05f && hypot(g[0] - px, g[1] - pz) > .08f) { moveTo(g[0], g[1], false); return }
                val diff = wrap(view - hdg)
                if (abs(diff) > .55f || (clipName == "Walk" && abs(diff) > .08f)) {
                    // a few steps on the spot to turn round to you
                    turning = true
                    hdg += sign(diff) * min(abs(diff), dt * 3.2f)
                    play("Walk", .75f, .25f)
                } else {
                    hdg += diff * min(1f, dt * 2f)
                    if (clipName != "Idle") play("Idle", 1f, .3f)
                    nextLife -= dt
                    if (nextLife <= 0f && !fingerOn) {
                        nextLife = 7f + Random.nextFloat() * 6f
                        if (Random.nextFloat() < .45f) {
                            // a little stroll, then back to facing you
                            val ang = Random.nextFloat() * 6.283f; val r = .2f + Random.nextFloat() * .55f
                            val s = clampGoal(px + sin(ang) * r, pz + cos(ang) * r, camYaw)
                            moveTo(s[0], s[1], false); stroll = true
                        } else {
                            lookAround = time; lookAroundX = (Random.nextFloat() - .5f) * 2.2f; lookAroundY = (Random.nextFloat() - .3f) * .5f
                        }
                    }
                }
            }
        }
    }
    private var bpmNow = 120f
    private fun startDance() {
        act = Act.DANCE; danceAt = time
        danceIdx = Random.nextInt(dances.size)
        play(dances[danceIdx], 1f, .45f)
    }
    private fun faceView(view: Float, dt: Float, speed: Float) { hdg += wrap(view - hdg) * min(1f, dt * speed) }

    // ---------------------------------------------------------------- pose
    private fun pose(dt: Float) {
        val P = pet; val n = P.nBones * 12; val c = cur ?: return
        curT += dt * rate
        if (c.loop) curT %= max(.01f, c.duration)
        P.sample(c, if (c.loop) curT else min(curT, c.duration), matA, ctl)
        val f = from
        if (f != null && fade < 1f) {
            fade = min(1f, fade + dt / fadeLen); fromT += dt * fromRate
            P.sample(f, if (f.loop) fromT % f.duration else min(fromT, f.duration), matB, ctlB)
            val k = fade * fade * (3 - 2 * fade); for (i in 0 until n) P.pose[i] = matB[i] + (matA[i] - matB[i]) * k
        } else System.arraycopy(matA, 0, P.pose, 0, n)
        val M = P.pose

        // Mixamo clips turn the whole body (the slash faces away, the spell side-on): turn him back so he keeps
        // facing where he means to; the dances keep their spins and only drift back
        val raw = hipsFacing(M)
        val dancing = clipName.startsWith("Dance")
        danceFacing += wrap(raw - danceFacing) * min(1f, dt / 1.4f)
        val want = if (dancing) -danceFacing else if (clipName == "Walk" || clipName == "Run" || clipName == "Idle") 0f else -raw
        comp += wrap(want - comp) * min(1f, dt * 10f)

        val m = meta
        val view = toCamera(px, pz)
        if (m != null) {
            // where he looks: your finger, else the camera (you); walking he looks where he goes
            var ly: Float; var lp: Float
            val fingerRecent = fingerOn || time - fingerAt < 1.6f
            if (fingerRecent) {
                val t = lookTarget(fx, fy)
                ly = wrap(t[0] - (hdg)); lp = t[1]
            } else if (act == Act.MOVE) {
                ly = wrap(atan2(goalX - px, goalZ - pz) - hdg) * .5f; lp = .15f
            } else if (time - lookAround < 2.6f) {
                ly = lookAroundX; lp = lookAroundY
            } else {
                ly = wrap(view - hdg); lp = -cameraElevation()
            }
            if (act == Act.DANCE) { ly *= .3f; lp *= .3f }
            ly = ly.coerceIn(-1.15f, 1.15f); lp = lp.coerceIn(-.55f, .45f)
            run {
                val k = 60f; val d = 2f * sqrt(k)
                headYawV += (k * (ly - headYaw) - d * headYawV) * dt; headYaw += headYawV * dt
                headPitchV += (k * (lp - headPitch) - d * headPitchV) * dt; headPitch += headPitchV * dt
            }
            // jaw: shut unless he laughs, strikes, runs or sings along
            val lt = time - laughT
            val open = when {
                lt < 1.3f -> .25f + .55f * abs(sin(lt * 15f)) * (1f - lt / 1.3f)
                act == Act.ACTION && (clipName == "Slash" || clipName == "Kick") -> .55f
                act == Act.ACTION -> .35f
                act == Act.DANCE -> (bass * .8f).coerceIn(0f, .7f)
                act == Act.MOVE && running -> .3f
                act == Act.CONJURE -> .12f + .06f * sin(time * 2f)
                else -> 0f
            }
            jaw += (open - jaw) * min(1f, dt * 16f)
            if (m.has("jaw")) rotLocal(M, ints(m, "jaw"), m.optInt("jawBone"), vec(m, "jawPivot"), 1f, 0f, 0f, -.44f * (1f - jaw))
            // head: yaw about the vertical (neck 40 %, head 60 %), pitch about the head's own sideways axis
            rotWorldZ(M, ints(m, "neck"), m.optInt("neckBone"), vec(m, "neckPivot"), headYaw * .4f)
            rotWorldZ(M, ints(m, "head"), m.optInt("headBone"), vec(m, "headPivot"), headYaw * .6f)
            rotLocal(M, ints(m, "neck"), m.optInt("neckBone"), vec(m, "neckPivot"), 1f, 0f, 0f, headPitch * .35f)
            rotLocal(M, ints(m, "head"), m.optInt("headBone"), vec(m, "headPivot"), 1f, 0f, 0f, headPitch * .65f)
            if (lt < 1.3f) rotLocal(M, ints(m, "head"), m.optInt("headBone"), vec(m, "headPivot"), 0f, 1f, 0f, .18f * sin(lt * 9f) * (1f - lt / 1.3f))
        }

        // eyes: the irises follow what the head can't, a blink now and then
        nextBlink -= dt; if (nextBlink < 0) { blinkT = 1f; nextBlink = 2f + Random.nextFloat() * 3.5f; if (Random.nextFloat() < .2f) nextBlink = .25f }
        blinkT = max(0f, blinkT - dt * 7f)
        val bl = max(ctl[0], sin(blinkT * PI.toFloat()))
        val ex = (headYaw * .45f).coerceIn(-.55f, .55f); val ey = (-headPitch * .7f + .1f).coerceIn(-.5f, .5f)
        P.eyeL[0] = bl; P.eyeL[1] = ex; P.eyeL[2] = ey; P.eyeL[3] = ctl[8] - .15f
        P.eyeR[0] = max(ctl[1], bl); P.eyeR[1] = ex; P.eyeR[2] = ey; P.eyeR[3] = ctl[8] - .15f
        P.mouthOpen = 1f; P.mood[0] = 0f; P.mood[1] = 1f + .25f * beatPulse
        P.lean = 0f; P.pivot = 0f; P.bend[0] = 0f; P.bend[1] = 0f; P.bend[2] = 0f; P.bend[3] = -1f; P.squash = ctl[11]
        P.glow = .7f + .3f * sin(time * 2.1f) + 1.4f * bass + .8f * ball

        // the fireball: grows between his hands while charging; floats over his head while he dances or walks
        val wantBall = if (charging && (act == Act.CONJURE || act == Act.DANCE || act == Act.MOVE)) 1f else 0f
        ball += (wantBall - ball) * min(1f, dt * (if (wantBall > ball) 1.6f else 4f))
        if (wantBall < .5f && ball in .05f..0.6f && Random.nextFloat() < dt * 30f) burst(1, hot = true)
        val floatWant = if (act == Act.CONJURE && clipName == "SpellCast") 0f else 1f
        ballFloat += (floatWant - ballFloat) * min(1f, dt * 3f)
        if (m != null && m.has("handL") && m.has("handR")) {
            val hl = piv3(M, m.optInt("handL"), vec(m, "handLPivot")); val hlx = hl[0]; val hly = hl[1]; val hlz = hl[2]
            val hr = piv3(M, m.optInt("handR"), vec(m, "handRPivot"))
            val hx = (hlx + hr[0]) * .5f; val hy = (hly + hr[1]) * .5f - .07f; val hz = (hlz + hr[2]) * .5f + .03f
            val hd = piv3(M, m.optInt("headBone"), vec(m, "headPivot"))
            val ox = hd[0]; val oy = hd[1]; val oz = hd[2] + .5f + .03f * sin(time * 2.4f) + .05f * beatPulse
            ballM[0] = hx + (ox - hx) * ballFloat; ballM[1] = hy + (oy - hy) * ballFloat; ballM[2] = hz + (oz - hz) * ballFloat
        }
    }
    /** Heading of the hips in a pose (radians; 0 = facing as at rest). */
    private fun hipsFacing(M: FloatArray): Float {
        // bone 0's rotation applied to the rest forward (Blender -y): its direction in the ground plane
        val fx = -M[1]; val fy = -M[5]
        return atan2(fx, -fy)
    }
    private fun cameraElevation(): Float {
        val dx = camPos[0] - px; val dz = camPos[2] - pz
        return atan2(camPos[1] - .85f, hypot(dx, dz))
    }
    private val lt2 = FloatArray(2)
    /** The point on a plane through him (facing the camera) under a screen position: its heading and how high. */
    private fun lookTarget(nx: Float, ny: Float): FloatArray {
        val u = (nx - .5f) * 2f * halfW; val v = (.5f - ny) * 2f * halfH - shiftV
        val rx = fwd[0] + right[0] * u / S + up[0] * v / S
        val ry = fwd[1] + right[1] * u / S + up[1] * v / S
        val rz = fwd[2] + right[2] * u / S + up[2] * v / S
        // plane through his head, normal = the camera's forward
        val hx = px; val hy = .85f; val hz = pz
        val den = rx * fwd[0] + ry * fwd[1] + rz * fwd[2]
        val t = ((hx - camPos[0]) * fwd[0] + (hy - camPos[1]) * fwd[1] + (hz - camPos[2]) * fwd[2]) / max(1e-4f, den)
        val tx = camPos[0] + rx * t; val ty = camPos[1] + ry * t; val tz = camPos[2] + rz * t
        // a little towards the camera too, so he looks out of the screen at your finger
        val ax = tx + (camPos[0] - tx) * .25f; val az = tz + (camPos[2] - tz) * .25f; val ay = ty + (camPos[1] - ty) * .25f
        lt2[0] = atan2(ax - px, az - pz)
        lt2[1] = -atan2(ay - hy, hypot(ax - px, az - pz))
        return lt2
    }

    // ---------------------------------------------------------------- particles
    private fun burst(n: Int, hot: Boolean) {
        repeat(n) {
            val a = Random.nextFloat() * 6.283f; val r = .1f + Random.nextFloat() * .35f
            embers += Ember(px + sin(a) * r, .05f + Random.nextFloat() * .6f, pz + cos(a) * r, .25f + Random.nextFloat() * .45f, 1f,
                .010f + Random.nextFloat() * .016f, Random.nextFloat() * 6f, hot)
        }
    }
    private fun particles(dt: Float) {
        if (Random.nextFloat() < dt * (1.5f + 25f * treble + 3f * ball)) burst(1, hot = ball > .3f && Random.nextBoolean())
        val it = embers.iterator()
        while (it.hasNext()) {
            val e = it.next(); e.y += e.vy * dt; e.x += sin(time * 1.3f + e.ph) * .05f * dt; e.life -= dt / 3.2f
            if (e.life <= 0f) it.remove()
        }
        if (embers.size > 90) embers.subList(0, embers.size - 90).clear()
    }

    // ---------------------------------------------------------------- draw
    private val vp = IntArray(4)
    private val feetBox = floatArrayOf(0f, 0f, 0f); private val sprOut = FloatArray(2)
    private val gl3 = FloatArray(3)
    private class Flame(var u: Float, var v: Float, var z: Float, var k: Float, var i: Int)
    private val flames = Array(CANDLES) { Flame(0f, 0f, 0f, 0f, it) }
    private val order = ArrayList<Flame>(CANDLES)

    override fun draw(input: SceneInput) {
        if (cur == null) return
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, vp, 0)
        val P = pet
        val m = min(vp[2], vp[3])
        // where he stands, and how big the camera sees him
        if (!project(px, 0f, pz)) return
        val feetU = pr[0]; val feetV = pr[1]
        project(px, .5f, pz); val kBody = S / pr[2]
        val bodyDepth = pr[2]
        val view = toCamera(px, pz)
        P.yaw = wrap(hdg + comp - view)
        // the sprite camera looks down at him as steeply as ours does
        P.camSlope = kotlin.math.tan(atan2(camPos[1] - .5f, hypot(camPos[0] - px, camPos[2] - pz))).coerceIn(.05f, .6f)
        // lights, in the sprite's space (turned with the view): cold moonlight from the front left, a violet rim
        val la = -view
        val lx = -.45f; val ly = .85f; val lz = .5f
        val c0 = cos(la); val s0 = sin(la)
        P.lightDir[0] = c0 * lx + s0 * lz; P.lightDir[1] = ly; P.lightDir[2] = -s0 * lx + c0 * lz
        val pulse = .5f * bass + .3f * beatPulse
        P.keyCol[0] = .62f; P.keyCol[1] = .66f; P.keyCol[2] = .86f
        P.rimCol[0] = .62f + .3f * pulse; P.rimCol[1] = .34f; P.rimCol[2] = 1f
        P.ambCol[0] = .16f + .12f * ball; P.ambCol[1] = .13f + .05f * ball; P.ambCol[2] = .2f
        if (ball > .01f) {
            P.toGl(ballM[0], ballM[1], ballM[2], gl3)
            P.ptPos[0] = gl3[0]; P.ptPos[1] = gl3[1]; P.ptPos[2] = gl3[2]
            val fl = ball * (1.9f + .35f * sin(time * 17f) * sin(time * 7.3f))
            P.ptCol[0] = 1f * fl; P.ptCol[1] = .42f * fl; P.ptCol[2] = .1f * fl
        } else { P.ptCol[0] = 0f; P.ptCol[1] = 0f; P.ptCol[2] = 0f }

        val boxHalf = P.boxR * kBody
        P.ensureSprite(min(2048, (boxHalf * 2f * m * 1.2f).toInt()))
        P.render()
        // the sprite goes where its feet land on his feet
        P.projectBox(feetBox, sprOut)
        val cu = feetU - sprOut[0] * boxHalf; val cv = feetV - sprOut[1] * boxHalf
        val feetT = (sprOut[1] + 1f) * .5f
        ballVisible = false
        if (ball > .01f) {
            P.projectBox(ballM, sprOut)
            ballU = cu + sprOut[0] * boxHalf; ballV = cv + sprOut[1] * boxHalf
            ballR = (.12f + .03f * battery) * ball * kBody * (1f + .06f * beatPulse); ballVisible = true
        }

        // candles round the stage, sorted by depth: the ones behind him first
        for (f in flames) {
            val a = f.i * 6.2832f / CANDLES + .35f
            if (project(sin(a) * RING, .13f, cos(a) * RING)) { f.u = pr[0]; f.v = pr[1]; f.z = pr[2]; f.k = S / pr[2] } else f.z = -1f
        }
        order.clear(); for (f in flames) if (f.z > 0f) order += f
        order.sortByDescending { it.z }

        P.beginFx()
        // the stage floor: a dark pool and a rune circle that stays put in the world
        run {
            project(0f, 0f, 0f); val cu0 = pr[0]; val cz0 = pr[2]
            val R = RING / .62f
            val sx = sin(camYaw); val cz = cos(camYaw)
            project(sx * R, 0f, cz * R); val vNear = pr[1]
            project(-sx * R, 0f, -cz * R); val vFar = pr[1]
            val hw = R * S / cz0; val hh = (vFar - vNear) * .5f
            P.param(camYaw, (bass * 1.2f + beatPulse * .6f).coerceAtMost(1.2f), ball, 0f)
            P.quad(15f, cu0, (vNear + vFar) * .5f, hw, abs(hh), 0f, .62f, .36f, 1f, 1f)
        }
        // a soft shaft of moonlight on him
        run {
            val top = halfH + .1f; val hgt = (top - feetV) * .5f
            P.param(0f)
            P.quad(16f, feetU, feetV + hgt, kBody * .75f, hgt, 0f, .45f, .5f, .9f, .13f + .05f * bass)
        }
        // candles behind him
        val bodyZ = bodyDepth
        for (f in order) if (f.z > bodyZ) candle(P, f)
        // light pooled under his feet: violet, warm while the fire burns
        P.param(0f)
        P.quad(13f, feetU, feetV, kBody * (.42f + .12f * bass), kBody * .075f, 0f, .55f + .45f * ball, .3f + .12f * ball, 1f - .7f * ball, .45f + .35f * bass + .4f * ball)
        // reflection in the black floor, a contact shadow, then him
        P.reflect(cu, feetV - (cv - feetV), boxHalf, .26f, feetT)
        P.quad(1f, feetU, feetV, kBody * .22f, kBody * .04f, 0f, 0f, 0f, 0f, .85f)
        P.sprite(cu, cv, boxHalf, 0f, 1f)
        // the fireball, the battery level burning in it
        if (ballVisible) {
            val t = time % 60f
            P.param(0f)
            P.quad(13f, ballU, ballV, ballR * 3.2f, ballR * 3.2f, 0f, 1f, .42f, .1f, .55f * ball)
            P.param(t, (.3f * bass + .5f * beatPulse + (if (battery >= .995f) .4f else 0f)).coerceAtMost(1f), 0f, 0f)
            P.quad(14f, ballU, ballV, ballR * 1.25f, ballR * 1.25f, 0f, 1f, .96f, .86f, min(1f, ball * 1.4f))
            val pct = (battery * 100f + .5f).toInt().coerceIn(0, 100)
            if (ball > .35f) {
                ensurePct(pct)
                if (pctTex != 0) P.texQuad(pctTex, ballU, ballV - ballR * .02f, ballR * .95f, ballR * .475f, ((ball - .35f) / .4f).coerceIn(0f, 1f))
            }
        }
        // candles in front of him
        for (f in order) if (f.z <= bodyZ) candle(P, f)
        // embers drifting up through the air
        for (e in embers) {
            if (!project(e.x, e.y, e.z)) continue
            val k = S / pr[2]
            val al = (e.life * (1f - e.life) * 4f).coerceIn(0f, 1f)
            if (e.hot) P.quad(9f, pr[0], pr[1], e.s * k, e.s * k, 0f, 1f, .55f, .2f, al)
            else P.quad(9f, pr[0], pr[1], e.s * k, e.s * k, 0f, .78f, .58f, 1f, al * .85f)
        }
        P.endFx()
    }

    private fun candle(P: Pet3D, f: Flame) {
        val s = candleSeed[f.i]
        val flick = .85f + .15f * sin(time * 9f + s * 3f) * sin(time * 5.3f + s) + .6f * beatPulse
        // its glow on the floor, then the flame
        P.param(0f)
        P.quad(13f, f.u, f.v - .13f * f.k * .9f, f.k * .22f, f.k * .05f, 0f, 1f, .5f, .15f, .35f * flick)
        P.param((time + s * 7f) % 60f, 0f, 1f, 0f)
        P.quad(14f, f.u, f.v, f.k * .055f * flick, f.k * .12f * flick, 0f, 1f, .97f, .85f, .95f)
    }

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
        if (pctTex == 0) { val ids = IntArray(1); GLES20.glGenTextures(1, ids, 0); pctTex = ids[0] }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, pctTex)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        // Android bitmaps are premultiplied, which is what the compositing blend wants; upside down for GL
        val flip = android.graphics.Matrix().apply { preScale(1f, -1f) }
        val up = Bitmap.createBitmap(bmp, 0, 0, bw, bh, flip, false)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, up, 0)
        up.recycle(); bmp.recycle()
        pctShown = pct
    }

    // ---------------------------------------------------------------- bone helpers
    private val intCache = HashMap<String, IntArray>(); private val vecCache = HashMap<String, FloatArray>()
    private fun ints(m: JSONObject, k: String): IntArray = intCache.getOrPut(k) { val a = m.optJSONArray(k); if (a == null) IntArray(0) else IntArray(a.length()) { a.getInt(it) } }
    private fun vec(m: JSONObject, k: String): FloatArray = vecCache.getOrPut(k) { val a = m.optJSONArray(k); if (a == null) FloatArray(3) else FloatArray(3) { a.getDouble(it).toFloat() } }
    private val pivRing = Array(4) { FloatArray(3) }; private var pivI = 0
    /** A rest-pose point carried by bone [b] in pose [M]. */
    private fun piv3(M: FloatArray, b: Int, r: FloatArray): FloatArray {
        val o = b * 12; val out = pivRing[pivI]; pivI = (pivI + 1) and 3
        for (i in 0 until 3) out[i] = M[o + i * 4] * r[0] + M[o + i * 4 + 1] * r[1] + M[o + i * 4 + 2] * r[2] + M[o + i * 4 + 3]
        return out
    }
    /** Turns bones about the model's vertical axis through bone [b]'s posed pivot. */
    private fun rotWorldZ(M: FloatArray, list: IntArray, b: Int, pivRest: FloatArray, a: Float) {
        val p = piv3(M, b, pivRest); rot3(M, list, p, 0f, 0f, 1f, a)
    }
    /** Turns bones about one of bone [b]'s own axes (as posed) through its pivot: a hinge that moves with it. */
    private fun rotLocal(M: FloatArray, list: IntArray, b: Int, pivRest: FloatArray, ax: Float, ay: Float, az: Float, a: Float) {
        if (abs(a) < 1e-4f) return
        val p = piv3(M, b, pivRest); val o = b * 12
        var x = M[o] * ax + M[o + 1] * ay + M[o + 2] * az
        var y = M[o + 4] * ax + M[o + 5] * ay + M[o + 6] * az
        var z = M[o + 8] * ax + M[o + 9] * ay + M[o + 10] * az
        val l = sqrt(x * x + y * y + z * z).let { if (it < 1e-6f) 1f else it }; x /= l; y /= l; z /= l
        val px0 = p[0]; val py0 = p[1]; val pz0 = p[2]
        tmpP[0] = px0; tmpP[1] = py0; tmpP[2] = pz0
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
}
