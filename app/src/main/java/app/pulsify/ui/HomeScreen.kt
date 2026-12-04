package app.pulsify.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.produceState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyRow
import app.pulsify.core.DISCOVERIES
import app.pulsify.core.DeviceState
import app.pulsify.core.Kind
import app.pulsify.core.Mood
import app.pulsify.core.Pulse
import app.pulsify.core.SKY_VARIANTS
import app.pulsify.engine.GlLoop
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.format.TextStyle as JTextStyle
import java.util.Locale


@Composable
fun HomeScreen(state: AppState, onOpenStudio: () -> Unit, onSettings: () -> Unit, onFriends: () -> Unit = {}) {
    val c = LocalPulse.current
    var loop by remember { mutableStateOf<GlLoop?>(null) }
    fun openCreature(id: Int) { state.applyCharacter(id); onOpenStudio() }
    // the hero's engine lives as long as Home, not as long as its list item: scrolling past the hero used to
    // tear the engine down (blocking for up to 300 ms) and build a new one on the way back
    val ctx0 = LocalContext.current
    val heroLoop = remember {
        GlLoop(ctx0, provideInput = { input, dt -> Pulse.fillInput(input, dt, preview = true, parallax = 0f) }).also { it.maxFps = 60; it.fpsCap = 30 }
    }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { heroLoop.setRunning(false); heroLoop.quit(waitMs = 300) } }
    // kept outside the screen, so coming back from a pal lands where you were (the list and every shelf)
    val list = HomeScroll.list
    // is our wallpaper the live one? A system call: asked off the main thread, never while the list moves
    // (it used to run on the main thread every 0.9 s and on every return of the hero, a hitch in the scroll)
    var live by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            if (!list.isScrollInProgress) live = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { AppState.isOurWallpaperActive(ctx0) }
            delay(2500)
        }
    }
    // the creature cards: built once for Home, not again each time their shelf scrolls back into view
    // (that listed every file in the app's thumbs folder on the main thread, mid-scroll)
    val have = remember { (try { ctx0.assets.list("thumbs") } catch (_: Exception) { null })?.toSet() ?: emptySet() }
    val cards = remember {
        (listOfNotNull(app.pulsify.engine.creatureInfo(6)) + app.pulsify.engine.CREATURES.filter { it.id !in OWN_SHELF }).flatMap { cr ->
            if (cr.styles.size <= 1) listOf(Triple(cr, -1, cr.name))
            else cr.styles.mapIndexed { i, n -> Triple(cr, i, n) }.filter { (c, i, _) -> (c.id to i) !in app.pulsify.engine.RETIRED_STYLES }
        }
    }
    val enterUntil = remember { if (list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0) 0L else android.os.SystemClock.uptimeMillis() + 1200L }

    androidx.compose.runtime.CompositionLocalProvider(LocalEnterUntil provides enterUntil) {
    LazyColumn(Modifier.fillMaxSize().background(c.bg), state = list, contentPadding = PaddingValues(bottom = 48.dp)) {
        item(key = "top") {
            Column(Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = 22.dp)) {
                Gap(10.dp)
                Header(onSettings, Modifier.enter(0))
                Gap(26.dp)
                Greeting(Modifier.enter(1))
                Gap(18.dp)
                CrashCard()
            }
        }
        item(key = "hero") {
            // the live hero pauses while the list moves, so scrolling gets the whole GPU
            Hero(state, onOpenStudio, onLoop = { loop = it }, loop = loop, live = live, modifier = Modifier.padding(horizontal = 14.dp).enter(2),
                shared = heroLoop, paused = list.isScrollInProgress)
            Gap(36.dp)
        }
        item(key = "featured") {
            // the picks, in the order we want people to meet them
            Shelf("Featured", Modifier.enter(3)) {
                items(FEATURED) { f ->
                    PosterCard(f.thumb, f.name, "", Color(f.accent), live = if (f.sky >= 0) state.isActiveSky(f.sky) else state.isActive(f.id, f.style),
                        sky = if (f.sky >= 0) f.sky else -1, sky2 = Color(f.accent)) {
                        if (f.sky >= 0) { state.applyCharacter(0); state.applyVariant(f.sky) }
                        else { state.applyCharacter(f.id); if (f.style >= 0) state.applyStyle(f.style) }
                        onOpenStudio()
                    }
                }
            }
        }
        item(key = "creatures") {
            // one card per look: a creature with several looks gets a card for each, so every one shows
            Shelf("Creatures", Modifier.enter(3)) {
                items(cards) { (cr, i, n) ->
                    val own = "creature_${cr.id}_$i.jpg"
                    PosterCard(
                        "thumbs/" + (if (i >= 0 && own in have) own else "creature_${cr.id}.jpg"), n, cr.line, Color(cr.accent),
                        live = state.isActive(cr.id, i),
                    ) { state.applyCharacter(cr.id); if (i >= 0) state.applyStyle(i); onOpenStudio() }
                }
            }
        }
        // the fish (Deep Sea) and the astronauts (Lost in Space) get shelves of their own
        for ((id, title) in listOf(5 to "Deep Sea", app.pulsify.engine.COSMO_ID to "Lost in Space")) {
            val cr = app.pulsify.engine.creatureInfo(id) ?: continue
            item(key = "own_$id") {
                Shelf(title, Modifier.enter(3)) {
                    if (id == 5) item {
                        // the diver opens the Deep Sea shelf
                        val dv = app.pulsify.engine.DIVER_INFO
                        PosterCard("thumbs/creature_${dv.id}.jpg", dv.name, dv.line, Color(dv.accent), live = state.isActive(dv.id)) {
                            state.applyCharacter(dv.id); onOpenStudio()
                        }
                    }
                    itemsIndexed(cr.styles.ifEmpty { listOf(cr.name) }) { i, n ->
                        PosterCard("thumbs/creature_${cr.id}_$i.jpg", n, cr.line, Color(cr.accent), live = state.isActive(cr.id, i)) {
                            state.applyCharacter(cr.id); state.applyStyle(i); onOpenStudio()
                        }
                    }
                }
            }
        }
        item(key = "s155") {
            // Droppy: one card per liquid
            val dr = app.pulsify.engine.DROP_INFO
            Shelf("Droppy", Modifier.enter(3)) {
                itemsIndexed(dr.styles) { i, n ->
                    PosterCard(
                        "thumbs/creature_${dr.id}_$i.jpg", n, dr.line, Color(DROP_CARD_COLORS[i % DROP_CARD_COLORS.size]),
                        live = state.isActive(dr.id, i),
                    ) { state.applyCharacter(dr.id); state.applyStyle(i); onOpenStudio() }
                }
            }
        }
        item(key = "s167") {
            // the five LED-face robots get a shelf of their own
            val bolt = app.pulsify.engine.BOLT_INFO
            Shelf("Bots", Modifier.enter(3)) {
                itemsIndexed(bolt.styles) { i, n ->
                    PosterCard(
                        "thumbs/creature_8_$i.jpg", n, bolt.line, Color(app.pulsify.engine.BOT_LOOKS[i].eye),
                        live = state.isActive(bolt.id, i),
                    ) { state.applyCharacter(bolt.id); state.applyStyle(i); onOpenStudio() }
                }
            }
        }
        // Super wallpapers: one shelf per group (pharaohs, birds, planets)
        for ((group, _) in app.pulsify.engine.STATUE_GROUPS) {
            val looks = app.pulsify.engine.STATUE_LOOKS.withIndex().filter { it.value.group == group && !it.value.hidden }
            if (looks.isEmpty()) continue
            item(key = "statues_$group") {
                Shelf(group, Modifier.enter(4)) {
                    items(looks) { (i, l) ->
                        PosterCard(
                            "thumbs/statue_$i.jpg", l.name, "", Color(0xFFFFB36B),
                            live = state.isActive(app.pulsify.engine.STATUE_ID, i),
                        ) { state.applyCharacter(app.pulsify.engine.STATUE_ID); state.applyStyle(i); onOpenStudio() }
                    }
                }
            }
        }
        item(key = "s194") {
            Shelf("Phantoms", Modifier.enter(4)) {
                item {
                    // Boo, the ghost, leads the spooky shelf
                    val gi = app.pulsify.engine.GHOST_INFO
                    PosterCard("thumbs/creature_${gi.id}.jpg", gi.name, gi.line, Color(gi.accent), live = state.isActive(gi.id)) { state.applyCharacter(gi.id); onOpenStudio() }
                }
                itemsIndexed(app.pulsify.engine.SHADOW_LOOKS) { i, l ->
                    PosterCard(
                        "thumbs/shadow_$i.jpg", l.name, "Touch it. Poke an eye. Leave it alone…", Color(l.line),
                        live = state.isActive(app.pulsify.engine.SHADOW_ID, i),
                    ) { state.applyCharacter(app.pulsify.engine.SHADOW_ID); state.applyStyle(i); onOpenStudio() }
                }
            }
        }
        for (group in listOf("Liquids", "Fireworks")) item(key = "sky_$group") {
            Shelf(group, Modifier.enter(5)) {
                items(SKY_VARIANTS.filter { !it.hidden && it.group == group }) { v ->
                    PosterCard(
                        "thumbs/sky_${v.id}.jpg", v.name, v.tagline, Color(v.accent1),
                        live = state.isActiveSky(v.id), sky = v.id, sky2 = Color(v.accent2),
                    ) { state.applyCharacter(0); state.applyVariant(v.id); onOpenStudio() }
                }
            }
        }
        item(key = "s226") { Box(Modifier.windowInsetsPadding(WindowInsets.navigationBars)) }
    }
    }
}

