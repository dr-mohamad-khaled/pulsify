package app.pulsify.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.pulsify.engine.creatureInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/*
 * The intro: five pages on pure black.
 *  1. Screenpals: the logo springs in over a fast reel of pals (a card a second) and a ring of the whole cast.
 *  2. Interactive: a phone with a real pal running in it (the same engine as the wallpaper). Touch it.
 *  3. Music and status: the same phone plays out low battery, charging, then a bot dancing to music.
 *  4. Super wallpapers: a statue on a lock screen; the phone wakes, unlocks, and every swipe flies the camera.
 *  5. Pick who moves in first: the whole cast, nothing picked until you pick.
 * Only the page you are on runs the engine; the others show a still.
 */

private val LAV = Color(0xFFCDB4FF); private val AMB = Color(0xFFFFB36B); private val VIO = Color(0xFF9D4EDD); private val MINT = Color(0xFF4ADE80)
private val OUT = CubicBezierEasing(.2f, .9f, .2f, 1f)

private class Page(val over: String, val l1: String, val l2: String, val body: String, val acc: Color)
private val PAGES = listOf(
    Page("Screenpals", "Your phone has", "a personality now.", "Real-time pals living inside your home screen.", LAV),
    Page("Interactive live wallpapers", "Tap, drag, or fling.", "They actually react.", "Right there on your home screen. Go on, touch one.", AMB),
    Page("Music and status", "Dances to your music.", "Reacts to your phone.", "Low battery, charging, a song coming on: your pal notices all of it.", VIO),
    Page("Super wallpapers", "The next stage of", "interactive wallpapers.", "Every unlock is a cinematic scene. Every swipe is a new perspective.", AMB),
    Page("Battery efficient · zero slowdowns", "Pick who moves in", "first.", "Built to stay fast and light on battery.", LAV),
)

/** One pal on the pick page: what it sets (character, style, liquid variant) and its card. */
class IntroPick(val id: Int, val style: Int, val variant: Int, val name: String, val pic: String)
private val CAST = listOf(
    IntroPick(15, 0, 0, "Droppy", "thumbs/creature_15_0.jpg"),
    IntroPick(1, 0, 0, "Jelly Bean", "thumbs/creature_1_0.jpg"),
    IntroPick(8, 0, 0, "Bots", "thumbs/creature_8_0.jpg"),
    IntroPick(4, 0, 0, "Kiwi", "thumbs/creature_4.jpg"),
    IntroPick(10, 0, 0, "Snowy", "thumbs/creature_10.jpg"),
    IntroPick(5, 1, 0, "Deep Sea", "thumbs/creature_5_1.jpg"),
    IntroPick(6, 0, 0, "Reaper", "thumbs/creature_6_0.jpg"),
    IntroPick(9, 0, 0, "Gloop Gang", "thumbs/creature_9.jpg"),
    IntroPick(11, 0, 0, "Lost in Space", "thumbs/creature_11_0.jpg"),
    IntroPick(14, 0, 0, "Pharaohs", "thumbs/statue_0.jpg"),
    IntroPick(13, 0, 0, "Phantoms", "thumbs/shadow_0.jpg"),
    IntroPick(0, 0, 3, "Liquids", "thumbs/sky_3.jpg"),
)

/** Points the in-app preview at one pal (the draft; the live wallpaper is untouched). */
private fun showPal(id: Int, style: Int, variant: Int = 3) {
    val p = app.pulsify.core.Pulse.prefs
    p.video = -1; p.character = id; p.style = style; p.env = 0; p.coat = 0; p.variant = variant
}

/** Clears every demo override the intro used. */
private fun resetDemos() {
    val P = app.pulsify.core.Pulse
    P.previewCharging = false; P.previewLowBattery = false; P.previewBattery = -1f; P.audio.silentDemo = false
}

@Composable
private fun asset(path: String, max: Int): ImageBitmap? {
    val ctx = LocalContext.current
    val b by produceState<ImageBitmap?>(null, path) { value = withContext(Dispatchers.IO) { decodeSmall(ctx, path, max) } }
    return b
}

/** Seconds since this composable appeared, ticking every frame (only while it is on screen). */
@Composable
private fun clock(): Float {
    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) { val t0 = withFrameNanos { it }; while (true) withFrameNanos { t = (it - t0) / 1e9f } }
    return t
}

