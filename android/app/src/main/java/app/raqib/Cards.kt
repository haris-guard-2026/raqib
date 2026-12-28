package app.raqib

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Raqib's cards over other apps: the countdown, the lock, a verse, a reminder and a closed settings page.
 * One at a time, always: showing a card takes the last one away, and a reminder waits for an empty screen.
 */
internal class Cards(private val service: AccessibilityService) {
    private val handler = Handler(Looper.getMainLooper())
    private var view: View? = null
    private var manager: WindowManager? = null
    private var display = 0
    private var held: View? = null
    private val others = ArrayList<Pair<View, WindowManager>>()
    private var ticker: Runnable? = null
    private var after: (() -> Unit)? = null
    private val context get() = Screens.context(service, display)
    @Volatile var covering = false; private set
    var warning: String? = null; private set
    /** A card that cannot be put away yet is in view. */
    val holding get() = held != null && held === view
    val showing get() = view != null
    private val reciter = Reciter(service)
    val reciting get() = reciter.playing
    private val bold: Typeface? by lazy { runCatching { service.resources.getFont(R.font.plex_arabic_semibold) }.getOrNull() }
    private val plain: Typeface? by lazy { runCatching { service.resources.getFont(R.font.plex_arabic) }.getOrNull() }

    /** A detection: a countdown over the top of the screen. [ended] runs when it is over without a lock. */
    fun warn(pkg: String, seconds: Int, locks: Boolean, on: Int, stake: String?, ended: () -> Unit, next: () -> Unit) = handler.post {
        if (holding) { ended(); return@post }
        dismiss(); display = on; warning = pkg; after = next
        var left = seconds
        val ring = Ring(seconds, if (on == 0) 88 else 64)
        val body = listOfNotNull(if (on == 0) null else "أغلق النافذة.", if (locks) "إذا تكرر، ينقفل التطبيق ربع ساعة." else null).joinToString(" ")
        val keys = if (on != 0) null else row(button("أغلق التطبيق", SAFFRON) { home(); finish(ended) }, button("تنفّس معي", null) { home(); after = null; finish(ended); MainActivity.help(service) })
        show(card("غُض بصرك", ring, body, listOfNotNull(stake?.takeIf { on == 0 }?.let(::note), keys)), compact = true)
        tick(1_000L) { left--; ring.rest = left; if (left > 0) true else { finish(ended); false } }
    }
    private fun finish(ended: () -> Unit) { val next = after; dismiss(); ended(); next?.let { handler.post(it) } }
    /** The warned app was left: no lock. */
    fun left(pkg: String?, ended: () -> Unit) {
        val warned = warning ?: return
        if (display != 0 && Screens.onDesk(service, warned) != null) return
        if (pkg != null && pkg != warned && pkg != service.packageName && IGNORED.none { it in pkg }) finish(ended)
    }
    fun locked(app: String, until: Long, verse: Texts.Verse?) = handler.post {
        if (holding) return@post
        dismiss(); home()
        val lines = verse?.let { listOf(text("﴿${it.text}﴾", if (it.text.length > 200) 18f else 22f, WHITE), text(it.ref, 14f, MUTED)) }.orEmpty()
        show(card("وقفناها هنا", null, "انقفل $app، وينفتح ${clock(until)}", lines + note("ستريكك ما انكسر. القفل يبعدك عن المحتوى، وما يحكم عليك.") + row(button("دقيقة تنفّس", SAFFRON) { dismiss(); MainActivity.help(service) }, button("تمام", null) { dismiss() })))
        if (verse != null) recite(verse) else closeAfter(10_000L)
    }
    /** After a warning that ended without a lock. */
    fun verse(v: Texts.Verse) = handler.post {
        if (holding || warning != null) return@post
        dismiss(); home()
        show(card("سورة ${v.ref}", null, "﴿${v.text}﴾", listOf(button("تمام", SAFFRON) { dismiss() }), if (v.text.length > 200) 19f else 23f)); recite(v)
    }
    /** Recites once the app is gone, and keeps the card up until the end; without sound it stays half a minute. */
    private fun recite(v: Texts.Verse) {
        val mine = view ?: return; var tries = 0
        fun start() {
            if (view !== mine) return
            if (!AyahActivity.front && ++tries < 12) { handler.postDelayed(::start, 250L); return }
            if (!reciter.play(v) { handler.post { if (view === mine) closeAfter(2_500L) } }) closeAfter(30_000L)
        }
        if (v.audio.isEmpty() || !Store.flag(service, "sound", true)) return closeAfter(30_000L)
        handler.postDelayed({ if (view === mine) { AyahActivity.open(service); handler.postDelayed(::start, 500L) } }, 500L)
    }
    /** A small card for the reminders, on the main thread. False when something else is on the screen; it is asked again later. */
    fun remind(title: String, body: String, yes: String, no: String?, onYes: () -> Unit = {}, onNo: () -> Unit = {}): Boolean {
        if (showing) return false
        val first = button(yes, SAFFRON) { dismiss(); onYes() }
        show(card(title, null, body, listOf(if (no == null) first else row(first, button(no, null) { dismiss(); onNo() }))), compact = true); closeAfter(45_000L); return true
    }
    fun stillLocked(until: Long) = handler.post {
        if (warning != null || holding) return@post
        dismiss(); home(); show(card("التطبيق مقفول", null, "ينفتح ${clock(until)}", listOf(button("تمام", SAFFRON) { dismiss() }))); closeAfter(5_000L)
    }
    /** The open-windows screen shows what was detected. Closing the windows clears it. */
    fun recents(onEnd: () -> Unit) = handler.post {
        if (view != null && covering) return@post
        dismiss()
        var open = true
        fun end(close: Boolean) { if (!open) return; open = false; val closed = close && Screens.closeAll(service); handler.postDelayed({ home(); handler.postDelayed({ dismiss(); onEnd() }, 500L) }, if (closed) 700L else 0L) }
        show(card("النوافذ المفتوحة", null, "فيها محتوى رصده رقيب. أغلق النوافذ عشان تختفي الصورة.", listOf(button("أغلق كل النوافذ", SAFFRON) { end(true) }, button("الشاشة الرئيسية", null) { end(false) })))
        handler.postDelayed({ end(false) }, 10_000L)
    }
    fun pageClosed(seconds: Int, shut: Long?, on: Int) = hold("هذي الصفحة مقفولة", "منها يتوقف رقيب. إذا تبي توقفه، اطلبها من إعداداته." + (shut?.let { "\nتكررت المحاولة، فإعدادات الجوال مقفولة حتى ${clock(it)}." }.orEmpty()), seconds, on)
    fun settingsShut(until: Long, on: Int) = hold("إعدادات الجوال مقفولة", "تكررت محاولة إيقاف رقيب. تنفتح ${clock(until)}.", 3, on)

