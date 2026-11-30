package app.pulsify.core

/** Everything shown in the gallery. Only the Night Sky world is live in milestone 1. */

data class SkyVariant(
    val id: Int,
    val name: String,
    val tagline: String,
    val accent1: Int,
    val accent2: Int,
    /** Retired from the gallery; a wallpaper still set to it shows [liveSky] instead. */
    val hidden: Boolean = false,
    /** Home shelf it lives on: "Liquids" or "Fireworks". */
    val group: String = "Liquids",
)

/** The sky actually drawn for a saved variant (retired ones fall back to Liquid Obsidian). */
fun liveSky(v: Int): Int = when (val s = SKY_VARIANTS.getOrNull(v)) { null -> 3; else -> if (s.hidden) 3 else v }

/** Liquid look of a variant for FieldScene (-1: not a liquid). */
fun liquidOf(v: Int): Int = when (v) { 3 -> 0; 5 -> 1; 6 -> 2; 7 -> 3; 8 -> 4; else -> -1 }
/** Fireworks palette of a variant (-1: not fireworks). */
fun fireworksOf(v: Int): Int = when (v) { 9 -> 0; 10 -> 1; 11 -> 2; else -> -1 }

val SKY_VARIANTS = listOf(
    SkyVariant(0, "Night Sky", "Quiet stars, a faint milky band", 0xFFCDB4FF.toInt(), 0xFFFFB36B.toInt(), hidden = true),
    SkyVariant(1, "Aurora", "Curtains of light", 0xFF2DD4BF.toInt(), 0xFF9D4EDD.toInt(), hidden = true),
    SkyVariant(2, "Nebula", "Slow clouds", 0xFFFF5FA2.toInt(), 0xFF5B8CFF.toInt(), hidden = true),
    SkyVariant(3, "Liquid Obsidian", "Thick black glass that ripples under your finger", 0xFFCDB4FF.toInt(), 0xFFFFB36B.toInt()),
    SkyVariant(4, "Neon Light Play", "Your finger paints light", 0xFFFF2BD6.toInt(), 0xFF00E5FF.toInt(), hidden = true),
    SkyVariant(5, "Deep Water", "Night-blue water, clear rings that run off the screen", 0xFF5FC8FF.toInt(), 0xFF2D5BFF.toInt()),
    SkyVariant(6, "Watercolors", "Every touch drops ink that blooms and swirls", 0xFFFF6FB5.toInt(), 0xFF5FD4FF.toInt()),
    SkyVariant(7, "Honey", "Slow golden honey that folds around your finger", 0xFFFFB13B.toInt(), 0xFFFFE08A.toInt()),
    SkyVariant(8, "Liquid Fire", "Molten fire under a black crust. Touch it and it flares", 0xFFFF5A1F.toInt(), 0xFFFFC24D.toInt()),
    SkyVariant(9, "Golden Night", "Gold fireworks. Calm on its own, draw a show with your finger", 0xFFFFC56B.toInt(), 0xFFFF8A3D.toInt(), group = "Fireworks"),
    SkyVariant(10, "Festival", "Every colour at once. Your finger lights the sky", 0xFFFF4FA8.toInt(), 0xFF4FD8FF.toInt(), group = "Fireworks"),
    SkyVariant(11, "Silver Rain", "White and ice-blue willows that rain down slowly", 0xFFDDE8FF.toInt(), 0xFF8FB8FF.toInt(), group = "Fireworks"),
)

enum class Kind(val label: String) { CREATURE("Creatures"), WORLD("Worlds"), LOOP("Loops") }

data class ComingSoon(
    val name: String,
    val kind: Kind,
    val line: String,
    val c1: Int,
    val c2: Int,
    val milestone: Int,
)

val COMING = listOf(
    ComingSoon("Sparky", Kind.CREATURE, "Bat with goggles and a sparkler.", 0xFFFF9F43.toInt(), 0xFF6C5CE7.toInt(), 8),
    ComingSoon("Cosmic loops", Kind.LOOP, "Earth, Saturn, black hole, nebula — seamless.", 0xFF5B8CFF.toInt(), 0xFFFFB36B.toInt(), 9),
    ComingSoon("Liquid Obsidian", Kind.WORLD, "Black chrome ferrofluid that spikes to bass.", 0xFFB8B8C8.toInt(), 0xFF9D4EDD.toInt(), 10),
)

data class Discovery(val id: String, val title: String, val hint: String)

val DISCOVERIES = listOf(
    Discovery("tap", "First ripple", "Tap the sky"),
    Discovery("catch", "Star catcher", "Tap a shooting star before it fades"),
    Discovery("wish", "Make a wish", "Hold your finger still on the sky"),
    Discovery("shower", "Meteor shower", "Swipe really fast"),
    Discovery("groove", "In the groove", "Play music with music reaction on"),
    Discovery("owl", "Night owl", "Visit the sky after midnight"),
    Discovery("tickle", "Ticklish", "Tap Mochi three times, fast"),
    Discovery("pet", "Best friends", "Hold your finger on Mochi"),
    Discovery("jar_thief", "Jar thief", "Drag Mochi's battery jar away"),
    Discovery("rescue", "Got it back", "Let Mochi catch its jar"),
    Discovery("star_snack", "Star snack", "Watch Mochi eat a falling star"),
    Discovery("bird", "Birdwatcher", "Wait for a little visitor"),
    Discovery("fetch", "Good boy", "Hold the sky to throw Kalboob a ball"),
    Discovery("belly_rub", "Belly rub", "Hold your finger on Kalboob"),
    Discovery("give_paw", "Paw five", "Wait for Kalboob to give you its paw"),
    Discovery("butterfly", "Butterfly kiss", "Watch a butterfly land on Kalboob's nose"),
    Discovery("dig", "Digger", "Catch Kalboob digging"),
    Discovery("howl", "Awoooo", "Play a song with long notes"),
    Discovery("zoomies", "Zoomies", "Swipe really fast past Kalboob"),
    Discovery("laser", "Laser pointer", "Drag a finger near Kitty"),
    Discovery("pounce", "Got it!", "Hold the laser dot still"),
    Discovery("purr", "Purr engine", "Hold your finger on Kitty"),
    Discovery("knock", "Gravity check", "Catch Kitty pushing the cup off"),
    Discovery("cucumber", "THE CUCUMBER", "Wait for a vegetable to appear"),
    Discovery("box", "If I fits", "Catch Kitty in a box"),
)
