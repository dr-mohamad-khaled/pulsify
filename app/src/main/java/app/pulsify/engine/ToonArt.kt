package app.pulsify.engine

/** A parrot species for Kiwi: its colours (the coat picker shows body / face). */
data class KiwiSpecies(
    val name: String,
    val body: Int, val belly: Int, val head: Int, val face: Int,
    val wing: Int, val edge: Int, val tail: Int, val beak: Int, val mark: Int,
)

val KIWI_SPECIES = listOf(
    KiwiSpecies("Ringneck", 0xFF66C233.toInt(), 0xFF9ED942.toInt(), 0xFF70CC3D.toInt(), 0xFF70CC3D.toInt(), 0xFF4DAB33.toInt(), 0xFF337A29.toInt(), 0xFF21859E.toInt(), 0xFFED3826.toInt(), 0xFFFF80A6.toInt()),
)

/** Kiwi's branch, drawn under the parrot puppet. y is DOWN. */
internal object KiwiPerch {
    fun drawPerch(ink: ToonInk) = with(ink) {
        val p = p(); p.moveTo(-1.6f, .06f); p.quadTo(0f, -.02f, 1.6f, .08f); linLine(p, .1f, -1.5f, 0f, 1.5f, 0f, 0x4A3020, 0x6E4A2E)
        val tw = p(); tw.moveTo(.9f, .05f); tw.quadTo(1.1f, -.1f, 1.25f, -.18f); line(tw, 0x5A3C26, .04f)
        fill(ell(1.28f, -.2f, .08f, .04f, -.5f), 0x4E8A3A)
    }
}
