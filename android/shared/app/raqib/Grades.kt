package app.raqib

/**
 * Graded detection. A detection's grade comes from the second layer's confidence:
 *  - weak below [Rules.possible] (usually a false hit): written in the log, nothing else;
 *  - possible up to [Rules.strong], or [Rules.weakRepeats] weak ones within [Rules.weakWindowMin];
 *  - strong from [Rules.strong], or [Rules.possibleRepeats] possible ones within [Rules.possibleWindowMin].
 * Only strong and confirmed detections warn. Repeats are counted across all apps.
 * The numbers are core/rules.json, the same in every version of Raqib.
 */
internal object Grades {
    /** Below this the second layer found nothing worth recording. */
    const val FLOOR = 0.40f
    /** Exposed parts at or above this make the frame sensitive, even when a belly or clothing scored higher. */
    const val BARE = 0.25f
    /** Two of the swimwear parts (chest, seat, groin, belly) at or above this in one frame warn at once. */
    const val PAIR = 0.50f
    /** Everything from the first warning to the end of a return window is one strong episode. */
    const val EPISODE_JOIN_MS = 10_000L + 2 * 60_000L

    data class Rules(
        val possible: Float = 0.65f, val strong: Float = 0.75f, val confirmed: Float = 0.92f, val confirmWindowSec: Int = 60,
        val weakRepeats: Int = 4, val weakWindowMin: Int = 10, val possibleRepeats: Int = 3, val possibleWindowMin: Int = 20,
        val spacingSec: Int = 75, val gate: Float = 0.35f,
        /** Swimwear-level cover from here warns at once; below it, it is graded like the rest. */
        val cover: Float = 0.65f,
    )

    enum class Grade { WEAK, POSSIBLE, STRONG }
    fun gradeOf(score: Float, r: Rules) = if (score >= r.strong) Grade.STRONG else if (score >= r.possible) Grade.POSSIBLE else Grade.WEAK

    /** One frame's reading: the deciding score, whether it is exposed nudity, and whether it is strong at once. */
    data class Reading(val score: Float, val explicit: Boolean, val strongNow: Boolean = false, val part: String = "")

    /**
     * What decided the reading, for the log only; it changes nothing about the decision.
     * "belly" is a bare belly alone; "belly_more" is one with covered parts also found.
     */
    fun partOf(parts: FloatArray, score: Float, explicit: Boolean): String {
        if (explicit) return "exposed"
        val covers = listOf("chest" to parts[Scan.F_BREAST_COVERED], "seat" to parts[Scan.BUTTOCKS_COVERED], "groin" to parts[Scan.F_GENITALIA_COVERED])
        covers.firstOrNull { it.second >= score }?.let { return it.first }
        return if (covers.any { it.second >= FLOOR }) "belly_more" else "belly"
    }

    /**
     * The deciding score. Exposed parts always count; covered genitals count when the first layer reads the
     * frame as explicit; swimwear-level cover is strong at once from [Rules.cover], or when two parts reach
     * [PAIR]. Null when nothing reaches [FLOOR].
     */
    fun read(parts: FloatArray, first: Scan.Scores, rules: Rules = Rules()): Reading? {
        val hard = maxOf(parts[Scan.F_GENITALIA_EXPOSED], parts[Scan.M_GENITALIA_EXPOSED], parts[Scan.ANUS_EXPOSED])
        val soft = maxOf(parts[Scan.F_BREAST_EXPOSED], parts[Scan.BUTTOCKS_EXPOSED])
        val exposed = maxOf(hard, soft)
        var score = exposed
        if (first.explicit >= 0.50f) score = maxOf(score, parts[Scan.F_GENITALIA_COVERED])
        var strongNow = false
        val covers = listOf(Scan.F_BREAST_COVERED, Scan.BUTTOCKS_COVERED, Scan.F_GENITALIA_COVERED, Scan.BELLY_EXPOSED).map { parts[it] }
        val cover = covers.max()
        // One part alone needs the full bar; two together read as swimwear, so a lower one is enough.
        if (cover >= rules.cover || covers.count { it >= PAIR } >= 2) strongNow = true
        score = maxOf(score, cover)
        if (score < FLOOR) return null
        val explicit = exposed >= score || exposed >= BARE
        // The higher covered score still warns as before, but only exposed parts can confirm.
        if (explicit && exposed < rules.confirmed && score >= rules.confirmed) { if (score >= rules.strong) strongNow = true; score = maxOf(exposed, rules.confirmed - 0.01f) }
        return Reading(score, explicit, strongNow, partOf(parts, score, explicit))
    }

    enum class Kind { SEEN, WARN, LOCK }
    /** What one detection added. [strong] means it started or joined a strong episode, so the device warns. */
    data class Out(var weak: Int = 0, var possible: Int = 0, var episodes: Int = 0, var locks: Int = 0, var confirmed: Int = 0, var strong: Boolean = false) {
        operator fun plusAssign(o: Out) { weak += o.weak; possible += o.possible; episodes += o.episodes; locks += o.locks; confirmed += o.confirmed }
    }

    /** One device's running count. */
    class Tracker {
        private var weak = listOf<Long>()
        private var possible = listOf<Long>()
        private var explicitAt = listOf<Long>()
        private var episodeEnd = Long.MIN_VALUE / 2

        @Synchronized fun add(at: Long, score: Float, explicit: Boolean, kind: Kind, r: Rules, strongNow: Boolean = false): Out {
            val o = Out()
            val spacing = r.spacingSec * 1000L
            fun strongAt() {
                if (at > episodeEnd) o.episodes++
                episodeEnd = maxOf(episodeEnd, at + EPISODE_JOIN_MS)
                o.strong = true
            }
            fun addPossible() {
                o.possible++
                val last = possible.lastOrNull()
                if (last != null && at - last < spacing) return
                possible = possible.filter { at - it <= r.possibleWindowMin * 60_000L } + at
                if (possible.size >= r.possibleRepeats) { possible = emptyList(); strongAt() }
            }
            if (explicit && score >= r.confirmed) {
                explicitAt = explicitAt.filter { at - it <= r.confirmWindowSec * 1000L } + at
                if (explicitAt.size >= 2) { o.confirmed++; explicitAt = emptyList() }
            }
            when {
                kind == Kind.LOCK -> { o.locks++; strongAt() }
                kind == Kind.WARN || strongNow -> strongAt()
                else -> when (gradeOf(score, r)) {
                    Grade.STRONG -> strongAt()
                    Grade.POSSIBLE -> addPossible()
                    Grade.WEAK -> {
                        o.weak++
                        val last = weak.lastOrNull()
                        if (last == null || at - last >= spacing) {
                            weak = weak.filter { at - it <= r.weakWindowMin * 60_000L } + at
                            if (weak.size >= r.weakRepeats) { weak = emptyList(); addPossible() }
                        }
                    }
                }
            }
            return o
        }
    }

    /** Weak and possible detections are logged at most once a minute per app. */
    class SilentLimit(private val gapMs: Long = 60_000L) {
        private val last = HashMap<String, Long>()
        @Synchronized fun allow(app: String, now: Long): Boolean {
            val prev = last[app]
            if (prev != null && now - prev < gapMs) return false
            last[app] = now; return true
        }
    }
}