/** The one engine every intro page shows (made once, moved between pages: no GL start-up per page). */
private val LocalIntroLoop = androidx.compose.runtime.staticCompositionLocalOf<app.pulsify.engine.GlLoop?> { null }

@Composable
fun IntroScreen(onDone: (IntroPick) -> Unit) {
    val ctx = LocalContext.current
    val introLoop = remember {
        app.pulsify.engine.GlLoop(ctx, provideInput = { input, dt -> app.pulsify.core.Pulse.fillInput(input, dt, preview = true, parallax = 0f) }).also { it.maxFps = 60; it.fpsCap = 0 }
    }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { introLoop.setRunning(false); introLoop.quit(waitMs = 300) } }
    androidx.compose.runtime.CompositionLocalProvider(LocalIntroLoop provides introLoop) { IntroPages(onDone) }
}

@Composable
private fun IntroPages(onDone: (IntroPick) -> Unit) {
    val pager = rememberPagerState { PAGES.size }
    val scope = rememberCoroutineScope()
    var pick by remember { mutableStateOf<IntroPick?>(null) }
    var nudge by remember { mutableIntStateOf(0) }
    val page = pager.currentPage
    val last = page == PAGES.size - 1
    val acc = PAGES[page].acc
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { resetDemos() } }
    PulsifyTheme(if (last) AMB else LAV, AMB) {
        val c = LocalPulse.current
        val accA by androidx.compose.animation.animateColorAsState(acc, tween(900), label = "acc")
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            Starfield(pager.currentPage + pager.currentPageOffsetFraction, accA)
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).windowInsetsPadding(WindowInsets.navigationBars)) {
                // progress segments + skip
                Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        for (i in PAGES.indices) {
                            val f by animateFloatAsState(if (i <= page) 1f else 0f, tween(500, easing = OUT), label = "seg")
                            Box(Modifier.weight(1f).height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.14f))) {
                                Box(Modifier.fillMaxHeight().fillMaxWidth(f).background(accA))
                            }
                        }
                    }
                    Spacer(Modifier.width(16.dp))
                    val sk by animateFloatAsState(if (last) 0f else 1f, label = "skip")
                    Text("Skip", style = T.small, color = c.sub, modifier = Modifier.graphicsLayer { alpha = sk }
                        .pressable { if (!last) scope.launch { pager.animateScrollToPage(PAGES.size - 1) } })
                }
                HorizontalPager(pager, Modifier.weight(1f)) { i ->
                    val p = PAGES[i]
                    val on = pager.currentPage == i && !pager.isScrollInProgress || (pager.currentPage == i && abs(pager.currentPageOffsetFraction) < .2f)
                    val settled = pager.settledPage == i
                    val off = (pager.currentPage - i) + pager.currentPageOffsetFraction
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxWidth().weight(1f).graphicsLayer {
                            // the stage drifts slower than the page and shrinks a little as it leaves
                            translationX = off * size.width * .35f; val k = 1f - .12f * abs(off).coerceAtMost(1f); scaleX = k; scaleY = k; alpha = 1f - .7f * abs(off).coerceAtMost(1f)
                        }, contentAlignment = Alignment.Center) {
                            when (i) {
                                0 -> LogoStage(on)
                                1 -> TouchStage(settled)
                                2 -> StatusStage(settled)
                                3 -> SuperStage(settled)
                                else -> PickStage(on, pick, nudge) { pick = it }
                            }
                        }
                        Copy(p, on)
                    }
                }
                Column(Modifier.padding(horizontal = 22.dp)) {
                    Gap(18.dp)
                    val chosen = pick
                    GlowButton(if (!last) "Next" else if (chosen == null) "Pick your first Screen Pal" else "Start with ${chosen.name}", Modifier.fillMaxWidth()) {
                        if (!last) scope.launch { pager.animateScrollToPage(page + 1, animationSpec = tween(800, easing = CubicBezierEasing(.7f, 0f, .2f, 1f))) }
                        else if (chosen == null) nudge++
                        else { resetDemos(); onDone(chosen) }
                    }
                    Gap(10.dp)
                    Text("By continuing you agree to the Terms and the Privacy Policy (Settings).", style = T.micro.copy(fontSize = 11.sp), color = Color(0xFF6C6580),
                        modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    Gap(14.dp)
                }
            }
        }
    }
}