@Composable
private fun Header(onSettings: () -> Unit, modifier: Modifier) {
    val c = LocalPulse.current
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        OrbLogo(28.dp)
        Spacer(Modifier.width(10.dp))
        Text("Screenpals", style = T.name.copy(fontSize = 24.sp), color = c.text)
        Spacer(Modifier.weight(1f))
        Box(
            Modifier.size(42.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.06f)).border(1.dp, Color.White.copy(alpha = 0.1f), CircleShape).pressable(onClick = onSettings),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Default.Settings, contentDescription = "Settings", tint = c.sub, modifier = Modifier.size(19.dp)) }
    }
}

@Composable
private fun Greeting(modifier: Modifier) {
    val c = LocalPulse.current
    var battery by remember { mutableFloatStateOf(Pulse.device.batteryLevel) }
    var charging by remember { mutableStateOf(Pulse.device.charging) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Pulse.device.poll() }
            battery = Pulse.device.batteryLevel; charging = Pulse.device.charging
            delay(15_000)
        }
    }
    val hello = when (DeviceState.moodNow()) {
        Mood.MORNING -> "Good morning"
        Mood.DAY -> "Good afternoon"
        Mood.EVENING -> "Good evening"
        Mood.NIGHT -> "Still up?"
    }
    val today = LocalDate.now()
    val date = today.dayOfWeek.getDisplayName(JTextStyle.FULL, Locale.ENGLISH) + ", " + today.month.getDisplayName(JTextStyle.FULL, Locale.ENGLISH) + " " + today.dayOfMonth
    Column(modifier) {
        NeonText(hello, T.hero, Neon(Color(0xFFFFFFFF), Color(0xFFCDB4FF), Color(0xFFFFB36B)), glow = 0.55f)
        Gap(8.dp)
        Text(date + (if (charging) ", charging at " else ", battery at ") + "${(battery * 100).toInt()}%", style = T.body, color = c.sub)
    }
}

