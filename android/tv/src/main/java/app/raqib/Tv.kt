package app.raqib

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.raqib.tv.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The night colours of design/mockup-2.html; a TV is watched in a dim room. */
internal object Ink {
    const val BG = 0xFF0A252F.toInt(); const val CARD = 0xFF103441.toInt(); const val TEXT = 0xFFE9F2F4.toInt(); const val MUTED = 0xFF93ADB6.toInt(); const val LINE = 0xFF1F4654.toInt()
    const val BRAND = 0xFF7CC3D6.toInt(); const val ON = 0xFF06222C.toInt(); const val SOFT = 0xFF174452.toInt(); const val SAFFRON = 0xFFF2B845.toInt(); const val LOCK = 0xFFEE7D68.toInt()
    fun clock(at: Long): String = SimpleDateFormat("h:mm a", Locale.forLanguageTag("ar-u-nu-latn")).format(Date(at))
    fun px(c: Context, v: Int) = (v * c.resources.displayMetrics.density).toInt()
    fun fill(c: Context, color: Int, r: Int, stroke: Int = 0) = GradientDrawable().apply { setColor(color); cornerRadius = px(c, r).toFloat(); if (stroke != 0) setStroke(px(c, 3), stroke) }
    fun text(c: Context, s: String, size: Float, color: Int = TEXT, font: Int = R.font.plex_arabic) = TextView(c).apply { text = s; textSize = size; setTextColor(color); typeface = runCatching { c.resources.getFont(font) }.getOrNull(); textDirection = View.TEXT_DIRECTION_RTL; if (font == R.font.alexandria) runCatching { fontVariationSettings = "'wght' 700" } }
    /** Something the remote can land on: a saffron ring says where it is. */
    fun focus(v: View, color: Int, r: Int = 14, run: () -> Unit) { fun paint(f: Boolean) { v.background = fill(v.context, color, r, if (f) SAFFRON else 0) }; paint(false); v.isFocusable = true; v.isClickable = true; v.setOnFocusChangeListener { _, f -> paint(f) }; v.setOnClickListener { run() } }
}

