package app.raqib

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Help for the moment itself: the reasons, and the urges that passed. */
data class Recovery(val reasons: List<String> = emptyList(), val waves: Int = 0, val causes: Map<String, Int> = emptyMap()) {
    val topCause get() = causes.maxByOrNull { it.value }?.takeIf { it.value >= 2 }?.key
    fun withReason(text: String): Recovery { val t = text.replace(Regex("\\s+"), " ").trim().take(80); return if (t.length < 2 || t in reasons || reasons.size >= 5) this else copy(reasons = reasons + t) }
    fun withWave(cause: String) = copy(waves = waves + 1, causes = causes + (cause to (causes[cause] ?: 0) + 1))
    fun json() = JSONObject().put("reasons", JSONArray(reasons)).put("waves", waves).put("causes", JSONObject(causes)).toString()
    companion object {
        fun parse(text: String): Recovery = runCatching {
            val j = JSONObject(text); val r = j.getJSONArray("reasons"); val c = j.getJSONObject("causes")
            Recovery((0 until r.length()).map { r.getString(it) }, j.getInt("waves"), c.keys().asSequence().associateWith { c.getInt(it) })
        }.getOrDefault(Recovery())
        fun load(c: Context) = parse(Store.text(c, "recovery"))
        fun save(c: Context, r: Recovery) = r.also { Store.put(c, "recovery", it.json()) }
        /** The streak and one of his own reasons, for the warning; null when switched off. */
        fun stake(c: Context): String? = if (!Store.flag(c, "stake", true)) null else Words.streak(Journey.stats(c).streak) + (load(c).reasons.randomOrNull()?.let { " وأنت قلت: $it" }.orEmpty())
        fun plan(c: Context): String = Texts.list(c, "plans").let { it[Store.int(c, "plan", 0).mod(it.size)] }
    }
}

/** The shared texts, from core/: what to say in the moment, and the verses. */
internal object Texts {
    data class Verse(val ref: String, val text: String, val hope: Boolean, val audio: String)
    data class Stage(val day: Int, val name: String)
    @Volatile private var verses: List<Verse>? = null
    @Volatile private var words: JSONObject? = null
    private fun read(c: Context, name: String) = c.assets.open(name).bufferedReader().use { it.readText() }
    fun verses(c: Context) = verses ?: parse(read(c, "ayat.json")).also { verses = it }
    fun parse(json: String) = JSONArray(json).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.map { Verse(it.getString("ref"), it.getString("text"), it.getBoolean("hope"), it.getString("audio")) }
    private fun json(c: Context) = words ?: JSONObject(read(c, "messages.json")).also { words = it }
    fun list(c: Context, key: String): List<String> = json(c).getJSONArray(key).let { a -> (0 until a.length()).map { a.getString(it) } }
    fun stages(c: Context) = stages(json(c))
    fun stages(j: JSONObject) = j.getJSONArray("stages").let { a -> (0 until a.length()).map { a.getJSONObject(it) }.map { Stage(it.getInt("day"), it.getString("name")) } }
    /** Which stage a streak is in. */
    fun stage(all: List<Stage>, streak: Int) = all.indexOfLast { streak >= it.day }.coerceAtLeast(0)
    /** A reminder, then one of hope, in turn, or hope alone; never one of the last ten. Null when switched off. */
    fun next(c: Context): Verse? {
        val kind = Store.text(c, "verses"); if (kind == "off") return null
        val hope = kind == "hope" || Store.text(c, "hope") == "1"; val recent = Store.text(c, "versesRecent").split('|')
        val v = verses(c).filter { it.hope == hope && it.ref !in recent }.randomOrNull() ?: verses(c).random()
        Store.put(c, "hope", if (hope) "0" else "1"); Store.put(c, "versesRecent", (recent + v.ref).takeLast(10).joinToString("|")); return v
    }
}

/** When a verse is due: three sensitive detections within ten minutes, and at most one verse in ten minutes. */
internal class VersePlan {
    private var last = Long.MIN_VALUE / 2
    private var hits = listOf<Long>()
    @Synchronized fun hit(at: Long, sensitive: Boolean) { hits = hits.filter { at - it in 0..WINDOW_MS } + (if (sensitive) listOf(at) else emptyList()) }
    @Synchronized fun due(at: Long) = hits.count { at - it in 0..WINDOW_MS } >= NEEDED && at - last !in 0 until WINDOW_MS
    @Synchronized fun shown(at: Long) { last = at; hits = emptyList() }
    companion object { const val NEEDED = 3; const val WINDOW_MS = 10 * 60_000L }
}
