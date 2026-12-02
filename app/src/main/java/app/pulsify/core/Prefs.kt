package app.pulsify.core

import android.content.Context
import android.content.SharedPreferences
import java.time.LocalDate

/**
 * Single source of truth for everything the wallpaper and the app share.
 * The wallpaper runs in the same process and listens for changes, so "Set as live
 * wallpaper" is picked up instantly without re-selecting the wallpaper.
 */
class Prefs(context: Context) {
    val sp: SharedPreferences = context.getSharedPreferences("pulsify", Context.MODE_PRIVATE)

    /** 0 = Night Sky only, 1 = Mochi. */
    var character: Int
        get() = sp.getInt(K_CHAR, 1).let { if (it in app.pulsify.engine.RETIRED_CREATURES) 1 else it }
        set(v) = sp.edit().putInt(K_CHAR, v).apply()

    /** The first-run permissions page has been shown (asked once, after the intro). */
    var permsAsked: Boolean
        get() = sp.getBoolean("permsAsked", false)
        set(v) = sp.edit().putBoolean("permsAsked", v).apply()
    /** The Xiaomi battery saver screen was opened from the permissions page (Xiaomi gives no way to read it back). */
    var xiaomiBatteryOpened: Boolean
        get() = sp.getBoolean("xiaomiBatteryOpened", false)
        set(v) = sp.edit().putBoolean("xiaomiBatteryOpened", v).apply()
    /** The first-run intro has been seen. */
    var introSeen: Boolean
        get() = sp.getBoolean("introSeen", false)
        set(v) = sp.edit().putBoolean("introSeen", v).apply()

    /** The chosen video loop, or -1 when a creature / sky is the wallpaper. */
    var video: Int
        get() = -1   // video loops are off until they come from a server
        set(v) = sp.edit().putInt(K_VIDEO, v).apply()

    /** Each creature remembers its own coat. */
    var coat: Int
        get() = sp.getInt(K_COAT + "_" + character, 0)
        set(v) = sp.edit().putInt(K_COAT + "_" + character, v).apply()

    /** Each creature remembers its own look (Kitty: 0 = 2D, 1..3 = 3D body shapes). */
    var style: Int
        get() = sp.getInt(K_STYLE + "_" + character, 0).let { app.pulsify.engine.liveStyle(character, it) }
        set(v) = sp.edit().putInt(K_STYLE + "_" + character, v).apply()

    /** Each creature's plain-colour background (used by the "Plain Colour" world). */
    var bgColor: Int
        get() = sp.getInt(K_BG + "_" + character, 0xFF000000.toInt())
        set(v) = sp.edit().putInt(K_BG + "_" + character, v).apply()

    /** Each creature (and each of its looks) remembers its own environment (index into its env list). */
    var env: Int
        get() = sp.getInt(K_ENV + "_" + character + "_" + style, sp.getInt(K_ENV + "_" + character, 0))
        set(v) = sp.edit().putInt(K_ENV + "_" + character + "_" + style, v).apply()

    // ---- the user's own photo world, one per creature look ----
    /** Name of the photo file in filesDir for this creature look. */
    fun userBgFile(character: Int, style: Int) = "userbg_${character}_$style.jpg"
    /** Where the creature stands on the photo: x (0..1 of the width) and y (0..1 from the top, its feet). */
    fun userSpot(character: Int, style: Int): Pair<Float, Float> =
        sp.getFloat("ubx_${character}_$style", 0.5f) to sp.getFloat("uby_${character}_$style", 0.78f)
    fun setUserSpot(character: Int, style: Int, x: Float, y: Float) {
        sp.edit().putFloat("ubx_${character}_$style", x.coerceIn(0.08f, 0.92f)).putFloat("uby_${character}_$style", y.coerceIn(0.3f, 0.95f)).apply()
    }
    /** Bumped each time a new photo is picked, so the wallpaper reloads it. */
    fun userBgVersion(character: Int, style: Int): Int = sp.getInt("ubv_${character}_$style", 0)
    fun bumpUserBg(character: Int, style: Int) { sp.edit().putInt("ubv_${character}_$style", userBgVersion(character, style) + 1).apply() }
    /** Everything the renderer needs to know about a user photo in one cheap key: file|version|x|y. */
    fun userBgKey(character: Int, style: Int): String {
        val (x, y) = userSpot(character, style)
        return "${userBgFile(character, style)}|${userBgVersion(character, style)}|$x|$y"
    }

    var variant: Int
        get() = sp.getInt(K_VARIANT, 0)
        set(v) = sp.edit().putInt(K_VARIANT, v).apply()

    /** 0 = follow the wallpaper's own colours, otherwise an ARGB accent. */
    var accent: Int
        get() = sp.getInt(K_ACCENT, 0)
        set(v) = sp.edit().putInt(K_ACCENT, v).apply()

    var brightness: Float
        get() = sp.getFloat(K_BRIGHT, 1f)
        set(v) = sp.edit().putFloat(K_BRIGHT, v).apply()

    var musicReact: Boolean
        get() = sp.getBoolean(K_MUSIC, false)
        set(v) = sp.edit().putBoolean(K_MUSIC, v).apply()

    var kiwiWords: String
        get() = sp.getString(K_WORDS, "") ?: ""
        set(v) = sp.edit().putString(K_WORDS, v.take(400)).apply()

    var batterySaver: Boolean
        get() = sp.getBoolean(K_SAVER, false)
        set(v) = sp.edit().putBoolean(K_SAVER, v).apply()