/** Knows the app on screen, shows the warning and keeps a locked app closed. One card at a time, always. */
class WatchService : AccessibilityService() {
    private val ui = Handler(Looper.getMainLooper()); private var card: View? = null; private var warn = Scan.Warn(); private var ticker: Runnable? = null
    private val tracker = Grades.Tracker(); private val silent = Grades.SilentLimit(); private val verses = VersePlan()
    var warning = false; private set
    private val reciter by lazy { Reciter(this) }; internal val showing get() = card != null; internal val reciting get() = reciter.playing; private var minutes = 0
    private val keep = object : Runnable { override fun run() {
        Delay.tick(this@WatchService); if (minutes++ % 5 == 0) AskActivity.ensure(this@WatchService)
        val seen = getSystemService(PowerManager::class.java).isInteractive
        Journey.count(this@WatchService, if (!seen) Journey.State.IDLE else if (CaptureService.active && Store.scanning(this@WatchService)) Journey.State.WATCH else Journey.State.BLIND); if (seen) remind()
        ui.postDelayed(this, 60_000L)
    } }
    /** At most one reminder, and only on an empty screen; it is asked again the next minute. */
    internal fun remind(local: Double = Journey.local()) {
        if (showing) return
        val day = Journey.day(local); fun done(n: String) = Store.int(this, "nudged_$n", -1).takeIf { it == day }
        if (Delay.pending(this).any { it.ready }) { if (done("READY") == null) { show("خلصت الـ24 ساعة", "طلبك جاهز. تلقاه في إعدادات رقيب، وإذا ما رديت خلال ساعتين ينلغي.", null, "تمام", 45_000L) { dismiss() }; Store.put(this, "nudged_READY", day) }; return }
        if (!Store.flag(this, "hard", true) || Nudge.due(local, -1, -1, HardHour.start(HardHour.bars(Store.log(this)))) { done(it.name) } == null) return
        show("وقتك الصعب قرّب", "استعن بالله. خطتك: ${Recovery.plan(this)}.", null, "تم", 45_000L) { dismiss() }; Store.put(this, "nudged_HARD", day)
    }
    /** Switched off by hand: the time until it is on again counts against the day. */
    override fun onUnbind(intent: Intent?): Boolean { Store.put(this, "wentOff", true); return super.onUnbind(intent) }
    override fun onServiceConnected() { current = this; Locks.learn(this); ui.postDelayed(keep, 3_000L) }
    override fun onDestroy() { current = null; ui.removeCallbacksAndMessages(null); dismiss(); super.onDestroy() }
    override fun onInterrupt() = Unit
    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        val pkg = e.packageName?.toString() ?: return
        if (e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || pkg == packageName || IGNORED.any { it in pkg }) return
        front = pkg; if (warning && pkg != warn.pkg) over()
        if (enforce(pkg)) ui.postDelayed(::again, 1_500L)
    }
    private fun enforce(pkg: String): Boolean { val until = Locks.until(this, pkg) ?: return false; leave(); if (card == null) show("التطبيق مقفول", "ينفتح ${Ink.clock(until)}", null, "تمام", 5_000L) { dismiss() }; return true }
    /** Going home can fail while an app is opening: it is asked again until the app is gone. */
    private fun again() { val pkg = front ?: return; if (enforce(pkg)) ui.postDelayed(::again, 1_500L) }
    private fun name(pkg: String) = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
    private fun leave() { performGlobalAction(GLOBAL_ACTION_HOME) }

    internal fun found(pkg: String, r: Grades.Reading) {
        if (pkg != front || !Locks.lockable(pkg, packageName)) return
        val now = SystemClock.elapsedRealtime(); val rules = Grades.Rules()
        fun log(k: Entry.Kind) = Store.add(this, Entry(System.currentTimeMillis(), name(pkg), (r.score * 100).toInt(), r.explicit, k))
        if (Locks.until(this, pkg) != null) return leave()
        if (!(warn.active(now) && warn.pkg == pkg && (r.score >= rules.possible || r.strongNow))) {
            val o = tracker.add(System.currentTimeMillis(), r.score, r.explicit, Grades.Kind.SEEN, rules, r.strongNow)
            if (!o.strong && o.confirmed == 0) { if (silent.allow(pkg, now)) log(Entry.Kind.SEEN); return }
        }
        val (step, next) = Scan.step(pkg, now, warn); warn = next; verses.hit(System.currentTimeMillis(), r.explicit)
        when (step) {
            Scan.Step.WAIT -> Unit
            Scan.Step.LOCK -> { log(Entry.Kind.LOCK); tracker.add(System.currentTimeMillis(), 0f, false, Grades.Kind.LOCK, rules); dismiss(); leave(); val v = due()
                if (Store.lock(this)) { show("وقفناها هنا", "انقفل ${name(pkg)}، وينفتح ${Ink.clock(Locks.lock(this, pkg))}", v, "تمام", if (v == null) 10_000L else 0L, note = "ستريكك ما انكسر. القفل يبعدك عن المحتوى، وما يحكم عليك.") { dismiss() }; v?.let(::recite) } else v?.let(::verse) }
            Scan.Step.WARN, Scan.Step.WARN_SHORT -> { log(Entry.Kind.WARN); countdown(if (step == Scan.Step.WARN) Scan.WARN_SECONDS else Scan.SHORT_WARN_SECONDS) }
        }
    }
    private fun due(): Texts.Verse? { val now = System.currentTimeMillis(); return if (verses.due(now)) Texts.next(this)?.also { verses.shown(now) } else null }
    private fun verse(v: Texts.Verse) { show("سورة ${v.ref}", null, v, "تمام", 0L) { dismiss() }; recite(v) }
    /** Recites once the app is gone, and keeps the card up until the end; without sound it stays half a minute. */
    private fun recite(v: Texts.Verse) { val mine = card ?: return; fun close(ms: Long) { ui.postDelayed({ if (card === mine) dismiss() }, ms) }; ui.postDelayed({ if (card === mine && !reciter.play(v) { ui.post { close(2_500L) } }) close(30_000L) }, 1_000L) }
    private fun over() { warn = warn.ended(SystemClock.elapsedRealtime()); dismiss(); due()?.let { leave(); verse(it) } }
    private fun countdown(seconds: Int) {
        var left = seconds; val n = Ring(this, seconds)
        show("غُض بصرك", if (Store.lock(this)) "إذا تكرر، ينقفل التطبيق ربع ساعة." else null, null, "أغلق التطبيق", 0, n, Recovery.stake(this)) { leave(); over() }; warning = true
        ticker = object : Runnable { override fun run() { left--; n.rest = left; if (left > 0) ui.postDelayed(this, 1_000L) else over() } }.also { ui.postDelayed(it, 1_000L) }
    }
    private fun show(title: String, body: String?, verse: Texts.Verse?, button: String, close: Long, big: View? = null, note: String? = null, run: () -> Unit) {
        dismiss(); val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; background = Ink.fill(context, 0xFF0C2A36.toInt(), 24); Ink.px(context, 28).let { setPadding(it, it, it, it) } }
        fun add(v: View, top: Int = 6) = box.addView(v, LinearLayout.LayoutParams(-2, -2).apply { topMargin = Ink.px(this@WatchService, top) })
        fun mid(t: TextView) = t.apply { gravity = Gravity.CENTER; maxWidth = Ink.px(context, 620) }
        add(mid(Ink.text(this, title, 24f, Color.WHITE, R.font.alexandria)), 0); big?.let { add(it) }; body?.let { add(mid(Ink.text(this, it, 17f, 0xFFC5D6DC.toInt()))) }
        verse?.let { add(mid(Ink.text(this, "﴿${it.text}﴾", if (it.text.length > 200) 18f else 23f, Color.WHITE))); if (body != null) add(mid(Ink.text(this, it.ref, 14f, Ink.MUTED))) }
        note?.let { add(mid(Ink.text(this, it, 16f, Color.WHITE)).apply { background = Ink.fill(context, 0x14FFFFFF, 14); setPadding(Ink.px(context, 16), Ink.px(context, 9), Ink.px(context, 16), Ink.px(context, 9)) }, 12) }
        val b = Ink.text(this, button, 17f, Ink.ON, R.font.plex_arabic_semibold).apply { Ink.px(context, 10).let { setPadding(it * 3, it, it * 3, it) }; Ink.focus(this, if (big == null) Ink.BRAND else Color.WHITE, 12, run = run); setOnKeyListener { _, k, ev -> if (k == KeyEvent.KEYCODE_BACK && ev.action == KeyEvent.ACTION_UP) { run(); true } else false } }; add(b, 16)
        // The picture stays in view behind a warning, so the scanner can tell whether it went on.
        val p = WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, WindowManager.LayoutParams.FLAG_DIM_BEHIND, PixelFormat.TRANSLUCENT).apply { gravity = if (big != null) Gravity.TOP else Gravity.CENTER; y = if (big != null) Ink.px(this@WatchService, 24) else 0; dimAmount = if (big != null) 0f else .75f }
        runCatching { getSystemService(WindowManager::class.java).addView(box, p); card = box; b.requestFocus() }
        if (close > 0) ui.postDelayed({ if (card === box) dismiss() }, close)
    }
    private fun dismiss() { reciter.stop(); ticker?.let(ui::removeCallbacks); ticker = null; warning = false; card?.let { runCatching { getSystemService(WindowManager::class.java).removeView(it) } }; card = null }
    companion object {
        /** Shown over an app without replacing it. */
        private val IGNORED = listOf("systemui", "inputmethod", "keyboard")
        var current: WatchService? = null; @Volatile var front: String? = null
        fun on(c: Context) = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty().split(':').any { ComponentName.unflattenFromString(it) == ComponentName(c, WatchService::class.java) }
    }
}