/** Overline, a two-line headline that rises line by line (sized to fit the screen), and the copy fading in after it. */
@Composable
private fun Copy(p: Page, on: Boolean) {
    val c = LocalPulse.current
    val a1 = remember { Animatable(0f) }; val a2 = remember { Animatable(0f) }; val a3 = remember { Animatable(0f) }
    LaunchedEffect(on) {
        if (on) { launch { a1.animateTo(1f, tween(900, easing = OUT)) }; launch { delay(80); a2.animateTo(1f, tween(900, easing = OUT)) }; launch { delay(250); a3.animateTo(1f, tween(800, easing = OUT)) } }
        else { a1.snapTo(0f); a2.snapTo(0f); a3.snapTo(0f) }
    }
    BoxWithConstraints(Modifier.padding(horizontal = 26.dp)) {
        // one size for both lines: as big as the longer line allows, at most the display size
        val measurer = androidx.compose.ui.text.rememberTextMeasurer()
        val d = LocalDensity.current
        val fit = remember(p, maxWidth) {
            val w = maxOf(measurer.measure(p.l1, T.display).size.width, measurer.measure(p.l2, T.display).size.width).toFloat()
            val avail = with(d) { maxWidth.toPx() }
            if (w <= avail) 1f else (avail / w) * 0.98f
        }
        val style = T.display.copy(fontSize = T.display.fontSize * fit, lineHeight = T.display.lineHeight * fit)
        Column {
            Text(p.over.uppercase(), style = T.micro.copy(fontSize = 11.sp, letterSpacing = .14.em, fontWeight = FontWeight.Bold), color = p.acc,
                modifier = Modifier.graphicsLayer { alpha = a3.value; translationY = (1 - a3.value) * 40f })
            Gap(12.dp)
            for ((line, a) in listOf(p.l1 to a1, p.l2 to a2)) {
                Box(Modifier.clip(RoundedCornerShape(0.dp))) {
                    Text(line, style = style, color = c.text, maxLines = 1, softWrap = false, modifier = Modifier.graphicsLayer { translationY = (1 - a.value) * size.height * 1.1f; alpha = .2f + .8f * a.value })
                }
            }
            Gap(12.dp)
            Text(p.body, style = T.body, color = c.sub, modifier = Modifier.graphicsLayer { alpha = a3.value; translationY = (1 - a3.value) * 40f })
            Gap(8.dp)
        }
    }
}

/** Twinkling stars with parallax across the pages, and a slow wash of the page colour. */
@Composable
private fun Starfield(pos: Float, acc: Color) {
    val stars = remember { List(110) { floatArrayOf(Random.nextFloat(), Random.nextFloat(), .2f + Random.nextFloat() * .8f, Random.nextFloat() * 6f) } }
    val t = clock()
    Canvas(Modifier.fillMaxSize()) {
        drawCircle(Brush.radialGradient(listOf(acc.copy(alpha = .22f), Color.Transparent), center = Offset(size.width * .5f, size.height * .33f), radius = size.width * .85f),
            radius = size.width * .85f, center = Offset(size.width * .5f, size.height * .33f))
        for (s in stars) {
            val tw = .35f + .65f * abs(sin(t * 1.1f * s[2] + s[3]))
            var x = (s[0] * size.width - pos * size.width * .12f * s[2]) % size.width; if (x < 0) x += size.width
            drawCircle(if (s[2] > .85f) AMB else Color(0xFFE8E0FF), radius = s[2] * 1.6f * density, center = Offset(x, s[1] * size.height), alpha = tw * s[2] * .8f)
        }
    }
}

// ------------------------------------------------------------------ 1: the logo and a fast reel of pals
private class ReelPal(val pic: String, val name: String, val acc: Color)
private val REEL = listOf(
    ReelPal("thumbs/creature_1_0.jpg", "Jelly Bean", Color(0xFFFF4F72)),
    ReelPal("thumbs/creature_15_0.jpg", "Droppy", Color(0xFF6EC8FF)),
    ReelPal("thumbs/creature_8_0.jpg", "Orbi", Color(0xFF5EF0D8)),
    ReelPal("thumbs/statue_0.jpg", "Tutankhamun", AMB),
    ReelPal("thumbs/creature_4.jpg", "Kiwi", Color(0xFF7BE08A)),
    ReelPal("thumbs/creature_6_0.jpg", "Reaper", Color(0xFFB380FF)),
    ReelPal("thumbs/sky_10.jpg", "Fireworks", Color(0xFFFF4FA8)),
    ReelPal("thumbs/creature_5_1.jpg", "Crimson Betta", Color(0xFFFF5A5A)),
    ReelPal("thumbs/creature_10.jpg", "Snowy", Color(0xFFFFB45C)),
    ReelPal("thumbs/shadow_0.jpg", "Phantom", Color(0xFFFF2EC4)),
    ReelPal("thumbs/creature_11_0.jpg", "Cosmo", Color(0xFF9DB8FF)),
    ReelPal("thumbs/sky_8.jpg", "Liquid Fire", Color(0xFFFF7A2F)),
    ReelPal("thumbs/creature_8_1.jpg", "Pixel", AMB),
    ReelPal("thumbs/creature_15_1.jpg", "Honey Droppy", Color(0xFFFFB13B)),
)
private const val REEL_STEP = 1.05f