    /** Frame-rate cap for the live wallpaper: 60, 40 or 30 (an old "battery saver" on means 30). */
    var maxFps: Int
        get() = sp.getInt(K_FPS, if (batterySaver) 30 else 60)
        set(v) = sp.edit().putInt(K_FPS, v).apply()

    var shuffleOnUnlock: Boolean
        get() = sp.getBoolean(K_SHUFFLE, false)
        set(v) = sp.edit().putBoolean(K_SHUFFLE, v).apply()

    // ---- The active wallpaper ----
    // The app's own preview (home hero, studio) shows the draft above; the live wallpaper shows this
    // snapshot, which only changes when the user taps "Set as active wallpaper".

    class Active(val character: Int, val video: Int, val variant: Int, val style: Int, val coat: Int, val env: Int, val bgColor: Int)

    val active: Active
        get() {
            if (!sp.contains(A_CHAR)) commitActive()
            val ch = sp.getInt(A_CHAR, 1).let { if (it in app.pulsify.engine.RETIRED_CREATURES) 1 else it }
            // video loops are gone for now (they will come from a server): an old pick of one shows the pal instead
            return Active(ch, -1, sp.getInt(A_VARIANT, 3), app.pulsify.engine.liveStyle(ch, sp.getInt(A_STYLE, 0)), sp.getInt(A_COAT, 0),
                sp.getInt(A_ENV, 0), sp.getInt(A_BG, 0xFF000000.toInt()))
        }

    /** The draft becomes the live wallpaper. */
    fun commitActive() {
        sp.edit().putInt(A_CHAR, character).putInt(A_VIDEO, video).putInt(A_VARIANT, variant).putInt(A_STYLE, style)
            .putInt(A_COAT, coat).putInt(A_ENV, env).putInt(A_BG, bgColor).apply()
    }

    /** True while the studio shows something other than the live wallpaper. */
    val draftDiffers: Boolean
        get() {
            val a = active
            if (video != a.video) return true
            if (video >= 0) return false
            if (character != a.character) return true
            if (character == 0) return variant != a.variant
            return style != a.style || coat != a.coat || env != a.env || bgColor != a.bgColor
        }

    /** Leaving the studio without setting it: the draft goes back to the live wallpaper. */
    fun revertDraft() {
        if (!sp.contains(A_CHAR)) { commitActive(); return }
        val a = active
        sp.edit().putInt(K_CHAR, a.character).putInt(K_VIDEO, a.video).putInt(K_VARIANT, a.variant).apply()
        if (style != a.style) style = a.style
        if (coat != a.coat) coat = a.coat
        if (env != a.env) env = a.env
        if (bgColor != a.bgColor) bgColor = a.bgColor
    }

    /** Unlock shuffle changes the live sky directly. */
    fun setActiveVariant(v: Int) { sp.edit().putInt(A_VARIANT, v).apply() }

    val bondXp: Int get() = sp.getInt(K_XP, 0)
    val streak: Int get() = sp.getInt(K_STREAK, 0)
    val discoveries: Set<String> get() = sp.getStringSet(K_DISC, emptySet()) ?: emptySet()

    fun addXp(amount: Int) {
        sp.edit().putInt(K_XP, bondXp + amount).apply()
    }

    /** Returns true the first time a discovery is made. */
    fun discover(id: String): Boolean {
        val cur = discoveries
        if (id in cur) return false
        sp.edit()
            .putStringSet(K_DISC, cur + id)
            .putInt(K_XP, bondXp + 25)
            .apply()
        return true
    }

    /** Daily check-in. Returns the XP awarded today (0 if already checked in). */
    fun checkIn(today: LocalDate = LocalDate.now()): Int {
        val last = sp.getLong(K_LASTDAY, -1L)
        val t = today.toEpochDay()
        if (last == t) return 0
        val newStreak = if (last == t - 1) streak + 1 else 1
        val reward = 10 + (newStreak.coerceAtMost(7) - 1) * 5
        sp.edit()
            .putLong(K_LASTDAY, t)
            .putInt(K_STREAK, newStreak)
            .putInt(K_XP, bondXp + reward)
            .apply()
        return reward
    }

    companion object {
        const val A_CHAR = "a_character"; const val A_VIDEO = "a_video"; const val A_VARIANT = "a_variant"; const val A_STYLE = "a_style"
        const val A_COAT = "a_coat"; const val A_ENV = "a_env"; const val A_BG = "a_bg"
        const val K_CHAR = "character"
        const val K_VIDEO = "video"
        const val K_COAT = "coat"
        const val K_ENV = "env"
        const val K_STYLE = "style"
        const val K_BG = "bg"
        const val K_VARIANT = "variant"
        const val K_ACCENT = "accent"
        const val K_BRIGHT = "brightness"
        const val K_MUSIC = "musicReact"
        const val K_SAVER = "batterySaver"
        const val K_FPS = "maxFps"
        const val K_SHUFFLE = "shuffleOnUnlock"
        const val K_XP = "bondXp"
        const val K_STREAK = "streak"
        const val K_LASTDAY = "lastDay"
        const val K_DISC = "discoveries"
        const val K_WORDS = "kiwiWords"

        fun level(xp: Int): Int = (kotlin.math.sqrt(xp / 20.0)).toInt() + 1
        fun xpForLevel(level: Int): Int = (level - 1) * (level - 1) * 20
    }
}
