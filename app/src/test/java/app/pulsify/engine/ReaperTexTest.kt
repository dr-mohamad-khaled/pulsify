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
class ReaperTexTest {
    @Test fun textures() {
        for ((name, b) in listOf("crack" to ReaperScene.makeCrack(768, 7), "scorch" to ReaperScene.makeScorch(512, 3))) {
            val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
            Canvas(out).apply { drawColor(Color.BLACK); drawBitmap(b, 0f, 0f, null) }
            FileOutputStream("/tmp/reaper_$name.png").use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
