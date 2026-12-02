package app.pulsify.engine

import app.pulsify.core.AudioFrame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Runs the real StatueScene (no GL) through a scripted session for the walking birds and the robot:
 * entrance, touches, swipes, music, a screen wake. Checks the robot never turns its back to the camera,
 * and with BAKE=1 writes every frame (camera, bone matrices, face) to build/bake for the browser preview.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BakeSuperTest {
    private fun rigOf(file: String): Pair<IntArray, FloatArray> {
        val f = listOf("src/main/assets/statues/$file.sta", "app/src/main/assets/statues/$file.sta").map(::File).first { it.exists() }
        val b = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        b.position(36); val nb = b.int
        val par = IntArray(nb); val h = FloatArray(nb * 3)
        for (i in 0 until nb) { par[i] = b.int; h[i * 3] = b.float; h[i * 3 + 1] = b.float; h[i * 3 + 2] = b.float }
        return par to h
    }

    @Test fun bake() {
        for (name in listOf("Golden Crest", "Emerald Echo", "Nimbus Bot")) run(STATUE_LOOKS.first { it.name == name })
    }

    private fun run(look: StatueLook) {
        val s = StatueScene(RuntimeEnvironment.getApplication()); s.onSurfaceChanged(1080, 2340)
        s.baseLook = look
        val fields = StatueScene::class.java.declaredFields.associateBy { it.name }
        fun g(n: String) = fields[n]!!.apply { isAccessible = true }.getFloat(s)
        val rig = StatueScene::class.java.getDeclaredMethod("getBird").apply { isAccessible = true }.invoke(s) as StatueRig
        val (par, heads) = rigOf(look.file)
        rig.setRig(par, heads)
        val bot = rig as? StatueBot
        val inp = SceneInput(); inp.pagesKnown = true
        val out = StringBuilder("{\"file\":\"${look.file}\",\"fps\":30,\"frames\":[")
        val dt = 1f / 60f
        var t = 0f; var n = 0
        var worstBack = 0.0
        // the script: (start, end, what)
        val total = 26f
        var page = 0; var swipes = 0
        while (t < total) {
            // ---- events ----
            fun at(x: Float) = t <= x && t + dt > x
            if (at(4.5f) || at(7.0f) || at(9.5f) || at(16.5f)) { s.swiped(1f, false); swipes++ }
            if (at(12f)) s.swiped(-1f, false)
            if (at(13.5f)) s.screenOn(true)
            if (at(15.3f)) s.greet()
            // a finger: down at 18 s, moves left to right and up and down, lifts at 21.5 s
            if (t in 18f..21.5f) {
                val u = (t - 18f) / 3.5f
                val nx = 0.15f + 0.7f * u; val ny = 0.5f + 0.25f * sin(u * 2f * PI.toFloat())
                if (at(18f) || t - dt < 18f) s.touchDown(nx, ny) else s.touchMove(nx, ny)
            }
            if (at(21.5f)) s.touchUp()
            // music from 22 s: kicks at 112 bpm, mids wander
            if (t >= 22f) {
                inp.audio.source = AudioFrame.Source.MUSIC
                val beat = (t * 112f / 60f) % 1f
                inp.audio.bass = (1f - beat).let { it * it * it }
                inp.audio.mid = 0.35f + 0.3f * sin(t * 5.3f)
            }
            s.update(dt, inp)
            // the camera as draw() builds it (without the hover)
            val a = g("az") * PI.toFloat() / 180f
            rig.pose(a)
            if (bot != null) {
                // where the body faces, from its matrix: the rest front (+z) through the body bone
                val m = bot.mats
                val fx = m[2]; val fz = m[10]
                val camX = sin(a); val camZ = kotlin.math.cos(a)
                val ang = Math.toDegrees(kotlin.math.acos(((fx * camX + fz * camZ) / kotlin.math.sqrt(fx * fx + fz * fz)).toDouble().coerceIn(-1.0, 1.0)))
                worstBack = maxOf(worstBack, ang)
            }
            if (n % 2 == 0) {
                if (n > 0) out.append(',')
                out.append("{\"t\":%.3f,\"az\":%.3f,\"el\":%.3f,\"d\":%.4f,\"y\":%.4f,\"roll\":%.3f,\"lx\":%.4f,\"lz\":%.4f,\"fade\":%.3f,\"m\":[".format(t, g("az"), g("el"), g("dist"), g("ty"), g("roll"), g("lookX"), g("lookZ"), g("fadeIn")))
                out.append(rig.mats.joinToString(",") { "%.4f".format(it) })
                out.append("]")
                if (bot != null) out.append(",\"face\":[" + bot.face.joinToString(",") { "%.3f".format(it) } + "]")
                out.append("}")
            }
            assertTrue(rig.mats.all { it.isFinite() && abs(it) < 20f })
            t += dt; n++
        }
        out.append("]}")
        if (bot != null) { println("Nimbus: furthest the body turned from the camera = %.1f°".format(worstBack)); assertTrue("back showed: $worstBack", worstBack < 55.0) }
        if (System.getenv("BAKE") != null) {
            val dir = File("build/bake").apply { mkdirs() }
            File(dir, "${look.file}.json").writeText(out.toString())
            println("baked ${look.file}: ${n / 2} frames, $swipes swipes")
        }
    }
}
