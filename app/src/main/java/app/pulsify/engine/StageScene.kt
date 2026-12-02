package app.pulsify.engine

import android.content.Context
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Reaper and Mischief as super wallpapers: the character alone on a black mirror floor, big in the middle
 * of the screen. Its reflection lies under it, a coloured glow pulses on the floor with the bass and embers
 * drift up with the highs. Every swipe the camera swings round it (and it answers with a move); with music
 * it dances, a new dance every few bars, played at the song's tempo. Tap it for its signature move.
 */
class StageScene(private val context: Context) : Creature {
    override var listener: SceneListener? = null
    override var bottomInset = 0f
    override val busy: Boolean get() = false
    override val swipeCooldownMs: Long get() = 0L

    /** 0 Reaper, 1 Mischief. */
    var who = 0

    private class Look(val model: String, val idle: List<String>, val tap: List<String>, val swipe: List<String>, val dances: List<String>,
                       val glow: FloatArray, val ember: FloatArray)
    private val LOOKS = listOf(
        Look("reaper2", listOf("SpellCast", "Slash", "Kick"), listOf("Slash", "SpellCast"), listOf("Kick", "Slash", "SpellCast"),
            listOf("DanceNight", "DanceHipHop", "DanceCardio", "DancePop", "DanceHipHop2"),
            floatArrayOf(.62f, .32f, 1f), floatArrayOf(.75f, .55f, 1f)),
        Look("imp", listOf("Scheme", "EvilLaugh", "SpellCast", "Point"), listOf("EvilLaugh", "Boo", "Spin"), listOf("Spin", "Hop", "Boo"),
            listOf("DanceBounce", "DanceShimmy", "DanceWave", "DanceFloss"),
            floatArrayOf(1f, .55f, .2f), floatArrayOf(1f, .7f, .35f)),
    )
    private val look get() = LOOKS[who.coerceIn(0, 1)]

    private val pet = Pet3D(context)
    private var w = 1; private var h = 1; private var halfW = .5f; private var halfH = 1f
    private var time = 0f

    // clips
    private var cur: PetClip? = null; private var curT = 0f
    private var from: PetClip? = null; private var fromT = 0f; private var fade = 1f
    private var rate = 1f
    private val matA = FloatArray(Pet3D.MAX_BONES * 12); private val matB = FloatArray(Pet3D.MAX_BONES * 12)
    private val ctl = FloatArray(12); private val ctlB = FloatArray(12)
    private var nextAct = 4f

    // camera: the character turns, as if the camera swung round it (pages stay within its front)
    private val PAGES = floatArrayOf(0f, -.55f, .5f, -1.0f, .95f)
    private var page = 0; private var yaw = 0f; private var yawV = 0f; private var zoom = 1f; private var zoomV = 0f
    private var lookYaw = 0f

    // music
    private var bass = 0f; private var treble = 0f; private var music = false; private var beats = 0; private var lastBeat = -9f
    private var beatArmed = true; private var dancing = false; private var danceIdx = 0; private var danceAt = 0f

    // touch
    private var fingerOn = false; private var fU = 0f

    // embers
    private class Ember(var x: Float, var y: Float, var vy: Float, var life: Float, val s: Float, val ph: Float)
    private val embers = ArrayList<Ember>()

    private var blinkT = 0f; private var nextBlink = 2f

    override fun onSurfaceCreated() { pet.create(); cur = null }
    override fun onSurfaceChanged(width: Int, height: Int) {
        w = max(1, width); h = max(1, height); val m = min(w, h).toFloat(); halfW = .5f * w / m; halfH = .5f * h / m
    }
    override fun release() { pet.release(); cur = null }

    private fun ensure() {
        if (pet.loaded == look.model && cur != null) return
        pet.load(look.model); cur = null; from = null; play("Idle")
    }
    private fun play(n: String) {
        val c = pet.clips[n] ?: return
        from = cur; fromT = curT; fade = if (cur != null) 0f else 1f; cur = c; curT = 0f
    }
    private val name get() = cur?.name ?: ""
    private fun done() = cur?.let { !it.loop && curT >= it.duration - .02f } ?: true

