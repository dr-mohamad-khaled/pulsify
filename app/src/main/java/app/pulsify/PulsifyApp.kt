package app.pulsify

import android.app.Application
import app.pulsify.core.Pulse

class PulsifyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        app.pulsify.core.CrashLog.install(this)
        Pulse.init(this)
    }

    // The wallpaper keeps this process alive after the app's screens close: hand back the card pictures then,
    // and everything we can spare when the system asks.
    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) app.pulsify.ui.trimThumbs(all = true)
        else if (level >= TRIM_MEMORY_RUNNING_LOW) app.pulsify.ui.trimThumbs(all = false)
    }
}
