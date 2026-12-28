package app.raqib

/**
 * Decides whether a detection on the launcher is covered. The launcher draws both the home screen
 * and the open-windows screen, where a picture left open in an app stays in view as a thumbnail.
 * That screen is covered; a wallpaper or a photo widget is not, or the phone could not be used.
 */
internal class HomeWatch(private var idsWork: Boolean = false) {
    private var probeUntil = 0L
    private var plainUntil = 0L

    /** [recents]: the open-windows screen was recognised by its parts. Once it has been, that alone decides. */
    @Synchronized fun hit(recents: Boolean, now: Long): Boolean {
        if (recents) { idsWork = true; return true }
        if (idsWork || now < plainUntil) return false
        // Still there right after a cover sent the user to the home screen: the home screen itself shows it.
        if (now < probeUntil) { probeUntil = 0L; plainUntil = now + PLAIN_MS; return false }
        return true
    }

    /** The cover closed and the phone is on the home screen. */
    @Synchronized fun closed(now: Long) { probeUntil = now + PROBE_MS }
    @Synchronized fun clean() { probeUntil = 0L; plainUntil = 0L }

    companion object {
        const val PROBE_MS = 5_000L
        const val PLAIN_MS = 10 * 60_000L
        /** After the launcher opens it is looked at often for this long; the open-windows screen for as long as it stays. */
        const val EAGER_MS = 30_000L
        fun nextMs(recents: Boolean, sinceOpened: Long): Long = if (recents) 2_000L else if (sinceOpened < EAGER_MS) 3_000L else 15_000L
    }
}