    // ---------------------------------------------------------------- input
    private fun size() = min(.92f * halfH, halfW * 1.6f) * zoom
    private fun floorY() = -halfH * .42f
    private fun onBody(nx: Float, ny: Float): Boolean {
        val u = (nx - .5f) * 2f * halfW; val v = (.5f - ny) * 2f * halfH
        val s = size(); return abs(u) < s * .3f && v > floorY() && v < floorY() + s * .95f
    }
    override fun touchDown(nx: Float, ny: Float): Boolean { fingerOn = true; fU = (nx - .5f) * 2f; return true }
    override fun touchMove(nx: Float, ny: Float): Boolean { fU = (nx - .5f) * 2f; return true }
    override fun touchUp(): Boolean { fingerOn = false; return true }
    override fun tapAt(nx: Float, ny: Float): Boolean {
        if (onBody(nx, ny)) { play(look.tap[Random.nextInt(look.tap.size)]); burst(14) } else { zoomV += 1.2f }
        return true
    }
    override fun longPressAt(nx: Float, ny: Float): Boolean = tapAt(nx, ny)
    override fun greet() { play(look.idle[0]) }
    override fun screenOn(locked: Boolean) { zoom = 1.12f; play(look.idle[Random.nextInt(look.idle.size)]) }
    override fun perform(trick: String): Boolean { play(trick); return pet.clips[trick] != null }
    override fun swiped(dir: Float, fast: Boolean) {
        page = ((page + (if (dir > 0f) 1 else -1)) % PAGES.size + PAGES.size) % PAGES.size
        yawV += -dir * 2.5f; zoomV -= .8f
        if (!dancing) play(look.swipe[Random.nextInt(look.swipe.size)])
        burst(8)
    }

    private fun burst(n: Int) {
        val s = size()
        repeat(n) { embers += Ember((Random.nextFloat() - .5f) * s * .5f, floorY() + Random.nextFloat() * s * .7f, .15f + Random.nextFloat() * .25f, 1f, .012f + Random.nextFloat() * .02f, Random.nextFloat() * 6f) }
    }