private fun backOut(x: Float): Float { val c1 = 1.70158f; val c3 = c1 + 1f; val y = x - 1f; return 1f + c3 * y * y * y + c1 * y * y }
private fun easeIn3(x: Float) = x * x * x

@Composable
private fun LogoStage(on: Boolean) {
    val t = clock()
    val pics = REEL.map { asset(it.pic, 420) }
    val letters = remember { List(10) { Animatable(0f) } }
    val start = remember(on) { floatArrayOf(-1f) }
    LaunchedEffect(on) {
        if (on) { letters.forEachIndexed { i, a -> launch { delay(i * 45L); a.animateTo(1f, spring(dampingRatio = .45f, stiffness = 260f)) } } }
        else letters.forEach { it.snapTo(0f) }
    }
    if (start[0] < 0f) start[0] = t
    val rt = (t - start[0] - .35f).coerceAtLeast(0f)          // the reel starts right after the logo
    val idx = (rt / REEL_STEP).toInt()
    val f = (rt / REEL_STEP) - idx
    val cur = REEL[idx % REEL.size]
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val d = LocalDensity.current
        val cardW = minOf(maxWidth * .5f, maxHeight * .42f)
        val cardH = cardW * 1.36f
        val cy = maxHeight * .58f
        // a ring of every pal turning around the stage; the one on stage swells
        val ring = minOf(maxWidth * .44f, maxHeight * .42f)
        REEL.forEachIndexed { i, rp ->
            val a = i / REEL.size.toFloat() * 2f * PI.toFloat() + t * .35f
            val isCur = i == idx % REEL.size
            val pop = if (isCur) (1f - abs(f - .25f) * 2.5f).coerceIn(0f, 1f) else 0f
            val pic = pics[i]
            val sz = 34.dp * (1f + .45f * pop)
            Box(Modifier.align(Alignment.TopCenter).graphicsLayer {
                translationX = cos(a) * ring.toPx(); translationY = (cy - sz / 2).toPx() + sin(a) * ring.toPx() * .62f
                val depth = .65f + .35f * (sin(a) + 1f) / 2f
                scaleX = depth; scaleY = depth; alpha = .35f + .55f * depth * depth + .1f * pop
            }.size(sz).clip(CircleShape).border(1.5.dp, rp.acc.copy(alpha = .5f + .5f * pop), CircleShape).background(Color(0xFF15121E))) {
                if (pic != null) Image(pic, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        // a pulse ring and a glow each time a pal lands
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2, cy.toPx())
            val land = ((f - .22f) / .6f).coerceIn(0f, 1f)
            if (land in 0.001f..0.999f) {
                val e = 1 - (1 - land).pow(3)
                drawCircle(cur.acc, radius = cardW.toPx() * (.55f + 1.1f * e), center = c, alpha = .7f * (1 - land), style = Stroke(2.dp.toPx()))
                drawCircle(Color.White, radius = cardW.toPx() * (.5f + .8f * e), center = c, alpha = .25f * (1 - land), style = Stroke(1.dp.toPx()))
            }
            drawCircle(Brush.radialGradient(listOf(cur.acc.copy(alpha = .28f), Color.Transparent), center = c, radius = cardW.toPx() * 1.3f), radius = cardW.toPx() * 1.3f, center = c)
        }
        // the cards: the one leaving whips out to the left, the next flies in from depth and springs into place
        for (k in 1 downTo 0) {
            val i = idx - k
            if (i < 0) continue
            val rp = REEL[i % REEL.size]; val pic = pics[i % REEL.size]
            val enter = if (k == 0) backOut((f / .42f).coerceIn(0f, 1f)) else 1f
            val leave = if (k == 1) easeIn3((f / .32f).coerceIn(0f, 1f)) else 0f
            if (k == 1 && leave >= 1f) continue
            Box(Modifier.align(Alignment.TopCenter).graphicsLayer {
                cameraDistance = 14f * density
                val inX = (1f - enter) * 170.dp.toPx(); val outX = -leave * 210.dp.toPx()
                translationX = inX + outX
                translationY = (cy - cardH / 2).toPx() + (1f - enter) * -40.dp.toPx() + leave * 20.dp.toPx()
                rotationY = (1f - enter) * 62f - leave * 70f
                rotationZ = (1f - enter) * 9f - leave * 12f + (if (k == 0) sin(t * 1.6f) * 1.2f else 0f)
                val sc = (.55f + .45f * enter) * (1f - .3f * leave) * (if (k == 0) 1f + .03f * f else 1f)
                scaleX = sc; scaleY = sc
                alpha = (enter * 3f).coerceIn(0f, 1f) * (1f - leave)
            }.width(cardW).height(cardH).clip(RoundedCornerShape(26.dp)).border(1.5.dp, Brush.verticalGradient(listOf(rp.acc, rp.acc.copy(alpha = .15f))), RoundedCornerShape(26.dp))) {
                if (pic != null) Image(pic, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().graphicsLayer {
                    val z = 1.12f - .08f * (if (k == 0) f else 1f); scaleX = z; scaleY = z })
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.55f to Color.Transparent, 1f to Color.Black.copy(alpha = .85f))))
                Text(rp.name, style = T.name.copy(fontSize = 20.sp, lineHeight = 21.sp), color = Color.White, maxLines = 1,
                    modifier = Modifier.align(Alignment.BottomStart).padding(start = 14.dp, bottom = 12.dp))
            }
        }
        // logo letters spring in
        Row(Modifier.align(Alignment.TopCenter).padding(top = maxHeight * .04f)) {
            "Screenpals".forEachIndexed { i, ch ->
                val a = letters[i].value
                Text(ch.toString(), style = T.hero.copy(fontSize = 38.sp), color = if (i >= 6) LAV else Color.White,
                    modifier = Modifier.graphicsLayer { alpha = a.coerceIn(0f, 1f); translationY = (1 - a) * 60f; scaleX = .6f + .4f * a; scaleY = .6f + .4f * a })
            }
            Box(Modifier.padding(top = 34.dp).size(8.dp).graphicsLayer { alpha = letters[9].value.coerceIn(0f, 1f) }.clip(CircleShape).background(cur.acc))
        }
    }
}

