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
        app.pulsify.engine.CREATURES.filter { it.id !in OWN_SHELF }.flatMap { cr ->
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
        item(key = "creatures") {
            // one card per look: a creature with several looks gets a card for each, so every one shows
            Shelf("Creatures", "${cards.size} friends who live on your home screen", Modifier.enter(3)) {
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
        for ((id, title, pitch) in listOf(
            Triple(5, "Deep Sea", "Anglerfish, betta, clownfish and a whole aquarium. They follow your finger."),
            Triple(app.pulsify.engine.COSMO_ID, "Lost in Space", "Astronauts adrift among the stars. Tap them, fling them, swipe them to the next page."),
        )) {
            val cr = app.pulsify.engine.creatureInfo(id) ?: continue
            item(key = "own_$id") {
                Shelf(title, pitch, Modifier.enter(3)) {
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
            Shelf("Droppy", "A living drop as big as your battery. Fling it, watch it pull itself together.", Modifier.enter(3)) {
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
            Shelf("Bots", "Five little robots with LED faces. Tap, poke, pick one up.", Modifier.enter(3)) {
                itemsIndexed(bolt.styles) { i, n ->
                    PosterCard(
                        "thumbs/creature_8_$i.jpg", n, bolt.line, Color(app.pulsify.engine.BOT_LOOKS[i].eye),
                        live = state.isActive(bolt.id, i),
                    ) { state.applyCharacter(bolt.id); state.applyStyle(i); onOpenStudio() }
                }
            }
        }
        // Super wallpapers: one shelf per group (pharaohs, birds, planets)
        for ((group, pitch) in app.pulsify.engine.STATUE_GROUPS) {
            val looks = app.pulsify.engine.STATUE_LOOKS.withIndex().filter { it.value.group == group && !it.value.hidden }
            if (looks.isEmpty()) continue
            item(key = "statues_$group") {
                Shelf(group, pitch, Modifier.enter(4)) {
                    items(looks) { (i, l) ->
                        PosterCard(
                            "thumbs/statue_$i.jpg", l.name, "", Color(0xFFFFB36B),
                            live = state.isActive(app.pulsify.engine.STATUE_ID, i),
                        ) { state.applyCharacter(app.pulsify.engine.STATUE_ID); state.applyStyle(i); onOpenStudio() }
                    }
                }
            }
        }
        item(key = "night_stage") {
            // Reaper and Mischief: super wallpapers on a black mirror floor
            val g = app.pulsify.engine.GROMBLE_INFO
            Shelf("Night Stage", "Alone on a black mirror. They dance to your music and turn as you swipe.", Modifier.enter(4)) {
                itemsIndexed(g.styles) { i, n ->
                    PosterCard("thumbs/creature_6_$i.jpg", n, "", Color(if (i == 0) 0xFF9D4EDD else 0xFFFFB36B), live = state.isActive(6, i)) {
                        state.applyCharacter(6); state.applyStyle(i); onOpenStudio()
                    }
                }
            }
        }
        item(key = "s194") {
            Shelf("Phantoms", "Grins in the dark. Only the eyes and teeth light up.", Modifier.enter(4)) {
                itemsIndexed(app.pulsify.engine.SHADOW_LOOKS) { i, l ->
                    PosterCard(
                        "thumbs/shadow_$i.jpg", l.name, "Touch it. Poke an eye. Leave it alone…", Color(l.line),
                        live = state.isActive(app.pulsify.engine.SHADOW_ID, i),
                    ) { state.applyCharacter(app.pulsify.engine.SHADOW_ID); state.applyStyle(i); onOpenStudio() }
                }
            }
        }
        for ((group, pitch) in listOf(
            "Liquids" to "Thick, slow liquids. Every touch sends a few rings that roll off the screen.",
            "Fireworks" to "A calm show on its own. Drag your finger and launch your own across the sky.",
        )) item(key = "sky_$group") {
            Shelf(group, pitch, Modifier.enter(5)) {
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
        Text(hello, style = T.hero, color = c.text)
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
                Text(name, style = T.display.copy(fontSize = 46.sp, lineHeight = 46.sp), color = c.text)
            }
            Gap(6.dp)
            Text(app.pulsify.engine.videoLoop(state.video)?.line ?: moodLine(state.character), style = T.body, color = Color.White.copy(alpha = 0.78f), maxLines = 2, overflow = TextOverflow.Ellipsis)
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

/** A titled horizontal shelf. */
@Composable
private fun Shelf(title: String, line: String, modifier: Modifier, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    val c = LocalPulse.current
    Column(modifier) {
        Column(Modifier.padding(horizontal = 22.dp)) {
            Text(title, style = T.title, color = c.text)
            Gap(3.dp)
            Text(line, style = T.small, color = c.sub)
        }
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

private fun moodLine(character: Int): String {
    val d = Pulse.device
    if (character == 2) return when {
        d.charging -> "Charging. Kalboob is licking his glowing bone. Try taking it."
        d.batteryLevel < 0.15f -> "Low battery. Kalboob is lying down with sad eyes."
        else -> when (DeviceState.moodNow()) {
            Mood.MORNING -> "Kalboob is stretching. Walk time?"
            Mood.DAY -> "Kalboob wants to play. Throw the ball."
            Mood.EVENING -> "Kalboob is chilling. Belly rubs welcome."
            Mood.NIGHT -> "Shh. Kalboob is dreaming about squirrels."
        }
    }
    if (character == 5) return when {
        d.charging -> "Charging. Glowy's lure turned into a little light bulb."
        d.batteryLevel < 0.15f -> "Low battery. Glowy's light is flickering."
        else -> when (DeviceState.moodNow()) {
            Mood.NIGHT -> "Glowy is asleep, glowing softly in the dark."
            else -> "Glowy is drifting around. Wiggle a finger for the lure."
        }
    }
    if (character == 6) return when {
        d.charging -> "Charging. Gromble is hugging a jar of lightning."
        d.batteryLevel < 0.15f -> "Low battery. Gromble has fainted dramatically."
        else -> when (DeviceState.moodNow()) {
            Mood.NIGHT -> "Gromble is asleep with a teddy he says isn't his."
            else -> "Gromble is plotting something. It will not work."
        }
    }
    if (character == 7) return when {
        d.charging -> "Charging. Nutty is hugging a glowing acorn and nibbling it."
        d.batteryLevel < 0.15f -> "Low battery. Nutty is guarding its very last acorn."
        else -> when (DeviceState.moodNow()) {
            Mood.NIGHT -> "Nutty is curled up asleep under its own tail."
            else -> "Nutty is busy burying things it will forget about."
        }
    }
    if (character == 8) return when {
        d.charging -> "Charging. Bolt plugged itself into the wall."
        d.batteryLevel < 0.15f -> "Low battery. Bolt's screen is flickering."
        else -> when (DeviceState.moodNow()) {
            Mood.NIGHT -> "Bolt is in sleep mode. Screensaver on."
            else -> "Bolt is rolling around. Hold a finger near it."
        }
    }
    if (character == 10) return when {
        d.charging -> "Charging. Snowy is flapping with excitement."
        d.batteryLevel < 0.15f -> "Low battery. Snowy is a sleepy little puff."
        else -> when (DeviceState.moodNow()) {
            Mood.NIGHT -> "Snowy is asleep. Tiny duck snores."
            else -> "Snowy is quacking at things. Tap it and watch it quack back."
        }
    }
    if (character == 9) return when {
        d.charging -> "Charging. The gang is passing a hot battery around."
        d.batteryLevel < 0.15f -> "Low battery. The gang is melting a little."
        else -> when (DeviceState.moodNow()) {
            Mood.NIGHT -> "The gang is asleep in a jelly pile."
            else -> "The gang is up to something. Fling one."
        }
    }
    if (character == 4) return when {
        d.charging -> "Charging. Kiwi is nibbling a glowing millet spray."
        d.batteryLevel < 0.15f -> "Low battery. Kiwi is fluffed up and squawking about it."
        else -> when (DeviceState.moodNow()) {
            Mood.MORNING -> "Kiwi is up early and very loud about it."
            Mood.DAY -> "Kiwi wants to talk. Teach it a word."
            Mood.EVENING -> "Kiwi is preening for the evening."
            Mood.NIGHT -> "Kiwi is asleep on one leg. Shh."
        }
    }
    if (character == 3) return when {
        d.charging -> "Charging. Kitty is napping on a warm pad."
        d.batteryLevel < 0.15f -> "Low battery. Kitty is in power-saving loaf mode."
        else -> when (DeviceState.moodNow()) {
            Mood.MORNING -> "Kitty is stretching. Breakfast was 5 minutes late."
            Mood.DAY -> "Kitty is pretending not to watch you. Drag a finger."
            Mood.EVENING -> "Kitty is in a loaf. Do not disturb (please disturb)."
            Mood.NIGHT -> "Kitty's eyes are glowing. It sees everything."
        }
    }
    if (character == 1) return when {
        d.charging -> "Charging. Mochi is sipping its battery juice."
        d.batteryLevel < 0.15f -> "Low battery. Mochi is running on fumes."
        else -> when (DeviceState.moodNow()) {
            Mood.MORNING -> "Mochi is waking up with a big stretch."
            Mood.DAY -> "Mochi is bored. Go poke it."
            Mood.EVENING -> "Mochi is winding down for the evening."
            Mood.NIGHT -> "Shh. Mochi is asleep."
        }
    }
    return when {
        d.charging -> "Charging. The horizon glows with your battery."
        d.batteryLevel < 0.15f -> "Low battery. The stars are dimming to save power."
        else -> when (DeviceState.moodNow()) {
            Mood.MORNING -> "Morning light is creeping in."
            Mood.DAY -> "Clear sky. Try catching a shooting star."
            Mood.EVENING -> "Evening. The stars are coming out."
            Mood.NIGHT -> "The sky is half asleep. Shooting stars fall more often now."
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

/** Accent per Droppy liquid card: water, honey, lava, slime, mercury, galaxy. */
private val DROP_CARD_COLORS = longArrayOf(0xFF6EC8FF, 0xFFFFB13B, 0xFFFF5A1F, 0xFF7CF25A, 0xFFD8DEE8, 0xFFB06BFF).map { it.toInt() }

/** Creatures with a shelf of their own (Bots, Droppy, Deep Sea, Lost in Space), left out of "Creatures". */
private val OWN_SHELF = setOf(8, app.pulsify.engine.DROP_ID, 5, app.pulsify.engine.COSMO_ID, 6)
