package app.raqib

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import java.io.File
import java.util.Calendar
import org.json.JSONArray
import org.json.JSONObject

/** One line of the log: when, in which app and how sure. Never a picture, never what was on the page. */
data class Entry(val at: Long, val app: String, val percent: Int, val sensitive: Boolean, val kind: Kind) {
    enum class Kind { SEEN, WARN, LOCK }
}

/**
 * Everything Raqib remembers, on this phone only. The app has no internet permission, so none of it
 * can leave.
 */
internal object Store {
    private fun p(c: Context) = c.applicationContext.getSharedPreferences("raqib", Context.MODE_PRIVATE)
    fun scanning(c: Context) = p(c).getBoolean("scan", true)
    fun lock(c: Context) = p(c).getBoolean("lock", true)
    fun flag(c: Context, key: String, or: Boolean) = p(c).getBoolean(key, or)
    fun int(c: Context, key: String, or: Int) = p(c).getInt(key, or)
    /** Loosening waits a day, and the pages that switch Raqib off are closed. Off until chosen. */
    fun guard(c: Context) = p(c).getBoolean("guard", false)
    /** The TV only: the person has agreed to screen capture once. */
    fun agreed(c: Context) = p(c).getBoolean("agreed", false)
    fun put(c: Context, key: String, value: Any) = p(c).edit().apply { when (value) { is Boolean -> putBoolean(key, value); is Long -> putLong(key, value); is Int -> putInt(key, value); else -> putString(key, value.toString()) } }.apply()
    fun long(c: Context, key: String) = p(c).getLong(key, 0L)
    fun text(c: Context, key: String) = p(c).getString(key, "").orEmpty()

    private const val KEEP_MS = 90L * 24 * 3_600_000
    private fun file(c: Context) = File(c.applicationContext.filesDir, "log.txt")
    @Synchronized fun add(c: Context, e: Entry) { runCatching { file(c).appendText(line(e) + "\n") }; version++ }
    @Synchronized fun log(c: Context): List<Entry> {
        val all = runCatching { file(c).readLines() }.getOrDefault(emptyList())
        val kept = all.mapNotNull(::parse).filter { it.at > System.currentTimeMillis() - KEEP_MS }
        if (kept.size < all.size) runCatching { file(c).writeText(kept.joinToString("") { line(it) + "\n" }) }
        return kept
    }
    @Synchronized fun clearLog(c: Context) { file(c).delete(); version++ }
    /** Goes up with every new line, so an open screen knows to read again. */
    @Volatile var version = 0; private set
    internal fun line(e: Entry) = listOf(e.at, e.kind, if (e.sensitive) 1 else 0, e.percent, e.app.replace(Regex("[\t\n]"), " ")).joinToString("\t")
    internal fun parse(s: String): Entry? = runCatching { s.split('\t').let { Entry(it[0].toLong(), it[4], it[3].toInt(), it[2] == "1", Entry.Kind.valueOf(it[1])) } }.getOrNull()
    fun dayStart(at: Long = System.currentTimeMillis()): Long = Calendar.getInstance().apply { timeInMillis = at; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
}

/**
 * The wait before anything is loosened. Tightening is immediate; loosening, with the guard on, takes
 * 24 hours and then one last yes. Without that yes within two hours of the device being awake it is
 * dropped. The hours are counted from the time the device was running, so changing the clock does not
 * shorten them.
 */
internal object Delay {
    const val WAIT_MS = 24 * 3_600_000L; const val CONFIRM_MS = 2 * 3_600_000L
    enum class What(val key: String) { LOCK("lock"), SCAN("scan"), GUARD("guard") }
    data class Request(val what: What, val to: String, val waited: Long) { val left get() = (WAIT_MS - waited).coerceAtLeast(0); val ready get() = waited >= WAIT_MS }

    private fun load(c: Context): List<Request> = runCatching { JSONArray(Store.text(c, "requests").ifBlank { "[]" }).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        .map { Request(What.valueOf(it.getString("what")), it.getString("to"), it.getLong("waited")) } }.getOrDefault(emptyList())
    private fun save(c: Context, all: List<Request>) = Store.put(c, "requests", JSONArray(all.map { JSONObject().put("what", it.what.name).put("to", it.to).put("waited", it.waited) }).toString())
    fun pending(c: Context): List<Request> { tick(c); return load(c) }
    @Synchronized fun cancel(c: Context, what: What) = save(c, load(c).filter { it.what != what })
    fun waits(c: Context, to: String) = Store.guard(c) && to == "false"

    /** True when the change took effect at once; false when it now waits. */
    @Synchronized fun change(c: Context, what: What, to: String): Boolean {
        tick(c)
        if (waits(c, to)) { if (load(c).none { it.what == what }) save(c, load(c) + Request(what, to, 0)); return false }
        Store.put(c, what.key, to == "true"); cancel(c, what); return true
    }
    /** The last yes, after the wait. */
    @Synchronized fun confirm(c: Context, what: What): Boolean {
        tick(c); val q = load(c).firstOrNull { it.what == what && it.ready } ?: return false
        Store.put(c, what.key, q.to == "true"); cancel(c, what); return true
    }
    /** Adds the running time since the last call, and drops what was left without an answer. */
    @Synchronized fun tick(c: Context) {
        val boot = Settings.Global.getInt(c.contentResolver, Settings.Global.BOOT_COUNT, 0).toLong(); val now = SystemClock.elapsedRealtime(); val up = SystemClock.uptimeMillis()
        val same = Store.long(c, "tickBoot"); val passed = passed(same, Store.long(c, "tickAt"), boot, now); val awake = passed(same, Store.long(c, "tickUp"), boot, up)
        Store.put(c, "tickBoot", boot); Store.put(c, "tickAt", now); Store.put(c, "tickUp", up)
        val all = load(c); if (all.isNotEmpty()) save(c, all.mapNotNull { after(it, passed, awake) })
    }
    internal fun passed(lastBoot: Long, last: Long, boot: Long, now: Long) = if (boot == lastBoot) (now - last).coerceAtLeast(0) else now
    /** The request after some time, or null once it was left too long. */
    internal fun after(q: Request, passed: Long, awake: Long): Request? = if (!q.ready) q.copy(waited = minOf(WAIT_MS, q.waited + passed)) else q.copy(waited = q.waited + awake).takeIf { it.waited < WAIT_MS + CONFIRM_MS }
}
