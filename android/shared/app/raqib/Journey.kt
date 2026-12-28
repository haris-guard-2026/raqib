package app.raqib

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import java.util.Calendar
import java.util.TimeZone

/**
 * Which days count. A day counts when it is over, Raqib was watching in it, and the device was not used
 * for more than fifteen minutes without it. Only a slip starts the streak over. The same rules in every version.
 */
internal class Journey(val days: MutableMap<Int, Day> = HashMap(), var boot: String = "", var at: Double = 0.0, var wall: Double = 0.0, /** The highest stage celebrated in this streak. */ var cheered: Int = 0) {
    enum class State { WATCH, BLIND, IDLE }
    enum class Kind { KEPT, PARTIAL, SLIP, OFF }
    data class Day(var ok: Double = 0.0, var miss: Double = 0.0, var slip: Boolean = false)
    data class Stats(val streak: Int, val best: Int, val total: Int)
    private fun on(d: Int) = days.getOrPut(d) { Day() }

    /** Called every minute; [local] is the clock on the wall in seconds, [uptime] the time awake since the start, [open] the part of it in which Raqib could have run. */
    fun tick(local: Double, now: String, uptime: Double, s: State, open: Double = uptime) {
        val today = day(local); on(today)
        if (boot.isNotEmpty()) {
            val same = now == boot; val passed = if (same) maxOf(0.0, uptime - at) else open
            if (same && passed <= 300) { if (s == State.WATCH) on(today).ok += passed else if (s == State.BLIND) on(today).miss += passed }
            else if (same || passed > 600) {
                // In use without Raqib: spread over the days it may have been in.
                val from = if (same) wall else maxOf(wall, local - passed)
                if (from >= local || local - from >= 400 * DAY) on(today).miss += passed
                else for (d in day(from)..today) { val part = minOf(local, (d + 1) * DAY) - maxOf(from, d * DAY); if (part > 0) on(d).miss += passed * part / (local - from) }
            }
        }
        boot = now; at = uptime; wall = local
    }
    /** Marks today as a slip, or takes the mark back. */
    fun slip(local: Double) { on(day(local)).let { it.slip = !it.slip } }
    fun kind(d: Int): Kind { val x = days[d] ?: return Kind.OFF; return if (x.slip) Kind.SLIP else if (x.ok > 0 && x.miss <= ALLOWED) Kind.KEPT else if (x.ok + x.miss > 0) Kind.PARTIAL else Kind.OFF }
    /** The days up to yesterday; a slip today already starts over. */
    fun stats(today: Int): Stats {
        var run = 0; var best = 0; var total = 0
        for (d in days.keys.sorted()) if (d < today) when (kind(d)) { Kind.KEPT -> { run++; total++; best = maxOf(best, run) }; Kind.SLIP -> run = 0; else -> Unit }
        return Stats(if (kind(today) == Kind.SLIP) 0 else run, best, total)
    }
    fun text() = (listOf("$boot;$at;$wall;$cheered") + days.toSortedMap().map { (d, x) -> "$d;${x.ok};${x.miss};${if (x.slip) 1 else 0}" }).joinToString("\n")

    companion object {
        const val DAY = 86_400.0; const val ALLOWED = 15 * 60.0
        fun day(local: Double) = Math.floor(local / DAY).toInt()
        fun local(at: Long = System.currentTimeMillis()) = (at + TimeZone.getDefault().getOffset(at)) / 1000.0
        fun today() = day(local())
        fun parse(t: String): Journey = runCatching {
            val l = t.split('\n').map { it.split(';') }
            Journey(l.drop(1).associateTo(HashMap()) { it[0].toInt() to Day(it[1].toDouble(), it[2].toDouble(), it[3] == "1") }, l[0][0], l[0][1].toDouble(), l[0][2].toDouble(), l[0][3].toInt())
        }.getOrDefault(Journey())
        fun boot(c: Context) = Settings.Global.getInt(c.contentResolver, Settings.Global.BOOT_COUNT, 0).toString()

        // The one kept on this device.
        private var kept: Journey? = null
        @Synchronized fun <T> with(c: Context, change: Boolean = false, run: (Journey) -> T): T { val j = kept ?: parse(Store.text(c, "journey")).also { kept = it }; return run(j).also { if (change) Store.put(c, "journey", j.text()) } }
        @Synchronized fun replace(c: Context, j: Journey) { kept = j; Store.put(c, "journey", j.text()) }
        fun count(c: Context, s: State) {
            // After a restart the service comes back at the first unlock, unless it had been switched off.
            val up = SystemClock.uptimeMillis() / 1000.0; val off = Store.flag(c, "wentOff", false)
            with(c, true) { it.tick(local(), boot(c), up, s, if (off) up else 0.0) }; if (off) Store.put(c, "wentOff", false)
        }
        fun stats(c: Context) = with(c) { it.stats(today()) }
        /** The stage to celebrate now, once per streak. */
        fun cheer(c: Context): Texts.Stage? = with(c, true) { j ->
            val all = Texts.stages(c); val i = Texts.stage(all, j.stats(today()).streak)
            if (i <= j.cheered) null else { j.cheered = i; all[i].takeIf { Store.flag(c, "cheer", true) } }
        }
        fun slip(c: Context) = with(c, true) { it.slip(local()); if (it.kind(today()) == Kind.SLIP) it.cheered = 0 }
    }
}