// ------------------------------------------------------------------ the phone and a live pal in it

/** A phone outline: black screen, thin lit edge, a camera hole. */
@Composable
private fun PhoneFrame(modifier: Modifier, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
    Box(
        modifier.aspectRatio(9f / 19.5f).clip(RoundedCornerShape(30.dp)).background(Color.Black)
            .border(1.5.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = .3f), Color.White.copy(alpha = .06f))), RoundedCornerShape(30.dp)),
    ) {
        content()
        Box(Modifier.align(Alignment.TopCenter).padding(top = 9.dp).size(9.dp).clip(CircleShape).background(Color(0xFF111015)))
    }
}

/** The real engine (only while [live]) over a still of the same pal, so a page never opens on black. */
@Composable
private fun LivePal(live: Boolean, still: String, onLoop: (app.pulsify.engine.GlLoop) -> Unit = {}, scale: Float = .6f) {
    val pic = asset(still, 500)
    Box(Modifier.fillMaxSize()) {
        if (pic != null) Image(pic, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        if (live) LiveSky(Modifier.fillMaxSize(), renderScale = scale, interactive = true, fpsCap = 0, onLoop = onLoop, shared = LocalIntroLoop.current)
    }
}

@Composable
private fun Chip(text: String, on: Boolean, color: Color, onClick: (() -> Unit)? = null) {
    val bg by androidx.compose.animation.animateColorAsState(if (on) color else Color(0xA61E192B), tween(350), label = "chip")
    val fg by androidx.compose.animation.animateColorAsState(if (on) Color(0xFF0D0A14) else Color(0xFFD9D2EA), tween(350), label = "chipfg")
    Text(text, style = T.small.copy(fontWeight = FontWeight.Bold), color = fg,
        modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(bg).border(1.dp, Color.White.copy(alpha = if (on) 0f else .08f), RoundedCornerShape(14.dp))
            .then(if (onClick != null) Modifier.pressable(scaleDown = .94f, onClick = onClick) else Modifier).padding(horizontal = 12.dp, vertical = 7.dp))
}

// ------------------------------------------------------------------ 2: touch a real pal
private val TOUCH_PALS = listOf(Triple(15, 0, "Droppy"), Triple(1, 0, "Jelly Bean"), Triple(8, 1, "Bot"))
private val TOUCH_STILLS = listOf("thumbs/creature_15_0.jpg", "thumbs/creature_1_0.jpg", "thumbs/creature_8_1.jpg")

@Composable
private fun TouchStage(live: Boolean) {
    var sel by remember { mutableIntStateOf(0) }
    LaunchedEffect(live, sel) { if (live) { resetDemos(); val (id, st) = TOUCH_PALS[sel]; showPal(id, st) } }
    val t = clock()
    Column(Modifier.fillMaxSize().padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            PhoneFrame(Modifier.fillMaxHeight()) {
                LivePal(live, TOUCH_STILLS[sel])
                // a soft "touch here" pulse for the first seconds
                val hint = (1f - ((t - 2.5f) / 1.5f)).coerceIn(0f, 1f)
                if (hint > 0f) Canvas(Modifier.fillMaxSize()) {
                    val ph = (t % 1.4f) / 1.4f
                    val ctr = Offset(size.width * .5f, size.height * .62f)
                    drawCircle(Color.White.copy(alpha = .5f * (1 - ph) * hint), radius = 14.dp.toPx() + 30.dp.toPx() * ph, center = ctr, style = Stroke(1.5.dp.toPx()))
                    drawCircle(Color.White.copy(alpha = .22f * hint), radius = 12.dp.toPx(), center = ctr)
                }
            }
        }
        Gap(12.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TOUCH_PALS.forEachIndexed { i, (_, _, n) -> Chip(n, sel == i, AMB) { sel = i } }
        }
    }
}

