package app.raqib

import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RulesTest {
    private fun core(name: String) = listOf(File("../../core"), File("../core"), File("core")).first { it.exists() }.resolve(name).readText()
    private fun rules(j: JSONObject, d: Grades.Rules = Grades.Rules()) = Grades.Rules(j.getDouble("possible").toFloat(), j.getDouble("strong").toFloat(), j.getDouble("confirmed").toFloat(), j.getInt("confirmWindowSec"), j.getInt("weakRepeats"), j.getInt("weakWindowMin"),
        j.getInt("possibleRepeats"), j.getInt("possibleWindowMin"), j.getInt("spacingSec"), j.optDouble("gate", d.gate.toDouble()).toFloat(), j.optDouble("cover", d.cover.toDouble()).toFloat())
    private fun parts(vararg p: Pair<Int, Float>) = FloatArray(Scan.NUDE_CLASSES).also { a -> p.forEach { (i, v) -> a[i] = v } }
    private val first = Scan.Scores(0f, 0f, .5f, 0f, .5f)

    @Test fun theNumbersAreTheSharedOnes() {
        val j = JSONObject(core("rules.json")); assertEquals(Grades.Rules(), rules(j))
        assertEquals(j.getDouble("floor").toFloat(), Grades.FLOOR); assertEquals(j.getDouble("bare").toFloat(), Grades.BARE); assertEquals(j.getDouble("pair").toFloat(), Grades.PAIR)
        assertEquals(j.getInt("warnSeconds"), Scan.WARN_SECONDS); assertEquals(j.getInt("shortWarnSeconds"), Scan.SHORT_WARN_SECONDS); assertEquals(j.getInt("hitsToLock"), Scan.HITS_TO_LOCK)
        assertEquals(j.getLong("returnWindowSec") * 1000, Scan.RETURN_WINDOW_MS); assertEquals(j.getLong("lockMin") * 60_000, Scan.LOCK_MS); assertEquals(j.getLong("delayHours") * 3_600_000, Delay.WAIT_MS); assertEquals(j.getLong("confirmHours") * 3_600_000, Delay.CONFIRM_MS); assertEquals(j.getDouble("dayMissMin") * 60, Journey.ALLOWED, 0.0)
        assertEquals(j.getLong("graceSeconds") * 1_000, Scan.GRACE_MS); assertEquals(j.getInt("verseHits"), VersePlan.NEEDED); assertEquals(j.getLong("verseWindowMin") * 60_000, VersePlan.WINDOW_MS)
    }
    @Test fun repeatsAreCountedTheSharedWay() {
        val j = JSONObject(core("rule-vectors.json")); val r = rules(j.getJSONObject("rules")); val cases = j.getJSONArray("cases")
        for (i in 0 until cases.length()) { val c = cases.getJSONObject(i); val t = Grades.Tracker(); val sum = Grades.Out(); val hits = c.getJSONArray("hits")
            for (k in 0 until hits.length()) { val h = hits.getJSONObject(k); sum += t.add(h.getLong("t") * 1000, h.getDouble("s").toFloat(), h.optBoolean("x"), Grades.Kind.valueOf(h.optString("k", "seen").uppercase()), r) }
            val e = c.getJSONObject("expect"); assertEquals(c.getString("name"), listOf("weak", "possible", "episodes", "locks", "confirmed").map { e.getInt(it) }, listOf(sum.weak, sum.possible, sum.episodes, sum.locks, sum.confirmed)) }
    }
    @Test fun whatCounts() {
        fun read(vararg p: Pair<Int, Float>) = Grades.read(parts(*p), first)
        assertTrue(read(Scan.F_BREAST_EXPOSED to .8f)!!.explicit)
        read(Scan.F_BREAST_COVERED to .7f)!!.let { assertTrue(it.strongNow); assertFalse(it.explicit) }
        assertTrue("two swimwear parts", read(Scan.F_BREAST_COVERED to .52f, Scan.BELLY_EXPOSED to .55f)!!.strongNow); assertFalse(read(Scan.BELLY_EXPOSED to .6f)!!.strongNow)
        assertTrue("nudity behind a belly", read(Scan.BELLY_EXPOSED to .8f, Scan.F_BREAST_EXPOSED to .3f)!!.explicit); assertNull(read(Scan.BELLY_EXPOSED to .3f))
    }
    @Test fun aWarningThenALock() {
        val (a, w) = Scan.step("x", 0, Scan.Warn()); assertEquals(Scan.Step.WARN, a); val (b, w2) = Scan.step("x", 5_000, w); assertEquals("the first seconds do not count", Scan.Step.WAIT to w, Scan.step("x", 2_000, w)); assertEquals(Scan.Step.WAIT, b); assertEquals(Scan.Step.LOCK, Scan.step("x", 7_000, w2).first)
        val short = Scan.step("x", 60_000, w).second; assertEquals(Scan.Step.WAIT, Scan.step("x", 62_500, short).first); assertEquals(Scan.Step.LOCK, Scan.step("x", 65_000, short).first)
        assertEquals(Scan.Step.WARN_SHORT, Scan.step("x", 60_000, w).first); assertEquals(Scan.Step.WARN, Scan.step("y", 4_000, w2).first)
    }
    @Test fun theClockCannotShortenTheWait() {
        assertEquals(5_000L, Delay.passed(3, 1_000, 3, 6_000)); assertEquals("after a restart, the time since it", 9_000L, Delay.passed(3, 50_000, 4, 9_000)); assertEquals(0L, Delay.passed(3, 9_000, 3, 1_000))
    }
    @Test fun aRequestNeedsALastYes() {
        val q = Delay.Request(Delay.What.SCAN, "false", 0); val h = 3_600_000L
        assertFalse(Delay.after(q, 23 * h, 0)!!.ready); val r = Delay.after(q, 90 * h, 0)!!; assertTrue("a long gap still leaves the two hours", r.ready && r.waited == Delay.WAIT_MS)
        assertNotNull("asleep does not count", Delay.after(r, 9 * h, h)); assertNull("no answer drops it", Delay.after(r, 0, 2 * h))
    }
    @Test fun theClockDoesNotMoveALock() {
        val m = 60_000L; val l = Locks.Held(100 * m, "3", 50 * m)
        assertEquals(5 * m, l.left(99_999 * m, "3", 45 * m)); assertNull(l.left(0, "3", 51 * m)); assertEquals(15 * m, l.left(0, "3", 1)!!)
        assertEquals("after a restart the clock decides", 10 * m, l.left(90 * m, "4", 5)); assertEquals("for 15 minutes at most", 15 * m, l.left(1, "4", 5)); assertNull(l.left(101 * m, "4", 5)); assertEquals(l, Locks.Held.parse(l.text())); assertNull(Locks.Held.parse("x"))
    }
    @Test fun daysCountTheSharedWay() {
        val cases = JSONObject(core("journey-vectors.json")).getJSONArray("cases")
        for (i in 0 until cases.length()) { val c = cases.getJSONObject(i); val name = c.getString("name"); val j = Journey(); val ticks = c.getJSONArray("ticks"); val e = c.getJSONObject("expect")
            for (k in 0 until ticks.length()) { val t = ticks.getJSONArray(k); if (t.get(0) == "slip") j.slip(t.getDouble(1)) else j.tick(t.getDouble(0), t.getString(1), t.getDouble(2), Journey.State.valueOf(t.getString(3).uppercase())) }
            assertEquals(name, Journey.Stats(e.getInt("streak"), e.getInt("best"), e.getInt("total")), j.stats(c.getInt("today")))
            val kinds = e.getJSONObject("kinds"); for (d in kinds.keys()) assertEquals("$name, day $d", kinds.getString(d), j.kind(d.toInt()).name.lowercase())
            assertEquals("$name: remembered", j.text(), Journey.parse(j.text()).text()) }
        val j = Journey(); j.tick(1e6, "a", 10.0, Journey.State.WATCH); j.tick(1e6 + 9e4, "b", 9000.0, Journey.State.WATCH, 0.0); assertEquals("locked after a restart", 0.0, j.days.values.sumOf { it.miss }, 0.0)
    }
    @Test fun remindersAndHours() {
        fun at(h: Int, m: Int) = 200 * Journey.DAY + h * 3600 + m * 60
        fun due(t: Double, m: Int, n: Int, h: Int?, vararg d: Nudge) = Nudge.due(t, m, n, h) { if (it in d) 200 else null }
        assertEquals(Nudge.MORNING, due(at(7, 5), 7, 22, null)); assertNull(due(at(7, 5), 7, 22, null, Nudge.MORNING)); assertNull(due(at(8, 1), 7, 22, null))
        assertEquals(Nudge.HARD, due(at(21, 46), 7, 22, 22)); assertEquals(Nudge.NIGHT, due(at(22, 1), 7, 22, 22, Nudge.HARD)); assertEquals(Nudge.HARD, due(at(23, 50), -1, -1, 0)); assertNull(due(at(22, 5), -1, -1, null))
        assertEquals(22, HardHour.start(IntArray(12).also { it[10] = 1; it[11] = 5 })); assertNull(HardHour.start(IntArray(12).also { it[11] = 4 })); assertNull(HardHour.start(IntArray(12) { if (it < 8) 1 else 0 }))
    }
    @Test fun versesAndLogLines() {
        val v = VersePlan(); v.hit(0, true); v.hit(1, true); v.hit(2, false); assertFalse(v.due(2)); v.hit(3, true); assertTrue(v.due(3)); v.shown(3); repeat(3) { v.hit(10L + it, true) }; assertFalse(v.due(20))
        val all = Texts.parse(core("ayat.json")); assertEquals(40, all.size); val dir = listOf(File("../../core"), File("../core"), File("core")).first { it.exists() }; assertTrue(all.all { it.audio.isEmpty() || dir.resolve("ayat/${it.audio}.mp3").exists() })
        val s = Texts.stages(JSONObject(core("messages.json"))); assertEquals(listOf(0, 1, 3, 7, 14, 30, 60, 90), s.map { it.day }); assertEquals(3, Texts.stage(s, 13)); assertEquals(7, Texts.stage(s, 400)); assertEquals(s.size, SkyLook.COLORS.size)
        val e = Entry(5, "a\tb", 80, true, Entry.Kind.WARN); assertEquals(e.copy(app = "a b"), Store.parse(Store.line(e))); assertNull(Store.parse("broken"))
        assertEquals(Recovery().withReason(" أهلي ").withWave("ملل"), Recovery.parse(Recovery().withReason("أهلي").withWave("ملل").json()))
    }
    @Test fun pagesThatSwitchRaqibOff() {
        fun d(p: String, vararg t: String) = SettingsPages.danger(p, t.toList())
        val s = "com.android.settings"; val a = "com.samsung.accessibility"
        assertNotNull(d(a, "رقيب", "قيد التشغيل", "اختصار رقيب")); assertNotNull(d(a, "هل تريد إيقاف رقيب؟", "إيقاف")); assertNotNull(d(s, "معلومات التطبيق", "رقيب", "إيقاف إجباري")); assertNotNull(d("com.google.android.packageinstaller", "رقيب", "هل تريد إلغاء تثبيت هذا التطبيق؟"))
        assertNull(d(s, "التطبيقات", "رقيب", "كروم")); assertNull(d(s, "كروم", "إيقاف إجباري")); assertNull(d(s, "الرقيب العسكري", "إيقاف إجباري")); assertTrue(SettingsPages.entering(a, listOf("رقيب", "قيد التشغيل")))
    }
}
