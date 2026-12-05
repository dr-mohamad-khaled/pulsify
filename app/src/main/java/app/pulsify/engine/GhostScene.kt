package app.pulsify.engine

import android.content.Context
import android.graphics.BitmapFactory
import android.opengl.GLES20
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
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

/** Body tints (the coat) and eye colours (the style). The tint multiplies the white painting. */
val GHOST_BODIES = listOf(
    CoatInfo("Sheet", 0xFFF2F4F8.toInt(), 0xFFB8C8FF.toInt()), CoatInfo("Ectoplasm", 0xFFBFFFD0.toInt(), 0xFF2DFF8A.toInt()),
    CoatInfo("Spectral", 0xFFBFE6FF.toInt(), 0xFF3FA8FF.toInt()), CoatInfo("Wraith", 0xFFDCCBFF.toInt(), 0xFF8A4DFF.toInt()),
    CoatInfo("Ash", 0xFFA9A9B3.toInt(), 0xFF6E6E80.toInt()), CoatInfo("Blood", 0xFFFFC2C2.toInt(), 0xFFFF3344.toInt()),
)
val GHOST_EYES = listOf("Blood" to 0xFFFF2A2A.toInt(), "Ember" to 0xFFFF7A1A.toInt(), "Toxic" to 0xFF7CFF2E.toInt(), "Ice" to 0xFF4FD8FF.toInt(), "Void" to 0xFFB05CFF.toInt(), "Gold" to 0xFFFFC94A.toInt())

/**
 * Boo: a ghost on a black mirror floor whose one aim in life is to make you jump.
 *  - Now and then he fades into the dark until only his eyes are left… they blink out… and BOO, he's at the glass.
 *  - Or he lurks just outside the screen: his head tilted in round a side edge, hanging upside down from the top,
 *    or only his eyes over the bottom edge. He creeps, ducks out, sometimes shows up at another edge to fool you,
 *    then shoots to the middle of the screen with a BOO (at once if you touch the screen while he lurks).
 *  - Swipe: he's blown off the screen that way, then floats back in from the other side (sometimes he pops up
 *    right in front of you instead).
 *  - Charging: arms up, he summons spirits; lightning strikes the floor around him.
 *  - Music: he bobs, waves and sings along. Tap him: a little boo of his own.
 *
 * He is the owner's painting itself, turned to face you (its near half mirrored about his face, tools/ghost/sym.py),
 * cut out (assets/puppets/boo/body.png) and put on a deforming grid mesh
 * (shaders/boo.vert): the sleeves turn about the shoulders, the hem flutters and trails, the face slides toward
 * where he looks. shaders/boo.frag opens the jaw (the lower face slides down over a dark mouth; the fangs stay up),
 * draws the eyes (glowing orbs that follow you, widen, and close under lids of his own skin) and tints him.
 * He's drawn into the Pet3D sprite, which then gets the usual mirror floor and glows. The same two shaders run
 * the browser preview (tools/ghost).
 */
class GhostScene(private val context: Context) : Creature {
    override var listener: SceneListener? = null
    override var bottomInset = 0f
    override val busy: Boolean get() = true
    override val swipeCooldownMs: Long get() = 0L

    private val pet = Pet3D(context)
    private var prog = 0; private var texBody = 0; private var texLid = 0; private var vbo = 0; private var ibo = 0; private var nIdx = 0; private var aLoc = 1; private var handProg = 0; private var texHand = 0
    private var w = 1; private var h = 1; private var halfW = .5f; private var halfH = 1f
    private val D = 3.6f; private val camH = .55f
    private var S = 1f; private var shake = 0f; private var shU = 0f; private var shV = 0f

    private enum class St { FLOAT, VANISH, LURK, RUSH, SCARE, RETREAT, SUMMON, EXIT, AWAY, ENTER }
    private var st = St.FLOAT; private var stT = 0f
    private var px = 0f; private var py = .15f; private var pz = 0f
    private var nextAct = 9f; private var time = 0f
    private var exitDir = 1f; private var popScare = false; private var tinyBoo = 0f
    // the pose dials
    private var armL = .22f; private var armR = .22f; private var jaw = 0f; private var lean = 0f
    private var eyeOpen = 1f; private var wide = 0f; private var scareK = 0f; private var alpha = 1f; private var eyeA = 1f
    // music
    private var music = false
    private var charging = false
    private var danceT = 0f; private var danceSq = 0f; private var danceRot = 0f; private var shownRot = 0f
    private var body = GHOST_BODIES[0]; private var eye = GHOST_EYES[0].second

    private class Bolt(val x: Float, val z: Float, val seed: Int) { var t = 0f }
    private val bolts = ArrayList<Bolt>(); private var nextBolt = 0f
    private var flash = 0f

