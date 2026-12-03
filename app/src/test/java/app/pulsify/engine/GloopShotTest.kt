package app.pulsify.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.FileOutputStream

/** Renders the Gloop Gang offline (a fling and the wobble after it) to /tmp/gloop_*.png for a visual check. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class GloopShotTest {
    @Test fun wobble() {
        val g = GloopScene(ApplicationProvider.getApplicationContext())
        g.onSurfaceChanged(540, 1170)
        val input = SceneInput().apply { coat = 1 }
        val paint = CanvasCreature::class.java.getDeclaredMethod("paint", Canvas::class.java).apply { isAccessible = true }
        val dt = 1f / 60f
        repeat(120) { g.update(dt, input) }
        // grab the first blob and fling it sideways
        val bx = GloopScene::class.java.getDeclaredField("blobs").apply { isAccessible = true }.get(g) as List<*>
        val b0 = bx[0]!!
        val fx = b0.javaClass.getDeclaredField("cx").apply { isAccessible = true }; val fy = b0.javaClass.getDeclaredField("cy").apply { isAccessible = true }
        val x0 = fx.getFloat(b0) / 540f; val y0 = fy.getFloat(b0) / 1170f
        g.touchDown(x0, y0)
        for (i in 1..12) { g.touchMove(x0 + i * .025f, y0 - i * .01f); g.update(dt, input) }
        g.touchUp()
        val shots = intArrayOf(0, 4, 8, 14, 22, 34, 50, 80)
        var f = 0
        for (i in 0..80) {
            g.update(dt, input)
            if (i in shots) {
                val bmp = Bitmap.createBitmap(540, 1170, Bitmap.Config.ARGB_8888)
                val c = Canvas(bmp); c.drawColor(Color.BLACK); paint.invoke(g, c)
                FileOutputStream("/tmp/gloop_${f++}.png").use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        // the other gang sizes, idle for a few seconds
        for (coat in intArrayOf(0, 3)) {
            val gg = GloopScene(ApplicationProvider.getApplicationContext()); gg.onSurfaceChanged(540, 1170)
            val inp = SceneInput().apply { this.coat = coat }
            repeat(1800) { k -> gg.update(dt, inp)
                if (coat == 3 && k % 150 == 149) { val bm = Bitmap.createBitmap(540, 1170, Bitmap.Config.ARGB_8888); val cc = Canvas(bm); cc.drawColor(Color.BLACK); paint.invoke(gg, cc)
                    FileOutputStream("/tmp/gloopP_${k / 150}.png").use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) } } }
            val bmp = Bitmap.createBitmap(540, 1170, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp); c.drawColor(Color.BLACK); paint.invoke(gg, c)
            FileOutputStream("/tmp/gloop_coat$coat.png").use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