/** The countdown: a ring that empties around the number. */
internal class Ring(c: Context, private val of: Int) : View(c) {
    var rest = of; set(v) { field = v; contentDescription = "$v"; invalidate() }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = Ink.px(c, 6).toFloat() }
    private val digits = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = Ink.SAFFRON; textSize = Ink.px(c, 32).toFloat(); typeface = runCatching { c.resources.getFont(R.font.plex_arabic_semibold) }.getOrNull() }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(Ink.px(context, 80), Ink.px(context, 80))
    override fun onDraw(c: Canvas) {
        val r = width / 2f - line.strokeWidth; val x = width / 2f; line.color = 0x24FFFFFF; c.drawCircle(x, x, r, line); line.color = Ink.SAFFRON; c.drawArc(x - r, x - r, x + r, x + r, -90f, -360f * rest / of, false, line)
        c.drawText("$rest", x, x - (digits.ascent() + digits.descent()) / 2, digits)
    }
}

/** The eyelid as a horizon: the sun rises behind it with the streak, and the seven lashes are the last seven days. */
internal class Sky(c: Context, private val streak: Int, private val rise: Float, private val week: List<Journey.Kind>) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val face = runCatching { c.resources.getFont(R.font.alexandria) }.getOrNull()
    override fun onMeasure(w: Int, h: Int) { val x = minOf(MeasureSpec.getSize(w), Ink.px(context, 330)); setMeasuredDimension(x, x * 172 / 330) }
    override fun onDraw(c: Canvas) {
        val k = width / 330f; c.scale(k, k); p.style = Paint.Style.FILL; val y = 82 + rise
        c.save(); c.clipPath(Path().apply { moveTo(-60f, -60f); lineTo(390f, -60f); lineTo(390f, 92f); lineTo(300f, 92f); quadTo(165f, 176f, 30f, 92f); lineTo(-60f, 92f); close() })
        p.shader = RadialGradient(165f, y, 92f, intArrayOf(0xFFFFD987.toInt(), 0x80F2B845.toInt(), 0x00F2B845), null, Shader.TileMode.CLAMP); c.drawCircle(165f, y, 92f, p); p.shader = null; p.color = Ink.SAFFRON; c.drawCircle(165f, y, 47f, p); c.restore()
        p.style = Paint.Style.STROKE; p.strokeWidth = 7f; p.strokeCap = Paint.Cap.ROUND; p.color = Color.WHITE; c.drawPath(Path().apply { moveTo(300f, 92f); quadTo(165f, 176f, 30f, 92f) }, p)
        week.forEachIndexed { n, kind -> val l = SkyLook.lash(n); p.color = when (kind) { Journey.Kind.KEPT -> Ink.SAFFRON; Journey.Kind.SLIP -> 0xBFFFFFFF.toInt(); else -> 0x47FFFFFF }; c.drawLine(l[0], l[1], l[2], l[3], p) }
        p.style = Paint.Style.FILL; p.textAlign = Paint.Align.CENTER; p.typeface = face; runCatching { p.fontVariationSettings = "'wght' 700" }; p.textSize = 54f; p.color = if (streak > 0) 0xFF0C2A36.toInt() else Color.WHITE
        c.drawText("$streak", 165f, (if (streak > 0) minOf(100f, y) else 88f) - (p.ascent() + p.descent()) / 2, p)
    }
}