    override fun onSurfaceCreated() { pet.create(); loaded = false; prog = 0; handProg = 0; texBody = 0; texLid = 0; texHand = 0; vbo = 0; ibo = 0; huni.clear() }
    override fun onSurfaceChanged(width: Int, height: Int) { w = max(1, width); h = max(1, height); val m = min(w, h).toFloat(); halfW = .5f * w / m; halfH = .5f * h / m }
    override fun release() {
        pet.release()
        if (prog != 0) GLES20.glDeleteProgram(prog)
        GLES20.glDeleteTextures(3, intArrayOf(texBody, texLid, texHand), 0); if (handProg != 0) GLES20.glDeleteProgram(handProg)
        GLES20.glDeleteBuffers(2, intArrayOf(vbo, ibo), 0)
        prog = 0; handProg = 0; texBody = 0; texLid = 0; texHand = 0; vbo = 0; ibo = 0; loaded = false; huni.clear()
    }
    private var loaded = false
    private fun ensure() {
        if (loaded) return
        uni.clear()
        val src = { p: String -> context.assets.open(p).bufferedReader().use { it.readText() } }
        prog = Gl.program(src("shaders/boo.vert"), src("shaders/boo.frag"), "aP"); aLoc = GLES20.glGetAttribLocation(prog, "aP")
        texBody = texture("puppets/boo/body.png"); texLid = texture("puppets/boo/lid.png"); texHand = texture("puppets/boo/hand.png")
        handProg = Gl.program(HAND_VS, HAND_FS)
        // the grid over the painting
        val vs = FloatArray((NX + 1) * (NY + 1) * 2); var k = 0
        for (j in 0..NY) for (i in 0..NX) { vs[k++] = i * AW / NX; vs[k++] = j * AH / NY }
        val ix = ShortArray(NX * NY * 6); k = 0
        for (j in 0 until NY) for (i in 0 until NX) {
            val a = j * (NX + 1) + i; val b = a + 1; val c = a + NX + 1; val d = c + 1
            ix[k++] = a.toShort(); ix[k++] = c.toShort(); ix[k++] = b.toShort(); ix[k++] = b.toShort(); ix[k++] = c.toShort(); ix[k++] = d.toShort()
        }
        nIdx = ix.size
        val ids = IntArray(2); GLES20.glGenBuffers(2, ids, 0); vbo = ids[0]; ibo = ids[1]
        val fb: FloatBuffer = ByteBuffer.allocateDirect(vs.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(vs).also { it.position(0) }
        val sb: ShortBuffer = ByteBuffer.allocateDirect(ix.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer().put(ix).also { it.position(0) }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo); GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, vs.size * 4, fb, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibo); GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, ix.size * 2, sb, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0); GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
        loaded = true
    }
    /** Straight (not premultiplied) alpha, power-of-two, mip-mapped. */
    private fun texture(path: String): Int {
        val opts = BitmapFactory.Options().apply { inPremultiplied = false; inScaled = false }
        val bmp = context.assets.open(path).use { BitmapFactory.decodeStream(it, null, opts) }!!
        val t = IntArray(1); GLES20.glGenTextures(1, t, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
        bmp.recycle()
        return t[0]
    }

    private fun go(s: St) { st = s; stT = 0f }
    /** Half the width of the world you can see at depth z. */
    private fun seeHalf(z: Float) = halfW * (D - z) / S
    private fun xLim(z: Float) = max(.2f, seeHalf(z) - HALF_W - .05f)
    private fun shiftV() = bottomInset * halfH * .9f + .02f

    // ---------------------------------------------------------------- input
    private var faceU = 0f; private var faceV = 0f; private var bodyR = 0f
    private fun su(nx: Float) = (nx - .5f) * 2f * halfW
    private fun sv(ny: Float) = (.5f - ny) * 2f * halfH
    private fun onHim(nx: Float, ny: Float) = hypot(su(nx) - faceU, sv(ny) - (faceV - bodyR * .4f)) < bodyR
    private var lookU = 0f; private var lookV = 0f; private var lookT = 0f
    override fun touchDown(nx: Float, ny: Float): Boolean {
        lookU = su(nx); lookV = sv(ny); lookT = 1.5f
        // asleep (or creeping at the edge): any touch and he's in your face
        if (st == St.LURK && lurkPh >= 1 && (ov > .5f || spots[spotI] == 4)) rush()
        return true
    }
    override fun touchMove(nx: Float, ny: Float): Boolean { lookU = su(nx); lookV = sv(ny); lookT = 1.5f; return true }
    override fun touchUp(): Boolean = true
    override fun tapAt(nx: Float, ny: Float): Boolean {
        if (onHim(nx, ny) && (st == St.FLOAT || st == St.SUMMON)) { tinyBoo = 1f; listener?.onBondXp(1) }
        return true
    }
    override fun longPressAt(nx: Float, ny: Float): Boolean = true
    /** Unlocked: if he was lurking on the lock screen, now he gets you. */
    override fun greet() {
        if (wakeLurk) { wakeLurk = false; if (st == St.LURK) { rush(); return } }
        if (st == St.FLOAT) tinyBoo = .7f
    }
    override fun swiped(dir: Float, fast: Boolean) {
        if (st == St.SCARE || st == St.EXIT || st == St.AWAY || st == St.LURK || st == St.RUSH) return
        exitDir = if (dir == 0f) 1f else sign(dir); exitFast = fast; go(St.EXIT)
    }
    private var exitFast = false
    /** Screen on over the lock screen: he's already lurking, somewhere new every time (a side, the top, the bottom,
     *  or just his eyes in the dark), and waits there for the unlock. */
    override fun screenOn(locked: Boolean) {
        if (st == St.SCARE || st == St.RUSH || st == St.SUMMON) return
        if (!locked) { if (st == St.FLOAT && Random.nextFloat() < .35f) startLurk(); return }
        var t: Int; do { t = Random.nextInt(5) } while (t == wakeSpot); wakeSpot = t
        wakeLurk = true; nSpots = 1; spots[0] = t; lastSpot = t; spotI = 0
        alpha = 1f; eyeA = 1f; jaw = 0f; scareK = 0f; wide = 0f
        if (t == 4) { ov = 0f; px = (Random.nextFloat() - .5f) * .6f; pz = -.2f; lurkPh = 2; phT = 0f; holdT = 1e9f; go(St.LURK) }
        else { ov = 1f; lurkPh = 1; phT = .55f; nextSpotSetup(); holdT = 1e9f; depth = peekDepth(t) - 40f; go(St.LURK) }
    }
    private var wakeLurk = false; private var wakeSpot = -1
    override fun perform(trick: String): Boolean {
        when (trick) {
            "boo" -> scare(); "vanish", "back" -> go(St.VANISH); "lurk", "sleep" -> startLurk()
            "summon" -> { summonUntil = time + 10f; go(St.SUMMON) }
            else -> return false
        }
        return true
    }
    private var summonUntil = -9f
    private fun scare() { go(St.SCARE); shake = 1f; flash = 1f; listener?.onBondXp(1) }
    // ---- lurking just outside the screen
    // spots: 0 left edge, 1 right edge, 2 hanging upside down from the top, 3 eyes over the bottom edge
    private val spots = IntArray(3); private var nSpots = 1; private var spotI = 0
    private var lurkPh = 0; private var phT = 0f; private var holdT = 3f
    private var depth = -320f; private var spotX = 0f; private var lastSpot = -1
    /** How much the lurking pose (screen space, tilted) wins over his normal place in the room. */
    private var ov = 0f
    private var lFaceU = 0f; private var lFaceV = 0f; private var lRot = 0f
    private var rushFrom = 0f; private var rushRot = 0f
    private fun startLurk() {
        nSpots = if (Random.nextFloat() < .45f) 2 else 1
        for (i in 0 until nSpots) { var t: Int; do { t = Random.nextInt(4) } while (t == lastSpot || (i > 0 && t == spots[i - 1])); spots[i] = t; lastSpot = t }
        spotI = 0; lurkPh = 0; phT = 0f; go(St.LURK)
    }
    private fun nextSpotSetup() { spotX = (Random.nextFloat() - .5f) * (if (spots[spotI] >= 2) .5f else .7f); holdT = 2.6f + Random.nextFloat() * 1.8f; depth = -320f }
    private fun rush() { if (spots[spotI] == 4) { alpha = 1f; eyeA = 1f; px = 0f; pz = SCARE_Z; py = camH + (.12f - shiftV()) * (D - pz) / S - FACE_Y; ov = 0f; wakeLurk = false; scare(); return }
        rushFrom = ov; rushRot = lRot; go(St.RUSH); px = 0f; pz = SCARE_Z; py = camH + (.12f - shiftV()) * (D - pz) / S - FACE_Y; shake = max(shake, .3f) }
    /** Where his face is (screen units) and its tilt, for a spot [d] art px in from the edge. */
    private fun spotPose(type: Int, d: Float, t: Float, sz: Float) {
        val yB = -halfH + bottomInset * halfH * 1.8f + .02f
        when (type) {
            0, 1 -> { val sd = if (type == 0) -1f else 1f
                // turned on his side, head pointing into the screen, like the bottom peek turned 90 degrees
                lRot = sd * (PI_F / 2f) + .06f * sin(t * .8f); lFaceU = sd * (halfW - d * sz); lFaceV = spotX * .8f + .03f * sin(t * .9f) }
            2 -> { lRot = PI_F + .13f * sin(t * 1.1f); lFaceU = spotX + .03f * sin(t * .7f); lFaceV = halfH - d * sz }
            else -> { lRot = .07f * sin(t * .8f); lFaceU = spotX; lFaceV = yB + d * sz }
        }
    }
    /** The art px he shows at each spot when peeking, and how far he creeps in. */
    private fun peekDepth(type: Int) = when (type) { 0, 1 -> 8f; 2 -> 40f; else -> 2f }
    private fun creepDepth(type: Int) = when (type) { 0, 1 -> 42f; 2 -> 75f; else -> 34f }

    // ---------------------------------------------------------------- update
    override fun update(dt: Float, input: SceneInput) {
        ensure(); time += dt; stT += dt
        S = 2.64f * halfH
        body = GHOST_BODIES[input.coat.coerceIn(0, GHOST_BODIES.size - 1)]
        eye = GHOST_EYES[input.style.coerceIn(0, GHOST_EYES.size - 1)].second
        charging = input.charging || time < summonUntil
        val a = input.audio
        music = a.source != app.pulsify.core.AudioFrame.Source.NONE
        danceSq = 0f; danceRot = 0f
        if (music && st == St.FLOAT) danceT += dt else danceT = 0f
        shake = max(0f, shake - dt * 1.8f); shU = shake * .05f * sin(time * 57f); shV = shake * .04f * cos(time * 49f)
        flash = max(0f, flash - dt * 2.5f); tinyBoo = max(0f, tinyBoo - dt * 1.6f); lookT = max(0f, lookT - dt)

        val bob = .04f * sin(time * 1.9f)
        var wantL = .22f + .1f * sin(time * 1.3f); var wantR = .22f + .1f * sin(time * 1.3f + 1.2f)
        // now and then he mutters to himself
        var wantJaw = if (sin(time * .37f) > .85f) .12f + .12f * abs(sin(time * 11f)) else 0f
        var wantEye = 1f; var wantWide = 0f; var wantScare = 0f; var wantAlpha = 1f; var wantEyeA = 1f; var wantLean = 0f
        var tx = 0f; var ty = .15f + bob; var tz = 0f; var k = 1.5f
        when (st) {
            St.FLOAT -> {
                tx = .22f * sin(time * .21f); tz = -.25f + .2f * sin(time * .13f)
                if (music) {
                    // dancing to his own beat (116 bpm): a new move every bar of four
                    val bp = danceT * (116f / 60f); val bi = bp.toInt(); val ph = bp - bi
                    val pulse = exp(-ph * 6f); val sw = sin(PI_F * bp)
                    tx = 0f; tz = -.1f; ty += .05f * pulse
                    wantJaw = .12f + .45f * abs(sin(PI_F * 2f * bp)) * (if (bi % 2 == 0) 1f else .5f)
                    when ((bi / 4) % 5) {
                        0 -> { // sway: side to side, the arm on the high side up
                            tx = .16f * sw; wantLean = .22f * sw; wantL = .35f + .6f * max(0f, sw); wantR = .35f + .6f * max(0f, -sw) }
                        1 -> { // raise the roof: both arms up, pumping on every beat
                            ty += .07f * pulse; wantL = .95f + .3f * sin(PI_F * 2f * bp); wantR = .95f + .3f * sin(PI_F * 2f * bp + PI_F); wantWide = .3f * pulse }
                        2 -> { // bounce: squashes down on the beat, springs up between
                            ty += .14f * abs(sw); danceSq = .14f * pulse - .08f * abs(sw); wantL = .15f + .8f * pulse; wantR = wantL }
                        3 -> { // the spin: one full turn on beats two and three
                            val sp = ((bp % 4f - 1f) / 1.6f).coerceIn(0f, 1f); danceRot = 2f * PI_F * (sp * sp * (3f - 2f * sp))
                            wantL = .6f; wantR = .6f; ty += .06f * sin(PI_F * sp) }
                        else -> { // glide: slides across the floor, leaning into it, the sheet streaming
                            tx = .3f * sin(PI_F * bp / 2f); wantLean = -.28f * cos(PI_F * bp / 2f); wantL = .3f + .4f * pulse; wantR = .6f - .3f * pulse }
                    }
                }
                if (charging) { go(St.SUMMON); return }
                nextAct -= dt
                if (nextAct <= 0f && !music) {
                    nextAct = 10f + Random.nextFloat() * 9f
                    if (Random.nextInt(3) == 0) go(St.VANISH) else startLurk()
                }
            }
            St.VANISH -> {
                // he fades into the dark until only his eyes are left… they blink out… BOO
                tx = px; tz = pz; wantAlpha = max(0f, 1f - stT / 1.2f); wantEyeA = if (stT < 3.2f) 1f else 0f
                if (stT > 2.6f && stT < 2.8f) wantEye = 0f
                wantL = .4f; wantR = .4f
                if (stT > 4.2f) { px = 0f; pz = SCARE_Z * .7f; scare() }
            }
            St.LURK -> {
                tx = px; tz = pz; phT += dt
                val type = spots[spotI]
                if (type == 4) {
                    // only his eyes, hanging in the dark, slowly blinking, watching you
                    wantAlpha = 0f; wantEyeA = 1f; alpha = 0f; ty = .25f + .04f * sin(time * .9f)
                    if ((time % 5.2f) < .18f) wantEye = 0f
                    wantL = .3f; wantR = .3f; wantJaw = 0f
                } else when (lurkPh) {
                    0 -> { wantAlpha = 0f; wantEyeA = 0f; if (phT > .5f) { lurkPh = 1; phT = 0f; ov = 1f; alpha = 1f; eyeA = 1f; nextSpotSetup() } }   // he slips away
                    1 -> { // creeps into view
                        val e = (phT / .9f).coerceIn(0f, 1f); val ee = 1f - (1f - e) * (1f - e) * (1f - e)
                        depth = -320f + (peekDepth(type) + 320f) * ee; if (e >= 1f) { lurkPh = 2; phT = 0f } }
                    2 -> { // watching you, creeping in; a little duck back now and then
                        val c = (phT / holdT).coerceIn(0f, 1f)
                        val duck = if (phT % 1.9f < .25f) -22f * sin((phT % 1.9f) / .25f * PI_F) else 0f
                        depth = peekDepth(type) + (creepDepth(type) - peekDepth(type)) * c * c + duck
                        wantWide = if (phT > holdT - .35f) .7f else 0f
                        if (phT > holdT) { if (spotI + 1 < nSpots) { lurkPh = 3; phT = 0f } else rush() } }
                    3 -> { // ducks out… to come back somewhere else
                        depth += (-340f - depth) * min(1f, dt * 9f)
                        if (phT > .45f) { spotI++; lurkPh = 1; phT = 0f; nextSpotSetup() } }
                }
                // his sleeves are taken out (shader): his hands grip the screen's edges instead
                wantL = .1f; wantR = .1f; wantJaw = 0f
            }
            St.RUSH -> {
                // the dash: from the edge to the middle of the screen, unwinding the tilt
                tx = 0f; tz = SCARE_Z; k = 30f; wantL = .9f; wantR = .9f; wantJaw = .7f; wantWide = .9f
                val e = 1f - (stT / .26f).coerceIn(0f, 1f); ov = rushFrom * e * e
                if (stT > .26f) { ov = 0f; scare() }
            }
            St.SCARE -> {
                // BOO: right up to the glass, mouth wide, eyes blazing, arms up; his face just above the middle
                tz = SCARE_Z; tx = 0f; k = 9f
                wantL = .95f; wantR = .95f; wantJaw = 1f; wantWide = 1f; wantScare = 1f
                if (stT > .95f) go(St.RETREAT)
            }
            St.RETREAT -> {
                tx = 0f; tz = 0f; k = 1.2f; wantJaw = .3f + .25f * abs(sin(time * 14f)); wantScare = max(0f, 1f - stT)
                if (stT > 1.6f) { go(St.FLOAT); nextAct = 9f + Random.nextFloat() * 8f }
            }
            St.SUMMON -> {
                // arms raised, calling up spirits; lightning strikes around him
                ty = .26f + .04f * sin(time * 2f); wantL = 1f + .12f * sin(time * 5f); wantR = 1f + .12f * sin(time * 5f + 2f)
                wantJaw = .25f + .2f * abs(sin(time * 3f)); wantWide = .35f
                nextBolt -= dt
                if (nextBolt <= 0f) { nextBolt = .35f + Random.nextFloat() * .9f; bolts += Bolt((Random.nextFloat() - .5f) * 2.4f, -1.2f + Random.nextFloat() * 1.6f, Random.nextInt()); flash = max(flash, .5f); shake = max(shake, .15f) }
                if (!charging) go(St.FLOAT)
            }
            St.EXIT -> {
                // blown off the screen the way you swiped, the sheet streaming behind
                tx = exitDir * (seeHalf(pz) + HALF_W + .6f); tz = pz; k = if (exitFast) 6.5f else 4.5f; wantLean = -exitDir * .25f
                if (abs(px) > seeHalf(pz) + HALF_W + .05f) { popScare = Random.nextFloat() < .35f; go(St.AWAY) }
            }
            St.AWAY -> {
                tx = px; tz = pz; wantAlpha = 0f; wantEyeA = 0f
                if (stT > .9f) { if (popScare) { popScare = false; px = 0f; pz = SCARE_Z * .7f; alpha = 1f; eyeA = 1f; scare() } else { px = -exitDir * (seeHalf(0f) + HALF_W + .1f); alpha = 1f; eyeA = 1f; go(St.ENTER) } }
            }
            St.ENTER -> { tx = 0f; tz = 0f; k = 1.4f; wantL = .6f; wantR = .6f; wantLean = exitDir * .15f; if (abs(px) < .05f) go(St.FLOAT) }
        }
        if (tinyBoo > 0f) { wantJaw = max(wantJaw, tinyBoo * .65f); wantL = max(wantL, tinyBoo * 1.1f); wantR = max(wantR, tinyBoo * 1.1f); wantWide = max(wantWide, .5f * tinyBoo) }
        // blinks
        val blink = (time % 4.3f) < .13f && st != St.RUSH
        if (blink) wantEye = min(wantEye, .05f)
        val kk = min(1f, dt * (if (music && st == St.FLOAT) 6f else k))
        px += (tx - px) * kk; pz += (tz - pz) * kk
        // close up, his face comes to just above the middle of the screen
        val close = (pz / SCARE_Z).coerceIn(0f, 1f)
        val faceTy = camH + (.12f - shiftV()) * (D - pz) / S - FACE_Y
        ty += (faceTy - ty) * close * close
        py += (ty - py) * min(1f, dt * (3f + 9f * close))
        val pk = min(1f, dt * (if (st == St.SCARE || st == St.RUSH) 14f else 4f))
        armL += (wantL - armL) * pk; armR += (wantR - armR) * pk; jaw += (wantJaw - jaw) * pk
        wide += (wantWide - wide) * pk; scareK += (wantScare - scareK) * pk
        eyeOpen += (wantEye - eyeOpen) * min(1f, dt * (if (blink) 30f else 6f))
        alpha += (wantAlpha - alpha) * min(1f, dt * (if (wantAlpha < alpha) 2.5f else 6f)); eyeA += (wantEyeA - eyeA) * min(1f, dt * 8f)
        lean += (wantLean - lean) * min(1f, dt * 3f)

        for (b in bolts) b.t += dt
        bolts.removeAll { it.t > .45f }
        trail(dt)
    }

    // the sheet trails behind when he moves
    private var lastPx = 0f; private var lag = 0f
    private fun trail(dt: Float) {
        val v = if (dt > 0f) (px - lastPx) / dt else 0f; lastPx = px
        lag += ((-v * .12f).coerceIn(-.3f, .3f) - lag) * min(1f, dt * 6f)
    }

    // ---------------------------------------------------------------- draw
    private val vp = IntArray(4); private val pr = FloatArray(3)
    private var sprNeed = 0
    private fun proj(x: Float, y: Float, z: Float): Boolean {
        val zc = D - z; if (zc < .08f) return false
        pr[0] = x * S / zc + shU; pr[1] = (y - camH) * S / zc + shiftV() + shV; pr[2] = zc; return true
    }
    private fun r(c: Int) = ((c shr 16) and 255) / 255f
    private fun g(c: Int) = ((c shr 8) and 255) / 255f
    private fun b(c: Int) = (c and 255) / 255f
    private val look = floatArrayOf(0f, 0f)
    private val uni = HashMap<String, Int>()
    private fun u(n: String) = uni.getOrPut(n) { GLES20.glGetUniformLocation(prog, n) }

    override fun draw(input: SceneInput) {
        if (!loaded) return
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, vp, 0)
        val P = pet; val mm = min(vp[2], vp[3])
        val bc = body.base; val rc = body.rim
        // the sprite box: centred on art px (CX, CY), BOX art px each way
        if (!proj(px, py + ANCHOR_Y, pz)) return
        shownRot += (danceRot - shownRot) * .5f; if (danceRot == 0f && shownRot > 6f) shownRot = 0f
        var cu = pr[0]; var cv = pr[1]; var sz = S / pr[2] * K; var rot = shownRot
        if (ov > 0f) {
            // lurking: his face at the spot, tilted; the sprite centre hangs below the face along his own "down"
            val lsz = S / (D + .1f) * K * 1.3f
            if (st == St.LURK) spotPose(spots[spotI], depth, time, lsz)
            val r0 = if (st == St.RUSH) rushRot else lRot
            val f = (CY - 200f) * lsz
            val lcu = lFaceU + sin(r0) * f; val lcv = lFaceV - cos(r0) * f
            cu += (lcu - cu) * ov; cv += (lcv - cv) * ov; sz += (lsz - sz) * ov; rot = r0 * ov
        }
        val cr = cos(rot); val sr = sin(rot)
        val boxHalf = BOX * sz
        val need = (boxHalf * 2f * mm).toInt(); if (need > sprNeed || need < sprNeed * .45f) sprNeed = need
        P.ensureSprite(min(2048, sprNeed))
        // where the eyes look: your finger, or you (lurking), or around the room
        val fo = (CY - 200f) * sz
        faceU = cu - sr * fo; faceV = cv + cr * fo; bodyR = 300f * sz
        var lx: Float; var ly: Float
        if (lookT > 0f || ov > .3f) {
            val dx0 = (if (lookT > 0f) lookU else 0f) - faceU; val dy0 = (if (lookT > 0f) lookV else .1f) - faceV
            val dx = cr * dx0 + sr * dy0; val dy = -sr * dx0 + cr * dy0          // into his own (tilted) frame
            val l = hypot(dx, dy) + .3f
            lx = (dx / l * 1.3f).coerceIn(-1f, 1f); ly = (-dy / l * 1.3f).coerceIn(-1f, 1f)
        } else { lx = .35f * sin(time * .5f); ly = .2f * sin(time * .37f) }
        look[0] += (lx - look[0]) * .13f; look[1] += (ly - look[1]) * .13f
        val st2 = 1f - danceSq + .06f * scareK + (if (st == St.RUSH) .12f else 0f)
        val flutter = 1f + (if (music) .8f else 0f) + (if (st == St.RUSH) 1.5f else 0f)
        val gk = 1f
        P.renderCustom {
            GLES20.glDisable(GLES20.GL_CULL_FACE); GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
            GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            GLES20.glUseProgram(prog)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texBody); GLES20.glUniform1i(u("uTex"), 0)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texLid); GLES20.glUniform1i(u("uLid"), 1)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glUniform2f(u("uSize"), 1024f, 1024f)
            GLES20.glUniform4f(u("uMap"), CX, CY, 1f / BOX, 0f)
            GLES20.glUniform2f(u("uArm"), armL, armR)
            GLES20.glUniform4f(u("uWave"), flutter, lag, time % 600f, sin(time * 1.9f))
            GLES20.glUniform2f(u("uLook"), look[0], look[1])
            GLES20.glUniform4f(u("uBodyK"), (1f / sqrt(st2)) * (1f + .04f * scareK), st2, lean, jaw)
            GLES20.glUniform4f(u("uFace"), jaw, eyeOpen, wide, scareK)
            GLES20.glUniform3f(u("uBody"), r(bc) * gk, g(bc) * gk, b(bc) * gk)
            GLES20.glUniform3f(u("uEye"), r(eye), g(eye), b(eye))
            GLES20.glUniform2f(u("uAlpha"), alpha, eyeA)
            val hideArms = if (ov > 0f && spots[spotI] != 4) (if (st == St.LURK) 1f else ov) else 0f
            GLES20.glUniform2f(u("uArmHide"), hideArms, hideArms)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo); GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibo)
            GLES20.glEnableVertexAttribArray(aLoc); GLES20.glVertexAttribPointer(aLoc, 2, GLES20.GL_FLOAT, false, 0, 0)
            GLES20.glDrawElements(GLES20.GL_TRIANGLES, nIdx, GLES20.GL_UNSIGNED_SHORT, 0)
            GLES20.glDisableVertexAttribArray(aLoc)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0); GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
            GLES20.glDisable(GLES20.GL_BLEND)
        }
        val kB = sz / K
        val vFloor = run { proj(px, 0f, pz); pr[1] }
        // where the tip of his hem sits in the sprite (0 bottom .. 1 top), for the mirror
        val hemV = cv - (HEM_Y - CY) * sz
        val feetV = ((hemV - (cv - boxHalf)) / (2f * boxHalf)).coerceIn(0f, 1f)
        val height = max(0f, py + ANCHOR_Y - (HEM_Y - CY) * K)
        val onFloor = 1f - ov

        P.beginFx(); P.param(0f)
        for (bl in bolts) bolt(P, bl)
        // the black mirror: a pool of his own light under him, and his reflection
        if (onFloor > .01f) {
            P.quad(13f, cu, vFloor, kB * .45f, kB * .06f, 0f, r(bc), g(bc), b(bc), (.14f + .25f * flash) * exp(-height * 3f) * alpha * onFloor)
            P.reflect(cu, 2f * vFloor - cv, boxHalf, .2f * exp(-height * 2.2f) * onFloor, feetV, -rot)
        }
        P.sprite(cu, cv, boxHalf, rot, 1f)
        // his eyes light the dark a little
        if (eyeOpen > .2f) {
            for ((ex, ey) in EYES) {
                val ax = (ex - CX) * sz; val ay = (CY - ey) * sz
                val eu = cu + cr * ax - sr * ay; val ev = cv + sr * ax + cr * ay
                val er = 48f * sz * (1f + .4f * wide)
                P.quad(13f, eu, ev, er * 1.3f, er, rot, r(eye), g(eye), b(eye), .10f * eyeA * eyeOpen * (1f + scareK))
            }
        }
        P.endFx()
        // (hands gripping the edges were tried and taken out: the owner found them odd)
        P.beginFx(); P.param(0f)
        // the scare: a flash of his eye colour over everything
        if (flash > 0f) P.quad(13f, 0f, 0f, halfW * 2.4f, halfH * 2.4f, 0f, r(eye), g(eye), b(eye), .16f * flash)
        P.endFx()
    }

    // ---------------------------------------------------------------- hands on the edges of the screen
    private val huni = HashMap<String, Int>()
    private fun hu(n: String) = huni.getOrPut(n) { GLES20.glGetUniformLocation(handProg, n) }
    private val quadXY = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }
    /** While he lurks at an edge, both hands grip it like a window frame, one each side of his head; they let go
     *  as he dashes in. */
    private fun hands(lsz: Float) {
        val type = spots[spotI]; if (type == 4 || handProg == 0) return
        val reveal = if (st == St.LURK) ((depth + 320f) / (peekDepth(type) + 320f)).coerceIn(0f, 1.15f) else ov * ov
        if (reveal <= .01f) return
        val hs = 118f * lsz * 1.45f                      // the hand texture spans 118 art px
        val nx: Float; val ny: Float; val rot: Float
        when (type) { 0 -> { nx = 1f; ny = 0f; rot = -PI_F / 2f }; 1 -> { nx = -1f; ny = 0f; rot = PI_F / 2f }; 2 -> { nx = 0f; ny = -1f; rot = PI_F }; else -> { nx = 0f; ny = 1f; rot = 0f } }
        val yB = -halfH + bottomInset * halfH * 1.8f + .02f
        GLES20.glUseProgram(handProg)
        GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texHand); GLES20.glUniform1i(hu("uTex"), 0)
        GLES20.glUniform2f(hu("uHalf"), halfW, halfH)
        GLES20.glUniform3f(hu("uTint"), r(body.base), g(body.base), b(body.base))
        GLES20.glEnableVertexAttribArray(0); GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, quadXY)
        for (i in 0..1) {
            val sgn = if (i == 0) -1f else 1f
            // where on the edge it grips: beside his head, along the edge
            val gx: Float; val gy: Float
            when (type) {
                0 -> { gx = -halfW; gy = lFaceV + sgn * 265f * lsz }
                1 -> { gx = halfW; gy = lFaceV + sgn * 265f * lsz }
                2 -> { gx = lFaceU + sgn * 265f * lsz; gy = halfH }
                else -> { gx = lFaceU + sgn * 265f * lsz; gy = yB }
            }
            // how much of it shows over the edge: a grip that tightens now and then
            val show = (.46f + .05f * sin(time * 2.7f + i * 2.1f)) * hs * reveal
            val cx = gx + nx * (show - .5f * hs); val cy = gy + ny * (show - .5f * hs)
            // the two hands mirror each other (the texture is his left hand)
            val flip = if ((type == 0 && i == 0) || (type == 1 && i == 1) || (type >= 2 && i == 1)) -1f else 1f
            GLES20.glUniform4f(hu("uQuad"), cx, cy, .5f * hs, rot)
            GLES20.glUniform1f(hu("uFlip"), flip)
            GLES20.glUniform1f(hu("uAlpha"), 1f)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }
        GLES20.glDisableVertexAttribArray(0)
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

    private companion object {
        // the front view made from the painting (tools/ghost/sym.py): 770 x 726 art px (the texture holds it at 2 px per art px)
        const val AW = 770f; const val AH = 726f; const val NX = 62; const val NY = 62
        const val CX = 385f; const val CY = 380f        // the sprite box's centre, in art px
        const val BOX = 560f                            // art px from that centre to the box's edge
        const val K = .00108f                           // world units per art px
        const val HEM_Y = 706f                          // the tip of his hem, in art px
        const val ANCHOR_Y = (HEM_Y - CY) * K + .05f    // (CX, CY) sits this high above his position
        const val FACE_Y = ANCHOR_Y + (CY - 200f) * K   // his face, above his position
        const val HALF_W = 385f * K
        const val SCARE_Z = 1.4f
        const val PI_F = 3.1415927f
        const val HAND_VS = "attribute vec2 aPos; uniform vec4 uQuad; uniform vec2 uHalf; uniform float uFlip; varying vec2 vT;" +
            "void main(){ vT = vec2((aPos.x * uFlip) * .5 + .5, .5 - aPos.y * .5); float c = cos(uQuad.w), s = sin(uQuad.w);" +
            " vec2 q = aPos * uQuad.z; q = vec2(c * q.x - s * q.y, s * q.x + c * q.y); gl_Position = vec4((uQuad.xy + q) / uHalf, 0., 1.); }"
        const val HAND_FS = "precision mediump float; uniform sampler2D uTex; uniform vec3 uTint; uniform float uAlpha; varying vec2 vT;" +
            "void main(){ vec4 t = texture2D(uTex, vT); float a = t.a * uAlpha; gl_FragColor = vec4(t.rgb * uTint * a, a); }"
        val EYES = arrayOf(323f to 178f, 447f to 178f)
    }
}