    /** Shown at once, on the main thread: the screen must be covered before the next tap. */
    private fun hold(title: String, body: String, seconds: Int, on: Int) {
        ticker?.let(handler::removeCallbacks); ticker = null; warning = null; after = null; reciter.stop(); AyahActivity.close(); if (display != on) dismiss(); display = on
        fun free() { held = null; uncoverOthers(); show(card(title, null, body, listOf(row(button("تمام", SAFFRON) { dismiss() }, button("افتح رقيب", null) { dismiss(); MainActivity.open(service, 2) })))); closeAfter(8_000L) }
        if (seconds <= 0) return free()
        var left = seconds
        val count = text("$left", 44f, SAFFRON, true)
        show(card(title, count, body, emptyList())); held = view; uncoverOthers(); coverOthers()
        tick(1_000L) { left--; count.text = "$left"; if (left > 0) true else { free(); false } }
    }
    private fun coverOthers() { for (id in listOf(0) + Screens.externalIds(service)) if (id != display) runCatching {
        val there = Screens.context(service, id); val m = there.getSystemService(WindowManager::class.java)
        val v = View(there).apply { setBackgroundColor(INK); isClickable = true }
        m.addView(v, params(false)); others += v to m
    } }
    private fun uncoverOthers() { others.forEach { (v, m) -> runCatching { m.removeView(v) } }; others.clear() }