@Composable
private fun Hero(state: AppState, onOpenStudio: () -> Unit, onLoop: (GlLoop) -> Unit, loop: GlLoop?, live: Boolean, modifier: Modifier, shared: GlLoop? = null, paused: Boolean = false) {
    val c = LocalPulse.current
    val ctx = LocalContext.current
    Box(
        modifier.fillMaxWidth().height(520.dp).clip(RoundedCornerShape(36.dp))
            .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.04f))), RoundedCornerShape(36.dp)),
    ) {
        LiveSky(Modifier.fillMaxSize(), renderScale = 0.5f, onLoop = onLoop, shared = shared, paused = paused)
        Box(
            Modifier.fillMaxSize().pointerInput(loop) {
                detectTapGestures(
                    onTap = { o -> loop?.tap(o.x / size.width, o.y / size.height) },
                    onLongPress = { o -> loop?.longPress(o.x / size.width, o.y / size.height) },
                )
            },
        )
        StatusChip(if (live) "On your home screen" else "Preview", live = live, modifier = Modifier.padding(16.dp))
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .background(Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color.Black.copy(alpha = 0.6f), 1f to Color.Black.copy(alpha = 0.9f)))
                .padding(start = 22.dp, end = 18.dp, top = 70.dp, bottom = 20.dp),
        ) {
            AnimatedContent(state.displayName, transitionSpec = { (fadeIn() + androidx.compose.animation.slideInVertically { it / 3 }) togetherWith fadeOut() }, label = "name") { name ->
                NeonText(name, T.display.copy(fontSize = 46.sp, lineHeight = 46.sp), neonFor(name), glow = 0.9f)
            }
            Gap(18.dp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlowButton("Customize", Modifier.weight(1f), onClick = onOpenStudio)
                Spacer(Modifier.width(10.dp))
                Box(
                    Modifier.height(58.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.1f))
                        .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(50))
                        .pressable { if (!AppState.applyWallpaper(ctx)) state.toast = AppState.Toast("Already your wallpaper", "Changes show on your home screen right away.") }
                        .padding(horizontal = 20.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(if (live) "Live" else "Set wallpaper", style = T.button, color = c.text) }
            }
        }
    }
}