// ------------------------------------------------------------------ 3: low battery, charging, a song
@Composable
private fun StatusStage(live: Boolean) {
    var phase by remember { mutableIntStateOf(0) }
    var level by remember { mutableFloatStateOf(.8f) }
    LaunchedEffect(live) {
        if (!live) return@LaunchedEffect
        val P = app.pulsify.core.Pulse
        while (true) {
            // the drop shrinks to a bead when the battery is low
            resetDemos(); showPal(15, 0); phase = 0
            P.previewLowBattery = true; P.previewBattery = .07f
            delay(4200)
            // plugged in: rain falls on it and it grows back
            P.previewLowBattery = false; P.previewCharging = true; phase = 1
            val t0 = withFrameNanos { it }
            while (true) { val s = withFrameNanos { (it - t0) / 1e9f }; P.previewBattery = (.12f + s / 5.2f * .82f).coerceAtMost(.94f); level = P.previewBattery; if (s > 5.2f) break }
            // a song comes on: a bot dances
            resetDemos(); showPal(8, 0); phase = 2
            P.audio.silentDemo = true
            delay(6000)
        }
    }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { resetDemos() } }
    Column(Modifier.fillMaxSize().padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            PhoneFrame(Modifier.fillMaxHeight()) {
                LivePal(live, if (phase == 2) "thumbs/creature_8_0.jpg" else "thumbs/creature_15_0.jpg")
                // a little status bar so it reads as a phone
                Row(Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (phase == 2) Text("♪", style = T.micro, color = Color.White.copy(alpha = .8f))
                    Spacer(Modifier.width(6.dp))
                    BatteryGlyph(if (phase == 0) .07f else if (phase == 1) level else .8f, phase == 1, phase == 0)
                }
            }
        }
        Gap(12.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Battery low", phase == 0, Color(0xFFFF6B5B)); Chip("Charging", phase == 1, MINT); Chip("Music on", phase == 2, LAV)
        }
    }
}

