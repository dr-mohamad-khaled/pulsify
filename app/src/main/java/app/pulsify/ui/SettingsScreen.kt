package app.pulsify.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.pulsify.core.Pulse
import app.pulsify.core.SKY_VARIANTS
import app.pulsify.engine.SkyScene

@Composable
fun SettingsScreen(state: AppState, onBack: () -> Unit) {
    val c = LocalPulse.current
    var legal by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<LegalDoc?>(null) }
    legal?.let { d -> LegalPage(d) { legal = null }; return }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) state.applyMusicReact(true)
    }
    Column(
        Modifier.fillMaxSize().background(c.bg).verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = 20.dp),
    ) {
        Gap(10.dp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(c.surface2).border(1.dp, c.border, CircleShape).pressable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = c.text, modifier = Modifier.size(20.dp)) }
            Spacer(Modifier.width(14.dp))
            Text("Settings", style = T.title, color = c.text)
        }
        Gap(22.dp)

        MicroLabel("Music")
        Gap(8.dp)
        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                ToggleRow(
                    "React to my music",
                    "Uses Android's Visualizer to read only what your phone is playing. Nothing is recorded or sent anywhere.",
                    state.musicReact && Pulse.audio.hasPermission(),
                ) { on ->
                    if (on && !Pulse.audio.hasPermission()) launcher.launch(Manifest.permission.RECORD_AUDIO) else state.applyMusicReact(on)
                }
            }
        }
        Gap(20.dp)

        MicroLabel("Battery")
        Gap(8.dp)
        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Gap(8.dp)
                Text("Frame rate cap", style = T.bodyStrong, color = c.text)
                Text("The highest frame rate the wallpaper may use", style = T.small, color = c.sub)
                Gap(10.dp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (fps in listOf(60, 40, 30)) Pill("$fps fps", state.maxFps == fps, Modifier.weight(1f)) { state.applyMaxFps(fps) }
                }
                Gap(6.dp)
                Text(when (state.maxFps) { 60 -> "Smoothest motion."; 40 -> "Balanced: still smooth, noticeably lighter on battery."; else -> "Battery saver: 30 fps while moving, 20 fps when calm." },
                    style = T.small, color = c.sub)
                Gap(6.dp)
                ToggleRow("Shuffle on unlock", "A different liquid each time you unlock your phone", state.shuffle) { state.applyShuffle(it) }
                Gap(6.dp)
                Text(
                    "Full speed only while you touch it or music plays, slower when calm, and it stops completely when it's hidden.",
                    style = T.small, color = c.faint,
                )
                Gap(8.dp)
            }
        }
        Gap(20.dp)

        MicroLabel("Theme colour")
        Gap(8.dp)
        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("The whole app takes its gradients from one colour.", style = T.small, color = c.sub)
                Gap(12.dp)
                ACCENT_PRESETS.chunked(5).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { argb ->
                            val sel = state.accent == argb
                            val v = SKY_VARIANTS[state.variant.coerceIn(0, SKY_VARIANTS.size - 1)]
                            Box(
                                Modifier.size(44.dp).clip(CircleShape)
                                    .background(
                                        if (argb == 0) Brush.sweepGradient(listOf(Color(v.accent1), Color(v.accent2), Color(v.accent1)))
                                        else Brush.linearGradient(listOf(Color(argb), Color(SkyScene.shiftHue(argb, 38f)))),
                                    )
                                    .border(if (sel) 2.5.dp else 0.dp, if (sel) Color.White else Color.Transparent, CircleShape)
                                    .pressable { state.applyAccent(argb) },
                                contentAlignment = Alignment.Center,
                            ) { if (argb == 0) Text("A", style = T.micro, color = Color.Black) }
                        }
                    }
                    Gap(12.dp)
                }
            }
        }
        Gap(20.dp)
        MicroLabel("Help")
        Gap(8.dp)
        val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
        var copied by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
        GhostButton(if (copied) "Diagnostics copied" else "Copy diagnostics for a bug report") {
            clipboard.setText(androidx.compose.ui.text.AnnotatedString(app.pulsify.core.CrashLog.diagnostics()))
            copied = true
        }
        Gap(20.dp)
        MicroLabel("Legal")
        Gap(8.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton("Privacy Policy", Modifier.weight(1f)) { legal = LegalDoc.PRIVACY }
            GhostButton("Terms of Service", Modifier.weight(1f)) { legal = LegalDoc.TERMS }
        }
        Gap(20.dp)
        MicroLabel("About")
        Gap(8.dp)
        AboutCard()
        Gap(20.dp)
        Text("Screenpals ${app.pulsify.BuildConfig.VERSION_NAME} · by Neutrogit", style = T.small, color = c.faint)
        Box(Modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 24.dp))
    }
}

/** About: who makes Screenpals, with the Neutrogit logo and a link to the site. */
@Composable
private fun AboutCard() {
    val c = LocalPulse.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val logo by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { decodeSmall(ctx, "brand/neutrogit.png", 600) }
    }
    GlassCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp)) {
            logo?.let { androidx.compose.foundation.Image(it, "Neutrogit", Modifier.height(44.dp)) }
            Gap(14.dp)
            Text("Screenpals is designed and built by Neutrogit.", style = T.bodyStrong, color = c.text)
            Gap(4.dp)
            Text("Live wallpapers that feel alive: pals, liquids and super wallpapers made to look their best on AMOLED screens.", style = T.small, color = c.sub)
            Gap(14.dp)
            GhostButton("Visit our site · www.neutrogit.com", Modifier.fillMaxWidth()) {
                try {
                    ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://www.neutrogit.com"))
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Throwable) { }
            }
        }
    }
}
