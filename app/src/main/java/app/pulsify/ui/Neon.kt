package app.pulsify.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** A neon tube's colours: the hot core (a) running into (b) and (c) along the word. */
@Immutable
data class Neon(val a: Color, val b: Color, val c: Color)

/** Each shelf glows in its own colours, so the page reads like a strip of signs at night. */
private val SHELF_NEON = mapOf(
    "Creatures" to Neon(Color(0xFFE9DDFF), Color(0xFFCDB4FF), Color(0xFFFFB36B)),
    "Deep Sea" to Neon(Color(0xFFD9FBFF), Color(0xFF5EE0FF), Color(0xFF4ADE80)),
    "Lost in Space" to Neon(Color(0xFFE6ECFF), Color(0xFF9DB8FF), Color(0xFFE07BFF)),
    "Droppy" to Neon(Color(0xFFDDF3FF), Color(0xFF6EC8FF), Color(0xFFB06BFF)),
    "Bots" to Neon(Color(0xFFD6FFF8), Color(0xFF2DD4BF), Color(0xFF9BE15D)),
    "Pharaohs" to Neon(Color(0xFFFFF1CC), Color(0xFFFFD27A), Color(0xFFFF8A3D)),
    "Birds" to Neon(Color(0xFFE4FFE8), Color(0xFF7BE08A), Color(0xFFFFE45C)),
    "Space" to Neon(Color(0xFFF0E0FF), Color(0xFFB980FF), Color(0xFF5EE0FF)),
    "Robots" to Neon(Color(0xFFD6FFF8), Color(0xFF2DD4BF), Color(0xFFCDB4FF)),
    "Night Stage" to Neon(Color(0xFFF2E0FF), Color(0xFF9D4EDD), Color(0xFFFF4D8D)),
    "Phantoms" to Neon(Color(0xFFFFE0E6), Color(0xFFFF4D6D), Color(0xFFFFB36B)),
    "Liquids" to Neon(Color(0xFFE0F4FF), Color(0xFF6EC8FF), Color(0xFFCDB4FF)),
    "Fireworks" to Neon(Color(0xFFFFF0DD), Color(0xFFFFB36B), Color(0xFFFF5AC8)),
)
private val SPARE_NEON = SHELF_NEON.values.toList()

/** The colours for a shelf (or any name: names without their own pick one by hash, always the same one). */
fun neonFor(name: String): Neon = SHELF_NEON[name] ?: SPARE_NEON[(name.hashCode() and 0x7fffffff) % SPARE_NEON.size]

/**
 * Text lit like a neon sign: a gradient along the word with a soft halo in the tube's colour, and a single
 * bright sweep across it when it first appears (no endless animation: Home stays still and cheap).
 */
@Composable
fun NeonText(text: String, style: TextStyle, neon: Neon, modifier: Modifier = Modifier, glow: Float = 1f, sweepDelayMs: Long = 250L) {
    val sweep = remember(text) { Animatable(0f) }
    LaunchedEffect(text) {
        delay(sweepDelayMs)
        sweep.animateTo(1f, tween(1300, easing = FastOutSlowInEasing))
    }
    val brush = remember(neon) { Brush.linearGradient(listOf(neon.a, neon.b, neon.c)) }
    val lit = remember(style, brush, neon, glow) {
        style.copy(brush = brush, shadow = Shadow(neon.b.copy(alpha = (0.75f * glow).coerceIn(0f, 1f)), Offset.Zero, 34f * glow))
    }
    Text(
        text, style = lit, maxLines = 2,
        modifier = modifier
            .graphicsLayer { compositingStrategy = if (sweep.value in 0.001f..0.999f) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
            .drawWithContent {
                drawContent()
                val s = sweep.value
                if (s > 0.001f && s < 0.999f) {
                    // a white highlight slides along the letters (only where there are letters)
                    val x = -size.width * 0.4f + s * size.width * 1.8f
                    drawRect(
                        Brush.linearGradient(
                            listOf(Color.Transparent, Color.White.copy(alpha = 0.9f), Color.Transparent),
                            start = Offset(x - size.width * 0.25f, 0f), end = Offset(x, size.height),
                        ),
                        blendMode = BlendMode.SrcAtop,
                    )
                }
            },
    )
}

/** A shelf headline: the neon word, then a lit tube that runs off to the edge of the screen. */
@Composable
fun ShelfTitle(title: String, modifier: Modifier = Modifier) {
    val n = neonFor(title)
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        NeonText(title, T.title.copy(fontSize = 28.sp), n)
        Spacer(Modifier.width(14.dp))
        Box(Modifier.weight(1f).height(10.dp).padding(top = 3.dp)) {
            Canvas(Modifier.fillMaxWidth().height(10.dp)) {
                val y = size.height / 2f
                // the halo under the tube, the tube itself, and its bright end cap
                drawLine(Brush.horizontalGradient(listOf(n.b.copy(alpha = 0.35f), Color.Transparent)), Offset(0f, y), Offset(size.width, y), strokeWidth = 7.dp.toPx())
                drawLine(Brush.horizontalGradient(listOf(n.a, n.c.copy(alpha = 0.55f), Color.Transparent)), Offset(0f, y), Offset(size.width * 0.85f, y), strokeWidth = 1.5.dp.toPx())
                drawCircle(n.b.copy(alpha = 0.45f), radius = 5.dp.toPx(), center = Offset(2.dp.toPx(), y))
                drawCircle(n.a, radius = 2.2.dp.toPx(), center = Offset(2.dp.toPx(), y))
            }
        }
    }
}