    // ---------------------------------------------------------------- update
    override fun update(dt: Float, input: SceneInput) {
        ensure(); val c0 = cur ?: return
        time += dt
        val a = input.audio
        music = a.source != app.pulsify.core.AudioFrame.Source.NONE && a.level > .02f
        bass += ((if (music) a.bass else 0f) - bass) * min(1f, dt * 14f)
        treble += ((if (music) a.treble else 0f) - treble) * min(1f, dt * 10f)
        // beats from the engine's beat pulse
        if (music && beatArmed && a.beat > .6f) { beatArmed = false; beats++; lastBeat = time; zoomV += .25f }
        if (a.beat < .3f) beatArmed = true
        val grooving = music

        // camera spring to the page; a little breathing; the zoom springs back
        run {
            val k = 30f; val d = 2f * kotlin.math.sqrt(k) * .9f
            val target = PAGES[page] + .06f * sin(time * .21f) + lookYaw
            yawV += (k * (target - yaw) - d * yawV) * dt; yaw += yawV * dt
            zoomV += (k * (1f - zoom) - d * zoomV) * dt; zoom += zoomV * dt
        }
        lookYaw += ((if (fingerOn) (fU * .45f).coerceIn(-.45f, .45f) else 0f) - lookYaw) * min(1f, dt * 4f)

        // what it does: dance with the music (a new one every 16 beats), else idle with a move now and then
        if (grooving) {
            if (!dancing) { dancing = true; danceIdx = Random.nextInt(look.dances.size); danceAt = time; play(look.dances[danceIdx]) }
            else if (time - danceAt > 14f && (beatArmed.not() || time - lastBeat > 1f)) { danceIdx = (danceIdx + 1) % look.dances.size; danceAt = time; play(look.dances[danceIdx]) }
            else if (!name.startsWith("Dance") && done()) play(look.dances[danceIdx])
            else if (name.startsWith("Dance") && !cur!!.loop && done()) play(look.dances[danceIdx])
            // play the dance at the song's tempo (the clips were made around 120 bpm)
            val bpm = if (a.bpm in 60f..200f) a.bpm else 120f
            rate += ((bpm / 120f).coerceIn(.8f, 1.3f) - rate) * min(1f, dt * 2f)
        } else {
            if (dancing) { dancing = false; play("Idle") }
            rate += (1f - rate) * min(1f, dt * 2f)
            if (!c0.loop && done()) play("Idle")
            nextAct -= dt
            if (nextAct <= 0f && name == "Idle") { nextAct = 6f + Random.nextFloat() * 5f; play(look.idle[Random.nextInt(look.idle.size)]) }
        }
        curT += dt * (if (dancing) rate else 1f)

        // pose
        val P = pet; val n = P.nBones * 12; val cc = cur!!
        P.sample(cc, if (cc.loop) curT % cc.duration else min(curT, cc.duration), matA, ctl)
        val f = from
        if (f != null && fade < 1f) {
            fade = min(1f, fade + dt / .35f); fromT += dt
            P.sample(f, if (f.loop) fromT % f.duration else min(fromT, f.duration), matB, ctlB)
            val k = fade * fade * (3 - 2 * fade); for (i in 0 until n) P.pose[i] = matB[i] + (matA[i] - matB[i]) * k
        } else System.arraycopy(matA, 0, P.pose, 0, n)

        nextBlink -= dt; if (nextBlink < 0) { blinkT = 1f; nextBlink = 2f + Random.nextFloat() * 3.5f }; blinkT = max(0f, blinkT - dt * 7f)
        val bl = max(ctl[0], sin(blinkT * PI.toFloat()))
        val ex = (-lookYaw * 1.4f).coerceIn(-.6f, .6f)
        P.eyeL[0] = bl; P.eyeL[1] = ex; P.eyeL[2] = .2f; P.eyeL[3] = ctl[8]
        P.eyeR[0] = max(ctl[1], bl); P.eyeR[1] = ex; P.eyeR[2] = .2f; P.eyeR[3] = ctl[8]
        P.mouthOpen = (.4f + bass * 1.2f).coerceIn(.04f, 1f); P.mood[0] = ctl[9]; P.mood[1] = 1f
        P.yaw = yaw; P.lean = 0f; P.pivot = 0f; P.bend[0] = 0f; P.bend[1] = 0f; P.bend[2] = 0f; P.bend[3] = -1f; P.squash = ctl[11]
        P.glow = .7f + .3f * sin(time * 2.1f) + 1.8f * bass

        // embers: a few always, more with the highs
        if (Random.nextFloat() < dt * (2f + 30f * treble)) burst(1)
        val it = embers.iterator()
        while (it.hasNext()) { val e = it.next(); e.y += e.vy * dt; e.x += sin(time * 1.3f + e.ph) * .02f * dt; e.life -= dt / 3.5f; if (e.life <= 0f) it.remove() }
        if (embers.size > 80) embers.subList(0, embers.size - 80).clear()
    }

    // ---------------------------------------------------------------- draw
    private val vp = IntArray(4)
    override fun draw(input: SceneInput) {
        if (cur == null) return
        android.opengl.GLES20.glGetIntegerv(android.opengl.GLES20.GL_VIEWPORT, vp, 0)
        val P = pet; val s = size(); val k = s / P.height; val boxHalf = P.boxR * k
        val m = min(vp[2], vp[3])
        P.ensureSprite(min(2048, (boxHalf * 2f * m * 1.15f).toInt()))
        P.render()
        val fy = floorY(); val sy = fy + P.boxCz * k
        val g = look.glow; val e = look.ember
        P.beginFx()
        // the floor glow under its feet, breathing with the bass
        val gl = .35f + .65f * bass
        P.quad(13f, 0f, fy, s * (.55f + .15f * bass), s * .09f, 0f, g[0], g[1], g[2], .55f * gl)
        // the reflection: the sprite mirrored about the floor line, fading away from the feet
        val ry = fy - P.boxCz * k
        P.reflect(0f, ry, boxHalf, .32f, (P.boxR - P.boxCz) / (2f * P.boxR))
        // contact shadow, then the character
        P.quad(1f, 0f, fy, s * .26f, s * .035f, 0f, 0f, 0f, 0f, .8f)
        P.sprite(0f, sy, boxHalf, 0f, 1f)
        // embers
        for (em in embers) {
            val a = (em.life * (1f - em.life) * 4f).coerceIn(0f, 1f)
            P.quad(9f, em.x, em.y, em.s, em.s, 0f, e[0], e[1], e[2], a * .9f)
        }
        P.endFx()
    }
}