@Composable
private fun BatteryGlyph(level: Float, charging: Boolean, low: Boolean) {
    Canvas(Modifier.width(20.dp).height(10.dp)) {
        val w = size.width - 2.dp.toPx(); val h = size.height
        drawRoundRect(Color.White.copy(alpha = .7f), size = androidx.compose.ui.geometry.Size(w, h), cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.5.dp.toPx()), style = Stroke(1.dp.toPx()))
        drawRect(Color.White.copy(alpha = .7f), topLeft = Offset(w + .5.dp.toPx(), h * .3f), size = androidx.compose.ui.geometry.Size(1.5.dp.toPx(), h * .4f))
        val inner = 2.dp.toPx()
        drawRoundRect(if (low) Color(0xFFFF5A4F) else if (charging) MINT else Color.White, topLeft = Offset(inner, inner),
            size = androidx.compose.ui.geometry.Size((w - inner * 2) * level.coerceIn(.04f, 1f), h - inner * 2), cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.dp.toPx()))
    }
}

// ------------------------------------------------------------------ 4: lock screen, unlock, swipe
@Composable
private fun SuperStage(live: Boolean) {
    var loop by remember { mutableStateOf<app.pulsify.engine.GlLoop?>(null) }
    // 0 screen off, 1 lock screen, 2 unlocking, 3 home, 4 swipe
    var phase by remember { mutableIntStateOf(0) }
    var pageNo by remember { mutableIntStateOf(0) }
    val swipe = remember { Animatable(0f) }      // finger travel 0..1
    val home = remember { Animatable(0f) }       // home-screen icons 0..1
    val dark = remember { Animatable(1f) }       // screen off
    LaunchedEffect(live) {
        if (!live) return@LaunchedEffect
        resetDemos(); showPal(app.pulsify.engine.STATUE_ID, 0)
        delay(700)
        while (true) {
            phase = 0; pageNo = 0; home.snapTo(0f); dark.snapTo(1f)
            delay(500)
            // the screen wakes: the statue punches in
            phase = 1; loop?.perform("wake"); dark.animateTo(0f, tween(260))
            delay(2300)
            // swipe up to unlock: the drone flies round it
            phase = 2; swipe.snapTo(0f); swipe.animateTo(1f, tween(650, easing = OUT)); loop?.perform("unlock")
            phase = 3; home.animateTo(1f, tween(500)); delay(2200)
            // every page, a new angle
            for (k in 0 until 2) {
                phase = 4; swipe.snapTo(0f); swipe.animateTo(1f, tween(520, easing = OUT)); loop?.perform("next"); pageNo = (pageNo + 1) % 3
                phase = 3; delay(2300)
            }
            dark.animateTo(1f, tween(300))
        }
    }
    Column(Modifier.fillMaxSize().padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            PhoneFrame(Modifier.fillMaxHeight()) {
                LivePal(live, "thumbs/statue_0.jpg", onLoop = { loop = it }, scale = .8f)
                val h = home.value
                // lock screen: the time and a lock
                if (phase <= 2) Column(Modifier.align(Alignment.TopCenter).padding(top = 34.dp).graphicsLayer { alpha = 1f - swipe.value.takeIf { phase == 2 }.let { it ?: 0f } },
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    LockGlyph(open = phase == 2)
                    Gap(6.dp)
                    Text("12:34", style = T.hero.copy(fontSize = 40.sp, fontWeight = FontWeight.Light), color = Color.White.copy(alpha = .92f))
                    Text("Monday, December 1", style = T.micro, color = Color.White.copy(alpha = .7f))
                }
                // home screen: icons slide with each swipe
                if (h > 0f) Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp).graphicsLayer {
                    alpha = h; translationX = if (phase == 4) -swipe.value * size.width * .25f else 0f
                }, horizontalAlignment = Alignment.CenterHorizontally) {
                    for (r in 0 until 1) Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        repeat(4) { Box(Modifier.size(22.dp).clip(RoundedCornerShape(7.dp)).background(Color.White.copy(alpha = .16f)).border(.5.dp, Color.White.copy(alpha = .14f), RoundedCornerShape(7.dp))) }
                    }
                    Gap(8.dp)
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        repeat(3) { i -> Box(Modifier.size(5.dp).clip(CircleShape).background(Color.White.copy(alpha = if (i == pageNo) .9f else .3f))) }
                    }
                }
                // the finger: up to unlock, sideways to change page
                val f = swipe.value
                if ((phase == 2 || phase == 4) && f < 1f) Canvas(Modifier.fillMaxSize()) {
                    val a = if (f < .15f) f / .15f else (1f - f) / .85f
                    val p = if (phase == 2) Offset(size.width * .5f, size.height * (.86f - .38f * f)) else Offset(size.width * (.78f - .5f * f), size.height * .6f)
                    drawCircle(Color.White.copy(alpha = .28f * a), radius = 16.dp.toPx(), center = p)
                    drawCircle(Color.White.copy(alpha = .75f * a), radius = 16.dp.toPx(), center = p, style = Stroke(1.5.dp.toPx()))
                }
                if (dark.value > 0f) Box(Modifier.fillMaxSize().graphicsLayer { alpha = dark.value }.background(Color.Black))
            }
        }
        Gap(12.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Screen on", phase == 1, AMB); Chip("Unlock", phase == 2 || (phase == 3 && pageNo == 0), AMB); Chip("Swipe", phase == 4 || (phase == 3 && pageNo > 0), AMB)
        }
    }
}

