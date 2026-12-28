package app.raqib

/** Pure decision logic: what a detection does, and how often the screen is checked. */
internal object Scan {
    /** The first model's classes: drawings, hentai, neutral, porn, sexy. */
    data class Scores(
        val drawings: Float, val hentai: Float, val neutral: Float, val porn: Float, val sexy: Float,
        /** The graded reading; null when nothing reached [Grades.FLOOR]. */
        val reading: Grades.Reading? = null,
    ) {
        val explicit get() = porn + hentai
        /** Suspicion, including the "sexy" class so swimwear and lingerie reach the second layer. */
        val suspicion get() = porn + hentai + sexy
    }

    /** NudeNet v3 class order. */
    const val NUDE_CLASSES = 18
    const val F_GENITALIA_COVERED = 0; const val BUTTOCKS_EXPOSED = 2; const val F_BREAST_EXPOSED = 3
    const val F_GENITALIA_EXPOSED = 4; const val ANUS_EXPOSED = 6; const val BELLY_EXPOSED = 13
    const val M_GENITALIA_EXPOSED = 14; const val F_BREAST_COVERED = 16; const val BUTTOCKS_COVERED = 17

    /** The app where content was detected stays locked this long after every detection. */
    const val LOCK_MS = 15 * 60_000L
    /** Length of the countdown after a first detection. */
    const val WARN_SECONDS = 10
    /** Length of the countdown when the user comes back to the same app soon after a warning. */
    const val SHORT_WARN_SECONDS = 8
    /** What is seen this soon after the warning appears does not count: time to close the app. */
    const val GRACE_MS = 4_000L
    /** Detections during the countdown that lock the app; one during the short countdown. */
    const val HITS_TO_LOCK = 2
    /** Coming back to the warned app within this time after its countdown ends gets the short countdown. */
    const val RETURN_WINDOW_MS = 2 * 60_000L
    /** Scans run this often while a countdown is on, so a repeat is seen in time. */
    const val WARN_SCAN_MS = 2_000L

    /** The countdown in progress or just ended: which app, when it ends, and detections seen during it. */
    data class Warn(val pkg: String? = null, val endsAt: Long = Long.MIN_VALUE / 2, val hits: Int = 0, val needed: Int = HITS_TO_LOCK, val countsFrom: Long = Long.MIN_VALUE / 2) {
        fun active(now: Long) = pkg != null && now < endsAt
        /** The user left the app: the countdown ends now, and the return window starts. */
        fun ended(now: Long) = if (active(now)) copy(endsAt = now) else this
    }

    enum class Step { WARN, WARN_SHORT, LOCK, WAIT }
    /**
     * What a detection does. A single false hit never locks: the app locks only when the content
     * comes back during the countdown ([HITS_TO_LOCK] times, or once in the short countdown that
     * follows a return within [RETURN_WINDOW_MS]). Staying in the app with nothing detected does not lock.
     */
    fun step(pkg: String, now: Long, w: Warn): Pair<Step, Warn> = when {
        w.pkg == pkg && w.active(now) ->
            if (now < w.countsFrom) Step.WAIT to w else if (w.hits + 1 >= w.needed) Step.LOCK to Warn() else Step.WAIT to w.copy(hits = w.hits + 1)
        w.pkg == pkg && now - w.endsAt <= RETURN_WINDOW_MS ->
            Step.WARN_SHORT to Warn(pkg, now + SHORT_WARN_SECONDS * 1_000L, 0, 1, now + GRACE_MS)
        else -> Step.WARN to Warn(pkg, now + WARN_SECONDS * 1_000L, 0, HITS_TO_LOCK, now + GRACE_MS)
    }
    /** Scan-only frames while a browser or social app is in front: 3 to 5 seconds apart. */
    fun fastScanMillis(unit: Double): Long = 3_000L + (unit.coerceIn(0.0, 1.0) * 2_000).toLong()
    /** A desktop screen with no browser or social app open, and a look for one when there is none. */
    const val DESK_SCAN_MS = 8_000L
    const val DESK_IDLE_MS = 15_000L
    /** After scrolling in such an app, scan once the feed settles. */
    const val SCROLL_SETTLE_MS = 700L
    /** Never two scans closer than this, however much the user scrolls. */
    const val MIN_SCAN_GAP_MS = 1_500L
    /** When the next scan may run after a scroll: soon, but not sooner than the gap allows or than already planned. */
    fun afterScroll(now: Long, lastScan: Long, planned: Long): Long =
        minOf(planned, maxOf(now + SCROLL_SETTLE_MS, lastScan + MIN_SCAN_GAP_MS))

    /**
     * Regions checked besides the whole screen: three squares down a portrait screen (top, middle,
     * bottom), so a photo in a feed is judged at a useful size instead of shrunk with the page.
     * Returns left, top, size for each square; none for a landscape or square screen, except
     * [wide] desktop windows, which get squares from side to side.
     */
    fun tiles(width: Int, height: Int, wide: Boolean = false): List<IntArray> {
        if (wide && height > 0 && width > height) return listOf(0, (width - height) / 2, width - height).distinct().map { intArrayOf(it, 0, height) }
        if (width <= 0 || height <= width) return emptyList()
        val tops = listOf(0, (height - width) / 2, height - width).distinct()
        return tops.map { intArrayOf(0, it, width) }
    }

    /** The strongest explicit reading among the regions. */
    fun strongest(all: List<Scores?>): Scores? = all.filterNotNull().maxByOrNull { it.suspicion }

    /** Apps scanned at the fast rate besides installed browsers. */
    val FAST_SCAN_APPS = setOf(
        "com.android.chrome", "com.brave.browser", "com.sec.android.app.sbrowser", "org.mozilla.firefox",
        "com.opera.browser", "com.opera.mini.native", "com.microsoft.emmx", "com.duckduckgo.mobile.android",
        "com.kiwibrowser.browser", "com.twitter.android", "com.snapchat.android", "com.instagram.android",
        "com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.reddit.frontpage", "org.telegram.messenger",
        "org.thunderdog.challegram", "com.facebook.katana", "com.facebook.lite", "com.google.android.youtube",
        "com.tumblr", "com.discord", "com.pinterest", "com.google.android.apps.photos", "com.sec.android.gallery3d",
    )

    fun fastScan(pkg: String?, browsers: Set<String>): Boolean = pkg != null && (pkg in FAST_SCAN_APPS || pkg in browsers)
}