    private fun tick(every: Long, step: () -> Boolean) {
        val mine = view
        ticker = object : Runnable { override fun run() { if (view === mine && step()) handler.postDelayed(this, every) } }.also { handler.postDelayed(it, every) }
    }
    fun dismiss() {
        ticker?.let(handler::removeCallbacks); ticker = null; warning = null; after = null; covering = false; held = null; uncoverOthers(); reciter.stop(); AyahActivity.close()
        val v = view ?: return; view = null; runCatching { manager?.removeView(v) }; display = 0
    }
    private fun closeAfter(ms: Long) { val shown = view ?: return; handler.postDelayed({ if (view === shown) dismiss() }, ms) }
    private fun home() { runCatching { service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) } }

    private fun params(compact: Boolean) = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT, if (compact) WindowManager.LayoutParams.WRAP_CONTENT else WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or (if (compact) WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL else 0), PixelFormat.TRANSLUCENT)
    /** A compact card leaves the app visible and usable, so the scanner keeps seeing it. */
    private fun show(next: View, compact: Boolean = false) {
        val m = context.getSystemService(WindowManager::class.java); val old = view; val before = manager
        val p = params(compact); val dp = context.resources.displayMetrics.density
        if (compact) {
            next.setBackgroundColor(Color.TRANSPARENT); p.gravity = Gravity.TOP
            // On a desktop the close button is at the top of the window: a small card low on the screen leaves it free.
            if (display != 0) { p.width = (420 * dp).toInt(); p.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; p.y = (64 * dp).toInt() }
        }
        runCatching { m.addView(next, p); view = next; manager = m; covering = !compact && display == 0 }.onFailure { android.util.Log.w("Raqib", "card", it) }
        if (old != null) runCatching { before?.removeView(old) }
    }
    private fun px(v: Int) = (v * context.resources.displayMetrics.density).toInt()
    private fun text(value: String, size: Float, color: Int, strong: Boolean = false) = TextView(context).apply {
        text = value; textSize = size; setTextColor(color); gravity = Gravity.CENTER; textDirection = View.TEXT_DIRECTION_RTL; typeface = if (strong) bold else plain; setPadding(0, px(4), 0, px(4))
    }
    private fun button(label: String, fill: Int?, run: () -> Unit) = Button(context).apply {
        text = label; textSize = 16f; isAllCaps = false; typeface = bold; stateListAnimator = null; setTextColor(if (fill == null) WHITE else INK)
        background = GradientDrawable().apply { cornerRadius = px(12).toFloat(); if (fill == null) setStroke(px(1), LINE) else setColor(fill) }
        setOnClickListener { run() }
    }
    private fun row(a: View, b: View) = LinearLayout(context).apply { layoutDirection = View.LAYOUT_DIRECTION_RTL; for (v in listOf(a, b)) addView(v, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { if (v === b) marginStart = px(10) }) }
    private fun note(value: String) = text(value, 15f, WHITE).apply { background = GradientDrawable().apply { cornerRadius = px(14).toFloat(); setColor(0x14FFFFFF) }; setPadding(px(14), px(9), px(14), px(9)) }
    /** The countdown: a ring that empties around the number. */
    private inner class Ring(private val of: Int, private val dp: Int) : View(context) {
        var rest = of; set(v) { field = v; contentDescription = "$v"; invalidate() }
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = px(6).toFloat() }
        private val digits = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = SAFFRON; textSize = px(dp * 2 / 5).toFloat(); typeface = bold }
        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(resolveSize(px(dp), w), px(dp + 12))
        override fun onDraw(c: Canvas) {
            val r = px(dp) / 2f - line.strokeWidth; val x = width / 2f; val y = height / 2f
            line.color = 0x24FFFFFF; c.drawCircle(x, y, r, line); line.color = SAFFRON; c.drawArc(x - r, y - r, x + r, y + r, -90f, -360f * rest / of, false, line)
            c.drawText("$rest", x, y - (digits.ascent() + digits.descent()) / 2, digits)
        }
    }
    private fun card(title: String, big: View?, body: String, rest: List<View>, bodySize: Float = 17f): View {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(px(20), px(20), px(20), px(20))
            background = GradientDrawable().apply { setColor(CARD); cornerRadius = px(24).toFloat() }
            addView(text(title, 23f, WHITE, true)); big?.let { addView(it) }; if (body.isNotEmpty()) addView(text(body, bodySize, if (bodySize > 17f) WHITE else SOFT))
            rest.forEach { v -> addView(v, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = px(if (v is Button || v is LinearLayout) 12 else 6) }) }
        }
        return LinearLayout(context).apply { gravity = Gravity.CENTER; setBackgroundColor(INK); isClickable = true; setPadding(px(16), px(16), px(16), px(16)); addView(box, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)) }
    }
    companion object {
        private val IGNORED = listOf("systemui", "inputmethod", "honeyboard", "keyboard")
        private val INK = Color.parseColor("#FA061A22"); private val CARD = Color.parseColor("#0C2A36"); private val LINE = Color.parseColor("#4A6E7B")
        private val SAFFRON = Color.parseColor("#F2B845"); private const val WHITE = Color.WHITE
        private val SOFT = Color.parseColor("#C5D6DC"); private val MUTED = Color.parseColor("#93ADB6")
        fun clock(at: Long): String = java.text.SimpleDateFormat("h:mm a", java.util.Locale.forLanguageTag("ar-u-nu-latn")).format(java.util.Date(at))
    }
}