/** The hours most detections fall in, over the last thirty days. */
internal object HardHour {
    /** Twelve counts, two hours each, from midnight. */
    fun bars(log: List<Entry>, now: Long = System.currentTimeMillis()): IntArray {
        val b = IntArray(12); val cal = Calendar.getInstance()
        for (e in log) if (e.kind != Entry.Kind.SEEN && now - e.at < 30L * 86_400_000) { cal.timeInMillis = e.at; b[cal.get(Calendar.HOUR_OF_DAY) / 2]++ }
        return b
    }
    /** The hour the hard time starts, once there is enough to tell. */
    fun start(bars: IntArray): Int? { val all = bars.sum(); val top = bars.max(); return if (all < 5 || top < .3 * all) null else bars.indexOf(top) * 2 }
}

/** The three reminders of a day. Each shows once, within an hour of its time, and only when nothing else is on the screen. */
internal enum class Nudge {
    MORNING, NIGHT, HARD;
    companion object {
        fun due(local: Double, morning: Int, night: Int, hard: Int?, done: (Nudge) -> Int?): Nudge? {
            val day = Journey.day(local); val minute = ((local - day * Journey.DAY) / 60).toInt()
            fun open(n: Nudge, at: Int) = done(n) != day && minute in at until at + 60
            return when { hard != null && open(HARD, (hard * 60 + 1425) % 1440) -> HARD; morning >= 0 && open(MORNING, morning * 60) -> MORNING; night >= 0 && open(NIGHT, night * 60) -> NIGHT; else -> null }
        }
    }
}

/** Counted words the way they are said. */
internal object Words {
    fun left(n: Int) = when { n == 1 -> "يوم واحد"; n == 2 -> "يومين"; n <= 10 -> "$n أيام"; else -> "$n يوم" }
    fun unit(n: Int) = when { n == 0 -> "يبدأ من اليوم"; n == 1 -> "يوم ثبات"; n == 2 -> "يومين ثبات"; n <= 10 -> "أيام ثبات"; else -> "يوم ثبات" }
    fun streak(n: Int) = if (n == 0) "يومك الأول." else "ستريكك: ${if (n == 1) "يوم" else left(n)}."
    fun hour(h: Int) = "${if (h % 12 == 0) 12 else h % 12}:00 " + if (h % 24 < 12) "ص" else "م"
    fun hits(n: Int) = when (n) { 0 -> "ما فيه رصد اليوم"; 1 -> "رصد واحد اليوم"; 2 -> "رصدين اليوم"; in 3..10 -> "$n رصودات اليوم"; else -> "$n رصد اليوم" }
}

/** The sky behind the eyelid, one pair for each stage; the same drawing in every version. */
internal object SkyLook {
    val COLORS = listOf(0xFF061A22 to 0xFF0C2A36, 0xFF071E2A to 0xFF14404F, 0xFF0A2738 to 0xFF2B5566, 0xFF0F3247 to 0xFF6B5A63, 0xFF12425A to 0xFFA8693F, 0xFF12526A to 0xFFB9792F, 0xFF0F5F7A to 0xFFA97C2C, 0xFF0F6785 to 0xFFB88A2C).map { it.first.toInt() to it.second.toInt() }
    /** How far the sun is below its highest place, of 330 by 172. */
    fun rise(streak: Int, stage: Int, part: Float) = if (streak == 0) 98f else maxOf(-8f, 40 - stage * 6.5f - part * 5)
    /** A point on the lid, from the right corner to the left. */
    fun at(t: Float) = floatArrayOf((1 - t) * (1 - t) * 300 + 2 * t * (1 - t) * 165 + t * t * 30, (1 - t) * (1 - t) * 92 + 2 * t * (1 - t) * 176 + t * t * 92)
    /** The two ends of lash [k] of seven. */
    fun lash(k: Int): FloatArray { val t = .14f + k * .12f; val o = at(t); val dx = -270f; val dy = 168 * (1 - 2 * t); val l = kotlin.math.hypot(dx, dy); return floatArrayOf(o[0] + dy / l * 11, o[1] - dx / l * 11, o[0] + dy / l * 27, o[1] - dx / l * 27) }
    /** The last seven days, today last; today counts only once it is over. */
    fun week(c: Context) = Journey.with(c) { j -> val t = Journey.today(); (0..6).map { val k = j.kind(t - 6 + it); if (it == 6 && k != Journey.Kind.SLIP) Journey.Kind.OFF else k } }
}