/** The ninety days as dots. */
internal class Ninety(c: Context, private val done: Int) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onMeasure(w: Int, h: Int) = MeasureSpec.getSize(w).let { setMeasuredDimension(it, it / 18 * 5) }
    override fun onDraw(c: Canvas) { val s = width / 18f; for (k in 0 until 90) { p.color = if (k < done) Ink.BRAND else Ink.LINE; val x = width - s * (k % 18 + .5f); val y = s * (k / 18 + .5f); p.style = Paint.Style.FILL; c.drawCircle(x, y, s * .38f, p); if (k == done) { p.style = Paint.Style.STROKE; p.strokeWidth = s * .08f; p.color = Ink.BRAND; c.drawCircle(x, y, s * .38f, p) } } }
}

/** Raqib for the remote: a home with the sky, and one page at a time over it. Back always leads home. */
class MainActivity : Activity() {
    private enum class Page { HOME, JOURNEY, SETTINGS, PRIVACY, REPORT, HELP, STEP, CAUSE, PARTY, WELCOME, GUARD, STOP }
    private val ui = Handler(Looper.getMainLooper()); private var page = Page.HOME; private var focused = 0; private var shown: List<Any>? = null
    private var stage: Texts.Stage? = null; private var asked = Delay.What.SCAN; private var sure = false; private var breath: Runnable? = null
    private val tick = object : Runnable { override fun run() { draw(); ui.postDelayed(this, 2_000L) } }
    override fun onCreate(b: Bundle?) { super.onCreate(b); intent.getStringExtra("page")?.let { n -> page = Page.valueOf(n) } }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); i.getStringExtra("page")?.let { n -> go(Page.valueOf(n)) } }
    override fun onResume() {
        super.onResume()
        if (page == Page.HOME) { if (!Store.flag(this, "welcomed", false)) page = Page.WELCOME else Journey.cheer(this)?.let { stage = it; page = Page.PARTY } }
        shown = null; ui.post(tick)
    }
    override fun onPause() { ui.removeCallbacks(tick); stopBreath(); super.onPause() }
    @Deprecated("The plain way is enough here") override fun onBackPressed() { if (page == Page.HOME || page == Page.WELCOME) @Suppress("DEPRECATION") super.onBackPressed() else go(if (page == Page.PRIVACY || page == Page.REPORT || page == Page.STOP || page == Page.GUARD) Page.SETTINGS else Page.HOME) }
    private fun go(p: Page) { stopBreath(); page = p; focused = 0; sure = false; shown = null; draw() }
    private fun stopBreath() { breath?.let(ui::removeCallbacks); breath = null }

    // ---- pieces
    private var rows: LinearLayout? = null; private var i = 0; private var want: View? = null
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun row(name: String, value: String = "", tint: Int = Ink.CARD, hint: String? = null, run: () -> Unit) {
        val mine = i++; val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; Ink.px(context, 13).let { setPadding(it, it, it, it) } }; val dark = tint == Ink.BRAND || tint == Ink.SAFFRON
        r.addView(column().apply { addView(Ink.text(context, name, 17f, if (dark) Ink.ON else Ink.TEXT, R.font.plex_arabic_semibold)); hint?.let { addView(Ink.text(context, it, 14f, if (dark) Ink.ON else Ink.MUTED)) } }, LinearLayout.LayoutParams(0, -2, 1f))
        if (value.isNotEmpty()) r.addView(Ink.text(this, value, 15f, if (dark) Ink.ON else Ink.BRAND, R.font.plex_arabic_semibold))
        fun paint(f: Boolean) { r.background = Ink.fill(this, tint, 14, if (f) (if (tint == Ink.SAFFRON) Color.WHITE else Ink.SAFFRON) else 0) }
        paint(false); r.isFocusable = true; r.isClickable = true; r.setOnFocusChangeListener { _, f -> paint(f); if (f) focused = mine }; r.setOnClickListener { focused = mine; run(); shown = null; draw() }
        rows!!.addView(r, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Ink.px(this@MainActivity, 9) }); if (mine == focused || want == null) want = r
    }
    private fun line(t: String, size: Float = 16f, color: Int = Ink.TEXT, font: Int = R.font.plex_arabic, to: LinearLayout = rows!!, mid: Boolean = false) = Ink.text(this, t, size, color, font).also { if (mid) it.gravity = Gravity.CENTER; to.addView(it, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Ink.px(this@MainActivity, 7) }) }
    private fun head(t: String, to: LinearLayout = rows!!, mid: Boolean = false) = line(t, 25f, Ink.TEXT, R.font.alexandria, to, mid)

    private fun draw() {
        val on = WatchService.on(this); val cap = CaptureService.active; val scan = Store.scanning(this); val waits = Delay.pending(this); val start = Store.dayStart(); val log = Store.log(this); val hits = log.filter { it.at >= start && it.kind != Entry.Kind.SEEN }
        val s = Journey.stats(this); val kind = Journey.with(this) { it.kind(Journey.today()) }
        val state = listOf<Any>(page, sure, on, cap, scan, waits.map { listOf(it.what, it.left / 60_000, it.ready) }, hits.size, s, kind, if (page == Page.HOME) System.currentTimeMillis() / 60_000 else 0)
        if (state == shown) return; shown = state; i = 0; want = null; stopBreath()
        val all = Texts.stages(this); val at = Texts.stage(all, s.streak); val next = all.getOrNull(at + 1); val r = Recovery.load(this)
        val root = LinearLayout(this).apply { layoutDirection = View.LAYOUT_DIRECTION_RTL; gravity = Gravity.CENTER_VERTICAL; Ink.px(context, 44).let { setPadding(it, it * 6 / 10, it, it * 6 / 10) } }
        val night = page !in listOf(Page.HOME, Page.JOURNEY, Page.SETTINGS, Page.PRIVACY, Page.REPORT)
        root.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, if (page == Page.PARTY) intArrayOf(0xFF0F4C5F.toInt(), 0xFFC98A2B.toInt()) else if (night) intArrayOf(0xFF061A22.toInt(), 0xFF0F3A49.toInt()) else intArrayOf(Ink.BG, Ink.BG))
        val side = column().apply { gravity = Gravity.CENTER }; rows = column()
        fun sky() {
            val part = next?.let { (s.streak - all[at].day).toFloat() / (it.day - all[at].day) } ?: 1f; val c = SkyLook.COLORS[at.coerceAtMost(7)]
            side.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(c.first, c.second)).apply { cornerRadius = Ink.px(this@MainActivity, 24).toFloat() }; Ink.px(this, 18).let { side.setPadding(it, it, it, it) }
            line(all[at].name, 15f, Color.WHITE, R.font.plex_arabic_semibold, side, true)
            side.addView(Sky(this, s.streak, SkyLook.rise(s.streak, at, part), SkyLook.week(this)), LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL })
            line(Words.unit(s.streak), 18f, Color.WHITE, R.font.plex_arabic_semibold, side, true); line(next?.let { "${Words.left(it.day - s.streak)} وتوصل ${it.name}" } ?: "كمّلت التسعين بفضل الله. خلّك ثابت.", 15f, Color.WHITE, to = side, mid = true)
        }
        when (page) {
            Page.HOME -> {
                sky()
                if (!on) row("شغّل خدمة رقيب", "", Ink.SAFFRON, "من إمكانية الوصول، عشان ينحسب اليوم") { runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } }
                else if (scan && !cap) row("ابدأ فحص الشاشة", "", Ink.SAFFRON, "وافق على سؤال التلفاز، عشان ينحسب اليوم") { AskActivity.ensure(this, true) }
                row("ساعدني الآن", "", Ink.BRAND, "دقيقة تنفّس، وبعدها خطوة وحدة") { go(Page.HELP) }
                row("رحلتي", if (s.best > 0) "أطول ستريك ${s.best}" else "") { go(Page.JOURNEY) }
                row("الإعدادات", if (waits.isEmpty()) "" else if (waits.any { it.ready }) "طلب ينتظر ردّك" else "عندك طلب ينتظر") { go(Page.SETTINGS) }
                line(if (kind == Journey.Kind.SLIP) "باب التوبة مفتوح. استغفر وابدأ من الآن." else if (!scan) "الرصد موقف. اليوم ما ينحسب إلا ورقيب شغّال." else if (on && cap && kind == Journey.Kind.PARTIAL) "يوم ناقص: اشتغل التلفاز أكثر من ربع ساعة بدون رقيب." else Words.hits(hits.size) + hits.lastOrNull()?.let { ". آخرها ${Ink.clock(it.at)} في ${it.app}" }.orEmpty(), 15f, Ink.MUTED)
            }
            Page.JOURNEY -> {
                head("رحلتي", side)
                for (pair in all.drop(1).withIndex().chunked(2)) { val l = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }; for ((_, g) in pair) { val got = s.streak >= g.day
                    l.addView(Ink.text(this, "${g.day}", 14f, if (got) Ink.ON else Ink.MUTED, R.font.plex_arabic_semibold).apply { gravity = Gravity.CENTER; background = Ink.fill(context, if (got) Ink.SAFFRON else Ink.SOFT, 22) }, LinearLayout.LayoutParams(Ink.px(this, 42), Ink.px(this, 42)))
                    l.addView(column().apply { setPadding(Ink.px(context, 12), 0, Ink.px(context, 12), 0); addView(Ink.text(context, g.name, 16f, font = R.font.plex_arabic_semibold)); addView(Ink.text(context, if (got) "وصلتها" else "باقي ${Words.left(g.day - s.streak)}", 13f, Ink.MUTED)) }, LinearLayout.LayoutParams(0, -2, 1f)) }
                    if (pair.size == 1) l.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = Ink.px(this@MainActivity, 42) }); side.addView(l, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Ink.px(this@MainActivity, 10) }) }
                line("تحدي التسعين", 19f, font = R.font.alexandria); rows!!.addView(Ninety(this, s.streak), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Ink.px(this@MainActivity, 10) })
                line("أطول ستريك ${s.best}، وكل أيام ثباتك ${s.total}، ومرات ثبتّ فيها ${r.waves}", 15f)
                line(HardHour.start(HardHour.bars(log))?.let { "أكثر الرصد عندك بين ${Words.hour(it)} و${Words.hour(it + 2)}." } ?: "إذا تجمّع رصد كافي، يطلع لك هنا وقتك الصعب.", 15f, Ink.MUTED)
                row(if (kind == Journey.Kind.SLIP) "إلغاء التسجيل" else if (sure) "أكيد؟" else "تعثرت اليوم", "", Ink.CARD, "هذا بينك وبين ربك، وما يطلع من جهازك") { if (kind == Journey.Kind.SLIP || sure) { Journey.slip(this); sure = false } else sure = true }
                row("رجوع") { go(Page.HOME) }
            }
            Page.SETTINGS -> {
                head("الإعدادات", side); line("الرصد صارم دايم: العري واللباس المكشوف.\n\nرقيب ${packageManager.getPackageInfo(packageName, 0).versionName}، مفتوح المصدر برخصة AGPL-3.0، وبدون إنترنت. الرصد يخطئ أحيانًا، وهو أداة تساعدك ومو علاج.", 15f, Ink.MUTED, to = side)
                fun b(v: Boolean) = if (v) "شغّال" else "موقف"
                fun flip(k: String) = Store.put(this, k, !Store.flag(this, k, true))
                fun change(w: Delay.What, now: Boolean) { if (now && Store.guard(this)) { if (waits.none { it.what == w }) { asked = w; go(Page.STOP) } } else { Delay.change(this, w, "${!now}"); if (w == Delay.What.SCAN && !now) AskActivity.ensure(this, true) } }
                waits.forEach { q -> val n = when (q.what) { Delay.What.SCAN -> "إيقاف الرصد"; Delay.What.LOCK -> "إيقاف القفل"; Delay.What.GUARD -> "إلغاء تصعيب الإيقاف" }
                    row("ألغِ الطلب وكمّل", "", Ink.SAFFRON, if (q.ready) "$n: خلصت المدة، وينلغي إذا ما أكدت خلال ساعتين" else "$n: التأكيد بعد ${q.left / 3_600_000} س ${q.left / 60_000 % 60} د") { Delay.cancel(this, q.what) }
                    if (q.ready) row(if (sure) "أكيد؟" else "أكّد الطلب", n) { if (sure) Delay.confirm(this, q.what); sure = !sure } }
                row("الرصد", b(scan)) { change(Delay.What.SCAN, scan) }
                row("قفل التطبيق إذا تكرر", b(Store.lock(this))) { change(Delay.What.LOCK, Store.lock(this)) }
                row("تصعيب الإيقاف", b(Store.guard(this)), hint = "أي إيقاف ينتظر 24 ساعة ثم تأكيد") { if (Store.guard(this)) change(Delay.What.GUARD, true) else go(Page.GUARD) }
                row("خطتي وقت الرغبة", "غيّرها", hint = Recovery.plan(this)) { Store.put(this, "plan", (Store.int(this, "plan", 0) + 1) % Texts.list(this, "plans").size) }
                row("تنبيه الوقت الصعب", b(Store.flag(this, "hard", true)), hint = "قبله بربع ساعة") { flip("hard") }
                row("احتفال المراحل", b(Store.flag(this, "cheer", true))) { flip("cheer") }
                row("ستريكك على التنبيه", b(Store.flag(this, "stake", true))) { flip("stake") }
                val v = Store.text(this, "verses").ifEmpty { "all" }; row("الآيات بعد التكرار", mapOf("all" to "تذكير ورجاء", "hope" to "رجاء فقط", "off" to "موقفة")[v].orEmpty()) { Store.put(this, "verses", mapOf("all" to "hope", "hope" to "off", "off" to "all")[v].orEmpty()) }
                if (v != "off") row("تلاوة الآية", b(Store.flag(this, "sound", true)), hint = "بصوت ياسر الدوسري") { flip("sound") }
                row("خصوصيتك") { go(Page.PRIVACY) }
                row("بلّغ عن مشكلة", hint = "من جوالك، برمز تصوّره") { go(Page.REPORT) }
                row(if (sure && waits.none { it.ready }) "أكيد؟" else "مسح السجل", hint = "محفوظ في تلفازك 90 يوم، بدون صور") { if (sure) Store.clearLog(this); sure = !sure }
                row("رجوع") { go(Page.HOME) }
            }
            Page.PRIVACY, Page.WELCOME -> {
                if (page == Page.WELCOME) { head("أهلًا بك في رقيب", side); line("يفحص شاشتك ويعينك تغض بصرك. وهذا اللي يهمك تعرفه أول.", 17f, 0xFFB4C9D1.toInt(), to = side) } else head("خصوصيتك", side)
                (listOf("التطبيق ما عنده صلاحية إنترنت أصلًا، فما يطلع من تلفازك شي.") + Texts.list(this, "privacy")).forEach { line("✓  $it") }
                if (page == Page.WELCOME) row("بسم الله، نبدأ", tint = Ink.SAFFRON) { Store.put(this, "welcomed", true); go(Page.HOME) } else row("رجوع") { go(Page.SETTINGS) }
            }
            Page.REPORT -> {
                head("بلّغ عن مشكلة", side, true); side.addView(android.widget.ImageView(this).apply { setImageResource(R.drawable.report_qr); contentDescription = "رمز صفحة البلاغ" }, LinearLayout.LayoutParams(Ink.px(this, 230), Ink.px(this, 230)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = Ink.px(this@MainActivity, 10) })
                line("صوّر الرمز بكاميرا جوالك", 16f, Ink.MUTED, to = side, mid = true)
                line("اكتب هذي المعلومات في البلاغ:", 17f, font = R.font.plex_arabic_semibold); Report.text(this, "تلفاز", on && cap).lines().forEach { line(it) }
                line("ما فيها سجلك ولا صور، ورقيب ما يرسل شي من نفسه.", 14f, Ink.MUTED); row("رجوع") { go(Page.SETTINGS) }
            }
            Page.HELP -> {
                val word = Ink.text(this, "استعد", 24f, Color.WHITE, R.font.alexandria).apply { gravity = Gravity.CENTER }; val disc = View(this).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; gradientType = GradientDrawable.RADIAL_GRADIENT; gradientRadius = Ink.px(context, 115).toFloat(); colors = intArrayOf(Ink.SAFFRON, 0x22F2B845) }; scaleX = .55f; scaleY = .55f }
                side.addView(FrameLayout(this).apply { val d = Ink.px(context, 230); addView(disc, FrameLayout.LayoutParams(d, d, Gravity.CENTER)); addView(word, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER)) }, LinearLayout.LayoutParams(-1, -2))
                val steps = listOf(Triple("شهيق", 4_000L, 1f), Triple("احبس نفسك", 4_000L, 1f), Triple("زفير", 6_000L, .55f)); var k = 0
                breath = object : Runnable { override fun run() { if (k == 12) return go(Page.STEP); val (w, ms, z) = steps[k++ % 3]; word.text = w; disc.animate().scaleX(z).scaleY(z).setDuration(ms); ui.postDelayed(this, ms) } }.also { ui.postDelayed(it, 700L) }
                head("خذ نفس معي"); line("الرغبة تعلى ثم تهدأ.", 16f, 0xFFB4C9D1.toInt()); line("«وَمَنْ يَتَصَبَّرْ يُصَبِّرْهُ اللهُ»", 21f); line("متفق عليه", 14f, Ink.MUTED)
                row("هدأت، الحمد لله", tint = Ink.SAFFRON) { go(Page.CAUSE) }; row("كمّل للخطوة") { go(Page.STEP) }; row("رجوع") { go(Page.HOME) }
            }
            Page.STEP -> {
                head("الحين خطوة وحدة", side); line(Texts.list(this, "now").random(), 18f, Ink.SAFFRON, to = side); line("خطتك: ${Recovery.plan(this)}", 16f, font = R.font.plex_arabic_semibold, to = side); Texts.list(this, "steps").forEach { line("• $it", to = side) }
                row("هدأت، الحمد لله", tint = Ink.SAFFRON) { go(Page.CAUSE) }; row("باقي، أعيد التنفس") { go(Page.HELP) }; row("رجوع") { go(Page.HOME) }
            }
            Page.CAUSE -> { head("الحمد لله اللي أعانك", side); line("وش كان السبب؟", 18f, 0xFFB4C9D1.toInt(), to = side); Texts.list(this, "causes").forEach { c -> row(c) { Recovery.save(this, Recovery.load(this).withWave(c)); go(Page.HOME) } } }
            Page.PARTY -> {
                val g = stage ?: all[at]; line("وصلت مرحلة", 18f, Color.WHITE, to = side, mid = true); line(g.name, 40f, Color.WHITE, R.font.alexandria, side, true); line("${g.day}", 84f, Color.WHITE, R.font.alexandria, side, true); line("${Words.unit(g.day)} ورا بعض", 18f, Color.WHITE, to = side, mid = true)
                line("﴿وَمَا تَوْفِيقِي إِلَّا بِاللَّهِ ۚ عَلَيْهِ تَوَكَّلْتُ وَإِلَيْهِ أُنِيبُ﴾", 24f, Color.WHITE); line("هود 88", 15f, Color.WHITE); row("الحمد لله، نكمل", tint = Ink.ON) { go(Page.HOME) }
            }
            Page.GUARD -> { head("تشغّل تصعيب الإيقاف؟", side); line("بعدها أي إيقاف أو تخفيف من رقيب ينتظر 24 ساعة ثم تأكيد أخير. تقدر تلغيه متى ما بغيت، بس بالانتظار نفسه.", 17f, 0xFFC5D6DC.toInt(), to = side); row("شغّله", tint = Ink.SAFFRON) { Delay.change(this, Delay.What.GUARD, "true"); go(Page.SETTINGS) }; row("مو الحين") { go(Page.SETTINGS) } }
            Page.STOP -> {
                head("قبل ما توقفه", side); line("لا تقرر وأنت في لحظة رغبة. استعن بالله.", 17f, 0xFFB4C9D1.toInt(), to = side); line("هذا اللي وفقك الله له: ${s.streak} ${Words.unit(s.streak)}، و${s.total} بالمجموع.", 18f, Ink.SAFFRON, to = side)
                line("إذا طلبت، رقيب يبقى شغّال 24 ساعة من تشغيل التلفاز، وبعدها نسألك مرة أخيرة. وإذا ما رديت خلال ساعتين ينلغي الطلب.", 16f, 0xFFC5D6DC.toInt(), to = side)
                row("خلّه شغّال", tint = Ink.SAFFRON) { go(Page.SETTINGS) }; row("اطلب الإيقاف") { Delay.change(this, asked, "false"); go(Page.SETTINGS) }
            }
        }
        root.addView(side, LinearLayout.LayoutParams(0, -2, 1f)); root.addView(View(this), LinearLayout.LayoutParams(Ink.px(this, 32), 1))
        root.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; clipToPadding = false; addView(rows) }, LinearLayout.LayoutParams(0, -2, 1f))
        setContentView(root); want?.requestFocus()
    }
}