@Composable
private fun LockGlyph(open: Boolean) {
    val lift by animateFloatAsState(if (open) 1f else 0f, tween(300), label = "lock")
    Canvas(Modifier.size(14.dp, 18.dp)) {
        val w = size.width; val h = size.height
        drawRoundRect(Color.White.copy(alpha = .85f), topLeft = Offset(0f, h * .45f), size = androidx.compose.ui.geometry.Size(w, h * .55f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()))
        translate(0f, -h * .12f * lift) {
            drawArc(Color.White.copy(alpha = .85f), 180f, 180f, false, topLeft = Offset(w * .18f, h * .08f), size = androidx.compose.ui.geometry.Size(w * .64f, h * .7f), style = Stroke(1.6.dp.toPx()))
        }
    }
}

// ------------------------------------------------------------------ 5: pick your first pal
@Composable
private fun PickStage(on: Boolean, pick: IntroPick?, nudge: Int, onPick: (IntroPick) -> Unit) {
    val ins = remember { Animatable(0f) }
    LaunchedEffect(on) { if (on) ins.animateTo(1f, tween(1100, easing = OUT)) else ins.snapTo(0f) }
    // "Pick your first Screen Pal" pressed with nothing picked: the cards give a little hop
    val hop = remember { Animatable(0f) }
    LaunchedEffect(nudge) { if (nudge > 0) { hop.snapTo(1f); hop.animateTo(0f, spring(dampingRatio = .35f, stiffness = 300f)) } }
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
        val cols = 4
        val gap = 8.dp
        val cellW = (maxWidth - gap * (cols - 1)) / cols
        val rows = (CAST.size + cols - 1) / cols
        val cellH = minOf(cellW / .78f, (maxHeight - gap * (rows - 1)) / rows)
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            CAST.chunked(cols).forEachIndexed { row, group ->
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    group.forEachIndexed { col, cp ->
                        val k = ((ins.value * 1.8f) - (row * cols + col) * .07f).coerceIn(0f, 1f)
                        val sel = cp === pick
                        val sc by animateFloatAsState(if (sel) 1.06f else 1f, spring(dampingRatio = .5f), label = "sel")
                        val pic = asset(cp.pic, 220)
                        Box(Modifier.width(cellW).height(cellH).graphicsLayer {
                            alpha = k; translationY = (1 - k) * 60f - hop.value * 18f * sin((row * cols + col) * .9f + 1f).let { abs(it) } * density
                            val s = (.9f + .1f * k) * sc; scaleX = s; scaleY = s
                        }
                            .clip(RoundedCornerShape(16.dp)).border(if (sel) 2.dp else 1.dp, if (sel) LAV else Color.White.copy(alpha = .08f), RoundedCornerShape(16.dp))
                            .pressable(scaleDown = .94f) { onPick(cp) }) {
                            if (pic != null) Image(pic, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.5f to Color.Transparent, 1f to Color.Black.copy(alpha = .88f))))
                            Text(cp.name, style = T.micro.copy(fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 12.sp), color = Color.White, maxLines = 2,
                                modifier = Modifier.align(Alignment.BottomStart).padding(6.dp))
                            if (sel) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(16.dp).clip(CircleShape).background(LAV), contentAlignment = Alignment.Center) {
                                Canvas(Modifier.size(8.dp)) {
                                    drawPath(androidx.compose.ui.graphics.Path().apply { moveTo(0f, size.height * .55f); lineTo(size.width * .38f, size.height * .9f); lineTo(size.width, size.height * .1f) },
                                        Color(0xFF0D0A14), style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