/** A titled horizontal shelf: a neon headline, no copy under it. */
@Composable
private fun Shelf(title: String, modifier: Modifier, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Column(modifier) {
        ShelfTitle(title, Modifier.padding(horizontal = 22.dp))
        Gap(14.dp)
        LazyRow(state = HomeScroll.row(title), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), content = content)
        Gap(34.dp)
    }
}

/** Home's scroll positions live as long as the app, not the screen: back from a pal returns to the same spot. */
object HomeScroll {
    val list = androidx.compose.foundation.lazy.LazyListState()
    private val rows = HashMap<String, androidx.compose.foundation.lazy.LazyListState>()
    fun row(key: String) = rows.getOrPut(key) { androidx.compose.foundation.lazy.LazyListState() }
}

/** A poster: the real picture, the name set large over it, one line under. */
@Composable
private fun PosterCard(asset: String?, name: String, line: String, tint: Color, live: Boolean, tall: Boolean = false, sky: Int = -1, sky2: Color = tint, onOpen: () -> Unit) {
    val c = LocalPulse.current
    val ctx = LocalContext.current
    val pic by produceState(cachedThumb(asset, 300), asset) {
        value = if (asset == null) null else withContext(Dispatchers.IO) { decodeSmall(ctx, asset, 300) }
    }
    Column(Modifier.width(if (tall) 150.dp else 168.dp).pressable(scaleDown = 0.96f, onClick = onOpen)) {
        Box(
            Modifier.fillMaxWidth().height(if (tall) 250.dp else 224.dp).clip(RoundedCornerShape(26.dp))
                .border(if (live) 2.dp else 1.dp, if (live) tint else Color.White.copy(alpha = 0.08f), RoundedCornerShape(26.dp)),
        ) {
            val p = pic
            if (p != null) androidx.compose.foundation.Image(p, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            else MiniSky(tint, sky2, seed = name.hashCode(), modifier = Modifier.fillMaxSize(), style = if (sky >= 0) sky else 2)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.82f))))
            Text(name, style = T.name.copy(fontSize = 24.sp, lineHeight = 24.sp), color = Color.White,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 14.dp, end = 10.dp, bottom = 12.dp), maxLines = 2)
            if (live) Row(
                Modifier.padding(10.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(c.mint))
                Spacer(Modifier.width(6.dp))
                Text("Yours", style = T.micro, color = Color.White)
            }
        }
    }
}

