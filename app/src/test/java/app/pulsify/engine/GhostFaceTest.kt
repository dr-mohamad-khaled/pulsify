package app.pulsify.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class GhostFaceTest {
    @Test fun face() {
        val out = Bitmap.createBitmap(1024, 512, Bitmap.Config.ARGB_8888); val c = Canvas(out); c.drawColor(0xFFDDE2EE.toInt())
        var x = 0f
        for (col in intArrayOf(0xFFFF7A1A.toInt(), 0xFF7CFF2E.toInt(), 0xFF4FD8FF.toInt())) {
            c.drawBitmap(GhostFace.eye(col), x, 0f, null); c.drawBitmap(GhostFace.pupil(), x + 64f + 20f, 64f, null); x += 260f
        }
        c.drawBitmap(GhostFace.mouth(0xFFFF7A1A.toInt()), 0f, 256f, null); c.drawBitmap(GhostFace.shut(0xFFFF7A1A.toInt()), 540f, 300f, null)
        FileOutputStream("/tmp/ghost_face.png").use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