@Composable
private fun CrashCard() {
    val c = LocalPulse.current
    var report by remember { mutableStateOf(app.pulsify.core.CrashLog.lastCrash()) }
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    val r = report ?: return
    GlassCard(Modifier.fillMaxWidth().padding(bottom = 16.dp), rim = 0.6f) {
        Column(Modifier.padding(16.dp)) {
            MicroLabel("Sorry about that", color = c.amber)
            Gap(4.dp)
            Text("Screenpals closed unexpectedly last time", style = T.heading, color = c.text)
            Gap(4.dp)
            Text(r.lines().firstOrNull { it.contains("Exception") || it.contains("Error") || it.contains("crash") || it.contains("ANR") } ?: "Unknown error", style = T.small, color = c.sub, maxLines = 3)
            Gap(4.dp)
            Text("Tap Copy details and send it to the developer.", style = T.small, color = c.faint)
            Gap(12.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton(if (copied) "Copied" else "Copy details") {
                    clipboard.setText(androidx.compose.ui.text.AnnotatedString(app.pulsify.core.CrashLog.diagnostics()))
                    copied = true
                }
                GhostButton("Dismiss") { app.pulsify.core.CrashLog.clear(); report = null }
            }
        }
    }
}

/** One card on the Featured shelf: a pal and look, or a sky variant ([sky] >= 0). */
private class Featured(val name: String, val thumb: String, val accent: Int, val id: Int = 0, val style: Int = -1, val sky: Int = -1)
private val FEATURED = listOf(
    Featured("Reaper", "thumbs/creature_6_0.jpg", 0xFF9D4EDD.toInt(), 6, 0),
    Featured("Honey Droppy", "thumbs/creature_15_1.jpg", 0xFFFFB13B.toInt(), app.pulsify.engine.DROP_ID, 1),
    Featured("Watercolors", "thumbs/sky_6.jpg", 0xFFFF6FB5.toInt(), sky = 6),
    Featured("Gloop Gang", "thumbs/creature_9.jpg", 0xFF8EE03B.toInt(), 9),
    Featured("Free Fall", "thumbs/creature_11_1.jpg", 0xFFCDB4FF.toInt(), app.pulsify.engine.COSMO_ID, 1),
    Featured("Tink", "thumbs/creature_8_4.jpg", 0xFF7CFFB0.toInt(), 8, 4),
    Featured("Crowawa", "thumbs/statue_9.jpg", 0xFFFFB36B.toInt(), app.pulsify.engine.STATUE_ID, 9),
    Featured("Neon Grin", "thumbs/shadow_0.jpg", 0xFFFF2E7E.toInt(), app.pulsify.engine.SHADOW_ID, 0),
)

/** Accent per Droppy liquid card: water, honey, lava, slime, mercury, galaxy. */
private val DROP_CARD_COLORS = longArrayOf(0xFF6EC8FF, 0xFFFFB13B, 0xFFFF5A1F, 0xFF7CF25A, 0xFFD8DEE8, 0xFFB06BFF).map { it.toInt() }

/** Creatures with a shelf of their own (Bots, Droppy, Deep Sea, Lost in Space), left out of "Creatures". */
private val OWN_SHELF = setOf(8, app.pulsify.engine.DROP_ID, 5, app.pulsify.engine.COSMO_ID, 6, app.pulsify.engine.DIVER_ID, app.pulsify.engine.GHOST_ID)
